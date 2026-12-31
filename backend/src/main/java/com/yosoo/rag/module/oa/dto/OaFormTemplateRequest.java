package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class OaFormTemplateRequest {

    private String formCode;

    @NotBlank(message = "表单名称不能为空")
    private String name;

    private String bizType = "CUSTOM";

    private String processKey;

    private String description;

    @NotBlank(message = "表单 Schema JSON 不能为空")
    private String schemaJson;

    private Boolean enabled = true;
}
