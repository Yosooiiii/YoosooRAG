package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class CreateTextDocRequest {

    @NotBlank(message = "文档标题不能为空")
    private String title;

    @NotBlank(message = "文档正文不能为空")
    private String content;

    private Long categoryId;
    private String visibility = "PUBLIC";
    private String securityLvl = "INTERNAL";
    private Integer chunkSize;
    private Integer chunkOverlap;
}
