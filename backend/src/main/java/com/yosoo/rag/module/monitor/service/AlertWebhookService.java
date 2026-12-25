package com.yosoo.rag.module.monitor.service;

import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.service.AuditLogService;
import com.yosoo.rag.module.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class AlertWebhookService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final SysConfigService configService;
    private final AuditLogService auditLogService;

    @Async("auditLogExecutor")
    public void sendAlert(String title, String content) {
        if (!"true".equalsIgnoreCase(configService.getString("alert.enabled", "false"))) {
            return;
        }
        String url = configService.getString("alert.webhook_url", "").trim();
        if (!StringUtils.hasText(url)) {
            return;
        }
        try {
            postMarkdown(url, title, content);
        } catch (Exception ex) {
            log.warn("告警 Webhook 推送失败 (title={}): {}", title, ex.getMessage());
        }
    }

    public Map<String, Object> sendTestAlert(LoginUser operator) {
        String url = configService.getString("alert.webhook_url", "").trim();
        Map<String, Object> result = new LinkedHashMap<>();
        if (!StringUtils.hasText(url)) {
            result.put("delivered", false);
            result.put("message", "未配置 alert.webhook_url，请先在系统参数中填写 Webhook 地址");
            return result;
        }
        String sender = operator != null ? operator.getUsername() : "system";
        String content = String.format("测试告警由 `%s` 于 %s 触发，用于验证告警通道连通性。",
                sender, LocalDateTime.now().format(TIME_FMT));
        try {
            postMarkdown(url, "YoosooRAG 告警通道测试", content);
            if (operator != null) {
                auditLogService.record(operator, "MONITOR", "TEST_ALERT_WEBHOOK", url, "发送 Webhook 测试告警成功");
            }
            result.put("delivered", true);
            result.put("message", "测试告警已成功推送至 Webhook");
        } catch (Exception ex) {
            log.warn("Webhook 测试告警失败: {}", ex.getMessage());
            result.put("delivered", false);
            result.put("message", "Webhook 推送失败: " + ex.getMessage());
        }
        return result;
    }

    private void postMarkdown(String url, String title, String content) {
        String markdownText = "### " + title + "\n" + content;
        Map<String, Object> payload = Map.of(
                "msgtype", "markdown",
                "markdown", Map.of(
                        "title", title,
                        "text", markdownText,
                        "content", markdownText
                )
        );
        RestClient.create()
                .post()
                .uri(url)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .toBodilessEntity();
    }
}
