package com.shixi.controller;

import com.shixi.gateway.AgentGatewayService;
import com.shixi.gateway.ToolPolicyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("gateway")
public class AgentGatewayController {

    private final AgentGatewayService agentGatewayService;
    private final ToolPolicyService toolPolicyService;

    public AgentGatewayController(AgentGatewayService agentGatewayService, ToolPolicyService toolPolicyService) {
        this.agentGatewayService = agentGatewayService;
        this.toolPolicyService = toolPolicyService;
    }

    @GetMapping("/policies")
    public Object policies() {
        return toolPolicyService.policyCatalog();
    }

    @PostMapping("/tool-chat")
    public AgentGatewayService.GatewayToolResponse toolChat(@Valid @RequestBody GatewayRequest request) {
        return agentGatewayService.handle(request.message(), request.chatIdOrDefault());
    }

    @PostMapping("/tool-chat/confirm")
    public AgentGatewayService.GatewayToolResponse confirm(@Valid @RequestBody ConfirmGatewayRequest request) {
        return agentGatewayService.confirm(request.confirmationToken(), request.chatIdOrDefault());
    }

    @PostMapping("/tool-chat/cancel")
    public AgentGatewayService.GatewayToolResponse cancel(@Valid @RequestBody ConfirmGatewayRequest request) {
        return agentGatewayService.cancel(request.confirmationToken(), request.chatIdOrDefault());
    }

    public record GatewayRequest(
            @NotBlank(message = "message 不能为空")
            @Size(max = 2000, message = "message 不能超过 2000 个字符")
            String message,
            @Size(max = 128, message = "chatId 不能超过 128 个字符")
            String chatId) {
        String chatIdOrDefault() {
            return chatId == null || chatId.isBlank() ? "default-user" : chatId;
        }
    }

    public record ConfirmGatewayRequest(
            @NotBlank(message = "confirmationToken 不能为空")
            String confirmationToken,
            @Size(max = 128, message = "chatId 不能超过 128 个字符")
            String chatId) {
        String chatIdOrDefault() {
            return chatId == null || chatId.isBlank() ? "default-user" : chatId;
        }
    }
}
