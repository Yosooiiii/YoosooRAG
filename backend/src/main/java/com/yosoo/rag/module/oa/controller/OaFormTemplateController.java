package com.yosoo.rag.module.oa.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.oa.dto.OaFormTemplateRequest;
import com.yosoo.rag.module.oa.entity.OaFormTemplate;
import com.yosoo.rag.module.oa.service.OaFormTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "10. OA 动态表单引擎 (JSON Schema Form Builder)")
@RestController
@RequestMapping("/api/oa/forms")
@RequiredArgsConstructor
public class OaFormTemplateController {

    private final OaFormTemplateService formTemplateService;

    @Operation(summary = "查询全部动态表单模板（设计器管理用）")
    @GetMapping
    public Result<List<OaFormTemplate>> listAll() {
        return Result.ok(formTemplateService.listAll());
    }

    @Operation(summary = "查询已启用的动态表单模板（发起审批选择用）")
    @GetMapping("/enabled")
    public Result<List<OaFormTemplate>> listEnabled() {
        return Result.ok(formTemplateService.listEnabled());
    }

    @Operation(summary = "查询动态表单详情")
    @GetMapping("/{id}")
    public Result<OaFormTemplate> getDetail(@PathVariable Long id) {
        return Result.ok(formTemplateService.getById(id));
    }

    @Operation(summary = "创建动态表单模板")
    @PreAuthorize("@ss.hasAnyRole('ADMIN','MANAGER')")
    @AuditLog(module = "OA_FORM", action = "CREATE_FORM")
    @PostMapping
    public Result<OaFormTemplate> create(@Valid @RequestBody OaFormTemplateRequest req) {
        return Result.ok(formTemplateService.create(req, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新动态表单模板")
    @PreAuthorize("@ss.hasAnyRole('ADMIN','MANAGER')")
    @AuditLog(module = "OA_FORM", action = "UPDATE_FORM")
    @PutMapping("/{id}")
    public Result<OaFormTemplate> update(@PathVariable Long id, @Valid @RequestBody OaFormTemplateRequest req) {
        return Result.ok(formTemplateService.update(id, req, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除动态表单模板")
    @PreAuthorize("@ss.hasAnyRole('ADMIN','MANAGER')")
    @AuditLog(module = "OA_FORM", action = "DELETE_FORM")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        formTemplateService.delete(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }
}
