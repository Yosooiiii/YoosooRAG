# 02 - Docker 基础设施与 PostgreSQL + pgvector 表结构设计

---

## 一、Docker Compose 一键编排思路

在 `docker-compose.yml` 中，我们只编排了 2 个核心中间件容器，保证普通开发机（8G/16G 内存）也能丝滑运行：

1. **`pgvector/pgvector:pg16`（端口 5432）**
   * 官方 PostgreSQL 16 镜像的向量增强版，预装了 `pgvector` 扩展。
   * 启动时自动挂载并执行 `./sql/init.sql`，完成 `CREATE EXTENSION vector;` 与演示数据初始化。
2. **`redis:7-alpine`（端口 6379）**
   * 开启 AOF 持久化与密码保护，为后续的 Token 黑名单、多轮对话记忆、接口限流做好准备。

### 常用运维命令
```bash
# 首次启动（后台运行）
docker compose up -d

# 查看容器健康状态
docker compose ps

# 查看 PostgreSQL 日志
docker compose logs -f postgres

# 如果修改了 sql/init.sql 想彻底清库重建（注意会清空本地测试数据）
docker compose down -v
docker compose up -d
```

---

## 二、一库三用：数据库里的三类表

本项目只连接一个 PostgreSQL 库 `yosoo_rag`，但里面协同承载了 3 类数据：

### 1. 业务核心表（由 `sql/init.sql` 创建）
* **`sys_dept`（部门表）**：既表示公司组织架构，又是 **RAG 部门级文档隔离** 的核心键。
* **`sys_user`（用户表）**：包含 `dept_id` 和 `role_code`（`ADMIN / MANAGER / FINANCE / EMPLOYEE`），密码使用 **BCrypt** 加盐哈希存储。
* **`kb_document`（知识库文档元数据表）**：
  * 记录文档的业务生命周期（标题、文件类型、切片数量、预览摘要）。
  * **关键字段 `visibility`**：`PUBLIC`（全员公开）、`DEPT`（仅本部门可见）、`ADMIN_ONLY`（仅管理员可见）。
* **`oa_approval_order`（OA 审批单据表）**：
  * `process_instance_id`：与 Flowable 流程实例建立一对一映射。
  * `ai_risk_level / ai_audit_summary / ai_matched_rule / ai_suggestion`：持久化 AI 预审生成的结构化风控卡片，审批人打开待办秒级加载，无需每次重复调大模型花钱。

### 2. RAG 向量存储表（由 Spring AI 自动创建）
在 `application.yml` 中配置了：
```yaml
spring.ai.vectorstore.pgvector:
  initialize-schema: true
  table-name: kb_vector_store
  index-type: HNSW
  distance-type: COSINE_DISTANCE
  dimensions: 1536
```
Spring Boot 首次启动时，会自动创建 `kb_vector_store` 表，包含 4 个核心列：
* `id` (UUID)：每个切片的唯一 ID
* `content` (TEXT)：切片原文
* `metadata` (JSONB)：存放我们写入的 `docId / title / deptId / visibility / chunkIndex`
* `embedding` (`vector(1536)`)：文本的向量表示，并建立 **HNSW 近似最近邻索引** 加速余弦相似度检索。

### 3. Flowable 工作流引擎表（由 Flowable 自动创建）
配置 `flowable.database-schema-update: true` 后，首次启动会自动创建 `ACT_*` 系列表：
* `ACT_RE_*`（Repository）：存 BPMN 流程定义与部署记录
* `ACT_RU_*`（Runtime）：存正在运行中的流程实例、当前待办任务（`ACT_RU_TASK`）、流程变量（`ACT_RU_VARIABLE`）
* `ACT_HI_*`（History）：存历史已办审批记录，方便事后审计追踪
