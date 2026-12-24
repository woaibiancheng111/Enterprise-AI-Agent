package com.shixi.mcp;

import com.shixi.tool.KnowledgeBaseTools;
import com.shixi.tool.TimeTools;
import org.springframework.ai.mcp.server.autoconfigure.McpServerProperties;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(McpServerProperties.class)
public class McpToolConfig {

    @Bean
    public ToolCallbackProvider enterpriseMcpTools(
            TimeTools timeTools,
            KnowledgeBaseTools knowledgeBaseTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(timeTools, knowledgeBaseTools)
                .build();
    }
}
