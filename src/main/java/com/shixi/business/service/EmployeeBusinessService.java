package com.shixi.business.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.entity.LeaveBalanceEntity;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.LeaveBalanceMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class EmployeeBusinessService {

    private static final java.util.Set<String> SUPPORTED_LEAVE_TYPES =
            java.util.Set.of("ANNUAL", "SICK", "MARRIAGE", "MATERNITY", "PERSONAL");

    private final EmployeeMapper employeeMapper;
    private final LeaveBalanceMapper leaveBalanceMapper;
    private final LeaveApplicationMapper leaveApplicationMapper;
    private final ReimbursementApplicationMapper reimbursementApplicationMapper;

    public EmployeeBusinessService(
            EmployeeMapper employeeMapper,
            LeaveBalanceMapper leaveBalanceMapper,
            LeaveApplicationMapper leaveApplicationMapper,
            ReimbursementApplicationMapper reimbursementApplicationMapper) {
        this.employeeMapper = employeeMapper;
        this.leaveBalanceMapper = leaveBalanceMapper;
        this.leaveApplicationMapper = leaveApplicationMapper;
        this.reimbursementApplicationMapper = reimbursementApplicationMapper;
    }

    @Transactional(readOnly = true)
    public Optional<EmployeeEntity> findEmployee(String employeeId) {
        return Optional.ofNullable(employeeMapper.selectById(normalizeEmployeeId(employeeId)));
    }

    @Transactional(readOnly = true)
    public List<String> findEmployeeIdsByName(String name) {
        return employeeMapper.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                        .eq(EmployeeEntity::getName, name))
                .stream()
                .map(EmployeeEntity::getEmployeeId)
                .sorted()
                .toList();
    }

    @Transactional(readOnly = true)
    public List<String> findEmployeeIdsByDepartment(String department) {
        return employeeMapper.selectList(new LambdaQueryWrapper<EmployeeEntity>()
                        .eq(EmployeeEntity::getDepartment, department))
                .stream()
                .map(EmployeeEntity::getEmployeeId)
                .sorted()
                .toList();
    }

    @Transactional(readOnly = true)
    public List<EmployeeEntity> listEmployees(String keyword, String department) {
        LambdaQueryWrapper<EmployeeEntity> query = new LambdaQueryWrapper<EmployeeEntity>()
                .orderByAsc(EmployeeEntity::getDepartment)
                .orderByAsc(EmployeeEntity::getEmployeeId);
        if (keyword != null && !keyword.isBlank()) {
            String normalizedKeyword = keyword.trim();
            query.and(wrapper -> wrapper
                    .like(EmployeeEntity::getEmployeeId, normalizedKeyword)
                    .or()
                    .like(EmployeeEntity::getName, normalizedKeyword)
                    .or()
                    .like(EmployeeEntity::getEmail, normalizedKeyword)
                    .or()
                    .like(EmployeeEntity::getPosition, normalizedKeyword));
        }
        if (department != null && !department.isBlank() && !"all".equalsIgnoreCase(department)) {
            query.eq(EmployeeEntity::getDepartment, department.trim());
        }
        return employeeMapper.selectList(query);
    }

    @Transactional(readOnly = true)
    public Optional<LeaveBalanceEntity> findLeaveBalance(String employeeId) {
        return Optional.ofNullable(leaveBalanceMapper.selectById(normalizeEmployeeId(employeeId)));
    }

    @Transactional
    public LeaveApplicationResult applyLeave(String employeeId, String leaveType,
                                             LocalDate startDate, LocalDate endDate, String reason) {
        String normalizedEmployeeId = normalizeEmployeeId(employeeId);
        if (employeeMapper.selectById(normalizedEmployeeId) == null) {
            return new LeaveApplicationResult(false, "员工不存在", null);
        }
        if (startDate.isAfter(endDate)) {
            return new LeaveApplicationResult(false, "开始日期不能晚于结束日期", null);
        }

        int days = (int) (endDate.toEpochDay() - startDate.toEpochDay()) + 1;
        String normalizedLeaveType = normalizeCode(leaveType);
        if (!SUPPORTED_LEAVE_TYPES.contains(normalizedLeaveType)) {
            return new LeaveApplicationResult(false, "请假类型不支持：" + normalizedLeaveType, null);
        }
        if (!"PERSONAL".equals(normalizedLeaveType)) {
            LeaveBalanceEntity balance = leaveBalanceMapper.selectById(normalizedEmployeeId);
            if (balance == null) {
                return new LeaveApplicationResult(false, "该员工没有配置假期余额", null);
            }
            int availableDays = availableDays(balance, normalizedLeaveType);
            if (days > availableDays || leaveBalanceMapper.reserve(normalizedEmployeeId, normalizedLeaveType, days) != 1) {
                return new LeaveApplicationResult(false,
                        "假期余额不足，可用" + availableDays + "天，申请" + days + "天", null);
            }
        }

        String applicationId = nextApplicationId("L");
        LeaveApplicationEntity application = new LeaveApplicationEntity(
                applicationId,
                normalizedEmployeeId,
                normalizedLeaveType,
                startDate,
                endDate,
                days,
                reason,
                "PENDING",
                LocalDate.now(),
                null,
                null,
                null
        );
        leaveApplicationMapper.insert(application);
        return new LeaveApplicationResult(true, "申请已提交，请等待审批", applicationId);
    }

    @Transactional(readOnly = true)
    public Optional<LeaveApplicationEntity> findLeaveApplication(String applicationId) {
        return Optional.ofNullable(leaveApplicationMapper.selectById(normalizeCode(applicationId)));
    }

    @Transactional(readOnly = true)
    public List<LeaveApplicationEntity> findLeaveApplicationsByEmployee(String employeeId) {
        return leaveApplicationMapper.selectList(new LambdaQueryWrapper<LeaveApplicationEntity>()
                .eq(LeaveApplicationEntity::getEmployeeId, normalizeEmployeeId(employeeId))
                .orderByDesc(LeaveApplicationEntity::getApplyDate)
                .orderByDesc(LeaveApplicationEntity::getApplicationId));
    }

    @Transactional
    public ReimbursementResult applyReimbursement(String employeeId, String type, double amount,
                                                  String description, String invoiceNumber) {
        String normalizedEmployeeId = normalizeEmployeeId(employeeId);
        if (employeeMapper.selectById(normalizedEmployeeId) == null) {
            return new ReimbursementResult(false, "员工不存在", null);
        }
        if (amount <= 0) {
            return new ReimbursementResult(false, "报销金额必须大于0", null);
        }

        String applicationId = nextApplicationId("R");
        ReimbursementApplicationEntity application = new ReimbursementApplicationEntity(
                applicationId,
                normalizedEmployeeId,
                normalizeCode(type),
                BigDecimal.valueOf(amount),
                description,
                invoiceNumber,
                "PENDING",
                LocalDate.now(),
                null,
                null,
                null
        );
        reimbursementApplicationMapper.insert(application);
        return new ReimbursementResult(true, "报销申请已提交，请等待审批", applicationId);
    }

    @Transactional(readOnly = true)
    public Optional<ReimbursementApplicationEntity> findReimbursementApplication(String applicationId) {
        return Optional.ofNullable(reimbursementApplicationMapper.selectById(normalizeCode(applicationId)));
    }

    @Transactional(readOnly = true)
    public List<String> findAllDepartments() {
        return employeeMapper.selectList(null).stream()
                .map(EmployeeEntity::getDepartment)
                .distinct()
                .sorted(Comparator.naturalOrder())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<WorkflowApplication> listWorkflowApplicationsByEmployee(String employeeId) {
        String normalizedEmployeeId = normalizeEmployeeId(employeeId);
        List<WorkflowApplication> applications = new ArrayList<>();
        applications.addAll(leaveApplicationMapper.selectList(new LambdaQueryWrapper<LeaveApplicationEntity>()
                        .eq(LeaveApplicationEntity::getEmployeeId, normalizedEmployeeId)
                        .orderByDesc(LeaveApplicationEntity::getApplyDate)
                        .orderByDesc(LeaveApplicationEntity::getApplicationId))
                .stream()
                .map(this::toWorkflowApplication)
                .toList());
        applications.addAll(reimbursementApplicationMapper.selectList(new LambdaQueryWrapper<ReimbursementApplicationEntity>()
                        .eq(ReimbursementApplicationEntity::getEmployeeId, normalizedEmployeeId)
                        .orderByDesc(ReimbursementApplicationEntity::getApplyDate)
                        .orderByDesc(ReimbursementApplicationEntity::getApplicationId))
                .stream()
                .map(this::toWorkflowApplication)
                .toList());
        applications.sort(Comparator
                .comparing(WorkflowApplication::applyDate, Comparator.reverseOrder())
                .thenComparing(WorkflowApplication::applicationId, Comparator.reverseOrder()));
        return applications;
    }

    @Transactional(readOnly = true)
    public List<WorkflowApplication> listWorkflowApplications(String type, String status) {
        String normalizedType = normalizeFilter(type, "ALL");
        String normalizedStatus = normalizeFilter(status, "ALL");
        List<WorkflowApplication> applications = new ArrayList<>();

        if ("ALL".equals(normalizedType) || "LEAVE".equals(normalizedType)) {
            LambdaQueryWrapper<LeaveApplicationEntity> query = new LambdaQueryWrapper<LeaveApplicationEntity>()
                    .orderByDesc(LeaveApplicationEntity::getApplyDate)
                    .orderByDesc(LeaveApplicationEntity::getApplicationId);
            if (!"ALL".equals(normalizedStatus)) {
                query.eq(LeaveApplicationEntity::getStatus, normalizedStatus);
            }
            applications.addAll(leaveApplicationMapper.selectList(query).stream()
                    .map(this::toWorkflowApplication)
                    .toList());
        }

        if ("ALL".equals(normalizedType) || "REIMBURSEMENT".equals(normalizedType)) {
            LambdaQueryWrapper<ReimbursementApplicationEntity> query = new LambdaQueryWrapper<ReimbursementApplicationEntity>()
                    .orderByDesc(ReimbursementApplicationEntity::getApplyDate)
                    .orderByDesc(ReimbursementApplicationEntity::getApplicationId);
            if (!"ALL".equals(normalizedStatus)) {
                query.eq(ReimbursementApplicationEntity::getStatus, normalizedStatus);
            }
            applications.addAll(reimbursementApplicationMapper.selectList(query).stream()
                    .map(this::toWorkflowApplication)
                    .toList());
        }

        applications.sort(Comparator
                .comparing(WorkflowApplication::applyDate, Comparator.reverseOrder())
                .thenComparing(WorkflowApplication::applicationId, Comparator.reverseOrder()));
        return applications;
    }

    @Transactional
    public ReviewResult reviewLeaveApplication(String applicationId, String decision, String comment, String reviewerId) {
        LeaveApplicationEntity application = leaveApplicationMapper.selectById(normalizeCode(applicationId));
        if (application == null) {
            throw new IllegalArgumentException("请假申请不存在");
        }
        String normalizedDecision = normalizeDecision(decision);
        applyReview(application.getStatus(), normalizedDecision, comment);
        if (leaveApplicationMapper.reviewIfPending(application.getApplicationId(), normalizedDecision, reviewerId, comment.trim()) != 1) {
            throw new IllegalStateException("该申请已被其他审批人处理");
        }
        if ("REJECTED".equals(normalizedDecision) && !"PERSONAL".equals(application.getLeaveType())) {
            leaveBalanceMapper.release(application.getEmployeeId(), application.getLeaveType(), application.getDays());
        }
        application = leaveApplicationMapper.selectById(application.getApplicationId());
        return new ReviewResult(true, "请假申请已" + decisionLabel(normalizedDecision), toWorkflowApplication(application));
    }

    @Transactional
    public ReviewResult reviewReimbursementApplication(String applicationId, String decision, String comment, String reviewerId) {
        ReimbursementApplicationEntity application = reimbursementApplicationMapper.selectById(normalizeCode(applicationId));
        if (application == null) {
            throw new IllegalArgumentException("报销申请不存在");
        }
        String normalizedDecision = normalizeDecision(decision);
        applyReview(application.getStatus(), normalizedDecision, comment);
        if (reimbursementApplicationMapper.reviewIfPending(application.getApplicationId(), normalizedDecision, reviewerId, comment.trim()) != 1) {
            throw new IllegalStateException("该申请已被其他审批人处理");
        }
        application = reimbursementApplicationMapper.selectById(application.getApplicationId());
        return new ReviewResult(true, "报销申请已" + decisionLabel(normalizedDecision), toWorkflowApplication(application));
    }

    private int availableDays(LeaveBalanceEntity balance, String leaveType) {
        return switch (leaveType) {
            case "ANNUAL" -> balance.getAnnualLeave();
            case "SICK" -> balance.getSickLeave();
            case "MARRIAGE" -> balance.getMarriageLeave();
            case "MATERNITY" -> balance.getMaternityLeave();
            default -> Integer.MAX_VALUE;
        };
    }

    private String nextApplicationId(String prefix) {
        return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    private String normalizeEmployeeId(String employeeId) {
        return normalizeCode(employeeId);
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeFilter(String value, String defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private void applyReview(String currentStatus, String decision, String comment) {
        if (!"PENDING".equals(currentStatus)) {
            throw new IllegalStateException("非待审批状态不能重复审批");
        }
        normalizeDecision(decision);
        if (comment == null || comment.isBlank()) {
            throw new IllegalArgumentException("审批意见不能为空");
        }
    }

    private String normalizeDecision(String decision) {
        String normalizedDecision = normalizeCode(decision);
        if (!"APPROVED".equals(normalizedDecision) && !"REJECTED".equals(normalizedDecision)) {
            throw new IllegalArgumentException("审批结果只能是 APPROVED 或 REJECTED");
        }
        return normalizedDecision;
    }

    private String decisionLabel(String decision) {
        return "APPROVED".equals(decision) ? "通过" : "驳回";
    }

    private WorkflowApplication toWorkflowApplication(LeaveApplicationEntity application) {
        EmployeeEntity employee = employeeMapper.selectById(application.getEmployeeId());
        return new WorkflowApplication(
                "leave",
                application.getApplicationId(),
                application.getEmployeeId(),
                employee == null ? "" : employee.getName(),
                employee == null ? "" : employee.getDepartment(),
                application.getLeaveType(),
                application.getStartDate(),
                application.getEndDate(),
                application.getDays(),
                null,
                application.getReason(),
                null,
                application.getStatus(),
                application.getApplyDate(),
                application.getReviewerId(),
                application.getReviewComment(),
                application.getReviewedAt()
        );
    }

    private WorkflowApplication toWorkflowApplication(ReimbursementApplicationEntity application) {
        EmployeeEntity employee = employeeMapper.selectById(application.getEmployeeId());
        return new WorkflowApplication(
                "reimbursement",
                application.getApplicationId(),
                application.getEmployeeId(),
                employee == null ? "" : employee.getName(),
                employee == null ? "" : employee.getDepartment(),
                application.getType(),
                null,
                null,
                null,
                application.getAmount(),
                application.getDescription(),
                application.getInvoiceNumber(),
                application.getStatus(),
                application.getApplyDate(),
                application.getReviewerId(),
                application.getReviewComment(),
                application.getReviewedAt()
        );
    }

    public record LeaveApplicationResult(boolean success, String message, String applicationId) {
    }

    public record ReimbursementResult(boolean success, String message, String applicationId) {
    }

    public record WorkflowApplication(
            String type,
            String applicationId,
            String employeeId,
            String employeeName,
            String department,
            String applicationType,
            LocalDate startDate,
            LocalDate endDate,
            Integer days,
            BigDecimal amount,
            String description,
            String invoiceNumber,
            String status,
            LocalDate applyDate,
            String reviewerId,
            String reviewComment,
            LocalDateTime reviewedAt) {
    }

    public record ReviewResult(boolean success, String message, WorkflowApplication application) {
    }
}
