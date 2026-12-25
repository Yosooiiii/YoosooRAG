package com.yosoo.rag.module.rag.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.rag.dto.RagChatRequest;
import com.yosoo.rag.module.rag.dto.RagChatResponse;
import com.yosoo.rag.module.rag.service.RagChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Tag(name = "3. 企业制度智能问答 (RAG 在线检索)")
@RestController
@RequestMapping("/api/rag/chat")
@RequiredArgsConstructor
public class RagChatController {

    private final RagChatService ragChatService;

    @Operation(summary = "同步制度问答（返回答案 + 来源溯源）")
    @PostMapping
    public Result<RagChatResponse> chat(@Valid @RequestBody RagChatRequest request) {
        return Result.ok(ragChatService.chat(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "SSE 流式制度问答（逐字输出 + 溯源事件）")
    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(@Valid @RequestBody RagChatRequest request) {
        return ragChatService.streamChat(request, SecurityContextHelper.getCurrentUser());
    }
}
