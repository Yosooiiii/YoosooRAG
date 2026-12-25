package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yosoo.rag.module.system.entity.SysNotification;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysNotificationMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final SysNotificationMapper notificationMapper;
    private final SysUserMapper userMapper;

    public void notifyUser(Long userId, String type, String title, String content, String bizType, Long bizId) {
        if (userId == null) return;
        SysNotification n = new SysNotification();
        n.setUserId(userId);
        n.setType(type);
        n.setTitle(title);
        n.setContent(content);
        n.setBizType(bizType);
        n.setBizId(bizId);
        n.setIsRead(false);
        n.setCreatedAt(LocalDateTime.now());
        notificationMapper.insert(n);
    }

    public void notifyRole(String roleCode, String type, String title, String content, String bizType, Long bizId) {
        List<SysUser> users = userMapper.selectList(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getRoleCode, roleCode)
                        .eq(SysUser::getEnabled, true)
        );
        for (SysUser u : users) {
            notifyUser(u.getId(), type, title, content, bizType, bizId);
        }
    }

    public List<SysNotification> listMine(Long userId, boolean unreadOnly) {
        LambdaQueryWrapper<SysNotification> w = new LambdaQueryWrapper<SysNotification>()
                .eq(SysNotification::getUserId, userId)
                .orderByDesc(SysNotification::getCreatedAt);
        if (unreadOnly) {
            w.eq(SysNotification::getIsRead, false);
        }
        List<SysNotification> list = notificationMapper.selectList(w);
        return list.size() > 50 ? list.subList(0, 50) : list;
    }

    public long countUnread(Long userId) {
        Long cnt = notificationMapper.selectCount(
                new LambdaQueryWrapper<SysNotification>()
                        .eq(SysNotification::getUserId, userId)
                        .eq(SysNotification::getIsRead, false)
        );
        return cnt != null ? cnt : 0L;
    }

    public void markRead(Long id, Long userId) {
        notificationMapper.update(null, new LambdaUpdateWrapper<SysNotification>()
                .eq(SysNotification::getId, id)
                .eq(SysNotification::getUserId, userId)
                .set(SysNotification::getIsRead, true));
    }

    public void markAllRead(Long userId) {
        notificationMapper.update(null, new LambdaUpdateWrapper<SysNotification>()
                .eq(SysNotification::getUserId, userId)
                .eq(SysNotification::getIsRead, false)
                .set(SysNotification::getIsRead, true));
    }
}
