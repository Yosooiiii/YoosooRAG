package com.yosoo.rag.module.system.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ConfigCreateRequest {

    @NotBlank(message = "参数键名不能为空")
    private String configKey;

    @NotBlank(message = "参数值不能为空")
    private String configValue;

    private String configGroup;
    private String description;
}
