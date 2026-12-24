package com.shixi.business.service;

import com.shixi.integration.OutboundEvents;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.entity.LeaveBalanceEntity;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import com.shixi.business.mapper.ApplicationIdentityLockMapper;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.business.mapper.LeaveApplicationMapper;
import com.shixi.business.mapper.LeaveBalanceMapper;
import com.shixi.business.mapper.ReimbursementApplicationMapper;
import org.springframework.dao.DuplicateKeyException;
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
import java.util.Set;
import java.util.UUID;

@Service
public class EmployeeBusinessService {
    private final OutboundEvents events;

    private static final Set<String> SUPPORTED_LEAVE_TYPES =
            Set.of("ANNUAL", "SICK", "MARRIAGE", "MATERNITY", "PERSONAL");
    private static final Set<String> SUPPORTED_REIMBURSEMENT_TYPES =
            Set.of("TRAVEL", "MEAL", "TRANSPORT", "OFFICE", "OTHER");
    private static final BigDecimal MAX_REIMBURSEMENT = new BigDecimal("9999999999.99");

    private final EmployeeMapper employeeMapper;
    private final LeaveBalanceMapper leaveBalanceMapper;
    private final LeaveApplicationMapper leaveApplicationMapper;
    private final ReimbursementApplicationMapper reimbursementApplicationMapper;
    private final ApplicationIdentityLockMapper identityLocks;

    private final ApprovalService approvals;

    public EmployeeBusinessService(
            EmployeeMapper employeeMapper,
            LeaveBalanceMapper leaveBalanceMapper,
            LeaveApplicationMapper leaveApplicationMapper,
            ReimbursementApplicationMapper reimbursementApplicationMapper,
            ApplicationIdentityLockMapper identityLocks, ApprovalService approvals,
            OutboundEvents events) {
        this.events = events;
        this.approvals = approvals;
        this.employeeMapper = employeeMapper;
        this.leaveBalanceMapper = leaveBalanceMapper;
        this.leaveApplicationMapper = leaveApplicationMapper;
        this.reimbursementApplicationMapper = reimbursementApplicationMapper;
        this.identityLocks = identityLocks;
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
        if (startDate == null || endDate == null) {
            return new LeaveApplicationResult(false, "请假日期不能为空", null);
        }
        if (startDate.isAfter(endDate)) {
            return new LeaveApplicationResult(false, "开始日期不能晚于结束日期", null);
        }
        if (startDate.getYear() < 1000 || endDate.getYear() > 9999) {
            return new LeaveApplicationResult(false, "请假日期范围超出数据库支持的年份（1000 至 9999）", null);
        }
        if (reason == null || reason.isBlank() || reason.strip().length() > 512) {
            return new LeaveApplicationResult(false, "请假原因不能为空且不能超过 512 个字符", null);
        }

        int days = Math.toIntExact(endDate.toEpochDay() - startDate.toEpochDay() + 1);
        String normalizedLeaveType = normalizeCode(leaveType);
        if (!SUPPORTED_LEAVE_TYPES.contains(normalizedLeaveType)) {
            return new LeaveApplicationResult(false, "请假类型不支持：" + normalizedLeaveType, null);
        }
        boolean reserveBalance = !"PERSONAL".equals(normalizedLeaveType);
        // 唯一索引无法表达日期区间重叠。先锁员工行，同一员工的请假提交在事务内串行执行。
        if (employeeMapper.lockEmployeeId(normalizedEmployeeId) == null) {
            return new LeaveApplicationResult(false, "员工不存在", null);
        }
        LeaveApplicationEntity existingLeave = findOverlappingLeave(
                normalizedEmployeeId, startDate, endDate);
        if (existingLeave != null) {
            return duplicateLeave(existingLeave);
        }
        if (reserveBalance) {
            LeaveBalanceEntity balance = leaveBalanceMapper.selectById(normalizedEmployeeId);
            if (balance == null) {
                return new LeaveApplicationResult(false, "该员工没有配置假期余额", null);
            }
            int availableDays = availableDays(balance, normalizedLeaveType);
            if (days > availableDays) {
                return new LeaveApplicationResult(false,
                        "假期余额不足，可用" + availableDays + "天，申请" + days + "天", null);
            }
        }

        String applicationId = nextApplicationId("L");
        String leaveKey = ApplicationIdentity.leaveKey(
                normalizedEmployeeId, normalizedLeaveType, startDate, endDate);
        LeaveApplicationResult lostRace = claimLeave(leaveKey, applicationId,
                normalizedEmployeeId, startDate, endDate);
        if (lostRace != null) {
            return lostRace;
        }
        boolean reserved = false;
        if (reserveBalance) {
            LeaveBalanceEntity balance = leaveBalanceMapper.selectById(normalizedEmployeeId);
            int availableDays = availableDays(balance, normalizedLeaveType);
            if (leaveBalanceMapper.reserve(normalizedEmployeeId, normalizedLeaveType, days) != 1) {
                identityLocks.deleteByApplicationId(applicationId);
                return new LeaveApplicationResult(false,
                        "假期余额不足，可用" + availableDays + "天，申请" + days + "天", null);
            }
            reserved = true;
        }

        LeaveApplicationEntity application = new LeaveApplicationEntity(
                applicationId,
                normalizedEmployeeId,
                normalizedLeaveType,
                startDate,
                endDate,
                days,
                reason.strip(),
                "PENDING",
                LocalDate.now(),
                null,
                null,
                null,
                reserveBalance
        );
        try {
            leaveApplicationMapper.insert(application);
        } catch (DuplicateKeyException duplicate) {
            identityLocks.deleteByApplicationId(applicationId);
            if (reserved) {
                leaveBalanceMapper.release(normalizedEmployeeId, normalizedLeaveType, days);
            }
            LeaveApplicationEntity winner = findOverlappingLeave(
                    normalizedEmployeeId, startDate, endDate);
            if (winner != null) {
                return duplicateLeave(winner);
            }
            throw duplicate;
        }
        approvals.save(applicationId, ApprovalService.leave(days));
        events.leave(application, "SUBMITTED");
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
        BigDecimal decimalAmount = Double.isFinite(amount) ? BigDecimal.valueOf(amount) : null;
        return applyReimbursement(employeeId, type, decimalAmount, description, invoiceNumber);
    }

    @Transactional
    public ReimbursementResult applyReimbursement(String employeeId, String type, BigDecimal amount,
                                                  String description, String invoiceNumber) {
        String normalizedEmployeeId = normalizeEmployeeId(employeeId);
        if (employeeMapper.selectById(normalizedEmployeeId) == null) {
            return new ReimbursementResult(false, "员工不存在", null);
        }
        String normalizedType = normalizeCode(type);
        if (!SUPPORTED_REIMBURSEMENT_TYPES.contains(normalizedType)) {
            return new ReimbursementResult(false, "报销类型不支持：" + normalizedType, null);
        }
        if (amount == null || amount.signum() <= 0) {
            return new ReimbursementResult(false, "报销金额必须大于0", null);
        }
        if (amount.compareTo(MAX_REIMBURSEMENT) > 0 || amount.stripTrailingZeros().scale() > 2) {
            return new ReimbursementResult(false, "报销金额不能超过 9999999999.99 元，最多保留两位小数", null);
        }
        if (description == null || description.isBlank() || description.strip().length() > 512) {
            return new ReimbursementResult(false, "报销说明不能为空且不能超过 512 个字符", null);
        }
        String invoice = invoiceNumber == null || invoiceNumber.isBlank() ? null : invoiceNumber.strip();
        if (invoice != null && invoice.length() > 128) {
            return new ReimbursementResult(false, "发票号码不能超过 128 个字符", null);
        }

        BigDecimal normalizedAmount = amount.setScale(2);
        String normalizedDescription = description.strip();
        ReimbursementApplicationEntity existingExpense = findActiveReimbursement(
                normalizedEmployeeId, normalizedType, normalizedAmount, normalizedDescription);
        if (existingExpense != null) {
            return duplicateReimbursement(existingExpense, false);
        }
        if (invoice != null) {
            ReimbursementApplicationEntity existingInvoice = findActiveInvoice(normalizedEmployeeId, invoice);
            if (existingInvoice != null) {
                return duplicateReimbursement(existingInvoice, true);
            }
        }

        String applicationId = nextApplicationId("R");
        ReimbursementResult lostRace = claimReimbursement(applicationId, normalizedEmployeeId,
                normalizedType, normalizedAmount, normalizedDescription, invoice);
        if (lostRace != null) {
            return lostRace;
        }
        ReimbursementApplicationEntity application = new ReimbursementApplicationEntity(
                applicationId,
                normalizedEmployeeId,
                normalizedType,
                normalizedAmount,
                normalizedDescription,
                invoice,
                "PENDING",
                LocalDate.now(),
                null,
                null,
                null
        );
        try {
            reimbursementApplicationMapper.insert(application);
        } catch (DuplicateKeyException duplicate) {
            identityLocks.deleteByApplicationId(applicationId);
            ReimbursementApplicationEntity winner = findActiveReimbursement(
                    normalizedEmployeeId, normalizedType, normalizedAmount, normalizedDescription);
            if (winner != null) {
                return duplicateReimbursement(winner, false);
            }
            if (invoice != null) {
                ReimbursementApplicationEntity invoiceWinner = findActiveInvoice(normalizedEmployeeId, invoice);
                if (invoiceWinner != null) {
                    return duplicateReimbursement(invoiceWinner, true);
                }
            }
            throw duplicate;
        }
        approvals.save(applicationId, ApprovalService.expense(amount));
        events.reimbursement(application, "SUBMITTED");
        return new ReimbursementResult(true, "报销申请已提交，请等待审批", applicationId);
    }

    @Transactional(readOnly = true)
    public Optional<ReimbursementApplicationEntity> findReimbursementApplication(String applicationId) {
        return Optional.ofNullable(reimbursementApplicationMapper.selectById(normalizeCode(applicationId)));
    }

    @Transactional(readOnly = true)
    public WorkflowApplication getSubmittedApplication(String applicationId) {
        Optional<WorkflowApplication> application = applicationId.startsWith("L")
                ? findLeaveApplication(applicationId).map(this::toWorkflowApplication)
                : findReimbursementApplication(applicationId).map(this::toWorkflowApplication);
        return application.orElseThrow(() -> new IllegalStateException("提交的申请不存在"));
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
        String leaveType = application.getLeaveType();
        if (!SUPPORTED_LEAVE_TYPES.contains(leaveType) || application.getDays() <= 0) {
            throw new IllegalStateException("请假类型或天数异常，请先核实申请");
        }
        if (!approvals.terminal(application.getApplicationId(), application.getEmployeeId(),
                ApprovalService.leave(application.getDays()), normalizedDecision, comment, reviewerId)) {
            events.leave(application, "STEP_APPROVED");
            return new ReviewResult(true, "本节点已通过，等待下一节点审批", toWorkflowApplication(application));
        }
        boolean usesBalance = !"PERSONAL".equals(leaveType);
        boolean alreadyReserved = usesBalance && application.isBalanceReserved();
        boolean keepReserved = usesBalance && "APPROVED".equals(normalizedDecision);
        if (leaveApplicationMapper.reviewIfPending(application.getApplicationId(), normalizedDecision,
                keepReserved, reviewerId, comment.trim()) != 1) {
            throw new IllegalStateException("该申请已被其他审批人处理");
        }
        if (keepReserved && !alreadyReserved) {
            if (leaveBalanceMapper.reserve(application.getEmployeeId(), leaveType, application.getDays()) != 1) {
                throw new IllegalStateException("假期余额不足，无法通过该申请");
            }
        } else if (!keepReserved && alreadyReserved) {
            if (leaveBalanceMapper.release(application.getEmployeeId(), leaveType, application.getDays()) != 1) {
                throw new IllegalStateException("退还假期余额失败，请核实员工余额");
            }
        }
        application = leaveApplicationMapper.selectById(application.getApplicationId());
        if ("REJECTED".equals(normalizedDecision)) {
            identityLocks.deleteByApplicationId(application.getApplicationId());
        }
        events.leave(application, normalizedDecision);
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
        if (!approvals.terminal(application.getApplicationId(), application.getEmployeeId(),
                ApprovalService.expense(application.getAmount()), normalizedDecision, comment, reviewerId)) {
            events.reimbursement(application, "STEP_APPROVED");
            return new ReviewResult(true, "本节点已通过，等待下一节点审批", toWorkflowApplication(application));
        }
        if (reimbursementApplicationMapper.reviewIfPending(application.getApplicationId(), normalizedDecision, reviewerId, comment.trim()) != 1) {
            throw new IllegalStateException("该申请已被其他审批人处理");
        }
        application = reimbursementApplicationMapper.selectById(application.getApplicationId());
        if ("REJECTED".equals(normalizedDecision)) {
            identityLocks.deleteByApplicationId(application.getApplicationId());
        } else if (application.getInvoiceNumber() != null && !application.getInvoiceNumber().isBlank()) {
            // 已通过且带发票号的报销改由发票身份占用；无发票的已通过报销继续挡住相同费用。
            identityLocks.deleteKind(ApplicationIdentity.REIMBURSEMENT, application.getApplicationId());
        }
        events.reimbursement(application, normalizedDecision);
        return new ReviewResult(true, "报销申请已" + decisionLabel(normalizedDecision), toWorkflowApplication(application));
    }

    private LeaveApplicationEntity findOverlappingLeave(String employeeId, LocalDate startDate, LocalDate endDate) {
        // REPEATABLE READ 下普通查询看不到并发事务刚提交的请假，重叠检查必须用锁定读。
        List<LeaveApplicationEntity> matches = leaveApplicationMapper.lockOverlappingActive(
                employeeId, startDate, endDate);
        return matches == null || matches.isEmpty() ? null : matches.getFirst();
    }

    private ReimbursementApplicationEntity findActiveReimbursement(String employeeId, String type,
                                                                  BigDecimal amount, String description) {
        List<ReimbursementApplicationEntity> matches = reimbursementApplicationMapper.selectList(
                new LambdaQueryWrapper<ReimbursementApplicationEntity>()
                        .eq(ReimbursementApplicationEntity::getEmployeeId, employeeId)
                        .eq(ReimbursementApplicationEntity::getType, type)
                        .eq(ReimbursementApplicationEntity::getAmount, amount)
                        .eq(ReimbursementApplicationEntity::getDescription, description)
                        .and(wrapper -> wrapper
                                .eq(ReimbursementApplicationEntity::getStatus, "PENDING")
                                .or(approved -> approved
                                        .eq(ReimbursementApplicationEntity::getStatus, "APPROVED")
                                        .and(invoice -> invoice
                                                .isNull(ReimbursementApplicationEntity::getInvoiceNumber)
                                                .or()
                                                .eq(ReimbursementApplicationEntity::getInvoiceNumber, ""))))
                        .orderByAsc(ReimbursementApplicationEntity::getApplyDate)
                        .orderByAsc(ReimbursementApplicationEntity::getApplicationId));
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private ReimbursementApplicationEntity findActiveInvoice(String employeeId, String invoiceNumber) {
        List<ReimbursementApplicationEntity> matches = reimbursementApplicationMapper.selectList(
                new LambdaQueryWrapper<ReimbursementApplicationEntity>()
                        .eq(ReimbursementApplicationEntity::getEmployeeId, employeeId)
                        .eq(ReimbursementApplicationEntity::getInvoiceNumber, invoiceNumber)
                        .in(ReimbursementApplicationEntity::getStatus, "PENDING", "APPROVED")
                        .orderByAsc(ReimbursementApplicationEntity::getApplyDate)
                        .orderByAsc(ReimbursementApplicationEntity::getApplicationId));
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private LeaveApplicationResult claimLeave(String leaveKey, String applicationId, String employeeId,
                                              LocalDate startDate, LocalDate endDate) {
        if (tryInsertLock(ApplicationIdentity.LEAVE, leaveKey, applicationId)) {
            return null;
        }
        LeaveApplicationEntity existing = resolveLeaveConflict(leaveKey, employeeId, startDate, endDate);
        if (existing != null) {
            return duplicateLeave(existing);
        }
        if (tryInsertLock(ApplicationIdentity.LEAVE, leaveKey, applicationId)) {
            return null;
        }
        existing = resolveLeaveConflict(leaveKey, employeeId, startDate, endDate);
        if (existing != null) {
            return duplicateLeave(existing);
        }
        throw new IllegalStateException("相同请假申请正在提交，请稍后查看已有申请");
    }

    private LeaveApplicationEntity resolveLeaveConflict(String leaveKey, String employeeId,
                                                        LocalDate startDate, LocalDate endDate) {
        // REPEATABLE READ 下普通查询看不到并发事务刚提交的申请，冲突后必须用锁定读。
        String holder = identityLocks.lockApplicationId(ApplicationIdentity.LEAVE, leaveKey);
        if (holder != null) {
            LeaveApplicationEntity held = leaveApplicationMapper.lockById(holder);
            if (held != null && ("PENDING".equals(held.getStatus()) || "APPROVED".equals(held.getStatus()))) {
                return held;
            }
            identityLocks.deleteKey(ApplicationIdentity.LEAVE, leaveKey);
        }
        return findOverlappingLeave(employeeId, startDate, endDate);
    }

    private ReimbursementResult claimReimbursement(String applicationId, String employeeId, String type,
                                                   BigDecimal amount, String description, String invoice) {
        String expenseKey = ApplicationIdentity.reimbursementKey(employeeId, type, amount, description);
        if (!tryInsertLock(ApplicationIdentity.REIMBURSEMENT, expenseKey, applicationId)) {
            ReimbursementApplicationEntity existing = resolveExpenseConflict(
                    expenseKey, employeeId, type, amount, description);
            if (existing != null) {
                return duplicateReimbursement(existing, false);
            }
            if (!tryInsertLock(ApplicationIdentity.REIMBURSEMENT, expenseKey, applicationId)) {
                existing = resolveExpenseConflict(expenseKey, employeeId, type, amount, description);
                if (existing != null) {
                    return duplicateReimbursement(existing, false);
                }
                throw new IllegalStateException("相同报销申请正在提交，请稍后查看已有申请");
            }
        }
        if (invoice == null) {
            return null;
        }
        String invoiceKey = ApplicationIdentity.invoiceKey(employeeId, invoice);
        if (tryInsertLock(ApplicationIdentity.REIMBURSEMENT_INVOICE, invoiceKey, applicationId)) {
            return null;
        }
        identityLocks.deleteKind(ApplicationIdentity.REIMBURSEMENT, applicationId);
        ReimbursementApplicationEntity existingInvoice = findActiveInvoice(employeeId, invoice);
        if (existingInvoice != null) {
            return duplicateReimbursement(existingInvoice, true);
        }
        String holder = identityLocks.lockApplicationId(ApplicationIdentity.REIMBURSEMENT_INVOICE, invoiceKey);
        if (holder != null) {
            ReimbursementApplicationEntity held = reimbursementApplicationMapper.lockById(holder);
            if (held != null && ("PENDING".equals(held.getStatus()) || "APPROVED".equals(held.getStatus()))) {
                return duplicateReimbursement(held, true);
            }
            identityLocks.deleteKey(ApplicationIdentity.REIMBURSEMENT_INVOICE, invoiceKey);
        }
        if (tryInsertLock(ApplicationIdentity.REIMBURSEMENT, expenseKey, applicationId)
                && tryInsertLock(ApplicationIdentity.REIMBURSEMENT_INVOICE, invoiceKey, applicationId)) {
            return null;
        }
        identityLocks.deleteByApplicationId(applicationId);
        existingInvoice = findActiveInvoice(employeeId, invoice);
        if (existingInvoice != null) {
            return duplicateReimbursement(existingInvoice, true);
        }
        throw new IllegalStateException("相同报销申请正在提交，请稍后查看已有申请");
    }

    private ReimbursementApplicationEntity resolveExpenseConflict(String expenseKey, String employeeId, String type,
                                                                 BigDecimal amount, String description) {
        String holder = identityLocks.lockApplicationId(ApplicationIdentity.REIMBURSEMENT, expenseKey);
        if (holder != null) {
            ReimbursementApplicationEntity held = reimbursementApplicationMapper.lockById(holder);
            if (held != null && occupiesExpenseIdentity(held)) {
                return held;
            }
            identityLocks.deleteKey(ApplicationIdentity.REIMBURSEMENT, expenseKey);
        }
        return findActiveReimbursement(employeeId, type, amount, description);
    }

    private boolean occupiesExpenseIdentity(ReimbursementApplicationEntity application) {
        if ("PENDING".equals(application.getStatus())) {
            return true;
        }
        String invoice = application.getInvoiceNumber();
        return "APPROVED".equals(application.getStatus()) && (invoice == null || invoice.isBlank());
    }

    private boolean tryInsertLock(String kind, String identityKey, String applicationId) {
        try {
            identityLocks.insert(kind, identityKey, applicationId);
            return true;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    private LeaveApplicationResult duplicateLeave(LeaveApplicationEntity existing) {
        return new LeaveApplicationResult(false,
                ApplicationIdentity.duplicateLeaveMessage(existing.getApplicationId(), existing.getStatus()),
                existing.getApplicationId());
    }

    private ReimbursementResult duplicateReimbursement(ReimbursementApplicationEntity existing, boolean invoice) {
        String message = invoice
                ? ApplicationIdentity.duplicateInvoiceMessage(existing.getApplicationId(), existing.getStatus())
                : ApplicationIdentity.duplicateReimbursementMessage(existing.getApplicationId(), existing.getStatus());
        return new ReimbursementResult(false, message, existing.getApplicationId());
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
        if (comment == null || comment.isBlank() || comment.trim().length() > 512) {
            throw new IllegalArgumentException("审批意见不能为空且不能超过 512 个字符");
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
                application.getReviewedAt(),
                approvals.progress(application.getApplicationId(), application.getEmployeeId(), application.getStatus(),
                        ApprovalService.leave(application.getDays()))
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
                application.getReviewedAt(),
                approvals.progress(application.getApplicationId(), application.getEmployeeId(), application.getStatus(),
                        ApprovalService.expense(application.getAmount()))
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
            LocalDateTime reviewedAt, ApprovalService.Progress approval) {
    }

    public record ReviewResult(boolean success, String message, WorkflowApplication application) {
    }
}
