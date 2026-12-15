package com.shixi.controller;

import com.shixi.rag.model.SearchResult;
import com.shixi.rag.service.EnhancedRagService;
import com.shixi.security.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RagControllerTest {

    private final EnhancedRagService service = mock(EnhancedRagService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new RagController(service))
            .setControllerAdvice(new ApiExceptionHandler())
            .setMessageConverters(new StringHttpMessageConverter(StandardCharsets.UTF_8),
                    new MappingJackson2HttpMessageConverter())
            .build();

    @Test
    void streamSendsJsonSourcesThenMultilineTextAndCompletion() throws Exception {
        String events = stream(Flux.just("第一条\n第二条"));

        assertThat(events).startsWith("event:sources\ndata:[{")
                .contains("\"sourceFile\":\"policy.md\"", "\"citation\":\"[policy.md] 规定")
                .endsWith("]\n\nevent:chunk\ndata:第一条\ndata:第二条\n\nevent:done\ndata:[DONE]\n\n");
    }

    @Test
    void failedStreamEndsWithErrorAndHidesProviderDetails() throws Exception {
        String events = stream(Flux.error(new IllegalStateException("provider detail")));

        assertThat(events).contains("event:error\n").doesNotContain("provider detail", "event:done");
    }

    @Test
    void blankMessageFailsBeforeRetrieval() throws Exception {
        mvc.perform(post("/rag/chat/stream").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    private String stream(Flux<String> answer) throws Exception {
        SearchResult source = SearchResult.builder().sourceFile("policy.md").sourceType("upload")
                .highlight("规定").content("规定正文").build();
        EnhancedRagService.RagResult retrieval = EnhancedRagService.RagResult.builder()
                .results(List.of(source)).build();
        when(service.search("报销", 0)).thenReturn(retrieval);
        when(service.streamAnswer(retrieval)).thenReturn(answer);
        MvcResult result = mvc.perform(post("/rag/chat/stream").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"报销\"}"))
                .andExpect(request().asyncStarted()).andReturn();
        return mvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
