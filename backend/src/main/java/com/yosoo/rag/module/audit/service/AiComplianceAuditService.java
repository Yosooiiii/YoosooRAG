package com.yosoo.rag.module.audit.service;

import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.service.RagChatService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.stream.Collectors;

/**
 * AI 合规预审引擎（打通企业 RAG 制度库与 OA 审批单据的核心服务）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiComplianceAuditService {

    private final RagChatService ragChatService;
    private final YosooProperties properties;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;

    /**
     * 对指定审批单执行 RAG 制度检索 + AI 合规风险评估
     */
    public ComplianceAuditResult auditOrder(OaApprovalOrder order) {
        // 使用系统级公开/合规视角检索报销与费用制度
        LoginUser auditPrincipal = LoginUser.builder()
                .userId(order.getApplicantId())
                .deptId(order.getDeptId())
                .roleCode("EMPLOYEE")
                .nickname("AI合规审计员")
                .build();

        String query = String.format("%s 报销 差旅 住宿 标准 %s 金额 %s",
                order.getBizType(),
                order.getCity() != null ? order.getCity() : "",
                order.getAmount());
        List<RagCitation> citations = ragChatService.retrieveAuthorizedCitations(query, auditPrincipal);

        if (properties.getAi().isMockEnabled()) {
            return executeMockAudit(order, citations);
        }

        try {
            String rulesContext = citations.stream()
                    .map(c -> String.format("《%s》：%s", c.getTitle(), c.getSnippet()))
                    .collect(Collectors.joining("\n---\n"));

            String prompt = """
                    请你作为企业财务与合规风控专家，根据下方【企业制度原文】审核这张【员工报销申请单】，
                    并严格输出 JSON 结构化字段：riskLevel(只能是 LOW / MEDIUM / HIGH), summary, matchedRule, suggestion。

                    【企业制度原文】
                    %s

                    【员工申请单】
                    - 标题：%s
                    - 业务类型：%s
                    - 出差城市：%s
                    - 天数：%d
                    - 申请总金额：%s 元
                    - 申请事由：%s
                    """.formatted(
                    rulesContext.isBlank() ? "（暂未检索到制度条款）" : rulesContext,
                    order.getTitle(),
                    order.getBizType(),
                    order.getCity() != null ? order.getCity() : "未填写",
                    order.getDays() != null ? order.getDays() : 1,
                    order.getAmount(),
                    order.getReason()
            );

            ChatClient chatClient = chatClientBuilderProvider.getObject().build();
            ComplianceAuditResult result = chatClient.prompt()
                    .user(prompt)
                    .call()
                    .entity(ComplianceAuditResult.class);
            if (result != null && result.getRiskLevel() != null) {
                return result;
            }
        } catch (Exception ex) {
            log.warn("调用真实大模型执行合规预审失败，自动降级为规则引擎兜底: {}", ex.getMessage());
        }
        return executeMockAudit(order, citations);
    }

    /**
     * 演示/降级兜底合规审计：按内置差旅标准计算日均住宿费与大额阈值，保证离线可完整演示
     */
    private ComplianceAuditResult executeMockAudit(OaApprovalOrder order, List<RagCitation> citations) {
        int days = (order.getDays() != null && order.getDays() > 0) ? order.getDays() : 1;
        BigDecimal dailyAvg = order.getAmount().divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP);
        String city = order.getCity() != null ? order.getCity() : "";
        String matchedDoc = citations.isEmpty()
                ? "《2026年员工差旅费报销管理制度》第4.1-4.2条"
                : "《" + citations.getFirst().getTitle() + "》";

        BigDecimal cityLimit = resolveCityLimit(city);

        if (order.getAmount().compareTo(new BigDecimal("5000")) > 0) {
            return ComplianceAuditResult.builder()
                    .riskLevel("HIGH")
                    .summary(String.format("单笔金额 %.2f 元超过 5000 元大额阈值（日均 %.2f 元）。", order.getAmount(), dailyAvg))
                    .matchedRule(matchedDoc + "：单笔报销超过 5000 元须经财务复核/高层加签。")
                    .suggestion("系统已自动将本单标记为 HIGH 风险，经理同意后将强制流转至【财务部合规复核】节点。")
                    .build();
        }

        if (dailyAvg.compareTo(cityLimit) > 0) {
            return ComplianceAuditResult.builder()
                    .riskLevel("HIGH")
                    .summary(String.format("出差城市【%s】日均费用 %.2f 元，超出制度标准上限 %.2f 元/晚。",
                            city.isBlank() ? "默认地级市" : city, dailyAvg, cityLimit))
                    .matchedRule(matchedDoc + "：一线 600 元/晚，青岛/济南 500 元/晚，其他地级市 350 元/晚。")
                    .suggestion("建议核实是否有特殊展会/旺季情况说明；若批准，流程将自动追加财务复核。")
                    .build();
        }

        return ComplianceAuditResult.builder()
                .riskLevel("LOW")
                .summary(String.format("单笔 %.2f 元（日均 %.2f 元），未超过【%s】标准上限 %.2f 元/晚，符合公司制度。",
                        order.getAmount(), dailyAvg, city.isBlank() ? "默认城市" : city, cityLimit))
                .matchedRule(matchedDoc + "：费用在合规标准范围内。")
                .suggestion("合规风险较低，经理核对发票真实性后可直接审批通过。")
                .build();
    }

    private BigDecimal resolveCityLimit(String city) {
        if (city.contains("北京") || city.contains("上海") || city.contains("深圳")) {
            return new BigDecimal("600");
        }
        if (city.contains("青岛") || city.contains("济南") || city.contains("杭州") || city.contains("南京")) {
            return new BigDecimal("500");
        }
        return new BigDecimal("350");
    }
}
