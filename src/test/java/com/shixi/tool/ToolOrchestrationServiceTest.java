package com.shixi.tool;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.service.EmployeeBusinessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 编排层的契约：只执行策略层批准的那一个工具，参数不足时追问而不是猜。
 */
class ToolOrchestrationServiceTest {

    private final TimeTools timeTools = mock(TimeTools.class);
    private final EmployeeServiceTools employeeServiceTools = mock(EmployeeServiceTools.class);
    private final KnowledgeBaseTools knowledgeBaseTools = mock(KnowledgeBaseTools.class);
    private final EmployeeBusinessService employeeBusinessService = mock(EmployeeBusinessService.class);
    private final ToolOrchestrationService service = new ToolOrchestrationService(
            timeTools,
            employeeServiceTools,
            knowledgeBaseTools,
            new ToolArgumentParser(timeTools),
            new ToolResponseFormatter(employeeBusinessService)
    );

    @BeforeEach
    void setUp() {
        when(employeeBusinessService.findEmployee("E001")).thenReturn(Optional.of(new EmployeeEntity(
                "E001", "张三", "技术部", "工程师", "zhangsan@example.com", "13800000000", LocalDate.of(2024, 1, 1))));
    }

    @Test
    void executesOnlyTheApprovedToolEvenWhenMessageMentionsOthers() {
        when(employeeServiceTools.applyReimbursement("E001", "TRANSPORT", 80.0,
                "加班打车", null))
                .thenReturn(new EmployeeServiceTools.ReimbursementResult(true, "报销申请已提交", "R0008"));

        Optional<ToolOrchestrationService.ToolExecutionResult> result = service.executeApprovedTool(
                "applyReimbursement",
                "查一下我的假期余额并申请交通费报销 80 元，说明：加班打车",
                "E001"
        );

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("R0008"));
        // 消息里提到了假期余额，但策略只批准了报销工具，余额工具不能被顺手调用
        verify(employeeServiceTools, never()).getLeaveBalance("E001");
    }

    @Test
    void rejectsToolNameOutsideTheRegisteredCatalog() {
        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("deleteAllEmployees", "帮我执行一个未注册的神秘操作", "E001");

        assertTrue(result.isEmpty());
        verifyNoInteractions(employeeServiceTools);
    }

    @Test
    void returnsEmptyWhenPolicyDidNotResolveTargetEmployee() {
        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("getLeaveBalance", "查一下假期余额", null);

        assertTrue(result.isEmpty());
        verifyNoInteractions(employeeServiceTools);
    }

    @Test
    void rendersLeaveBalanceWithEmployeeName() {
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 15, 10, 5, 3));

        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("getLeaveBalance", "查一下我的假期余额", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("getLeaveBalance"));
        assertTrue(result.get().content().contains("张三（E001）"));
        assertTrue(result.get().content().contains("年假：15 天"));
    }

    @Test
    void asksForStartDateInsteadOfSubmittingLeave() {
        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyLeave", "给我请 3 天", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("还差开始日期"));
        // 追问不是执行成功：网关据此把 executionStatus 记成 FAILED
        assertFalse(result.get().fulfilled());
        verify(employeeServiceTools, never())
                .applyLeave(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void asksForDaysInsteadOfSubmittingLeave() {
        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyLeave", "我想从 2026-05-12 开始请年假", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("还差请假天数"));
        assertFalse(result.get().fulfilled());
        verify(employeeServiceTools, never())
                .applyLeave(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void asksForLeaveTypeInsteadOfSilentlyDeductingAnnualLeave() {
        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyLeave", "我想从 2026-05-12 开始请 3 天假", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("还差假期类型"));
        assertFalse(result.get().fulfilled());
        // 类型没说就不能猜成年假，否则会扣错余额池
        verify(employeeServiceTools, never()).getLeaveBalance("E001");
        verify(employeeServiceTools, never())
                .applyLeave(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void checksLeaveBalanceBeforeSubmitting() {
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 8, 5, 10, 0));
        when(employeeServiceTools.applyLeave("E001", "ANNUAL", "2026-05-12", "2026-05-14",
                "由智能工具调用根据用户描述创建"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationResult(true, "请假申请已提交", "L0008"));

        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyLeave", "我想从 2026-05-12 开始请 3 天年假", "E001");

        assertTrue(result.isPresent());
        String content = result.get().content();
        assertTrue(content.contains("getLeaveBalance"));
        assertTrue(content.contains("applyLeave"));
        assertTrue(content.contains("L0008"));
        assertTrue(content.contains("剩余年假：5 天"));
        assertTrue(result.get().fulfilled());
    }

    @Test
    void personalLeaveNeedsNoBalanceAndReportsNoFictitiousRemainingDays() {
        when(employeeServiceTools.applyLeave("E001", "PERSONAL", "2026-05-12", "2026-05-12",
                "由智能工具调用根据用户描述创建"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationResult(true, "请假申请已提交", "L0011"));

        var result = service.executeApprovedTool("applyLeave", "我从2026-05-12开始请1天事假", "E001").orElseThrow();

        assertTrue(result.fulfilled());
        assertTrue(result.content().contains("事假不扣减假期余额"));
        assertFalse(result.content().contains("剩余"));
        assertFalse(result.content().contains("getLeaveBalance"));
        verify(employeeServiceTools, never()).getLeaveBalance("E001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-02-30", "2026年2月30日"})
    void invalidCalendarDatesDoNotBecomeLeaveApplications(String invalidDate) {
        var result = service.executeApprovedTool("applyLeave", "我从" + invalidDate + "开始请1天年假", "E001").orElseThrow();

        assertFalse(result.fulfilled());
        assertTrue(result.content().contains("日期或天数无效"));
        verifyNoInteractions(employeeServiceTools);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.5 天", "-2天", "负一天", "1天半", "一天半", "0 天", "1天或2天", "99999999999天"})
    void invalidDurationNeverSubmitsATrailingDigit(String duration) {
        var result = service.executeApprovedTool("applyLeave", "我从2026-05-12开始请" + duration + "年假", "E001").orElseThrow();

        assertFalse(result.fulfilled());
        assertTrue(result.content().contains("天数"));
        verifyNoInteractions(employeeServiceTools);
    }

    @Test
    void refusesLeaveWhenBalanceIsNotEnough() {
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 1, 5, 10, 0));

        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyLeave", "我想从 2026-05-12 开始请 3 天年假", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("余额不足"));
        assertFalse(result.get().fulfilled());
        verify(employeeServiceTools, never())
                .applyLeave(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void resolvesRelativeDateThroughTimeTool() {
        when(timeTools.getCurrentDate()).thenReturn("2026-05-08");
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 8, 5, 10, 0));
        when(employeeServiceTools.applyLeave("E001", "ANNUAL", "2026-05-09", "2026-05-09",
                "由智能工具调用根据用户描述创建"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationResult(true, "请假申请已提交", "L0010"));

        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyLeave", "我明天请 1 天年假", "E001");

        assertTrue(result.isPresent());
        String content = result.get().content();
        assertTrue(content.contains("getCurrentDate"));
        assertTrue(content.contains("L0010"));
        assertTrue(content.contains("2026-05-09 至 2026-05-09"));
    }

    @Test
    void asksForAmountWhenReimbursementLacksMoney() {
        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyReimbursement", "帮我申请交通费报销", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("缺少有效金额"));
        assertFalse(result.get().fulfilled());
        verify(employeeServiceTools, never())
                .applyReimbursement(anyString(), anyString(), anyDouble(), anyString(), nullable(String.class));
    }

    @Test
    void asksForExpensePurposeInsteadOfUsingFixedDescription() {
        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("applyReimbursement", "帮我申请交通费报销 80 元", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("还差报销说明"));
        assertFalse(result.get().fulfilled());
        verify(employeeServiceTools, never())
                .applyReimbursement(anyString(), anyString(), anyDouble(), anyString(), nullable(String.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-80元", "负 80 元", "- 80元", "0元", "1,23元", "8.123元", "50元和80元"})
    void invalidOrAmbiguousAmountsNeverCreateAnExpense(String amount) {
        var result = service.executeApprovedTool("applyReimbursement", "帮员工 E001 报销交通费" + amount, "E001").orElseThrow();

        assertFalse(result.fulfilled());
        assertTrue(result.content().contains("缺少有效金额"));
        verifyNoInteractions(employeeServiceTools);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1,234.56 元", "1，234.56元", "1234.56元"})
    void groupedExpenseAmountsKeepAllDigits(String amount) {
        when(employeeServiceTools.applyReimbursement("E001", "TRANSPORT", 1234.56, "12月交通费", null))
                .thenReturn(new EmployeeServiceTools.ReimbursementResult(true, "报销申请已提交", "R0001"));

        var result = service.executeApprovedTool("applyReimbursement", "帮员工 E001 报销12月交通费" + amount, "E001").orElseThrow();

        assertTrue(result.fulfilled());
        assertTrue(result.content().contains("R0001"));
        assertTrue(result.content().contains("1234.56"));
    }

    @Test
    void rendersApplicationStatusWithEmployeeName() {
        when(employeeServiceTools.getLeaveApplicationStatus("L0001"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationStatus(
                        "L0001", "E001", "ANNUAL", "2026-05-12", "2026-05-14", 3,
                        "个人安排", "PENDING", "2026-05-01", null, null, null));

        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("getApplicationStatus", "查询 L0001 申请状态", "E001");

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("员工：张三（E001）"));
    }

    @Test
    void answersTimeQuestionWithoutCallingTheModel() {
        when(timeTools.getCurrentDate()).thenReturn("2026-05-06");
        when(timeTools.getCurrentDateTime()).thenReturn("2026-05-06 15:30:00");
        when(timeTools.getDayOfWeek("2026-05-06")).thenReturn("星期三");
        when(timeTools.calculateWorkDaysBetween("2026-05-06", "2026-05-31")).thenReturn(18);

        Optional<ToolOrchestrationService.ToolExecutionResult> result =
                service.executeApprovedTool("timeTools", "今天是星期几，到月底还有多少工作日", null);

        assertTrue(result.isPresent());
        assertTrue(result.get().content().contains("2026-05-06 15:30:00"));
        assertTrue(result.get().content().contains("18 个工作日"));
    }

    @Test
    void knowledgeQueryCarriesCitationsAndStrategy() {
        when(knowledgeBaseTools.answerKnowledgeBase("怎么请病假", 0))
                .thenReturn(new KnowledgeBaseTools.KnowledgeAnswer(
                        "病假需要提交证明。",
                        "病假 申请 流程",
                        "hybrid+rerank",
                        42L,
                        List.of(new KnowledgeBaseTools.DocumentInfo(
                                "hr-leave-rules.md", "全文", "病假需提交医院证明", 0.91, "markdown", 7))
                ));

        ToolOrchestrationService.ToolExecutionResult result = service.executeKnowledgeQuery("怎么请病假");

        assertEquals("searchKnowledgeBase", result.toolName());
        assertEquals("病假需要提交证明。", result.content());
        assertEquals("hybrid+rerank", result.searchStrategy());
        assertEquals(1, result.citations().size());
        assertEquals("hr-leave-rules.md", result.citations().get(0).sourceFile());
        assertEquals(7, result.citations().getFirst().chunkIndex());
        assertEquals("全文", result.citations().getFirst().content());
        verifyNoInteractions(employeeServiceTools);
    }

    @Test
    void knowledgeQueryFallsBackWhenModelReturnsNothing() {
        when(knowledgeBaseTools.answerKnowledgeBase("公司有没有健身房", 0))
                .thenReturn(new KnowledgeBaseTools.KnowledgeAnswer("  ", "健身房", "hybrid", 10L, List.of()));

        ToolOrchestrationService.ToolExecutionResult result = service.executeKnowledgeQuery("公司有没有健身房");

        assertTrue(result.content().contains("暂未生成可用回答"));
        assertTrue(result.citations().isEmpty());
    }

    @Test
    void blankArgumentsNeverReachTheBusinessTools() {
        assertFalse(service.executeApprovedTool("getLeaveBalance", "  ", "E001").isPresent());
        assertFalse(service.executeApprovedTool("  ", "查一下余额", "E001").isPresent());
        verifyNoInteractions(employeeServiceTools);
    }
}
