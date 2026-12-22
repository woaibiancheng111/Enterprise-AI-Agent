package com.shixi.gateway;

import com.shixi.business.entity.EmployeeEntity;
import com.shixi.business.service.EmployeeBusinessService;
import com.shixi.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class EmployeeTargetResolver {

    private static final Pattern EMPLOYEE_ID_PATTERN =
            Pattern.compile("(?<![A-Za-z0-9_-])E\\d{3,31}(?![A-Za-z0-9_-])", Pattern.CASE_INSENSITIVE);
    private static final Pattern EXPLICIT_EMPLOYEE_ID = Pattern.compile(
            "(?:工号|员工编号|员工ID)\\s*[:：]?\\s*([A-Za-z0-9][A-Za-z0-9_-]{0,31})(?![A-Za-z0-9_-])", Pattern.CASE_INSENSITIVE);
    private static final String BUSINESS_WORDS =
            "假期余额|年假余额|假期|年假|病假|事假|婚假|产假|余额|基本信息|员工信息|个人资料|员工资料|报销|请假|申请|办理|邮箱|电话";
    private static final Pattern EMPLOYEE_NAME_PATTERN = Pattern.compile(
            "员工\\s*([\\u4e00-\\u9fa5]{2,4}?)(?=(?:的)?(?:" + BUSINESS_WORDS + ")|$)"
    );
    private static final Pattern ACTION_NAME_PATTERN = Pattern.compile(
            "(?:查询|查看|查|帮|给|替|为)\\s*(?:一下)?(?:员工)?\\s*([\\u4e00-\\u9fa5]{2,4}?)(?=(?:的)?(?:" + BUSINESS_WORDS + "))"
    );
    private static final Pattern POSSESSIVE_NAME_PATTERN = Pattern.compile(
            "([\\u4e00-\\u9fa5]{2,4})的(?:" + BUSINESS_WORDS + ")"
    );
    private static final Set<String> NON_NAME_WORDS = Set.of(
            "员工", "假期", "年假", "病假", "婚假", "产假", "事假", "余额", "信息", "基本",
            "查询", "查看", "帮我", "申请", "办理", "报销", "今天", "明天", "后天", "工作",
            "流程", "制度", "政策", "我的", "自己", "本人", "一下"
    );

    private final EmployeeBusinessService employeeBusinessService;

    public EmployeeTargetResolver(EmployeeBusinessService employeeBusinessService) {
        this.employeeBusinessService = employeeBusinessService;
    }

    public Resolution resolve(CurrentUser user, String message) {
        if (message == null || message.isBlank()) {
            return Resolution.missing("请明确指定员工姓名或员工编号");
        }

        Matcher explicitId = EXPLICIT_EMPLOYEE_ID.matcher(message);
        if (explicitId.find()) {
            return resolveById(explicitId.group(1));
        }
        Matcher employeeIdMatcher = EMPLOYEE_ID_PATTERN.matcher(message);
        if (employeeIdMatcher.find()) {
            return resolveById(employeeIdMatcher.group());
        }

        Resolution nameResolution = resolveByName(message);
        if (nameResolution.status() != ResolutionStatus.MISSING) {
            return nameResolution;
        }

        if (containsSelfReference(message)) {
            return resolveSelf(user);
        }

        return Resolution.missing("请明确指定员工姓名或员工编号");
    }

    public Resolution resolveById(String employeeId) {
        String normalizedId = employeeId == null ? "" : employeeId.trim().toUpperCase(Locale.ROOT);
        if (normalizedId.isBlank()) {
            return Resolution.missing("请明确指定员工姓名或员工编号");
        }
        return employeeBusinessService.findEmployee(normalizedId)
                .map(employee -> Resolution.resolved(employee.getEmployeeId(), employee.getName()))
                .orElseGet(() -> Resolution.notFound(normalizedId, null,
                        "未找到员工 " + normalizedId + "，请检查员工编号"));
    }

    public Optional<EmployeeTarget> findById(String employeeId) {
        if (employeeId == null || employeeId.isBlank()) {
            return Optional.empty();
        }
        return employeeBusinessService.findEmployee(employeeId)
                .map(employee -> new EmployeeTarget(employee.getEmployeeId(), employee.getName()));
    }

    private Resolution resolveByName(String message) {
        List<String> rawCandidates = new ArrayList<>();
        collectMatches(EMPLOYEE_NAME_PATTERN.matcher(message), rawCandidates);
        collectMatches(ACTION_NAME_PATTERN.matcher(message), rawCandidates);
        collectMatches(POSSESSIVE_NAME_PATTERN.matcher(message), rawCandidates);

        String requestedName = null;
        for (String rawCandidate : rawCandidates) {
            for (String candidate : buildNameCandidates(rawCandidate)) {
                if (!isPlausibleName(candidate)) {
                    continue;
                }
                if (requestedName == null) {
                    requestedName = candidate;
                }
                List<String> employeeIds = employeeBusinessService.findEmployeeIdsByName(candidate);
                if (employeeIds.size() > 1) {
                    return Resolution.ambiguous(candidate,
                            "检测到多名同名员工“" + candidate + "”，请补充员工编号");
                }
                if (employeeIds.size() == 1) {
                    String employeeId = employeeIds.get(0);
                    Optional<EmployeeEntity> employee = employeeBusinessService.findEmployee(employeeId);
                    if (employee.isPresent()) {
                        return Resolution.resolved(employee.get().getEmployeeId(), employee.get().getName());
                    }
                }
            }
        }

        if (requestedName != null) {
            return Resolution.notFound(null, requestedName,
                    "未找到名为“" + requestedName + "”的员工，请检查姓名或改用员工编号");
        }
        return Resolution.missing("请明确指定员工姓名或员工编号");
    }

    private void collectMatches(Matcher matcher, List<String> candidates) {
        while (matcher.find()) {
            candidates.add(matcher.group(1));
        }
    }

    private List<String> buildNameCandidates(String rawCandidate) {
        String candidate = rawCandidate == null ? "" : rawCandidate.trim();
        LinkedHashSet<String> names = new LinkedHashSet<>();
        if (!candidate.isBlank()) {
            names.add(candidate);
            for (int length = Math.min(4, candidate.length()); length >= 2; length--) {
                names.add(candidate.substring(candidate.length() - length));
            }
        }
        return List.copyOf(names);
    }

    private boolean isPlausibleName(String candidate) {
        return candidate.length() >= 2
                && candidate.length() <= 4
                && !NON_NAME_WORDS.contains(candidate)
                && !candidate.contains("我")
                && !candidate.contains("自己")
                && !candidate.contains("本人");
    }

    private boolean containsSelfReference(String message) {
        return message.contains("我的")
                || message.contains("本人")
                || message.contains("自己")
                || message.contains("我想")
                || message.contains("我要")
                || message.contains("我申请")
                || message.contains("我提交")
                || message.contains("我请")
                || message.contains("我报销")
                || message.contains("我还有")
                || message.contains("我还剩")
                || message.contains("我剩")
                || message.contains("我有几天")
                || message.contains("我年假")
                || message.contains("我假期")
                || message.contains("我明天")
                || message.contains("我今天")
                || message.contains("我后天")
                || message.contains("我从")
                || message.contains("我需要")
                || message.contains("给我请")
                || message.contains("给我申请")
                || message.contains("帮我查询")
                || message.contains("帮我查");
    }

    private Resolution resolveSelf(CurrentUser user) {
        if (user == null || user.employeeId() == null || user.employeeId().isBlank()) {
            return Resolution.missing("当前账号未绑定员工，无法使用“本人”作为查询目标");
        }
        return resolveById(user.employeeId());
    }

    public enum ResolutionStatus {
        RESOLVED,
        MISSING,
        NOT_FOUND,
        AMBIGUOUS
    }

    public record EmployeeTarget(String employeeId, String employeeName) {
        public String displayLabel() {
            return employeeName + "（" + employeeId + "）";
        }
    }

    public record Resolution(
            ResolutionStatus status,
            String employeeId,
            String employeeName,
            String reason
    ) {
        public static Resolution resolved(String employeeId, String employeeName) {
            return new Resolution(ResolutionStatus.RESOLVED, employeeId, employeeName, null);
        }

        public static Resolution missing(String reason) {
            return new Resolution(ResolutionStatus.MISSING, null, null, reason);
        }

        public static Resolution notFound(String employeeId, String employeeName, String reason) {
            return new Resolution(ResolutionStatus.NOT_FOUND, employeeId, employeeName, reason);
        }

        public static Resolution ambiguous(String employeeName, String reason) {
            return new Resolution(ResolutionStatus.AMBIGUOUS, null, employeeName, reason);
        }

        public boolean resolved() {
            return status == ResolutionStatus.RESOLVED;
        }

        public String displayLabel() {
            if (employeeName != null && employeeId != null) {
                return employeeName + "（" + employeeId + "）";
            }
            if (employeeName != null) {
                return employeeName;
            }
            return employeeId;
        }
    }
}
