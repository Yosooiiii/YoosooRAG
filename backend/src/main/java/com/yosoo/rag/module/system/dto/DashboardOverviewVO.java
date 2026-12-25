package com.yosoo.rag.module.system.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DashboardOverviewVO {

    private long docCount;
    private long chunkCount;
    private long sessionCount;
    private long messageCount;
    private long pendingOrderCount;
    private long approvedOrderCount;
    private long rejectedOrderCount;
    private long highRiskCount;
    private long myTodoCount;
    private List<Map<String, Object>> recentHighRiskOrders;
    private List<Map<String, Object>> dailyTrend;
}
