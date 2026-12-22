package com.shixi.controller;

import com.shixi.business.service.AdminUserService;
import com.shixi.business.entity.ToolCallLogEntity;
import com.shixi.business.service.EmployeeBusinessService;
import com.shixi.business.service.ServiceTicketDraftService;
import com.shixi.business.service.ServiceTicketService;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

class RoleSeparationTest {

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void adminCannotOpenEmployeeDirectoryOrWorkflowQueue() {
        CurrentUserContext.set(new CurrentUser("U004", "admin", null, "系统管理员", "ADMIN"));
        EmployeeController employeeController = new EmployeeController(mock(EmployeeBusinessService.class));
        WorkflowController workflowController = new WorkflowController(
                mock(EmployeeBusinessService.class),
                mock(ToolAuditService.class)
        );

        assertThrows(ForbiddenException.class, () -> employeeController.employees(null, null));
        assertThrows(ForbiddenException.class, employeeController::myOverview);
        assertThrows(ForbiddenException.class, () -> workflowController.applications("all", "all"));
    }

    @Test
    void adminWithAnEmployeeIdCannotUseEmployeeServices() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "ADMIN"));
        EmployeeBusinessService business = mock(EmployeeBusinessService.class);
        ToolAuditService audit = mock(ToolAuditService.class);
        WorkflowController workflow = new WorkflowController(business, audit);
        ServiceTicketController tickets = new ServiceTicketController(
                mock(ServiceTicketDraftService.class), mock(ServiceTicketService.class), audit);
        assertThrows(ForbiddenException.class, new EmployeeController(business)::myOverview);
        assertThrows(ForbiddenException.class, () -> workflow.submitReimbursement(
                new WorkflowController.SubmitReimbursementRequest(null, "MEAL", java.math.BigDecimal.TEN, "工作餐", null)));
        assertThrows(ForbiddenException.class, () -> tickets.draft(new ServiceTicketController.DraftRequest("领用鼠标")));
    }

    @Test
    void hrCannotManageSystemUsers() {
        CurrentUserContext.set(new CurrentUser("U003", "hr_admin", "E002", "HR 管理员", "HR"));
        AdminController controller = new AdminController(mock(AdminUserService.class),
                mock(com.shixi.business.service.EmployeeImportService.class));

        assertThrows(ForbiddenException.class, controller::users);
    }

    @Test
    void adminGlobalAuditRedactsEmployeePayloads() {
        ToolAuditService auditService = mock(ToolAuditService.class);
        ToolCallLogEntity log = new ToolCallLogEntity(
                1L, "trace-1", "TOOL_EXECUTION", "ALLOW", "LOW", "SUCCEEDED", "查询 E001",
                "getEmployeeInfo", "employee-service", "U003", "E001", "张三",
                "{\"employeeId\":\"E001\"}", "{\"phone\":\"secret\"}", true, LocalDateTime.now()
        );
        when(auditService.listRecent(isNull(), isNull(), isNull(), anyInt())).thenReturn(List.of(log));
        CurrentUserContext.set(new CurrentUser("U004", "admin", null, "系统管理员", "ADMIN"));

        Object response = new AuditController(auditService).toolCalls(null, null, null, 20);
        @SuppressWarnings("unchecked")
        List<AuditController.AuditLogView> logs = (List<AuditController.AuditLogView>) ((Map<String, Object>) response).get("logs");

        assertEquals(1, logs.size());
        assertNull(logs.getFirst().targetEmployeeId());
        assertNull(logs.getFirst().targetEmployeeName());
        assertNull(logs.getFirst().inputJson());
        assertNull(logs.getFirst().resultSummary());
        assertEquals("员工业务审计载荷已脱敏", logs.getFirst().reason());
    }
}
