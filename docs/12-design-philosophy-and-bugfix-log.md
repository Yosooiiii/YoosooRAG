# 12 - 系统整体设计思想、上下文工程与全量 Bug 排查复盘台账

> 本文档沉淀 **YoosooRAG（YosooProject）** 从最初骨架一路迭代到完整企业级 AI + OA 平台的**整体架构设计思想**，以及开发、联调、部署与验收过程中真实遇到的**全部典型问题与 Bug 复盘**，适合系统复盘、二次开发与技术面试准备。

---

## 一、系统整体设计思想（6 大核心工程理念）

### 1. 业务闭环导向：不止做“聊天框”，而是做“知识 → 决策 → 审批 → 审计”闭环
很多 AI 项目停留在“上传文档 + 聊天问答”的玩具阶段，企业很难真正用起来。本系统围绕企业日常最高频的 4 个动作打通完整闭环：
- **制度沉淀（Knowledge + OCR）**：支持 Word/PDF/Markdown 及**盖章红头扫描件 PDF/图片**自动入库、切片调优与生命周期管理（生效/废止/到期预警）。
- **合规问答（RAG + Agent Hub）**：按组织部门与角色做物理级 ACL 过滤，支持管理员自由配置财务/HR/法务等专属智能体与热切换大模型供应商。
- **辅助生产（Doc Studio）**：由财务、人事、管理员基于企业现行制度一键起草公文/制度，支持多轮对话式按需修订、合规冲突审查，并一键发布回知识库或转发起 OA 审批。
- **流程执行与治理（Flowable 7 OA + System Governance）**：可视化画板 + 自然语言 AI 画流程，提交自动触发 AI 合规预审并按风险路由审批，全程落入操作审计、登录日志、AI Token 审计与在线会话台账。

### 2. 纵深防御的 RBAC 权限体系（界面、路由、接口、数据四层对齐）
企业系统的权限绝不能只靠“前端隐藏按钮”，也不能“前端把菜单放出来、点进去再报无权访问”：
- **第一层（导航与搜索零泄漏）**：[MainLayout.vue](file:///d:/Code/YosooProject/frontend/src/layout/MainLayout.vue) 侧边栏菜单项、空分组标题与 `Ctrl+K` 快捷命令面板严格按 `authStore.hasPerm(...)` 动态显隐，用户看不到无权菜单。
- **第二层（前端路由守卫）**：[router/index.ts](file:///d:/Code/YosooProject/frontend/src/router/index.ts) 为受控页面配置 `meta.perm`，拦截手动输入 URL 访问。
- **第三层（后端接口方法级鉴权）**：所有管理与业务敏感接口通过 `@PreAuthorize("@ss.hasPerm('...')")` 强制校验（如 `DocStudioController` 类级限定 `doc:studio:use`、`LlmProviderController` 限定 `sys:config:list/edit`）。
- **第四层（对象级数据权限防 IDOR）**：OA 详情/时间轴/流程图统一走 `canViewOrder()`，任务办理与转交走 `assertCanOperateTask()` 校验 Flowable `IdentityLinks` 与递归部门树；RAG 检索在召回阶段直接按角色与部门过滤切片。

**当前 5 类内置角色职责边界（最小权限原则）**：
| 角色 | 业务定位 | 独有/关键权限边界 |
| :--- | :--- | :--- |
| **超级管理员 (`ADMIN`)** | 系统与运维治理 | 全局权限：角色/菜单/字典/智能体/存储、**参数与 AI 配置**、**系统监控全模块**、流程画板 |
| **人事专员 (`HR`)** | 组织与制度管理 | **用户与部门管理**、**AI 公文与合规**、制度上传、个人账号设置 |
| **财务复核 (`FINANCE`)** | 资金风控与核算 | **用户与部门管理**、**AI 公文与合规**、大额/高风险 OA 复核、个人账号设置 |
| **部门经理 (`MANAGER`)** | 部门业务审批 | 本部门及子部门 OA 待办审批与批量办理、部门知识上传、个人账号设置（不含系统管理与监控） |
| **普通员工 (`EMPLOYEE`)** | 日常业务协同 | 工作台、知识库查阅、AI 制度问答、发起 OA 审批与催办、**个人账号设置（`/account`）** |

### 3. 企业级 AI 落地三原则：可控、可换、防幻觉但不呆板
- **大模型供应商解耦**：通过 `ai_llm_provider` + `LlmProviderService.buildChatClient()`，在运行期动态构造 Spring AI 1.0 `OpenAiChatModel`，支持 DeepSeek / 硅基流动 / 阿里云百炼 / 本地 Ollama 免重启切换，密钥脱敏存储并支持一键 Ping 探活。
- **制度优先 + AI 增强分层作答**：在 [RagChatService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/rag/service/RagChatService.java) 中提供「AI 增强」与「严格制度」双模式开关——严谨审计场景开启严格模式（无原文即拒答）；日常咨询开启增强模式，先严格忠于切片输出「企业制度依据」，再补充「AI 实操建议与优化」，未命中内部制度时坦诚说明并给出通用法规/职场参考，兼顾零幻觉底线与实用体验。
- **检索前同义词增强**：在进入混合检索前自动扩展高频企业口语同义词（如“住酒店”→“差旅 住宿费 标准 上限”，“放假/春节”→“法定节假日 放假 调休 通知”），零额外 LLM 延迟显著提升召回率。

### 4. 上下文工程（Context Engineering）：精准控制 Token 预算
大模型多轮交互最容易犯的错，是把每一轮的历史全文无脑拼进 Prompt，导致 Token 爆炸、延迟飙升、模型遗忘最新要求。
- **公文多轮修订策略**（[DocStudioService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/docstudio/service/DocStudioService.java) `reviseDraft`）：
  - **正文只发 1 份**：永远只发送当前最新版正文（上限裁剪 12,000 字符）；
  - **历史只发摘要**：`history` 仅保留最近 6 轮的 `{ instruction, summary }`（每条限 160 字），既保持修改连贯性，又把上下文体积压缩 80% 以上；
  - **输出结构防崩溃**：使用 `===SUMMARY===` / `===CONTENT===` 分隔协议替代易被 Markdown 反引号破坏的 JSON 包裹，前端配套 10 步本地撤销栈（一键回退上一版）。

### 5. 非结构化文档双段解析流水线（面向国内红头扫描件）
国内企业大量红头通知、盖章合同是纯图片扫描件 PDF，传统文本解析器会直接报错。系统采用 **三层递进解析**：
1. 纯文本 / Markdown：直接 UTF-8 读取；
2. 标准 Office / 文字型 PDF：Apache Tika 提取；
3. **扫描件 PDF / 直接上传图片**：当 PDF 文字层为空或不足 20 字符，或上传 PNG/JPG/WEBP 图片时，自动触发 [DocumentOcrService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/rag/pipeline/DocumentOcrService.java) —— 先由容器内置 `pdftoppm`（220 DPI，最多 15 页）+ `Tesseract 5.5 (chi_sim+eng)` 离线提取原始文字，再送 **DeepSeek** 按低温度（`0.1`）执行红章噪点清理、错别字校对与规范 Markdown 排版，最后切分入库。

### 6. 统一交互与低成本可部署架构
- **交互规范**：全站所有 **表单填写类操作（21 处）** 统一采用**屏幕居中模态弹窗（`t-dialog` `placement="center"`）+ 内部滚动（`.ys-dialog-scroll`）**，填写视野更专注；而**只读详情对照类**（审批详情、日志详情、通知中心、切片/引用预览）保留右侧抽屉，方便对照主表浏览；个人资料与改密独立为全员可见菜单 `/account`。
- **双轨 Docker 编排**：`docker-compose.prod.yml` 保持云端 1G 极简安全基线（SerialGC + `-Xmx384m` + Postgres 160M，不暴露 5432/8080）；本机通过 `docker-compose.local.yml` 覆盖解锁 1.5G JVM 与本地端口（80 / 8080 / 5432），同一套代码兼顾低配云机与本地高配开发。

---

## 二、全量典型问题与 Bug 排查复盘台账

### 2.1 文档解析与 AI 能力相关

| 编号 | 现象 / 问题 | 根因分析 | 修复方案 | 关键文件 |
| :--- | :--- | :--- | :--- | :--- |
| **BUG-01** | 上传红头盖章 PDF 提示「未能从文件中提取到有效文本内容」 | 扫描件 PDF 只有图片、没有内嵌文字层，Apache Tika 返回空串 | 后端容器内置 `poppler-utils` + `tesseract-ocr` + `chi_sim`；文字层 < 20 字时自动走本地 OCR + DeepSeek 校对排版，并支持直接上传图片 | `DocumentOcrService.java`、`KnowledgeDocService.java`、`backend/Dockerfile` |
| **BUG-02** | 容器内执行 `tesseract -l chi_sim+eng` 可能因缺少英文包报错 | Alpine 仅安装 `tesseract-ocr-data-chi_sim` 时 `/usr/share/tessdata/` 下没有 `eng.traineddata` | `backend/Dockerfile` 补充安装 `tesseract-ocr-data-eng`，代码里增加文件存在性探测自动降级 `chi_sim` | `backend/Dockerfile`、`DocumentOcrService.java` |
| **BUG-03** | AI 公文生成后无法继续按需迭代修改，容易丢上下文或 Token 爆掉 | 原版公文台仅支持一次性生成和手工编辑 | 新增 `POST /api/doc-studio/revise`，采用「1 份最新正文 + 最近 6 轮修订摘要」上下文策略，前端增加快捷修订栏与 10 步撤销栈 | `DocStudioService.java`、`DocStudioController.java`、`DocStudioView.vue` |
| **BUG-04** | AI 制度问答过于死板，未命中切片或询问实操模板时体验差 | 默认 Prompt 偏保守且缺少口语同义词扩展与模式切换 | 增加「制度优先 + AI 增强」与「严格制度」前端切换开关，升级分层 Prompt 与 5 大业务域同义词检索扩展 | `RagChatService.java`、`RagChatRequest.java`、`RagChatView.vue` |

### 2.2 权限、安全与 OA 审批相关

| 编号 | 现象 / 问题 | 根因分析 | 修复方案 | 关键文件 |
| :--- | :--- | :--- | :--- | :--- |
| **BUG-05** | 无权限菜单仍展示在侧边栏，点击后才提示“当前账号无权访问该页面” | `MainLayout.vue` 中 18 个菜单项未绑定 `v-if="authStore.hasPerm(...)"`，`Ctrl+K` 也未按权限过滤 | 侧边栏所有受控菜单、分组标题与 `Ctrl+K` 全部按 `hasPerm` 严格过滤显隐，路由守卫补齐 `/doc-studio` 与 `/oa/designer` | `MainLayout.vue`、`router/index.ts` |
| **BUG-06** | 角色职责边界不够清晰（员工能看公文/配置、经理能看监控、人事/财务无法管人） | 初始化 `sys_role_menu` 权限分配过于宽松，缺少独立 `HR` 角色与个人账号设置页 | 新增 `HR` 角色与 `hr` / `employee2` 账号；收敛 `AI 公文`（财/人/管）、`用户部门`（管/人/财）、`参数配置与系统监控`（仅管）；新增全员可见 `/account` 账号设置菜单 | `sql/init.sql`、`data-h2.sql`、`DocStudioController.java`、`AccountSettingsView.vue` |
| **BUG-07** | 人事/财务进入「用户与部门」页时调用 `/admin/roles` 触发 403 | `OrgAdminView.vue` 挂载时无条件拉取角色列表接口（需 `sys:role:list`） | `loadRoles()` 增加 `authStore.hasPerm('sys:role:list')` 前置判断，并在 `defaultRoles` 补齐 `HR` 角色 | `OrgAdminView.vue` |
| **BUG-08** | OA 时间轴越权、任务未校验候选组、非管理员转交下拉框为空 | `getTimeline` 未校验单据权限；`completeTask/transferTask` 未校验 `IdentityLinks`；转交前端调 `/admin/users` | 统一接入 `canViewOrder()` 与 `assertCanOperateTask()`；新增全员可用精简接口 `/api/oa/approvals/transfer-candidates` | `OaApprovalService.java`、`OaApprovalController.java`、`ApprovalView.vue` |
| **BUG-09** | 自定义流程图节点收不到通知、待办 N+1 查询、画板缺少防注入校验 | 通知角色硬编码；循环逐条查单据；`BpmnXmlGenerator` 未做连通性与委托白名单校验 | 读取 Flowable `IdentityLinks` 动态发通知；改为 `IN` 批量查单；增加 BFS 连通性检查与 `delegateExpression` 白名单 | `OaApprovalService.java`、`BpmnXmlGenerator.java` |

### 2.3 UI 交互与 Docker 部署相关

| 编号 | 现象 / 问题 | 根因分析 | 修复方案 | 关键文件 |
| :--- | :--- | :--- | :--- | :--- |
| **BUG-10** | 所有填写表单均在右侧抽屉弹出，宽表单填写体验偏窄 | 早期页面统一使用 `t-drawer` 承载新建/编辑表单 | 将全站 12 个页面共 21 处表单抽屉统一改为居中 `t-dialog`（`placement="center"`）+ `.ys-dialog-scroll` | `tokens.css`、12 个业务 `.vue` 视图 |
| **BUG-11** | 1G/2G 服务器 `docker compose up --build` 报 Node 堆内存 OOM（exit 134） | Node 默认限制 V8 堆为物理内存 25%~50%，`vue-tsc` + Maven 并发编译打爆内存 | 开启 2GB Swap、`frontend/Dockerfile` 设 `NODE_OPTIONS` 并改 `npx vite build`、`backend/Dockerfile` 设 `MAVEN_OPTS`，改为串行构建 | `frontend/Dockerfile`、`backend/Dockerfile`、`deploy-aliyun.sh` |
| **BUG-12** | 真实 PostgreSQL 启动报 `PgVectorStoreAutoConfiguration` 找不到 `EmbeddingModel` | 未配置外部 Embedding（`embedding=none`）但 `application.yml` 未排除 PgVector 自动装配 | 在 `application.yml` 的 `spring.autoconfigure.exclude` 排除 `PgVectorStoreAutoConfiguration`，自动降级为 PostgreSQL BM25 + 中文 Bigram 混合检索 | `application.yml` |
| **BUG-13** | 国内 Docker 构建卡死在 `# syntax=docker/dockerfile:1.7` 或 Alpine `apk add` | BuildKit 语法头与 Alpine 默认源 `dl-cdn.alpinelinux.org` 在国内直连超时 | 移除非必需 syntax 头，Alpine 源统一替换为 `mirrors.aliyun.com`，镜像拉取走国内加速源 | `backend/Dockerfile`、`frontend/Dockerfile` |
| **BUG-14** | H2 `MODE=PostgreSQL` 与 Flowable 冲突、Spring 异步代理报错 | Flowable 建表不兼容 H2 PG 兼容模式；JDK 动态代理无法注入具体 Service 类 | 移除 H2 `MODE=PostgreSQL`；`AsyncConfig` 与 `CacheConfig` 显式开启 `proxyTargetClass = true` 并声明虚拟线程 `applicationTaskExecutor` | `application-standalone.yml`、`AsyncConfig.java`、`CacheConfig.java` |
