package com.yosoo.rag.module.agent.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.annotation.RateLimit;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.agent.dto.FlowCopilotChatRequest;
import com.yosoo.rag.module.agent.dto.FlowCopilotResponse;
import com.yosoo.rag.module.agent.service.FlowCopilotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "9. AI 流程管家 (Flow Copilot · Tool Calling + Human-in-the-Loop)")
@RestController
@RequestMapping("/api/agent/flow-copilot")
@RequiredArgsConstructor
public class FlowCopilotController {

    private final FlowCopilotService flowCopilotService;

    @Operation(summary = "查询当前角色可用的流程管家工具能力与快捷指令")
    @GetMapping("/capabilities")
    public Result<Map<String, Object>> capabilities() {
        return Result.ok(flowCopilotService.getCapabilities(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "向 AI 流程管家发送自然语言指令（自动调用 L1 只读工具，写操作生成 L2/L3 动作确认卡）")
    @RateLimit(key = "agent:flow-copilot", permitsPerMinute = 30)
    @PostMapping("/chat")
    public Result<FlowCopilotResponse> chat(@Valid @RequestBody FlowCopilotChatRequest request) {
        return Result.ok(flowCopilotService.chat(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "人工确认并执行 AI 生成的流程动作卡片（一次性 Token + 零信任二次鉴权）")
    @PreventDuplicate(seconds = 3)
    @AuditLog(module = "AI_FLOW_COPILOT", action = "CONFIRM_ACTION")
    @PostMapping("/confirm/{actionToken}")
    public Result<Map<String, Object>> confirm(@PathVariable String actionToken) {
        return Result.ok(flowCopilotService.confirmAction(actionToken, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "取消待确认的 AI 流程动作卡片")
    @PostMapping("/cancel/{actionToken}")
    public Result<Map<String, Object>> cancel(@PathVariable String actionToken) {
        return Result.ok(flowCopilotService.cancelAction(actionToken, SecurityContextHelper.getCurrentUser()));
    }
}
