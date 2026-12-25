package com.yosoo.rag.common.config;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.Map;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

@Configuration
@EnableAsync(proxyTargetClass = true)
public class AsyncConfig {

    @Bean
    public TaskDecorator mdcTaskDecorator() {
        return new MdcTaskDecorator();
    }

    @Bean(name = {"applicationTaskExecutor", "taskExecutor"})
    @Primary
    public AsyncTaskExecutor applicationTaskExecutor(TaskDecorator mdcTaskDecorator) {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("yosoo-vt-");
        executor.setVirtualThreads(true);
        executor.setTaskDecorator(mdcTaskDecorator);
        return executor;
    }

    @Bean("aiExecutor")
    public ThreadPoolTaskExecutor aiExecutor(TaskDecorator mdcTaskDecorator) {
        return buildExecutor("yosoo-ai-", 4, 16, 100, mdcTaskDecorator,
                new ThreadPoolExecutor.CallerRunsPolicy());
    }

    @Bean("docIndexExecutor")
    public ThreadPoolTaskExecutor docIndexExecutor(TaskDecorator mdcTaskDecorator) {
        return buildExecutor("yosoo-doc-", 2, 8, 200, mdcTaskDecorator,
                new ThreadPoolExecutor.CallerRunsPolicy());
    }

    @Bean("auditLogExecutor")
    public ThreadPoolTaskExecutor auditLogExecutor(TaskDecorator mdcTaskDecorator) {
        return buildExecutor("yosoo-audit-", 2, 4, 500, mdcTaskDecorator,
                new ThreadPoolExecutor.DiscardOldestPolicy());
    }

    private ThreadPoolTaskExecutor buildExecutor(String prefix, int core, int max, int queueCapacity,
                                                 TaskDecorator decorator,
                                                 RejectedExecutionHandler handler) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix(prefix);
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(max);
        executor.setQueueCapacity(queueCapacity);
        executor.setTaskDecorator(decorator);
        executor.setRejectedExecutionHandler(handler);
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        executor.initialize();
        return executor;
    }

    public static class MdcTaskDecorator implements TaskDecorator {

        @Override
        public Runnable decorate(Runnable runnable) {
            Map<String, String> contextMap = MDC.getCopyOfContextMap();
            return () -> {
                Map<String, String> previous = MDC.getCopyOfContextMap();
                try {
                    if (contextMap != null) {
                        MDC.setContextMap(contextMap);
                    } else {
                        MDC.clear();
                    }
                    runnable.run();
                } finally {
                    if (previous != null) {
                        MDC.setContextMap(previous);
                    } else {
                        MDC.clear();
                    }
                }
            };
        }
    }
}
