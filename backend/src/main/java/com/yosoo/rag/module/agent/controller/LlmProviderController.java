package com.yosoo.rag.module.agent.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.agent.dto.LlmProviderRequest;
import com.yosoo.rag.module.agent.entity.LlmProvider;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "多模型供应商与热切换")
@RestController
@RequestMapping("/api/llm/providers")
@RequiredArgsConstructor
public class LlmProviderController {

    private final LlmProviderService llmProviderService;

    @Operation(summary = "获取当前已启用的模型供应商列表（普通用户可用，不含密钥）")
    @GetMapping("/available")
    public Result<List<LlmProvider>> listAvailable() {
        return Result.ok(llmProviderService.listAvailableForUsers());
    }

    @Operation(summary = "查询全部模型供应商配置（密钥脱敏）")
    @PreAuthorize("@ss.hasPerm('sys:config:list')")
    @GetMapping
    public Result<List<LlmProvider>> listAll() {
        return Result.ok(llmProviderService.listAllMasked());
    }

    @Operation(summary = "新增模型供应商")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "LLM", action = "CREATE_PROVIDER")
    @PostMapping
    public Result<LlmProvider> create(@Valid @RequestBody LlmProviderRequest request) {
        return Result.ok(llmProviderService.create(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新模型供应商配置")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "LLM", action = "UPDATE_PROVIDER")
    @PutMapping("/{id}")
    public Result<LlmProvider> update(@PathVariable Long id, @Valid @RequestBody LlmProviderRequest request) {
        return Result.ok(llmProviderService.update(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除模型供应商")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "LLM", action = "DELETE_PROVIDER")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        llmProviderService.delete(id);
        return Result.ok();
    }

    @Operation(summary = "设为默认模型供应商")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "LLM", action = "SET_DEFAULT_PROVIDER")
    @PostMapping("/{id}/set-default")
    public Result<LlmProvider> setDefault(@PathVariable Long id) {
        return Result.ok(llmProviderService.setDefault(id));
    }

    @Operation(summary = "启用或停用模型供应商")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "LLM", action = "TOGGLE_PROVIDER")
    @PostMapping("/{id}/toggle")
    public Result<LlmProvider> toggle(@PathVariable Long id,
                                      @RequestParam(required = false) Boolean enabled,
                                      @RequestBody(required = false) Map<String, Boolean> body) {
        Boolean target = enabled != null ? enabled : (body != null ? body.get("enabled") : null);
        if (target == null) {
            LlmProvider current = llmProviderService.getById(id);
            target = current == null || !Boolean.TRUE.equals(current.getEnabled());
        }
        return Result.ok(llmProviderService.toggleEnabled(id, target));
    }

    @Operation(summary = "实时连通性测试")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "LLM", action = "TEST_PROVIDER")
    @PostMapping("/{id}/test")
    public Result<Map<String, Object>> testConnection(@PathVariable Long id) {
        return Result.ok(llmProviderService.testConnection(id));
    }
}
