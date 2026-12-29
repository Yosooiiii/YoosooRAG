package com.yosoo.rag.module.rag.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.api.ErrorCode;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.exception.BusinessException;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.common.util.MaskingUtil;
import com.yosoo.rag.module.agent.entity.AiAgent;
import com.yosoo.rag.module.agent.service.AiAgentService;
import com.yosoo.rag.module.agent.service.LlmProviderService;
import com.yosoo.rag.module.rag.dto.*;
import com.yosoo.rag.module.rag.entity.RagMessage;
import com.yosoo.rag.module.rag.entity.RagPromptTemplate;
import com.yosoo.rag.module.rag.entity.RagSession;
import com.yosoo.rag.module.rag.mapper.RagMessageMapper;
import com.yosoo.rag.module.rag.mapper.RagPromptTemplateMapper;
import com.yosoo.rag.module.rag.mapper.RagSessionMapper;
import com.yosoo.rag.module.monitor.service.AiQueryLogService;
import com.yosoo.rag.module.rag.pipeline.HybridRetriever;
import com.yosoo.rag.module.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RagChatService {

    private static final String DEFAULT_SYSTEM_PROMPT =
            "你是 YoosooRAG 企业制度与流程助手。优先依据参考企业制度准确回答并注明出处；在不违背公司硬性规定的前提下，可结合实操经验给出清晰建议。";
    private static final String AI_ENHANCE_APPENDIX = """

            【回答模式：制度优先 + AI 增强】
            1. 若命中了企业制度参考资料：先用「### 企业制度依据」准确提炼公司规定（金额、天数、审批节点严格忠于原文并标注《制度标题》），再视需要补充「### AI 实操建议与优化」（如填单话术、注意事项、计算示例、风险提醒），清晰区分公司规定与 AI 建议；
            2. 若未命中企业制度：先明确告知「当前企业知识库暂未收录相关内部制度」，再结合通用国家法规或企业管理最佳实践给出有价值的参考解答，不要生硬拒答。
            """;
    private static final String STRICT_RAG_REFUSAL =
            "当前智能体已开启严格制度溯源模式，在您的权限与绑定知识库范围内未检索到相关条款，为避免编造请补充关键词或联系相关部门核实。";
    private static final int MEMORY_WINDOW = 6;
    private static final List<String> KNOWN_CITIES = List.of(
            "北京", "上海", "深圳", "广州", "青岛", "济南", "杭州", "南京",
            "成都", "武汉", "西安", "潍坊", "苏州", "重庆", "天津", "厦门", "长沙", "郑州", "合肥", "宁波"
    );

    private static final DateTimeFormatter EXPORT_TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final HybridRetriever hybridRetriever;
    private final RagSessionMapper sessionMapper;
    private final RagMessageMapper messageMapper;
    private final RagPromptTemplateMapper promptTemplateMapper;
    private final SysConfigService sysConfigService;
    private final YosooProperties properties;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<AiQueryLogService> aiQueryLogProvider;
    private final ObjectProvider<AiAgentService> aiAgentServiceProvider;
    private final ObjectProvider<LlmProviderService> llmProviderServiceProvider;

    public void logAiQuery(LoginUser user, String scene, String question, String answer,
                           List<RagCitation> citations, long startMs, String status, String errorMsg) {
        logAiQueryWithUsage(user, scene, question, answer, citations, null, null, null, startMs, status, errorMsg);
    }

    public void logAiQueryWithUsage(LoginUser user, String scene, String question, String answer,
                                    List<RagCitation> citations,
                                    Integer realPromptTokens, Integer realCompletionTokens, Integer realTotalTokens,
                                    long startMs, String status, String errorMsg) {
        try {
            AiQueryLogService svc = aiQueryLogProvider.getIfAvailable();
            if (svc != null) {
                int docs = citations == null ? 0 : (int) citations.stream().map(RagCitation::getDocId).distinct().count();
                svc.recordWithUsage(user, scene, question, answer, docs, 0,
                        realPromptTokens, realCompletionTokens, realTotalTokens,
                        System.currentTimeMillis() - startMs, status, errorMsg);
            }
        } catch (Exception ex) {
            log.debug("AI query log skipped: {}", ex.getMessage());
        }
    }

    public List<RagCitation> retrieveAuthorizedCitations(String query, LoginUser user) {
        return retrieveAuthorizedCitations(query, user, null);
    }

    public List<RagCitation> retrieveAuthorizedCitations(String query, LoginUser user, Long categoryId) {
        return hybridRetriever.retrieve(query, user, categoryId);
    }

    public List<RagSession> listSessions(LoginUser user) {
        return sessionMapper.selectList(new LambdaQueryWrapper<RagSession>()
                .eq(RagSession::getUserId, user.getUserId())
                .orderByDesc(RagSession::getUpdatedAt, RagSession::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public RagSession createSession(SessionRequest req, LoginUser user) {
        LocalDateTime now = LocalDateTime.now();
        RagSession session = new RagSession();
        session.setUserId(user.getUserId());
        session.setTitle(req != null && StringUtils.hasText(req.getTitle()) ? req.getTitle().trim() : "新对话");
        session.setCategoryId(req != null ? req.getCategoryId() : null);
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        sessionMapper.insert(session);
        return session;
    }

    @Transactional(rollbackFor = Exception.class)
    public RagSession updateSession(Long id, SessionRequest req, LoginUser user) {
        RagSession session = requireOwnedSession(id, user);
        if (StringUtils.hasText(req.getTitle())) {
            session.setTitle(req.getTitle().trim());
        }
        if (req.getCategoryId() != null) {
            session.setCategoryId(req.getCategoryId());
        }
        session.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(session);
        return session;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteSession(Long id, LoginUser user) {
        requireOwnedSession(id, user);
        messageMapper.delete(new LambdaQueryWrapper<RagMessage>().eq(RagMessage::getSessionId, id));
        sessionMapper.deleteById(id);
    }

    public List<RagMessageVO> listMessages(Long sessionId, LoginUser user) {
        requireOwnedSession(sessionId, user);
        List<RagMessage> messages = messageMapper.selectList(new LambdaQueryWrapper<RagMessage>()
                .eq(RagMessage::getSessionId, sessionId)
                .orderByAsc(RagMessage::getId));
        return messages.stream().map(this::toMessageVO).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public RagMessageVO updateMessageFeedback(Long messageId, String rawFeedback, LoginUser user) {
        RagMessage msg = messageMapper.selectById(messageId);
        if (msg == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "消息记录不存在");
        }
        requireOwnedSession(msg.getSessionId(), user);

        String normalized = StringUtils.hasText(rawFeedback) ? rawFeedback.trim().toUpperCase() : null;
        if (normalized != null && !"UP".equals(normalized) && !"DOWN".equals(normalized)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "反馈值仅支持 UP、DOWN 或空值");
        }
        messageMapper.update(null, new LambdaUpdateWrapper<RagMessage>()
                .eq(RagMessage::getId, messageId)
                .set(RagMessage::getFeedback, normalized));
        msg.setFeedback(normalized);
        try {
            RagMessage q = messageMapper.selectOne(new LambdaQueryWrapper<RagMessage>()
                    .eq(RagMessage::getSessionId, msg.getSessionId())
                    .eq(RagMessage::getRole, "user")
                    .lt(RagMessage::getId, messageId)
                    .orderByDesc(RagMessage::getId)
                    .last("LIMIT 1"));
            AiQueryLogService svc = aiQueryLogProvider.getIfAvailable();
            if (q != null && svc != null) {
                svc.syncFeedback(user.getUserId(), q.getContent(), normalized);
            }
        } catch (Exception ignored) {
        }
        return toMessageVO(msg);
    }

    public SessionExportResult exportSessionMarkdown(Long sessionId, LoginUser user) {
        RagSession session = requireOwnedSession(sessionId, user);
        List<RagMessage> messages = messageMapper.selectList(new LambdaQueryWrapper<RagMessage>()
                .eq(RagMessage::getSessionId, sessionId)
                .orderByAsc(RagMessage::getId));

        StringBuilder md = new StringBuilder();
        md.append("# ").append(session.getTitle()).append("\n\n");
        md.append("- 会话 ID: `").append(session.getId()).append("`\n");
        if (session.getCreatedAt() != null) {
            md.append("- 创建时间: ").append(session.getCreatedAt().format(EXPORT_TIME_FMT)).append("\n");
        }
        md.append("- 导出时间: ").append(LocalDateTime.now().format(EXPORT_TIME_FMT)).append("\n\n---\n\n");

        for (RagMessage msg : messages) {
            String roleLabel = "assistant".equalsIgnoreCase(msg.getRole()) ? "AI 助手" : "用户";
            String ts = msg.getCreatedAt() != null ? msg.getCreatedAt().format(EXPORT_TIME_FMT) : "";
            md.append("### ").append(roleLabel);
            if (!ts.isEmpty()) {
                md.append(" (").append(ts).append(")");
            }
            md.append("\n\n").append(msg.getContent() != null ? msg.getContent() : "").append("\n\n");

            if (StringUtils.hasText(msg.getFeedback())) {
                md.append("> 反馈: ").append(msg.getFeedback()).append("\n\n");
            }
            List<RagCitation> citations = parseCitations(msg.getCitationsJson());
            if (!citations.isEmpty()) {
                md.append("**引用来源：**\n");
                for (RagCitation c : citations) {
                    md.append("- 《").append(c.getTitle()).append("》");
                    if (c.getScore() != null) {
                        md.append(String.format("（相关度 %.2f）", c.getScore()));
                    }
                    md.append("\n");
                }
                md.append("\n");
            }
            md.append("---\n\n");
        }

        String safeTitle = session.getTitle().replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
        if (safeTitle.length() > 40) {
            safeTitle = safeTitle.substring(0, 40);
        }
        String fileName = (StringUtils.hasText(safeTitle) ? safeTitle : "session-" + sessionId) + ".md";
        return new SessionExportResult(fileName, md.toString());
    }

    public List<RagPromptTemplate> listPromptTemplates(String category) {
        LambdaQueryWrapper<RagPromptTemplate> wrapper = new LambdaQueryWrapper<RagPromptTemplate>()
                .orderByDesc(RagPromptTemplate::getUsageCount)
                .orderByAsc(RagPromptTemplate::getId);
        if (StringUtils.hasText(category) && !"ALL".equalsIgnoreCase(category.trim())) {
            wrapper.eq(RagPromptTemplate::getCategory, category.trim().toUpperCase());
        }
        return promptTemplateMapper.selectList(wrapper);
    }

    @Transactional(rollbackFor = Exception.class)
    public RagPromptTemplate createPromptTemplate(PromptTemplateRequest req, LoginUser user) {
        RagPromptTemplate tpl = new RagPromptTemplate();
        tpl.setName(req.getName().trim());
        tpl.setCategory(StringUtils.hasText(req.getCategory()) ? req.getCategory().trim().toUpperCase() : "POLICY");
        tpl.setDescription(req.getDescription() != null ? req.getDescription().trim() : null);
        tpl.setPromptTemplate(req.getPromptTemplate().trim());
        tpl.setIsSystem(false);
        tpl.setUsageCount(0);
        tpl.setCreatorId(user.getUserId());
        tpl.setCreatedAt(LocalDateTime.now());
        promptTemplateMapper.insert(tpl);
        return tpl;
    }

    @Transactional(rollbackFor = Exception.class)
    public RagPromptTemplate updatePromptTemplate(Long id, PromptTemplateRequest req, LoginUser user) {
        RagPromptTemplate tpl = promptTemplateMapper.selectById(id);
        if (tpl == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "提示词模板不存在");
        }
        if (Boolean.TRUE.equals(tpl.getIsSystem()) && !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "系统预设模板仅管理员可修改");
        }
        if (!user.isAdmin() && !user.getUserId().equals(tpl.getCreatorId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权修改他人创建的提示词模板");
        }
        if (StringUtils.hasText(req.getName())) {
            tpl.setName(req.getName().trim());
        }
        if (StringUtils.hasText(req.getCategory())) {
            tpl.setCategory(req.getCategory().trim().toUpperCase());
        }
        if (req.getDescription() != null) {
            tpl.setDescription(req.getDescription().trim());
        }
        if (StringUtils.hasText(req.getPromptTemplate())) {
            tpl.setPromptTemplate(req.getPromptTemplate().trim());
        }
        promptTemplateMapper.updateById(tpl);
        return tpl;
    }

    @Transactional(rollbackFor = Exception.class)
    public void deletePromptTemplate(Long id, LoginUser user) {
        RagPromptTemplate tpl = promptTemplateMapper.selectById(id);
        if (tpl == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "提示词模板不存在");
        }
        if (Boolean.TRUE.equals(tpl.getIsSystem()) && !user.isAdmin()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "系统预设模板仅管理员可删除");
        }
        if (!user.isAdmin() && !user.getUserId().equals(tpl.getCreatorId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权删除他人创建的提示词模板");
        }
        promptTemplateMapper.deleteById(id);
    }

    @Transactional(rollbackFor = Exception.class)
    public RagPromptTemplate usePromptTemplate(Long id) {
        RagPromptTemplate tpl = promptTemplateMapper.selectById(id);
        if (tpl == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "提示词模板不存在");
        }
        int nextCount = (tpl.getUsageCount() != null ? tpl.getUsageCount() : 0) + 1;
        tpl.setUsageCount(nextCount);
        promptTemplateMapper.updateById(tpl);
        return tpl;
    }

    private RagMessageVO toMessageVO(RagMessage m) {
        return RagMessageVO.builder()
                .id(m.getId())
                .sessionId(m.getSessionId())
                .role(m.getRole())
                .content(m.getContent())
                .citations(parseCitations(m.getCitationsJson()))
                .feedback(m.getFeedback())
                .createdAt(m.getCreatedAt())
                .build();
    }

    public record SessionExportResult(String fileName, String markdown) {
    }

    public RagChatResponse chat(RagChatRequest request, LoginUser user) {
        long startMs = System.currentTimeMillis();
        checkDailyQuota(user);

        RagSession session = resolveOrCreateSession(request, user);
        AgentExecConfig cfg = resolveAgentConfig(request, session, user);

        List<Message> history = loadRecentHistory(session.getId());
        saveMessage(session.getId(), "user", request.getQuestion(), null);

        String retrievalQuery = buildContextualRetrievalQuery(request.getQuestion(), history);
        List<RagCitation> citations = cfg.enableRag()
                ? hybridRetriever.retrieve(retrievalQuery, user, cfg.categoryIds(), cfg.topK(), cfg.similarityThreshold())
                : List.of();
        boolean mock = properties.getAi().isMockEnabled();
        String answer;
        Integer promptTokens = null;
        Integer completionTokens = null;
        Integer totalTokens = null;

        if (cfg.enableRag() && cfg.strictRagOnly() && citations.isEmpty()) {
            answer = STRICT_RAG_REFUSAL;
        } else if (mock) {
            answer = buildMockAnswer(request.getQuestion(), citations, user);
        } else {
            try {
                String llmQuestion = maskQuestionIfNeeded(request.getQuestion(), cfg.enablePiiMask());
                String effectiveModel = resolveEffectiveModel(request, cfg);
                ChatClient chatClient = resolveChatClient(request.getProviderId(), effectiveModel, cfg.temperature(), cfg.maxTokens());
                var promptSpec = chatClient.prompt()
                        .system(cfg.systemPrompt())
                        .messages(history)
                        .user(buildUserPrompt(llmQuestion, citations));
                if (llmProviderServiceProvider.getIfAvailable() == null) {
                    promptSpec = promptSpec.options(buildChatOptions(cfg, effectiveModel));
                }
                ChatResponse chatResponse = promptSpec.call().chatResponse();
                answer = (chatResponse != null && chatResponse.getResult() != null && chatResponse.getResult().getOutput() != null)
                        ? chatResponse.getResult().getOutput().getText()
                        : "";
                if (chatResponse != null && chatResponse.getMetadata() != null && chatResponse.getMetadata().getUsage() != null) {
                    Usage usage = chatResponse.getMetadata().getUsage();
                    promptTokens = usage.getPromptTokens();
                    completionTokens = usage.getCompletionTokens();
                    totalTokens = usage.getTotalTokens();
                }
            } catch (Exception ex) {
                log.error("DeepSeek 同步问答调用失败: {}", ex.getMessage(), ex);
                logAiQuery(user, "RAG_CHAT", request.getQuestion(), null, citations, startMs, "FAIL", ex.getMessage());
                throw new BusinessException(ErrorCode.INTERNAL_ERROR, "AI 大模型调用失败: " + ex.getMessage());
            }
        }

        saveMessage(session.getId(), "assistant", answer, toCitationsJson(citations));
        touchSession(session);
        incrementAgentUsage(cfg.agent());
        logAiQueryWithUsage(user, "RAG_CHAT", request.getQuestion(), answer, citations,
                promptTokens, completionTokens, totalTokens, startMs, "SUCCESS", null);

        return RagChatResponse.builder()
                .sessionId(session.getId())
                .answer(answer)
                .citations(citations)
                .mockMode(mock)
                .build();
    }

    public SseEmitter streamChat(RagChatRequest request, LoginUser user) {
        checkDailyQuota(user);

        SseEmitter emitter = new SseEmitter(120_000L);
        long startMs = System.currentTimeMillis();
        RagSession session = resolveOrCreateSession(request, user);
        AgentExecConfig cfg = resolveAgentConfig(request, session, user);

        List<Message> history = loadRecentHistory(session.getId());
        saveMessage(session.getId(), "user", request.getQuestion(), null);

        String retrievalQuery = buildContextualRetrievalQuery(request.getQuestion(), history);
        List<RagCitation> citations = cfg.enableRag()
                ? hybridRetriever.retrieve(retrievalQuery, user, cfg.categoryIds(), cfg.topK(), cfg.similarityThreshold())
                : List.of();
        boolean mock = properties.getAi().isMockEnabled();
        String llmQuestion = maskQuestionIfNeeded(request.getQuestion(), cfg.enablePiiMask());

        CompletableFuture.runAsync(() -> {
            StringBuilder fullAnswer = new StringBuilder();
            try {
                emitter.send(SseEmitter.event()
                        .name("session")
                        .data(objectMapper.writeValueAsString(Map.of("sessionId", session.getId()))));

                emitter.send(SseEmitter.event()
                        .name("citations")
                        .data(objectMapper.writeValueAsString(citations)));

                if (cfg.enableRag() && cfg.strictRagOnly() && citations.isEmpty()) {
                    fullAnswer.append(STRICT_RAG_REFUSAL);
                    emitter.send(SseEmitter.event()
                            .name("message")
                            .data(objectMapper.writeValueAsString(Map.of("token", STRICT_RAG_REFUSAL))));
                } else if (mock) {
                    String mockText = buildMockAnswer(request.getQuestion(), citations, user);
                    for (int i = 0; i < mockText.length(); i += 6) {
                        String token = mockText.substring(i, Math.min(i + 6, mockText.length()));
                        fullAnswer.append(token);
                        emitter.send(SseEmitter.event()
                                .name("message")
                                .data(objectMapper.writeValueAsString(Map.of("token", token))));
                        Thread.sleep(25);
                    }
                } else {
                    String effectiveModel = resolveEffectiveModel(request, cfg);
                    ChatClient chatClient = resolveChatClient(request.getProviderId(), effectiveModel, cfg.temperature(), cfg.maxTokens());
                    var promptSpec = chatClient.prompt()
                            .system(cfg.systemPrompt())
                            .messages(history)
                            .user(buildUserPrompt(llmQuestion, citations));
                    if (llmProviderServiceProvider.getIfAvailable() == null) {
                        promptSpec = promptSpec.options(buildChatOptions(cfg, effectiveModel));
                    }
                    promptSpec.stream()
                            .content()
                            .toStream()
                            .forEach(token -> {
                                if (token == null || token.isEmpty()) {
                                    return;
                                }
                                fullAnswer.append(token);
                                try {
                                    emitter.send(SseEmitter.event()
                                            .name("message")
                                            .data(objectMapper.writeValueAsString(Map.of("token", token))));
                                } catch (IOException e) {
                                    throw new RuntimeException(e);
                                }
                            });
                }

                saveMessage(session.getId(), "assistant", fullAnswer.toString(), toCitationsJson(citations));
                touchSession(session);
                incrementAgentUsage(cfg.agent());
                logAiQuery(user, "RAG_CHAT", request.getQuestion(), fullAnswer.toString(), citations, startMs, "SUCCESS", null);

                emitter.send(SseEmitter.event().name("done").data("[DONE]"));
                emitter.complete();
            } catch (Exception ex) {
                log.error("SSE 流式问答异常: {}", ex.getMessage(), ex);
                logAiQuery(user, "RAG_CHAT", request.getQuestion(), fullAnswer.toString(), citations, startMs, "FAIL", ex.getMessage());
                try {
                    emitter.send(SseEmitter.event()
                            .name("error")
                            .data(objectMapper.writeValueAsString(Map.of("message", "AI 响应中断: " + ex.getMessage()))));
                    emitter.complete();
                } catch (Exception ignored) {
                    emitter.completeWithError(ex);
                }
            }
        });
        return emitter;
    }

    private void checkDailyQuota(LoginUser user) {
        AiQueryLogService logSvc = aiQueryLogProvider.getIfAvailable();
        if (logSvc != null) {
            logSvc.checkDailyQuota(user);
        }
    }

    private AgentExecConfig resolveAgentConfig(RagChatRequest request, RagSession session, LoginUser user) {
        AiAgentService agentSvc = aiAgentServiceProvider.getIfAvailable();
        AiAgent agent = agentSvc != null ? agentSvc.resolveAgent(request.getAgentId(), user) : null;

        String systemPrompt = (agent != null && StringUtils.hasText(agent.getSystemPrompt()))
                ? agent.getSystemPrompt()
                : sysConfigService.getString("ai.system_prompt", DEFAULT_SYSTEM_PROMPT);
        String modelName = (agent != null && StringUtils.hasText(agent.getModelName())) ? agent.getModelName() : null;
        double temperature = (agent != null && agent.getTemperature() != null)
                ? agent.getTemperature()
                : sysConfigService.getDouble("ai.temperature", 0.2);
        Integer maxTokens = (agent != null && agent.getMaxTokens() != null && agent.getMaxTokens() > 0)
                ? agent.getMaxTokens() : null;
        Integer topK = (agent != null && agent.getTopK() != null && agent.getTopK() > 0)
                ? agent.getTopK() : null;
        Double similarityThreshold = (agent != null && agent.getSimilarityThreshold() != null)
                ? agent.getSimilarityThreshold() : null;
        boolean enableRag = agent == null || !Boolean.FALSE.equals(agent.getEnableRag());
        boolean strictRagOnly;
        if (request.getAiEnhance() != null) {
            strictRagOnly = !Boolean.TRUE.equals(request.getAiEnhance());
        } else {
            strictRagOnly = agent != null && Boolean.TRUE.equals(agent.getStrictRagOnly());
        }
        if (enableRag && !strictRagOnly) {
            systemPrompt = systemPrompt + "\n" + AI_ENHANCE_APPENDIX;
        }
        boolean enablePiiMask = agent == null || !Boolean.FALSE.equals(agent.getEnablePiiMask());

        Set<Long> categoryIds;
        if (request.getCategoryId() != null) {
            categoryIds = Set.of(request.getCategoryId());
        } else if (agent != null && agentSvc != null) {
            categoryIds = agentSvc.parseCategoryIds(agent.getCategoryIds());
        } else if (session.getCategoryId() != null) {
            categoryIds = Set.of(session.getCategoryId());
        } else {
            categoryIds = Set.of();
        }

        return new AgentExecConfig(agent, systemPrompt, modelName, temperature, maxTokens,
                topK, similarityThreshold, enableRag, strictRagOnly, enablePiiMask, categoryIds);
    }

    private String resolveEffectiveModel(RagChatRequest request, AgentExecConfig cfg) {
        if (StringUtils.hasText(request.getModelName())) {
            return request.getModelName().trim();
        }
        if (request.getProviderId() != null) {
            return null;
        }
        return cfg.modelName();
    }

    private ChatClient resolveChatClient(Long providerId, String modelOverride, Double temperature, Integer maxTokens) {
        LlmProviderService providerSvc = llmProviderServiceProvider.getIfAvailable();
        if (providerSvc != null) {
            return providerSvc.buildChatClient(providerId, modelOverride, temperature, maxTokens);
        }
        return chatClientBuilderProvider.getObject().build();
    }

    private ChatOptions buildChatOptions(AgentExecConfig cfg, String effectiveModel) {
        ChatOptions.Builder builder = ChatOptions.builder().temperature(cfg.temperature());
        if (StringUtils.hasText(effectiveModel)) {
            builder.model(effectiveModel);
        }
        if (cfg.maxTokens() != null && cfg.maxTokens() > 0) {
            builder.maxTokens(cfg.maxTokens());
        }
        return builder.build();
    }

    private String maskQuestionIfNeeded(String question, boolean agentPiiMask) {
        if (!agentPiiMask) {
            return question;
        }
        boolean globalEnabled = "true".equalsIgnoreCase(sysConfigService.getString("security.pii_mask_enabled", "true"));
        return globalEnabled ? MaskingUtil.maskPii(question) : question;
    }

    private void incrementAgentUsage(AiAgent agent) {
        if (agent == null || agent.getId() == null) {
            return;
        }
        try {
            AiAgentService agentSvc = aiAgentServiceProvider.getIfAvailable();
            if (agentSvc != null) {
                agentSvc.incrementUsage(agent.getId());
            }
        } catch (Exception ex) {
            log.debug("Agent usage increment skipped: {}", ex.getMessage());
        }
    }

    private record AgentExecConfig(
            AiAgent agent,
            String systemPrompt,
            String modelName,
            double temperature,
            Integer maxTokens,
            Integer topK,
            Double similarityThreshold,
            boolean enableRag,
            boolean strictRagOnly,
            boolean enablePiiMask,
            Set<Long> categoryIds
    ) {
    }

    public OaDraftExtractVO extractOaDraft(String prompt, LoginUser user) {
        if (properties.getAi().isMockEnabled()) {
            return fallbackExtractOaDraft(prompt);
        }

        try {
            String extractionPrompt = """
                    你是企业 OA 审批表单抽取助手。请从下方员工自然语言描述中提取结构化审批草稿字段，严格输出 JSON：
                    - bizType: 只能是 EXPENSE（差旅报销）/ LEAVE（请假）/ PURCHASE（采购）之一
                    - title: 简洁审批标题（10-25字）
                    - amount: 金额数字（请假填 0，差旅/采购提取具体金额）
                    - city: 出差城市名称（非差旅可为 null）
                    - days: 天数或晚数整数（默认 1）
                    - leaveType: 请假类型 ANNUAL / SICK / PERSONAL / COMPENSATORY（非请假可为 null）
                    - itemSpec: 采购物品名称与规格数量（非采购可为 null）
                    - reason: 清晰完整的申请事由

                    员工描述：%s
                    """.formatted(prompt);

            ChatClient chatClient = resolveChatClient(null, null, null, null);
            OaDraftExtractVO vo = chatClient.prompt()
                    .user(extractionPrompt)
                    .call()
                    .entity(OaDraftExtractVO.class);

            if (vo != null && StringUtils.hasText(vo.getBizType())) {
                return normalizeDraft(vo, prompt);
            }
        } catch (Exception ex) {
            log.warn("调用大模型抽取 OA 草稿失败，自动降级为规则抽取: {}", ex.getMessage());
        }
        return fallbackExtractOaDraft(prompt);
    }

    private RagSession resolveOrCreateSession(RagChatRequest request, LoginUser user) {
        if (request.getSessionId() != null) {
            return requireOwnedSession(request.getSessionId(), user);
        }
        String q = request.getQuestion().trim();
        String title = q.length() > 24 ? q.substring(0, 24) : q;
        LocalDateTime now = LocalDateTime.now();
        RagSession session = new RagSession();
        session.setUserId(user.getUserId());
        session.setTitle(title);
        session.setCategoryId(request.getCategoryId());
        session.setCreatedAt(now);
        session.setUpdatedAt(now);
        sessionMapper.insert(session);
        return session;
    }

    private RagSession requireOwnedSession(Long sessionId, LoginUser user) {
        RagSession session = sessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "对话会话不存在");
        }
        if (!user.isAdmin() && !user.getUserId().equals(session.getUserId())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "无权访问他人对话会话");
        }
        return session;
    }

    private List<Message> loadRecentHistory(Long sessionId) {
        List<RagMessage> recent = messageMapper.selectList(new LambdaQueryWrapper<RagMessage>()
                .eq(RagMessage::getSessionId, sessionId)
                .orderByDesc(RagMessage::getId)
                .last("LIMIT " + MEMORY_WINDOW));
        Collections.reverse(recent);
        List<Message> history = new ArrayList<>(recent.size());
        for (RagMessage m : recent) {
            if ("assistant".equalsIgnoreCase(m.getRole())) {
                history.add(new AssistantMessage(m.getContent()));
            } else {
                history.add(new UserMessage(m.getContent()));
            }
        }
        return history;
    }

    private void saveMessage(Long sessionId, String role, String content, String citationsJson) {
        RagMessage msg = new RagMessage();
        msg.setSessionId(sessionId);
        msg.setRole(role);
        msg.setContent(content);
        msg.setCitationsJson(citationsJson);
        msg.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(msg);
    }

    private void touchSession(RagSession session) {
        session.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(session);
    }

    private String toCitationsJson(List<RagCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(citations);
        } catch (Exception e) {
            return "[]";
        }
    }

    private List<RagCitation> parseCitations(String json) {
        if (!StringUtils.hasText(json)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private String buildContextualRetrievalQuery(String question, List<Message> history) {
        if (!StringUtils.hasText(question)) {
            return question;
        }
        String base = question.trim();
        if (history != null && !history.isEmpty() && (base.length() <= 28 || containsReferentialWord(base))) {
            for (int i = history.size() - 1; i >= 0; i--) {
                if (history.get(i) instanceof UserMessage userMsg && StringUtils.hasText(userMsg.getText())) {
                    String prev = userMsg.getText().trim();
                    if (prev.length() > 80) {
                        prev = prev.substring(0, 80);
                    }
                    base = prev + " " + base;
                    break;
                }
            }
        }
        return expandQueryWithSynonyms(base);
    }

    private String expandQueryWithSynonyms(String query) {
        StringBuilder sb = new StringBuilder(query);
        if (containsAny(query, "酒店", "住宿", "出差", "差旅", "报销")) {
            sb.append(" 差旅 住宿费 报销 标准 上限");
        }
        if (containsAny(query, "放假", "节假日", "春节", "国庆", "元旦", "清明", "劳动节", "端午", "中秋", "调休")) {
            sb.append(" 法定节假日 放假 调休 通知");
        }
        if (containsAny(query, "请假", "年假", "病假", "事假", "考勤", "休假")) {
            sb.append(" 考勤 休假 请假 审批 诊断证明");
        }
        if (containsAny(query, "采购", "买", "设备", "显示器", "电脑", "比价")) {
            sb.append(" 采购 设备 预算 比价 供应商");
        }
        if (containsAny(query, "合同", "用印", "盖章", "付款", "违约")) {
            sb.append(" 合同 用印 付款 违约 评审");
        }
        return sb.toString();
    }

    private boolean containsReferentialWord(String question) {
        String lower = question.toLowerCase(Locale.ROOT);
        return containsAny(lower, "它", "这个", "那个", "上述", "上面", "前面", "该", "这", "那",
                "呢", "还有", "另外", "如果", "那如果", "标准", "上限", "it", "this", "that", "they", "those");
    }

    private String buildUserPrompt(String question, List<RagCitation> citations) {
        if (citations.isEmpty()) {
            return "【参考企业制度】\n（当前权限范围内未检索到匹配制度切片）\n\n【员工提问】\n" + question;
        }
        String context = citations.stream()
                .map(c -> String.format("《%s》（相关度 %.2f）：%s", c.getTitle(), c.getScore(), c.getSnippet()))
                .collect(Collectors.joining("\n---\n"));
        return "【参考企业制度】\n" + context + "\n\n【员工提问】\n" + question;
    }

    private String buildMockAnswer(String question, List<RagCitation> citations, LoginUser user) {
        if (citations.isEmpty()) {
            return String.format("当前登录用户（%s / 角色:%s）权限范围内未检索到与“%s”匹配的企业制度，请联系综合管理部或确认文档权限。",
                    user.getNickname(), user.getRoleCode(), question);
        }
        String refs = citations.stream()
                .map(c -> String.format("- 《%s》（%s / 相关度 %.2f）：%s",
                        c.getTitle(), c.getVisibility(), c.getScore(), c.getSnippet()))
                .collect(Collectors.joining("\n"));
        return """
                【YoosooRAG 演示模式回答】
                已按您的权限（部门ID=%d，角色=%s）执行 ACL 过滤并命中以下制度条款：

                %s
                """.formatted(user.getDeptId(), user.getRoleCode(), refs);
    }

    private OaDraftExtractVO normalizeDraft(OaDraftExtractVO vo, String prompt) {
        String biz = vo.getBizType().trim().toUpperCase();
        if (!List.of("EXPENSE", "LEAVE", "PURCHASE").contains(biz)) {
            biz = "EXPENSE";
        }
        vo.setBizType(biz);
        if (!StringUtils.hasText(vo.getTitle())) {
            vo.setTitle(prompt.length() > 20 ? prompt.substring(0, 20) : prompt);
        }
        if (vo.getAmount() == null) {
            vo.setAmount(BigDecimal.ZERO);
        }
        if (vo.getDays() == null || vo.getDays() < 1) {
            vo.setDays(1);
        }
        if (!StringUtils.hasText(vo.getReason())) {
            vo.setReason(prompt);
        }
        return vo;
    }

    private OaDraftExtractVO fallbackExtractOaDraft(String prompt) {
        String text = prompt.trim();
        BigDecimal amount = extractAmount(text);
        int days = extractDays(text);

        if (containsAny(text, "请假", "年假", "病假", "事假", "调休", "休假")) {
            String leaveType = "PERSONAL";
            String leaveLabel = "事假";
            if (text.contains("年假")) {
                leaveType = "ANNUAL";
                leaveLabel = "年假";
            } else if (text.contains("病假")) {
                leaveType = "SICK";
                leaveLabel = "病假";
            } else if (text.contains("调休")) {
                leaveType = "COMPENSATORY";
                leaveLabel = "调休";
            }
            return OaDraftExtractVO.builder()
                    .bizType("LEAVE")
                    .title(leaveLabel + "申请（" + days + "天）")
                    .amount(BigDecimal.ZERO)
                    .days(days)
                    .leaveType(leaveType)
                    .reason(text)
                    .build();
        }

        if (containsAny(text, "采购", "购买", "买", "显示器", "电脑", "设备", "耗材", "办公用品")) {
            String spec = extractItemSpec(text);
            return OaDraftExtractVO.builder()
                    .bizType("PURCHASE")
                    .title("设备物资采购申请" + (StringUtils.hasText(spec) ? " - " + spec : ""))
                    .amount(amount)
                    .days(1)
                    .itemSpec(StringUtils.hasText(spec) ? spec : text)
                    .reason(text)
                    .build();
        }

        String city = extractCity(text);
        String title = (city != null ? city + "出差" : "差旅") + "费用报销申请";
        return OaDraftExtractVO.builder()
                .bizType("EXPENSE")
                .title(title)
                .amount(amount)
                .city(city)
                .days(days)
                .reason(text)
                .build();
    }

    private boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    private BigDecimal extractAmount(String text) {
        Matcher wanMatcher = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*万").matcher(text);
        if (wanMatcher.find()) {
            return new BigDecimal(wanMatcher.group(1)).multiply(new BigDecimal("10000"));
        }
        Matcher yuanMatcher = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:元|块|rmb|RMB)").matcher(text);
        if (yuanMatcher.find()) {
            return new BigDecimal(yuanMatcher.group(1));
        }
        Matcher budgetMatcher = Pattern.compile("(?:预算|报销|费用|金额)[^0-9]{0,4}(\\d+(?:\\.\\d+)?)").matcher(text);
        if (budgetMatcher.find()) {
            return new BigDecimal(budgetMatcher.group(1));
        }
        return BigDecimal.ZERO;
    }

    private int extractDays(String text) {
        Matcher numMatcher = Pattern.compile("(\\d+)\\s*(?:天|晚|日)").matcher(text);
        if (numMatcher.find()) {
            return Math.max(1, Integer.parseInt(numMatcher.group(1)));
        }
        Matcher cnMatcher = Pattern.compile("([一两二三四五六七八九十])\\s*(?:天|晚|日)").matcher(text);
        if (cnMatcher.find()) {
            return switch (cnMatcher.group(1)) {
                case "两", "二" -> 2;
                case "三" -> 3;
                case "四" -> 4;
                case "五" -> 5;
                case "六" -> 6;
                case "七" -> 7;
                case "八" -> 8;
                case "九" -> 9;
                case "十" -> 10;
                default -> 1;
            };
        }
        if (text.contains("明天") && text.contains("后天")) {
            return 2;
        }
        return 1;
    }

    private String extractCity(String text) {
        for (String city : KNOWN_CITIES) {
            if (text.contains(city)) {
                return city;
            }
        }
        return null;
    }

    private String extractItemSpec(String text) {
        Matcher m = Pattern.compile("(?:采购|购买|买)([^，。,；;预算]{2,30})").matcher(text);
        if (m.find()) {
            return m.group(1).trim();
        }
        return null;
    }
}
