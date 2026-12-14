package com.shixi.agent;

import com.shixi.app.EnterpriseApp;
import com.shixi.mcp.EmployeeServiceTools;
import com.shixi.mcp.KnowledgeBaseTools;
import com.shixi.mcp.TimeTools;
import com.shixi.rag.model.SearchResult;
import com.shixi.rag.service.EnhancedRagService;
import com.shixi.rag.service.QueryRewriter;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class DigitalTeamServiceTest {

    private final EnhancedRagService ragService = mock(EnhancedRagService.class);
    private final EnterpriseApp enterpriseApp = mock(EnterpriseApp.class);
    private final EmployeeServiceTools employeeServiceTools = mock(EmployeeServiceTools.class);
    private final ToolOrchestrationService toolOrchestrationService = new ToolOrchestrationService(
            mock(TimeTools.class), employeeServiceTools, mock(KnowledgeBaseTools.class));
    private final DigitalTeamService service = new DigitalTeamService(
            new QueryRewriter(), ragService, enterpriseApp, toolOrchestrationService);

    @ParameterizedTest
    @ValueSource(strings = {"我还有几天年假", "查一下我的假期余额"})
    void leaveBalanceRequestUsesBusinessToolWithoutKnowledgeSearch(String message) {
        when(enterpriseApp.doChatWithTools(message, "chat-1"))
                .thenReturn("员工 `E001` 还有 8 天年假。");

        DigitalTeamService.DigitalTeamResponse response = service.process(message, "chat-1", 5);

        assertEquals("TOOL_WORKFLOW", response.route().routeType());
        assertTrue(response.answer().contains("8 天年假"));
        assertTrue(response.citations().isEmpty());
        assertTrue(response.steps().stream().anyMatch(step -> step.code().equals("tool")));
        assertFalse(response.steps().stream().anyMatch(step -> step.code().equals("knowledge")));
        assertFalse(response.steps().stream().anyMatch(step -> step.code().equals("tracker")));
        assertNull(response.ticket());
        verifyNoInteractions(ragService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"交通费报销需要哪些材料？", "请按公司制度说明请假审批流程", "我想申请交通费报销80元，需要什么材料？",
            "如何提交投诉工单？", "请问我明天请假1天需要提前申请？", "我申请交通费80元能报销么？"})
    void policyQuestionUsesOneRetrievalWithoutCallingWriteTools(String message) {
        EnhancedRagService.RagResult ragResult = ragResult(message);
        when(ragService.search(message, 4)).thenReturn(ragResult);
        when(ragService.answer(ragResult, "chat-2"))
                .thenReturn("请按制度准备交通费报销材料。\n\n---\n【参考来源】\n[1] expense-reimbursement.md (1处相关)\n");

        DigitalTeamService.DigitalTeamResponse response = service.process(message, "chat-2", 4);

        assertEquals("AUTO_RAG_RESPONSE", response.route().routeType());
        assertEquals(ragResult.getRewrittenQuery(), response.rewrittenQuery());
        assertEquals(1, response.citations().size());
        assertTrue(response.answer().contains("expense-reimbursement.md"));
        assertTrue(response.steps().stream().anyMatch(step -> step.code().equals("knowledge")));
        assertFalse(response.steps().stream().anyMatch(step -> step.code().equals("tool")));
        verify(ragService).search(message, 4);
        verify(ragService).answer(ragResult, "chat-2");
        verifyNoMoreInteractions(ragService);
        verifyNoInteractions(enterpriseApp);
    }

    @ParameterizedTest
    @ValueSource(strings = {"帮我创建办公用品申领工单", "请帮我整理一个办公用品申领服务工单", "我要投诉我的报销申请", "报销申请一直没人处理，请转人工"})
    void ticketRequestReturnsDraftWithoutRagOrAutomaticSubmission(String message) {
        EnterpriseApp.EmployeeTicket draft = new EnterpriseApp.EmployeeTicket(
                "TK-OFFICE-20261214-ABC123", "张三", "E001", "技术部", "办公用品申领",
                "办公用品申领工单", message, "P2", "NEED_MORE_INFO", "行政服务台", "1 个工作日内响应",
                List.of("物品名称", "数量", "用途"), List.of("数量"), List.of("核对物品和数量"), "2026-12-14T10:00:00");
        when(enterpriseApp.doChatWithReport(message, "chat-3")).thenReturn(draft);

        DigitalTeamService.DigitalTeamResponse response = service.process(message, "chat-3", 5);

        assertSame(draft, response.ticket());
        assertEquals(message.contains("转人工") ? "HUMAN_ESCALATION" : "SERVICE_TICKET", response.route().routeType());
        assertEquals("P2", response.route().priority());
        assertTrue(response.answer().contains("确认提交"));
        assertTrue(response.steps().stream().anyMatch(step -> step.code().equals("ticket")));
        assertFalse(response.steps().stream().anyMatch(step -> step.code().equals("knowledge")));
        assertFalse(response.steps().stream().anyMatch(step -> step.code().equals("tool")));
        verifyNoInteractions(ragService);
        verify(enterpriseApp).doChatWithReport(message, "chat-3");
        verifyNoMoreInteractions(enterpriseApp);
    }

    private EnhancedRagService.RagResult ragResult(String message) {
        return EnhancedRagService.RagResult.builder()
                .query(message)
                .rewrittenQuery("交通费报销 材料")
                .intentType(QueryRewriter.IntentType.POLICY_QUERY)
                .results(List.of(SearchResult.builder()
                        .content("报销政策片段")
                        .sourceFile("expense-reimbursement.md")
                        .sourceType("classpath")
                        .score(0.9)
                        .chunkIndex(0)
                        .highlight("报销政策片段")
                        .build()))
                .retrievalTimeMs(3)
                .searchStrategy("hybrid+rerank")
                .build();
    }
}
