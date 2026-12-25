package com.yosoo.rag.module.rag.dto;

import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

import java.util.List;

@Data
public class BatchDeleteRequest {

    @NotEmpty(message = "待删除文档ID列表不能为空")
    private List<Long> ids;
}
