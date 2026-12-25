package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CompleteTaskRequest {

    @NotNull(message = "必须明确同意或驳回")
    private Boolean approved;

    private String comment;
}
