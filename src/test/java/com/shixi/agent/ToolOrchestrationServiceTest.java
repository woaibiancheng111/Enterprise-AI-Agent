package com.shixi.agent;

import com.shixi.mcp.EmployeeServiceTools;
import com.shixi.mcp.KnowledgeBaseTools;
import com.shixi.mcp.TimeTools;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ToolOrchestrationServiceTest {

    private final TimeTools timeTools = mock(TimeTools.class);
    private final EmployeeServiceTools employeeServiceTools = mock(EmployeeServiceTools.class);
    private final KnowledgeBaseTools knowledgeBaseTools = mock(KnowledgeBaseTools.class);
    private final ToolOrchestrationService service =
            new ToolOrchestrationService(timeTools, employeeServiceTools, knowledgeBaseTools);

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void handlesLeaveBalanceWithDeterministicToolPath() {
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 8, 5, 10, 0));

        Optional<String> answer = service.tryHandle("查询员工 E001 的年假余额");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("getLeaveBalance"));
        assertTrue(answer.get().contains("年假：8 天"));
    }

    @Test
    void resolvesCurrentEmployeeForSelfServiceLeaveBalance() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 15, 10, 5, 3));

        Optional<String> answer = service.tryHandle("查一下我的假期");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("员工 `E001`"));
        assertTrue(answer.get().contains("年假：15 天"));
    }

    @Test
    void resolvesEmployeeNameForManagerToolRequest() {
        when(employeeServiceTools.findEmployeeIdsByName("张三")).thenReturn(List.of("E001"));
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 15, 10, 5, 3));

        Optional<String> answer = service.tryHandle("帮我查询张三的假期余额");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("getLeaveBalance"));
        assertTrue(answer.get().contains("员工 `E001`"));
    }

    @Test
    void asksForStartDateBeforeSubmittingSelfServiceLeave() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));

        Optional<String> answer = service.tryHandleBusinessOperation("给我请3天");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("还差开始日期"));
        verify(employeeServiceTools, never()).applyLeave(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString()
        );
    }

    @Test
    void checksBalanceBeforeSubmittingSelfServiceLeave() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 8, 5, 10, 0));
        when(employeeServiceTools.applyLeave("E001", "ANNUAL", "2026-05-12", "2026-05-14", "由智能工具调用根据用户描述创建"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationResult(true, "请假申请已提交", "L0008"));

        Optional<String> answer = service.tryHandleBusinessOperation("我想从 2026-05-12 开始请 3 天年假");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("getLeaveBalance"));
        assertTrue(answer.get().contains("applyLeave"));
        assertTrue(answer.get().contains("L0008"));
        assertTrue(answer.get().contains("剩余年假：5 天"));
    }

    @Test
    void personalLeaveNeedsNoBalanceAndReportsNoFictitiousRemainingDays() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(employeeServiceTools.applyLeave("E001", "PERSONAL", "2026-05-12", "2026-05-12", "由智能工具调用根据用户描述创建"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationResult(true, "请假申请已提交", "L0011"));

        String answer = service.tryHandleBusinessOperation("我从2026-05-12开始请1天事假").orElseThrow();

        assertTrue(answer.contains("事假不扣减假期余额"));
        assertFalse(answer.contains("剩余"));
        assertFalse(answer.contains("getLeaveBalance"));
        verify(employeeServiceTools, never()).getLeaveBalance("E001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-02-30", "2026年2月30日"})
    void invalidCalendarDatesDoNotBecomeLeaveApplications(String invalidDate) {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));

        String answer = service.tryHandleBusinessOperation("我从" + invalidDate + "开始请1天年假").orElseThrow();

        assertTrue(answer.contains("日期或天数无效"));
        verifyNoInteractions(employeeServiceTools);
    }

    @Test
    void submitsNaturalTomorrowLeaveWithoutExtraDateInput() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(timeTools.getCurrentDate()).thenReturn("2026-05-08");
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 8, 5, 10, 0));
        when(employeeServiceTools.applyLeave("E001", "ANNUAL", "2026-05-09", "2026-05-09", "由智能工具调用根据用户描述创建"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationResult(true, "请假申请已提交", "L0010"));

        Optional<String> answer = service.tryHandleBusinessOperation("我明天请 1 天年假");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("getCurrentDate"));
        assertTrue(answer.get().contains("L0010"));
        assertTrue(answer.get().contains("2026-05-09 至 2026-05-09"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.5 天", "-2天", "1天半", "一天半", "0 天"})
    void invalidDurationNeverSubmitsATrailingDigit(String duration) {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));

        String answer = service.tryHandleBusinessOperation("我从2026-05-12开始请" + duration + "年假").orElseThrow();

        assertTrue(answer.contains("天数"));
        verifyNoInteractions(employeeServiceTools);
    }

    @Test
    void parsesChineseDateBeforeSubmittingLeave() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(employeeServiceTools.getLeaveBalance("E001"))
                .thenReturn(new EmployeeServiceTools.LeaveBalanceInfo("E001", 8, 5, 10, 0));
        when(employeeServiceTools.applyLeave("E001", "ANNUAL", "2026-05-12", "2026-05-14", "由智能工具调用根据用户描述创建"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationResult(true, "请假申请已提交", "L0009"));

        Optional<String> answer = service.tryHandleBusinessOperation("我想从2026年5月12日开始请3天年假");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("L0009"));
        assertTrue(answer.get().contains("2026-05-12 至 2026-05-14"));
    }

    @Test
    void asksForAmountWhenReimbursementIntentLacksMoney() {
        Optional<String> answer = service.tryHandle("帮员工 E001 申请交通费报销");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("缺少有效金额"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-80元", "负 80 元", "- 80元", "0元", "1,23元", "8.123元", "50元和80元"})
    void invalidOrAmbiguousAmountsNeverCreateAnExpense(String amount) {
        String answer = service.tryHandle("帮员工 E001 报销交通费" + amount).orElseThrow();

        assertTrue(answer.contains("缺少有效金额"));
        verifyNoInteractions(employeeServiceTools);
    }

    @ParameterizedTest
    @ValueSource(strings = {"1,234.56 元", "1，234.56元", "1234.56元"})
    void groupedExpenseAmountsKeepAllDigits(String amount) {
        when(employeeServiceTools.applyReimbursement("E001", "TRANSPORT", 1234.56, "由智能工具调用根据用户描述创建", null))
                .thenReturn(new EmployeeServiceTools.ReimbursementResult(true, "报销申请已提交", "R0001"));

        String answer = service.tryHandle("帮员工 E001 报销交通费" + amount).orElseThrow();

        assertTrue(answer.contains("R0001"));
        assertTrue(answer.contains("1234.56"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"帮员工 E001 申请交通费报销 80 元", "帮员工 E001 报销80元交通费", "替员工E001报销交通费80元"})
    void handlesReimbursementWhenAmountIsPresent(String message) {
        when(employeeServiceTools.applyReimbursement("E001", "TRANSPORT", 80.0, "由智能工具调用根据用户描述创建", null))
                .thenReturn(new EmployeeServiceTools.ReimbursementResult(true, "报销申请已提交", "R0001"));

        Optional<String> answer = service.tryHandle(message);

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("applyReimbursement"));
        assertTrue(answer.get().contains("R0001"));
        verify(employeeServiceTools).applyReimbursement("E001", "TRANSPORT", 80.0, "由智能工具调用根据用户描述创建", null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"查看我提交的80元交通费报销申请", "查查我明天请1天年假的申请", "我的80元报销申请历史记录"})
    void applicationLookupWithoutIdAsksForTheNumber(String message) {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));

        assertTrue(service.tryHandleBusinessOperation(message).orElseThrow().contains("申请编号"));

        verifyNoInteractions(employeeServiceTools, timeTools, knowledgeBaseTools);
    }

    @ParameterizedTest
    @ValueSource(strings = {"取消我明天请1天年假的申请", "撤回R0008的报销申请", "不要帮员工 E001 报销80元交通费",
            "我不想申请80元交通费报销", "别帮我提交明天请假1天的申请", "我明天不请1天年假了"})
    void cancellationAndNegationDoNotCreateNewApplications(String message) {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));

        assertTrue(service.tryHandleBusinessOperation(message).orElseThrow().contains("未提交新申请"));

        verifyNoInteractions(employeeServiceTools, timeTools, knowledgeBaseTools);
    }

    @Test
    void policyQuestionsDoNotLookLikeBusinessOperations() {
        assertTrue(service.tryHandleBusinessOperation("帮我申请交通费报销80元需要哪些材料？").isEmpty());
        assertFalse(service.isToolIntent("交通费报销需要哪些材料？"));
        assertTrue(service.isToolIntent("我还有几天年假"));
    }

    @Test
    void recognizesLegacyAndCurrentLeaveAndReimbursementIds() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(employeeServiceTools.getLeaveApplicationStatus("L0008"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationStatus(
                        "L0008", "E001", "ANNUAL", "2026-05-12", "2026-05-12", 1,
                        "年假", "PENDING", "2026-05-01", null, null, null));
        when(employeeServiceTools.getLeaveApplicationStatus("LABCDEF012345"))
                .thenReturn(new EmployeeServiceTools.LeaveApplicationStatus(
                        "LABCDEF012345", "E001", "ANNUAL", "2026-05-12", "2026-05-12", 1,
                        "年假", "PENDING", "2026-05-01", null, null, null));
        when(employeeServiceTools.getReimbursementStatus("R0008"))
                .thenReturn(new EmployeeServiceTools.ReimbursementStatus(
                        "R0008", "E001", "TRANSPORT", 80, "交通费", null,
                        "PENDING", "2026-05-01", null, null, null));
        when(employeeServiceTools.getReimbursementStatus("R123456789ABC"))
                .thenReturn(new EmployeeServiceTools.ReimbursementStatus(
                        "R123456789ABC", "E001", "TRANSPORT", 80, "交通费", null,
                        "PENDING", "2026-05-01", null, null, null));

        assertTrue(service.tryHandle("查询请假申请 L0008 的状态").orElseThrow().contains("L0008"));
        assertTrue(service.tryHandle("查询请假申请 LABCDEF012345 的状态").orElseThrow().contains("LABCDEF012345"));
        assertTrue(service.tryHandle("查询报销申请 R0008 的状态").orElseThrow().contains("R0008"));
        assertTrue(service.tryHandle("查询报销申请 R123456789ABC 的状态").orElseThrow().contains("R123456789ABC"));
    }

    @Test
    void handlesTimeQuestionWithoutLlm() {
        when(timeTools.getCurrentDate()).thenReturn("2026-05-06");
        when(timeTools.getCurrentDateTime()).thenReturn("2026-05-06 15:30:00");
        when(timeTools.getDayOfWeek("2026-05-06")).thenReturn("星期三");
        when(timeTools.calculateWorkDaysBetween("2026-05-06", "2026-05-31")).thenReturn(18);

        Optional<String> answer = service.tryHandle("今天是星期几，到月底还有多少工作日");

        assertTrue(answer.isPresent());
        assertTrue(answer.get().contains("2026-05-06 15:30:00"));
        assertTrue(answer.get().contains("18 个工作日"));
    }
}
