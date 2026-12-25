package com.yosoo.rag.module.docstudio.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ai_doc_draft")
public class AiDocDraft {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String title;
    private String docType;
    private String prompt;
    private String content;
    private String complianceReport;
    private String status;
    private Long publishedDocId;
    private Long authorId;
    private Long deptId;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
