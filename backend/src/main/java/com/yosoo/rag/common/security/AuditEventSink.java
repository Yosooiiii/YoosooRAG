package com.yosoo.rag.common.security;

public interface AuditEventSink {

    void recordHttpAudit(LoginUser user,
                         String traceId,
                         String module,
                         String action,
                         String httpMethod,
                         String requestUri,
                         String clientIp,
                         String requestParams,
                         long costMs,
                         String status,
                         String errorMsg);
}
