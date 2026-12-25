# 09 - 可配置智能体架构与企业落地 100 问工程方案（V5 实战学习指南）

> 本文档面向希望**吃透企业级 AI + OA 工程落地细节**的开发者与架构师。全文分为三大部分：
> 1. **可配置智能体中心（AI Agent Hub）** 架构设计、数据模型、全链路执行时序与管理接口；
> 2. **企业落地 100 问中已落地的 10 项核心工程加固方案**（含安全、合规、防幻觉、成本管控、前端工程化、打印归档与 AI 可视化流程设计器），逐项给出“业务痛点 -> 设计原理 -> 源码定位 -> 面试/落地要点”；
> 3. **中大型企业进阶改造学习蓝图**（OCR、动态主管与会签、IM SSO 同步、内网私有化大模型、百万级检索与多节点扩容），方便后续演进与技术选型。

---

## 一、可配置智能体中心（AI Agent Hub）架构与源码导读

### 1.1 为什么企业必须做“可配置智能体”而不是写死 System Prompt？

在早期 Demo 阶段，往往在 `RagChatService` 里写死一段全局 `DEFAULT_SYSTEM_PROMPT`。但进入真实企业环境后，这套做法会立刻撞墙：

| 业务诉求 | 写死单一 Prompt 的痛点 | 可配置智能体（Agent Hub）的解法 |
| :--- | :--- | :--- |
| **多部门角色差异** | 财务要严谨核对金额、法务要逐条挑合同漏洞、HR 要温和解释福利，一套 Prompt 无法兼顾。 | 每个智能体独立配置 `system_prompt`、`welcome_message` 与 `temperature`（财务/法务 `0.1`，综合问答 `0.3`）。 |
| **知识边界隔离** | 问“出差补贴标准”却召回了无关的法务合同切片，干扰大模型判断。 | 智能体绑定专属 `category_ids`（知识分类白名单）及独立 `top_k`、`similarity_threshold`。 |
| **零幻觉底线（合规场景）** | 财务审计、法务审查一旦出现大模型自由发挥“编造条款”，会引发严重合规事故。 | 支持按智能体粒度开启 `strict_rag_only = true`：检索无高相关依据时直接触发诚实拒答，绝不盲猜。 |
| **外发隐私合规** | HR/财务提问常夹带员工身份证号、手机号、银行卡号，明文发送公网 LLM 有泄露风险。 | 智能体级开关 `enable_pii_masking = true`，调用外部模型前自动走 `MaskingUtil.maskPii()` 脱敏。 |
| **模型成本与路由** | 简单行政问答用轻量模型即可，复杂合同审查才需要强推理模型。 | 支持按智能体覆写 `model_name`、`max_tokens` 与可见角色范围 `allowed_roles`，实现按需治理与成本核算。 |

---

### 1.2 数据模型设计与 4 个内置企业智能体

智能体元数据持久化在 `ai_agent` 表中（兼容 PostgreSQL 16 与 H2 standalone 模式），核心字段设计如下：

| 字段名 | 类型 | 默认值 | 说明 |
| :--- | :--- | :--- | :--- |
| `id` | `BIGSERIAL / PK` | — | 智能体主键 ID |
| `code` | `VARCHAR(64) UNIQUE` | — | 唯一业务编码（如 `policy_copilot`），用于路由与程序引用 |
| `name` | `VARCHAR(100)` | — | 前端展示名称（如「制度问答助手」） |
| `avatar` / `icon` | `VARCHAR(64)` | — | 图标或视觉标识 |
| `description` | `VARCHAR(500)` | — | 能力简介，展示于智能体切换卡片 |
| `system_prompt` | `TEXT` | — | 专属人设、回答规范与输出格式要求 |
| `welcome_message` | `VARCHAR(500)` | — | 新建会话或切换智能体时的开场白 |
| `model_name` | `VARCHAR(64)` | `NULL` | 可选模型覆写（留空则沿用系统全局配置 `ai.chat.model`） |
| `temperature` | `DECIMAL(3,2)` | `0.30` | 采样温度（`0.0 ~ 1.0`，越低越严谨确定） |
| `max_tokens` | `INT` | `2048` | 单次回答最大输出 Token 限制 |
| `category_ids` | `VARCHAR(255)` | `NULL` | 绑定的知识库分类 ID 列表（逗号分隔，空表示不限分类） |
| `top_k` | `INT` | `5` | 混合检索召回切片数量 |
| `similarity_threshold` | `DECIMAL(4,3)` | `0.250` | 相关性得分阈值，低于此值的切片被过滤 |
| `strict_rag_only` | `BOOLEAN` | `false` | 严格防幻觉开关：`true` 时无合格依据直接拒答 |
| `enable_pii_masking` | `BOOLEAN` | `true` | 发往外部 LLM 前是否自动脱敏手机号/身份证/银行卡 |
| `allowed_roles` | `VARCHAR(255)` | `NULL` | 允许使用该智能体的角色码白名单（如 `FINANCE,ADMIN`，空表示全员可用） |
| `status` | `SMALLINT` | `1` | 启停状态（`1` 启用 / `0` 停用） |
| `usage_count` | `BIGINT` | `0` | 累计调用热度统计 |
| `created_by` / `created_at` / `updated_at` | — | — | 审计字段 |

系统初始化预置了 **4 个开箱即用的企业级智能体**：

| 编码 (`code`) | 名称 | 核心定位与推荐参数特征 |
| :--- | :--- | :--- |
| `policy_copilot` | **企业制度问答助手** | 全员默认助手；覆盖全站已授权制度，`temperature ≈ 0.3`，引用制度标题并支持一键抽取 OA 审批草稿。 |
| `finance_auditor` | **财务合规审计专员** | 绑定财务/报销/采购制度分类；低温度 (`0.1`) + 开启 `strict_rag_only` 与 `enable_pii_masking`，逐项核对金额上限、票据合规与预算红线。 |
| `hr_consultant` | **HR 人事与考勤顾问** | 绑定考勤/休假/薪酬福利制度；解答年假折算、请假审批流与入转调离规范，保护员工隐私脱敏。 |
| `legal_reviewer` | **法务合同审查专家** | 绑定法务与用印规范；低温度 (`0.1`) + 严格拒答，重点识别付款条款、违约责任、管辖权与印章使用风险。 |

---

### 1.3 智能体请求全链路执行时序

当用户在 `RagChatView` 选择某个智能体并发起提问时，后端 `RagChatService` 按严格的安全与治理流水线执行：

```mermaid
sequenceDiagram
    autonumber
    participant UI as 前端 RagChatView
    participant Ctrl as RagChatController
    participant Chat as RagChatService
    participant Quota as AiQueryLogService (配额&审计)
    participant AgentSvc as AiAgentService (ai_agent)
    participant Mask as MaskingUtil
    participant Ret as HybridRetriever (ACL+混合检索)
    participant LLM as DeepSeek / OpenAI 兼容模型

    UI->>Ctrl: POST /api/rag/chat 或 /chat/stream (携带 agentId, question, sessionId)
    Ctrl->>Chat: 进入流式/同步问答入口
    Chat->>Quota: 1. 校验单用户今日 Token 配额 (security.daily_token_quota)
    alt 超出每日配额
        Quota-->>UI: 抛出配额超限业务异常 (携带 TraceId)
    end
    Chat->>AgentSvc: 2. 解析 AiAgent 配置并校验状态与 allowed_roles 权限
    AgentSvc-->>Chat: 返回 Agent (prompt/model/temp/categoryIds/topK/threshold/strictRagOnly/piiMasking)
    opt enablePiiMasking == true
        Chat->>Mask: 3. MaskingUtil.maskPii(question) 脱敏手机号/身份证/银行卡
        Mask-->>Chat: 返回脱敏后的安全文本
    end
    Chat->>Ret: 4. 带用户 ACL + Agent 的 categoryIds / topK / similarityThreshold 执行检索
    Ret-->>Chat: 返回过滤后的合规引用切片 citations
    alt strictRagOnly == true 且 citations 为空
        Chat-->>UI: 5. 触发诚实拒答（不调用外部 LLM，零幻觉且零 Token 消耗）
    else 命中依据或允许通用辅助
        Chat->>LLM: 6. 组装 Agent SystemPrompt + 历史记忆 + 切片上下文，按 Agent model/temperature 调用
        LLM-->>Chat: 返回流式/完整 ChatResponse (含 Metadata.Usage 真实 Token)
        Chat-->>UI: 7. 推送 SSE Token / 返回回答与引用来源
        Chat->>Quota: 8. 异步写入 ai_query_log (真实 prompt/completion/totalTokens)
        Chat->>AgentSvc: 9. 异步原子递增 ai_agent.usage_count (+1)
    end
```

> [!TIP]
> **架构亮点总结**：配额拦截与严格拒答都前置在“调用外部大模型”之前。这意味着**超额请求**和**知识库无依据的严格拒答**都不会产生一分钱的外部 API Token 费用。

---

### 1.4 管理端配置与 REST 接口速查

管理员可通过前端 **`/admin/agents`** 页面（需要 `ai:agent:manage` 或管理员权限）可视化增删改查智能体，实时热生效，无需重启后端服务。

| HTTP 方法 | 路径 | 权限要求 | 用途说明 |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/agents/available` | 登录用户 | 获取当前用户角色可见且处于启用状态的智能体列表（供 `RagChatView` 下拉/卡片切换） |
| `GET` | `/api/agents` | 管理权限 | 分页/全量查询智能体管理台账（含停用状态与 `usageCount` 统计） |
| `GET` | `/api/agents/{id}` | 登录/管理 | 查询单个智能体完整配置详情 |
| `POST` | `/api/agents` | 管理权限 | 新增自定义智能体（校验 `code` 唯一性、`temperature` 与 `similarityThreshold` 合法范围） |
| `PUT` | `/api/agents/{id}` | 管理权限 | 更新智能体 Prompt、绑定分类、阈值、防幻觉开关、PII 脱敏开关与角色白名单 |
| `DELETE` | `/api/agents/{id}` | 管理权限 | 删除非系统内置的自定义智能体（或软停用） |

---

## 二、企业落地 100 问中已落地的 10 项核心工程方案

在企业真实上线评审（安全扫描、等保合规、成本核算、性能压测、运维排障）中，下面 10 项方案直接对应最高频的落地难题。每项均给出**原理说明 + 源码定位**，便于对照源码学习。

### 1. [Q84] 安全防线：收紧 Spring Boot Actuator 暴露面
* **痛点**：很多项目为了方便探活直接配置 `requestMatchers("/actuator/**").permitAll()`，导致 `/actuator/env`、`/actuator/heapdump`、`/actuator/mappings` 裸奔，攻击者可直接拖取内存快照与环境变量密钥。
* **工程方案**：最小权限原则——**匿名仅放行 `/actuator/health`** 供容器健康检查（Docker `HEALTHCHECK` / Nginx / K8s livenessProbe）使用，其余所有 `/actuator/**` 端点一律纳入 JWT 鉴权保护。
* **源码定位**：`backend/src/main/java/com/yosoo/rag/common/security/SecurityConfig.java`（`securityFilterChain` 中的 `requestMatchers` 白名单列表）。

### 2. [Q83] XSS 防御：Markdown 安全渲染与脚本清洗
* **痛点**：RAG 问答结果与知识库预览通常使用 `v-html` 渲染 Markdown。若恶意 PDF/Word 文档中夹带 `<img src=x onerror=alert(document.cookie)>` 或大模型被 Prompt 注入输出 `<script>` 标签，前端直接渲染将触发存储型/反射型 XSS，窃取管理员 `localStorage` 中的 JWT。
* **工程方案**：引入 **`marked` + `DOMPurify`** 组合，统一封装纯函数 `renderSafeMarkdown(content)`：先将 Markdown 编译为 HTML，再经过 `DOMPurify.sanitize(...)` 剥离所有危险标签（`<script>`、`<iframe>`、`<object>`）及内联事件属性（`onerror`、`onload`、`javascript:` 协议）。全站禁止裸调 `marked()` 直接喂给 `v-html`。
* **源码定位**：`frontend/src/utils/markdown.ts`（以及 `RagChatView.vue`、`DocStudioView.vue` 等调用点）。

### 3. [Q24] 数据出境与外发合规：PII 敏感信息自动脱敏
* **痛点**：使用 DeepSeek 等公网 SaaS 大模型时，员工提问或制度内容可能包含 18 位身份证号、11 位手机号或银行卡号，明文外发违反《个人信息保护法》与企业数据安全红线。
* **工程方案**：在 `MaskingUtil` 中基于高精度边界正则（使用负向先行/后行断言 `(?<!\d)` / `(?!\d)` 避免误伤订单号或金额）实现 `maskPii(String text)`：
  * **身份证号**：保留前 6 位地区码与后 4 位校验位，中间 8 位生日打码为 `********`；
  * **银行卡号**：保留前 4 位与后 4 位，中间打码；
  * **手机号**：保留前 3 位与后 4 位，中间 4 位打码为 `****`。
  同时与智能体开关 `enablePiiMasking` 联动，默认开启。
* **源码定位**：`backend/src/main/java/com/yosoo/rag/common/util/MaskingUtil.java`（`CN_ID_CARD`、`BANK_CARD`、`CN_PHONE` 及 `maskPii()` 方法）与 `RagChatService.java`。

### 4. [Q19] 防幻觉底线：智能体级严格拒答与相关性阈值拦截
* **痛点**：大模型天生具有“讨好用户”的倾向，当企业知识库里根本没有某项制度时，模型常会凭通用训练语料编造“公司规定可报销 500 元”。
* **工程方案**：实施**双层防幻觉闸门**：
  1. **检索层阈值过滤**：`HybridRetriever` 结合智能体的 `similarityThreshold`，剔除得分过低的弱相关噪音切片；
  2. **生成层严格拒答 (`strictRagOnly`)**：当智能体开启 `strictRagOnly = true` 且过滤后的 `citations` 为空时，`RagChatService` 直接返回标准化诚实拒答话术（如“当前知识库中未检索到与您问题相关的授权制度依据，为避免误导已拒绝作答，建议补充关键词或联系对应部门确认”），**完全阻断大模型自由发挥**。
* **源码定位**：`RagChatService.java`、`HybridRetriever.java` 与 `ai_agent` 表配置。

### 5. [Q91 & Q92] 成本治理：真实 Token 核算与单用户每日配额熔断
* **痛点**：仅靠字符长度除以 1.6 估算 Token 存在误差；更重要的是，若无配额上限，个别用户写脚本循环提问或反复粘贴长文，一晚就能刷爆公司的大模型 API 账单。
* **工程方案**：
  * **真实 Token 采集（Q91）**：优先从 Spring AI `ChatResponse.getMetadata().getUsage()` 读取模型接口返回的真实 `promptTokens`、`completionTokens` 与 `totalTokens`（仅在 Mock 模式或极少数未返回 `Usage` 的流式帧时回退到字符估算），异步写入 `ai_query_log`；
  * **每日配额熔断（Q92）**：通过系统热配置 `security.daily_token_quota`（`sys_config` 表，支持在 `/settings` 免重启调整）定义单用户单日最大 Token 额度。每次问答前查询当日累计消耗，超额立即熔断拒绝。
* **源码定位**：`backend/src/main/java/com/yosoo/rag/module/monitor/service/AiQueryLogService.java` 与 `RagChatService.java`。

### 6. [Q81] 身份安全：动态强口令复杂度策略
* **痛点**：演示阶段为了方便体验常用 `123456`，但交付客户生产环境时，等保二级/三级强制要求密码长度与字符组合复杂度（大小写字母 + 数字 + 特殊字符）。
* **工程方案**：通过 `sys_config` 热配置项 `security.password_require_complex`（`true`/`false`）动态控制密码校验策略。开启后，用户修改密码（`changePassword`）或管理员创建/重置用户密码时，后端统一执行强口令规则校验，兼顾“本地演示开箱即用”与“生产环境一键合规”。
* **源码定位**：用户与认证模块（`SysUserService` / `AuthService` 读取 `SysConfigService` 的 `security.password_require_complex`）。

### 7. [Q63] 前端越权拦截：动态权限路由守卫 (`meta.perm`)
* **痛点**：仅隐藏左侧菜单是不够的，普通员工直接在浏览器地址栏输入 `/admin/roles` 或 `/monitor/online` 仍可能渲染出管理页壳子（虽然接口会 403，但页面布局和按钮文案已泄露）。
* **工程方案**：在 `frontend/src/router/index.ts` 为所有管理与监控路由标注 `meta: { perm: 'xxx:xxx' }`，并在全局前置守卫 `router.beforeEach` 中结合当前登录用户的权限集合进行校验：
  * 未登录 -> 重定向 `/login`；
  * 路由声明了 `meta.perm` 但当前用户不具备该权限（且非超级管理员通配）-> 弹出无权限提示并阻断导航，安全回退至 `/dashboard`。
  与后端 `@PreAuthorize("@ss.hasPerm('...')")` 形成**前后端双重纵深防御**。
* **源码定位**：`frontend/src/router/index.ts`。

### 8. [Q77] 2C2G 首屏提速：Vite `manualChunks` 拆包 + 全路由懒加载
* **痛点**：企业级后台引入 TDesign、Markdown 渲染器、图标库与图表库后，若全部打进单个 `index.js`，首屏体积常达 2MB+，在 2C2G 小带宽（1~3Mbps）服务器上白屏长达 5~10 秒。
* **工程方案**：
  1. **依赖拆包 (`manualChunks`)**：在 `frontend/vite.config.ts` 的 `build.rollupOptions.output.manualChunks` 中将体积大且变动少的第三方库（如 `tdesign-vue-next`、`vue`/`vue-router`/`pinia`、`marked`/`dompurify`）拆分为独立 vendor chunk，充分利用浏览器长期缓存；
  2. **全路由动态导入**：将 `router/index.ts` 中的静态 `import XxxView` 全部改为 `() => import('@/views/XxxView.vue')`，访问哪个页面才按需拉取对应 JS 分片。
* **源码定位**：`frontend/vite.config.ts`、`frontend/src/router/index.ts`。

### 9. [Q94] 10 秒定位故障：全链路 `TraceId` 透传至前端错误提示
* **痛点**：用户截图反馈“点提交报错了”，运维去翻几万行服务器日志大海捞针，沟通成本极高。
* **工程方案**：后端 `TraceIdFilter` 为每个请求注入 16 位 `X-Trace-Id` 响应头并写入日志 MDC；前端 `request.ts` 响应拦截器在捕获业务异常或 HTTP 4xx/5xx 错误时，自动读取响应头 `x-trace-id`（或响应体中的 `traceId`）拼接至错误提示气泡中（例如：`操作失败 [TraceId: a1b2c3d4e5f67890]`）。运维拿到截图里的 16 位 ID，一条 `grep` 命令 10 秒内即可定位完整堆栈与异步审计记录。
* **源码定位**：`backend/src/main/java/com/yosoo/rag/common/trace/TraceIdFilter.java`、`frontend/src/api/request.ts`。

### 10. [Q45] 财务/审计合规留痕：审批单标准化打印归档
* **痛点**：国内企业财务报销与合同用印往往需要“纸质凭证归档”或“PDF 电子归档”，直接按浏览器 `Ctrl+P` 会把侧边栏、导航条、弹窗遮罩一起打出来，格式错乱。
* **工程方案**：在 `ApprovalView.vue` 审批详情抽屉中提供**「打印归档」**按钮，一键构建干净的标准化打印视图（或借助 `@media print` / 独立打印窗口），完整排版包含：单据编号、申请人/部门、业务表单明细、**AI 合规预审风险等级与审查意见**、以及 **Flowable 全链路审批时间线与签批意见**，支持直接输出纸质单据或另存为 PDF 归档。
* **源码定位**：`frontend/src/views/ApprovalView.vue`。

### 附：可视化流程画板 + DeepSeek AI 自动画图原理速览
除上述 10 项加固外，系统还打通了「**自然语言 -> 可视化流程图 -> 标准 BPMN 2.0 XML -> Flowable 7 热部署**」闭环，其三层协同原理如下：

1. **前端画板层 (`frontend/src/views/WorkflowDesignerView.vue`)**：维护统一的轻量图结构 JSON（`nodes` 含 `startEvent`/`aiAudit`/`userTask`/`exclusiveGateway`/`endEvent` 坐标与属性；`edges` 含 `source`/`target`/`condition` UEL 表达式），支持拖拽节点、连线编辑属性以及一键调用 AI 生成。
2. **AI 架构师层 (`backend/src/main/java/com/yosoo/rag/module/oa/service/AiWorkflowGeneratorService.java`)**：通过强约束 `SYSTEM_PROMPT` 驱动 DeepSeek 将中文业务描述（如“超过 5000 元需要财务复核，AI 高风险直接转管理员”）翻译为带自动排版坐标与合法 Flowable UEL 条件（`${amount > 5000}`、`${aiRiskLevel == 'HIGH'}`）的图 JSON；若 LLM 不可用或处于 Mock 模式，自动降级至 `buildRuleBasedWorkflow` 规则引擎兜底，保证功能永不宕机。
3. **BPMN 编译层 (`backend/src/main/java/com/yosoo/rag/module/oa/service/BpmnXmlGenerator.java`)**：对图 JSON 执行严格合法性校验（节点 ID 正则、必须有起止节点、无悬空连线、XML 属性防注入转义），编译输出标准 OMG BPMN 2.0 XML，交由 Flowable `RepositoryService.createDeployment()` 热部署生效。

---

## 三、面向中大型企业后续进阶改造方案速查（学习蓝图）

当项目从中小企业（50~500 人、单机 2C2G）迈向中大型企业（数千人、多节点高可用、强集成）时，以下 5 个高频架构演进方向可直接作为你的**二次开发指南**与**技术面试答题框架**：

### 1. 扫描件 PDF 与图片 OCR 识别（解决“纯图 PDF 无法提取文本”）
* **当前边界**：Apache Tika 擅长解析文字版 PDF/Word/Excel，但对红头文件扫描件（实质是内嵌图片）提取出的文本为空。
* **推荐架构**：**异步解耦 + 独立 OCR 微服务 / 进程内轻量引擎**
  * **轻量内网方案（Java 原生免 Python）**：引入 **RapidOCR-Java (`io.github.mymonkey:rapidocr-onnx-runtime`)** + Apache PDFBox（将 PDF 每页渲染为 200 DPI `BufferedImage` 后送入 ONNX 推理），单机 CPU 即可跑通中文印刷体识别。
  * **高精度集群方案**：独立部署 **PaddleOCR / PP-StructureV2**（FastAPI + Docker，支持表格结构还原为 Markdown），后端在 `DocumentIndexService` 检测到 Tika 提取字符数 `< 50` 时，自动投递至异步队列（RabbitMQ / Redis Stream / Spring `@Async("docIndexExecutor")`）调用 OCR 服务，并在前端文档列表展示 `OCR_PROCESSING` 状态。

### 2. 动态查找部门直属主管与多级会签（Flowable 进阶编排）
* **当前边界**：当前审批节点通过 `candidateGroups`（如 `MANAGER,ADMIN`）按角色组抢占认领，适合扁平组织；大型集团常要求“精确路由到发起人的直属部门经理”以及“法务 + 财务 + 业务并行会签”。
* **推荐架构**：
  * **动态直属主管**：在 `sys_dept` 表维护 `leader_user_id`，于 Flowable `UserTask` 挂载 **`TaskListener`（事件 `create`）** 或使用表达式 `${deptLeaderResolver.findLeader(initiator)}`：运行时根据流程变量 `initiator` 反查其所属部门主管；若当前部门无主管则沿 `parent_id` 向上递归查找。
  * **并行/串行会签**：在 BPMN 2.0 的 `userTask` 中配置 **`<multiInstanceLoopCharacteristics>`**，传入会签人集合变量 `${countersignUsers}`，通过完成条件 `<completionCondition>` 灵活实现：
    * **全票通过（一票否决）**：`${nrOfCompletedInstances == nrOfInstances || rejectedCount > 0}`
    * **过半数通过**：`${approvedCount / nrOfInstances >= 0.5}`

### 3. 钉钉 / 企业微信 / 飞书 SSO 单点登录与组织架构同步
* **当前边界**：当前采用账号密码 + 本地组织架构树管理。大中型企业普遍已有钉钉/企微/飞书，员工拒绝记忆新密码，且离职后必须同步封禁系统权限。
* **推荐架构**：
  * **免登 / OAuth2 SSO**：集成 `spring-boot-starter-oauth2-client` 或 **JustAuth**，新增 `sys_user_oauth`（`user_id`, `provider`, `union_id`, `open_id`）映射表；前端在登录页增加扫码/免登入口，回调换取 `union_id` 后签发本系统标准含 `jti` 的 JWT，**完全复用现有鉴权与会话踢人体系**。
  * **组织增量同步**：通过定时任务（`@Scheduled` 或 XXL-Job）+ IM 平台事件订阅 Webhook（员工入职、调岗、离职事件），增量同步 `sys_dept` 与 `sys_user`；收到离职事件时自动将 `status` 置为禁用并调用 `OnlineSessionService.revokeByUserId()` 立即踢下线。

### 4. 内网私有化大模型（涉密/内网环境零代码切换）
* **当前边界**：默认通过 OpenAI 兼容协议对接 DeepSeek 云端 API。政务、金融、军工或核心研发内网严禁数据出网。
* **推荐架构**：得益于 Spring AI 标准的 OpenAI 兼容抽象，**无需修改一行 Java 代码**，仅调整 `.env` 即可无缝切换至内网自建推理引擎：
  * **中小规模 / 开发测试（单卡 24G~48G）**：部署 **Ollama**（拉取 `qwen2.5:14b` / `deepseek-r1:14b` + `bge-m3` 向量模型），配置：
    ```env
    AI_BASE_URL=http://<内网推理机地址>:11434/v1
    AI_API_KEY=ollama-local
    AI_CHAT_MODEL=qwen2.5:14b
    ```
  * **高并发生产（多卡 A100/H20/昇腾）**：部署 **vLLM** 或 **SGLang**（支持 Continuous Batching 与 PagedAttention，吞吐量比 Ollama 高 5~10 倍），暴露 OpenAI 兼容 `/v1` 端口，前置 Nginx 做多卡负载均衡，同样零代码对接。

### 5. 百万级切片检索与多节点水平扩容
* **当前边界**：单机模式使用 Caffeine 本地缓存 + PostgreSQL 默认索引，适合数万级切片与单实例部署；当文档切片突破 50 万~数百万、后端扩容至 2~4 个无状态实例时，需消除单机状态与全表向量扫描瓶颈。
* **推荐架构**：
  * **百万级向量检索加速**：为 PostgreSQL `kb_vector_store` 表的 `embedding` 列建立 **`pgvector` HNSW 索引**（如 `CREATE INDEX idx_kb_vec_hnsw ON kb_vector_store USING hnsw (embedding vector_cosine_ops) WITH (m = 16, ef_construction = 64);`），并将高频元数据过滤列（`dept_id`、`category_id`、`acl_scope`）配合局部索引或切换至 **Milvus / Qdrant** 专用向量库；同时在 `HybridRetriever` 后增加 **BGE-Reranker 精排层** 进一步拉高 Top-5 准确率。
  * **多节点无状态化（Redis 替换 Caffeine）**：引入 `spring-boot-starter-data-redis` + **Redisson**，将 `CacheConfig` 切换为 `RedisCacheManager`（解决多节点权限/配置/JWT 吊销黑名单不一致问题），并将 `@RateLimit` 与 `@PreventDuplicate` 的底层存储替换为 Redis Lua 滑动窗口与 `SET NX EX` 分布式锁。
  * **数据库版本演进（Flyway）**：引入 **Flyway (`flyway-core` + `flyway-database-postgresql`)**，将 `sql/init.sql` 拆分为 `V1__init.sql`、`V2__ai_agent.sql` 等增量迁移脚本，彻底解决生产环境手动执行 DDL 易漏、难回滚的问题。

---

## 四、推荐学习路径（如何结合源码高效吸收）

1. **先跑通全链路**：启动系统后，用 `admin` 登录 `/admin/agents` 创建一个开启 `strictRagOnly=true`、`enablePiiMasking=true` 的测试智能体，在 `/chat` 中分别用“包含手机号的制度提问”和“知识库不存在的编造问题”验证脱敏与拒答效果。
2. **再看安全与治理闭环**：在 `/settings` 调小 `security.daily_token_quota` 触发配额拦截，观察前端提示中的 `TraceId`，再到后端日志与 `/monitor/ai-logs` 中用该 `TraceId` 串联排查。
3. **最后深挖扩展点**：结合第三章蓝图，挑选一个你最感兴趣的方向（例如给 `BpmnXmlGenerator` 增加动态主管 `TaskListener`，或在本地用 Ollama 零代码切换私有模型）动手实践一次，即可把这套企业级架构真正内化为自己的工程能力。
