package com.yosoo.rag.module.system.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.system.entity.SysAuditLog;
import com.yosoo.rag.module.system.mapper.SysAuditLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final SysAuditLogMapper auditLogMapper;

    public void record(LoginUser user, String module, String action, String targetId, String detail) {
        SysAuditLog log = new SysAuditLog();
        log.setOperatorId(user != null ? user.getUserId() : null);
        log.setOperator(user != null ? user.getUsername() : "system");
        log.setRoleCode(user != null ? user.getRoleCode() : "SYSTEM");
        log.setModule(module);
        log.setAction(action);
        log.setTargetId(targetId);
        log.setDetail(detail);
        log.setStatus("SUCCESS");
        log.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(log);
    }

    public void recordSystem(String operator, String module, String action, String targetId, String detail) {
        SysAuditLog log = new SysAuditLog();
        log.setOperator(operator);
        log.setRoleCode("SYSTEM");
        log.setModule(module);
        log.setAction(action);
        log.setTargetId(targetId);
        log.setDetail(detail);
        log.setStatus("SUCCESS");
        log.setCreatedAt(LocalDateTime.now());
        auditLogMapper.insert(log);
    }

    public List<SysAuditLog> query(String module, String keyword, int limit) {
        LambdaQueryWrapper<SysAuditLog> wrapper = new LambdaQueryWrapper<SysAuditLog>()
                .orderByDesc(SysAuditLog::getCreatedAt);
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
}
