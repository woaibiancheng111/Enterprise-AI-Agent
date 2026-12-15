package com.shixi.observability.service;

import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import com.shixi.business.entity.ServiceTicketEntity;
import com.shixi.business.entity.ToolCallLogEntity;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import com.shixi.business.mapper.ServiceTicketMapper;
import com.shixi.business.mapper.ToolCallLogMapper;
import com.shixi.observability.dto.OperationsMetricsResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Service
public class OperationsMetricsService {

    private static final int DEFAULT_DAYS = 7;
    private static final int MAX_DAYS = 365;

    private final ToolCallLogMapper toolCallLogMapper;
    private final ServiceTicketMapper serviceTicketMapper;
    private final LeaveApplicationMapper leaveApplicationMapper;
    private final ReimbursementApplicationMapper reimbursementApplicationMapper;
    private final Clock clock;

    @Autowired
    public OperationsMetricsService(
            ToolCallLogMapper toolCallMapper,
            ServiceTicketMapper serviceTicketMapper,
            LeaveApplicationMapper leaveApplicationMapper,
            ReimbursementApplicationMapper reimbursementApplicationMapper) {
        this(toolCallMapper, serviceTicketMapper, leaveApplicationMapper,
                reimbursementApplicationMapper, Clock.systemDefaultZone());
    }

    OperationsMetricsService(
            ToolCallLogMapper toolCallMapper,
            ServiceTicketMapper serviceTicketMapper,
            LeaveApplicationMapper leaveApplicationMapper,
            ReimbursementApplicationMapper reimbursementApplicationMapper,
            Clock clock) {
        this.toolCallLogMapper = toolCallMapper;
        this.serviceTicketMapper = serviceTicketMapper;
        this.leaveApplicationMapper = leaveApplicationMapper;
        this.reimbursementApplicationMapper = reimbursementApplicationMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OperationsMetricsResponse snapshot(Integer requestedDays) {
        int days = normalizeDays(requestedDays);
        ZoneId zone = clock.getZone();
        LocalDate to = LocalDate.now(clock);
        LocalDate from = to.minusDays(days - 1L);

        List<ToolCallLogEntity> toolCalls = safeList(toolCallLogMapper.selectList(null)).stream()
                .filter(log -> inWindow(log.getCreatedAt(), from, to, zone))
                // 一次调用还会产生策略和执行审计。只计工具自身的调用记录及升级前的历史记录。
                .filter(log -> log.getEventType() == null || "TOOL_INVOCATION".equals(log.getEventType()))
                .toList();
        List<ServiceTicketEntity> tickets = safeList(serviceTicketMapper.selectList(null)).stream()
                .filter(ticket -> inWindow(ticketDate(ticket), from, to, zone))
                .toList();
        List<LeaveApplicationEntity> leaves = safeList(leaveApplicationMapper.selectList(null)).stream()
                .filter(application -> inWindow(application.getApplyDate(), from, to))
                .toList();
        List<ReimbursementApplicationEntity> reimbursements = safeList(reimbursementApplicationMapper.selectList(null)).stream()
                .filter(application -> inWindow(application.getApplyDate(), from, to))
                .toList();

        return new OperationsMetricsResponse(
                from,
                to,
                LocalDateTime.now(clock),
                toolCallSummary(toolCalls),
                ticketSummary(tickets),
                approvalSummary(leaves, reimbursements),
                topTools(toolCalls));
    }

    private int normalizeDays(Integer requestedDays) {
        int days = requestedDays == null ? DEFAULT_DAYS : requestedDays;
        if (days < 1 || days > MAX_DAYS) {
            throw new IllegalArgumentException("days 必须在 1 到 " + MAX_DAYS + " 之间");
        }
        return days;
    }

    private OperationsMetricsResponse.OperationSummary toolCallSummary(List<ToolCallLogEntity> logs) {
        long successful = logs.stream().filter(ToolCallLogEntity::isSuccess).count();
        return new OperationsMetricsResponse.OperationSummary(
                logs.size(), successful, logs.size() - successful, statusCounts(logs.stream()
                .map(log -> log.isSuccess() ? "SUCCESS" : "FAILED")));
    }

    private OperationsMetricsResponse.OperationSummary ticketSummary(List<ServiceTicketEntity> tickets) {
        Map<String, Long> byStatus = statusCounts(tickets.stream().map(ServiceTicketEntity::getStatus));
        long completed = byStatus.entrySet().stream()
                .filter(entry -> isSuccessfulStatus(entry.getKey()))
                .mapToLong(Map.Entry::getValue)
                .sum();
        return new OperationsMetricsResponse.OperationSummary(
                tickets.size(), completed, tickets.size() - completed, byStatus);
    }

    private OperationsMetricsResponse.OperationSummary approvalSummary(
            List<LeaveApplicationEntity> leaves,
            List<ReimbursementApplicationEntity> reimbursements) {
        List<String> statuses = new ArrayList<>(leaves.size() + reimbursements.size());
        statuses.addAll(leaves.stream().map(LeaveApplicationEntity::getStatus).toList());
        statuses.addAll(reimbursements.stream().map(ReimbursementApplicationEntity::getStatus).toList());
        Map<String, Long> byStatus = statusCounts(statuses.stream());
        long successful = byStatus.getOrDefault("APPROVED", 0L);
        long failed = byStatus.getOrDefault("REJECTED", 0L);
        return new OperationsMetricsResponse.OperationSummary(statuses.size(), successful, failed, byStatus);
    }

    private List<OperationsMetricsResponse.ToolUsage> topTools(List<ToolCallLogEntity> logs) {
        Map<String, List<ToolCallLogEntity>> grouped = logs.stream()
                .collect(Collectors.groupingBy(log -> normalizeToolName(log.getToolName()), LinkedHashMap::new, Collectors.toList()));
        return grouped.entrySet().stream()
                .map(entry -> {
                    long successful = entry.getValue().stream().filter(ToolCallLogEntity::isSuccess).count();
                    long total = entry.getValue().size();
                    return new OperationsMetricsResponse.ToolUsage(entry.getKey(), total, successful,
                            total - successful, total == 0 ? 0.0 : (double) successful / total);
                })
                .sorted(Comparator.comparingLong(OperationsMetricsResponse.ToolUsage::total).reversed()
                        .thenComparing(OperationsMetricsResponse.ToolUsage::toolName))
                .limit(10)
                .toList();
    }

    private String normalizeToolName(String toolName) {
        return toolName == null || toolName.isBlank() ? "unknown" : toolName.trim();
    }

    private boolean isSuccessfulStatus(String status) {
        return "RESOLVED".equalsIgnoreCase(status)
                || "CLOSED".equalsIgnoreCase(status)
                || "COMPLETED".equalsIgnoreCase(status);
    }

    private Map<String, Long> statusCounts(java.util.stream.Stream<String> statuses) {
        return statuses
                .map(status -> status == null || status.isBlank() ? "UNKNOWN" : status.trim().toUpperCase())
                .collect(Collectors.toMap(status -> status, status -> 1L, Long::sum, TreeMap::new));
    }

    private LocalDateTime ticketDate(ServiceTicketEntity ticket) {
        return ticket.getSubmittedAt() != null ? ticket.getSubmittedAt() : ticket.getCreatedAt();
    }

    private boolean inWindow(LocalDateTime value, LocalDate from, LocalDate to, ZoneId zone) {
        return value != null && inWindow(value.atZone(zone).toLocalDate(), from, to);
    }

    private boolean inWindow(LocalDate value, LocalDate from, LocalDate to) {
        return value != null && !value.isBefore(from) && !value.isAfter(to);
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }
}
