package com.yosoo.rag.module.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 企业知识库文档元数据实体
 * <p>
 * 向量切片存储在 PostgreSQL 的 kb_vector_store 表，本表负责管理文档生命周期与 ACL 权限属性。
 */
@Data
@TableName("kb_document")
public class KnowledgeDoc {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    private String fileName;
    private String fileType;
    /** 归属部门 ID（用于 DEPT 级别权限隔离） */
    private Long deptId;
    /** 可见范围：PUBLIC / DEPT / ADMIN_ONLY */
    private String visibility;
    /** 密级标签：PUBLIC / INTERNAL / CONFIDENTIAL */
    private String securityLvl;
    /** 切分后的向量块数量 */
    private Integer chunkCount;
    /** 向量化处理状态：PROCESSING / READY / FAILED */
    private String status;
    /** 正文摘要预览 */
    private String contentPreview;
    private Long uploaderId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
