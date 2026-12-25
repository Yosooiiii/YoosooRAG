# 01 - 系统整体架构、技术栈选型与 REST API 完整参考（V2）

本文档全面阐述 **YoosooRAG V2** 的分层架构、核心技术选型决策、模块包结构、**全部 44 个 REST API 接口契约** 以及团队**「代码精简、文档详尽（Clean Code + Docs-First）」**的工程规范。

---

## 一、V2 技术栈全景与选型依据

| 层次 | 技术组件 | 版本 | 核心选型理由 |
| :--- | :--- | :--- | :--- |
| **运行底座** | JDK 21 LTS + Spring Boot | 21 / 3.4.5 | 长期支持版本，原生支持 Record、Text Block、虚拟线程；Spring Boot 3 生态最稳。 |
| **AI & RAG 框架** | Spring AI + Apache Tika | 1.0.0 | 官方 OpenAI 兼容抽象（`ChatClient` + `VectorStore`），一套代码无缝切换 DeepSeek / 通义千问 / 硅基流动 / Ollama；内置 Tika 解析 PDF/Word/Excel/MD。 |
| **混合检索** | 自研 Okapi BM25 (中文 Bigram) + PgVector RRF | V2 内置 | 解决 DeepSeek 仅提供 Chat API 无 Embedding 接口的痛点；`AI_EMBEDDING_PROVIDER=none` 开箱高精检索，开启 Embedding 后自动升级双路 RRF 融合。 |
| **数据与向量库** | PostgreSQL 16 + pgvector (+ H2 零依赖预览) | pg16 | **一库三用**：同库承载 10 张业务表 + `kb_vector_store` HNSW 向量索引 + Flowable `ACT_*` 表，2C2G 内存仅占 350MB。 |
| **工作流引擎** | Flowable 7 Process Engine | 7.2.0 | 精简引入 `flowable-spring-boot-starter-process`，零冗余 CMMN/DMN 表；通过 `ServiceTask` 让 AI 深度参与审批路由。 |
| **持久层 & 安全** | MyBatis-Plus + Spring Security 6 + JJWT | 3.5.12 / 0.12.6 | 无状态 JWT 认证 + `@PreAuthorize("hasRole('ADMIN')")` 方法级 RBAC + OpenAPI 3 (Swagger) 自动接口文档。 |
| **企业级前端** | **Vue 3 + TypeScript + TDesign Vue Next** | 3.5 / 1.21 | 采用腾讯 **TDesign Vue Next (`tdesign-vue-next` + `tdesign-icons-vue-next`)** 与 TDesign Starter 企业级中后台布局规范，配合 Pinia 与 `marked` 渲染流式 Markdown。 |
| **容器化与反代** | Docker Multi-Stage + Nginx 1.27 Alpine | 1.27 | 内置阿里云 Maven 与 npmmirror 加速源；Nginx 显式关闭代理缓冲 (`proxy_buffering off`) 保障 SSE 零延迟逐字流式推送。 |

---

## 二、前后端目录与模块化包结构

### 1. 后端分层结构 (`backend/src/main/java/com/yosoo/rag/`)

```text
com.yosoo.rag
├── YoosooRagApplication.java              # 启动入口，@MapperScan("com.yosoo.rag.module.**.mapper")
├── common/                                # 【通用底座：可跨项目直接复用】
│   ├── api/                               # Result<T> 统一响应体、ErrorCode 错误码枚举
│   ├── config/                            # YosooProperties、MyBatisPlusConfig、OpenApiConfig
│   ├── exception/                         # BusinessException + GlobalExceptionHandler 全局拦截
│   └── security/                          # LoginUser、JwtTokenProvider、JwtAuthenticationFilter、SecurityConfig、SecurityContextHelper
└── module/                                # 【业务自治模块层】
    ├── system/                            # 认证、个人中心、工作台概览、用户/部门管理、热配置与审计日志
    │   ├── controller/                    # HealthController, AuthController, DashboardController, AdminController
    │   ├── service/                       # AuthService, DashboardService, AdminService, SysConfigService, AuditLogService
    │   ├── entity/ & mapper/ & dto/       # SysDept, SysUser, SysConfig, SysAuditLog
    ├── rag/                               # 知识库分类、Chunk Studio、混合检索、多轮 SSE 问答与 OA 草稿抽取
    │   ├── controller/                    # KnowledgeDocController, RagChatController
    │   ├── pipeline/                      # TextChunker, AclFilterBuilder, HybridRetriever
    │   ├── service/                       # KnowledgeDocService, RagChatService
    │   ├── entity/ & mapper/ & dto/       # KbCategory, KnowledgeDoc, KbChunk, RagSession, RagMessage
    ├── oa/                                # Flowable 7 多流程审批、时间线、撤回、转办、重审与 CSV 导出
    │   ├── controller/                    # OaApprovalController
    │   ├── service/                       # OaApprovalService
    │   ├── entity/ & mapper/ & dto/       # OaApprovalOrder, ApprovalTaskVO, ProcessTimelineVO, TransferTaskRequest
    └── audit/                             # Flowable ServiceTask 回调与 AI 合规风控审计引擎
        ├── delegate/                      # AiComplianceAuditDelegate (JavaDelegate)
        ├── service/                       # AiComplianceAuditService (DeepSeek Structured Output + SysConfig 兜底)
        └── dto/                           # ComplianceAuditResult
```

### 2. 前端页面架构 (`frontend/src/` — TDesign Starter 布局)

```text
frontend/src/
├── styles/tokens.css                      # 设计 Token 与 TDesign 主题语义变量
├── api/request.ts                         # Axios 统一拦截器（自动注入 Bearer Token 与错误提示）
├── stores/auth.ts                         # Pinia 登录态、角色权限与部门信息管理
├── layout/MainLayout.vue                  # TDesign Starter 侧边导航 + 顶栏 + 个人中心抽屉
├── router/index.ts                        # 路由守卫与 7 大功能页面注册
└── views/
    ├── LoginView.vue                      # 登录页（支持演示角色一键填充体验）
    ├── DashboardView.vue                  # 工作台数据概览（聚合 KPI + 近 7 日趋势）
    ├── KnowledgeView.vue                  # 知识库中心 + Chunk Studio 切片检视/编辑/Re-index
    ├── RagChatView.vue                    # 多轮 SSE 智能问答 Copilot + 引用溯源 + 对话抽取 OA 草稿
    ├── ApprovalView.vue                   # OA 审批中心（报销/请假/采购发起、待办、时间轴、撤回、转办、CSV 导出）
    ├── OrgAdminView.vue                   # 组织架构与用户 RBAC 管理
    ├── SettingsView.vue                   # AI 与制度风控参数热配置中心 (sys_config)
    └── AuditLogView.vue                   # 全链路操作审计日志检索
```

---

## 三、REST API 完整端点参考表（共 44 个接口）

> 除 `GET /api/health`、`POST /api/auth/login`、`GET /actuator/health` 及 Swagger 静态资源外，所有接口均需在请求头携带 `Authorization: Bearer <jwt_token>`。
> 普通 JSON 接口统一返回 `Result<T> = { "code": 200, "message": "ok", "data": ..., "timestamp": ... }`。

### 0. 健康探针 (`HealthController`)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/health` | 公开 | 服务健康探针（Docker Healthcheck 使用），返回运行状态与 `aiMockMode` |

### 1. 认证与个人中心 (`AuthController` · `/api/auth`)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `POST` | `/api/auth/login` | 公开 | 账号密码登录，校验 BCrypt 哈希并签发 JWT |
| `GET` | `/api/auth/me` | 登录用户 | 获取当前登录用户详情与部门信息 |
| `PUT` | `/api/auth/profile` | 登录用户 | 修改当前用户昵称、邮箱、手机号 |
| `PUT` | `/api/auth/password` | 登录用户 | 校验旧密码后修改个人登录密码 |
| `GET` | `/api/auth/depts` | 登录用户 | 获取企业部门列表（供下拉选择器使用） |

### 2. 企业知识库与 Chunk Studio (`KnowledgeDocController` · `/api/rag`)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/rag/categories` | 登录用户 | 查询知识库分类目录列表 |
| `POST` | `/api/rag/categories` | 登录用户 | 新增知识库分类 |
| `DELETE` | `/api/rag/categories/{id}` | 登录用户 | 删除指定知识库分类 |
| `GET` | `/api/rag/docs` | ACL 过滤 | 按 `categoryId` / `visibility` / `keyword` 筛选有权访问的文档 |
| `POST` | `/api/rag/docs/upload` | 登录用户 | Multipart 上传 PDF/Word/MD/TXT，解析切片并写入 `kb_chunk`（及可选 PgVector） |
| `PUT` | `/api/rag/docs/{id}` | 上传者/ADMIN | 更新文档标题、分类、可见范围，同步下级切片 ACL 标签 |
| `DELETE` | `/api/rag/docs/{id}` | 上传者/ADMIN | 删除文档及级联清理所有关联切片 |
| `GET` | `/api/rag/docs/{id}/chunks` | ACL 过滤 | Chunk Studio：查看指定文档的全部分片与字符统计 |
| `PUT` | `/api/rag/chunks/{chunkId}` | 上传者/ADMIN | Chunk Studio：人工在线修订单条切片正文 |
| `POST` | `/api/rag/docs/{id}/reindex` | 上传者/ADMIN | Chunk Studio：传入新 `chunkSize` / `chunkOverlap` 从 `full_content` 重建切片索引 |

### 3. 多轮制度问答与 OA 草稿抽取 (`RagChatController` · `/api/rag`)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/rag/sessions` | 本人隔离 | 查询当前用户的历史对话会话列表 |
| `POST` | `/api/rag/sessions` | 登录用户 | 创建新会话（可绑定默认 `categoryId`） |
| `PUT` | `/api/rag/sessions/{id}` | 本人隔离 | 重命名会话或更新限定知识库分类 |
| `DELETE` | `/api/rag/sessions/{id}` | 本人隔离 | 删除会话及其全部历史消息 |
| `GET` | `/api/rag/sessions/{id}/messages` | 本人隔离 | 查询会话完整对话记录及每条回复的 `citations` 溯源卡片 |
| `POST` | `/api/rag/chat` | 登录用户 | 同步多轮制度问答（返回完整答案与来源引用） |
| `POST` | `/api/rag/chat/stream` | 登录用户 | **SSE 流式问答**（按序推送 `session` -> `citations` -> JSON `message` -> `done`） |
| `POST` | `/api/rag/chat/extract-oa` | 登录用户 | 从自然语言描述中抽取结构化 `OaDraftExtractVO` 审批草稿 |

### 4. OA 审批流与 AI 合规预审 (`OaApprovalController` · `/api/oa/approvals`)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `POST` | `/api/oa/approvals` | 登录用户 | 发起审批单（`EXPENSE`/`LEAVE`/`PURCHASE`），启动 Flowable 并自动执行 AI 预审 |
| `GET` | `/api/oa/approvals/mine` | 本人 | 查询我发起的审批单（支持 `bizType`/`status`/`riskLevel`/`keyword` 筛选） |
| `GET` | `/api/oa/approvals/all` | 角色过滤 | 查询全量审批单（非管理角色自动收敛为本人单据） |
| `GET` | `/api/oa/approvals/todo` | 审批角色 | 查询当前角色/本人的 Flowable 待办任务（附带 AI 风险预审卡片） |
| `GET` | `/api/oa/approvals/{id}` | 权限校验 | 查询单条审批单详情 |
| `GET` | `/api/oa/approvals/{id}/timeline` | 登录用户 | 查询 Flowable `HistoryService` 完整节点流转时间轴与耗时 |
| `POST` | `/api/oa/approvals/tasks/{taskId}/complete` | 审批人 | 办理任务（同意/驳回 + 审批意见），驱动下游网关路由 |
| `POST` | `/api/oa/approvals/tasks/{taskId}/transfer` | 审批人 | 将待办审批任务转交给其他审批人 |
| `POST` | `/api/oa/approvals/{id}/withdraw` | 发起人/ADMIN | 撤回审批中的流程实例并标记为 `WITHDRAWN` |
| `POST` | `/api/oa/approvals/{id}/re-audit` | 登录用户 | 重新触发 AI 合规预审（适用于修改制度或风控阈值后重评） |
| `GET` | `/api/oa/approvals/export` | 登录用户 | 按条件导出审批单台账为 UTF-8 CSV 文件 |

### 5. 工作台数据概览 (`DashboardController` · `/api/dashboard`)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/dashboard/overview` | 登录用户 | 聚合返回文档数、切片数、审批统计、高风险拦截率与近 7 日活跃趋势 |

### 6. 系统管理与审计日志 (`AdminController` · `/api/admin`)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/admin/users` | 登录用户 | 按关键字/部门查询用户列表（供组织页与转办人选择使用） |
| `POST` | `/api/admin/users` | `ADMIN` | 新增企业员工账号 |
| `PUT` | `/api/admin/users/{id}` | `ADMIN` | 编辑用户部门、角色或启用状态 |
| `POST` | `/api/admin/users/{id}/reset-password` | `ADMIN` | 管理员重置指定用户密码 |
| `DELETE` | `/api/admin/users/{id}` | `ADMIN` | 删除指定用户 |
| `GET` | `/api/admin/depts` | 登录用户 | 查询组织部门列表 |
| `POST` | `/api/admin/depts` | `ADMIN` | 新增部门 |
| `PUT` | `/api/admin/depts/{id}` | `ADMIN` | 编辑部门名称、编码与负责人 |
| `DELETE` | `/api/admin/depts/{id}` | `ADMIN` | 删除部门 |
| `GET` | `/api/admin/configs` | 登录用户 | 查询全部 `sys_config` 动态配置项 |
| `PUT` | `/api/admin/configs` | `ADMIN` | 批量热更新 RAG / AI / OA 风控阈值配置 |
| `GET` | `/api/admin/audit-logs` | 登录用户 | 按 `module`、`keyword`、`limit` 检索操作审计日志 |

---

## 四、工程规范：为什么坚持「Clean Code + Docs-First」？

1. **代码保持极简自解释**：源码中尽量避免大段重复性的废话注释，通过清晰的类名、方法名与 DTO 字段名表达业务意图（如 `TextChunker`、`HybridRetriever`、`AclFilterBuilder`、`AiComplianceAuditDelegate`）。
2. **深度原理沉淀在 `docs/`**：将架构权衡、数据库 ER 图、BM25/RRF 公式、BPMN 流程流转、部署调优脚本集中归档在 `docs/01` ~ `docs/06`，既保持源码清爽易读，又让新成员或面试官能在 10 分钟内系统掌握全部设计精髓。
3. **身份不信任前端传参**：所有写操作与权限隔离均通过 `SecurityContextHelper.getCurrentUser()` 从 JWT 安全上下文提取主体信息，彻底杜绝水平/垂直越权。
4. **敏感配置全外置**：数据库密码、`JWT_SECRET`、`AI_API_KEY` 均通过 `${ENV_VAR}` 注入，仓库仅保留 `.env.example` 模板。
