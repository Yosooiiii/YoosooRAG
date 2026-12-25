package com.yosoo.rag.module.oa.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.util.List;

@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkflowGraphDTO {

    private List<NodeDTO> nodes;
    private List<EdgeDTO> edges;

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class NodeDTO {
        private String id;
        private String type;
        private String label;
        private Double x;
        private Double y;
        private String candidateGroups;
        private String assignee;
        private String delegateExpression;
    }

    @Data
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EdgeDTO {
        private String id;
        private String source;
        private String target;
        private String label;
        private String condition;
    }
}
