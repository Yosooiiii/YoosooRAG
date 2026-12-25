package com.yosoo.rag.module.oa.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AiWorkflowGenerateResponse {

    private String modelKey;
    private String name;
    private String bizType;
    private String description;
    private String explanation;
    private WorkflowGraphDTO graph;
    private boolean mockMode;
}
