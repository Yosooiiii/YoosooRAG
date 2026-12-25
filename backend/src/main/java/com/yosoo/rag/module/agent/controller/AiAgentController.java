package com.yosoo.rag.module.agent.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.agent.dto.AiAgentRequest;
import com.yosoo.rag.module.agent.entity.AiAgent;
import com.yosoo.rag.module.agent.service.AiAgentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "AI 智能体配置中心")
@RestController
@RequestMapping("/api/agents")
@RequiredArgsConstructor
public class AiAgentController {

    private final AiAgentService aiAgentService;

    @Operation(summary = "获取当前用户可用的智能体列表")
    @GetMapping("/available")
    public Result<List<AiAgent>> listAvailable() {
        return Result.ok(aiAgentService.listAccessible(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询全部智能体列表")
    @PreAuthorize("@ss.hasPerm('sys:agent:list')")
    @GetMapping
    public Result<List<AiAgent>> listAll(@RequestParam(required = false) String keyword,
                                         @RequestParam(required = false) Boolean enabled) {
        return Result.ok(aiAgentService.listAll(keyword, enabled));
    }

    @Operation(summary = "新增智能体")
    @PreAuthorize("@ss.hasPerm('sys:agent:edit')")
    @AuditLog(module = "AGENT", action = "CREATE_AGENT")
    @PostMapping
    public Result<AiAgent> create(@Valid @RequestBody AiAgentRequest request) {
        return Result.ok(aiAgentService.createAgent(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新智能体")
    @PreAuthorize("@ss.hasPerm('sys:agent:edit')")
    @AuditLog(module = "AGENT", action = "UPDATE_AGENT")
    @PutMapping("/{id}")
    public Result<AiAgent> update(@PathVariable Long id, @Valid @RequestBody AiAgentRequest request) {
        return Result.ok(aiAgentService.updateAgent(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除智能体")
    @PreAuthorize("@ss.hasPerm('sys:agent:edit')")
    @AuditLog(module = "AGENT", action = "DELETE_AGENT")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        aiAgentService.deleteAgent(id);
        return Result.ok();
    }

    @Operation(summary = "启用或停用智能体")
    @PreAuthorize("@ss.hasPerm('sys:agent:edit')")
    @AuditLog(module = "AGENT", action = "TOGGLE_AGENT")
    @PostMapping("/{id}/toggle")
    public Result<AiAgent> toggle(@PathVariable Long id,
                                  @RequestParam(required = false) Boolean enabled,
                                  @RequestBody(required = false) Map<String, Boolean> body) {
        Boolean target = enabled != null ? enabled : (body != null ? body.get("enabled") : null);
        if (target == null) {
            AiAgent current = aiAgentService.getById(id);
            target = current == null || !Boolean.TRUE.equals(current.getEnabled());
        }
        return Result.ok(aiAgentService.toggleEnabled(id, target));
    }

    @Operation(summary = "设为默认智能体")
    @PreAuthorize("@ss.hasPerm('sys:agent:edit')")
    @AuditLog(module = "AGENT", action = "SET_DEFAULT_AGENT")
    @PostMapping("/{id}/set-default")
    public Result<AiAgent> setDefault(@PathVariable Long id) {
        return Result.ok(aiAgentService.setDefault(id));
    }
}
