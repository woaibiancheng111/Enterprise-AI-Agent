package com.shixi.controller;

import com.shixi.gateway.AgentGatewayService;
import com.shixi.gateway.GatewayExecutionStatus;
import com.shixi.gateway.ToolPolicyService;
import com.shixi.security.ApiExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AgentGatewayControllerTest {

    private final AgentGatewayService gatewayService = mock(AgentGatewayService.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AgentGatewayController controller =
                new AgentGatewayController(gatewayService, mock(ToolPolicyService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ApiExceptionHandler())
                .build();
    }

    @Test
    void toolChatReturnsStructuredGovernanceResult() throws Exception {
        AgentGatewayService.GatewayToolResponse response = new AgentGatewayService.GatewayToolResponse(
                true,
                "BUSINESS_TOOL",
                "trace-123",
                "ALLOW",
                "LOW",
                GatewayExecutionStatus.SUCCEEDED,
                "getLeaveBalance",
                "E001",
                "张三",
                "允许本人查询",
                false,
                null,
                null,
                "余额 8 天",
                List.of(),
                null,
                null,
                null
        );
        when(gatewayService.handle("查一下我的假期余额", "chat-1")).thenReturn(response);

        mockMvc.perform(post("/gateway/tool-chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"查一下我的假期余额\",\"chatId\":\"chat-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.responseType").value("BUSINESS_TOOL"))
                .andExpect(jsonPath("$.traceId").value("trace-123"))
                .andExpect(jsonPath("$.decision").value("ALLOW"))
                .andExpect(jsonPath("$.targetEmployeeName").value("张三"))
                .andExpect(jsonPath("$.executionStatus").value("SUCCEEDED"));
    }

    @Test
    void toolChatRejectsBlankMessage() throws Exception {
        mockMvc.perform(post("/gateway/tool-chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"   \",\"chatId\":\"chat-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("message 不能为空"));

        verify(gatewayService, never()).handle(anyString(), anyString());
    }

    @Test
    void fullConfirmationQueueReturns429() throws Exception {
        when(gatewayService.handle("报销", "chat-1")).thenThrow(
                new com.shixi.gateway.ToolConfirmationService.ConfirmationCapacityException("待确认操作过多"));
        mockMvc.perform(post("/gateway/tool-chat").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"报销\",\"chatId\":\"chat-1\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void cancellationReturnsStructuredResult() throws Exception {
        AgentGatewayService.GatewayToolResponse response = new AgentGatewayService.GatewayToolResponse(
                false,
                "BUSINESS_TOOL",
                "trace-456",
                "NEED_CONFIRMATION",
                "HIGH",
                GatewayExecutionStatus.CANCELLED,
                "applyReimbursement",
                "E001",
                "张三",
                "写操作需要确认",
                false,
                null,
                null,
                "操作已取消，业务工具未执行。",
                List.of(),
                null,
                null,
                null
        );
        when(gatewayService.cancel("token-1", "chat-1")).thenReturn(response);

        mockMvc.perform(post("/gateway/tool-chat/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmationToken\":\"token-1\",\"chatId\":\"chat-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("trace-456"))
                .andExpect(jsonPath("$.executionStatus").value("CANCELLED"))
                .andExpect(jsonPath("$.confirmationRequired").value(false));
    }
}
