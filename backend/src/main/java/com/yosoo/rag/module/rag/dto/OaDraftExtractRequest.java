package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class OaDraftExtractRequest {

    @NotBlank(message = "审批描述不能为空")
    private String prompt;
}
