package com.yosoo.rag.module.docstudio.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ContractComponentRequest {

    private String componentCode;

    @NotBlank(message = "组件名称不能为空")
    private String name;

    private String category = "CUSTOM";

    private String icon = "🧩";

    private String description;

    @NotBlank(message = "组件原子结构 JSON 不能为空")
    private String blocksJson;
}
