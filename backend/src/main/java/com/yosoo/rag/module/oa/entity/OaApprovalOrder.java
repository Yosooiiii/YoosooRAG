package com.yosoo.rag.module.oa.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * OA 审批业务单据实体（与 Flowable 流程实例关联，并持久化 AI 合规预审结论）
 */
@Data
@TableName("oa_approval_order")
public class OaApprovalOrder {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    /** 单据类型：EXPENSE-差旅报销 / PURCHASE-采购 / LEAVE-请假 */
    private String bizType;
    private String title;
    private Long applicantId;
    private Long deptId;
    private BigDecimal amount;
    private String city;
    private Integer days;
    private String reason;
    /** PENDING / APPROVED / REJECTED */
    private String status;
    /** 关联的 Flowable 流程实例 ID */
    private String processInstanceId;

    // ===== AI 合规预审结构化输出字段 =====
    /** LOW / MEDIUM / HIGH */
    private String aiRiskLevel;
    private String aiAuditSummary;
    private String aiMatchedRule;
    private String aiSuggestion;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
