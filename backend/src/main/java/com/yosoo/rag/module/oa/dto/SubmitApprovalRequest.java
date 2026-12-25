package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class SubmitApprovalRequest {

    @NotBlank(message = "审批标题不能为空")
    private String title;

    private String bizType = "EXPENSE";

    @NotNull(message = "申请金额不能为空")
    @DecimalMin(value = "0.01", message = "金额必须大于 0")
    private BigDecimal amount;

    private String city;

    @Min(value = 1, message = "天数至少为 1")
    private Integer days = 1;

    @NotBlank(message = "申请事由不能为空")
    private String reason;
}
