package com.yosoo.rag.module.agent.dto;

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
public class FlowCopilotResponse {

    private String reply;

    private List<ToolTraceItem> toolTraces;

    /**
     * 当 AI 建议执行写操作（审批/批量审批/退回/转交/催办/发起申请）时生成确认卡，
     * 严禁绕过人工确认直接写库（Human-in-the-Loop）。
     */
    private ActionCardDTO actionCard;

    private long latencyMs;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ToolTraceItem {
        private String toolName;
        private String label;
        /**
         * L1_READ | L2_PROPOSE | L3_HIGH_RISK
         */
        private String level;
        /**
         * SUCCESS | SKIPPED | DENIED | ERROR
         */
        private String status;
        private String summary;
        private long durationMs;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ActionCardDTO {
        private String actionToken;
        /**
         * BATCH_APPROVE | APPROVE_TASK | REJECT_TASK | RETURN_TASK | TRANSFER_TASK | REMIND_ORDER | SUBMIT_ORDER
         */
        private String actionType;
        /**
         * L2_MEDIUM | L3_HIGH
         */
        private String riskLevel;
        private String title;
        private String description;
        private List<Map<String, Object>> targetItems;
        private Map<String, Object> payload;
        private String expiresAt;
    }
}
