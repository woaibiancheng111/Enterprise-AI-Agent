package com.shixi.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.server.autoconfigure.McpServerProperties;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * MCP 集成门面。
 *
 * Spring AI 的 MCP Server 负责对外暴露协议端点；这个服务把工具注册表读成前端可展示的
 * 结构，并提供一个只读的工具调用入口——写入型业务工具在这里直接拒绝，
 * 保证 MCP 这条协议通道不能绕过 Agent Gateway 的策略与二次确认。
 */
@Service
@Slf4j
public class McpIntegrationService {

    private static final List<String> GATEWAY_ONLY_TOOLS = List.of("applyLeave", "applyReimbursement");

    private final ToolCallbackProvider toolCallbackProvider;
    private final ObjectMapper objectMapper;
    private final McpServerProperties server;
    private final String contextPath;

    public McpIntegrationService(
            @Qualifier("enterpriseMcpTools") ToolCallbackProvider toolCallbackProvider,
            ObjectMapper objectMapper,
            McpServerProperties server,
            @Value("${server.servlet.context-path:}") String contextPath) {
        this.toolCallbackProvider = toolCallbackProvider;
        this.objectMapper = objectMapper;
        this.server = server;
        this.contextPath = contextPath.replaceFirst("/+$", "");
    }

    public McpStatus status() {
        List<McpToolCard> tools = tools();
        return new McpStatus(
                server.isEnabled(),
                server.getName(),
                server.getType().name(),
                contextPath + "/sse",
                contextPath + server.getSseMessageEndpoint(),
                tools.size(),
                tools.stream().map(McpToolCard::domain).distinct().sorted().toList(),
                LocalDateTime.now().toString()
        );
    }

    public List<McpToolCard> tools() {
        return Arrays.stream(toolCallbackProvider.getToolCallbacks())
                .map(this::toToolCard)
                .sorted(Comparator.comparing(McpToolCard::domain).thenComparing(McpToolCard::name))
                .toList();
    }

    /**
     * 只读工具调用。写入型工具在这里 fail-closed，防止 MCP 通道成为治理旁路。
     */
    public McpCallResponse callTool(String toolName, Map<String, Object> arguments) {
        if (toolName == null || toolName.isBlank()) {
            throw new IllegalArgumentException("toolName 不能为空");
        }
        if (GATEWAY_ONLY_TOOLS.contains(toolName)) {
            throw new IllegalArgumentException("写入型业务工具必须通过 Agent Gateway 完成策略校验和二次确认");
        }
        ToolCallback toolCallback = findTool(toolName)
                .orElseThrow(() -> new IllegalArgumentException("MCP 工具不存在: " + toolName));

        try {
            String input = objectMapper.writeValueAsString(arguments == null ? Map.of() : arguments);
            String output = toolCallback.call(input);
            String name = toolCallback.getToolDefinition().name();
            return new McpCallResponse(
                    true,
                    name,
                    domainOf(name),
                    input,
                    output,
                    LocalDateTime.now().toString()
            );
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("工具参数无法序列化为 JSON", e);
        } catch (Exception e) {
            log.warn("MCP 工具执行失败: {}", toolName, e);
            String name = toolCallback.getToolDefinition().name();
            return new McpCallResponse(
                    false,
                    name,
                    domainOf(name),
                    String.valueOf(arguments),
                    "工具执行失败：" + e.getMessage(),
                    LocalDateTime.now().toString()
            );
        }
    }

    private Optional<ToolCallback> findTool(String toolName) {
        return Arrays.stream(toolCallbackProvider.getToolCallbacks())
                .filter(tool -> tool.getToolDefinition().name().equals(toolName))
                .findFirst();
    }

    private McpToolCard toToolCard(ToolCallback toolCallback) {
        String name = toolCallback.getToolDefinition().name();
        return new McpToolCard(
                name,
                domainOf(name),
                toolCallback.getToolDefinition().description(),
                toolCallback.getToolDefinition().inputSchema()
        );
    }

    private String domainOf(String toolName) {
        String lowerName = toolName.toLowerCase(Locale.ROOT);
        if (lowerName.contains("employee")
                || lowerName.contains("leave")
                || lowerName.contains("reimbursement")
                || lowerName.contains("department")) {
            return "employee-service";
        }
        if (lowerName.contains("date")
                || lowerName.contains("day")
                || lowerName.contains("week")
                || lowerName.contains("month")) {
            return "time";
        }
        if (lowerName.contains("knowledge") || lowerName.contains("document")) {
            return "knowledge-base";
        }
        return "general";
    }

    public record McpStatus(
            boolean enabled,
            String serverName,
            String serverType,
            String sseEndpoint,
            String messageEndpoint,
            int toolCount,
            List<String> domains,
            String checkedAt
    ) {
    }

    public record McpToolCard(String name, String domain, String description, String inputSchema) {
    }

    public record McpCallResponse(
            boolean success,
            String toolName,
            String domain,
            String inputJson,
            String output,
            String createdAt
    ) {
    }
}
