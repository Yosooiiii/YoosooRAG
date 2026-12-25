package com.yosoo.rag.module.rag.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("kb_document")
public class KnowledgeDoc {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long categoryId;
    private String title;
    private String fileName;
    private String fileType;
    private Long fileSize;
    private String fileHash;
    private String version;
    private String effectiveStatus;
    private LocalDate effectiveDate;
    private LocalDate expiryDate;
    private Long deptId;
    private String visibility;
    private String securityLvl;
    private Integer chunkSize;
    private Integer chunkOverlap;
    private Integer chunkCount;
    private String status;
    private String contentPreview;
    private String fullContent;
    private Long uploaderId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
