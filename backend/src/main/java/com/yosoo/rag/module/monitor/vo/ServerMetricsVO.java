package com.yosoo.rag.module.monitor.vo;

import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
@Builder
public class ServerMetricsVO {
    private String status;
    private LocalDateTime collectedAt;
    private Map<String, Object> jvm;
    private Map<String, Object> cpu;
    private Map<String, Object> threads;
    private List<Map<String, Object>> gc;
    private Map<String, Object> disk;
    private Map<String, Object> hikari;
    private List<Map<String, Object>> caches;
    private Map<String, Object> rateLimit;
    private Map<String, Object> flowable;
    private Map<String, Object> business;
}
