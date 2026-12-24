package com.shixi.gateway;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.entity.LeaveBalanceEntity;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import com.shixi.business.service.EmployeeBusinessService;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.tool.EmployeeServiceTools;
import com.shixi.tool.KnowledgeBaseTools;
import com.shixi.tool.TimeTools;
import com.shixi.tool.ToolArgumentParser;
import com.shixi.tool.ToolOrchestrationService;
import com.shixi.tool.ToolResponseFormatter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 从自然语言到业务层，覆盖真实的策略、确认、参数解析和工具权限检查。 */
class GatewayBusinessFlowTest {

    private static final LocalDate START = LocalDate.of(2026, 5, 12);
    private static final String REASON = "由智能工具调用根据用户描述创建";
    private static final String EXPENSE_PURPOSE = "12月交通费";
    private final EmployeeBusinessService business = mock(EmployeeBusinessService.class);
    private final ToolAuditService audit = mock(ToolAuditService.class);
    private final TimeTools time = mock(TimeTools.class);
    private final KnowledgeBaseTools knowledge = mock(KnowledgeBaseTools.class);
    private final ToolIntentClassifier classifier = new ToolIntentClassifier();
    private final ToolArgumentParser parser = new ToolArgumentParser(time);
    private final AgentGatewayService gateway = new AgentGatewayService(
            new ToolPolicyService(new EmployeeTargetResolver(business), classifier),
            ConfirmationFixture.service(),
            new ToolOrchestrationService(time, new EmployeeServiceTools(business, audit), knowledge,
                    parser, new ToolResponseFormatter(business)),
            audit, classifier, parser, new ApplicationConversation(ConfirmationFixture.database(),
                    new com.fasterxml.jackson.databind.ObjectMapper(), parser));

    @BeforeEach
    void setUp() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(business.findEmployee("E001")).thenReturn(Optional.of(new EmployeeEntity(
                "E001", "张三", "技术部", "工程师", "zhangsan@example.com", null, START)));
    }

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {"我还有几天年假", "查一下我的假期", "查询员工E001的年假余额", "我年假还剩几天"})
    void employeeReadsTheirOwnLeaveWithoutConfirmation(String message) {
        when(business.findLeaveBalance("E001")).thenReturn(Optional.of(new LeaveBalanceEntity("E001", 8, 5, 10, 0)));

        var response = gateway.handle(message, "chat");

        assertEquals("getLeaveBalance", response.toolName());
        assertEquals(GatewayExecutionStatus.SUCCEEDED, response.executionStatus());
        assertTrue(response.content().contains("年假：8 天"));
        verifyNoInteractions(knowledge);
    }

    @ParameterizedTest
    @ValueSource(strings = {"帮员工 E001 申请交通费报销 80 元，说明：12月交通费", "帮员工 E001 报销80元12月交通费",
            "替员工E001报销12月交通费80元", "帮我报销12月交通费 80 元", "我想申请交通费报销 80 元，说明：12月交通费"})
    void reimbursementExecutesOnlyAfterConfirmation(String message) {
        when(business.applyReimbursement("E001", "TRANSPORT", 80.0, EXPENSE_PURPOSE, null))
                .thenReturn(new EmployeeBusinessService.ReimbursementResult(true, "已提交", "R123456789ABC"));

        var pending = gateway.handle(message, "chat");

        assertEquals("applyReimbursement", pending.toolName());
        assertEquals(GatewayExecutionStatus.PENDING_CONFIRMATION, pending.executionStatus());
        assertTrue(pending.content().contains(EXPENSE_PURPOSE));
        verify(business, never()).applyReimbursement(any(), any(), anyDouble(), any(), any());

        var confirmed = gateway.confirm(pending.confirmationToken(), "chat");

        assertEquals(pending.traceId(), confirmed.traceId());
        assertEquals(GatewayExecutionStatus.SUCCEEDED, confirmed.executionStatus());
        assertTrue(confirmed.content().contains("R123456789ABC"));
        verify(business).applyReimbursement("E001", "TRANSPORT", 80.0, EXPENSE_PURPOSE, null);
    }

    @Test
    void confirmedLeaveUsesTheChineseCalendarDateAndApprovedTarget() {
        CurrentUserContext.set(new CurrentUser("U003", "hr", "E003", "人事", "HR"));
        when(business.findEmployeeIdsByName("张三")).thenReturn(List.of("E001"));
        when(business.findLeaveBalance("E001")).thenReturn(Optional.of(new LeaveBalanceEntity("E001", 8, 5, 10, 0)));
        when(business.applyLeave("E001", "ANNUAL", START, START.plusDays(2), "陪家人就医"))
                .thenReturn(new EmployeeBusinessService.LeaveApplicationResult(true, "已提交", "L0009"));

        var pending = gateway.handle("帮张三申请2026年5月12日开始请3天年假，原因：陪家人就医", "chat");

        assertEquals("E001", pending.targetEmployeeId());
        assertEquals(GatewayExecutionStatus.PENDING_CONFIRMATION, pending.executionStatus());
        verify(business, never()).applyLeave(any(), any(), any(), any(), any());

        var confirmed = gateway.confirm(pending.confirmationToken(), "chat");

        assertEquals(GatewayExecutionStatus.SUCCEEDED, confirmed.executionStatus());
        assertTrue(confirmed.content().contains("2026-05-12 至 2026-05-14"));
        assertTrue(confirmed.content().contains("剩余年假：5 天"));
        verify(business).applyLeave("E001", "ANNUAL", START, START.plusDays(2), "陪家人就医");
    }

    @Test
    void relativeDateIsFrozenAtPreviewEvenIfConfirmationCrossesMidnight() {
        when(time.getCurrentDate()).thenReturn("2026-05-11", "2026-05-12");
        when(business.applyLeave("E001", "PERSONAL", START, START, REASON))
                .thenReturn(new EmployeeBusinessService.LeaveApplicationResult(true, "已提交", "L0009"));
        var pending = gateway.handle("我明天请 1 天事假", "chat");
        assertTrue(pending.content().contains("2026-05-12"));
        assertTrue(pending.content().contains("事假"));
        assertEquals(GatewayExecutionStatus.SUCCEEDED, gateway.confirm(pending.confirmationToken(), "chat").executionStatus());
        verify(time).getCurrentDate();
        verify(business).applyLeave("E001", "PERSONAL", START, START, REASON);
    }

    @Test
    void insufficientLeaveBalanceStopsBeforeSubmission() {
        when(business.findLeaveBalance("E001")).thenReturn(Optional.of(new LeaveBalanceEntity("E001", 1, 5, 10, 0)));
        var pending = gateway.handle("帮员工 E001 申请 2026-05-09 开始的 3 天年假", "chat");
        var response = gateway.confirm(pending.confirmationToken(), "chat");

        assertEquals(GatewayExecutionStatus.FAILED, response.executionStatus());
        assertTrue(response.content().contains("余额不足"));
        verify(business).findLeaveBalance("E001");
        verify(business, never()).applyLeave(any(), any(), any(), any(), any());
    }

    @Test
    void fillsAndCorrectsLeaveBeforeConfirmation() {
        when(time.getCurrentDate()).thenReturn("2026-05-11");
        assertNull(gateway.handle("我要请假", "multi").confirmationToken());
        assertNull(gateway.handle("明天", "multi").confirmationToken());
        assertNull(gateway.handle("两天", "multi").confirmationToken());
        assertNull(gateway.handle("改成三天", "multi").confirmationToken());
        var preview = gateway.handle("年假", "multi");
        assertTrue(preview.confirmationRequired());
        assertTrue(preview.content().contains("2026-05-14"));
        verify(business, never()).applyLeave(any(), any(), any(), any(), any());
    }

    @Test
    void fillsExpenseAndClearsIncompleteDraft() {
        gateway.handle("我要报销交通费", "multi");
        var missingPurpose = gateway.handle("80 元", "multi");
        assertFalse(missingPurpose.confirmationRequired());
        assertTrue(missingPurpose.content().contains("还差报销说明"));
        var preview = gateway.handle("12月交通费", "multi");
        assertTrue(preview.confirmationRequired());
        assertTrue(preview.content().contains("12月交通费"));
        gateway.handle("我要请假", "multi");
        assertTrue(gateway.handle("取消草稿", "multi").content().contains("已清除"));
    }

    @Test
    void missingExpensePurposeStopsBeforeConfirmation() {
        var response = gateway.handle("帮员工 E001 报销交通费 80 元", "chat");
        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        assertNull(response.confirmationToken());
        assertTrue(response.content().contains("还差报销说明"));
        verify(business, never()).applyReimbursement(any(), any(), anyDouble(), any(), any());
    }

    @Test
    void missingAmountStopsBeforeSubmission() {
        var response = gateway.handle("帮员工 E001 报销交通费", "chat");
        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        assertNull(response.confirmationToken());
        assertTrue(response.content().contains("缺少有效金额"));
        verify(business, never()).applyReimbursement(any(), any(), anyDouble(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"查看我提交的80元交通费报销申请", "查查我明天请1天年假的申请", "我的80元报销申请历史记录",
            "帮我查我的报销申请", "查我的请假申请"})
    void lookupWithoutIdAsksForTheNumber(String message) {
        var response = gateway.handle(message, "chat");

        assertEquals("getApplicationStatus", response.toolName());
        assertTrue(response.content().contains("申请编号"));
        assertFalse(response.confirmationRequired());
        verifyNoInteractions(business, time, knowledge);
    }

    @ParameterizedTest
    @ValueSource(strings = {"取消我明天请1天年假的申请", "撤回R0008的报销申请", "不要帮员工 E001 报销80元交通费",
            "我不想申请80元交通费报销", "别帮我提交明天请假1天的申请", "我明天不请1天年假了", "取消员工 E001 的80元交通费报销申请"})
    void withdrawalAndNegationDoNotCreateNewApplications(String message) {
        var response = gateway.handle(message, "chat");

        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        assertTrue(response.content().contains("未提交新申请"));
        assertNull(response.confirmationToken());
        verifyNoInteractions(business, time, knowledge);
    }

    @ParameterizedTest
    @ValueSource(strings = {"帮我创建办公用品申领工单", "我要投诉我的报销申请", "报销申请一直没人处理，请转人工"})
    void routesServiceRequestsToTheTicketPage(String message) {
        var response = gateway.handle(message, "chat");

        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        assertTrue(response.content().contains("服务工单"));
        assertNull(response.confirmationToken());
        verifyNoInteractions(business, time, knowledge);
    }

    @ParameterizedTest
    @ValueSource(strings = {"交通费报销需要哪些材料？", "帮我申请交通费报销80元需要哪些材料？", "如何提交投诉工单？",
            "请问我明天请假1天需要提前申请？", "我申请交通费80元能报销么？", "如何取消报销申请？"})
    void policyRequestsOnlyReadKnowledge(String message) {
        when(knowledge.answerKnowledgeBase(message, 0)).thenReturn(new KnowledgeBaseTools.KnowledgeAnswer(
                "制度答复", message, "hybrid", 5L, List.of()));

        var response = gateway.handle(message, "chat");

        assertEquals("KNOWLEDGE", response.responseType());
        assertNull(response.confirmationToken());
        verify(knowledge).answerKnowledgeBase(message, 0);
        verifyNoInteractions(business, time);
    }

    @ParameterizedTest
    @ValueSource(strings = {"L0008", "LABCDEF012345"})
    void looksUpLegacyAndCurrentLeaveIds(String id) {
        when(business.findLeaveApplication(id)).thenReturn(Optional.of(new LeaveApplicationEntity(
                id, "E001", "ANNUAL", START, START, 1, "年假", "PENDING", START, null, null, null)));

        var response = gateway.handle("请问请假申请" + id + "的状态是什么？", "chat");

        assertEquals("getApplicationStatus", response.toolName());
        assertTrue(response.content().contains(id));
        verify(business).findLeaveApplication(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"R0001", "R123456789ABC"})
    void looksUpLegacyAndCurrentReimbursementIds(String id) {
        when(business.findReimbursementApplication(id)).thenReturn(Optional.of(expense(id, "E001")));

        var response = gateway.handle("查询报销单" + id + "进度", "chat");

        assertEquals("getApplicationStatus", response.toolName());
        assertTrue(response.content().contains(id));
        verify(business).findReimbursementApplication(id);
    }

    @Test
    void actualOwnerIsCheckedForAnApplicationLookup() {
        String id = "R123456789ABC";
        when(business.findReimbursementApplication(id)).thenReturn(Optional.of(expense(id, "E002")));

        var response = gateway.handle("查一下" + id + "的进度", "chat");

        assertEquals("DENY", response.decision());
        assertEquals(GatewayExecutionStatus.NOT_EXECUTED, response.executionStatus());
        verify(audit).recordGateway(eq(response.traceId()), eq("TOOL_LAYER_DENY"), eq("DENY"), any(),
                eq("NOT_EXECUTED"), any(), any(), any(), any(), any(), any(), any(), eq(false));
    }

    private ReimbursementApplicationEntity expense(String id, String employeeId) {
        return new ReimbursementApplicationEntity(id, employeeId, "TRANSPORT", BigDecimal.valueOf(80),
                "交通费", null, "PENDING", START, null, null, null);
    }
}
