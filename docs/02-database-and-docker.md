# 02 - 数据库表结构设计、PgVector 向量库与 Docker 编排（V4）

YoosooRAG V4 延续**“一库三用”**极简数据架构：单个 **PostgreSQL 16 (`pgvector/pgvector:pg16`)** 实例同时承载 **23 张核心业务表**、**RAG 向量索引表 (`kb_vector_store`)** 以及 **Flowable 7 流程引擎表 (`ACT_*`)**，在 2C2G 生产环境中将数据库内存严格控制在 350MB 以内。

同时，项目通过 `application-standalone.yml` + `schema-h2.sql` + `data-h2.sql` 保留了**零 Docker 内嵌 H2 预览模式**，23 张业务表与初始种子数据均与 PostgreSQL 完全对齐。

---

## 一、全局 ER 实体关系图（23 张业务表 + 向量表）

```mermaid
erDiagram
    sys_dept ||--o{ sys_user : "包含成员 (dept_id)"
    sys_dept ||--o{ kb_document : "归属部门 (dept_id)"
    sys_dept ||--o{ oa_approval_order : "申请部门 (dept_id)"
    sys_dept ||--o{ ai_doc_draft : "起草部门 (dept_id)"
    sys_role ||--o{ sys_role_menu : "角色授权 (role_id)"
    sys_menu ||--o{ sys_role_menu : "菜单权限 (menu_id)"
    sys_dict_type ||--o{ sys_dict_data : "字典项 (dict_type)"
    sys_user ||--o{ sys_online_session : "在线会话 (user_id)"
    sys_user ||--o{ sys_file_record : "上传文件 (uploader_id)"
    sys_user ||--o{ sys_audit_log : "操作审计 (operator_id)"
    sys_user ||--o{ ai_query_log : "AI审计 (user_id)"
    sys_user ||--o{ sys_notification : "站内通知 (user_id)"
    sys_user ||--o{ kb_document : "上传文档 (uploader_id)"
    sys_user ||--o{ rag_session : "发起会话 (user_id)"
    sys_user ||--o{ rag_prompt_template : "创建模板 (creator_id)"
    sys_user ||--o{ ai_doc_draft : "起草公文 (author_id)"
    sys_user ||--o{ oa_approval_order : "发起审批 (applicant_id)"
    kb_category ||--o{ kb_document : "文档分类 (category_id)"
    kb_document ||--o{ kb_chunk : "切分文本块 (doc_id)"
    kb_document ||--o{ kb_vector_store : "向量映射 (metadata.docId)"
    ai_doc_draft ||--o| kb_document : "发布入库 (published_doc_id)"
    rag_session ||--o{ rag_message : "多轮消息 (session_id)"

    sys_dept {
        BIGSERIAL id PK
        BIGINT parent_id
        VARCHAR dept_name
        VARCHAR dept_code UK
        VARCHAR leader_name
        INT sort_order
    }
    sys_role {
        BIGSERIAL id PK
        VARCHAR role_name
        VARCHAR role_code UK
        VARCHAR data_scope
        INT sort_order
        BOOLEAN enabled
        BOOLEAN is_system
    }
    sys_menu {
        BIGSERIAL id PK
        BIGINT parent_id
        VARCHAR menu_name
        VARCHAR menu_type
        VARCHAR path
        VARCHAR component
        VARCHAR perms
        VARCHAR icon
        BOOLEAN visible
        BOOLEAN enabled
    }
    sys_role_menu {
        BIGINT role_id PK
        BIGINT menu_id PK
    }
    sys_user {
        BIGSERIAL id PK
        VARCHAR username UK
        VARCHAR password_hash
        VARCHAR nickname
        BIGINT dept_id FK
        VARCHAR role_code
        BOOLEAN enabled
        INT login_fail_count
        TIMESTAMP locked_until
        TIMESTAMP last_login_at
        VARCHAR last_login_ip
    }
    sys_dict_type {
        BIGSERIAL id PK
        VARCHAR dict_name
        VARCHAR dict_type UK
        BOOLEAN enabled
    }
    sys_dict_data {
        BIGSERIAL id PK
        VARCHAR dict_type
        VARCHAR dict_label
        VARCHAR dict_value
        VARCHAR tag_theme
        INT sort_order
        BOOLEAN enabled
    }
    sys_config {
        BIGSERIAL id PK
        VARCHAR config_key UK
        TEXT config_value
        VARCHAR config_group
        VARCHAR description
        VARCHAR updated_by
    }
    sys_storage_config {
        BIGSERIAL id PK
        VARCHAR name
        VARCHAR provider
        VARCHAR endpoint
        VARCHAR bucket
        VARCHAR base_path
        BOOLEAN is_default
        BOOLEAN enabled
    }
    sys_file_record {
        BIGSERIAL id PK
        VARCHAR original_name
        VARCHAR stored_name
        VARCHAR file_ext
        BIGINT file_size
        VARCHAR sha256
        VARCHAR storage_provider
        VARCHAR storage_path
        VARCHAR biz_module
        BIGINT uploader_id
    }
    sys_online_session {
        BIGSERIAL id PK
        VARCHAR token_id UK
        BIGINT user_id
        VARCHAR username
        VARCHAR role_code
        VARCHAR client_ip
        VARCHAR browser
        VARCHAR os
        TIMESTAMP last_active_at
        TIMESTAMP expire_at
        BOOLEAN revoked
    }
    sys_login_log {
        BIGSERIAL id PK
        VARCHAR trace_id
        VARCHAR username
        VARCHAR client_ip
        VARCHAR browser
        VARCHAR os
        VARCHAR status
        VARCHAR message
        BIGINT cost_ms
    }
    sys_audit_log {
        BIGSERIAL id PK
        VARCHAR trace_id
        BIGINT operator_id
        VARCHAR operator
        VARCHAR module
        VARCHAR action
        VARCHAR http_method
        VARCHAR request_uri
        VARCHAR client_ip
        TEXT request_params
        BIGINT cost_ms
        VARCHAR status
        TEXT error_msg
    }
    ai_query_log {
        BIGSERIAL id PK
        VARCHAR trace_id
        BIGINT user_id
        VARCHAR username
        BIGINT dept_id
        VARCHAR scene
        TEXT question
        INT matched_doc_count
        INT acl_filtered_count
        INT prompt_tokens
        INT completion_tokens
        INT total_tokens
        BIGINT cost_ms
        VARCHAR feedback
        VARCHAR status
    }
    sys_notification {
        BIGSERIAL id PK
        BIGINT user_id FK
        VARCHAR type
        VARCHAR title
        TEXT content
        VARCHAR biz_type
        BIGINT biz_id
        BOOLEAN is_read
    }
    kb_category {
        BIGSERIAL id PK
        VARCHAR name UK
        VARCHAR code UK
    }
    kb_document {
        BIGSERIAL id PK
        BIGINT category_id FK
        VARCHAR title
        VARCHAR file_type
        BIGINT dept_id FK
        VARCHAR visibility
        INT chunk_count
        VARCHAR status
        BIGINT uploader_id FK
    }
    kb_chunk {
        BIGSERIAL id PK
        BIGINT doc_id FK
        BIGINT category_id
        BIGINT dept_id
        VARCHAR visibility
        INT chunk_index
        TEXT content
    }
    rag_session {
        BIGSERIAL id PK
        BIGINT user_id FK
        VARCHAR title
        BIGINT category_id
    }
    rag_message {
        BIGSERIAL id PK
        BIGINT session_id FK
        VARCHAR role
        TEXT content
        TEXT citations_json
        VARCHAR feedback
    }
    rag_prompt_template {
        BIGSERIAL id PK
        VARCHAR name
        VARCHAR category
        TEXT prompt_template
        INT usage_count
        BIGINT creator_id
    }
    ai_doc_draft {
        BIGSERIAL id PK
        VARCHAR title
        VARCHAR doc_type
        TEXT content
        TEXT compliance_report
        VARCHAR status
        BIGINT published_doc_id
        BIGINT author_id FK
        BIGINT dept_id FK
    }
    oa_approval_order {
        BIGSERIAL id PK
        VARCHAR order_no UK
        VARCHAR biz_type
        VARCHAR title
        BIGINT applicant_id FK
        BIGINT dept_id FK
        NUMERIC amount
        VARCHAR status
        VARCHAR process_instance_id
        VARCHAR ai_risk_level
    }
    kb_vector_store {
        UUID id PK
        TEXT content
        JSONB metadata
        VECTOR embedding
    }
```

---

## 二、23 张核心业务表逐域详解

所有建表语句与初始化种子数据均位于 [sql/init.sql](../sql/init.sql)（PostgreSQL）与 [schema-h2.sql](../backend/src/main/resources/db/schema-h2.sql)（H2 零依赖预览）。

### 1. 组织、RBAC 权限与系统基础配置域（11 张表）

#### ① `sys_dept` — 多级组织部门表
既表示企业多级组织树（默认预置 7 个二级/三级部门节点），也是 **RAG 部门级知识隔离 (`DEPT`)** 的核心关联键。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 部门主键 ID |
| `parent_id` | `BIGINT` | NOT NULL, `0` | 上级部门 ID（`0` 表示集团根节点） |
| `dept_name` / `dept_code` | `VARCHAR(64)` / `VARCHAR(32)` | NOT NULL / UNIQUE | 部门名称与唯一编码（`HQ_GROUP`/`HQ_ADMIN`/`RD_CENTER`/`RD_AI`/`RD_MES`/`FINANCE`/`PROCUREMENT`） |
| `leader_name` / `sort_order` | `VARCHAR(64)` / `INT` | 可空 / `0` | 部门负责人与排序号 |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

#### ② `sys_role` — 系统角色表（V4 新增）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 角色主键 ID |
| `role_name` / `role_code` | `VARCHAR(64)` / `VARCHAR(32)` | NOT NULL / UNIQUE | 角色名称与唯一编码（内置 `ADMIN`/`MANAGER`/`FINANCE`/`EMPLOYEE`） |
| `data_scope` | `VARCHAR(32)` | NOT NULL, `'DEPT'` | 数据权限范围：`ALL` / `DEPT_AND_CHILD` / `DEPT` / `SELF` |
| `sort_order` / `enabled` / `is_system` | `INT` / `BOOLEAN` | `0` / `TRUE` / `FALSE` | 排序、启停与系统内置保护标记（`is_system=TRUE` 不可删除） |
| `remark` / `created_at` / `updated_at` | — | — | 备注与时间戳 |

#### ③ `sys_menu` — 动态菜单与按钮权限树表（V4 新增）
驱动前端侧栏动态路由渲染与后端 `@PreAuthorize("@ss.hasPerm('...')")` 方法级鉴权，预置 3 大目录（业务协同/系统管理/系统监控）、16 个路由菜单与细粒度按钮权限节点。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `parent_id` | `BIGSERIAL` / `BIGINT` | PK / `0` | 菜单 ID 与父节点 ID |
| `menu_name` / `menu_type` | `VARCHAR(64)` / `VARCHAR(8)` | NOT NULL / `'C'` | 菜单名称与类型：`M`(目录) / `C`(页面菜单) / `F`(按钮权限) |
| `path` / `component` / `icon` | `VARCHAR` | 可空 | 前端路由路径、视图组件名与 TDesign 图标名 |
| `perms` | `VARCHAR(128)` | 可空 | 权限标识符（如 `sys:user:edit`、`monitor:online:kick`） |
| `sort_order` / `visible` / `enabled` | `INT` / `BOOLEAN` | `0` / `TRUE` / `TRUE` | 排序、侧栏可见性与启用状态 |

#### ④ `sys_role_menu` — 角色与菜单多对多关联表（V4 新增）
| 字段名 | 类型 | 约束 | 说明 |
| :--- | :--- | :--- | :--- |
| `role_id` | `BIGINT` | PK, FK -> `sys_role(id)` ON DELETE CASCADE | 角色 ID |
| `menu_id` | `BIGINT` | PK, FK -> `sys_menu(id)` ON DELETE CASCADE | 菜单/按钮权限 ID |

#### ⑤ `sys_user` — 系统用户表（V4 升级锁定与登录追踪字段）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `username` / `password_hash` | `BIGSERIAL` / `VARCHAR` | PK / UNIQUE / NOT NULL | 主键、登录账号与 BCrypt 加盐密文 |
| `nickname` / `email` / `phone` | `VARCHAR` | NOT NULL / 可空 | 姓名与联系方式 |
| `dept_id` / `role_code` / `enabled` | `BIGINT` / `VARCHAR(32)` / `BOOLEAN` | FK / `'EMPLOYEE'` / `TRUE` | 所属部门、角色编码与启停状态 |
| `login_fail_count` / `locked_until` | `INT` / `TIMESTAMP` | `0` / 可空 | **V4 新增**：连续登录失败次数与账号锁定截止时间 |
| `last_login_at` / `last_login_ip` | `TIMESTAMP` / `VARCHAR(64)` | 可空 | **V4 新增**：最近一次成功登录时间与客户端 IP |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

#### ⑥ `sys_dict_type` & ⑦ `sys_dict_data` — 数据字典主/明细表（V4 新增）
预置 5 组业务字典（`oa_biz_type`、`ai_risk_level`、`kb_visibility`、`sys_data_scope`、`doc_draft_type`）共 18 条字典项，前端可通过 `GET /api/dicts/{dictType}` 命中 Caffeine 缓存拉取。

| 表名 | 核心字段 | 说明 |
| :--- | :--- | :--- |
| `sys_dict_type` | `id`, `dict_name`, `dict_type(UK)`, `enabled`, `remark` | 字典分类定义 |
| `sys_dict_data` | `id`, `dict_type(IDX)`, `dict_label`, `dict_value`, `tag_theme`, `sort_order`, `enabled`, `is_default` | 字典项标签、值与 TDesign `<t-tag>` 主题色 |

#### ⑧ `sys_config` — 运行时动态参数配置表（V4 扩展安全与文件组）
内置 **14 项** 默认动态配置，修改后自动淘汰 `sys:config` Caffeine 缓存，免重启生效：
* `RAG` 组：`rag.top_k` (`4`)、`rag.chunk_size` (`500`)、`rag.chunk_overlap` (`80`)
* `AI` 组：`ai.temperature` (`0.2`)、`ai.system_prompt`
* `POLICY` 组：`policy.tier1_hotel_limit` (`600`)、`policy.tier2_hotel_limit` (`500`)、`policy.tier3_hotel_limit` (`350`)、`policy.large_amount_threshold` (`5000`)
* `SECURITY` 组（**V4 新增**）：`security.login_max_failures` (`5`)、`security.lock_minutes` (`15`)、`security.ai_rate_limit_per_min` (`20`)
* `FILE` 组（**V4 新增**）：`file.allowed_exts` (`pdf,doc,docx,md,txt,xls,xlsx,png,jpg,jpeg`)、`file.max_size_mb` (`20`)

#### ⑨ `sys_storage_config` — 对象存储配置表（V4 新增）
支持 `LOCAL`（默认本地持久化目录）、`MINIO` 与 `ALIYUN_OSS` 配置管理，对外返回时 `secret_key` 自动脱敏。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `name` / `provider` | `BIGSERIAL` / `VARCHAR` | PK / NOT NULL | 主键、配置名与厂商类型 (`LOCAL`/`MINIO`/`ALIYUN_OSS`) |
| `endpoint` / `bucket` / `region` | `VARCHAR` | 可空 | 访问端点、存储桶与区域 |
| `access_key` / `secret_key` | `VARCHAR` | 可空 | 凭证（响应经 `MaskingUtil.maskSecret` 掩码） |
| `base_path` / `public_domain` | `VARCHAR(255)` | `'./uploads'` / 可空 | 存储根目录或前缀与访问域名 |
| `is_default` / `enabled` / `remark` | `BOOLEAN` / `VARCHAR` | `FALSE` / `TRUE` | 是否默认存储（不可删除）与启停状态 |

#### ⑩ `sys_file_record` — 文件存储台账表（V4 新增）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `original_name` / `stored_name` | `BIGSERIAL` / `VARCHAR` | PK / NOT NULL | 主键、清洗后的原文件名与 UUID 物理文件名 |
| `file_ext` / `file_size` / `sha256` | `VARCHAR` / `BIGINT` | NOT NULL / IDX | 后缀、字节数与内容 SHA-256 摘要（建有 `idx_file_sha256`） |
| `storage_provider` / `storage_path` / `biz_module` | `VARCHAR` | `'LOCAL'` / `'SYSTEM'` | 存储后端、物理路径与所属业务模块 |
| `uploader_id` / `uploader_name` / `created_at` | — | — | 上传人快照与上传时间 |

#### ⑪ `sys_notification` — 站内消息通知表
支撑顶栏通知铃铛未读红点与抽屉收件箱，在 OA 审批待办分配、高风险预警、审批通过/驳回及系统公告时自动推送。

---

### 2. 安全监控与全链路审计域（4 张表 · V4 核心升级）

#### ⑫ `sys_online_session` — 在线会话与 JWT 吊销台账表（V4 新增）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `token_id` | `BIGSERIAL` / `VARCHAR(64)` | PK / UNIQUE (IDX) | 会话主键与 JWT `jti` 唯一标识 |
| `user_id` / `username` / `nickname` / `dept_name` / `role_code` | — | NOT NULL | 用户与部门角色快照 |
| `client_ip` / `browser` / `os` | `VARCHAR(64)` | 可空 | 客户端 IP、解析后的浏览器与操作系统 |
| `login_time` / `last_active_at` / `expire_at` | `TIMESTAMP` | NOT NULL | 登录时间、最近活跃时间（60 秒节流刷新）与过期时间 |
| `revoked` | `BOOLEAN` | NOT NULL, `FALSE` | 是否已吊销（登出/改密/管理员踢人置为 `TRUE`） |

#### ⑬ `sys_login_log` — 登录审计日志表（V4 新增）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `trace_id` | `BIGSERIAL` / `VARCHAR(64)` | PK / 可空 | 主键与当次请求 `X-Trace-Id` |
| `username` / `client_ip` / `browser` / `os` | `VARCHAR(64)` | NOT NULL / 可空 | 尝试登录账号与终端指纹 |
| `status` / `message` / `cost_ms` | `VARCHAR` / `BIGINT` | `'SUCCESS'` / `0` | 结果 (`SUCCESS`/`FAIL`)、原因（如密码错误次数/锁定提示）与耗时 |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 登录时间（建有 `idx_login_log_created`） |

#### ⑭ `sys_audit_log` — 全链路操作审计日志表（V4 升级）
在原有业务审计字段之上，V4 新增 `trace_id`、`http_method`、`request_uri`、`client_ip`、`request_params`（经 `MaskingUtil.maskJson` 脱敏）、`cost_ms` 与 `error_msg`，由 `@AuditLog` 切面自动异步写入 `auditLogExecutor`。

#### ⑮ `ai_query_log` — AI 提问与 Token 消耗审计表（V4 新增）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `trace_id` | `BIGSERIAL` / `VARCHAR(64)` | PK / 可空 | 主键与 `X-Trace-Id` |
| `user_id` / `username` / `dept_id` / `role_code` | — | 可空 | 提问人身份快照 |
| `scene` | `VARCHAR(32)` | `'RAG_CHAT'` | 场景标识（`RAG_CHAT` / `DOC_GEN` / `DOC_REVIEW` / `OA_AUDIT` 等） |
| `question` / `answer_preview` | `TEXT` | NOT NULL / 可空 | 提问全文（截断 2000 字）与回答摘要（截断 500 字） |
| `matched_doc_count` / `acl_filtered_count` | `INT` | `0` | 召回命中切片数与 ACL 拦截数 |
| `prompt_tokens` / `completion_tokens` / `total_tokens` | `INT` | `0` | 估算的输入/输出/总 Token 数（用于成本统计） |
| `cost_ms` / `feedback` / `status` / `error_msg` | — | — | 耗时、用户赞踩 (`UP`/`DOWN`)、状态与异常信息 |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 记录时间（建有 `idx_ai_query_created`） |

---

### 3. 企业知识库、RAG 问答、AI 公文与 OA 审批域（8 张表）

| 序号 | 表名 | 所属业务域 | 核心用途 |
| :---: | :--- | :--- | :--- |
| ⑯ | `kb_category` | 知识库 | 知识库分类目录（内置 4 个企业分类） |
| ⑰ | `kb_document` | 知识库 | 文档主表，承接文件上传、在线 Markdown 创建及公文发布入库 |
| ⑱ | `kb_chunk` | 知识库 | 切片明细表（冗余 `category_id`/`dept_id`/`visibility` 加速 ACL 过滤与 BM25 检索） |
| ⑲ | `rag_session` | RAG 问答 | 多轮对话会话主表（按 `user_id` 强隔离） |
| ⑳ | `rag_message` | RAG 问答 | 对话消息、引用溯源 `citations_json` 与用户赞踩 `feedback` |
| ㉑ | `rag_prompt_template` | RAG 问答 | 快捷 Prompt 模板库（内置 6 套高频企业模板 + 热度统计） |
| ㉒ | `ai_doc_draft` | AI 公文 | 公文草稿、AI 合规审查报告与 `published_doc_id` 关联 |
| ㉓ | `oa_approval_order` | OA 审批 | 宽表统一承载 4 类审批单（`EXPENSE`/`LEAVE`/`PURCHASE`/`CONTRACT`）与 AI 预审快照 |

---

## 三、关键索引清单

| 索引名 | 所属表 | 索引列 | 优化场景 |
| :--- | :--- | :--- | :--- |
| `idx_kb_doc_dept` | `kb_document` | `(dept_id)` | 按部门过滤文档列表 |
| `idx_kb_chunk_doc` | `kb_chunk` | `(doc_id)` | Chunk Studio 查询与 Re-index 级联清理 |
| `idx_rag_session_user` / `idx_rag_msg_session` | `rag_session` / `rag_message` | `(user_id)` / `(session_id)` | 多轮会话列表与历史消息加载 |
| `idx_oa_order_applicant` / `idx_oa_order_proc` | `oa_approval_order` | `(applicant_id)` / `(process_instance_id)` | 我的审批与 Flowable 流程实例反查 |
| `idx_audit_created` | `sys_audit_log` | `(created_at DESC)` | 审计日志按时间倒序分页 |
| `idx_login_log_created` | `sys_login_log` | `(created_at DESC)` | 登录日志分页与近 N 日趋势聚合 |
| `idx_online_token` | `sys_online_session` | `(token_id)` | JWT 过滤器每次请求的吊销/活跃态校验 |
| `idx_ai_query_created` | `ai_query_log` | `(created_at DESC)` | AI 审计日志分页与 Token 趋势统计 |
| `idx_dict_data_type` | `sys_dict_data` | `(dict_type)` | 按字典类型加载字典项 |
| `idx_file_sha256` | `sys_file_record` | `(sha256)` | 文件指纹检索与防重校验 |

---

## 四、PgVector 向量表与 Flowable 流程引擎表

### 1. RAG 向量存储表：`kb_vector_store`
当开启 `AI_EMBEDDING_PROVIDER=openai` 时，Spring AI 自动建表并创建 HNSW 余弦相似度索引：
* `id` (`UUID` PK)、`content` (`TEXT`)、`metadata` (`JSONB` 含 ACL 标签)、`embedding` (`vector(1024)`)。
* 当使用 DeepSeek Chat API（默认 `AI_EMBEDDING_PROVIDER=none`）时，系统自动基于 `kb_chunk` 运行高精度 **Okapi BM25 + 中文 Bigram** 检索，零报错、零额外 Embedding 费用。

### 2. Flowable 7 自动托管表：`ACT_*`
配置 `flowable.database-schema-update: true` 后自动创建：
* `ACT_RE_*`：托管 4 套 BPMN 2.0 流程定义（`expenseApprovalProcess`、`leaveApprovalProcess`、`purchaseApprovalProcess`、`contractApprovalProcess`），由 `GET /api/oa/processes` 实时查询。
* `ACT_RU_*`：运行中的流程实例、待办任务、候选组与变量（`amount`/`days`/`aiRiskLevel`）。
* `ACT_HI_*`：完整审批历史活动与评论，支撑前端审批时间线。

---

## 五、开发环境 vs 2C2G 生产环境 Docker 编排对比

| 对比维度 | 本地开发 (`docker-compose.yml`) | 生产部署 (`docker-compose.prod.yml`) |
| :--- | :--- | :--- |
| **包含服务** | `postgres` + `redis` | `postgres` + `backend` + `frontend (Nginx)` 全容器化 |
| **PostgreSQL 调优** | 默认参数，暴露 `5432` 给宿主机 | `shared_buffers=128MB`、`max_connections=50`、`work_mem=4MB`、`mem_limit: 350m`，内网隔离 |
| **JVM 与连接池控制** | 宿主机默认堆内存、`DB_POOL_MAX=15` | `-Xms256m -Xmx640m -XX:+UseG1GC -XX:MaxMetaspaceSize=192m`，容器上限 `900m`，建议配 `DB_POOL_MAX=12` |
| **文件持久化** | 本地 `./uploads` | 建议挂载命名卷或宿主机目录至 `STORAGE_LOCAL_DIR`（防止容器重建丢文件） |
| **前端与 SSE 代理** | Vite Dev Server Proxy | Nginx 1.27 Alpine (`mem_limit: 128m`)，关闭缓冲直透 SSE 流 |
| **日志轮转** | 默认驱动 | 全部容器启用 `json-file` (`max-size: 10m`, `max-file: 3`) |
