package com.shixi.rag.advisor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientMessageAggregator;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import reactor.core.publisher.Flux;

/**
 * @author: shixi
 * @description:自定义日志 Advisor
 * 打印info级别日志，只输出单次用户提示词和回复
 */

@Slf4j
public class ChatLoggingAdvisor implements CallAdvisor, StreamAdvisor {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    public String getName() {
        return this.getClass().getSimpleName();
    }
    public int getOrder() {
        return 10;
    }

    private ChatClientRequest before(ChatClientRequest request) {
        log.info("AI request: {}", request.prompt().getUserMessage().getText());
        return request;
    }

    private void observeAfter(ChatClientResponse chatClientResponse) {
        String rawText = chatClientResponse.chatResponse().getResult().getOutput().getText();
        log.info("AI response:\n{}", formatResponseText(rawText));
    }

    private String formatResponseText(String text) {
        if (text == null || text.isBlank()) {
            return text;
        }

        String trimmed = text.trim();
        if ((trimmed.startsWith("{") && trimmed.endsWith("}"))
                || (trimmed.startsWith("[") && trimmed.endsWith("]"))) {
            try {
                Object parsed = OBJECT_MAPPER.readValue(trimmed, Object.class);
                return OBJECT_MAPPER.writeValueAsString(parsed);
            } catch (Exception ignored) {
                // Fallback to raw model output when it is not strict JSON.
            }
        }
        return text;
    }


    public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain chain) {
        chatClientRequest = this.before(chatClientRequest);
        ChatClientResponse chatClientResponse = chain.nextCall(chatClientRequest);
        this.observeAfter(chatClientResponse);
        return chatClientResponse;
    }

    public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest, StreamAdvisorChain chain) {
        chatClientRequest = this.before(chatClientRequest);
        Flux<ChatClientResponse> chatClientResponses = chain.nextStream(chatClientRequest);
        return new ChatClientMessageAggregator().aggregateChatClientResponse(chatClientResponses, this::observeAfter);
    }
}
