package com.shixi.controller;

import com.shixi.rag.model.SearchResult;
import com.shixi.rag.service.EnhancedRagService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 只读检索接口：把"查询改写 → BM25 + 向量 → RRF 融合 → 重排序"这条管线单独暴露出来，
 * 用于核对某个回答的证据来源。
 *
 * 生成型问答统一走 {@code /api/gateway/tool-chat}，那里才有权限、风险分级和审计。
 */
@RestController
@RequestMapping("rag")
@Tag(name = "知识检索", description = "混合检索管线的只读视图")
public class RagController {

    private static final int MAX_TOP_K = 20;
    private static final int MAX_QUERY_LENGTH = 2000;

    private final EnhancedRagService enhancedRagService;

    public RagController(EnhancedRagService enhancedRagService) {
        this.enhancedRagService = enhancedRagService;
    }

    @GetMapping("/search")
    @Operation(summary = "知识库检索", description = "只执行检索并返回命中片段与检索策略，不调用大模型生成回答")
    public SearchResponse search(
            @Parameter(description = "查询内容") @RequestParam String query,
            @Parameter(description = "返回结果数量，1-20") @RequestParam(defaultValue = "5") int topK) {

        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query 不能为空");
        }
        if (query.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("query 不能超过 " + MAX_QUERY_LENGTH + " 个字符");
        }

        EnhancedRagService.RagResult result =
                enhancedRagService.search(query.trim(), Math.clamp(topK, 1, MAX_TOP_K));

        return new SearchResponse(
                true,
                result.getQuery(),
                result.getRewrittenQuery(),
                result.getIntentType().name(),
                result.getSearchStrategy(),
                result.getRetrievalTimeMs(),
                result.getResults().stream().map(SearchHit::from).toList()
        );
    }

    public record SearchResponse(
            boolean success,
            String query,
            String rewrittenQuery,
            String intentType,
            String searchStrategy,
            long retrievalTimeMs,
            List<SearchHit> results) {
    }

    public record SearchHit(
            String sourceFile,
            String sourceType,
            int chunkIndex,
            double score,
            String highlight,
            String content,
            String citation) {

        static SearchHit from(SearchResult result) {
            return new SearchHit(
                    result.getSourceFile(),
                    result.getSourceType(),
                    result.getChunkIndex(),
                    result.getScore(),
                    result.getHighlight(),
                    result.getContent(),
                    result.toCitation()
            );
        }
    }
}
