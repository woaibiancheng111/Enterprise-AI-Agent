package com.shixi.observability.controller;

import com.shixi.observability.dto.OperationsMetricsResponse;
import com.shixi.observability.service.OperationsMetricsService;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OperationsMetricsControllerTest {

    private final OperationsMetricsService service = mock(OperationsMetricsService.class);
    private final OperationsMetricsController controller = new OperationsMetricsController(service);

    @AfterEach
    void clearUser() {
        CurrentUserContext.clear();
    }

    @Test
    void metricsRequiresWorkflowManagerAndPassesWindow() {
        OperationsMetricsResponse expected = new OperationsMetricsResponse(
                LocalDate.of(2026, 9, 1), LocalDate.of(2026, 9, 5), LocalDateTime.now(),
                summary(), summary(), summary(), List.of());
        when(service.snapshot(5)).thenReturn(expected);
        CurrentUserContext.set(new CurrentUser("U003", "hr_admin", "E002", "HR", "HR"));

        assertEquals(expected, controller.metrics(5));
        verify(service).snapshot(5);

        CurrentUserContext.set(new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE"));
        assertThrows(ForbiddenException.class, () -> controller.metrics(5));

        CurrentUserContext.set(new CurrentUser("U004", "admin", null, "系统管理员", "ADMIN"));
        assertThrows(ForbiddenException.class, () -> controller.metrics(5));
    }

    private OperationsMetricsResponse.OperationSummary summary() {
        return new OperationsMetricsResponse.OperationSummary(0, 0, 0, Map.of());
    }
}
