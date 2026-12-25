package com.yosoo.rag;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * YoosooRAG 启动入口
 * <p>
 * 企业级 RAG 知识库 + AI-OA 审批流后端脚手架。
 */
@SpringBootApplication
@MapperScan("com.yosoo.rag.module.**.mapper")
public class YoosooRagApplication {

    public static void main(String[] args) {
        SpringApplication.run(YoosooRagApplication.class, args);
    }
}
