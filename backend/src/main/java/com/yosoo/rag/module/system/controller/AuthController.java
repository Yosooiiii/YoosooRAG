package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.LoginRequest;
import com.yosoo.rag.module.system.dto.LoginResponse;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "1. 系统认证与组织架构")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "账号密码登录，换取 JWT 令牌")
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    @Operation(summary = "获取当前登录用户信息（含部门与角色）")
    @GetMapping("/me")
    public Result<LoginUser> me() {
        return Result.ok(SecurityContextHelper.getCurrentUser());
    }

    @Operation(summary = "获取组织部门列表")
    @GetMapping("/depts")
    public Result<List<SysDept>> listDepts() {
        return Result.ok(authService.listDepts());
    }
}
