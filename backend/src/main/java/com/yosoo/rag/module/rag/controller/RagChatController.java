package com.yosoo.rag.module.rag.controller;

import com.yosoo.rag.common.annotation.RateLimit;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.rag.dto.*;
import com.yosoo.rag.module.rag.entity.RagPromptTemplate;
import com.yosoo.rag.module.rag.entity.RagSession;
import com.yosoo.rag.module.rag.service.RagChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
    @RateLimit(key = "rag:chat", permitsPerMinute = 20)
    @PostMapping("/chat")
    public Result<RagChatResponse> chat(@Valid @RequestBody RagChatRequest request) {
        return Result.ok(ragChatService.chat(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "SSE 流式制度问答（session -> citations -> message -> done）")
    @RateLimit(key = "rag:stream", permitsPerMinute = 20)
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamChat(@Valid @RequestBody RagChatRequest request) {
        return ragChatService.streamChat(request, SecurityContextHelper.getCurrentUser());
    }

    @Operation(summary = "从自然语言描述中抽取结构化 OA 审批单草稿")
    @RateLimit(key = "rag:extract", permitsPerMinute = 15)
    @PostMapping("/chat/extract-oa")
    public Result<OaDraftExtractVO> extractOaDraft(@Valid @RequestBody OaDraftExtractRequest request) {
        return Result.ok(ragChatService.extractOaDraft(request.getPrompt(), SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "提交或清除消息点赞/点踩反馈")
    @PostMapping("/messages/{id}/feedback")
    public Result<RagMessageVO> submitFeedback(@PathVariable Long id,
                                               @RequestBody(required = false) MessageFeedbackRequest request) {
        String feedback = request != null ? request.getFeedback() : null;
        return Result.ok(ragChatService.updateMessageFeedback(id, feedback, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "导出对话会话为 Markdown 文档")
    @GetMapping(value = "/sessions/{id}/export", produces = "text/markdown; charset=UTF-8")
    public ResponseEntity<String> exportSession(@PathVariable Long id) {
        RagChatService.SessionExportResult exported = ragChatService.exportSessionMarkdown(id, SecurityContextHelper.getCurrentUser());
        String encodedName = URLEncoder.encode(exported.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"session-" + id + ".md\"; filename*=UTF-8''" + encodedName)
                .contentType(MediaType.parseMediaType("text/markdown; charset=UTF-8"))
                .body(exported.markdown());
    }

    @Operation(summary = "查询提示词模板列表")
    @GetMapping("/prompts")
    public Result<List<RagPromptTemplate>> listPrompts(@RequestParam(required = false) String category) {
        return Result.ok(ragChatService.listPromptTemplates(category));
    }

    @Operation(summary = "新增提示词模板")
    @PostMapping("/prompts")
    public Result<RagPromptTemplate> createPrompt(@Valid @RequestBody PromptTemplateRequest request) {
        return Result.ok(ragChatService.createPromptTemplate(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑提示词模板")
    @PutMapping("/prompts/{id}")
    public Result<RagPromptTemplate> updatePrompt(@PathVariable Long id,
                                                  @RequestBody PromptTemplateRequest request) {
        return Result.ok(ragChatService.updatePromptTemplate(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除提示词模板")
    @DeleteMapping("/prompts/{id}")
    public Result<Void> deletePrompt(@PathVariable Long id) {
        ragChatService.deletePromptTemplate(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "记录提示词模板使用次数")
    @PostMapping("/prompts/{id}/use")
    public Result<RagPromptTemplate> usePrompt(@PathVariable Long id) {
        return Result.ok(ragChatService.usePromptTemplate(id));
    }
}
