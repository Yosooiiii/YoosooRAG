package com.yosoo.rag.module.oa.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.CompleteTaskRequest;
import com.yosoo.rag.module.oa.dto.SubmitApprovalRequest;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.mapper.OaApprovalOrderMapper;
import lombok.RequiredArgsConstructor;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.flowable.engine.runtime.ProcessInstance;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * OA 审批业务与 Flowable 流程协同服务
 */
@Service
@RequiredArgsConstructor
public class OaApprovalService {

    private static final String PROCESS_KEY = "expenseApprovalProcess";

    private final OaApprovalOrderMapper orderMapper;
    private final RuntimeService runtimeService;
    private final TaskService taskService;

    /**
     * 员工提交审批单 -> 持久化业务单据 -> 启动 Flowable 流程（自动触发 AI 合规预审 ServiceTask）
     */
    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder submitOrder(SubmitApprovalRequest req, LoginUser applicant) {
        OaApprovalOrder order = new OaApprovalOrder();
        order.setOrderNo(generateOrderNo());
        order.setBizType(req.getBizType() != null ? req.getBizType() : "EXPENSE");
        order.setTitle(req.getTitle());
        order.setApplicantId(applicant.getUserId());
        order.setDeptId(applicant.getDeptId());
        order.setAmount(req.getAmount());
        order.setCity(req.getCity());
        order.setDays(req.getDays() != null ? req.getDays() : 1);
        order.setReason(req.getReason());
        order.setStatus("PENDING");
        orderMapper.insert(order);

        Map<String, Object> variables = new HashMap<>();
        variables.put("orderId", order.getId());
        variables.put("amount", order.getAmount().doubleValue());
        variables.put("applicantId", applicant.getUserId());

        // 启动流程实例：Flowable 会立即执行 aiComplianceAuditTask，再停留在 deptManagerApproveTask
        ProcessInstance instance = runtimeService.startProcessInstanceByKey(
                PROCESS_KEY, String.valueOf(order.getId()), variables
        );

        // 回写流程实例 ID，并重新查库拿到 AI 预审节点刚写入的 riskLevel 与建议
        OaApprovalOrder updated = orderMapper.selectById(order.getId());
        updated.setProcessInstanceId(instance.getProcessInstanceId());
        orderMapper.updateById(updated);
        return updated;
    }

    /**
     * 查询“我发起的”审批单列表
     */
    public List<OaApprovalOrder> listMyOrders(LoginUser user) {
        LambdaQueryWrapper<OaApprovalOrder> wrapper = new LambdaQueryWrapper<OaApprovalOrder>()
                .orderByDesc(OaApprovalOrder::getCreatedAt);
        if (!user.isAdmin()) {
            wrapper.eq(OaApprovalOrder::getApplicantId, user.getUserId());
        }
        return orderMapper.selectList(wrapper);
    }

    /**
     * 查询当前角色待办审批任务（按角色匹配 Flowable candidateGroups）
     */
    public List<ApprovalTaskVO> listTodoTasks(LoginUser approver) {
        List<Task> tasks = taskService.createTaskQuery()
                .taskCandidateGroup(approver.getRoleCode())
                .orderByTaskCreateTime().desc()
                .list();

        return tasks.stream().map(task -> {
            OaApprovalOrder order = orderMapper.selectOne(
                    new LambdaQueryWrapper<OaApprovalOrder>()
                            .eq(OaApprovalOrder::getProcessInstanceId, task.getProcessInstanceId())
            );
            return ApprovalTaskVO.builder()
                    .taskId(task.getId())
                    .taskName(task.getName())
                    .processInstanceId(task.getProcessInstanceId())
                    .createTime(task.getCreateTime())
                    .order(order)
                    .build();
        }).toList();
    }

    /**
     * 审批人办理任务（同意或驳回），并同步更新业务单据最终状态
     */
    @Transactional(rollbackFor = Exception.class)
    public OaApprovalOrder completeTask(String taskId, CompleteTaskRequest req, LoginUser approver) {
        Task task = taskService.createTaskQuery().taskId(taskId).singleResult();
        if (task == null) {
            throw new BusinessException(ErrorCode.OA_TASK_NOT_FOUND);
        }

        String procInstId = task.getProcessInstanceId();
        if (req.getComment() != null && !req.getComment().isBlank()) {
            taskService.addComment(taskId, procInstId, approver.getNickname() + ": " + req.getComment());
        }

        Map<String, Object> vars = Map.of("approved", Boolean.TRUE.equals(req.getApproved()));
        taskService.claim(taskId, approver.getUsername());
        taskService.complete(taskId, vars);

        OaApprovalOrder order = orderMapper.selectOne(
                new LambdaQueryWrapper<OaApprovalOrder>().eq(OaApprovalOrder::getProcessInstanceId, procInstId)
        );
        if (order == null) {
            throw new BusinessException(ErrorCode.OA_ORDER_NOT_FOUND);
        }

        // 检查流程实例是否已经流转结束
        ProcessInstance remaining = runtimeService.createProcessInstanceQuery()
                .processInstanceId(procInstId)
                .singleResult();
        if (remaining == null) {
            order.setStatus(Boolean.TRUE.equals(req.getApproved()) ? "APPROVED" : "REJECTED");
            orderMapper.updateById(order);
        }
        return order;
    }

    private String generateOrderNo() {
        String datePart = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        int rand = ThreadLocalRandom.current().nextInt(1000, 9999);
        return "OA-" + datePart + "-" + rand;
    }
}
