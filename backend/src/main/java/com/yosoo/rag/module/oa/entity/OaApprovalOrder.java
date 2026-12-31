package com.yosoo.rag.module.oa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("oa_approval_order")
public class OaApprovalOrder {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private String bizType;
    private String title;
    private Long applicantId;
    private String applicantName;
    private Long deptId;
    private BigDecimal amount;
    private String city;
    private Integer days;
    private String leaveType;
    private String itemSpec;
    private String reason;
    private String status;
    private String currentNode;
    private String processKey;
    private String processInstanceId;
    private Long formTemplateId;
    private String formDataJson;
    private String attachmentsJson;
    private String ccUserIds;
    private String aiRiskLevel;
    private String aiAuditSummary;
    private String aiMatchedRule;
    private String aiSuggestion;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
