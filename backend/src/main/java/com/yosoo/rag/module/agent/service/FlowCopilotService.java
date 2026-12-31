package com.yosoo.rag.module.agent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.dto.FlowCopilotChatRequest;
import com.yosoo.rag.module.agent.dto.FlowCopilotResponse;
import com.yosoo.rag.module.agent.dto.FlowCopilotResponse.ActionCardDTO;
import com.yosoo.rag.module.agent.dto.FlowCopilotResponse.ToolTraceItem;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.BatchCompleteRequest;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.OaStatsVO;
import com.yosoo.rag.module.oa.dto.ProcessTimelineVO;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.dto.TransferTaskRequest;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.service.OaApprovalService;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.pipeline.HybridRetriever;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 方案 A：AI 流程管家（Tool Calling + 风险分级动作确认卡 + 零信任 RBAC + 全链路审计）。
 * - L1 只读工具自动执行并透明展示调用轨迹；
 * - L2/L3 写操作严禁直接落库，统一签发绑定当前用户的一次性 actionToken 确认卡（Human-in-the-Loop）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowCopilotService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern ORDER_NO_PATTERN = Pattern.compile("OA-\\d{8,14}-\\d{3,6}", Pattern.CASE_INSENSITIVE);
    private static final Pattern AMOUNT_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:元|块|万|以内|以下)?");

    private final OaApprovalService oaApprovalService;
    private final HybridRetriever hybridRetriever;
    private final LlmProviderService llmProviderService;
    private final AuditLogService auditLogService;
    private final YosooProperties properties;
    private final ObjectMapper objectMapper;

    private final Cache<String, PendingActionPlan> pendingActionCache = Caffeine.newBuilder()
            .maximumSize(2000)
            .expireAfterWrite(10, TimeUnit.MINUTES)
            .build();

    public Map<String, Object> getCapabilities(LoginUser user) {
        boolean isApprover = user != null && (user.isAdmin()
                || "MANAGER".equalsIgnoreCase(user.getRoleCode())
                || "FINANCE".equalsIgnoreCase(user.getRoleCode()));

        List<Map<String, String>> tools = List.of(
                Map.of("name", "queryMyPendingTasks", "label", "查询我的待办", "level", "L1_READ"),
                Map.of("name", "queryOaStats", "label", "工作台 KPI 指标", "level", "L1_READ"),
                Map.of("name", "diagnoseBottlenecks", "label", "超时与高风险卡点诊断", "level", "L1_READ"),
                Map.of("name", "queryPolicyRag", "label", "企业制度 RAG 检索", "level", "L1_READ"),
                Map.of("name", "proposeApprove", "label", "单笔/批量审批（需确认卡）", "level", "L3_HIGH_RISK"),
                Map.of("name", "proposeReturnOrReject", "label", "退回修改 / 驳回（需确认卡）", "level", "L3_HIGH_RISK"),
                Map.of("name", "proposeTransfer", "label", "转交审批任务（需确认卡）", "level", "L3_HIGH_RISK"),
                Map.of("name", "proposeRemind", "label", "催办在途审批（需确认卡）", "level", "L2_PROPOSE"),
                Map.of("name", "proposeSubmitOrder", "label", "自然语言起草并提单（需确认卡）", "level", "L2_PROPOSE")
        );

        List<String> starterPrompts = isApprover
                ? List.of(
                "诊断当前所有超时或高风险的待办审批卡点",
                "把金额 5000 以内且 AI 预审低风险的待办全部批量同意",
                "列出我当前所有的待办任务并按风险排序",
                "查一下公司差旅报销标准和财务复核阈值"
        )
                : List.of(
                "查一下我发起的审批单目前都在哪个节点",
                "帮我催办我还在审批中的单据",
                "帮我发起一笔北京出差 3 天报销 2800 元的差旅报销单",
                "查一下请假超过 3 天需要谁审批"
        );

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("roleCode", user != null ? user.getRoleCode() : "");
        result.put("isApprover", isApprover);
        result.put("tools", tools);
        result.put("starterPrompts", starterPrompts);
        return result;
    }

    public FlowCopilotResponse chat(FlowCopilotChatRequest req, LoginUser user) {
        long startMs = System.currentTimeMillis();
        String message = req.getMessage().trim();
        List<ToolTraceItem> traces = new ArrayList<>();
        Map<String, Object> contextData = new LinkedHashMap<>();
        ActionCardDTO actionCard = null;

        // 1. 规划需要执行的工具（优先 LLM 结构化规划，不可用时无缝降级到本地意图路由）
        PlannerDecision decision = planWithLlmOrFallback(req, user);

        // 2. 执行 L1 只读工具（严格继承当前 LoginUser 零信任权限）
        List<ApprovalTaskVO> todos = null;
        List<OaApprovalOrder> myOrders = null;

        if (decision.readTools.contains("queryOaStats")) {
            long t0 = System.currentTimeMillis();
            OaStatsVO stats = oaApprovalService.getStats(user);
            contextData.put("stats", stats);
            traces.add(ToolTraceItem.builder()
                    .toolName("queryOaStats")
                    .label("查询工作台审批指标")
                    .level("L1_READ")
                    .status("SUCCESS")
                    .summary(String.format("待办 %d · 高风险 %d · 超24h %d · 我发起审批中 %d",
                            stats.getTodoCount(), stats.getHighRiskPendingCount(),
                            stats.getOverdueCount(), stats.getMyPendingCount()))
                    .durationMs(System.currentTimeMillis() - t0)
                    .build());
        }

        if (decision.readTools.contains("queryMyPendingTasks")) {
            long t0 = System.currentTimeMillis();
            todos = oaApprovalService.listTodoTasks(user);
            contextData.put("todoTasks", summarizeTasks(todos));
            traces.add(ToolTraceItem.builder()
                    .toolName("queryMyPendingTasks")
                    .label("查询当前用户待办任务")
                    .level("L1_READ")
                    .status("SUCCESS")
                    .summary("检索到 " + todos.size() + " 条待我审批任务")
                    .durationMs(System.currentTimeMillis() - t0)
                    .build());
        }

        if (decision.readTools.contains("queryMyOrders")) {
            long t0 = System.currentTimeMillis();
            myOrders = oaApprovalService.listMyOrders(user, null, null, null, null);
            contextData.put("myOrders", summarizeOrders(myOrders));
            traces.add(ToolTraceItem.builder()
                    .toolName("queryMyOrders")
                    .label("查询我发起的审批单")
                    .level("L1_READ")
                    .status("SUCCESS")
                    .summary("检索到 " + myOrders.size() + " 条我发起的审批单")
                    .durationMs(System.currentTimeMillis() - t0)
                    .build());
        }

        if (decision.readTools.contains("diagnoseBottlenecks")) {
            long t0 = System.currentTimeMillis();
            List<OaApprovalOrder> visible = oaApprovalService.listAllOrders(user, null, "PENDING", null, null);
            List<Map<String, Object>> bottlenecks = buildBottleneckReport(visible);
            contextData.put("bottlenecks", bottlenecks);
            traces.add(ToolTraceItem.builder()
                    .toolName("diagnoseBottlenecks")
                    .label("诊断在途卡点与高风险单据")
                    .level("L1_READ")
                    .status("SUCCESS")
                    .summary("扫描 " + visible.size() + " 条在途单据，识别出 " + bottlenecks.size() + " 条需重点关注")
                    .durationMs(System.currentTimeMillis() - t0)
                    .build());
        }

        if (decision.readTools.contains("queryOrderDetail") && StringUtils.hasText(decision.targetOrderNo)) {
            long t0 = System.currentTimeMillis();
            List<OaApprovalOrder> matched = oaApprovalService.listAllOrders(user, null, null, null, decision.targetOrderNo);
            if (!matched.isEmpty()) {
                OaApprovalOrder target = matched.getFirst();
                List<ProcessTimelineVO> timeline = oaApprovalService.getTimeline(target.getId(), user);
                contextData.put("orderDetail", summarizeOrder(target));
                contextData.put("timeline", timeline);
                traces.add(ToolTraceItem.builder()
                        .toolName("queryOrderDetail")
                        .label("查询单据详情与流转轨迹")
                        .level("L1_READ")
                        .status("SUCCESS")
                        .summary("命中单号 " + target.getOrderNo() + "（" + target.getCurrentNode() + "）")
                        .durationMs(System.currentTimeMillis() - t0)
                        .build());
            } else {
                traces.add(ToolTraceItem.builder()
                        .toolName("queryOrderDetail")
                        .label("查询单据详情与流转轨迹")
                        .level("L1_READ")
                        .status("SKIPPED")
                        .summary("未找到单号 " + decision.targetOrderNo + " 或当前角色无权查看")
                        .durationMs(System.currentTimeMillis() - t0)
                        .build());
            }
        }

        if (decision.readTools.contains("queryPolicyRag")) {
            long t0 = System.currentTimeMillis();
            List<RagCitation> citations = hybridRetriever.retrieve(message, user, null);
            List<Map<String, Object>> policyHits = citations.stream().limit(3).map(c -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("docTitle", c.getTitle());
                m.put("snippet", c.getSnippet());
                m.put("score", c.getScore());
                return m;
            }).toList();
            contextData.put("policyHits", policyHits);
            traces.add(ToolTraceItem.builder()
                    .toolName("queryPolicyRag")
                    .label("企业制度知识库 ACL 检索")
                    .level("L1_READ")
                    .status("SUCCESS")
                    .summary("命中 " + policyHits.size() + " 条授权制度条文")
                    .durationMs(System.currentTimeMillis() - t0)
                    .build());
        }

        // 3. 如识别出写操作意图，生成 L2/L3 动作确认卡（绝不绕过人工确认）
        if (StringUtils.hasText(decision.proposedAction)) {
            actionCard = buildActionCard(decision, user, todos, myOrders, traces);
            if (actionCard != null) {
                contextData.put("proposedAction", Map.of(
                        "actionType", actionCard.getActionType(),
                        "title", actionCard.getTitle(),
                        "targetCount", actionCard.getTargetItems() != null ? actionCard.getTargetItems().size() : 0
                ));
            }
        }

        // 4. 基于真实工具数据合成答复
        String reply = synthesizeReply(req, user, decision, contextData, actionCard);

        return FlowCopilotResponse.builder()
                .reply(reply)
                .toolTraces(traces)
                .actionCard(actionCard)
                .latencyMs(System.currentTimeMillis() - startMs)
                .build();
    }

    public Map<String, Object> confirmAction(String actionToken, LoginUser user) {
        if (!StringUtils.hasText(actionToken)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "无效的动作确认令牌");
        }
        // 原子弹出，确保一次性消费防重放
        PendingActionPlan plan = pendingActionCache.asMap().remove(actionToken.trim());
        if (plan == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "该确认卡片已过期、已执行或已取消，请重新向 AI 发起指令");
        }
        if (!Objects.equals(plan.ownerUserId, user.getUserId())) {
            // 放回缓存以免他人探测导致原用户令牌失效
            pendingActionCache.put(actionToken.trim(), plan);
            throw new BusinessException(ErrorCode.FORBIDDEN, "禁止越权确认他人的 AI 操作卡片");
        }

        Object result;
        String summary;

        switch (plan.actionType) {
            case "BATCH_APPROVE" -> {
                @SuppressWarnings("unchecked")
                List<String> taskIds = (List<String>) plan.payload.get("taskIds");
                BatchCompleteRequest batchReq = new BatchCompleteRequest();
                batchReq.setTaskIds(taskIds);
                batchReq.setApproved(true);
                batchReq.setComment(String.valueOf(plan.payload.getOrDefault("comment", "AI 流程管家辅助核验后人工确认同意")));
                result = oaApprovalService.batchCompleteTasks(batchReq, user);
                summary = "已成功批量同意 " + taskIds.size() + " 项待办审批";
            }
            case "APPROVE_TASK", "REJECT_TASK" -> {
                String taskId = String.valueOf(plan.payload.get("taskId"));
                CompleteTaskRequest compReq = new CompleteTaskRequest();
                compReq.setApproved("APPROVE_TASK".equals(plan.actionType));
                compReq.setComment(String.valueOf(plan.payload.getOrDefault("comment",
                        "APPROVE_TASK".equals(plan.actionType) ? "同意（AI 流程管家确认执行）" : "驳回（AI 流程管家确认执行）")));
                result = oaApprovalService.completeTask(taskId, compReq, user);
                summary = ("APPROVE_TASK".equals(plan.actionType) ? "已同意" : "已驳回") + "审批任务 " + taskId;
            }
            case "RETURN_TASK" -> {
                String taskId = String.valueOf(plan.payload.get("taskId"));
                CompleteTaskRequest retReq = new CompleteTaskRequest();
                retReq.setApproved(false);
                retReq.setComment(String.valueOf(plan.payload.getOrDefault("comment", "请补充相关材料后重新提交")));
                result = oaApprovalService.returnTask(taskId, retReq, user);
                summary = "已将审批单退回给申请人修改重提";
            }
            case "TRANSFER_TASK" -> {
                String taskId = String.valueOf(plan.payload.get("taskId"));
                TransferTaskRequest tfReq = new TransferTaskRequest();
                tfReq.setTargetUsername(String.valueOf(plan.payload.get("targetUsername")));
                tfReq.setComment(String.valueOf(plan.payload.getOrDefault("comment", "通过 AI 流程管家转交")));
                result = oaApprovalService.transferTask(taskId, tfReq, user);
                summary = "已将任务转交给 " + tfReq.getTargetUsername();
            }
            case "REMIND_ORDER" -> {
                @SuppressWarnings("unchecked")
                List<Long> orderIds = (List<Long>) plan.payload.get("orderIds");
                int reminded = 0;
                for (Long oid : orderIds) {
                    oaApprovalService.remindOrder(oid, user);
                    reminded++;
                }
                result = Map.of("remindedCount", reminded, "orderIds", orderIds);
                summary = "已向当前审批节点发送 " + reminded + " 条催办通知";
            }
            case "SUBMIT_ORDER" -> {
                SubmitApprovalRequest subReq = objectMapper.convertValue(plan.payload, SubmitApprovalRequest.class);
                OaApprovalOrder created = oaApprovalService.submitOrder(subReq, user);
                result = created;
                summary = "已提交审批单 " + created.getOrderNo() + "（" + created.getTitle() + "），当前节点：" + created.getCurrentNode();
            }
            default -> throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的动作类型: " + plan.actionType);
        }

        auditLogService.record(
                user,
                "AI_FLOW_COPILOT",
                "CONFIRM_" + plan.actionType,
                plan.title,
                "人工确认执行 AI 动作卡片：" + summary
        );

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("executed", true);
        resp.put("actionType", plan.actionType);
        resp.put("summary", summary);
        resp.put("result", result);
        return resp;
    }

    public Map<String, Object> cancelAction(String actionToken, LoginUser user) {
        if (StringUtils.hasText(actionToken)) {
            PendingActionPlan plan = pendingActionCache.getIfPresent(actionToken.trim());
            if (plan != null && Objects.equals(plan.ownerUserId, user.getUserId())) {
                pendingActionCache.invalidate(actionToken.trim());
            }
        }
        return Map.of("cancelled", true);
    }

    private ActionCardDTO buildActionCard(PlannerDecision decision, LoginUser user,
                                          List<ApprovalTaskVO> cachedTodos,
                                          List<OaApprovalOrder> cachedMyOrders,
                                          List<ToolTraceItem> traces) {
        long t0 = System.currentTimeMillis();
        String action = decision.proposedAction;

        switch (action) {
            case "BATCH_APPROVE" -> {
                List<ApprovalTaskVO> todos = cachedTodos != null ? cachedTodos : oaApprovalService.listTodoTasks(user);
                List<ApprovalTaskVO> matched = todos.stream().filter(t -> {
                    OaApprovalOrder o = t.getOrder();
                    if (o == null) return false;
                    if (decision.lowRiskOnly && !"LOW".equalsIgnoreCase(o.getAiRiskLevel())) {
                        return false;
                    }
                    if (decision.maxAmount != null && o.getAmount() != null
                            && o.getAmount().compareTo(decision.maxAmount) > 0) {
                        return false;
                    }
                    if (StringUtils.hasText(decision.bizTypeFilter)
                            && !decision.bizTypeFilter.equalsIgnoreCase(o.getBizType())) {
                        return false;
                    }
                    return true;
                }).toList();

                if (matched.isEmpty()) {
                    traces.add(ToolTraceItem.builder()
                            .toolName("proposeBatchApprove")
                            .label("筛选符合条件的待办")
                            .level("L3_HIGH_RISK")
                            .status("SKIPPED")
                            .summary("当前待办中没有完全满足筛选条件的单据")
                            .durationMs(System.currentTimeMillis() - t0)
                            .build());
                    return null;
                }

                List<String> taskIds = matched.stream().map(ApprovalTaskVO::getTaskId).toList();
                List<Map<String, Object>> targets = matched.stream().map(this::taskToCardItem).toList();
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("taskIds", taskIds);
                payload.put("comment", StringUtils.hasText(decision.comment)
                        ? decision.comment : "经 AI 流程管家核验低风险且符合制度，人工确认批量同意");

                String title = "确认批量同意 " + matched.size() + " 条待办审批";
                String desc = "将依次调用 Flowable 办理所选任务并通知申请人。高金额或高风险单据已按条件自动排除。";
                traces.add(ToolTraceItem.builder()
                        .toolName("proposeBatchApprove")
                        .label("生成批量审批确认卡（Human-in-the-Loop）")
                        .level("L3_HIGH_RISK")
                        .status("SUCCESS")
                        .summary("已锁定 " + matched.size() + " 条待办，等待人工点击确认")
                        .durationMs(System.currentTimeMillis() - t0)
                        .build());
                return registerActionCard(user, "BATCH_APPROVE", "L3_HIGH", title, desc, targets, payload);
            }
            case "APPROVE_TASK", "REJECT_TASK", "RETURN_TASK" -> {
                List<ApprovalTaskVO> todos = cachedTodos != null ? cachedTodos : oaApprovalService.listTodoTasks(user);
                ApprovalTaskVO target = findTargetTask(todos, decision.targetOrderNo);
                if (target == null) {
                    traces.add(ToolTraceItem.builder()
                            .toolName("propose" + action)
                            .label("定位目标待办任务")
                            .level("L3_HIGH_RISK")
                            .status("SKIPPED")
                            .summary("未在您的待办中找到匹配任务（无权越权审批他人任务）")
                            .durationMs(System.currentTimeMillis() - t0)
                            .build());
                    return null;
                }
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("taskId", target.getTaskId());
                payload.put("comment", StringUtils.hasText(decision.comment) ? decision.comment : "");
                String verb = switch (action) {
                    case "APPROVE_TASK" -> "同意";
                    case "RETURN_TASK" -> "退回修改";
                    default -> "驳回";
                };
                String title = "确认" + verb + "审批单：" + target.getOrder().getOrderNo();
                String desc = "RETURN_TASK".equals(action)
                        ? "退回后申请人可在原单据上直接修改并重新提交，无需重填。"
                        : "确认后将推进 Flowable 流程状态并推送站内结果通知。";
                traces.add(ToolTraceItem.builder()
                        .toolName("propose" + action)
                        .label("生成" + verb + "确认卡")
                        .level("L3_HIGH_RISK")
                        .status("SUCCESS")
                        .summary("已锁定任务 " + target.getTaskName() + "（" + target.getOrder().getOrderNo() + "），等待确认")
                        .durationMs(System.currentTimeMillis() - t0)
                        .build());
                return registerActionCard(user, action, "L3_HIGH", title, desc, List.of(taskToCardItem(target)), payload);
            }
            case "TRANSFER_TASK" -> {
                List<ApprovalTaskVO> todos = cachedTodos != null ? cachedTodos : oaApprovalService.listTodoTasks(user);
                ApprovalTaskVO target = findTargetTask(todos, decision.targetOrderNo);
                if (target == null || !StringUtils.hasText(decision.targetUsername)) {
                    traces.add(ToolTraceItem.builder()
                            .toolName("proposeTransfer")
                            .label("准备转交确认卡")
                            .level("L3_HIGH_RISK")
                            .status("SKIPPED")
                            .summary("缺少匹配的待办任务或目标转交人账号")
                            .durationMs(System.currentTimeMillis() - t0)
                            .build());
                    return null;
                }
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("taskId", target.getTaskId());
                payload.put("targetUsername", decision.targetUsername.trim());
                payload.put("comment", StringUtils.hasText(decision.comment) ? decision.comment : "AI 流程管家辅助转交");
                String title = "确认转交审批单 " + target.getOrder().getOrderNo() + " 给 " + decision.targetUsername;
                String desc = "确认后该节点将指派给 " + decision.targetUsername + " 办理，并发送站内待办通知。";
                traces.add(ToolTraceItem.builder()
                        .toolName("proposeTransfer")
                        .label("生成转交确认卡")
                        .level("L3_HIGH_RISK")
                        .status("SUCCESS")
                        .summary("待转交至 " + decision.targetUsername)
                        .durationMs(System.currentTimeMillis() - t0)
                        .build());
                return registerActionCard(user, "TRANSFER_TASK", "L3_HIGH", title, desc, List.of(taskToCardItem(target)), payload);
            }
            case "REMIND_ORDER" -> {
                List<OaApprovalOrder> mine = cachedMyOrders != null
                        ? cachedMyOrders
                        : oaApprovalService.listMyOrders(user, null, "PENDING", null, null);
                List<OaApprovalOrder> pending = mine.stream()
                        .filter(o -> "PENDING".equalsIgnoreCase(o.getStatus()))
                        .filter(o -> !StringUtils.hasText(decision.targetOrderNo)
                                || decision.targetOrderNo.equalsIgnoreCase(o.getOrderNo()))
                        .limit(5)
                        .toList();
                if (pending.isEmpty()) {
                    traces.add(ToolTraceItem.builder()
                            .toolName("proposeRemind")
                            .label("筛选可催办审批单")
                            .level("L2_PROPOSE")
                            .status("SKIPPED")
                            .summary("当前没有审批中的个人单据需要催办")
                            .durationMs(System.currentTimeMillis() - t0)
                            .build());
                    return null;
                }
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("orderIds", pending.stream().map(OaApprovalOrder::getId).toList());
                List<Map<String, Object>> targets = pending.stream().map(this::summarizeOrder).toList();
                String title = "确认催办 " + pending.size() + " 条在途审批单";
                String desc = "确认后将向当前停留节点的审批人发送站内催办提醒。";
                traces.add(ToolTraceItem.builder()
                        .toolName("proposeRemind")
                        .label("生成催办确认卡")
                        .level("L2_PROPOSE")
                        .status("SUCCESS")
                        .summary("已匹配 " + pending.size() + " 条在途单据，等待确认")
                        .durationMs(System.currentTimeMillis() - t0)
                        .build());
                return registerActionCard(user, "REMIND_ORDER", "L2_MEDIUM", title, desc, targets, payload);
            }
            case "SUBMIT_ORDER" -> {
                Map<String, Object> payload = new LinkedHashMap<>();
                String bizType = StringUtils.hasText(decision.bizTypeFilter) ? decision.bizTypeFilter : "EXPENSE";
                BigDecimal amount = decision.maxAmount != null && decision.maxAmount.compareTo(BigDecimal.ZERO) > 0
                        ? decision.maxAmount : ("LEAVE".equals(bizType) ? BigDecimal.ZERO : new BigDecimal("1000"));
                int days = decision.days != null && decision.days > 0 ? decision.days : 1;
                String titleText = StringUtils.hasText(decision.draftTitle)
                        ? decision.draftTitle : ("AI 助手起草的" + bizTypeLabel(bizType) + "申请");
                payload.put("bizType", bizType);
                payload.put("title", titleText);
                payload.put("amount", amount);
                payload.put("days", days);
                payload.put("city", decision.city);
                payload.put("reason", StringUtils.hasText(decision.comment) ? decision.comment : "由 AI 流程管家根据自然语言指令自动起草");

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("bizType", bizType);
                item.put("title", titleText);
                item.put("amount", amount);
                item.put("days", days);
                item.put("city", decision.city != null ? decision.city : "-");

                traces.add(ToolTraceItem.builder()
                        .toolName("proposeSubmitOrder")
                        .label("生成新审批单草稿确认卡")
                        .level("L2_PROPOSE")
                        .status("SUCCESS")
                        .summary("已抽取 " + bizTypeLabel(bizType) + " 草稿，金额=" + amount + "，等待确认提交")
                        .durationMs(System.currentTimeMillis() - t0)
                        .build());
                return registerActionCard(user, "SUBMIT_ORDER", "L2_MEDIUM",
                        "确认发起" + bizTypeLabel(bizType) + "申请：" + titleText,
                        "确认后将正式启动 Flowable 审批流并后台异步触发 AI 合规预审。",
                        List.of(item), payload);
            }
            default -> {
                return null;
            }
        }
    }

    private ActionCardDTO registerActionCard(LoginUser user, String actionType, String riskLevel,
                                             String title, String description,
                                             List<Map<String, Object>> targetItems,
                                             Map<String, Object> payload) {
        String token = UUID.randomUUID().toString().replace("-", "");
        LocalDateTime expires = LocalDateTime.now().plusMinutes(10);
        pendingActionCache.put(token, new PendingActionPlan(user.getUserId(), actionType, title, payload));
        return ActionCardDTO.builder()
                .actionToken(token)
                .actionType(actionType)
                .riskLevel(riskLevel)
                .title(title)
                .description(description)
                .targetItems(targetItems)
                .payload(payload)
                .expiresAt(expires.format(TIME_FMT))
                .build();
    }

    private PlannerDecision planWithLlmOrFallback(FlowCopilotChatRequest req, LoginUser user) {
        PlannerDecision fallback = fallbackPlan(req.getMessage(), user);
        if (properties.getAi().isMockEnabled()) {
            return fallback;
        }
        try {
            ChatClient client = llmProviderService.buildChatClient(req.getProviderId(), req.getModel(), 0.1, 400);
            String plannerPrompt = """
                    你是企业 OA 流程管家的工具规划器。请严格输出纯 JSON（不要包含 Markdown 代码块），格式如下：
                    {
                      "readTools": ["queryOaStats"|"queryMyPendingTasks"|"queryMyOrders"|"diagnoseBottlenecks"|"queryOrderDetail"|"queryPolicyRag"],
                      "proposedAction": ""|"BATCH_APPROVE"|"APPROVE_TASK"|"REJECT_TASK"|"RETURN_TASK"|"TRANSFER_TASK"|"REMIND_ORDER"|"SUBMIT_ORDER",
                      "targetOrderNo": "",
                      "maxAmount": null,
                      "lowRiskOnly": false,
                      "bizTypeFilter": ""|"EXPENSE"|"LEAVE"|"PURCHASE"|"CONTRACT"|"MAJOR_CONTRACT",
                      "targetUsername": "",
                      "days": null,
                      "city": "",
                      "draftTitle": "",
                      "comment": ""
                    }
                    当前用户角色：%s。用户指令：%s
                    """.formatted(user != null ? user.getRoleCode() : "EMPLOYEE", req.getMessage());
            String raw = client.prompt().user(plannerPrompt).call().content();
            String cleaned = extractJsonObject(raw);
            if (StringUtils.hasText(cleaned)) {
                Map<String, Object> parsed = objectMapper.readValue(cleaned, new TypeReference<>() {});
                PlannerDecision llmPlan = new PlannerDecision();
                if (parsed.get("readTools") instanceof List<?> list) {
                    for (Object item : list) {
                        if (item != null) llmPlan.readTools.add(String.valueOf(item));
                    }
                }
                if (llmPlan.readTools.isEmpty()) {
                    llmPlan.readTools.addAll(fallback.readTools);
                }
                llmPlan.proposedAction = asStr(parsed.get("proposedAction"));
                llmPlan.targetOrderNo = StringUtils.hasText(asStr(parsed.get("targetOrderNo")))
                        ? asStr(parsed.get("targetOrderNo")) : fallback.targetOrderNo;
                if (parsed.get("maxAmount") instanceof Number n) {
                    llmPlan.maxAmount = BigDecimal.valueOf(n.doubleValue());
                } else {
                    llmPlan.maxAmount = fallback.maxAmount;
                }
                llmPlan.lowRiskOnly = Boolean.TRUE.equals(parsed.get("lowRiskOnly")) || fallback.lowRiskOnly;
                llmPlan.bizTypeFilter = StringUtils.hasText(asStr(parsed.get("bizTypeFilter")))
                        ? asStr(parsed.get("bizTypeFilter")) : fallback.bizTypeFilter;
                llmPlan.targetUsername = asStr(parsed.get("targetUsername"));
                if (parsed.get("days") instanceof Number n) {
                    llmPlan.days = n.intValue();
                } else {
                    llmPlan.days = fallback.days;
                }
                llmPlan.city = asStr(parsed.get("city"));
                llmPlan.draftTitle = asStr(parsed.get("draftTitle"));
                llmPlan.comment = asStr(parsed.get("comment"));
                return llmPlan;
            }
        } catch (Exception ex) {
            log.debug("FlowCopilot LLM 规划器降级到本地意图路由: {}", ex.getMessage());
        }
        return fallback;
    }

    private PlannerDecision fallbackPlan(String msg, LoginUser user) {
        PlannerDecision d = new PlannerDecision();
        String lower = msg.toLowerCase(Locale.ROOT);
        Matcher orderMatcher = ORDER_NO_PATTERN.matcher(msg);
        if (orderMatcher.find()) {
            d.targetOrderNo = orderMatcher.group().toUpperCase(Locale.ROOT);
            d.readTools.add("queryOrderDetail");
        }
        Matcher amtMatcher = AMOUNT_PATTERN.matcher(msg);
        if (amtMatcher.find()) {
            try {
                BigDecimal val = new BigDecimal(amtMatcher.group(1));
                if (msg.contains(amtMatcher.group(1) + "万")) {
                    val = val.multiply(new BigDecimal("10000"));
                }
                d.maxAmount = val;
            } catch (Exception ignored) {
            }
        }
        if (msg.contains("报销") || msg.contains("差旅")) d.bizTypeFilter = "EXPENSE";
        else if (msg.contains("请假") || msg.contains("年假")) d.bizTypeFilter = "LEAVE";
        else if (msg.contains("采购")) d.bizTypeFilter = "PURCHASE";
        else if (msg.contains("会签") || msg.contains("重大合同")) d.bizTypeFilter = "MAJOR_CONTRACT";
        else if (msg.contains("合同")) d.bizTypeFilter = "CONTRACT";

        if (msg.contains("低风险")) {
            d.lowRiskOnly = true;
        }

        if (msg.contains("批量") && (msg.contains("同意") || msg.contains("通过"))) {
            d.readTools.add("queryMyPendingTasks");
            d.proposedAction = "BATCH_APPROVE";
        } else if (msg.contains("退回")) {
            d.readTools.add("queryMyPendingTasks");
            d.proposedAction = "RETURN_TASK";
            d.comment = "请补充相关材料后重新提交";
        } else if (msg.contains("驳回") || msg.contains("拒绝")) {
            d.readTools.add("queryMyPendingTasks");
            d.proposedAction = "REJECT_TASK";
        } else if (msg.contains("转交") || msg.contains("转办")) {
            d.readTools.add("queryMyPendingTasks");
            d.proposedAction = "TRANSFER_TASK";
            for (String candidate : List.of("manager", "finance", "admin", "employee")) {
                if (lower.contains(candidate)) {
                    d.targetUsername = candidate;
                    break;
                }
            }
        } else if (msg.contains("催办") || msg.contains("催一下")) {
            d.readTools.add("queryMyOrders");
            d.proposedAction = "REMIND_ORDER";
        } else if ((msg.contains("发起") || msg.contains("申请") || msg.contains("提交"))
                && (msg.contains("报销") || msg.contains("请假") || msg.contains("采购") || msg.contains("合同"))) {
            d.readTools.add("queryPolicyRag");
            d.proposedAction = "SUBMIT_ORDER";
            d.draftTitle = msg.length() > 36 ? msg.substring(0, 36) : msg;
            d.comment = msg;
        } else if (msg.contains("同意") || msg.contains("通过")) {
            d.readTools.add("queryMyPendingTasks");
            d.proposedAction = "APPROVE_TASK";
        }

        if (msg.contains("瓶颈") || msg.contains("卡点") || msg.contains("超时") || msg.contains("诊断") || msg.contains("高风险")) {
            d.readTools.add("queryOaStats");
            d.readTools.add("diagnoseBottlenecks");
        }
        if (msg.contains("待办") || msg.contains("审批")) {
            d.readTools.add("queryOaStats");
            d.readTools.add("queryMyPendingTasks");
        }
        if (msg.contains("我发起") || msg.contains("我的单") || msg.contains("进度")) {
            d.readTools.add("queryMyOrders");
        }
        if (msg.contains("制度") || msg.contains("标准") || msg.contains("规定") || msg.contains("阈值") || msg.contains("政策")) {
            d.readTools.add("queryPolicyRag");
        }
        if (d.readTools.isEmpty()) {
            d.readTools.add("queryOaStats");
            d.readTools.add("queryMyPendingTasks");
            d.readTools.add("queryMyOrders");
        }
        return d;
    }

    private String synthesizeReply(FlowCopilotChatRequest req, LoginUser user,
                                   PlannerDecision decision, Map<String, Object> contextData,
                                   ActionCardDTO actionCard) {
        if (!properties.getAi().isMockEnabled()) {
            try {
                ChatClient client = llmProviderService.buildChatClient(req.getProviderId(), req.getModel(), 0.2, 900);
                String dataJson = objectMapper.writeValueAsString(contextData);
                if (dataJson.length() > 6000) {
                    dataJson = dataJson.substring(0, 6000) + "...(truncated)";
                }
                String sys = """
                        你是 YoosooRAG 的「AI 流程管家」。请严格依据提供的真实工具返回数据用中文 Markdown 回答用户：
                        1. 绝不编造不存在的单号、金额或审批结果；
                        2. 若已生成动作确认卡（proposedAction 存在），明确告知用户“已为您准备好操作确认卡，请核对下方清单后点击「确认执行」”；
                        3. 回答简洁、结构化，突出风险点与可执行建议。
                        """;
                String usr = "用户角色：" + user.getRoleCode() + "\n用户指令：" + req.getMessage() + "\n真实工具返回数据：" + dataJson;
                String content = client.prompt().system(sys).user(usr).call().content();
                if (StringUtils.hasText(content)) {
                    return content.trim();
                }
            } catch (Exception ex) {
                log.debug("FlowCopilot LLM 合成降级到本地格式化输出: {}", ex.getMessage());
            }
        }
        return buildFallbackMarkdownReply(contextData, actionCard);
    }

    @SuppressWarnings("unchecked")
    private String buildFallbackMarkdownReply(Map<String, Object> contextData, ActionCardDTO actionCard) {
        StringBuilder sb = new StringBuilder();
        if (contextData.get("stats") instanceof OaStatsVO stats) {
            sb.append("### 📊 当前流程工作台概览\n")
                    .append(String.format("- 待我审批：**%d** 项（其中高风险 **%d** 项，超 24h **%d** 项）\n",
                            stats.getTodoCount(), stats.getHighRiskPendingCount(), stats.getOverdueCount()))
                    .append(String.format("- 今日已办：**%d** 项 · 我发起的审批中：**%d** 项\n\n",
                            stats.getDoneTodayCount(), stats.getMyPendingCount()));
        }
        if (contextData.get("bottlenecks") instanceof List<?> list && !list.isEmpty()) {
            sb.append("### 🔍 流程卡点与高风险诊断\n");
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    sb.append(String.format("- **%s**（%s）· 节点：%s · AI风险：`%s` · 已停留 %s 小时\n",
                            m.get("orderNo"), m.get("title"), m.get("currentNode"),
                            m.get("aiRiskLevel"), m.get("waitHours")));
                }
            }
            sb.append("\n");
        }
        if (contextData.get("todoTasks") instanceof List<?> list && !list.isEmpty()) {
            sb.append("### ✅ 待我审批任务清单\n");
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    sb.append(String.format("- **%s** %s（金额 ¥%s · 节点：%s · 风险：`%s`）\n",
                            m.get("orderNo"), m.get("title"), m.get("amount"),
                            m.get("taskName"), m.get("aiRiskLevel")));
                }
            }
            sb.append("\n");
        }
        if (contextData.get("myOrders") instanceof List<?> list && !list.isEmpty()) {
            sb.append("### 📄 我发起的审批单\n");
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    sb.append(String.format("- **%s** %s · 状态：`%s` · 当前节点：%s\n",
                            m.get("orderNo"), m.get("title"), m.get("status"), m.get("currentNode")));
                }
            }
            sb.append("\n");
        }
        if (contextData.get("policyHits") instanceof List<?> list && !list.isEmpty()) {
            sb.append("### 📚 命中企业制度参考\n");
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    sb.append(String.format("- 《%s》：%s\n", m.get("docTitle"), m.get("snippet")));
                }
            }
            sb.append("\n");
        }
        if (actionCard != null) {
            sb.append("### 🛡️ 已生成动作确认卡（Human-in-the-Loop）\n")
                    .append("为保障审批安全与权限合规，AI 不会直接修改流程状态。请核对下方 **「")
                    .append(actionCard.getTitle())
                    .append("」** 卡片明细后，点击 **确认执行**。");
        } else if (sb.isEmpty()) {
            sb.append("已完成流程状态扫描，当前暂无需要处理的异常或待办事项。您可以直接让我查制度、查待办、催办或起草审批单。");
        }
        return sb.toString().trim();
    }

    private ApprovalTaskVO findTargetTask(List<ApprovalTaskVO> todos, String orderNo) {
        if (todos == null || todos.isEmpty()) {
            return null;
        }
        if (StringUtils.hasText(orderNo)) {
            for (ApprovalTaskVO t : todos) {
                if (t.getOrder() != null && orderNo.equalsIgnoreCase(t.getOrder().getOrderNo())) {
                    return t;
                }
            }
            return null;
        }
        return todos.getFirst();
    }

    private List<Map<String, Object>> buildBottleneckReport(List<OaApprovalOrder> pendingOrders) {
        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> items = new ArrayList<>();
        for (OaApprovalOrder o : pendingOrders) {
            long waitHours = o.getCreatedAt() != null ? Duration.between(o.getCreatedAt(), now).toHours() : 0L;
            boolean isHigh = "HIGH".equalsIgnoreCase(o.getAiRiskLevel());
            if (isHigh || waitHours >= 12 || items.size() < 5) {
                Map<String, Object> m = summarizeOrder(o);
                m.put("waitHours", waitHours);
                m.put("priority", isHigh ? "HIGH_RISK" : (waitHours >= 24 ? "OVERDUE" : "NORMAL"));
                items.add(m);
            }
        }
        items.sort((a, b) -> Long.compare(((Number) b.get("waitHours")).longValue(), ((Number) a.get("waitHours")).longValue()));
        return items.stream().limit(8).toList();
    }

    private List<Map<String, Object>> summarizeTasks(List<ApprovalTaskVO> tasks) {
        return tasks.stream().limit(10).map(this::taskToCardItem).toList();
    }

    private Map<String, Object> taskToCardItem(ApprovalTaskVO t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("taskId", t.getTaskId());
        m.put("taskName", t.getTaskName());
        if (t.getOrder() != null) {
            m.put("orderId", t.getOrder().getId());
            m.put("orderNo", t.getOrder().getOrderNo());
            m.put("title", t.getOrder().getTitle());
            m.put("bizType", t.getOrder().getBizType());
            m.put("amount", t.getOrder().getAmount());
            m.put("applicantName", t.getOrder().getApplicantName());
            m.put("aiRiskLevel", t.getOrder().getAiRiskLevel());
            m.put("currentNode", t.getOrder().getCurrentNode());
        }
        return m;
    }

    private List<Map<String, Object>> summarizeOrders(List<OaApprovalOrder> orders) {
        return orders.stream().limit(10).map(this::summarizeOrder).toList();
    }

    private Map<String, Object> summarizeOrder(OaApprovalOrder o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", o.getId());
        m.put("orderNo", o.getOrderNo());
        m.put("title", o.getTitle());
        m.put("bizType", o.getBizType());
        m.put("amount", o.getAmount());
        m.put("status", o.getStatus());
        m.put("aiRiskLevel", o.getAiRiskLevel());
        m.put("currentNode", o.getCurrentNode());
        m.put("applicantName", o.getApplicantName());
        return m;
    }

    private String bizTypeLabel(String bizType) {
        return switch (bizType) {
            case "EXPENSE" -> "差旅报销";
            case "LEAVE" -> "员工请假";
            case "PURCHASE" -> "设备采购";
            case "CONTRACT" -> "合同评审";
            case "MAJOR_CONTRACT" -> "重大合同会签";
            default -> bizType;
        };
    }

    private String extractJsonObject(String raw) {
        if (!StringUtils.hasText(raw)) return null;
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return raw.substring(start, end + 1);
        }
        return null;
    }

    private String asStr(Object obj) {
        return obj == null ? "" : String.valueOf(obj).trim();
    }

    private static class PlannerDecision {
        Set<String> readTools = new LinkedHashSet<>();
        String proposedAction = "";
        String targetOrderNo = "";
        BigDecimal maxAmount;
        boolean lowRiskOnly;
        String bizTypeFilter = "";
        String targetUsername = "";
        Integer days;
        String city = "";
        String draftTitle = "";
        String comment = "";
    }

    private record PendingActionPlan(
            Long ownerUserId,
            String actionType,
            String title,
            Map<String, Object> payload
    ) {}
}
