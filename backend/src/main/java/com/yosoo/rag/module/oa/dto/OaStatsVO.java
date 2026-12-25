package com.yosoo.rag.module.oa.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OaStatsVO {

    private long todoCount;
    private long doneTodayCount;
    private long highRiskPendingCount;
    private long overdueCount;
    private long myPendingCount;
}
