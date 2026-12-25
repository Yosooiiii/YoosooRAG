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
public class RagDebugSearchVO {

    private Long latencyMs;
    private Integer totalChunksScanned;
    private Integer allowedChunks;
    private Integer filteredOutCount;
    private String simulatedRole;
    private Long simulatedDeptId;
    private List<RagDebugHitVO> results;
}
