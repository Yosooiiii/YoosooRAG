package com.yosoo.rag.module.docstudio.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class DraftSaveRequest {

    @NotBlank(message = "文档标题不能为空")
    private String title;

    private String docType;

    @NotBlank(message = "文档内容不能为空")
    private String content;
}
