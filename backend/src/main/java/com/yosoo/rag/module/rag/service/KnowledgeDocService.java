package com.yosoo.rag.module.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.mapper.KnowledgeDocMapper;
import com.yosoo.rag.module.rag.pipeline.AclFilterBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * 知识库文档管理服务（离线入库流水线：解析 -> 切片 -> 打权限标签 -> 写入 PgVector）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeDocService {

    private final KnowledgeDocMapper knowledgeDocMapper;
    private final AclFilterBuilder aclFilterBuilder;
    private final YosooProperties properties;
    private final ObjectProvider<VectorStore> vectorStoreProvider;

    /**
     * 上传企业制度文档并执行 RAG 离线入库流水线
     */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgeDoc uploadAndIndex(MultipartFile file,
                                       String title,
                                       String visibility,
                                       String securityLvl,
                                       LoginUser uploader) {
        String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename() : "unnamed.txt";
        String docTitle = StringUtils.hasText(title) ? title : originalFilename;
        String fileType = resolveExtension(originalFilename);

        // 1. 文档解析（Apache Tika 支持 PDF / Word / Markdown / TXT）
        List<Document> rawDocs = parseWithTika(file, originalFilename);
        String fullText = rawDocs.stream()
                .map(Document::getText)
                .filter(StringUtils::hasText)
                .reduce("", (a, b) -> a + "\n" + b)
                .trim();

        if (!StringUtils.hasText(fullText)) {
            throw new BusinessException(ErrorCode.RAG_DOC_PARSE_FAILED, "未能从文件中提取到有效文本内容");
        }

        // 2. 文本切片（按 Token 切片并保留重叠窗口，避免语义被截断）
        TokenTextSplitter splitter = TokenTextSplitter.builder()
                .withChunkSize(properties.getAi().getChunkSize())
                .withMinChunkSizeChars(100)
                .withMinChunkLengthToEmbed(20)
                .withKeepSeparator(true)
                .build();
        List<Document> chunks = splitter.apply(rawDocs);

        // 3. 保存文档元数据到关系表 kb_document
        KnowledgeDoc entity = new KnowledgeDoc();
        entity.setTitle(docTitle);
        entity.setFileName(originalFilename);
        entity.setFileType(fileType);
        entity.setDeptId(uploader.getDeptId());
        entity.setVisibility(StringUtils.hasText(visibility) ? visibility.toUpperCase() : "PUBLIC");
        entity.setSecurityLvl(StringUtils.hasText(securityLvl) ? securityLvl.toUpperCase() : "INTERNAL");
        entity.setChunkCount(chunks.size());
        entity.setStatus("READY");
        entity.setContentPreview(fullText.length() > 800 ? fullText.substring(0, 800) : fullText);
        entity.setUploaderId(uploader.getUserId());
        knowledgeDocMapper.insert(entity);

        // 4. 给每个切片写入 ACL 元数据标签，便于检索时物理权限隔离
        for (int i = 0; i < chunks.size(); i++) {
            Map<String, Object> metadata = chunks.get(i).getMetadata();
            metadata.put("docId", entity.getId());
            metadata.put("title", entity.getTitle());
            metadata.put("deptId", entity.getDeptId());
            metadata.put("visibility", entity.getVisibility());
            metadata.put("securityLvl", entity.getSecurityLvl());
            metadata.put("chunkIndex", i);
        }

        // 5. 向量化写入 PgVector（Mock 模式跳过真实 Embedding API 调用，方便无 Key 时体验）
        if (properties.getAi().isMockEnabled()) {
            log.info("[AI-Mock模式] 文档 [{}] 已完成解析与切片({} chunks)，跳过外部 Embedding API 调用",
                    entity.getTitle(), chunks.size());
        } else {
            VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
            if (vectorStore == null) {
                throw new BusinessException(ErrorCode.RAG_VECTOR_UNAVAILABLE);
            }
            vectorStore.add(chunks);
            log.info("文档 [id={}, title={}] 已写入 PgVector，切片数={}", entity.getId(), entity.getTitle(), chunks.size());
        }

        return entity;
    }

    /**
     * 查询当前登录用户有权查看的知识库文档列表
     */
    public List<KnowledgeDoc> listAccessibleDocs(LoginUser user) {
        List<KnowledgeDoc> all = knowledgeDocMapper.selectList(
                new LambdaQueryWrapper<KnowledgeDoc>().orderByDesc(KnowledgeDoc::getCreatedAt)
        );
        return all.stream()
                .filter(doc -> aclFilterBuilder.canAccess(doc, user))
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteDoc(Long docId, LoginUser user) {
        KnowledgeDoc doc = knowledgeDocMapper.selectById(docId);
        if (doc == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "知识库文档不存在");
        }
        if (!user.isAdmin() && !user.getUserId().equals(doc.getUploaderId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅管理员或文档上传者可删除该文档");
        }
        knowledgeDocMapper.deleteById(docId);
        // 生产扩展点：此处可按 metadata.docId 同步清理 PgVector 中对应的向量切片
    }

    private List<Document> parseWithTika(MultipartFile file, String filename) {
        try {
            byte[] bytes = file.getBytes();
            if (filename.endsWith(".md") || filename.endsWith(".txt")) {
                return List.of(new Document(new String(bytes, StandardCharsets.UTF_8)));
            }
            ByteArrayResource resource = new ByteArrayResource(bytes) {
                @Override
                public String getFilename() {
                    return filename;
                }
            };
            TikaDocumentReader reader = new TikaDocumentReader(resource);
            return reader.get();
        } catch (Exception ex) {
            log.error("文档解析失败: {}", filename, ex);
            throw new BusinessException(ErrorCode.RAG_DOC_PARSE_FAILED, "文档解析失败: " + ex.getMessage());
        }
    }

    private String resolveExtension(String filename) {
        int idx = filename.lastIndexOf('.');
        return (idx >= 0 && idx < filename.length() - 1) ? filename.substring(idx + 1).toLowerCase() : "txt";
    }
}
