package com.yosoo.rag.module.rag.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.rag.dto.*;
import com.yosoo.rag.module.rag.entity.RagSession;
import com.yosoo.rag.module.rag.service.RagChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

@Tag(name = "3. 企业制度多轮问答与 AI-OA 抽取")
@RestController
@RequestMapping("/api/rag")
@RequiredArgsConstructor
public class RagChatController {

    private final RagChatService ragChatService;

    @Operation(summary = "查询当前用户的历史对话会话列表")
    @GetMapping("/sessions")
    public Result<List<RagSession>> listSessions() {
        return Result.ok(ragChatService.listSessions(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "新建对话会话")
    @PostMapping("/sessions")
    public Result<RagSession> createSession(@RequestBody(required = false) SessionRequest request) {
        return Result.ok(ragChatService.createSession(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "重命名或更新会话绑定分类")
    @PutMapping("/sessions/{id}")
    public Result<RagSession> updateSession(@PathVariable Long id, @RequestBody SessionRequest request) {
        return Result.ok(ragChatService.updateSession(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除对话会话及其消息记录")
    @DeleteMapping("/sessions/{id}")
    public Result<Void> deleteSession(@PathVariable Long id) {
        ragChatService.deleteSession(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "查询指定会话的完整对话历史与引用溯源")
    @GetMapping("/sessions/{id}/messages")
    public Result<List<RagMessageVO>> listMessages(@PathVariable Long id) {
        return Result.ok(ragChatService.listMessages(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "同步制度问答（含多轮记忆与来源溯源）")
    @PostMapping("/chat")
    public Result<RagChatResponse> chat(@Valid @RequestBody RagChatRequest request) {
        return Result.ok(ragChatService.chat(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "SSE 流式制度问答（session -> citations -> message -> done）")
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(@Valid @RequestBody RagChatRequest request) {
        return ragChatService.streamChat(request, SecurityContextHelper.getCurrentUser());
    }

    @Operation(summary = "从自然语言描述中抽取结构化 OA 审批单草稿")
    @PostMapping("/chat/extract-oa")
    public Result<OaDraftExtractVO> extractOaDraft(@Valid @RequestBody OaDraftExtractRequest request) {
        return Result.ok(ragChatService.extractOaDraft(request.getPrompt(), SecurityContextHelper.getCurrentUser()));
    }
}
