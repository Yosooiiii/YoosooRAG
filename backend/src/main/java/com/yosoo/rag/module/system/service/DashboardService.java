package com.yosoo.rag.module.system.service;

import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.dto.DashboardOverviewVO;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.TaskService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("MM-dd");

    private final JdbcTemplate jdbcTemplate;
    private final TaskService taskService;

    public DashboardOverviewVO getOverview(LoginUser user) {
        long docCount = queryCount("SELECT COUNT(*) FROM kb_document");
        long chunkCount = queryCount("SELECT COUNT(*) FROM kb_chunk");
        long sessionCount = queryCount("SELECT COUNT(*) FROM rag_session");
        long messageCount = queryCount("SELECT COUNT(*) FROM rag_message");
        long pendingOrderCount = queryCount("SELECT COUNT(*) FROM oa_approval_order WHERE status = 'PENDING'");
        long approvedOrderCount = queryCount("SELECT COUNT(*) FROM oa_approval_order WHERE status = 'APPROVED'");
        long rejectedOrderCount = queryCount("SELECT COUNT(*) FROM oa_approval_order WHERE status = 'REJECTED'");
        long highRiskCount = queryCount("SELECT COUNT(*) FROM oa_approval_order WHERE ai_risk_level = 'HIGH'");
        long myTodoCount = taskService.createTaskQuery().taskCandidateGroup(user.getRoleCode()).count();

        List<Map<String, Object>> recentHighRiskOrders = queryRecentHighRiskOrders();
        List<Map<String, Object>> dailyTrend = buildDailyTrend();

        return DashboardOverviewVO.builder()
                .docCount(docCount)
                .chunkCount(chunkCount)
                .sessionCount(sessionCount)
                .messageCount(messageCount)
                .pendingOrderCount(pendingOrderCount)
                .approvedOrderCount(approvedOrderCount)
                .rejectedOrderCount(rejectedOrderCount)
                .highRiskCount(highRiskCount)
                .myTodoCount(myTodoCount)
                .recentHighRiskOrders(recentHighRiskOrders)
                .dailyTrend(dailyTrend)
                .build();
    }

    private long queryCount(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value != null ? value : 0L;
    }

    private List<Map<String, Object>> queryRecentHighRiskOrders() {
        String sql = "SELECT id, order_no, biz_type, title, applicant_name, amount, status, ai_risk_level, ai_audit_summary, created_at " +
                "FROM oa_approval_order WHERE ai_risk_level = 'HIGH' ORDER BY created_at DESC LIMIT 5";
        return jdbcTemplate.query(sql, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("orderNo", rs.getString("order_no"));
            row.put("bizType", rs.getString("biz_type"));
            row.put("title", rs.getString("title"));
            row.put("applicantName", rs.getString("applicant_name"));
            row.put("amount", rs.getBigDecimal("amount"));
            row.put("status", rs.getString("status"));
            row.put("aiRiskLevel", rs.getString("ai_risk_level"));
            row.put("aiAuditSummary", rs.getString("ai_audit_summary"));
            Timestamp ts = rs.getTimestamp("created_at");
            row.put("createdAt", ts != null ? ts.toLocalDateTime() : null);
            return row;
        });
    }

    private List<Map<String, Object>> buildDailyTrend() {
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(6);
        Map<LocalDate, Long> chatCounts = countDaily("rag_message", startDate);
        Map<LocalDate, Long> approvalCounts = countDaily("oa_approval_order", startDate);

        List<Map<String, Object>> trend = new ArrayList<>(7);
        for (int i = 0; i < 7; i++) {
            LocalDate day = startDate.plusDays(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", day.format(DAY_FMT));
            item.put("chats", chatCounts.getOrDefault(day, 0L));
            item.put("approvals", approvalCounts.getOrDefault(day, 0L));
            trend.add(item);
        }
        return trend;
    }

    private Map<LocalDate, Long> countDaily(String table, LocalDate startDate) {
        Map<LocalDate, Long> result = new HashMap<>();
        String sql = "SELECT CAST(created_at AS DATE) AS d, COUNT(*) AS cnt FROM " + table +
                " WHERE created_at >= ? GROUP BY CAST(created_at AS DATE)";
        jdbcTemplate.query(sql, (RowCallbackHandler) rs -> {
            Date date = rs.getDate("d");
            if (date != null) {
                result.put(date.toLocalDate(), rs.getLong("cnt"));
            }
        }, Timestamp.valueOf(startDate.atStartOfDay()));
        return result;
    }
}
