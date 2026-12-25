# 05 - 二次开发扩展指南与 V4 -> V5 演进路线图

YoosooRAG V4 不仅是一套完整的企业级 RAG + AI-OA 系统，更是一套具备 **JDK 21 虚拟线程、Caffeine 缓存、细粒度 RBAC 权限树、声明式 AOP 安全治理与全链路监控审计** 的标准化企业中台脚手架。本文档分为两部分：
1. **手把手扩展教程**：如何按 V4 规范新增一条 Flowable 审批流，以及如何新增带 RBAC 权限码与 AOP 审计的独立业务模块。
2. **版本演进路线图**：汇总 V4 已落地的全部企业级特性，并规划面向分布式多节点与高精度 RAG 评测的 V5 演进方向。

---

## 一、二次开发规范：5 步新增一条 AI 审批流（示例：用印/法务专项审批流）

系统目前已内置 `EXPENSE`、`LEAVE`、`PURCHASE`、`CONTRACT` 4 套流程。如需新增第 5 套流程（例如 `SEAL_SPECIAL` 或 `BUDGET_ADJUST`），按以下 5 步套用模板即可：

### Step 1：扩展数据库字段与数据字典
1. 在 `sql/init.sql` 与 `schema-h2.sql` 的 `oa_approval_order` 表（或新建扩展表）补充专属字段，同步到 `OaApprovalOrder` 实体与 `SubmitApprovalRequest` DTO。
2. 在「系统管理 -> 数据字典 (`/admin/dicts`)」的 `oa_biz_type` 字典类型下新增对应枚举与标签主题色，前端自动同步展示。

### Step 2：编写 BPMN 2.0 流程文件
在 `backend/src/main/resources/processes/` 新建 `*.bpmn20.xml`：
```xml
<process id="budgetAdjustProcess" name="预算追加审批流（含AI合规预审）" isExecutable="true">
    <startEvent id="startEvent" name="提交预算追加"/>
    <sequenceFlow id="f1" sourceRef="startEvent" targetRef="aiComplianceAuditTask"/>

    <!-- 直接复用已有的 AI 预审 Delegate，零额外样板代码 -->
    <serviceTask id="aiComplianceAuditTask"
                 name="AI 预算合规预审"
                 flowable:delegateExpression="${aiComplianceAuditDelegate}"/>
    <sequenceFlow id="f2" sourceRef="aiComplianceAuditTask" targetRef="deptManagerApproveTask"/>

    <userTask id="deptManagerApproveTask" name="部门经理审批" flowable:candidateGroups="MANAGER,ADMIN"/>
    <!-- 后续排他网关与财务/总监复核节点同 expense-approval.bpmn20.xml -->
</process>
```
> Flowable 会在应用启动时自动检测并部署新 BPMN 文件，并实时体现在 `GET /api/oa/processes` 与服务监控面板中。

### Step 3：注册流程 Key 与 AI 审计策略
1. 在 `OaApprovalService` 的 `resolveProcessKey(String bizType)` 中增加新流程 Key 映射。
2. 在 `AiComplianceAuditService` 中补充该业务类型的检索关键词与规则兜底分支，并在知识库上传对应制度文档。

### Step 4：接入防重提交、AOP 审计与站内通知
* 发起与办理接口继续复用 `@PreventDuplicate(seconds = 3)` 防止重复点击、`@AuditLog(module = "OA", action = "...")` 自动采集 `traceId` 与脱敏入参。
* 在 `RagChatService` 的草稿提取 Prompt 中补充新业务类型说明，即可在 Copilot 中通过自然语言直接抽单。

### Step 5：前端扩展表单选项卡
在 `frontend/src/views/ApprovalView.vue` 的 TDesign 表单选项卡中增加新类型字段并绑定 `GET /api/dicts/oa_biz_type` 字典渲染即可完成闭环。

---

## 二、如何新增一个符合 V4 规范的后台业务模块？

严格遵循脚手架的**“模块自治 + 声明式治理”**结构：

```text
backend/src/main/java/com/yosoo/rag/module/<your_module>/
├── entity/       # MyBatis-Plus 实体，标注 @TableName("biz_xxx")
├── mapper/       # 继承 BaseMapper<T>（启动类 @MapperScan("com.yosoo.rag.module.**.mapper") 自动扫描）
├── dto/          # Request（带 Jakarta Validation 注解）与 VO 响应对象
├── service/      # 事务编排 + 业务校验（抛 BusinessException）+ 必要时接入 Caffeine 缓存
└── controller/   # REST 接口，统一返回 Result<T>，加 @PreAuthorize / @AuditLog / @RateLimit / @PreventDuplicate
```

**V4 前后端联调强制约定**：
1. **权限码接入**：在 `sys_menu` 新增菜单 (`C`) 与按钮 (`F`) 节点（如 `biz:asset:list`、`biz:asset:edit`），在控制器标注 `@PreAuthorize("@ss.hasPerm('biz:asset:edit')")`，并在角色管理页分配给目标角色。
2. **声明式治理**：写接口加 `@AuditLog(module = "...", action = "...")`；防重接口加 `@PreventDuplicate(seconds = 3)`；高成本 AI/导出接口加 `@RateLimit(key = "...", permitsPerMinute = 20)`。
3. **身份零信任**：严禁信任前端传入的 `userId`/`deptId`，一律通过 `SecurityContextHelper.getCurrentUser()` 获取当前主体。
4. **敏感字段脱敏**：涉及密钥、密码或 Token 的字段必须通过 `MaskingUtil.maskSecret(...)` 掩码后返回。

---

## 三、版本演进路线图（V4 已全面达成 -> V5 规划）

### ✅ V4 已全面落地的企业级特性
- [x] **企业级高并发底座**：JDK 21 虚拟线程 + `aiExecutor` / `docIndexExecutor` / `auditLogExecutor` 隔离线程池 + Caffeine 6 大命名缓存 + `TraceIdFilter` / `MdcTaskDecorator` 全链路追踪 + `server.shutdown=graceful` 优雅停机 + HikariCP 精调。
- [x] **声明式安全治理体系**：`@RateLimit`（IP/USER/GLOBAL 限流）、`@PreventDuplicate`（参数 SHA-256 防重）、`@AuditLog`（脱敏入参异步审计）、JWT `jti` 实时吊销、登录失败自动锁定与 `MaskingUtil` 脱敏。
- [x] **7 大系统管理模块**：多级组织架构树、角色与四级数据范围授权、动态菜单/按钮权限树、数据字典、参数与 AI 热配置（含刷新缓存）、多存储配置与文件中心（后缀白名单 + SHA-256）、站内通知中心。
- [x] **5 大监控与审计模块**：在线会话监控与单端/全端强踢、登录日志与 Top 失败 IP 统计、升级版 AOP 操作审计日志、AI 提问与 Token 消耗审计、JVM/CPU/GC/线程/Hikari/Caffeine/Flowable 实时与 10 秒曲线监控。
- [x] **完整业务闭环（17 视图 · 118 接口 · 23 张业务表 · 4 套 BPMN 流程）**：知识库 Chunk Studio & ACL 调试沙箱 -> 多轮 SSE Copilot & Prompt 库 -> AI 公文起草合规审查一键入库 -> 4 大 Flowable 智能审批流。

### 🚀 V5 面向分布式集群与深度 AI 工程的进阶路线图

| 演进方向 | 核心技术方案 | 解决的企业级痛点 |
| :--- | :--- | :--- |
| **1. 分布式共享状态（Redis 切换）** | 将 Caffeine 本地缓存、限流计数器、`PreventDuplicate` 锁与 `sys:session:revoked` 升级为 Redis + Redisson 分布式实现 | 支持多副本水平扩容，消除单机内存状态不一致 |
| **2. 异步文档解析与 OCR 流水线** | 引入 Redis Stream / RabbitMQ 消费解析任务，集成 PaddleOCR / RapidOCR 解析扫描版 PDF 与图片表格 | 彻底解放上传接口等待，支持百页扫描合同高保真入库 |
| **3. Cross-Encoder Rerank 精排与 RAGAS 评测** | 混合检索粗排 Top-20 后接入 BGE-Reranker 精排至 Top-4；内置 RAGAS 评测集自动计算 Faithfulness 与 Recall | 量化切片与 Prompt 调优收益，杜绝检索质量回归 |
| **4. 真实 S3 / OSS SDK 直传与原文高亮预览** | 集成 AWS S3 SDK v2 / MinIO SDK / 阿里云 OSS SDK 实现预签名直传与 PDF.js 对应页码高亮溯源 | 降低后端带宽压力，让财务与法务一键核对红头文件原文 |
| **5. 多租户 SaaS 与企业协同集成** | MyBatis-Plus `TenantLineInnerInterceptor` 多租户隔离 + OIDC/SSO 单点登录 + 钉钉/企微/飞书审批卡片双向回调 | 满足集团多子公司独立部署与移动端秒级审批诉求 |
| **6. Micrometer + Prometheus + Grafana** | 暴露标准 `/actuator/prometheus` 指标并沉淀 Dashboard 模板，对接告警通知（Webhook/邮件） | 实现长周期指标持久化存储与自动化阈值告警 |
