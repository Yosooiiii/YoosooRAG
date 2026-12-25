# 03 - 企业级 RAG 全链路深度解析（V3 混合检索、ACL 调试沙箱、Prompt 库与公文闭环）

本文档深度剖析 YoosooRAG V3 的企业级 RAG 引擎，覆盖 **Tika 解析 & 在线 Markdown 入库 -> `TextChunker` 切片 -> Chunk Studio -> `HybridRetriever` 混合检索 -> Retrieval & ACL 调试沙箱 -> 多轮 SSE / Prompt 模板 / 反馈导出 -> AI 公文工作台入库闭环**。

---

## 一、RAG V3 全链路架构全景

```mermaid
flowchart TB
    subgraph Offline["1. 多源入库与 Chunk Studio"]
        UP["上传 PDF/Word/MD/TXT\n或 在线新建 Markdown"] --> TIKA["Apache Tika 解析\n提取 full_content"]
        DOCSTUDIO["AI 公文工作台 (/doc-studio)\nAI 起草 + 合规审查 -> 一键发布"] --> CHUNKER
        TIKA --> CHUNKER["TextChunker\n句子边界感知滑动窗口切片"]
        CHUNKER --> DB_CHUNK[("kb_document + kb_chunk\n含冗余 ACL 与分类标签")]
        CHUNKER -.->|"AI_EMBEDDING_PROVIDER=openai"| PGV[("kb_vector_store\nPgVector HNSW")]
        STUDIO["Chunk Studio\n单切片修订 · 批量删除 · 一键 Re-index"] <--> DB_CHUNK
    end

    subgraph Online["2. 在线混合检索与 ACL 调试沙箱"]
        Q["提问 + sessionId + categoryId"] --> ACL["AclFilterBuilder\n物理权限隔离 (PUBLIC / DEPT / ADMIN)"]
        ACL --> BM25["路径 A: Okapi BM25\n中文 Unigram/Bigram + ASCII 分词"]
        ACL -.->|"启用 Embedding 时并发"| VEC["路径 B: PgVector 余弦相似度\nMetadata Filter 下推"]
        DB_CHUNK --> BM25
        PGV -.-> VEC
        BM25 --> RRF["RRF 倒数排名融合\n1 / (60 + rank) + 归一化"]
        VEC -.-> RRF
        SANDBOX["V3 Retrieval & ACL Debug Sandbox\nPOST /api/rag/debug/search\n模拟任意角色/部门查看耗时与拦截数"] <--> ACL
        SANDBOX <--> RRF
    end

    subgraph Gen["3. 多轮 SSE、Prompt 模板与业务联动"]
        PROMPT_LIB[("rag_prompt_template\n快捷模板库 + 热度计数")] --> Q
        RRF --> PROMPT["拼装 System Prompt (SysConfig热配)\n+ 多轮记忆 + Top-K 制度引用"]
        PROMPT --> LLM["DeepSeek / OpenAI 兼容 ChatClient"]
        LLM --> SSE["SSE 流式输出\nsession -> citations -> message(JSON) -> done"]
        SSE --> MSG[("rag_session + rag_message\n含 citations_json & feedback 赞/踩")]
        MSG --> EXPORT["导出对话为 Markdown (.md)"]
        Q -.->|"触发抽取草稿"| DRAFT["OaDraftExtractVO 结构化抽取\n一键带入 OA 审批表单"]
    end
```

---

## 二、多源文档入库与句子感知切片 (`TextChunker`)

### 1. 三种知识入库方式（V3 全面打通）
1. **文件上传解析 (`POST /api/rag/docs/upload`)**：`.md`/`.txt` 按 UTF-8 直读，`.pdf`/`.docx`/`.xlsx` 由 `TikaDocumentReader` 提取全文。
2. **在线创建 Markdown (`POST /api/rag/docs/create-text`，V3 新增)**：无需先在本地建文件，管理员可直接在知识库页面编写/粘贴规范条款 Markdown，实时切分入库。
3. **AI 公文工作台定稿一键发布 (`POST /api/doc-studio/drafts/{id}/publish-kb`，V3 新增)**：在 `/doc-studio` 由 AI 起草并通过合规审查的制度/通知，点击按钮直接发布为正式知识库文档并触发 `TextChunker` 自动切片，实现“生产文档 -> 沉淀知识”的无缝闭环。

### 2. `TextChunker` 三级语义边界回溯算法
`TextChunker.split(text, chunkSize, chunkOverlap)` 先规范换行符，保护 `effectiveSize >= 50` 且 `effectiveOverlap <= effectiveSize / 2`，然后在 `[start + chunkSize/2, targetEnd]` 窗口内从右向左按优先级寻找自然断句点：
1. **段落/换行符** (`\n`)；
2. **中英文句末标点** (`。！？；.!?;`)；
3. **从句分隔符** (`，,、 \t`)。
避免将关键金额标准或制度条款腰斩，同时将原文存入 `kb_document.full_content`，支撑 Chunk Studio 随时按新参数一键 **Re-index**，以及文档列表勾选**批量删除 (`POST /api/rag/docs/batch-delete`)**。

---

## 三、检索层 ACL 物理隔离与 V3 调试沙箱

### 1. `AclFilterBuilder` 双通道物理隔离
* **管理员 (`ADMIN`)**：可访问全部文档（如指定 `categoryId` 则限定分类）。
* **普通用户**：仅允许检索 `visibility == 'PUBLIC'` 或 `(visibility == 'DEPT' && deptId == user.deptId)`。
* 该规则同时在关系切片过滤 (`canAccessChunk`) 与 PgVector 元数据过滤 (`buildVectorFilter`) 生效，机密内容在进入大模型上下文之前即被物理拦截。

### 2. V3 Retrieval & ACL Debug Sandbox (`POST /api/rag/debug/search`)
为了让开发者、管理员与面试官**直观验证检索质量与权限隔离效果**，V3 在知识库页面新增了**检索与权限模拟调试沙箱**，底层由 `HybridRetriever.debugRetrieve(...)` 驱动，返回完整的 `RagDebugSearchVO` 诊断指标：
* `latencyMs`：本次检索端到端耗时（毫秒）；
* `totalChunksScanned`：库内扫描的总切片数；
* `allowedChunks` / `filteredOutCount`：当前角色允许检索的切片数 vs **被 ACL 物理拦截剔除的切片数**；
* `simulatedRole` / `simulatedDeptId`：管理员可直接在沙箱中切换模拟 `EMPLOYEE (dept=2)` vs `FINANCE (dept=3)`，无需反复退出重新登录即可当场验证“研发查不到财务 U-Key 保密条款、财务能精准召回”；
* `results`：每条命中切片的文档标题、可见范围、BM25/RRF 最终归一化得分与高亮正文片段。

---

## 四、混合检索引擎 (`HybridRetriever`)：原生兼容 DeepSeek Chat API

* **为什么默认 `AI_EMBEDDING_PROVIDER=none` 依然高精度？**
  DeepSeek 官方 API 仅提供 `deepseek-chat` 对话接口，不提供 `/v1/embeddings`。`HybridRetriever` 内置 **Okapi BM25 ($k_1=1.5,\; b=0.75$) + 中文 Bigram/Unigram + ASCII 词项分词器**：
  * ASCII 词/数字条款 (`w:`，如 `4.1`、`5000`、`u-key`)：权重 **`2.2`**；
  * 中文相邻双字 Bigram (`b:`，如 `住宿`、`标准`)：权重 **`2.0`**；
  * 去停用词后的中文单字 Unigram (`u:`)：权重 **`0.35`**；
  * 索引文本拼接 `doc.title + " " + chunk.content`，并过滤得分 `< 0.25` 的低相关片段。
* **自动 RRF 升级**：一旦配置了支持 Embedding 的网关（如硅基流动 `BAAI/bge-m3` 或 Ollama）并设置 `AI_EMBEDDING_PROVIDER=openai`，系统自动并发执行 BM25 与 PgVector 检索，再以 **RRF ($k=60$)** 公式融合：
  $$\text{RRF}(d) = \frac{1}{60 + \text{rank}_{\text{BM25}}(d)} + \frac{1}{60 + \text{rank}_{\text{Vector}}(d)}$$

---

## 五、多轮 SSE Copilot、Prompt 模板库、反馈与导出

1. **SSE JSON Token 流式协议 (`POST /api/rag/chat/stream`)**：
   按序推送 `session` -> `citations`（立即渲染来源卡片） -> `message`（JSON 封装的增量 Token，防止 SSE 规范吞掉行首空格与 `\n` 破坏 Markdown 排版） -> `done`。
2. **快捷 Prompt 提示词模板抽屉 (`rag_prompt_template`)**：
   内置 6 条覆盖差旅/请假/采购/合同/OA 抽取/ACL 验证的企业模板，支持通过 `/api/rag/prompts` 增删改查，点击填入输入框时自动调用 `POST /api/rag/prompts/{id}/use` 累加使用热度。
3. **消息质量反馈 (`POST /api/rag/messages/{id}/feedback`)**：
   每条助手回复支持点赞 (`UP`) / 点踩 (`DOWN`) / 取消，持久化在 `rag_message.feedback`，为后续知识库切片调优提供数据闭环。
4. **一键导出 Markdown (`GET /api/rag/sessions/{id}/export`)**：
   将整段多轮问答及每条回复对应的制度引用溯源打包为标准 `.md` 文件下载留档。
5. **对话式 OA 审批草稿抽取 (`POST /api/rag/chat/extract-oa`)**：
   自动将员工的自然语言申请提取为 `OaDraftExtractVO`（支持报销/请假/采购/合同四类），一键跳转并预填 OA 审批表单。
