# 07 - V4 安全架构、高并发治理与 2C2G 容量扩容指南

YoosooRAG V4 将安全防护、并发隔离与可观测性下沉到了统一的 `common/` 底座层，在不引入 Redis 等重型中间件的前提下，让单台 **2C2G** 服务器也能稳定承载 AI 流式问答、文档索引、Flowable 审批与企业级后台治理。

本文档逐层剖析 V4 的 **并发线程模型、Caffeine 缓存、TraceId 透传、声明式 AOP、JWT 实时吊销、RBAC 权限与数据范围、防爆破锁定、脱敏与文件安全、优雅停机**，并给出务实的 **2C2G 单机容量评估与水平扩容路径**。

---

## 一、JDK 21 虚拟线程与三大隔离线程池 (`AsyncConfig`)

AI 应用的典型特征是 **高 I/O 等待（LLM HTTP/SSE 耗时 3~30s）与慢任务（PDF 解析/切片、异步审计落库）并存**。如果所有任务混用默认 Tomcat 平台线程池，一次大文档解析或大模型超时就会拖垮整个系统的登录与审批接口。

V4 在 `application.yml` 与 `common/config/AsyncConfig.java` 中采用 **「虚拟线程承接 Web 并发 + 三个隔离有界线程池兜底」** 的混合模型：

```yaml
spring:
  threads:
    virtual:
      enabled: true   # Tomcat HTTP 与默认 @Async 自动启用 JDK 21 虚拟线程
```

| 执行器 Bean 名称 | 线程前缀 | 线程模型 / 核心-最大 | 队列容量 | 拒绝策略 | 职责与隔离意图 |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `applicationTaskExecutor` (`@Primary`) | `yosoo-vt-` | JDK 21 Virtual Threads (`SimpleAsyncTaskExecutor`) | 无界轻量协程 | — | 默认异步任务与 Web 请求，高 I/O 阻塞几乎不占用 OS 平台线程 |
| `aiExecutor` | `yosoo-ai-` | 4 / 16 平台线程 | `100` | `CallerRunsPolicy` | AI 生成、SSE 问答与合规审查隔离池，防止大模型慢响应耗尽资源 |
| `docIndexExecutor` | `yosoo-doc-` | 2 / 8 平台线程 | `200` | `CallerRunsPolicy` | 文档解析、切片与向量化隔离池，避免 CPU/内存密集型解析影响问答 |
| `auditLogExecutor` | `yosoo-audit-` | 2 / 4 平台线程 | `500` | `DiscardOldestPolicy` | `@AuditLog` 与 `AiQueryLogService` 异步落库；极端突发时丢弃最旧日志保护核心业务 |

> [!TIP]
> 三个 `ThreadPoolTaskExecutor` 均开启了 `setWaitForTasksToCompleteOnShutdown(true)` 与 `setAwaitTerminationSeconds(15)`，确保优雅停机时在途任务不丢失。

---

## 二、Caffeine 本地多级缓存与淘汰策略 (`CacheConfig`)

在 2C2G 环境下，单独运行 Redis 至少消耗 100~200MB 内存与额外网络序列化开销。V4 在 `common/config/CacheConfig.java` 中配置了 `CaffeineCacheManager`，统一参数为：
* **容量上限**：`maximumSize(2000)`（防止内存泄漏）
* **过期策略**：`expireAfterWrite(15, TimeUnit.MINUTES)`
* **指标统计**：`recordStats()`（实时输出命中率、未命中次数、淘汰次数至 `/monitor/server`）

| 缓存名称 | 缓存内容 | 写入时机 | 主动淘汰时机 |
| :--- | :--- | :--- | :--- |
| `sys:config` | `sys_config` 动态参数键值对 | `SysConfigService` 读取配置 | 参数修改/删除/点击「刷新缓存」(`POST /api/admin/configs/refresh-cache`) |
| `sys:dept:tree` | 递归组织架构树 | `GET /api/admin/depts/tree` | 部门增删改操作 |
| `sys:menu:tree` | 动态菜单与权限树 | 菜单树查询 | 菜单增删改操作 |
| `sys:role:perms` | 角色 `roleCode` -> 权限码集合 `Set<String>` | `OnlineSessionService.loadPermissions` | 角色菜单分配 (`PUT /api/admin/roles/{id}/menus`) 调用 `evictRolePermCache()` |
| `sys:dict` | 字典类型 -> 启用字典项列表 | `GET /api/dicts/{dictType}` | 字典项增删改操作 |
| `sys:session:revoked` | 被吊销的 JWT `tokenId` (`jti`) -> `TRUE` | 登出、改密、管理员踢下线或查询发现已过期/已吊销 | 写后 15 分钟自动过期（数据库仍保留最终权威状态） |

---

## 三、全链路 `TraceId` 透传 (`TraceIdFilter` + `MdcTaskDecorator`)

V4 在 `common/trace/TraceIdFilter.java`（标注 `@Order(Ordered.HIGHEST_PRECEDENCE)`）为每个 HTTP 请求注入全链路追踪 ID：

1. **入口生成/继承**：优先读取请求头 `X-Trace-Id`（便于网关或前端联调透传）；若为空则生成 16 位十六进制随机 ID。
2. **日志与响应绑定**：写入 SLF4J `MDC.put("traceId", traceId)`，同时在响应头回传 `X-Trace-Id`；`application.yml` 控制台日志模板内置 `[%X{traceId:-}]`。
3. **跨线程透传 (`MdcTaskDecorator`)**：`AsyncConfig` 将 `MdcTaskDecorator` 挂载到全部 4 个执行器上。提交异步任务时自动 `MDC.getCopyOfContextMap()`，子线程执行前注入、执行后在 `finally` 恢复原上下文，确保异步写入 `sys_audit_log`、`sys_login_log` 与 `ai_query_log` 的记录共享同一个 `traceId`。

---

## 四、三大声明式 AOP 治理切面 (`common/aspect/`)

### 1. `@RateLimit` — 基于 Caffeine 的滑动窗口限流 (`RateLimitAspect`)
* **注解参数**：`key`（自定义键，默认方法签名）、`permitsPerMinute`（默认 `30`）、`scope`（`USER` / `IP` / `GLOBAL`）。
* **实现原理**：内部维护容量 `50,000`、写后 `1 分钟` 过期的 Caffeine 计数器 `Cache<String, AtomicInteger>`；超出阈值抛出 `ErrorCode.TOO_MANY_REQUESTS` 并累加全局 `totalBlocked` 指标（展示于 `/monitor/server`）。
* **内置落地点**：
  * `POST /api/auth/login`：`@RateLimit(key = "auth:login", permitsPerMinute = 30, scope = Scope.IP)`（防暴力破解）
  * `POST /api/rag/chat` & `/chat/stream`：`20 次/分钟/USER`（防刷大模型 Token）
  * `POST /api/rag/chat/extract-oa`：`15 次/分钟/USER`

### 2. `@PreventDuplicate` — 参数指纹防重复提交 (`PreventDuplicateAspect`)
* **注解参数**：`seconds`（锁定窗口，默认 `3` 秒）。
* **实现原理**：组合 `userId + requestURI + SHA-256(序列化参数前 8 字节)` 生成防重锁 Key，利用 Caffeine 自定义 `Expiry` 策略与 `asMap().putIfAbsent(lockKey, ttlNanos)` 实现原子抢锁；重复提交直接抛出 `ErrorCode.DUPLICATE_SUBMIT`。
* **内置落地点**：`POST /api/oa/approvals`（发起审批）、`POST /api/oa/approvals/tasks/{taskId}/complete`（办理审批任务），杜绝前端双击导致重复发起 Flowable 实例。

### 3. `@AuditLog` — 全链路操作审计切面 (`AuditLogAspect`)
* **注解参数**：`module`（如 `ADMIN`/`RBAC`/`DICT`/`STORAGE`/`FILE`/`MONITOR`/`OA`）、`action`（如 `KICK_SESSION`/`ASSIGN_ROLE_MENUS`）。
* **采集内容**：自动捕获 `traceId`、操作人、HTTP Method、URI、客户端 IP、**经 `MaskingUtil.maskJson` 脱敏并截断至 1500 字符的入参**、执行耗时 `costMs`、状态 (`SUCCESS`/`FAIL`) 及异常信息（截断至 500 字符），通过 `AuditEventSink` 异步投递至 `auditLogExecutor` 落库。

---

## 五、JWT `jti` 签发与 `OnlineSessionService` 实时吊销

传统无状态 JWT 最大的痛点是「签发后无法在过期前强制踢人」。V4 为每个 JWT 写入唯一 `jti` (`tokenId`)，结合 `sys_online_session` 表与 `sys:session:revoked` Caffeine 缓存实现毫秒级实时吊销：

```mermaid
sequenceDiagram
    autonumber
    participant Client as 前端浏览器
    participant Filter as JwtAuthenticationFilter
    participant OSS as OnlineSessionService
    participant Cache as Caffeine (sys:session:revoked)
    participant DB as PostgreSQL (sys_online_session)
    participant Admin as 管理员 (/monitor/online)

    Note over Client,DB: 1. 登录签发阶段
    Client->>OSS: POST /api/auth/login
    OSS->>DB: INSERT sys_online_session (token_id=jti, revoked=false, expire_at)
    OSS-->>Client: 返回含 jti 的 JWT (24h 有效)

    Note over Client,DB: 2. 正常请求校验阶段
    Client->>Filter: 携带 Authorization: Bearer <JWT>
    Filter->>OSS: isTokenRevoked(jti)
    OSS->>Cache: 查询是否命中吊销黑名单
    Cache-->>OSS: 未命中 -> 查 DB 确认未吊销且未过期
    OSS->>OSS: loadPermissions(roleCode) (命中 sys:role:perms 缓存)
    OSS->>DB: touchSession(jti) (内存 60 秒节流刷新 last_active_at)
    Filter-->>Client: 放行进入业务控制器

    Note over Admin,Client: 3. 管理员强制踢下线 / 主动登出 / 改密踢他端
    Admin->>OSS: POST /api/monitor/online/{tokenId}/kick
    OSS->>DB: UPDATE sys_online_session SET revoked = TRUE
    OSS->>Cache: PUT (tokenId -> TRUE) 立即生效
    Client->>Filter: 再次携带旧 JWT 发起请求
    Filter->>OSS: isTokenRevoked(jti)
    OSS->>Cache: 命中 TRUE（O(1) 零库查询）
    Filter-->>Client: 清空 SecurityContext -> 返回 401 Unauthorized，前端强制跳转登录页
```

**性能优化细节**：`touchSession(tokenId)` 内部维护了 `ConcurrentHashMap<String, Long> lastTouchMap`，对同一会话每 **60 秒** 最多执行一次 `UPDATE last_active_at`（超过 5000 条自动清理），避免高频请求打爆数据库写 IOPS。

---

## 六、RBAC 菜单/按钮权限、数据范围与账号防爆破

### 1. 细粒度权限校验 (`PermissionService` `@Service("ss")`)
* `JwtAuthenticationFilter` 解析 JWT 后调用 `loadPermissions(roleCode)`，将 `ROLE_<roleCode>` 与该角色拥有的全部 `sys_menu.perms` 注入 `SecurityContextHolder`。
* 控制器通过 `@PreAuthorize("@ss.hasPerm('sys:user:edit')")` 或 `@ss.hasAnyPerm(...)` 进行方法级拦截；`ADMIN` 角色自动放行所有权限码。
* 前端登录后调用 `GET /api/auth/menus`，同时拿到动态侧栏菜单树与按钮权限码列表，实现前后端双重权限控制。

### 2. 四级数据范围 (`sys_role.data_scope`)
| 枚举值 | 含义 | 典型角色 | 业务表现 |
| :--- | :--- | :---: | :--- |
| `ALL` | 全部数据权限 | `ADMIN` | 查看全部门文档（含 `ADMIN_ONLY`）、全量审批单与全站 AI 审计 |
| `DEPT_AND_CHILD` | 本部门及子部门 | `MANAGER` | 审批与管理本部门及下属研发组数据，查看 AI 提问审计 |
| `DEPT` | 仅本部门 | `FINANCE` | 召回本部门密级文档（如财务保密细则），复核财务节点审批 |
| `SELF` | 仅本人数据 | `EMPLOYEE` | 仅查看个人发起的审批、个人会话与个人 AI 提问记录 |

### 3. 登录防爆破自动锁定 (`AuthService`)
* 密码校验失败时递增 `sys_user.login_fail_count`，达到 `security.login_max_failures`（默认 **5 次**）后自动设置 `locked_until = now + security.lock_minutes`（默认 **15 分钟**），并记入 `sys_login_log`。
* 锁定期间拒绝登录并抛出 `AUTH_ACCOUNT_LOCKED`；管理员可在「用户与部门」页面点击解锁（`POST /api/admin/users/{id}/unlock`），登录成功后自动清零失败计数。

---

## 七、敏感脱敏 (`MaskingUtil`) 与文件上传安全 (`StorageFileService`)

1. **敏感数据脱敏 (`common/util/MaskingUtil.java`)**：
   * `maskSecret(val)`：长度 ≤ 4 返回 `****`，否则保留首尾各 2 位（如 `sk****9a`），用于 `sys_storage_config.secret_key` 接口返回；更新配置时若入参包含 `****` 则自动跳过覆盖原密钥。
   * `maskJson(json)`：正则匹配 `password`、`oldPassword`、`newPassword`、`secretKey`、`accessKey`、`apiKey`、`token` 字段并替换为 `****`，确保 `sys_audit_log.request_params` 绝不落盘明文凭证。
2. **文件上传五重防护 (`StorageFileService.uploadFile`)**：
   * **文件名路径穿越清洗**：统一将 `\` 转为 `/`，剥离目录前缀并移除 `..`。
   * **动态白名单校验**：读取 `sys_config` 中的 `file.allowed_exts`（默认 `pdf,doc,docx,md,txt,xls,xlsx,png,jpg,jpeg`），拒绝无后缀或可执行脚本。
   * **体积双层拦截**：Servlet `multipart.max-file-size=20MB` + 业务层 `file.max_size_mb` 动态上限。
   * **UUID 物理重命名 + 按月分目录**：存储为 `<localDir>/<module>/<yyyyMM>/<uuid>.<ext>`，杜绝同名覆盖与静态脚本直执行。
   * **SHA-256 完整性指纹**：落库 `sys_file_record.sha256` 供审计溯源与去重检索。

---

## 八、优雅停机与 HikariCP 连接池调优

```yaml
server:
  shutdown: graceful
spring:
  lifecycle:
    timeout-per-shutdown-phase: 20s
  datasource:
    hikari:
      pool-name: YosooHikariPool
      maximum-pool-size: ${DB_POOL_MAX:15}
      minimum-idle: 3
      connection-timeout: 10000
      idle-timeout: 300000
      max-lifetime: 1200000
```
* **连接池精算**：生产 PostgreSQL 配置 `max_connections=50`，后端 `DB_POOL_MAX` 默认 `15`（2C2G 推荐 `10~12`），留足余量给 Flowable 引擎、运维 `psql` 与备份脚本；`max-lifetime=20min` 防止云数据库空闲断连导致陈旧连接报错。
* **优雅停机链路**：收到 `SIGTERM` -> Tomcat 停止接收新请求 -> 等待在途 HTTP/SSE 请求（最多 20s）-> `aiExecutor`/`docIndexExecutor`/`auditLogExecutor` 等待队列完成（最多 15s）-> 安全关闭 HikariCP。

---

## 九、务实的 2C2G 单机容量评估与水平扩容指南

为了避免盲目高估单机承载能力，以下给出基于 V4 实际内存与连接池配额的 **诚实容量边界**：

| 维度 | 阿里云 2C2G 单机实测安全水位 | 瓶颈点说明 |
| :--- | :--- | :--- |
| **注册用户 / 部门规模** | 500 ~ 2,000 人 | PostgreSQL 与 Caffeine 缓存几乎无压力 |
| **同时在线活跃用户** | 50 ~ 150 人 | 普通 CRUD 走虚拟线程 + Caffeine，CPU 占用极低 |
| **并发 AI SSE 流式问答** | **10 ~ 16 并发流** | 受 `aiExecutor` 最大线程数 (`16`) 与上游大模型 API RPM/TPM 限额约束 |
| **知识库文档规模（BM25 模式）** | 500 ~ 3,000 篇文档（约 1~5 万切片） | BM25 内存打分在万级切片内毫秒级响应；超 5 万切片建议开启 PgVector HNSW |
| **大文件并发解析上传** | **2 ~ 4 并发** | Tika 解析大型 PDF/Excel 消耗瞬时堆内存（`-Xmx640m`），大并发需升配至 4C8G |

### 水平扩容演进三步走（从 2C2G 走向集群高可用）

1. **阶段一：垂直升配（4C8G 单机，承载 500+ 在线 / 万级文档）**
   * 将后端 `JAVA_OPTS` 调整为 `-Xms1g -Xmx3g`，`DB_POOL_MAX=30`，PostgreSQL `shared_buffers=1GB`、`max_connections=150`；开启 PgVector 向量检索。
2. **阶段二：存储与数据库外置（解耦无状态应用层）**
   * 数据库迁移至托管 RDS PostgreSQL（开启读写分离与自动备份）；
   * 文件存储从 `LOCAL` 切换至 **MinIO / 阿里云 OSS**，消除本地卷单点依赖。
3. **阶段三：多副本水平扩容（2+ Backend 实例 + Nginx/SLB）**
   * 引入 **Redis** 替换 Caffeine 本地状态（缓存、`@RateLimit` 令牌桶、`@PreventDuplicate` 分布式锁、`sys:session:revoked` 黑名单）；
   * 前端 Nginx / SLB 开启 `proxy_buffering off` 转发至多台后端实例；Flowable 集群开启乐观锁与异步作业锁即可实现全栈高可用。
