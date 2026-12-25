package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class RagDebugSearchRequest {

    @NotBlank(message = "检索词不能为空")
    private String query;

    private Long categoryId;
    private Integer topK;
    private String simulateRole;
    private Long simulateDeptId;
}
