package com.yosoo.rag.module.docstudio.dto;

import lombok.Data;

@Data
public class ComplianceReviewRequest {

    private Long draftId;
    private String content;
}
