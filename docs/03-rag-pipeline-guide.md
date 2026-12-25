# 03 - 企业级 RAG 全链路深度解析（V2 混合检索、Chunk Studio 与 SSE 协议）

本文档深度剖析 YoosooRAG V2 的企业级 RAG 核心引擎，将每一项架构决策与算法细节直接映射到 `backend/src/main/java/com/yosoo/rag/module/rag/` 中的核心类，并重点说明**为何本系统在使用仅支持 Chat 的 DeepSeek API 时依然能够开箱即用实现高精度中文检索**。

---

## 一、RAG V2 全链路架构全景

```mermaid
flowchart TB
    subgraph Offline["1. 离线入库与 Chunk Studio"]
        UP["上传 PDF / Word / MD / TXT"] --> TIKA["Apache Tika 文档解析\n提取 full_content"]
        TIKA --> CHUNKER["TextChunker\n句子边界感知滑动窗口切片"]
        CHUNKER --> DB_CHUNK[("kb_document + kb_chunk\n(含冗余 dept_id / visibility / category_id)")]
        CHUNKER -.->|"AI_EMBEDDING_PROVIDER=openai"| PGV[("kb_vector_store\nPgVector HNSW")]
        STUDIO["Chunk Studio 在线运维\n增/删/改单切片 · 调参一键 Re-index"] <--> DB_CHUNK
        STUDIO -.-> PGV
    end

    subgraph Online["2. 在线混合检索与 ACL 物理隔离"]
        Q["用户提问 + sessionId + categoryId"] --> ACL["AclFilterBuilder\n计算权限范围 (PUBLIC / DEPT / ADMIN)"]
        ACL --> BM25["路径 A: Okapi BM25\n中文 Unigram/Bigram + ASCII 分词"]
        ACL -.->|"启用 Embedding 时并发执行"| VEC["路径 B: PgVector 余弦相似度\nMetadata Filter 物理过滤"]
        DB_CHUNK --> BM25
        PGV -.-> VEC
        BM25 --> RRF["RRF 倒数排名融合\n1 / (60 + rank) + 分数归一化"]
        VEC -.-> RRF
    end

    subgraph Gen["3. 多轮生成、SSE 推送与对话发起 OA"]
        RRF --> PROMPT["拼装 System Prompt (SysConfig热配)\n+ 最近多轮历史 + Top-K 制度引用"]
        PROMPT --> LLM["DeepSeek / OpenAI 兼容 ChatClient"]
        LLM --> SSE["SSE 流式输出\nevent: session / citations / message(JSON) / done"]
        SSE --> MSG[("rag_session + rag_message\n持久化消息与 citations_json")]
        Q -.->|"触发提取草稿"| DRAFT["OaDraftExtractVO 结构化提取\n一键预填 OA 审批表单"]
    end
```

---

## 二、文档解析与句子感知切片 (`TextChunker`)

### 1. 多格式文档解析
在 `KnowledgeDocService` 中采用双通道解析策略：
* **纯文本 / Markdown（`.md`、`.txt`）**：直接按 `UTF-8` 解码，保留原始标题层级与条款编号，零格式损耗。
* **富文本办公文档（`.pdf`、`.docx`、`.doc`、`.xlsx`）**：通过 Spring AI 封装的 `TikaDocumentReader`（底层 Apache Tika）提取纯文本。
* 解析后的完整文本会持久化到 `kb_document.full_content` 字段，这一设计使得管理员后续在 **Chunk Studio** 调整 `chunkSize` / `chunkOverlap` 时，**无需重新上传原文件即可随时一键 Re-index**。

### 2. 为什么自研 `TextChunker` 替代粗暴定长切片？
中文企业制度文档（如《差旅费报销管理制度》）通常以“第 4.1 条……；第 4.2 条……”组织。如果直接按固定字符数一刀切，极易把“一线城市 600 元/晚”和“青岛 500 元/晚”腰斩到两个切片里，导致检索失真。

`TextChunker.split(String text, int chunkSize, int chunkOverlap)` 实现了**三层优先级边界回溯算法**（`findBoundary`）：
1. **文本归一化**：统一换行符 `\r\n -> \n`，将 3 个以上连续空行折叠为双换行 `\n\n`。
2. **安全窗口保护**：强制 `effectiveSize >= 50`，`effectiveOverlap <= effectiveSize / 2`，防止死循环或无效碎片。
3. **三级语义边界回溯**（在 `[start + chunkSize/2, targetEnd]` 区间内从右向左寻找最佳切点）：
   * **第 1 优先级**：段落/换行符 `\n`（尽量保持条款段完整）；
   * **第 2 优先级**：中英文句末标点 `。！？；.!?;`（保证不在句子中间截断）；
   * **第 3 优先级**：从句分隔符 `，,、 \t`（兜底避免拆断英文单词或数字金额）。
4. **重叠滑动窗口**：下一片起点设为 `end - effectiveOverlap` 并跳过前导空白，确保跨段引用上下文连续。

---

## 三、Chunk Studio：切片可视化运维与 Re-index

传统 RAG Demo 往往“上传即黑盒”，一旦某段 PDF 表格解析乱码或制度数字变更，只能整篇删掉重传。YoosooRAG V2 引入显式切片表 `kb_chunk`，提供完整的 **Chunk Studio** 能力：

* **查看文档切片列表**：按 `chunk_index` 顺序展示每个切片的正文与字符数 `char_count`。
* **在线编辑单条切片**：直接修正 Tika 解析出的错别字或补充口语同义词（例如把“二线重点城市”补充标注“青岛/济南”），保存后立即更新 `kb_chunk` 并刷新对应向量索引。
* **手动新增 / 删除切片**：可针对高频员工咨询手动追加 FAQ 切片，或删除页眉页脚、目录等噪声切片。
* **参数调优一键重建索引（Re-index）**：基于 `kb_document.full_content`，在前端调整 `chunkSize`（如从 500 改为 350）和 `chunkOverlap`（如改为 60），后端事务内清空旧切片并按新策略重新切分入库，同步更新 `kb_document.chunk_count`。

---

## 四、检索层 ACL 物理权限隔离 (`AclFilterBuilder`)

企业知识库最大的安全风险不是“回答不好”，而是**越权泄露机密文档**（例如研发员工问出财务部资金调度细则）。绝不能把机密切片塞进 Prompt 里祈求大模型“替你保密”，因为任何简单的 Prompt 注入都能套出上下文。

`AclFilterBuilder` 在**双通道检索的最底层**同时实施物理隔离：

| 角色 / 用户属性 | 关系库切片过滤 (`canAccessChunk`) | PgVector 元数据过滤 (`buildVectorFilter`) |
| :--- | :--- | :--- |
| **`ADMIN` 管理员** | 放行全部文档（若指定 `categoryId` 则限定分类） | 仅附加 `categoryId == ?`（或无过滤） |
| **普通角色** (`EMPLOYEE` / `MANAGER` / `FINANCE`) | 仅放行 `visibility == 'PUBLIC'` 或 `(visibility == 'DEPT' && deptId == user.deptId)` | 编译为 Spring AI `Filter.Expression` 下推至 PostgreSQL `WHERE metadata->>'...'` |

```java
// AclFilterBuilder 核心向量过滤逻辑（同时叠加分类过滤与部门隔离）
FilterExpressionBuilder.Op aclOp = b.or(
        b.eq("visibility", "PUBLIC"),
        b.and(
                b.eq("visibility", "DEPT"),
                b.eq("deptId", user.getDeptId())
        )
);
```

### 典型权限验证实验
* 使用研发员工 `employee`（`deptId=2`）提问：“公司大额对公转账 U-Key 双人复核的规定是什么？” -> 财务保密文档 `visibility=DEPT, deptId=3` 在检索阶段即被物理拦截，大模型收到的参考资料为空，诚实回复权限范围内未检索到。
* 切换财务账号 `finance`（`deptId=3`）提问同一问题 -> 精确命中《财务部核心资金调度与风控保密细则》，给出“超过 50 万元需 U-Key 双人复核与资金总监授权”的准确回答与引用卡片。

---

## 五、混合检索引擎 (`HybridRetriever`)：BM25 + 中文 Bigram + PgVector RRF

### 1. 为什么专门设计支持 DeepSeek Chat API 开箱即用？
国内开发者最常使用的 **DeepSeek 官方 API (`https://api.deepseek.com`) 目前仅提供 `deepseek-chat` 对话模型，并未提供 `/v1/embeddings` 向量化接口**。许多基于 Spring AI 的开源项目在只配置 DeepSeek Key 时会直接启动报错或召回率为 0。

YoosooRAG V2 通过 `AI_EMBEDDING_PROVIDER=none` 与自研 `HybridRetriever` 彻底解决这一痛点：
* **零 Embedding 依赖即可高质量检索**：默认运行 **Okapi BM25 + 中文字符 Bigram 分词**，无需额外购买第二家 Embedding 服务商的 Key，也不用在 2C2G 服务器上本地跑占满内存的向量模型。
* **有 Embedding 时自动无感升级为双路混合检索**：一旦你在 `.env` 中配置了硅基流动（`BAAI/bge-m3`）、OpenAI 或 Ollama，并将 `AI_EMBEDDING_PROVIDER=openai`，`HybridRetriever` 会通过 `ObjectProvider<VectorStore>` 自动感知 `VectorStore` Bean 并开启 **BM25 + PgVector RRF 融合检索**！

### 2. 中文分词与 Okapi BM25 打分细节
`HybridRetriever.tokenize(String text)` 对中文制度检索做了针对性优化，无需引入沉重的外部词典：
* **ASCII 词与数字条款 (`w:`)**：正则 `[a-z0-9]+(?:\.[a-z0-9]+)?` 完整提取 `4.1`、`5000`、`u-key` 等条款编号与金额，权重 **`2.2`**。
* **中文双字 Bigram (`b:`)**：对连续汉字生成相邻 2-gram（如“住宿标准” -> `住宿`、`宿标`、`标准`），大幅降低单字误匹配，权重 **`2.0`**。
* **中文去停用词单字 Unigram (`u:`)**：剔除 `STOP_CHARS`（的、了、是、请、问、帮等 80+ 高频虚词），保留实义单字作为召回补充，权重 **`0.35`**。
* **标题加权**：构建倒排词频时将 `doc.title + " " + chunk.content` 合并索引，提升制度名称命中的相关性。
* **Okapi BM25 公式**（参数 $k_1 = 1.5,\; b = 0.75$）：
  $$\text{Score}(Q, D) = \sum_{t \in Q} w(t) \cdot \ln\left(\frac{N - df_t + 0.5}{df_t + 0.5} + 1\right) \cdot \frac{tf_{t,D} \cdot (k_1 + 1)}{tf_{t,D} + k_1 \cdot \left(1 - b + b \cdot \frac{|D|}{\text{avgdl}}\right)}$$
  过滤得分 `< 0.25` 的低相关噪声切片，避免无关片段污染 Prompt。

### 3. RRF（倒数排名融合）与分数归一化
当 BM25 列表与 PgVector 语义检索列表同时有结果时，由于 BM25 分数无上界而余弦相似度在 `[0, 1]` 之间，不能直接相加，必须使用行业标准的 **Reciprocal Rank Fusion (RRF, $k=60$)**：
$$\text{RRF}(d) = \frac{1}{60 + \text{rank}_{\text{BM25}}(d)} + \frac{1}{60 + \text{rank}_{\text{Vector}}(d)}$$
最终按配置参数 `rag.top_k`（从 `sys_config` 实时读取，默认 4）截断，并将得分平滑归一化至 `[0, 0.99]` 返回给前端溯源卡片展示。

---

## 六、多轮会话持久化与 SSE JSON Token 流式协议

### 1. 多轮会话管理 (`rag_session` + `rag_message`)
* 每个用户拥有独立的会话列表（支持新建、按分类限定范围、重命名、删除）。
* 发起提问时，若未传 `sessionId` 会自动创建新会话并以首句作为标题；后端将历史最近对话轮次注入上下文，支持连续追问（例如先问“青岛住宿标准是多少？”，再追问“那如果超标了需要谁审批？”）。
* 回答完成后，将助手完整 Markdown 文本与引用列表 JSON (`citations_json`) 落库至 `rag_message`。

### 2. SSE 事件帧协议 (`POST /api/rag/chat/stream`)
后端使用 Spring MVC `SseEmitter` 异步推送，响应头为 `text/event-stream;charset=UTF-8`，事件时序如下：

| 顺序 | Event 名称 | Data 格式 | 前端处理行为 |
| :---: | :--- | :--- | :--- |
| 1 | `session` | `{"sessionId": 12, "title": "..."}` | 绑定当前会话 ID 并刷新左侧会话列表 |
| 2 | `citations` | `[{"docId":1,"chunkId":2,"title":"...","snippet":"...","score":0.95}]` | **立即在回答气泡上方渲染引用溯源卡片**（零等待体感） |
| 3 | `message` | `{"content": "增量文本token"}` | 逐段追加渲染 Markdown 内容 |
| 4 | `done` | `[DONE]` | 结束打字机光标状态并完成持久化同步 |

> [!IMPORTANT]
> **为什么 `message` 事件使用 JSON 封装而不是裸字符串？**
> 根据 W3C EventSource 规范，裸 `data:` 行首的单个空格会被解析器剥离，且包含换行符 `\n` 的 Token 会被拆分成多行，极易破坏大模型输出的 Markdown 表格、代码块缩进与段落空行。采用 JSON 封装（如 `{"content":"...\n"}`）后，空格与换行符可 100% 无损还原！
> 同时，生产环境 Nginx 必须在 `/api/` 路由上显式配置 `proxy_buffering off; proxy_cache off; add_header X-Accel-Buffering no;`，详见 [deploy/nginx.conf](../deploy/nginx.conf)。

---

## 七、对话式 OA 审批草稿提取（Copilot -> OA 闭环）

除了制度问答，员工还可以直接在智能问答工作台用自然语言发起业务诉求，例如：
* *“帮我拟一张明天去青岛出差 2 晚、预计住宿餐饮总计 1200 元的差旅报销单，参加工业互联网展会”*
* *“我要请 4 天年假回老家探亲”*
* *“研发部申请采购 2 台 4K 显示器，预算 4600 元，已对比京东自营和戴尔直供两家报价”*

后端调用大模型结构化输出（附带正则/关键词规则兜底），将自然语言解析为标准 `OaDraftExtractVO`：
```json
{
  "bizType": "EXPENSE",
  "title": "青岛工业互联网展会差旅报销",
  "amount": 1200.00,
  "city": "青岛",
  "days": 2,
  "leaveType": null,
  "itemSpec": null,
  "reason": "参加工业互联网展会，出差2晚住宿及餐饮费用"
}
```
前端收到草稿后展示结构化确认卡片，点击**“一键带入审批表单”**即可跳转至 OA 审批中心并自动回填所有字段，真正打通 **“问制度 -> 填单据 -> AI 预审 -> 走流程”** 的完整闭环。
