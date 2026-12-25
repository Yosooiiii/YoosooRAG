package com.yosoo.rag.module.rag.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RagMessageVO {

    private Long id;
    private Long sessionId;
    private String role;
    private String content;
    private List<RagCitation> citations;
    private String feedback;
    private LocalDateTime createdAt;
}
