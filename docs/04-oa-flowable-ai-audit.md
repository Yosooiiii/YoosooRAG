# 04 - Flowable 7 审批流与 AI 合规预审联动原理

本项目最具差异化的核心能力，是把 **Flowable 7 工作流引擎** 与 **企业级 RAG** 真正打通，让 AI 成为审批流里的一个**自动化风控节点**。

---

## 一、BPMN 2.0 流程图全景（`expense-approval.bpmn20.xml`）

流程文件位于：`backend/src/main/resources/processes/expense-approval.bpmn20.xml`

```mermaid
flowchart LR
    S((员工提交报销单)) --> AI["ServiceTask:\nAI 制度合规预审\n(${aiComplianceAuditDelegate})"]
    AI --> M["UserTask:\n部门经理审批\n(candidateGroups=MANAGER,ADMIN)"]
    M --> GW1{"排他网关:\n经理意见 & AI风险"}
    GW1 -->|驳回| END_R((审批驳回))
    GW1 -->|"同意 且 (金额>5000 或 aiRiskLevel=='HIGH')"| F["UserTask:\n财务部合规复核\n(candidateGroups=FINANCE,ADMIN)"]
    GW1 -->|"同意 且 金额<=5000 且 非高风险"| END_A((审批通过))
    F --> GW2{"财务审批结果"}
    GW2 -->|同意| END_A
    GW2 -->|驳回| END_R
```

---

## 二、一次审批提交背后发生了什么？（全链路追踪）

当你用 `employee` 账号提交一张 **“青岛出差 1 晚，金额 680 元”** 的报销单时：

1. **保存业务单据**：`OaApprovalService.submitOrder()` 向 `oa_approval_order` 表插入一条 `status=PENDING` 的记录，拿到自增 `orderId`。
2. **启动 Flowable 流程**：调用 `runtimeService.startProcessInstanceByKey("expenseApprovalProcess", ...)`，传入流程变量 `orderId`、`amount=680`。
3. **自动触发 AI 合规预审（关键！）**：
   * Flowable 引擎沿着连线到达 `<serviceTask id="aiComplianceAuditTask" flowable:delegateExpression="${aiComplianceAuditDelegate}"/>`。
   * Spring 自动注入并执行 `AiComplianceAuditDelegate.execute(DelegateExecution)`。
   * Delegate 调用 `AiComplianceAuditService.auditOrder(order)`：
     * 先调用 `RagChatService` 检索公司《差旅报销管理制度》；
     * 将“制度原文 + 报销单信息”拼装后交给大模型，利用 Spring AI **Structured Output（`.entity(ComplianceAuditResult.class)`）** 强制输出标准 JSON：
       ```json
       {
         "riskLevel": "HIGH",
         "summary": "出差城市【青岛】日均费用 680.00 元，超出制度标准上限 500.00 元/晚。",
         "matchedRule": "《2026年员工差旅费报销管理制度》：青岛/济南 500 元/晚。",
         "suggestion": "建议核实是否有特殊情况说明；若批准将自动追加财务复核。"
       }
       ```
     * Delegate 将上述结果回写到 `oa_approval_order` 表，同时把 `execution.setVariable("aiRiskLevel", "HIGH")` 写入 Flowable 流程变量！
4. **流转至经理待办**：流程停留在 `deptManagerApproveTask`。
5. **经理审批触发动态路由**：
   * 用 `manager` 账号登录，待办列表直接呈现红色 `AI 风险：HIGH` 提示卡片。
   * 即使这笔报销金额只有 680 元（未超 5000），但因为经理点“同意”时网关检测到 `aiRiskLevel == 'HIGH'`，流程**自动路由到 `financeApproveTask`（财务部合规复核）**！
   * 如果报销的是 300 元（AI 判定 `LOW`），经理点“同意”后会**直接跳过财务审批，瞬间审批通过**！

---

## 三、面试时怎么讲清楚这个亮点？

你可以用经典的 **STAR 法则** 向面试官介绍：
* **痛点**：传统 OA 审批流里，审批人往往记不清公司几十份不断修订的报销/采购制度，审批慢且容易放过超标单据。
* **方案**：我在 Flowable 7 的 BPMN 流程中嵌入了 `ServiceTask`（`JavaDelegate`），在单据提交后自动触发 RAG 检索企业制度，通过大模型的结构化输出（Structured Output）生成 `LOW/MEDIUM/HIGH` 风险等级与条款依据。
* **价值与容错**：不仅给审批人提供决策辅助卡片，还把 `aiRiskLevel` 写入 Flowable 流程变量参与 `ExclusiveGateway` 动态路由；同时设计了**规则引擎兜底降级机制**——当大模型接口超时或异常时自动降级，确保核心 OA 审批流永不阻塞！
