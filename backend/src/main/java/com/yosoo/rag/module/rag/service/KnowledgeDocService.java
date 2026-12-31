package com.yosoo.rag.module.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.util.FileMagicUtil;
import com.yosoo.rag.module.rag.dto.CategoryRequest;
import com.yosoo.rag.module.rag.dto.DocUpdateRequest;
import com.yosoo.rag.module.rag.entity.KbCategory;
import com.yosoo.rag.module.rag.entity.KbChunk;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.mapper.KbCategoryMapper;
import com.yosoo.rag.module.rag.mapper.KbChunkMapper;
import com.yosoo.rag.module.rag.mapper.KnowledgeDocMapper;
import com.yosoo.rag.module.rag.pipeline.AclFilterBuilder;
import com.yosoo.rag.module.rag.pipeline.DocumentOcrService;
import com.yosoo.rag.module.rag.pipeline.HybridRetriever;
import com.yosoo.rag.module.rag.pipeline.TextChunker;
import com.yosoo.rag.module.system.service.AuditLogService;
import com.yosoo.rag.module.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeDocService {

    private final KbCategoryMapper categoryMapper;
    private final KnowledgeDocMapper knowledgeDocMapper;
    private final KbChunkMapper chunkMapper;
    private final AclFilterBuilder aclFilterBuilder;
    private final DocumentOcrService documentOcrService;
    private final HybridRetriever hybridRetriever;
    private final TextChunker textChunker;
    private final SysConfigService sysConfigService;
    private final AuditLogService auditLogService;
    private final YosooProperties properties;
    private final ObjectProvider<VectorStore> vectorStoreProvider;
    private final JdbcTemplate jdbcTemplate;

    public List<KbCategory> listCategories() {
        return categoryMapper.selectList(
                new LambdaQueryWrapper<KbCategory>().orderByAsc(KbCategory::getSortOrder, KbCategory::getId)
        );
    }

    @Transactional(rollbackFor = Exception.class)
    public KbCategory createCategory(CategoryRequest req, LoginUser user) {
        String name = req.getName().trim();
        String code = req.getCode().trim().toUpperCase();
        Long dup = categoryMapper.selectCount(new LambdaQueryWrapper<KbCategory>()
                .eq(KbCategory::getName, name).or().eq(KbCategory::getCode, code));
        if (dup != null && dup > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "分类名称或编码已存在");
        }

        KbCategory category = new KbCategory();
        category.setName(name);
        category.setCode(code);
        category.setDescription(req.getDescription());
        category.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : 0);
        category.setCreatedAt(LocalDateTime.now());
        categoryMapper.insert(category);

        auditLogService.record(user, "RAG", "CREATE_CATEGORY", String.valueOf(category.getId()),
                "新建知识库分类: " + name + " (" + code + ")");
        return category;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteCategory(Long id, LoginUser user) {
        if (!user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅管理员可删除知识库分类");
        }
        KbCategory existing = categoryMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库分类不存在");
        }
        Long docCount = knowledgeDocMapper.selectCount(
                new LambdaQueryWrapper<KnowledgeDoc>().eq(KnowledgeDoc::getCategoryId, id)
        );
        if (docCount != null && docCount > 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该分类下仍有关联文档，请先迁移或删除文档");
        }
        categoryMapper.deleteById(id);
        auditLogService.record(user, "RAG", "DELETE_CATEGORY", String.valueOf(id),
                "删除知识库分类: " + existing.getName());
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeDoc uploadAndIndex(MultipartFile file,
                                       String title,
                                       Long categoryId,
                                       String visibility,
                                       String securityLvl,
                                       Integer chunkSize,
                                       Integer chunkOverlap,
                                       LoginUser uploader) {
        String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unnamed.txt";
        String docTitle = StringUtils.hasText(title) ? title.trim() : originalFilename;
        String fileType = resolveExtension(originalFilename);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException ex) {
            throw new BusinessException(ErrorCode.RAG_DOC_PARSE_FAILED, "读取上传文件失败: " + ex.getMessage());
        }
        FileMagicUtil.validateMagicBytes(fileType, bytes);
        String fileHash = sha256Hex(bytes);

        KnowledgeDoc dup = knowledgeDocMapper.selectOne(new LambdaQueryWrapper<KnowledgeDoc>()
                .eq(KnowledgeDoc::getFileHash, fileHash)
                .and(w -> w.eq(KnowledgeDoc::getEffectiveStatus, "ACTIVE").or().isNull(KnowledgeDoc::getEffectiveStatus))
                .last("LIMIT 1"));
        if (dup != null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "相同内容的生效制度已存在：《" + dup.getTitle() + "》，请勿重复上传");
        }

        String fullText = extractText(bytes, originalFilename);

        if (!StringUtils.hasText(fullText)) {
            throw new BusinessException(ErrorCode.RAG_DOC_PARSE_FAILED,
                    "未能从文件中提取到有效文本内容（若为加密 PDF 或极度模糊扫描件，请解密或提供清晰版后重试）");
        }

        Long effectiveCategoryId = categoryId != null ? categoryId : 1L;
        int defaultSize = sysConfigService.getInt("rag.chunk_size", properties.getAi().getChunkSize());
        int defaultOverlap = sysConfigService.getInt("rag.chunk_overlap", properties.getAi().getChunkOverlap());
        int effectiveChunkSize = (chunkSize != null && chunkSize >= 50) ? chunkSize : defaultSize;
        int effectiveChunkOverlap = (chunkOverlap != null && chunkOverlap >= 0) ? chunkOverlap : defaultOverlap;

        List<String> slices = textChunker.split(fullText, effectiveChunkSize, effectiveChunkOverlap);
        LocalDateTime now = LocalDateTime.now();

        KnowledgeDoc entity = new KnowledgeDoc();
        entity.setCategoryId(effectiveCategoryId);
        entity.setTitle(docTitle);
        entity.setFileName(originalFilename);
        entity.setFileType(fileType);
        entity.setFileSize(file.getSize());
        entity.setFileHash(fileHash);
        entity.setVersion("v1.0");
        entity.setEffectiveStatus("ACTIVE");
        entity.setDeptId(uploader.getDeptId());
        entity.setVisibility(StringUtils.hasText(visibility) ? visibility.toUpperCase() : "PUBLIC");
        entity.setSecurityLvl(StringUtils.hasText(securityLvl) ? securityLvl.toUpperCase() : "INTERNAL");
        entity.setChunkSize(effectiveChunkSize);
        entity.setChunkOverlap(effectiveChunkOverlap);
        entity.setChunkCount(slices.size());
        entity.setStatus("READY");
        entity.setContentPreview(fullText.length() > 800 ? fullText.substring(0, 800) : fullText);
        entity.setFullContent(fullText);
        entity.setUploaderId(uploader.getUserId());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        knowledgeDocMapper.insert(entity);

        List<KbChunk> savedChunks = persistChunks(entity, slices, now);
        indexChunksToVectorStore(entity, savedChunks);
        hybridRetriever.evictCorpusCache();

        auditLogService.record(uploader, "RAG", "UPLOAD_DOC", String.valueOf(entity.getId()),
                String.format("上传文档《%s》(%s, %d chunks, visibility=%s)",
                        entity.getTitle(), fileType, savedChunks.size(), entity.getVisibility()));
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeDoc createMarkdownDoc(String title,
                                          String content,
                                          Long categoryId,
                                          String visibility,
                                          String securityLvl,
                                          Integer chunkSize,
                                          Integer chunkOverlap,
                                          LoginUser uploader) {
        if (!StringUtils.hasText(title)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "文档标题不能为空");
        }
        if (!StringUtils.hasText(content)) {
            throw new BusinessException(ErrorCode.RAG_DOC_PARSE_FAILED, "文档正文内容不能为空");
        }

        String docTitle = title.trim();
        String fullText = content.trim();
        String fileName = docTitle.endsWith(".md") ? docTitle : docTitle + ".md";
        long fileSize = fullText.getBytes(StandardCharsets.UTF_8).length;

        Long effectiveCategoryId = categoryId != null ? categoryId : 1L;
        int defaultSize = sysConfigService.getInt("rag.chunk_size", properties.getAi().getChunkSize());
        int defaultOverlap = sysConfigService.getInt("rag.chunk_overlap", properties.getAi().getChunkOverlap());
        int effectiveChunkSize = (chunkSize != null && chunkSize >= 50) ? chunkSize : defaultSize;
        int effectiveChunkOverlap = (chunkOverlap != null && chunkOverlap >= 0) ? chunkOverlap : defaultOverlap;

        List<String> slices = textChunker.split(fullText, effectiveChunkSize, effectiveChunkOverlap);
        LocalDateTime now = LocalDateTime.now();

        KnowledgeDoc entity = new KnowledgeDoc();
        entity.setCategoryId(effectiveCategoryId);
        entity.setTitle(docTitle);
        entity.setFileName(fileName);
        entity.setFileType("md");
        entity.setFileSize(fileSize);
        entity.setFileHash(sha256Hex(fullText.getBytes(StandardCharsets.UTF_8)));
        entity.setVersion("v1.0");
        entity.setEffectiveStatus("ACTIVE");
        entity.setDeptId(uploader.getDeptId());
        entity.setVisibility(StringUtils.hasText(visibility) ? visibility.trim().toUpperCase() : "PUBLIC");
        entity.setSecurityLvl(StringUtils.hasText(securityLvl) ? securityLvl.trim().toUpperCase() : "INTERNAL");
        entity.setChunkSize(effectiveChunkSize);
        entity.setChunkOverlap(effectiveChunkOverlap);
        entity.setChunkCount(slices.size());
        entity.setStatus("READY");
        entity.setContentPreview(fullText.length() > 800 ? fullText.substring(0, 800) : fullText);
        entity.setFullContent(fullText);
        entity.setUploaderId(uploader.getUserId());
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        knowledgeDocMapper.insert(entity);

        List<KbChunk> savedChunks = persistChunks(entity, slices, now);
        indexChunksToVectorStore(entity, savedChunks);
        hybridRetriever.evictCorpusCache();

        auditLogService.record(uploader, "RAG", "CREATE_TEXT_DOC", String.valueOf(entity.getId()),
                String.format("在线创建 Markdown 文档《%s》(%d chunks, visibility=%s)",
                        entity.getTitle(), savedChunks.size(), entity.getVisibility()));
        return entity;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> batchDeleteDocs(List<Long> ids, LoginUser user) {
        List<Long> uniqueIds = ids == null ? List.of() : ids.stream().filter(Objects::nonNull).distinct().toList();
        if (uniqueIds.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "待删除文档ID列表不能为空");
        }

        List<KnowledgeDoc> docs = knowledgeDocMapper.selectBatchIds(uniqueIds);
        List<KnowledgeDoc> authorizedDocs = docs.stream()
                .filter(doc -> user.isAdmin() || user.getUserId().equals(doc.getUploaderId()))
                .toList();

        if (!docs.isEmpty() && authorizedDocs.isEmpty()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅管理员或文档上传者可删除所选文档");
        }

        List<Long> deletedIds = authorizedDocs.stream().map(KnowledgeDoc::getId).toList();
        if (!deletedIds.isEmpty()) {
            chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().in(KbChunk::getDocId, deletedIds));
            knowledgeDocMapper.delete(new LambdaQueryWrapper<KnowledgeDoc>().in(KnowledgeDoc::getId, deletedIds));
            hybridRetriever.evictCorpusCache();
            auditLogService.record(user, "RAG", "BATCH_DELETE_DOCS",
                    deletedIds.stream().map(String::valueOf).collect(Collectors.joining(",")),
                    String.format("批量删除 %d 篇知识库文档及其切片", deletedIds.size()));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deletedCount", deletedIds.size());
        result.put("skippedCount", uniqueIds.size() - deletedIds.size());
        result.put("deletedIds", deletedIds);
        return result;
    }

    public List<KnowledgeDoc> listAccessibleDocs(LoginUser user) {
        return listAccessibleDocs(user, null, null, null);
    }

    public List<KnowledgeDoc> listAccessibleDocs(LoginUser user, Long categoryId, String visibility, String keyword) {
        LambdaQueryWrapper<KnowledgeDoc> wrapper = new LambdaQueryWrapper<KnowledgeDoc>()
                .orderByDesc(KnowledgeDoc::getCreatedAt, KnowledgeDoc::getId);
        if (categoryId != null) {
            wrapper.eq(KnowledgeDoc::getCategoryId, categoryId);
        }
        if (StringUtils.hasText(visibility)) {
            wrapper.eq(KnowledgeDoc::getVisibility, visibility.trim().toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(KnowledgeDoc::getTitle, kw)
                    .or().like(KnowledgeDoc::getFileName, kw)
                    .or().like(KnowledgeDoc::getContentPreview, kw));
        }
        return knowledgeDocMapper.selectList(wrapper).stream()
                .filter(doc -> aclFilterBuilder.canAccess(doc, user))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeDoc updateDoc(Long id, DocUpdateRequest req, LoginUser user) {
        KnowledgeDoc doc = requireManageableDoc(id, user);
        if (StringUtils.hasText(req.getTitle())) {
            doc.setTitle(req.getTitle().trim());
        }
        if (req.getCategoryId() != null) {
            doc.setCategoryId(req.getCategoryId());
        }
        if (StringUtils.hasText(req.getVisibility())) {
            doc.setVisibility(req.getVisibility().trim().toUpperCase());
        }
        if (StringUtils.hasText(req.getSecurityLvl())) {
            doc.setSecurityLvl(req.getSecurityLvl().trim().toUpperCase());
        }
        if (StringUtils.hasText(req.getVersion())) {
            doc.setVersion(req.getVersion().trim());
        }
        if (StringUtils.hasText(req.getEffectiveStatus())) {
            String nextStatus = req.getEffectiveStatus().trim().toUpperCase();
            if (!"ACTIVE".equals(nextStatus) && !"DEPRECATED".equals(nextStatus)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "生效状态仅支持 ACTIVE 或 DEPRECATED");
            }
            doc.setEffectiveStatus(nextStatus);
        }
        if (req.getEffectiveDate() != null) {
            doc.setEffectiveDate(req.getEffectiveDate());
        }
        if (req.getExpiryDate() != null) {
            doc.setExpiryDate(req.getExpiryDate());
        }
        LocalDateTime now = LocalDateTime.now();
        doc.setUpdatedAt(now);
        knowledgeDocMapper.updateById(doc);

        chunkMapper.update(null, new LambdaUpdateWrapper<KbChunk>()
                .eq(KbChunk::getDocId, id)
                .set(KbChunk::getCategoryId, doc.getCategoryId())
                .set(KbChunk::getVisibility, doc.getVisibility())
                .set(KbChunk::getUpdatedAt, now));
        hybridRetriever.evictCorpusCache();

        auditLogService.record(user, "RAG", "UPDATE_DOC", String.valueOf(id),
                String.format("更新文档《%s》(category=%s, visibility=%s)",
                        doc.getTitle(), doc.getCategoryId(), doc.getVisibility()));
        return doc;
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeDoc toggleEffectiveStatus(Long id, String status, LoginUser user) {
        String normalized = StringUtils.hasText(status) ? status.trim().toUpperCase() : "";
        if (!"ACTIVE".equals(normalized) && !"DEPRECATED".equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "生效状态仅支持 ACTIVE 或 DEPRECATED");
        }
        KnowledgeDoc doc = requireManageableDoc(id, user);
        doc.setEffectiveStatus(normalized);
        doc.setUpdatedAt(LocalDateTime.now());
        knowledgeDocMapper.updateById(doc);
        hybridRetriever.evictCorpusCache();

        auditLogService.record(user, "RAG", "TOGGLE_DOC_STATUS", String.valueOf(id),
                String.format("变更文档《%s》生效状态为 %s", doc.getTitle(), normalized));
        return doc;
    }

    public Map<String, Object> getHealthOverview(LoginUser user) {
        List<KnowledgeDoc> docs = listAccessibleDocs(user);
        LocalDate threshold = LocalDate.now().plusDays(30);
        long activeDocs = 0;
        long deprecatedDocs = 0;
        long expiringSoonDocs = 0;
        long zeroChunkDocs = 0;

        for (KnowledgeDoc d : docs) {
            boolean deprecated = "DEPRECATED".equalsIgnoreCase(d.getEffectiveStatus());
            if (deprecated) {
                deprecatedDocs++;
            } else {
                activeDocs++;
                if (d.getExpiryDate() != null && !d.getExpiryDate().isAfter(threshold)) {
                    expiringSoonDocs++;
                }
            }
            if (d.getChunkCount() == null || d.getChunkCount() <= 0) {
                zeroChunkDocs++;
            }
        }

        List<Map<String, Object>> recentDownvotedQueries = jdbcTemplate.query(
                "SELECT id, username, scene, question, created_at FROM ai_query_log WHERE feedback = 'DOWN' ORDER BY created_at DESC LIMIT 10",
                (rs, rowNum) -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getLong("id"));
                    row.put("username", rs.getString("username"));
                    row.put("scene", rs.getString("scene"));
                    row.put("question", rs.getString("question"));
                    row.put("createdAt", rs.getTimestamp("created_at") != null
                            ? rs.getTimestamp("created_at").toLocalDateTime() : null);
                    return row;
                }
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalDocs", docs.size());
        result.put("activeDocs", activeDocs);
        result.put("deprecatedDocs", deprecatedDocs);
        result.put("expiringSoonDocs", expiringSoonDocs);
        result.put("zeroChunkDocs", zeroChunkDocs);
        result.put("recentDownvotedQueries", recentDownvotedQueries);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDoc(Long docId, LoginUser user) {
        KnowledgeDoc doc = requireManageableDoc(docId, user);
        chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, docId));
        knowledgeDocMapper.deleteById(docId);
        hybridRetriever.evictCorpusCache();
        auditLogService.record(user, "RAG", "DELETE_DOC", String.valueOf(docId),
                "删除文档《" + doc.getTitle() + "》及其切片");
    }

    public List<KbChunk> listChunks(Long docId, LoginUser user) {
        KnowledgeDoc doc = knowledgeDocMapper.selectById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库文档不存在");
        }
        if (!aclFilterBuilder.canAccess(doc, user)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该文档的切片内容");
        }
        return chunkMapper.selectList(new LambdaQueryWrapper<KbChunk>()
                .eq(KbChunk::getDocId, docId)
                .orderByAsc(KbChunk::getChunkIndex, KbChunk::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public KbChunk updateChunk(Long chunkId, String content, LoginUser user) {
        KbChunk chunk = chunkMapper.selectById(chunkId);
        if (chunk == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文档切片不存在");
        }
        requireManageableDoc(chunk.getDocId(), user);

        String trimmed = content.trim();
        chunk.setContent(trimmed);
        chunk.setCharCount(trimmed.length());
        chunk.setUpdatedAt(LocalDateTime.now());
        chunkMapper.updateById(chunk);
        hybridRetriever.evictCorpusCache();

        auditLogService.record(user, "RAG", "UPDATE_CHUNK", String.valueOf(chunkId),
                String.format("编辑文档#%d 的切片#%d (字数=%d)", chunk.getDocId(), chunk.getChunkIndex(), trimmed.length()));
        return chunk;
    }

    @Transactional(rollbackFor = Exception.class)
    public KnowledgeDoc reindexDoc(Long docId, Integer chunkSize, Integer chunkOverlap, LoginUser user) {
        KnowledgeDoc doc = requireManageableDoc(docId, user);
        String sourceText = StringUtils.hasText(doc.getFullContent()) ? doc.getFullContent() : doc.getContentPreview();
        if (!StringUtils.hasText(sourceText)) {
            throw new BusinessException(ErrorCode.RAG_DOC_PARSE_FAILED, "文档缺少原始正文，无法重建切片");
        }

        int fallbackSize = doc.getChunkSize() != null ? doc.getChunkSize()
                : sysConfigService.getInt("rag.chunk_size", properties.getAi().getChunkSize());
        int fallbackOverlap = doc.getChunkOverlap() != null ? doc.getChunkOverlap()
                : sysConfigService.getInt("rag.chunk_overlap", properties.getAi().getChunkOverlap());

        int effectiveSize = (chunkSize != null && chunkSize >= 50) ? chunkSize : fallbackSize;
        int effectiveOverlap = (chunkOverlap != null && chunkOverlap >= 0) ? chunkOverlap : fallbackOverlap;

        List<String> slices = textChunker.split(sourceText, effectiveSize, effectiveOverlap);
        LocalDateTime now = LocalDateTime.now();

        chunkMapper.delete(new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocId, docId));
        List<KbChunk> savedChunks = persistChunks(doc, slices, now);

        doc.setChunkSize(effectiveSize);
        doc.setChunkOverlap(effectiveOverlap);
        doc.setChunkCount(savedChunks.size());
        doc.setStatus("READY");
        doc.setUpdatedAt(now);
        knowledgeDocMapper.updateById(doc);

        indexChunksToVectorStore(doc, savedChunks);
        hybridRetriever.evictCorpusCache();
        auditLogService.record(user, "RAG", "REINDEX_DOC", String.valueOf(docId),
                String.format("重建文档《%s》切片 (size=%d, overlap=%d, chunks=%d)",
                        doc.getTitle(), effectiveSize, effectiveOverlap, savedChunks.size()));
        return doc;
    }

    private KnowledgeDoc requireManageableDoc(Long docId, LoginUser user) {
        KnowledgeDoc doc = knowledgeDocMapper.selectById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库文档不存在");
        }
        if (!user.isAdmin() && !user.getUserId().equals(doc.getUploaderId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅管理员或文档上传者可执行该操作");
        }
        return doc;
    }

    private List<KbChunk> persistChunks(KnowledgeDoc doc, List<String> slices, LocalDateTime now) {
        List<KbChunk> saved = new ArrayList<>(slices.size());
        for (int i = 0; i < slices.size(); i++) {
            String text = slices.get(i);
            KbChunk chunk = new KbChunk();
            chunk.setDocId(doc.getId());
            chunk.setCategoryId(doc.getCategoryId());
            chunk.setDeptId(doc.getDeptId());
            chunk.setVisibility(doc.getVisibility());
            chunk.setChunkIndex(i);
            chunk.setContent(text);
            chunk.setCharCount(text.length());
            chunk.setCreatedAt(now);
            chunk.setUpdatedAt(now);
            chunkMapper.insert(chunk);
            saved.add(chunk);
        }
        return saved;
    }

    private void indexChunksToVectorStore(KnowledgeDoc doc, List<KbChunk> chunks) {
        if (properties.getAi().isMockEnabled() || chunks.isEmpty()) {
            return;
        }
        VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
        if (vectorStore == null) {
            return;
        }
        try {
            List<Document> vectorDocs = chunks.stream().map(c -> {
                Map<String, Object> meta = new HashMap<>();
                meta.put("docId", doc.getId());
                meta.put("chunkId", c.getId());
                meta.put("categoryId", doc.getCategoryId());
                meta.put("title", doc.getTitle());
                meta.put("deptId", doc.getDeptId());
                meta.put("visibility", doc.getVisibility());
                meta.put("securityLvl", doc.getSecurityLvl());
                meta.put("chunkIndex", c.getChunkIndex());
                return new Document(c.getContent(), meta);
            }).toList();
            vectorStore.add(vectorDocs);
        } catch (Exception ex) {
            log.warn("VectorStore 写入跳过（已持久化 kb_chunk 供 BM25 检索）: {}", ex.getMessage());
        }
    }

    private String extractText(byte[] bytes, String filename) {
        try {
            String lower = filename.toLowerCase();
            if (lower.endsWith(".md") || lower.endsWith(".txt")) {
                return new String(bytes, StandardCharsets.UTF_8).trim();
            }
            String ext = resolveExtension(filename);
            if (documentOcrService.isImageExtension(ext)) {
                return documentOcrService.extractAndCleanText(bytes, filename);
            }
            ByteArrayResource resource = new ByteArrayResource(bytes) {
                @Override
                public String getFilename() {
                    return filename;
                }
            };
            TikaDocumentReader reader = new TikaDocumentReader(resource);
            String extracted = reader.get().stream()
                    .map(Document::getText)
                    .filter(StringUtils::hasText)
                    .reduce("", (a, b) -> a + "\n" + b)
                    .trim();

            if ("pdf".equals(ext) && extracted.replaceAll("\\s+", "").length() < 20) {
                log.info("PDF 文字层为空或过短（{} chars），自动触发扫描件 OCR + DeepSeek 校对: {}",
                        extracted.length(), filename);
                String ocrText = documentOcrService.extractAndCleanText(bytes, filename);
                if (StringUtils.hasText(ocrText)) {
                    return ocrText;
                }
            }
            return extracted;
        } catch (Exception ex) {
            log.error("文档解析失败: {}", filename, ex);
            throw new BusinessException(ErrorCode.RAG_DOC_PARSE_FAILED, "文档解析失败: " + ex.getMessage());
        }
    }

    private String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (Exception ex) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR, "计算文件哈希失败");
        }
    }

    private String resolveExtension(String filename) {
        int idx = filename.lastIndexOf('.');
        return (idx >= 0 && idx < filename.length() - 1) ? filename.substring(idx + 1).toLowerCase() : "txt";
    }
}
