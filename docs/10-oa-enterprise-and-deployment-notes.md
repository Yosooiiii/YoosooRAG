# 10 - 企业级 OA 深度加固、动态多模型路由与 Docker 部署排坑指南

> 本文档整理了 YoosooRAG 在 **企业级 OA 审批流（V7）**、**动态多模型切换（LLM Provider）** 以及 **Docker 生产/本地部署** 三个阶段真实暴露的问题、根因剖析、源码级修复方案与面试复盘要点。

---

## 一、企业级 OA 审批流深度加固（P0 / P1 / P2 全量方案）

### 1.1 P0：安全漏洞与越权修复

在真实企业 OA 中，“前端隐藏按钮”绝不等于安全，后端必须对每一个审批接口执行**对象级权限（IDOR）+ 角色组 + 部门树**三重校验。

| 隐患点 | 原实现问题 | 加固方案与源码定位 |
| :--- | :--- | :--- |
| **时间轴越权（IDOR）** | `GET /api/oa/approvals/{id}/timeline` 未校验当前用户是否有权查看该单据，普通员工遍历 `id` 可偷看他人审批意见与 AI 风险结论。 | `OaApprovalController.getTimeline()` 传入当前用户，在 `OaApprovalService.getTimeline()` 首行调用 `getOrder(orderId, user)` 复用 `canViewOrder()` 数据权限校验。 |
| **任务办理/转交越权** | `completeTask()` 在 `assignee == null` 时直接 `claim`，未核验调用方是否属于该节点的 `candidateGroups` 或管辖部门；`transferTask()` 未校验操作人权限与目标人是否启用。 | 新增 `assertCanOperateTask(task, order, user)`：已指派任务仅限本人或 `ADMIN`；未指派任务读取 Flowable `taskService.getIdentityLinksForTask(taskId)` 校验 `candidateGroups`；`MANAGER` 额外校验 `resolveManagedDeptIds(deptId)` 部门树归属。 |
| **非管理员无法打开“转交”列表** | 前端调用 `/api/admin/users`，部门经理与财务触发 403，转交下拉框为空。 | 新增普通登录用户可访问的精简通讯录接口 `GET /api/oa/approvals/transfer-candidates`，仅返回 `id / username / nickname / deptId / roleCode`（零敏感字段），同时服务于转交与抄送（CC）。 |
| **合同用印缺少金额校验** | 仅校验了 `EXPENSE` / `PURCHASE` 金额 > 0，漏掉 `CONTRACT`。 | `submitOrder()` 统一校验 `EXPENSE`、`PURCHASE`、`CONTRACT` 金额必须 > 0。 |
| **部门经理数据权限口径冲突** | 待办列表按部门树隔离，但「全部单据」把 `MANAGER` 当全公司特权放行。 | 将全公司特权收敛为 `ADMIN` / `FINANCE`；`MANAGER` 在「全部单据」中仅看本部门及子部门、本人发起及抄送给自己的单据。 |
| **自定义流程通知失效** | 提交后硬编码 `notifyRole("MANAGER")`，流转后靠节点名 `contains("财务部")` 猜测角色，自定义画板节点名会漏发通知。 | 封装 `notifyActiveTasks(order, activeTasks, ...)`：动态读取 Flowable 运行任务的 `assignee` 或 `IdentityLinks(CANDIDATE)` 角色组发通知，彻底解耦节点名称。 |
| **数据库长事务套 LLM 调用** | `reAuditOrder()` 标注 `@Transactional` 并在事务内同步调 DeepSeek（耗时 2~8s），高并发时易打满 HikariCP 连接池。 | 移除 `reAuditOrder()` 上的方法级 `@Transactional`，先完成外部 LLM 预审，再短平快落库更新单据与 Flowable 流程变量。 |

### 1.2 P1：性能、已办记录与 BPMN 防注入校验

1. **消除待办列表 N+1 查询**
   - **问题**：`listTodoTasks()` 在 `for (Task task : sortedTasks)` 中逐条 `orderMapper.selectOne(...)`，50 条待办触发 51 次 SQL。
   - **解法**：封装 `batchFindOrdersByProcessInstanceIds()`，用 `IN (procInstIds)` 一次 SQL 批量加载并转 `Map<String, OaApprovalOrder>`。
2. **补齐「我已审批（已办）」视图**
   - 新增 `GET /api/oa/approvals/done`，通过 Flowable `historyService.createHistoricTaskInstanceQuery().taskAssignee(username).finished().orderByHistoricTaskInstanceEndTime().desc()` 拉取历史办理记录并批量回填单据。
3. **可视化画板 BPMN 2.0 编译器加固（`BpmnXmlGenerator.java`）**
   - **BFS 连通性校验**：从 `startEvent` 出发广度优先遍历，拦截无法到达的孤立节点、无出边的死胡同节点、节点自环连线以及无法抵达 `endEvent` 的无效流程图。
   - **排他网关条件校验**：当 `exclusiveGateway` 存在 ≥ 2 条出边时，禁止出现多条无条件分支（防止运行期 Flowable 抛出 `No outgoing sequence flow`）。
   - **UEL / Spring Bean 注入防护**：对 `aiAudit` 节点的 `delegateExpression` 实施严格白名单（仅允许 `${aiComplianceAuditDelegate}`），阻断恶意构造 SpEL/UEL 表达式调用任意 Bean。
4. **CSV 导出参数补齐**：`GET /api/oa/approvals/export` 同步支持 `bizType`、`status`、`riskLevel`、`keyword` 四维过滤。

### 1.3 P2：企业级 OA 交互体验闭环

- **工作台顶部指标卡**（`GET /api/oa/approvals/stats`）：实时统计「待我审批 / 今日已办 / 高风险待审 / 超 24h 待处理」，支持点击直达筛选。
- **随单附件上传与下载**：复用系统统一文件存储（`StorageFileService` + 魔数校验 + SHA-256），暴露普通员工可用的 `POST /api/oa/approvals/attachments` 与 `GET /api/oa/approvals/attachments/{fileId}/download`，单据 `attachments_json` 持久化附件清单。
- **实时高亮 SVG 流程图**（`GET /api/oa/approvals/{id}/diagram`）：
  - 若单据走自定义画板流程，直接读取 `oa_process_model.graph_json` 坐标；
  - 若单据走内置 BPMN 2.0 XML，动态解析 Flowable `BpmnModel` 并按 BFS 拓扑分层自动排布左右坐标；
  - 结合 `HistoricActivityInstance` 计算 `completedActivityIds`（绿）与 `activeActivityIds`（蓝），在详情抽屉实时高亮流转进度。
- **抄送（CC）、一键催办与驳回重提**：
  - 提交支持多选抄送人（`cc_user_ids`），自动触发 `APPROVAL_CC` 站内通知并开放只读查看权限；
  - 审批中单据支持申请人「一键催办」（`POST /api/oa/approvals/{id}/remind`，带 `@RateLimit` 防刷）；
  - 驳回或撤回单据支持「复制并重新发起」，一键回填原单表单与附件。

---

## 二、动态多模型路由与 API Key 热切换架构

为了让企业管理员/用户在页面中随时切换大模型（DeepSeek / OpenAI / 通义千问 DashScope / 硅基流动 / 本地 Ollama 等所有 OpenAI 兼容协议模型）而无需重启服务：

1. **配置持久化（`ai_llm_provider` 表）**
   - 字段涵盖 `provider_code`、`name`、`base_url`、`api_key`、`chat_model`、`temperature`、`max_tokens`、`is_default`、`enabled`。
   - 前端列表与详情返回自动通过 `MaskingUtil` 对 `api_key` 脱敏（如 `sk-8707****036a`），更新时若前端传空或脱敏占位符则保留原密钥不覆盖。
2. **动态 `ChatClient` 构建（`LlmProviderService.buildChatClient()`）**
   - 基于 Spring AI 1.0.0 的 `OpenAiApi.builder().baseUrl(...).apiKey(...).build()` 与 `OpenAiChatModel.builder()` 按需构建客户端，并支持单次请求级参数覆写（如智能体指定的 `modelName`、`temperature`、`maxTokens`）。
   - 已统一接入四大 AI 业务链路：`RagChatService`（知识库问答）、`DocStudioService`（AI 公文起草与审校）、`AiComplianceAuditService`（OA 合规预审）、`AiWorkflowGeneratorService`（自然语言生成流程图）。
3. **在线连通性探活（`POST /api/llm/providers/{id}/ping`）**
   - 发送极简探活请求，实测返回 `{ ok, latencyMs, reply }`，配完 Key 即可一键验证是否通畅。

---

## 三、Docker 生产与本地部署排坑实录

在真实将项目从 H2 演示模式迁移到 **PostgreSQL 16 (pgvector) + Docker Compose** 过程中，踩过并彻底解决的 5 个典型工程坑：

| 现象 / 报错 | 根因分析 | 最终修复方案 |
| :--- | :--- | :--- |
| **`npm run build` 在 1G/2G 机器报 `JavaScript heap out of memory`（exit 134）** | Node 22 默认将 V8 堆限制为物理内存的 ~25%~50%，且 `vue-tsc -b` 极其吃内存；前后端并发构建直接打爆。 | 1. 服务器开启 2GB Swap；2. `frontend/Dockerfile` 设置 `NODE_OPTIONS="--max-old-space-size=1024"` 并改用 `npx vite build`（TS 类型检查留在本地/CI）；3. 低配服务器串行 `build frontend` → `build backend` → `up -d`。 |
| **`PgVectorStoreAutoConfiguration` 启动报错找不到 `EmbeddingModel`** | 未配置外部 Embedding 服务时设置 `spring.ai.model.embedding=none`，但 `application.yml` 未排除 `PgVectorStoreAutoConfiguration`。 | 在 `backend/src/main/resources/application.yml` 的 `spring.autoconfigure.exclude` 中排除 `PgVectorStoreAutoConfiguration`（此时 `HybridRetriever` 通过 `ObjectProvider<VectorStore>` 自动降级为 PostgreSQL Okapi BM25 + 中文 Bigram 混合检索）。 |
| **`# syntax=docker/dockerfile:1.7` 拉取失败 EOF** | BuildKit 遇到第一行语法声明会尝试直连 `docker.io/docker/dockerfile:1.7`，国内无代理环境直接超时。 | 移除非必需的 `# syntax=docker/dockerfile:1.7` 头，直接使用 BuildKit 内置语法解析器离线构建。 |
| **Alpine 镜像 `apk add` 卡死 10 分钟报错 `I/O error`** | Alpine 默认源 `dl-cdn.alpinelinux.org` 在国内直连丢包严重。 | 在 `backend/Dockerfile` 与 `frontend/Dockerfile` 的 `apk add` 前统一注入 `sed -i 's/dl-cdn.alpinelinux.org/mirrors.aliyun.com/g' /etc/apk/repositories`，下载耗时从 10 分钟降至 6 秒。 |
| **云端 1G 内存与本机高配开发配置冲突** | 直接修改 `docker-compose.prod.yml` 暴露 `5432`/`8080` 会降低云端安全性，且本机无需受 1G 内存挤压。 | 采用 Docker Compose **Override 覆盖模式**：`docker-compose.prod.yml` 保持云端 1G 极简安全参数（不暴露 5432/8080，Backend `UseSerialGC` + `-Xmx384m`）；本机使用 `docker compose -f docker-compose.prod.yml -f docker-compose.local.yml up -d --build` 自动解锁 1.5G JVM 与本地端口映射。 |

---

## 四、面试 / 项目复盘高频追问（可直接套用）

1. **问：你们 OA 审批流里怎么防止水平越权和垂直越权？**
   - 答：分为三层——(1) 详情、时间轴、流程图接口全部收敛到统一的 `canViewOrder()`（公司级角色/申请人/部门经理管辖部门树/抄送人/历史及当前办理人）；(2) 任务办理与转交走 `assertCanOperateTask()`，未认领任务实时查 Flowable `IdentityLinks` 核对 `candidateGroups`，部门经理再叠加递归部门树校验；(3) 自定义流程 BPMN 编译器对 `delegateExpression` 做严格白名单，防止 UEL 表达式注入。
2. **问：自定义流程图部署到 Flowable 后，审批通知怎么知道该发给谁？**
   - 答：早期靠节点名关键字匹配，换成自定义画板后完全不可靠。重构后直接调用 Flowable `taskService.getIdentityLinksForTask(taskId)` 读取当前活跃节点的 `assignee` 或 `CANDIDATE` 候选角色组动态下发站内通知，完全与节点命名解耦。
3. **问：1GB 内存服务器怎么跑 Spring Boot 3 + Flowable 7 + PostgreSQL 16 + Nginx？**
   - 答：实测这套架构在精调后常驻内存仅约 **540~750MB**：JDK 21 开启虚拟线程减少线程栈开销 + `UseSerialGC` + `-Xmx384m -XX:MaxMetaspaceSize=160m`；关闭 Flowable 异步作业轮询；PostgreSQL 调小 `shared_buffers=32MB` 与 `max_connections=25`；宿主机配 2GB Swap 兜底构建与瞬时峰值。
