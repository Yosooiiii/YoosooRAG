# 02 - 数据库表结构设计、PgVector 向量库与 Docker 编排（V3）

YoosooRAG V3 采用**“一库三用”**极简数据架构：单个 **PostgreSQL 16 (`pgvector/pgvector:pg16`)** 实例同时承载 **13 张核心业务表**、**RAG 向量索引表 (`kb_vector_store`)** 以及 **Flowable 7 流程引擎表 (`ACT_*`)**，在 2C2G 生产环境中将数据库内存严格控制在 350MB 以内。

同时，项目通过 `application-standalone.yml` + `schema-h2.sql` + `data-h2.sql` 保留了**零 Docker 内嵌 H2 预览模式**，13 张业务表与初始种子数据均与 PostgreSQL 完全对齐。

---

## 一、全局 ER 实体关系图（13 张业务表 + 向量表）

```mermaid
erDiagram
    sys_dept ||--o{ sys_user : "包含成员 (dept_id)"
    sys_dept ||--o{ kb_document : "归属部门 (dept_id)"
    sys_dept ||--o{ oa_approval_order : "申请部门 (dept_id)"
    sys_dept ||--o{ ai_doc_draft : "起草部门 (dept_id)"
    sys_user ||--o{ kb_document : "上传文档 (uploader_id)"
    sys_user ||--o{ rag_session : "发起会话 (user_id)"
    sys_user ||--o{ oa_approval_order : "发起审批 (applicant_id)"
    sys_user ||--o{ sys_audit_log : "操作审计 (operator_id)"
    sys_user ||--o{ sys_notification : "站内通知 (user_id)"
    sys_user ||--o{ rag_prompt_template : "创建模板 (creator_id)"
    sys_user ||--o{ ai_doc_draft : "起草公文 (author_id)"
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
    sys_user {
        BIGSERIAL id PK
        VARCHAR username UK
        VARCHAR password_hash
        VARCHAR nickname
        VARCHAR email
        VARCHAR phone
        BIGINT dept_id FK
        VARCHAR role_code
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
    sys_audit_log {
        BIGSERIAL id PK
        BIGINT operator_id
        VARCHAR operator
        VARCHAR role_code
        VARCHAR module
        VARCHAR action
        VARCHAR target_id
        TEXT detail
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
        VARCHAR description
        INT sort_order
    }
    kb_document {
        BIGSERIAL id PK
        BIGINT category_id FK
        VARCHAR title
        VARCHAR file_name
        VARCHAR file_type
        BIGINT file_size
        BIGINT dept_id FK
        VARCHAR visibility
        VARCHAR security_lvl
        INT chunk_size
        INT chunk_overlap
        INT chunk_count
        VARCHAR status
        TEXT content_preview
        TEXT full_content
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
        INT char_count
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
        VARCHAR description
        TEXT prompt_template
        BOOLEAN is_system
        INT usage_count
        BIGINT creator_id
    }
    ai_doc_draft {
        BIGSERIAL id PK
        VARCHAR title
        VARCHAR doc_type
        TEXT prompt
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
        VARCHAR applicant_name
        BIGINT dept_id FK
        NUMERIC amount
        VARCHAR city
        INT days
        VARCHAR leave_type
        VARCHAR item_spec
        TEXT reason
        VARCHAR status
        VARCHAR current_node
        VARCHAR process_instance_id
        VARCHAR ai_risk_level
        TEXT ai_audit_summary
        TEXT ai_matched_rule
        TEXT ai_suggestion
    }
    kb_vector_store {
        UUID id PK
        TEXT content
        JSONB metadata
        VECTOR embedding
    }
```

---

## 二、13 张核心业务表逐字段详解

所有建表语句与初始化种子数据均位于 [sql/init.sql](../sql/init.sql)（PostgreSQL）与 [schema-h2.sql](../backend/src/main/resources/db/schema-h2.sql)（H2 零依赖预览）。

### 1. 组织、安全治理与站内通知域（5 张表）

#### ① `sys_dept` — 组织部门表
既表示企业组织树，也是 **RAG 部门级知识隔离 (`DEPT`)** 的核心关联键。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 部门主键 ID |
| `parent_id` | `BIGINT` | NOT NULL, `0` | 上级部门 ID（`0` 表示根节点） |
| `dept_name` | `VARCHAR(64)` | NOT NULL | 部门名称（总部综合管理部、智能制造研发中心、计划财务部、供应链与采购部） |
| `dept_code` | `VARCHAR(32)` | NOT NULL, UNIQUE | 部门编码（`HQ_ADMIN`/`RD_CENTER`/`FINANCE`/`PROCUREMENT`） |
| `leader_name` | `VARCHAR(64)` | 可空 | 部门负责人姓名 |
| `sort_order` | `INT` | NOT NULL, `0` | 展示排序号 |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

#### ② `sys_user` — 系统用户表
存储登录凭证、所属部门与 RBAC 角色编码，密码统一通过 Spring Security `BCryptPasswordEncoder` 哈希存储。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 用户主键 ID |
| `username` | `VARCHAR(64)` | NOT NULL, UNIQUE | 登录账号 |
| `password_hash` | `VARCHAR(128)` | NOT NULL | BCrypt 加盐密文 |
| `nickname` | `VARCHAR(64)` | NOT NULL | 显示姓名 |
| `email` / `phone` | `VARCHAR` | 可空 | 联系邮箱与手机号 |
| `dept_id` | `BIGINT` | FK -> `sys_dept(id)` | 所属部门 ID（写入 JWT，用于 RAG ACL 过滤） |
| `role_code` | `VARCHAR(32)` | NOT NULL, `'EMPLOYEE'` | 角色编码：`ADMIN` / `MANAGER` / `FINANCE` / `EMPLOYEE` |
| `enabled` | `BOOLEAN` | NOT NULL, `TRUE` | 启用状态（`FALSE` 时禁止登录） |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

#### ③ `sys_config` — 运行时动态参数配置表
允许管理员在「AI 与制度配置」页面**免重启热更新** RAG 切片/召回参数、AI 提示词与 OA 差旅风控阈值。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 配置主键 ID |
| `config_key` | `VARCHAR(64)` | NOT NULL, UNIQUE | 参数键（如 `rag.top_k`、`policy.tier1_hotel_limit`） |
| `config_value` | `TEXT` | NOT NULL | 参数值 |
| `config_group` | `VARCHAR(32)` | NOT NULL, `'AI'` | 分组：`RAG` / `AI` / `POLICY` / `CUSTOM` |
| `description` | `VARCHAR(255)` | 可空 | 参数中文用途说明 |
| `updated_by` / `updated_at` | `VARCHAR` / `TIMESTAMP` | — | 最后修改人与修改时间 |

**内置 9 项默认动态配置**：
* `RAG` 组：`rag.top_k` (`4`)、`rag.chunk_size` (`500`)、`rag.chunk_overlap` (`80`)
* `AI` 组：`ai.temperature` (`0.2`)、`ai.system_prompt`
* `POLICY` 组：`policy.tier1_hotel_limit` (`600`)、`policy.tier2_hotel_limit` (`500`)、`policy.tier3_hotel_limit` (`350`)、`policy.large_amount_threshold` (`5000`)

#### ④ `sys_audit_log` — 企业操作审计日志表
记录文档上传/删改、公文发布、审批发起/办理/批量审批/撤回/转办、组织与参数变更等全部高敏操作。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 审计记录主键 |
| `operator_id` / `operator` / `role_code` | `BIGINT` / `VARCHAR` | — | 操作人 ID、账号与当时角色 |
| `module` / `action` / `target_id` | `VARCHAR` | NOT NULL | 模块标识、动作名与目标对象 ID |
| `detail` / `status` | `TEXT` / `VARCHAR(16)` | `'SUCCESS'` | 详细摘要与状态 |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 操作时间（建有降序索引 `idx_audit_created`） |

#### ⑤ `sys_notification` — 站内消息通知表（V3 新增）
支撑顶栏通知铃铛未读红点与抽屉收件箱，在 OA 审批待办分配、高风险预警、审批通过/驳回及系统公告时自动推送。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 通知主键 ID |
| `user_id` | `BIGINT` | FK -> `sys_user(id)` ON DELETE CASCADE | 接收人用户 ID |
| `type` | `VARCHAR(32)` | NOT NULL, `'SYSTEM'` | 通知类型：`SYSTEM` / `APPROVAL` / `RISK_ALERT` / `DOC` |
| `title` | `VARCHAR(200)` | NOT NULL | 通知标题 |
| `content` | `TEXT` | NOT NULL | 通知详情内容 |
| `biz_type` / `biz_id` | `VARCHAR(32)` / `BIGINT` | 可空 | 关联业务类型与单据 ID（用于前端点击跳转） |
| `is_read` | `BOOLEAN` | NOT NULL, `FALSE` | 是否已读（支持单条已读与一键全读） |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 发送时间 |

---

### 2. 企业知识库、RAG 问答与提示词域（6 张表）

#### ⑥ `kb_category` — 知识库分类目录表
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `name` / `code` | `BIGSERIAL` / `VARCHAR` | PK / UNIQUE | 分类 ID、名称与唯一编码（内置 4 个企业默认分类） |
| `description` / `sort_order` / `created_at` | — | — | 描述、排序号与创建时间 |

#### ⑦ `kb_document` — 知识库文档主表
同时接收文件上传、在线 Markdown 创建及 AI 公文工作台「一键发布入库」的制度文件。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `category_id` | `BIGSERIAL` / `BIGINT` | PK / FK | 文档 ID 与所属分类 |
| `title` / `file_name` / `file_type` / `file_size` | `VARCHAR` / `BIGINT` | NOT NULL | 标题、文件名、类型与字节数 |
| `dept_id` / `visibility` / `security_lvl` | `BIGINT` / `VARCHAR` | `'PUBLIC'` / `'INTERNAL'` | 归属部门、可见范围 (`PUBLIC`/`DEPT`/`ADMIN_ONLY`) 与密级 |
| `chunk_size` / `chunk_overlap` / `chunk_count` | `INT` | `500` / `80` / `0` | 生效的切片策略与切片总数 |
| `status` / `content_preview` / `full_content` | `VARCHAR` / `TEXT` | `'READY'` | 状态、摘要与完整纯文本（用于 Chunk Studio 随时 Re-index） |
| `uploader_id` / `created_at` / `updated_at` | — | FK -> `sys_user(id)` | 上传人与时间戳 |

#### ⑧ `kb_chunk` — 文档切片明细表（Chunk Studio & BM25 底座）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `doc_id` | `BIGSERIAL` / `BIGINT` | PK / FK CASCADE | 切片 ID 与所属文档 ID |
| `category_id` / `dept_id` / `visibility` | `BIGINT` / `VARCHAR` | NOT NULL | 冗余 ACL 与分类字段，加速检索层过滤 |
| `chunk_index` / `content` / `char_count` | `INT` / `TEXT` / `INT` | NOT NULL | 顺序号、切片正文与字符数 |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

#### ⑨ `rag_session` — 多轮问答会话表
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `user_id` | `BIGSERIAL` / `BIGINT` | PK / FK | 会话 ID 与所属用户（会话级强隔离） |
| `title` / `category_id` | `VARCHAR(200)` / `BIGINT` | NOT NULL / 可空 | 会话标题与可选的知识库分类限定 |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与活跃时间 |

#### ⑩ `rag_message` — 问答消息、溯源与反馈表（V3 扩展 `feedback`）
| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `session_id` | `BIGSERIAL` / `BIGINT` | PK / FK CASCADE | 消息 ID 与所属会话 ID |
| `role` / `content` | `VARCHAR(16)` / `TEXT` | NOT NULL | `user` / `assistant` 与 Markdown 正文 |
| `citations_json` | `TEXT` | 可空 | JSON 数组，存当次召回的 `RagCitation` 溯源卡片 |
| `feedback` | `VARCHAR(16)` | 可空 | **V3 新增**：用户对助手回答的质量反馈（`UP` 点赞 / `DOWN` 点踩 / `NULL` 未评价） |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 发送时间 |

#### ⑪ `rag_prompt_template` — 快捷 Prompt 提示词模板表（V3 新增）
内置 6 套企业高频场景模板（差旅速查、请假核对、采购比价、合同风险、报销草稿抽取、ACL 隔离验证），并支持用户自定义增删改查。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 模板主键 ID |
| `name` | `VARCHAR(100)` | NOT NULL | 模板名称 |
| `category` | `VARCHAR(32)` | NOT NULL, `'POLICY'` | 分类：`FINANCE` / `HR` / `PROCUREMENT` / `LEGAL` / `OA_ACTION` / `SECURITY` |
| `description` | `VARCHAR(255)` | 可空 | 适用场景简述 |
| `prompt_template` | `TEXT` | NOT NULL | 提示词正文模板 |
| `is_system` | `BOOLEAN` | NOT NULL, `FALSE` | 是否系统预置模板 |
| `usage_count` | `INT` | NOT NULL, `0` | 累计点击使用次数（供热度排序） |
| `creator_id` / `created_at` | `BIGINT` / `TIMESTAMP` | — | 创建人与创建时间 |

---

### 3. AI 公文写作与合规审查域（1 张表 · V3 新增）

#### ⑫ `ai_doc_draft` — AI 公文草稿与合规审查表（V3 新增）
承载 `/doc-studio` 工作台的公文起草、修订、AI 合规审查报告留档以及一键发布入知识库的状态关联。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 草稿主键 ID |
| `title` | `VARCHAR(200)` | NOT NULL | 公文标题 |
| `doc_type` | `VARCHAR(32)` | NOT NULL, `'NOTICE'` | 公文类型：`NOTICE`(通知) / `POLICY`(制度) / `REPORT`(汇报) / `CONTRACT`(合同) |
| `prompt` | `TEXT` | 可空 | 起草时输入的需求指令 |
| `content` | `TEXT` | NOT NULL | 公文 Markdown 正文 |
| `compliance_report` | `TEXT` | 可空 | AI 对照现行企业制度生成的合规审查报告 |
| `status` | `VARCHAR(32)` | NOT NULL, `'DRAFT'` | 状态：`DRAFT`（草稿）/ `PUBLISHED`（已发布入知识库） |
| `published_doc_id` | `BIGINT` | 可空 | 发布入库后对应的 `kb_document.id` |
| `author_id` / `dept_id` | `BIGINT` | FK | 起草人 ID 与归属部门 ID |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

---

### 4. AI-OA 审批业务域（1 张宽表支持 4 类流程）

#### ⑬ `oa_approval_order` — OA 综合审批单据表
统一承载 **差旅报销 (`EXPENSE`)**、**员工请假 (`LEAVE`)**、**设备采购 (`PURCHASE`)** 与 **合同评审用印 (`CONTRACT`)** 四类业务单据，并持久化 Flowable 流程实例关联与 AI 风控预审快照。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` / `order_no` | `BIGSERIAL` / `VARCHAR(64)` | PK / UNIQUE | 主键与业务单号 |
| `biz_type` | `VARCHAR(32)` | `'EXPENSE'` | 流程类型：`EXPENSE` / `LEAVE` / `PURCHASE` / `CONTRACT` |
| `title` / `applicant_id` / `applicant_name` / `dept_id` | — | FK | 标题、发起人快照与部门 |
| `amount` / `city` / `days` / `leave_type` / `item_spec` | — | — | 业务扩展属性（金额、城市、天数、假别、采购规格或合同相对方/条款摘要） |
| `reason` | `TEXT` | NOT NULL | 申请事由或合同核心条款说明 |
| `status` / `current_node` / `process_instance_id` | `VARCHAR` | `'PENDING'` | 单据状态 (`PENDING`/`APPROVED`/`REJECTED`/`WITHDRAWN`)、当前节点与 Flowable 实例 ID |
| `ai_risk_level` / `ai_audit_summary` / `ai_matched_rule` / `ai_suggestion` | `VARCHAR` / `TEXT` | `'UNKNOWN'` | AI 合规预审风险等级、结论摘要、命中条款与复核建议 |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

---

## 三、PgVector 向量表与 Flowable 流程引擎表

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

## 四、开发环境 vs 2C2G 生产环境 Docker 编排对比

| 对比维度 | 本地开发 (`docker-compose.yml`) | 生产部署 (`docker-compose.prod.yml`) |
| :--- | :--- | :--- |
| **包含服务** | `postgres` + `redis` | `postgres` + `backend` + `frontend (Nginx)` 全容器化 |
| **PostgreSQL 调优** | 默认参数，暴露 `5432` 给宿主机 | `shared_buffers=128MB`、`max_connections=50`、`mem_limit: 350m`，内网隔离 |
| **JVM 内存控制** | 宿主机默认堆内存 | `-Xms256m -Xmx640m -XX:+UseG1GC -XX:MaxMetaspaceSize=192m`，上限 `900m` |
| **前端与 SSE 代理** | Vite Dev Server Proxy | Nginx 1.27 Alpine (`mem_limit: 128m`)，关闭缓冲直透 SSE 流 |
| **日志轮转** | 默认驱动 | 全部容器启用 `json-file` (`max-size: 10m`, `max-file: 3`) |
