package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.MenuRequest;
import com.yosoo.rag.module.system.dto.MenuTreeVO;
import com.yosoo.rag.module.system.dto.RoleMenuAssignRequest;
import com.yosoo.rag.module.system.dto.RoleRequest;
import com.yosoo.rag.module.system.entity.SysMenu;
import com.yosoo.rag.module.system.entity.SysRole;
import com.yosoo.rag.module.system.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "7. 角色与菜单权限管理")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class RoleMenuController {

    private final AdminService adminService;

    @Operation(summary = "查询角色列表")
    @PreAuthorize("@ss.hasPerm('sys:role:list')")
    @GetMapping("/roles")
    public Result<List<SysRole>> listRoles() {
        return Result.ok(adminService.listRoles());
    }

    @Operation(summary = "新增角色")
    @PreAuthorize("@ss.hasPerm('sys:role:edit')")
    @PreventDuplicate
    @AuditLog(module = "RBAC", action = "CREATE_ROLE")
    @PostMapping("/roles")
    public Result<SysRole> createRole(@Valid @RequestBody RoleRequest request) {
        return Result.ok(adminService.createRole(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑角色")
    @PreAuthorize("@ss.hasPerm('sys:role:edit')")
    @AuditLog(module = "RBAC", action = "UPDATE_ROLE")
    @PutMapping("/roles/{id}")
    public Result<SysRole> updateRole(@PathVariable Long id, @Valid @RequestBody RoleRequest request) {
        return Result.ok(adminService.updateRole(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除角色")
    @PreAuthorize("@ss.hasPerm('sys:role:edit')")
    @AuditLog(module = "RBAC", action = "DELETE_ROLE")
    @DeleteMapping("/roles/{id}")
    public Result<Void> deleteRole(@PathVariable Long id) {
        adminService.deleteRole(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "获取角色已授权菜单 ID 列表")
    @PreAuthorize("@ss.hasPerm('sys:role:list')")
    @GetMapping("/roles/{id}/menus")
    public Result<List<Long>> getRoleMenus(@PathVariable Long id) {
        return Result.ok(adminService.getRoleMenuIds(id));
    }

    @Operation(summary = "保存角色菜单权限与数据范围")
    @PreAuthorize("@ss.hasPerm('sys:role:edit')")
    @AuditLog(module = "RBAC", action = "ASSIGN_ROLE_MENUS")
    @PutMapping("/roles/{id}/menus")
    public Result<Void> assignRoleMenus(@PathVariable Long id, @RequestBody RoleMenuAssignRequest request) {
        adminService.assignRoleMenus(id, request, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "查询全量菜单权限树")
    @PreAuthorize("@ss.hasAnyPerm('sys:menu:list', 'sys:role:list')")
    @GetMapping("/menus/tree")
    public Result<List<MenuTreeVO>> getMenuTree() {
        return Result.ok(adminService.getMenuTree());
    }

    @Operation(summary = "新增菜单或按钮权限")
    @PreAuthorize("@ss.hasPerm('sys:menu:edit')")
    @PreventDuplicate
    @AuditLog(module = "RBAC", action = "CREATE_MENU")
    @PostMapping("/menus")
    public Result<SysMenu> createMenu(@Valid @RequestBody MenuRequest request) {
        return Result.ok(adminService.createMenu(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑菜单或按钮权限")
    @PreAuthorize("@ss.hasPerm('sys:menu:edit')")
    @AuditLog(module = "RBAC", action = "UPDATE_MENU")
    @PutMapping("/menus/{id}")
    public Result<SysMenu> updateMenu(@PathVariable Long id, @Valid @RequestBody MenuRequest request) {
        return Result.ok(adminService.updateMenu(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除菜单或按钮权限")
    @PreAuthorize("@ss.hasPerm('sys:menu:edit')")
    @AuditLog(module = "RBAC", action = "DELETE_MENU")
    @DeleteMapping("/menus/{id}")
    public Result<Void> deleteMenu(@PathVariable Long id) {
        adminService.deleteMenu(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }
}
