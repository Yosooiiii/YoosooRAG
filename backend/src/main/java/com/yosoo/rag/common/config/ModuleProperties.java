package com.yosoo.rag.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 模块化可插拔开关配置（yosoo.modules.*）
 * 支持通过环境变量按需裁剪或独立抽取任意业务模块（如仅启用合同引擎或仅启用 BI 看板）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "yosoo.modules")
public class ModuleProperties {
    private boolean rag = true;
    private boolean oa = true;
    private boolean docstudio = true;
    private boolean bi = true;
    private boolean agent = true;
    private boolean monitor = true;
    /**
     * 允许嵌入 iframe 的宿主域名策略（默认 'self' *，生产环境可收紧为具体 ERP/OA 域名）
     */
    private String embedFrameAncestors = "'self' *";
}
