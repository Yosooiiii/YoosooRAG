package com.yosoo.rag.module.monitor.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.monitor.entity.AiQueryLog;
import com.yosoo.rag.module.monitor.service.AiQueryLogService;
import com.yosoo.rag.module.monitor.service.AlertWebhookService;
import com.yosoo.rag.module.monitor.service.IpBlockService;
import com.yosoo.rag.module.monitor.service.MonitorService;
import com.yosoo.rag.module.monitor.vo.OnlineSessionVO;
import com.yosoo.rag.module.monitor.vo.ServerMetricsVO;
import com.yosoo.rag.module.system.entity.SysLoginLog;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "系统监控")
@RestController
@RequestMapping("/api/monitor")
@RequiredArgsConstructor
public class MonitorController {

    private final MonitorService monitorService;
    private final AiQueryLogService aiQueryLogService;
    private final IpBlockService ipBlockService;
    private final AlertWebhookService alertWebhookService;

    @GetMapping("/online")
    @PreAuthorize("@ss.hasPerm('monitor:online:list')")
    public Result<List<OnlineSessionVO>> online() {
        return Result.ok(monitorService.listOnline(SecurityContextHelper.getCurrentUser().getTokenId()));
    }

    @PostMapping("/online/{tokenId}/kick")
    @PreAuthorize("@ss.hasPerm('monitor:online:kick')")
    @AuditLog(module = "MONITOR", action = "KICK_SESSION")
    public Result<Void> kick(@PathVariable String tokenId) {
        monitorService.kick(tokenId, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @PostMapping("/online/user/{userId}/kick")
    @PreAuthorize("@ss.hasPerm('monitor:online:kick')")
    @AuditLog(module = "MONITOR", action = "KICK_USER")
    public Result<Void> kickUser(@PathVariable Long userId) {
        monitorService.kickUser(userId, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @GetMapping("/login-logs")
    @PreAuthorize("@ss.hasPerm('monitor:login:list')")
    public Result<PageResult<SysLoginLog>> loginLogs(@RequestParam(required = false) String status,
                                                     @RequestParam(required = false) String keyword,
                                                     @RequestParam(defaultValue = "1") int pageNum,
                                                     @RequestParam(defaultValue = "20") int pageSize) {
        return Result.ok(monitorService.pageLoginLogs(status, keyword, pageNum, pageSize));
    }

    @GetMapping("/login-logs/stats")
    @PreAuthorize("@ss.hasPerm('monitor:login:list')")
    public Result<Map<String, Object>> loginStats(@RequestParam(defaultValue = "7") int days) {
        return Result.ok(monitorService.loginStats(days));
    }

    @GetMapping("/ai-logs")
    @PreAuthorize("@ss.hasPerm('monitor:ai:list')")
    public Result<PageResult<AiQueryLog>> aiLogs(@RequestParam(required = false) String scene,
                                                 @RequestParam(required = false) String status,
                                                 @RequestParam(required = false) String keyword,
                                                 @RequestParam(required = false) String feedback,
                                                 @RequestParam(required = false) Long deptId,
                                                 @RequestParam(defaultValue = "1") int pageNum,
                                                 @RequestParam(defaultValue = "20") int pageSize) {
        return Result.ok(aiQueryLogService.page(scene, status, keyword, feedback, deptId, pageNum, pageSize));
    }

    @GetMapping("/ai-logs/stats")
    @PreAuthorize("@ss.hasPerm('monitor:ai:list')")
    public Result<Map<String, Object>> aiStats(@RequestParam(defaultValue = "7") int days) {
        return Result.ok(aiQueryLogService.stats(days));
    }

    @GetMapping("/ai-logs/{id}")
    @PreAuthorize("@ss.hasPerm('monitor:ai:list')")
    public Result<AiQueryLog> aiLogDetail(@PathVariable Long id) {
        AiQueryLog row = aiQueryLogService.detail(id);
        if (row == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return Result.ok(row);
    }

    @GetMapping("/server")
    @PreAuthorize("@ss.hasPerm('monitor:server:list')")
    public Result<ServerMetricsVO> server() {
        return Result.ok(monitorService.serverMetrics());
    }

    @GetMapping("/server/history")
    @PreAuthorize("@ss.hasPerm('monitor:server:list')")
    public Result<List<Map<String, Object>>> serverHistory() {
        return Result.ok(monitorService.metricHistory());
    }

    @GetMapping("/security/blocked-ips")
    @PreAuthorize("@ss.hasPerm('monitor:online:list')")
    public Result<List<String>> blockedIps() {
        return Result.ok(ipBlockService.listBlockedIps());
    }

    @PostMapping("/security/block-ip")
    @PreAuthorize("@ss.hasPerm('monitor:online:kick')")
    @AuditLog(module = "MONITOR", action = "BLOCK_IP")
    public Result<Map<String, Object>> blockIp(@RequestBody Map<String, String> body) {
        String ip = body != null ? body.get("ip") : null;
        return Result.ok(ipBlockService.blockIp(ip, SecurityContextHelper.getCurrentUser()));
    }

    @DeleteMapping("/security/block-ip")
    @PreAuthorize("@ss.hasPerm('monitor:online:kick')")
    @AuditLog(module = "MONITOR", action = "UNBLOCK_IP")
    public Result<List<String>> unblockIp(@RequestParam String ip) {
        return Result.ok(ipBlockService.unblockIp(ip, SecurityContextHelper.getCurrentUser()));
    }

    @PostMapping("/alerts/test")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "MONITOR", action = "TEST_ALERT_WEBHOOK")
    public Result<Map<String, Object>> testAlert() {
        return Result.ok(alertWebhookService.sendTestAlert(SecurityContextHelper.getCurrentUser()));
    }
}
