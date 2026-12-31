package com.yosoo.rag.module.oa.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.annotation.RateLimit;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.BatchCompleteRequest;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.OaDiagramVO;
import com.yosoo.rag.module.oa.dto.OaStatsVO;
import com.yosoo.rag.module.oa.dto.ProcessTimelineVO;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.dto.TransferTaskRequest;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.service.OaApprovalService;
import com.yosoo.rag.module.system.entity.SysFileRecord;
import com.yosoo.rag.module.system.service.StorageFileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Tag(name = "4. OA 审批流与 AI 合规预审 (Flowable 7)")
@RestController
@RequestMapping("/api/oa/approvals")
@RequiredArgsConstructor
public class OaApprovalController {

    private final OaApprovalService approvalService;
    private final StorageFileService storageFileService;

    @Operation(summary = "发起审批单（支持差旅报销 / 请假 / 采购 / 合同用印 / 附件 / 抄送）")
    @PreventDuplicate(seconds = 3)
    @AuditLog(module = "OA", action = "SUBMIT_ORDER")
    @PostMapping
    public Result<OaApprovalOrder> submit(@Valid @RequestBody SubmitApprovalRequest request) {
        return Result.ok(approvalService.submitOrder(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询审批工作台指标统计")
    @GetMapping("/stats")
    public Result<OaStatsVO> stats() {
        return Result.ok(approvalService.getStats(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询可转交与抄送的同事列表（所有登录用户可用）")
    @GetMapping("/transfer-candidates")
    public Result<List<Map<String, Object>>> transferCandidates() {
        return Result.ok(approvalService.listTransferCandidates(SecurityContextHelper.getCurrentUser()));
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

    @Operation(summary = "查询全部审批单（按数据权限隔离：管理/财务全局、部门经理本部门、员工本人及抄送）")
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

    @Operation(summary = "查询当前用户已办审批记录")
    @GetMapping("/done")
    public Result<List<ApprovalTaskVO>> listDone() {
        return Result.ok(approvalService.listDoneTasks(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询审批单详情")
    @GetMapping("/{id}")
    public Result<OaApprovalOrder> getDetail(@PathVariable Long id) {
        return Result.ok(approvalService.getOrder(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询审批流转时间轴（含权限校验）")
    @GetMapping("/{id}/timeline")
    public Result<List<ProcessTimelineVO>> getTimeline(@PathVariable Long id) {
        return Result.ok(approvalService.getTimeline(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询可视化流程节点图与实时高亮状态")
    @GetMapping("/{id}/diagram")
    public Result<OaDiagramVO> getDiagram(@PathVariable Long id) {
        return Result.ok(approvalService.getDiagram(id, SecurityContextHelper.getCurrentUser()));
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

    @Operation(summary = "退回审批单至申请人修改重提")
    @PreventDuplicate(seconds = 3)
    @AuditLog(module = "OA", action = "RETURN_TASK")
    @PostMapping("/tasks/{taskId}/return")
    public Result<OaApprovalOrder> returnToApplicant(@PathVariable String taskId,
                                                     @Valid @RequestBody CompleteTaskRequest request) {
        return Result.ok(approvalService.returnTask(taskId, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "修改并重新提交被退回/已撤回的审批单")
    @PreventDuplicate(seconds = 3)
    @AuditLog(module = "OA", action = "RESUBMIT_ORDER")
    @PostMapping("/{id}/resubmit")
    public Result<OaApprovalOrder> resubmit(@PathVariable Long id,
                                            @Valid @RequestBody SubmitApprovalRequest request) {
        return Result.ok(approvalService.resubmitOrder(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "撤回审批单")
    @PostMapping("/{id}/withdraw")
    public Result<OaApprovalOrder> withdraw(@PathVariable Long id) {
        return Result.ok(approvalService.withdrawOrder(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "一键催办当前审批节点")
    @RateLimit(key = "oa:remind", permitsPerMinute = 10)
    @PostMapping("/{id}/remind")
    public Result<Void> remind(@PathVariable Long id) {
        approvalService.remindOrder(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "重新执行 AI 合规预审")
    @PostMapping("/{id}/re-audit")
    public Result<OaApprovalOrder> reAudit(@PathVariable Long id) {
        return Result.ok(approvalService.reAuditOrder(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "上传审批单附件（发票 / 合同 / 证明材料）")
    @AuditLog(module = "OA", action = "UPLOAD_ATTACHMENT")
    @PostMapping(value = "/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<SysFileRecord> uploadAttachment(@RequestParam("file") MultipartFile file) {
        return Result.ok(storageFileService.uploadFile(file, "OA_ATTACHMENT", SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "下载审批单附件")
    @GetMapping("/attachments/{fileId}/download")
    public ResponseEntity<Resource> downloadAttachment(@PathVariable Long fileId) {
        StorageFileService.FileDownload download = storageFileService.downloadFile(fileId);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(download.record().getOriginalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(download.resource());
    }

    @Operation(summary = "导出审批单 CSV（支持全部筛选条件）")
    @GetMapping(value = "/export", produces = "text/csv; charset=UTF-8")
    public ResponseEntity<byte[]> exportCsv(
            @RequestParam(required = false) String bizType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String keyword) {
        String csv = approvalService.exportCsv(
                SecurityContextHelper.getCurrentUser(), bizType, status, riskLevel, keyword);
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
