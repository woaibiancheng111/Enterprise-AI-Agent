package com.shixi.controller;

import com.shixi.business.entity.ToolCallLogEntity;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.CurrentUser;
import com.shixi.security.AccessPermission;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("audit")
public class AuditController {

    private static final Set<String> HR_DOMAINS = Set.of("agent-gateway", "employee-service", "workflow");
    private final ToolAuditService toolAuditService;

    public AuditController(ToolAuditService toolAuditService) {
        this.toolAuditService = toolAuditService;
    }

    @GetMapping("/tool-calls")
    public Object toolCalls(
            @RequestParam(required = false) String toolName,
            @RequestParam(required = false) String domain,
            @RequestParam(required = false) String employeeId,
            @RequestParam(defaultValue = "50") int limit) {
        CurrentUser user = requireAuditor();
        String effectiveDomain = domain;
        if (user.isHr()) {
            effectiveDomain = normalizeHrAuditDomain(domain);
        }
        return response(user, toolAuditService.listRecent(toolName, effectiveDomain, employeeId, limit));
    }

    @GetMapping("/trace")
    public Map<String, Object> trace(@RequestParam String traceId) {
        CurrentUser user = requireAuditor();
        if (traceId.isBlank() || traceId.length() > 64) {
            throw new IllegalArgumentException("请提供完整的 Trace ID，最长 64 个字符");
        }
        return response(user, toolAuditService.listTrace(traceId.trim(), user.isHr() ? HR_DOMAINS : Set.of()));
    }

    private CurrentUser requireAuditor() {
        CurrentUser user = CurrentUserContext.require();
        if (!user.hasPermission(AccessPermission.AUDIT_READ)) {
            throw new ForbiddenException("当前账号无权查看工具审计日志");
        }
        return user;
    }

    private Map<String, Object> response(CurrentUser user, List<ToolCallLogEntity> records) {
        List<AuditLogView> logs = records.stream()
                .map(log -> toView(log, user.isAdmin() && containsEmployeeData(log)))
                .toList();
        return Map.of(
                "success", true,
                "count", logs.size(),
                "logs", logs
        );
    }

    private boolean containsEmployeeData(ToolCallLogEntity log) {
        return "employee-service".equals(log.getDomain())
                || "workflow".equals(log.getDomain())
                || log.getTargetEmployeeId() != null
                || log.getTargetEmployeeName() != null;
    }

    private AuditLogView toView(ToolCallLogEntity log, boolean redactEmployeeData) {
        return new AuditLogView(
                log.getId(),
                log.getTraceId(),
                log.getEventType(),
                log.getGatewayDecision(),
                log.getRiskLevel(),
                log.getExecutionStatus(),
                redactEmployeeData ? "员工业务审计载荷已脱敏" : log.getReason(),
                log.getToolName(),
                log.getDomain(),
                log.getActorId(),
                redactEmployeeData ? null : log.getTargetEmployeeId(),
                redactEmployeeData ? null : log.getTargetEmployeeName(),
                redactEmployeeData ? null : log.getInputJson(),
                redactEmployeeData ? null : log.getResultSummary(),
                log.isSuccess(),
                log.getCreatedAt()
        );
    }

    private String normalizeHrAuditDomain(String domain) {
        String requested = domain == null || domain.isBlank() ? "agent-gateway" : domain.trim();
        if (!HR_DOMAINS.contains(requested)) {
            throw new ForbiddenException("HR 只能查看员工业务相关审计");
        }
        return requested;
    }

    public record AuditLogView(
            Long id,
            String traceId,
            String eventType,
            String gatewayDecision,
            String riskLevel,
            String executionStatus,
            String reason,
            String toolName,
            String domain,
            String actorId,
            String targetEmployeeId,
            String targetEmployeeName,
            String inputJson,
            String resultSummary,
            boolean success,
            LocalDateTime createdAt) {
    }
}
