package com.yosoo.rag.common.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 分布式/单机双模状态存储：
 * - 当多副本部署启用 Redis（StringRedisTemplate 可用）时，限流计数与防重锁自动走 Redis 原子操作；
 * - 当单机/standalone 模式未启用 Redis 或 Redis 临时不可达时，无缝降级到 Caffeine 本地缓存，保障高可用。
 */
@Slf4j
@Component
public class DistributedStateStore {

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;

    private final Cache<String, AtomicInteger> localCounters = Caffeine.newBuilder()
            .maximumSize(50_000)
            .expireAfterWrite(1, TimeUnit.MINUTES)
            .build();

    private final Cache<String, Long> localLocks = Caffeine.newBuilder()
            .maximumSize(20_000)
            .expireAfter(new Expiry<String, Long>() {
                @Override
                public long expireAfterCreate(String key, Long ttlNanos, long currentTime) {
                    return ttlNanos;
                }

                @Override
                public long expireAfterUpdate(String key, Long ttlNanos, long currentTime, long currentDuration) {
                    return currentDuration;
                }

                @Override
                public long expireAfterRead(String key, Long ttlNanos, long currentTime, long currentDuration) {
                    return currentDuration;
                }
            })
            .build();

    public DistributedStateStore(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public boolean isRedisEnabled() {
        return redisTemplateProvider.getIfAvailable() != null;
    }

    /**
     * 原子递增计数器（用于限流窗口），首次创建时设置 TTL。
     */
    public long incrementCounter(String key, long ttlSeconds) {
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                String redisKey = "yosoo:rl:" + key;
                Long count = redis.opsForValue().increment(redisKey);
                if (count != null && count == 1L) {
                    redis.expire(redisKey, Duration.ofSeconds(Math.max(1, ttlSeconds)));
                }
                return count != null ? count : 1L;
            } catch (Exception ex) {
                log.debug("Redis 限流递增降级到本地 Caffeine: key={}, err={}", key, ex.getMessage());
            }
        }
        AtomicInteger counter = localCounters.get(key, k -> new AtomicInteger(0));
        return counter != null ? counter.incrementAndGet() : 1L;
    }

    /**
     * 原子抢占短时互斥锁（用于防重复提交）。
     *
     * @return true 表示成功获取锁；false 表示锁已存在（重复提交）
     */
    public boolean tryAcquireLock(String key, long ttlSeconds) {
        long safeTtl = Math.max(1, ttlSeconds);
        StringRedisTemplate redis = redisTemplateProvider.getIfAvailable();
        if (redis != null) {
            try {
                String redisKey = "yosoo:dup:" + key;
                Boolean acquired = redis.opsForValue().setIfAbsent(redisKey, "1", Duration.ofSeconds(safeTtl));
                return Boolean.TRUE.equals(acquired);
            } catch (Exception ex) {
                log.debug("Redis 防重锁降级到本地 Caffeine: key={}, err={}", key, ex.getMessage());
            }
        }
        long ttlNanos = TimeUnit.SECONDS.toNanos(safeTtl);
        return localLocks.asMap().putIfAbsent(key, ttlNanos) == null;
    }
}
