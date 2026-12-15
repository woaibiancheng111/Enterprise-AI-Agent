package com.shixi.rag;

import com.shixi.rag.advisor.BlockedWordAdvisor;
import com.shixi.rag.advisor.ChatLoggingAdvisor;
import com.shixi.rag.model.HybridSearchConfig;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
@EnableConfigurationProperties(HybridSearchConfig.class)
public class EnterpriseChatConfig {

    @Bean
    public ChatClient enterpriseChatClient(
            ChatClient.Builder builder,
            @Value("${enterprise.security.blocked-words:}") List<String> blockedWords) {
        return builder.defaultAdvisors(new BlockedWordAdvisor(blockedWords), new ChatLoggingAdvisor())
                .build();
    }
}
