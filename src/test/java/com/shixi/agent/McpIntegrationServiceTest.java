package com.shixi.agent;

import com.shixi.mcp.EmployeeServiceTools;
import com.shixi.mcp.KnowledgeBaseTools;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.autoconfigure.mcp.server.McpServerProperties;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class McpIntegrationServiceTest {

    private final EmployeeServiceTools employees = mock(EmployeeServiceTools.class);
    private final KnowledgeBaseTools knowledge = mock(KnowledgeBaseTools.class);
    private final McpServerProperties server = new McpServerProperties();
    private final McpIntegrationService service = new McpIntegrationService(() -> new ToolCallback[0],
            new ToolOrchestrationService(mock(), employees, knowledge), mock(), server, "/test/");

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void statusReflectsLocalServerConfiguration() {
        server.setEnabled(false);
        server.setName("local-test");
        server.setType(McpServerProperties.ServerType.ASYNC);
        server.setSseMessageEndpoint("/messages");

        McpIntegrationService.McpStatus status = service.status();

        assertEquals(false, status.enabled());
        assertEquals("local-test", status.serverName());
        assertEquals("ASYNC", status.serverType());
        assertEquals("/test/sse", status.sseEndpoint());
        assertEquals("/test/messages", status.messageEndpoint());
        assertEquals(0, status.toolCount());
    }

    @Test
    void reportsTheReadToolsActuallyUsedForBalanceStatusAndPolicy() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        String question = "交通费报销需要哪些材料？";
        when(knowledge.searchKnowledgeBase(question, 3)).thenReturn(
                new KnowledgeBaseTools.KnowledgeSearchResult(question, question, "POLICY_QUERY", List.of(), 5L, "hybrid"));

        assertEquals("getLeaveBalance", service.chat("我还有几天年假").selectedTool());
        assertEquals("getReimbursementStatus", service.chat("查询报销单R0001进度").selectedTool());
        assertEquals("searchKnowledgeBase", service.chat(question).selectedTool());

        verify(employees).getLeaveBalance("E001");
        verify(employees).getReimbursementStatus("R0001");
        verify(knowledge).searchKnowledgeBase(question, 3);
        verifyNoMoreInteractions(employees, knowledge);
    }

    @Test
    void noSelectedToolForMissingAmountAndWithdrawalPrompts() {
        assertNull(service.chat("帮员工 E001 报销交通费").selectedTool());
        assertNull(service.chat("取消员工 E001 的80元交通费报销申请").selectedTool());

        verifyNoInteractions(employees, knowledge);
    }

    @Test
    void insufficientLeaveBalanceReportsTheCheckOnly() {
        when(employees.getLeaveBalance("E001")).thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 1, 5, 10, 0));

        assertEquals("getLeaveBalance", service.chat("帮员工 E001 申请 2026-05-09 开始的 3 天年假").selectedTool());

        verify(employees).getLeaveBalance("E001");
        verifyNoMoreInteractions(employees);
    }
}
