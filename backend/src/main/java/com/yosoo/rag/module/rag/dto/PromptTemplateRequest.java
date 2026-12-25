package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class PromptTemplateRequest {

    @NotBlank(message = "模板名称不能为空")
    private String name;

    private String category;
    private String description;

    @NotBlank(message = "提示词内容不能为空")
    private String promptTemplate;
}
