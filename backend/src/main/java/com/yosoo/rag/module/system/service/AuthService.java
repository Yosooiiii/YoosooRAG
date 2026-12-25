package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.JwtTokenProvider;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.trace.TraceIdFilter;
import com.yosoo.rag.common.util.IpUaUtil;
import com.yosoo.rag.module.monitor.service.AlertWebhookService;
import com.yosoo.rag.module.monitor.service.IpBlockService;
import com.yosoo.rag.module.system.dto.ChangePasswordRequest;
import com.yosoo.rag.module.system.dto.LoginRequest;
import com.yosoo.rag.module.system.dto.LoginResponse;
import com.yosoo.rag.module.system.dto.MenuTreeVO;
import com.yosoo.rag.module.system.dto.ProfileUpdateRequest;
import com.yosoo.rag.module.system.dto.UserVO;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.entity.SysLoginLog;
import com.yosoo.rag.module.system.entity.SysMenu;
import com.yosoo.rag.module.system.entity.SysRole;
import com.yosoo.rag.module.system.entity.SysRoleMenu;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysDeptMapper;
import com.yosoo.rag.module.system.mapper.SysLoginLogMapper;
import com.yosoo.rag.module.system.mapper.SysMenuMapper;
import com.yosoo.rag.module.system.mapper.SysRoleMapper;
import com.yosoo.rag.module.system.mapper.SysRoleMenuMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final SysLoginLogMapper loginLogMapper;
    private final SysRoleMapper roleMapper;
    private final SysRoleMenuMapper roleMenuMapper;
    private final SysMenuMapper menuMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AuditLogService auditLogService;
    private final OnlineSessionService onlineSessionService;
    private final SysConfigService configService;
    private final ObjectProvider<IpBlockService> ipBlockServiceProvider;
    private final ObjectProvider<AlertWebhookService> alertWebhookProvider;

    public LoginResponse login(LoginRequest request) {
        return login(request, null);
    }

    public LoginResponse login(LoginRequest request, HttpServletRequest httpRequest) {
        long startMs = System.currentTimeMillis();
        String clientIp = IpUaUtil.getClientIp(httpRequest);
        String ua = httpRequest != null ? httpRequest.getHeader("User-Agent") : "";
        String browser = IpUaUtil.parseBrowser(ua);
        String os = IpUaUtil.parseOs(ua);
        String username = request.getUsername().trim();

        IpBlockService ipBlockService = ipBlockServiceProvider.getIfAvailable();
        if (ipBlockService != null && ipBlockService.isBlocked(clientIp)) {
            recordLoginLog(username, clientIp, browser, os, "FAIL", "IP 已被安全策略封禁", startMs);
            throw new BusinessException(ErrorCode.FORBIDDEN, "当前 IP 已被安全策略封禁，请联系管理员");
        }

        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)
        );
        if (user == null) {
            recordLoginLog(username, clientIp, browser, os, "FAIL", "用户名或密码错误", startMs);
            throw new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }

        LocalDateTime now = LocalDateTime.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            recordLoginLog(username, clientIp, browser, os, "FAIL", "账号处于锁定状态", startMs);
            throw new BusinessException(ErrorCode.AUTH_ACCOUNT_LOCKED, "账号已临时锁定，请稍后再试或联系管理员解锁");
        }
        if (!Boolean.TRUE.equals(user.getEnabled())) {
            recordLoginLog(username, clientIp, browser, os, "FAIL", "账号已被禁用", startMs);
            throw new BusinessException(ErrorCode.AUTH_USER_DISABLED);
        }

        if (!passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            int maxFailures = Math.max(1, configService.getInt("security.login_max_failures", 5));
            int lockMinutes = Math.max(1, configService.getInt("security.lock_minutes", 15));
            int nextFail = (user.getLoginFailCount() != null ? user.getLoginFailCount() : 0) + 1;
            LocalDateTime lockedUntil = nextFail >= maxFailures ? now.plusMinutes(lockMinutes) : null;

            userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                    .eq(SysUser::getId, user.getId())
                    .set(SysUser::getLoginFailCount, nextFail)
                    .set(SysUser::getLockedUntil, lockedUntil)
                    .set(SysUser::getUpdatedAt, now));

            if (lockedUntil != null) {
                recordLoginLog(username, clientIp, browser, os, "FAIL",
                        "连续密码错误 " + nextFail + " 次，账号已锁定 " + lockMinutes + " 分钟", startMs);
                try {
                    AlertWebhookService webhook = alertWebhookProvider.getIfAvailable();
                    if (webhook != null) {
                        webhook.sendAlert(
                                "账号暴力破解锁定预警",
                                String.format("账号 `%s`（IP: %s）连续登录失败 %d 次，已自动锁定 %d 分钟。",
                                        username, clientIp, nextFail, lockMinutes)
                        );
                    }
                } catch (Exception ignored) {
                }
                throw new BusinessException(ErrorCode.AUTH_ACCOUNT_LOCKED,
                        "连续登录失败 " + nextFail + " 次，账号已锁定 " + lockMinutes + " 分钟");
            }
            recordLoginLog(username, clientIp, browser, os, "FAIL",
                    "密码错误 (" + nextFail + "/" + maxFailures + ")", startMs);
            throw new BusinessException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }

        userMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, user.getId())
                .set(SysUser::getLoginFailCount, 0)
                .set(SysUser::getLockedUntil, null)
                .set(SysUser::getLastLoginAt, now)
                .set(SysUser::getLastLoginIp, clientIp)
                .set(SysUser::getUpdatedAt, now));

        SysDept dept = deptMapper.selectById(user.getDeptId());
        String deptName = dept != null ? dept.getDeptName() : "";
        Set<String> permissions = onlineSessionService.loadPermissions(user.getRoleCode());
        String tokenId = UUID.randomUUID().toString().replace("-", "");

        LoginUser loginUser = LoginUser.builder()
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .deptId(user.getDeptId())
                .roleCode(user.getRoleCode())
                .tokenId(tokenId)
                .permissions(permissions)
                .build();

        String token = jwtTokenProvider.generateToken(loginUser);
        onlineSessionService.createSession(loginUser, deptName, clientIp, ua, jwtTokenProvider.calculateExpiry());
        recordLoginLog(username, clientIp, browser, os, "SUCCESS", "登录成功", startMs);
        auditLogService.record(loginUser, "SYSTEM", "LOGIN", String.valueOf(user.getId()), "用户登录: " + user.getUsername());

        return LoginResponse.builder()
                .token(token)
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .phone(user.getPhone())
                .deptId(user.getDeptId())
                .deptName(deptName)
                .roleCode(user.getRoleCode())
                .permissions(permissions)
                .build();
    }

    public void logout(LoginUser currentUser) {
        if (currentUser == null) {
            return;
        }
        onlineSessionService.revokeToken(currentUser.getTokenId());
        auditLogService.record(currentUser, "SYSTEM", "LOGOUT", String.valueOf(currentUser.getUserId()),
                "退出登录: " + currentUser.getUsername());
    }

    public Map<String, Object> getUserMenus(LoginUser currentUser) {
        Set<String> permissions = onlineSessionService.loadPermissions(currentUser.getRoleCode());
        List<SysMenu> menus;
        if (currentUser.isAdmin()) {
            menus = menuMapper.selectList(new LambdaQueryWrapper<SysMenu>()
                    .eq(SysMenu::getEnabled, true)
                    .eq(SysMenu::getVisible, true)
                    .ne(SysMenu::getMenuType, "F")
                    .orderByAsc(SysMenu::getSortOrder, SysMenu::getId));
        } else {
            SysRole role = roleMapper.selectOne(new LambdaQueryWrapper<SysRole>()
                    .eq(SysRole::getRoleCode, currentUser.getRoleCode())
                    .eq(SysRole::getEnabled, true));
            if (role == null) {
                menus = List.of();
            } else {
                List<Long> menuIds = roleMenuMapper.selectList(new LambdaQueryWrapper<SysRoleMenu>()
                                .eq(SysRoleMenu::getRoleId, role.getId()))
                        .stream()
                        .map(SysRoleMenu::getMenuId)
                        .toList();
                menus = menuIds.isEmpty() ? List.of() : menuMapper.selectList(new LambdaQueryWrapper<SysMenu>()
                        .in(SysMenu::getId, menuIds)
                        .eq(SysMenu::getEnabled, true)
                        .eq(SysMenu::getVisible, true)
                        .ne(SysMenu::getMenuType, "F")
                        .orderByAsc(SysMenu::getSortOrder, SysMenu::getId));
            }
        }
        List<MenuTreeVO> tree = buildMenuTree(menus, true);
        return Map.of("menus", tree, "permissions", permissions);
    }

    public UserVO getProfile(LoginUser currentUser) {
        SysUser user = userMapper.selectById(currentUser.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        return toUserVO(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public UserVO updateProfile(LoginUser currentUser, ProfileUpdateRequest request) {
        SysUser user = userMapper.selectById(currentUser.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        user.setNickname(request.getNickname().trim());
        user.setEmail(request.getEmail());
        user.setPhone(request.getPhone());
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);

        auditLogService.record(currentUser, "SYSTEM", "UPDATE_PROFILE", String.valueOf(user.getId()), "更新个人资料");
        return toUserVO(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public void changePassword(LoginUser currentUser, ChangePasswordRequest request) {
        SysUser user = userMapper.selectById(currentUser.getUserId());
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "用户不存在");
        }
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "原密码不正确");
        }
        validatePasswordComplexity(request.getNewPassword());
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);

        onlineSessionService.revokeOtherSessions(user.getId(), currentUser.getTokenId());
        auditLogService.record(currentUser, "SYSTEM", "CHANGE_PASSWORD", String.valueOf(user.getId()), "修改个人密码");
    }

    private void validatePasswordComplexity(String password) {
        if (!"true".equalsIgnoreCase(configService.getString("security.password_require_complex", "false"))) {
            return;
        }
        boolean hasLetter = password != null && password.matches(".*[A-Za-z].*");
        boolean hasDigit = password != null && password.matches(".*\\d.*");
        if (password == null || password.length() < 8 || !hasLetter || !hasDigit) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "密码须不少于8位且同时包含字母和数字");
        }
    }

    public List<SysDept> listDepts() {
        return deptMapper.selectList(new LambdaQueryWrapper<SysDept>().orderByAsc(SysDept::getSortOrder, SysDept::getId));
    }

    private void recordLoginLog(String username, String ip, String browser, String os,
                                String status, String message, long startMs) {
        SysLoginLog logEntry = new SysLoginLog();
        logEntry.setTraceId(MDC.get(TraceIdFilter.MDC_KEY));
        logEntry.setUsername(username);
        logEntry.setClientIp(ip);
        logEntry.setBrowser(browser);
        logEntry.setOs(os);
        logEntry.setStatus(status);
        logEntry.setMessage(message);
        logEntry.setCostMs(Math.max(0L, System.currentTimeMillis() - startMs));
        logEntry.setCreatedAt(LocalDateTime.now());
        loginLogMapper.insert(logEntry);
    }

    static List<MenuTreeVO> buildMenuTree(List<SysMenu> menus, boolean pruneEmptyDirs) {
        Map<Long, MenuTreeVO> nodeMap = new LinkedHashMap<>();
        for (SysMenu m : menus) {
            nodeMap.put(m.getId(), MenuTreeVO.builder()
                    .id(m.getId())
                    .parentId(m.getParentId() != null ? m.getParentId() : 0L)
                    .menuName(m.getMenuName())
                    .menuType(m.getMenuType())
                    .path(m.getPath())
                    .component(m.getComponent())
                    .perms(m.getPerms())
                    .icon(m.getIcon())
                    .sortOrder(m.getSortOrder())
                    .visible(m.getVisible())
                    .enabled(m.getEnabled())
                    .children(new ArrayList<>())
                    .build());
        }
        List<MenuTreeVO> roots = new ArrayList<>();
        for (MenuTreeVO node : nodeMap.values()) {
            MenuTreeVO parent = nodeMap.get(node.getParentId());
            if (parent != null) {
                parent.getChildren().add(node);
            } else {
                roots.add(node);
            }
        }
        if (pruneEmptyDirs) {
            roots.removeIf(r -> "M".equalsIgnoreCase(r.getMenuType()) && r.getChildren().isEmpty());
        }
        return roots;
    }

    private UserVO toUserVO(SysUser user) {
        SysDept dept = deptMapper.selectById(user.getDeptId());
        boolean locked = user.getLockedUntil() != null && user.getLockedUntil().isAfter(LocalDateTime.now());
        return UserVO.builder()
                .id(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .email(user.getEmail())
                .phone(user.getPhone())
                .deptId(user.getDeptId())
                .deptName(dept != null ? dept.getDeptName() : "")
                .roleCode(user.getRoleCode())
                .enabled(user.getEnabled())
                .loginFailCount(user.getLoginFailCount() != null ? user.getLoginFailCount() : 0)
                .lockedUntil(user.getLockedUntil())
                .locked(locked)
                .lastLoginAt(user.getLastLoginAt())
                .lastLoginIp(user.getLastLoginIp())
                .createdAt(user.getCreatedAt())
                .build();
    }
}
