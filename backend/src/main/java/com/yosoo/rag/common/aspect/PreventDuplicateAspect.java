package com.yosoo.rag.common.aspect;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.annotation.PreventDuplicate;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.cache.DistributedStateStore;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.security.SecurityContextHelper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

@Aspect
@Component
@RequiredArgsConstructor
public class PreventDuplicateAspect {

    private final ObjectMapper objectMapper;
    private final DistributedStateStore stateStore;

    @Around("@annotation(preventDuplicate)")
    public Object around(ProceedingJoinPoint pjp, PreventDuplicate preventDuplicate) throws Throwable {
        LoginUser user = SecurityContextHelper.getCurrentUserOrNull();
        String userKey = (user != null && user.getUserId() != null) ? String.valueOf(user.getUserId()) : "anon";

        HttpServletRequest request = currentRequest();
        String uri = request != null ? request.getRequestURI() : pjp.getSignature().toShortString();
        String argsHash = hashArgs(pjp.getArgs());
        String lockKey = userKey + ":" + uri + ":" + argsHash;

        if (!stateStore.tryAcquireLock(lockKey, Math.max(1, preventDuplicate.seconds()))) {
            throw new BusinessException(ErrorCode.DUPLICATE_SUBMIT);
        }
        return pjp.proceed();
    }

    private String hashArgs(Object[] args) {
        if (args == null || args.length == 0) {
            return "empty";
        }
        List<Object> serializable = new ArrayList<>(args.length);
        for (Object arg : args) {
            if (arg instanceof HttpServletRequest || arg instanceof HttpServletResponse
                    || arg instanceof MultipartFile || arg instanceof BindingResult) {
                continue;
            }
            serializable.add(arg);
        }
        String raw;
        try {
            raw = objectMapper.writeValueAsString(serializable);
        } catch (Exception ex) {
            raw = serializable.toString();
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (Exception ex) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    private HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return (attrs instanceof ServletRequestAttributes sra) ? sra.getRequest() : null;
    }
}
