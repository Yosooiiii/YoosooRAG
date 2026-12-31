# YoosooRAG 模块化可插拔架构与跨系统嵌入 SDK 指南

## 1. 模块化边界设计（高内聚、可独立抽取）

后端采用按业务域垂直切分的模块化单体（Modular Monolith）架构，支持**按环境变量一键裁剪启用模块**，也可零阻力物理拆分为独立微服务：

| 业务模块 | 后端包路径 | 独立数据表 | 启用开关环境变量 | 独立抽取难度 |
| :--- | :--- | :--- | :--- | :--- |
| **合同引擎 + 原子组件工坊** | `module/docstudio` | `doc_contract_template`, `doc_contract_component` | `YOSOO_MODULE_DOCSTUDIO=true` | 极低（2 张表 + 3 个 Service） |
| **帆软风格智能 BI 看板** | `module/bi` | 只读聚合业务表（无新增表） | `YOSOO_MODULE_BI=true` | 极低（2 个类，可对接任意库） |
| **OA 审批与低代码表单** | `module/oa` | `oa_approval_order`, `oa_form_template`, `ACT_*` | `YOSOO_MODULE_OA=true` | 低（内嵌 Flowable 7） |
| **企业 RAG 知识库与问答** | `module/rag` | `kb_document`, `kb_chunk`, `kb_vector_store`, `ai_query_log` | `YOSOO_MODULE_RAG=true` | 低（独立检索管线） |

> 示例：若只需将本项目部署为**纯合同引擎服务**，在 `docker-compose` 环境变量中设置 `YOSOO_MODULE_BI=false`、`YOSOO_MODULE_OA=false`、`YOSOO_MODULE_RAG=false` 即可关闭其余模块接口。

---

## 2. 外部系统无壳免登嵌入协议（iframe + Token 透传 + postMessage）

### 2.1 一行代码嵌入任意模块
在任意路由后拼接 `?embed=1&token=<JWT>`，系统将自动：
1. 隐藏主框架左侧菜单栏与顶部导航，100% 全屏渲染目标业务模块；
2. 自动将 `token` 写入本地鉴权并从地址栏清除，实现无感知免登录；
3. Nginx 通过 `Content-Security-Policy: frame-ancestors` 放行宿主嵌入。

```html
<!-- 嵌入可视化合同画板 -->
<iframe
  src="http://localhost/contract-studio?embed=1&token=YOUR_JWT"
  width="100%"
  height="860"
  frameborder="0"
  allow="clipboard-write"
></iframe>

<!-- 嵌入帆软风格智能 BI 看板 -->
<iframe
  src="http://localhost/bi-dashboard?embed=1&token=YOUR_JWT"
  width="100%"
  height="900"
  frameborder="0"
></iframe>

<!-- 嵌入业务合同套打预览页（带业务单据 ID 与动态覆盖参数） -->
<iframe
  src="http://localhost/contract-view/6?orderId=3&buyerName=某公司&embed=1&token=YOUR_JWT"
  width="100%"
  height="960"
  frameborder="0"
></iframe>
```

### 2.2 宿主与子模块 `postMessage` 双向通信
```javascript
// 1. 监听子模块业务事件（如合同模板保存成功）
window.addEventListener('message', (ev) => {
  if (ev.data?.source !== 'yosoo-embed') return;
  const { event, payload } = ev.data;
  if (event === 'CONTRACT_SAVED') {
    console.log('模板ID:', payload.templateId, '业务预览地址:', payload.viewUrl);
  }
});

// 2. 宿主动态下发新 Token 或切换子模块路由
iframeEl.contentWindow.postMessage({ type: 'YOSOO_SET_TOKEN', token: 'NEW_JWT' }, '*');
iframeEl.contentWindow.postMessage({ type: 'YOSOO_NAVIGATE', path: '/bi-dashboard?embed=1' }, '*');
```
