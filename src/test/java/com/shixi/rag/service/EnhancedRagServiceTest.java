package com.shixi.rag.service;

import com.shixi.controller.RagController;
import com.shixi.rag.model.HybridSearchConfig;
import com.shixi.rag.model.SearchResult;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.http.codec.ServerSentEvent;
import reactor.core.publisher.Flux;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EnhancedRagServiceTest {

    @Test
    void usesConfiguredResultLimitUnlessRequestOverridesIt() {
        HybridSearchService search = mock(HybridSearchService.class);
        HybridSearchConfig defaults = HybridSearchConfig.builder()
                .enableRerank(false).enableQueryRewrite(false).finalTopK(1).build();
        EnhancedRagService service = new EnhancedRagService(search, mock(), new QueryRewriter(), mock(), defaults);
        when(search.search(any(), any())).thenReturn(List.of(
                searchResult("first.md", "第一条规定", 0), searchResult("second.md", "第二条规定", 1)));

        assertEquals(1, service.search("报销规定", 0).getResults().size());
        assertEquals(2, service.search("报销规定", 2).getResults().size());
        assertEquals(1, service.search("报销规定").getResults().size());
    }

    @Test
    void syncAndStreamSharePromptAndReturnSourcesFromTheirSingleRetrieval() {
        ChatModel model = mock(ChatModel.class);
        HybridSearchService search = mock(HybridSearchService.class);
        HybridSearchConfig defaults = HybridSearchConfig.builder()
                .enableRerank(false).enableQueryRewrite(false).vectorTopK(8).keywordWeight(0.7).build();
        EnhancedRagService service = new EnhancedRagService(
                search, mock(), new QueryRewriter(), ChatClient.create(model), defaults);
        when(search.search(any(), any())).thenReturn(List.of(
                searchResult("expense-reimbursement.md", "第一条报销政策片段", 0),
                searchResult("expense-reimbursement.md", "第二条报销政策片段", 1),
                searchResult("other.md", "无关片段", 2)));
        when(model.call(any(Prompt.class))).thenReturn(response("制度答复"));
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(response("制度"), response("答复")));

        String question = "报销需要哪些材料？";
        EnhancedRagService.RagAnswer answer = service.answer(question, 2);
        List<ServerSentEvent<Object>> events = new RagController(service)
                .stream(new RagController.RagChatRequest(question, 2)).collectList().block();

        assertEquals("制度答复", answer.answer());
        assertEquals(2, answer.retrieval().getResults().size());
        assertEquals(List.of("sources", "chunk", "chunk", "done"), events.stream().map(ServerSentEvent::event).toList());
        List<?> sources = (List<?>) events.getFirst().data();
        assertEquals(2, sources.size());
        RagController.SearchHit citation = (RagController.SearchHit) sources.getLast();
        assertEquals("expense-reimbursement.md", citation.sourceFile());
        assertEquals(1, citation.chunkIndex());
        assertTrue(citation.citation().contains("第二条报销政策片段"));
        assertEquals(List.of("制度", "答复", "[DONE]"), events.stream().skip(1).map(ServerSentEvent::data).toList());
        verify(model).call(argThat((Prompt prompt) -> prompt.getContents().contains("第二条报销政策片段")
                && !prompt.getContents().contains("无关片段")));
        verify(model).stream(argThat((Prompt prompt) -> prompt.getContents().contains("第二条报销政策片段")
                && !prompt.getContents().contains("无关片段")));
        verify(search, times(2)).search(eq(question), argThat(config -> config.getVectorTopK() == 8
                && config.getKeywordWeight() == 0.7 && !config.isEnableQueryRewrite()));
        assertEquals(5, defaults.getFinalTopK());
    }

    private ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private SearchResult searchResult(String filename, String content, int index) {
        return SearchResult.builder()
                .content(content)
                .sourceFile(filename)
                .sourceType("classpath")
                .score(0.9)
                .chunkIndex(index)
                .highlight(content)
                .build();
    }
}
