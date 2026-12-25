# YoosooRAG — 企业级 RAG 知识库 + AI-OA 审批流脚手架

> 基于 **JDK 21 + Spring Boot 3.4 + Spring AI + Flowable 7 + PostgreSQL (pgvector) + Vue 3** 构建的标准化、可扩展企业级后端脚手架。
> 将 **ACL 权限隔离 RAG 知识库** 与 **Flowable BPMN 2.0 审批流** 深度融合，实现“制度检索不越权、审批提交自动 AI 合规预审、高风险单据动态路由财务加签”。

---

## 一、整体架构图

```mermaid
flowchart LR
    FE["Vue 3 + Element Plus 前端工作台"] -->|JWT + REST / SSE| API["Spring Boot 3 后端脚手架"]

    subgraph Backend["Backend 模块化分层"]
        AUTH["system: JWT + 部门/角色 RBAC"]
        RAG["rag: Tika解析 -> 切片 -> ACL向量检索 -> SSE问答"]
        OA["oa: Flowable 7 BPMN 审批引擎"]
        AUDIT["audit: AI 合规预审 ServiceTask"]
    end

    API --> AUTH
    API --> RAG
    API --> OA
    OA -->|自动触发 ServiceTask| AUDIT
    AUDIT -->|调用制度库检索| RAG

    RAG --> PG[("PostgreSQL 16 + pgvector\n(业务表 + Flowable表 + 向量表)")]
    OA --> PG
    AUTH --> REDIS[("Redis 7\n(缓存/会话/限流)")]
    RAG --> LLM["OpenAI 兼容大模型\n(DeepSeek / 通义千问 / Ollama)"]
```

---

## 二、核心亮点（为什么适合作为企业脚手架与作品集）

1. **纯净规范的脚手架骨架**：统一响应 `Result<T>`、全局异常处理 `GlobalExceptionHandler`、无状态 JWT + Spring Security 6、OpenAPI 3 (Swagger) 自动鉴权文档、MyBatis-Plus 分页插件。
2. **真正的企业级 RAG（ACL 检索层权限隔离）**：上传文档时自动为向量切片写入 `deptId`、`visibility` 元数据；检索阶段通过 Spring AI `Filter.Expression` 物理过滤，确保研发员工绝不会检索到财务部保密制度。
3. **AI 深度参与工作流路由（而非花瓶聊天框）**：在 `expense-approval.bpmn20.xml` 中配置 `ServiceTask`（`${aiComplianceAuditDelegate}`），员工提交报销单的瞬间，自动比对企业制度生成结构化 JSON 风控结论，并将 `aiRiskLevel` 写入 Flowable 流程变量——**一旦判定 `HIGH` 或金额 `> 5000`，经理审批后自动强制流转至财务复核**。
4. **开箱即用的双模式设计**：默认开启 `AI_MOCK_ENABLED=true` 演示模式，**无需购买 API Key 也能完整跑通所有功能**；填入 DeepSeek / 通义千问 / Ollama Key 后一键切换为真实大模型 + `pgvector` 向量检索。

---

## 三、快速启动（5 分钟跑起来）

### 1. 环境要求
* JDK 21+ / Maven 3.9+
* Docker Desktop（用于一键启动 PostgreSQL+pgvector 与 Redis）
* Node.js 20+（如需启动前端）

### 2. 启动基础设施（PostgreSQL + Redis）
```bash
cp .env.example .env
docker compose up -d
```
> 首次启动时，`sql/init.sql` 会自动开启 `pgvector` 扩展并初始化演示部门、4 个角色账号与 2 份示例企业制度。

### 3. 启动后端服务
```bash
cd backend
mvn spring-boot:run
```
启动后访问 Swagger 在线接口文档：`http://localhost:8080/swagger-ui.html`

### 4. 启动前端工作台
```bash
cd frontend
npm install
npm run dev
```
启动后访问：`http://localhost:5173`

### 5. 内置演示账号（密码均为 `123456`）

| 用户名 | 昵称 | 所属部门 | 角色 | 推荐体验场景 |
| :--- | :--- | :--- | :--- | :--- |
| `employee` | 王工（研发员工） | 智能制造研发中心 | `EMPLOYEE` | 发起青岛 680 元报销单（触发 AI 超标预警）；测试无法搜到财务保密制度 |
| `manager` | 张经理（研发） | 智能制造研发中心 | `MANAGER` | 查看待办中的 AI 合规风险卡片并执行同意/驳回 |
| `finance` | 李会计（财务） | 计划财务部 | `FINANCE` | 接收高风险/大额单据的财务复核待办；测试可检索本部门财务保密制度 |
| `admin` | 系统管理员 | 潍坊总部综合管理部 | `ADMIN` | 全局视角上传制度、查看全员审批单 |

---

## 四、边做边学系列文档（强烈建议按顺序阅读）

项目搭建过程中用到的每一项核心技术和设计决策，都已整理在 `docs/` 目录中：

1. [01 - 项目整体架构、技术栈选型与脚手架规范](docs/01-architecture-and-stack.md)
2. [02 - Docker 基础设施与 PostgreSQL + pgvector 表结构设计](docs/02-database-and-docker.md)
3. [03 - 企业级 RAG 全链路详解（解析、切片、ACL 权限过滤与 SSE）](docs/03-rag-pipeline-guide.md)
4. [04 - Flowable 7 审批流与 AI 合规预审联动原理](docs/04-oa-flowable-ai-audit.md)
5. [05 - 脚手架二次开发规范与进阶迭代路线图](docs/05-development-roadmap.md)
