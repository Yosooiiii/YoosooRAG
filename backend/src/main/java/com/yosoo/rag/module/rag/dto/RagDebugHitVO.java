package com.yosoo.rag.module.rag.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RagDebugHitVO {

    private Long chunkId;
    private Long docId;
    private String title;
    private String visibility;
    private Long deptId;
    private Double score;
    private List<String> matchedTerms;
    private String snippet;
}
