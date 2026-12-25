package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AiWorkflowGenerateRequest {

    @NotBlank(message = "请描述您需要的审批流程需求")
    private String prompt;

    private String bizType;
}
