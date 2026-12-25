package com.yosoo.rag.module.oa.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.module.oa.dto.WorkflowGraphDTO;
import com.yosoo.rag.module.oa.dto.WorkflowGraphDTO.EdgeDTO;
import com.yosoo.rag.module.oa.dto.WorkflowGraphDTO.NodeDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class BpmnXmlGenerator {

    private static final Pattern KEY_PATTERN = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_-]*$");
    private static final String DEFAULT_AI_DELEGATE = "${aiComplianceAuditDelegate}";
    private static final String DEFAULT_CANDIDATE_GROUPS = "MANAGER,ADMIN";

    private final ObjectMapper objectMapper;

    public String generate(String modelKey, String processName, String graphJson) {
        if (!StringUtils.hasText(modelKey) || !KEY_PATTERN.matcher(modelKey.trim()).matches()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程标识格式无效，仅允许字母或下划线开头，包含字母、数字、下划线或连字符");
        }
        if (!StringUtils.hasText(graphJson)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程图 JSON 不能为空");
        }

        WorkflowGraphDTO graph;
        try {
            graph = objectMapper.readValue(graphJson, WorkflowGraphDTO.class);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程图 JSON 解析失败: " + ex.getOriginalMessage());
        }

        List<NodeDTO> nodes = graph.getNodes() != null ? graph.getNodes() : Collections.emptyList();
        List<EdgeDTO> edges = graph.getEdges() != null ? graph.getEdges() : Collections.emptyList();
        if (nodes.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程图至少包含一个节点");
        }

        Set<String> nodeIds = new HashSet<>();
        int startCount = 0;
        int endCount = 0;
        for (NodeDTO node : nodes) {
            if (!StringUtils.hasText(node.getId())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "存在缺少 ID 的流程节点");
            }
            String nodeId = node.getId().trim();
            if (!KEY_PATTERN.matcher(nodeId).matches()) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "节点 ID 格式无效: " + nodeId);
            }
            if (!nodeIds.add(nodeId)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "存在重复的节点 ID: " + nodeId);
            }
            if ("startEvent".equals(node.getType())) {
                startCount++;
            } else if ("endEvent".equals(node.getType())) {
                endCount++;
            }
        }

        if (startCount < 1) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程图必须包含至少一个开始节点 (startEvent)");
        }
        if (endCount < 1) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "流程图必须包含至少一个结束节点 (endEvent)");
        }

        String safeKey = modelKey.trim();
        String safeName = StringUtils.hasText(processName) ? processName.trim() : safeKey;

        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        xml.append("<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\"\n");
        xml.append("             xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"\n");
        xml.append("             xmlns:flowable=\"http://flowable.org/bpmn\"\n");
        xml.append("             targetNamespace=\"http://yosoo.com/oa/custom\">\n");
        xml.append("    <process id=\"").append(escapeXmlAttr(safeKey))
                .append("\" name=\"").append(escapeXmlAttr(safeName))
                .append("\" isExecutable=\"true\">\n");

        for (NodeDTO node : nodes) {
            appendNode(xml, node);
        }

        Set<String> edgeIds = new HashSet<>();
        for (int i = 0; i < edges.size(); i++) {
            EdgeDTO edge = edges.get(i);
            if (!StringUtils.hasText(edge.getSource()) || !StringUtils.hasText(edge.getTarget())) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "连线必须指定有效的源节点和目标节点");
            }
            String source = edge.getSource().trim();
            String target = edge.getTarget().trim();
            if (!nodeIds.contains(source) || !nodeIds.contains(target)) {
                throw new BusinessException(ErrorCode.BAD_REQUEST, "连线引用了不存在的节点: " + source + " -> " + target);
            }
            String edgeId = StringUtils.hasText(edge.getId()) ? edge.getId().trim() : "flow_" + (i + 1);
            if (!KEY_PATTERN.matcher(edgeId).matches() || !edgeIds.add(edgeId)) {
                edgeId = "flow_" + (i + 1);
                while (!edgeIds.add(edgeId)) {
                    edgeId = edgeId + "_x";
                }
            }
            appendEdge(xml, edgeId, source, target, edge.getLabel(), edge.getCondition());
        }

        xml.append("    </process>\n");
        xml.append("</definitions>\n");
        return xml.toString();
    }

    private void appendNode(StringBuilder xml, NodeDTO node) {
        String id = escapeXmlAttr(node.getId().trim());
        String type = node.getType() != null ? node.getType().trim() : "";
        String label = StringUtils.hasText(node.getLabel()) ? node.getLabel().trim() : node.getId().trim();
        String nameAttr = escapeXmlAttr(label);

        switch (type) {
            case "startEvent" -> xml.append("        <startEvent id=\"").append(id)
                    .append("\" name=\"").append(nameAttr).append("\"/>\n");
            case "endEvent" -> xml.append("        <endEvent id=\"").append(id)
                    .append("\" name=\"").append(nameAttr).append("\"/>\n");
            case "aiAudit" -> {
                String delegateExpr = StringUtils.hasText(node.getDelegateExpression())
                        ? node.getDelegateExpression().trim()
                        : DEFAULT_AI_DELEGATE;
                xml.append("        <serviceTask id=\"").append(id)
                        .append("\" name=\"").append(nameAttr)
                        .append("\" flowable:delegateExpression=\"").append(escapeXmlAttr(delegateExpr))
                        .append("\"/>\n");
            }
            case "userTask" -> {
                xml.append("        <userTask id=\"").append(id)
                        .append("\" name=\"").append(nameAttr).append("\"");
                boolean hasAssignee = StringUtils.hasText(node.getAssignee());
                boolean hasGroups = StringUtils.hasText(node.getCandidateGroups());
                if (hasAssignee) {
                    xml.append(" flowable:assignee=\"").append(escapeXmlAttr(node.getAssignee().trim())).append("\"");
                }
                if (hasGroups) {
                    xml.append(" flowable:candidateGroups=\"").append(escapeXmlAttr(node.getCandidateGroups().trim())).append("\"");
                } else if (!hasAssignee) {
                    xml.append(" flowable:candidateGroups=\"").append(DEFAULT_CANDIDATE_GROUPS).append("\"");
                }
                xml.append("/>\n");
            }
            case "exclusiveGateway" -> xml.append("        <exclusiveGateway id=\"").append(id)
                    .append("\" name=\"").append(nameAttr).append("\"/>\n");
            default -> throw new BusinessException(ErrorCode.BAD_REQUEST, "不支持的流程节点类型: " + type);
        }
    }

    private void appendEdge(StringBuilder xml, String id, String source, String target, String label, String condition) {
        xml.append("        <sequenceFlow id=\"").append(escapeXmlAttr(id)).append("\"");
        if (StringUtils.hasText(label)) {
            xml.append(" name=\"").append(escapeXmlAttr(label.trim())).append("\"");
        }
        xml.append(" sourceRef=\"").append(escapeXmlAttr(source))
                .append("\" targetRef=\"").append(escapeXmlAttr(target)).append("\"");
        if (StringUtils.hasText(condition)) {
            String safeCdata = condition.trim().replace("]]>", "]]]]><![CDATA[>");
            xml.append(">\n");
            xml.append("            <conditionExpression xsi:type=\"tFormalExpression\"><![CDATA[")
                    .append(safeCdata)
                    .append("]]></conditionExpression>\n");
            xml.append("        </sequenceFlow>\n");
        } else {
            xml.append("/>\n");
        }
    }

    private String escapeXmlAttr(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
