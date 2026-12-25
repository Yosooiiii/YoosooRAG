package com.yosoo.rag.module.audit.delegate;

import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.audit.service.AiComplianceAuditService;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.mapper.OaApprovalOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.delegate.JavaDelegate;
import org.springframework.stereotype.Component;

/**
 * Flowable ServiceTask 监听器 Bean（对应 BPMN 中 ${aiComplianceAuditDelegate}）
 * <p>
 * 当员工提交审批单启动流程后，Flowable 自动触发本类：
 * 1. 从流程变量取出 orderId，查询审批单详情
 * 2. 调用 AiComplianceAuditService（联动企业 RAG 制度库）生成结构化风控结果
 * 3. 写回数据库 oa_approval_order 表，同时把 aiRiskLevel 写入 Flowable 流程变量驱动后续网关分流！
 */
@Slf4j
@Component("aiComplianceAuditDelegate")
@RequiredArgsConstructor
public class AiComplianceAuditDelegate implements JavaDelegate {

    private final OaApprovalOrderMapper orderMapper;
    private final AiComplianceAuditService auditService;

    @Override
    public void execute(DelegateExecution execution) {
        Long orderId = (Long) execution.getVariable("orderId");
        OaApprovalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            log.error("Flowable AI 预审节点未找到业务单据 orderId={}", orderId);
            execution.setVariable("aiRiskLevel", "UNKNOWN");
            return;
        }

        log.info("==> Flowable ServiceTask 开始执行 AI 合规预审: orderNo={}", order.getOrderNo());
        ComplianceAuditResult result = auditService.auditOrder(order);

        order.setAiRiskLevel(result.getRiskLevel());
        order.setAiAuditSummary(result.getSummary());
        order.setAiMatchedRule(result.getMatchedRule());
        order.setAiSuggestion(result.getSuggestion());
        orderMapper.updateById(order);

        // 写入 Flowable 流程变量，直接参与下游 ExclusiveGateway 路由判断
        execution.setVariable("aiRiskLevel", result.getRiskLevel());
        log.info("<== Flowable AI 合规预审完成: orderNo={}, riskLevel={}", order.getOrderNo(), result.getRiskLevel());
    }
}
