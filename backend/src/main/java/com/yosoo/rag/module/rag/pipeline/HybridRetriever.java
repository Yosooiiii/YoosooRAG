package com.yosoo.rag.module.rag.pipeline;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.yosoo.rag.common.config.YosooProperties;
import com.yosoo.rag.common.security.LoginUser;
import com.yosoo.rag.module.rag.dto.RagCitation;
import com.yosoo.rag.module.rag.dto.RagDebugHitVO;
import com.yosoo.rag.module.rag.dto.RagDebugSearchRequest;
import com.yosoo.rag.module.rag.dto.RagDebugSearchVO;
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

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.TimeUnit;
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

    /**
     * 高并发读优化：缓存全量文档元数据与切片快照（5分钟 TTL），
     * 避免每次 RAG 检索 / AI 预审都对 kb_chunk 和 kb_document 执行全表扫描。
     * 文档增删改/切片编辑/重索引时通过 evictCorpusCache() 主动失效。
     */
    private final Cache<String, List<KnowledgeDoc>> docsSnapshotCache = Caffeine.newBuilder()
            .maximumSize(4)
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .recordStats()
            .build();

    private final Cache<String, List<KbChunk>> chunksSnapshotCache = Caffeine.newBuilder()
            .maximumSize(4)
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .recordStats()
            .build();

    public void evictCorpusCache() {
        docsSnapshotCache.invalidateAll();
        chunksSnapshotCache.invalidateAll();
    }

    private List<KnowledgeDoc> getAllDocsCached() {
        List<KnowledgeDoc> cached = docsSnapshotCache.get("ALL", k -> docMapper.selectList(null));
        return cached != null ? cached : List.of();
    }

    private List<KbChunk> getChunksCached(Set<Long> categoryIds) {
        List<KbChunk> all = chunksSnapshotCache.get("ALL", k -> chunkMapper.selectList(null));
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        if (categoryIds == null || categoryIds.isEmpty()) {
            return all;
        }
        return all.stream()
                .filter(c -> c.getCategoryId() != null && categoryIds.contains(c.getCategoryId()))
                .toList();
    }

    public List<RagCitation> retrieve(String query, LoginUser user, Long categoryId) {
        return retrieve(query, user, categoryId != null ? Set.of(categoryId) : Set.of(), null, null);
    }

    public List<RagCitation> retrieve(String query, LoginUser user, Set<Long> categoryIds,
                                      Integer topKOverride, Double minScoreOverride) {
        if (!StringUtils.hasText(query)) {
            return List.of();
        }
        int topK = (topKOverride != null && topKOverride > 0)
                ? Math.min(topKOverride, 20)
                : Math.max(1, sysConfigService.getInt("rag.top_k", properties.getAi().getTopK()));

        List<KbChunk> rawChunks = getChunksCached(categoryIds);
        if (rawChunks.isEmpty()) {
            return List.of();
        }

        Map<Long, KnowledgeDoc> docMap = getAllDocsCached().stream()
                .filter(doc -> isDocEffective(doc) && aclFilterBuilder.canAccess(doc, user))
                .collect(Collectors.toMap(KnowledgeDoc::getId, d -> d, (a, b) -> a));

        List<KbChunk> accessibleChunks = rawChunks.stream()
                .filter(chunk -> aclFilterBuilder.canAccessChunk(chunk, user) && docMap.containsKey(chunk.getDocId()))
                .toList();
        if (accessibleChunks.isEmpty()) {
            return List.of();
        }

        Long singleCategoryId = (categoryIds != null && categoryIds.size() == 1)
                ? categoryIds.iterator().next()
                : null;
        List<ScoredChunk> bm25Ranked = rankWithBm25(query, accessibleChunks, docMap);
        List<Long> vectorRankedIds = queryVectorStore(query, user, singleCategoryId, topK * 2, accessibleChunks, minScoreOverride);

        if (vectorRankedIds.isEmpty()) {
            return buildNormalizedCitations(bm25Ranked, docMap, topK, false, minScoreOverride);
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

        return buildNormalizedCitations(fused, docMap, topK, true, minScoreOverride);
    }

    public RagDebugSearchVO debugRetrieve(RagDebugSearchRequest req, LoginUser caller) {
        long startNanos = System.nanoTime();
        String effectiveRole = caller.getRoleCode();
        Long effectiveDeptId = caller.getDeptId();
        if (caller.isAdmin()) {
            if (StringUtils.hasText(req.getSimulateRole())) {
                effectiveRole = req.getSimulateRole().trim().toUpperCase();
            }
            if (req.getSimulateDeptId() != null) {
                effectiveDeptId = req.getSimulateDeptId();
            }
        }

        LoginUser simulatedUser = LoginUser.builder()
                .userId(caller.getUserId())
                .username(caller.getUsername())
                .nickname(caller.getNickname())
                .roleCode(effectiveRole)
                .deptId(effectiveDeptId)
                .build();

        if (!StringUtils.hasText(req.getQuery())) {
            return RagDebugSearchVO.builder()
                    .latencyMs(0L)
                    .totalChunksScanned(0)
                    .allowedChunks(0)
                    .filteredOutCount(0)
                    .simulatedRole(effectiveRole)
                    .simulatedDeptId(effectiveDeptId)
                    .results(List.of())
                    .build();
        }

        int topK = (req.getTopK() != null && req.getTopK() > 0)
                ? Math.min(req.getTopK(), 20)
                : Math.max(1, sysConfigService.getInt("rag.top_k", properties.getAi().getTopK()));

        List<KbChunk> rawChunks = getChunksCached(req.getCategoryId() != null ? Set.of(req.getCategoryId()) : Set.of());
        int totalChunksScanned = rawChunks.size();

        Map<Long, KnowledgeDoc> docMap = getAllDocsCached().stream()
                .filter(doc -> isDocEffective(doc) && aclFilterBuilder.canAccess(doc, simulatedUser))
                .collect(Collectors.toMap(KnowledgeDoc::getId, d -> d, (a, b) -> a));

        List<KbChunk> accessibleChunks = rawChunks.stream()
                .filter(chunk -> aclFilterBuilder.canAccessChunk(chunk, simulatedUser) && docMap.containsKey(chunk.getDocId()))
                .toList();
        int allowedChunks = accessibleChunks.size();
        int filteredOutCount = totalChunksScanned - allowedChunks;

        List<RagDebugHitVO> hits = List.of();
        if (!accessibleChunks.isEmpty()) {
            List<ScoredChunk> bm25Ranked = rankWithBm25(req.getQuery(), accessibleChunks, docMap);
            List<Long> vectorRankedIds = queryVectorStore(req.getQuery(), simulatedUser, req.getCategoryId(), topK * 2, accessibleChunks);

            List<ScoredChunk> finalRanked;
            boolean isRrf;
            if (vectorRankedIds.isEmpty()) {
                finalRanked = bm25Ranked;
                isRrf = false;
            } else {
                Map<Long, KbChunk> chunkById = accessibleChunks.stream()
                        .collect(Collectors.toMap(KbChunk::getId, c -> c, (a, b) -> a));
                Map<Long, Double> rrfScores = new HashMap<>();
                for (int i = 0; i < bm25Ranked.size(); i++) {
                    rrfScores.merge(bm25Ranked.get(i).chunk().getId(), 1.0 / (RRF_K + i + 1), Double::sum);
                }
                for (int i = 0; i < vectorRankedIds.size(); i++) {
                    Long id = vectorRankedIds.get(i);
                    if (chunkById.containsKey(id)) {
                        rrfScores.merge(id, 1.0 / (RRF_K + i + 1), Double::sum);
                    }
                }
                finalRanked = rrfScores.entrySet().stream()
                        .map(e -> new ScoredChunk(chunkById.get(e.getKey()), e.getValue()))
                        .sorted(Comparator.comparingDouble(ScoredChunk::score).reversed())
                        .toList();
                isRrf = true;
            }

            if (!finalRanked.isEmpty()) {
                Set<String> queryTerms = new LinkedHashSet<>(tokenize(req.getQuery()));
                double maxScore = finalRanked.getFirst().score();
                int limit = Math.min(topK, finalRanked.size());
                List<RagDebugHitVO> list = new ArrayList<>(limit);
                for (int i = 0; i < limit; i++) {
                    ScoredChunk sc = finalRanked.get(i);
                    KbChunk chunk = sc.chunk();
                    KnowledgeDoc doc = docMap.get(chunk.getDocId());
                    if (doc == null) {
                        continue;
                    }
                    String indexedText = doc.getTitle() + " " + chunk.getContent();
                    list.add(RagDebugHitVO.builder()
                            .chunkId(chunk.getId())
                            .docId(doc.getId())
                            .title(doc.getTitle())
                            .visibility(doc.getVisibility())
                            .deptId(chunk.getDeptId() != null ? chunk.getDeptId() : doc.getDeptId())
                            .score(normalizeScore(sc.score(), maxScore, isRrf))
                            .matchedTerms(extractMatchedTerms(queryTerms, indexedText))
                            .snippet(chunk.getContent())
                            .build());
                }
                hits = list;
            }
        }

        long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        return RagDebugSearchVO.builder()
                .latencyMs(latencyMs)
                .totalChunksScanned(totalChunksScanned)
                .allowedChunks(allowedChunks)
                .filteredOutCount(filteredOutCount)
                .simulatedRole(effectiveRole)
                .simulatedDeptId(effectiveDeptId)
                .results(hits)
                .build();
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
        return queryVectorStore(query, user, categoryId, topK, accessibleChunks, null);
    }

    private List<Long> queryVectorStore(String query, LoginUser user, Long categoryId,
                                        int topK, List<KbChunk> accessibleChunks, Double minScoreOverride) {
        if (properties.getAi().isMockEnabled()) {
            return List.of();
        }
        VectorStore vectorStore = vectorStoreProvider.getIfAvailable();
        if (vectorStore == null) {
            return List.of();
        }
        try {
            double threshold = (minScoreOverride != null && minScoreOverride >= 0)
                    ? minScoreOverride
                    : properties.getAi().getSimilarityThreshold();
            Filter.Expression filter = aclFilterBuilder.buildVectorFilter(user, categoryId);
            SearchRequest.Builder reqBuilder = SearchRequest.builder()
                    .query(query)
                    .topK(topK)
                    .similarityThreshold(threshold);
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
                                                       int topK, boolean isRrf, Double minScoreOverride) {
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
            double score = normalizeScore(sc.score(), maxScore, isRrf);
            if (minScoreOverride != null && minScoreOverride > 0 && score < minScoreOverride) {
                continue;
            }
            results.add(RagCitation.builder()
                    .docId(doc.getId())
                    .chunkId(chunk.getId())
                    .title(doc.getTitle())
                    .visibility(doc.getVisibility())
                    .snippet(chunk.getContent())
                    .score(score)
                    .build());
        }
        return results;
    }

    private double normalizeScore(double rawScore, double maxScore, boolean isRrf) {
        double normalized;
        if (isRrf) {
            normalized = maxScore > 0 ? Math.min(0.99, (rawScore / maxScore) * 0.96) : 0.0;
        } else {
            double saturated = rawScore / (rawScore + 3.0);
            double relative = maxScore > 0 ? rawScore / maxScore : 0.0;
            normalized = Math.min(0.99, saturated * 0.55 + relative * 0.44);
        }
        return Math.round(normalized * 10000.0) / 10000.0;
    }

    private List<String> extractMatchedTerms(Set<String> queryTerms, String indexedText) {
        if (queryTerms.isEmpty() || !StringUtils.hasText(indexedText)) {
            return List.of();
        }
        Set<String> chunkTokens = new HashSet<>(tokenize(indexedText));
        LinkedHashSet<String> strongMatches = new LinkedHashSet<>();
        LinkedHashSet<String> fallbackMatches = new LinkedHashSet<>();
        for (String term : queryTerms) {
            if (!chunkTokens.contains(term) || term.length() <= 2) {
                continue;
            }
            String surface = term.substring(2);
            if (term.startsWith("w:") || term.startsWith("b:")) {
                strongMatches.add(surface);
            } else {
                fallbackMatches.add(surface);
            }
        }
        LinkedHashSet<String> chosen = strongMatches.isEmpty() ? fallbackMatches : strongMatches;
        return chosen.stream().limit(12).toList();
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

    private boolean isDocEffective(KnowledgeDoc doc) {
        if ("DEPRECATED".equalsIgnoreCase(doc.getEffectiveStatus())) {
            return false;
        }
        return doc.getExpiryDate() == null || !doc.getExpiryDate().isBefore(LocalDate.now());
    }

    private record ScoredChunk(KbChunk chunk, double score) {
    }
}
