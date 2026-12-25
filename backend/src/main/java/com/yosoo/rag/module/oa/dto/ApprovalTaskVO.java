package com.yosoo.rag.module.oa.dto;

import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import lombok.Builder;
import lombok.Data;

import java.util.Date;

/**
 * 审批人待办任务视图对象（融合 Flowable 任务信息 + 业务单据 + AI 合规风险卡片）
 */
@Data
@Builder
public class ApprovalTaskVO {

    private String taskId;
    private String taskName;
    private String processInstanceId;
    private Date createTime;
    private OaApprovalOrder order;
}
