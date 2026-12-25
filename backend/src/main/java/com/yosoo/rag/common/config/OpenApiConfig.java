package com.yosoo.rag.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 / Swagger 文档配置，支持右上角全局配置 Bearer JWT Token
 */
@Configuration
public class OpenApiConfig {

    private static final String BEARER_SCHEME = "BearerAuth";

    @Bean
    public OpenAPI yosooOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("YoosooRAG - 企业级 RAG + AI-OA 审批流脚手架 API")
                        .version("v0.1.0")
                        .description("基于 Spring Boot 3 + Spring AI + PgVector + Flowable 7 构建的企业级脚手架")
                        .contact(new Contact().name("YoosooRAG").url("https://github.com/Yosooiiii/YoosooRAG")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME,
                        new SecurityScheme()
                                .name(BEARER_SCHEME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")));
    }
}
