package com.yosoo.rag.module.rag.pipeline;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.entity.KbChunk;
import com.yosoo.rag.module.rag.entity.KnowledgeDoc;
import com.yosoo.rag.module.rag.mapper.KbChunkMapper;
import com.yosoo.rag.module.rag.mapper.KnowledgeDocMapper;
import com.yosoo.rag.module.system.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class HybridRetriever {

    private static final double BM25_K1 = 1.5;
    private static final double BM25_B = 0.75;
    private static final int RRF_K = 60;
    private static final Pattern ASCII_TOKEN_PATTERN = Pattern.compile("[a-z0-9]+(?:\\.[a-z0-9]+)?");
    private static final Pattern CJK_RUN_PATTERN = Pattern.compile("[\\u4e00-\\u9fff]+");
    private static final Set<Character> STOP_CHARS = Set.of(
            '的', '了', '是', '在', '我', '有', '和', '就', '不', '人', '都', '一', '个', '上', '也',
            '很', '到', '说', '要', '去', '你', '会', '着', '没', '看', '好', '自', '这', '吗', '呢',
            '啊', '吧', '么', '请', '问', '多', '少', '什', '怎', '哪', '能', '可', '以', '给', '帮',
            '对', '于', '与', '及', '或', '等', '为', '之', '其', '将', '把', '被', '由', '向', '从',
            '按', '须', '需', '中', '内', '下', '来', '过', '里', '后', '前', '每', '该', '本', '各'
    );

    private final KbChunkMapper chunkMapper;
    private final KnowledgeDocMapper docMapper;
    private final AclFilterBuilder aclFilterBuilder;
    private final SysConfigService sysConfigService;
    private final YosooProperties properties;
    private final ObjectProvider<VectorStore> vectorStoreProvider;

    public List<RagCitation> retrieve(String query, LoginUser user, Long categoryId) {
        if (!StringUtils.hasText(query)) {
            return List.of();
        }
        int topK = Math.max(1, sysConfigService.getInt("rag.top_k", properties.getAi().getTopK()));

        LambdaQueryWrapper<KbChunk> wrapper = new LambdaQueryWrapper<>();
        if (categoryId != null) {
            wrapper.eq(KbChunk::getCategoryId, categoryId);
        }
        List<KbChunk> rawChunks = chunkMapper.selectList(wrapper);
        if (rawChunks.isEmpty()) {
            return List.of();
        }

        Map<Long, KnowledgeDoc> docMap = docMapper.selectList(null).stream()
                .filter(doc -> aclFilterBuilder.canAccess(doc, user))
                .collect(Collectors.toMap(KnowledgeDoc::getId, d -> d, (a, b) -> a));

        List<KbChunk> accessibleChunks = rawChunks.stream()
                .filter(chunk -> aclFilterBuilder.canAccessChunk(chunk, user) && docMap.containsKey(chunk.getDocId()))
                .toList();
        if (accessibleChunks.isEmpty()) {
            return List.of();
        }

        List<ScoredChunk> bm25Ranked = rankWithBm25(query, accessibleChunks, docMap);
        List<Long> vectorRankedIds = queryVectorStore(query, user, categoryId, topK * 2, accessibleChunks);

        if (vectorRankedIds.isEmpty()) {
            return buildNormalizedCitations(bm25Ranked, docMap, topK, false);
        }

        Map<Long, KbChunk> chunkById = accessibleChunks.stream()
                .collect(Collectors.toMap(KbChunk::getId, c -> c, (a, b) -> a));
        Map<Long, Double> rrfScores = new HashMap<>();

        for (int i = 0; i < bm25Ranked.size(); i++) {
            Long id = bm25Ranked.get(i).chunk().getId();
            rrfScores.merge(id, 1.0 / (RRF_K + i + 1), Double::sum);
        }
        for (int i = 0; i < vectorRankedIds.size(); i++) {
            Long id = vectorRankedIds.get(i);
            if (chunkById.containsKey(id)) {
                rrfScores.merge(id, 1.0 / (RRF_K + i + 1), Double::sum);
            }
        }

        List<ScoredChunk> fused = rrfScores.entrySet().stream()
                .map(e -> new ScoredChunk(chunkById.get(e.getKey()), e.getValue()))
                .sorted(Comparator.comparingDouble(ScoredChunk::score).reversed())
                .toList();

        return buildNormalizedCitations(fused, docMap, topK, true);
    }

    private List<ScoredChunk> rankWithBm25(String query, List<KbChunk> chunks, Map<Long, KnowledgeDoc> docMap) {
        Set<String> queryTerms = new LinkedHashSet<>(tokenize(query));
        if (queryTerms.isEmpty()) {
            return List.of();
        }

        int n = chunks.size();
        List<Map<String, Integer>> docTermFreqs = new ArrayList<>(n);
        int[] docLengths = new int[n];
        Map<String, Integer> dfMap = new HashMap<>();
        long totalLen = 0;

        for (int i = 0; i < n; i++) {
            KbChunk chunk = chunks.get(i);
            KnowledgeDoc doc = docMap.get(chunk.getDocId());
            String indexedText = (doc != null ? doc.getTitle() + " " : "") + chunk.getContent();
            List<String> tokens = tokenize(indexedText);
            docLengths[i] = Math.max(tokens.size(), 1);
            totalLen += docLengths[i];

            Map<String, Integer> tf = new HashMap<>();
            for (String token : tokens) {
                tf.merge(token, 1, Integer::sum);
            }
            docTermFreqs.add(tf);
            for (String uniqueTerm : tf.keySet()) {
                dfMap.merge(uniqueTerm, 1, Integer::sum);
            }
        }

        double avgDocLen = Math.max((double) totalLen / n, 1.0);
        List<ScoredChunk> scored = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            Map<String, Integer> tfMap = docTermFreqs.get(i);
            double score = 0.0;
            for (String term : queryTerms) {
                Integer tf = tfMap.get(term);
                if (tf == null || tf == 0) {
                    continue;
                }
                int df = dfMap.getOrDefault(term, 0);
                double idf = Math.log((n - df + 0.5) / (df + 0.5) + 1.0);
                double tfNorm = (tf * (BM25_K1 + 1.0)) / (tf + BM25_K1 * (1.0 - BM25_B + BM25_B * (docLengths[i] / avgDocLen)));
                score += termWeight(term) * idf * tfNorm;
            }
            if (score >= 0.25) {
                scored.add(new ScoredChunk(chunks.get(i), score));
            }
        }

        scored.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());
        return scored;
    }

    private List<Long> queryVectorStore(String query, LoginUser user, Long categoryId,
                                        int topK, List<KbChunk> accessibleChunks) {
        if (properties.getAi().isMockEnabled()) {
            return List.of();
        }
        VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
        if (vectorStore == null) {
            return List.of();
        }
        try {
            Filter.Expression filter = aclFilterBuilder.buildVectorFilter(user, categoryId);
            SearchRequest.Builder reqBuilder = SearchRequest.builder()
                    .query(query)
                    .topK(topK)
                    .similarityThreshold(properties.getAi().getSimilarityThreshold());
            if (filter != null) {
                reqBuilder.filterExpression(filter);
            }
            List<Document> docs = vectorStore.similaritySearch(reqBuilder.build());
            if (docs == null || docs.isEmpty()) {
                return List.of();
            }

            Map<String, Long> docIndexToChunkId = new HashMap<>();
            for (KbChunk c : accessibleChunks) {
                docIndexToChunkId.put(c.getDocId() + ":" + c.getChunkIndex(), c.getId());
            }

            List<Long> ids = new ArrayList<>();
            for (Document d : docs) {
                Map<String, Object> meta = d.getMetadata();
                if (meta.get("chunkId") instanceof Number chunkIdNum) {
                    ids.add(chunkIdNum.longValue());
                } else if (meta.get("docId") instanceof Number docIdNum && meta.get("chunkIndex") instanceof Number idxNum) {
                    Long resolved = docIndexToChunkId.get(docIdNum.longValue() + ":" + idxNum.intValue());
                    if (resolved != null) {
                        ids.add(resolved);
                    }
                }
            }
            return ids;
        } catch (Exception ex) {
            log.debug("VectorStore search skipped, using BM25 retrieval only: {}", ex.getMessage());
            return List.of();
        }
    }

    private List<RagCitation> buildNormalizedCitations(List<ScoredChunk> ranked, Map<Long, KnowledgeDoc> docMap,
                                                       int topK, boolean isRrf) {
        if (ranked.isEmpty()) {
            return List.of();
        }
        double maxScore = ranked.getFirst().score();
        List<RagCitation> results = new ArrayList<>();
        int limit = Math.min(topK, ranked.size());

        for (int i = 0; i < limit; i++) {
            ScoredChunk sc = ranked.get(i);
            KbChunk chunk = sc.chunk();
            KnowledgeDoc doc = docMap.get(chunk.getDocId());
            if (doc == null) {
                continue;
            }
            double normalized;
            if (isRrf) {
                normalized = maxScore > 0 ? Math.min(0.99, (sc.score() / maxScore) * 0.96) : 0.0;
            } else {
                double saturated = sc.score() / (sc.score() + 3.0);
                double relative = maxScore > 0 ? sc.score() / maxScore : 0.0;
                normalized = Math.min(0.99, saturated * 0.55 + relative * 0.44);
            }
            double rounded = Math.round(normalized * 10000.0) / 10000.0;

            results.add(RagCitation.builder()
                    .docId(doc.getId())
                    .chunkId(chunk.getId())
                    .title(doc.getTitle())
                    .visibility(doc.getVisibility())
                    .snippet(chunk.getContent())
                    .score(rounded)
                    .build());
        }
        return results;
    }

    private List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();

        Matcher asciiMatcher = ASCII_TOKEN_PATTERN.matcher(lower);
        while (asciiMatcher.find()) {
            tokens.add("w:" + asciiMatcher.group());
        }

        Matcher cjkMatcher = CJK_RUN_PATTERN.matcher(lower);
        while (cjkMatcher.find()) {
            String run = cjkMatcher.group();
            for (int i = 0; i < run.length(); i++) {
                char c = run.charAt(i);
                if (!STOP_CHARS.contains(c)) {
                    tokens.add("u:" + c);
                }
                if (i + 1 < run.length()) {
                    tokens.add("b:" + run.substring(i, i + 2));
                }
            }
        }
        return tokens;
    }

    private double termWeight(String term) {
        if (term.startsWith("w:")) {
            return 2.2;
        }
        if (term.startsWith("b:")) {
            return 2.0;
        }
        return 0.35;
    }

    private record ScoredChunk(KbChunk chunk, double score) {
    }
}
