package com.yosoo.rag.module.rag.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.rag.dto.BatchDeleteRequest;
import com.yosoo.rag.module.rag.dto.CategoryRequest;
import com.yosoo.rag.module.rag.dto.ChunkUpdateRequest;
import com.yosoo.rag.module.rag.dto.CreateTextDocRequest;
import com.yosoo.rag.module.rag.dto.DocUpdateRequest;
import com.yosoo.rag.module.rag.dto.RagDebugSearchRequest;
import com.yosoo.rag.module.rag.dto.RagDebugSearchVO;
import com.yosoo.rag.module.rag.dto.ReindexRequest;
import com.yosoo.rag.module.rag.entity.KbCategory;
import com.yosoo.rag.module.rag.entity.KbChunk;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.pipeline.HybridRetriever;
import com.yosoo.rag.module.rag.service.KnowledgeDocService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@Tag(name = "2. 企业知识库与 Chunk Studio")
@RestController
@RequestMapping("/api/rag")
@RequiredArgsConstructor
public class KnowledgeDocController {

    private final KnowledgeDocService knowledgeDocService;
    private final HybridRetriever hybridRetriever;

    @Operation(summary = "查询知识库分类列表")
    @GetMapping("/categories")
    public Result<List<KbCategory>> listCategories() {
        return Result.ok(knowledgeDocService.listCategories());
    }

    @Operation(summary = "创建知识库分类")
    @PostMapping("/categories")
    public Result<KbCategory> createCategory(@Valid @RequestBody CategoryRequest request) {
        return Result.ok(knowledgeDocService.createCategory(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除知识库分类")
    @DeleteMapping("/categories/{id}")
    public Result<Void> deleteCategory(@PathVariable Long id) {
        knowledgeDocService.deleteCategory(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "查询当前用户有权访问的知识库文档列表")
    @GetMapping("/docs")
    public Result<List<KnowledgeDoc>> listDocs(@RequestParam(required = false) Long categoryId,
                                               @RequestParam(required = false) String visibility,
                                               @RequestParam(required = false) String keyword) {
        return Result.ok(knowledgeDocService.listAccessibleDocs(
                SecurityContextHelper.getCurrentUser(), categoryId, visibility, keyword
        ));
    }

    @Operation(summary = "上传制度文档并执行解析、切片与索引入库")
    @PostMapping(value = "/docs/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<KnowledgeDoc> upload(@RequestPart("file") MultipartFile file,
                                       @RequestParam(required = false) String title,
                                       @RequestParam(required = false) Long categoryId,
                                       @RequestParam(defaultValue = "PUBLIC") String visibility,
                                       @RequestParam(defaultValue = "INTERNAL") String securityLvl,
                                       @RequestParam(required = false) Integer chunkSize,
                                       @RequestParam(required = false) Integer chunkOverlap) {
        return Result.ok(knowledgeDocService.uploadAndIndex(
                file, title, categoryId, visibility, securityLvl, chunkSize, chunkOverlap,
                SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "更新文档元数据并同步下级切片权限与分类")
    @PutMapping("/docs/{id}")
    public Result<KnowledgeDoc> updateDoc(@PathVariable Long id, @RequestBody DocUpdateRequest request) {
        return Result.ok(knowledgeDocService.updateDoc(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除指定知识库文档及其全部切片")
    @DeleteMapping("/docs/{id}")
    public Result<Void> deleteDoc(@PathVariable Long id) {
        knowledgeDocService.deleteDoc(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "查看指定文档的切片列表")
    @GetMapping("/docs/{id}/chunks")
    public Result<List<KbChunk>> listChunks(@PathVariable Long id) {
        return Result.ok(knowledgeDocService.listChunks(id, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "人工修订单个知识库切片内容")
    @PutMapping("/chunks/{chunkId}")
    public Result<KbChunk> updateChunk(@PathVariable Long chunkId, @Valid @RequestBody ChunkUpdateRequest request) {
        return Result.ok(knowledgeDocService.updateChunk(chunkId, request.getContent(), SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "按新参数重新切分并重建文档索引")
    @PostMapping("/docs/{id}/reindex")
    public Result<KnowledgeDoc> reindexDoc(@PathVariable Long id,
                                           @RequestBody(required = false) ReindexRequest request) {
        Integer chunkSize = request != null ? request.getChunkSize() : null;
        Integer chunkOverlap = request != null ? request.getChunkOverlap() : null;
        return Result.ok(knowledgeDocService.reindexDoc(id, chunkSize, chunkOverlap, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "在线创建 Markdown 制度文档并切片入库")
    @PostMapping("/docs/create-text")
    public Result<KnowledgeDoc> createTextDoc(@Valid @RequestBody CreateTextDocRequest request) {
        return Result.ok(knowledgeDocService.createMarkdownDoc(
                request.getTitle(),
                request.getContent(),
                request.getCategoryId(),
                request.getVisibility(),
                request.getSecurityLvl(),
                request.getChunkSize(),
                request.getChunkOverlap(),
                SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "批量删除有权限的知识库文档及其切片")
    @PostMapping("/docs/batch-delete")
    public Result<Map<String, Object>> batchDeleteDocs(@Valid @RequestBody BatchDeleteRequest request) {
        return Result.ok(knowledgeDocService.batchDeleteDocs(request.getIds(), SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "切换知识库文档生效状态（ACTIVE / DEPRECATED）")
    @PostMapping("/docs/{id}/status")
    public Result<KnowledgeDoc> toggleDocStatus(@PathVariable Long id, @RequestParam String status) {
        return Result.ok(knowledgeDocService.toggleEffectiveStatus(id, status, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "知识库健康度与差评问答概览")
    @GetMapping("/health")
    public Result<Map<String, Object>> healthOverview() {
        return Result.ok(knowledgeDocService.getHealthOverview(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "RAG 检索与 ACL 权限模拟调试沙箱")
    @PostMapping("/debug/search")
    public Result<RagDebugSearchVO> debugSearch(@Valid @RequestBody RagDebugSearchRequest request) {
        return Result.ok(hybridRetriever.debugRetrieve(request, SecurityContextHelper.getCurrentUser()));
    }
}
