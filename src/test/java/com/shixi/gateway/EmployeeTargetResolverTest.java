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

class EmployeeTargetResolverTest {

    private final EmployeeBusinessService employeeBusinessService = mock(EmployeeBusinessService.class);
    private final EmployeeTargetResolver resolver = new EmployeeTargetResolver(employeeBusinessService);

    @Test
    void explicitNameWinsOverGenericFirstPersonWording() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");
        when(employeeBusinessService.findEmployeeIdsByName("李四")).thenReturn(List.of("E002"));
        when(employeeBusinessService.findEmployee("E002")).thenReturn(employee("E002", "李四"));

        EmployeeTargetResolver.Resolution result = resolver.resolve(user, "帮我查询李四的假期余额");

        assertTrue(result.resolved());
        assertEquals("E002", result.employeeId());
        assertEquals("李四", result.employeeName());
    }

    @Test
    void explicitNameWinsOverMyColleaguePhrase() {
        CurrentUser user = new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");
        when(employeeBusinessService.findEmployeeIdsByName("李四")).thenReturn(List.of("E002"));
        when(employeeBusinessService.findEmployee("E002")).thenReturn(employee("E002", "李四"));

        EmployeeTargetResolver.Resolution result =
                resolver.resolve(user, "帮我查询我的同事李四的假期余额");

        assertTrue(result.resolved());
        assertEquals("E002", result.employeeId());
        assertEquals("李四", result.employeeName());
    }

    @Test
    void genericHelpMeWordingDoesNotBecomeCurrentEmployeeTarget() {
        CurrentUser user = new CurrentUser("U003", "hr_admin", "E002", "HR 管理员", "HR");

        EmployeeTargetResolver.Resolution result =
                resolver.resolve(user, "帮我执行一个未注册的神秘操作");

        assertEquals(EmployeeTargetResolver.ResolutionStatus.MISSING, result.status());
        assertNull(result.employeeId());
        assertNull(result.employeeName());
    }

    @Test
    void resolvesImportedEmployeeNumberWithoutUsingTheCallersOwnId() {
        when(employeeBusinessService.findEmployee("OPS-0715")).thenReturn(employee("OPS-0715", "李四"));
        var result = resolver.resolve(null, "帮我查询工号 ops-0715 的假期余额");
        assertEquals("OPS-0715", result.employeeId());
    }

    @Test
    void explicitEmployeeIdAlsoLoadsDisplayName() {
        when(employeeBusinessService.findEmployee("E001")).thenReturn(employee("E001", "张三"));

        EmployeeTargetResolver.Resolution result = resolver.resolve(null, "查询员工 e001 的基本信息");

        assertTrue(result.resolved());
        assertEquals("E001", result.employeeId());
        assertEquals("张三", result.employeeName());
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
