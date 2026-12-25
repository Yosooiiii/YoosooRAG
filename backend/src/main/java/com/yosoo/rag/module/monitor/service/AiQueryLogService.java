package com.yosoo.rag.module.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.common.trace.TraceIdFilter;
import com.yosoo.rag.module.monitor.entity.AiQueryLog;
import com.yosoo.rag.module.monitor.mapper.AiQueryLogMapper;
import com.yosoo.rag.module.system.service.SysConfigService;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.Executor;

@Slf4j
@Service
public class AiQueryLogService {

    private static final int PREVIEW_MAX = 500;
    private static final int QUESTION_MAX = 2000;
    private static final int CONTEXT_TOKENS_PER_DOC = 300;

    private final AiQueryLogMapper mapper;
    private final JdbcTemplate jdbc;
    private final Executor executor;
    private final SysConfigService sysConfigService;

    public AiQueryLogService(AiQueryLogMapper mapper, JdbcTemplate jdbc,
                             @Qualifier("auditLogExecutor") Executor executor) {
        this(mapper, jdbc, executor, null);
    }

    @Autowired
    public AiQueryLogService(AiQueryLogMapper mapper, JdbcTemplate jdbc,
                             @Qualifier("auditLogExecutor") Executor executor,
                             SysConfigService sysConfigService) {
        this.mapper = mapper;
        this.jdbc = jdbc;
        this.executor = executor;
        this.sysConfigService = sysConfigService;
    }

    public void checkDailyQuota(LoginUser user) {
        if (user == null || user.isAdmin()) {
            return;
        }
        int quota = sysConfigService != null ? sysConfigService.getInt("security.daily_token_quota", 100000) : 100000;
        if (quota <= 0) {
            return;
        }
        Long used = jdbc.queryForObject(
                "SELECT COALESCE(SUM(total_tokens), 0) FROM ai_query_log WHERE user_id = ? AND CAST(created_at AS DATE) = CURRENT_DATE",
                Long.class, user.getUserId());
        long usedTokens = used != null ? used : 0L;
        if (usedTokens >= quota) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS,
                    "您今日 AI Token 配额已用尽 (" + usedTokens + "/" + quota + ")，请联系管理员调整配额");
        }
    }

    public void record(LoginUser user, String scene, String question, String answerPreview,
                       int matchedDocCount, int aclFilteredCount, long costMs, String status, String errorMsg) {
        recordWithUsage(user, scene, question, answerPreview, matchedDocCount, aclFilteredCount,
                null, null, null, costMs, status, errorMsg);
    }

    public void recordWithUsage(LoginUser user, String scene, String question, String answerPreview,
                                int matchedDocCount, int aclFilteredCount,
                                Integer realPromptTokens, Integer realCompletionTokens, Integer realTotalTokens,
                                long costMs, String status, String errorMsg) {
        String traceId = MDC.get(TraceIdFilter.MDC_KEY);
        try {
            executor.execute(() -> persist(traceId, user, scene, question, answerPreview,
                    matchedDocCount, aclFilteredCount, realPromptTokens, realCompletionTokens, realTotalTokens,
                    costMs, status, errorMsg));
        } catch (Exception ex) {
            log.debug("AI 查询日志提交失败: {}", ex.getMessage());
        }
    }

    void persist(String traceId, LoginUser user, String scene, String question, String answer,
                 int matched, int aclFiltered, long costMs, String status, String errorMsg) {
        persist(traceId, user, scene, question, answer, matched, aclFiltered, null, null, null, costMs, status, errorMsg);
    }

    void persist(String traceId, LoginUser user, String scene, String question, String answer,
                 int matched, int aclFiltered,
                 Integer realPromptTokens, Integer realCompletionTokens, Integer realTotalTokens,
                 long costMs, String status, String errorMsg) {
        try {
            AiQueryLog row = new AiQueryLog();
            row.setTraceId(traceId);
            if (user != null) {
                row.setUserId(user.getUserId());
                row.setUsername(user.getUsername() != null ? user.getUsername() : user.getNickname());
                row.setDeptId(user.getDeptId());
                row.setRoleCode(user.getRoleCode());
            }
            row.setScene(StringUtils.hasText(scene) ? scene : "RAG_CHAT");
            row.setQuestion(truncate(question == null ? "" : question, QUESTION_MAX));
            row.setAnswerPreview(truncate(answer, PREVIEW_MAX));
            row.setMatchedDocCount(matched);
            row.setAclFilteredCount(aclFiltered);
            int prompt = (realPromptTokens != null && realPromptTokens > 0)
                    ? realPromptTokens
                    : estimateTokens(question) + matched * CONTEXT_TOKENS_PER_DOC;
            int completion = (realCompletionTokens != null && realCompletionTokens > 0)
                    ? realCompletionTokens
                    : estimateTokens(answer);
            int total = (realTotalTokens != null && realTotalTokens > 0)
                    ? realTotalTokens
                    : (prompt + completion);
            row.setPromptTokens(prompt);
            row.setCompletionTokens(completion);
            row.setTotalTokens(total);
            row.setCostMs(costMs);
            row.setStatus(StringUtils.hasText(status) ? status : "SUCCESS");
            row.setErrorMsg(truncate(errorMsg, PREVIEW_MAX));
            row.setCreatedAt(LocalDateTime.now());
            mapper.insert(row);
        } catch (Exception ex) {
            log.warn("AI 查询日志写入失败: {}", ex.getMessage());
        }
    }

    public int estimateTokens(String text) {
        if (!StringUtils.hasText(text)) {
            return 0;
        }
        return (int) Math.round(text.length() / 1.6);
    }

    public void syncFeedback(Long userId, String question, String feedback) {
        if (userId == null || !StringUtils.hasText(question)) {
            return;
        }
        try {
            Long id = mapper.selectList(new LambdaQueryWrapper<AiQueryLog>()
                            .select(AiQueryLog::getId)
                            .eq(AiQueryLog::getUserId, userId)
                            .eq(AiQueryLog::getQuestion, truncate(question, QUESTION_MAX))
                            .eq(AiQueryLog::getScene, "RAG_CHAT")
                            .orderByDesc(AiQueryLog::getId)
                            .last("LIMIT 1"))
                    .stream().findFirst().map(AiQueryLog::getId).orElse(null);
            if (id != null) {
                mapper.update(null, new LambdaUpdateWrapper<AiQueryLog>()
                        .eq(AiQueryLog::getId, id)
                        .set(AiQueryLog::getFeedback, feedback));
            }
        } catch (Exception ex) {
            log.debug("同步 AI 反馈失败: {}", ex.getMessage());
        }
    }

    public PageResult<AiQueryLog> page(String scene, String status, String keyword, String feedback,
                                       Long deptId, int pageNum, int pageSize) {
        LambdaQueryWrapper<AiQueryLog> w = new LambdaQueryWrapper<AiQueryLog>()
                .eq(StringUtils.hasText(scene), AiQueryLog::getScene, scene)
                .eq(StringUtils.hasText(status), AiQueryLog::getStatus, status)
                .eq(StringUtils.hasText(feedback), AiQueryLog::getFeedback, feedback)
                .eq(deptId != null, AiQueryLog::getDeptId, deptId)
                .orderByDesc(AiQueryLog::getId);
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            w.and(q -> q.like(AiQueryLog::getQuestion, k).or().like(AiQueryLog::getUsername, k));
        }
        Long ownerId = ownerScope();
        if (ownerId != null) {
            w.eq(AiQueryLog::getUserId, ownerId);
        }
        Page<AiQueryLog> p = mapper.selectPage(new Page<>(Math.max(pageNum, 1), Math.min(Math.max(pageSize, 1), 200)), w);
        return PageResult.of(p.getRecords(), p.getTotal(), p.getCurrent(), p.getSize());
    }

    public AiQueryLog detail(Long id) {
        AiQueryLog row = mapper.selectById(id);
        Long ownerId = ownerScope();
        if (row == null || (ownerId != null && !ownerId.equals(row.getUserId()))) {
            return null;
        }
        return row;
    }

    public Map<String, Object> stats(int days) {
        int d = Math.min(Math.max(days, 1), 90);
        LocalDate startDay = LocalDate.now().minusDays(d - 1L);
        Timestamp since = Timestamp.valueOf(startDay.atStartOfDay());
        Long ownerId = ownerScope();
        String scope = ownerId != null ? " AND user_id = ?" : "";
        Object[] args = ownerId != null ? new Object[]{since, ownerId} : new Object[]{since};
        String base = " FROM ai_query_log WHERE created_at >= ?" + scope;

        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> sum = jdbc.queryForMap("SELECT COUNT(*) AS total,"
                + " COALESCE(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END), 0) AS ok,"
                + " COALESCE(AVG(cost_ms), 0) AS avg_cost,"
                + " COALESCE(SUM(total_tokens), 0) AS tokens,"
                + " COALESCE(SUM(acl_filtered_count), 0) AS acl,"
                + " COALESCE(SUM(CASE WHEN feedback = 'DOWN' THEN 1 ELSE 0 END), 0) AS down,"
                + " COALESCE(SUM(CASE WHEN feedback = 'UP' THEN 1 ELSE 0 END), 0) AS up" + base, args);
        long total = num(sum.get("total"));
        out.put("days", d);
        out.put("totalQueries", total);
        out.put("successRate", total == 0 ? 100.0 : Math.round(num(sum.get("ok")) * 1000.0 / total) / 10.0);
        out.put("avgCostMs", Math.round(dbl(sum.get("avg_cost"))));
        out.put("totalTokens", num(sum.get("tokens")));
        out.put("aclBlockedTotal", num(sum.get("acl")));
        out.put("downvoteCount", num(sum.get("down")));
        out.put("upvoteCount", num(sum.get("up")));

        out.put("topUsers", jdbc.query("SELECT COALESCE(username, 'unknown') AS username, COUNT(*) AS cnt" + base
                        + " GROUP BY username ORDER BY cnt DESC LIMIT 5",
                (rs, i) -> Map.<String, Object>of("username", rs.getString("username"), "count", rs.getLong("cnt")), args));
        out.put("byScene", jdbc.query("SELECT scene, COUNT(*) AS cnt" + base + " GROUP BY scene ORDER BY cnt DESC",
                (rs, i) -> Map.<String, Object>of("scene", rs.getString("scene"), "count", rs.getLong("cnt")), args));

        Map<String, long[]> perDay = new LinkedHashMap<>();
        for (int i = 0; i < d; i++) {
            perDay.put(startDay.plusDays(i).toString(), new long[2]);
        }
        jdbc.query("SELECT CAST(created_at AS DATE) AS d, COUNT(*) AS cnt, COALESCE(SUM(total_tokens), 0) AS tk" + base
                + " GROUP BY CAST(created_at AS DATE)", rs -> {
            java.sql.Date dt = rs.getDate("d");
            long[] v = dt != null ? perDay.get(dt.toLocalDate().toString()) : null;
            if (v != null) {
                v[0] = rs.getLong("cnt");
                v[1] = rs.getLong("tk");
            }
        }, args);
        List<Map<String, Object>> trend = new ArrayList<>();
        perDay.forEach((k, v) -> trend.add(Map.of("date", k, "count", v[0], "tokens", v[1])));
        out.put("perDay", trend);
        return out;
    }

    private Long ownerScope() {
        LoginUser user = SecurityContextHelper.getCurrentUserOrNull();
        if (user == null) {
            return -1L;
        }
        String role = user.getRoleCode();
        return user.isAdmin() || "MANAGER".equalsIgnoreCase(role) ? null : user.getUserId();
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    private static double dbl(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0d;
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() > max ? s.substring(0, max) : s;
    }
}
