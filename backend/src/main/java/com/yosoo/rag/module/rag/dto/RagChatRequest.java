package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RagChatRequest {

    @NotBlank(message = "提问内容不能为空")
    private String question;

    /** 可选会话 ID，便于后续扩展多轮对话记忆 */
    private String sessionId;
}
