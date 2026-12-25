package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ProcessModelRequest {

    private String modelKey;

    @NotBlank(message = "流程名称不能为空")
    private String name;

    private String bizType = "EXPENSE";

    private String description;

    @NotBlank(message = "流程图数据不能为空")
    private String graphJson;
}
