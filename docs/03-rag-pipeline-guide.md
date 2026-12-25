# 03 - 企业级 RAG 全链路详解（对应代码逐行导读）

这份文档把前面讲过的 RAG 理论术语，**一一映射到 `backend/src/main/java/com/yosoo/rag/module/rag/` 中的真实 Java 类**，方便你边看代码边彻底掌握。

---

## 一、离线入库流水线（文档 -> 向量库）

核心代码位置：`KnowledgeDocService.uploadAndIndex(...)`

```text
MultipartFile (PDF/Word/MD)
   │
   ▼ 1. 文档解析 (Apache Tika)
TikaDocumentReader -> 提取纯文本 List<Document>
   │
   ▼ 2. 文本切片 (Chunking)
TokenTextSplitter (chunkSize=500) -> 切分为多个语义块
   │
   ▼ 3. 元数据与 ACL 标签注入
每个 chunk 写入 metadata: { docId, title, deptId, visibility, securityLvl }
   │
   ▼ 4. 向量化并写入 PgVector
vectorStore.add(chunks) -> 调用 Embedding 模型转为向量 -> 存入 kb_vector_store
```

### 关键知识点
* **为什么不用 `String.split("\n")` 粗暴切片？**
  不同文档排版差异极大，按 Token 长度切片（`TokenTextSplitter`）可以精准控制每次喂给大模型的上下文长度，避免超长报错或语义被截断。
* **为什么要同时写 `kb_document` 和 `kb_vector_store`？**
  向量表里一条文档会被拆成几十个切片，不适合用来做“文档管理列表页”和“分页展示”。用关系表管文档元数据、用向量表管切片检索，是企业级 RAG 的标准双表架构。

---

## 二、在线检索与 ACL 权限隔离（最核心的面试亮点）

核心代码位置：
* 权限表达式构造：`AclFilterBuilder.buildVectorFilter(LoginUser user)`
* 检索与问答编排：`RagChatService.retrieveAuthorizedCitations(...)`

### 为什么必须在检索层做 ACL 过滤？
很多新手会把全公司文档检索出来，再在 Prompt 里写“如果用户不是财务部，请不要告诉他财务机密”——这在生产环境是**致命安全漏洞**（极易被 Prompt 注入套出机密）。

本脚手架的做法是在调用 `vectorStore.similaritySearch(...)` 时，直接把过滤条件编译为 PostgreSQL 的 `WHERE metadata->>'...'` SQL 条件：
```java
// AclFilterBuilder.java 核心逻辑
FilterExpressionBuilder b = new FilterExpressionBuilder();
return b.or(
        b.eq("visibility", "PUBLIC"),
        b.and(
                b.eq("visibility", "DEPT"),
                b.eq("deptId", user.getDeptId())
        )
).build();
```
* **研发员工（deptId=2）** 查询“大额对公转账 U-Key 规定”时，数据库在算向量相似度之前就把财务部（deptId=3, DEPT）的切片彻底过滤掉了，**大模型根本看不到机密内容**。
* **财务人员（deptId=3）或管理员（ADMIN）** 提问同一个问题，就能正常召回并回答。

---

## 三、防幻觉 Prompt 与 SSE 流式输出

1. **System Prompt 严格约束**：在 `RagChatService.SYSTEM_PROMPT` 中明确要求大模型“只能依据参考企业制度回答，未检索到则如实告知并列出引用标题”。
2. **SSE（Server-Sent Events）流式推送**：
   * 接口：`POST /api/rag/chat/stream`（返回 `MediaType.TEXT_EVENT_STREAM_VALUE`）
   * 推送顺序设计得很贴心：
     1. 先发送 `event: citations`：前端立刻渲染出“参考来源卡片”；
     2. 再持续发送 `event: message`：后端把大模型 `stream().content()` 吐出的每个字实时推给浏览器；
     3. 最后发送 `event: done` 通知流结束。

---

## 四、如何从演示 Mock 模式切换到真实大模型？

打开项目根目录的 `.env`（复制自 `.env.example`）：
```env
AI_MOCK_ENABLED=false
AI_BASE_URL=https://api.deepseek.com        # 或通义千问兼容地址 / 硅基流动 / 本地 Ollama
AI_API_KEY=sk-你的真实Key
AI_CHAT_MODEL=deepseek-chat
AI_EMBEDDING_MODEL=text-embedding-3-small   # 注意：若换用 1024 维模型（如 bge-m3），同步改 AI_EMBEDDING_DIMENSIONS=1024
```
重启后端即可零代码修改切换为真实大模型 + `pgvector` 检索！
