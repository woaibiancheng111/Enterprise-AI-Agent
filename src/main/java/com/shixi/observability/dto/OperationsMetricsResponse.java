package com.shixi.observability.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** A compact snapshot of operational activity for the selected calendar window. */
public record OperationsMetricsResponse(
        LocalDate from,
        LocalDate to,
        LocalDateTime generatedAt,
        OperationSummary toolCalls,
        OperationSummary tickets,
        OperationSummary approvals,
        List<ToolUsage> topTools) {

    public record OperationSummary(
            long total,
            long successful,
            long failed,
            Map<String, Long> byStatus) {
    }

    public record ToolUsage(
            String toolName,
            long total,
            long successful,
            long failed,
            double successRate) {
    }
}
