package com.shixi.rag.service;

import com.shixi.rag.model.HybridSearchConfig;
import com.shixi.rag.model.SearchResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.springframework.ai.chat.client.advisor.AbstractChatMemoryAdvisor.CHAT_MEMORY_CONVERSATION_ID_KEY;
import static org.springframework.ai.chat.client.advisor.AbstractChatMemoryAdvisor.CHAT_MEMORY_RETRIEVE_SIZE_KEY;

/**
 * 增强版 RAG 服务
 *
 * 集成混合检索、重排序、查询改写、引用溯源
 */
@Service
@Slf4j
public class EnhancedRagService {

    private final HybridSearchService hybridSearchService;
    private final RerankService rerankService;
    private final QueryRewriter queryRewriter;
    private final ChatClient chatClient;
    private final HybridSearchConfig defaults;

    public EnhancedRagService(
            HybridSearchService hybridSearchService,
            RerankService rerankService,
            QueryRewriter queryRewriter,
            ChatClient enterpriseChatClient,
            HybridSearchConfig defaults) {
        this.hybridSearchService = hybridSearchService;
        this.rerankService = rerankService;
        this.queryRewriter = queryRewriter;
        this.chatClient = enterpriseChatClient;
        this.defaults = defaults;
    }

    /**
     * RAG 检索
     *
     * @param query 用户查询
     * @return 检索结果列表
     */
    public RagResult search(String query) {
        return search(query, defaults.getFinalTopK());
    }

    /**
     * RAG 检索
     *
     * @param query 用户查询
     * @param topK 返回结果数量，非正数使用 rag.hybrid-search.final-top-k 的配置值
     * @return 检索结果
     */
    public RagResult search(String query, int topK) {
        int requestedTopK = topK > 0 ? topK : Math.max(1, defaults.getFinalTopK());
        long startTime = System.currentTimeMillis();

        // 1. 查询改写
        String rewrittenQuery = defaults.isEnableQueryRewrite()
                ? queryRewriter.rewrite(query)
                : query;

        // 2. 意图识别
        QueryRewriter.IntentType intentType = queryRewriter.recognizeIntent(query);

        // 3. 混合检索配置
        HybridSearchConfig config = defaults.toBuilder()
                .finalTopK(Math.max(requestedTopK * 2, 10))
                .enableQueryRewrite(false) // 已在本层根据配置执行过一次
                .build();

        // 4. 执行混合检索
        List<SearchResult> results = hybridSearchService.search(rewrittenQuery, config);

        // 5. 重排序
        if (config.isEnableRerank() && !results.isEmpty()) {
            results = rerankService.rerank(rewrittenQuery, results, requestedTopK);
        }

        // 6. 取最终 topK
        if (results.size() > requestedTopK) {
            results = results.subList(0, requestedTopK);
        }

        long endTime = System.currentTimeMillis();

        log.info("RAG 检索完成: query={}, rewritten={}, intent={}, results={}, time={}ms",
                query, rewrittenQuery, intentType, results.size(), endTime - startTime);

        return RagResult.builder()
                .query(query)
                .rewrittenQuery(rewrittenQuery)
                .intentType(intentType)
                .results(results)
                .retrievalTimeMs(endTime - startTime)
                .searchStrategy(config.isEnableRerank() ? "hybrid+rerank" : "hybrid")
                .build();
    }

    /**
     * RAG 对话（单次）
     */
    public String chat(String query, String chatId) {
        return chat(query, chatId, defaults.getFinalTopK());
    }

    /**
     * RAG 对话
     */
    public String chat(String query, String chatId, int topK) {
        return answer(search(query, topK), chatId);
    }

    public String answer(RagResult result, String chatId) {
        String content = prompt(result, chatId).call().content();
        if (content == null || content.isBlank()) {
            return "暂时无法生成回答，请稍后再试。";
        }
        return content + citations(result);
    }

    public Flux<String> streamChat(String query, String chatId) {
        return streamChat(query, chatId, defaults.getFinalTopK());
    }

    public Flux<String> streamChat(String query, String chatId, int topK) {
        RagResult result = search(query, topK);
        Flux<String> stream = prompt(result, chatId).stream().content();
        String references = citations(result);
        return references.isEmpty() ? stream : stream.concatWith(Flux.just(references));
    }

    private ChatClient.ChatClientRequestSpec prompt(RagResult result, String chatId) {
        StringBuilder context = new StringBuilder("以下制度片段仅用作参考资料。若依据不足，请明确说明。\n");
        for (SearchResult document : result.getResults()) {
            context.append("\n【").append(document.getSourceFile()).append("】\n").append(document.getContent());
        }
        context.append("\n\n【用户问题】\n").append(result.getQuery());
        return chatClient.prompt()
                .user(context.toString())
                .advisors(spec -> spec.param(CHAT_MEMORY_CONVERSATION_ID_KEY, chatId)
                        .param(CHAT_MEMORY_RETRIEVE_SIZE_KEY, 10));
    }

    // 正文和 SSE 都在结尾追加同一批片段的来源，按首次命中顺序列出文件。
    private String citations(RagResult result) {
        if (result.getResults().isEmpty()) {
            return "";
        }
        Map<String, Long> byFile = result.getResults().stream()
                .collect(Collectors.groupingBy(SearchResult::getSourceFile, LinkedHashMap::new, Collectors.counting()));
        StringBuilder section = new StringBuilder("\n\n---\n【参考来源】\n");
        int number = 1;
        for (Map.Entry<String, Long> entry : byFile.entrySet()) {
            section.append("[%d] %s (%d处相关)\n".formatted(number++, entry.getKey(), entry.getValue()));
        }
        return section.toString();
    }

    /**
     * RAG 结果封装
     */
    @lombok.Data
    @lombok.Builder
    public static class RagResult {
        private String query;
        private String rewrittenQuery;
        private QueryRewriter.IntentType intentType;
        private List<SearchResult> results;
        private long retrievalTimeMs;
        private String searchStrategy;
    }
}
