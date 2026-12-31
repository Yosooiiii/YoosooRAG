package com.yosoo.rag.module.bi.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.bi.service.BiAnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@Tag(name = "13. 帆软风格智能 BI 看板与 AI 问数 (BI Analytics)")
@RestController
@RequestMapping("/api/bi")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "yosoo.modules", name = "bi", havingValue = "true", matchIfMissing = true)
public class BiAnalyticsController {

    private final BiAnalyticsService biAnalyticsService;

    @Operation(summary = "获取企业级 BI 看板全量多维统计数据")
    @GetMapping("/overview")
    public Result<Map<String, Object>> overview(@RequestParam(defaultValue = "30") int days) {
        return Result.ok(biAnalyticsService.getOverview(days));
    }

    @Operation(summary = "AI 智能问数 (Text-to-SQL + 自动推荐图表 + 经营洞察)")
    @PostMapping("/ai-query")
    public Result<Map<String, Object>> aiQuery(@RequestBody Map<String, String> body) {
        return Result.ok(biAnalyticsService.aiAskData(
                body.get("question"), SecurityContextHelper.getCurrentUser()
        ));
    }
}
