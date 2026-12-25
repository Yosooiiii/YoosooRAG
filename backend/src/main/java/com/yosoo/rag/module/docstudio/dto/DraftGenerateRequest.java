package com.yosoo.rag.module.docstudio.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DraftGenerateRequest {

    private String title;
    private String docType;

    @NotBlank(message = "公文起草要求不能为空")
    private String requirements;
}
