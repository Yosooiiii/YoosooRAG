# 01 - 系统整体架构、技术栈选型与 REST API 完整参考（V4）

本文档全面阐述 **YoosooRAG V4**（**157 个后端 Java 源文件 · 23 张业务表 · 14 个控制器 · 118 个 REST 接口 · 4 套 Flowable 流程 · 17 大前端视图**）的分层架构、技术选型依据、V4 包结构、完整 API 契约以及「Clean Code + Docs-First」工程规范。

---

## 一、V4 技术栈全景与选型依据

| 层次 | 技术组件 | 版本 | 核心选型理由 |
| :--- | :--- | :--- | :--- |
| **运行与并发底座** | **JDK 21 LTS (Virtual Threads) + Spring Boot** | 21 / 3.4.5 | 开启 `spring.threads.virtual.enabled=true` 承接大量 SSE/LLM I/O 阻塞请求；配合 `aiExecutor`、`docIndexExecutor`、`auditLogExecutor` 三个隔离线程池防止相互拖垮。 |
| **本地多级缓存** | **Caffeine + Spring Cache** | 3.x | 零额外中间件内存开销（适合 2C2G），内置 6 大命名缓存（`sys:config`/`sys:dept:tree`/`sys:menu:tree`/`sys:role:perms`/`sys:dict`/`sys:session:revoked`）并开启 `recordStats()` 供监控面板实时观测命中率。 |
| **AI & RAG 框架** | Spring AI + Apache Tika | 1.0.0 | 官方 OpenAI 兼容抽象（`ChatClient` + `VectorStore`），一套代码无缝切换 DeepSeek / 通义千问 / 硅基流动 / Ollama；内置 Tika 解析 PDF/Word/Excel/MD。 |
| **混合检索 & 沙箱** | Okapi BM25 (中文 Bigram) + PgVector RRF | V4 增强 | 仅配置 DeepSeek Chat API 即可高精度检索；内置 `debugRetrieve` 权限与打分诊断沙箱，支持模拟任意角色/部门验证 ACL 物理拦截。 |
| **数据与向量库** | PostgreSQL 16 + pgvector (+ H2 零依赖预览) | pg16 | **一库三用**：同库承载 23 张业务表 + `kb_vector_store` HNSW 向量索引 + Flowable `ACT_*` 表；HikariCP 精细调优 (`YosooHikariPool`)，2C2G 内存仅占 350MB。 |
| **工作流引擎** | Flowable 7 Process Engine | 7.2.0 | 精简引入 `flowable-spring-boot-starter-process`，自动部署 4 套 BPMN 2.0 流程；提供 `RepositoryService` 流程定义监控、批量任务办理与运行态统计。 |
| **安全与治理 AOP** | Spring Security 6 + JJWT + Spring AOP | 6.4 / 0.12.6 | 无状态 JWT (`jti`) + `OnlineSessionService` 实时吊销；`@PreAuthorize("@ss.hasPerm('...')")` 细粒度菜单/按钮权限；`@RateLimit`、`@PreventDuplicate`、`@AuditLog` 三大声明式治理切面；`TraceIdFilter` + `MdcTaskDecorator` 全链路追踪。 |
| **企业级前端** | **Vue 3 + TypeScript + TDesign Vue Next** | 3.5 / 1.21 | 采用腾讯 **TDesign Vue Next (`tdesign-vue-next` + `tdesign-icons-vue-next`)**，17 大视图覆盖业务协同、7 大系统管理与 5 大监控审计，支持动态权限菜单、`Ctrl+K` 命令面板与站内通知抽屉。 |
| **容器化与反代** | Docker Multi-Stage + Nginx 1.27 Alpine | 1.27 | 内置阿里云 Maven 与 npmmirror 加速源；Nginx 关闭代理缓冲 (`proxy_buffering off`) 保障 SSE 零延迟逐字流式推送；支持 `server.shutdown=graceful` 优雅停机。 |

---

## 二、前后端目录与模块化包结构

### 1. 后端分层结构 (`backend/src/main/java/com/yosoo/rag/` — 157 个 Java 文件)

```text
com.yosoo.rag
├── YoosooRagApplication.java              # 启动入口，@MapperScan("com.yosoo.rag.module.**.mapper")
├── common/                                # 【V4 企业级通用底座：可跨项目直接复用】
│   ├── annotation/                        # @RateLimit, @PreventDuplicate, @AuditLog 声明式治理注解
│   ├── api/                               # Result<T> 统一响应体、PageResult<T> 分页响应、ErrorCode 错误码枚举
│   ├── aspect/                            # RateLimitAspect, PreventDuplicateAspect, AuditLogAspect 切面实现
│   ├── config/                            # AsyncConfig(虚拟线程+3大隔离池+MdcTaskDecorator), CacheConfig(Caffeine), MyBatisPlusConfig, OpenApiConfig, YosooProperties
│   ├── exception/                         # BusinessException + GlobalExceptionHandler 全局异常拦截
│   ├── security/                          # LoginUser, JwtTokenProvider(jti), JwtAuthenticationFilter, PermissionService(@ss), SecurityConfig, SecurityContextHelper, SessionAuthorityProvider, AuditEventSink
│   ├── trace/                             # TraceIdFilter (HIGHEST_PRECEDENCE, X-Trace-Id 与 MDC 透传)
│   └── util/                              # IpUaUtil (IP/Browser/OS 解析), MaskingUtil (敏感凭证与 JSON 脱敏)
└── module/                                # 【六大业务自治模块层】
    ├── system/                            # 认证/锁定/在线会话、RBAC 角色菜单、组织树、数据字典、热配置、存储文件、审计日志、通知、工作台
    │   ├── controller/                    # HealthController, AuthController, DashboardController, AdminController, RoleMenuController, DictController, StorageFileController, NotificationController
    │   ├── service/                       # AuthService, OnlineSessionService, AdminService, SysConfigService, StorageFileService, AuditLogService, NotificationService, DashboardService
    │   └── entity/ & mapper/ & dto/       # SysDept, SysRole, SysMenu, SysRoleMenu, SysUser, SysDictType, SysDictData, SysConfig, SysStorageConfig, SysFileRecord, SysOnlineSession, SysLoginLog, SysAuditLog, SysNotification
    ├── monitor/                           # 【V4 新增】在线会话踢人、登录日志统计、AI 提问/Token 审计、JVM/Hikari/Caffeine/Flowable 运行监控
    │   ├── config/                        # MonitorSchedulingConfig (@EnableScheduling 驱动 10s 周期采样)
    │   ├── controller/                    # MonitorController
    │   ├── service/                       # MonitorService, AiQueryLogService
    │   ├── entity/ & mapper/              # AiQueryLog, AiQueryLogMapper
    │   └── vo/                            # OnlineSessionVO, ServerMetricsVO
    ├── rag/                               # 知识库、Chunk Studio、在线 Markdown 创建、ACL 调试沙箱、多轮 SSE、Prompt 模板与反馈导出
    │   ├── controller/                    # KnowledgeDocController, RagChatController
    │   ├── pipeline/                      # TextChunker, AclFilterBuilder, HybridRetriever (含 debugRetrieve)
    │   ├── service/                       # KnowledgeDocService, RagChatService
    │   └── entity/ & mapper/ & dto/       # KbCategory, KnowledgeDoc, KbChunk, RagSession, RagMessage, RagPromptTemplate
    ├── docstudio/                         # AI 公文起草、制度合规审查与一键发布入企业知识库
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

### 2. 前端页面架构 (`frontend/src/` — TDesign Vue Next 17 大视图)

```text
frontend/src/
├── styles/tokens.css                      # 设计 Token 与 TDesign 主题语义变量
├── api/request.ts                         # Axios 统一拦截器（Bearer Token 注入、401 踢下线跳转与错误提示）
├── stores/auth.ts                         # Pinia 登录态、动态菜单树与按钮权限码管理
├── layout/MainLayout.vue                  # 响应式侧栏（业务协同/系统管理/系统监控分组）+ 通知铃铛抽屉 + 全局 Ctrl+K + 个人中心
├── router/index.ts                        # 路由守卫与 17 大视图注册
└── views/
    ├── LoginView.vue                      # 1. 登录页（演示角色一键填充体验）
    ├── DashboardView.vue                  # 2. 工作台数据概览（聚合指标 + 近 7 日趋势）
    ├── KnowledgeView.vue                  # 3. 知识库中心（上传/在线写 MD/批量删除/Chunk Studio/Retrieval & ACL Debug Sandbox）
    ├── RagChatView.vue                    # 4. 多轮 SSE 智能问答（Prompt 模板抽屉/赞踩反馈/导出 MD/对话抽取 OA 草稿）
    ├── DocStudioView.vue                  # 5. AI 公文与合规工作台（AI 起草/合规审查/一键发布入知识库）
    ├── ApprovalView.vue                   # 6. OA 审批中心（4大流程发起/待办批量审批/时间轴/转办撤回/Flowable 流程定义监控）
    ├── OrgAdminView.vue                   # 7. 用户与多级部门树管理（含账号解锁、密码重置）
    ├── RoleAdminView.vue                  # 8. 【V4】角色管理、四级数据范围与菜单树授权
    ├── MenuAdminView.vue                  # 9. 【V4】动态目录/菜单/按钮权限树管理
    ├── DictAdminView.vue                  # 10. 【V4】数据字典类型与字典项标签主题维护
    ├── SettingsView.vue                   # 11. 参数与 AI 热配置中心 (sys_config + 一键清缓存)
    ├── StorageFileView.vue                # 12. 【V4】对象存储配置（Local/MinIO/OSS）与文件台账管理
    ├── OnlineSessionView.vue              # 13. 【V4】在线会话监控与单会话/全端强制下线
    ├── LoginLogView.vue                   # 14. 【V4】登录日志检索、趋势统计与 Top 失败 IP 告警
    ├── AiQueryLogView.vue                 # 15. 【V4】AI 提问与 Token 消费审计、ACL 拦截与赞踩质量看板
    ├── ServerMonitorView.vue              # 16. 【V4】服务运行监控（JVM/CPU/GC/线程/Hikari/Caffeine/Flowable/10s 曲线）
    └── AuditLogView.vue                   # 17. 全链路操作审计日志检索（含 TraceId、耗时、脱敏入参）
```

---

## 三、REST API 完整端点参考表（14 个控制器 · 共 118 个接口）

> 除 `GET /api/health`、`POST /api/auth/login`、`GET /actuator/**` 及 Swagger 静态资源外，其余接口均需请求头携带 `Authorization: Bearer <jwt_token>`。
> 每个响应头自动回传 `X-Trace-Id`；普通接口统一返回 `Result<T> = { "code": 200, "message": "ok", "data": ..., "timestamp": ... }`。

### 0. 健康探针 (`HealthController` · `/api/health` · 1 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/health` | 公开 | 服务健康探针（Docker Healthcheck 使用），返回运行状态与 `aiMockMode` |

### 1. 认证、动态菜单与个人中心 (`AuthController` · `/api/auth` · 7 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `POST` | `/api/auth/login` | 公开 (`@RateLimit` 30/min/IP) | 账号密码登录，校验 BCrypt 与锁定状态，写登录日志与在线会话并签发含 `jti` 的 JWT |
| `POST` | `/api/auth/logout` | 登录用户 | **V4**：主动登出，立即吊销当前 JWT `jti`（写库 + Caffeine `sys:session:revoked`） |
| `GET` | `/api/auth/menus` | 登录用户 | **V4**：获取当前角色可见的动态路由菜单树与按钮权限码集合 (`perms`) |
| `GET` | `/api/auth/me` | 登录用户 | 获取当前登录用户详情、部门、锁定与最近登录信息 |
| `PUT` | `/api/auth/profile` | 登录用户 | 修改当前用户昵称、邮箱、手机号 |
| `PUT` | `/api/auth/password` | 登录用户 | 校验旧密码后修改个人登录密码，并自动吊销其他终端会话 |
| `GET` | `/api/auth/depts` | 登录用户 | 获取企业部门列表 |

### 2. 工作台数据概览 (`DashboardController` · `/api/dashboard` · 1 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/dashboard/overview` | 登录用户 | 聚合返回文档/切片数、审批统计、高风险拦截率与近 7 日活跃趋势 |

### 3. 企业知识库、Chunk Studio 与调试沙箱 (`KnowledgeDocController` · `/api/rag` · 13 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/rag/categories` | 登录用户 | 查询知识库分类目录列表 |
| `POST` | `/api/rag/categories` | 登录用户 | 新增知识库分类 |
| `DELETE` | `/api/rag/categories/{id}` | 登录用户 | 删除指定知识库分类 |
| `GET` | `/api/rag/docs` | ACL 过滤 | 按 `categoryId` / `visibility` / `keyword` 筛选有权访问的文档 |
| `POST` | `/api/rag/docs/upload` | 登录用户 | Multipart 上传 PDF/Word/Excel/MD/TXT，解析切片并索引入库 |
| `POST` | `/api/rag/docs/create-text` | 登录用户 | 在线编写 Markdown 制度文档并直接切片入库 |
| `PUT` | `/api/rag/docs/{id}` | 上传者/ADMIN | 更新文档标题、分类、可见范围并同步下级切片 ACL 标签 |
| `DELETE` | `/api/rag/docs/{id}` | 上传者/ADMIN | 删除单篇文档及级联清理所有关联切片 |
| `POST` | `/api/rag/docs/batch-delete` | 上传者/ADMIN | 批量删除有权限的知识库文档及其切片 |
| `GET` | `/api/rag/docs/{id}/chunks` | ACL 过滤 | Chunk Studio：查看指定文档全部分片与字符统计 |
| `PUT` | `/api/rag/chunks/{chunkId}` | 上传者/ADMIN | Chunk Studio：人工在线修订单条切片正文 |
| `POST` | `/api/rag/docs/{id}/reindex` | 上传者/ADMIN | Chunk Studio：传入新 `chunkSize`/`chunkOverlap` 重建切片索引 |
| `POST` | `/api/rag/debug/search` | 登录用户 | Retrieval & ACL Debug Sandbox，模拟指定角色/部门检索并返回耗时与拦截统计 |

### 4. 多轮制度问答、Prompt 库与 OA 抽取 (`RagChatController` · `/api/rag` · 15 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/rag/sessions` | 本人隔离 | 查询当前用户的历史对话会话列表 |
| `POST` | `/api/rag/sessions` | 登录用户 | 创建新会话（可绑定默认 `categoryId`） |
| `PUT` | `/api/rag/sessions/{id}` | 本人隔离 | 重命名会话或更新限定知识库分类 |
| `DELETE` | `/api/rag/sessions/{id}` | 本人隔离 | 删除会话及其全部历史消息 |
| `GET` | `/api/rag/sessions/{id}/messages` | 本人隔离 | 查询会话完整对话历史、引用溯源与点赞/点踩状态 |
| `GET` | `/api/rag/sessions/{id}/export` | 本人隔离 | 导出完整对话与引用溯源为 Markdown 文件 (`.md`) |
| `POST` | `/api/rag/chat` | 登录 (`@RateLimit` 20/min/USER) | 同步多轮制度问答（返回完整答案与来源引用，异步记入 `ai_query_log`） |
| `POST` | `/api/rag/chat/stream` | 登录 (`@RateLimit` 20/min/USER) | SSE 流式问答（按序推送 `session` -> `citations` -> JSON `message` -> `done`） |
| `POST` | `/api/rag/chat/extract-oa` | 登录 (`@RateLimit` 15/min/USER) | 从自然语言描述中抽取结构化 `OaDraftExtractVO` 审批草稿 |
| `POST` | `/api/rag/messages/{id}/feedback` | 本人隔离 | 提交或清除助手回复的点赞 (`UP`) / 点踩 (`DOWN`) 反馈并同步至 `ai_query_log` |
| `GET` | `/api/rag/prompts` | 登录用户 | 按分类查询快捷 Prompt 提示词模板列表 |
| `POST` | `/api/rag/prompts` | 登录用户 | 新增自定义 Prompt 模板 |
| `PUT` | `/api/rag/prompts/{id}` | 创建者/ADMIN | 编辑 Prompt 模板 |
| `DELETE` | `/api/rag/prompts/{id}` | 创建者/ADMIN | 删除 Prompt 模板 |
| `POST` | `/api/rag/prompts/{id}/use` | 登录用户 | 记录 Prompt 模板使用次数（热度排序） |

### 5. AI 公文写作与合规审查工作台 (`DocStudioController` · `/api/doc-studio` · 7 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/doc-studio/drafts` | 登录用户 | 查询公文草稿列表 |
| `POST` | `/api/doc-studio/drafts` | 登录用户 | 新建保存公文草稿 |
| `PUT` | `/api/doc-studio/drafts/{id}` | 作者/ADMIN | 更新保存公文草稿 |
| `DELETE` | `/api/doc-studio/drafts/{id}` | 作者/ADMIN | 删除公文草稿 |
| `POST` | `/api/doc-studio/generate` | 登录用户 | AI 公文起草：结合企业知识库检索参考制度生成规范公文并落库 |
| `POST` | `/api/doc-studio/review` | 登录用户 | AI 合规审查：对照企业制度逐条核查文稿风险与冲突条款 |
| `POST` | `/api/doc-studio/drafts/{id}/publish-kb` | 作者/ADMIN | 一键发布入库：将定稿公文直接写入 `kb_document` 并自动切片索引 |

### 6. OA 审批流与 Flowable 流程定义监控 (`OaApprovalController` + `OaProcessController` · 13 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `POST` | `/api/oa/approvals` | 登录 (`@PreventDuplicate` 3s + `@AuditLog`) | 发起审批单（`EXPENSE`/`LEAVE`/`PURCHASE`/`CONTRACT`），自动触发 AI 合规预审 |
| `GET` | `/api/oa/approvals/mine` | 本人 | 查询我发起的审批单（支持多维度筛选） |
| `GET` | `/api/oa/approvals/all` | 角色过滤 | 查询全量审批单（非管理角色自动收敛为本人单据） |
| `GET` | `/api/oa/approvals/todo` | 审批角色 | 查询当前角色/本人的 Flowable 待办任务（附带 AI 风险卡片） |
| `GET` | `/api/oa/approvals/{id}` | 权限校验 | 查询单条审批单详情 |
| `GET` | `/api/oa/approvals/{id}/timeline` | 登录用户 | 查询 Flowable `HistoryService` 完整节点流转时间轴与耗时 |
| `POST` | `/api/oa/approvals/tasks/{taskId}/complete` | 审批人 (`@PreventDuplicate` 3s + `@AuditLog`) | 办理单个审批任务（同意/驳回 + 审批意见） |
| `POST` | `/api/oa/approvals/tasks/batch-complete` | 审批人 | 批量办理勾选的多个待办任务并返回成功/失败明细 |
| `POST` | `/api/oa/approvals/tasks/{taskId}/transfer` | 审批人 | 将待办审批任务转交给其他审批人 |
| `POST` | `/api/oa/approvals/{id}/withdraw` | 发起人/ADMIN | 撤回审批中的流程实例并标记为 `WITHDRAWN` |
| `POST` | `/api/oa/approvals/{id}/re-audit` | 登录用户 | 重新触发 AI 合规预审 |
| `GET` | `/api/oa/approvals/export` | 登录用户 | 按条件导出审批单台账为 UTF-8 CSV 文件 |
| `GET` | `/api/oa/processes` | 登录用户 | 查询 Flowable 已部署的全部 BPMN 流程定义、版本与活跃实例数 |

### 7. 站内消息通知 (`NotificationController` · `/api/notifications` · 4 个)
| Method | Endpoint | 权限 | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/notifications` | 本人隔离 | 查询当前用户的站内通知列表（支持 `unreadOnly=true`） |
| `GET` | `/api/notifications/unread-count` | 本人隔离 | 查询未读通知数量（驱动顶栏铃铛红点角标） |
| `POST` | `/api/notifications/{id}/read` | 本人隔离 | 标记单条通知为已读 |
| `POST` | `/api/notifications/read-all` | 本人隔离 | 一键全部标记为已读 |

### 8. 用户、组织树、参数热配置与操作审计 (`AdminController` · `/api/admin` · 17 个)
| Method | Endpoint | 权限 (`@PreAuthorize`) | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/admin/users` | `@ss.hasPerm('sys:user:list')` | 查询企业用户列表（含锁定状态与最近登录信息） |
| `POST` | `/api/admin/users` | `@ss.hasPerm('sys:user:edit')` | 新增企业员工账号 (`@AuditLog`) |
| `PUT` | `/api/admin/users/{id}` | `@ss.hasPerm('sys:user:edit')` | 编辑用户部门、角色、启停状态 (`@AuditLog`) |
| `POST` | `/api/admin/users/{id}/reset-password` | `@ss.hasPerm('sys:user:edit')` | 管理员重置指定用户密码 (`@AuditLog`) |
| `POST` | `/api/admin/users/{id}/unlock` | `@ss.hasPerm('sys:user:edit')` | **V4**：立即解除因连续密码错误触发的账号锁定 |
| `DELETE` | `/api/admin/users/{id}` | `@ss.hasPerm('sys:user:delete')` | 删除用户 (`@AuditLog`) |
| `GET` | `/api/admin/depts` | 登录用户 | 查询扁平部门列表 |
| `GET` | `/api/admin/depts/tree` | 登录用户 | **V4**：查询多级递归组织架构树（命中 `sys:dept:tree` 缓存） |
| `POST` | `/api/admin/depts` | `@ss.hasPerm('sys:dept:edit')` | 新增部门并刷新组织树缓存 (`@AuditLog`) |
| `PUT` | `/api/admin/depts/{id}` | `@ss.hasPerm('sys:dept:edit')` | 编辑部门信息并刷新组织树缓存 (`@AuditLog`) |
| `DELETE` | `/api/admin/depts/{id}` | `@ss.hasPerm('sys:dept:edit')` | 删除部门（校验子部门与在职成员保护）(`@AuditLog`) |
| `GET` | `/api/admin/configs` | `@ss.hasPerm('sys:config:list')` | 查询全部 `sys_config` 动态参数 |
| `POST` | `/api/admin/configs` | `@ss.hasPerm('sys:config:edit')` | **V4**：新增自定义系统参数 (`@AuditLog`) |
| `PUT` | `/api/admin/configs` | `@ss.hasPerm('sys:config:edit')` | 批量热更新系统参数并同步淘汰缓存 (`@AuditLog`) |
| `DELETE` | `/api/admin/configs/{id}` | `@ss.hasPerm('sys:config:edit')` | **V4**：删除自定义系统参数 (`@AuditLog`) |
| `POST` | `/api/admin/configs/refresh-cache` | `@ss.hasPerm('sys:config:edit')` | **V4**：一键清空并重建 `sys:config` Caffeine 缓存 (`@AuditLog`) |
| `GET` | `/api/admin/audit-logs` | `@ss.hasPerm('monitor:audit:list')` | 按 `module`/`keyword`/`traceId`/`status`/`limit` 检索操作审计日志 |

### 9. 角色权限与动态菜单管理 (`RoleMenuController` · `/api/admin` · 10 个 · V4 新增)
| Method | Endpoint | 权限 (`@PreAuthorize`) | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/admin/roles` | `@ss.hasPerm('sys:role:list')` | 查询角色列表（含数据范围与启用状态） |
| `POST` | `/api/admin/roles` | `@ss.hasPerm('sys:role:edit')` | 新增角色 (`@AuditLog`) |
| `PUT` | `/api/admin/roles/{id}` | `@ss.hasPerm('sys:role:edit')` | 编辑角色名称、数据范围与状态 (`@AuditLog`) |
| `DELETE` | `/api/admin/roles/{id}` | `@ss.hasPerm('sys:role:edit')` | 删除非系统内置角色 (`@AuditLog`) |
| `GET` | `/api/admin/roles/{id}/menus` | `@ss.hasPerm('sys:role:list')` | 查询指定角色已绑定的菜单 ID 集合 |
| `PUT` | `/api/admin/roles/{id}/menus` | `@ss.hasPerm('sys:role:edit')` | 批量为角色分配菜单/按钮权限并立即淘汰 `sys:role:perms` 缓存 (`@AuditLog`) |
| `GET` | `/api/admin/menus/tree` | `@ss.hasAnyPerm('sys:menu:list','sys:role:list')` | 查询完整目录/菜单/按钮树 |
| `POST` | `/api/admin/menus` | `@ss.hasPerm('sys:menu:edit')` | 新增菜单或按钮权限节点 (`@AuditLog`) |
| `PUT` | `/api/admin/menus/{id}` | `@ss.hasPerm('sys:menu:edit')` | 编辑菜单节点 (`@AuditLog`) |
| `DELETE` | `/api/admin/menus/{id}` | `@ss.hasPerm('sys:menu:edit')` | 删除菜单节点 (`@AuditLog`) |

### 10. 数据字典管理 (`DictController` · `/api` · 9 个 · V4 新增)
| Method | Endpoint | 权限 (`@PreAuthorize`) | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/admin/dicts/types` | `@ss.hasPerm('sys:dict:list')` | 查询全部字典类型 |
| `POST` | `/api/admin/dicts/types` | `@ss.hasPerm('sys:dict:edit')` | 新增字典类型 (`@AuditLog`) |
| `PUT` | `/api/admin/dicts/types/{id}` | `@ss.hasPerm('sys:dict:edit')` | 编辑字典类型 (`@AuditLog`) |
| `DELETE` | `/api/admin/dicts/types/{id}` | `@ss.hasPerm('sys:dict:edit')` | 删除字典类型 (`@AuditLog`) |
| `GET` | `/api/admin/dicts/data/{dictType}` | `@ss.hasPerm('sys:dict:list')` | 查询指定字典类型下的字典项列表 |
| `POST` | `/api/admin/dicts/data` | `@ss.hasPerm('sys:dict:edit')` | 新增字典项并刷新 `sys:dict` 缓存 (`@AuditLog`) |
| `PUT` | `/api/admin/dicts/data/{id}` | `@ss.hasPerm('sys:dict:edit')` | 编辑字典项并刷新 `sys:dict` 缓存 (`@AuditLog`) |
| `DELETE` | `/api/admin/dicts/data/{id}` | `@ss.hasPerm('sys:dict:edit')` | 删除字典项并刷新 `sys:dict` 缓存 (`@AuditLog`) |
| `GET` | `/api/dicts/{dictType}` | 登录用户 | 前端业务表单公开读取启用的字典项（走 `sys:dict` Caffeine 缓存） |

### 11. 对象存储配置与文件中心 (`StorageFileController` · `/api/admin` · 11 个 · V4 新增)
| Method | Endpoint | 权限 (`@PreAuthorize`) | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/admin/storage` | `@ss.hasPerm('sys:storage:list')` | 查询存储配置列表（`secretKey` 经 `MaskingUtil.maskSecret` 自动脱敏） |
| `POST` | `/api/admin/storage` | `@ss.hasPerm('sys:storage:edit')` | 新增 Local / MinIO / Aliyun OSS 存储配置 (`@AuditLog`) |
| `PUT` | `/api/admin/storage/{id}` | `@ss.hasPerm('sys:storage:edit')` | 更新存储配置（脱敏掩码 `****` 不覆盖原密钥）(`@AuditLog`) |
| `DELETE` | `/api/admin/storage/{id}` | `@ss.hasPerm('sys:storage:edit')` | 删除非默认存储配置 (`@AuditLog`) |
| `POST` | `/api/admin/storage/{id}/set-default` | `@ss.hasPerm('sys:storage:edit')` | 切换默认存储后端 (`@AuditLog`) |
| `POST` | `/api/admin/storage/{id}/test` | `@ss.hasPerm('sys:storage:list')` | 执行本地读写探针或云存储 Endpoint/Bucket/凭证连通性校验 |
| `GET` | `/api/admin/files` | `@ss.hasPerm('sys:storage:list')` | 分页检索上传文件台账（支持关键字/业务模块/扩展名筛选） |
| `POST` | `/api/admin/files/upload` | `@ss.hasPerm('sys:storage:edit')` | 校验白名单后缀与体积上限，计算 SHA-256 并安全落盘 (`@AuditLog`) |
| `GET` | `/api/admin/files/{id}/download` | `@ss.hasPerm('sys:storage:list')` | 安全下载指定文件（带 UTF-8 文件名头） |
| `DELETE` | `/api/admin/files/{id}` | `@ss.hasPerm('sys:storage:edit')` | 删除文件台账及物理文件 (`@AuditLog`) |
| `GET` | `/api/admin/files/stats` | `@ss.hasPerm('sys:storage:list')` | 统计全站文件总数、总占用字节与按后缀分布 |

### 12. 统一监控与 AI 审计 (`MonitorController` · `/api/monitor` · 10 个 · V4 新增)
| Method | Endpoint | 权限 (`@PreAuthorize`) | 说明 |
| :---: | :--- | :---: | :--- |
| `GET` | `/api/monitor/online` | `@ss.hasPerm('monitor:online:list')` | 查询当前未过期、未吊销的在线会话列表 |
| `POST` | `/api/monitor/online/{tokenId}/kick` | `@ss.hasPerm('monitor:online:kick')` | 强制下线单个会话（禁止踢自己）(`@AuditLog`) |
| `POST` | `/api/monitor/online/user/{userId}/kick` | `@ss.hasPerm('monitor:online:kick')` | 强制下线指定用户的全部终端会话 (`@AuditLog`) |
| `GET` | `/api/monitor/login-logs` | `@ss.hasPerm('monitor:login:list')` | 分页检索登录日志（支持状态、账号/IP 关键字筛选） |
| `GET` | `/api/monitor/login-logs/stats` | `@ss.hasPerm('monitor:login:list')` | 统计近 N 日（1~90 天）登录成功/失败趋势与 Top 5 失败 IP |
| `GET` | `/api/monitor/ai-logs` | `@ss.hasPerm('monitor:ai:list')` | 分页检索 AI 提问审计日志（按场景/状态/反馈/部门/关键字，普通员工自动收敛为本人） |
| `GET` | `/api/monitor/ai-logs/stats` | `@ss.hasPerm('monitor:ai:list')` | 统计近 N 日 AI 调用量、成功率、平均耗时、Token 总量、ACL 拦截数、赞踩数与 Top 用户 |
| `GET` | `/api/monitor/ai-logs/{id}` | `@ss.hasPerm('monitor:ai:list')` | 查看单条 AI 提问审计详情 |
| `GET` | `/api/monitor/server` | `@ss.hasPerm('monitor:server:list')` | 获取 JVM、CPU、线程、GC、磁盘、HikariCP、Caffeine、限流、Flowable 与业务表实时指标 |
| `GET` | `/api/monitor/server/history` | `@ss.hasPerm('monitor:server:list')` | 获取近 10 分钟（每 10 秒 1 点，共 60 点）的堆内存、CPU、线程与 Hikari 活跃连接趋势 |

---

## 四、工程规范：为什么坚持「Clean Code + Docs-First」？

1. **代码精简自解释**：源码保持低噪声与清晰命名（如 `OnlineSessionService`、`RateLimitAspect`、`PreventDuplicateAspect`、`HybridRetriever`、`AiComplianceAuditDelegate`），不堆积过时行内注释。
2. **深度原理归档在 `docs/`**：架构权衡、23 张表 ER 关系、BM25+RRF 算法、4 套 BPMN 流程图、安全并发模型与运维手册统一沉淀在 `docs/01` ~ `docs/08`。
3. **身份零信任原则**：业务操作人一律取自 `SecurityContextHelper.getCurrentUser()`，绝不信任前端传入的 `userId`/`deptId`。
4. **敏感配置全外置**：数据库密码、`JWT_SECRET`、`AI_API_KEY` 全部通过 `${ENV_VAR}` 注入，仓库与文档绝不保存任何真实密钥或服务器 IP。
