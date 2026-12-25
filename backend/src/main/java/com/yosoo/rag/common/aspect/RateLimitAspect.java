package com.yosoo.rag.common.aspect;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.yosoo.rag.common.annotation.RateLimit;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.security.SecurityContextHelper;
import com.yosoo.rag.common.util.IpUaUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@Aspect
@Component
public class RateLimitAspect {

    private final Cache<String, AtomicInteger> counters = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterWrite(1, TimeUnit.MINUTES)
            .build();

    private final AtomicLong totalBlocked = new AtomicLong(0);

    public long getTotalBlocked() {
        return totalBlocked.get();
    }

    @Around("@annotation(rateLimit)")
    public Object around(ProceedingJoinPoint pjp, RateLimit rateLimit) throws Throwable {
        String methodKey = StringUtils.hasText(rateLimit.key())
                ? rateLimit.key()
                : pjp.getSignature().toShortString();
        String subject = resolveSubject(rateLimit.scope());
        String cacheKey = methodKey + ":" + subject;

        AtomicInteger counter = counters.get(cacheKey, k -> new AtomicInteger(0));
        if (counter != null && counter.incrementAndGet() > rateLimit.permitsPerMinute()) {
            totalBlocked.incrementAndGet();
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }
        return pjp.proceed();
    }

    private String resolveSubject(RateLimit.Scope scope) {
        if (scope == RateLimit.Scope.GLOBAL) {
            return "global";
        }
        if (scope == RateLimit.Scope.USER) {
            LoginUser user = SecurityContextHelper.getCurrentUserOrNull();
            if (user != null && user.getUserId() != null) {
                return "u:" + user.getUserId();
            }
        }
        HttpServletRequest request = currentRequest();
        return "ip:" + IpUaUtil.getClientIp(request);
    }

    private HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return (attrs instanceof ServletRequestAttributes sra) ? sra.getRequest() : null;
    }
}
