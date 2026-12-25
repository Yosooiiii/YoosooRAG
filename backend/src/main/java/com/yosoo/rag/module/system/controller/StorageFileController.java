package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.StorageConfigRequest;
import com.yosoo.rag.module.system.entity.SysFileRecord;
import com.yosoo.rag.module.system.entity.SysStorageConfig;
import com.yosoo.rag.module.system.service.StorageFileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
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

@Tag(name = "9. 对象存储配置与统一文件库")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class StorageFileController {

    private final StorageFileService storageFileService;

    @Operation(summary = "查询对象存储配置列表（密钥自动脱敏）")
    @PreAuthorize("@ss.hasPerm('sys:storage:list')")
    @GetMapping("/storage")
    public Result<List<SysStorageConfig>> listStorageConfigs() {
        return Result.ok(storageFileService.listStorageConfigs());
    }

    @Operation(summary = "新增对象存储配置")
    @PreAuthorize("@ss.hasPerm('sys:storage:edit')")
    @PreventDuplicate
    @AuditLog(module = "STORAGE", action = "CREATE_STORAGE")
    @PostMapping("/storage")
    public Result<SysStorageConfig> createStorageConfig(@Valid @RequestBody StorageConfigRequest request) {
        return Result.ok(storageFileService.createStorageConfig(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新对象存储配置")
    @PreAuthorize("@ss.hasPerm('sys:storage:edit')")
    @AuditLog(module = "STORAGE", action = "UPDATE_STORAGE")
    @PutMapping("/storage/{id}")
    public Result<SysStorageConfig> updateStorageConfig(@PathVariable Long id,
                                                        @Valid @RequestBody StorageConfigRequest request) {
        return Result.ok(storageFileService.updateStorageConfig(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除对象存储配置")
    @PreAuthorize("@ss.hasPerm('sys:storage:edit')")
    @AuditLog(module = "STORAGE", action = "DELETE_STORAGE")
    @DeleteMapping("/storage/{id}")
    public Result<Void> deleteStorageConfig(@PathVariable Long id) {
        storageFileService.deleteStorageConfig(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "设为默认对象存储引擎")
    @PreAuthorize("@ss.hasPerm('sys:storage:edit')")
    @AuditLog(module = "STORAGE", action = "SET_DEFAULT_STORAGE")
    @PostMapping("/storage/{id}/set-default")
    public Result<SysStorageConfig> setDefaultStorage(@PathVariable Long id) {
        return Result.ok(storageFileService.setDefaultStorage(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "检测对象存储连通性与权限")
    @PreAuthorize("@ss.hasPerm('sys:storage:list')")
    @PostMapping("/storage/{id}/test")
    public Result<Map<String, Object>> testStorageConnection(@PathVariable Long id) {
        return Result.ok(storageFileService.testStorageConnection(id));
    }

    @Operation(summary = "分页查询统一文件库记录")
    @PreAuthorize("@ss.hasPerm('sys:storage:list')")
    @GetMapping("/files")
    public Result<PageResult<SysFileRecord>> pageFiles(@RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) String bizModule,
                                                       @RequestParam(required = false) String fileExt,
                                                       @RequestParam(defaultValue = "1") int pageNum,
                                                       @RequestParam(defaultValue = "10") int pageSize) {
        return Result.ok(storageFileService.pageFiles(keyword, bizModule, fileExt, pageNum, pageSize));
    }

    @Operation(summary = "上传文件至统一文件库")
    @PreAuthorize("@ss.hasPerm('sys:storage:edit')")
    @AuditLog(module = "FILE", action = "UPLOAD_FILE")
    @PostMapping(value = "/files/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<SysFileRecord> uploadFile(@RequestParam("file") MultipartFile file,
                                            @RequestParam(defaultValue = "SYSTEM") String bizModule) {
        return Result.ok(storageFileService.uploadFile(file, bizModule, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "下载统一文件库文件")
    @PreAuthorize("@ss.hasPerm('sys:storage:list')")
    @GetMapping("/files/{id}/download")
    public ResponseEntity<Resource> downloadFile(@PathVariable Long id) {
        StorageFileService.FileDownload download = storageFileService.downloadFile(id);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(download.record().getOriginalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(download.resource());
    }

    @Operation(summary = "删除统一文件库记录与物理文件")
    @PreAuthorize("@ss.hasPerm('sys:storage:edit')")
    @AuditLog(module = "FILE", action = "DELETE_FILE")
    @DeleteMapping("/files/{id}")
    public Result<Void> deleteFile(@PathVariable Long id) {
        storageFileService.deleteFile(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "获取统一文件库容量与格式分布统计")
    @PreAuthorize("@ss.hasPerm('sys:storage:list')")
    @GetMapping("/files/stats")
    public Result<Map<String, Object>> getFileStats() {
        return Result.ok(storageFileService.getFileStats());
    }
}
