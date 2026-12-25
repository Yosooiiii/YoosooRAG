package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.annotation.RateLimit;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.ChangePasswordRequest;
import com.yosoo.rag.module.system.dto.LoginRequest;
import com.yosoo.rag.module.system.dto.LoginResponse;
import com.yosoo.rag.module.system.dto.ProfileUpdateRequest;
import com.yosoo.rag.module.system.dto.UserVO;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "1. 系统认证与个人中心")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "账号密码登录，换取 JWT 令牌")
    @RateLimit(key = "auth:login", permitsPerMinute = 30, scope = RateLimit.Scope.IP)
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        return Result.ok(authService.login(request, httpRequest));
    }

    @Operation(summary = "退出登录并吊销当前令牌")
    @PostMapping("/logout")
    public Result<Void> logout() {
        authService.logout(SecurityContextHelper.getCurrentUserOrNull());
        return Result.ok();
    }

    @Operation(summary = "获取当前用户动态菜单树与按钮权限")
    @GetMapping("/menus")
    public Result<Map<String, Object>> menus() {
        return Result.ok(authService.getUserMenus(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "获取当前登录用户信息")
    @GetMapping("/me")
    public Result<UserVO> me() {
        return Result.ok(authService.getProfile(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新当前用户个人资料")
    @PutMapping("/profile")
    public Result<UserVO> updateProfile(@Valid @RequestBody ProfileUpdateRequest request) {
        return Result.ok(authService.updateProfile(SecurityContextHelper.getCurrentUser(), request));
    }

    @Operation(summary = "修改当前用户密码")
    @PutMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(SecurityContextHelper.getCurrentUser(), request);
        return Result.ok();
    }

    @Operation(summary = "获取组织部门列表")
    @GetMapping("/depts")
    public Result<List<SysDept>> listDepts() {
        return Result.ok(authService.listDepts());
    }
}
