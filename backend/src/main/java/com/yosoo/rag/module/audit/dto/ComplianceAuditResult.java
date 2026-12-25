package com.yosoo.rag.module.audit.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ComplianceAuditResult {

    private String riskLevel;
    private String summary;
    private String matchedRule;
    private String suggestion;
}
