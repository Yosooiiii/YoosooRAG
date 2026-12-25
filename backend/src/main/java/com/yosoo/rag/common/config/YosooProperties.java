package com.yosoo.rag.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 集中管理 yosoo.* 自定义配置项
 */
@Data
@Component
@ConfigurationProperties(prefix = "yosoo")
public class YosooProperties {

    private Jwt jwt = new Jwt();
    private Ai ai = new Ai();
    private Storage storage = new Storage();

    @Data
    public static class Jwt {
        private String secret;
        private long expirationMs = 86_400_000L;
    }

    @Data
    public static class Ai {
        private boolean mockEnabled = true;
        private int chunkSize = 500;
        private int chunkOverlap = 80;
        private int topK = 4;
        private double similarityThreshold = 0.55;
    }

    @Data
    public static class Storage {
        private String localDir = "./uploads";
    }
}
