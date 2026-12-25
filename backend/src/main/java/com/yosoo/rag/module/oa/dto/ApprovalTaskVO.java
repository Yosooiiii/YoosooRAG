package com.yosoo.rag.module.oa.dto;

import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ApprovalTaskVO {

    private String taskId;
    private String taskName;
    private String assignee;
    private String processInstanceId;
    private Date createTime;
    private Date endTime;
    private OaApprovalOrder order;
}
