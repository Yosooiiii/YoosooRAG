package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.system.dto.DictDataRequest;
import com.yosoo.rag.module.system.dto.DictTypeRequest;
import com.yosoo.rag.module.system.entity.SysDictData;
import com.yosoo.rag.module.system.entity.SysDictType;
import com.yosoo.rag.module.system.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "8. 数据字典管理")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class DictController {

    private final AdminService adminService;

    @Operation(summary = "查询字典类型列表")
    @PreAuthorize("@ss.hasPerm('sys:dict:list')")
    @GetMapping("/admin/dicts/types")
    public Result<List<SysDictType>> listDictTypes(@RequestParam(required = false) String keyword) {
        return Result.ok(adminService.listDictTypes(keyword));
    }

    @Operation(summary = "新增字典类型")
    @PreAuthorize("@ss.hasPerm('sys:dict:edit')")
    @PreventDuplicate
    @AuditLog(module = "DICT", action = "CREATE_DICT_TYPE")
    @PostMapping("/admin/dicts/types")
    public Result<SysDictType> createDictType(@Valid @RequestBody DictTypeRequest request) {
        return Result.ok(adminService.createDictType(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑字典类型")
    @PreAuthorize("@ss.hasPerm('sys:dict:edit')")
    @AuditLog(module = "DICT", action = "UPDATE_DICT_TYPE")
    @PutMapping("/admin/dicts/types/{id}")
    public Result<SysDictType> updateDictType(@PathVariable Long id, @Valid @RequestBody DictTypeRequest request) {
        return Result.ok(adminService.updateDictType(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除字典类型")
    @PreAuthorize("@ss.hasPerm('sys:dict:edit')")
    @AuditLog(module = "DICT", action = "DELETE_DICT_TYPE")
    @DeleteMapping("/admin/dicts/types/{id}")
    public Result<Void> deleteDictType(@PathVariable Long id) {
        adminService.deleteDictType(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "按字典类型查询全部数据项")
    @PreAuthorize("@ss.hasPerm('sys:dict:list')")
    @GetMapping("/admin/dicts/data/{dictType}")
    public Result<List<SysDictData>> listDictData(@PathVariable String dictType) {
        return Result.ok(adminService.listDictData(dictType));
    }

    @Operation(summary = "新增字典数据项")
    @PreAuthorize("@ss.hasPerm('sys:dict:edit')")
    @PreventDuplicate
    @AuditLog(module = "DICT", action = "CREATE_DICT_DATA")
    @PostMapping("/admin/dicts/data")
    public Result<SysDictData> createDictData(@Valid @RequestBody DictDataRequest request) {
        return Result.ok(adminService.createDictData(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "编辑字典数据项")
    @PreAuthorize("@ss.hasPerm('sys:dict:edit')")
    @AuditLog(module = "DICT", action = "UPDATE_DICT_DATA")
    @PutMapping("/admin/dicts/data/{id}")
    public Result<SysDictData> updateDictData(@PathVariable Long id, @Valid @RequestBody DictDataRequest request) {
        return Result.ok(adminService.updateDictData(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除字典数据项")
    @PreAuthorize("@ss.hasPerm('sys:dict:edit')")
    @AuditLog(module = "DICT", action = "DELETE_DICT_DATA")
    @DeleteMapping("/admin/dicts/data/{id}")
    public Result<Void> deleteDictData(@PathVariable Long id) {
        adminService.deleteDictData(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "业务端按字典类型查询启用项")
    @GetMapping("/dicts/{dictType}")
    public Result<List<SysDictData>> getPublicDict(@PathVariable String dictType) {
        return Result.ok(adminService.listEnabledDictData(dictType));
    }
}
