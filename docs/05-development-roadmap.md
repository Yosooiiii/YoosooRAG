# 05 - 二次开发扩展指南与 V3 演进路线图

YoosooRAG V2 不仅是一套完整的企业级 RAG + AI-OA 演示系统，更是一套高内聚、低耦合的 **Spring Boot 3 + Vue 3 (TDesign) 标准化企业脚手架**。本文档分为两部分：
1. **手把手扩展教程**：如何按统一规范新增第 4 条 Flowable 审批流，以及如何新增独立业务管理模块。
2. **版本演进路线图**：汇总 V2 已落地能力，并规划面向高并发多租户场景的 V3 演进方向。

---

## 一、二次开发规范：5 步新增一条 AI 审批流（示例：合同法务审查流）

假设企业需要新增一条 **「合同法务审查流程 (`CONTRACT`)」**——金额超过 50,000 元或 AI 识别到违约金/知识产权风险时，经理审批后强制追加法务/管理员复核。只需按以下 5 步套用模板：

### Step 1：扩展数据库字段（如需专属业务字段）
在 `sql/init.sql` 与 `schema-h2.sql` 的 `oa_approval_order` 表（或新建独立扩展表 `oa_contract_detail`）补充合同字段（如 `counterparty` 对方单位、`contract_no` 合同编号），并同步到 `OaApprovalOrder` 实体类与 `SubmitApprovalRequest` DTO。

### Step 2：编写 BPMN 2.0 流程文件
在 `backend/src/main/resources/processes/` 新建 `contract-approval.bpmn20.xml`：
```xml
<process id="contractApprovalProcess" name="企业合同法务审查流（含AI条款预审）" isExecutable="true">
    <startEvent id="startEvent" name="提交合同审查"/>
    <sequenceFlow id="f1" sourceRef="startEvent" targetRef="aiComplianceAuditTask"/>

    <!-- 直接复用已有的 AI 预审 Delegate，零额外样板代码 -->
    <serviceTask id="aiComplianceAuditTask"
                 name="AI 合同条款风险预审"
                 flowable:delegateExpression="${aiComplianceAuditDelegate}"/>
    <sequenceFlow id="f2" sourceRef="aiComplianceAuditTask" targetRef="deptManagerApproveTask"/>

    <userTask id="deptManagerApproveTask" name="部门经理审批" flowable:candidateGroups="MANAGER,ADMIN"/>
    <sequenceFlow id="f3" sourceRef="deptManagerApproveTask" targetRef="managerGw"/>

    <exclusiveGateway id="managerGw"/>
    <sequenceFlow id="f4" sourceRef="managerGw" targetRef="endRejected">
        <conditionExpression xsi:type="tFormalExpression">${!approved}</conditionExpression>
    </sequenceFlow>
    <sequenceFlow id="f5" sourceRef="managerGw" targetRef="legalApproveTask">
        <conditionExpression xsi:type="tFormalExpression">${approved &amp;&amp; (amount > 50000 || aiRiskLevel == 'HIGH')}</conditionExpression>
    </sequenceFlow>
    <sequenceFlow id="f6" sourceRef="managerGw" targetRef="endApproved">
        <conditionExpression xsi:type="tFormalExpression">${approved &amp;&amp; amount &lt;= 50000 &amp;&amp; aiRiskLevel != 'HIGH'}</conditionExpression>
    </sequenceFlow>

    <userTask id="legalApproveTask" name="法务总监复核" flowable:candidateGroups="ADMIN"/>
    <!-- 后续网关与结束节点同 leave-approval.bpmn20.xml -->
</process>
```
> Flowable 会在应用启动时自动检测并部署新 BPMN 文件，无需手写部署代码。

### Step 3：注册流程 Key 与 AI 审计策略
1. 在 `OaApprovalService` 的 `resolveProcessKey(String bizType)` 中增加映射：
   ```java
   case "CONTRACT" -> "contractApprovalProcess";
   ```
2. 在 `AiComplianceAuditService` 中补充 `CONTRACT` 类型的检索关键词（如“合同 违约金 知识产权 付款条款”）与规则兜底分支，并在知识库上传《企业合同审查规范.md》。

### Step 4：接入审计日志与对话式草稿提取
* 流程提交、办理、撤回自动复用 `AuditLogService.record(user, "OA", ...)` 留痕。
* 在 `RagChatService` 的草稿提取 Prompt 中补充 `CONTRACT` 枚举说明，员工即可直接在 Copilot 里说“帮我发起一份 8 万元的软件外包合同审查”。

### Step 5：前端扩展表单选项卡
在 `frontend/src/views/ApprovalView.vue` 的 TDesign `<t-tabs>` / `<t-radio-group>` 中增加「合同审查 (`CONTRACT`)」表单项与状态标签即可完成闭环。

---

## 二、如何新增一个全新的后台业务模块？（例如：资产管理 / 公告中心）

严格遵循脚手架的**“模块自治四层结构”**：

```text
backend/src/main/java/com/yosoo/rag/module/<your_module>/
├── entity/       # MyBatis-Plus 实体，标注 @TableName("biz_xxx")
├── mapper/       # 继承 BaseMapper<T>（启动类 @MapperScan("com.yosoo.rag.module.**.mapper") 自动扫描）
├── dto/          # Request（带 Jakarta Validation 注解）与 VO 响应对象
├── service/      # 事务编排 + 业务校验（抛 BusinessException）+ AuditLogService 记录
└── controller/   # REST 接口，统一返回 Result<T>，加 @Tag/@Operation 生成 OpenAPI 文档
```

**前后端联调强制约定**：
1. 控制器中严禁直接相信前端传入的 `userId`/`deptId`，一律通过 `SecurityContextHelper.getCurrentUser()` 获取当前登录主体。
2. 管理员专属接口必须加 `@PreAuthorize("hasRole('ADMIN')")` 或在 Service 显式校验 `user.isAdmin()`。
3. 前端页面位于 `frontend/src/views/`，在 `frontend/src/router/index.ts` 注册路由（通过 `meta.roles` 控制菜单可见性），统一使用 `tdesign-vue-next` 组件与 `src/styles/tokens.css` 语义化色板。

---

## 三、版本演进路线图（V2 已达成 -> V3 规划）

### ✅ V2 已全面落地的企业级特性
- [x] **6 大核心工作台模块**：数据总览、知识库与 Chunk Studio、多轮 SSE 智能问答 Copilot、多流程 AI-OA 审批中心、系统与组织管理、安全审计日志与个人中心。
- [x] **高精度混合检索引擎**：句子感知 `TextChunker` + 显式 `kb_chunk` CRUD / Re-index + `AclFilterBuilder` 物理隔离 + Okapi BM25（中文 Bigram）& 可选 PgVector RRF 融合（原生适配 DeepSeek Chat API）。
- [x] **SSE JSON Token 流式帧协议 + 对话式 OA 草稿提取**：无损还原 Markdown 排版，自然语言一键带入审批单。
- [x] **3 条 Flowable 7 BPMN 审批流**：差旅报销、员工请假、设备采购全接入 `AiComplianceAuditDelegate`、`HistoryService` 时间线、撤回与转办。
- [x] **运行时动态配置中心 (`sys_config`)**：热更新 RAG Top-K、切片参数、AI System Prompt 与差旅风控阈值。
- [x] **双轨生产部署套件**：2C2G 阿里云 ECS 精调 Docker 套件 + Vercel/Neon/Hugging Face Spaces 零成本云端方案。

### 🚀 V3 面向大规模生产的进阶路线图

| 演进方向 | 核心技术方案 | 解决的企业级痛点 |
| :--- | :--- | :--- |
| **1. 异步文档解析队列** | Spring `@Async` + RabbitMQ / Redis Stream，配合前端轮询或 WebSocket 进度推送 | 避免上传 50MB 扫描版大 PDF 时阻塞 HTTP 工作线程 |
| **2. Cross-Encoder Rerank 精排** | 检索粗排 Top-20 后调用 BGE-Reranker-v2-m3（硅基流动 / 本地 ONNX）精排至 Top-4 | 显著提升复杂多条款跨段制度问答的 Top-1 命中率 |
| **3. 原始文件对象存储与高亮溯源** | 接入 MinIO / 阿里云 OSS 存储原始 PDF，引用卡片点击直达原文档对应页码预览 | 让财务与法务人员一键核对红头文件原文印章 |
| **4. 多租户 SaaS 与外部协同集成** | MyBatis-Plus `TenantLineInnerInterceptor` 多租户隔离 + 钉钉/企业微信待办卡片推送 + OAuth2/OIDC 单点登录 | 支持集团子公司隔离部署与移动端审批消息秒达 |
| **5. 可观测性与 RAG 评测体系** | Micrometer + Prometheus + Grafana 监控 JVM/Token 消耗；引入 RAGAS 自动化评测集（Faithfulness / Context Recall） | 量化每次调整切片或 Prompt 后的准确率收益，防止回归退化 |
