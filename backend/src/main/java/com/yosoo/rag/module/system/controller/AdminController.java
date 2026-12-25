package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.DeptAdminRequest;
import com.yosoo.rag.module.system.dto.UserAdminRequest;
import com.yosoo.rag.module.system.dto.UserVO;
import com.yosoo.rag.module.system.entity.SysAuditLog;
import com.yosoo.rag.module.system.entity.SysConfig;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "6. 系统管理与审计日志")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @Operation(summary = "查询用户列表")
    @GetMapping("/users")
    public Result<List<UserVO>> listUsers(@RequestParam(required = false) String keyword,
                                          @RequestParam(required = false) Long deptId) {
        return Result.ok(adminService.listUsers(keyword, deptId));
    }

    @Operation(summary = "新增用户")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/users")
    public Result<UserVO> createUser(@Valid @RequestBody UserAdminRequest request) {
        return Result.ok(adminService.createUser(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑用户")
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/users/{id}")
    public Result<UserVO> updateUser(@PathVariable Long id,
                                     @Valid @RequestBody UserAdminRequest request) {
        return Result.ok(adminService.updateUser(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "重置用户密码")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/users/{id}/reset-password")
    public Result<Void> resetPassword(@PathVariable Long id,
                                      @RequestBody(required = false) Map<String, String> body) {
        String newPassword = null;
        if (body != null) {
            newPassword = body.getOrDefault("password", body.get("newPassword"));
        }
        adminService.resetPassword(id, newPassword, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "删除用户")
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/users/{id}")
    public Result<Void> deleteUser(@PathVariable Long id) {
        adminService.deleteUser(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "查询部门列表")
    @GetMapping("/depts")
    public Result<List<SysDept>> listDepts() {
        return Result.ok(adminService.listDepts());
    }

    @Operation(summary = "新增部门")
    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping("/depts")
    public Result<SysDept> createDept(@Valid @RequestBody DeptAdminRequest request) {
        return Result.ok(adminService.createDept(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑部门")
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/depts/{id}")
    public Result<SysDept> updateDept(@PathVariable Long id,
                                      @Valid @RequestBody DeptAdminRequest request) {
        return Result.ok(adminService.updateDept(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除部门")
    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/depts/{id}")
    public Result<Void> deleteDept(@PathVariable Long id) {
        adminService.deleteDept(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "查询系统运行参数")
    @GetMapping("/configs")
    public Result<List<SysConfig>> listConfigs() {
        return Result.ok(adminService.listConfigs());
    }

    @Operation(summary = "批量更新系统运行参数")
    @PreAuthorize("hasRole('ADMIN')")
    @PutMapping("/configs")
    public Result<List<SysConfig>> updateConfigs(@RequestBody Map<String, String> updates) {
        return Result.ok(adminService.updateConfigs(updates, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询系统审计日志")
    @GetMapping("/audit-logs")
    public Result<List<SysAuditLog>> queryAuditLogs(@RequestParam(required = false) String module,
                                                    @RequestParam(required = false) String keyword,
                                                    @RequestParam(defaultValue = "100") int limit) {
        return Result.ok(adminService.queryAuditLogs(module, keyword, limit));
    }
}
