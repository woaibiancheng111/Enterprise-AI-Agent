package com.shixi.mcp;

import com.shixi.rag.KnowledgeDocumentLoader;
import com.shixi.tool.KnowledgeBaseTools;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class KnowledgeBaseToolsTest {

    @Test
    void documentListAndSummaryIncludeUploadedMarkdown() {
        KnowledgeDocumentLoader loader = mock(KnowledgeDocumentLoader.class);
        when(loader.loadAll()).thenReturn(List.of(
                new KnowledgeDocumentLoader.LoadedKnowledgeDocument("policy.md", "classpath", List.of(new Document("制度"))),
                new KnowledgeDocumentLoader.LoadedKnowledgeDocument("office.md", "upload",
                        List.of(new Document("办公用品"), new Document("每人一件")))));
        KnowledgeBaseTools tools = new KnowledgeBaseTools(mock(), loader);

        assertEquals(List.of("office.md", "policy.md"), tools.listKnowledgeBaseDocuments());
        assertEquals("办公用品\n每人一件", tools.getDocumentSummary("office.md").getSummary());
    }
}
