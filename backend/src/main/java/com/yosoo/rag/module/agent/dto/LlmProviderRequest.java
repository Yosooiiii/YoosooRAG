package com.yosoo.rag.module.agent.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class LlmProviderRequest {

    private String providerCode;

    @NotBlank(message = "供应商名称不能为空")
    private String name;

    private String providerType;

    @NotBlank(message = "API Base URL 不能为空")
    private String baseUrl;

    private String apiKey;

    @NotBlank(message = "默认对话模型不能为空")
    private String chatModel;

    private String availableModels;
    private Boolean isDefault;
    private Boolean enabled;
    private String remark;
}
