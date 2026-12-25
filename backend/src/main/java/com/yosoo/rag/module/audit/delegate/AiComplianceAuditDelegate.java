package com.yosoo.rag.module.audit.delegate;

import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.audit.service.AiComplianceAuditService;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.mapper.OaApprovalOrderMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Slf4j
@Component("aiComplianceAuditDelegate")
@RequiredArgsConstructor
public class AiComplianceAuditDelegate implements JavaDelegate {

    private final OaApprovalOrderMapper orderMapper;
    private final AiComplianceAuditService auditService;
    private final AuditLogService auditLogService;

    @Override
    public void execute(DelegateExecution execution) {
        Object rawId = execution.getVariable("orderId");
        Long orderId = rawId instanceof Number n ? n.longValue() : null;
        OaApprovalOrder order = orderId != null ? orderMapper.selectById(orderId) : null;
        if (order == null) {
            log.error("Flowable AI 预审节点未找到业务单据 orderId={}", rawId);
            execution.setVariable("aiRiskLevel", "UNKNOWN");
            return;
        }

        ComplianceAuditResult result = auditService.auditOrder(order);
        order.setAiRiskLevel(result.getRiskLevel());
        order.setAiAuditSummary(result.getSummary());
        order.setAiMatchedRule(result.getMatchedRule());
        order.setAiSuggestion(result.getSuggestion());
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);

        execution.setVariable("aiRiskLevel", result.getRiskLevel());
        auditLogService.recordSystem(
                "ai-audit-engine",
                "AUDIT",
                "AI_PRE_AUDIT",
                order.getOrderNo(),
                String.format("类型=%s, 风险=%s, 结论=%s", order.getBizType(), result.getRiskLevel(), result.getSummary())
        );
        log.info("Flowable AI 预审完成: orderNo={}, bizType={}, riskLevel={}",
                order.getOrderNo(), order.getBizType(), result.getRiskLevel());
    }
}
