package com.shixi.tool;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.LeaveBalanceEntity;
import com.shixi.business.service.EmployeeBusinessService;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmployeeServiceToolsSecurityTest {

    private final EmployeeBusinessService employeeBusinessService = mock(EmployeeBusinessService.class);
    private final ToolAuditService toolAuditService = mock(ToolAuditService.class);
    private final EmployeeServiceTools tools = new EmployeeServiceTools(employeeBusinessService, toolAuditService);

    @AfterEach
    void tearDown() {
        CurrentUserContext.clear();
    }

    @Test
    void employeeCannotReadAnotherEmployeeInfo() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));

        assertThrows(ForbiddenException.class, () -> tools.getEmployeeInfo("E002"));
        verify(employeeBusinessService, never()).findEmployee("E002");
    }

    @Test
    void employeeCanReadOwnLeaveBalance() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        when(employeeBusinessService.findLeaveBalance("E001"))
                .thenReturn(Optional.of(new LeaveBalanceEntity("E001", 8, 5, 10, 0)));

        EmployeeServiceTools.LeaveBalanceInfo balance = tools.getLeaveBalance("E001");

        assertEquals("E001", balance.getEmployeeId());
        assertEquals(8, balance.getAnnualLeave());
        verify(toolAuditService).record(
                org.mockito.ArgumentMatchers.eq("getLeaveBalance"),
                org.mockito.ArgumentMatchers.eq("employee-service"),
                org.mockito.ArgumentMatchers.eq("E001"),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq(balance),
                org.mockito.ArgumentMatchers.eq(true)
        );
    }

    @Test
    void hrCanSearchEmployeeIdsByName() {
        CurrentUserContext.set(new CurrentUser("U003", "hr_admin", "E003", "HR 管理员", "HR"));
        when(employeeBusinessService.findEmployeeIdsByName("张三")).thenReturn(List.of("E001"));

        List<String> employeeIds = tools.findEmployeeIdsByName("张三");

        assertEquals(List.of("E001"), employeeIds);
    }

    @Test
    void plainEmployeeCannotSearchEmployeeIdsByName() {
        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));

        assertThrows(ForbiddenException.class, () -> tools.findEmployeeIdsByName("李四"));
        verify(employeeBusinessService, never()).findEmployeeIdsByName("李四");
    }

    @Test
    void adminCannotReadEmployeeInfo() {
        CurrentUserContext.set(new CurrentUser("U004", "admin", null, "系统管理员", "ADMIN"));

        assertThrows(ForbiddenException.class, () -> tools.getEmployeeInfo("E002"));
        verify(employeeBusinessService, never()).findEmployee("E002");
    }
}
