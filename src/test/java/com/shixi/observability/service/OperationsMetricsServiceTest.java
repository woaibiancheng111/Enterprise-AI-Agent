package com.shixi.observability.service;

import com.shixi.observability.mapper.OperationsMetricsMapper;
import com.shixi.observability.mapper.OperationsMetricsMapper.StatusCount;
import com.shixi.observability.mapper.OperationsMetricsMapper.ToolCount;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperationsMetricsServiceTest {
    private final OperationsMetricsMapper mapper = mock(OperationsMetricsMapper.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-09-05T10:00:00Z"), ZoneOffset.UTC);
    private final OperationsMetricsService service = new OperationsMetricsService(mapper, clock);

    @Test
    void snapshotUsesHalfOpenTimeRangesAndMergesOverlappingStatuses() {
        LocalDate first = LocalDate.of(2026, 9, 1);
        LocalDate today = LocalDate.of(2026, 9, 5);
        var start = first.atStartOfDay();
        var end = today.plusDays(1).atStartOfDay();
        when(mapper.tools(start, end)).thenReturn(List.of(new ToolCount("searchEmployee", 2, 1)));
        when(mapper.tickets(start, end)).thenReturn(List.of(
                new StatusCount("SUBMITTED", 1), new StatusCount("RESOLVED", 1)));
        when(mapper.applications(first, today)).thenReturn(List.of(
                new StatusCount("APPROVED", 2), new StatusCount("PENDING", 1),
                new StatusCount("APPROVED", 1), new StatusCount("REJECTED", 1)));

        var response = service.snapshot(5);
        assertEquals(first, response.from());
        assertEquals(today, response.to());
        assertEquals(2, response.toolCalls().total());
        assertEquals(1, response.toolCalls().successful());
        assertEquals(1L, response.toolCalls().byStatus().get("FAILED"));
        assertEquals(2, response.tickets().total());
        assertEquals(1, response.tickets().successful());
        assertEquals(5, response.approvals().total());
        assertEquals(3L, response.approvals().byStatus().get("APPROVED"));
        assertEquals(1L, response.approvals().failed());
        assertEquals(1, response.topTools().size());
        assertEquals("searchEmployee", response.topTools().getFirst().toolName());
        assertEquals(0.5, response.topTools().getFirst().successRate());
    }

    @Test
    void topTenLimitDoesNotTruncateToolTotals() {
        when(mapper.tools(any(), any())).thenReturn(IntStream.range(1, 13)
                .mapToObj(i -> new ToolCount("tool" + i, i, i)).toList());
        var result = service.snapshot(null);
        assertEquals(78, result.toolCalls().total());
        assertEquals(10, result.topTools().size());
        assertEquals("tool12", result.topTools().getFirst().toolName());
        assertTrue(result.approvals().byStatus().isEmpty());
        assertEquals(LocalDate.of(2026, 8, 30), result.from());
    }

    @Test
    void snapshotRejectsOutOfRangeWindow() {
        assertThrows(IllegalArgumentException.class, () -> service.snapshot(0));
        assertThrows(IllegalArgumentException.class, () -> service.snapshot(366));
        verifyNoInteractions(mapper);
    }
}
