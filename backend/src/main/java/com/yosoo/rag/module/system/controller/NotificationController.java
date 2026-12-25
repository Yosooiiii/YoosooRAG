package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.entity.SysNotification;
import com.yosoo.rag.module.system.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "7. 站内消息通知")
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @Operation(summary = "查询当前用户的站内通知列表")
    @GetMapping
    public Result<List<SysNotification>> list(@RequestParam(defaultValue = "false") boolean unreadOnly) {
        Long userId = SecurityContextHelper.getCurrentUser().getUserId();
        return Result.ok(notificationService.listMine(userId, unreadOnly));
    }

    @Operation(summary = "查询当前用户未读通知数量")
    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount() {
        Long userId = SecurityContextHelper.getCurrentUser().getUserId();
        return Result.ok(Map.of("count", notificationService.countUnread(userId)));
    }

    @Operation(summary = "标记单条通知为已读")
    @PostMapping("/{id}/read")
    public Result<Void> markRead(@PathVariable Long id) {
        Long userId = SecurityContextHelper.getCurrentUser().getUserId();
        notificationService.markRead(id, userId);
        return Result.ok();
    }

    @Operation(summary = "一键标记全部通知为已读")
    @PostMapping("/read-all")
    public Result<Void> markAllRead() {
        Long userId = SecurityContextHelper.getCurrentUser().getUserId();
        notificationService.markAllRead(userId);
        return Result.ok();
    }
}
