package com.yosoo.rag.module.agent.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class AiAgentRequest {

    private String agentCode;

    @NotBlank(message = "智能体名称不能为空")
    private String name;

    private String avatarColor;
    private String description;

    @NotBlank(message = "系统提示词不能为空")
    private String systemPrompt;

    private String modelName;
    private Double temperature;
    private Integer maxTokens;
    private Integer topK;
    private Double similarityThreshold;
    private Boolean enableRag;
    private Boolean strictRagOnly;
    private Boolean enablePiiMask;
    private String categoryIds;
    private String visibility;
    private Long deptId;
    private String welcomeMessage;
    private String starterPromptsJson;
    private Boolean enabled;
    private Boolean isDefault;
}
