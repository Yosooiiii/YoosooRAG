package com.yosoo.rag.module.oa.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class SubmitApprovalRequest {

    private String bizType = "EXPENSE";

    private String processKey;

    private Long formTemplateId;

    private String formDataJson;

    @NotBlank(message = "审批标题不能为空")
    private String title;

    @DecimalMin(value = "0.00", message = "金额不能为负数")
    private BigDecimal amount;

    private String city;

    @Min(value = 1, message = "天数至少为 1")
    private Integer days = 1;

    private String leaveType;

    private String itemSpec;

    @NotBlank(message = "申请事由不能为空")
    private String reason;

    private String attachmentsJson;

    private String ccUserIds;
}
