package com.yosoo.rag.module.rag.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.service.KnowledgeDocService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Tag(name = "2. 企业知识库管理 (RAG 离线入库)")
@RestController
@RequestMapping("/api/rag/docs")
@RequiredArgsConstructor
public class KnowledgeDocController {

    private final KnowledgeDocService knowledgeDocService;

    @Operation(summary = "上传制度文档并执行解析、切片与向量入库（支持 PDF/Word/Markdown/TXT）")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Result<KnowledgeDoc> upload(@RequestPart("file") MultipartFile file,
                                       @RequestParam(required = false) String title,
                                       @RequestParam(defaultValue = "PUBLIC") String visibility,
                                       @RequestParam(defaultValue = "INTERNAL") String securityLvl) {
        return Result.ok(knowledgeDocService.uploadAndIndex(
                file, title, visibility, securityLvl, SecurityContextHelper.getCurrentUser()
        ));
    }

    @Operation(summary = "查询当前用户有权访问的知识库文档列表")
    @GetMapping
    public Result<List<KnowledgeDoc>> list() {
        return Result.ok(knowledgeDocService.listAccessibleDocs(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除指定知识库文档")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        knowledgeDocService.deleteDoc(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }
}
