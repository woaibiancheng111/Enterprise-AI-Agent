package com.shixi.mcp;

import com.alibaba.cloud.ai.autoconfigure.dashscope.DashScopeChatAutoConfiguration;
import com.shixi.rag.EnterpriseChatConfig;
import com.shixi.rag.KnowledgeDocumentLoader;
import com.shixi.rag.service.EnhancedRagService;
import com.shixi.rag.service.HybridSearchService;
import com.shixi.rag.service.QueryRewriter;
import com.shixi.rag.service.RerankService;
import com.shixi.tool.KnowledgeBaseTools;
import com.shixi.tool.TimeTools;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class McpChatContextTest {

    @Test
    void chatModelAndMcpSearchStartTogetherWithoutCircularReferences() {
        // Use the real DashScope and Spring AI bean graph without sending model requests.
        new ApplicationContextRunner()
                .withAllowCircularReferences(false)
                .withPropertyValues("spring.ai.dashscope.api-key=offline-context-test")
                .withConfiguration(AutoConfigurations.of(SpringAiRetryAutoConfiguration.class,
                        ToolCallingAutoConfiguration.class, DashScopeChatAutoConfiguration.class,
                        ChatClientAutoConfiguration.class))
                .withUserConfiguration(EnterpriseChatConfig.class, McpToolConfig.class, TimeTools.class,
                        KnowledgeBaseTools.class, EnhancedRagService.class, QueryRewriter.class, RerankService.class)
                .withBean(KnowledgeDocumentLoader.class, () -> mock(KnowledgeDocumentLoader.class))
                .withBean(HybridSearchService.class, () -> mock(HybridSearchService.class))
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(ChatClient.class);
                    var provider = context.getBean("enterpriseMcpTools", ToolCallbackProvider.class);
                    var search = Arrays.stream(provider.getToolCallbacks())
                            .filter(tool -> tool.getToolDefinition().name().equals("searchKnowledgeBase"))
                            .findFirst().orElseThrow();
                    assertThat(search.call("""
                            {"query":"leave-policy","topK":1}
                            """)).contains("leave-policy");
                });
    }
}
