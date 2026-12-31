package com.yosoo.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.cache.DistributedStateStore;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.agent.dto.FlowCopilotChatRequest;
import com.yosoo.rag.module.agent.dto.FlowCopilotResponse;
import com.yosoo.rag.module.agent.service.FlowCopilotService;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import com.yosoo.rag.module.oa.dto.ApprovalTaskVO;
import com.yosoo.rag.module.oa.dto.OaStatsVO;
import com.yosoo.rag.module.oa.entity.OaApprovalOrder;
import com.yosoo.rag.module.oa.service.BpmnXmlGenerator;
import com.yosoo.rag.module.oa.service.OaApprovalService;
import com.yosoo.rag.module.rag.pipeline.HybridRetriever;
import com.yosoo.rag.module.system.service.AuditLogService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

class FlowCopilotAndOaTest {

    @Test
    void bpmnXmlGeneratorSupportsParallelGatewayCountersign() {
        BpmnXmlGenerator generator = new BpmnXmlGenerator(new ObjectMapper());
        String graphJson = """
                {
                  "nodes": [
                    {"id": "s1", "type": "startEvent", "label": "发起"},
                    {"id": "pg1", "type": "parallelGateway", "label": "并行会签分叉"},
                    {"id": "u1", "type": "userTask", "label": "经理会签", "candidateGroups": "MANAGER"},
                    {"id": "u2", "type": "userTask", "label": "财务会签", "candidateGroups": "FINANCE"},
                    {"id": "pg2", "type": "parallelGateway", "label": "并行汇聚"},
                    {"id": "e1", "type": "endEvent", "label": "结束"}
                  ],
                  "edges": [
                    {"id": "f1", "source": "s1", "target": "pg1"},
                    {"id": "f2", "source": "pg1", "target": "u1"},
                    {"id": "f3", "source": "pg1", "target": "u2"},
                    {"id": "f4", "source": "u1", "target": "pg2"},
                    {"id": "f5", "source": "u2", "target": "pg2"},
                    {"id": "f6", "source": "pg2", "target": "e1"}
                  ]
                }
                """;
        String xml = generator.generate("test_countersign", "测试会签", graphJson);
        assertTrue(xml.contains("<parallelGateway id=\"pg1\""));
        assertTrue(xml.contains("<parallelGateway id=\"pg2\""));
    }

    @Test
    void flowCopilotEnforcesHumanInTheLoopAndOwnerBoundToken() {
        OaApprovalService oaService = Mockito.mock(OaApprovalService.class);
        HybridRetriever retriever = Mockito.mock(HybridRetriever.class);
        LlmProviderService llmService = Mockito.mock(LlmProviderService.class);
        AuditLogService auditLogService = Mockito.mock(AuditLogService.class);

        YosooProperties props = new YosooProperties();
        props.getAi().setMockEnabled(true);

        FlowCopilotService service = new FlowCopilotService(
                oaService, retriever, llmService, auditLogService, props, new ObjectMapper());

        LoginUser manager = LoginUser.builder()
                .userId(2L).username("manager").nickname("张经理").roleCode("MANAGER").deptId(10L).build();
        LoginUser intruder = LoginUser.builder()
                .userId(3L).username("employee").nickname("王工").roleCode("EMPLOYEE").deptId(10L).build();

        OaApprovalOrder order = new OaApprovalOrder();
        order.setId(101L);
        order.setOrderNo("OA-20261231-1001");
        order.setTitle("上海出差报销");
        order.setBizType("EXPENSE");
        order.setAmount(new BigDecimal("1800"));
        order.setAiRiskLevel("LOW");
        order.setCurrentNode("部门经理审批");

        ApprovalTaskVO task = ApprovalTaskVO.builder()
                .taskId("task-101")
                .taskName("部门经理审批")
                .order(order)
                .build();

        when(oaService.getStats(manager)).thenReturn(OaStatsVO.builder().todoCount(1L).build());
        when(oaService.listTodoTasks(manager)).thenReturn(List.of(task));
        when(oaService.batchCompleteTasks(any(), eq(manager))).thenReturn(Map.of("processed", 1));

        FlowCopilotChatRequest req = new FlowCopilotChatRequest();
        req.setMessage("把金额 5000 以内且低风险的待办全部批量同意");

        FlowCopilotResponse resp = service.chat(req, manager);
        assertNotNull(resp.getActionCard());
        assertEquals("BATCH_APPROVE", resp.getActionCard().getActionType());
        assertEquals("L3_HIGH", resp.getActionCard().getRiskLevel());
        String token = resp.getActionCard().getActionToken();
        assertNotNull(token);

        // 1. 跨用户窃取 Token 必须被拦截
        assertThrows(BusinessException.class, () -> service.confirmAction(token, intruder));

        // 2. 本人确认执行成功
        Map<String, Object> confirmed = service.confirmAction(token, manager);
        assertEquals(Boolean.TRUE, confirmed.get("executed"));

        // 3. 一次性 Token 不可重放
        assertThrows(BusinessException.class, () -> service.confirmAction(token, manager));
    }

    @Test
    void distributedStateStoreWorksInCaffeineFallbackMode() {
        @SuppressWarnings("unchecked")
        ObjectProvider<StringRedisTemplate> emptyProvider = Mockito.mock(ObjectProvider.class);
        when(emptyProvider.getIfAvailable()).thenReturn(null);

        DistributedStateStore store = new DistributedStateStore(emptyProvider);
        assertFalse(store.isRedisEnabled());

        assertEquals(1L, store.incrementCounter("rate:test:1", 60));
        assertEquals(2L, store.incrementCounter("rate:test:1", 60));

        assertTrue(store.tryAcquireLock("dup:test:1", 5));
        assertFalse(store.tryAcquireLock("dup:test:1", 5));
    }
}
