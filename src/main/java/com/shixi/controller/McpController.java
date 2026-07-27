package com.shixi.controller;

import com.shixi.mcp.McpIntegrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * MCP 工具目录的只读视图与只读工具调用入口。
 *
 * 写入型业务工具（applyLeave / applyReimbursement）在
 * {@link McpIntegrationService#callTool} 里被硬拒绝，必须走 Agent Gateway 的策略与二次确认。
 */
@RestController
@RequestMapping("mcp")
@Tag(name = "MCP", description = "MCP Server 工具目录与只读调用")
public class McpController {

    private final McpIntegrationService mcpIntegrationService;

    public McpController(McpIntegrationService mcpIntegrationService) {
        this.mcpIntegrationService = mcpIntegrationService;
    }

    @GetMapping("/status")
    @Operation(summary = "MCP Server 状态", description = "返回服务名、协议端点与已注册工具数量")
    public McpIntegrationService.McpStatus status() {
        return mcpIntegrationService.status();
    }

    @GetMapping("/tools")
    @Operation(summary = "工具目录", description = "列出所有注册到 MCP Server 的工具及其入参 schema")
    public ToolCatalogResponse tools() {
        List<McpIntegrationService.McpToolCard> tools = mcpIntegrationService.tools();
        return new ToolCatalogResponse(true, tools.size(), tools);
    }

    @PostMapping("/call")
    @Operation(summary = "调用只读工具", description = "写入型业务工具会被拒绝，必须经过 Agent Gateway")
    public McpIntegrationService.McpCallResponse call(@Valid @RequestBody McpToolCallRequest request) {
        return mcpIntegrationService.callTool(request.toolName(), request.arguments());
    }

    public record ToolCatalogResponse(
            boolean success,
            int count,
            List<McpIntegrationService.McpToolCard> tools) {
    }

    public record McpToolCallRequest(
            @NotBlank(message = "toolName 不能为空") String toolName,
            Map<String, Object> arguments) {
    }
}
