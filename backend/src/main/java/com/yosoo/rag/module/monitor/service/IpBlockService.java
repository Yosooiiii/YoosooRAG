package com.yosoo.rag.module.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.entity.SysOnlineSession;
import com.yosoo.rag.module.system.mapper.SysOnlineSessionMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import com.yosoo.rag.module.system.service.OnlineSessionService;
import com.yosoo.rag.module.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class IpBlockService {

    private static final String CONFIG_KEY = "security.blocked_ips";
    private static final Set<String> PROTECTED_IPS = Set.of("127.0.0.1", "0:0:0:0:0:0:0:1", "::1", "localhost");

    private final SysConfigService configService;
    private final SysOnlineSessionMapper sessionMapper;
    private final OnlineSessionService onlineSessionService;
    private final AuditLogService auditLogService;

    public List<String> listBlockedIps() {
        String raw = configService.getString(CONFIG_KEY, "");
        if (!StringUtils.hasText(raw)) {
            return List.of();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .distinct()
                .toList();
    }

    public boolean isBlocked(String ip) {
        if (!StringUtils.hasText(ip)) {
            return false;
        }
        String target = ip.trim();
        return listBlockedIps().contains(target);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> blockIp(String ip, LoginUser operator) {
        if (!StringUtils.hasText(ip)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "待封禁 IP 不能为空");
        }
        String target = ip.trim();
        if (PROTECTED_IPS.contains(target.toLowerCase(Locale.ROOT))) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "禁止封禁本地回环地址: " + target);
        }

        Set<String> ips = new LinkedHashSet<>(listBlockedIps());
        ips.add(target);
        String operatorName = operator != null ? operator.getUsername() : "system";
        configService.batchUpdate(Map.of(CONFIG_KEY, String.join(",", ips)), operatorName);

        List<SysOnlineSession> active = sessionMapper.selectList(
                new LambdaQueryWrapper<SysOnlineSession>()
                        .eq(SysOnlineSession::getClientIp, target)
                        .eq(SysOnlineSession::getRevoked, false)
        );
        for (SysOnlineSession s : active) {
            onlineSessionService.revokeToken(s.getTokenId());
        }

        if (operator != null) {
            auditLogService.record(operator, "MONITOR", "BLOCK_IP", target,
                    "封禁 IP 并强制下线活跃会话数: " + active.size());
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("ip", target);
        res.put("kickedSessions", active.size());
        res.put("blockedIps", new ArrayList<>(ips));
        return res;
    }

    @Transactional(rollbackFor = Exception.class)
    public List<String> unblockIp(String ip, LoginUser operator) {
        if (!StringUtils.hasText(ip)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "待解封 IP 不能为空");
        }
        String target = ip.trim();
        Set<String> ips = new LinkedHashSet<>(listBlockedIps());
        ips.remove(target);
        String operatorName = operator != null ? operator.getUsername() : "system";
        configService.batchUpdate(Map.of(CONFIG_KEY, String.join(",", ips)), operatorName);

        if (operator != null) {
            auditLogService.record(operator, "MONITOR", "UNBLOCK_IP", target, "解除 IP 封禁: " + target);
        }
        return new ArrayList<>(ips);
    }
}
