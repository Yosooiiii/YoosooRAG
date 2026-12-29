package com.yosoo.rag.module.docstudio.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.module.docstudio.dto.ComplianceReviewRequest;
import com.yosoo.rag.module.docstudio.dto.DraftGenerateRequest;
import com.yosoo.rag.module.docstudio.dto.DraftReviseRequest;
import com.yosoo.rag.module.docstudio.dto.DraftSaveRequest;
import com.yosoo.rag.module.docstudio.dto.PublishToKbRequest;
import com.yosoo.rag.module.docstudio.entity.AiDocDraft;
import com.yosoo.rag.module.docstudio.service.DocStudioService;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "8. AI 公文写作与合规审查工作台")
@RestController
@RequestMapping("/api/doc-studio")
@PreAuthorize("@ss.hasPerm('doc:studio:use')")
@RequiredArgsConstructor
public class DocStudioController {

    private final DocStudioService docStudioService;

    @Operation(summary = "查询公文草稿列表")
    @GetMapping("/drafts")
    public Result<List<AiDocDraft>> listDrafts() {
        return Result.ok(docStudioService.listDrafts(SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "新建保存公文草稿")
    @PostMapping("/drafts")
    public Result<AiDocDraft> createDraft(@Valid @RequestBody DraftSaveRequest request) {
        return Result.ok(docStudioService.saveDraft(null, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "更新保存公文草稿")
    @PutMapping("/drafts/{id}")
    public Result<AiDocDraft> updateDraft(@PathVariable Long id, @Valid @RequestBody DraftSaveRequest request) {
        return Result.ok(docStudioService.saveDraft(id, request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "删除公文草稿")
    @DeleteMapping("/drafts/{id}")
    public Result<Void> deleteDraft(@PathVariable Long id) {
        docStudioService.deleteDraft(id, SecurityContextHelper.getCurrentUser());
        return Result.ok();
    }

    @Operation(summary = "AI 依据企业制度起草规范公文")
    @PostMapping("/generate")
    public Result<AiDocDraft> generateDraft(@Valid @RequestBody DraftGenerateRequest request) {
        return Result.ok(docStudioService.generateDraft(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "AI 对照企业制度执行文档合规审查")
    @PostMapping("/review")
    public Result<Map<String, Object>> reviewCompliance(@Valid @RequestBody ComplianceReviewRequest request) {
        return Result.ok(docStudioService.reviewCompliance(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "AI 按用户需求多轮对话式修订公文（自动控制上下文窗口）")
    @PostMapping("/revise")
    public Result<Map<String, Object>> reviseDraft(@Valid @RequestBody DraftReviseRequest request) {
        return Result.ok(docStudioService.reviseDraft(request, SecurityContextHelper.getCurrentUser()));
    }

    @Operation(summary = "将公文草稿一键发布至企业知识库")
    @PostMapping("/drafts/{id}/publish-kb")
    public Result<KnowledgeDoc> publishToKb(@PathVariable Long id,
                                            @RequestBody(required = false) PublishToKbRequest request) {
        return Result.ok(docStudioService.publishToKnowledgeBase(id, request, SecurityContextHelper.getCurrentUser()));
    }
}
