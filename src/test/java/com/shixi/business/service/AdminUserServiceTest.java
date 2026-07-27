package com.shixi.business.service;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.shixi.business.entity.EmployeeUserEntity;
import com.shixi.business.mapper.EmployeeUserMapper;
import com.shixi.security.CurrentUser;
import com.shixi.security.ForbiddenException;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminUserServiceTest {

    private final EmployeeUserMapper mapper = mock(EmployeeUserMapper.class);
    private final ToolAuditService auditService = mock(ToolAuditService.class);
    private final AdminUserService service = new AdminUserService(mapper, auditService);
    private final CurrentUser admin = new CurrentUser("U004", "admin", null, "系统管理员", "ADMIN");

    @Test
    void adminCanChangeLinkedUserBetweenEmployeeAndHr() {
        EmployeeUserEntity target = user("U003", "hr_admin", "E002", "HR", true);
        when(mapper.selectById("U003")).thenReturn(target);

        AdminUserService.UserAccount result =
                service.updateAccess(admin, "U003", "EMPLOYEE", true);

        assertEquals("EMPLOYEE", result.role());
        verify(mapper).updateById(target);
        verify(auditService).record(
                org.mockito.ArgumentMatchers.eq("updateUserAccess"),
                org.mockito.ArgumentMatchers.eq("system-admin"),
                org.mockito.ArgumentMatchers.eq("E002"),
                any(),
                org.mockito.ArgumentMatchers.eq(result),
                org.mockito.ArgumentMatchers.eq(true)
        );
    }

    @Test
    void adminCannotDisableSelf() {
        when(mapper.selectById("U004")).thenReturn(user("U004", "admin", null, "ADMIN", true));

        assertThrows(ForbiddenException.class,
                () -> service.updateAccess(admin, "U004", null, false));
    }

    @Test
    void lastEnabledAdminCannotBeDemoted() {
        EmployeeUserEntity target = user("U010", "admin2", null, "ADMIN", true);
        when(mapper.selectById("U010")).thenReturn(target);
        when(mapper.selectCount(any(Wrapper.class))).thenReturn(1L);

        assertThrows(ForbiddenException.class,
                () -> service.updateAccess(admin, "U010", null, false));
    }

    private EmployeeUserEntity user(
            String userId,
            String username,
            String employeeId,
            String role,
            boolean enabled) {
        return new EmployeeUserEntity(
                userId,
                username,
                "hash",
                employeeId,
                username,
                role,
                enabled,
                LocalDateTime.of(2026, 1, 1, 0, 0)
        );
    }
}
