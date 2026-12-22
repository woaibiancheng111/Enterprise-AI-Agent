package com.shixi.observability.service;

import com.shixi.observability.dto.OperationsMetricsResponse;
import com.shixi.observability.dto.OperationsMetricsResponse.OperationSummary;
import com.shixi.observability.dto.OperationsMetricsResponse.ToolUsage;
import com.shixi.observability.mapper.OperationsMetricsMapper;
import com.shixi.observability.mapper.OperationsMetricsMapper.StatusCount;
import com.shixi.observability.mapper.OperationsMetricsMapper.ToolCount;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

@Service
public class OperationsMetricsService {
    private final OperationsMetricsMapper metrics;
    private final Clock clock;

    @Autowired
    public OperationsMetricsService(OperationsMetricsMapper metrics) {
        this(metrics, Clock.systemDefaultZone());
    }

    OperationsMetricsService(OperationsMetricsMapper metrics, Clock clock) {
        this.metrics = metrics;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OperationsMetricsResponse snapshot(Integer requestedDays) {
        int days = requestedDays == null ? 7 : requestedDays;
        if (days < 1 || days > 365) {
            throw new IllegalArgumentException("days 必须在 1 到 365 之间");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate today = now.toLocalDate();
        LocalDate first = today.minusDays(days - 1L);
        LocalDateTime start = first.atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();
        List<ToolCount> tools = metrics.tools(start, end);
        Map<String, Long> tickets = byStatus(metrics.tickets(start, end));
        Map<String, Long> approvals = byStatus(metrics.applications(first, today));
        long completed = tickets.getOrDefault("RESOLVED", 0L) + tickets.getOrDefault("CLOSED", 0L)
                + tickets.getOrDefault("COMPLETED", 0L);
        long ticketTotal = total(tickets);
        return new OperationsMetricsResponse(first, today, now, toolSummary(tools),
                new OperationSummary(ticketTotal, completed, ticketTotal - completed, tickets),
                new OperationSummary(total(approvals), approvals.getOrDefault("APPROVED", 0L),
                        approvals.getOrDefault("REJECTED", 0L), approvals), topTools(tools));
    }

    private OperationSummary toolSummary(List<ToolCount> tools) {
        long total = tools.stream().mapToLong(ToolCount::total).sum();
        long successful = tools.stream().mapToLong(ToolCount::successful).sum();
        Map<String, Long> counts = new TreeMap<>();
        if (successful > 0) counts.put("SUCCESS", successful);
        if (total > successful) counts.put("FAILED", total - successful);
        return new OperationSummary(total, successful, total - successful, counts);
    }

    private List<ToolUsage> topTools(List<ToolCount> tools) {
        return tools.stream()
                .sorted(Comparator.comparingLong(ToolCount::total).reversed().thenComparing(ToolCount::name))
                .limit(10)
                .map(tool -> new ToolUsage(tool.name(), tool.total(), tool.successful(),
                        tool.total() - tool.successful(), (double) tool.successful() / tool.total()))
                .toList();
    }

    private Map<String, Long> byStatus(List<StatusCount> rows) {
        Map<String, Long> counts = new TreeMap<>();
        for (StatusCount row : rows) {
            String status = row.status() == null || row.status().isBlank()
                    ? "UNKNOWN" : row.status().trim().toUpperCase(Locale.ROOT);
            counts.merge(status, row.total(), Long::sum);
        }
        return counts;
    }

    private long total(Map<String, Long> counts) {
        return counts.values().stream().mapToLong(Long::longValue).sum();
    }
}
