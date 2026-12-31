package com.yosoo.rag.module.docstudio.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ContractTemplateRequest {

    private String templateCode;

    @NotBlank(message = "合同模板名称不能为空")
    private String name;

    private String category = "SERVICE";

    private String description;

    private String pageSettingsJson;

    @NotBlank(message = "合同画板块数据不能为空")
    private String blocksJson;

    private String variablesJson;
}
