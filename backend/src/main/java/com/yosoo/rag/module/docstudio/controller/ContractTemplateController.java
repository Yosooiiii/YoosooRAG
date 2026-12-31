package com.yosoo.rag.module.docstudio.controller;

import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.docstudio.dto.ContractTemplateRequest;
import com.yosoo.rag.module.docstudio.entity.ContractTemplate;
import com.yosoo.rag.module.docstudio.service.ContractDocAiParserService;
import com.yosoo.rag.module.docstudio.service.ContractTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@Tag(name = "11. 可视化拖拽合同模板画板 (Contract Template Studio)")
@RestController
@RequestMapping("/api/doc-studio/contract-templates")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "yosoo.modules", name = "docstudio", havingValue = "true", matchIfMissing = true)
public class ContractTemplateController {

    private final ContractTemplateService contractTemplateService;
    private final ContractDocAiParserService contractDocAiParserService;

    @Operation(summary = "查询合同模板列表")
    @GetMapping
    public Result<List<ContractTemplate>> list(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String keyword) {
        return Result.ok(contractTemplateService.listAll(category, keyword));
    }

    @Operation(summary = "查询合同模板详情")
    @GetMapping("/{id}")
    public Result<ContractTemplate> detail(@PathVariable Long id) {
        return Result.ok(contractTemplateService.getById(id));
    }

    @Operation(summary = "积木报表风格业务引用渲染：按模板 ID + 业务参数(orderId 等)返回模板与装配后的实时变量")
    @GetMapping("/{id}/business-view")
    public Result<Map<String, Object>> businessView(@PathVariable Long id,
                                                    @RequestParam(required = false) Map<String, String> params) {
        return Result.ok(contractTemplateService.resolveForBusinessView(id, params));
    }

    @Operation(summary = "新建可视化合同模板")
    @AuditLog(module = "CONTRACT_STUDIO", action = "CREATE_TEMPLATE")
    @PostMapping
    public Result<ContractTemplate> create(@Valid @RequestBody ContractTemplateRequest req) {
        return Result.ok(contractTemplateService.create(req, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新可视化合同模板")
    @AuditLog(module = "CONTRACT_STUDIO", action = "UPDATE_TEMPLATE")
    @PutMapping("/{id}")
    public Result<ContractTemplate> update(@PathVariable Long id, @Valid @RequestBody ContractTemplateRequest req) {
        return Result.ok(contractTemplateService.update(id, req, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "克隆合同模板")
    @PostMapping("/{id}/clone")
    public Result<ContractTemplate> cloneTemplate(@PathVariable Long id) {
        return Result.ok(contractTemplateService.cloneTemplate(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "记录模板使用次数")
    @PostMapping("/{id}/use")
    public Result<ContractTemplate> recordUsage(@PathVariable Long id) {
        return Result.ok(contractTemplateService.recordUsage(id));
    }

    @Operation(summary = "查询可供合同变量联动的数据库记录与预设 SQL 模板")
    @GetMapping("/data-sources")
    public Result<Map<String, Object>> dataSources() {
        return Result.ok(contractTemplateService.listBindableDataSources());
    }

    @Operation(summary = "多数据集去重并发执行：同一接口/SQL 供多个变量共享，仅请求 1 次")
    @PostMapping("/datasets/execute")
    @SuppressWarnings("unchecked")
    public Result<Map<String, Object>> executeDataSets(@RequestBody Map<String, Object> body) {
        List<Map<String, Object>> datasets = body.get("datasets") instanceof List<?> list
                ? (List<Map<String, Object>>) list : List.of();
        Map<String, String> params = body.get("params") instanceof Map<?, ?> map
                ? (Map<String, String>) map : Map.of();
        return Result.ok(contractTemplateService.executeDataSetsBatch(
                datasets, params, SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "执行安全只读 SELECT SQL 为合同变量与表格实时填充数据库数值")
    @PostMapping("/sql-bind")
    public Result<Map<String, Object>> sqlBind(@RequestBody Map<String, String> body) {
        return Result.ok(contractTemplateService.executeReadOnlySqlBind(
                body.get("sql"), SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "调用外部/内部 HTTP REST 接口为合同变量与表格实时填充 JSON 数据")
    @PostMapping("/api-bind")
    public Result<Map<String, Object>> apiBind(@RequestBody Map<String, String> body) {
        return Result.ok(contractTemplateService.executeApiBind(
                body.get("url"),
                body.get("method"),
                body.get("headersJson"),
                body.get("bodyJson"),
                SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "AI 合同条款润色 / 法务增强 / 甲方权益保护 / 精简")
    @PostMapping("/ai-polish")
    public Result<Map<String, Object>> aiPolish(@RequestBody Map<String, String> body) {
        return Result.ok(contractTemplateService.aiPolishClause(
                body.get("title"),
                body.get("content"),
                body.get("mode"),
                SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "AI 合同结构与法务风险体检（结合企业制度知识库）")
    @PostMapping("/ai-review")
    public Result<Map<String, Object>> aiReview(@RequestBody Map<String, String> body) {
        return Result.ok(contractTemplateService.aiReviewContract(
                body.get("name"),
                body.get("blocksJson"),
                SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "AI 解析上传的 PDF / Word 合同文档并自动拆解拼装为可视化组件与变量")
    @AuditLog(module = "CONTRACT_STUDIO", action = "AI_PARSE_DOC")
    @PostMapping(value = "/ai-parse-doc", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<Map<String, Object>> aiParseDoc(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "parameterize", defaultValue = "true") boolean parameterize) {
        return Result.ok(contractDocAiParserService.parseDocumentToContractBlocks(
                file, parameterize, SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "删除合同模板")
    @AuditLog(module = "CONTRACT_STUDIO", action = "DELETE_TEMPLATE")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        contractTemplateService.delete(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }
}
