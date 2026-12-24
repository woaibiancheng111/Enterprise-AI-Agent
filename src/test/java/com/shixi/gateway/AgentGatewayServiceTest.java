package com.shixi.gateway;

import com.shixi.tool.ToolOrchestrationService;
import com.shixi.tool.ToolArgumentParser;
import com.shixi.tool.TimeTools;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import com.shixi.security.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AgentGatewayServiceTest {

    private static final CurrentUser USER =
            new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");

    private final ToolPolicyService policyService = mock(ToolPolicyService.class);
    private final ToolConfirmationService confirmationService = ConfirmationFixture.service();
    private final ToolOrchestrationService orchestrationService = mock(ToolOrchestrationService.class);
    private final ToolAuditService auditService = mock(ToolAuditService.class);
    private final AgentGatewayService gatewayService = new AgentGatewayService(
            policyService,
            confirmationService,
            orchestrationService,
            auditService,
            new ToolIntentClassifier(),
            new ToolArgumentParser(mock(TimeTools.class)), mock(ApplicationConversation.class)
    );

    @BeforeEach
    void setUp() {
        CurrentUserContext.set(USER);
    }

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void deniedRequestNeverReachesToolExecutor() {
        ToolAccessDecision denied = new ToolAccessDecision(
                ToolAccessDecision.Decision.DENY,
                ToolRiskLevel.MEDIUM,
                "unknownTool",
                "E001",
                "张三",
                "默认拒绝"
        );
        when(policyService.evaluate(USER, "执行未知操作")).thenReturn(denied);

        AgentGatewayService.GatewayToolResponse response = gatewayService.handle("执行未知操作", "chat-1");

        assertFalse(response.success());
        assertEquals("DENY", response.decision());
        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        assertFalse(response.traceId().isBlank());
        verifyNoInteractions(orchestrationService);
    }

    @Test
    void allowedReadReportsRealExecutionStatus() {
        ToolAccessDecision allowed = new ToolAccessDecision(
                ToolAccessDecision.Decision.ALLOW,
                ToolRiskLevel.LOW,
                "getLeaveBalance",
                "E001",
                "张三",
                "允许本人查询"
        );
        when(policyService.evaluate(USER, "查一下我的假期余额")).thenReturn(allowed);
        when(orchestrationService.executeApprovedTool("getLeaveBalance", "查一下我的假期余额", "E001"))
                .thenReturn(Optional.of(ToolOrchestrationService.ToolExecutionResult.text(
                        "getLeaveBalance", "余额 8 天")));

        AgentGatewayService.GatewayToolResponse response =
                gatewayService.handle("查一下我的假期余额", "chat-1");

        assertTrue(response.success());
        assertEquals("ALLOW", response.decision());
        assertEquals(GatewayExecutionStatus.SUCCEEDED, response.executionStatus());
        assertEquals("余额 8 天", response.content());
        assertEquals("张三", response.targetEmployeeName());
        verify(orchestrationService).executeApprovedTool(
                "getLeaveBalance", "查一下我的假期余额", "E001");
    }

    @Test
    void knowledgeSearchReturnsGroundingMetadata() {
        String message = "请按制度说明年假申请流程";
        ToolOrchestrationService.ToolCitation citation =
                new ToolOrchestrationService.ToolCitation(
                        "hr-leave-rules.md", "classpath", 0.91, "年假应提前申请", 2, "年假应提前申请。");
        ToolOrchestrationService.ToolExecutionResult result =
                new ToolOrchestrationService.ToolExecutionResult(
                        "searchKnowledgeBase",
                        "年假需要提前申请。",
                        List.of(citation),
                        "年假 申请 流程",
                        "hybrid+rerank",
                        24L,
                        true
                );
        when(orchestrationService.executeKnowledgeQuery(message)).thenReturn(result);

        AgentGatewayService.GatewayToolResponse response = gatewayService.handle(message, "chat-1");

        assertTrue(response.success());
        assertEquals("KNOWLEDGE", response.responseType());
        assertNull(response.toolName());
        assertEquals("hybrid+rerank", response.searchStrategy());
        assertEquals("年假 申请 流程", response.rewrittenQuery());
        assertEquals(1, response.citations().size());
        verifyNoInteractions(policyService);
    }

    @Test
    void confirmationKeepsTraceAndCanOnlyExecuteOnce() {
        ToolAccessDecision confirmable = confirmableDecision();
        String message = "我想申请交通费报销 80 元，说明：12月交通费";
        when(policyService.evaluate(USER, message)).thenReturn(confirmable);
        var draft = new ToolArgumentParser.Reimbursement("TRANSPORT", 80.0, "12月交通费");
        when(orchestrationService.executeApplication("applyReimbursement", draft, "E001"))
                .thenReturn(ToolOrchestrationService.ToolExecutionResult.text("applyReimbursement", "报销已提交"));

        AgentGatewayService.GatewayToolResponse pending = gatewayService.handle(message, "chat-1");
        AgentGatewayService.GatewayToolResponse confirmed =
                gatewayService.confirm(pending.confirmationToken(), "chat-1");

        assertEquals(GatewayExecutionStatus.PENDING_CONFIRMATION, pending.executionStatus());
        assertEquals(pending.traceId(), confirmed.traceId());
        assertEquals(GatewayExecutionStatus.SUCCEEDED, confirmed.executionStatus());
        assertThrows(IllegalArgumentException.class,
                () -> gatewayService.confirm(pending.confirmationToken(), "chat-1"));
        verify(orchestrationService).executeApplication("applyReimbursement", draft, "E001");
    }

    @Test
    void changedPolicyIsRecheckedBeforeExecution() {
        ToolAccessDecision confirmable = confirmableDecision();
        ToolAccessDecision denied = new ToolAccessDecision(
                ToolAccessDecision.Decision.DENY,
                ToolRiskLevel.HIGH,
                "applyReimbursement",
                "E001",
                "张三",
                "权限已变化"
        );
        String message = "我想申请交通费报销 80 元，说明：12月交通费";
        when(policyService.evaluate(USER, message)).thenReturn(confirmable, denied);

        AgentGatewayService.GatewayToolResponse pending = gatewayService.handle(message, "chat-1");
        AgentGatewayService.GatewayToolResponse response =
                gatewayService.confirm(pending.confirmationToken(), "chat-1");

        assertEquals("DENY", response.decision());
        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        verifyNoInteractions(orchestrationService);
    }

    @Test
    void cancellationKeepsTraceAndPermanentlyInvalidatesToken() {
        ToolAccessDecision confirmable = confirmableDecision();
        String message = "我想申请交通费报销 80 元，说明：12月交通费";
        when(policyService.evaluate(USER, message)).thenReturn(confirmable);

        AgentGatewayService.GatewayToolResponse pending = gatewayService.handle(message, "chat-1");
        AgentGatewayService.GatewayToolResponse cancelled =
                gatewayService.cancel(pending.confirmationToken(), "chat-1");

        assertFalse(cancelled.success());
        assertEquals(pending.traceId(), cancelled.traceId());
        assertEquals("NEED_CONFIRMATION", cancelled.decision());
        assertEquals(GatewayExecutionStatus.CANCELLED, cancelled.executionStatus());
        assertFalse(cancelled.confirmationRequired());
        assertEquals("操作已取消，业务工具未执行。", cancelled.content());
        assertThrows(IllegalArgumentException.class,
                () -> gatewayService.confirm(pending.confirmationToken(), "chat-1"));
        verifyNoInteractions(orchestrationService);
    }

    @Test
    void unfulfilledToolIsNotReportedAsSuccess() {
        ToolAccessDecision allowed = new ToolAccessDecision(
                ToolAccessDecision.Decision.ALLOW,
                ToolRiskLevel.HIGH,
                "applyLeave",
                "E001",
                "张三",
                "允许本人申请"
        );
        when(policyService.evaluate(USER, "我要请假")).thenReturn(allowed);
        when(orchestrationService.executeApprovedTool("applyLeave", "我要请假", "E001"))
                .thenReturn(Optional.of(ToolOrchestrationService.ToolExecutionResult.unfulfilled(
                        "applyLeave", "已识别到请假申请，还差开始日期。")));

        AgentGatewayService.GatewayToolResponse response = gatewayService.handle("我要请假", "chat-1");

        // 追问文案照旧展示给用户，但状态不能骗人
        assertFalse(response.success());
        assertEquals(GatewayExecutionStatus.FAILED, response.executionStatus());
        assertTrue(response.content().contains("还差开始日期"));
        verify(auditService).recordGateway(
                any(), eq("POLICY_DECISION"), any(), any(), eq("FAILED"),
                any(), any(), any(), any(), any(), any(), any(), eq(false));
    }

    @Test
    void resultFromAToolOtherThanTheApprovedOneIsDiscarded() {
        ToolAccessDecision allowed = new ToolAccessDecision(
                ToolAccessDecision.Decision.ALLOW,
                ToolRiskLevel.LOW,
                "getLeaveBalance",
                "E001",
                "张三",
                "允许本人查询"
        );
        when(policyService.evaluate(USER, "查一下我的假期余额")).thenReturn(allowed);
        // 编排层返回了另一个工具的结果——批准工具强绑定要求这个结果被丢弃
        when(orchestrationService.executeApprovedTool("getLeaveBalance", "查一下我的假期余额", "E001"))
                .thenReturn(Optional.of(ToolOrchestrationService.ToolExecutionResult.text(
                        "getEmployeeInfo", "张三的基本信息")));

        AgentGatewayService.GatewayToolResponse response =
                gatewayService.handle("查一下我的假期余额", "chat-1");

        assertFalse(response.success());
        assertEquals(GatewayExecutionStatus.FAILED, response.executionStatus());
        assertFalse(response.content().contains("张三的基本信息"));
    }

    @Test
    void toolLayerDenialIsAuditedInsteadOfEscapingAs403() {
        ToolAccessDecision allowed = new ToolAccessDecision(
                ToolAccessDecision.Decision.ALLOW,
                ToolRiskLevel.LOW,
                "getApplicationStatus",
                null,
                null,
                "申请单查询由工具层做行级校验"
        );
        when(policyService.evaluate(USER, "查一下 L0001 的状态")).thenReturn(allowed);
        when(orchestrationService.executeApprovedTool("getApplicationStatus", "查一下 L0001 的状态", null))
                .thenThrow(new ForbiddenException("当前账号无权访问员工 E002 的数据"));

        AgentGatewayService.GatewayToolResponse response =
                gatewayService.handle("查一下 L0001 的状态", "chat-1");

        assertFalse(response.success());
        assertEquals("DENY", response.decision());
        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        assertTrue(response.reason().contains("工具层数据范围校验拒绝"));
        verify(auditService).recordGateway(
                any(), eq("TOOL_LAYER_DENY"), eq("DENY"), any(), eq("NOT_EXECUTED"),
                any(), any(), any(), any(), any(), any(), any(), eq(false));
    }

    @Test
    void toolLayerAuditSharesTheSameTraceIdAsTheGatewayRow() {
        ToolAccessDecision allowed = new ToolAccessDecision(
                ToolAccessDecision.Decision.ALLOW,
                ToolRiskLevel.LOW,
                "getLeaveBalance",
                "E001",
                "张三",
                "允许本人查询"
        );
        when(policyService.evaluate(USER, "查一下我的假期余额")).thenReturn(allowed);
        AtomicReference<String> traceIdSeenByToolLayer = new AtomicReference<>();
        when(orchestrationService.executeApprovedTool("getLeaveBalance", "查一下我的假期余额", "E001"))
                .thenAnswer(invocation -> {
                    traceIdSeenByToolLayer.set(TraceContext.get().orElse(null));
                    return Optional.of(ToolOrchestrationService.ToolExecutionResult.text(
                            "getLeaveBalance", "余额 8 天"));
                });

        AgentGatewayService.GatewayToolResponse response =
                gatewayService.handle("查一下我的假期余额", "chat-1");

        assertEquals(response.traceId(), traceIdSeenByToolLayer.get());
        // 请求结束后必须清理，否则线程池复用会把 traceId 串给下一次请求
        assertTrue(TraceContext.get().isEmpty());
    }

    @Test
    void blankMessageIsRejectedBeforePolicyEvaluation() {
        assertThrows(IllegalArgumentException.class, () -> gatewayService.handle("  ", "chat-1"));
    }

    private ToolAccessDecision confirmableDecision() {
        return new ToolAccessDecision(
                ToolAccessDecision.Decision.NEED_CONFIRMATION,
                ToolRiskLevel.HIGH,
                "applyReimbursement",
                "E001",
                "张三",
                "写操作需要确认"
        );
    }
}
