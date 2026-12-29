package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RagChatRequest {

    @NotBlank(message = "提问内容不能为空")
    private String question;

    private Long sessionId;
    private Long categoryId;
    private Long agentId;
    private Long providerId;
    private String modelName;
    private Boolean aiEnhance;
}
