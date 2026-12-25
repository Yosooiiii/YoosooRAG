package com.yosoo.rag.module.rag.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RagCitation {

    private Long docId;
    private Long chunkId;
    private String title;
    private String visibility;
    private String snippet;
    private Double score;
}
