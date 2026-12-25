# 05 - 脚手架二次开发规范与进阶迭代路线图

你现在手里已经拥有了一套干净、可编译、可直接上 GitHub 的企业级脚手架骨架。后续开发新功能，请遵循以下规范与路线图逐步迭代，让项目含金量持续飙升。

---

## 一、如何基于本脚手架新增一个业务模块？（例如：请假 / 采购 / 合同审查）

只需要按固定的 4 步“套模板”：

1. **建表**：在 `sql/init.sql` 新增业务表（推荐表名带模块前缀，如 `oa_contract_review`）。
2. **建包**：在 `backend/src/main/java/com/yosoo/rag/module/` 下新建模块目录，固定 4 个子包：
   * `entity/`：MyBatis-Plus 实体类
   * `mapper/`：继承 `BaseMapper<T>`（启动类已自动 `@MapperScan("com.yosoo.rag.module.**.mapper")`）
   * `dto/`：请求与响应对象（用 `@NotBlank` / `@NotNull` 做参数校验）
   * `service/` & `controller/`：业务编排与 REST 接口（返回 `Result<T>`，加 `@Tag` / `@Operation` 自动生成 Swagger 文档）
3. **挂流程（如需审批）**：在 `backend/src/main/resources/processes/` 新增 `.bpmn20.xml`，Flowable 启动时自动部署。
4. **加前端页面**：在 `frontend/src/views/` 新增页面并在 `router/index.ts` 与 `MainLayout.vue` 菜单中注册。

---

## 二、高含金量进阶迭代路线图（每完成一项都是简历大亮点）

### Phase 1：基础跑通与真实大模型接入（第 1 周）
- [ ] 配置真实 API Key（如 DeepSeek / 通义千问 / 硅基流动 / 本地 Ollama），关闭 `AI_MOCK_ENABLED` 跑通真实 `pgvector` 检索。
- [ ] 在前端 `RagChatView.vue` 切换调用 `/api/rag/chat/stream`（`fetch` + `ReadableStream`）实现真正的打字机流式渲染。
- [ ] 完善知识库删除时同步删除 `kb_vector_store` 对应切片（避免出现“幽灵向量”）。

### Phase 2：企业级 RAG 检索精度升级（第 2~3 周，面试高分项）
- [ ] **混合检索（Hybrid Search）**：利用 PostgreSQL 自带的 `tsvector` 全文检索（BM25）+ `pgvector` 语义检索做双路召回，用 **RRF（倒数排名融合）** 合并结果，解决制度编号/专有名词搜不准的问题。
- [ ] **Rerank 重排**：接入 BGE-Reranker 或硅基流动 Rerank API，将 Top-20 粗排结果精排为 Top-4。
- [ ] **多轮对话记忆**：使用 Redis 存储 `sessionId -> 最近 6 轮对话历史`，并在检索前增加 **Query Rewrite（查询改写）**。

### Phase 3：AI-OA 深度智能化与工程化加固（第 4 周）
- [ ] **Tool Calling 对话发起流程**：注册 Spring AI `@Tool` 方法，让员工在聊天框输入“帮我提交一张明天去北京出差 2 晚预计 1100 元的报销单”，AI 自动解析参数并触发审批流。
- [ ] **异步文档解析队列**：接入 RabbitMQ / Spring `@Async`，解决大 PDF 上传时 HTTP 请求阻塞问题，支持前端轮询进度。
- [ ] **对象存储 MinIO**：将上传的原始 PDF/Word 存入 MinIO，在引用溯源卡片中支持点击直接预览原文件。
- [ ] **审批历史与流程图高亮**：封装 Flowable `HistoryService`，在前端展示每个节点的审批人、审批意见、耗时与流程图高亮。
