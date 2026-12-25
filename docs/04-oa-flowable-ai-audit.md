# 04 - Flowable 7 多流程审批引擎与 AI 合规预审联动详解

YoosooRAG V2 最大的工程差异化在于：**AI 不再是游离于业务之外的聊天框，而是直接嵌入 Flowable 7 BPMN 2.0 流程中的自动化风控节点（`ServiceTask`），并将评估结果写回流程变量，实时决定下游审批路由**。

V2 版本已全面升级为 **3 套企业级 BPMN 2.0 审批流**，并补齐了 **Flowable 历史轨迹时间线 (`HistoryService`)**、**发起人撤回 (Withdraw)**、**审批人转办 (Transfer)** 以及 **`sys_config` 动态规则兜底引擎**。

---

## 一、三大企业级 BPMN 2.0 流程全景

所有流程定义文件位于 `backend/src/main/resources/processes/`，Spring Boot 启动时由 Flowable 自动扫描部署（`flowable.process-definition-location-prefix: classpath*:/processes/`）：

| 业务类型 (`bizType`) | BPMN 文件 | Process Key | AI 预审节点 | 动态网关分流条件 | 参与审批角色 (`candidateGroups`) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **差旅/费用报销** (`EXPENSE`) | `expense-approval.bpmn20.xml` | `expenseApprovalProcess` | `${aiComplianceAuditDelegate}` | `approved && (amount > 5000 \|\| aiRiskLevel == 'HIGH')` -> 追加财务复核 | 经理 (`MANAGER,ADMIN`) -> 财务 (`FINANCE,ADMIN`) |
| **员工请假** (`LEAVE`) | `leave-approval.bpmn20.xml` | `leaveApprovalProcess` | `${aiComplianceAuditDelegate}` | `approved && (days > 3 \|\| aiRiskLevel == 'HIGH')` -> 追加总监复核 | 经理 (`MANAGER,ADMIN`) -> 总监 (`ADMIN`) |
| **设备/物料采购** (`PURCHASE`) | `purchase-approval.bpmn20.xml` | `purchaseApprovalProcess` | `${aiComplianceAuditDelegate}` | 经理同意后**强制进入财务预算复核**（AI 评估比价与招采风险） | 经理 (`MANAGER,ADMIN`) -> 财务 (`FINANCE,ADMIN`) |

### 1. 差旅与费用报销审批流 (`expenseApprovalProcess`)
```mermaid
flowchart LR
    S((提交报销单)) --> AI["ServiceTask\nAI 制度合规预审"]
    AI --> M["UserTask\n部门经理审批\n(MANAGER,ADMIN)"]
    M --> GW1{"经理审批结果"}
    GW1 -->|"!approved"| R((审批驳回))
    GW1 -->|"approved && (amount>5000 || aiRiskLevel=='HIGH')"| F["UserTask\n财务部合规复核\n(FINANCE,ADMIN)"]
    GW1 -->|"approved && amount<=5000 && aiRiskLevel!='HIGH'"| A((审批通过))
    F --> GW2{"财务复核结果"}
    GW2 -->|"approved"| A
    GW2 -->|"!approved"| R
```

### 2. 员工请假审批流 (`leaveApprovalProcess`)
```mermaid
flowchart LR
    S((发起请假)) --> AI["ServiceTask\nAI 考勤制度预审"]
    AI --> M["UserTask\n部门经理审批\n(MANAGER,ADMIN)"]
    M --> GW1{"经理决定"}
    GW1 -->|"!approved"| R((审批驳回))
    GW1 -->|"approved && (days>3 || aiRiskLevel=='HIGH')"| D["UserTask\n综合管理部总监复核\n(ADMIN)"]
    GW1 -->|"approved && days<=3 && aiRiskLevel!='HIGH'"| A((审批通过))
    D --> GW2{"总监决定"}
    GW2 -->|"approved"| A
    GW2 -->|"!approved"| R
```

### 3. 设备与物料采购审批流 (`purchaseApprovalProcess`)
```mermaid
flowchart LR
    S((发起采购)) --> AI["ServiceTask\nAI 采购制度预审"]
    AI --> M["UserTask\n部门经理审批\n(MANAGER,ADMIN)"]
    M --> GW1{"经理决定"}
    GW1 -->|"!approved"| R((审批驳回))
    GW1 -->|"approved"| F["UserTask\n财务部预算复核\n(FINANCE,ADMIN)"]
    F --> GW2{"财务决定"}
    GW2 -->|"approved"| A((审批通过))
    GW2 -->|"!approved"| R
```

---

## 二、`AiComplianceAuditDelegate` 联动机制与双保险风控架构

### 1. Flowable `ServiceTask` 执行时序
当员工提交审批单调用 `OaApprovalService.submitOrder(...)` 时，事务内按以下顺序执行：

```mermaid
sequenceDiagram
    participant User as 员工前端
    participant OA as OaApprovalService
    participant Engine as Flowable RuntimeService
    participant Delegate as AiComplianceAuditDelegate
    participant Audit as AiComplianceAuditService
    participant RAG as HybridRetriever / SysConfig
    participant LLM as DeepSeek ChatClient

    User->>OA: POST /api/oa/approvals
    OA->>OA: 写入 oa_approval_order (status=PENDING)
    OA->>Engine: startProcessInstanceByKey(processKey, vars)
    Engine->>Delegate: 自动回调 execute(DelegateExecution)
    Delegate->>Audit: auditOrder(order)
    Audit->>RAG: 按 bizType 检索对应企业制度切片 + 读取 sys_config 阈值
    alt 真实 AI 模式 (AI_MOCK_ENABLED=false)
        Audit->>LLM: Prompt(制度原文 + 单据字段) -> .entity(ComplianceAuditResult.class)
        LLM-->>Audit: 结构化 JSON {riskLevel, summary, matchedRule, suggestion}
    else Mock 模式或大模型异常降级
        Audit->>Audit: 执行 SysConfig 动态规则引擎兜底评估
    end
    Audit-->>Delegate: ComplianceAuditResult
    Delegate->>OA: 回写 ai_risk_level / summary / matched_rule / suggestion
    Delegate->>Engine: execution.setVariable("aiRiskLevel", riskLevel)
    Engine-->>OA: 流程停留在 deptManagerApproveTask
    OA-->>User: 返回含 AI 预审结果的完整单据
```

### 2. DeepSeek Structured Output + `SysConfig` 热配置规则兜底
为了确保企业核心 OA 流程既智能又**永不因外部大模型超时而卡死**，`AiComplianceAuditService` 采用双层保障设计：

1. **主引擎（RAG + DeepSeek Structured Output）**：
   * 根据单据的 `bizType`（`EXPENSE` / `LEAVE` / `PURCHASE`）定向构造查询词，调用 `HybridRetriever` 检索最新生效的企业制度条款。
   * 使用 Spring AI `.entity(ComplianceAuditResult.class)` 强制大模型返回严格符合 Schema 的结构化对象：`riskLevel`（`LOW`/`MEDIUM`/`HIGH`）、`summary`、`matchedRule`、`suggestion`。
   * 审查结果持久化到 `oa_approval_order`，后续经理、财务、总监打开待办时直接从数据库秒级读取风控卡片，**不重复消耗 Token**。

2. **容错兜底引擎（`SysConfig` 实时动态阈值）**：
   当处于 Mock 演示模式、网络抖动或 LLM API 限流时，无缝降级为内置规则引擎，且**关键阈值全部实时读取自 `sys_config` 表**（管理员在系统配置页修改后立即生效，无需重启）：
   * **差旅报销 (`EXPENSE`)**：
     * 读取 `policy.large_amount_threshold`（默认 `5000`）：超额直接标记 `HIGH`；
     * 读取 `policy.tier1_hotel_limit`（默认 `600`，北上广深）、`policy.tier2_hotel_limit`（默认 `500`，青岛/济南/杭州/南京）、`policy.tier3_hotel_limit`（默认 `350`，其他地级市）：计算日均费用 `amount / days`，超标即标 `HIGH` 并驱动网关强制追加财务复核！
   * **员工请假 (`LEAVE`)**：
     * 连续请假 `days > 3` 提示追加综合管理部总监复核；
     * 病假 `leaveType == 'SICK'` 且 `days > 2` 时检查事由是否注明“二级以上医院诊断证明”，缺失则标 `HIGH` 预警。
   * **设备采购 (`PURCHASE`)**：
     * 单笔预算 `> 10000` 元提示须走正式招采合同评审（`HIGH`）；
     * 单笔预算 `> 3000` 元检查事由/规格是否包含两家以上供应商比价说明，缺失则标 `MEDIUM`/`HIGH` 预警。

---

## 三、全生命周期流程操作：时间线、撤回与转办

### 1. Flowable `HistoryService` 审批轨迹时间线 (`ProcessTimelineVO`)
前端查看任意审批单详情时，后端综合查询 Flowable `historyService.createHistoricActivityInstanceQuery()` 与 `taskService.getProcessInstanceComments()`，过滤掉无意义的连线与网关，按开始时间排序组装出清晰的节点时间线：

```json
[
  {
    "activityId": "aiComplianceAuditTask",
    "activityName": "AI 制度合规预审",
    "activityType": "serviceTask",
    "assignee": "AI合规审计引擎",
    "comment": "风险等级: HIGH — 出差城市青岛日均 680 元超出 500 元上限",
    "startTime": "2026-04-18T10:00:01Z",
    "endTime": "2026-04-18T10:00:03Z",
    "durationMs": 2140,
    "status": "COMPLETED"
  },
  {
    "activityId": "deptManagerApproveTask",
    "activityName": "部门经理审批",
    "activityType": "userTask",
    "assignee": "manager",
    "comment": "张经理: 展会期间酒店涨价属实，请财务复核",
    "status": "COMPLETED"
  },
  {
    "activityId": "financeApproveTask",
    "activityName": "财务部合规复核",
    "activityType": "userTask",
    "assignee": null,
    "status": "ACTIVE"
  }
]
```

### 2. 发起人撤回 (Withdraw)
* **权限校验**：仅单据发起人本人（或 `ADMIN`）且单据状态为 `PENDING` 时允许撤回。
* **引擎动作**：调用 `runtimeService.deleteProcessInstance(processInstanceId, "申请人主动撤回")`，将 `oa_approval_order.status` 更新为 `WITHDRAWN`、`current_node` 置为“已撤回”，并写入 `sys_audit_log`。

### 3. 审批人转办 (Transfer)
* **业务场景**：部门经理出差或存在利益回避，需要将待办任务移交给其他审批人（或管理员）代办。
* **引擎动作**：接收 `TransferTaskRequest`（目标账号 `targetUsername` 与转办原因 `comment`），写入 Flowable 任务评论 `taskService.addComment(...)`，调用 `taskService.setAssignee(taskId, targetUsername)`（并同步维护候选权限），保留原流程上下文与全部历史审批记录不丢失，同时记入 `sys_audit_log`。

---

## 四、三大经典验证场景（答辩 / 演示脚本）

| 场景 | 操作步骤 | 预期现象（亮点展示） |
| :--- | :--- | :--- |
| **场景 1：小额超标自动触发财务加签** | `employee` 提交“青岛出差 1 晚，报销 680 元” | AI 预审瞬间标红 `HIGH`（超青岛 500/晚上限）-> `manager` 点同意 -> **虽未超 5000 元，但因 `aiRiskLevel=='HIGH'` 自动流转给 `finance` 复核**！ |
| **场景 2：合规报销绿色直通** | `employee` 提交“青岛出差 1 晚，报销 420 元” | AI 预审标绿 `LOW` -> `manager` 点同意 -> **直接跳过财务节点，瞬间 `APPROVED`**！ |
| **场景 3：热改阈值实时生效** | `admin` 在系统配置把 `policy.tier2_hotel_limit` 从 `500` 调为 `700` -> 再提交青岛 680 元报销单 | 无需重启后端，新单据自动按 700 元标准评估为 `LOW` 风险！ |
