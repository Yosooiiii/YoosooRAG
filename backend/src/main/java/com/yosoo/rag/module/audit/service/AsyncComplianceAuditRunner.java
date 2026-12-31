package com.yosoo.rag.module.audit.service;

import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.monitor.service.AlertWebhookService;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.mapper.OaApprovalOrderMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import com.yosoo.rag.module.system.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.runtime.ProcessInstance;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;

/**
 * 异步 AI 合规预审执行器：
 * 彻底解耦「提交审批单数据库事务」与「外部大模型 HTTP 调用」，避免慢 LLM 请求占满 HikariCP 连接池。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AsyncComplianceAuditRunner {

    private final OaApprovalOrderMapper orderMapper;
    private final AiComplianceAuditService auditService;
    private final RuntimeService runtimeService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;
    private final ObjectProvider<AlertWebhookService> alertWebhookProvider;

    @Async("aiExecutor")
    public void runAsyncAudit(Long orderId, String processInstanceId) {
        if (orderId == null) {
            return;
        }
        try {
            OaApprovalOrder order = orderMapper.selectById(orderId);
            if (order == null) {
                log.warn("异步 AI 预审跳过：未找到单据 orderId={}", orderId);
                return;
            }

            long startMs = System.currentTimeMillis();
            ComplianceAuditResult result = auditService.auditOrder(order);

            order.setAiRiskLevel(result.getRiskLevel());
            order.setAiAuditSummary(result.getSummary());
            order.setAiMatchedRule(result.getMatchedRule());
            order.setAiSuggestion(result.getSuggestion());
            order.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(order);

            String procInstId = StringUtils.hasText(processInstanceId)
                    ? processInstanceId : order.getProcessInstanceId();
            if (StringUtils.hasText(procInstId)) {
                try {
                    ProcessInstance active = runtimeService.createProcessInstanceQuery()
                            .processInstanceId(procInstId)
                            .singleResult();
                    if (active != null) {
                        runtimeService.setVariable(procInstId, "aiRiskLevel", result.getRiskLevel());
                    }
                } catch (Exception ex) {
                    log.debug("回写 Flowable aiRiskLevel 跳过（流程可能已结束）: procInstId={}, err={}",
                            procInstId, ex.getMessage());
                }
            }

            auditLogService.recordSystem(
                    "ai-audit-engine",
                    "AUDIT",
                    "AI_PRE_AUDIT_ASYNC",
                    order.getOrderNo(),
                    String.format("异步预审完成(%dms): 类型=%s, 风险=%s, 结论=%s",
                            System.currentTimeMillis() - startMs, order.getBizType(),
                            result.getRiskLevel(), result.getSummary())
            );

            if ("HIGH".equalsIgnoreCase(result.getRiskLevel())) {
                String riskTitle = "高风险单据预警: " + order.getTitle();
                String riskContent = String.format("单号 %s（%s）触发 AI 高风险预警：%s",
                        order.getOrderNo(), order.getBizType(),
                        StringUtils.hasText(result.getSummary()) ? result.getSummary() : "请重点复核合规风险");
                notificationService.notifyRole("ADMIN", "RISK_ALERT", riskTitle, riskContent, "OA_ORDER", order.getId());
                notificationService.notifyRole("FINANCE", "RISK_ALERT", riskTitle, riskContent, "OA_ORDER", order.getId());
                try {
                    AlertWebhookService webhook = alertWebhookProvider.getIfAvailable();
                    if (webhook != null) {
                        webhook.sendAlert(riskTitle, riskContent);
                    }
                } catch (Exception ignored) {
                }
            }

            log.info("异步 AI 预审完成: orderNo={}, riskLevel={}, cost={}ms",
                    order.getOrderNo(), result.getRiskLevel(), System.currentTimeMillis() - startMs);
        } catch (Exception ex) {
            log.error("异步 AI 预审异常: orderId={}, err={}", orderId, ex.getMessage(), ex);
            try {
                OaApprovalOrder order = orderMapper.selectById(orderId);
                if (order != null && "AUDITING".equalsIgnoreCase(order.getAiRiskLevel())) {
                    order.setAiRiskLevel("MEDIUM");
                    order.setAiAuditSummary("AI 异步预审超时或异常，已降级为人工重点复核: " + ex.getMessage());
                    order.setAiSuggestion("请审批人结合制度原文人工复核，或点击「重新 AI 预审」。");
                    order.setUpdatedAt(LocalDateTime.now());
                    orderMapper.updateById(order);
                }
            } catch (Exception ignored) {
            }
        }
    }
}
