package com.yosoo.rag.module.oa.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OaDiagramVO {

    private String processKey;
    private List<WorkflowGraphDTO.NodeDTO> nodes;
    private List<WorkflowGraphDTO.EdgeDTO> edges;
    private List<String> completedActivityIds;
    private List<String> activeActivityIds;
}
