package com.yosoo.rag.module.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.aspect.RateLimitAspect;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.monitor.vo.OnlineSessionVO;
import com.yosoo.rag.module.monitor.vo.ServerMetricsVO;
import com.yosoo.rag.module.system.entity.SysLoginLog;
import com.yosoo.rag.module.system.entity.SysOnlineSession;
import com.yosoo.rag.module.system.mapper.SysLoginLogMapper;
import com.yosoo.rag.module.system.mapper.SysOnlineSessionMapper;
import com.yosoo.rag.module.system.service.OnlineSessionService;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.io.File;
import java.lang.management.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class MonitorService {

    private static final int HISTORY_SIZE = 60;
    private static final double MB = 1024.0 * 1024.0;

    private final SysOnlineSessionMapper sessionMapper;
    private final SysLoginLogMapper loginLogMapper;
    private final OnlineSessionService onlineSessionService;
    private final CacheManager cacheManager;
    private final RateLimitAspect rateLimitAspect;
    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final ObjectProvider<RepositoryService> repositoryService;
    private final ObjectProvider<RuntimeService> runtimeService;
    private final ObjectProvider<TaskService> taskService;

    @Value("${spring.threads.virtual.enabled:false}")
    private boolean virtualThreads;

    private final Deque<Map<String, Object>> history = new ArrayDeque<>();

    public List<OnlineSessionVO> listOnline(String currentTokenId) {
        LocalDateTime now = LocalDateTime.now();
        return sessionMapper.selectList(new LambdaQueryWrapper<SysOnlineSession>()
                        .eq(SysOnlineSession::getRevoked, false)
                        .gt(SysOnlineSession::getExpireAt, now)
                        .orderByDesc(SysOnlineSession::getLastActiveAt))
                .stream()
                .map(s -> OnlineSessionVO.builder()
                        .tokenId(s.getTokenId()).userId(s.getUserId()).username(s.getUsername())
                        .nickname(s.getNickname()).deptName(s.getDeptName()).roleCode(s.getRoleCode())
                        .clientIp(s.getClientIp()).browser(s.getBrowser()).os(s.getOs())
                        .loginTime(s.getLoginTime()).lastActiveAt(s.getLastActiveAt()).expireAt(s.getExpireAt())
                        .current(s.getTokenId() != null && s.getTokenId().equals(currentTokenId))
                        .build())
                .toList();
    }

    public void kick(String tokenId, LoginUser operator) {
        if (operator != null && tokenId.equals(operator.getTokenId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能强制下线当前会话");
        }
        onlineSessionService.revokeToken(tokenId);
    }

    public void kickUser(Long userId, LoginUser operator) {
        if (operator != null && userId.equals(operator.getUserId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能强制下线自己");
        }
        onlineSessionService.revokeUserSessions(userId);
    }

    public PageResult<SysLoginLog> pageLoginLogs(String status, String keyword, int pageNum, int pageSize) {
        LambdaQueryWrapper<SysLoginLog> w = new LambdaQueryWrapper<SysLoginLog>()
                .eq(StringUtils.hasText(status), SysLoginLog::getStatus, status)
                .orderByDesc(SysLoginLog::getId);
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            w.and(q -> q.like(SysLoginLog::getUsername, k).or().like(SysLoginLog::getClientIp, k));
        }
        Page<SysLoginLog> p = loginLogMapper.selectPage(
                new Page<>(Math.max(pageNum, 1), Math.min(Math.max(pageSize, 1), 200)), w);
        return PageResult.of(p.getRecords(), p.getTotal(), p.getCurrent(), p.getSize());
    }

    public Map<String, Object> loginStats(int days) {
        int d = Math.min(Math.max(days, 1), 90);
        LocalDate startDay = LocalDate.now().minusDays(d - 1L);
        Timestamp since = Timestamp.valueOf(startDay.atStartOfDay());
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Object> sum = jdbc.queryForMap("SELECT"
                + " COALESCE(SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END), 0) AS ok,"
                + " COALESCE(SUM(CASE WHEN status <> 'SUCCESS' THEN 1 ELSE 0 END), 0) AS fail"
                + " FROM sys_login_log WHERE created_at >= ?", since);
        out.put("days", d);
        out.put("successCount", num(sum.get("ok")));
        out.put("failCount", num(sum.get("fail")));
        out.put("topFailIps", jdbc.query("SELECT client_ip, COUNT(*) AS cnt FROM sys_login_log"
                        + " WHERE created_at >= ? AND status <> 'SUCCESS' AND client_ip IS NOT NULL"
                        + " GROUP BY client_ip ORDER BY cnt DESC LIMIT 5", (rs, i) ->
                        Map.<String, Object>of("ip", rs.getString("client_ip"), "count", rs.getLong("cnt")), since));

        Map<String, long[]> perDay = new LinkedHashMap<>();
        for (int i = 0; i < d; i++) {
            perDay.put(startDay.plusDays(i).toString(), new long[2]);
        }
        jdbc.query("SELECT CAST(created_at AS DATE) AS d,"
                + " SUM(CASE WHEN status = 'SUCCESS' THEN 1 ELSE 0 END) AS ok,"
                + " SUM(CASE WHEN status <> 'SUCCESS' THEN 1 ELSE 0 END) AS fail"
                + " FROM sys_login_log WHERE created_at >= ? GROUP BY CAST(created_at AS DATE)", rs -> {
            java.sql.Date dt = rs.getDate("d");
            long[] v = dt != null ? perDay.get(dt.toLocalDate().toString()) : null;
            if (v != null) {
                v[0] = rs.getLong("ok");
                v[1] = rs.getLong("fail");
            }
        }, since);
        List<Map<String, Object>> trend = new ArrayList<>();
        perDay.forEach((k, v) -> trend.add(Map.of("date", k, "success", v[0], "fail", v[1])));
        out.put("perDay", trend);
        return out;
    }

    public ServerMetricsVO serverMetrics() {
        return ServerMetricsVO.builder()
                .status("UP")
                .collectedAt(LocalDateTime.now())
                .jvm(jvmInfo())
                .cpu(cpuInfo())
                .threads(threadInfo())
                .gc(gcInfo())
                .disk(diskInfo())
                .hikari(hikariInfo())
                .caches(cacheInfo())
                .rateLimit(Map.of("totalBlocked", rateLimitAspect.getTotalBlocked()))
                .flowable(flowableInfo())
                .business(businessInfo())
                .build();
    }

    public List<Map<String, Object>> metricHistory() {
        synchronized (history) {
            return new ArrayList<>(history);
        }
    }

    @Scheduled(fixedRate = 10000)
    public void sample() {
        try {
            MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("time", System.currentTimeMillis());
            point.put("heapUsedMb", round(heap.getUsed() / MB));
            point.put("cpuLoad", cpuInfo().get("processCpuLoad"));
            point.put("liveThreads", ManagementFactory.getThreadMXBean().getThreadCount());
            Object active = hikariInfo().get("active");
            point.put("hikariActive", active != null ? active : 0);
            synchronized (history) {
                if (history.size() >= HISTORY_SIZE) {
                    history.pollFirst();
                }
                history.addLast(point);
            }
        } catch (Exception ex) {
            log.debug("指标采样失败: {}", ex.getMessage());
        }
    }

    private Map<String, Object> jvmInfo() {
        RuntimeMXBean rt = ManagementFactory.getRuntimeMXBean();
        MemoryMXBean mem = ManagementFactory.getMemoryMXBean();
        MemoryUsage heap = mem.getHeapMemoryUsage();
        MemoryUsage nonHeap = mem.getNonHeapMemoryUsage();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("uptimeMs", rt.getUptime());
        m.put("startTime", LocalDateTime.ofInstant(Instant.ofEpochMilli(rt.getStartTime()), ZoneId.systemDefault()));
        m.put("javaVersion", System.getProperty("java.version"));
        m.put("vmName", rt.getVmName());
        m.put("heapUsedMb", round(heap.getUsed() / MB));
        m.put("heapCommittedMb", round(heap.getCommitted() / MB));
        m.put("heapMaxMb", round(heap.getMax() / MB));
        m.put("nonHeapUsedMb", round(nonHeap.getUsed() / MB));
        m.put("nonHeapCommittedMb", round(nonHeap.getCommitted() / MB));
        return m;
    }

    private Map<String, Object> cpuInfo() {
        OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
        Map<String, Object> m = new LinkedHashMap<>();
        double proc = 0;
        double sys = 0;
        if (os instanceof com.sun.management.OperatingSystemMXBean sun) {
            proc = Math.max(sun.getProcessCpuLoad(), 0);
            sys = Math.max(sun.getCpuLoad(), 0);
        }
        m.put("processCpuLoad", round(proc * 100));
        m.put("systemCpuLoad", round(sys * 100));
        m.put("availableProcessors", os.getAvailableProcessors());
        m.put("systemLoadAverage", round(Math.max(os.getSystemLoadAverage(), 0)));
        return m;
    }

    private Map<String, Object> threadInfo() {
        ThreadMXBean t = ManagementFactory.getThreadMXBean();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("live", t.getThreadCount());
        m.put("peak", t.getPeakThreadCount());
        m.put("daemon", t.getDaemonThreadCount());
        m.put("virtualThreadsEnabled", virtualThreads);
        return m;
    }

    private List<Map<String, Object>> gcInfo() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            list.add(Map.of("name", gc.getName(), "count", gc.getCollectionCount(), "timeMs", gc.getCollectionTime()));
        }
        return list;
    }

    private Map<String, Object> diskInfo() {
        File dir = new File(".").getAbsoluteFile();
        long total = dir.getTotalSpace();
        long free = dir.getUsableSpace();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalGb", round(total / MB / 1024));
        m.put("freeGb", round(free / MB / 1024));
        m.put("usedPercent", total == 0 ? 0 : round((total - free) * 100.0 / total));
        return m;
    }

    private Map<String, Object> hikariInfo() {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            HikariDataSource hikari = dataSource instanceof HikariDataSource h ? h
                    : dataSource.isWrapperFor(HikariDataSource.class) ? dataSource.unwrap(HikariDataSource.class) : null;
            HikariPoolMXBean pool = hikari != null ? hikari.getHikariPoolMXBean() : null;
            if (pool != null) {
                m.put("active", pool.getActiveConnections());
                m.put("idle", pool.getIdleConnections());
                m.put("total", pool.getTotalConnections());
                m.put("waiting", pool.getThreadsAwaitingConnection());
                m.put("maxPoolSize", hikari.getMaximumPoolSize());
            }
        } catch (Exception ex) {
            log.debug("Hikari 指标读取失败: {}", ex.getMessage());
        }
        return m;
    }

    private List<Map<String, Object>> cacheInfo() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (String name : cacheManager.getCacheNames()) {
            if (cacheManager.getCache(name) instanceof CaffeineCache cc) {
                com.github.benmanes.caffeine.cache.Cache<Object, Object> nc = cc.getNativeCache();
                CacheStats s = nc.stats();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", name);
                m.put("estimatedSize", nc.estimatedSize());
                m.put("hitCount", s.hitCount());
                m.put("missCount", s.missCount());
                m.put("hitRate", s.requestCount() == 0 ? 0.0 : round(s.hitRate() * 100));
                m.put("evictionCount", s.evictionCount());
                list.add(m);
            }
        }
        return list;
    }

    private Map<String, Object> flowableInfo() {
        Map<String, Object> m = new LinkedHashMap<>();
        try {
            RepositoryService rs = repositoryService.getIfAvailable();
            RuntimeService rt = runtimeService.getIfAvailable();
            TaskService ts = taskService.getIfAvailable();
            m.put("deployedDefinitions", rs != null ? rs.createProcessDefinitionQuery().count() : 0);
            m.put("runningInstances", rt != null ? rt.createProcessInstanceQuery().count() : 0);
            m.put("openTasks", ts != null ? ts.createTaskQuery().count() : 0);
        } catch (Exception ex) {
            log.debug("Flowable 指标读取失败: {}", ex.getMessage());
        }
        return m;
    }

    private Map<String, Object> businessInfo() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("users", count("sys_user"));
        m.put("documents", count("kb_document"));
        m.put("chunks", count("kb_chunk"));
        m.put("onlineSessions", count("sys_online_session WHERE revoked = FALSE AND expire_at > CURRENT_TIMESTAMP"));
        m.put("orders", count("oa_approval_order"));
        m.put("unreadNotifications", count("sys_notification WHERE is_read = FALSE"));
        return m;
    }

    private long count(String fromClause) {
        try {
            Long v = jdbc.queryForObject("SELECT COUNT(*) FROM " + fromClause, Long.class);
            return v != null ? v : 0L;
        } catch (Exception ex) {
            return 0L;
        }
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    private static double round(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
