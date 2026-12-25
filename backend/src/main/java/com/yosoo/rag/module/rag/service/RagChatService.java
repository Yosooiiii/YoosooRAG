package com.yosoo.rag.module.rag.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.dto.RagChatRequest;
import com.yosoo.rag.module.rag.dto.RagChatResponse;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.pipeline.AclFilterBuilder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * 企业级 RAG 在线检索与生成服务（带 ACL 权限隔离 + 引用溯源 + SSE 流式输出）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RagChatService {

    private static final String SYSTEM_PROMPT = """
            你是 YoosooRAG 企业制度智能助手。请严格遵循以下规则回答员工提问：
            1. 只能依据下方【参考企业制度】中的内容进行回答，严禁编造公司未规定的条款（杜绝幻觉）。
            2. 如果参考资料中没有找到相关信息，请直接回答“当前您的权限范围内未检索到相关公司制度，请联系综合管理部或确认文档权限”。
            3. 回答末尾请清晰列出引用的制度名称。
            """;

    private final KnowledgeDocService knowledgeDocService;
    private final AclFilterBuilder aclFilterBuilder;
    private final YosooProperties properties;
    private final ObjectProvider<VectorStore> vectorStoreProvider;
    private final ObjectProvider<ChatClient.Builder> chatClientBuilderProvider;
    private final ObjectMapper objectMapper;

    /**
     * 核心检索方法（供在线问答和 OA 合规预审复用）：严格遵守当前用户 ACL 权限
     */
    public List<RagCitation> retrieveAuthorizedCitations(String query, LoginUser user) {
        if (properties.getAi().isMockEnabled()) {
            return mockRetrieve(query, user);
        }

        VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
        if (vectorStore == null) {
            return mockRetrieve(query, user);
        }

        Filter.Expression aclFilter = aclFilterBuilder.buildVectorFilter(user);
        SearchRequest.Builder reqBuilder = SearchRequest.builder()
                .query(query)
                .topK(properties.getAi().getTopK())
                .similarityThreshold(properties.getAi().getSimilarityThreshold());
        if (aclFilter != null) {
            reqBuilder.filterExpression(aclFilter);
        }

        List<Document> matchedDocs = vectorStore.similaritySearch(reqBuilder.build());
        return matchedDocs.stream()
                .map(doc -> {
                    Map<String, Object> meta = doc.getMetadata();
                    Long docId = meta.get("docId") instanceof Number n ? n.longValue() : null;
                    String title = String.valueOf(meta.getOrDefault("title", "未命名企业制度"));
                    String visibility = String.valueOf(meta.getOrDefault("visibility", "PUBLIC"));
                    Double score = doc.getScore();
                    return RagCitation.builder()
                            .docId(docId)
                            .title(title)
                            .visibility(visibility)
                            .snippet(doc.getText())
                            .score(score != null ? score : 0.0)
                            .build();
                })
                .toList();
    }

    /**
     * 同步问答接口（返回完整回答 + 溯源列表）
     */
    public RagChatResponse chat(RagChatRequest request, LoginUser user) {
        List<RagCitation> citations = retrieveAuthorizedCitations(request.getQuestion(), user);
        boolean mock = properties.getAi().isMockEnabled();

        if (mock) {
            return RagChatResponse.builder()
                    .answer(buildMockAnswer(request.getQuestion(), citations, user))
                    .citations(citations)
                    .mockMode(true)
                    .build();
        }

        ChatClient chatClient = chatClientBuilderProvider.getObject().build();
        String answer = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(buildUserPrompt(request.getQuestion(), citations))
                .call()
                .content();

        return RagChatResponse.builder()
                .answer(answer)
                .citations(citations)
                .mockMode(false)
                .build();
    }

    /**
     * SSE 流式问答接口（打字机逐字推送，并在最后发送 citations 事件）
     */
    public SseEmitter streamChat(RagChatRequest request, LoginUser user) {
        SseEmitter emitter = new SseEmitter(60_000L);
        List<RagCitation> citations = retrieveAuthorizedCitations(request.getQuestion(), user);

        CompletableFuture.runAsync(() -> {
            try {
                // 先推送命中的引用溯源，前端可立即展示“正在参考以下制度...”
                emitter.send(SseEmitter.event()
                        .name("citations")
                        .data(objectMapper.writeValueAsString(citations)));

                if (properties.getAi().isMockEnabled()) {
                    String mockText = buildMockAnswer(request.getQuestion(), citations, user);
                    for (int i = 0; i < mockText.length(); i += 6) {
                        String chunk = mockText.substring(i, Math.min(i + 6, mockText.length()));
                        emitter.send(SseEmitter.event().name("message").data(chunk));
                        Thread.sleep(35);
                    }
                } else {
                    ChatClient chatClient = chatClientBuilderProvider.getObject().build();
                    chatClient.prompt()
                            .system(SYSTEM_PROMPT)
                            .user(buildUserPrompt(request.getQuestion(), citations))
                            .stream()
                            .content()
                            .toStream()
                            .forEach(token -> {
                                try {
                                    emitter.send(SseEmitter.event().name("message").data(token));
                                } catch (IOException e) {
                                    throw new RuntimeException(e);
                                }
                            });
                }

                emitter.send(SseEmitter.event().name("done").data("[DONE]"));
                emitter.complete();
            } catch (Exception ex) {
                log.error("SSE 流式问答异常", ex);
                emitter.completeWithError(ex);
            }
        });
        return emitter;
    }

    private String buildUserPrompt(String question, List<RagCitation> citations) {
        if (citations.isEmpty()) {
            return "【参考企业制度】\n（无匹配文档）\n\n【员工提问】\n" + question;
        }
        String context = citations.stream()
                .map(c -> String.format("《%s》：%s", c.getTitle(), c.getSnippet()))
                .collect(Collectors.joining("\n---\n"));
        return "【参考企业制度】\n" + context + "\n\n【员工提问】\n" + question;
    }

    private List<RagCitation> mockRetrieve(String query, LoginUser user) {
        List<KnowledgeDoc> accessibleDocs = knowledgeDocService.listAccessibleDocs(user);
        List<RagCitation> result = new ArrayList<>();
        String lowerQ = query.toLowerCase();

        for (KnowledgeDoc doc : accessibleDocs) {
            String preview = doc.getContentPreview() != null ? doc.getContentPreview() : "";
            boolean matched = containsKeyword(lowerQ, doc.getTitle(), preview);
            if (matched) {
                result.add(RagCitation.builder()
                        .docId(doc.getId())
                        .title(doc.getTitle())
                        .visibility(doc.getVisibility())
                        .snippet(preview)
                        .score(0.89)
                        .build());
            }
        }
        if (result.isEmpty() && !accessibleDocs.isEmpty()) {
            KnowledgeDoc fallback = accessibleDocs.getFirst();
            result.add(RagCitation.builder()
                    .docId(fallback.getId())
                    .title(fallback.getTitle())
                    .visibility(fallback.getVisibility())
                    .snippet(fallback.getContentPreview())
                    .score(0.62)
                    .build());
        }
        return result;
    }

    private boolean containsKeyword(String query, String title, String content) {
        String combined = (title + " " + content).toLowerCase();
        String[] sampleKeywords = {"差旅", "报销", "住宿", "青岛", "北京", "5000", "财务", "资金", "转账", "请假", "采购"};
        for (String kw : sampleKeywords) {
            if (query.contains(kw) && combined.contains(kw)) {
                return true;
            }
        }
        return combined.contains(query);
    }

    private String buildMockAnswer(String question, List<RagCitation> citations, LoginUser user) {
        if (citations.isEmpty()) {
            return String.format("【Mock 演示模式】当前登录用户（%s / 角色:%s）权限范围内未检索到与“%s”匹配的企业制度文档。",
                    user.getNickname(), user.getRoleCode(), question);
        }
        String refs = citations.stream()
                .map(c -> String.format("- 《%s》（可见范围：%s）：%s", c.getTitle(), c.getVisibility(), c.getSnippet()))
                .collect(Collectors.joining("\n"));
        return """
                【YoosooRAG 演示模式回答】
                已按您的组织权限（部门ID=%d，角色=%s）执行 ACL 权限过滤并检索到以下企业制度依据：

                %s

                💡 提示：在 `.env` 中填入真实大模型 `AI_API_KEY` 并将 `AI_MOCK_ENABLED=false`，即可切换为真实 PgVector 向量检索 + 大模型深度总结。
                """.formatted(user.getDeptId(), user.getRoleCode(), refs);
    }
}
