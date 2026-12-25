package com.yosoo.rag.module.oa.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import com.yosoo.rag.module.monitor.service.AiQueryLogService;
import com.yosoo.rag.module.oa.dto.AiWorkflowGenerateRequest;
import com.yosoo.rag.module.oa.dto.AiWorkflowGenerateResponse;
import com.yosoo.rag.module.oa.dto.WorkflowGraphDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class AiWorkflowGeneratorService {

    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(万|元)");
    private static final Pattern DAYS_PATTERN = Pattern.compile("(\\d+)\\s*天");

    private static final String SYSTEM_PROMPT = """
            你是企业级 Flowable 7 BPMN 2.0 流程架构师。请根据用户的中文需求，严格只输出一个合法 JSON 对象（不要任何 Markdown 代码块或多余文字），结构如下：
            {
              "modelKey": "custom_英文小写下划线标识",
              "name": "简洁流程名称",
              "bizType": "EXPENSE 或 LEAVE 或 PURCHASE 或 CONTRACT",
              "description": "一句话流程说明",
              "explanation": "用2-3句话解释你设计的节点与分支条件逻辑",
              "graph": {
                "nodes": [
                  {"id":"n_start","type":"startEvent","label":"发起申请","x":60,"y":180},
                  {"id":"n_ai","type":"aiAudit","label":"AI 合规预审","x":290,"y":180,"delegateExpression":"${aiComplianceAuditDelegate}"},
                  {"id":"n_mgr","type":"userTask","label":"部门经理审批","x":520,"y":180,"candidateGroups":"MANAGER,ADMIN"},
                  {"id":"n_gw1","type":"exclusiveGateway","label":"条件判断","x":760,"y":180},
                  {"id":"n_end_ok","type":"endEvent","label":"审批通过","x":1000,"y":100},
                  {"id":"n_end_no","type":"endEvent","label":"审批驳回","x":1000,"y":280}
                ],
                "edges": [
                  {"id":"e1","source":"n_start","target":"n_ai"},
                  {"id":"e2","source":"n_ai","target":"n_mgr"},
                  {"id":"e3","source":"n_mgr","target":"n_gw1"},
                  {"id":"e4","source":"n_gw1","target":"n_end_ok","label":"同意","condition":"${approved}"},
                  {"id":"e5","source":"n_gw1","target":"n_end_no","label":"驳回","condition":"${!approved}"}
                ]
              }
            }
            强约束规则：
            1. 节点 type 只能是：startEvent, aiAudit, userTask, exclusiveGateway, endEvent。
            2. 必须包含 1 个 startEvent 和至少 1 个 endEvent，所有 node.id 必须以字母开头且仅含字母数字下划线。
            3. 人工审批节点 candidateGroups 只能从 MANAGER,ADMIN / FINANCE,ADMIN / ADMIN / EMPLOYEE 中组合选择。
            4. 条件网关出来的每条连线必须带合法 Flowable UEL 条件，可用变量：approved(布尔), amount(数字), days(整数), aiRiskLevel('LOW'/'MEDIUM'/'HIGH')。
            5. 坐标从左到右合理排布，相邻列间隔约 230px，上下分支间隔约 170px，避免重叠。
            """;

    private final BpmnXmlGenerator bpmnXmlGenerator;
    private final ObjectMapper objectMapper;
    private final YosooProperties properties;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;
    private final ObjectProvider<LlmProviderService> llmProviderServiceProvider;
    private final ObjectProvider<AiQueryLogService> aiQueryLogServiceProvider;

    public AiWorkflowGenerateResponse generate(AiWorkflowGenerateRequest req, LoginUser user) {
        long startMs = System.currentTimeMillis();
        String prompt = req.getPrompt().trim();
        String hintBizType = StringUtils.hasText(req.getBizType()) ? req.getBizType().trim().toUpperCase() : null;

        if (!properties.getAi().isMockEnabled()) {
            try {
                ChatClient chatClient = resolveChatClient();
                String userPrompt = (hintBizType != null ? "业务类型偏好：" + hintBizType + "\n" : "")
                        + "流程需求描述：\n" + prompt;
                String raw = chatClient.prompt()
                        .system(SYSTEM_PROMPT)
                        .user(userPrompt)
                        .call()
                        .content();

                AiWorkflowGenerateResponse parsed = parseAndValidate(raw, hintBizType);
                parsed.setMockMode(false);
                recordAiLog(user, prompt, parsed.getName() + ": " + parsed.getExplanation(),
                        System.currentTimeMillis() - startMs, "SUCCESS", null);
                return parsed;
            } catch (Exception ex) {
                log.warn("DeepSeek 生成自定义流程失败，自动降级为规则引擎生成: {}", ex.getMessage());
                recordAiLog(user, prompt, null, System.currentTimeMillis() - startMs, "FAIL", ex.getMessage());
            }
        }

        AiWorkflowGenerateResponse fallback = buildRuleBasedWorkflow(prompt, hintBizType);
        fallback.setMockMode(true);
        recordAiLog(user, prompt, fallback.getName() + ": " + fallback.getExplanation(),
                System.currentTimeMillis() - startMs, "SUCCESS", null);
        return fallback;
    }

    private ChatClient resolveChatClient() {
        LlmProviderService providerSvc = llmProviderServiceProvider.getIfAvailable();
        if (providerSvc != null) {
            return providerSvc.buildChatClient(null, null, null, null);
        }
        return chatClientBuilderProvider.getObject().build();
    }

    private AiWorkflowGenerateResponse parseAndValidate(String raw, String hintBizType) throws Exception {
        String cleaned = stripJsonFences(raw);
        AiWorkflowGenerateResponse res = objectMapper.readValue(cleaned, AiWorkflowGenerateResponse.class);
        if (res.getGraph() == null || res.getGraph().getNodes() == null || res.getGraph().getNodes().isEmpty()) {
            throw new IllegalArgumentException("AI 返回的流程图节点为空");
        }
        String key = sanitizeKey(res.getModelKey());
        res.setModelKey(key);
        if (!StringUtils.hasText(res.getName())) {
            res.setName("AI 生成自定义流程");
        }
        if (!StringUtils.hasText(res.getBizType())) {
            res.setBizType(hintBizType != null ? hintBizType : "EXPENSE");
        }
        for (WorkflowGraphDTO.NodeDTO n : res.getGraph().getNodes()) {
            if ("aiAudit".equals(n.getType()) && !StringUtils.hasText(n.getDelegateExpression())) {
                n.setDelegateExpression("${aiComplianceAuditDelegate}");
            }
            if ("userTask".equals(n.getType()) && !StringUtils.hasText(n.getCandidateGroups()) && !StringUtils.hasText(n.getAssignee())) {
                n.setCandidateGroups("MANAGER,ADMIN");
            }
        }
        String graphJson = objectMapper.writeValueAsString(res.getGraph());
        bpmnXmlGenerator.generate(key, res.getName(), graphJson);
        return res;
    }

    private AiWorkflowGenerateResponse buildRuleBasedWorkflow(String prompt, String hintBizType) {
        String bizType = detectBizType(prompt, hintBizType);
        boolean needAi = !prompt.contains("不需要AI") && !prompt.contains("跳过AI");
        boolean needFinance = prompt.contains("财务") || "EXPENSE".equals(bizType) || "PURCHASE".equals(bizType) || "CONTRACT".equals(bizType);
        boolean needDirector = prompt.contains("总监") || prompt.contains("总经理") || prompt.contains("用印") || prompt.contains("综合管理") || "CONTRACT".equals(bizType);
        int amountLimit = extractAmountThreshold(prompt, "PURCHASE".equals(bizType) ? 10000 : 5000);
        int daysLimit = extractDaysThreshold(prompt, 3);

        List<WorkflowGraphDTO.NodeDTO> nodes = new ArrayList<>();
        List<WorkflowGraphDTO.EdgeDTO> edges = new ArrayList<>();

        int x = 60;
        nodes.add(node("n_start", "startEvent", "发起申请", x, 190, null, null));
        String prev = "n_start";
        x += 230;

        if (needAi) {
            nodes.add(node("n_ai", "aiAudit", "AI 合规预审", x, 190, null, "${aiComplianceAuditDelegate}"));
            edges.add(edge("e_s_ai", prev, "n_ai", null, null));
            prev = "n_ai";
            x += 230;
        }

        nodes.add(node("n_mgr", "userTask", "部门经理审批", x, 190, "MANAGER,ADMIN", null));
        edges.add(edge("e_to_mgr", prev, "n_mgr", null, null));
        x += 230;

        nodes.add(node("n_gw_mgr", "exclusiveGateway", "经理审批判断", x, 190, null, null));
        edges.add(edge("e_mgr_gw", "n_mgr", "n_gw_mgr", null, null));
        x += 240;

        String endRejectId = "n_end_reject";
        String endApproveId = "n_end_approve";

        if ("LEAVE".equals(bizType)) {
            nodes.add(node("n_director", "userTask", "综合管理部总监复核", x, 100, "ADMIN", null));
            edges.add(edge("e_mgr_dir", "n_gw_mgr", "n_director", "超" + daysLimit + "天或高风险",
                    "${approved && (days > " + daysLimit + " || aiRiskLevel == 'HIGH')}"));
            edges.add(edge("e_mgr_pass", "n_gw_mgr", endApproveId, "同意直通",
                    "${approved && days <= " + daysLimit + " && aiRiskLevel != 'HIGH'}"));
            edges.add(edge("e_mgr_rej", "n_gw_mgr", endRejectId, "驳回", "${!approved}"));
            x += 240;
            nodes.add(node("n_gw_dir", "exclusiveGateway", "总监决定", x, 100, null, null));
            edges.add(edge("e_dir_gw", "n_director", "n_gw_dir", null, null));
            x += 230;
            nodes.add(node(endApproveId, "endEvent", "审批通过", x, 100, null, null));
            nodes.add(node(endRejectId, "endEvent", "审批驳回", x, 310, null, null));
            edges.add(edge("e_dir_ok", "n_gw_dir", endApproveId, "同意", "${approved}"));
            edges.add(edge("e_dir_no", "n_gw_dir", endRejectId, "驳回", "${!approved}"));
        } else if (needFinance && needDirector) {
            nodes.add(node("n_fin", "userTask", "财务部复核", x, 100, "FINANCE,ADMIN", null));
            edges.add(edge("e_mgr_fin", "n_gw_mgr", "n_fin", "超" + amountLimit + "元或高风险",
                    "${approved && (amount > " + amountLimit + " || aiRiskLevel == 'HIGH')}"));
            edges.add(edge("e_mgr_ok", "n_gw_mgr", endApproveId, "常规通过",
                    "${approved && amount <= " + amountLimit + " && aiRiskLevel != 'HIGH'}"));
            edges.add(edge("e_mgr_no", "n_gw_mgr", endRejectId, "驳回", "${!approved}"));
            x += 240;
            nodes.add(node("n_gw_fin", "exclusiveGateway", "财务判断", x, 100, null, null));
            edges.add(edge("e_fin_gw", "n_fin", "n_gw_fin", null, null));
            x += 230;
            nodes.add(node("n_dir", "userTask", "综合管理部终审", x, 100, "ADMIN", null));
            edges.add(edge("e_fin_dir", "n_gw_fin", "n_dir", "同意", "${approved}"));
            edges.add(edge("e_fin_no", "n_gw_fin", endRejectId, "驳回", "${!approved}"));
            x += 240;
            nodes.add(node("n_gw_dir", "exclusiveGateway", "终审判断", x, 100, null, null));
            edges.add(edge("e_dir_gw", "n_dir", "n_gw_dir", null, null));
            x += 220;
            nodes.add(node(endApproveId, "endEvent", "审批通过", x, 100, null, null));
            nodes.add(node(endRejectId, "endEvent", "审批驳回", x, 310, null, null));
            edges.add(edge("e_dir_ok", "n_gw_dir", endApproveId, "通过", "${approved}"));
            edges.add(edge("e_dir_no", "n_gw_dir", endRejectId, "驳回", "${!approved}"));
        } else {
            nodes.add(node("n_fin", "userTask", "财务部合规复核", x, 100, "FINANCE,ADMIN", null));
            edges.add(edge("e_mgr_fin", "n_gw_mgr", "n_fin", "超" + amountLimit + "元或高风险",
                    "${approved && (amount > " + amountLimit + " || aiRiskLevel == 'HIGH')}"));
            edges.add(edge("e_mgr_ok", "n_gw_mgr", endApproveId, "同意直通",
                    "${approved && amount <= " + amountLimit + " && aiRiskLevel != 'HIGH'}"));
            edges.add(edge("e_mgr_no", "n_gw_mgr", endRejectId, "驳回", "${!approved}"));
            x += 240;
            nodes.add(node("n_gw_fin", "exclusiveGateway", "财务判断", x, 100, null, null));
            edges.add(edge("e_fin_gw", "n_fin", "n_gw_fin", null, null));
            x += 230;
            nodes.add(node(endApproveId, "endEvent", "审批通过", x, 100, null, null));
            nodes.add(node(endRejectId, "endEvent", "审批驳回", x, 310, null, null));
            edges.add(edge("e_fin_ok", "n_gw_fin", endApproveId, "通过", "${approved}"));
            edges.add(edge("e_fin_no", "n_gw_fin", endRejectId, "驳回", "${!approved}"));
        }

        WorkflowGraphDTO graph = new WorkflowGraphDTO();
        graph.setNodes(nodes);
        graph.setEdges(edges);

        String suffix = String.valueOf(System.currentTimeMillis() % 10000);
        return AiWorkflowGenerateResponse.builder()
                .modelKey("custom_" + bizType.toLowerCase() + "_" + suffix)
                .name("AI 定制" + bizTypeLabel(bizType) + "流")
                .bizType(bizType)
                .description(prompt.length() > 120 ? prompt.substring(0, 120) + "..." : prompt)
                .explanation("已根据您的需求自动生成包含" + (needAi ? " AI 合规预审、" : "") + "部门经理审批及条件分支网关的可执行 Flowable 流程，可直接微调或一键部署。")
                .graph(graph)
                .build();
    }

    private WorkflowGraphDTO.NodeDTO node(String id, String type, String label, double x, double y, String groups, String delegate) {
        WorkflowGraphDTO.NodeDTO n = new WorkflowGraphDTO.NodeDTO();
        n.setId(id);
        n.setType(type);
        n.setLabel(label);
        n.setX(x);
        n.setY(y);
        n.setCandidateGroups(groups);
        n.setDelegateExpression(delegate);
        return n;
    }

    private WorkflowGraphDTO.EdgeDTO edge(String id, String source, String target, String label, String condition) {
        WorkflowGraphDTO.EdgeDTO e = new WorkflowGraphDTO.EdgeDTO();
        e.setId(id);
        e.setSource(source);
        e.setTarget(target);
        e.setLabel(label);
        e.setCondition(condition);
        return e;
    }

    private String detectBizType(String prompt, String hint) {
        if (StringUtils.hasText(hint)) return hint;
        if (prompt.contains("请假") || prompt.contains("年假") || prompt.contains("病假")) return "LEAVE";
        if (prompt.contains("采购") || prompt.contains("设备") || prompt.contains("物料")) return "PURCHASE";
        if (prompt.contains("合同") || prompt.contains("用印") || prompt.contains("法务")) return "CONTRACT";
        return "EXPENSE";
    }

    private String bizTypeLabel(String bizType) {
        return switch (bizType) {
            case "LEAVE" -> "请假审批";
            case "PURCHASE" -> "采购审批";
            case "CONTRACT" -> "合同用印";
            default -> "差旅报销";
        };
    }

    private int extractAmountThreshold(String prompt, int defaultVal) {
        Matcher m = AMOUNT_PATTERN.matcher(prompt);
        if (m.find()) {
            double num = Double.parseDouble(m.group(1));
            return "万".equals(m.group(2)) ? (int) Math.round(num * 10000) : (int) Math.round(num);
        }
        return defaultVal;
    }

    private int extractDaysThreshold(String prompt, int defaultVal) {
        Matcher m = DAYS_PATTERN.matcher(prompt);
        return m.find() ? Integer.parseInt(m.group(1)) : defaultVal;
    }

    private String sanitizeKey(String rawKey) {
        String key = StringUtils.hasText(rawKey) ? rawKey.trim().replaceAll("[^a-zA-Z0-9_-]", "_") : "";
        if (!StringUtils.hasText(key) || !Character.isLetter(key.charAt(0))) {
            key = "custom_ai_flow_" + (System.currentTimeMillis() % 10000);
        }
        return key;
    }

    private String stripJsonFences(String text) {
        if (text == null) return "";
        String t = text.trim();
        if (t.startsWith("```")) {
            int firstNewline = t.indexOf('\n');
            if (firstNewline > 0) {
                t = t.substring(firstNewline + 1);
            }
            if (t.endsWith("```")) {
                t = t.substring(0, t.length() - 3);
            }
        }
        int start = t.indexOf('{');
        int end = t.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return t.substring(start, end + 1).trim();
        }
        return t.trim();
    }

    private void recordAiLog(LoginUser user, String prompt, String preview, long costMs, String status, String err) {
        try {
            AiQueryLogService svc = aiQueryLogServiceProvider.getIfAvailable();
            if (svc != null) {
                svc.record(user, "OA_WORKFLOW_GEN", prompt, preview, 0, 0, costMs, status, err);
            }
        } catch (Exception ignored) {
        }
    }
}
