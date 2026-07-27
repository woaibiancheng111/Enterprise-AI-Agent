package com.shixi.business.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.ToolCallLogEntity;
import com.shixi.business.mapper.ToolCallLogMapper;
import com.shixi.security.TraceContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ToolAuditServiceTest {

    private final ToolCallLogMapper toolCallLogMapper = mock(ToolCallLogMapper.class);
    private final EmployeeBusinessService employeeBusinessService = mock(EmployeeBusinessService.class);
    private final ToolAuditService service = new ToolAuditService(
            toolCallLogMapper,
            new ObjectMapper(),
            employeeBusinessService
    );

    @Test
    void snapshotsEmployeeNameForBusinessToolAudit() {
        when(employeeBusinessService.findEmployee("E001")).thenReturn(Optional.of(new EmployeeEntity(
                "E001",
                "张三",
                "技术部",
                "工程师",
                "zhangsan@company.com",
                "13800000000",
                LocalDate.of(2020, 1, 1)
        )));

        service.record(
                "getLeaveBalance",
                "employee-service",
                "E001",
                Map.of("employeeId", "E001"),
                Map.of("annualLeave", 15),
                true
        );

        ArgumentCaptor<ToolCallLogEntity> captor = ArgumentCaptor.forClass(ToolCallLogEntity.class);
        verify(toolCallLogMapper).insert(captor.capture());
        assertEquals("E001", captor.getValue().getTargetEmployeeId());
        assertEquals("张三", captor.getValue().getTargetEmployeeName());
    }

    @Test
    void toolLayerAuditCarriesTraceIdAndEventType() {
        TraceContext.set("trace-42");
        try {
            service.record(
                    "getLeaveBalance",
                    "employee-service",
                    null,
                    Map.of("employeeId", "E001"),
                    Map.of("annualLeave", 15),
                    true
            );
        } finally {
            TraceContext.clear();
        }

        ArgumentCaptor<ToolCallLogEntity> captor = ArgumentCaptor.forClass(ToolCallLogEntity.class);
        verify(toolCallLogMapper).insert(captor.capture());
        // 没有 traceId 的工具层行串不进链路，"按 traceId 还原完整链路"就不成立
        assertEquals("trace-42", captor.getValue().getTraceId());
        assertEquals("TOOL_INVOCATION", captor.getValue().getEventType());
    }

    @Test
    void enrichesLegacyAuditRowsThatOnlyHaveEmployeeId() {
        ToolCallLogEntity legacyLog = new ToolCallLogEntity();
        legacyLog.setId(1L);
        legacyLog.setTargetEmployeeId("E001");
        when(toolCallLogMapper.selectList(any())).thenReturn(java.util.List.of(legacyLog));
        when(employeeBusinessService.findEmployee("E001")).thenReturn(Optional.of(new EmployeeEntity(
                "E001",
                "张三",
                "技术部",
                "工程师",
                "zhangsan@company.com",
                "13800000000",
                LocalDate.of(2020, 1, 1)
        )));

        ToolCallLogEntity result = service.listRecent(null, null, null, 10).get(0);

        assertEquals("张三", result.getTargetEmployeeName());
    }
}
