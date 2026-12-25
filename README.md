# YoosooRAG V3 — 企业级 RAG 知识库、AI 公文工作台与 Flowable 智能审批平台

> 基于 **JDK 21 + Spring Boot 3.4 + Spring AI 1.0 + Flowable 7 + PostgreSQL 16 (`pgvector`) + Vue 3 (TDesign Vue Next)** 构建的企业级全栈系统（**102 个后端 Java 源文件 · 13 张业务表 · 71 个 REST 接口 · 4 套 Flowable BPMN 2.0 审批流 · 9 大 TDesign 前端视图**）。
> 深度打通 **「知识库在线编排 & ACL 调试沙箱 -> 多轮流式问答 & 提示词库 -> AI 公文起草合规审查并一键入库 -> 4 大审批流 AI 风控路由 & 站内通知」** 完整企业级业务闭环。

---

## 一、V3 核心特性矩阵

| 业务域 | 核心能力亮点 |
| :--- | :--- |
| **1. 工作台概览 & 全局指令** | 聚合文档/切片规模、待办审批、AI 风险拦截与近 7 日活跃趋势；内置顶栏 **站内消息铃铛抽屉** 与全局 **`Ctrl+K` 命令面板**，响应式侧栏与抽屉全面适配。 |
| **2. 知识库、Chunk Studio & 调试沙箱** | 支持 PDF/Word/Excel/MD/TXT 上传解析与 **在线 Markdown 制度创建**、**批量删除**；句子边界感知 `TextChunker` + Chunk Studio 单切片在线修订 & 一键 Re-index；内置 **Retrieval & ACL Debug Sandbox（检索与权限模拟沙箱）**，直观展示耗时、拦截切片数与得分明细。 |
| **3. 混合检索 & 多轮 SSE Copilot** | **Okapi BM25（中文 Bigram）+ 可选 PgVector RRF 融合**，只配 DeepSeek Chat API 即可高精度检索；支持多会话持久化、**Prompt 提示词模板抽屉**（CRUD + 使用次数统计）、**回答点赞/点踩反馈**、**会话导出 Markdown**、SSE JSON Token 无损流式输出及 **对话一键抽取 OA 审批草稿**。 |
| **4. AI 公文与合规工作台 (`/doc-studio`)** | 全新独立业务域：依据企业现行制度 **AI 起草规范公文**（通知/制度/报告/合同），支持对任意文稿执行 **AI 制度合规审查** 并生成修改建议，定稿后 **一键发布入企业知识库** 并自动切片索引。 |
| **5. Flowable 7 四大审批流引擎** | 内置 **差旅报销 (`EXPENSE`)、员工请假 (`LEAVE`)、设备采购 (`PURCHASE`)、合同评审与用印 (`CONTRACT`)** 4 套 BPMN 2.0 流程；提交自动触发 `AiComplianceAuditDelegate` 风控路由；支持 **批量审批 (`batch-complete`)**、**Flowable 已部署流程定义监控面板**、`HistoryService` 时间轴、撤回、转办、AI 重审、CSV 导出与站内待办通知推送。 |
| **6. 组织权限、热配置与双轨部署** | 完整用户/部门 RBAC、`sys_config` 运行时热更新、全链路 `sys_audit_log` 安全审计；前端采用腾讯 **TDesign Vue Next (`tdesign-vue-next`) + TDesign Starter**；内置 **阿里云 2C2G 精调 Docker 套件** 与 **Vercel + Neon + Hugging Face Spaces 零成本部署方案**。 |

---

## 二、系统架构全景

```mermaid
flowchart LR
    FE["Vue 3 + TypeScript (9大视图)\nTDesign Vue Next + Ctrl+K + 通知中心"] -->|"JWT + REST / SSE"| NGINX["Nginx 1.27 反向代理\n(proxy_buffering off 直透 SSE)"]
    NGINX --> API["Spring Boot 3.4 + JDK 21 后端\n(102 Java 文件 · 71 REST 接口)"]

    subgraph Backend["Backend 五大业务模块"]
        SYS["system: JWT RBAC / 组织管理\nDashboard / SysConfig / AuditLog / 站内通知"]
        RAG["rag: Tika + TextChunker + Chunk Studio\nHybridRetriever (BM25 + PgVector RRF)\nACL 调试沙箱 / Prompt库 / SSE / OA草稿抽取"]
        DOC["docstudio: AI 公文起草 / 制度合规审查\n草稿管理 / 一键发布至企业知识库"]
        OA["oa: Flowable 7 BPMN 引擎 (4大流程)\n报销 / 请假 / 采购 / 合同用印\n批量审批 / 流程定义监控 / 时间轴 / 转办撤回"]
        AUDIT["audit: AiComplianceAuditDelegate\nDeepSeek Structured Output\n+ SysConfig 动态规则兜底"]
    end

    API --> SYS
    API --> RAG
    API --> DOC
    API --> OA
    DOC -->|"检索参考制度 & 发布入库"| RAG
    OA -->|"ServiceTask 自动回调"| AUDIT
    AUDIT -->|"检索企业制度"| RAG
    OA -->|"待办/结果提醒"| SYS

    RAG --> PG[("PostgreSQL 16 + pgvector\n13张业务表 + kb_vector_store + Flowable ACT_*")]
    DOC --> PG
    OA --> PG
    SYS --> PG
    RAG --> LLM["OpenAI 兼容大模型\n(DeepSeek / 通义千问 / 硅基流动 / Ollama)"]
```

---

## 三、快速启动（三种模式任选）

### 模式 1：零 Docker 极速体验（内嵌 H2 + 完整 Flowable 7）
2 分钟内跑通全套 13 张表、4 套审批流、6 条快捷 Prompt 模板与站内通知：

```bash
# 1. 启动后端（standalone 自动初始化 H2 数据库）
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

# 2. 启动本地基础设施（自动执行 sql/init.sql 开启 pgvector 并初始化 13 张业务表）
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
| `employee` | 王工 | 智能制造研发中心 | `EMPLOYEE` | ① 在 Copilot 使用 Prompt 模板测试 ACL 隔离、点赞反馈与 Markdown 导出<br>② 提交报销/请假/合同用印申请，体验 AI 预审与通知提醒 |
| `manager` | 张经理 | 智能制造研发中心 | `MANAGER` | 查看待办列表与铃铛通知，体验单笔审批、**勾选批量审批**与转办，观察高风险单自动路由 |
| `finance` | 李会计 | 计划财务部 | `FINANCE` | ① 验证本部门财务保密文档召回<br>② 复核高风险报销、采购预算与合同款项节点 |
| `admin` | 系统管理员 | 潍坊总部综合管理部 | `ADMIN` | ① 在 **Retrieval & ACL Debug Sandbox** 模拟不同角色检索隔离<br>② 在 **AI 公文工作台** 起草制度并一键发布入知识库<br>③ 审批合同用印终审节点 & 查看 Flowable 流程定义监控 |

---

## 五、深度技术文档目录（Docs-First）

本项目坚持源码精简自解释、核心原理沉淀在文档中，推荐按顺序阅读：

1. [01 - 系统整体架构、技术栈选型与 REST API 完整参考（71 个接口）](docs/01-architecture-and-stack.md)
2. [02 - 数据库表结构设计（13 张业务表 ER 图）、PgVector 与 Docker 编排](docs/02-database-and-docker.md)
3. [03 - 企业级 RAG 全链路深度解析（混合检索、ACL 调试沙箱、Prompt 库与 SSE）](docs/03-rag-pipeline-guide.md)
4. [04 - Flowable 7 四大审批流（含合同用印）、批量审批与 AI 合规预审原理](docs/04-oa-flowable-ai-audit.md)
5. [05 - 二次开发扩展指南（新增审批流与业务模块）与演进路线图](docs/05-development-roadmap.md)
6. [06 - 生产部署全攻略（阿里云 2C2G ECS 与零成本云 PaaS 双轨方案）](docs/06-deploy-guide.md)
