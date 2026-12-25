# 08 - 全链路监控、五大审计模块与生产运维手册（V4）

YoosooRAG V4 新增完整的 `module/monitor` 可观测与审计子系统，在前端侧栏「系统监控」分组下提供 **5 大独立监控审计视图**，全部日志与实时指标均围绕 `X-Trace-Id` 串联，帮助开发与运维人员在 2C2G 轻量服务器上也能像大厂中台一样定位问题。

---

## 一、五大监控与审计模块全景

| 模块名称 | 前端路由 & 视图 | 后端接口前缀 | 权限码 | 核心观测内容 |
| :--- | :--- | :--- | :---: | :--- |
| **1. 在线会话监控** | `/monitor/online` (`OnlineSessionView.vue`) | `/api/monitor/online/**` | `monitor:online:list`<br>`monitor:online:kick` | 活跃会话列表、IP/浏览器/OS/活跃时间、**单会话踢下线**、**按用户踢出全端** |
| **2. 登录日志与风控** | `/monitor/login-logs` (`LoginLogView.vue`) | `/api/monitor/login-logs/**` | `monitor:login:list` | 成功/失败登录明细（含 `traceId` 与耗时）、近 N 日趋势、**Top 5 失败来源 IP** |
| **3. AOP 操作审计** | `/admin/audit` (`AuditLogView.vue`) | `/api/admin/audit-logs` | `monitor:audit:list` | `@AuditLog` 自动采集的 HTTP 方法、URI、脱敏入参、耗时、状态与异常堆栈摘要 |
| **4. AI 提问与 Token 审计** | `/monitor/ai-logs` (`AiQueryLogView.vue`) | `/api/monitor/ai-logs/**` | `monitor:ai:list` | 问答/公文/预审调用台账、**Token 消耗估算**、平均耗时、**ACL 拦截统计**、用户赞踩质量 |
| **5. 服务运行态监控** | `/monitor/server` (`ServerMonitorView.vue`) | `/api/monitor/server/**` | `monitor:server:list` | JVM 堆/非堆、CPU、线程(含虚拟线程状态)、GC、磁盘、**HikariCP**、**Caffeine 命中率**、限流拦截、**Flowable 引擎**与 10 秒历史曲线 |

---

## 二、五大模块核心原理与指标详解

### 1. 在线会话与实时强制下线 (`/monitor/online`)
* **数据来源**：`sys_online_session` 表中 `revoked = FALSE AND expire_at > NOW()` 的记录，按 `last_active_at` 倒序展示，并高亮标识当前管理员自身会话 (`current = true`)。
* **安全保护**：禁止管理员踢下线自己的当前会话或自己的全部会话（`MonitorService.kick` / `kickUser` 显式拦截）。
* **操作留痕**：踢人接口标注 `@AuditLog(module = "MONITOR", action = "KICK_SESSION" / "KICK_USER")`，自动记录审计日志。

### 2. 登录日志与爆破监测 (`/monitor/login-logs`)
* **全结果落库**：无论账号不存在、密码错误、账号被禁用、账号处于锁定状态还是登录成功，`AuthService.recordLoginLog` 都会记录 `traceId`、客户端 IP（兼容 `X-Forwarded-For` / `X-Real-IP`）、浏览器、操作系统、结果消息与耗时 `costMs`。
* **统计看板 (`GET /api/monitor/login-logs/stats?days=7`)**：支持 1~90 天窗口聚合，输出成功/失败总数、每日趋势数组以及 **Top 5 失败 IP 排行榜**，可快速识别异常撞库来源。

### 3. AOP 全链路操作审计 (`/admin/audit`)
* **采集范围**：覆盖用户/部门/配置、角色/菜单授权、数据字典、存储/文件、在线会话踢人及 OA 审批发起/办理等 30+ 高敏写接口。
* **脱敏与容错**：入参经 `MaskingUtil.maskJson` 自动抹除密码与密钥字段；通过 `auditLogExecutor` 异步写入 `sys_audit_log`，即使审计表短暂抖动也不会阻塞主业务返回。

### 4. AI 提问与 Token 消费审计 (`/monitor/ai-logs`)
* **数据范围隔离**：`AiQueryLogService.ownerScope()` 规定 `ADMIN` 与 `MANAGER` 可查看全局数据，其他角色自动收敛为仅查看本人提问记录。
* **Token 估算规则**：由于不同 OpenAI 兼容网关（及流式 SSE）返回的 usage 字段差异较大，系统在 `AiQueryLogService` 中内置确定性估算模型：
  * `promptTokens = round(question.length / 1.6) + matchedDocCount * 300`
  * `completionTokens = round(answer.length / 1.6)`
  * `totalTokens = promptTokens + completionTokens`
* **反馈闭环**：用户在 Copilot 页面点击点赞 (`UP`) 或点踩 (`DOWN`) 时，同步调用 `AiQueryLogService.syncFeedback` 更新对应 `ai_query_log.feedback`，在监控看板中可直接筛选全部点踩回答用于针对性优化知识库切片或 Prompt。

### 5. 服务运行态监控 (`/monitor/server`)
`MonitorService` 聚合 JVM `ManagementFactory`、数据源、缓存管理器、AOP 切面与 Flowable 引擎 10 大维度实时指标，并通过 `@Scheduled(fixedRate = 10000)` 在内存中维护一个固定长度 **60 点（近 10 分钟）** 的环形队列供前端绘制趋势图：

| 指标分组 | 关键字段 | 正常参考基线（2C2G 生产） |
| :--- | :--- | :--- |
| **`jvm`** | `heapUsedMb` / `heapMaxMb` / `nonHeapUsedMb` / `uptimeMs` | `heapUsedMb < 500MB`（`-Xmx640m` 下 < 80%） |
| **`cpu`** | `processCpuLoad` / `systemCpuLoad` / `systemLoadAverage` | 常态 `< 30%`，`loadAverage < 2.0` |
| **`threads`** | `live` / `peak` / `daemon` / `virtualThreadsEnabled` | `virtualThreadsEnabled = true`，平台线程平稳不持续攀升 |
| **`gc`** | 各 GC 收集器 `count` / `timeMs` | G1GC 单次停顿低，无频繁 Full GC |
| **`disk`** | `totalGb` / `freeGb` / `usedPercent` | `usedPercent < 80%` |
| **`hikari`** | `active` / `idle` / `total` / `waiting` / `maxPoolSize` | **`waiting == 0`**，`active` 远小于 `maxPoolSize` |
| **`caches`** | 6 大 Caffeine 缓存的 `estimatedSize` / `hitRate` / `evictionCount` | `sys:config`、`sys:role:perms` 命中率通常 `> 90%` |
| **`rateLimit`** | `totalBlocked`（`@RateLimit` 累计拦截次数） | 突增说明存在高频刷接口或异常脚本 |
| **`flowable`** | `deployedDefinitions` / `runningInstances` / `openTasks` | `deployedDefinitions >= 4` |
| **`business`** | `users` / `documents` / `chunks` / `onlineSessions` / `orders` / `unreadNotifications` | 实时反映业务表规模 |

---

## 三、实战：如何通过 `traceId` 端到端追踪一次请求？

当用户反馈「刚才某次 AI 提问报错」或「审批提交失败」时，按以下 4 步可在 30 秒内定位根因：

```mermaid
flowchart LR
    A["1. 获取 traceId\n前端 F12 Network 响应头 X-Trace-Id\n或按账号/时间在监控页定位"] --> B["2. 查后端控制台日志\ndocker logs 过滤 [traceId]\n跨虚拟线程/隔离线程池完整可见"]
    B --> C["3. 查审计与登录表\n按 trace_id 检索 sys_audit_log\nsys_login_log / ai_query_log"]
    C --> D["4. 交叉核对运行态\n/monitor/server 检查同时段\nHikari 等待 / 堆内存 / 限流计数"]
```

**常用运维命令示例**：
```bash
# 1. 在 Docker 生产日志中按 traceId 过滤整条调用链（包含主线程与异步线程池日志）
docker compose -f docker-compose.prod.yml logs --since 1h backend | grep "a1b2c3d4e5f67890"

# 2. 在 PostgreSQL 中一键跨三张审计表反查同一 traceId
docker exec -i yosoo-postgres-prod psql -U yosoo -d yosoo_rag -c "
  SELECT 'AUDIT' AS src, operator, module, action, cost_ms, status, error_msg, created_at
    FROM sys_audit_log WHERE trace_id = 'a1b2c3d4e5f67890'
  UNION ALL
  SELECT 'AI' AS src, username, scene, LEFT(question, 40), cost_ms, status, error_msg, created_at
    FROM ai_query_log WHERE trace_id = 'a1b2c3d4e5f67890'
  UNION ALL
  SELECT 'LOGIN' AS src, username, client_ip, message, cost_ms, status, NULL, created_at
    FROM sys_login_log WHERE trace_id = 'a1b2c3d4e5f67890';
"
```

---

## 四、生产运维排障手册（Ops Runbook）

### 场景 1：发现异常登录爆破或离职员工仍在线
1. 打开 **「系统监控 -> 登录日志」**，查看 Top 5 失败 IP 与高频失败账号。
2. 若账号已被自动锁定且确认为本人误输，前往 **「系统管理 -> 用户与部门」** 点击 **解锁**（`POST /api/admin/users/{id}/unlock`）。
3. 若需立即驱逐可疑会话或离职人员，前往 **「系统监控 -> 在线会话」** 点击 **强退**（单会话）或 **踢出全端**（`POST /api/monitor/online/user/{userId}/kick`），其 JWT 将在毫秒内失效。

### 场景 2：AI 问答变慢、报错或点踩率上升
1. 打开 **「系统监控 -> AI 提问审计」**，筛选 `status = FAIL` 或 `feedback = DOWN`，查看 `cost_ms`、`matched_doc_count`、`acl_filtered_count` 与 `error_msg`。
   * 若 `matched_doc_count == 0` 且 `acl_filtered_count > 0`：说明文档被 ACL 权限拦截，使用 **「知识库 -> Retrieval & ACL Debug Sandbox」** 验证该用户所属部门与文档可见性。
   * 若 `error_msg` 提示 `401`/`429`/超时：检查 `.env` 中的 `AI_API_KEY` 余额或上游大模型限流情况。
   * 若 `rateLimit.totalBlocked` 持续增长：检查是否有脚本触发了 20 次/分钟的 `@RateLimit` 限制。

### 场景 3：服务响应变慢或疑似连接池/内存告警
1. 打开 **「系统监控 -> 服务运行监控」**，观察近 10 分钟采样曲线：
   * **`hikari.waiting > 0`**：说明数据库连接池打满，检查是否有慢 SQL 或将 `DB_POOL_MAX` 在 PostgreSQL `max_connections` 允许范围内适度上调。
   * **`jvm.heapUsedMb` 长期 > 85% 且 GC 次数飙升**：检查是否并发上传了超大 PDF 文档，必要时调大容器内存上限与 `-Xmx`。
   * **`caches` 中 `sys:config` 命中率异常或配置未生效**：前往 **「系统管理 -> 参数与 AI 配置」** 点击 **刷新缓存**（`POST /api/admin/configs/refresh-cache`）。
   * **`disk.usedPercent > 85%`**：检查上传目录体积与旧数据库备份，定期清理归档文件或切换至 MinIO / 阿里云 OSS。

### 场景 4：审计日志与历史数据定期清理建议
长期运行后 `sys_audit_log`、`sys_login_log`、`ai_query_log` 与已过期的 `sys_online_session` 会持续增长，建议按企业合规保留周期（如 90~180 天）通过定时任务归档并清理历史记录：

```sql
-- 示例：清理 90 天前的已过期或已吊销会话记录（生产执行前建议先备份）
DELETE FROM sys_online_session
WHERE expire_at < NOW() - INTERVAL '90 days';
```
