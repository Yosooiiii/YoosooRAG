package com.yosoo.rag.module.system.controller;

import com.yosoo.rag.common.api.Result;
import com.yosoo.rag.common.config.ModuleProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 开放嵌入与模块化集成目录接口
 */
@Tag(name = "14. 模块化与第三方系统嵌入集成中心 (Embed SDK)")
@RestController
@RequestMapping("/api/system/embed")
@RequiredArgsConstructor
public class EmbedIntegrationController {

    private final ModuleProperties moduleProperties;

    @Operation(summary = "查询可独立抽取/嵌入其他系统的功能模块清单与开关状态")
    @GetMapping("/catalog")
    public Result<Map<String, Object>> catalog() {
        List<Map<String, Object>> modules = List.of(
                buildItem("contract-studio", "可视化合同设计器", "docstudio", moduleProperties.isDocstudio(),
                        "/contract-studio?embed=1",
                        "拖拽搭建 A4 合同模板、AI 解析 PDF/Word 拼装、多数据集 SQL/API 联动与直接导出 PDF",
                        List.of("doc_contract_template", "doc_contract_component"),
                        List.of("CONTRACT_SAVED", "PDF_EXPORTED")),
                buildItem("component-studio", "原子组件工坊", "docstudio", moduleProperties.isDocstudio(),
                        "/component-studio?embed=1",
                        "使用多栏嵌套容器、合并单元格网格表、行内下划线流设计可复用企业合同组件",
                        List.of("doc_contract_component"),
                        List.of("COMPONENT_SAVED")),
                buildItem("contract-manage", "合同模板管理中心", "docstudio", moduleProperties.isDocstudio(),
                        "/contracts?embed=1",
                        "统一管理合同模板、复制积木报表风格业务引用地址与 iframe 嵌入码",
                        List.of("doc_contract_template"),
                        List.of("EMBED_READY")),
                buildItem("contract-view", "合同业务渲染预览与打印页", "docstudio", moduleProperties.isDocstudio(),
                        "/contract-view/6?orderId=3&embed=1",
                        "按模板 ID + 业务单据 ID + URL 参数实时查库/拉接口渲染正式 A4 合同并一键套打/导出 PDF",
                        List.of("doc_contract_template"),
                        List.of("EMBED_READY")),
                buildItem("bi-dashboard", "帆软风格智能 BI 看板", "bi", moduleProperties.isBi(),
                        "/bi-dashboard?embed=1",
                        "浅蓝科技感多维 ECharts 经营驾驶舱 + AI 智能问数 (Text-to-SQL) + 固定自定义图表",
                        List.of("oa_approval_order", "doc_contract_template", "kb_document", "ai_query_log"),
                        List.of("EMBED_READY")),
                buildItem("rag-chat", "AI 制度问答工作台", "rag", moduleProperties.isRag(),
                        "/chat?embed=1",
                        "基于企业知识库与 ACL 权限隔离的混合检索 RAG 多轮对话与引用溯源",
                        List.of("kb_document", "kb_chunk", "ai_query_log"),
                        List.of("EMBED_READY")),
                buildItem("oa-approvals", "OA 审批流中心", "oa", moduleProperties.isOa(),
                        "/approvals?embed=1",
                        "Flowable 7 审批引擎、动态表单、退回重提、并行会签与 AI Flow Copilot",
                        List.of("oa_approval_order", "oa_form_template"),
                        List.of("EMBED_READY")),
                buildItem("form-designer", "低代码动态表单设计器", "oa", moduleProperties.isOa(),
                        "/oa/form-designer?embed=1",
                        "拖拽编排业务审批表单 Schema 并实时发布给 OA 流程使用",
                        List.of("oa_form_template"),
                        List.of("EMBED_READY"))
        );

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("modules", modules);
        res.put("frameAncestors", moduleProperties.getEmbedFrameAncestors());
        res.put("tokenParam", "token");
        res.put("embedParam", "embed=1");
        return Result.ok(res);
    }

    private Map<String, Object> buildItem(String code, String name, String backendModule, boolean enabled,
                                          String embedPath, String desc, List<String> tables, List<String> events) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("name", name);
        m.put("backendModule", backendModule);
        m.put("enabled", enabled);
        m.put("embedPath", embedPath);
        m.put("description", desc);
        m.put("tables", tables);
        m.put("events", events);
        return m;
    }
}
