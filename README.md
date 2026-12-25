# YoosooRAG V2 — 企业级 RAG 知识库与 AI-OA 智能审批工作台

> 基于 **JDK 21 + Spring Boot 3.4 + Spring AI 1.0 + Flowable 7 + PostgreSQL 16 (`pgvector`) + Vue 3 (TDesign Vue Next)** 构建的企业级全栈脚手架。
> 深度融合 **ACL 权限隔离混合检索 RAG** 与 **Flowable BPMN 2.0 多流程审批引擎**，打通 **「制度入库切片 -> 多轮流式问答 -> 对话抽取审批单 -> AI 合规预审动态路由 -> 审计治理」** 完整业务闭环。

---

## 一、V2 核心特性矩阵

| 业务域 | 核心能力亮点 |
| :--- | :--- |
| **1. 工作台数据概览** | 聚合展示文档/切片规模、待办审批、AI 高风险拦截率与近 7 日业务活跃趋势。 |
| **2. 知识库与 Chunk Studio** | 支持 PDF / Word / Excel / Markdown / TXT 上传与 Apache Tika 解析；自研句子边界感知 `TextChunker`；可视化查看/人工修订单条切片，支持动态调参一键 Re-index；按部门/分类实施 **ACL 物理权限隔离**。 |
| **3. 混合检索与多轮 SSE Copilot** | 内置 **Okapi BM25（中文 Bigram 分词）+ 可选 PgVector RRF 双路融合检索**，**只配 DeepSeek Chat API 即可开箱高精度检索**；支持多会话持久化、SSE JSON Token 无损流式输出、引用溯源卡片与**自然语言一键抽取 OA 审批草稿**。 |
| **4. Flowable 7 AI-OA 审批中心** | 内置 **差旅报销 (`EXPENSE`)、员工请假 (`LEAVE`)、设备采购 (`PURCHASE`)** 3 套 BPMN 2.0 流程；提交即自动触发 `AiComplianceAuditDelegate` 检索企业制度生成结构化风控评估，将 `aiRiskLevel` 写入流程变量动态决定是否追加财务/总监复核；支持 `HistoryService` 节点时间轴、发起人撤回、任务转办、AI 重审与 CSV 导出。 |
| **5. 组织权限与热配置中心** | 完整的用户/部门 RBAC 管理、`sys_config` 运行时热更新（免重启调整 RAG Top-K、切片窗口、AI 提示词与差旅住宿/大额风控阈值）以及全链路 `sys_audit_log` 安全审计日志。 |
| **6. 企业级 UI 与双轨生产部署** | 前端采用腾讯 **TDesign Vue Next (`tdesign-vue-next`) + TDesign Starter** 规范打造；内置 **阿里云 2C2G 精调 Docker 套件** 与 **Vercel + Neon + Hugging Face Spaces 零成本部署方案**。 |

---

## 二、系统架构全景

```mermaid
flowchart LR
    FE["Vue 3 + TypeScript\nTDesign Vue Next 前端工作台"] -->|"JWT + REST / SSE"| NGINX["Nginx 1.27 反向代理\n(proxy_buffering off 直透 SSE)"]
    NGINX --> API["Spring Boot 3.4 + JDK 21 后端"]

    subgraph Backend["Backend 模块化架构 (44 REST Endpoints)"]
        SYS["system: JWT RBAC / 组织管理\nDashboard / SysConfig / AuditLog"]
        RAG["rag: Tika + TextChunker + Chunk Studio\nHybridRetriever (BM25 + PgVector RRF)\nMulti-Session SSE + OA草稿抽取"]
        OA["oa: Flowable 7 BPMN 引擎\n报销 / 请假 / 采购 3大流程\n时间轴 / 撤回 / 转办 / CSV导出"]
        AUDIT["audit: AiComplianceAuditDelegate\nDeepSeek Structured Output\n+ SysConfig 动态规则兜底"]
    end

    API --> SYS
    API --> RAG
    API --> OA
    OA -->|"ServiceTask 自动回调"| AUDIT
    AUDIT -->|"检索最新企业制度"| RAG

    RAG --> PG[("PostgreSQL 16 + pgvector\n10张业务表 + kb_vector_store + Flowable ACT_*")]
    OA --> PG
    SYS --> PG
    RAG --> LLM["OpenAI 兼容大模型\n(DeepSeek / 通义千问 / 硅基流动 / Ollama)"]
```

---

## 三、快速启动（三种模式任选）

### 模式 1：零 Docker 极速体验（内嵌 H2 + 完整 Flowable 7）
适合首次克隆代码 2 分钟内跑通全部功能（内置 4 份企业制度、6 条切片、4 个角色账号）：

```bash
# 1. 启动后端（standalone 配置文件自动初始化 H2 数据库）
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=standalone"

# 2. 新开终端启动前端（访问 http://localhost:5173）
cd frontend
npm install
npm run dev
```

### 模式 2：本地标准开发（Docker PostgreSQL 16 + pgvector）
```bash
# 1. 复制环境变量并填入 DeepSeek 或其他 OpenAI 兼容 API Key
cp .env.example .env

# 2. 启动本地基础设施（自动执行 sql/init.sql 开启 pgvector 并建表）
docker compose up -d

# 3. 启动后端与前端
cd backend && mvn spring-boot:run
cd frontend && npm install && npm run dev
```
> 后端启动后可访问 Swagger 在线接口文档：`http://localhost:8080/swagger-ui.html`

### 模式 3：2C2G 生产环境一键容器化部署（阿里云 ECS 推荐）
```bash
cp .env.example .env
# 编辑 .env，务必修改 POSTGRES_PASSWORD、JWT_SECRET 与 AI_API_KEY
vim .env

# 内存精调：Postgres(350M) + Backend(900M) + Nginx(128M) ≈ 1.38GB
docker compose -f docker-compose.prod.yml up -d --build
```
> 详细 Swap 配置、阿里云安全组、Certbot HTTPS 以及 **0 元/月 Vercel + Neon + Hugging Face Spaces 方案**，请参阅 [06 - 生产部署全攻略](docs/06-deploy-guide.md)。

---

## 四、内置演示账号（统一密码：`123456`）

| 用户名 | 姓名 | 所属部门 | 角色 | 推荐核心体验路径 |
| :--- | :--- | :--- | :--- | :--- |
| `employee` | 王工 | 智能制造研发中心 | `EMPLOYEE` | ① 在 Copilot 询问“财务大额对公转账 U-Key 规定”（验证 ACL 隔离无越权）<br>② 提交“青岛 1 晚 680 元报销”或“4 天请假”体验 AI 自动预审 |
| `manager` | 张经理 | 智能制造研发中心 | `MANAGER` | 查看待办中的 AI 合规风险卡片，体验同意/驳回/转办，观察高风险单自动路由给财务或总监 |
| `finance` | 李会计 | 计划财务部 | `FINANCE` | ① 询问“U-Key 对公转账规定”（验证本部门保密文档正常召回）<br>② 复核高风险/大额报销单与采购预算单 |
| `admin` | 系统管理员 | 潍坊总部综合管理部 | `ADMIN` | 全局上传制度并在 Chunk Studio 编辑/Re-index；热更新 `sys_config` 住宿上限；查看审计日志 |

---

## 五、深度技术文档目录（Docs-First）

本项目坚持代码精简自解释、核心设计全沉淀在文档中，推荐按顺序阅读：

1. [01 - 系统整体架构、技术栈选型与 REST API 完整参考（44 个接口）](docs/01-architecture-and-stack.md)
2. [02 - 数据库表结构设计（10 张业务表 ER 图）、PgVector 与 Docker 编排](docs/02-database-and-docker.md)
3. [03 - 企业级 RAG 全链路深度解析（TextChunker、Chunk Studio、BM25+RRF 混合检索与 SSE）](docs/03-rag-pipeline-guide.md)
4. [04 - Flowable 7 三大审批流、AI 合规预审联动与时间轴/撤回/转办原理](docs/04-oa-flowable-ai-audit.md)
5. [05 - 二次开发扩展指南（新增审批流与业务模块）与 V3 演进路线图](docs/05-development-roadmap.md)
6. [06 - 生产部署全攻略（阿里云 2C2G ECS 与零成本云 PaaS 双轨方案）](docs/06-deploy-guide.md)
