package com.yosoo.rag.module.oa.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.BatchCompleteRequest;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.ProcessTimelineVO;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.dto.TransferTaskRequest;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.service.OaApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Tag(name = "4. OA 审批流与 AI 合规预审 (Flowable 7)")
@RestController
@RequestMapping("/api/oa/approvals")
@RequiredArgsConstructor
public class OaApprovalController {

    private final OaApprovalService approvalService;

    @Operation(summary = "发起审批单（支持差旅报销 / 请假 / 采购 / 合同用印）")
    @PreventDuplicate(seconds = 3)
    @AuditLog(module = "OA", action = "SUBMIT_ORDER")
    @PostMapping
    public Result<OaApprovalOrder> submit(@Valid @RequestBody SubmitApprovalRequest request) {
        return Result.ok(approvalService.submitOrder(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询我发起的审批单")
    @GetMapping("/mine")
    public Result<List<OaApprovalOrder>> listMine(
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String keyword) {
        return Result.ok(approvalService.listMyOrders(
                SecurityContextHelper.getCurrentUser(), bizType, status, riskLevel, keyword));
    }

    @Operation(summary = "查询全部审批单（非管理角色仅返回本人单据）")
    @GetMapping("/all")
    public Result<List<OaApprovalOrder>> listAll(
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String keyword) {
        return Result.ok(approvalService.listAllOrders(
                SecurityContextHelper.getCurrentUser(), bizType, status, riskLevel, keyword));
    }

    @Operation(summary = "查询当前用户待办审批任务")
    @GetMapping("/todo")
    public Result<List<ApprovalTaskVO>> listTodo() {
        return Result.ok(approvalService.listTodoTasks(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询审批单详情")
    @GetMapping("/{id}")
    public Result<OaApprovalOrder> getDetail(@PathVariable Long id) {
        return Result.ok(approvalService.getOrder(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询审批流转时间轴")
    @GetMapping("/{id}/timeline")
    public Result<List<ProcessTimelineVO>> getTimeline(@PathVariable Long id) {
        return Result.ok(approvalService.getTimeline(id));
    }

    @Operation(summary = "办理审批任务（同意 / 驳回）")
    @PreventDuplicate(seconds = 3)
    @AuditLog(module = "OA", action = "COMPLETE_TASK")
    @PostMapping("/tasks/{taskId}/complete")
    public Result<OaApprovalOrder> complete(@PathVariable String taskId,
                                            @Valid @RequestBody CompleteTaskRequest request) {
        return Result.ok(approvalService.completeTask(taskId, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "批量办理审批任务（同意 / 驳回）")
    @PostMapping("/tasks/batch-complete")
    public Result<Map<String, Object>> batchComplete(@Valid @RequestBody BatchCompleteRequest request) {
        return Result.ok(approvalService.batchCompleteTasks(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "转交审批任务")
    @PostMapping("/tasks/{taskId}/transfer")
    public Result<OaApprovalOrder> transfer(@PathVariable String taskId,
                                            @Valid @RequestBody TransferTaskRequest request) {
        return Result.ok(approvalService.transferTask(taskId, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "撤回审批单")
    @PostMapping("/{id}/withdraw")
    public Result<OaApprovalOrder> withdraw(@PathVariable Long id) {
        return Result.ok(approvalService.withdrawOrder(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "重新执行 AI 合规预审")
    @PostMapping("/{id}/re-audit")
    public Result<OaApprovalOrder> reAudit(@PathVariable Long id) {
        return Result.ok(approvalService.reAuditOrder(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "导出审批单 CSV")
    @GetMapping(value = "/export", produces = "text/csv; charset=UTF-8")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) String status) {
        String csv = approvalService.exportCsv(SecurityContextHelper.getCurrentUser(), bizType, status);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("oa-approvals.csv", StandardCharsets.UTF_8)
                .build());
        return ResponseEntity.ok()
                .headers(headers)
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
