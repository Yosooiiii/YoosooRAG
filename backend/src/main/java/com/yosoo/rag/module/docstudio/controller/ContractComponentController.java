package com.yosoo.rag.module.docstudio.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.docstudio.dto.ContractComponentRequest;
import com.yosoo.rag.module.docstudio.entity.ContractComponent;
import com.yosoo.rag.module.docstudio.service.ContractComponentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "12. 原子组件工坊与自定义组件库 (Component Studio)")
@RestController
@RequestMapping("/api/doc-studio/components")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "yosoo.modules", name = "docstudio", havingValue = "true", matchIfMissing = true)
public class ContractComponentController {

    private final ContractComponentService componentService;

    @Operation(summary = "查询全部自定义复合组件")
    @GetMapping
    public Result<List<ContractComponent>> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword) {
        return Result.ok(componentService.listAll(category, keyword));
    }

    @Operation(summary = "查询组件详情")
    @GetMapping("/{id}")
    public Result<ContractComponent> detail(@PathVariable Long id) {
        return Result.ok(componentService.getById(id));
    }

    @Operation(summary = "创建自定义复合组件")
    @AuditLog(module = "COMPONENT_STUDIO", action = "CREATE_COMPONENT")
    @PostMapping
    public Result<ContractComponent> create(@Valid @RequestBody ContractComponentRequest req) {
        return Result.ok(componentService.create(req, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新自定义复合组件")
    @AuditLog(module = "COMPONENT_STUDIO", action = "UPDATE_COMPONENT")
    @PutMapping("/{id}")
    public Result<ContractComponent> update(@PathVariable Long id, @Valid @RequestBody ContractComponentRequest req) {
        return Result.ok(componentService.update(id, req, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "克隆组件副本")
    @PostMapping("/{id}/clone")
    public Result<ContractComponent> cloneComponent(@PathVariable Long id) {
        return Result.ok(componentService.cloneComponent(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "记录组件使用次数")
    @PostMapping("/{id}/use")
    public Result<ContractComponent> recordUsage(@PathVariable Long id) {
        return Result.ok(componentService.recordUsage(id));
    }

    @Operation(summary = "删除自定义组件")
    @AuditLog(module = "COMPONENT_STUDIO", action = "DELETE_COMPONENT")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        componentService.delete(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }
}
