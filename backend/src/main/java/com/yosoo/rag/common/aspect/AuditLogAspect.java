package com.yosoo.rag.common.aspect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.annotation.AuditLog;
import com.yosoo.rag.common.security.AuditEventSink;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.common.util.IpUaUtil;
import com.yosoo.rag.common.util.MaskingUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class AuditLogAspect {

    private static final int MAX_PARAMS_LEN = 1500;
    private static final int MAX_ERROR_LEN = 500;

    private final ObjectProvider<AuditEventSink> auditEventSinkProvider;
    private final ObjectMapper objectMapper;

    @Around("@annotation(auditLog)")
    public Object around(ProceedingJoinPoint pjp, AuditLog auditLog) throws Throwable {
        long start = System.currentTimeMillis();
        HttpServletRequest request = currentRequest();
        String httpMethod = request != null ? request.getMethod() : "";
        String requestUri = request != null ? request.getRequestURI() : pjp.getSignature().toShortString();
        String clientIp = IpUaUtil.getClientIp(request);
        String traceId = MDC.get("traceId");
        LoginUser user = SecurityContextHelper.getCurrentUserOrNull();
        String params = serializeArgs(pjp.getArgs());

        String status = "SUCCESS";
        String errorMsg = null;
        try {
            return pjp.proceed();
        } catch (Throwable ex) {
            status = "FAIL";
            errorMsg = truncate(ex.getMessage(), MAX_ERROR_LEN);
            throw ex;
        } finally {
            long costMs = System.currentTimeMillis() - start;
            if (user == null) {
                user = SecurityContextHelper.getCurrentUserOrNull();
            }
            AuditEventSink sink = auditEventSinkProvider.getIfAvailable();
            if (sink != null) {
                try {
                    sink.recordHttpAudit(user, traceId, auditLog.module(), auditLog.action(),
                            httpMethod, requestUri, clientIp, params, costMs, status, errorMsg);
                } catch (Exception ex) {
                    log.debug("记录操作审计日志失败: {}", ex.getMessage());
                }
            }
        }
    }

    private String serializeArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return "";
        }
        List<Object> filtered = new ArrayList<>(args.length);
        for (Object arg : args) {
            if (arg instanceof HttpServletRequest || arg instanceof HttpServletResponse
                    || arg instanceof MultipartFile || arg instanceof BindingResult
                    || arg instanceof InputStream || arg instanceof OutputStream) {
                continue;
            }
            filtered.add(arg);
        }
        if (filtered.isEmpty()) {
            return "";
        }
        try {
            String json = objectMapper.writeValueAsString(filtered);
            return truncate(MaskingUtil.maskJson(json), MAX_PARAMS_LEN);
        } catch (Exception ex) {
            return truncate(MaskingUtil.maskJson(filtered.toString()), MAX_PARAMS_LEN);
        }
    }

    private String truncate(String val, int maxLen) {
        if (val == null || val.length() <= maxLen) {
            return val;
        }
        return val.substring(0, maxLen);
    }

    private HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return (attrs instanceof ServletRequestAttributes sra) ? sra.getRequest() : null;
    }
}
