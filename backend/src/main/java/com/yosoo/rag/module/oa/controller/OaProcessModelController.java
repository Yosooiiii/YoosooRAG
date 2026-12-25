package com.yosoo.rag.module.oa.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.RateLimit;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.oa.dto.AiWorkflowGenerateRequest;
import com.yosoo.rag.module.oa.dto.AiWorkflowGenerateResponse;
import com.yosoo.rag.module.oa.dto.ProcessModelRequest;
import com.yosoo.rag.module.oa.entity.OaProcessModel;
import com.yosoo.rag.module.oa.service.AiWorkflowGeneratorService;
import com.yosoo.rag.module.oa.service.OaProcessModelService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "4. OA 审批流与 AI 合规预审 (Flowable 7)")
@RestController
@RequestMapping("/api/oa/models")
@RequiredArgsConstructor
public class OaProcessModelController {

    private final OaProcessModelService modelService;
    private final AiWorkflowGeneratorService aiWorkflowGeneratorService;

    @Operation(summary = "查询全部自定义流程模型")
    @GetMapping
    public Result<List<OaProcessModel>> listModels() {
        return Result.ok(modelService.listModels());
    }

    @Operation(summary = "查询单个自定义流程模型详情")
    @GetMapping("/{id}")
    public Result<OaProcessModel> getModel(@PathVariable Long id) {
        return Result.ok(modelService.getModel(id));
    }

    @Operation(summary = "创建自定义流程模型")
    @PreAuthorize("@ss.hasPerm('oa:process:design')")
    @AuditLog(module = "OA", action = "CREATE_WORKFLOW_MODEL")
    @PostMapping
    public Result<OaProcessModel> createModel(@Valid @RequestBody ProcessModelRequest request) {
        return Result.ok(modelService.createModel(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新自定义流程模型")
    @PreAuthorize("@ss.hasPerm('oa:process:design')")
    @AuditLog(module = "OA", action = "UPDATE_WORKFLOW_MODEL")
    @PutMapping("/{id}")
    public Result<OaProcessModel> updateModel(@PathVariable Long id,
                                              @Valid @RequestBody ProcessModelRequest request) {
        return Result.ok(modelService.updateModel(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除自定义流程模型")
    @PreAuthorize("@ss.hasPerm('oa:process:design')")
    @AuditLog(module = "OA", action = "DELETE_WORKFLOW_MODEL")
    @DeleteMapping("/{id}")
    public Result<Void> deleteModel(@PathVariable Long id) {
        modelService.deleteModel(id);
        return Result.ok();
    }

    @Operation(summary = "实时预览生成的 BPMN 2.0 XML")
    @PreAuthorize("@ss.hasPerm('oa:process:design')")
    @PostMapping("/preview-xml")
    public Result<Map<String, String>> previewXml(@RequestBody ProcessModelRequest request) {
        String xml = modelService.previewXml(request);
        return Result.ok(Map.of("bpmnXml", xml));
    }

    @Operation(summary = "编译并动态部署流程模型至 Flowable 7 引擎")
    @PreAuthorize("@ss.hasPerm('oa:process:design')")
    @AuditLog(module = "OA", action = "DEPLOY_WORKFLOW_MODEL")
    @PostMapping("/{id}/deploy")
    public Result<OaProcessModel> deployModel(@PathVariable Long id) {
        return Result.ok(modelService.deployModel(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "AI 自然语言自动生成可视化流程图")
    @RateLimit(key = "oa:ai-workflow", permitsPerMinute = 15)
    @PreAuthorize("@ss.hasPerm('oa:process:design')")
    @AuditLog(module = "OA", action = "AI_GENERATE_WORKFLOW")
    @PostMapping("/ai-generate")
    public Result<AiWorkflowGenerateResponse> aiGenerate(@Valid @RequestBody AiWorkflowGenerateRequest request) {
        return Result.ok(aiWorkflowGeneratorService.generate(request, SecurityContextHelper.getCurrentUser()));
    }
}
