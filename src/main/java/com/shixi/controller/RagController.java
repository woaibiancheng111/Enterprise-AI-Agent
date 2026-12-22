package com.shixi.controller;

import com.shixi.rag.model.SearchResult;
import com.shixi.rag.service.EnhancedRagService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;

/** 只读知识问答。使用检索结果生成回复，业务工具由 Agent Gateway 单独调度。 */
@RestController
@RequestMapping("rag")
@Tag(name = "知识检索", description = "混合检索与带引用的只读问答")
@Slf4j
public class RagController {

    private static final int MAX_QUERY_LENGTH = 2000;

    private final EnhancedRagService enhancedRagService;

    public RagController(EnhancedRagService enhancedRagService) {
        this.enhancedRagService = enhancedRagService;
    }

    @GetMapping("/documents")
    @Operation(summary = "列出当前可检索的知识库文件名")
    public List<String> documents() {
        return enhancedRagService.documentNames();
    }

    @GetMapping("/search")
    @Operation(summary = "知识库检索", description = "只执行检索并返回命中片段与检索策略，不调用大模型生成回答")
    public SearchResponse search(
            @Parameter(description = "查询内容") @RequestParam String query,
            @Parameter(description = "返回结果数量，1-20，省略时使用知识库配置") @RequestParam(defaultValue = "0") int topK) {
        EnhancedRagService.RagResult result = enhancedRagService.search(validate(query, "query"), topK);

        return new SearchResponse(
                true,
                result.getQuery(),
                result.getRewrittenQuery(),
                result.getIntentType().name(),
                result.getSearchStrategy(),
                result.getRetrievalTimeMs(),
                sources(result)
        );
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "只读制度问答", description = "依次发送 sources 引用数组、chunk 正文和 done 结束标记。流中出错时以 error 结束。")
    public Flux<ServerSentEvent<Object>> stream(@RequestBody RagChatRequest request) {
        String message = validate(request.message(), "message");
        EnhancedRagService.RagResult retrieval = enhancedRagService.search(message, request.topK());
        return enhancedRagService.streamAnswer(retrieval)
                .map(text -> event("chunk", text))
                .startWith(event("sources", sources(retrieval)))
                .concatWithValues(event("done", "[DONE]"))
                .onErrorResume(error -> {
                    log.warn("制度问答流中断", error);
                    return Flux.just(event("error", "制度问答未完成，请稍后重试。"));
                });
    }

    private static String validate(String query, String field) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException(field + " 不能为空");
        }
        if (query.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException(field + " 不能超过 " + MAX_QUERY_LENGTH + " 个字符");
        }
        return query.trim();
    }

    private static List<SearchHit> sources(EnhancedRagService.RagResult retrieval) {
        return retrieval.getResults().stream().map(SearchHit::from).toList();
    }

    private static ServerSentEvent<Object> event(String name, Object data) {
        return ServerSentEvent.builder(data).event(name).build();
    }

    public record RagChatRequest(String message, int topK) {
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
