# 13 - 面试高频深挖手册：AI 流程管家、OA 深度增强与高并发全链路优化实战

> 本文档专门用于**技术面试、架构答辩与项目复盘**，按 **「真实痛点 → 落地解决方案 → 核心源码定位 → 面试官连环追问话术」** 的结构，完整沉淀 YoosooRAG V4 在 **AI 深度管流程、OA 审批流升级、高并发与数据库调优** 三个维度的实战改造。

---

## 一、30 秒面试开场亮点话术（电梯演讲）

> “在 YoosooRAG V4 跑通知识库 + Flowable 审批闭环后，我针对**真实企业落地与高并发压测暴露出的 7 个核心短板**做了一轮深度架构升级：
> 1. **AI 管流程安全闭环**：落地了 `Flow Copilot`（Tool Calling + 风险分级动作确认卡），做到 L1 只读自动查、L2/L3 写操作强制 Human-in-the-Loop 二次确认，配合零信任权限继承与一次性 `actionToken`，彻底杜绝 AI 越权与幻觉误批；
> 2. **解除连接池雪崩雷区**：把审批提交时在数据库事务内同步调大模型预审，重构为 `TransactionSynchronization.afterCommit` 异步预审 + 前端自动轮询，彻底释放 HikariCP 连接；
> 3. **读性能与集群扩容**：给 RAG 混合检索加上语料快照缓存（8 处写路径主动失效）、抽出 `DistributedStateStore` 实现 Redis/Caffeine 双模限流防重、将线程池 `CallerRunsPolicy` 改为可观测快速失败，并补齐了 8 个高频复合索引；
> 4. **企业级 OA 形态补齐**：在原有串行审批基础上补齐了**退回修改原单重提、BPMN 并行会签（一票否决）与组织树动态直属主管路由**。”

---

## 二、面试题 1：如何让 AI 深度接管企业审批流，同时防止越权与幻觉误批？

### 1. 痛点与背景
- 传统 RAG 助手只能“问答”，无法真正帮经理批量审批、催办、转交或诊断超时卡点；
- 但如果直接把 `completeTask` / `batchCompleteTasks` 等写接口暴露给 LLM 自动执行，会面临三大生产事故风险：**① 越权操作**（普通员工通过 Prompt 注入让 AI 审批通过）、**② 幻觉误操作**（批量误批高风险/高金额单据）、**③ 无法追责与重放风险**。

### 2. 落地解决方案（方案 A：Flow Copilot + 风险分级 + Human-in-the-Loop）
1. **工具风险三级治理**：
   - **L1 只读工具（全自动执行 + 透明轨迹）**：`queryOaStats`、`queryMyPendingTasks`、`queryMyOrders`、`diagnoseBottlenecks`、`queryOrderDetail`、`queryPolicyRag`（复用 `HybridRetriever` 物理 ACL）。每次调用均记录 `ToolTraceItem`（工具名、级别、摘要、耗时 ms）透出给前端。
   - **L2 中风险 / L3 高风险写操作（绝不直接落库）**：`BATCH_APPROVE`、`APPROVE_TASK`、`REJECT_TASK`、`RETURN_TASK`、`TRANSFER_TASK`、`REMIND_ORDER`、`SUBMIT_ORDER` 统一生成 **动作确认卡（`ActionCardDTO`）**，签发 10 分钟有效的 `actionToken`，等待人工核对目标单据清单后点击「确认执行」。
2. **4 道企业级安全护栏**：
   - **零信任权限继承**：AI 调用所有工具与最终确认执行时，均严格透传当前登录用户的 `LoginUser`，复用 `OaApprovalService` 的 RBAC 与数据范围校验，绝不以超管身份代执行。
   - **Token 绑定本人 + 原子一次性消费**：`pendingActionCache.asMap().remove(actionToken)` 原子弹出防并发重放；若 `plan.ownerUserId != user.getUserId()` 直接抛出 `403 FORBIDDEN` 并放回原令牌防止他人恶意探测消耗。
   - **高可用双轨规划**：优先使用 LLM 输出结构化工具规划 JSON；当 Mock 模式或大模型超时/输出非标准 JSON 时，无缝降级到本地确定性中文意图路由，保证核心流程管理永不瘫痪。
   - **全链路审计**：确认执行后在 `sys_audit_log` 写入 `module = AI_FLOW_COPILOT`、`action = CONFIRM_<TYPE>` 的完整操作快照。

### 3. 核心源码定位
- 后端控制器：[FlowCopilotController.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/agent/controller/FlowCopilotController.java)
- 核心编排与护栏：[FlowCopilotService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/agent/service/FlowCopilotService.java)
- 前端交互抽屉与确认卡：[FlowCopilotDrawer.vue](file:///d:/Code/YosooProject/frontend/src/components/FlowCopilotDrawer.vue)
- 安全护栏单元测试：[FlowCopilotAndOaTest.java](file:///d:/Code/YosooProject/backend/src/test/java/com/yosoo/rag/FlowCopilotAndOaTest.java)（覆盖跨用户窃取 Token 拦截 + 一次性防重放）

### 4. 面试官连环追问 & 参考回答
- **Q：为什么不直接用 Spring AI 的原生 `@Tool` 自动循环调用写接口？**
  - **A**：两方面原因：第一，生产级审批属于强合规写操作，必须经过 Human-in-the-Loop 二次确认，不能让模型自主决策落库；第二，国内大量企业对接的 OpenAI 兼容模型（如 DeepSeek、Qwen、本地 Ollama）对原生 `tool_calls` 协议兼容度参差不齐，采用受控结构化规划 + 确定性工具执行 + 本地兜底路由，既保证跨模型 100% 稳定，又能精准记录每步 Tool 耗时与权限拦截日志。
- **Q：如果用户双击「确认执行」或者 Token 被别人拿到怎么办？**
  - **A**：确认接口既加了 `@PreventDuplicate(seconds = 3)` 防重切面，底层又使用 `Caffeine.asMap().remove(token)` 原子弹出保证一次性消费；同时强校验 `plan.ownerUserId == currentUser.userId`，他人拿到 Token 也无法执行。

---

## 三、面试题 2：提交审批时同步调大模型预审导致数据库连接池雪崩怎么解决？

### 1. 痛点与背景
- **原实现**：`OaApprovalService.submitOrder` 标注了 `@Transactional`，在事务内部调用 `runtimeService.startProcessInstanceByKey(...)`，Flowable 同步回调 `AiComplianceAuditDelegate` 向 DeepSeek 发起外部 HTTP 请求（耗时 3~15 秒）。
- **致命后果**：HikariCP 最大连接池仅 `15`（2C2G 精调配置）。只要 15~20 人同时提交审批，所有 DB 连接都会被慢 LLM 请求死死占住，导致全站登录、查询、其他审批全部 `ConnectionTimeout` 雪崩。

### 2. 落地解决方案（事务后异步解耦 + 状态自动回写 + 前端无感轮询）
1. **事务内极速占位**：提单时向 Flowable 传入变量 `asyncAuditMode = true`。`AiComplianceAuditDelegate` 检测到异步模式后，仅写入 `aiRiskLevel = "AUDITING"` 占位状态并在 **5ms 内返回**，流程立即推进到首个审批节点，`@Transactional` 立刻提交并释放数据库连接。
2. **事务提交后触发异步预审**：通过 `TransactionSynchronizationManager.registerSynchronization` 在 `afterCommit()` 回调中把任务交给隔离线程池 `aiExecutor`（`AsyncComplianceAuditRunner.runAsyncAudit`）。
3. **无事务调用 LLM + 结果回写**：`AsyncComplianceAuditRunner` 在数据库事务外调用大模型，拿到结果后更新 `oa_approval_order`，并调用 `runtimeService.setVariable(procInstId, "aiRiskLevel", result.getRiskLevel())` 同步回写给 Flowable 网关路由；若命中 `HIGH` 风险，自动触发站内预警与 Webhook 告警；若 LLM 超时异常，自动降级为 `MEDIUM` 并提示人工复核，防止单据永远卡在 `AUDITING`。
4. **前端体验闭环**：[ApprovalView.vue](file:///d:/Code/YosooProject/frontend/src/views/ApprovalView.vue) 打开详情抽屉时若检测到 `AUDITING`，自动以 2.5s 间隔轮询（最多 8 次，状态变化或关闭抽屉/卸载组件立即 `clearInterval`），预审报告自动浮现。

### 3. 核心源码定位
- 异步执行器：[AsyncComplianceAuditRunner.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/audit/service/AsyncComplianceAuditRunner.java)
- Flowable 委托改造：[AiComplianceAuditDelegate.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/audit/delegate/AiComplianceAuditDelegate.java)
- 事务后注册逻辑：[OaApprovalService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/oa/service/OaApprovalService.java)

### 4. 面试官连环追问 & 参考回答
- **Q：为什么必须用 `TransactionSynchronization.afterCommit()`，而不能在 `submitOrder` 方法里直接调 `@Async`？**
  - **A**：如果在 `@Transactional` 方法内直接触发 `@Async`，异步线程可能比主线程事务提交更快执行 `orderMapper.selectById(orderId)`，在 PostgreSQL `READ COMMITTED` 隔离级别下会查不到刚插入的单据（幽灵丢失），或者回写时与主事务发生行锁竞争。放在 `afterCommit()` 确保数据已持久化可见后再启动异步线程。
- **Q：如果审批人手速极快，在 3 秒异步预审还没完成前就点了「同意」怎么办？**
  - **A**：`AsyncComplianceAuditRunner` 回写 Flowable 变量前会先查 `ProcessInstance` 是否仍处于活跃态，若流程已结束则优雅跳过变量回写（仍更新业务表 `oa_approval_order` 留档）；同时高金额单据（`amount > 5000`）即使不依赖 `aiRiskLevel` 也会强制走财务复核，兜底不漏控。

---

## 四、面试题 3：RAG 混合检索每次都全表扫描数据库，高并发下如何优化？

### 1. 痛点与背景
- **原实现**：[HybridRetriever.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/rag/pipeline/HybridRetriever.java) 每次执行 `retrieve()` 和 `debugRetrieve()` 时，都会直接查库执行 `chunkMapper.selectList(...)` 和 `docMapper.selectList(null)`。每次 RAG 问答、AI 公文审查、AI 审批预审都会触发 2 次全表扫描。

### 2. 落地解决方案（Caffeine 语料快照缓存 + 全写路径主动失效）
1. **读路径零 DB 压力**：在 `HybridRetriever` 内引入 5 分钟 TTL 的 `docsSnapshotCache` 和 `chunksSnapshotCache`（开启 `recordStats()` 统计命中率），高并发检索直接基于内存快照执行 ACL 过滤与 BM25 打分。
2. **写路径强一致失效**：在 [KnowledgeDocService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/rag/service/KnowledgeDocService.java) 全部 **8 处变更入口**（上传文档、在线创建 MD、批量删除、更新元信息、切换生效状态、单删、Chunk Studio 编辑切片、重新切分索引）统一调用 `hybridRetriever.evictCorpusCache()`。

### 3. 面试官连环追问 & 参考回答
- **Q：多副本集群部署时，节点 A 上传了新制度，节点 B 的本地 Caffeine 缓存怎么失效？**
  - **A**：两层演进：当前单机/中小规模靠 5 分钟 TTL 兜底 + 写路径主动失效；集群扩容时通过 **Redis Pub/Sub 广播 `kb:corpus:evict` 事件**，各节点订阅后同步清本地 Caffeine。
- **Q：如果知识库膨胀到 100 万个切片，全量放 JVM 内存会 OOM 怎么办？**
  - **A**：超过万级切片后应下沉检索层：用 **PostgreSQL `pgvector` HNSW 索引 + `pg_trgm` / Elasticsearch / OpenSearch** 替代 JVM 内存全量 BM25 扫描，JVM 只缓存高频热点 Query 的 Top-K 结果。

---

## 五、面试题 4：单机 Caffeine 限流与防重如何平滑支持多副本集群？

### 1. 痛点与背景
- **原实现**：[RateLimitAspect.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/common/aspect/RateLimitAspect.java) 和 [PreventDuplicateAspect.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/common/aspect/PreventDuplicateAspect.java) 各自维护私有 Caffeine 内存 Map，多节点部署后限流阈值会放大 N 倍，防重提交也会在负载均衡打到不同节点时失效。

### 2. 落地解决方案（`DistributedStateStore` Redis/Caffeine 双模抽象）
- 新增 [DistributedStateStore.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/common/cache/DistributedStateStore.java)：
  - 通过 `ObjectProvider<StringRedisTemplate>` 感知 Redis 是否启用；
  - **多副本模式（Redis 可用）**：限流走 `INCR` + 首次 `EXPIRE`；防重走 `SET key 1 NX EX ttl` 原子抢锁；
  - **单机 / 故障降级模式**：未配置 Redis 或 Redis 临时抖动时，自动无感降级到本地 Caffeine，保障业务零中断。

### 3. 面试官连环追问 & 参考回答
- **Q：Redis 的 `INCR` 和 `EXPIRE` 是两条命令，如果 `INCR` 完进程挂了没设上过期时间怎么办？**
  - **A**：生产高严格场景下应封装为 **Redis Lua 脚本**，把 `INCR` + `EXPIRE`（或基于 ZSet 的滑动窗口限流）合并为单条原子操作，彻底消除死 Key 风险。
- **Q：Redis 挂了时，限流/防重应该 Fail-Open（降级放行/切本地）还是 Fail-Close（直接拒绝）？**
  - **A**：对于企业内部 OA/RAG 系统，可用性优先于绝对精确计数，因此选择降级到本地 Caffeine（Fail-Safe 柔性降级），同时告警通知运维恢复 Redis；而涉及资金扣款等核心交易接口则应 Fail-Close。

---

## 六、面试题 5：异步线程池使用 `CallerRunsPolicy` 有什么隐患？如何优化？

### 1. 痛点与背景
- **原实现**：[AsyncConfig.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/common/config/AsyncConfig.java) 中 `aiExecutor`（`4/16/100`）和 `docIndexExecutor`（`2/8/200`）均使用 `CallerRunsPolicy`。
- **隐患**：当大批量文档上传或并发 AI 请求打满队列时，`CallerRunsPolicy` 会把耗时的解析/LLM 任务**退回给调用方 Web 请求线程同步执行**，导致前端接口卡死、Nginx 504，甚至拖垮整个 Web 容器。

### 2. 落地解决方案
- 将 I/O 密集型的 `aiExecutor` 扩容至 `core=8, max=32, queue=200`，`docIndexExecutor` 扩容至 `core=4, max=12, queue=300`；
- 替换为 **可观测快速失败策略（`monitoredAbortPolicy`）**：触发拒绝时递增 `AtomicLong rejectedTasks` 计数器并输出含活跃线程数、队列深度的结构化告警日志，立即抛 `RejectedExecutionException` 保护主线程不雪崩；
- 后续超大规模文档解析可无缝演进为 **Redis Stream / RabbitMQ 异步消费者** 削峰填谷。

---

## 七、面试题 6：OA 审批流如何从单一串行升级为企业级复杂流程？

### 1. 痛点与背景
- 原有 4 套内置流程均为「串行 `userTask` + 排他网关」，存在三大局限：① 经理一驳回直接 `endRejected` 终结流程，员工被迫重填表单；② 缺少多部门并行会签能力；③ 审批人写死静态角色组，无法按组织树找直属主管。

### 2. 落地解决方案
1. **退回修改 & 原单重提闭环**：
   - 新增 `POST /api/oa/approvals/tasks/{taskId}/return`（置为 `RETURNED`，发站内通知告知退回理由）与 `POST /api/oa/approvals/{id}/resubmit`（在原单基础上修改后重新拉起 Flowable 实例与异步 AI 预审）。
2. **BPMN 2.0 并行会签（一票否决）**：
   - 升级 [BpmnXmlGenerator.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/oa/service/BpmnXmlGenerator.java) 与流程图渲染支持 `parallelGateway`；
   - 新增第 5 套内置流程 [major-contract-countersign.bpmn20.xml](file:///d:/Code/YosooProject/backend/src/main/resources/processes/major-contract-countersign.bpmn20.xml)（AI 预审 → 并行分叉「业务部门负责人 + 财务部」双线会签 → 并行汇聚）；
   - 在 `completeTask` 中引入流程变量 `anyRejected`，任一会签方驳回即标记 `anyRejected = true`，汇聚网关依据 `${!anyRejected}` / `${anyRejected}` 精准判定最终结果，避免并行分支互相覆盖 `approved` 变量。
3. **组织树动态直属主管路由**：
   - 提单时沿 `sys_dept.parent_id` 向上遍历，优先匹配部门 `leaderName` 对应的启用 `MANAGER/ADMIN`（自动排除申请人本人防自批），注入 `directManager` 流程变量。

---

## 八、面试题 7：PostgreSQL 热查询慢 SQL 排查与复合索引治理

### 1. 痛点与背景
- 巡检 [init.sql](file:///d:/Code/YosooProject/sql/init.sql) 发现 `oa_approval_order`、`sys_notification`、`kb_chunk`、`sys_online_session`、`ai_query_log` 在高频过滤与排序列上缺失复合索引，随着数据量增长会退化为 `Seq Scan`。

### 2. 落地解决方案（补齐 8 个高频复合索引 + 幂等迁移脚本）
已同步写入 [init.sql](file:///d:/Code/YosooProject/sql/init.sql) 与独立迁移脚本 [v4_perf_indexes.sql](file:///d:/Code/YosooProject/sql/v4_perf_indexes.sql)：

| 索引名 | 目标表与列 | 加速的高频业务场景 |
| :--- | :--- | :--- |
| `idx_oa_order_status_created` | `oa_approval_order(status, created_at DESC)` | 审批台按状态筛选 + 最新倒序分页（消除 `filesort`） |
| `idx_oa_order_dept_status` | `oa_approval_order(dept_id, status)` | 部门经理按本部门及子部门查在途单据 |
| `idx_oa_order_risk_status` | `oa_approval_order(ai_risk_level, status)` | 工作台 KPI「高风险待审」卡片一键筛选 |
| `idx_oa_order_no` | `oa_approval_order(order_no)` | AI 流程管家按单号精确查单与审计溯源 |
| `idx_sys_notif_user_read` | `sys_notification(user_id, is_read, created_at DESC)` | 顶栏铃铛未读数统计与通知抽屉列表 |
| `idx_kb_chunk_category` | `kb_chunk(category_id)` | 按知识分类隔离检索与切片统计 |
| `idx_online_user_status` | `sys_online_session(user_id, status)` | 在线会话监控与按用户全端强踢 |
| `idx_ai_query_user_created` | `ai_query_log(user_id, created_at DESC)` | AI 提问审计按用户回溯与个人配额统计 |

---

## 九、优化前后效果速查表（面试复盘卡）

| 维度 | 优化前 | 优化后 |
| :--- | :--- | :--- |
| **AI 介入流程深度** | 仅单点预审 & 制度问答 | **Flow Copilot 全流程指挥台**（L1 自动查 + L2/L3 动作确认卡 + 零信任鉴权） |
| **提单接口 RT & DB 占用** | 3~15s（事务持 HikariCP 连接等 LLM，高并发雪崩） | **< 80ms**（事务秒级释放，`afterCommit` 异步预审 + 前端自动轮询） |
| **RAG 检索数据库负载** | 每次检索全表扫 `kb_chunk` + `kb_document` | **Caffeine 快照缓存 0 DB 查询**（8 处写路径自动失效） |
| **限流与防重集群能力** | 单机 Caffeine，不可水平扩容 | **`DistributedStateStore` Redis/Caffeine 双模**（自动降级） |
| **线程池过载保护** | `CallerRunsPolicy` 反压阻塞 Web 线程 | **`monitoredAbortPolicy` 快速失败 + 拒绝指标可观测** |
| **OA 审批流形态** | 仅串行单线，驳回即终结 | **支持退回修改原单重提 + 并行会签一票否决 + 动态直属主管路由** |
| **OA 表单扩展性** | 所有业务写死在固定列，加新业务需改表发版 | **低代码 JSON Schema 动态表单设计器**（拖拽编排 + `form_*` 注入 Flowable 网关） |
| **合同制作效率** | 纯文本/手写排版，复用难 | **可视化 A4 拖拽合同画板**（7 类合同积木 + `{{变量}}` 实时预览 + 导出 PDF + 一键发起审批） |
| **数据库索引覆盖** | 仅基础单列索引，高频组合查询全表扫 | **补齐 8 个复合/倒序索引** + 独立幂等迁移脚本 |

---

## 十、面试题 8：低代码动态表单引擎如何彻底解决 OA 表单僵化？

### 1. 痛点与背景
- 传统 OA 把所有业务字段写死在 `oa_approval_order` 的固定列里（`amount`、`days`、`city`），每新增一个业务（如固定资产领用、周末加班调休、供应商准入评审）都要改表、改实体、改前端发版。

### 2. 落地解决方案（JSON Schema 驱动 + Flowable 变量透传）
1. **表结构解耦**：新增 `oa_form_template` 存表单 JSON Schema 与绑定的 `process_key`；`oa_approval_order` 扩展 `form_template_id` 与 `form_data_json` 存储结构化表单提交数据（详见 [v5_dynamic_form_and_contract.sql](file:///d:/Code/YosooProject/sql/v5_dynamic_form_and_contract.sql)）。
2. **可视化拖拽设计器**：[FormDesignerView.vue](file:///d:/Code/YosooProject/frontend/src/views/FormDesignerView.vue) 支持 7 类控件（单行文本、多行文本、数字金额、下拉、单选、日期、开关）拖拽编排、半行/整行栅格布局、实时预览与版本递增；系统启动时自动内置 3 套企业常用动态表单。
3. **动态渲染与 Flowable 网关联动**：[ApprovalView.vue](file:///d:/Code/YosooProject/frontend/src/views/ApprovalView.vue) 选「动态表单」即可实时渲染字段；后端 [OaApprovalService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/oa/service/OaApprovalService.java) 在启动流程时自动将 `formDataJson` 里的数值/布尔/字符串字段以 `form_<key>` 形式注入 Flowable 流程变量，使 BPMN 排他网关可直接编写 `${form_estimatedCost > 5000}` 实现零代码条件路由。

---

## 十一、面试题 9：可视化拖拽合同模板画板怎么设计？如何兼顾排版与安全？

### 1. 痛点与背景
- 业务/法务起草合同时，纯 Markdown/富文本难以保证 A4 纸张规范排版、双栏甲乙方框、分期付款表与双栏签章区对齐，且同类合同反复手动替换公司名与金额极易出错。

### 2. 落地解决方案（Block-Based A4 画板 + 双模变量渲染 + 审批闭环）
1. **结构化积木模型（Block JSON）**：[ContractTemplateService.java](file:///d:/Code/YosooProject/backend/src/main/java/com/yosoo/rag/module/docstudio/service/ContractTemplateService.java) 与 [ContractStudioView.vue](file:///d:/Code/YosooProject/frontend/src/views/ContractStudioView.vue) 将合同抽象为 7 类标准积木（封面标题头、甲乙方双栏框、标准条款、金额与付款明细表、法务风控提示框、分割线、双栏盖章落款区），支持 HTML5 拖拽添加、拖拽排序、克隆副本与水印/字号配置。
2. **动态变量与防 XSS 打印导出**：正文与表格支持 `{{partyA}}`、`{{totalAmount}}`、`{{signDate}}` 等占位符；提供「拖拽设计」与「变量填充预览」双模式切换；导出打印 PDF 时对所有变量值严格执行 HTML 转义（防 XSS 注入），生成标准 A4 宋体打印视图。
3. **直通 OA 合同审批**：点击「一键发起合同审批」自动提取合同标的金额与对方名称，金额超过 5 万自动路由至「重大合同并行会签」流程，实现**合同制作 → 合规审批 → 归档用印**全闭环。
