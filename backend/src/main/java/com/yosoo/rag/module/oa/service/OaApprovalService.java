package com.yosoo.rag.module.oa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.audit.service.AiComplianceAuditService;
import com.yosoo.rag.module.monitor.service.AlertWebhookService;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.BatchCompleteRequest;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.ProcessDefinitionVO;
import com.yosoo.rag.module.oa.dto.ProcessTimelineVO;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.dto.TransferTaskRequest;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.mapper.OaApprovalOrderMapper;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysDeptMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import com.yosoo.rag.module.system.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.task.Comment;
import org.flowable.task.api.Task;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OaApprovalService {

    private static final Set<String> PRIVILEGED_ROLES = Set.of("ADMIN", "MANAGER", "FINANCE");
    private static final Set<String> TIMELINE_TYPES = Set.of("startEvent", "serviceTask", "userTask", "endEvent");
    private static final DateTimeFormatter CSV_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final OaApprovalOrderMapper orderMapper;
    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final HistoryService historyService;
    private final AiComplianceAuditService auditService;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;
    private final ObjectProvider<AlertWebhookService> alertWebhookProvider;

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder submitOrder(SubmitApprovalRequest req, LoginUser user) {
        String bizType = StringUtils.hasText(req.getBizType()) ? req.getBizType().trim().toUpperCase() : "EXPENSE";
        String processKey = StringUtils.hasText(req.getProcessKey())
                ? req.getProcessKey().trim()
                : resolveProcessKey(bizType);

        BigDecimal amount = req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO;
        if (("EXPENSE".equals(bizType) || "PURCHASE".equals(bizType)) && amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "报销与采购单据申请金额必须大于 0");
        }

        int days = (req.getDays() != null && req.getDays() > 0) ? req.getDays() : 1;
        LocalDateTime now = LocalDateTime.now();

        OaApprovalOrder order = new OaApprovalOrder();
        order.setOrderNo(generateOrderNo());
        order.setBizType(bizType);
        order.setTitle(req.getTitle());
        order.setApplicantId(user.getUserId());
        order.setApplicantName(StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername());
        order.setDeptId(user.getDeptId());
        order.setAmount(amount);
        order.setCity(req.getCity());
        order.setDays(days);
        order.setLeaveType(req.getLeaveType());
        order.setItemSpec(req.getItemSpec());
        order.setReason(req.getReason());
        order.setStatus("PENDING");
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderMapper.insert(order);

        Map<String, Object> variables = new HashMap<>();
        variables.put("orderId", order.getId());
        variables.put("amount", amount.doubleValue());
        variables.put("days", days);
        variables.put("applicantId", user.getUserId());

        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                processKey, String.valueOf(order.getId()), variables
        );

        List<Task> activeTasks = taskService.createTaskQuery()
                .processInstanceId(instance.getProcessInstanceId())
                .list();

        OaApprovalOrder updated = orderMapper.selectById(order.getId());
        updated.setProcessInstanceId(instance.getProcessInstanceId());
        updated.setCurrentNode(activeTasks.isEmpty() ? "流程结束" : activeTasks.getFirst().getName());
        updated.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(updated);

        auditLogService.record(
                user, "OA", "SUBMIT_APPROVAL", updated.getOrderNo(),
                String.format("提交%s审批单：%s，金额=%s，天数=%d，AI风险=%s",
                        bizType, updated.getTitle(), amount.toPlainString(), days, updated.getAiRiskLevel())
        );

        notificationService.notifyRole(
                "MANAGER",
                "APPROVAL_TODO",
                "新审批待办: " + updated.getTitle(),
                String.format("%s 提交了 %s 审批单（%s），当前节点：%s，AI风险：%s",
                        updated.getApplicantName(), bizType, updated.getOrderNo(),
                        updated.getCurrentNode(), updated.getAiRiskLevel()),
                "OA_ORDER",
                updated.getId()
        );
        if ("HIGH".equalsIgnoreCase(updated.getAiRiskLevel())) {
            String riskTitle = "高风险单据预警: " + updated.getTitle();
            String riskContent = String.format("单号 %s（%s）触发 AI 高风险预警：%s",
                    updated.getOrderNo(), bizType,
                    StringUtils.hasText(updated.getAiAuditSummary()) ? updated.getAiAuditSummary() : "请重点复核合规风险");
            notificationService.notifyRole("ADMIN", "RISK_ALERT", riskTitle, riskContent, "OA_ORDER", updated.getId());
            notificationService.notifyRole("FINANCE", "RISK_ALERT", riskTitle, riskContent, "OA_ORDER", updated.getId());
            try {
                AlertWebhookService webhook = alertWebhookProvider.getIfAvailable();
                if (webhook != null) {
                    webhook.sendAlert(riskTitle, riskContent);
                }
            } catch (Exception ignored) {
            }
        }
        return updated;
    }

    public List<OaApprovalOrder> listMyOrders(LoginUser user, String bizType, String status, String riskLevel, String keyword) {
        LambdaQueryWrapper<OaApprovalOrder> wrapper = buildFilterWrapper(bizType, status, riskLevel, keyword);
        wrapper.eq(OaApprovalOrder::getApplicantId, user.getUserId());
        return orderMapper.selectList(wrapper);
    }

    public List<OaApprovalOrder> listAllOrders(LoginUser user, String bizType, String status, String riskLevel, String keyword) {
        LambdaQueryWrapper<OaApprovalOrder> wrapper = buildFilterWrapper(bizType, status, riskLevel, keyword);
        if (!hasPrivilegedAccess(user)) {
            wrapper.eq(OaApprovalOrder::getApplicantId, user.getUserId());
        }
        return orderMapper.selectList(wrapper);
    }

    public OaApprovalOrder getOrder(Long id, LoginUser user) {
        OaApprovalOrder order = orderMapper.selectById(id);
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }
        if (!hasPrivilegedAccess(user) && !user.getUserId().equals(order.getApplicantId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return order;
    }

    public List<ApprovalTaskVO> listTodoTasks(LoginUser approver) {
        Map<String, Task> taskMap = new LinkedHashMap<>();

        if (StringUtils.hasText(approver.getRoleCode())) {
            taskService.createTaskQuery()
                    .taskCandidateGroup(approver.getRoleCode())
                    .orderByTaskCreateTime().desc()
                    .list()
                    .forEach(t -> taskMap.put(t.getId(), t));
        }

        if (StringUtils.hasText(approver.getUsername())) {
            taskService.createTaskQuery()
                    .taskAssignee(approver.getUsername())
                    .orderByTaskCreateTime().desc()
                    .list()
                    .forEach(t -> taskMap.putIfAbsent(t.getId(), t));
        }

        Set<Long> managedDeptIds = "MANAGER".equalsIgnoreCase(approver.getRoleCode())
                ? resolveManagedDeptIds(approver.getDeptId())
                : null;

        List<ApprovalTaskVO> result = new ArrayList<>();
        List<Task> sortedTasks = taskMap.values().stream()
                .sorted(Comparator.comparing(Task::getCreateTime, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        for (Task task : sortedTasks) {
            OaApprovalOrder order = orderMapper.selectOne(
                    new LambdaQueryWrapper<OaApprovalOrder>()
                            .eq(OaApprovalOrder::getProcessInstanceId, task.getProcessInstanceId())
            );
            if (managedDeptIds != null) {
                boolean directAssignee = approver.getUsername() != null && approver.getUsername().equals(task.getAssignee());
                if (!directAssignee && order != null && !managedDeptIds.contains(order.getDeptId())) {
                    continue;
                }
            }
            result.add(ApprovalTaskVO.builder()
                    .taskId(task.getId())
                    .taskName(task.getName())
                    .assignee(task.getAssignee())
                    .processInstanceId(task.getProcessInstanceId())
                    .createTime(task.getCreateTime())
                    .order(order)
                    .build());
        }
        return result;
    }

    private Set<Long> resolveManagedDeptIds(Long rootDeptId) {
        if (rootDeptId == null) {
            return Set.of();
        }
        List<SysDept> allDepts = deptMapper.selectList(null);
        Map<Long, List<Long>> childrenMap = new HashMap<>();
        for (SysDept d : allDepts) {
            long pid = d.getParentId() != null ? d.getParentId() : 0L;
            childrenMap.computeIfAbsent(pid, k -> new ArrayList<>()).add(d.getId());
        }
        Set<Long> result = new LinkedHashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(rootDeptId);
        while (!queue.isEmpty()) {
            Long current = queue.poll();
            if (result.add(current)) {
                List<Long> children = childrenMap.get(current);
                if (children != null) {
                    queue.addAll(children);
                }
            }
        }
        return result;
    }

    public List<ProcessTimelineVO> getTimeline(Long orderId) {
        OaApprovalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }
        if (!StringUtils.hasText(order.getProcessInstanceId())) {
            return List.of();
        }

        String procInstId = order.getProcessInstanceId();
        List<HistoricActivityInstance> activities = historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(procInstId)
                .orderByHistoricActivityInstanceStartTime().asc()
                .list();

        Map<String, String> commentByTaskId = taskService.getProcessInstanceComments(procInstId).stream()
                .filter(c -> StringUtils.hasText(c.getTaskId()) && StringUtils.hasText(c.getFullMessage()))
                .collect(Collectors.groupingBy(
                        Comment::getTaskId,
                        Collectors.mapping(Comment::getFullMessage, Collectors.joining(" | "))
                ));

        return activities.stream()
                .filter(act -> TIMELINE_TYPES.contains(act.getActivityType()))
                .sorted(Comparator
                        .comparing(HistoricActivityInstance::getStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparingInt(act -> activityTypeRank(act.getActivityType())))
                .map(act -> {
                    String comment = act.getTaskId() != null ? commentByTaskId.get(act.getTaskId()) : null;
                    if (comment == null && "serviceTask".equals(act.getActivityType()) && StringUtils.hasText(order.getAiAuditSummary())) {
                        comment = "[" + order.getAiRiskLevel() + "] " + order.getAiAuditSummary();
                    }
                    return ProcessTimelineVO.builder()
                            .activityId(act.getActivityId())
                            .activityName(act.getActivityName())
                            .activityType(act.getActivityType())
                            .assignee(act.getAssignee())
                            .comment(comment)
                            .startTime(act.getStartTime())
                            .endTime(act.getEndTime())
                            .durationMs(act.getDurationInMillis())
                            .status(act.getEndTime() != null ? "COMPLETED" : "ACTIVE")
                            .build();
                })
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder completeTask(String taskId, CompleteTaskRequest req, LoginUser user) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BusinessException(ErrorCode.OA_TASK_NOT_FOUND);
        }

        String procInstId = task.getProcessInstanceId();
        boolean approved = Boolean.TRUE.equals(req.getApproved());
        String displayName = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        String commentText = StringUtils.hasText(req.getComment())
                ? displayName + ": " + req.getComment().trim()
                : displayName + ": " + (approved ? "同意" : "驳回");
        taskService.addComment(taskId, procInstId, commentText);

        if (task.getAssignee() == null) {
            taskService.claim(taskId, user.getUsername());
        } else if (!task.getAssignee().equals(user.getUsername())) {
            if (user.isAdmin()) {
                taskService.setAssignee(taskId, user.getUsername());
            } else {
                throw new BusinessException(ErrorCode.FORBIDDEN, "该审批任务已指派给其他审批人");
            }
        }

        taskService.complete(taskId, Map.of("approved", approved));

        OaApprovalOrder order = orderMapper.selectOne(
                new LambdaQueryWrapper<OaApprovalOrder>().eq(OaApprovalOrder::getProcessInstanceId, procInstId)
        );
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }

        ProcessInstance remaining = runtimeService.createProcessInstanceQuery()
                .processInstanceId(procInstId)
                .singleResult();
        if (remaining == null) {
            order.setStatus(approved ? "APPROVED" : "REJECTED");
            order.setCurrentNode(approved ? "审批通过" : "审批驳回");
        } else {
            List<Task> nextTasks = taskService.createTaskQuery().processInstanceId(procInstId).list();
            order.setCurrentNode(nextTasks.isEmpty() ? "流转中" : nextTasks.getFirst().getName());
        }
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);

        auditLogService.record(
                user, "OA", approved ? "APPROVE_TASK" : "REJECT_TASK", order.getOrderNo(),
                String.format("节点=%s, 结果=%s, 意见=%s", task.getName(), approved ? "通过" : "驳回", commentText)
        );

        if (remaining == null) {
            String resultLabel = approved ? "已通过" : "已驳回";
            notificationService.notifyUser(
                    order.getApplicantId(),
                    "APPROVAL_RESULT",
                    "审批" + resultLabel + ": " + order.getTitle(),
                    String.format("您的审批单 %s（%s）%s，处理意见：%s",
                            order.getOrderNo(), order.getBizType(), resultLabel, commentText),
                    "OA_ORDER",
                    order.getId()
            );
        } else if (StringUtils.hasText(order.getCurrentNode())) {
            String nextNode = order.getCurrentNode();
            String todoTitle = "新审批待办: " + order.getTitle();
            String todoContent = String.format("审批单 %s（%s）已流转至【%s】，请及时处理。",
                    order.getOrderNo(), order.getBizType(), nextNode);
            if (nextNode.contains("财务部")) {
                notificationService.notifyRole("FINANCE", "APPROVAL_TODO", todoTitle, todoContent, "OA_ORDER", order.getId());
            } else if (nextNode.contains("综合管理部")) {
                notificationService.notifyRole("ADMIN", "APPROVAL_TODO", todoTitle, todoContent, "OA_ORDER", order.getId());
            }
        }
        return order;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> batchCompleteTasks(BatchCompleteRequest req, LoginUser user) {
        int processed = 0;
        for (String taskId : req.getTaskIds()) {
            if (!StringUtils.hasText(taskId)) {
                continue;
            }
            CompleteTaskRequest itemReq = new CompleteTaskRequest();
            itemReq.setApproved(req.getApproved());
            itemReq.setComment(req.getComment());
            completeTask(taskId.trim(), itemReq, user);
            processed++;
        }
        return Map.of("processed", processed);
    }

    public List<ProcessDefinitionVO> listProcessDefinitions() {
        List<ProcessDefinition> definitions = repositoryService.createProcessDefinitionQuery()
                .latestVersion()
                .orderByProcessDefinitionKey().asc()
                .list();
        return definitions.stream()
                .map(def -> ProcessDefinitionVO.builder()
                        .id(def.getId())
                        .key(def.getKey())
                        .name(def.getName())
                        .version(def.getVersion())
                        .deploymentId(def.getDeploymentId())
                        .activeInstances(runtimeService.createProcessInstanceQuery()
                                .processDefinitionKey(def.getKey())
                                .count())
                        .build())
                .toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder transferTask(String taskId, TransferTaskRequest req, LoginUser user) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BusinessException(ErrorCode.OA_TASK_NOT_FOUND);
        }

        String procInstId = task.getProcessInstanceId();
        String targetUsername = req.getTargetUsername().trim();
        taskService.setAssignee(taskId, targetUsername);

        String displayName = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        String note = displayName + " 转交任务给 " + targetUsername
                + (StringUtils.hasText(req.getComment()) ? "（" + req.getComment().trim() + "）" : "");
        taskService.addComment(taskId, procInstId, note);

        OaApprovalOrder order = orderMapper.selectOne(
                new LambdaQueryWrapper<OaApprovalOrder>().eq(OaApprovalOrder::getProcessInstanceId, procInstId)
        );
        auditLogService.record(user, "OA", "TRANSFER_TASK", order != null ? order.getOrderNo() : taskId, note);

        SysUser targetUser = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, targetUsername)
        );
        if (targetUser != null) {
            String title = "收到转交审批: " + (order != null ? order.getTitle() : task.getName());
            String content = order != null
                    ? String.format("%s（单号：%s，节点：%s）", note, order.getOrderNo(), task.getName())
                    : note;
            notificationService.notifyUser(
                    targetUser.getId(),
                    "APPROVAL_TODO",
                    title,
                    content,
                    "OA_ORDER",
                    order != null ? order.getId() : null
            );
        }
        return order;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder withdrawOrder(Long orderId, LoginUser user) {
        OaApprovalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }
        if (!user.isAdmin() && !user.getUserId().equals(order.getApplicantId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅申请人或管理员可撤回该审批单");
        }
        if (!"PENDING".equals(order.getStatus())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "仅审批中的单据允许撤回");
        }

        if (StringUtils.hasText(order.getProcessInstanceId())) {
            ProcessInstance active = runtimeService.createProcessInstanceQuery()
                    .processInstanceId(order.getProcessInstanceId())
                    .singleResult();
            if (active != null) {
                runtimeService.deleteProcessInstance(order.getProcessInstanceId(), "申请人撤回");
            }
        }

        order.setStatus("WITHDRAWN");
        order.setCurrentNode("已撤回");
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);

        auditLogService.record(user, "OA", "WITHDRAW_ORDER", order.getOrderNo(), "撤回审批单：" + order.getTitle());
        return order;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder reAuditOrder(Long orderId, LoginUser user) {
        OaApprovalOrder order = getOrder(orderId, user);
        ComplianceAuditResult result = auditService.auditOrder(order);

        order.setAiRiskLevel(result.getRiskLevel());
        order.setAiAuditSummary(result.getSummary());
        order.setAiMatchedRule(result.getMatchedRule());
        order.setAiSuggestion(result.getSuggestion());
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);

        if (StringUtils.hasText(order.getProcessInstanceId())) {
            ProcessInstance active = runtimeService.createProcessInstanceQuery()
                    .processInstanceId(order.getProcessInstanceId())
                    .singleResult();
            if (active != null) {
                runtimeService.setVariable(order.getProcessInstanceId(), "aiRiskLevel", result.getRiskLevel());
            }
        }

        auditLogService.record(
                user, "AUDIT", "RE_AUDIT", order.getOrderNo(),
                String.format("重新执行AI合规预审：风险=%s, 结论=%s", result.getRiskLevel(), result.getSummary())
        );
        return order;
    }

    public String exportCsv(LoginUser user, String bizType, String status) {
        List<OaApprovalOrder> orders = listAllOrders(user, bizType, status, null, null);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("单号,业务类型,标题,申请人,金额,城市,天数,状态,当前节点,AI风险等级,AI预审结论,创建时间\n");
        for (OaApprovalOrder o : orders) {
            sb.append(csvCell(o.getOrderNo())).append(',')
                    .append(csvCell(o.getBizType())).append(',')
                    .append(csvCell(o.getTitle())).append(',')
                    .append(csvCell(o.getApplicantName())).append(',')
                    .append(csvCell(o.getAmount() != null ? o.getAmount().toPlainString() : "0")).append(',')
                    .append(csvCell(o.getCity())).append(',')
                    .append(csvCell(o.getDays() != null ? String.valueOf(o.getDays()) : "")).append(',')
                    .append(csvCell(o.getStatus())).append(',')
                    .append(csvCell(o.getCurrentNode())).append(',')
                    .append(csvCell(o.getAiRiskLevel())).append(',')
                    .append(csvCell(o.getAiAuditSummary())).append(',')
                    .append(csvCell(o.getCreatedAt() != null ? o.getCreatedAt().format(CSV_TIME_FMT) : ""))
                    .append('\n');
        }
        return sb.toString();
    }

    private LambdaQueryWrapper<OaApprovalOrder> buildFilterWrapper(String bizType, String status, String riskLevel, String keyword) {
        LambdaQueryWrapper<OaApprovalOrder> wrapper = new LambdaQueryWrapper<OaApprovalOrder>()
                .orderByDesc(OaApprovalOrder::getCreatedAt);
        if (StringUtils.hasText(bizType)) {
            wrapper.eq(OaApprovalOrder::getBizType, bizType.trim().toUpperCase());
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(OaApprovalOrder::getStatus, status.trim().toUpperCase());
        }
        if (StringUtils.hasText(riskLevel)) {
            wrapper.eq(OaApprovalOrder::getAiRiskLevel, riskLevel.trim().toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(OaApprovalOrder::getTitle, kw)
                    .or().like(OaApprovalOrder::getOrderNo, kw)
                    .or().like(OaApprovalOrder::getApplicantName, kw)
                    .or().like(OaApprovalOrder::getReason, kw));
        }
        return wrapper;
    }

    private String resolveProcessKey(String bizType) {
        return switch (bizType) {
            case "EXPENSE" -> "expenseApprovalProcess";
            case "LEAVE" -> "leaveApprovalProcess";
            case "PURCHASE" -> "purchaseApprovalProcess";
            case "CONTRACT" -> "contractApprovalProcess";
            default -> throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的审批业务类型: " + bizType);
        };
    }

    private boolean hasPrivilegedAccess(LoginUser user) {
        return user != null && user.getRoleCode() != null
                && PRIVILEGED_ROLES.contains(user.getRoleCode().toUpperCase());
    }

    private int activityTypeRank(String activityType) {
        return switch (activityType) {
            case "startEvent" -> 0;
            case "serviceTask" -> 1;
            case "userTask" -> 2;
            case "endEvent" -> 3;
            default -> 4;
        };
    }

    private String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String escaped = value.replace("\"", "\"\"");
        if (escaped.contains(",") || escaped.contains("\"") || escaped.contains("\n") || escaped.contains("\r")) {
            return "\"" + escaped + "\"";
        }
        return escaped;
    }

    private String generateOrderNo() {
        String datePart = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        int rand = ThreadLocalRandom.current().nextInt(1000, 9999);
        return "OA-" + datePart + "-" + rand;
    }
}
