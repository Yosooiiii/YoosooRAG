package com.yosoo.rag.module.rag.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * RAG 引用溯源片段（返回给前端展示“来源文档 + 原文摘录”）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RagCitation {

    private Long docId;
    private String title;
    private String visibility;
    private String snippet;
    private Double score;
}
