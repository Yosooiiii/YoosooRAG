package com.yosoo.rag.module.oa.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessDefinitionVO {

    private String id;
    private String key;
    private String name;
    private Integer version;
    private String deploymentId;
    private Long activeInstances;
}
