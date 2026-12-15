package com.shixi.observability.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import com.shixi.business.entity.ServiceTicketEntity;
import com.shixi.business.entity.ToolCallLogEntity;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import com.shixi.business.mapper.ServiceTicketMapper;
import com.shixi.business.mapper.ToolCallLogMapper;
import com.shixi.observability.dto.OperationsMetricsResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OperationsMetricsServiceTest {

    private final ToolCallLogMapper toolCallLogMapper = mock(ToolCallLogMapper.class);
    private final ServiceTicketMapper serviceTicketMapper = mock(ServiceTicketMapper.class);
    private final LeaveApplicationMapper leaveApplicationMapper = mock(LeaveApplicationMapper.class);
    private final ReimbursementApplicationMapper reimbursementApplicationMapper = mock(ReimbursementApplicationMapper.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-09-05T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void snapshotAggregatesWindowedToolTicketsAndApprovals() {
        ToolCallLogEntity policy = tool(4L, "searchEmployee", true, "2026-09-05T09:00:00");
        policy.setEventType("POLICY_DECISION");
        ToolCallLogEntity invocation = tool(1L, "searchEmployee", true, "2026-09-05T09:00:00");
        invocation.setEventType("TOOL_INVOCATION");
        when(toolCallLogMapper.selectList((Wrapper<ToolCallLogEntity>) null)).thenReturn(List.of(
                policy, invocation,
                tool(2L, "searchEmployee", false, "2026-09-01T09:00:00"),
                tool(3L, "submitLeave", true, "2026-08-31T23:59:59")));
        when(serviceTicketMapper.selectList((Wrapper<ServiceTicketEntity>) null)).thenReturn(List.of(
                ticket("T-1", "SUBMITTED", "2026-09-05T09:00:00"),
                ticket("T-2", "RESOLVED", "2026-09-04T09:00:00")));
        when(leaveApplicationMapper.selectList((Wrapper<LeaveApplicationEntity>) null)).thenReturn(List.of(
                leave("L0001", "PENDING", "2026-09-05")));
        when(reimbursementApplicationMapper.selectList((Wrapper<ReimbursementApplicationEntity>) null)).thenReturn(List.of(
                reimbursement("R0001", "APPROVED", "2026-09-03")));

        OperationsMetricsResponse response = service().snapshot(5);

        assertEquals(LocalDate.of(2026, 9, 1), response.from());
        assertEquals(LocalDate.of(2026, 9, 5), response.to());
        assertEquals(2, response.toolCalls().total());
        assertEquals(1, response.toolCalls().successful());
        assertEquals(1L, response.toolCalls().byStatus().get("FAILED"));
        assertEquals(2, response.tickets().total());
        assertEquals(1, response.tickets().successful());
        assertEquals(2, response.approvals().total());
        assertEquals(1L, response.approvals().byStatus().get("APPROVED"));
        assertEquals(1, response.topTools().size());
        assertEquals("searchEmployee", response.topTools().getFirst().toolName());
        assertEquals(0.5, response.topTools().getFirst().successRate());
    }

    @Test
    void snapshotRejectsOutOfRangeWindow() {
        assertThrows(IllegalArgumentException.class, () -> service().snapshot(0));
        assertThrows(IllegalArgumentException.class, () -> service().snapshot(366));
    }

    private OperationsMetricsService service() {
        return new OperationsMetricsService(toolCallLogMapper, serviceTicketMapper,
                leaveApplicationMapper, reimbursementApplicationMapper, clock);
    }

    private ToolCallLogEntity tool(Long id, String name, boolean success, String createdAt) {
        ToolCallLogEntity log = new ToolCallLogEntity();
        log.setId(id);
        log.setToolName(name);
        log.setSuccess(success);
        log.setCreatedAt(LocalDateTime.parse(createdAt));
        return log;
    }

    private ServiceTicketEntity ticket(String id, String status, String submittedAt) {
        return new ServiceTicketEntity(id, "E001", "张三", "技术部", "IT", "title", "desc", "P2",
                status, "IT", "24h", null, null, "U001", LocalDateTime.parse(submittedAt),
                LocalDateTime.parse(submittedAt));
    }

    private LeaveApplicationEntity leave(String id, String status, String applyDate) {
        return new LeaveApplicationEntity(id, "E001", "ANNUAL", LocalDate.parse(applyDate),
                LocalDate.parse(applyDate), 1, "reason", status, LocalDate.parse(applyDate), null, null, null);
    }

    private ReimbursementApplicationEntity reimbursement(String id, String status, String applyDate) {
        return new ReimbursementApplicationEntity(id, "E001", "TRAVEL", BigDecimal.TEN, "desc", null,
                status, LocalDate.parse(applyDate), null, null, null);
    }
}
