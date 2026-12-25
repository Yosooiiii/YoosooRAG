package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class BatchCompleteRequest {

    @NotEmpty(message = "待审批任务列表不能为空")
    private List<String> taskIds;

    @NotNull(message = "必须明确同意或驳回")
    private Boolean approved;

    private String comment;
}
