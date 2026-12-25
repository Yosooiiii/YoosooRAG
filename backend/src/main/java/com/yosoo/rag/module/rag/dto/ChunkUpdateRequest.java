package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ChunkUpdateRequest {

    @NotBlank(message = "切片内容不能为空")
    private String content;
}
