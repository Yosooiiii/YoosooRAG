package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.security.SessionAuthorityProvider;
import com.yosoo.rag.common.util.IpUaUtil;
import com.yosoo.rag.module.system.entity.SysMenu;
import com.yosoo.rag.module.system.entity.SysOnlineSession;
import com.yosoo.rag.module.system.entity.SysRole;
import com.yosoo.rag.module.system.entity.SysRoleMenu;
import com.yosoo.rag.module.system.mapper.SysMenuMapper;
import com.yosoo.rag.module.system.mapper.SysOnlineSessionMapper;
import com.yosoo.rag.module.system.mapper.SysRoleMapper;
import com.yosoo.rag.module.system.mapper.SysRoleMenuMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class OnlineSessionService implements SessionAuthorityProvider {

    private static final String REVOKED_CACHE = "sys:session:revoked";
    private static final String ROLE_PERMS_CACHE = "sys:role:perms";
    private static final long TOUCH_THROTTLE_MS = 60_000L;

    private final CacheManager cacheManager;
    private final SysOnlineSessionMapper sessionMapper;
    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysMenuMapper menuMapper;

    private final ConcurrentHashMap<String, Long> lastTouchMap = new ConcurrentHashMap<>();

    public void createSession(LoginUser user, String deptName, String ip, String ua, LocalDateTime expireAt) {
        LocalDateTime now = LocalDateTime.now();
        SysOnlineSession session = new SysOnlineSession();
        session.setTokenId(user.getTokenId());
        session.setUserId(user.getUserId());
        session.setUsername(user.getUsername());
        session.setNickname(user.getNickname());
        session.setDeptName(deptName);
        session.setRoleCode(user.getRoleCode());
        session.setClientIp(ip);
        session.setBrowser(IpUaUtil.parseBrowser(ua));
        session.setOs(IpUaUtil.parseOs(ua));
        session.setLoginTime(now);
        session.setLastActiveAt(now);
        session.setExpireAt(expireAt);
        session.setRevoked(false);
        sessionMapper.insert(session);
        lastTouchMap.put(user.getTokenId(), System.currentTimeMillis());
    }

    @Override
    public boolean isTokenRevoked(String tokenId) {
        if (!StringUtils.hasText(tokenId)) {
            return false;
        }
        Cache cache = cacheManager.getCache(REVOKED_CACHE);
        if (cache != null && Boolean.TRUE.equals(cache.get(tokenId, Boolean.class))) {
            return true;
        }
        SysOnlineSession session = sessionMapper.selectOne(
                new LambdaQueryWrapper<SysOnlineSession>().eq(SysOnlineSession::getTokenId, tokenId)
        );
        if (session == null) {
            return false;
        }
        boolean revoked = Boolean.TRUE.equals(session.getRevoked())
                || (session.getExpireAt() != null && session.getExpireAt().isBefore(LocalDateTime.now()));
        if (revoked && cache != null) {
            cache.put(tokenId, Boolean.TRUE);
        }
        return revoked;
    }

    public void revokeToken(String tokenId) {
        if (!StringUtils.hasText(tokenId)) {
            return;
        }
        sessionMapper.update(null, new LambdaUpdateWrapper<SysOnlineSession>()
                .eq(SysOnlineSession::getTokenId, tokenId)
                .set(SysOnlineSession::getRevoked, true));
        markRevokedInCache(tokenId);
        lastTouchMap.remove(tokenId);
    }

    public void revokeUserSessions(Long userId) {
        if (userId == null) {
            return;
        }
        List<SysOnlineSession> active = sessionMapper.selectList(
                new LambdaQueryWrapper<SysOnlineSession>()
                        .eq(SysOnlineSession::getUserId, userId)
                        .eq(SysOnlineSession::getRevoked, false)
        );
        if (active.isEmpty()) {
            return;
        }
        sessionMapper.update(null, new LambdaUpdateWrapper<SysOnlineSession>()
                .eq(SysOnlineSession::getUserId, userId)
                .eq(SysOnlineSession::getRevoked, false)
                .set(SysOnlineSession::getRevoked, true));
        for (SysOnlineSession s : active) {
            markRevokedInCache(s.getTokenId());
            lastTouchMap.remove(s.getTokenId());
        }
    }

    public void revokeOtherSessions(Long userId, String keepTokenId) {
        if (userId == null) {
            return;
        }
        LambdaQueryWrapper<SysOnlineSession> query = new LambdaQueryWrapper<SysOnlineSession>()
                .eq(SysOnlineSession::getUserId, userId)
                .eq(SysOnlineSession::getRevoked, false);
        if (StringUtils.hasText(keepTokenId)) {
            query.ne(SysOnlineSession::getTokenId, keepTokenId);
        }
        List<SysOnlineSession> others = sessionMapper.selectList(query);
        if (others.isEmpty()) {
            return;
        }
        LambdaUpdateWrapper<SysOnlineSession> update = new LambdaUpdateWrapper<SysOnlineSession>()
                .eq(SysOnlineSession::getUserId, userId)
                .eq(SysOnlineSession::getRevoked, false)
                .set(SysOnlineSession::getRevoked, true);
        if (StringUtils.hasText(keepTokenId)) {
            update.ne(SysOnlineSession::getTokenId, keepTokenId);
        }
        sessionMapper.update(null, update);
        for (SysOnlineSession s : others) {
            markRevokedInCache(s.getTokenId());
            lastTouchMap.remove(s.getTokenId());
        }
    }

    @Override
    public void touchSession(String tokenId) {
        if (!StringUtils.hasText(tokenId)) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        Long prev = lastTouchMap.get(tokenId);
        if (prev != null && (nowMs - prev) < TOUCH_THROTTLE_MS) {
            return;
        }
        if (lastTouchMap.size() > 5000) {
            lastTouchMap.clear();
        }
        lastTouchMap.put(tokenId, nowMs);
        try {
            sessionMapper.update(null, new LambdaUpdateWrapper<SysOnlineSession>()
                    .eq(SysOnlineSession::getTokenId, tokenId)
                    .eq(SysOnlineSession::getRevoked, false)
                    .set(SysOnlineSession::getLastActiveAt, LocalDateTime.now()));
        } catch (Exception ex) {
            log.debug("刷新会话活跃时间失败: {}", ex.getMessage());
        }
    }

    @Override
    @Cacheable(value = ROLE_PERMS_CACHE, key = "#roleCode")
    public Set<String> loadPermissions(String roleCode) {
        if (!StringUtils.hasText(roleCode)) {
            return Set.of();
        }
        List<SysMenu> menus;
        if ("ADMIN".equalsIgnoreCase(roleCode)) {
            menus = menuMapper.selectList(new LambdaQueryWrapper<SysMenu>()
                    .eq(SysMenu::getEnabled, true));
        } else {
            SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                    .eq(SysRole::getRoleCode, roleCode.trim().toUpperCase())
                    .eq(SysRole::getEnabled, true));
            if (role == null) {
                return Set.of();
            }
            List<Long> menuIds = roleMenuMapper.selectList(new LambdaQueryWrapper<SysRoleMenu>()
                            .eq(SysRoleMenu::getRoleId, role.getId()))
                    .stream()
                    .map(SysRoleMenu::getMenuId)
                    .toList();
            if (menuIds.isEmpty()) {
                return Set.of();
            }
            menus = menuMapper.selectList(new LambdaQueryWrapper<SysMenu>()
                    .in(SysMenu::getId, menuIds)
                    .eq(SysMenu::getEnabled, true));
        }
        return menus.stream()
                .map(SysMenu::getPerms)
                .filter(StringUtils::hasText)
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    public void evictRolePermCache() {
        Cache cache = cacheManager.getCache(ROLE_PERMS_CACHE);
        if (cache != null) {
            cache.clear();
        }
    }

    private void markRevokedInCache(String tokenId) {
        if (!StringUtils.hasText(tokenId)) {
            return;
        }
        Cache cache = cacheManager.getCache(REVOKED_CACHE);
        if (cache != null) {
            cache.put(tokenId, Boolean.TRUE);
        }
    }
}
