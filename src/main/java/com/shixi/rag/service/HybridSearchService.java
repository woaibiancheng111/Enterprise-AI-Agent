package com.shixi.rag.service;

import com.shixi.rag.KnowledgeDocumentLoader;
import com.shixi.rag.DocumentStorageService;
import com.shixi.rag.model.HybridSearchConfig;
import com.shixi.rag.model.SearchResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 混合检索服务
 *
 * 结合向量检索和 BM25 关键词检索，用 RRF 算法融合结果
 */
@Service
@Slf4j
public class HybridSearchService {

    private final VectorStore vectorStore;
    private final KnowledgeDocumentLoader documentLoader;

    private final Map<DocumentStorageService.Audience, KeywordIndex> indexes =
            new java.util.concurrent.ConcurrentHashMap<>();

    public HybridSearchService(@Nullable VectorStore vectorStore, KnowledgeDocumentLoader documentLoader) {
        this.vectorStore = vectorStore;
        this.documentLoader = documentLoader;
    }

    public boolean keywordOnly() {
        return vectorStore == null;
    }

    public List<String> documentNames() {
        return keywordIndex().chunks().stream()
                .map(chunk -> Objects.toString(chunk.document().getMetadata().get(KnowledgeDocumentLoader.METADATA_FILENAME), ""))
                .filter(name -> !name.isBlank())
                .distinct()
                .toList();
    }

    public List<SearchResult> search(String query, HybridSearchConfig config) {
        if (query == null || query.isBlank()) return List.of();
        KeywordIndex snapshot = keywordIndex();
        if (snapshot.chunks().isEmpty()) return List.of();
        List<SearchResult> keywordResults = keywordSearch(query, config.getKeywordTopK(), snapshot);
        List<SearchResult> results;
        if (keywordOnly()) {
            // 单路召回保留 BM25 分差，避免用名次倒数压缩强弱匹配的差距。
            results = keywordResults;
            if (!results.isEmpty()) {
                double best = results.getFirst().getScore();
                results.forEach(hit -> hit.setScore(hit.getScore() / best));
            }
        } else {
            // 旧集合可能仍有示例制度或已移除文件，只允许当前语料中的分块参与回答。
            List<SearchResult> vectorResults = vectorSearch(query, config.getVectorTopK()).stream()
                    .filter(hit -> snapshot.authorized().containsKey(hit.getChunkId()))
                    .map(hit -> SearchResult.fromDocument(snapshot.authorized().get(hit.getChunkId()), hit.getScore(), 0))
                    .toList();
            results = rrfFusion(vectorResults, keywordResults, config);
        }
        return results.subList(0, Math.min(results.size(), config.getFinalTopK()));
    }

    private List<SearchResult> vectorSearch(String query, int topK) {
        SearchRequest searchRequest = SearchRequest.builder()
                .query(query)
                .topK(topK)
                .build();
        List<Document> documents = vectorStore.similaritySearch(searchRequest);
        return convertToSearchResults(documents);
    }

    private List<SearchResult> keywordSearch(String query, int topK, KeywordIndex snapshot) {
        String[] terms = queryTerms(query);
        if (terms.length == 0) return List.of();
        BitSet candidates = new BitSet();
        for (String term : terms) {
            var offsets = snapshot.postings().get(term);
            if (offsets != null) offsets.forEach(candidates::set);
        }
        return candidates.stream().mapToObj(snapshot.chunks()::get)
                .map(chunk -> new Match(chunk, calculateBM25(chunk.terms(), terms, snapshot.stats())))
                .filter(match -> match.score() > 0)
                .sorted(Comparator.comparingDouble(Match::score).reversed())
                .limit(topK)
                .map(match -> SearchResult.fromDocument(match.chunk().document(), match.score(), 0))
                .toList();
    }

    private static final Pattern COMMON_TERMS = Pattern.compile(
            "公司|可以|是否|请问|怎么|如何|什么时候|什么|员工|需要|多少|哪些|几个|几天|办理|告诉|一下|规定|制度|说明");

    static String[] queryTerms(String query) {
        // 先按虚词断开，再生成二元词，避免“公司可以”产生跨词的“司可”。
        String keywords = COMMON_TERMS.matcher(query).replaceAll(" ");
        return Arrays.stream(tokenize(keywords)).filter(term -> term.length() > 1).distinct().toArray(String[]::new);
    }

    /**
     * RRF (Reciprocal Rank Fusion) 融合
     */
    private List<SearchResult> rrfFusion(List<SearchResult> vectorResults,
                                         List<SearchResult> keywordResults,
                                         HybridSearchConfig config) {
        Map<String, SearchResult> resultMap = new LinkedHashMap<>();
        Map<String, Double> rrfScores = new LinkedHashMap<>();

        // 计算向量检索的 RRF 分数
        for (int i = 0; i < vectorResults.size(); i++) {
            SearchResult result = vectorResults.get(i);
            String key = getResultKey(result);
            double rrfScore = 1.0 / (config.getRrfK() + i + 1);
            rrfScores.merge(key, rrfScore * config.getVectorWeight(), Double::sum);
            resultMap.put(key, result);
        }

        // 计算关键词检索的 RRF 分数
        for (int i = 0; i < keywordResults.size(); i++) {
            SearchResult result = keywordResults.get(i);
            String key = getResultKey(result);
            double rrfScore = 1.0 / (config.getRrfK() + i + 1);
            rrfScores.merge(key, rrfScore * config.getKeywordWeight(), Double::sum);
            resultMap.putIfAbsent(key, result);
        }

        // RRF 分的绝对量级只有 0.01 上下（1/(60+1)×0.5），直接当相关度展示会变成 1%。
        // 这里按本次融合结果内的最高分归一化，写回的是"相对相关度"而不是绝对置信度。
        double maxRrfScore = rrfScores.values().stream()
                .mapToDouble(Double::doubleValue)
                .max()
                .orElse(0.0);

        // 按 RRF 分数排序
        return rrfScores.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .map(e -> {
                    SearchResult result = resultMap.get(e.getKey());
                    result.setScore(maxRrfScore > 0 ? e.getValue() / maxRrfScore : 0.0);
                    return result;
                })
                .collect(Collectors.toList());
    }

    /**
     * 将 Document 转换为 SearchResult
     */
    private List<SearchResult> convertToSearchResults(List<Document> documents) {
        List<SearchResult> results = new ArrayList<>();
        for (int i = 0; i < documents.size(); i++) {
            Document doc = documents.get(i);
            results.add(SearchResult.fromDocument(doc, 1.0 - (i * 0.01), i));
        }
        return results;
    }

    /**
     * 获取结果唯一标识
     */
    private String getResultKey(SearchResult result) {
        return result.getSourceType() + ":" + result.getSourceFile() + ":" + result.getChunkIndex();
    }

    /**
     * 简单分词
     */
    static String[] tokenize(String text) {
        if (text == null) return new String[0];
        String normalized = text.toLowerCase(Locale.ROOT)
                .replaceAll("[^\\u4e00-\\u9fa5a-zA-Z0-9\\s]", " ")
                .trim();
        if (normalized.isBlank()) {
            return new String[0];
        }
        List<String> tokens = new ArrayList<>();
        for (String segment : normalized.split("\\s+")) {
            if (segment.isBlank()) {
                continue;
            }
            tokens.add(segment);
            if (containsChinese(segment) && segment.length() > 2) {
                for (int index = 0; index < segment.length() - 1; index++) {
                    tokens.add(segment.substring(index, index + 2));
                }
            }
        }
        return tokens.toArray(String[]::new);
    }

    /**
     * 计算 BM25 分数
     */
    double calculateBM25(String document, String[] queryTerms, Bm25Stats stats) {
        return calculateBM25(analyze(document), queryTerms, stats);
    }

    private double calculateBM25(Terms document, String[] queryTerms, Bm25Stats stats) {
        if (document.length() == 0 || stats.totalDocuments() == 0) return 0;
        double k1 = 1.5;
        double b = 0.75;
        double lengthPenalty = k1 * (1 - b + b * document.length() / stats.avgDocLen());
        double score = 0;
        for (String term : queryTerms) {
            int frequency = document.frequencies().getOrDefault(term, 0);
            if (frequency > 0) {
                score += stats.idf(term) * frequency * (k1 + 1) / (frequency + lengthPenalty);
            }
        }
        return score;
    }

    private Terms analyze(String text) {
        String[] tokens = tokenize(text);
        Map<String, Integer> frequency = new HashMap<>();
        for (String token : tokens) {
            frequency.merge(token, 1, Integer::sum);
        }
        return new Terms(tokens.length, Map.copyOf(frequency));
    }

    // 文档、词频与语料统计量始终来自同一个快照。重新加载时，在途查询仍可完成。
    private KeywordIndex keywordIndex() {
        var audience = DocumentStorageService.reader();
        long generation = documentLoader.generation();
        var snapshot = indexes.get(audience);
        return snapshot != null && snapshot.generation() == generation ? snapshot : loadIndex(audience);
    }

    private synchronized KeywordIndex loadIndex(DocumentStorageService.Audience audience) {
        long generation = documentLoader.generation();
        var cached = indexes.get(audience);
        if (cached != null && cached.generation() == generation) return cached;
        Map<String, Chunk> previous = new HashMap<>();
        if (cached != null) cached.chunks().forEach(c -> previous.put(c.document().getId(), c));
        List<Chunk> chunks = documentLoader.loadAll().stream()
                .sorted(Comparator.comparing(KnowledgeDocumentLoader.LoadedKnowledgeDocument::filename))
                .flatMap(file -> file.documents().stream())
                .map(document -> {
                    var old = previous.get(document.getId());
                    String text = indexText(document);
                    return new Chunk(document, old != null && text.equals(indexText(old.document()))
                            ? old.terms() : analyze(text));
                })
                .toList();
        Map<String, Document> authorized = new HashMap<>();
        Map<String, List<Integer>> postings = new HashMap<>();
        for (int i = 0; i < chunks.size(); i++) {
            var chunk = chunks.get(i);
            authorized.put(chunk.document().getId(), chunk.document());
            for (String term : chunk.terms().frequencies().keySet()) {
                postings.computeIfAbsent(term, ignored -> new ArrayList<>()).add(i);
            }
        }
        var snapshot = new KeywordIndex(chunks, statistics(chunks.stream().map(Chunk::terms).toList()),
                authorized, postings, generation);
        indexes.put(audience, snapshot);
        return snapshot;
    }

    static String indexText(Document document) {
        String title = Objects.toString(document.getMetadata().get("title"), "");
        return title + " " + document.getText();
    }

    public synchronized void clearCache() {
        indexes.clear();
    }

    Bm25Stats buildBm25Stats(List<String> documents) {
        return statistics(documents.stream().map(this::analyze).toList());
    }

    private Bm25Stats statistics(List<Terms> documents) {
        if (documents.isEmpty()) return Bm25Stats.empty();
        Map<String, Integer> documentFrequency = new HashMap<>();
        long totalLength = 0;
        for (Terms document : documents) {
            totalLength += document.length();
            document.frequencies().keySet().forEach(term -> documentFrequency.merge(term, 1, Integer::sum));
        }
        double avgDocLen = Math.max(1.0, (double) totalLength / documents.size());
        return new Bm25Stats(documents.size(), avgDocLen, Map.copyOf(documentFrequency));
    }

    private static boolean containsChinese(String value) {
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            if (c >= '\u4e00' && c <= '\u9fa5') {
                return true;
            }
        }
        return false;
    }

    private record Terms(int length, Map<String, Integer> frequencies) {}
    private record Chunk(Document document, Terms terms) {}
    private record Match(Chunk chunk, double score) {}
    private record KeywordIndex(List<Chunk> chunks, Bm25Stats stats, Map<String, Document> authorized,
                                Map<String, List<Integer>> postings, long generation) {}

    record Bm25Stats(int totalDocuments, double avgDocLen, Map<String, Integer> documentFrequency) {
        static Bm25Stats empty() {
            return new Bm25Stats(0, 100.0, Map.of());
        }

        double idf(String term) {
            int frequency = documentFrequency.getOrDefault(term, 0);
            return Math.log(1 + (totalDocuments - frequency + 0.5) / (frequency + 0.5));
        }
    }
}
