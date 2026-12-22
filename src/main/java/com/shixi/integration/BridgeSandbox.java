package com.shixi.integration;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Scope;

/** The delivery sandbox never calls a model, even if the host has provider credentials. */
@Configuration
@Profile("bridge-sandbox")
public class BridgeSandbox {
    @Bean
    @Scope("prototype")
    ChatClient.Builder offlineBuilder() {
        return ChatClient.builder(prompt -> {
            throw new UnsupportedOperationException("投递演示环境不提供模型服务");
        });
    }
}
