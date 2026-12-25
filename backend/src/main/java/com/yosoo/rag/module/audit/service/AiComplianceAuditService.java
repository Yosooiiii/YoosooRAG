package com.yosoo.rag.module.audit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.service.RagChatService;
import com.yosoo.rag.module.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiComplianceAuditService {

    private static final Set<String> VALID_LEVELS = Set.of("LOW", "MEDIUM", "HIGH");
    private static final String SYSTEM_PROMPT = """
            你是企业制度与财务合规风控专家。请严格依据提供的企业制度与动态阈值审计审批单。
            仅输出合法 JSON 对象，不要包含 Markdown 代码块或任何多余文字，字段必须为：
            {"riskLevel":"LOW|MEDIUM|HIGH","summary":"...","matchedRule":"...","suggestion":"..."}
            """;

    private final RagChatService ragChatService;
    private final SysConfigService sysConfigService;
    private final YosooProperties properties;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;
    private final ObjectProvider<LlmProviderService> llmProviderServiceProvider;
    private final ObjectMapper objectMapper;

    public ComplianceAuditResult auditOrder(OaApprovalOrder order) {
        return doAuditOrder(order, System.currentTimeMillis());
    }

    private ComplianceAuditResult doAuditOrder(OaApprovalOrder order, long startMs) {
        String bizType = normalizeBizType(order.getBizType());
        LoginUser auditPrincipal = LoginUser.builder()
                .userId(order.getApplicantId())
                .deptId(order.getDeptId())
                .roleCode("EMPLOYEE")
                .nickname("AI合规审计员")
                .build();

        List<RagCitation> citations = ragChatService.retrieveAuthorizedCitations(buildRagQuery(bizType, order), auditPrincipal);

        BigDecimal tier1Limit = BigDecimal.valueOf(sysConfigService.getDouble("policy.tier1_hotel_limit", 600));
        BigDecimal tier2Limit = BigDecimal.valueOf(sysConfigService.getDouble("policy.tier2_hotel_limit", 500));
        BigDecimal tier3Limit = BigDecimal.valueOf(sysConfigService.getDouble("policy.tier3_hotel_limit", 350));
        BigDecimal largeThreshold = BigDecimal.valueOf(sysConfigService.getDouble("policy.large_amount_threshold", 5000));

        if (!properties.getAi().isMockEnabled()) {
            ComplianceAuditResult llmResult = callLlmAudit(bizType, order, citations, tier1Limit, tier2Limit, tier3Limit, largeThreshold);
            if (llmResult != null) {
                logAudit(auditPrincipal, order, llmResult, citations, startMs);
                return llmResult;
            }
        }

        ComplianceAuditResult ruleResult = executeRuleAudit(bizType, order, citations, tier1Limit, tier2Limit, tier3Limit, largeThreshold);
        logAudit(auditPrincipal, order, ruleResult, citations, startMs);
        return ruleResult;
    }

    private void logAudit(LoginUser principal, OaApprovalOrder order, ComplianceAuditResult result,
                          List<RagCitation> citations, long startMs) {
        String question = order.getOrderNo() + " " + order.getTitle();
        String preview = result != null ? "[" + result.getRiskLevel() + "] " + result.getSummary() : null;
        ragChatService.logAiQuery(principal, "OA_AUDIT", question, preview, citations, startMs, "SUCCESS", null);
    }

    private ChatClient resolveChatClient() {
        LlmProviderService providerSvc = llmProviderServiceProvider.getIfAvailable();
        if (providerSvc != null) {
            return providerSvc.buildChatClient(null, null, null, null);
        }
        ChatClient.Builder builder = chatClientBuilderProvider.getIfAvailable();
        return builder != null ? builder.build() : null;
    }

    private ComplianceAuditResult callLlmAudit(String bizType,
                                               OaApprovalOrder order,
                                               List<RagCitation> citations,
                                               BigDecimal tier1Limit,
                                               BigDecimal tier2Limit,
                                               BigDecimal tier3Limit,
                                               BigDecimal largeThreshold) {
        try {
            ChatClient chatClient = resolveChatClient();
            if (chatClient == null) {
                return null;
            }

            String rulesContext = citations.stream()
                    .map(c -> String.format("《%s》：%s", c.getTitle(), c.getSnippet()))
                    .collect(Collectors.joining("\n---\n"));

            String contractFocus = "CONTRACT".equals(bizType)
                    ? "\n- 合同法务与付款风控重点：单笔超 100000 元合同、全款/高比例预付款、违约金与无限连带责任、独家排他或自动续约条款均须明确标注风险，并给出法务审查与付款条件建议。"
                    : "";

            String prompt = """
                    【企业制度原文】
                    %s

                    【系统实时生效阈值】
                    - 一线城市住宿上限：%s 元/晚
                    - 新一线/重点城市住宿上限：%s 元/晚
                    - 其他地级市住宿上限：%s 元/晚
                    - 报销大额财务复核阈值：%s 元%s

                    【待审申请单】
                    - 单号：%s
                    - 业务类型：%s
                    - 标题：%s
                    - 金额：%s 元
                    - 城市：%s
                    - 天数：%d
                    - 请假类型：%s
                    - 采购规格/合同要点：%s
                    - 申请事由：%s
                    """.formatted(
                    rulesContext.isBlank() ? "（暂未检索到制度条款）" : rulesContext,
                    tier1Limit.stripTrailingZeros().toPlainString(),
                    tier2Limit.stripTrailingZeros().toPlainString(),
                    tier3Limit.stripTrailingZeros().toPlainString(),
                    largeThreshold.stripTrailingZeros().toPlainString(),
                    contractFocus,
                    safeStr(order.getOrderNo()),
                    bizType,
                    safeStr(order.getTitle()),
                    order.getAmount() != null ? order.getAmount().toPlainString() : "0",
                    safeStr(order.getCity()),
                    order.getDays() != null ? order.getDays() : 1,
                    safeStr(order.getLeaveType()),
                    safeStr(order.getItemSpec()),
                    safeStr(order.getReason())
            );

            String raw = chatClient
                    .prompt()
                    .system(SYSTEM_PROMPT)
                    .user(prompt)
                    .call()
                    .content();

            return parseAuditResult(raw);
        } catch (Exception ex) {
            log.warn("DeepSeek AI 合规预审调用失败，降级为规则引擎: {}", ex.getMessage());
            return null;
        }
    }

    private ComplianceAuditResult parseAuditResult(String raw) throws Exception {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.trim();
        if (cleaned.startsWith("```")) {
            cleaned = cleaned.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "").trim();
        }
        int start = cleaned.indexOf('{');
        int end = cleaned.lastIndexOf('}');
        if (start >= 0 && end > start) {
            cleaned = cleaned.substring(start, end + 1);
        }

        ComplianceAuditResult result = objectMapper.readValue(cleaned, ComplianceAuditResult.class);
        if (result == null || !StringUtils.hasText(result.getRiskLevel())) {
            return null;
        }
        String level = result.getRiskLevel().trim().toUpperCase();
        if (!VALID_LEVELS.contains(level)) {
            return null;
        }
        result.setRiskLevel(level);
        return result;
    }

    private ComplianceAuditResult executeRuleAudit(String bizType,
                                                   OaApprovalOrder order,
                                                   List<RagCitation> citations,
                                                   BigDecimal tier1Limit,
                                                   BigDecimal tier2Limit,
                                                   BigDecimal tier3Limit,
                                                   BigDecimal largeThreshold) {
        return switch (bizType) {
            case "LEAVE" -> auditLeave(order, citations);
            case "PURCHASE" -> auditPurchase(order, citations);
            case "CONTRACT" -> auditContract(order, citations);
            default -> auditExpense(order, citations, tier1Limit, tier2Limit, tier3Limit, largeThreshold);
        };
    }

    private ComplianceAuditResult auditExpense(OaApprovalOrder order,
                                               List<RagCitation> citations,
                                               BigDecimal tier1Limit,
                                               BigDecimal tier2Limit,
                                               BigDecimal tier3Limit,
                                               BigDecimal largeThreshold) {
        BigDecimal amount = order.getAmount() != null ? order.getAmount() : BigDecimal.ZERO;
        int days = (order.getDays() != null && order.getDays() > 0) ? order.getDays() : 1;
        BigDecimal dailyAvg = amount.divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP);
        String city = order.getCity() != null ? order.getCity() : "";
        String matchedDoc = resolveMatchedDoc(citations, "《2026年员工差旅费报销管理制度》第4.1-4.2条");
        BigDecimal cityLimit = resolveCityLimit(city, tier1Limit, tier2Limit, tier3Limit);

        if (amount.compareTo(largeThreshold) > 0) {
            return ComplianceAuditResult.builder()
                    .riskLevel("HIGH")
                    .summary(String.format("单笔报销 %.2f 元超过大额阈值 %.2f 元（日均 %.2f 元）。", amount, largeThreshold, dailyAvg))
                    .matchedRule(matchedDoc + "：单笔报销超过 " + largeThreshold.stripTrailingZeros().toPlainString() + " 元须经财务部复核。")
                    .suggestion("已标记 HIGH 风险，经理同意后将自动流转至【财务部合规复核】节点。")
                    .build();
        }

        if (dailyAvg.compareTo(cityLimit) > 0) {
            return ComplianceAuditResult.builder()
                    .riskLevel("HIGH")
                    .summary(String.format("出差城市【%s】日均费用 %.2f 元，超出标准上限 %.2f 元/晚。",
                            city.isBlank() ? "其他地级市" : city, dailyAvg, cityLimit))
                    .matchedRule(String.format("%s：一线 %s 元/晚，重点城市 %s 元/晚，其他地级市 %s 元/晚。",
                            matchedDoc,
                            tier1Limit.stripTrailingZeros().toPlainString(),
                            tier2Limit.stripTrailingZeros().toPlainString(),
                            tier3Limit.stripTrailingZeros().toPlainString()))
                    .suggestion("建议核实书面超标说明；批准后将自动追加财务部合规复核。")
                    .build();
        }

        return ComplianceAuditResult.builder()
                .riskLevel("LOW")
                .summary(String.format("单笔 %.2f 元（日均 %.2f 元），未超过【%s】上限 %.2f 元/晚，符合制度要求。",
                        amount, dailyAvg, city.isBlank() ? "默认城市" : city, cityLimit))
                .matchedRule(matchedDoc + "：报销金额与住宿标准均在合规范围内。")
                .suggestion("合规风险较低，经理核对票据后可直接审批通过。")
                .build();
    }

    private ComplianceAuditResult auditLeave(OaApprovalOrder order, List<RagCitation> citations) {
        int days = (order.getDays() != null && order.getDays() > 0) ? order.getDays() : 1;
        String leaveType = safeStr(order.getLeaveType());
        String reason = safeStr(order.getReason());
        String matchedDoc = resolveMatchedDoc(citations, "《2026年员工考勤与休假管理办法》第3.1-3.2条");

        boolean isSick = leaveType.contains("病") || leaveType.equalsIgnoreCase("SICK")
                || safeStr(order.getTitle()).contains("病假") || reason.contains("病假");
        boolean hasHospitalNote = containsAny(reason, "医院", "诊断", "证明", "病历", "休假建议");

        if (days > 3) {
            String extra = (isSick && !hasHospitalNote) ? "且病假未注明二级以上医院诊断证明。" : "须追加总监级审批。";
            return ComplianceAuditResult.builder()
                    .riskLevel("HIGH")
                    .summary(String.format("申请【%s】共 %d 天，超过部门经理 3 天审批上限，%s",
                            leaveType.equals("未填写") ? "请假" : leaveType, days, extra))
                    .matchedRule(matchedDoc + "：连续请假超过 3 天须在经理审批后追加综合管理部总监复核。")
                    .suggestion("已标记 HIGH 风险，部门经理通过后将自动流转至【综合管理部总监复核】。")
                    .build();
        }

        if (isSick && days > 2 && !hasHospitalNote) {
            return ComplianceAuditResult.builder()
                    .riskLevel("MEDIUM")
                    .summary(String.format("病假申请 %d 天（超过 2 天），事由中未见二级及以上医院诊断证明说明。", days))
                    .matchedRule(matchedDoc + "：连续病假超过 2 天必须提供二级及以上医院出具的诊断证明与休假建议书。")
                    .suggestion("建议审批前要求员工补充医院诊断证明材料。")
                    .build();
        }

        return ComplianceAuditResult.builder()
                .riskLevel("LOW")
                .summary(String.format("请假 %d 天（类型：%s），符合公司考勤与休假审批标准。", days, leaveType))
                .matchedRule(matchedDoc + "：3 天及以内常规请假由部门经理审批即可生效。")
                .suggestion("合规风险较低，部门经理确认工作交接后可直接审批。")
                .build();
    }

    private ComplianceAuditResult auditPurchase(OaApprovalOrder order, List<RagCitation> citations) {
        BigDecimal amount = order.getAmount() != null ? order.getAmount() : BigDecimal.ZERO;
        String text = safeStr(order.getReason()) + " " + safeStr(order.getItemSpec());
        String matchedDoc = resolveMatchedDoc(citations, "《研发与办公设备采购管理规范》第2.1条");
        boolean hasQuoteComparison = containsAny(text, "比价", "报价", "两家", "三家", "询价", "供应商对比");

        if (amount.compareTo(new BigDecimal("10000")) > 0) {
            return ComplianceAuditResult.builder()
                    .riskLevel("HIGH")
                    .summary(String.format("采购金额 %.2f 元超过 10000 元大额采购门槛，需执行正式招采合同评审。", amount))
                    .matchedRule(matchedDoc + "：单笔采购超 10000 元须走正式招采合同评审并由经理与财务双审批。")
                    .suggestion("请重点核查供应商资质、多方比价记录及合同评审附件。")
                    .build();
        }

        if (amount.compareTo(new BigDecimal("3000")) > 0 && !hasQuoteComparison) {
            return ComplianceAuditResult.builder()
                    .riskLevel("MEDIUM")
                    .summary(String.format("采购金额 %.2f 元超过 3000 元，但申请事由及规格中未体现至少两家供应商比价说明。", amount))
                    .matchedRule(matchedDoc + "：采购预算超过 3000 元须列明至少两家供应商比价说明。")
                    .suggestion("建议退回补充两家以上供应商比价信息，或审批时备注核验意见。")
                    .build();
        }

        return ComplianceAuditResult.builder()
                .riskLevel("LOW")
                .summary(String.format("采购金额 %.2f 元，用途及比价要素基本完整，符合采购规范。", amount))
                .matchedRule(matchedDoc + "：常规采购由部门经理及财务部复核预算后执行。")
                .suggestion("合规风险较低，按标准流程由经理审批并交财务复核预算即可。")
                .build();
    }

    private ComplianceAuditResult auditContract(OaApprovalOrder order, List<RagCitation> citations) {
        BigDecimal amount = order.getAmount() != null ? order.getAmount() : BigDecimal.ZERO;
        String text = safeStr(order.getTitle()) + " " + safeStr(order.getItemSpec()) + " " + safeStr(order.getReason());
        String matchedDoc = resolveMatchedDoc(citations, "《合同评审与印章使用管理办法》第3.1-3.3条");

        boolean highAmount = amount.compareTo(new BigDecimal("100000")) > 0;
        boolean hasSevereClause = containsAny(text, "全款", "无限责任", "连带责任", "先付款", "单方解约");
        boolean hasRiskClause = containsAny(text, "预付", "违约金", "赔偿", "排他", "独家", "自动续约", "垫资");

        if (highAmount || hasSevereClause) {
            String summary = highAmount && (hasSevereClause || hasRiskClause)
                    ? String.format("合同金额 %.2f 元超过 100000 元重大合同门槛，且涉及预付款/违约责任等高风险条款。", amount)
                    : (highAmount
                    ? String.format("合同金额 %.2f 元超过 100000 元重大合同评审门槛，须重点开展法务与款项复核。", amount)
                    : String.format("合同金额 %.2f 元，条款涉及全款预付或无限/连带责任等高危法务付款风险。", amount));
            return ComplianceAuditResult.builder()
                    .riskLevel("HIGH")
                    .summary(summary)
                    .matchedRule(matchedDoc + "：单笔超 100000 元合同或含高危付款/违约责任条款须经业务、财务及综合管理部三审把关。")
                    .suggestion("法务与付款建议：限定违约金与赔偿上限，剔除无限连带责任；建议改为按验收里程碑分期付款并明确发票与质保条款后再用印。")
                    .build();
        }

        if (hasRiskClause || amount.compareTo(new BigDecimal("50000")) > 0) {
            String summary = hasRiskClause
                    ? String.format("合同金额 %.2f 元，正文检测到预付款、违约金或排他/自动续约等需重点核验的条款。", amount)
                    : String.format("合同金额 %.2f 元超过 50000 元关注线，建议复核付款节奏与履约验收条款。", amount);
            return ComplianceAuditResult.builder()
                    .riskLevel("MEDIUM")
                    .summary(summary)
                    .matchedRule(matchedDoc + "：含预付款、违约金或较高金额的合同须财务复核款项条件并核对法务标准模板。")
                    .suggestion("法务与付款建议：控制预付款比例不超过 30% 并确保违约责任对等，明确验收标准与开票付款节点。")
                    .build();
        }

        return ComplianceAuditResult.builder()
                .riskLevel("LOW")
                .summary(String.format("合同金额 %.2f 元，未触发大额门槛及预付/违约金高危条款，合规风险较低。", amount))
                .matchedRule(matchedDoc + "：常规合同经业务初审、财务款项复核及综合管理部终审后准予用印。")
                .suggestion("建议核对签约主体资质、履约周期与收款账户信息后按标准流程办理用印。")
                .build();
    }

    private String buildRagQuery(String bizType, OaApprovalOrder order) {
        return switch (bizType) {
            case "LEAVE" -> String.format("请假 考勤 休假 年假 病假 %s %d天", safeStr(order.getLeaveType()),
                    order.getDays() != null ? order.getDays() : 1);
            case "PURCHASE" -> String.format("采购 设备 预算 比价 供应商 %s %s", safeStr(order.getItemSpec()),
                    order.getAmount() != null ? order.getAmount() : BigDecimal.ZERO);
            case "CONTRACT" -> String.format("合同 评审 用印 法务 付款 违约金 预付款 %s %s %s",
                    safeStr(order.getTitle()), safeStr(order.getItemSpec()),
                    order.getAmount() != null ? order.getAmount() : BigDecimal.ZERO);
            default -> String.format("差旅 报销 住宿 标准 财务 %s %s", safeStr(order.getCity()),
                    order.getAmount() != null ? order.getAmount() : BigDecimal.ZERO);
        };
    }

    private BigDecimal resolveCityLimit(String city, BigDecimal tier1, BigDecimal tier2, BigDecimal tier3) {
        if (containsAny(city, "北京", "上海", "深圳", "广州")) {
            return tier1;
        }
        if (containsAny(city, "青岛", "济南", "杭州", "南京")) {
            return tier2;
        }
        return tier3;
    }

    private String resolveMatchedDoc(List<RagCitation> citations, String fallback) {
        return citations.isEmpty() ? fallback : "《" + citations.getFirst().getTitle() + "》";
    }

    private boolean containsAny(String text, String... keywords) {
        if (!StringUtils.hasText(text)) {
            return false;
        }
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private String normalizeBizType(String bizType) {
        return StringUtils.hasText(bizType) ? bizType.trim().toUpperCase() : "EXPENSE";
    }

    private String safeStr(String value) {
        return StringUtils.hasText(value) ? value : "未填写";
    }
}
