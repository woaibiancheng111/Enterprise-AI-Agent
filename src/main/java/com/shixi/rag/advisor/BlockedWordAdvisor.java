package com.shixi.rag.advisor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Slf4j
public class BlockedWordAdvisor implements CallAdvisor, StreamAdvisor {

    private final List<String> blockedWords;

    public BlockedWordAdvisor(List<String> blockedWords) {
        this.blockedWords = blockedWords == null ? List.of() : blockedWords.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
    }

    private ChatClientRequest before(ChatClientRequest request) {
        String userText = request.prompt().getUserMessage().getText();
        if (userText == null || userText.isBlank()) {
            return request;
        }
        String normalizedText = userText.toLowerCase(Locale.ROOT);
        for (String blockedWord : blockedWords) {
            if (normalizedText.contains(blockedWord)) {
                log.warn("Blocked request for sensitive word hit: {}", blockedWord);
                throw new IllegalArgumentException("输入包含敏感词，请调整后再试。");
            }
        }
        return request;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest chatClientRequest, CallAdvisorChain chain) {
        return chain.nextCall(before(chatClientRequest));
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest chatClientRequest, StreamAdvisorChain chain) {
        return chain.nextStream(before(chatClientRequest));
    }

    @Override
    public String getName() {
        return this.getClass().getSimpleName();
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
