package com.yosoo.rag.module.audit.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * AI 合规预审结构化输出模型（Spring AI Structured Output 目标类）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ComplianceAuditResult {

    /** 风险等级：LOW（合规）/ MEDIUM（需复核）/ HIGH（明显超标或高风险） */
    private String riskLevel;
    /** 预审结论摘要 */
    private String summary;
    /** 命中的企业制度原文条款 */
    private String matchedRule;
    /** 给审批人的操作建议 */
    private String suggestion;
}
