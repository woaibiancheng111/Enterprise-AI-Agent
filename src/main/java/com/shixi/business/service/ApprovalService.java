package com.shixi.business.service;

import com.shixi.business.mapper.ApprovalMapper;
import com.shixi.business.mapper.ApprovalMapper.Step;
import com.shixi.business.mapper.EmployeeMapper;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.IntStream;

@Service
public class ApprovalService {
    private final ApprovalMapper mapper;
    private final EmployeeMapper employees;

    public ApprovalService(ApprovalMapper mapper, EmployeeMapper employees) {
        this.mapper = mapper;
        this.employees = employees;
    }

    static List<Step> leave(int days) {
        if (days <= 2) return plan("MANAGER");
        if (days <= 5) return plan("MANAGER", "DIRECTOR");
        return plan("MANAGER", "DIRECTOR", "HR", "HR_LEAD");
    }

    static List<Step> expense(BigDecimal amount) {
        return amount.compareTo(BigDecimal.valueOf(2000)) > 0
                ? plan("MANAGER", "DIRECTOR", "FINANCE")
                : plan("MANAGER", "FINANCE");
    }

    private static List<Step> plan(String... roles) {
        return IntStream.range(0, roles.length)
                .mapToObj(i -> new Step(i + 1, "v1", roles[i], null, null, null, null, null)).toList();
    }

    void save(String id, List<Step> steps) {
        steps.forEach(step -> mapper.append(id, step));
    }

    public record Progress(List<Step> steps, boolean canReview) {}

    Progress progress(String id, String employee, String status, List<Step> legacy) {
        List<Step> steps = mapper.steps(id);
        if (steps.isEmpty() && "PENDING".equals(status)) steps = legacy;
        Step current = current(steps);
        boolean allowed = "PENDING".equals(status) && current != null
                && eligible(CurrentUserContext.get().orElse(null), employee, current, steps);
        return new Progress(steps, allowed);
    }

    private Step current(List<Step> steps) {
        for (Step step : steps) {
            if (step.decision() == null) return step;
            if (!"APPROVED".equals(step.decision())) return null;
        }
        return null;
    }

    private boolean eligible(CurrentUser user, String applicant, Step step, List<Step> steps) {
        if (user == null || !step.role().equals(user.role()) || user.employeeId() == null
                || user.employeeId().isBlank() || user.employeeId().equalsIgnoreCase(applicant)) return false;
        for (Step prior : steps) {
            if (user.userId().equalsIgnoreCase(prior.reviewerId())
                    || user.employeeId().equalsIgnoreCase(prior.reviewerEmployee())) return false;
        }
        if ("MANAGER".equals(user.role())) {
            return user.employeeId().equalsIgnoreCase(mapper.manager(applicant));
        }
        if ("DIRECTOR".equals(user.role())) {
            var owner = employees.selectById(applicant);
            var reviewer = employees.selectById(user.employeeId());
            return owner != null && reviewer != null && owner.getDepartment() != null
                    && !owner.getDepartment().isBlank() && owner.getDepartment().equals(reviewer.getDepartment());
        }
        return true;
    }

    // Called within the application transaction. Only terminal decisions settle the balance.
    boolean terminal(String id, String applicant, List<Step> legacy, String decision, String comment, String reviewerId) {
        CurrentUser user = CurrentUserContext.require();
        List<Step> stored = mapper.steps(id);
        List<Step> steps = stored.isEmpty() ? legacy : stored;
        Step step = current(steps);
        if (step == null) throw new IllegalStateException("该申请已处理");
        if (!user.userId().equals(reviewerId) || !eligible(user, applicant, step, steps)) {
            throw new ForbiddenException("当前账号无权处理此审批节点");
        }
        if (stored.isEmpty()) save(id, steps);
        if (mapper.decide(id, step.ordinal(), step.role(), decision, reviewerId, user.employeeId(), comment.trim()) != 1) {
            throw new IllegalStateException("审批节点已变化，请刷新");
        }
        return "REJECTED".equals(decision) || step.ordinal() == steps.size();
    }
}
