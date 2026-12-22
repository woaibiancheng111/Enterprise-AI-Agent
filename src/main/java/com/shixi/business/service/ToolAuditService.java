package com.shixi.business.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.entity.ToolCallLogEntity;
import com.shixi.business.mapper.ToolCallLogMapper;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.TraceContext;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ToolAuditService {

    private static final int MAX_TEXT_LENGTH = 2000;

    private final ToolCallLogMapper toolCallLogMapper;
    private final ObjectMapper objectMapper;
    private final EmployeeBusinessService employeeBusinessService;

    public ToolAuditService(
            ToolCallLogMapper toolCallLogMapper,
            ObjectMapper objectMapper,
            EmployeeBusinessService employeeBusinessService) {
        this.toolCallLogMapper = toolCallLogMapper;
        this.objectMapper = objectMapper;
        this.employeeBusinessService = employeeBusinessService;
    }

    /**
     * 工具层自审计。traceId 从 {@link TraceContext} 取，这样工具层的行和网关层的行
     * 能按同一个 traceId 串成完整链路；脱离网关直接调用工具时 traceId 为 null。
     */
    public void record(String toolName, String domain, String targetEmployeeId,
                       Object input, Object result, boolean success) {
        persist(TraceContext.get().orElse(null), "TOOL_INVOCATION", null, null, null, null,
                toolName, domain, targetEmployeeId, null, input, result, success);
    }

    public void recordGateway(String traceId, String eventType, String gatewayDecision,
                              String riskLevel, String executionStatus, String reason,
                              String toolName, String domain, String targetEmployeeId,
                              String targetEmployeeName,
                              Object input, Object result, boolean success) {
        persist(traceId, eventType, gatewayDecision, riskLevel, executionStatus, reason,
                toolName, domain, targetEmployeeId, targetEmployeeName, input, result, success);
    }

    private void persist(String traceId, String eventType, String gatewayDecision,
                         String riskLevel, String executionStatus, String reason,
                         String toolName, String domain, String targetEmployeeId,
                         String targetEmployeeName,
                         Object input, Object result, boolean success) {
        String normalizedTargetEmployeeId = blankToNull(targetEmployeeId);
        String employeeNameSnapshot = resolveEmployeeName(normalizedTargetEmployeeId, targetEmployeeName);
        ToolCallLogEntity log = new ToolCallLogEntity(
                null,
                blankToNull(traceId),
                blankToNull(eventType),
                blankToNull(gatewayDecision),
                blankToNull(riskLevel),
                blankToNull(executionStatus),
                truncate(blankToNull(reason)),
                toolName,
                domain,
                CurrentUserContext.get().map(user -> user.userId()).orElse("system"),
                normalizedTargetEmployeeId,
                employeeNameSnapshot,
                truncate(toJson(input)),
                truncate(toJson(result)),
                success,
                LocalDateTime.now()
        );
        toolCallLogMapper.insert(log);
    }

    private String resolveEmployeeName(String employeeId, String providedName) {
        String normalizedName = blankToNull(providedName);
        if (normalizedName != null || employeeId == null) {
            return normalizedName;
        }
        try {
            return employeeBusinessService.findEmployee(employeeId)
                    .map(employee -> blankToNull(employee.getName()))
                    .orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public List<ToolCallLogEntity> listRecent(String toolName, String domain, String employeeId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        LambdaQueryWrapper<ToolCallLogEntity> query = new LambdaQueryWrapper<ToolCallLogEntity>()
                .orderByDesc(ToolCallLogEntity::getCreatedAt)
                .orderByDesc(ToolCallLogEntity::getId)
                .last("LIMIT " + safeLimit);
        if (toolName != null && !toolName.isBlank()) {
            query.eq(ToolCallLogEntity::getToolName, toolName.trim());
        }
        if (domain != null && !domain.isBlank()) {
            query.eq(ToolCallLogEntity::getDomain, domain.trim());
        }
        if (employeeId != null && !employeeId.isBlank()) {
            query.eq(ToolCallLogEntity::getTargetEmployeeId, employeeId.trim().toUpperCase());
        }
        return findLogs(query);
    }

    public List<ToolCallLogEntity> listTrace(String traceId, Set<String> domains) {
        return findLogs(new LambdaQueryWrapper<ToolCallLogEntity>()
                .eq(ToolCallLogEntity::getTraceId, traceId)
                .in(!domains.isEmpty(), ToolCallLogEntity::getDomain, domains)
                .orderByAsc(ToolCallLogEntity::getCreatedAt)
                .orderByAsc(ToolCallLogEntity::getId));
    }

    private List<ToolCallLogEntity> findLogs(LambdaQueryWrapper<ToolCallLogEntity> query) {
        List<ToolCallLogEntity> logs = toolCallLogMapper.selectList(query);
        Map<String, String> fallbackNames = new HashMap<>();
        for (ToolCallLogEntity log : logs) {
            if (log.getTargetEmployeeName() != null || log.getTargetEmployeeId() == null) {
                continue;
            }
            String targetEmployeeId = log.getTargetEmployeeId();
            if (!fallbackNames.containsKey(targetEmployeeId)) {
                fallbackNames.put(targetEmployeeId, resolveEmployeeName(targetEmployeeId, null));
            }
            log.setTargetEmployeeName(fallbackNames.get(targetEmployeeId));
        }
        return logs;
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String string) {
            return string;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return String.valueOf(value);
        }
    }

    private String truncate(String value) {
        if (value == null || value.length() <= MAX_TEXT_LENGTH) {
            return value;
        }
        return value.substring(0, MAX_TEXT_LENGTH) + "...";
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
