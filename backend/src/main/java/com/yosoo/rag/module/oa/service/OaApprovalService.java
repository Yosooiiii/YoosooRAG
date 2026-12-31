package com.yosoo.rag.module.oa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.audit.dto.ComplianceAuditResult;
import com.yosoo.rag.module.audit.service.AiComplianceAuditService;
import com.yosoo.rag.module.audit.service.AsyncComplianceAuditRunner;
import com.yosoo.rag.module.monitor.service.AlertWebhookService;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.BatchCompleteRequest;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.OaDiagramVO;
import com.yosoo.rag.module.oa.dto.OaStatsVO;
import com.yosoo.rag.module.oa.dto.ProcessDefinitionVO;
import com.yosoo.rag.module.oa.dto.ProcessTimelineVO;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.dto.TransferTaskRequest;
import com.yosoo.rag.module.oa.dto.WorkflowGraphDTO;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.entity.OaFormTemplate;
import com.yosoo.rag.module.oa.entity.OaProcessModel;
import com.yosoo.rag.module.oa.mapper.OaApprovalOrderMapper;
import com.yosoo.rag.module.oa.mapper.OaFormTemplateMapper;
import com.yosoo.rag.module.oa.mapper.OaProcessModelMapper;
import com.yosoo.rag.module.system.entity.SysDept;
import com.yosoo.rag.module.system.entity.SysUser;
import com.yosoo.rag.module.system.mapper.SysDeptMapper;
import com.yosoo.rag.module.system.mapper.SysUserMapper;
import com.yosoo.rag.module.system.service.AuditLogService;
import com.yosoo.rag.module.system.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.EndEvent;
import org.flowable.bpmn.model.ExclusiveGateway;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.ParallelGateway;
import org.flowable.bpmn.model.SequenceFlow;
import org.flowable.bpmn.model.ServiceTask;
import org.flowable.bpmn.model.StartEvent;
import org.flowable.bpmn.model.UserTask;
import org.flowable.engine.HistoryService;
import org.flowable.engine.RepositoryService;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricActivityInstance;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.repository.ProcessDefinition;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.engine.task.Comment;
import org.flowable.identitylink.api.IdentityLink;
import org.flowable.identitylink.api.IdentityLinkType;
import org.flowable.task.api.Task;
import org.flowable.task.api.history.HistoricTaskInstance;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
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

    private static final Set<String> COMPANY_WIDE_ROLES = Set.of("ADMIN", "FINANCE");
    private static final Set<String> TIMELINE_TYPES = Set.of("startEvent", "serviceTask", "userTask", "endEvent");
    private static final DateTimeFormatter CSV_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final OaApprovalOrderMapper orderMapper;
    private final OaProcessModelMapper processModelMapper;
    private final OaFormTemplateMapper formTemplateMapper;
    private final SysUserMapper userMapper;
    private final SysDeptMapper deptMapper;
    private final RepositoryService repositoryService;
    private final RuntimeService runtimeService;
    private final TaskService taskService;
    private final HistoryService historyService;
    private final AiComplianceAuditService auditService;
    private final AsyncComplianceAuditRunner asyncComplianceAuditRunner;
    private final AuditLogService auditLogService;
    private final NotificationService notificationService;
    private final ObjectProvider<AlertWebhookService> alertWebhookProvider;
    private final ObjectMapper objectMapper;

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder submitOrder(SubmitApprovalRequest req, LoginUser user) {
        String bizType = StringUtils.hasText(req.getBizType()) ? req.getBizType().trim().toUpperCase() : "EXPENSE";
        OaFormTemplate formTpl = req.getFormTemplateId() != null
                ? formTemplateMapper.selectById(req.getFormTemplateId()) : null;
        String processKey = StringUtils.hasText(req.getProcessKey())
                ? req.getProcessKey().trim()
                : (formTpl != null && StringUtils.hasText(formTpl.getProcessKey())
                        ? formTpl.getProcessKey().trim()
                        : resolveProcessKey(bizType));

        BigDecimal amount = req.getAmount() != null ? req.getAmount() : BigDecimal.ZERO;
        if (("EXPENSE".equals(bizType) || "PURCHASE".equals(bizType) || "CONTRACT".equals(bizType) || "MAJOR_CONTRACT".equals(bizType))
                && amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "报销、采购与合同用印单据申请金额必须大于 0");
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
        order.setFormTemplateId(req.getFormTemplateId());
        order.setFormDataJson(req.getFormDataJson());
        order.setAttachmentsJson(req.getAttachmentsJson());
        order.setCcUserIds(normalizeCcUserIds(req.getCcUserIds()));
        order.setProcessKey(processKey);
        order.setStatus("PENDING");
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        orderMapper.insert(order);

        String directManager = resolveDirectManagerUsername(user);
        Map<String, Object> variables = new HashMap<>();
        variables.put("orderId", order.getId());
        variables.put("amount", amount.doubleValue());
        variables.put("days", days);
        variables.put("applicantId", user.getUserId());
        variables.put("applicantUsername", user.getUsername());
        variables.put("directManager", directManager);
        variables.put("asyncAuditMode", true);
        variables.put("anyRejected", false);
        injectDynamicFormVariables(variables, req.getFormDataJson());

        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                processKey, String.valueOf(order.getId()), variables
        );

        List<Task> activeTasks = taskService.createTaskQuery()
                .processInstanceId(instance.getProcessInstanceId())
                .list();

        OaApprovalOrder updated = orderMapper.selectById(order.getId());
        updated.setProcessInstanceId(instance.getProcessInstanceId());
        updated.setCurrentNode(formatActiveNodeNames(activeTasks));
        updated.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(updated);

        scheduleAsyncAuditAfterCommit(updated.getId(), instance.getProcessInstanceId());

        auditLogService.record(
                user, "OA", "SUBMIT_APPROVAL", updated.getOrderNo(),
                String.format("提交%s审批单：%s，金额=%s，天数=%d，AI风险=%s",
                        bizType, updated.getTitle(), amount.toPlainString(), days, updated.getAiRiskLevel())
        );

        notifyActiveTasks(
                updated,
                activeTasks,
                "APPROVAL_TODO",
                "新审批待办: " + updated.getTitle(),
                String.format("%s 提交了 %s 审批单（%s），当前节点：%s，AI风险：%s",
                        updated.getApplicantName(), bizType, updated.getOrderNo(),
                        updated.getCurrentNode(), updated.getAiRiskLevel())
        );

        for (Long ccUid : parseCcUserIds(updated.getCcUserIds())) {
            if (!ccUid.equals(user.getUserId())) {
                notificationService.notifyUser(
                        ccUid,
                        "APPROVAL_CC",
                        "审批抄送: " + updated.getTitle(),
                        String.format("%s 发起的 %s 审批单（%s）已抄送给您，当前节点：%s",
                                updated.getApplicantName(), bizType, updated.getOrderNo(), updated.getCurrentNode()),
                        "OA_ORDER",
                        updated.getId()
                );
            }
        }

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
        if (!hasCompanyWideAccess(user)) {
            if ("MANAGER".equalsIgnoreCase(user.getRoleCode())) {
                Set<Long> managedDepts = resolveManagedDeptIds(user.getDeptId());
                wrapper.and(w -> {
                    w.eq(OaApprovalOrder::getApplicantId, user.getUserId())
                            .or().like(OaApprovalOrder::getCcUserIds, "," + user.getUserId() + ",");
                    if (!managedDepts.isEmpty()) {
                        w.or().in(OaApprovalOrder::getDeptId, managedDepts);
                    }
                });
            } else {
                wrapper.and(w -> w.eq(OaApprovalOrder::getApplicantId, user.getUserId())
                        .or().like(OaApprovalOrder::getCcUserIds, "," + user.getUserId() + ","));
            }
        }
        return orderMapper.selectList(wrapper);
    }

    public OaApprovalOrder getOrder(Long id, LoginUser user) {
        OaApprovalOrder order = orderMapper.selectById(id);
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }
        if (!canViewOrder(order, user)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权查看该审批单");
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

        if (taskMap.isEmpty()) {
            return List.of();
        }

        Set<Long> managedDeptIds = "MANAGER".equalsIgnoreCase(approver.getRoleCode())
                ? resolveManagedDeptIds(approver.getDeptId())
                : null;

        List<Task> sortedTasks = taskMap.values().stream()
                .sorted(Comparator.comparing(Task::getCreateTime, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        Map<String, OaApprovalOrder> orderByProcInst = batchFindOrdersByProcessInstanceIds(
                sortedTasks.stream().map(Task::getProcessInstanceId).toList()
        );

        List<ApprovalTaskVO> result = new ArrayList<>();
        for (Task task : sortedTasks) {
            OaApprovalOrder order = orderByProcInst.get(task.getProcessInstanceId());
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

    public List<ApprovalTaskVO> listDoneTasks(LoginUser approver) {
        if (!StringUtils.hasText(approver.getUsername())) {
            return List.of();
        }
        List<HistoricTaskInstance> finishedTasks = historyService.createHistoricTaskInstanceQuery()
                .taskAssignee(approver.getUsername())
                .finished()
                .orderByHistoricTaskInstanceEndTime().desc()
                .listPage(0, 100);
        if (finishedTasks.isEmpty()) {
            return List.of();
        }

        Map<String, OaApprovalOrder> orderByProcInst = batchFindOrdersByProcessInstanceIds(
                finishedTasks.stream().map(HistoricTaskInstance::getProcessInstanceId).toList()
        );

        List<ApprovalTaskVO> result = new ArrayList<>();
        for (HistoricTaskInstance ht : finishedTasks) {
            OaApprovalOrder order = orderByProcInst.get(ht.getProcessInstanceId());
            if (order == null) {
                continue;
            }
            result.add(ApprovalTaskVO.builder()
                    .taskId(ht.getId())
                    .taskName(ht.getName())
                    .assignee(ht.getAssignee())
                    .processInstanceId(ht.getProcessInstanceId())
                    .createTime(ht.getCreateTime())
                    .endTime(ht.getEndTime())
                    .order(order)
                    .build());
        }
        return result;
    }

    public OaStatsVO getStats(LoginUser user) {
        List<ApprovalTaskVO> todos = listTodoTasks(user);
        long todoCount = todos.size();

        Date startOfToday = Date.from(LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant());
        long doneTodayCount = StringUtils.hasText(user.getUsername())
                ? historyService.createHistoricTaskInstanceQuery()
                        .taskAssignee(user.getUsername())
                        .finished()
                        .taskCompletedAfter(startOfToday)
                        .count()
                : 0L;

        LocalDateTime overdueThreshold = LocalDateTime.now().minusHours(24);
        long highRiskPending = 0L;
        long overdueCount = 0L;
        for (ApprovalTaskVO t : todos) {
            OaApprovalOrder o = t.getOrder();
            if (o != null) {
                if ("HIGH".equalsIgnoreCase(o.getAiRiskLevel())) {
                    highRiskPending++;
                }
                if (o.getCreatedAt() != null && o.getCreatedAt().isBefore(overdueThreshold)) {
                    overdueCount++;
                }
            }
        }

        long myPendingCount = orderMapper.selectCount(new LambdaQueryWrapper<OaApprovalOrder>()
                .eq(OaApprovalOrder::getApplicantId, user.getUserId())
                .eq(OaApprovalOrder::getStatus, "PENDING"));

        return OaStatsVO.builder()
                .todoCount(todoCount)
                .doneTodayCount(doneTodayCount)
                .highRiskPendingCount(highRiskPending)
                .overdueCount(overdueCount)
                .myPendingCount(myPendingCount)
                .build();
    }

    public List<Map<String, Object>> listTransferCandidates(LoginUser currentUser) {
        List<SysUser> users = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getEnabled, true)
                .orderByAsc(SysUser::getId));
        List<Map<String, Object>> list = new ArrayList<>();
        for (SysUser u : users) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", u.getId());
            item.put("username", u.getUsername());
            item.put("nickname", StringUtils.hasText(u.getNickname()) ? u.getNickname() : u.getUsername());
            item.put("deptId", u.getDeptId());
            item.put("roleCode", u.getRoleCode());
            item.put("isSelf", currentUser != null && u.getId().equals(currentUser.getUserId()));
            list.add(item);
        }
        return list;
    }

    public List<ProcessTimelineVO> getTimeline(Long orderId, LoginUser user) {
        OaApprovalOrder order = getOrder(orderId, user);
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

    public OaDiagramVO getDiagram(Long orderId, LoginUser user) {
        OaApprovalOrder order = getOrder(orderId, user);
        if (!StringUtils.hasText(order.getProcessInstanceId())) {
            return OaDiagramVO.builder()
                    .processKey(order.getProcessKey())
                    .nodes(List.of())
                    .edges(List.of())
                    .completedActivityIds(List.of())
                    .activeActivityIds(List.of())
                    .build();
        }

        String procInstId = order.getProcessInstanceId();
        HistoricProcessInstance hpi = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(procInstId)
                .singleResult();

        List<HistoricActivityInstance> activities = historyService.createHistoricActivityInstanceQuery()
                .processInstanceId(procInstId)
                .list();

        Set<String> completedIds = new LinkedHashSet<>();
        Set<String> activeIds = new LinkedHashSet<>();
        for (HistoricActivityInstance act : activities) {
            if (act.getEndTime() != null) {
                completedIds.add(act.getActivityId());
            } else {
                activeIds.add(act.getActivityId());
            }
        }
        completedIds.removeAll(activeIds);

        String resolvedKey = StringUtils.hasText(order.getProcessKey())
                ? order.getProcessKey()
                : (hpi != null ? hpi.getProcessDefinitionKey() : null);

        WorkflowGraphDTO graph = null;
        if (StringUtils.hasText(resolvedKey)) {
            OaProcessModel customModel = processModelMapper.selectOne(
                    new LambdaQueryWrapper<OaProcessModel>().eq(OaProcessModel::getModelKey, resolvedKey)
            );
            if (customModel != null && StringUtils.hasText(customModel.getGraphJson())) {
                try {
                    graph = objectMapper.readValue(customModel.getGraphJson(), WorkflowGraphDTO.class);
                } catch (Exception ignored) {
                }
            }
        }

        if (graph == null && hpi != null && StringUtils.hasText(hpi.getProcessDefinitionId())) {
            graph = buildGraphFromBpmnModel(repositoryService.getBpmnModel(hpi.getProcessDefinitionId()));
        }

        return OaDiagramVO.builder()
                .processKey(resolvedKey)
                .nodes(graph != null && graph.getNodes() != null ? graph.getNodes() : List.of())
                .edges(graph != null && graph.getEdges() != null ? graph.getEdges() : List.of())
                .completedActivityIds(new ArrayList<>(completedIds))
                .activeActivityIds(new ArrayList<>(activeIds))
                .build();
    }

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder completeTask(String taskId, CompleteTaskRequest req, LoginUser user) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BusinessException(ErrorCode.OA_TASK_NOT_FOUND);
        }

        String procInstId = task.getProcessInstanceId();
        OaApprovalOrder order = orderMapper.selectOne(
                new LambdaQueryWrapper<OaApprovalOrder>().eq(OaApprovalOrder::getProcessInstanceId, procInstId)
        );
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }

        assertCanOperateTask(task, order, user);

        boolean approved = Boolean.TRUE.equals(req.getApproved());
        String displayName = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        String commentText = StringUtils.hasText(req.getComment())
                ? displayName + ": " + req.getComment().trim()
                : displayName + ": " + (approved ? "同意" : "驳回");
        taskService.addComment(taskId, procInstId, commentText);

        if (task.getAssignee() == null) {
            taskService.claim(taskId, user.getUsername());
        } else if (!task.getAssignee().equals(user.getUsername()) && user.isAdmin()) {
            taskService.setAssignee(taskId, user.getUsername());
        }

        Map<String, Object> completeVars = new HashMap<>();
        completeVars.put("approved", approved);
        if (!approved) {
            completeVars.put("anyRejected", true);
        }
        taskService.complete(taskId, completeVars);

        ProcessInstance remaining = runtimeService.createProcessInstanceQuery()
                .processInstanceId(procInstId)
                .singleResult();
        List<Task> nextTasks = remaining != null
                ? taskService.createTaskQuery().processInstanceId(procInstId).list()
                : List.of();

        if (remaining == null) {
            Object anyRejVar = null;
            try {
                var hvi = historyService.createHistoricVariableInstanceQuery()
                        .processInstanceId(procInstId)
                        .variableName("anyRejected")
                        .singleResult();
                if (hvi != null) {
                    anyRejVar = hvi.getValue();
                }
            } catch (Exception ignored) {
            }
            boolean finalApproved = approved && !Boolean.TRUE.equals(anyRejVar);
            order.setStatus(finalApproved ? "APPROVED" : "REJECTED");
            order.setCurrentNode(finalApproved ? "审批通过" : "审批驳回");
        } else {
            order.setCurrentNode(formatActiveNodeNames(nextTasks));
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
        } else if (!nextTasks.isEmpty()) {
            String todoTitle = "新审批待办: " + order.getTitle();
            String todoContent = String.format("审批单 %s（%s）已流转至【%s】，请及时处理。",
                    order.getOrderNo(), order.getBizType(), order.getCurrentNode());
            notifyActiveTasks(order, nextTasks, "APPROVAL_TODO", todoTitle, todoContent);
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
        OaApprovalOrder order = orderMapper.selectOne(
                new LambdaQueryWrapper<OaApprovalOrder>().eq(OaApprovalOrder::getProcessInstanceId, procInstId)
        );
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }

        assertCanOperateTask(task, order, user);

        String targetUsername = req.getTargetUsername().trim();
        if (targetUsername.equals(user.getUsername())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "不能将任务转交给自己");
        }
        SysUser targetUser = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, targetUsername)
        );
        if (targetUser == null || !Boolean.TRUE.equals(targetUser.getEnabled())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "目标转交人不存在或已被禁用");
        }

        taskService.setAssignee(taskId, targetUsername);

        String displayName = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        String targetDisplay = StringUtils.hasText(targetUser.getNickname()) ? targetUser.getNickname() : targetUsername;
        String note = displayName + " 转交任务给 " + targetDisplay + " (" + targetUsername + ")"
                + (StringUtils.hasText(req.getComment()) ? "（" + req.getComment().trim() + "）" : "");
        taskService.addComment(taskId, procInstId, note);

        auditLogService.record(user, "OA", "TRANSFER_TASK", order.getOrderNo(), note);

        notificationService.notifyUser(
                targetUser.getId(),
                "APPROVAL_TODO",
                "收到转交审批: " + order.getTitle(),
                String.format("%s（单号：%s，节点：%s）", note, order.getOrderNo(), task.getName()),
                "OA_ORDER",
                order.getId()
        );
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
    public OaApprovalOrder returnTask(String taskId, CompleteTaskRequest req, LoginUser user) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BusinessException(ErrorCode.OA_TASK_NOT_FOUND);
        }
        String procInstId = task.getProcessInstanceId();
        OaApprovalOrder order = orderMapper.selectOne(
                new LambdaQueryWrapper<OaApprovalOrder>().eq(OaApprovalOrder::getProcessInstanceId, procInstId)
        );
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }
        assertCanOperateTask(task, order, user);

        String displayName = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        String reason = StringUtils.hasText(req.getComment()) ? req.getComment().trim() : "请补充材料后重新提交";
        String commentText = displayName + " [退回修改]: " + reason;
        taskService.addComment(taskId, procInstId, commentText);

        ProcessInstance active = runtimeService.createProcessInstanceQuery()
                .processInstanceId(procInstId)
                .singleResult();
        if (active != null) {
            runtimeService.deleteProcessInstance(procInstId, "审批人退回修改: " + reason);
        }

        order.setStatus("RETURNED");
        order.setCurrentNode("待申请人修改重提");
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);

        auditLogService.record(user, "OA", "RETURN_TASK", order.getOrderNo(), commentText);
        notificationService.notifyUser(
                order.getApplicantId(),
                "APPROVAL_RETURNED",
                "审批被退回修改: " + order.getTitle(),
                String.format("您的审批单 %s（%s）已被 %s 退回修改，意见：%s。修改后可直接重新提交。",
                        order.getOrderNo(), order.getBizType(), displayName, reason),
                "OA_ORDER",
                order.getId()
        );
        return order;
    }

    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder resubmitOrder(Long orderId, SubmitApprovalRequest req, LoginUser user) {
        OaApprovalOrder order = orderMapper.selectById(orderId);
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }
        if (!user.isAdmin() && !user.getUserId().equals(order.getApplicantId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅申请人或管理员可重新提交该审批单");
        }
        if (!"RETURNED".equalsIgnoreCase(order.getStatus()) && !"WITHDRAWN".equalsIgnoreCase(order.getStatus())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "仅「已退回」或「已撤回」状态的单据支持修改重提");
        }

        String bizType = StringUtils.hasText(req.getBizType()) ? req.getBizType().trim().toUpperCase() : order.getBizType();
        BigDecimal amount = req.getAmount() != null ? req.getAmount() : order.getAmount();
        if (("EXPENSE".equals(bizType) || "PURCHASE".equals(bizType) || "CONTRACT".equals(bizType) || "MAJOR_CONTRACT".equals(bizType))
                && (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "报销、采购与合同类单据申请金额必须大于 0");
        }
        int days = (req.getDays() != null && req.getDays() > 0) ? req.getDays() : (order.getDays() != null ? order.getDays() : 1);

        if (StringUtils.hasText(req.getTitle())) {
            order.setTitle(req.getTitle().trim());
        }
        order.setBizType(bizType);
        order.setAmount(amount != null ? amount : BigDecimal.ZERO);
        if (req.getCity() != null) order.setCity(req.getCity());
        order.setDays(days);
        if (req.getLeaveType() != null) order.setLeaveType(req.getLeaveType());
        if (req.getItemSpec() != null) order.setItemSpec(req.getItemSpec());
        if (req.getReason() != null) order.setReason(req.getReason());
        if (req.getFormTemplateId() != null) order.setFormTemplateId(req.getFormTemplateId());
        if (req.getFormDataJson() != null) order.setFormDataJson(req.getFormDataJson());
        if (req.getAttachmentsJson() != null) order.setAttachmentsJson(req.getAttachmentsJson());
        if (req.getCcUserIds() != null) order.setCcUserIds(normalizeCcUserIds(req.getCcUserIds()));

        String processKey = StringUtils.hasText(req.getProcessKey())
                ? req.getProcessKey().trim()
                : (StringUtils.hasText(order.getProcessKey()) ? order.getProcessKey() : resolveProcessKey(bizType));
        order.setProcessKey(processKey);
        order.setStatus("PENDING");
        order.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(order);

        String directManager = resolveDirectManagerUsername(user);
        Map<String, Object> variables = new HashMap<>();
        variables.put("orderId", order.getId());
        variables.put("amount", order.getAmount().doubleValue());
        variables.put("days", days);
        variables.put("applicantId", order.getApplicantId());
        variables.put("applicantUsername", user.getUsername());
        variables.put("directManager", directManager);
        variables.put("asyncAuditMode", true);
        variables.put("anyRejected", false);
        injectDynamicFormVariables(variables, req.getFormDataJson());

        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                processKey, String.valueOf(order.getId()), variables
        );
        List<Task> activeTasks = taskService.createTaskQuery()
                .processInstanceId(instance.getProcessInstanceId())
                .list();

        OaApprovalOrder updated = orderMapper.selectById(order.getId());
        updated.setProcessInstanceId(instance.getProcessInstanceId());
        updated.setCurrentNode(formatActiveNodeNames(activeTasks));
        updated.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(updated);

        scheduleAsyncAuditAfterCommit(updated.getId(), instance.getProcessInstanceId());

        auditLogService.record(user, "OA", "RESUBMIT_ORDER", updated.getOrderNo(),
                "修改并重新提交审批单：" + updated.getTitle());
        notifyActiveTasks(
                updated,
                activeTasks,
                "APPROVAL_TODO",
                "重新提交的审批待办: " + updated.getTitle(),
                String.format("%s 修改并重新提交了 %s 审批单（%s），当前节点：%s",
                        updated.getApplicantName(), bizType, updated.getOrderNo(), updated.getCurrentNode())
        );
        return updated;
    }

    public void remindOrder(Long orderId, LoginUser user) {
        OaApprovalOrder order = getOrder(orderId, user);
        if (!user.isAdmin() && !user.getUserId().equals(order.getApplicantId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "仅申请人或管理员可发起催办");
        }
        if (!"PENDING".equals(order.getStatus()) || !StringUtils.hasText(order.getProcessInstanceId())) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "仅审批中的单据支持催办");
        }

        List<Task> activeTasks = taskService.createTaskQuery()
                .processInstanceId(order.getProcessInstanceId())
                .list();
        if (activeTasks.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "当前无待办节点可催办");
        }

        String actor = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        notifyActiveTasks(
                order,
                activeTasks,
                "APPROVAL_REMIND",
                "审批催办提醒: " + order.getTitle(),
                String.format("%s 催办了审批单 %s（%s），当前停留在【%s】，请尽快处理。",
                        actor, order.getOrderNo(), order.getBizType(), order.getCurrentNode())
        );

        auditLogService.record(user, "OA", "REMIND_ORDER", order.getOrderNo(),
                "发起催办，当前节点：" + order.getCurrentNode());
    }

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

    public String exportCsv(LoginUser user, String bizType, String status, String riskLevel, String keyword) {
        List<OaApprovalOrder> orders = listAllOrders(user, bizType, status, riskLevel, keyword);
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

    private void assertCanOperateTask(Task task, OaApprovalOrder order, LoginUser user) {
        if (user.isAdmin()) {
            return;
        }
        if (StringUtils.hasText(task.getAssignee())) {
            if (!task.getAssignee().equals(user.getUsername())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "该审批任务已指派给其他审批人");
            }
            return;
        }

        List<IdentityLink> links = taskService.getIdentityLinksForTask(task.getId());
        Set<String> candidateGroups = links.stream()
                .filter(l -> IdentityLinkType.CANDIDATE.equals(l.getType()) && StringUtils.hasText(l.getGroupId()))
                .map(l -> l.getGroupId().toUpperCase())
                .collect(Collectors.toSet());

        String roleCode = user.getRoleCode() != null ? user.getRoleCode().toUpperCase() : "";
        if (!candidateGroups.isEmpty() && !candidateGroups.contains(roleCode)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "您所在角色无权办理当前审批节点");
        }
        if ("MANAGER".equals(roleCode)) {
            Set<Long> managedDepts = resolveManagedDeptIds(user.getDeptId());
            if (!managedDepts.contains(order.getDeptId())) {
                throw new BusinessException(ErrorCode.FORBIDDEN, "您只能审批本部门及下属部门的待办单据");
            }
        }
    }

    private boolean canViewOrder(OaApprovalOrder order, LoginUser user) {
        if (hasCompanyWideAccess(user)) {
            return true;
        }
        if (user.getUserId().equals(order.getApplicantId())) {
            return true;
        }
        if (parseCcUserIds(order.getCcUserIds()).contains(user.getUserId())) {
            return true;
        }
        if ("MANAGER".equalsIgnoreCase(user.getRoleCode())) {
            Set<Long> managedDepts = resolveManagedDeptIds(user.getDeptId());
            if (managedDepts.contains(order.getDeptId())) {
                return true;
            }
        }
        if (StringUtils.hasText(order.getProcessInstanceId()) && StringUtils.hasText(user.getUsername())) {
            long assignedCount = taskService.createTaskQuery()
                    .processInstanceId(order.getProcessInstanceId())
                    .taskAssignee(user.getUsername())
                    .count();
            if (assignedCount > 0) {
                return true;
            }
            long historicCount = historyService.createHistoricTaskInstanceQuery()
                    .processInstanceId(order.getProcessInstanceId())
                    .taskAssignee(user.getUsername())
                    .count();
            if (historicCount > 0) {
                return true;
            }
        }
        return false;
    }

    private void notifyActiveTasks(OaApprovalOrder order, List<Task> tasks, String type, String title, String content) {
        if (tasks == null || tasks.isEmpty()) {
            return;
        }
        Set<String> notifiedRoles = new HashSet<>();
        Set<Long> notifiedUsers = new HashSet<>();

        for (Task t : tasks) {
            if (StringUtils.hasText(t.getAssignee())) {
                SysUser assigneeUser = userMapper.selectOne(
                        new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, t.getAssignee())
                );
                if (assigneeUser != null && notifiedUsers.add(assigneeUser.getId())) {
                    notificationService.notifyUser(assigneeUser.getId(), type, title, content, "OA_ORDER", order.getId());
                }
                continue;
            }
            List<IdentityLink> links = taskService.getIdentityLinksForTask(t.getId());
            for (IdentityLink link : links) {
                if (IdentityLinkType.CANDIDATE.equals(link.getType()) && StringUtils.hasText(link.getGroupId())) {
                    String group = link.getGroupId().trim().toUpperCase();
                    if (notifiedRoles.add(group)) {
                        notificationService.notifyRole(group, type, title, content, "OA_ORDER", order.getId());
                    }
                }
            }
        }
    }

    private Map<String, OaApprovalOrder> batchFindOrdersByProcessInstanceIds(List<String> rawIds) {
        List<String> ids = rawIds.stream().filter(StringUtils::hasText).distinct().toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return orderMapper.selectList(
                        new LambdaQueryWrapper<OaApprovalOrder>().in(OaApprovalOrder::getProcessInstanceId, ids))
                .stream()
                .filter(o -> StringUtils.hasText(o.getProcessInstanceId()))
                .collect(Collectors.toMap(OaApprovalOrder::getProcessInstanceId, o -> o, (a, b) -> a));
    }

    private WorkflowGraphDTO buildGraphFromBpmnModel(BpmnModel model) {
        if (model == null || model.getMainProcess() == null) {
            return null;
        }
        List<WorkflowGraphDTO.NodeDTO> nodes = new ArrayList<>();
        List<WorkflowGraphDTO.EdgeDTO> edges = new ArrayList<>();
        Map<String, WorkflowGraphDTO.NodeDTO> nodeMap = new LinkedHashMap<>();

        for (FlowElement el : model.getMainProcess().getFlowElements()) {
            if (el instanceof SequenceFlow sf) {
                WorkflowGraphDTO.EdgeDTO edge = new WorkflowGraphDTO.EdgeDTO();
                edge.setId(sf.getId());
                edge.setSource(sf.getSourceRef());
                edge.setTarget(sf.getTargetRef());
                edge.setLabel(sf.getName());
                edge.setCondition(sf.getConditionExpression());
                edges.add(edge);
            } else {
                String type = null;
                String groups = null;
                String assignee = null;
                if (el instanceof StartEvent) {
                    type = "startEvent";
                } else if (el instanceof EndEvent) {
                    type = "endEvent";
                } else if (el instanceof ServiceTask) {
                    type = "aiAudit";
                } else if (el instanceof ExclusiveGateway) {
                    type = "exclusiveGateway";
                } else if (el instanceof ParallelGateway) {
                    type = "parallelGateway";
                } else if (el instanceof UserTask ut) {
                    type = "userTask";
                    assignee = ut.getAssignee();
                    if (ut.getCandidateGroups() != null && !ut.getCandidateGroups().isEmpty()) {
                        groups = String.join(",", ut.getCandidateGroups());
                    }
                }
                if (type != null) {
                    WorkflowGraphDTO.NodeDTO n = new WorkflowGraphDTO.NodeDTO();
                    n.setId(el.getId());
                    n.setType(type);
                    n.setLabel(StringUtils.hasText(el.getName()) ? el.getName() : el.getId());
                    n.setCandidateGroups(groups);
                    n.setAssignee(assignee);
                    nodeMap.put(el.getId(), n);
                }
            }
        }

        Map<String, List<String>> adj = new HashMap<>();
        for (WorkflowGraphDTO.EdgeDTO e : edges) {
            adj.computeIfAbsent(e.getSource(), k -> new ArrayList<>()).add(e.getTarget());
        }
        Map<String, Integer> depth = new HashMap<>();
        Deque<String> queue = new ArrayDeque<>();
        for (WorkflowGraphDTO.NodeDTO n : nodeMap.values()) {
            if ("startEvent".equals(n.getType())) {
                depth.put(n.getId(), 0);
                queue.add(n.getId());
            }
        }
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            int d = depth.getOrDefault(cur, 0);
            for (String nxt : adj.getOrDefault(cur, Collections.emptyList())) {
                if (!depth.containsKey(nxt)) {
                    depth.put(nxt, d + 1);
                    queue.add(nxt);
                }
            }
        }
        Map<Integer, List<WorkflowGraphDTO.NodeDTO>> layers = new LinkedHashMap<>();
        for (WorkflowGraphDTO.NodeDTO n : nodeMap.values()) {
            int d = depth.getOrDefault(n.getId(), 0);
            layers.computeIfAbsent(d, k -> new ArrayList<>()).add(n);
        }
        for (Map.Entry<Integer, List<WorkflowGraphDTO.NodeDTO>> entry : layers.entrySet()) {
            int col = entry.getKey();
            List<WorkflowGraphDTO.NodeDTO> colNodes = entry.getValue();
            for (int row = 0; row < colNodes.size(); row++) {
                WorkflowGraphDTO.NodeDTO n = colNodes.get(row);
                n.setX((double) (24 + col * 196));
                n.setY((double) (28 + row * 92));
                nodes.add(n);
            }
        }

        WorkflowGraphDTO dto = new WorkflowGraphDTO();
        dto.setNodes(nodes);
        dto.setEdges(edges);
        return dto;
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

    private String normalizeCcUserIds(String raw) {
        List<Long> ids = parseCcUserIds(raw);
        if (ids.isEmpty()) {
            return null;
        }
        return "," + ids.stream().map(String::valueOf).collect(Collectors.joining(",")) + ",";
    }

    private List<Long> parseCcUserIds(String raw) {
        if (!StringUtils.hasText(raw)) {
            return List.of();
        }
        List<Long> res = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                try {
                    res.add(Long.parseLong(trimmed));
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return res.stream().distinct().toList();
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
            case "MAJOR_CONTRACT" -> "majorContractCountersignProcess";
            case "CUSTOM" -> "expenseApprovalProcess";
            default -> throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的审批业务类型: " + bizType);
        };
    }

    private void injectDynamicFormVariables(Map<String, Object> variables, String formDataJson) {
        if (!StringUtils.hasText(formDataJson)) {
            return;
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(formDataJson, new TypeReference<>() {});
            for (Map.Entry<String, Object> entry : parsed.entrySet()) {
                String key = entry.getKey();
                Object val = entry.getValue();
                if (!StringUtils.hasText(key) || val == null) {
                    continue;
                }
                if (val instanceof Number || val instanceof Boolean || val instanceof String) {
                    variables.put("form_" + key.trim(), val);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void scheduleAsyncAuditAfterCommit(Long orderId, String processInstanceId) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    asyncComplianceAuditRunner.runAsyncAudit(orderId, processInstanceId);
                }
            });
        } else {
            asyncComplianceAuditRunner.runAsyncAudit(orderId, processInstanceId);
        }
    }

    private String formatActiveNodeNames(List<Task> activeTasks) {
        if (activeTasks == null || activeTasks.isEmpty()) {
            return "流程结束";
        }
        return activeTasks.stream()
                .map(Task::getName)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.joining(" + "));
    }

    private String resolveDirectManagerUsername(LoginUser applicant) {
        if (applicant == null || applicant.getDeptId() == null) {
            return "";
        }
        List<SysDept> allDepts = deptMapper.selectList(null);
        Map<Long, SysDept> deptMap = allDepts.stream()
                .collect(Collectors.toMap(SysDept::getId, d -> d, (a, b) -> a));

        Long cursor = applicant.getDeptId();
        Set<Long> visited = new HashSet<>();
        while (cursor != null && cursor > 0 && visited.add(cursor)) {
            SysDept dept = deptMap.get(cursor);
            List<SysUser> deptManagers = userMapper.selectList(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getDeptId, cursor)
                    .eq(SysUser::getEnabled, true)
                    .in(SysUser::getRoleCode, List.of("MANAGER", "ADMIN"))
                    .ne(SysUser::getId, applicant.getUserId()));
            if (!deptManagers.isEmpty()) {
                if (dept != null && StringUtils.hasText(dept.getLeaderName())) {
                    String leader = dept.getLeaderName().trim();
                    for (SysUser candidate : deptManagers) {
                        if (leader.equals(candidate.getNickname()) || leader.equals(candidate.getUsername())) {
                            return candidate.getUsername();
                        }
                    }
                }
                return deptManagers.getFirst().getUsername();
            }
            cursor = dept != null ? dept.getParentId() : null;
        }
        return "";
    }

    private boolean hasCompanyWideAccess(LoginUser user) {
        return user != null && user.getRoleCode() != null
                && COMPANY_WIDE_ROLES.contains(user.getRoleCode().toUpperCase());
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
