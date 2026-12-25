# 01 - 项目整体架构、技术栈选型与脚手架规范

本文档记录 **YoosooRAG** 脚手架的从零设计过程，帮助你理解“为什么这么选技术”、“目录为什么这么分”以及“如何把它当作通用企业后端脚手架复用”。

---

## 一、为什么选择这套技术栈？

| 技术组件 | 选定版本 | 为什么选它（对比与选型理由） |
| :--- | :--- | :--- |
| **JDK 21 LTS** | 21 | 当前最新长期支持版本，支持虚拟线程、Record、Text Block，是 Spring Boot 3 / Spring AI 的最佳拍档。 |
| **Spring Boot 3.4** | 3.4.5 | 山东/潍坊企业 Java 生态主流底座，自动装配完善、生态最稳。 |
| **Spring AI** | 1.0.0 | Spring 官方出品的大模型抽象层，一套 `ChatClient` + `VectorStore` API 即可无缝切换 DeepSeek、通义千问、硅基流动、Ollama，无需重写业务代码。 |
| **PostgreSQL 16 + pgvector** | pg16 | **架构极简王牌**：相比“MySQL + Milvus/ES”多库架构，PostgreSQL 一个数据库就能同时存**业务表 + Flowable 流程表 + HNSW 向量索引**，支持在同库做 ACID 事务与元数据过滤，运维成本直降 70%。 |
| **Flowable 7** | 7.2.0 | 比老旧的 Activiti 对 Spring Boot 3 兼容性更好；我们引入精简版 `flowable-spring-boot-starter-process`，只加载流程引擎，不产生 CMMN/DMN 冗余表。 |
| **MyBatis-Plus** | 3.5.12 | 国内 Java 企业开发标配 ORM 增强工具，减少 80% 样板 CRUD 代码。 |
| **Spring Security 6 + JJWT** | 0.12.6 | 无状态 JWT 认证体系，天然适配前后端分离和未来的微服务网关扩展。 |
| **Vue 3 + TypeScript + Element Plus** | Vue 3.5 | 国内企业管理后台最普遍的前端技术栈，组件齐全，开发演示界面效率极高。 |

---

## 二、后端目录结构与脚手架分层规范

```text
backend/src/main/java/com/yosoo/rag/
├── YoosooRagApplication.java        # 启动入口，扫描 module.**.mapper
├── common/                          # 【脚手架通用底座：跨项目可直接复用】
│   ├── api/                         # Result<T> 统一响应体、ErrorCode 错误码枚举
│   ├── exception/                   # BusinessException + GlobalExceptionHandler 全局拦截
│   ├── config/                      # YosooProperties 配置类、OpenApiConfig、MyBatisPlusConfig
│   └── security/                    # LoginUser、JwtTokenProvider、JwtAuthenticationFilter、SecurityConfig
└── module/                          # 【业务模块层：高内聚、低耦合，方便按需增删】
    ├── system/                      # 模块1：登录认证、用户与组织部门管理
    ├── rag/                         # 模块2：知识库上传解析切片、ACL 检索、SSE 问答
    ├── oa/                          # 模块3：OA 审批单据与 Flowable 任务流转
    └── audit/                       # 模块4：Flowable ServiceTask 联动 RAG 执行 AI 合规预审
```

### 脚手架核心规范约定
1. **统一返回契约**：所有普通 HTTP 接口必须返回 `Result<T>`（SSE 流式接口除外），格式为 `{ code, message, data, timestamp }`。
2. **异常不穿透 Controller**：业务校验失败统一抛出 `BusinessException(ErrorCode.xxx)`，由 `GlobalExceptionHandler` 统一转换为规范 JSON，不在每个 Controller 里写 `try-catch`。
3. **无状态鉴权与上下文传递**：请求头携带 `Authorization: Bearer <token>`，过滤器解析出 `LoginUser`（包含 `userId / deptId / roleCode`）存入 `SecurityContextHolder`，业务层随时通过 `SecurityContextHelper.getCurrentUser()` 获取，**严禁前端传 `userId` 当作当前操作人（防越权篡改）**。
4. **敏感配置外置**：所有数据库密码、JWT 密钥、大模型 `API_KEY` 全部通过环境变量 `${...}` 注入，仓库只提交 `.env.example`，真实 `.env` 永远在 `.gitignore` 中忽略。
