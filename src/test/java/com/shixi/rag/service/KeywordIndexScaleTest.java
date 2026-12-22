package com.shixi.rag.service;

import com.shixi.rag.KnowledgeDocumentLoader;
import com.shixi.rag.model.HybridSearchConfig;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KeywordIndexScaleTest {
    @Test
    void exactAndCommonTermsAcrossTenThousandChunks() {
        var loader = mock(KnowledgeDocumentLoader.class);
        var docs = IntStream.range(0, 10000).mapToObj(i -> Document.builder()
                .id("chunk-" + i).text("出差费用审批 归档编号 travel" + i).build()).toList();
        when(loader.loadAll()).thenReturn(List.of(
                new KnowledgeDocumentLoader.LoadedKnowledgeDocument("scale.md","upload",docs)));
        var search = new HybridSearchService(null, loader);
        var config = HybridSearchConfig.defaultConfig();
        assertEquals(5, search.search("出差费用", config).size());
        for (int i = 0; i < 10000; i += 97) {
            var hits = search.search("travel" + i, config);
            assertEquals(1, hits.size());
            assertEquals("chunk-" + i, hits.getFirst().getChunkId());
        }
        assertTrue(search.search("unmatched",config).isEmpty());
        verify(loader, times(1)).loadAll();
    }
}
