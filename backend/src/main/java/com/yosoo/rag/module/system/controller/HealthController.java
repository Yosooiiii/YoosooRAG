package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.config.YosooProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "0. 健康检查")
@RestController
@RequestMapping("/api/health")
@RequiredArgsConstructor
public class HealthController {

    private final YosooProperties properties;

    @Value("${spring.ai.openai.chat.options.model:deepseek-chat}")
    private String chatModel;

    @Operation(summary = "服务运行状态探针")
    @GetMapping
    public Result<Map<String, Object>> health() {
        return Result.ok(Map.of(
                "status", "UP",
                "service", "yosoo-rag-backend",
                "aiMockMode", properties.getAi().isMockEnabled(),
                "chatModel", chatModel
        ));
    }
}
