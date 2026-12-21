package com.shixi.security;

import java.util.Set;

public record CurrentUser(
        String userId,
        String username,
        String employeeId,
        String displayName,
        String role
) {
    public boolean isAdmin() {
        return "ADMIN".equals(role);
    }

    public boolean isHr() {
        return "HR".equals(role);
    }

    public Set<AccessPermission> permissions() {
        return switch (role) {
            case "EMPLOYEE" -> Set.of(AccessPermission.EMPLOYEE_SELF_SERVICE);
            case "MANAGER", "DIRECTOR", "FINANCE", "HR_LEAD" -> Set.of(
                    AccessPermission.EMPLOYEE_SELF_SERVICE, AccessPermission.WORKFLOW_MANAGE);
            case "HR" -> Set.of(
                    AccessPermission.EMPLOYEE_SELF_SERVICE,
                    AccessPermission.EMPLOYEE_DIRECTORY_READ,
                    AccessPermission.WORKFLOW_MANAGE,
                    AccessPermission.AUDIT_READ
            );
            case "ADMIN" -> Set.of(
                    AccessPermission.AUDIT_READ,
                    AccessPermission.KNOWLEDGE_MANAGE,
                    AccessPermission.USER_MANAGE
            );
            default -> Set.of();
        };
    }

    public boolean hasPermission(AccessPermission permission) {
        return permissions().contains(permission);
    }

    public boolean canAccessEmployee(String targetEmployeeId) {
        if (hasPermission(AccessPermission.EMPLOYEE_DIRECTORY_READ)) {
            return true;
        }
        return hasPermission(AccessPermission.EMPLOYEE_SELF_SERVICE)
                && employeeId != null
                && targetEmployeeId != null
                && employeeId.equalsIgnoreCase(targetEmployeeId);
    }
}
