package com.shixi.gateway;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.service.EmployeeBusinessService;
import com.shixi.security.CurrentUser;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ToolPolicyServiceTest {

    private final EmployeeBusinessService employeeBusinessService = mock(EmployeeBusinessService.class);
    private final EmployeeTargetResolver employeeTargetResolver =
            new EmployeeTargetResolver(employeeBusinessService);
    private final ToolPolicyService service =
            new ToolPolicyService(employeeTargetResolver, new ToolIntentClassifier());

    @Test
    void allowsEmployeeToReadOwnLeaveBalance() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");
        when(employeeBusinessService.findEmployee("E001")).thenReturn(employee("E001", "张三"));

        ToolAccessDecision decision = service.evaluate(user, "查一下我的假期余额");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals(ToolRiskLevel.LOW, decision.riskLevel());
        assertEquals("getLeaveBalance", decision.toolName());
        assertEquals("E001", decision.targetEmployeeId());
        assertEquals("张三", decision.targetEmployeeName());
    }

    @Test
    void deniesEmployeeReadingAnotherEmployeeByName() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");
        when(employeeBusinessService.findEmployeeIdsByName("李四")).thenReturn(List.of("E002"));
        when(employeeBusinessService.findEmployee("E002")).thenReturn(employee("E002", "李四"));

        ToolAccessDecision decision = service.evaluate(user, "帮我查询李四的假期余额");

        assertEquals(ToolAccessDecision.Decision.DENY, decision.decision());
        assertEquals("E002", decision.targetEmployeeId());
        assertEquals("李四", decision.targetEmployeeName());
        assertTrue(decision.reason().contains("不能访问李四（E002）的数据"));
    }

    @Test
    void allowsHrToResolveEmployeeNameToStableId() {
        CurrentUser user = new CurrentUser("U003", "hr_admin", "E002", "HR 管理员", "HR");
        when(employeeBusinessService.findEmployeeIdsByName("张三")).thenReturn(List.of("E001"));
        when(employeeBusinessService.findEmployee("E001")).thenReturn(employee("E001", "张三"));

        ToolAccessDecision decision = service.evaluate(user, "帮我查询张三的假期余额");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals("E001", decision.targetEmployeeId());
        assertEquals("张三", decision.targetEmployeeName());
    }

    @Test
    void recognizesLeaveBalanceWhenEmployeeNameSeparatesQueryTerms() {
        CurrentUser user = new CurrentUser("U003", "hr_admin", "E002", "HR 管理员", "HR");
        when(employeeBusinessService.findEmployeeIdsByName("李四")).thenReturn(List.of("E002"));
        when(employeeBusinessService.findEmployee("E002")).thenReturn(employee("E002", "李四"));

        ToolAccessDecision decision = service.evaluate(user, "查一下李四的假期");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals("getLeaveBalance", decision.toolName());
        assertEquals("E002", decision.targetEmployeeId());
    }

    @Test
    void recognizesWhoIsEmployeeQueryByIdAsEmployeeInfoTool() {
        CurrentUser user = new CurrentUser("U003", "hr_admin", "E002", "HR 管理员", "HR");
        when(employeeBusinessService.findEmployee("E005")).thenReturn(employee("E005", "钱七"));

        ToolAccessDecision decision = service.evaluate(user, "告诉我E005是谁");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals("getEmployeeInfo", decision.toolName());
        assertEquals("E005", decision.targetEmployeeId());
        assertEquals("钱七", decision.targetEmployeeName());
    }

    @Test
    void deniesUnknownEmployeeNameBeforeExecution() {
        CurrentUser user = new CurrentUser("U003", "hr_admin", "E002", "HR 管理员", "HR");

        ToolAccessDecision decision = service.evaluate(user, "查询林测试的假期余额");

        assertEquals(ToolAccessDecision.Decision.DENY, decision.decision());
        assertEquals("林测试", decision.targetEmployeeName());
        assertTrue(decision.reason().contains("未找到"));
    }

    @Test
    void deniesAmbiguousEmployeeNameInsteadOfPickingFirstMatch() {
        CurrentUser user = new CurrentUser("U003", "hr_admin", "E002", "HR 管理员", "HR");
        when(employeeBusinessService.findEmployeeIdsByName("张三"))
                .thenReturn(List.of("E001", "E010"));

        ToolAccessDecision decision = service.evaluate(user, "查询张三的基本信息");

        assertEquals(ToolAccessDecision.Decision.DENY, decision.decision());
        assertEquals("张三", decision.targetEmployeeName());
        assertTrue(decision.reason().contains("同名"));
    }

    @Test
    void requiresConfirmationForWriteTool() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");
        when(employeeBusinessService.findEmployee("E001")).thenReturn(employee("E001", "张三"));

        ToolAccessDecision decision = service.evaluate(user, "我想申请交通费报销 80 元");

        assertEquals(ToolAccessDecision.Decision.NEED_CONFIRMATION, decision.decision());
        assertEquals(ToolRiskLevel.HIGH, decision.riskLevel());
        assertEquals("applyReimbursement", decision.toolName());
    }

    @Test
    void routesPolicyQuestionToGroundedKnowledgeSearch() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");

        ToolAccessDecision decision = service.evaluate(user, "请问请假申请流程和材料要求是什么？");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals(ToolRiskLevel.LOW, decision.riskLevel());
        assertEquals("searchKnowledgeBase", decision.toolName());
        assertNull(decision.targetEmployeeId());
    }

    @Test
    void routesShortLeaveHowToQuestionToKnowledgeSearch() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");

        ToolAccessDecision decision = service.evaluate(user, "怎么请假");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals("searchKnowledgeBase", decision.toolName());
        assertNull(decision.targetEmployeeId());
    }

    @Test
    void routesUnseenNaturalLanguageToReadOnlyRagByDefault() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");

        ToolAccessDecision decision = service.evaluate(user, "新人第一天要准备啥");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals("searchKnowledgeBase", decision.toolName());
        assertTrue(decision.reason().contains("只读知识检索"));
    }

    @Test
    void reimbursementPolicyQuestionIsNotMisclassifiedAsWrite() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");

        ToolAccessDecision decision = service.evaluate(user, "报销制度和票据要求是什么？");

        assertEquals(ToolAccessDecision.Decision.ALLOW, decision.decision());
        assertEquals("searchKnowledgeBase", decision.toolName());
    }

    @Test
    void deniesUnsupportedBusinessOperation() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");

        ToolAccessDecision decision = service.evaluate(user, "帮我执行一个神秘操作");

        assertEquals(ToolAccessDecision.Decision.DENY, decision.decision());
        assertEquals("unknownTool", decision.toolName());
        assertNull(decision.targetEmployeeId());
        assertNull(decision.targetEmployeeName());
        assertTrue(decision.reason().contains("未注册的业务操作"));
    }

    @Test
    void exposesPolicyCatalogForGatewayConsole() {
        assertTrue(service.policyCatalog().stream()
                .anyMatch(policy -> policy.code().equals("business-write-confirmation")
                        && policy.confirmationRequired()));
        assertTrue(service.policyCatalog().stream()
                .anyMatch(policy -> policy.code().equals("employee-self-read")
                        && policy.riskLevel() == ToolRiskLevel.LOW));
    }

    private Optional<EmployeeEntity> employee(String employeeId, String name) {
        return Optional.of(new EmployeeEntity(
                employeeId,
                name,
                "技术部",
                "工程师",
                name + "@company.com",
                "13800000000",
                LocalDate.of(2020, 1, 1)
        ));
    }
}
