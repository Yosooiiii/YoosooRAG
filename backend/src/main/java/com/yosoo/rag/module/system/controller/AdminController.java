package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.ConfigCreateRequest;
import com.yosoo.rag.module.system.dto.DeptAdminRequest;
import com.yosoo.rag.module.system.dto.DeptTreeVO;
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
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Tag(name = "6. 系统管理与审计日志")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @Operation(summary = "分页查询用户列表（支持部门树级联过滤）")
    @PreAuthorize("@ss.hasPerm('sys:user:list')")
    @GetMapping("/users")
    public Result<PageResult<UserVO>> listUsers(@RequestParam(required = false) Long deptId,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String roleCode,
                                                @RequestParam(required = false) Boolean enabled,
                                                @RequestParam(defaultValue = "1") int pageNum,
                                                @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(adminService.pageUsers(deptId, keyword, roleCode, enabled, pageNum, pageSize));
    }

    @Operation(summary = "新增用户")
    @PreAuthorize("@ss.hasPerm('sys:user:edit')")
    @PreventDuplicate
    @AuditLog(module = "ADMIN", action = "CREATE_USER")
    @PostMapping("/users")
    public Result<UserVO> createUser(@Valid @RequestBody UserAdminRequest request) {
        return Result.ok(adminService.createUser(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑用户")
    @PreAuthorize("@ss.hasPerm('sys:user:edit')")
    @AuditLog(module = "ADMIN", action = "UPDATE_USER")
    @PutMapping("/users/{id}")
    public Result<UserVO> updateUser(@PathVariable Long id,
                                     @Valid @RequestBody UserAdminRequest request) {
        return Result.ok(adminService.updateUser(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "重置用户密码")
    @PreAuthorize("@ss.hasPerm('sys:user:edit')")
    @AuditLog(module = "ADMIN", action = "RESET_PASSWORD")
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

    @Operation(summary = "解除账号登录失败锁定")
    @PreAuthorize("@ss.hasPerm('sys:user:edit')")
    @PostMapping("/users/{id}/unlock")
    public Result<Void> unlockUser(@PathVariable Long id) {
        adminService.unlockUser(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "删除用户")
    @PreAuthorize("@ss.hasPerm('sys:user:delete')")
    @AuditLog(module = "ADMIN", action = "DELETE_USER")
    @DeleteMapping("/users/{id}")
    public Result<Void> deleteUser(@PathVariable Long id) {
        adminService.deleteUser(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "下载用户批量导入 CSV 模板")
    @GetMapping(value = "/users/import-template", produces = "text/csv; charset=UTF-8")
    public ResponseEntity<byte[]> downloadUserImportTemplate() {
        String csv = adminService.getUserImportTemplate();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename("users-import-template.csv", StandardCharsets.UTF_8)
                .build());
        return ResponseEntity.ok()
                .headers(headers)
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }

    @Operation(summary = "批量导入用户 CSV")
    @PreAuthorize("@ss.hasPerm('sys:user:edit')")
    @AuditLog(module = "SYSTEM", action = "IMPORT_USERS")
    @PostMapping(value = "/users/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<Map<String, Object>> importUsers(@RequestPart("file") MultipartFile file) {
        return Result.ok(adminService.importUsersCsv(file, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "查询部门列表")
    @GetMapping("/depts")
    public Result<List<SysDept>> listDepts() {
        return Result.ok(adminService.listDepts());
    }

    @Operation(summary = "查询组织架构部门树（含人数统计）")
    @GetMapping("/depts/tree")
    public Result<List<DeptTreeVO>> getDeptTree() {
        return Result.ok(adminService.getDeptTree());
    }

    @Operation(summary = "新增部门")
    @PreAuthorize("@ss.hasPerm('sys:dept:edit')")
    @PreventDuplicate
    @AuditLog(module = "ADMIN", action = "CREATE_DEPT")
    @PostMapping("/depts")
    public Result<SysDept> createDept(@Valid @RequestBody DeptAdminRequest request) {
        return Result.ok(adminService.createDept(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑部门")
    @PreAuthorize("@ss.hasPerm('sys:dept:edit')")
    @AuditLog(module = "ADMIN", action = "UPDATE_DEPT")
    @PutMapping("/depts/{id}")
    public Result<SysDept> updateDept(@PathVariable Long id,
                                      @Valid @RequestBody DeptAdminRequest request) {
        return Result.ok(adminService.updateDept(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除部门")
    @PreAuthorize("@ss.hasPerm('sys:dept:edit')")
    @AuditLog(module = "ADMIN", action = "DELETE_DEPT")
    @DeleteMapping("/depts/{id}")
    public Result<Void> deleteDept(@PathVariable Long id) {
        adminService.deleteDept(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "查询系统运行参数")
    @PreAuthorize("@ss.hasPerm('sys:config:list')")
    @GetMapping("/configs")
    public Result<List<SysConfig>> listConfigs() {
        return Result.ok(adminService.listConfigs());
    }

    @Operation(summary = "新增系统运行参数")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @PreventDuplicate
    @AuditLog(module = "ADMIN", action = "CREATE_CONFIG")
    @PostMapping("/configs")
    public Result<SysConfig> createConfig(@Valid @RequestBody ConfigCreateRequest request) {
        return Result.ok(adminService.createConfig(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "批量更新系统运行参数")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "ADMIN", action = "UPDATE_CONFIG")
    @PutMapping("/configs")
    public Result<List<SysConfig>> updateConfigs(@RequestBody Map<String, String> updates) {
        return Result.ok(adminService.updateConfigs(updates, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除系统运行参数")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "ADMIN", action = "DELETE_CONFIG")
    @DeleteMapping("/configs/{id}")
    public Result<Void> deleteConfig(@PathVariable Long id) {
        adminService.deleteConfig(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "刷新系统参数缓存")
    @PreAuthorize("@ss.hasPerm('sys:config:edit')")
    @AuditLog(module = "ADMIN", action = "REFRESH_CONFIG_CACHE")
    @PostMapping("/configs/refresh-cache")
    public Result<Void> refreshConfigCache() {
        adminService.refreshConfigCache(SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "分页查询系统操作审计日志")
    @PreAuthorize("@ss.hasPerm('monitor:audit:list')")
    @GetMapping("/audit-logs")
    public Result<PageResult<SysAuditLog>> queryAuditLogs(@RequestParam(required = false) String module,
                                                          @RequestParam(required = false) String status,
                                                          @RequestParam(required = false) String keyword,
                                                          @RequestParam(defaultValue = "1") int pageNum,
                                                          @RequestParam(defaultValue = "20") int pageSize) {
        return Result.ok(adminService.pageAuditLogs(module, status, keyword, pageNum, pageSize));
    }
}
