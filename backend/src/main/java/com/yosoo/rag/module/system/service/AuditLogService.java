package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yosoo.rag.common.api.PageResult;
import com.yosoo.rag.common.security.AuditEventSink;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.trace.TraceIdFilter;
import com.yosoo.rag.module.system.entity.SysAuditLog;
import com.yosoo.rag.module.system.mapper.SysAuditLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogService implements AuditEventSink {

    private final SysAuditLogMapper auditLogMapper;

    public void record(LoginUser user, String module, String action, String targetId, String detail) {
        SysAuditLog entry = new SysAuditLog();
        entry.setTraceId(MDC.get(TraceIdFilter.MDC_KEY));
        entry.setOperatorId(user != null ? user.getUserId() : null);
        entry.setOperator(user != null ? user.getUsername() : "system");
        entry.setRoleCode(user != null ? user.getRoleCode() : "SYSTEM");
        entry.setModule(module);
        entry.setAction(action);
        entry.setTargetId(targetId);
        entry.setCostMs(0L);
        entry.setDetail(detail);
        entry.setStatus("SUCCESS");
        entry.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(entry);
    }

    public void recordSystem(String operator, String module, String action, String targetId, String detail) {
        SysAuditLog entry = new SysAuditLog();
        entry.setTraceId(MDC.get(TraceIdFilter.MDC_KEY));
        entry.setOperator(operator);
        entry.setRoleCode("SYSTEM");
        entry.setModule(module);
        entry.setAction(action);
        entry.setTargetId(targetId);
        entry.setCostMs(0L);
        entry.setDetail(detail);
        entry.setStatus("SUCCESS");
        entry.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(entry);
    }

    @Override
    @Async("auditLogExecutor")
    public void recordHttpAudit(LoginUser user,
                                String traceId,
                                String module,
                                String action,
                                String httpMethod,
                                String requestUri,
                                String clientIp,
                                String requestParams,
                                long costMs,
                                String status,
                                String errorMsg) {
        try {
            SysAuditLog entry = new SysAuditLog();
            entry.setTraceId(StringUtils.hasText(traceId) ? traceId : MDC.get(TraceIdFilter.MDC_KEY));
            entry.setOperatorId(user != null ? user.getUserId() : null);
            entry.setOperator(user != null ? user.getUsername() : "anonymous");
            entry.setRoleCode(user != null ? user.getRoleCode() : "GUEST");
            entry.setModule(module);
            entry.setAction(action);
            entry.setHttpMethod(httpMethod);
            entry.setRequestUri(requestUri);
            entry.setClientIp(clientIp);
            entry.setRequestParams(requestParams);
            entry.setCostMs(costMs);
            entry.setDetail(StringUtils.hasText(httpMethod) ? httpMethod + " " + requestUri : requestUri);
            entry.setStatus(StringUtils.hasText(status) ? status : "SUCCESS");
            entry.setErrorMsg(errorMsg);
            entry.setCreatedAt(LocalDateTime.now());
            auditLogMapper.insert(entry);
        } catch (Exception ex) {
            log.warn("异步写入审计日志失败: {}", ex.getMessage());
        }
    }

    public List<SysAuditLog> query(String module, String keyword, int limit) {
        LambdaQueryWrapper<SysAuditLog> wrapper = new LambdaQueryWrapper<SysAuditLog>()
                .orderByDesc(SysAuditLog::getCreatedAt, SysAuditLog::getId);
        if (StringUtils.hasText(module)) {
            wrapper.eq(SysAuditLog::getModule, module);
        }
        if (StringUtils.hasText(keyword)) {
            wrapper.and(w -> w.like(SysAuditLog::getOperator, keyword)
                    .or().like(SysAuditLog::getAction, keyword)
                    .or().like(SysAuditLog::getDetail, keyword));
        }
        List<SysAuditLog> all = auditLogMapper.selectList(wrapper);
        return all.size() > limit ? all.subList(0, limit) : all;
    }

    public PageResult<SysAuditLog> queryPage(String module, String status, String keyword, int pageNum, int pageSize) {
        int safePage = Math.max(1, pageNum);
        int safeSize = Math.max(1, Math.min(pageSize, 100));
        LambdaQueryWrapper<SysAuditLog> wrapper = new LambdaQueryWrapper<SysAuditLog>()
                .orderByDesc(SysAuditLog::getCreatedAt, SysAuditLog::getId);
        if (StringUtils.hasText(module)) {
            wrapper.eq(SysAuditLog::getModule, module.trim());
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(SysAuditLog::getStatus, status.trim().toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(SysAuditLog::getOperator, kw)
                    .or().like(SysAuditLog::getAction, kw)
                    .or().like(SysAuditLog::getDetail, kw)
                    .or().like(SysAuditLog::getRequestUri, kw)
                    .or().like(SysAuditLog::getTraceId, kw));
        }
        Page<SysAuditLog> page = auditLogMapper.selectPage(new Page<>(safePage, safeSize), wrapper);
        return PageResult.of(page.getRecords(), page.getTotal(), safePage, safeSize);
    }
}
