package com.yosoo.rag.module.agent.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Data
public class FlowCopilotChatRequest {

    @NotBlank(message = "指令内容不能为空")
    private String message;

    private Long providerId;

    private String model;

    /**
     * 最近几轮对话上下文 [{role: "user"|"assistant", content: "..."}]
     */
    private List<Map<String, String>> history;
}
