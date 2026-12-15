package com.shixi.business.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shixi.business.entity.EmployeeUserEntity;
import com.shixi.business.mapper.EmployeeUserMapper;
import com.shixi.security.CurrentUser;
import com.shixi.security.ForbiddenException;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class AdminUserService {

    private static final Set<String> ROLES = Set.of("EMPLOYEE", "HR", "ADMIN");

    private final EmployeeUserMapper employeeUserMapper;
    private final ToolAuditService toolAuditService;

    public AdminUserService(EmployeeUserMapper employeeUserMapper, ToolAuditService toolAuditService) {
        this.employeeUserMapper = employeeUserMapper;
        this.toolAuditService = toolAuditService;
    }

    public List<UserAccount> listUsers() {
        return employeeUserMapper.selectList(
                        new LambdaQueryWrapper<EmployeeUserEntity>()
                                .orderByAsc(EmployeeUserEntity::getCreatedAt)
                                .orderByAsc(EmployeeUserEntity::getUserId)
                ).stream()
                .map(this::toAccount)
                .toList();
    }

    public UserAccount updateAccess(
            CurrentUser actor,
            String userId,
            String requestedRole,
            Boolean requestedEnabled) {
        EmployeeUserEntity target = employeeUserMapper.selectById(userId);
        if (target == null) {
            throw new IllegalArgumentException("账号不存在");
        }
        String role = requestedRole == null || requestedRole.isBlank()
                ? target.getRole()
                : requestedRole.trim().toUpperCase(Locale.ROOT);
        boolean enabled = requestedEnabled == null ? target.isEnabled() : requestedEnabled;
        if (!ROLES.contains(role)) {
            throw new IllegalArgumentException("角色必须是 EMPLOYEE、HR 或 ADMIN");
        }
        if (("EMPLOYEE".equals(role) || "HR".equals(role))
                && (target.getEmployeeId() == null || target.getEmployeeId().isBlank())) {
            throw new IllegalArgumentException("EMPLOYEE/HR 账号必须绑定员工编号");
        }
        if (actor.userId().equals(target.getUserId())
                && (!enabled || !"ADMIN".equals(role))) {
            throw new ForbiddenException("不能禁用当前账号或移除自己的 ADMIN 角色");
        }
        if (target.isEnabled()
                && "ADMIN".equals(target.getRole())
                && (!enabled || !"ADMIN".equals(role))
                && countEnabledAdmins() <= 1) {
            throw new ForbiddenException("系统必须至少保留一个启用的 ADMIN 账号");
        }

        String previousRole = target.getRole();
        boolean previousEnabled = target.isEnabled();
        target.setRole(role);
        target.setEnabled(enabled);
        employeeUserMapper.updateById(target);

        UserAccount result = toAccount(target);
        toolAuditService.record(
                "updateUserAccess",
                "system-admin",
                target.getEmployeeId(),
                Map.of(
                        "userId", target.getUserId(),
                        "previousRole", previousRole,
                        "previousEnabled", previousEnabled,
                        "role", role,
                        "enabled", enabled
                ),
                result,
                true
        );
        return result;
    }

    private long countEnabledAdmins() {
        return employeeUserMapper.selectCount(
                new LambdaQueryWrapper<EmployeeUserEntity>()
                        .eq(EmployeeUserEntity::getRole, "ADMIN")
                        .eq(EmployeeUserEntity::isEnabled, true)
        );
    }

    private UserAccount toAccount(EmployeeUserEntity entity) {
        return new UserAccount(
                entity.getUserId(),
                entity.getUsername(),
                entity.getEmployeeId(),
                entity.getDisplayName(),
                entity.getRole(),
                entity.isEnabled(),
                entity.getCreatedAt()
        );
    }

    public record UserAccount(
            String userId,
            String username,
            String employeeId,
            String displayName,
            String role,
            boolean enabled,
            java.time.LocalDateTime createdAt) {
    }
}
