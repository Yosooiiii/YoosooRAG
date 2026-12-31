package com.yosoo.rag.module.docstudio.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import com.yosoo.rag.module.rag.pipeline.DocumentOcrService;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 文档解析与合同组件自动拼装引擎
 * <p>
 * 支持上传 PDF / Word (.docx/.doc) / TXT / Markdown / 扫描件图片：
 * 1. 通过 Apache Tika + DocumentOcrService 提取完整文本；
 * 2. 优先调用大模型（DeepSeek / OpenAI 兼容）按 ContractBlock Schema 智能拆解为可编辑组件 + 自动参数化变量；
 * 3. 若大模型处于 Mock 模式、超时或返回非规范 JSON，自动无缝降级至高准确度规则引擎拆解，确保 100% 可用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContractDocAiParserService {

    private static final Pattern CLAUSE_HEADER_PATTERN = Pattern.compile(
            "^(第[一二三四五六七八九十百\\d]+条[\\s、：:]*.*|[一二三四五六七八九十]+、[\\s]*.*|\\d+[、.．]\\s*[^\\d].*)$"
    );
    private static final Pattern SUB_ITEM_PATTERN = Pattern.compile("^\\d+\\.\\d+(?:\\.\\d+)?[\\s、：:].*");
    private static final Set<String> TABLE_HEADER_KEYWORDS = Set.of(
            "序号", "产品名称", "商品名称", "品名", "规格型号", "品牌规格", "型号", "规格",
            "计量单位", "单位", "数量", "合同单价", "暂定单价", "单价", "含税单价",
            "含税金额", "金额", "小计", "备注", "交货期", "交货地点", "税率",
            "项目", "阶段", "比例", "触发条件", "结算金额", "附件名称", "要求", "说明"
    );

    private final DocumentOcrService documentOcrService;
    private final PdfPhysicalLayoutExtractor pdfPhysicalLayoutExtractor;
    private final LlmProviderService llmProviderService;
    private final YosooProperties properties;
    private final ObjectMapper objectMapper;
    private final AuditLogService auditLogService;

    public Map<String, Object> parseDocumentToContractBlocks(MultipartFile file, boolean parameterize, LoginUser user) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "请先上传 PDF 或 Word 合同文档");
        }
        String filename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "contract.pdf";
        String ext = resolveExtension(filename);
        if (!List.of("pdf", "docx", "doc", "txt", "md", "png", "jpg", "jpeg").contains(ext)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "暂不支持 ." + ext + " 格式，请上传 PDF、Word (.docx/.doc)、TXT、Markdown 或图片");
        }

        long t0 = System.currentTimeMillis();
        String rawText;
        try {
            rawText = extractText(file.getBytes(), filename, ext);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "读取上传文档失败: " + ex.getMessage());
        }

        if (!StringUtils.hasText(rawText) || rawText.trim().length() < 10) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "未能从文档中提取到有效合同文本，请确认文件未加密或文字清晰可读");
        }

        String normalizedText = rawText.replace("\r\n", "\n").replace("\r", "\n").trim();
        Map<String, Object> parsed = null;
        String engine = "RULE_ENGINE";

        if (!properties.getAi().isMockEnabled()) {
            parsed = tryParseWithLlm(normalizedText, filename, parameterize);
            if (parsed != null) {
                engine = "AI_LLM";
            }
        }
        if (parsed == null) {
            parsed = parseWithRuleEngine(normalizedText, filename, parameterize);
        }

        normalizeBlocks(parsed);
        parsed.put("engine", engine);
        parsed.put("sourceFilename", filename);
        parsed.put("extractedCharCount", normalizedText.length());
        parsed.put("extractedPreview", normalizedText.length() > 600
                ? normalizedText.substring(0, 600) + "..."
                : normalizedText);
        parsed.put("costMs", System.currentTimeMillis() - t0);

        int blkCount = parsed.get("blocks") instanceof List<?> l ? l.size() : 0;
        auditLogService.record(user, "CONTRACT_STUDIO", "AI_PARSE_DOC", filename,
                String.format("AI 解析文档拼装合同组件 [%s] -> %d 个组件 (%s)", filename, blkCount, engine));
        return parsed;
    }

    private String extractText(byte[] bytes, String filename, String ext) {
        if ("txt".equals(ext) || "md".equals(ext)) {
            return new String(bytes, StandardCharsets.UTF_8).trim();
        }
        if ("docx".equals(ext)) {
            String structured = tryExtractStructuredDocx(bytes);
            if (StringUtils.hasText(structured)) {
                return structured;
            }
        }
        if ("pdf".equals(ext)) {
            String structuredPdf = pdfPhysicalLayoutExtractor.extractStructuredPdf(bytes);
            if (StringUtils.hasText(structuredPdf) && structuredPdf.replaceAll("\\s+", "").length() >= 20) {
                return structuredPdf;
            }
        }
        if (documentOcrService.isImageExtension(ext)) {
            return documentOcrService.extractAndCleanText(bytes, filename);
        }
        try {
            ByteArrayResource resource = new ByteArrayResource(bytes) {
                @Override
                public String getFilename() {
                    return filename;
                }
            };
            TikaDocumentReader reader = new TikaDocumentReader(resource);
            String extracted = reader.get().stream()
                    .map(Document::getText)
                    .filter(StringUtils::hasText)
                    .reduce("", (a, b) -> a + "\n" + b)
                    .trim();

            if ("pdf".equals(ext) && extracted.replaceAll("\\s+", "").length() < 20) {
                log.info("PDF 文本层为空，自动回退 OCR 识别: {}", filename);
                String ocrText = documentOcrService.extractAndCleanText(bytes, filename);
                if (StringUtils.hasText(ocrText)) {
                    return ocrText;
                }
            }
            return extracted;
        } catch (Exception ex) {
            log.error("Tika 解析合同文档失败: {}", filename, ex);
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文档解析失败: " + ex.getMessage());
        }
    }

    /**
     * 使用 Apache POI 直接按文档物理顺序读取 Word (.docx) 的段落与原生表格，
     * 将每个表格编码为 [[TABLE_ROW]] cell1 || cell2 || ... 保留完整行列结构，彻底避免 Tika 扁平化丢表。
     */
    private String tryExtractStructuredDocx(byte[] bytes) {
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            StringBuilder sb = new StringBuilder();
            for (IBodyElement el : doc.getBodyElements()) {
                if (el instanceof XWPFParagraph p) {
                    String txt = p.getText();
                    if (StringUtils.hasText(txt)) {
                        sb.append(txt.trim()).append("\n");
                    }
                } else if (el instanceof XWPFTable tbl) {
                    sb.append("[[TABLE_START]]\n");
                    for (XWPFTableRow row : tbl.getRows()) {
                        List<String> cells = new ArrayList<>();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            String cellTxt = cell.getText() != null
                                    ? cell.getText().replaceAll("\\s+", " ").trim() : "";
                            int span = 1;
                            if (cell.getCTTc() != null && cell.getCTTc().getTcPr() != null
                                    && cell.getCTTc().getTcPr().getGridSpan() != null
                                    && cell.getCTTc().getTcPr().getGridSpan().getVal() != null) {
                                span = Math.max(1, cell.getCTTc().getTcPr().getGridSpan().getVal().intValue());
                            }
                            cells.add(span > 1 ? cellTxt + "##colspan=" + span : cellTxt);
                        }
                        if (cells.stream().anyMatch(StringUtils::hasText)) {
                            sb.append("[[TABLE_ROW]]").append(String.join(" || ", cells)).append("\n");
                        }
                    }
                    sb.append("[[TABLE_END]]\n");
                }
            }
            return sb.toString().trim();
        } catch (Exception ex) {
            log.warn("POI 原生解析 docx 表格失败，回退 Tika: {}", ex.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> tryParseWithLlm(String text, String filename, boolean parameterize) {
        try {
            ChatClient client = llmProviderService.buildChatClient(null, null, 0.15, 4000);
            String sample = text.length() > 11000 ? text.substring(0, 11000) : text;
            String varHint = parameterize
                    ? "请把文档中的具体动态数值（如合同编号、甲乙方/买卖方公司名、金额、单价、数量、日期、开户行、账号、产品名称、规格）抽成 {{英文驼峰变量}} 占位符，并在 variables 数组中保留原文档真实值作为 defaultValue。"
                    : "保留原文档文字内容，仅在明显需要填空的空白处使用 {{变量}}。";

            String prompt = """
                    你是资深企业法务与可视化低代码合同架构师。请将下面从 PDF/Word 提取的合同全文，智能拆解并拼装为严格符合以下 JSON Schema 的可视化合同组件数组。
                    %s

                    【可用组件 type 及字段规范】：
                    1. "header": {"type":"header","title":"合同主标题","subtitle":"副标题（可选）","align":"center"}
                    2. "trade_meta": {"type":"trade_meta","partyALabel":"卖方","partyAName":"{{sellerName}}","partyBLabel":"买方","partyBName":"{{buyerName}}","contractNo":"{{contractNo}}","signCity":"{{signCity}}","signDate":"{{signDate}}"}
                    3. "parties": {"type":"parties","partyALabel":"甲方","partyAName":"{{partyA}}","partyAContact":"授权代表：{{partyAContact}}","partyBLabel":"乙方","partyBName":"{{partyB}}","partyBContact":"授权代表：{{partyBContact}}"}
                    4. "trade_table": {"type":"trade_table","title":"产品明细表","tableHeaders":["产品名称","规格型号","单位","数量","单价","含税金额"],"tableCells":[["..."]],"totalAmount":"{{totalAmount}}"}
                    5. "amount_table": {"type":"amount_table","title":"合同价款与付款计划","totalAmount":"{{totalAmount}}","rows":[{"stage":"第一期","ratio":"30%","condition":"...","amount":"..."}]}
                    6. "underline_field": {"type":"underline_field","title":"标签名：","content":"下划线填空正文"}
                    7. "nested_clause": {"type":"nested_clause","title":"第八条 结算与点价规则","subItems":["8.1 ...","8.2 ..."]}
                    8. "clause": {"type":"clause","title":"第X条 条款标题","content":"条款正文"}
                    9. "nda_ip": {"type":"nda_ip","title":"保密与知识产权","content":"..."}
                    10. "dispute": {"type":"dispute","title":"违约责任与争议解决","content":"..."}
                    11. "trade_signature": {"type":"trade_signature","sellerName":"{{sellerName}}","sellerAddress":"{{sellerAddress}}","sellerBank":"{{sellerBank}}","sellerAccount":"{{sellerAccount}}","buyerName":"{{buyerName}}","buyerAddress":"{{buyerAddress}}","buyerBank":"{{buyerBank}}","buyerAccount":"{{buyerAccount}}","validFrom":"{{validFrom}}","validTo":"{{validTo}}"}
                    12. "signature": {"type":"signature","partyALabel":"甲方（盖章）","partyBLabel":"乙方（盖章）","signDate":"{{signDate}}"}

                    【严格输出要求】：
                    - 只输出纯 JSON 对象，不要包含 Markdown 代码块 ```json 或任何解释文字。
                    - 顶层结构必须为：
                      {
                        "name": "合同模板名称",
                        "category": "PURCHASE|TECH_DEV|SERVICE|NDA|LABOR 之一",
                        "description": "一句话说明该合同适用场景",
                        "blocks": [ ...按原文档顺序拼装的组件数组... ],
                        "variables": [ {"key":"contractNo","label":"合同编号","defaultValue":"原值","sourceType":"MANUAL"} ]
                      }

                    【源文件名】：%s
                    【提取的合同全文】：
                    %s
                    """.formatted(varHint, filename, sample);

            String rawResp = client.prompt().user(prompt).call().content();
            if (!StringUtils.hasText(rawResp)) {
                return null;
            }
            String jsonStr = extractJsonObject(rawResp);
            if (!StringUtils.hasText(jsonStr)) {
                return null;
            }
            Map<String, Object> parsed = objectMapper.readValue(jsonStr, new TypeReference<>() {});
            if (parsed.get("blocks") instanceof List<?> blks && !blks.isEmpty()) {
                return parsed;
            }
        } catch (Exception ex) {
            log.warn("LLM 解析合同文档失败，自动降级至智能规则引擎: {}", ex.getMessage());
        }
        return null;
    }

    /**
     * 高准确度规则引擎拆解：即使离线/Mock 模式，也能将任意 PDF/Word 合同拆解为结构化组件与变量。
     */
    private Map<String, Object> parseWithRuleEngine(String text, String filename, boolean parameterize) {
        String[] rawLines = text.split("\n");
        List<String> lines = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                lines.add(trimmed);
            }
        }

        // 1. 识别主标题与合同分类
        String title = filename.replaceFirst("\\.[^.]+$", "");
        int bodyStartIdx = 0;
        for (int i = 0; i < Math.min(5, lines.size()); i++) {
            String l = lines.get(i);
            if (l.length() <= 36 && (l.contains("合同") || l.contains("协议") || l.contains("承诺书") || l.contains("订单"))) {
                title = l.replaceAll("[《》]", "").trim();
                bodyStartIdx = i + 1;
                break;
            }
        }
        String category = detectCategory(title + "\n" + text.substring(0, Math.min(500, text.length())));
        boolean isTrade = text.contains("卖方") && text.contains("买方");

        // 2. 正则提取核心字段作为变量
        List<Map<String, Object>> variables = new ArrayList<>();
        String contractNo = extractField(text, "(?:合同编号|协议编号|编号)[：:\\s]+([A-Za-z0-9\\-_\\/]+)");
        String signCity = extractField(text, "(?:签订地点|签约地点)[：:\\s]+([^\\n\\s]{2,20})");
        String signDate = extractField(text, "(?:签订时间|签订日期|签署日期)[：:\\s]+([\\d年月日\\-./]{6,20})");
        String partyA = extractField(text, "(?:卖方|甲方|委托方)[（(]?[^：:）)]*[）)]?[：:\\s]+([^\\n]{2,40})");
        String partyB = extractField(text, "(?:买方|乙方|受托方)[（(]?[^：:）)]*[）)]?[：:\\s]+([^\\n]{2,40})");
        String totalAmount = extractField(text, "(?:总金额|合同总价|合同总额)[^\\d￥¥]{0,12}[￥¥]?\\s*([\\d,]+(?:\\.\\d{1,2})?)");
        String sellerBank = extractField(text, "开户银行[：:\\s]+([^\\n]{2,36})");
        String sellerAccount = extractField(text, "账号[：:\\s]+([\\d\\s\\-]{8,30})");

        addVarIfPresent(variables, "contractNo", "合同编号", contractNo, "MANUAL");
        addVarIfPresent(variables, isTrade ? "sellerName" : "partyA", isTrade ? "卖方名称" : "甲方名称", partyA, "MANUAL");
        addVarIfPresent(variables, isTrade ? "buyerName" : "partyB", isTrade ? "买方名称" : "乙方名称", partyB, "MANUAL");
        addVarIfPresent(variables, "signCity", "签订地点", signCity, "MANUAL");
        addVarIfPresent(variables, "signDate", "签订日期", signDate, "MANUAL");
        addVarIfPresent(variables, "totalAmount", "合同总金额", totalAmount, "MANUAL");
        if (isTrade) {
            addVarIfPresent(variables, "sellerBank", "卖方开户银行", sellerBank, "MANUAL");
            addVarIfPresent(variables, "sellerAccount", "卖方银行账号", sellerAccount, "MANUAL");
        }

        List<Map<String, Object>> blocks = new ArrayList<>();

        // 3. 拼装封面标题头
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("type", "header");
        header.put("title", title);
        header.put("subtitle", isTrade ? "" : ("合同编号：{{contractNo}}    签订日期：{{signDate}}"));
        header.put("align", "center");
        blocks.add(header);

        // 4. 拼装买卖方/甲乙方抬头块
        if (isTrade) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("type", "trade_meta");
            meta.put("partyALabel", "卖方");
            meta.put("partyAName", parameterize && !partyA.isEmpty() ? "{{sellerName}}" : (partyA.isEmpty() ? "{{sellerName}}" : partyA));
            meta.put("partyBLabel", "买方");
            meta.put("partyBName", parameterize && !partyB.isEmpty() ? "{{buyerName}}" : (partyB.isEmpty() ? "{{buyerName}}" : partyB));
            meta.put("contractNo", "{{contractNo}}");
            meta.put("signCity", "{{signCity}}");
            meta.put("signDate", "{{signDate}}");
            blocks.add(meta);
        } else {
            Map<String, Object> parties = new LinkedHashMap<>();
            parties.put("type", "parties");
            parties.put("partyALabel", "甲方");
            parties.put("partyAName", parameterize && !partyA.isEmpty() ? "{{partyA}}" : (partyA.isEmpty() ? "{{partyA}}" : partyA));
            parties.put("partyAContact", "授权代表：{{partyAContact}}");
            parties.put("partyBLabel", "乙方");
            parties.put("partyBName", parameterize && !partyB.isEmpty() ? "{{partyB}}" : (partyB.isEmpty() ? "{{partyB}}" : partyB));
            parties.put("partyBContact", "授权代表：{{partyBContact}}");
            blocks.add(parties);
        }

        // 5. 智能分段拆解条款与原生/扁平表格（识别结构化表格、标准条款、多级子条款、保密条款、争议解决）
        String currentTitle = null;
        StringBuilder currentBody = new StringBuilder();
        List<String> currentSubItems = new ArrayList<>();
        int clauseCount = 0;
        boolean parsedAnyTable = false;

        for (int i = bodyStartIdx; i < lines.size(); i++) {
            String line = lines.get(i);

            // 5a. 原生 Word (.docx) POI 提取的精确表格块
            if ("[[TABLE_START]]".equals(line)) {
                List<List<String>> rawTableRows = new ArrayList<>();
                while (i + 1 < lines.size() && !"[[TABLE_END]]".equals(lines.get(i + 1))) {
                    i++;
                    String rowLine = lines.get(i);
                    if (rowLine.startsWith("[[TABLE_ROW]]")) {
                        String payload = rowLine.substring("[[TABLE_ROW]]".length());
                        String[] parts = payload.split("\\s*\\|\\|\\s*", -1);
                        List<String> r = new ArrayList<>();
                        for (String p : parts) r.add(p.trim());
                        rawTableRows.add(r);
                    }
                }
                if (i + 1 < lines.size() && "[[TABLE_END]]".equals(lines.get(i + 1))) i++;
                // 过滤掉末尾买卖双方签章表（由末尾 trade_signature 专门渲染）
                if (!rawTableRows.isEmpty() && !isSignatureTable(rawTableRows)) {
                    String tblTitle = (currentTitle != null && currentBody.isEmpty() && currentSubItems.isEmpty())
                            ? currentTitle : "";
                    if (StringUtils.hasText(tblTitle)) {
                        currentTitle = null;
                    } else {
                        flushClauseBlock(blocks, currentTitle, currentBody, currentSubItems);
                        currentTitle = null;
                        currentBody.setLength(0);
                        currentSubItems.clear();
                    }
                    blocks.add(buildTableBlockFromRows(tblTitle, rawTableRows));
                    parsedAnyTable = true;
                }
                continue;
            }

            // 跳过已在抬头/签章中处理的杂项行
            if (line.startsWith("卖方") && line.length() < 40 && i < bodyStartIdx + 6) continue;
            if (line.startsWith("买方") && line.length() < 40 && i < bodyStartIdx + 6) continue;
            if (line.startsWith("合同编号") || line.startsWith("签订地点") || line.startsWith("签订时间")) continue;
            if (line.contains("开户银行") || line.contains("法定代表人") || line.contains("邮政编码")) continue;

            if (SUB_ITEM_PATTERN.matcher(line).matches()) {
                currentSubItems.add(parameterizeText(line, parameterize, contractNo, partyA, partyB, totalAmount, isTrade));
            } else if (CLAUSE_HEADER_PATTERN.matcher(line).matches() && line.length() <= 60) {
                if (flushClauseBlock(blocks, currentTitle, currentBody, currentSubItems)) {
                    parsedAnyTable = true;
                }
                currentTitle = line;
                currentBody.setLength(0);
                currentSubItems.clear();
                clauseCount++;
                if (clauseCount >= 26) break;
            } else {
                String processed = parameterizeText(line, parameterize, contractNo, partyA, partyB, totalAmount, isTrade);
                if (currentTitle == null) {
                    currentTitle = "合同前言与总则";
                }
                if (!currentBody.isEmpty()) currentBody.append("\n");
                currentBody.append(processed);
            }
        }
        if (flushClauseBlock(blocks, currentTitle, currentBody, currentSubItems)) {
            parsedAnyTable = true;
        }

        // 若文档含金额关键词且未识别出任何明细表，补充标准付款金额表
        if (!parsedAnyTable && (!totalAmount.isEmpty() || text.contains("付款方式") || text.contains("合同价款"))) {
            Map<String, Object> amtTbl = new LinkedHashMap<>();
            amtTbl.put("type", "amount_table");
            amtTbl.put("title", "合同价款与付款计划");
            amtTbl.put("totalAmount", "{{totalAmount}}");
            amtTbl.put("rows", List.of(
                    Map.of("stage", "首期款", "ratio", "30%", "condition", "合同生效后 5 个工作日内", "amount", "按比例结算"),
                    Map.of("stage", "验收尾款", "ratio", "70%", "condition", "交付验收合格并开票后", "amount", "按比例结算")
            ));
            blocks.add(amtTbl);
        }

        // 7. 末尾自动拼装签章块
        if (isTrade || text.contains("开户银行")) {
            Map<String, Object> sig = new LinkedHashMap<>();
            sig.put("type", "trade_signature");
            sig.put("sellerName", "{{sellerName}}");
            sig.put("sellerAddress", "{{sellerAddress}}");
            sig.put("sellerBank", "{{sellerBank}}");
            sig.put("sellerAccount", "{{sellerAccount}}");
            sig.put("buyerName", "{{buyerName}}");
            sig.put("buyerAddress", "{{buyerAddress}}");
            sig.put("buyerBank", "{{buyerBank}}");
            sig.put("buyerAccount", "{{buyerAccount}}");
            sig.put("validFrom", "{{signDate}}");
            sig.put("validTo", "{{validTo}}");
            blocks.add(sig);
        } else {
            Map<String, Object> sig = new LinkedHashMap<>();
            sig.put("type", "signature");
            sig.put("partyALabel", "甲方（盖章）");
            sig.put("partyBLabel", "乙方（盖章）");
            sig.put("signDate", "{{signDate}}");
            blocks.add(sig);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", title);
        result.put("category", category);
        result.put("description", "由文档「" + filename + "」AI 自动解析拆解生成");
        result.put("blocks", blocks);
        result.put("variables", variables);
        return result;
    }

    /**
     * 将当前累积的章节写入 blocks；若检测到正文为 PDF/Tika 扁平化后的表格（每行一个单元格），
     * 自动重构为真正的 trade_table / custom_table 表格组件。
     *
     * @return 是否生成了表格组件
     */
    private boolean flushClauseBlock(List<Map<String, Object>> blocks, String title,
                                     StringBuilder body, List<String> subItems) {
        if (!StringUtils.hasText(title) && body.isEmpty() && subItems.isEmpty()) return false;
        String safeTitle = StringUtils.hasText(title) ? title : "合同条款";
        if (!subItems.isEmpty()) {
            Map<String, Object> blk = new LinkedHashMap<>();
            blk.put("type", "nested_clause");
            blk.put("title", safeTitle);
            List<String> items = new ArrayList<>();
            if (!body.isEmpty()) items.add(body.toString());
            items.addAll(subItems);
            blk.put("subItems", items);
            blocks.add(blk);
            return false;
        }
        String content = body.toString().trim();

        // 优先尝试将逐行单元格文本重构为真实表格组件（解决 PDF/Tika 表格变纯文字问题）
        Map<String, Object> reconstructedTable = tryReconstructFlatTable(safeTitle, content);
        if (reconstructedTable != null) {
            blocks.add(reconstructedTable);
            return true;
        }

        if (content.isEmpty() && safeTitle.contains("：")) {
            int idx = safeTitle.indexOf("：");
            Map<String, Object> ul = new LinkedHashMap<>();
            ul.put("type", "underline_field");
            ul.put("title", safeTitle.substring(0, idx + 1));
            ul.put("content", safeTitle.substring(idx + 1).trim());
            blocks.add(ul);
            return false;
        }
        if (content.isEmpty()) {
            // 仅章节大标题（如“第一条 产品名称、数量、价款及交(提)货时间”），渲染为独立标题而非“详见原文档约定”
            Map<String, Object> heading = new LinkedHashMap<>();
            heading.put("type", "heading");
            heading.put("title", safeTitle);
            heading.put("level", "h3");
            blocks.add(heading);
            return false;
        }
        Map<String, Object> blk = new LinkedHashMap<>();
        String type = "clause";
        if (safeTitle.contains("保密") || safeTitle.contains("知识产权")) type = "nda_ip";
        else if (safeTitle.contains("违约") || safeTitle.contains("争议") || safeTitle.contains("管辖")) type = "dispute";
        blk.put("type", type);
        blk.put("title", safeTitle);
        blk.put("content", content);
        blocks.add(blk);
        return false;
    }

    private boolean isSignatureTable(List<List<String>> rows) {
        String joined = rows.stream().flatMap(List::stream).reduce("", (a, b) -> a + " " + b);
        return (joined.contains("开户银行") || joined.contains("法定代表人")) && joined.contains("卖") && joined.contains("买");
    }

    private Map<String, Object> buildTableBlockFromRows(String title, List<List<String>> rawRows) {
        // 检查是否存在非合计行的跨列合并单元格（##colspan=N）；若有，直接升级为 rich_grid_table 完整保留合并结构！
        boolean hasComplexMerge = false;
        for (int r = 0; r < rawRows.size(); r++) {
            List<String> row = rawRows.get(r);
            String firstClean = stripColspan(row.isEmpty() ? "" : row.getFirst());
            boolean isSummaryRow = r == rawRows.size() - 1 && (firstClean.contains("总金额") || firstClean.contains("合计"));
            if (!isSummaryRow) {
                for (String cell : row) {
                    if (parseColspan(cell) > 1) {
                        hasComplexMerge = true;
                        break;
                    }
                }
            }
        }

        if (hasComplexMerge) {
            List<List<Map<String, Object>>> gridRows = new ArrayList<>();
            for (int r = 0; r < rawRows.size(); r++) {
                List<Map<String, Object>> gRow = new ArrayList<>();
                for (String rawCell : rawRows.get(r)) {
                    Map<String, Object> cellMap = new LinkedHashMap<>();
                    cellMap.put("text", stripColspan(rawCell));
                    cellMap.put("colspan", parseColspan(rawCell));
                    cellMap.put("align", "center");
                    cellMap.put("bold", r == 0);
                    gRow.add(cellMap);
                }
                gridRows.add(gRow);
            }
            Map<String, Object> richTbl = new LinkedHashMap<>();
            richTbl.put("type", "rich_grid_table");
            if (StringUtils.hasText(title)) richTbl.put("title", title);
            richTbl.put("gridRows", gridRows);
            return richTbl;
        }

        List<String> headers = rawRows.getFirst().stream().map(this::stripColspan).toList();
        List<List<String>> dataRows = new ArrayList<>();
        String totalAmt = "";
        for (int i = 1; i < rawRows.size(); i++) {
            List<String> row = rawRows.get(i);
            String firstCell = row.isEmpty() ? "" : stripColspan(row.getFirst());
            if (firstCell.contains("总金额") || firstCell.contains("合计")) {
                for (int c = 1; c < row.size(); c++) {
                    String cleaned = stripColspan(row.get(c));
                    if (StringUtils.hasText(cleaned)) {
                        totalAmt = cleaned;
                        break;
                    }
                }
            } else {
                List<String> normalized = new ArrayList<>();
                for (int c = 0; c < headers.size(); c++) {
                    normalized.add(c < row.size() ? stripColspan(row.get(c)) : "");
                }
                dataRows.add(normalized);
            }
        }
        Map<String, Object> tbl = new LinkedHashMap<>();
        tbl.put("type", StringUtils.hasText(totalAmt) ? "trade_table" : "custom_table");
        if (StringUtils.hasText(title)) tbl.put("title", title);
        tbl.put("tableHeaders", headers);
        tbl.put("tableCells", dataRows.isEmpty() ? List.of(headers.stream().map(h -> "").toList()) : dataRows);
        if (StringUtils.hasText(totalAmt)) tbl.put("totalAmount", totalAmt);
        return tbl;
    }

    private int parseColspan(String raw) {
        if (raw == null) return 1;
        int idx = raw.lastIndexOf("##colspan=");
        if (idx < 0) return 1;
        try {
            return Math.max(1, Integer.parseInt(raw.substring(idx + "##colspan=".length()).trim()));
        } catch (NumberFormatException ex) {
            return 1;
        }
    }

    private String stripColspan(String raw) {
        if (raw == null) return "";
        int idx = raw.lastIndexOf("##colspan=");
        return (idx >= 0 ? raw.substring(0, idx) : raw).trim();
    }

    /**
     * 智能还原被 PDF/Tika 拍平为“一行一格”的表格文本，例如：
     * 产品名称 / 规格型号 / 计量单位 / 数量 / 合同单价 / 金额 / 备注 / 铝锭 / （重熔用铝锭） / 铝锭.AL99.70 / 吨 / 700 / 18500 / / / / 总金额（人民币） / /
     */
    private Map<String, Object> tryReconstructFlatTable(String title, String content) {
        if (!StringUtils.hasText(content)) return null;
        String[] split = content.split("\n");
        List<String> rawLines = new ArrayList<>();
        for (String s : split) {
            String t = s.trim();
            if (!t.isEmpty()) rawLines.add(t);
        }
        if (rawLines.size() < 4) return null;

        // 1. 识别连续表头列数
        List<String> headers = new ArrayList<>();
        int idx = 0;
        while (idx < rawLines.size() && idx < 12 && isTableHeaderCell(rawLines.get(idx))) {
            headers.add(rawLines.get(idx));
            idx++;
        }
        if (headers.size() < 2) return null;

        // 2. 合并单元格内折行的括号补充说明（如“铝锭” + “（重熔用铝锭）” -> “铝锭（重熔用铝锭）”）
        List<String> valueCells = new ArrayList<>();
        String totalAmt = "";
        for (int i = idx; i < rawLines.size(); i++) {
            String cur = rawLines.get(i);
            if (cur.contains("总金额") || cur.equals("合计") || cur.startsWith("合计（") || cur.startsWith("合计(")) {
                if (i + 1 < rawLines.size()) {
                    totalAmt = rawLines.get(i + 1).trim();
                } else {
                    totalAmt = "/";
                }
                break;
            }
            if ((cur.startsWith("（") || cur.startsWith("(")) && !valueCells.isEmpty()) {
                int last = valueCells.size() - 1;
                valueCells.set(last, valueCells.get(last) + cur);
            } else {
                valueCells.add(cur);
            }
        }
        if (valueCells.isEmpty()) return null;

        int cols = headers.size();
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < valueCells.size(); i += cols) {
            List<String> row = new ArrayList<>();
            for (int c = 0; c < cols; c++) {
                row.add(i + c < valueCells.size() ? valueCells.get(i + c) : "");
            }
            rows.add(row);
        }

        Map<String, Object> tbl = new LinkedHashMap<>();
        tbl.put("type", StringUtils.hasText(totalAmt) ? "trade_table" : "custom_table");
        tbl.put("title", title);
        tbl.put("tableHeaders", headers);
        tbl.put("tableCells", rows);
        if (StringUtils.hasText(totalAmt)) {
            tbl.put("totalAmount", totalAmt);
        }
        return tbl;
    }

    private boolean isTableHeaderCell(String line) {
        if (line.length() > 14) return false;
        if (TABLE_HEADER_KEYWORDS.contains(line)) return true;
        for (String kw : TABLE_HEADER_KEYWORDS) {
            if (line.contains(kw) && line.length() <= 10) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private void normalizeBlocks(Map<String, Object> parsed) {
        if (!(parsed.get("blocks") instanceof List<?> list)) {
            parsed.put("blocks", new ArrayList<>());
            return;
        }
        int seq = 1;
        for (Object item : list) {
            if (item instanceof Map<?, ?> rawMap) {
                Map<String, Object> m = (Map<String, Object>) rawMap;
                if (!m.containsKey("id") || !StringUtils.hasText(String.valueOf(m.get("id")))) {
                    m.put("id", "blk_ai_" + seq++ + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 6));
                }
                if (!(m.get("style") instanceof Map<?, ?>)) {
                    Map<String, Object> st = new LinkedHashMap<>();
                    st.put("keepTogether", true);
                    m.put("style", st);
                }
            }
        }
        if (!(parsed.get("variables") instanceof List<?>)) {
            parsed.put("variables", new ArrayList<>());
        }
    }

    private String parameterizeText(String line, boolean parameterize, String contractNo,
                                    String partyA, String partyB, String totalAmount, boolean isTrade) {
        if (!parameterize) return line;
        String out = line;
        if (StringUtils.hasText(contractNo) && contractNo.length() >= 4) {
            out = out.replace(contractNo, "{{contractNo}}");
        }
        if (StringUtils.hasText(partyA) && partyA.length() >= 4) {
            out = out.replace(partyA, isTrade ? "{{sellerName}}" : "{{partyA}}");
        }
        if (StringUtils.hasText(partyB) && partyB.length() >= 4) {
            out = out.replace(partyB, isTrade ? "{{buyerName}}" : "{{partyB}}");
        }
        if (StringUtils.hasText(totalAmount) && totalAmount.length() >= 3) {
            out = out.replace(totalAmount, "{{totalAmount}}");
        }
        return out;
    }

    private void addVarIfPresent(List<Map<String, Object>> vars, String key, String label, String val, String sourceType) {
        if (vars.stream().anyMatch(v -> key.equals(v.get("key")))) return;
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("key", key);
        v.put("label", label);
        v.put("defaultValue", val != null ? val : "");
        v.put("sourceType", sourceType);
        vars.add(v);
    }

    private String extractField(String text, String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        if (m.find() && m.groupCount() >= 1) {
            return m.group(1).trim();
        }
        return "";
    }

    private String detectCategory(String sample) {
        if (sample.contains("买卖") || sample.contains("采购") || sample.contains("点价") || sample.contains("供货")) return "PURCHASE";
        if (sample.contains("开发") || sample.contains("软件") || sample.contains("技术")) return "TECH_DEV";
        if (sample.contains("保密") || sample.contains("竞业")) return "NDA";
        if (sample.contains("劳动") || sample.contains("聘用") || sample.contains("劳务")) return "LABOR";
        return "SERVICE";
    }

    private String extractJsonObject(String raw) {
        String s = raw.trim();
        if (s.startsWith("```")) {
            int firstNl = s.indexOf('\n');
            if (firstNl > 0) s = s.substring(firstNl + 1);
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3);
            s = s.trim();
        }
        int start = s.indexOf('{');
        int end = s.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return s.substring(start, end + 1);
        }
        return null;
    }

    private String resolveExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot >= 0 ? filename.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }
}
