<p align="left">
  <img src="frontend/public/logo-full.svg" alt="YoosooRAG Logo" width="280" />
</p>

# YoosooRAG V4 — 企业级 RAG 知识库、AI 公文工作台、Flowable 智能审批与统一治理中台

> 基于 **JDK 21 (Virtual Threads) + Spring Boot 3.4 + Spring AI 1.0 + Flowable 7 + PostgreSQL 16 (`pgvector`) + Caffeine + Vue 3 (TDesign Vue Next)** 构建的企业级全栈系统（**157 个后端 Java 源文件 · 23 张业务表 · 118 个 REST 接口 · 4 套 Flowable BPMN 2.0 审批流 · 17 大 TDesign 前端视图**）。
> 在 V3 **「知识库编排 & ACL 沙箱 -> 多轮流式问答 -> AI 公文起草合规审查并一键入库 -> 4 大审批流 AI 风控路由」** 闭环之上，V4 全面升级企业级高并发安全底座、**7 大系统管理模块**与 **5 大可观测监控审计模块**。

---

## 一、V4 核心特性矩阵

| 业务域 | 核心能力亮点 |
| :--- | :--- |
| **1. V4 企业级高并发与安全底座** | 开启 **JDK 21 虚拟线程 (`spring.threads.virtual.enabled=true`)** 与三大隔离线程池 (`aiExecutor` / `docIndexExecutor` / `auditLogExecutor`)；**Caffeine 6 大命名缓存** + 命中率监控；`TraceIdFilter` + `MdcTaskDecorator` 全链路 `X-Trace-Id` 透传；`@RateLimit` / `@PreventDuplicate` / `@AuditLog` 声明式 AOP 切面；JWT `jti` 实时吊销、登录失败锁定、`MaskingUtil` 敏感脱敏、优雅停机 (`server.shutdown=graceful`) 与 HikariCP 精调。 |
| **2. 7 大系统管理模块** | ① **用户与组织架构树 (`/admin/org`)**：多级部门树、用户启停、密码重置与账号解锁；② **角色权限 (`/admin/roles`)**：动态角色 CRUD、`ALL`/`DEPT_AND_CHILD`/`DEPT`/`SELF` 四级数据范围与菜单树授权；③ **菜单管理 (`/admin/menus`)**：目录(`M`)/菜单(`C`)/按钮(`F`)动态权限树，驱动前端侧栏与 `@ss.hasPerm(...)`；④ **数据字典 (`/admin/dicts`)**：字典类型与字典项标签主题维护（含公开查询缓存）；⑤ **参数与 AI 热配置 (`/settings`)**：`sys_config` 免重启热更新与一键刷新缓存；⑥ **存储与文件中心 (`/admin/storage`)**：本地/MinIO/OSS 多存储配置、连通性测试、后缀白名单与 SHA-256 校验；⑦ **站内通知中心**：顶栏铃铛抽屉 + 全局 `Ctrl+K` 命令面板。 |
| **3. 5 大监控与审计模块** | ① **在线会话 (`/monitor/online`)**：基于 JWT `jti` 的活跃会话台账，支持单会话踢下线与按用户踢出全端；② **登录日志 (`/monitor/login-logs`)**：记录 IP/浏览器/OS/耗时与 `traceId`，统计近 N 日成功/失败趋势与 Top 失败 IP；③ **操作审计日志 (`/admin/audit`)**：`@AuditLog` AOP 自动采集 HTTP 方法、URI、脱敏入参、耗时与异常；④ **AI 提问审计 (`/monitor/ai-logs`)**：记录全站 AI 问答/公文/预审的 Token 估算、耗时、ACL 拦截数、用户赞踩反馈与趋势看板；⑤ **服务运行监控 (`/monitor/server`)**：JVM/CPU/GC/线程/磁盘/HikariCP/Caffeine 命中率/限流拦截/Flowable 引擎与 10 秒周期历史曲线。 |
| **4. 企业知识库、Chunk Studio & 调试沙箱** | 支持 PDF/Word/Excel/MD/TXT 上传解析、**在线 Markdown 制度创建**与 **批量删除**；句子边界感知 `TextChunker` + Chunk Studio 单切片在线修订 & 一键 Re-index；内置 **Retrieval & ACL Debug Sandbox**，模拟任意角色/部门验证物理级 ACL 拦截与得分明细。 |
| **5. 混合检索、多轮 SSE Copilot & AI 公文工作台** | **Okapi BM25（中文 Bigram）+ 可选 PgVector RRF 融合**，仅配 DeepSeek Chat API 即可高精度检索；支持多会话持久化、**Prompt 提示词库**、赞踩反馈（同步至 `ai_query_log`）、导出 Markdown、SSE JSON Token 无损流式输出及 **对话一键抽取 OA 审批草稿**；独立 **AI 公文与合规工作台 (`/doc-studio`)** 支持 AI 起草、制度合规审查与一键发布入知识库。 |
| **6. Flowable 7 四大智能审批流** | 内置 **差旅报销 (`EXPENSE`)、员工请假 (`LEAVE`)、设备采购 (`PURCHASE`)、合同评审与用印 (`CONTRACT`)** 4 套 BPMN 2.0 流程；提交自动触发 `AiComplianceAuditDelegate` 风控路由；支持防重提交 (`@PreventDuplicate`)、批量审批 (`batch-complete`)、Flowable 流程定义监控、`HistoryService` 时间轴、撤回、转办、AI 重审、CSV 导出与站内待办通知。 |

---

## 二、系统架构全景

```mermaid
flowchart LR
    FE["Vue 3 + TypeScript (17大视图)\nTDesign Vue Next + 动态权限菜单 + Ctrl+K + 通知中心"] -->|"JWT(jti) + X-Trace-Id + REST / SSE"| NGINX["Nginx 1.27 反向代理\n(proxy_buffering off 直透 SSE)"]
    NGINX --> FILTER["TraceIdFilter + JwtAuthenticationFilter\n(Caffeine jti 吊销校验 + 权限加载)"]
    FILTER --> AOP["声明式 AOP 层\n@RateLimit / @PreventDuplicate / @AuditLog / @PreAuthorize"]
    AOP --> API["Spring Boot 3.4 + JDK 21 Virtual Threads\n(157 Java 文件 · 14 控制器 · 118 REST 接口)"]

    subgraph Backend["Backend 六大自治模块 + 隔离线程池"]
        SYS["system: 认证/锁定/会话 / RBAC角色菜单\n组织树 / 数据字典 / 热配置 / 存储文件 / 通知"]
        MON["monitor: 在线会话踢人 / 登录日志\nAOP操作审计 / AI提问Token审计 / 运行态指标"]
        RAG["rag: Tika + TextChunker + Chunk Studio\nHybridRetriever (BM25 + PgVector RRF)\nACL 调试沙箱 / Prompt库 / SSE / OA草稿抽取"]
        DOC["docstudio: AI 公文起草 / 制度合规审查\n草稿管理 / 一键发布至企业知识库"]
        OA["oa: Flowable 7 BPMN 引擎 (4大流程)\n报销 / 请假 / 采购 / 合同用印\n批量审批 / 流程定义监控 / 时间轴 / 转办撤回"]
        AUDIT["audit: AiComplianceAuditDelegate\nDeepSeek Structured Output + SysConfig 兜底"]
    end

    API --> SYS
    API --> MON
    API --> RAG
    API --> DOC
    API --> OA
    DOC -->|"检索参考制度 & 发布入库"| RAG
    OA -->|"ServiceTask 自动回调"| AUDIT
    AUDIT -->|"检索企业制度"| RAG
    RAG -->|"auditLogExecutor 异步落库"| MON
    OA -->|"待办/结果提醒"| SYS

    SYS --> PG[("PostgreSQL 16 + pgvector\n23张业务表 + kb_vector_store + Flowable ACT_*")]
    MON --> PG
    RAG --> PG
    DOC --> PG
    OA --> PG
    SYS -.->|"6大命名缓存"| CAF[("Caffeine 本地缓存")]
    RAG --> LLM["OpenAI 兼容大模型\n(DeepSeek / 通义千问 / 硅基流动 / Ollama)"]
```

---

## 三、快速启动（三种模式任选）

### 模式 1：零 Docker 极速体验（内嵌 H2 + 完整 Flowable 7）
2 分钟内跑通全套 23 张表、4 套审批流、RBAC 菜单树与 5 大监控面板：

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

# 2. 启动本地基础设施（自动执行 sql/init.sql 开启 pgvector 并初始化 23 张业务表）
docker compose up -d

# 3. 启动后端与前端
cd backend && mvn spring-boot:run
cd frontend && npm install && npm run dev
```
> 后端启动后可访问 Swagger 在线接口文档：`http://localhost:8080/swagger-ui.html`

### 模式 3：2C2G 生产环境一键容器化部署（阿里云 ECS 推荐）
```bash
cp .env.example .env
# 编辑 .env，务必修改 POSTGRES_PASSWORD、JWT_SECRET、AI_API_KEY 及存储卷配置
vim .env

# 内存精调：Postgres(350M) + Backend(900M) + Nginx(128M) ≈ 1.38GB
docker compose -f docker-compose.prod.yml up -d --build
```
> 详细 Swap 配置、文件存储持久化卷 (`STORAGE_LOCAL_DIR`)、连接池参数 (`DB_POOL_MAX`)、优雅停机、Certbot HTTPS 以及 **0 元/月云 PaaS 方案**，请参阅 [06 - 生产部署全攻略](docs/06-deploy-guide.md)。

---

## 四、内置演示账号（仅限本地/演示环境，统一初始密码：`123456`）

> [!CAUTION]
> 以下演示账号及初始密码 `123456` **仅用于本地开发与功能演示**。上线生产前，请务必在后台修改所有账号密码或禁用演示账号，并轮换 `JWT_SECRET`、`POSTGRES_PASSWORD` 与 `AI_API_KEY`。

| 用户名 | 姓名 | 所属部门 | 角色 | 数据范围 | 推荐核心体验路径 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `employee` | 王工 | AI 算法与平台组 | `EMPLOYEE` | `SELF` | ① 在 Copilot 使用 Prompt 模板测试 ACL 隔离、点赞反馈与导出 Markdown<br>② 提交报销/请假/合同用印申请，体验 AI 预审与通知提醒 |
| `manager` | 张经理 | 智能制造研发中心 | `MANAGER` | `DEPT_AND_CHILD` | ① 查看待办列表与铃铛通知，体验单笔审批、**勾选批量审批**与转办<br>② 查看部门操作审计与 AI 提问审计统计 |
| `finance` | 李会计 | 计划财务部 | `FINANCE` | `DEPT` | ① 验证本部门财务保密文档召回<br>② 复核高风险报销、采购预算与合同款项节点 |
| `admin` | 系统管理员 | 综合管理部 | `ADMIN` | `ALL` | ① 体验 7 大系统管理（角色菜单授权、部门树、字典、存储测试、热配置）<br>② 体验 5 大监控审计（在线会话踢人、登录日志、AI Token 审计、JVM/Hikari/Caffeine 监控）<br>③ 在 ACL 调试沙箱模拟角色检索 & 在 AI 公文工作台起草并发布制度 |

---

## 五、深度技术文档目录（Docs-First · 完整 12 篇）

本项目坚持源码精简自解释、核心原理沉淀在文档中，推荐按顺序阅读：

1. [01 - 系统整体架构、技术栈选型与 REST API 完整参考（118 个接口）](docs/01-architecture-and-stack.md)
2. [02 - 数据库表结构设计（23 张业务表 ER 图）、PgVector 与 Docker 编排](docs/02-database-and-docker.md)
3. [03 - 企业级 RAG 全链路深度解析（混合检索、ACL 调试沙箱、Prompt 库与 SSE）](docs/03-rag-pipeline-guide.md)
4. [04 - Flowable 7 四大审批流（含合同用印）、批量审批与 AI 合规预审原理](docs/04-oa-flowable-ai-audit.md)
5. [05 - 二次开发扩展指南与 V4->V5 演进路线图](docs/05-development-roadmap.md)
6. [06 - 生产部署全攻略（阿里云 2C2G ECS 与零成本云 PaaS 双轨方案）](docs/06-deploy-guide.md)
7. [07 - V4 安全架构、高并发治理与 2C2G 容量扩容指南](docs/07-security-and-concurrency.md)
8. [08 - 全链路监控、五大审计模块与生产运维手册](docs/08-monitoring-and-audit.md)
9. [09 - 可配置智能体架构与企业落地 100 问工程方案](docs/09-enterprise-hardening-and-agents.md)
10. [10 - 企业级 OA 深度加固、动态多模型路由与 Docker 部署排坑指南](docs/10-oa-enterprise-and-deployment-notes.md)
11. [11 - 企业级实际落地 100 问深度诊断清单（原稿）](docs/11-enterprise-100-questions.md)
12. [12 - 系统整体设计思想、上下文工程与全量 Bug 排查复盘台账](docs/12-design-philosophy-and-bugfix-log.md)
13. [13 - 面试高频深挖手册：AI 流程管家、OA 深度增强与高并发全链路优化实战](docs/13-interview-optimization-and-ai-flow-playbook.md)
