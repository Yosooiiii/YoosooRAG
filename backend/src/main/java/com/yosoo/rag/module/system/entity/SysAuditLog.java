package com.yosoo.rag.module.system.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_audit_log")
public class SysAuditLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String traceId;
    private Long operatorId;
    private String operator;
    private String roleCode;
    private String module;
    private String action;
    private String targetId;
    private String httpMethod;
    private String requestUri;
    private String clientIp;
    private String requestParams;
    private Long costMs;
    private String detail;
    private String status;
    private String errorMsg;
    private LocalDateTime createdAt;
}
