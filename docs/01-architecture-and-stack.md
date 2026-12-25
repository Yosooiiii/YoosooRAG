# 01 - 系统整体架构、技术栈选型与 REST API 完整参考（V3）

本文档全面阐述 **YoosooRAG V3**（**102 个后端 Java 源文件 · 13 张业务表 · 71 个 REST 接口 · 4 套 Flowable 流程 · 9 大前端视图**）的分层架构、技术选型依据、包结构、完整 API 契约以及「Clean Code + Docs-First」工程规范。

---

## 一、V3 技术栈全景与选型依据

| 层次 | 技术组件 | 版本 | 核心选型理由 |
| :--- | :--- | :--- | :--- |
| **运行底座** | JDK 21 LTS + Spring Boot | 21 / 3.4.5 | 长期支持版本，原生支持 Record、Text Block、虚拟线程；Spring Boot 3 生态稳健。 |
| **AI & RAG 框架** | Spring AI + Apache Tika | 1.0.0 | 官方 OpenAI 兼容抽象（`ChatClient` + `VectorStore`），一套代码无缝切换 DeepSeek / 通义千问 / 硅基流动 / Ollama；内置 Tika 解析 PDF/Word/Excel/MD。 |
| **混合检索 & 沙箱** | Okapi BM25 (中文 Bigram) + PgVector RRF | V3 内置 | 解决 DeepSeek 仅提供 Chat API 无 Embedding 的痛点；新增 `debugRetrieve` 权限与打分诊断沙箱，支持模拟任意角色/部门验证 ACL 物理拦截。 |
| **数据与向量库** | PostgreSQL 16 + pgvector (+ H2 零依赖预览) | pg16 | **一库三用**：同库承载 13 张业务表 + `kb_vector_store` HNSW 向量索引 + Flowable `ACT_*` 表，2C2G 内存仅占 350MB。 |
| **工作流引擎** | Flowable 7 Process Engine | 7.2.0 | 精简引入 `flowable-spring-boot-starter-process`，自动部署 4 套 BPMN 2.0 流程；提供 `RepositoryService` 流程定义监控与批量任务办理。 |
| **持久层 & 安全** | MyBatis-Plus + Spring Security 6 + JJWT | 3.5.12 / 0.12.6 | 无状态 JWT 认证 + `@PreAuthorize("hasRole('ADMIN')")` 方法级 RBAC + OpenAPI 3 (Swagger) 自动接口文档。 |
| **企业级前端** | **Vue 3 + TypeScript + TDesign Vue Next** | 3.5 / 1.21 | 采用腾讯 **TDesign Vue Next (`tdesign-vue-next` + `tdesign-icons-vue-next`)** 与 TDesign Starter 规范，内置全局 `Ctrl+K` 命令面板、通知铃铛抽屉、响应式侧栏与 `marked` 流式渲染。 |
| **容器化与反代** | Docker Multi-Stage + Nginx 1.27 Alpine | 1.27 | 内置阿里云 Maven 与 npmmirror 加速源；Nginx 关闭代理缓冲 (`proxy_buffering off`) 保障 SSE 零延迟逐字流式推送。 |

---

## 二、前后端目录与模块化包结构

### 1. 后端分层结构 (`backend/src/main/java/com/yosoo/rag/` — 102 个 Java 文件)

```text
com.yosoo.rag
├── YoosooRagApplication.java              # 启动入口，@MapperScan("com.yosoo.rag.module.**.mapper")
├── common/                                # 【通用底座：可跨项目直接复用】
│   ├── api/                               # Result<T> 统一响应体、ErrorCode 错误码枚举
│   ├── config/                            # YosooProperties、MyBatisPlusConfig、OpenApiConfig
│   ├── exception/                         # BusinessException + GlobalExceptionHandler 全局拦截
│   └── security/                          # LoginUser、JwtTokenProvider、JwtAuthenticationFilter、SecurityConfig、SecurityContextHelper
└── module/                                # 【五大业务自治模块层】
    ├── system/                            # 认证、个人中心、工作台、组织 RBAC、热配置、审计日志、站内通知
    │   ├── controller/                    # HealthController, AuthController, DashboardController, AdminController, NotificationController
    │   ├── service/                       # AuthService, DashboardService, AdminService, SysConfigService, AuditLogService, NotificationService
    │   └── entity/ & mapper/ & dto/       # SysDept, SysUser, SysConfig, SysAuditLog, SysNotification
    ├── rag/                               # 知识库、Chunk Studio、在线 Markdown 创建、ACL 调试沙箱、多轮 SSE、Prompt 模板与反馈导出
    │   ├── controller/                    # KnowledgeDocController, RagChatController
    │   ├── pipeline/                      # TextChunker, AclFilterBuilder, HybridRetriever (含 debugRetrieve)
    │   ├── service/                       # KnowledgeDocService, RagChatService
    │   └── entity/ & mapper/ & dto/       # KbCategory, KnowledgeDoc, KbChunk, RagSession, RagMessage, RagPromptTemplate
    ├── docstudio/                         # 【V3 新增】AI 公文起草、制度合规审查与一键发布入企业知识库
    │   ├── controller/                    # DocStudioController
    │   ├── service/                       # DocStudioService
    │   └── entity/ & mapper/ & dto/       # AiDocDraft, DraftGenerateRequest, ComplianceReviewRequest, PublishToKbRequest
    ├── oa/                                # Flowable 7 四大审批流、流程定义监控、批量办理、时间轴、撤回转办与 CSV 导出
    │   ├── controller/                    # OaApprovalController, OaProcessController
    │   ├── service/                       # OaApprovalService
    │   └── entity/ & mapper/ & dto/       # OaApprovalOrder, ApprovalTaskVO, ProcessTimelineVO, ProcessDefinitionVO, BatchCompleteRequest
    └── audit/                             # Flowable ServiceTask 回调与 AI 合规风控审计引擎
        ├── delegate/                      # AiComplianceAuditDelegate (JavaDelegate)
        ├── service/                       # AiComplianceAuditService (DeepSeek Structured Output + SysConfig 兜底)
        └── dto/                           # ComplianceAuditResult
```

### 2. 前端页面架构 (`frontend/src/` — TDesign Starter 9 大视图)

```text
frontend/src/
├── styles/tokens.css                      # 设计 Token 与 TDesign 主题语义变量
├── api/request.ts                         # Axios 统一拦截器（Bearer Token 注入与错误提示）
├── stores/auth.ts                         # Pinia 登录态、角色权限与部门信息管理
├── layout/MainLayout.vue                  # TDesign Starter 响应式侧栏 + 通知铃铛抽屉 + 全局 Ctrl+K 命令面板 + 个人中心抽屉
├── router/index.ts                        # 路由守卫与 9 大视图注册
└── views/
    ├── LoginView.vue                      # 1. 登录页（演示角色一键填充体验）
    ├── DashboardView.vue                  # 2. 工作台数据概览（聚合指标 + 近 7 日趋势）
    ├── KnowledgeView.vue                  # 3. 知识库中心（上传/在线写 MD/批量删除/Chunk Studio/Retrieval & ACL Debug Sandbox）
    ├── RagChatView.vue                    # 4. 多轮 SSE 智能问答（Prompt 模板抽屉/赞踩反馈/导出 MD/对话抽取 OA 草稿）
    ├── DocStudioView.vue                  # 5. 【V3 新增】AI 公文与合规工作台（AI 起草/合规审查/一键发布入知识库）
    ├── ApprovalView.vue                   # 6. OA 审批中心（4大流程发起/待办批量审批/时间轴/转办撤回/Flowable 流程定义监控）
    ├── OrgAdminView.vue                   # 7. 组织架构与用户 RBAC 管理
    ├── SettingsView.vue                   # 8. AI 与制度风控参数热配置中心 (sys_config)
    └── AuditLogView.vue                   # 9. 全链路操作审计日志检索
```

---

## 三、REST API 完整端点参考表（10 个控制器 · 共 71 个接口）

> 除 `GET /api/health`、`POST /api/auth/login`、`GET /actuator/health` 及 Swagger 静态资源外，其余接口均需请求头携带 `Authorization: Bearer <jwt_token>`。
> 普通接口统一返回 `Result<T> = { "code": 200, "message": "ok", "data": ..., "timestamp": ... }`。

### 0. 健康探针 (`HealthController` · 1 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/health` | 公开 | 服务健康探针（Docker Healthcheck 使用），返回运行状态与 `aiMockMode` |

### 1. 认证与个人中心 (`AuthController` · `/api/auth` · 5 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `POST` | `/api/auth/login` | 公开 | 账号密码登录，校验 BCrypt 哈希并签发 JWT |
| `GET` | `/api/auth/me` | 登录用户 | 获取当前登录用户详情与部门信息 |
| `PUT` | `/api/auth/profile` | 登录用户 | 修改当前用户昵称、邮箱、手机号 |
| `PUT` | `/api/auth/password` | 登录用户 | 校验旧密码后修改个人登录密码 |
| `GET` | `/api/auth/depts` | 登录用户 | 获取企业部门列表 |

### 2. 企业知识库、Chunk Studio 与调试沙箱 (`KnowledgeDocController` · `/api/rag` · 13 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/rag/categories` | 登录用户 | 查询知识库分类目录列表 |
| `POST` | `/api/rag/categories` | 登录用户 | 新增知识库分类 |
| `DELETE` | `/api/rag/categories/{id}` | 登录用户 | 删除指定知识库分类 |
| `GET` | `/api/rag/docs` | ACL 过滤 | 按 `categoryId` / `visibility` / `keyword` 筛选有权访问的文档 |
| `POST` | `/api/rag/docs/upload` | 登录用户 | Multipart 上传 PDF/Word/Excel/MD/TXT，解析切片并索引入库 |
| `POST` | `/api/rag/docs/create-text` | 登录用户 | **V3**：在线编写 Markdown 制度文档并直接切片入库 |
| `PUT` | `/api/rag/docs/{id}` | 上传者/ADMIN | 更新文档标题、分类、可见范围并同步下级切片 ACL 标签 |
| `DELETE` | `/api/rag/docs/{id}` | 上传者/ADMIN | 删除单篇文档及级联清理所有关联切片 |
| `POST` | `/api/rag/docs/batch-delete` | 上传者/ADMIN | **V3**：批量删除有权限的知识库文档及其切片 |
| `GET` | `/api/rag/docs/{id}/chunks` | ACL 过滤 | Chunk Studio：查看指定文档全部分片与字符统计 |
| `PUT` | `/api/rag/chunks/{chunkId}` | 上传者/ADMIN | Chunk Studio：人工在线修订单条切片正文 |
| `POST` | `/api/rag/docs/{id}/reindex` | 上传者/ADMIN | Chunk Studio：传入新 `chunkSize`/`chunkOverlap` 重建切片索引 |
| `POST` | `/api/rag/debug/search` | 登录用户 | **V3**：Retrieval & ACL Debug Sandbox，模拟指定角色/部门检索并返回耗时与拦截统计 |

### 3. 多轮制度问答、Prompt 库与 OA 抽取 (`RagChatController` · `/api/rag` · 15 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/rag/sessions` | 本人隔离 | 查询当前用户的历史对话会话列表 |
| `POST` | `/api/rag/sessions` | 登录用户 | 创建新会话（可绑定默认 `categoryId`） |
| `PUT` | `/api/rag/sessions/{id}` | 本人隔离 | 重命名会话或更新限定知识库分类 |
| `DELETE` | `/api/rag/sessions/{id}` | 本人隔离 | 删除会话及其全部历史消息 |
| `GET` | `/api/rag/sessions/{id}/messages` | 本人隔离 | 查询会话完整对话历史、引用溯源与点赞/点踩状态 |
| `GET` | `/api/rag/sessions/{id}/export` | 本人隔离 | **V3**：导出完整对话与引用溯源为 Markdown 文件 (`.md`) |
| `POST` | `/api/rag/chat` | 登录用户 | 同步多轮制度问答（返回完整答案与来源引用） |
| `POST` | `/api/rag/chat/stream` | 登录用户 | SSE 流式问答（按序推送 `session` -> `citations` -> JSON `message` -> `done`） |
| `POST` | `/api/rag/chat/extract-oa` | 登录用户 | 从自然语言描述中抽取结构化 `OaDraftExtractVO` 审批草稿 |
| `POST` | `/api/rag/messages/{id}/feedback` | 本人隔离 | **V3**：提交或清除助手回复的点赞 (`UP`) / 点踩 (`DOWN`) 反馈 |
| `GET` | `/api/rag/prompts` | 登录用户 | **V3**：按分类查询快捷 Prompt 提示词模板列表 |
| `POST` | `/api/rag/prompts` | 登录用户 | **V3**：新增自定义 Prompt 模板 |
| `PUT` | `/api/rag/prompts/{id}` | 创建者/ADMIN | **V3**：编辑 Prompt 模板 |
| `DELETE` | `/api/rag/prompts/{id}` | 创建者/ADMIN | **V3**：删除 Prompt 模板 |
| `POST` | `/api/rag/prompts/{id}/use` | 登录用户 | **V3**：记录 Prompt 模板使用次数（热度排序） |

### 4. OA 审批流与 Flowable 流程定义监控 (`OaApprovalController` + `OaProcessController` · 13 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `POST` | `/api/oa/approvals` | 登录用户 | 发起审批单（`EXPENSE`/`LEAVE`/`PURCHASE`/`CONTRACT`），自动触发 AI 合规预审 |
| `GET` | `/api/oa/approvals/mine` | 本人 | 查询我发起的审批单（支持多维度筛选） |
| `GET` | `/api/oa/approvals/all` | 角色过滤 | 查询全量审批单（非管理角色自动收敛为本人单据） |
| `GET` | `/api/oa/approvals/todo` | 审批角色 | 查询当前角色/本人的 Flowable 待办任务（附带 AI 风险卡片） |
| `GET` | `/api/oa/approvals/{id}` | 权限校验 | 查询单条审批单详情 |
| `GET` | `/api/oa/approvals/{id}/timeline` | 登录用户 | 查询 Flowable `HistoryService` 完整节点流转时间轴与耗时 |
| `POST` | `/api/oa/approvals/tasks/{taskId}/complete` | 审批人 | 办理单个审批任务（同意/驳回 + 审批意见） |
| `POST` | `/api/oa/approvals/tasks/batch-complete` | 审批人 | **V3**：批量办理勾选的多个待办任务并返回成功/失败明细 |
| `POST` | `/api/oa/approvals/tasks/{taskId}/transfer` | 审批人 | 将待办审批任务转交给其他审批人 |
| `POST` | `/api/oa/approvals/{id}/withdraw` | 发起人/ADMIN | 撤回审批中的流程实例并标记为 `WITHDRAWN` |
| `POST` | `/api/oa/approvals/{id}/re-audit` | 登录用户 | 重新触发 AI 合规预审 |
| `GET` | `/api/oa/approvals/export` | 登录用户 | 按条件导出审批单台账为 UTF-8 CSV 文件 |
| `GET` | `/api/oa/processes` | 登录用户 | **V3**：查询 Flowable 已部署的全部 BPMN 流程定义、版本与活跃实例数 |

### 5. 工作台数据概览 (`DashboardController` · `/api/dashboard` · 1 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/dashboard/overview` | 登录用户 | 聚合返回文档/切片数、审批统计、高风险拦截率与近 7 日活跃趋势 |

### 6. 系统管理与审计日志 (`AdminController` · `/api/admin` · 12 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` / `POST` | `/api/admin/users` | 登录 / `ADMIN` | 查询用户列表 / 新增企业员工账号 |
| `PUT` / `DELETE` | `/api/admin/users/{id}` | `ADMIN` | 编辑用户部门、角色、状态 / 删除用户 |
| `POST` | `/api/admin/users/{id}/reset-password` | `ADMIN` | 管理员重置指定用户密码 |
| `GET` / `POST` | `/api/admin/depts` | 登录 / `ADMIN` | 查询部门列表 / 新增部门 |
| `PUT` / `DELETE` | `/api/admin/depts/{id}` | `ADMIN` | 编辑部门信息 / 删除部门 |
| `GET` / `PUT` | `/api/admin/configs` | 登录 / `ADMIN` | 查询全部 `sys_config` 动态参数 / 批量热更新 |
| `GET` | `/api/admin/audit-logs` | 登录用户 | 按 `module`、`keyword`、`limit` 检索操作审计日志 |

### 7. 站内消息通知 (`NotificationController` · `/api/notifications` · 4 个 · V3 新增)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/notifications` | 本人隔离 | 查询当前用户的站内通知列表（支持 `unreadOnly=true`） |
| `GET` | `/api/notifications/unread-count` | 本人隔离 | 查询未读通知数量（驱动顶栏铃铛红点角标） |
| `POST` | `/api/notifications/{id}/read` | 本人隔离 | 标记单条通知为已读 |
| `POST` | `/api/notifications/read-all` | 本人隔离 | 一键全部标记为已读 |

### 8. AI 公文写作与合规审查工作台 (`DocStudioController` · `/api/doc-studio` · 7 个 · V3 新增)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` / `POST` | `/api/doc-studio/drafts` | 登录用户 | 查询公文草稿列表 / 新建保存草稿 |
| `PUT` / `DELETE` | `/api/doc-studio/drafts/{id}` | 作者/ADMIN | 更新保存公文草稿 / 删除草稿 |
| `POST` | `/api/doc-studio/generate` | 登录用户 | **AI 公文起草**：结合企业知识库检索参考制度生成规范公文并落库 |
| `POST` | `/api/doc-studio/review` | 登录用户 | **AI 合规审查**：对照企业制度逐条核查文稿风险与冲突条款 |
| `POST` | `/api/doc-studio/drafts/{id}/publish-kb` | 作者/ADMIN | **一键发布入库**：将定稿公文直接写入 `kb_document` 并自动切片索引 |

---

## 四、工程规范：为什么坚持「Clean Code + Docs-First」？

1. **代码精简自解释**：源码保持低噪声与清晰命名（如 `TextChunker`、`HybridRetriever`、`AclFilterBuilder`、`DocStudioService`、`AiComplianceAuditDelegate`），不堆积过时行内注释。
2. **深度原理归档在 `docs/`**：架构权衡、13 张表 ER 关系、BM25+RRF 算法、4 套 BPMN 流程图与部署脚本统一沉淀在 `docs/01` ~ `docs/06`。
3. **身份零信任原则**：业务操作人一律取自 `SecurityContextHelper.getCurrentUser()`，绝不信任前端传入的 `userId`/`deptId`。
4. **敏感配置全外置**：数据库密码、`JWT_SECRET`、`AI_API_KEY` 全部通过 `${ENV_VAR}` 注入，仓库不保存任何真实密钥或服务器 IP。
