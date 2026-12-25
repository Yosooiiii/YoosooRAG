package com.yosoo.rag.module.docstudio.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import com.yosoo.rag.module.docstudio.dto.ComplianceReviewRequest;
import com.yosoo.rag.module.docstudio.dto.DraftGenerateRequest;
import com.yosoo.rag.module.docstudio.dto.DraftSaveRequest;
import com.yosoo.rag.module.docstudio.dto.PublishToKbRequest;
import com.yosoo.rag.module.docstudio.entity.AiDocDraft;
import com.yosoo.rag.module.docstudio.mapper.AiDocDraftMapper;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.service.KnowledgeDocService;
import com.yosoo.rag.module.rag.service.RagChatService;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocStudioService {

    private static final Set<String> VALID_DOC_TYPES = Set.of("NOTICE", "REPORT", "POLICY", "CONTRACT");

    private static final String GENERATE_SYSTEM_PROMPT = """
            你是企业资深公文与制度起草专家。请严格依据提供的企业现行制度上下文，使用规范的中文公文与企业文档格式，
            直接输出结构清晰、条款严谨的 Markdown 正文（包含标题、核心章节、执行要求及落款/生效说明），不要输出多余解释。
            """;

    private static final String REVIEW_SYSTEM_PROMPT = """
            你是企业法务与内控合规审查专家。请对照提供的企业现行制度条款，对用户提交的文档草稿进行逐项合规审查，
            严格按以下 Markdown 结构输出审查报告：
            ## 合规审查结论
            ## 冲突条款
            ## 资金与法务风险点
            ## 修订建议
            每个板块需条理清晰、引用命中的制度标题并给出可落地修改方案。
            """;

    private final AiDocDraftMapper draftMapper;
    private final RagChatService ragChatService;
    private final KnowledgeDocService knowledgeDocService;
    private final AuditLogService auditLogService;
    private final YosooProperties properties;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;
    private final ObjectProvider<LlmProviderService> llmProviderServiceProvider;

    public List<AiDocDraft> listDrafts(LoginUser user) {
        LambdaQueryWrapper<AiDocDraft> wrapper = new LambdaQueryWrapper<AiDocDraft>()
                .orderByDesc(AiDocDraft::getUpdatedAt, AiDocDraft::getId);
        if (!user.isAdmin()) {
            wrapper.eq(AiDocDraft::getAuthorId, user.getUserId());
        }
        return draftMapper.selectList(wrapper);
    }

    @Transactional(rollbackFor = Exception.class)
    public AiDocDraft generateDraft(DraftGenerateRequest req, LoginUser user) {
        long startMs = System.currentTimeMillis();
        String docType = normalizeDocType(req.getDocType());
        String requirements = req.getRequirements().trim();
        String title = resolveTitle(req.getTitle(), docType, requirements);

        String ragQuery = truncate(title + " " + docTypeLabel(docType) + " " + requirements, 300);
        List<RagCitation> citations = ragChatService.retrieveAuthorizedCitations(ragQuery, user);
        String content = generateContent(title, docType, requirements, citations, user);

        LocalDateTime now = LocalDateTime.now();
        AiDocDraft draft = new AiDocDraft();
        draft.setTitle(title);
        draft.setDocType(docType);
        draft.setPrompt(requirements);
        draft.setContent(content);
        draft.setStatus("DRAFT");
        draft.setAuthorId(user.getUserId());
        draft.setDeptId(user.getDeptId());
        draft.setCreatedAt(now);
        draft.setUpdatedAt(now);
        draftMapper.insert(draft);
        ragChatService.logAiQuery(user, "DOC_DRAFT", title + " " + requirements, content, citations, startMs, "SUCCESS", null);

        auditLogService.record(user, "DOC_STUDIO", "AI_GENERATE", String.valueOf(draft.getId()),
                String.format("AI 起草%s《%s》(命中制度 %d 条)", docTypeLabel(docType), title, citations.size()));
        return draft;
    }

    @Transactional(rollbackFor = Exception.class)
    public AiDocDraft saveDraft(Long id, DraftSaveRequest req, LoginUser user) {
        LocalDateTime now = LocalDateTime.now();
        if (id == null) {
            AiDocDraft draft = new AiDocDraft();
            draft.setTitle(req.getTitle().trim());
            draft.setDocType(normalizeDocType(req.getDocType()));
            draft.setContent(req.getContent());
            draft.setStatus("DRAFT");
            draft.setAuthorId(user.getUserId());
            draft.setDeptId(user.getDeptId());
            draft.setCreatedAt(now);
            draft.setUpdatedAt(now);
            draftMapper.insert(draft);

            auditLogService.record(user, "DOC_STUDIO", "CREATE_DRAFT", String.valueOf(draft.getId()),
                    "新建公文草稿《" + draft.getTitle() + "》");
            return draft;
        }

        AiDocDraft existing = requireOwnedDraft(id, user);
        existing.setTitle(req.getTitle().trim());
        if (StringUtils.hasText(req.getDocType())) {
            existing.setDocType(normalizeDocType(req.getDocType()));
        }
        existing.setContent(req.getContent());
        existing.setUpdatedAt(now);
        draftMapper.updateById(existing);

        auditLogService.record(user, "DOC_STUDIO", "UPDATE_DRAFT", String.valueOf(id),
                "保存公文草稿《" + existing.getTitle() + "》");
        return existing;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDraft(Long id, LoginUser user) {
        AiDocDraft existing = requireOwnedDraft(id, user);
        draftMapper.deleteById(id);
        auditLogService.record(user, "DOC_STUDIO", "DELETE_DRAFT", String.valueOf(id),
                "删除公文草稿《" + existing.getTitle() + "》");
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reviewCompliance(ComplianceReviewRequest req, LoginUser user) {
        long startMs = System.currentTimeMillis();
        AiDocDraft draft = req.getDraftId() != null ? requireOwnedDraft(req.getDraftId(), user) : null;
        String rawContent = StringUtils.hasText(req.getContent()) ? req.getContent()
                : (draft != null ? draft.getContent() : null);
        if (!StringUtils.hasText(rawContent)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "待审文档内容不能为空");
        }
        String content = rawContent.trim();
        List<RagCitation> citations = ragChatService.retrieveAuthorizedCitations(truncate(content, 300), user);
        String report = buildComplianceReport(content, citations);
        ragChatService.logAiQuery(user, "DOC_REVIEW", truncate(content, 300), report, citations, startMs, "SUCCESS", null);

        if (draft != null) {
            draft.setComplianceReport(report);
            draft.setUpdatedAt(LocalDateTime.now());
            draftMapper.updateById(draft);
        }

        auditLogService.record(user, "DOC_STUDIO", "COMPLIANCE_REVIEW",
                draft != null ? String.valueOf(draft.getId()) : "ADHOC",
                String.format("执行 AI 合规审查 (字数=%d, 命中制度=%d)", content.length(), citations.size()));
        return Map.of("report", report, "citations", citations);
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeDoc publishToKnowledgeBase(Long draftId, PublishToKbRequest req, LoginUser user) {
        AiDocDraft draft = requireOwnedDraft(draftId, user);
        if (!StringUtils.hasText(draft.getContent())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "草稿正文为空，无法发布到知识库");
        }

        Long categoryId = req != null ? req.getCategoryId() : null;
        String visibility = (req != null && StringUtils.hasText(req.getVisibility())) ? req.getVisibility() : "PUBLIC";
        String securityLvl = (req != null && StringUtils.hasText(req.getSecurityLvl())) ? req.getSecurityLvl() : "INTERNAL";

        KnowledgeDoc doc = knowledgeDocService.createMarkdownDoc(
                draft.getTitle(), draft.getContent(), categoryId, visibility, securityLvl, null, null, user
        );

        draft.setStatus("PUBLISHED_TO_KB");
        draft.setPublishedDocId(doc.getId());
        draft.setUpdatedAt(LocalDateTime.now());
        draftMapper.updateById(draft);

        auditLogService.record(user, "DOC_STUDIO", "PUBLISH_TO_KB", String.valueOf(draftId),
                String.format("将草稿《%s》发布为知识库文档 #%d", draft.getTitle(), doc.getId()));
        return doc;
    }

    private ChatClient resolveChatClient() {
        LlmProviderService providerSvc = llmProviderServiceProvider.getIfAvailable();
        if (providerSvc != null) {
            return providerSvc.buildChatClient(null, null, null, null);
        }
        ChatClient.Builder builder = chatClientBuilderProvider.getIfAvailable();
        return builder != null ? builder.build() : null;
    }

    private String generateContent(String title, String docType, String requirements,
                                   List<RagCitation> citations, LoginUser user) {
        if (!properties.getAi().isMockEnabled()) {
            try {
                ChatClient chatClient = resolveChatClient();
                if (chatClient != null) {
                    String userPrompt = """
                            【公文类型】%s（%s）
                            【拟定标题】%s
                            【起草人】%s
                            【起草要求】
                            %s

                            【参考企业现行制度】
                            %s
                            """.formatted(
                            docTypeLabel(docType), docType, title,
                            user.getNickname(), requirements, formatCitationsContext(citations)
                    );
                    String generated = chatClient
                            .prompt()
                            .system(GENERATE_SYSTEM_PROMPT)
                            .user(userPrompt)
                            .call()
                            .content();
                    if (StringUtils.hasText(generated)) {
                        return generated.trim();
                    }
                }
            } catch (Exception ex) {
                log.warn("LLM 公文起草调用失败，降级使用模板生成: {}", ex.getMessage());
            }
        }
        return buildFallbackDraft(title, docType, requirements, citations, user);
    }

    private String buildComplianceReport(String content, List<RagCitation> citations) {
        if (!properties.getAi().isMockEnabled()) {
            try {
                ChatClient chatClient = resolveChatClient();
                if (chatClient != null) {
                    String userPrompt = """
                            【参考企业现行制度】
                            %s

                            【待审文档正文】
                            %s
                            """.formatted(formatCitationsContext(citations), content);
                    String report = chatClient
                            .prompt()
                            .system(REVIEW_SYSTEM_PROMPT)
                            .user(userPrompt)
                            .call()
                            .content();
                    if (StringUtils.hasText(report)) {
                        return report.trim();
                    }
                }
            } catch (Exception ex) {
                log.warn("LLM 合规审查调用失败，降级生成规则审查报告: {}", ex.getMessage());
            }
        }
        return buildFallbackReview(content, citations);
    }

    private String buildFallbackDraft(String title, String docType, String requirements,
                                      List<RagCitation> citations, LoginUser user) {
        String refs = citations.isEmpty()
                ? "- 结合公司现行综合管理及财务内控规范执行"
                : citations.stream()
                .map(c -> String.format("- 《%s》：%s", c.getTitle(), truncate(c.getSnippet(), 120)))
                .collect(Collectors.joining("\n"));
        return """
                # %s

                > 文档类型：%s | 拟稿人：%s | 日期：%s

                ## 一、背景与目的
                为贯彻执行公司管理要求，围绕“%s”事项，结合企业现行规章制度制定本文件，以规范执行流程、明确权责边界。

                ## 二、主要内容与执行标准
                1. **适用范围**：公司全体相关部门及经办人员均应严格遵照本文件执行。
                2. **核心要求**：%s
                3. **审批与留痕**：涉及预算支出、对外承诺或跨部门协同事项，须通过 OA 系统完成分级审批并留存凭证。

                ## 三、依据制度
                %s

                ## 四、附则
                本文件自发布之日起执行，由拟稿部门负责解释与修订。
                """.formatted(title, docTypeLabel(docType), user.getNickname(), LocalDate.now(), requirements, requirements, refs);
    }

    private String buildFallbackReview(String content, List<RagCitation> citations) {
        String matchedRules = citations.isEmpty()
                ? "- 当前权限范围内未检索到直接关联的企业制度条款，建议补充人工复核。"
                : citations.stream()
                .map(c -> String.format("- 《%s》（相关度 %.2f）：%s", c.getTitle(), c.getScore(), truncate(c.getSnippet(), 100)))
                .collect(Collectors.joining("\n"));
        boolean mentionsMoney = content.contains("元") || content.contains("万") || content.contains("预算") || content.contains("付款");
        String riskNote = mentionsMoney
                ? "- 正文涉及资金/预算或付款表述，请核验是否超出大额审批阈值及是否具备两家以上供应商比价/财务复核条款。"
                : "- 未发现明显大额资金承诺表述，仍需核对违约责任、保密条款及签批权限边界。";
        return """
                ## 合规审查结论
                已完成基于企业知识库的初步合规校验（共匹配参考制度 %d 条），建议在正式印发前逐项确认以下要点。

                ## 冲突条款
                %s

                ## 资金与法务风险点
                %s
                - 请确认文件生效日期、解释权归属及与历史同类制度的废止衔接关系。

                ## 修订建议
                1. 在正文“执行依据”章节明确列出所引用的公司现行制度全称与条款编号。
                2. 对涉及费用标准、审批权限或对外签约的条款，补充 OA 审批前置条件与财务/法务复核节点。
                3. 完善责任主体、违规处理方式及生效时间，避免条款表述含糊。
                """.formatted(citations.size(), matchedRules, riskNote);
    }

    private AiDocDraft requireOwnedDraft(Long id, LoginUser user) {
        AiDocDraft draft = draftMapper.selectById(id);
        if (draft == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "公文草稿不存在");
        }
        if (!user.isAdmin() && !user.getUserId().equals(draft.getAuthorId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权操作他人的公文草稿");
        }
        return draft;
    }

    private String formatCitationsContext(List<RagCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return "（当前权限范围内未检索到匹配制度切片）";
        }
        return citations.stream()
                .map(c -> String.format("《%s》（相关度 %.2f）：%s", c.getTitle(), c.getScore(), c.getSnippet()))
                .collect(Collectors.joining("\n---\n"));
    }

    private String normalizeDocType(String docType) {
        if (!StringUtils.hasText(docType)) {
            return "NOTICE";
        }
        String upper = docType.trim().toUpperCase();
        return VALID_DOC_TYPES.contains(upper) ? upper : "NOTICE";
    }

    private String docTypeLabel(String docType) {
        return switch (docType) {
            case "REPORT" -> "工作报告";
            case "POLICY" -> "管理制度";
            case "CONTRACT" -> "合同协议";
            default -> "企业通知";
        };
    }

    private String resolveTitle(String rawTitle, String docType, String requirements) {
        if (StringUtils.hasText(rawTitle)) {
            return rawTitle.trim();
        }
        String summary = truncate(requirements.replaceAll("\\s+", " "), 24);
        return "关于" + summary + "的" + docTypeLabel(docType);
    }

    private String truncate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        return text.length() > maxLen ? text.substring(0, maxLen) : text;
    }
}
