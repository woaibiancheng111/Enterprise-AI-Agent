package com.shixi.tool;

import com.shixi.rag.KnowledgeDocumentLoader;
import com.shixi.rag.model.SearchResult;
import com.shixi.rag.service.EnhancedRagService;
import lombok.Data;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class KnowledgeBaseTools {

    private final EnhancedRagService enhancedRagService;
    private final KnowledgeDocumentLoader knowledgeDocumentLoader;

    public KnowledgeBaseTools(
            // Spring AI 创建聊天模型时先收集 MCP 工具。实际检索时再解析依赖聊天模型的 RAG 服务。
            @Lazy EnhancedRagService enhancedRagService,
            KnowledgeDocumentLoader knowledgeDocumentLoader) {
        this.enhancedRagService = enhancedRagService;
        this.knowledgeDocumentLoader = knowledgeDocumentLoader;
    }

    @Tool(description = "检索企业知识库中的相关文档，根据用户查询返回最相关的文档内容")
    public KnowledgeSearchResult searchKnowledgeBase(
            @ToolParam(description = "用户的查询内容", required = true) String query,
            @ToolParam(description = "返回的最大文档数量，省略时使用知识库配置", required = false) Integer topK) {
        EnhancedRagService.RagResult ragResult = enhancedRagService.search(query, topK == null ? 0 : topK);

        List<DocumentInfo> documents = ragResult.getResults().stream()
                .map(this::toDocumentInfo)
                .toList();

        return new KnowledgeSearchResult(
                query,
                ragResult.getRewrittenQuery(),
                ragResult.getIntentType() != null ? ragResult.getIntentType().name() : "GENERAL",
                documents,
                ragResult.getRetrievalTimeMs(),
                ragResult.getSearchStrategy()
        );
    }

    public KnowledgeAnswer answerKnowledgeBase(String query, Integer topK) {
        EnhancedRagService.RagAnswer answer = enhancedRagService.answer(query, topK == null ? 0 : topK);
        EnhancedRagService.RagResult retrieval = answer.retrieval();
        List<DocumentInfo> documents = retrieval.getResults().stream()
                .map(this::toDocumentInfo)
                .toList();
        return new KnowledgeAnswer(
                answer.answer(),
                retrieval.getRewrittenQuery(),
                retrieval.getSearchStrategy(),
                retrieval.getRetrievalTimeMs(),
                documents
        );
    }

    @Tool(description = "获取知识库中所有可用的文档列表")
    public List<String> listKnowledgeBaseDocuments() {
        return knowledgeDocumentLoader.loadAll().stream()
                .map(KnowledgeDocumentLoader.LoadedKnowledgeDocument::filename)
                .distinct()
                .sorted()
                .toList();
    }

    @Tool(description = "按文档名称查看开头的内容摘要，最多 1200 字")
    public DocumentSummary getDocumentSummary(
            @ToolParam(description = "文档名称，如 attendance-rules.md", required = true) String documentName) {
        Optional<KnowledgeDocumentLoader.LoadedKnowledgeDocument> document = knowledgeDocumentLoader.loadAll().stream()
                .filter(loaded -> loaded.filename().equalsIgnoreCase(documentName))
                .findFirst();
        if (document.isEmpty()) {
            return new DocumentSummary(documentName, "未找到该文档，请先查询当前知识库文档列表。");
        }

        StringBuilder summary = new StringBuilder();
        for (Document chunk : document.get().documents()) {
            if (!summary.isEmpty()) {
                summary.append('\n');
            }
            summary.append(chunk.getText());
            if (summary.length() > 1200) {
                summary.setLength(1200);
                summary.append('…');
                break;
            }
        }
        return new DocumentSummary(document.get().filename(), summary.toString());
    }

    private DocumentInfo toDocumentInfo(SearchResult result) {
        return new DocumentInfo(
                result.getSourceFile(),
                result.getContent(),
                result.getHighlight(),
                result.getScore(),
                result.getSourceType(),
                result.getChunkIndex()
        );
    }

    @Data
    public static class KnowledgeSearchResult {
        private String originalQuery;
        private String rewrittenQuery;
        private String intentType;
        private List<DocumentInfo> documents;
        private long retrievalTimeMs;
        private String searchStrategy;

        public KnowledgeSearchResult(String originalQuery, String rewrittenQuery, String intentType,
                                     List<DocumentInfo> documents, long retrievalTimeMs, String searchStrategy) {
            this.originalQuery = originalQuery;
            this.rewrittenQuery = rewrittenQuery;
            this.intentType = intentType;
            this.documents = documents;
            this.retrievalTimeMs = retrievalTimeMs;
            this.searchStrategy = searchStrategy;
        }
    }

    @Data
    public static class DocumentInfo {
        private String sourceFile;
        private String content;
        private String highlight;
        private double score;
        private String sourceType;
        private int chunkIndex;

        public DocumentInfo(String sourceFile, String content, String highlight, double score, String sourceType, int chunkIndex) {
            this.sourceFile = sourceFile;
            this.content = content;
            this.highlight = highlight;
            this.score = score;
            this.sourceType = sourceType;
            this.chunkIndex = chunkIndex;
        }
    }

    @Data
    public static class DocumentSummary {
        private String documentName;
        private String summary;

        public DocumentSummary(String documentName, String summary) {
            this.documentName = documentName;
            this.summary = summary;
        }
    }

    public record KnowledgeAnswer(
            String answer,
            String rewrittenQuery,
            String searchStrategy,
            long retrievalTimeMs,
            List<DocumentInfo> documents) {
    }
}
