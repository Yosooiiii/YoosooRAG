package com.yosoo.rag.module.oa.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.service.OaApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "4. OA 审批流与 AI 合规预审 (Flowable 7)")
@RestController
@RequestMapping("/api/oa/approvals")
@RequiredArgsConstructor
public class OaApprovalController {

    private final OaApprovalService approvalService;

    @Operation(summary = "发起差旅/费用报销审批（自动触发 Flowable + AI 合规预审）")
    @PostMapping
    public Result<OaApprovalOrder> submit(@Valid @RequestBody SubmitApprovalRequest request) {
        return Result.ok(approvalService.submitOrder(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询我发起的审批单（管理员可查看全部）")
    @GetMapping("/mine")
    public Result<List<OaApprovalOrder>> listMine() {
        return Result.ok(approvalService.listMyOrders(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询当前角色的待办审批任务（附带 AI 风险预审卡片）")
    @GetMapping("/todo")
    public Result<List<ApprovalTaskVO>> listTodo() {
        return Result.ok(approvalService.listTodoTasks(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "办理指定审批任务（同意 / 驳回）")
    @PostMapping("/tasks/{taskId}/complete")
    public Result<OaApprovalOrder> complete(@PathVariable String taskId,
                                            @Valid @RequestBody CompleteTaskRequest request) {
        return Result.ok(approvalService.completeTask(taskId, request, SecurityContextHelper.getCurrentUser()));
    }
}
