package com.shixi.gateway;

public record ToolAccessDecision(
        Decision decision,
        ToolRiskLevel riskLevel,
        String toolName,
        String targetEmployeeId,
        String targetEmployeeName,
        String reason
) {
    public enum Decision {
        ALLOW,
        DENY,
        NEED_CONFIRMATION
    }
}
