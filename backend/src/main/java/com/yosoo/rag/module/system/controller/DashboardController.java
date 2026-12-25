package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.DashboardOverviewVO;
import com.yosoo.rag.module.system.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "5. 工作台数据概览")
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;

    @Operation(summary = "获取工作台聚合指标与近 7 日趋势")
    @GetMapping("/overview")
    public Result<DashboardOverviewVO> overview() {
        return Result.ok(dashboardService.getOverview(SecurityContextHelper.getCurrentUser()));
    }
}
