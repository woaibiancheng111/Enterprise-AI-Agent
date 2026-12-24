package com.shixi.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.server.autoconfigure.McpServerProperties;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * MCP 通道不能成为治理旁路：写工具在这里必须被拒绝，只读工具才允许直调。
 */
class McpIntegrationServiceTest {

    private final ToolCallbackProvider provider = mock(ToolCallbackProvider.class);
    private final McpServerProperties server = new McpServerProperties();
    private final McpIntegrationService service =
            new McpIntegrationService(provider, new ObjectMapper(), server, "/test/");

    @Test
    void rejectsBusinessWriteToolsOutsideGateway() {
        assertThrows(IllegalArgumentException.class,
                () -> service.callTool("applyReimbursement", Map.of("amount", 80)));
        assertThrows(IllegalArgumentException.class,
                () -> service.callTool("applyLeave", Map.of("days", 3)));
        // 拒绝发生在查工具注册表之前，写工具连被查找的机会都没有
        verifyNoInteractions(provider);
    }

    @Test
    void rejectsUnknownTool() {
        when(provider.getToolCallbacks()).thenReturn(new ToolCallback[0]);

        assertThrows(IllegalArgumentException.class, () -> service.callTool("dropDatabase", Map.of()));
    }

    @Test
    void executesReadOnlyToolAndReportsItsDomain() {
        // 先把桩工具建好再 thenReturn：在 thenReturn 参数里嵌套 mock 会让 Mockito 认为上一段 stubbing 未完成
        ToolCallback[] tools = {stubTool("getCurrentDate", "获取当前日期", "2026-05-08")};
        when(provider.getToolCallbacks()).thenReturn(tools);

        McpIntegrationService.McpCallResponse response = service.callTool("getCurrentDate", Map.of());

        assertTrue(response.success());
        assertEquals("getCurrentDate", response.toolName());
        assertEquals("time", response.domain());
        assertEquals("2026-05-08", response.output());
    }

    @Test
    void groupsToolsByDomainAndSortsThem() {
        ToolCallback[] callbacks = {
                stubTool("searchKnowledgeBase", "检索知识库", "{}"),
                stubTool("getCurrentDate", "获取当前日期", "{}"),
                stubTool("getEmployeeInfo", "查询员工信息", "{}")
        };
        when(provider.getToolCallbacks()).thenReturn(callbacks);

        List<McpIntegrationService.McpToolCard> tools = service.tools();

        assertEquals(
                List.of("employee-service", "knowledge-base", "time"),
                tools.stream().map(McpIntegrationService.McpToolCard::domain).toList());
    }

    @Test
    void statusReportsRegisteredToolCountAndDomains() {
        server.setName("enterprise-mcp-server");
        ToolCallback[] callbacks = {
                stubTool("getCurrentDate", "获取当前日期", "{}"),
                stubTool("getEmployeeInfo", "查询员工信息", "{}")
        };
        when(provider.getToolCallbacks()).thenReturn(callbacks);

        McpIntegrationService.McpStatus status = service.status();

        assertTrue(status.enabled());
        assertEquals("enterprise-mcp-server", status.serverName());
        assertEquals(2, status.toolCount());
        assertEquals(List.of("employee-service", "time"), status.domains());
    }

    @Test
    void statusReflectsLocalServerConfiguration() {
        server.setEnabled(false);
        server.setName("local-test");
        server.setType(McpServerProperties.ServerType.ASYNC);
        server.setSseMessageEndpoint("/messages");
        when(provider.getToolCallbacks()).thenReturn(new ToolCallback[0]);

        McpIntegrationService.McpStatus status = service.status();

        assertEquals(false, status.enabled());
        assertEquals("local-test", status.serverName());
        assertEquals("ASYNC", status.serverType());
        assertEquals("/test/sse", status.sseEndpoint());
        assertEquals("/test/messages", status.messageEndpoint());
        assertEquals(0, status.toolCount());
    }

    private ToolCallback stubTool(String name, String description, String output) {
        ToolCallback callback = mock(ToolCallback.class);
        ToolDefinition definition = mock(ToolDefinition.class);
        when(definition.name()).thenReturn(name);
        when(definition.description()).thenReturn(description);
        when(definition.inputSchema()).thenReturn("{\"type\":\"object\"}");
        when(callback.getToolDefinition()).thenReturn(definition);
        when(callback.call(org.mockito.ArgumentMatchers.anyString())).thenReturn(output);
        return callback;
    }
}
