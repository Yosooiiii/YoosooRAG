package com.yosoo.rag.module.docstudio.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import com.yosoo.rag.module.docstudio.dto.ContractTemplateRequest;
import com.yosoo.rag.module.docstudio.entity.ContractTemplate;
import com.yosoo.rag.module.docstudio.mapper.ContractTemplateMapper;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.pipeline.HybridRetriever;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class ContractTemplateService {

    private static final Pattern FORBIDDEN_SQL_PATTERN = Pattern.compile(
            "\\b(INSERT|UPDATE|DELETE|DROP|ALTER|TRUNCATE|CREATE|GRANT|REVOKE|MERGE|CALL|EXEC|EXECUTE|COPY|PG_|INTO\\s+OUTFILE)\\b",
            Pattern.CASE_INSENSITIVE
    );
    private static final Set<String> ALLOWED_TABLES = Set.of(
            "oa_approval_order", "oa_form_template", "sys_user", "sys_dept",
            "sys_dict_data", "kb_document", "ai_doc_draft", "doc_contract_template"
    );

    private final ContractTemplateMapper templateMapper;
    private final AuditLogService auditLogService;
    private final LlmProviderService llmProviderService;
    private final HybridRetriever hybridRetriever;
    private final YosooProperties properties;
    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public List<ContractTemplate> listAll(String category, String keyword) {
        ensureBuiltinTemplates();
        LambdaQueryWrapper<ContractTemplate> wrapper = new LambdaQueryWrapper<ContractTemplate>()
                .orderByDesc(ContractTemplate::getIsBuiltin)
                .orderByDesc(ContractTemplate::getUpdatedAt);
        if (StringUtils.hasText(category)) {
            wrapper.eq(ContractTemplate::getCategory, category.trim().toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(ContractTemplate::getName, kw)
                    .or().like(ContractTemplate::getDescription, kw)
                    .or().like(ContractTemplate::getTemplateCode, kw));
        }
        return templateMapper.selectList(wrapper);
    }

    public ContractTemplate getById(Long id) {
        ContractTemplate tpl = templateMapper.selectById(id);
        if (tpl == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "合同模板不存在");
        }
        return tpl;
    }

    @Transactional(rollbackFor = Exception.class)
    public ContractTemplate create(ContractTemplateRequest req, LoginUser user) {
        validateBlocksJson(req.getBlocksJson());
        String code = StringUtils.hasText(req.getTemplateCode())
                ? req.getTemplateCode().trim()
                : "ct_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        Long dup = templateMapper.selectCount(new LambdaQueryWrapper<ContractTemplate>()
                .eq(ContractTemplate::getTemplateCode, code));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "合同模板编码已存在: " + code);
        }

        LocalDateTime now = LocalDateTime.now();
        ContractTemplate entity = new ContractTemplate();
        entity.setTemplateCode(code);
        entity.setName(req.getName().trim());
        entity.setCategory(StringUtils.hasText(req.getCategory()) ? req.getCategory().trim().toUpperCase() : "SERVICE");
        entity.setDescription(req.getDescription());
        entity.setPageSettingsJson(StringUtils.hasText(req.getPageSettingsJson())
                ? req.getPageSettingsJson() : "{\"fontFamily\":\"SimSun, serif\",\"fontSize\":14,\"watermark\":\"YoosooRAG 合同范本\"}");
        entity.setBlocksJson(req.getBlocksJson().trim());
        entity.setVariablesJson(StringUtils.hasText(req.getVariablesJson()) ? req.getVariablesJson() : "[]");
        entity.setIsBuiltin(false);
        entity.setUsageCount(0);
        entity.setCreatedBy(user != null ? user.getUsername() : "system");
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        templateMapper.insert(entity);

        auditLogService.record(user, "CONTRACT_STUDIO", "CREATE_TEMPLATE", code, "创建可视化合同模板：" + entity.getName());
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public ContractTemplate update(Long id, ContractTemplateRequest req, LoginUser user) {
        validateBlocksJson(req.getBlocksJson());
        ContractTemplate existing = getById(id);
        existing.setName(req.getName().trim());
        if (StringUtils.hasText(req.getCategory())) {
            existing.setCategory(req.getCategory().trim().toUpperCase());
        }
        existing.setDescription(req.getDescription());
        if (StringUtils.hasText(req.getPageSettingsJson())) {
            existing.setPageSettingsJson(req.getPageSettingsJson());
        }
        existing.setBlocksJson(req.getBlocksJson().trim());
        if (req.getVariablesJson() != null) {
            existing.setVariablesJson(req.getVariablesJson());
        }
        existing.setUpdatedAt(LocalDateTime.now());
        templateMapper.updateById(existing);

        auditLogService.record(user, "CONTRACT_STUDIO", "UPDATE_TEMPLATE", existing.getTemplateCode(),
                "更新可视化合同模板：" + existing.getName());
        return existing;
    }

    @Transactional(rollbackFor = Exception.class)
    public ContractTemplate cloneTemplate(Long id, LoginUser user) {
        ContractTemplate src = getById(id);
        ContractTemplate copy = new ContractTemplate();
        LocalDateTime now = LocalDateTime.now();
        copy.setTemplateCode("ct_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
        copy.setName(src.getName() + "（副本）");
        copy.setCategory(src.getCategory());
        copy.setDescription(src.getDescription());
        copy.setPageSettingsJson(src.getPageSettingsJson());
        copy.setBlocksJson(src.getBlocksJson());
        copy.setVariablesJson(src.getVariablesJson());
        copy.setIsBuiltin(false);
        copy.setUsageCount(0);
        copy.setCreatedBy(user != null ? user.getUsername() : "system");
        copy.setCreatedAt(now);
        copy.setUpdatedAt(now);
        templateMapper.insert(copy);
        return copy;
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, LoginUser user) {
        ContractTemplate existing = getById(id);
        templateMapper.deleteById(id);
        auditLogService.record(user, "CONTRACT_STUDIO", "DELETE_TEMPLATE", existing.getTemplateCode(),
                "删除可视化合同模板：" + existing.getName());
    }

    /**
     * 积木报表风格业务引用接口：根据模板 ID + 可选业务参数（orderId / deptId / 任意自定义参数）
     * 返回模板定义与自动装配好的变量映射，供独立预览页 /contract-view/{id}?orderId=xxx 或外部 iframe 直接渲染。
     */
    public Map<String, Object> resolveForBusinessView(Long templateId, Map<String, String> queryParams) {
        ContractTemplate tpl = getById(templateId);
        Map<String, String> resolvedVars = new LinkedHashMap<>();

        // 1. 先加载模板默认变量
        if (StringUtils.hasText(tpl.getVariablesJson())) {
            try {
                List<Map<String, Object>> varDefs = objectMapper.readValue(tpl.getVariablesJson(), new TypeReference<>() {});
                for (Map<String, Object> vd : varDefs) {
                    String k = String.valueOf(vd.getOrDefault("key", ""));
                    if (StringUtils.hasText(k)) {
                        resolvedVars.put(k, String.valueOf(vd.getOrDefault("defaultValue", "")));
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 2. 若传入 orderId，自动从 oa_approval_order 查询业务字段回填
        String orderIdStr = queryParams != null ? queryParams.get("orderId") : null;
        if (StringUtils.hasText(orderIdStr)) {
            try {
                long oid = Long.parseLong(orderIdStr.trim());
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                        "SELECT order_no, title, amount, applicant_name, item_spec, city, days, reason, created_at " +
                                "FROM oa_approval_order WHERE id = ?", oid);
                if (!rows.isEmpty()) {
                    Map<String, Object> o = rows.getFirst();
                    putIfNotNull(resolvedVars, "contractNo", o.get("order_no"));
                    putIfNotNull(resolvedVars, "projectName", o.get("title"));
                    putIfNotNull(resolvedVars, "totalAmount", o.get("amount"));
                    putIfNotNull(resolvedVars, "partyAContact", o.get("applicant_name"));
                    putIfNotNull(resolvedVars, "partyB", o.get("item_spec"));
                    putIfNotNull(resolvedVars, "signCity", o.get("city"));
                    for (Map.Entry<String, Object> e : o.entrySet()) {
                        if (e.getValue() != null) {
                            resolvedVars.put(toCamelCase(e.getKey()), String.valueOf(e.getValue()));
                        }
                    }
                }
            } catch (Exception ex) {
                log.debug("业务引用按 orderId 填充跳过: {}", ex.getMessage());
            }
        }

        // 2.5 若模板配置了多数据集 (pageSettingsJson.datasets)，按 datasetId 去重并发拉取（每个接口/SQL 仅执行 1 次）
        if (StringUtils.hasText(tpl.getPageSettingsJson()) && StringUtils.hasText(tpl.getVariablesJson())) {
            try {
                Map<String, Object> ps = objectMapper.readValue(tpl.getPageSettingsJson(), new TypeReference<>() {});
                if (ps.get("datasets") instanceof List<?> rawDs && !rawDs.isEmpty()) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> datasets = (List<Map<String, Object>>) rawDs;
                    Map<String, Object> batchRes = executeDataSetsBatch(datasets, queryParams != null ? queryParams : Map.of(), null);
                    @SuppressWarnings("unchecked")
                    Map<String, Map<String, Object>> dsResults = (Map<String, Map<String, Object>>) batchRes.get("results");
                    List<Map<String, Object>> varDefs = objectMapper.readValue(tpl.getVariablesJson(), new TypeReference<>() {});
                    if (dsResults != null) {
                        for (Map<String, Object> vd : varDefs) {
                            String vKey = String.valueOf(vd.getOrDefault("key", ""));
                            String srcType = String.valueOf(vd.getOrDefault("sourceType", "MANUAL"));
                            if (!StringUtils.hasText(vKey) || "FIXED".equals(srcType)) continue;
                            String dsId = vd.get("datasetId") != null ? String.valueOf(vd.get("datasetId")).trim() : "";
                            String fieldPath = vd.get("fieldPath") != null ? String.valueOf(vd.get("fieldPath")).trim() : "";
                            if (StringUtils.hasText(dsId) && dsResults.containsKey(dsId)) {
                                Map<String, Object> one = dsResults.get(dsId);
                                if (Boolean.TRUE.equals(one.get("ok")) && one.get("values") instanceof Map<?, ?> vals) {
                                    String resolvedVal = lookupDatasetField(vals, vKey, fieldPath);
                                    if (resolvedVal != null) {
                                        resolvedVars.put(vKey, resolvedVal);
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                log.debug("业务预览页多数据集自动装配跳过: {}", ex.getMessage());
            }
        }

        // 3. URL Query 参数优先级最高，直接覆盖同名 {{变量}}
        if (queryParams != null) {
            for (Map.Entry<String, String> e : queryParams.entrySet()) {
                if (StringUtils.hasText(e.getKey()) && !"orderId".equals(e.getKey()) && e.getValue() != null) {
                    resolvedVars.put(e.getKey().trim(), e.getValue());
                }
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("template", tpl);
        res.put("resolvedVariables", resolvedVars);
        return res;
    }

    private void putIfNotNull(Map<String, String> map, String key, Object val) {
        if (val != null && StringUtils.hasText(String.valueOf(val))) {
            map.put(key, String.valueOf(val));
        }
    }

    public ContractTemplate recordUsage(Long id) {
        ContractTemplate tpl = getById(id);
        tpl.setUsageCount((tpl.getUsageCount() != null ? tpl.getUsageCount() : 0) + 1);
        tpl.setUpdatedAt(LocalDateTime.now());
        templateMapper.updateById(tpl);
        return tpl;
    }

    /**
     * AI 合同条款润色 / 法务增强 / 甲方权益保护 / 精简提炼
     */
    public Map<String, Object> aiPolishClause(String title, String content, String mode, LoginUser user) {
        String effectiveMode = StringUtils.hasText(mode) ? mode.trim().toUpperCase() : "RIGOROUS";
        String modeDesc = switch (effectiveMode) {
            case "PROTECT_A" -> "强化甲方权益保护、明确违约金与验收扣款机制、限制甲方连带责任";
            case "CONCISE" -> "精简冗余表述，保留核心法律要件，控制在 120 字以内";
            case "GENERATE" -> "根据条款标题生成一段专业、可直接签署的企业级标准合同条款";
            default -> "法务严谨化润色，消除歧义表述，明确履约期限、书面确认与法律责任";
        };

        String polished = null;
        if (!properties.getAi().isMockEnabled()) {
            try {
                ChatClient client = llmProviderService.buildChatClient(null, null, 0.2, 600);
                String sys = "你是资深企业法务专家。请严格按要求改写或生成中文合同条款正文，仅输出可直接放入合同的正文段落，不要输出标题、解释或 Markdown 标记。保留文本中已有的 {{变量}} 占位符不变。";
                String usr = String.format("润色目标：%s\n条款标题：%s\n原条款内容：%s",
                        modeDesc, title != null ? title : "", content != null ? content : "");
                polished = client.prompt().system(sys).user(usr).call().content();
            } catch (Exception ex) {
                log.debug("AI 合同条款润色降级到本地法务增强模板: {}", ex.getMessage());
            }
        }

        if (!StringUtils.hasText(polished)) {
            polished = buildFallbackPolishedClause(title, content, effectiveMode);
        }

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("mode", effectiveMode);
        resp.put("polishedContent", polished.trim());
        return resp;
    }

    /**
     * AI 合同风险体检：结构完整性检查 + 知识库制度条款比对 + 风险评分与一键补全建议
     */
    public Map<String, Object> aiReviewContract(String name, String blocksJson, LoginUser user) {
        List<Map<String, Object>> blocks;
        try {
            blocks = objectMapper.readValue(blocksJson, new TypeReference<>() {});
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "合同画板数据解析失败");
        }

        StringBuilder fullText = new StringBuilder();
        boolean hasParties = false;
        boolean hasAmount = false;
        boolean hasSignature = false;
        boolean hasNdaOrIp = false;
        boolean hasDispute = false;

        for (Map<String, Object> b : blocks) {
            String type = String.valueOf(b.getOrDefault("type", ""));
            String title = String.valueOf(b.getOrDefault("title", ""));
            String content = String.valueOf(b.getOrDefault("content", ""));
            fullText.append(title).append(" ").append(content).append("\n");
            if ("parties".equals(type)) hasParties = true;
            if ("amount_table".equals(type)) hasAmount = true;
            if ("signature".equals(type)) hasSignature = true;
            if ("nda_ip".equals(type) || title.contains("保密") || title.contains("知识产权") || content.contains("保密")) {
                hasNdaOrIp = true;
            }
            if ("dispute".equals(type) || title.contains("违约") || title.contains("争议") || content.contains("仲裁") || content.contains("法院")) {
                hasDispute = true;
            }
        }

        List<Map<String, Object>> findings = new ArrayList<>();
        int score = 96;

        if (!hasParties) {
            score -= 18;
            findings.add(Map.of("level", "HIGH", "title", "缺少甲乙方主体信息栏",
                    "detail", "合同未包含明确的签约主体与授权代表信息，可能导致主体权责不清。",
                    "fixBlockType", "parties"));
        }
        if (!hasAmount) {
            score -= 10;
            findings.add(Map.of("level", "MEDIUM", "title", "缺少金额与分期付款计划表",
                    "detail", "建议补充结构化金额明细表，明确预付比例、验收节点与开票条件。",
                    "fixBlockType", "amount_table"));
        }
        if (!hasNdaOrIp) {
            score -= 14;
            findings.add(Map.of("level", "HIGH", "title", "缺少保密与知识产权归属条款",
                    "detail", "未检测到商业秘密保护期限或定制成果知识产权归属约定，存在核心资产流失风险。",
                    "fixBlockType", "nda_ip"));
        }
        if (!hasDispute) {
            score -= 12;
            findings.add(Map.of("level", "MEDIUM", "title", "缺少违约责任与争议管辖条款",
                    "detail", "建议明确逾期违约金比例、违约金上限及甲方所在地人民法院管辖。",
                    "fixBlockType", "dispute"));
        }
        if (!hasSignature) {
            score -= 15;
            findings.add(Map.of("level", "HIGH", "title", "缺少双栏签章与签订日期区",
                    "detail", "合同末尾缺少甲乙方盖章落款及签订日期，无法直接用于线下/电子用印。",
                    "fixBlockType", "signature"));
        }

        List<RagCitation> policyHits = hybridRetriever.retrieve("合同审批 付款比例 违约金 印章管理 " + (name != null ? name : ""), user, null);
        List<Map<String, Object>> matchedPolicies = policyHits.stream().limit(3).map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("title", c.getTitle());
            m.put("snippet", c.getSnippet());
            return m;
        }).toList();

        String aiSummary = null;
        if (!properties.getAi().isMockEnabled()) {
            try {
                ChatClient client = llmProviderService.buildChatClient(null, null, 0.2, 500);
                String textSample = fullText.length() > 3000 ? fullText.substring(0, 3000) : fullText.toString();
                String prompt = "你是企业法务风控总监。请用3条简明中文要点点评下面这份合同模板的潜在风险与优化建议：\n合同名：" + name + "\n正文：" + textSample;
                aiSummary = client.prompt().user(prompt).call().content();
            } catch (Exception ignored) {
            }
        }
        if (!StringUtils.hasText(aiSummary)) {
            aiSummary = findings.isEmpty()
                    ? "该合同模板核心必备要素（签约主体、价款计划、保密知产、违约管辖、双栏签章）完整，可直接进入变量填充与 OA 用印审批流程。"
                    : String.format("本次体检共发现 %d 项待完善条款，建议点击下方「一键补全区块」完善合同结构后再发起 OA 合同用印审批。", findings.size());
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("score", Math.max(40, score));
        result.put("riskLevel", score >= 85 ? "LOW" : (score >= 70 ? "MEDIUM" : "HIGH"));
        result.put("summary", aiSummary.trim());
        result.put("findings", findings);
        result.put("matchedPolicies", matchedPolicies);
        return result;
    }

    /**
     * 列出可供合同变量一键联动的数据库业务记录（OA 审批单、部门、用户）
     */
    public Map<String, Object> listBindableDataSources() {
        List<Map<String, Object>> orders = jdbcTemplate.queryForList(
                "SELECT id, order_no, biz_type, title, amount, applicant_name, item_spec, created_at " +
                        "FROM oa_approval_order ORDER BY id DESC LIMIT 20"
        );
        List<Map<String, Object>> depts = jdbcTemplate.queryForList(
                "SELECT id, dept_name, dept_code, leader_name FROM sys_dept ORDER BY id ASC LIMIT 30"
        );
        List<Map<String, Object>> users = jdbcTemplate.queryForList(
                "SELECT id, username, nickname, role_code FROM sys_user WHERE enabled = true ORDER BY id ASC LIMIT 30"
        );

        List<Map<String, String>> sqlPresets = List.of(
                Map.of(
                        "label", "最新一笔 OA 合同/采购审批单",
                        "sql", "SELECT order_no AS \"contractNo\", title AS \"projectName\", amount AS \"totalAmount\", applicant_name AS \"partyAContact\", COALESCE(item_spec, '合作方有限公司') AS \"partyB\" FROM oa_approval_order ORDER BY id DESC LIMIT 1"
                ),
                Map.of(
                        "label", "当前系统最高金额审批单",
                        "sql", "SELECT order_no AS \"contractNo\", title AS \"projectName\", amount AS \"totalAmount\", applicant_name AS \"partyAContact\" FROM oa_approval_order ORDER BY amount DESC LIMIT 1"
                ),
                Map.of(
                        "label", "读取部门与负责人信息",
                        "sql", "SELECT dept_name AS \"partyA\", COALESCE(leader_name, '部门负责人') AS \"partyAContact\" FROM sys_dept ORDER BY id ASC LIMIT 1"
                )
        );

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("orders", orders);
        res.put("depts", depts);
        res.put("users", users);
        res.put("sqlPresets", sqlPresets);
        res.put("allowedTables", ALLOWED_TABLES);
        return res;
    }

    /**
     * 积木报表风格多数据集批量去重并发执行引擎：
     * - 按 dataset.id 去重，N 个变量共享同一个数据集时，该 HTTP 接口或 SQL 查询仅执行 1 次；
     * - 多个不同数据集通过 CompletableFuture 并发拉取，显著降低整体耗时；
     * - 支持在 URL / Body / SQL 中通过 {{orderId}} 等占位符注入业务参数。
     */
    public Map<String, Object> executeDataSetsBatch(List<Map<String, Object>> datasets,
                                                    Map<String, String> params,
                                                    LoginUser user) {
        long t0 = System.currentTimeMillis();
        Map<String, Map<String, Object>> uniqueDatasets = new LinkedHashMap<>();
        if (datasets != null) {
            for (Map<String, Object> ds : datasets) {
                if (ds == null) continue;
                String id = String.valueOf(ds.getOrDefault("id", "")).trim();
                if (StringUtils.hasText(id) && !uniqueDatasets.containsKey(id)) {
                    uniqueDatasets.put(id, ds);
                }
            }
        }

        Map<String, Map<String, Object>> results = new ConcurrentHashMap<>();
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (Map.Entry<String, Map<String, Object>> entry : uniqueDatasets.entrySet()) {
            String dsId = entry.getKey();
            Map<String, Object> ds = entry.getValue();
            futures.add(CompletableFuture.runAsync(() -> {
                Map<String, Object> itemRes = new LinkedHashMap<>();
                try {
                    String type = String.valueOf(ds.getOrDefault("type", "API")).trim().toUpperCase(Locale.ROOT);
                    if ("SQL".equals(type)) {
                        String rawSql = interpolateParams(String.valueOf(ds.getOrDefault("sql", "")), params, true);
                        Map<String, Object> sqlRes = executeReadOnlySqlBind(rawSql, user);
                        itemRes.put("ok", true);
                        itemRes.put("type", "SQL");
                        itemRes.put("values", sqlRes.get("values"));
                        itemRes.put("previewRows", sqlRes.get("previewRows"));
                        itemRes.put("costMs", sqlRes.get("costMs"));
                    } else {
                        String rawUrl = interpolateParams(String.valueOf(ds.getOrDefault("url", "")), params, false);
                        String method = String.valueOf(ds.getOrDefault("method", "GET"));
                        String headersJson = ds.get("headersJson") != null ? String.valueOf(ds.get("headersJson")) : "";
                        String bodyJson = ds.get("bodyJson") != null
                                ? interpolateParams(String.valueOf(ds.get("bodyJson")), params, false) : "";
                        Map<String, Object> apiRes = executeApiBind(rawUrl, method, headersJson, bodyJson, user);
                        itemRes.put("ok", true);
                        itemRes.put("type", "API");
                        itemRes.put("values", apiRes.get("values"));
                        itemRes.put("previewRows", apiRes.get("previewRows"));
                        itemRes.put("costMs", apiRes.get("costMs"));
                    }
                } catch (Exception ex) {
                    itemRes.put("ok", false);
                    itemRes.put("error", ex.getMessage());
                    itemRes.put("values", Map.of());
                }
                results.put(dsId, itemRes);
            }));
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("requestCount", uniqueDatasets.size());
        resp.put("totalCostMs", System.currentTimeMillis() - t0);
        resp.put("results", new LinkedHashMap<>(results));
        return resp;
    }

    private String interpolateParams(String template, Map<String, String> params, boolean sqlSafe) {
        if (!StringUtils.hasText(template) || params == null || params.isEmpty()) {
            return template != null ? template : "";
        }
        String out = template;
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (!StringUtils.hasText(e.getKey()) || e.getValue() == null) continue;
            String val = e.getValue().trim();
            if (sqlSafe) {
                // SQL 参数仅允许安全字母数字与下划线横杠，杜绝注入
                val = val.replaceAll("[^a-zA-Z0-9_\\-.]", "");
            }
            out = out.replace("{{" + e.getKey().trim() + "}}", val);
        }
        return out;
    }

    private String lookupDatasetField(Map<?, ?> values, String varKey, String fieldPath) {
        List<String> candidates = new ArrayList<>();
        if (StringUtils.hasText(fieldPath)) candidates.add(fieldPath);
        if (StringUtils.hasText(varKey)) candidates.add(varKey);
        for (String cand : candidates) {
            if (values.containsKey(cand) && values.get(cand) != null) {
                return String.valueOf(values.get(cand));
            }
            String lower = cand.toLowerCase(Locale.ROOT);
            for (Map.Entry<?, ?> entry : values.entrySet()) {
                if (entry.getKey() != null && String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT).equals(lower)
                        && entry.getValue() != null) {
                    return String.valueOf(entry.getValue());
                }
            }
        }
        return null;
    }

    /**
     * 安全只读 SQL 查询联动：仅允许白名单表的单条 SELECT 查询，返回列值映射用于自动填充合同变量。
     */
    public Map<String, Object> executeReadOnlySqlBind(String rawSql, LoginUser user) {
        if (!StringUtils.hasText(rawSql)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "SQL 查询语句不能为空");
        }
        String sql = rawSql.trim();
        while (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1).trim();
        }
        if (sql.contains(";") || sql.contains("--") || sql.contains("/*")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "安全拦截：禁止多语句执行或 SQL 注释注入");
        }
        String upper = sql.toUpperCase(Locale.ROOT);
        if (!upper.startsWith("SELECT ")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "安全拦截：仅允许执行只读 SELECT 查询");
        }
        if (FORBIDDEN_SQL_PATTERN.matcher(sql).find()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "安全拦截：检测到禁止的写操作或系统函数关键字");
        }

        String lower = sql.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\b(password|password_hash|secret|api_key|access_token|pg_shadow|pg_authid)\\b.*")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "安全拦截：禁止查询敏感凭证或系统权限字段");
        }
        boolean mentionsAllowedTable = ALLOWED_TABLES.stream().anyMatch(lower::contains);
        if (!mentionsAllowedTable) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "安全拦截：仅允许查询白名单业务表 " + ALLOWED_TABLES);
        }
        // 自动兜底 LIMIT 100 防止大表全表扫描拖垮内存
        if (!lower.contains(" limit ")) {
            sql = sql + " LIMIT 100";
        }

        long t0 = System.currentTimeMillis();
        List<Map<String, Object>> rows;
        try {
            rows = jdbcTemplate.queryForList(sql);
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "SQL 执行失败: " + ex.getMessage());
        }

        Map<String, String> values = new LinkedHashMap<>();
        if (!rows.isEmpty()) {
            Map<String, Object> first = rows.getFirst();
            for (Map.Entry<String, Object> e : first.entrySet()) {
                String col = e.getKey();
                String val = e.getValue() != null ? String.valueOf(e.getValue()) : "";
                values.put(col, val);
                String camel = toCamelCase(col);
                if (!camel.equals(col)) {
                    values.putIfAbsent(camel, val);
                }
            }
        }

        auditLogService.record(user, "CONTRACT_STUDIO", "SQL_DATA_BIND",
                "rows=" + rows.size(), "执行只读 SQL 联动填充合同变量：" + (sql.length() > 120 ? sql.substring(0, 120) + "..." : sql));

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("rowCount", rows.size());
        resp.put("values", values);
        resp.put("previewRows", rows.stream().limit(20).toList());
        resp.put("columns", rows.isEmpty() ? List.of() : new ArrayList<>(rows.getFirst().keySet()));
        resp.put("costMs", System.currentTimeMillis() - t0);
        return resp;
    }

    /**
     * HTTP REST API 数据源联动：支持 GET/POST 拉取外部或内部 JSON 接口并扁平化映射为合同变量与多行表格数据。
     * 内置 SSRF 基础防护（仅放行 http/https，拦截云元数据地址 169.254.169.254）。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> executeApiBind(String rawUrl, String method, String headersJson,
                                              String bodyJson, LoginUser user) {
        if (!StringUtils.hasText(rawUrl)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "接口 URL 不能为空");
        }
        String url = rawUrl.trim();
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "接口 URL 格式无效");
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "安全拦截：仅支持 HTTP / HTTPS 协议接口");
        }
        String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
        if (host.isEmpty() || host.startsWith("169.254.") || "0.0.0.0".equals(host)
                || host.endsWith(".internal") || host.startsWith("fe80")) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "安全拦截：禁止访问云元数据或链路本地保留地址");
        }

        HttpMethod httpMethod = "POST".equalsIgnoreCase(method) ? HttpMethod.POST : HttpMethod.GET;
        HttpHeaders headers = new HttpHeaders();
        headers.set("Accept", "application/json");
        if (StringUtils.hasText(headersJson)) {
            try {
                Map<String, Object> customHeaders = objectMapper.readValue(headersJson, new TypeReference<>() {});
                customHeaders.forEach((k, v) -> {
                    if (StringUtils.hasText(k) && v != null) {
                        headers.set(k.trim(), String.valueOf(v));
                    }
                });
            } catch (Exception ex) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "请求头 JSON 格式错误: " + ex.getMessage());
            }
        }
        if (httpMethod == HttpMethod.POST && !headers.containsKey(HttpHeaders.CONTENT_TYPE)) {
            headers.set("Content-Type", "application/json");
        }

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(8000);
        RestTemplate restTemplate = new RestTemplate(factory);

        long t0 = System.currentTimeMillis();
        ResponseEntity<String> response;
        try {
            HttpEntity<String> entity = new HttpEntity<>(httpMethod == HttpMethod.POST ? bodyJson : null, headers);
            response = restTemplate.exchange(uri, httpMethod, entity, String.class);
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "HTTP 接口调用失败: " + ex.getMessage());
        }

        String rawBody = response.getBody() != null ? response.getBody() : "{}";
        Map<String, String> flatValues = new LinkedHashMap<>();
        List<Map<String, Object>> arrayRows = new ArrayList<>();

        try {
            Object parsed = objectMapper.readValue(rawBody, Object.class);
            flattenJson("", parsed, flatValues, arrayRows, 0);
        } catch (Exception ex) {
            flatValues.put("rawResponse", rawBody.length() > 500 ? rawBody.substring(0, 500) : rawBody);
        }

        auditLogService.record(user, "CONTRACT_STUDIO", "API_DATA_BIND",
                httpMethod.name(), "执行 HTTP 接口联动填充合同变量：" + url);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("statusCode", response.getStatusCode().value());
        result.put("values", flatValues);
        result.put("previewRows", arrayRows.stream().limit(20).toList());
        result.put("costMs", System.currentTimeMillis() - t0);
        return result;
    }

    @SuppressWarnings("unchecked")
    private void flattenJson(String prefix, Object node, Map<String, String> out,
                             List<Map<String, Object>> arrayRows, int depth) {
        if (node == null || depth > 4) return;
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String key = String.valueOf(e.getKey());
                Object val = e.getValue();
                String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
                if (val instanceof String || val instanceof Number || val instanceof Boolean) {
                    String s = String.valueOf(val);
                    out.put(fullKey, s);
                    // 同时提供短键名（如 data.amount -> amount）方便直接匹配 {{amount}}
                    out.putIfAbsent(key, s);
                } else {
                    flattenJson(fullKey, val, out, arrayRows, depth + 1);
                }
            }
        } else if (node instanceof List<?> list && arrayRows.isEmpty()) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    m.forEach((k, v) -> row.put(String.valueOf(k), v));
                    arrayRows.add(row);
                }
            }
            if (!arrayRows.isEmpty()) {
                flattenJson(prefix, arrayRows.getFirst(), out, arrayRows, depth + 1);
            }
        }
    }

    private String toCamelCase(String snake) {
        if (snake == null || !snake.contains("_")) return snake == null ? "" : snake;
        StringBuilder sb = new StringBuilder();
        boolean upperNext = false;
        for (char c : snake.toLowerCase(Locale.ROOT).toCharArray()) {
            if (c == '_') {
                upperNext = true;
            } else {
                sb.append(upperNext ? Character.toUpperCase(c) : c);
                upperNext = false;
            }
        }
        return sb.toString();
    }

    private String buildFallbackPolishedClause(String title, String content, String mode) {
        String base = StringUtils.hasText(content) ? content.trim() : "双方应严格遵循诚实信用原则履行本协议项下全部义务。";
        return switch (mode) {
            case "PROTECT_A" -> base + " 若乙方未能按约定节点完成交付或交付成果存在实质性缺陷，甲方有权顺延付款并按合同总额每日千分之五计收违约金；逾期超过十五日的，甲方有权单方解除本合同并要求乙方退还已付款项及赔偿全部直接经济损失。";
            case "CONCISE" -> base.length() > 110 ? base.substring(0, 108) + "……（精简版，双方书面确认生效）" : base + "（双方书面确认后生效。）";
            case "GENERATE" -> String.format("围绕「%s」事项，甲乙双方应于本合同生效后 5 个工作日内书面确认执行细则与验收标准。任何一方需变更约定时，须提前 7 个工作日以书面补充协议形式经双方盖章确认后生效，未经书面确认的口头承诺不具备法律约束力。",
                    StringUtils.hasText(title) ? title : "合同履约");
            default -> base + " 双方就本条款所涉交付物、验收标准及期限变更均须以加盖公章或授权代表签字的书面文件为准；因不可抗力导致迟延履行的，受影响方应于事件发生后 48 小时内书面通知对方并提供有效证明。";
        };
    }

    private void validateBlocksJson(String blocksJson) {
        try {
            List<Map<String, Object>> blocks = objectMapper.readValue(blocksJson, new TypeReference<>() {});
            if (blocks == null || blocks.isEmpty()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "合同画板至少需要包含 1 个组件区块");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "合同区块 JSON 格式无效: " + ex.getMessage());
        }
    }

    private synchronized void ensureBuiltinTemplates() {
        try {
            Long count = templateMapper.selectCount(null);
            LocalDateTime now = LocalDateTime.now();
            // 始终确保「工业品买卖合同（大宗贸易点价版）」存在（方便老库热升级也能立即看到）
            Long tradeExists = templateMapper.selectCount(new LambdaQueryWrapper<ContractTemplate>()
                    .eq(ContractTemplate::getTemplateCode, "ct_industrial_trade"));
            if (tradeExists == null || tradeExists == 0) {
                insertSeed("ct_industrial_trade", "工业品买卖合同（大宗现货/期货点价标准版）", "PURCHASE",
                        "1:1 复刻大宗商品工业品买卖合同：含无边框买卖方抬头、7列产品明细含合并合计行、下划线填空条款、期货盘面点价/升水规则、0.7‰违约金及双栏开户行签章表",
                        "{\"orientation\":\"portrait\",\"padding\":42,\"fontFamily\":\"'Songti SC','SimSun',serif\",\"fontSize\":13,\"lineHeight\":1.75,\"watermark\":\"\",\"showPageGuides\":true,\"showSeal\":true,\"sealSubText\":\"合同专用章\"}",
                        """
                        [
                          {"id":"tr1","type":"header","title":"工业品买卖合同","subtitle":"","align":"center"},
                          {"id":"tr2","type":"trade_meta","partyALabel":"卖方","partyAName":"{{sellerName}}","partyBLabel":"买方","partyBName":"{{buyerName}}","contractNo":"{{contractNo}}","signCity":"{{signCity}}","signDate":"{{signDate}}"},
                          {"id":"tr3","type":"heading","title":"第一条 产品名称、数量、价款及交(提)货时间","level":"h3"},
                          {"id":"tr4","type":"trade_table","title":"1、产品信息","totalAmount":"{{totalAmount}}","tableHeaders":["产品名称","规格型号","计量单位","数量","暂定合同单价","含税金额","备注"],"tableCells":[["{{productName}}","{{specModel}}","吨","{{quantity}}","¥{{unitPrice}}","¥{{taxAmount}}","/"]]},
                          {"id":"tr5","type":"custom_table","title":"2、产品详细描述","tableHeaders":["序号","品牌规格","数量","备注"],"tableCells":[["1","{{specModel}}","{{detailQty}}","/"]]},
                          {"id":"tr6","type":"underline_field","title":"第二条 质量要求、技术标准：","content":"按照 {{qualityStandard}} 标准执行。"},
                          {"id":"tr7","type":"underline_field","title":"第三条 卖方对质量负责的条件及期限：","content":"/"},
                          {"id":"tr8","type":"underline_field","title":"第四条 包装标准、包装物的供应与回收：","content":"以原厂包装为准，卖方不承担包装物的回收及任何相关费用。"},
                          {"id":"tr9","type":"underline_field","title":"第六条 合理损耗标准及计算方法：","content":"合理磅差范围±2‰，超出磅差范围部分由买卖双方协商解决。交货数量允许溢短装±{{tolerancePct}}%，最终结算重量以出库重量为准。"},
                          {"id":"tr10","type":"underline_field","title":"第七条 结算方式、时间及发票：","content":"现汇结算，款到发货。卖方于结算完成后为买方开具增值税专用发票（增值税率{{taxRate}}%，如遇国家政策变动，按国家政策执行）。"},
                          {"id":"tr11","type":"nested_clause","title":"第八条 产品货款的支付与结算","subItems":["8.1 买方临时提货价格：{{tempPrice}} 元/吨。","8.2 双方同意，买方以现汇方式支付货款。货款到达卖方银行账户后，才视为卖方收到货款。","8.3 交(提)货方式、地点和费用负担：卖方指定仓库 {{warehouse}}，买方自提并自行承担运输、保险等一切相关费用。买方提货需提前 [ {{noticeDays}} ] 日通知卖方。"]},
                          {"id":"tr12","type":"nested_clause","title":"第九条 产品的价格（期货盘面点价规则）","subItems":["9.1.1（1）基价：由买方点上海期货交易所 {{futuresContract}} 盘面即时卖价，卖方须挂单成交，成交价格与数量以双方签订的价格确认函为准。","（2）升水：由买方按上海期货交易所即时卖价点价 {{premium}} 元/吨。","（3）最终结算价格：基价 + 升水。","9.1.2 点价期不顺延；若在最后交易日 14:30 前仍未点价，卖方有权平仓并以平仓价作为未点价部分基价。夜盘及涨跌停板不点价。"]},
                          {"id":"tr13","type":"underline_field","title":"第十条 检验标准、方法、地点及期限：","content":"买方在货物交付时对外包装进行检验；交付之日起 5 个工作日内可提出质量异议并要求复核，仍有异议可委托双方认可的第三方机构鉴定。若买方已拆包、切割、加工或转售，卖方不承担责任。"},
                          {"id":"tr14","type":"underline_field","title":"第十二条 违约的责任：","content":"买方逾期付款或卖方逾期交货，每日须支付逾期金额 {{penaltyRate}}‰ 违约金，违约金税款由违约方承担；逾期超过 2 个工作日守约方有权解除合同并追索损失。"},
                          {"id":"tr15","type":"underline_field","title":"第十三条 合同争议的解决方式：","content":"协商或调解不成的，依法向合同签订所在地（{{signCity}}）人民法院起诉。"},
                          {"id":"tr16","type":"trade_signature","sellerName":"{{sellerName}}","sellerAddress":"{{sellerAddress}}","sellerBank":"{{sellerBank}}","sellerAccount":"{{sellerAccount}}","buyerName":"{{buyerName}}","buyerAddress":"{{buyerAddress}}","buyerBank":"{{buyerBank}}","buyerAccount":"{{buyerAccount}}","validFrom":"{{validFrom}}","validTo":"{{validTo}}"}
                        ]
                        """,
                        """
                        [
                          {"key":"contractNo","label":"合同编号","defaultValue":"XS-L-HQHY-SHSD 20261230","sourceType":"SQL"},
                          {"key":"signCity","label":"签订地点","defaultValue":"滨州邹平","sourceType":"MANUAL"},
                          {"key":"signDate","label":"签订时间","defaultValue":"2026年12月30日","sourceType":"MANUAL"},
                          {"key":"sellerName","label":"卖方全称","defaultValue":"宏桥国际贸易有限公司","sourceType":"FIXED"},
                          {"key":"sellerAddress","label":"卖方住所","defaultValue":"铝电大厦（邹平经济开发区魏纺路12号）","sourceType":"FIXED"},
                          {"key":"sellerBank","label":"卖方开户银行","defaultValue":"中国建设银行股份有限公司上海普陀支行","sourceType":"FIXED"},
                          {"key":"sellerAccount","label":"卖方银行账号","defaultValue":"31050177360000007778","sourceType":"FIXED"},
                          {"key":"buyerName","label":"买方全称","defaultValue":"上海绥定国际贸易有限公司","sourceType":"MANUAL"},
                          {"key":"buyerAddress","label":"买方住所","defaultValue":"上海市杨浦区五角场商务中心","sourceType":"MANUAL"},
                          {"key":"buyerBank","label":"买方开户银行","defaultValue":"宁波银行股份有限公司上海五角场支行","sourceType":"MANUAL"},
                          {"key":"buyerAccount","label":"买方银行账号","defaultValue":"86041110000299146","sourceType":"MANUAL"},
                          {"key":"productName","label":"产品名称","defaultValue":"铝锭","sourceType":"MANUAL"},
                          {"key":"specModel","label":"规格型号","defaultValue":"AL99.70及以上","sourceType":"MANUAL"},
                          {"key":"quantity","label":"数量(吨)","defaultValue":"198.507","sourceType":"MANUAL"},
                          {"key":"unitPrice","label":"暂定单价(元/吨)","defaultValue":"18,210.00","sourceType":"MANUAL"},
                          {"key":"taxAmount","label":"含税金额","defaultValue":"3,614,812.47","sourceType":"SQL"},
                          {"key":"totalAmount","label":"总金额(人民币)","defaultValue":"3,614,812.47","sourceType":"SQL"},
                          {"key":"detailQty","label":"详细描述数量","defaultValue":"18210.00","sourceType":"MANUAL"},
                          {"key":"qualityStandard","label":"国标技术标准","defaultValue":"GB/T1196-2023","sourceType":"FIXED"},
                          {"key":"tolerancePct","label":"溢短装比例(%)","defaultValue":"2","sourceType":"MANUAL"},
                          {"key":"taxRate","label":"增值税率(%)","defaultValue":"13","sourceType":"FIXED"},
                          {"key":"tempPrice","label":"临时提货价","defaultValue":"18,210","sourceType":"MANUAL"},
                          {"key":"warehouse","label":"指定交货仓库","defaultValue":"上海洋山保税交割库","sourceType":"MANUAL"},
                          {"key":"noticeDays","label":"提前提货通知天数","defaultValue":"2","sourceType":"MANUAL"},
                          {"key":"futuresContract","label":"上期所期货合约","defaultValue":"沪铝主力合约","sourceType":"MANUAL"},
                          {"key":"premium","label":"升贴水(元/吨)","defaultValue":"+185","sourceType":"MANUAL"},
                          {"key":"penaltyRate","label":"日违约金比例(‰)","defaultValue":"0.7","sourceType":"FIXED"},
                          {"key":"validFrom","label":"有效起始日","defaultValue":"2026年12月30日","sourceType":"MANUAL"},
                          {"key":"validTo","label":"有效截止日","defaultValue":"2027年01月31日","sourceType":"MANUAL"}
                        ]
                        """, now);
            }
            if (count != null && count > 0) {
                return;
            }
            insertSeed("ct_tech_dev_std", "软件技术开发服务合同（标准可视化版）", "TECH_DEV",
                    "内置甲乙方信息、交付里程碑付款表、知识产权归属、保密及双栏盖章区，支持一键变量填充与打印",
                    "{\"fontFamily\":\"'Songti SC','SimSun',serif\",\"fontSize\":14,\"watermark\":\"YoosooRAG 标准合同\"}",
                    """
                    [
                      {"id":"b1","type":"header","title":"软件技术开发服务合同","subtitle":"合同编号：{{contractNo}}    签订地点：{{signCity}}","align":"center"},
                      {"id":"b2","type":"parties","partyALabel":"甲方（委托方）","partyAName":"{{partyA}}","partyAContact":"法定代表人/授权代表：{{partyAContact}}","partyBLabel":"乙方（受托方）","partyBName":"{{partyB}}","partyBContact":"法定代表人/授权代表：{{partyBContact}}"},
                      {"id":"b3","type":"clause","title":"第一条 项目内容与交付范围","content":"甲方委托乙方开展「{{projectName}}」系统的架构设计、前后端研发、联调测试与部署交付工作。乙方应严格按照双方确认的需求规格说明书及验收标准按期交付全部源代码、数据库脚本及部署运维文档。"},
                      {"id":"b4","type":"amount_table","title":"第二条 合同总价与分期付款计划","totalAmount":"{{totalAmount}}","rows":[
                        {"stage":"第一期（签约预付款）","ratio":"30%","condition":"合同双签生效后 5 个工作日内支付","amount":"按总价 30% 结算"},
                        {"stage":"第二期（UAT 验收款）","ratio":"50%","condition":"系统部署上线并通过甲方书面验收后 10 个工作日内","amount":"按总价 50% 结算"},
                        {"stage":"第三期（质保尾款）","ratio":"20%","condition":"免费维保期满 12 个月且无未决重大缺陷","amount":"按总价 20% 结算"}
                      ]},
                      {"id":"b5","type":"clause","title":"第三条 知识产权与保密义务","content":"乙方为履行本合同所产生的全部定制开发成果（含源码、设计文档、接口规范）的知识产权自甲方付清对应款项之日起归甲方所有。双方对在合作过程中知悉的对方商业秘密、技术资料及业务数据负有严格保密义务，保密期限为本合同终止后 3 年。"},
                      {"id":"b6","type":"callout","title":"法务合规与风控提示","content":"本合同涉及金额超过 50,000 元时须经财务部与业务负责人并行会签，严禁未经审批提前用印或超比例预付。"},
                      {"id":"b7","type":"signature","partyALabel":"甲方（盖章）","partyBLabel":"乙方（盖章）","signDate":"{{signDate}}"}
                    ]
                    """,
                    """
                    [
                      {"key":"contractNo","label":"合同编号","defaultValue":"HT-2026-0088"},
                      {"key":"signCity","label":"签订城市","defaultValue":"上海市浦东新区"},
                      {"key":"partyA","label":"甲方名称","defaultValue":"优数智能科技有限公司"},
                      {"key":"partyAContact","label":"甲方代表","defaultValue":"张经理"},
                      {"key":"partyB","label":"乙方名称","defaultValue":"云帆数字技术有限公司"},
                      {"key":"partyBContact","label":"乙方代表","defaultValue":"陈总监"},
                      {"key":"projectName","label":"项目名称","defaultValue":"企业级 AI 知识库与审批中台 V5"},
                      {"key":"totalAmount","label":"合同总金额（元）","defaultValue":"280,000.00"},
                      {"key":"signDate","label":"签订日期","defaultValue":"2026年12月31日"}
                    ]
                    """, now);

            insertSeed("ct_purchase_framework", "企业物资采购框架协议（可视化拖拽版）", "PURCHASE",
                    "适用于 IT 设备、办公物资及硬件服务器批量采购，内置清单明细表、验收条款与双栏签章",
                    "{\"fontFamily\":\"'Songti SC','SimSun',serif\",\"fontSize\":14,\"watermark\":\"采购框架协议\"}",
                    """
                    [
                      {"id":"p1","type":"header","title":"企业物资采购框架协议","subtitle":"协议编号：{{contractNo}}    签订日期：{{signDate}}","align":"center"},
                      {"id":"p2","type":"parties","partyALabel":"买方（采购方）","partyAName":"{{partyA}}","partyAContact":"采购联系人：{{partyAContact}}","partyBLabel":"卖方（供应方）","partyBName":"{{partyB}}","partyBContact":"销售代表：{{partyBContact}}"},
                      {"id":"p3","type":"amount_table","title":"第一条 采购标的与报价明细","totalAmount":"{{totalAmount}}","rows":[
                        {"stage":"高性能研发工作站","ratio":"10 台","condition":"原厂三年上门质保","amount":"¥120,000.00"},
                        {"stage":"27寸 4K 专业显示器","ratio":"20 台","condition":"含支架与 Type-C 线缆","amount":"¥56,000.00"}
                      ]},
                      {"id":"p4","type":"clause","title":"第二条 交货、验收与违约责任","content":"卖方应于收到正式采购订单后 7 个工作日内将货物送达买方指定地点并承担运输保险费用。买方在收货后 5 个工作日内完成开箱检验。卖方每逾期交货一日，应按逾期部分货款总额的千分之五向买方支付违约金。"},
                      {"id":"p5","type":"signature","partyALabel":"买方（盖章）","partyBLabel":"卖方（盖章）","signDate":"{{signDate}}"}
                    ]
                    """,
                    """
                    [
                      {"key":"contractNo","label":"协议编号","defaultValue":"CG-2026-0192"},
                      {"key":"partyA","label":"买方名称","defaultValue":"优数智能科技有限公司"},
                      {"key":"partyAContact","label":"买方联系人","defaultValue":"李会计"},
                      {"key":"partyB","label":"卖方名称","defaultValue":"星辰供应链管理有限公司"},
                      {"key":"partyBContact","label":"卖方联系人","defaultValue":"周经理"},
                      {"key":"totalAmount","label":"采购总金额（元）","defaultValue":"176,000.00"},
                      {"key":"signDate","label":"签订日期","defaultValue":"2026年12月31日"}
                    ]
                    """, now);

            insertSeed("ct_mutual_nda", "双向商业保密协议 (Mutual NDA)", "NDA",
                    "适用于项目售前交流、技术架构评审及供应链合作前的双向机密信息保护",
                    "{\"fontFamily\":\"'Songti SC','SimSun',serif\",\"fontSize\":14,\"watermark\":\"机密协议 NDA\"}",
                    """
                    [
                      {"id":"n1","type":"header","title":"双向商业保密协议（NDA）","subtitle":"协议编号：{{contractNo}}    签订地点：{{signCity}}","align":"center"},
                      {"id":"n2","type":"parties","partyALabel":"甲方（披露/接收方）","partyAName":"{{partyA}}","partyAContact":"联系人：{{partyAContact}}","partyBLabel":"乙方（披露/接收方）","partyBName":"{{partyB}}","partyBContact":"联系人：{{partyBContact}}"},
                      {"id":"n3","type":"nda_ip","title":"第一条 保密信息范围与保密期限","content":"本协议所称“保密信息”包括但不限于双方在「{{projectName}}」合作洽谈及实施过程中披露的源代码、技术架构、客户名单、报价方案、财务数据及未公开商业计划。接收方承诺严格保守秘密，保密期限为本协议终止或合作结束后 3 年。"},
                      {"id":"n4","type":"dispute","title":"第二条 违约责任与争议解决","content":"任何一方违反本协议保密义务给对方造成损失的，应承担全部直接及间接经济损失赔偿责任，并支付不低于人民币 200,000 元的违约金。因本协议引起的争议，双方友好协商不成时，提交甲方所在地有管辖权的人民法院诉讼解决。"},
                      {"id":"n5","type":"signature","partyALabel":"甲方（盖章）","partyBLabel":"乙方（盖章）","signDate":"{{signDate}}"}
                    ]
                    """,
                    """
                    [
                      {"key":"contractNo","label":"协议编号","defaultValue":"NDA-2026-0035"},
                      {"key":"signCity","label":"签订城市","defaultValue":"上海市"},
                      {"key":"partyA","label":"甲方名称","defaultValue":"优数智能科技有限公司"},
                      {"key":"partyAContact","label":"甲方联系人","defaultValue":"王法务"},
                      {"key":"partyB","label":"乙方名称","defaultValue":"智汇数据合作有限公司"},
                      {"key":"partyBContact","label":"乙方联系人","defaultValue":"赵总"},
                      {"key":"projectName","label":"合作项目名称","defaultValue":"AI 大模型私有化部署联合方案"},
                      {"key":"signDate","label":"签订日期","defaultValue":"2026年12月31日"}
                    ]
                    """, now);

            insertSeed("ct_consulting_service", "企业技术顾问与外包服务协议", "SERVICE",
                    "适用于按人月/阶段结算的技术顾问、安全渗透测试、驻场研发等专业服务",
                    "{\"fontFamily\":\"'Songti SC','SimSun',serif\",\"fontSize\":14,\"watermark\":\"技术服务协议\"}",
                    """
                    [
                      {"id":"c1","type":"header","title":"企业技术顾问与专业服务协议","subtitle":"合同编号：{{contractNo}}    服务周期：{{servicePeriod}}","align":"center"},
                      {"id":"c2","type":"parties","partyALabel":"甲方（购买方）","partyAName":"{{partyA}}","partyAContact":"项目负责人：{{partyAContact}}","partyBLabel":"乙方（服务方）","partyBName":"{{partyB}}","partyBContact":"服务总监：{{partyBContact}}"},
                      {"id":"c3","type":"amount_table","title":"第一条 服务内容与费用结算","totalAmount":"{{totalAmount}}","rows":[
                        {"stage":"架构诊断与优化方案","ratio":"1 项","condition":"交付《系统架构与高并发压测报告》","amount":"¥45,000.00"},
                        {"stage":"核心代码重构与上线护航","ratio":"2 人月","condition":"通过甲方性能验收指标并稳定运行 30 日","amount":"¥75,000.00"}
                      ]},
                      {"id":"c4","type":"attachment_list","title":"第二条 合同附件清单","rows":[
                        {"stage":"附件一：《服务级别协议 (SLA) 与响应时效标准》","ratio":"必签","condition":"与主合同具同等法律效力","amount":"-"},
                        {"stage":"附件二：《信息安全与数据脱敏承诺书》","ratio":"必签","condition":"驻场人员全员签署","amount":"-"}
                      ]},
                      {"id":"c5","type":"signature","partyALabel":"甲方（盖章）","partyBLabel":"乙方（盖章）","signDate":"{{signDate}}"}
                    ]
                    """,
                    """
                    [
                      {"key":"contractNo","label":"合同编号","defaultValue":"FW-2026-0118"},
                      {"key":"servicePeriod","label":"服务周期","defaultValue":"2027年1月1日至2027年6月30日"},
                      {"key":"partyA","label":"甲方名称","defaultValue":"优数智能科技有限公司"},
                      {"key":"partyAContact","label":"甲方负责人","defaultValue":"张经理"},
                      {"key":"partyB","label":"乙方名称","defaultValue":"极客架构咨询有限公司"},
                      {"key":"partyBContact","label":"乙方总监","defaultValue":"林架构"},
                      {"key":"totalAmount","label":"服务总费用（元）","defaultValue":"120,000.00"},
                      {"key":"signDate","label":"签订日期","defaultValue":"2026年12月31日"}
                    ]
                    """, now);
        } catch (Exception ex) {
            log.debug("初始化内置合同模板跳过: {}", ex.getMessage());
        }
    }

    private void insertSeed(String code, String name, String category, String desc,
                            String pageSettings, String blocksJson, String variablesJson, LocalDateTime now) {
        ContractTemplate tpl = new ContractTemplate();
        tpl.setTemplateCode(code);
        tpl.setName(name);
        tpl.setCategory(category);
        tpl.setDescription(desc);
        tpl.setPageSettingsJson(pageSettings);
        tpl.setBlocksJson(blocksJson.trim());
        tpl.setVariablesJson(variablesJson.trim());
        tpl.setIsBuiltin(true);
        tpl.setUsageCount(0);
        tpl.setCreatedBy("system");
        tpl.setCreatedAt(now);
        tpl.setUpdatedAt(now);
        templateMapper.insert(tpl);
    }
}
