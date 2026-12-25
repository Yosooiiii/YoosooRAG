# 02 - 数据库表结构设计、PgVector 向量库与 Docker 编排

YoosooRAG V2 采用**“一库三用”**极简数据架构：单个 **PostgreSQL 16 (`pgvector/pgvector:pg16`)** 实例同时承载 **10 张核心业务表**、**RAG 向量索引表 (`kb_vector_store`)** 以及 **Flowable 7 流程引擎表 (`ACT_*`)**，既支持同库 ACID 事务与检索层 ACL 物理过滤，又将 2C2G 生产环境的数据库内存占用压缩到 350MB 以内。

同时，项目通过 `application-standalone.yml` + `schema-h2.sql` + `data-h2.sql` 保留了**零 Docker 内嵌 H2 预览模式**，10 张业务表结构与 PostgreSQL 保持一一对应，本地开箱即用。

---

## 一、全局 ER 实体关系图（10 张业务表 + 向量表）

```mermaid
erDiagram
    sys_dept ||--o{ sys_user : "包含成员 (dept_id)"
    sys_dept ||--o{ kb_document : "归属部门 (dept_id)"
    sys_dept ||--o{ oa_approval_order : "申请部门 (dept_id)"
    sys_user ||--o{ kb_document : "上传文档 (uploader_id)"
    sys_user ||--o{ rag_session : "发起会话 (user_id)"
    sys_user ||--o{ oa_approval_order : "发起审批 (applicant_id)"
    sys_user ||--o{ sys_audit_log : "操作审计 (operator_id)"
    kb_category ||--o{ kb_document : "文档分类 (category_id)"
    kb_document ||--o{ kb_chunk : "切分文本块 (doc_id)"
    kb_document ||--o{ kb_vector_store : "向量映射 (metadata.docId)"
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

## 二、10 张核心业务表逐字段详解

所有建表语句与初始化种子数据均位于 [sql/init.sql](../sql/init.sql)（PostgreSQL 生产/开发）与 [schema-h2.sql](../backend/src/main/resources/db/schema-h2.sql)（H2 零依赖预览）。

### 1. 组织与安全治理域（4 张表）

#### ① `sys_dept` — 组织部门表
既表示企业组织树，也是 **RAG 部门级知识隔离 (`DEPT`)** 的核心关联键。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 部门主键 ID |
| `parent_id` | `BIGINT` | NOT NULL, `0` | 上级部门 ID（`0` 表示根节点） |
| `dept_name` | `VARCHAR(64)` | NOT NULL | 部门名称（如：智能制造研发中心、计划财务部） |
| `dept_code` | `VARCHAR(32)` | NOT NULL, UNIQUE | 部门编码（如：`HQ_ADMIN`、`RD_CENTER`、`FINANCE`、`PROCUREMENT`） |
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
允许管理员在前端「系统管理 -> 参数配置」页面**免重启热更新** RAG 切片/召回参数、AI 提示词与 OA 差旅风控阈值。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 配置主键 ID |
| `config_key` | `VARCHAR(64)` | NOT NULL, UNIQUE | 参数键（如 `rag.top_k`、`policy.tier1_hotel_limit`） |
| `config_value` | `TEXT` | NOT NULL | 参数值（字符串存储，业务层按需解析为 `int`/`double`） |
| `config_group` | `VARCHAR(32)` | NOT NULL, `'AI'` | 分组：`RAG` / `AI` / `POLICY` / `CUSTOM` |
| `description` | `VARCHAR(255)` | 可空 | 参数中文用途说明 |
| `updated_by` | `VARCHAR(64)` | 可空 | 最后修改人账号 |
| `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 最后修改时间 |

**内置 9 项默认动态配置**：
* `RAG` 组：`rag.top_k` (`4`)、`rag.chunk_size` (`500`)、`rag.chunk_overlap` (`80`)
* `AI` 组：`ai.temperature` (`0.2`)、`ai.system_prompt`（防幻觉系统提示词）
* `POLICY` 组：`policy.tier1_hotel_limit` (`600`)、`policy.tier2_hotel_limit` (`500`)、`policy.tier3_hotel_limit` (`350`)、`policy.large_amount_threshold` (`5000`)

#### ④ `sys_audit_log` — 企业操作审计日志表
记录文档上传/删改、切片编辑、审批发起/办理/撤回/转办、用户与系统参数变更等全部高敏操作，支持按模块与关键字检索。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 审计记录主键 |
| `operator_id` | `BIGINT` | 可空 | 操作人用户 ID（系统任务为空） |
| `operator` | `VARCHAR(64)` | NOT NULL | 操作人用户名或 `system` |
| `role_code` | `VARCHAR(32)` | 可空 | 操作时角色编码 |
| `module` | `VARCHAR(32)` | NOT NULL | 模块标识：`AUTH` / `RAG` / `OA` / `SYSTEM` |
| `action` | `VARCHAR(64)` | NOT NULL | 动作名称（如 `UPLOAD_DOC`、`COMPLETE_TASK`、`UPDATE_CONFIG`） |
| `target_id` | `VARCHAR(64)` | 可空 | 目标业务单据或文档 ID |
| `detail` | `TEXT` | 可空 | 操作详情摘要 |
| `status` | `VARCHAR(16)` | NOT NULL, `'SUCCESS'` | 执行结果状态 |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 操作时间（建有降序索引 `idx_audit_created`） |

---

### 2. 企业知识库与 RAG 问答域（5 张表）

#### ⑤ `kb_category` — 知识库分类目录表
按业务域划分知识库空间，问答时可限定在指定分类下检索以提升精度。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 分类 ID |
| `name` | `VARCHAR(64)` | NOT NULL, UNIQUE | 分类名称（差旅与财务制度、人事与考勤规范、采购与供应链规范、部门核心机密） |
| `code` | `VARCHAR(32)` | NOT NULL, UNIQUE | 分类编码 |
| `description` | `VARCHAR(255)` | 可空 | 分类描述 |
| `sort_order` | `INT` | NOT NULL, `0` | 排序号 |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建时间 |

#### ⑥ `kb_document` — 知识库文档主表
管理企业制度文件的元信息、权限标签、切片参数与原始全文（支持后续调整切片大小并一键重建索引）。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 文档 ID |
| `category_id` | `BIGINT` | FK -> `kb_category(id)` | 所属分类 ID |
| `title` | `VARCHAR(200)` | NOT NULL | 文档标题 |
| `file_name` / `file_type` / `file_size` | `VARCHAR` / `BIGINT` | NOT NULL | 原文件名、扩展名（`pdf`/`docx`/`md`/`txt`）、字节大小 |
| `dept_id` | `BIGINT` | FK -> `sys_dept(id)` | 归属部门 ID（`DEPT` 级隔离判断依据） |
| `visibility` | `VARCHAR(32)` | NOT NULL, `'PUBLIC'` | 可见范围：`PUBLIC`（全员公开）/ `DEPT`（仅本部门及管理员）/ `ADMIN_ONLY`（仅管理员） |
| `security_lvl` | `VARCHAR(32)` | NOT NULL, `'INTERNAL'` | 密级标识：`INTERNAL` / `CONFIDENTIAL` |
| `chunk_size` / `chunk_overlap` | `INT` | `500` / `80` | 当前生效的切片窗口大小与重叠字符数 |
| `chunk_count` | `INT` | `0` | 关联的 `kb_chunk` 切片总数 |
| `status` | `VARCHAR(32)` | `'READY'` | 处理状态：`READY` / `INDEXING` / `FAILED` |
| `content_preview` | `TEXT` | 可空 | 文档摘要预览（列表页展示） |
| `full_content` | `TEXT` | 可空 | Tika 解析后的完整纯文本（用于 Chunk Studio 随时 Re-index） |
| `uploader_id` | `BIGINT` | FK -> `sys_user(id)` | 上传人 ID |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

#### ⑦ `kb_chunk` — 文档切片明细表（Chunk Studio 底座）
将每个切片在关系库中显式持久化并冗余 ACL 字段，支撑 **Chunk Inspector 在线增删改查**、**零 Embedding 依赖的 BM25 + 中文 Bigram 检索** 以及 **Re-index 同步**。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 切片 ID |
| `doc_id` | `BIGINT` | FK -> `kb_document(id)` ON DELETE CASCADE | 所属文档 ID（删文档时级联清理切片） |
| `category_id` | `BIGINT` | NOT NULL, `1` | 冗余分类 ID，加速检索过滤 |
| `dept_id` | `BIGINT` | NOT NULL | 冗余归属部门 ID，检索层 SQL 直接做 ACL 物理过滤 |
| `visibility` | `VARCHAR(32)` | NOT NULL, `'PUBLIC'` | 冗余可见性标签（`PUBLIC`/`DEPT`/`ADMIN_ONLY`） |
| `chunk_index` | `INT` | NOT NULL, `0` | 切片在原文中的顺序号（从 0 开始） |
| `content` | `TEXT` | NOT NULL | 切片正文文本（支持在 Chunk Studio 手动微调） |
| `char_count` | `INT` | NOT NULL, `0` | 切片字符数统计 |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

#### ⑧ `rag_session` — 多轮问答会话表
记录每个用户的独立对话主题与可选的知识库分类限定，实现类似 Copilot 的左侧会话栏管理。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 会话 ID |
| `user_id` | `BIGINT` | FK -> `sys_user(id)` | 所属用户 ID（会话级强隔离） |
| `title` | `VARCHAR(200)` | NOT NULL | 会话标题（首条提问自动截取生成，支持重命名） |
| `category_id` | `BIGINT` | 可空 | 限定的知识库分类 ID（空表示全库授权范围检索） |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与最后活跃时间 |

#### ⑨ `rag_message` — 问答消息与溯源历史表
持久化每轮用户提问与助手回复，并将当次检索到的制度引用卡片序列化保存在 `citations_json` 中，刷新页面后仍可回溯依据。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 消息 ID |
| `session_id` | `BIGINT` | FK -> `rag_session(id)` ON DELETE CASCADE | 所属会话 ID |
| `role` | `VARCHAR(16)` | NOT NULL | 角色：`user` / `assistant` |
| `content` | `TEXT` | NOT NULL | 消息正文（Markdown 文本） |
| `citations_json` | `TEXT` | 可空 | JSON 数组，存当次召回的 `RagCitation`（文档标题、切片片段、得分） |
| `created_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 发送时间 |

---

### 3. AI-OA 审批业务域（1 张宽表支持 3 类流程）

#### ⑩ `oa_approval_order` — OA 综合审批单据表
统一承载 **差旅报销 (`EXPENSE`)**、**员工请假 (`LEAVE`)** 与 **设备采购 (`PURCHASE`)** 三类业务单据，同时固化 Flowable 流程实例关联与 AI 预审风控快照。

| 字段名 | 类型 | 约束/默认 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL` | PK | 单据主键 ID |
| `order_no` | `VARCHAR(64)` | NOT NULL, UNIQUE | 业务单号（如 `OA-EXP-2026...`） |
| `biz_type` | `VARCHAR(32)` | NOT NULL, `'EXPENSE'` | 流程类型：`EXPENSE` / `LEAVE` / `PURCHASE` |
| `title` | `VARCHAR(200)` | NOT NULL | 审批单标题 |
| `applicant_id` / `applicant_name` | `BIGINT` / `VARCHAR(64)` | FK -> `sys_user(id)` | 发起人 ID 与姓名快照 |
| `dept_id` | `BIGINT` | FK -> `sys_dept(id)` | 发起人部门 ID |
| `amount` | `NUMERIC(12, 2)` | `0.00` | 申请金额（报销/采购使用） |
| `city` | `VARCHAR(64)` | 可空 | 出差城市（报销住宿标准核验依据） |
| `days` | `INT` | `1` | 出差天数或请假天数 |
| `leave_type` | `VARCHAR(32)` | 可空 | 请假类型：`ANNUAL`(年假)/`SICK`(病假)/`PERSONAL`(事假)/`COMP`(调休) |
| `item_spec` | `VARCHAR(255)` | 可空 | 采购物品规格与供应商说明（采购单专用） |
| `reason` | `TEXT` | NOT NULL | 申请事由说明 |
| `status` | `VARCHAR(32)` | `'PENDING'` | 单据状态：`PENDING` / `APPROVED` / `REJECTED` / `WITHDRAWN` |
| `current_node` | `VARCHAR(64)` | 可空 | 当前停留在 Flowable 的节点名称 |
| `process_instance_id` | `VARCHAR(64)` | 可空 | Flowable 流程实例 ID（建有索引 `idx_oa_order_proc`） |
| `ai_risk_level` | `VARCHAR(16)` | `'UNKNOWN'` | AI 预审风险等级：`LOW` / `MEDIUM` / `HIGH` |
| `ai_audit_summary` | `TEXT` | 可空 | AI 风险评估结论摘要 |
| `ai_matched_rule` | `TEXT` | 可空 | 命中的企业制度原文条款 |
| `ai_suggestion` | `TEXT` | 可空 | 给审批人的合规复核建议 |
| `created_at` / `updated_at` | `TIMESTAMP` | `CURRENT_TIMESTAMP` | 创建与更新时间 |

---

## 三、PgVector 向量表与 Flowable 流程引擎表

### 1. RAG 向量存储表：`kb_vector_store`
在 `application.yml` 中配置 `spring.ai.vectorstore.pgvector.initialize-schema: true` 后，当启用 Embedding 模型（`AI_EMBEDDING_PROVIDER=openai`）时，Spring AI 会自动创建该表及 HNSW 索引：

| 字段名 | 类型 | 说明 |
| :--- | :--- | :--- |
| `id` | `UUID` (PK) | 向量切片唯一标识 |
| `content` | `TEXT` | 切片文本正文 |
| `metadata` | `JSONB` | 存储 `{ docId, chunkId, categoryId, title, deptId, visibility, securityLvl }`，用于检索层 ACL 过滤 |
| `embedding` | `vector(1024)` | 稠密向量（维度由 `AI_EMBEDDING_DIMENSIONS` 控制），配套 **HNSW + COSINE_DISTANCE** 索引 |

> [!TIP]
> **关于 DeepSeek API 与 `AI_EMBEDDING_PROVIDER=none`**：DeepSeek 官方 API 目前只提供 Chat 模型（`deepseek-chat`），不提供 `/v1/embeddings` 接口。因此默认配置 `AI_EMBEDDING_PROVIDER=none`，此时系统不会因缺失 Embedding 接口而报错，而是自动通过 `kb_chunk` 表运行 **BM25 + 中文 Bigram 检索**；当你配置了硅基流动/OpenAI/Ollama 等支持 Embedding 的服务并设置 `AI_EMBEDDING_PROVIDER=openai` 后，系统自动升级为 **BM25 + PgVector RRF 双路混合检索**！

### 2. Flowable 7 自动托管表：`ACT_*`
项目引入精简版 `flowable-spring-boot-starter-process`（7.2.0），并在配置中开启 `flowable.database-schema-update: true`，首次启动自动创建并维护流程表：
* **`ACT_RE_*`（Repository）**：存放自动扫描部署的 3 个 BPMN 2.0 流程定义（`expenseApprovalProcess`、`leaveApprovalProcess`、`purchaseApprovalProcess`）。
* **`ACT_RU_*`（Runtime）**：存放运行中的流程实例（`ACT_RU_EXECUTION`）、当前待办任务（`ACT_RU_TASK`）、任务候选组（`ACT_RU_IDENTITYLINK`）及驱动网关路由的流程变量（`ACT_RU_VARIABLE`，包含 `amount`、`days`、`aiRiskLevel`）。
* **`ACT_HI_*`（History）**：存放完整的历史活动实例（`ACT_HI_ACTINST`）、已办任务（`ACT_HI_TASKINST`）与审批评论（`ACT_HI_COMMENT`），支撑前端审批时间线回溯。

---

## 四、核心索引清单与查询优化

`sql/init.sql` 为高频查询路径预置了 7 个 B-Tree 索引：

```sql
CREATE INDEX IF NOT EXISTS idx_kb_doc_dept       ON kb_document(dept_id);
CREATE INDEX IF NOT EXISTS idx_kb_chunk_doc      ON kb_chunk(doc_id);
CREATE INDEX IF NOT EXISTS idx_rag_session_user  ON rag_session(user_id);
CREATE INDEX IF NOT EXISTS idx_rag_msg_session   ON rag_message(session_id);
CREATE INDEX IF NOT EXISTS idx_oa_order_applicant ON oa_approval_order(applicant_id);
CREATE INDEX IF NOT EXISTS idx_oa_order_proc     ON oa_approval_order(process_instance_id);
CREATE INDEX IF NOT EXISTS idx_audit_created     ON sys_audit_log(created_at DESC);
```

---

## 五、开发环境 vs 2C2G 生产环境 Docker 编排对比

仓库提供两套 Compose 编排文件，按场景各取所需：

| 对比维度 | 本地开发 (`docker-compose.yml`) | 生产部署 (`docker-compose.prod.yml`) |
| :--- | :--- | :--- |
| **包含服务** | `postgres` + `redis`（宿主机跑 IDEA/Vite） | `postgres` + `backend` + `frontend (Nginx)` 全容器化 |
| **PostgreSQL 调优** | 默认参数，暴露 `5432` 给宿主机直连 | `shared_buffers=128MB`、`max_connections=50`、`mem_limit: 350m`，**不对外暴露 5432 端口** |
| **JVM 内存控制** | 宿主机默认堆内存 | `-Xms256m -Xmx640m -XX:+UseG1GC -XX:MaxMetaspaceSize=192m`，容器上限 `900m` |
| **前端与 SSE 代理** | Vite Dev Server Proxy (`5173 -> 8080`) | Nginx 1.27 Alpine (`mem_limit: 128m`)，关闭缓冲直透 SSE 流 |
| **日志防爆盘** | 默认驱动 | 全部容器启用 `json-file` 日志轮转（单文件 10MB，最多 3 份） |

### 常用数据库运维命令
```bash
# 本地开发：启动中间件
docker compose up -d

# 生产环境：一键构建并后台启动全栈
docker compose -f docker-compose.prod.yml up -d --build

# 生产环境：进入 PostgreSQL 命令行排查数据
docker exec -it yosoo-postgres-prod psql -U yosoo -d yosoo_rag

# 彻底重置本地开发环境数据（警告：会删除持久化卷）
docker compose down -v && docker compose up -d
```
