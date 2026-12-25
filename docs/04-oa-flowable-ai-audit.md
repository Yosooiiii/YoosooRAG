# 04 - Flowable 7 四大审批流、批量办理与 AI 合规预审联动详解（V3）

YoosooRAG V3 将 Flowable 7 工作流引擎与企业 RAG 深度融合：AI 作为 BPMN 2.0 中的自动 `ServiceTask` 节点实时审查每张审批单，并将风险等级写入流程变量驱动下游网关路由。

V3 现已内置 **4 套企业级 BPMN 2.0 审批流程**（新增 **合同评审与用印审批流**），并完善了 **Flowable 已部署流程定义监控面板**、**勾选批量审批 (`batch-complete`)**、**审批轨迹时间轴 (`HistoryService`)**、**发起人撤回**、**审批人转办**、**AI 重新预审** 以及 **站内待办消息自动推送**。

---

## 一、四大企业级 BPMN 2.0 流程全景

所有流程定义位于 `backend/src/main/resources/processes/`，应用启动时由 Flowable 自动扫描部署，并可通过 `GET /api/oa/processes` 实时查看版本号、部署 ID 与活跃实例数：

| 业务类型 (`bizType`) | BPMN 文件 | Process Key | AI 预审节点 | 审批流转链路与动态路由条件 |
| :--- | :--- | :--- | :--- | :--- |
| **差旅/费用报销** (`EXPENSE`) | `expense-approval.bpmn20.xml` | `expenseApprovalProcess` | `${aiComplianceAuditDelegate}` | 经理 (`MANAGER,ADMIN`) -> `amount > 5000 \|\| aiRiskLevel == 'HIGH'` 追加 **财务复核 (`FINANCE,ADMIN`)**，否则直通通过 |
| **员工请假** (`LEAVE`) | `leave-approval.bpmn20.xml` | `leaveApprovalProcess` | `${aiComplianceAuditDelegate}` | 经理 (`MANAGER,ADMIN`) -> `days > 3 \|\| aiRiskLevel == 'HIGH'` 追加 **综合管理部总监复核 (`ADMIN`)**，否则直通通过 |
| **设备/物料采购** (`PURCHASE`) | `purchase-approval.bpmn20.xml` | `purchaseApprovalProcess` | `${aiComplianceAuditDelegate}` | 经理 (`MANAGER,ADMIN`) -> **财务部预算复核 (`FINANCE,ADMIN`)**（双级必签） |
| **合同评审与用印** (`CONTRACT` · **V3 新增**) | `contract-approval.bpmn20.xml` | `contractApprovalProcess` | `${aiComplianceAuditDelegate}` | 业务经理初审 (`MANAGER,ADMIN`) -> 财务款项复核 (`FINANCE,ADMIN`) -> **综合管理部终审用印 (`ADMIN`)**（三级严格风控链） |

### 1. 差旅报销 (`expenseApprovalProcess`) & 员工请假 (`leaveApprovalProcess`)
```mermaid
flowchart LR
    S((提交报销/请假)) --> AI["ServiceTask\nAI 制度合规预审"]
    AI --> M["UserTask\n部门经理审批\n(MANAGER,ADMIN)"]
    M --> GW1{"经理审批结果"}
    GW1 -->|"!approved"| R((审批驳回))
    GW1 -->|"approved && (超阈值 || aiRiskLevel=='HIGH')"| F["UserTask\n财务复核 (报销)\n或 总监复核 (请假)"]
    GW1 -->|"approved && 合规低风险"| A((审批通过))
    F --> GW2{"复核结果"}
    GW2 -->|"approved"| A
    GW2 -->|"!approved"| R
```

### 2. 设备采购 (`purchaseApprovalProcess`)
```mermaid
flowchart LR
    S((发起采购)) --> AI["ServiceTask\nAI 采购制度预审"]
    AI --> M["UserTask\n部门经理审批\n(MANAGER,ADMIN)"]
    M -->|"approved"| F["UserTask\n财务部预算复核\n(FINANCE,ADMIN)"]
    M -->|"!approved"| R((审批驳回))
    F -->|"approved"| A((审批通过))
    F -->|"!approved"| R
```

### 3. 合同评审与用印审批流 (`contractApprovalProcess` · V3 新增)
```mermaid
flowchart LR
    S((发起合同用印)) --> AI["ServiceTask\nAI 合同条款风控预审"]
    AI --> M["UserTask\n业务部门经理初审\n(MANAGER,ADMIN)"]
    M -->|"!approved"| R((合同驳回))
    M -->|"approved"| F["UserTask\n财务部款项复核\n(FINANCE,ADMIN)"]
    F -->|"!approved"| R
    F -->|"approved"| SEAL["UserTask\n综合管理部终审用印\n(ADMIN)"]
    SEAL -->|"approved"| A((审批通过准予用印))
    SEAL -->|"!approved"| R
```

---

## 二、`AiComplianceAuditDelegate` 联动与双保险风控架构

### 1. Flowable `ServiceTask` 执行时序
```mermaid
sequenceDiagram
    participant User as 员工前端
    participant OA as OaApprovalService
    participant Engine as Flowable RuntimeService
    participant Delegate as AiComplianceAuditDelegate
    participant Audit as AiComplianceAuditService
    participant RAG as HybridRetriever / SysConfig
    participant LLM as DeepSeek ChatClient
    participant Notify as NotificationService

    User->>OA: POST /api/oa/approvals
    OA->>OA: 写入 oa_approval_order (status=PENDING)
    OA->>Engine: startProcessInstanceByKey(processKey, vars)
    Engine->>Delegate: 自动回调 execute(DelegateExecution)
    Delegate->>Audit: auditOrder(order)
    Audit->>RAG: 按 bizType 检索企业制度切片 + 读取 sys_config 动态阈值
    alt 真实 AI 模式 (AI_MOCK_ENABLED=false)
        Audit->>LLM: Prompt(制度原文 + 单据字段) -> .entity(ComplianceAuditResult.class)
        LLM-->>Audit: JSON {riskLevel, summary, matchedRule, suggestion}
    else Mock 模式或大模型异常降级
        Audit->>Audit: 执行 SysConfig 动态规则引擎兜底评估
    end
    Delegate->>OA: 回写 ai_risk_level / summary / matched_rule / suggestion
    Delegate->>Engine: execution.setVariable("aiRiskLevel", riskLevel)
    OA->>Notify: 向待办角色用户推送站内审批提醒 (sys_notification)
    OA-->>User: 返回含 AI 预审结果的完整审批单
```

### 2. DeepSeek Structured Output + `SysConfig` 热配置规则兜底
* **主引擎**：按 `bizType` 检索最新企业制度，结合 Spring AI `.entity(ComplianceAuditResult.class)` 强制输出结构化风险评估，并落库固化（避免审批人每次查看重复消耗 Token）。
* **容错兜底引擎（永不阻塞审批）**：当 Mock 模式或外部 LLM 超时时自动切换规则引擎，且关键阈值实时读取自 `sys_config`：
  * **报销 (`EXPENSE`)**：动态读取 `policy.large_amount_threshold`、`policy.tier1/2/3_hotel_limit` 校验大额与日均住宿费。
  * **请假 (`LEAVE`)**：检查连续请假 `> 3` 天追加总监复核、连续病假 `> 2` 天是否注明二级以上医院诊断证明。
  * **采购 (`PURCHASE`)**：校验 `> 3000` 元是否附两家供应商比价说明、`> 10000` 元是否提示正式招采评审。
  * **合同 (`CONTRACT`)**：核验大额合同款项比例、违约金与验收风险提示，提醒财务与综合管理部重点复核用印条款。

---

## 三、V3 全生命周期流程能力

| 能力 | 对应接口 | 底层 Flowable / 业务实现 |
| :--- | :--- | :--- |
| **审批流转时间轴** | `GET /api/oa/approvals/{id}/timeline` | 融合 `HistoryService` 历史活动实例与 `TaskService` 审批评论，按时序展示节点名、办理人、意见、耗时 (`durationMs`) 与当前活跃状态。 |
| **批量审批办理 (V3)** | `POST /api/oa/approvals/tasks/batch-complete` | 审批人在待办表勾选多条低风险待办，一键批量同意或驳回，逐单驱动 Flowable 流转并返回成功数/失败详情，同时推送站内结果通知。 |
| **已部署流程监控 (V3)** | `GET /api/oa/processes` | 查询 Flowable `RepositoryService` 中全部最新版本的流程定义（`id`、`key`、`name`、`version`、`deploymentId`）并实时统计各流程的运行中实例数 (`activeInstances`)。 |
| **任务转办** | `POST /api/oa/approvals/tasks/{taskId}/transfer` | 将待办移交其他审批人并留存评论与审计日志，不破坏流程历史上下文。 |
| **发起人撤回** | `POST /api/oa/approvals/{id}/withdraw` | 仅限发起人/管理员在 `PENDING` 状态撤回，终止 Flowable 运行实例并标记 `WITHDRAWN`。 |
| **AI 重新预审** | `POST /api/oa/approvals/{id}/re-audit` | 当管理员更新制度或 `sys_config` 阈值后，可对单据一键重跑 AI 合规预审刷新风控卡片。 |
| **CSV 台账导出** | `GET /api/oa/approvals/export` | 按流程类型与状态导出 UTF-8 CSV 财务/行政归档报表。 |

---

## 四、经典演示验证路径

1. **小额超标自动触发财务加签**：`employee` 提交“青岛 1 晚 680 元报销” -> AI 标红 `HIGH` -> `manager` 同意 -> 自动流转至 `finance` 复核（并在 `finance` 顶栏通知铃铛弹出未读提醒）。
2. **合同评审三级用印链路**：`employee` 提交 12 万元技术服务合同 -> AI 条款预审 -> `manager` 初审 -> `finance` 款项复核 -> `admin` 终审用印 -> 查看时间轴完整记录 4 个节点耗时与意见。
3. **批量审批与流程监控**：用 `manager` 在待办页勾选多条合规单据点击「批量通过」，随后切到「流程定义」Tab 查看 4 套 BPMN 流程版本与实时活跃实例数。
