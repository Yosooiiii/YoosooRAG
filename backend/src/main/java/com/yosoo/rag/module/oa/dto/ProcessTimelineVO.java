package com.yosoo.rag.module.oa.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProcessTimelineVO {

    private String activityId;
    private String activityName;
    private String activityType;
    private String assignee;
    private String comment;
    private Date startTime;
    private Date endTime;
    private Long durationMs;
    private String status;
}
