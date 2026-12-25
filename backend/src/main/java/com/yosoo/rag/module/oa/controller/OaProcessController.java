package com.yosoo.rag.module.oa.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.module.oa.dto.ProcessDefinitionVO;
import com.yosoo.rag.module.oa.service.OaApprovalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "4. OA 审批流与 AI 合规预审 (Flowable 7)")
@RestController
@RequestMapping("/api/oa/processes")
@RequiredArgsConstructor
public class OaProcessController {

    private final OaApprovalService approvalService;

    @Operation(summary = "查询已部署的 Flowable 流程定义及活跃实例数")
    @GetMapping
    public Result<List<ProcessDefinitionVO>> listProcesses() {
        return Result.ok(approvalService.listProcessDefinitions());
    }
}
