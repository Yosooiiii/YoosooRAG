package com.yosoo.rag.module.oa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.audit.service.AiComplianceAuditService;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.ProcessTimelineVO;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.dto.TransferTaskRequest;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.mapper.OaApprovalOrderMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.task.Comment;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final HistoryService historyService;
    private final AiComplianceAuditService auditService;
    private final AuditLogService auditLogService;

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder submitOrder(SubmitApprovalRequest req, LoginUser user) {
        String bizType = StringUtils.hasText(req.getBizType()) ? req.getBizType().trim().toUpperCase() : "EXPENSE";
        String processKey = resolveProcessKey(bizType);

        BigDecimal amount = req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO;
        if (!"LEAVE".equals(bizType) && amount.compareTo(BigDecimal.ZERO) <= 0) {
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

    public List<ApprovalTaskVO> listTodoTasks(LoginUser user) {
        Map<String, Task> taskMap = new LinkedHashMap<>();

        if (StringUtils.hasText(user.getRoleCode())) {
            taskService.createTaskQuery()
                    .taskCandidateGroup(user.getRoleCode())
                    .orderByTaskCreateTime().desc()
                    .list()
                    .forEach(t -> taskMap.put(t.getId(), t));
        }

        if (StringUtils.hasText(user.getUsername())) {
            taskService.createTaskQuery()
                    .taskAssignee(user.getUsername())
                    .orderByTaskCreateTime().desc()
                    .list()
                    .forEach(t -> taskMap.putIfAbsent(t.getId(), t));
        }

        return taskMap.values().stream()
                .sorted(Comparator.comparing(Task::getCreateTime, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(task -> {
                    OaApprovalOrder order = orderMapper.selectOne(
                            new LambdaQueryWrapper<OaApprovalOrder>()
                                    .eq(OaApprovalOrder::getProcessInstanceId, task.getProcessInstanceId())
                    );
                    return ApprovalTaskVO.builder()
                            .taskId(task.getId())
                            .taskName(task.getName())
                            .assignee(task.getAssignee())
                            .processInstanceId(task.getProcessInstanceId())
                            .createTime(task.getCreateTime())
                            .order(order)
                            .build();
                })
                .toList();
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
        return order;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder transferTask(String taskId, TransferTaskRequest req, LoginUser user) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BusinessException(ErrorCode.OA_TASK_NOT_FOUND);
        }

        String procInstId = task.getProcessInstanceId();
        taskService.setAssignee(taskId, req.getTargetUsername().trim());

        String displayName = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        String note = displayName + " 转交任务给 " + req.getTargetUsername().trim()
                + (StringUtils.hasText(req.getComment()) ? "（" + req.getComment().trim() + "）" : "");
        taskService.addComment(taskId, procInstId, note);

        OaApprovalOrder order = orderMapper.selectOne(
                new LambdaQueryWrapper<OaApprovalOrder>().eq(OaApprovalOrder::getProcessInstanceId, procInstId)
        );
        auditLogService.record(user, "OA", "TRANSFER_TASK", order != null ? order.getOrderNo() : taskId, note);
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
