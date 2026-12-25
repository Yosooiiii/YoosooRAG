package com.yosoo.rag.module.rag.dto;

import lombok.Data;

@Data
public class ReindexRequest {

    private Integer chunkSize;
    private Integer chunkOverlap;
}
