package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class TransferTaskRequest {

    @NotBlank(message = "目标处理人用户名不能为空")
    private String targetUsername;

    private String comment;
}
