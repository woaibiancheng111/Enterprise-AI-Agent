package com.shixi.agent;

import com.shixi.mcp.EmployeeServiceTools;
import com.shixi.mcp.KnowledgeBaseTools;
import com.shixi.mcp.TimeTools;
import com.shixi.rag.service.QueryRewriter;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地工具编排兜底。
 *
 * LLM tool calling 失败或不适合流式输出时，仍然能对常见企业工具请求
 * 做确定性解析和执行，避免智能工具调用入口返回 500。
 */
@Service
public class ToolOrchestrationService {

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final Pattern EMPLOYEE_ID_PATTERN = Pattern.compile("(?<![A-Za-z0-9])E\\d{3}(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern CHINESE_DATE_PATTERN = Pattern.compile("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*(?:日|号)?");
    // 先匹配完整数字，避免把 1.5 天、-80 元中的末尾数字当成有效申请值。
    private static final String QUANTITY = "(?<![A-Za-z\\d.．])((?:[负−－-]\\s*)?\\d+(?:[.,，．]\\d+)*)\\s*";
    private static final Pattern DAYS_PATTERN = Pattern.compile(QUANTITY + "天(?!半)");
    private static final Pattern CHINESE_DAYS_PATTERN = Pattern.compile("([一二两三四五六七八九十]+)\\s*天(?!半)");
    private static final Pattern LEAVE_APPLICATION_PATTERN = Pattern.compile("[申请办理].*假|请假|休假|年假|病假|事假|婚假|产假|请\\s*\\d+\\s*天|休\\s*\\d+\\s*天|请[一二两三四五六七八九十]+天|休[一二两三四五六七八九十]+天");
    private static final Pattern LEAVE_DURATION_PATTERN = Pattern.compile("(?:请|休)\\s*(?:\\d+|[一二两三四五六七八九十]+)\\s*天");
    private static final Pattern LEAVE_STATUS_PATTERN = Pattern.compile("(?<![A-Za-z0-9])L(?:\\d{4}|[0-9A-F]{12})(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern REIMBURSEMENT_STATUS_PATTERN = Pattern.compile("(?<![A-Za-z0-9])R(?:\\d{4}|[0-9A-F]{12})(?![A-Za-z0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_PATTERN = Pattern.compile(QUANTITY + "(?:元|块|rmb)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_FORMAT = Pattern.compile("(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d{1,2}0*)?");
    private static final Pattern NAME_BEFORE_BUSINESS_WORD_PATTERN = Pattern.compile(
            "([\\u4e00-\\u9fa5]{2,4})(?:的)?(?:假期|年假|病假|事假|婚假|产假|余额|基本信息|员工信息|个人资料|员工资料|报销|请假)"
    );
    private static final Pattern CHINESE_WORD_PATTERN = Pattern.compile("[\\u4e00-\\u9fa5]{2,4}");

    private final TimeTools timeTools;
    private final EmployeeServiceTools employeeServiceTools;
    private final KnowledgeBaseTools knowledgeBaseTools;

    public ToolOrchestrationService(
            TimeTools timeTools,
            EmployeeServiceTools employeeServiceTools,
            KnowledgeBaseTools knowledgeBaseTools) {
        this.timeTools = timeTools;
        this.employeeServiceTools = employeeServiceTools;
        this.knowledgeBaseTools = knowledgeBaseTools;
    }

    public Optional<String> tryHandle(String message) {
        return tryHandleWithResult(message).map(ToolResult::content);
    }

    Optional<ToolResult> tryHandleWithResult(String message) {
        return tryHandle(message, true);
    }

    public Optional<String> tryHandleBusinessOperation(String message) {
        return tryHandle(message, false).map(ToolResult::content);
    }

    record ToolResult(String selectedTool, String content) {
        static ToolResult prompt(String text) {
            return new ToolResult(null, text);
        }
    }

    private enum ToolIntent {
        STATUS, BALANCE, EMPLOYEE_INFO, LEAVE, REIMBURSEMENT, SKIP_SUBMISSION, TIME, KNOWLEDGE, NONE
    }

    public boolean isToolIntent(String message) {
        ToolIntent intent = classify(message);
        return intent != ToolIntent.NONE && intent != ToolIntent.KNOWLEDGE;
    }

    private ToolIntent classify(String message) {
        if (message == null || message.isBlank()) {
            return ToolIntent.NONE;
        }
        if (QueryRewriter.requestsTicket(message) || QueryRewriter.requestsHumanSupport(message)
                || QueryRewriter.isExplicitFeedbackRequest(message)) {
            return ToolIntent.NONE;
        }
        boolean expense = containsAny(message, "报销", "发票", "交通费", "差旅", "餐费");
        boolean leave = LEAVE_APPLICATION_PATTERN.matcher(message).find();
        boolean hasApplicationId = LEAVE_STATUS_PATTERN.matcher(message).find() || REIMBURSEMENT_STATUS_PATTERN.matcher(message).find();
        if ((leave || expense || hasApplicationId) && QueryRewriter.declinesSubmission(message)
                && !QueryRewriter.isPolicyQuery(message)) {
            return ToolIntent.SKIP_SUBMISSION;
        }
        if (hasApplicationId) {
            return ToolIntent.STATUS;
        }
        if (QueryRewriter.isLeaveBalanceQuery(message)) {
            return ToolIntent.BALANCE;
        }
        if (isEmployeeInfoIntent(message) && !containsAny(message, "制度", "规定", "流程", "政策", "材料")) {
            return ToolIntent.EMPLOYEE_INFO;
        }
        if (containsAny(message, "知识库", "制度", "政策", "流程", "规定", "规则")
                || ((leave || expense) && QueryRewriter.isPolicyQuery(message))) {
            return ToolIntent.KNOWLEDGE;
        }
        if ((leave || expense) && QueryRewriter.isStatusQuery(message)) {
            return ToolIntent.STATUS;
        }
        if (leave && isLeaveApplicationIntent(message)) {
            return ToolIntent.LEAVE;
        }
        boolean delegatedReimbursement = message.contains("报销")
                && containsAny(message, "帮员工", "替员工", "给员工", "为员工", "代办");
        if (delegatedReimbursement || (expense && containsAny(message,
                "申请", "提交", "帮我报", "替我报", "给我报", "我要报", "我想报", "我报销"))) {
            return ToolIntent.REIMBURSEMENT;
        }
        if (!leave && !expense && containsAny(message, "星期", "工作日", "月底", "日期", "几点", "几号", "当前时间", "现在时间")) {
            return ToolIntent.TIME;
        }
        return leave || expense ? ToolIntent.KNOWLEDGE : ToolIntent.NONE;
    }

    private Optional<ToolResult> tryHandle(String message, boolean includeUtilityFallbacks) {
        ToolIntent intent = classify(message);
        switch (intent) {
            case NONE:
                return Optional.empty();
            case SKIP_SUBMISSION:
                return Optional.of(ToolResult.prompt("本次未提交新申请。如需撤销已有申请，请联系审批人。"));
            case STATUS:
                return Optional.of(handleStatusQuery(message));
            case TIME:
                String timeTool = containsAny(message, "工作日", "月底") ? "calculateWorkDaysBetween" : "getCurrentDateTime";
                return includeUtilityFallbacks ? Optional.of(new ToolResult(timeTool, formatTimeAnswer(message))) : Optional.empty();
            case KNOWLEDGE:
                return includeUtilityFallbacks ? Optional.of(new ToolResult("searchKnowledgeBase", searchKnowledge(message))) : Optional.empty();
            default:
                break;
        }
        Optional<String> employeeId = resolveEmployeeId(message, message.toLowerCase(Locale.ROOT));
        if (employeeId.isEmpty()) {
            return Optional.of(ToolResult.prompt("请提供要办理业务的员工编号，或说明是为本人办理。"));
        }
        return switch (intent) {
            case BALANCE -> Optional.of(new ToolResult("getLeaveBalance", formatLeaveBalance(employeeId.get())));
            case EMPLOYEE_INFO -> Optional.of(new ToolResult("getEmployeeInfo", formatEmployeeInfo(employeeId.get())));
            case LEAVE -> Optional.of(applyLeave(message, employeeId.get()));
            case REIMBURSEMENT -> Optional.of(applyReimbursement(message, employeeId.get()));
            default -> Optional.empty();
        };
    }

    private ToolResult handleStatusQuery(String message) {
        Matcher leaveMatcher = LEAVE_STATUS_PATTERN.matcher(message);
        if (leaveMatcher.find()) {
            String applicationId = leaveMatcher.group().toUpperCase(Locale.ROOT);
            EmployeeServiceTools.LeaveApplicationStatus status =
                    employeeServiceTools.getLeaveApplicationStatus(applicationId);
            if (status == null) {
                return new ToolResult("getLeaveApplicationStatus", "已调用工具：`getLeaveApplicationStatus`\n\n未找到请假申请 `" + applicationId + "`。");
            }
            return new ToolResult("getLeaveApplicationStatus", """
                    已调用工具：`getLeaveApplicationStatus`

                    请假申请 `%s` 当前状态：**%s**
                    - 员工：%s
                    - 假期类型：%s
                    - 日期：%s 至 %s，共 %d 天
                    - 原因：%s
                    - 申请日期：%s
                    - 审批人：%s
                    - 审批意见：%s
                    - 审批时间：%s
                    """.formatted(
                    status.getApplicationId(),
                    status.getStatus(),
                    status.getEmployeeId(),
                    status.getLeaveType(),
                    status.getStartDate(),
                    status.getEndDate(),
                    status.getDays(),
                    status.getReason(),
                    status.getApplyDate(),
                    emptyToDefault(status.getReviewerId(), "暂无"),
                    emptyToDefault(status.getReviewComment(), "暂无"),
                    emptyToDefault(status.getReviewedAt(), "暂无")
            ));
        }

        Matcher reimbursementMatcher = REIMBURSEMENT_STATUS_PATTERN.matcher(message);
        if (reimbursementMatcher.find()) {
            String applicationId = reimbursementMatcher.group().toUpperCase(Locale.ROOT);
            EmployeeServiceTools.ReimbursementStatus status =
                    employeeServiceTools.getReimbursementStatus(applicationId);
            if (status == null) {
                return new ToolResult("getReimbursementStatus", "已调用工具：`getReimbursementStatus`\n\n未找到报销申请 `" + applicationId + "`。");
            }
            return new ToolResult("getReimbursementStatus", """
                    已调用工具：`getReimbursementStatus`

                    报销申请 `%s` 当前状态：**%s**
                    - 员工：%s
                    - 类型：%s
                    - 金额：%.2f 元
                    - 说明：%s
                    - 发票号：%s
                    - 申请日期：%s
                    - 审批人：%s
                    - 审批意见：%s
                    - 审批时间：%s
                    """.formatted(
                    status.getApplicationId(),
                    status.getStatus(),
                    status.getEmployeeId(),
                    status.getType(),
                    status.getAmount(),
                    status.getDescription(),
                    status.getInvoiceNumber() == null ? "未填写" : status.getInvoiceNumber(),
                    status.getApplyDate(),
                    emptyToDefault(status.getReviewerId(), "暂无"),
                    emptyToDefault(status.getReviewComment(), "暂无"),
                    emptyToDefault(status.getReviewedAt(), "暂无")
            ));
        }

        return ToolResult.prompt("请提供请假或报销申请编号，以便查询进度。");
    }

    private String formatEmployeeInfo(String employeeId) {
        EmployeeServiceTools.EmployeeInfo info = employeeServiceTools.getEmployeeInfo(employeeId);
        if (info == null) {
            return "已调用工具：`getEmployeeInfo`\n\n未找到员工 `" + employeeId + "`。";
        }
        return """
                已调用工具：`getEmployeeInfo`

                员工 `%s` 的基本信息如下：
                - 姓名：%s
                - 部门：%s
                - 职位：%s
                - 邮箱：%s
                - 电话：%s
                - 入职日期：%s
                """.formatted(
                info.getEmployeeId(),
                info.getName(),
                info.getDepartment(),
                info.getPosition(),
                info.getEmail(),
                info.getPhone(),
                info.getJoinDate()
        );
    }

    private String formatLeaveBalance(String employeeId) {
        EmployeeServiceTools.LeaveBalanceInfo balance = employeeServiceTools.getLeaveBalance(employeeId);
        if (balance == null) {
            return "已调用工具：`getLeaveBalance`\n\n未找到员工 `" + employeeId + "` 的假期余额。";
        }
        return """
                已调用工具：`getLeaveBalance`

                员工 `%s` 的假期余额：
                - 年假：%d 天
                - 病假：%d 天
                - 婚假：%d 天
                - 产假：%d 天
                """.formatted(
                balance.getEmployeeId(),
                balance.getAnnualLeave(),
                balance.getSickLeave(),
                balance.getMarriageLeave(),
                balance.getMaternityLeave()
        );
    }

    private ToolResult applyLeave(String message, String employeeId) {
        String leaveType = detectLeaveType(message);
        List<String> calledTools = new ArrayList<>();
        String startDate;
        String endDate;
        int days;
        try {
            Optional<String> startDateValue = extractStartDate(message, calledTools);
            if (startDateValue.isEmpty()) {
                return ToolResult.prompt("已识别到请假申请，还差开始日期。请一并说明开始日期和请假天数。");
            }
            Optional<Integer> daysValue = extractDays(message);
            if (daysValue.isEmpty()) {
                return ToolResult.prompt("已识别到请假申请，请一并说明开始日期和请假天数，天数应为正整数。");
            }
            startDate = startDateValue.get();
            days = daysValue.get();
            if (days < 1) {
                return ToolResult.prompt("请假天数应为正整数，请核对后再提交。");
            }
            endDate = LocalDate.parse(startDate, DATE_FORMATTER).plusDays(days - 1L).format(DATE_FORMATTER);
        } catch (DateTimeException | NumberFormatException e) {
            return ToolResult.prompt("请假日期或天数无效，请核对后再提交。");
        }

        String balanceNote = "事假不扣减假期余额";
        if (!"PERSONAL".equals(leaveType)) {
            EmployeeServiceTools.LeaveBalanceInfo balance = employeeServiceTools.getLeaveBalance(employeeId);
            if (balance == null) {
                return new ToolResult("getLeaveBalance", "已调用工具：`getLeaveBalance`\n\n未找到员工 `" + employeeId + "` 的假期余额，暂不提交请假申请。");
            }
            int availableDays = availableLeaveDays(balance, leaveType);
            if (availableDays < days) {
                return new ToolResult("getLeaveBalance", """
                        已调用工具：`getLeaveBalance`

                        %s余额不足，本次请假未提交：你要请 %d 天，当前可用 %d 天。
                        """.formatted(leaveTypeLabel(leaveType), days, availableDays));
            }
            calledTools.add("`getLeaveBalance`");
            balanceNote = "剩余%s：%d 天".formatted(leaveTypeLabel(leaveType), availableDays - days);
        }

        EmployeeServiceTools.LeaveApplicationResult result = employeeServiceTools.applyLeave(
                employeeId,
                leaveType,
                startDate,
                endDate,
                "由智能工具调用根据用户描述创建"
        );

        if (!result.isSuccess()) {
            return new ToolResult("applyLeave", """
                    已调用工具：`applyLeave`

                    请假申请未提交成功：%s
                    - 员工：%s
                    - 假期类型：%s
                    - 日期：%s 至 %s，共 %d 天
                    """.formatted(result.getMessage(), employeeId, leaveType, startDate, endDate, days));
        }

        calledTools.add("`applyLeave`");
        return new ToolResult("applyLeave", """
                已调用工具：%s

                请假申请已提交。
                - 编号：%s
                - 类型：%s
                - 时间：%s 至 %s，共 %d 天
                - %s
                - 状态：待审批
                """.formatted(
                String.join("、", calledTools),
                result.getApplicationId(),
                leaveTypeLabel(leaveType),
                startDate,
                endDate,
                days,
                balanceNote
        ));
    }

    private boolean isLeaveApplicationIntent(String message) {
        return containsAny(message, "申请", "办理", "帮员工", "帮我", "给我", "我要", "我想", "今天", "明天", "后天")
                || LEAVE_DURATION_PATTERN.matcher(message).find()
                || DATE_PATTERN.matcher(message).find() || CHINESE_DATE_PATTERN.matcher(message).find();
    }

    private ToolResult applyReimbursement(String message, String employeeId) {
        String type = detectReimbursementType(message);
        double amount = extractMoney(message).orElse(0.0);
        if (amount <= 0) {
            return ToolResult.prompt("报销申请缺少有效金额。请填写一个大于 0、最多两位小数的金额，例如 `帮我报销交通费 80.50 元`。");
        }

        EmployeeServiceTools.ReimbursementResult result = employeeServiceTools.applyReimbursement(
                employeeId,
                type,
                amount,
                "由智能工具调用根据用户描述创建",
                null
        );

        if (!result.isSuccess()) {
            return new ToolResult("applyReimbursement", """
                    已调用工具：`applyReimbursement`

                    报销申请未提交成功：%s
                    - 员工：%s
                    - 类型：%s
                    - 金额：%.2f 元
                    """.formatted(result.getMessage(), employeeId, type, amount));
        }

        return new ToolResult("applyReimbursement", """
                已调用工具：`applyReimbursement`

                报销申请已提交成功。
                - 申请编号：%s
                - 员工：%s
                - 类型：%s
                - 金额：%.2f 元
                - 状态：待审批
                """.formatted(result.getApplicationId(), employeeId, type, amount));
    }

    private String formatTimeAnswer(String message) {
        String currentDate = timeTools.getCurrentDate();
        String currentDateTime = timeTools.getCurrentDateTime();
        String dayOfWeek = timeTools.getDayOfWeek(currentDate);
        LocalDate today = LocalDate.parse(currentDate, DATE_FORMATTER);
        LocalDate monthEnd = today.withDayOfMonth(today.lengthOfMonth());
        int workDaysToMonthEnd = timeTools.calculateWorkDaysBetween(currentDate, monthEnd.format(DATE_FORMATTER));

        return """
                已调用工具：`getCurrentDateTime`、`getDayOfWeek`、`calculateWorkDaysBetween`

                当前时间：%s
                今天是：%s，%s
                从今天到本月底（%s）共有 **%d 个工作日**。
                """.formatted(currentDateTime, currentDate, dayOfWeek, monthEnd.format(DATE_FORMATTER), workDaysToMonthEnd);
    }

    private String searchKnowledge(String message) {
        KnowledgeBaseTools.KnowledgeSearchResult result = knowledgeBaseTools.searchKnowledgeBase(message, 3);
        if (result.getDocuments().isEmpty()) {
            return "已调用工具：`searchKnowledgeBase`\n\n知识库暂未检索到相关内容。";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("已调用工具：`searchKnowledgeBase`\n\n");
        sb.append("检索意图：").append(result.getIntentType()).append("\n");
        sb.append("改写查询：").append(result.getRewrittenQuery()).append("\n\n");
        sb.append("相关知识片段：\n");
        for (int i = 0; i < result.getDocuments().size(); i++) {
            KnowledgeBaseTools.DocumentInfo doc = result.getDocuments().get(i);
            sb.append(i + 1)
                    .append(". `")
                    .append(doc.getSourceFile())
                    .append("`：")
                    .append(truncate(doc.getHighlight(), 120))
                    .append("\n");
        }
        return sb.toString();
    }

    private Optional<String> extractEmployeeId(String message) {
        Matcher matcher = EMPLOYEE_ID_PATTERN.matcher(message);
        if (matcher.find()) {
            return Optional.of(matcher.group().toUpperCase(Locale.ROOT));
        }
        return Optional.empty();
    }

    private Optional<String> resolveEmployeeId(String message, String normalized) {
        Optional<String> explicitEmployeeId = extractEmployeeId(message);
        if (explicitEmployeeId.isPresent()) {
            return explicitEmployeeId;
        }

        Optional<String> currentEmployeeId = CurrentUserContext.get()
                .map(CurrentUser::employeeId)
                .filter(employeeId -> employeeId != null && !employeeId.isBlank());
        if (currentEmployeeId.isPresent() && containsAny(normalized, "我的", "我", "自己", "本人")) {
            return currentEmployeeId;
        }

        return resolveEmployeeIdByName(message);
    }

    private Optional<String> resolveEmployeeIdByName(String message) {
        Optional<String> employeeId = resolveEmployeeIdByNamePattern(NAME_BEFORE_BUSINESS_WORD_PATTERN.matcher(message));
        if (employeeId.isPresent()) {
            return employeeId;
        }
        return resolveEmployeeIdByNamePattern(CHINESE_WORD_PATTERN.matcher(message));
    }

    private Optional<String> resolveEmployeeIdByNamePattern(Matcher matcher) {
        while (matcher.find()) {
            String name = matcher.groupCount() >= 1 ? matcher.group(1) : matcher.group();
            if (isCommonNonNameWord(name)) {
                continue;
            }
            Optional<String> employeeId = findEmployeeIdByNameCandidate(name);
            if (employeeId.isPresent()) {
                return employeeId;
            }
        }
        return Optional.empty();
    }

    private Optional<String> findEmployeeIdByNameCandidate(String candidate) {
        for (String name : buildNameCandidates(candidate)) {
            if (isCommonNonNameWord(name)) {
                continue;
            }
            try {
                List<String> employeeIds = employeeServiceTools.findEmployeeIdsByName(name);
                if (employeeIds != null && !employeeIds.isEmpty()) {
                    return Optional.of(employeeIds.get(0));
                }
            } catch (Exception ignored) {
                // 姓名识别是自然语言兜底，单个候选失败后继续尝试后续候选。
            }
        }
        return Optional.empty();
    }

    private List<String> buildNameCandidates(String candidate) {
        if (candidate.length() <= 2) {
            return List.of(candidate);
        }
        List<String> names = new ArrayList<>();
        names.add(candidate);
        names.add(candidate.substring(candidate.length() - 2));
        if (candidate.length() >= 3) {
            names.add(candidate.substring(candidate.length() - 3));
        }
        return names.stream().distinct().toList();
    }

    private boolean isEmployeeInfoIntent(String normalized) {
        return containsAny(normalized,
                "基本信息", "员工信息", "查询员工", "员工资料", "个人资料", "我的信息", "我的资料", "是谁", "邮箱", "电话");
    }

    private boolean isCommonNonNameWord(String word) {
        return List.of(
                "员工", "假期", "年假", "病假", "婚假", "产假", "事假", "余额", "信息", "基本",
                "查询", "帮我", "申请", "报销", "今天", "工作", "流程", "制度", "我的", "自己"
        ).contains(word);
    }

    private Optional<String> extractDate(String message) {
        Matcher matcher = DATE_PATTERN.matcher(message);
        if (matcher.find()) {
            return Optional.of(matcher.group());
        }
        Matcher chineseMatcher = CHINESE_DATE_PATTERN.matcher(message);
        if (chineseMatcher.find()) {
            int year = Integer.parseInt(chineseMatcher.group(1));
            int month = Integer.parseInt(chineseMatcher.group(2));
            int day = Integer.parseInt(chineseMatcher.group(3));
            return Optional.of(LocalDate.of(year, month, day).format(DATE_FORMATTER));
        }
        return Optional.empty();
    }

    private Optional<String> extractStartDate(String message, List<String> calledTools) {
        Optional<String> exactDate = extractDate(message);
        if (exactDate.isPresent()) {
            return exactDate;
        }
        if (!message.contains("今天") && !message.contains("明天") && !message.contains("后天")) {
            return Optional.empty();
        }
        String currentDate = timeTools.getCurrentDate();
        calledTools.add("`getCurrentDate`");
        LocalDate today = LocalDate.parse(currentDate, DATE_FORMATTER);
        if (message.contains("后天")) {
            return Optional.of(today.plusDays(2).format(DATE_FORMATTER));
        }
        if (message.contains("明天")) {
            return Optional.of(today.plusDays(1).format(DATE_FORMATTER));
        }
        if (message.contains("今天")) {
            return Optional.of(today.format(DATE_FORMATTER));
        }
        return Optional.empty();
    }

    private Optional<Integer> extractDays(String message) {
        Matcher matcher = DAYS_PATTERN.matcher(message);
        if (matcher.find()) {
            return Optional.of(Integer.parseInt(matcher.group(1)));
        }
        Matcher chineseMatcher = CHINESE_DAYS_PATTERN.matcher(message);
        if (chineseMatcher.find()) {
            return parseChineseNumber(chineseMatcher.group(1));
        }
        return Optional.empty();
    }

    private Optional<Double> extractMoney(String message) {
        Matcher matcher = MONEY_PATTERN.matcher(message);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String value = matcher.group(1).replace('，', ',');
        if (matcher.find() || !MONEY_FORMAT.matcher(value).matches()) {
            return Optional.empty();
        }
        double amount = Double.parseDouble(value.replace(",", ""));
        return amount > 0 && Double.isFinite(amount) ? Optional.of(amount) : Optional.empty();
    }

    private String detectLeaveType(String message) {
        if (message.contains("病假")) return "SICK";
        if (message.contains("事假")) return "PERSONAL";
        if (message.contains("婚假")) return "MARRIAGE";
        if (message.contains("产假")) return "MATERNITY";
        return "ANNUAL";
    }

    private int availableLeaveDays(EmployeeServiceTools.LeaveBalanceInfo balance, String leaveType) {
        return switch (leaveType) {
            case "ANNUAL" -> balance.getAnnualLeave();
            case "SICK" -> balance.getSickLeave();
            case "MARRIAGE" -> balance.getMarriageLeave();
            case "MATERNITY" -> balance.getMaternityLeave();
            default -> throw new IllegalArgumentException("未配置余额的假期类型：" + leaveType);
        };
    }

    private String leaveTypeLabel(String leaveType) {
        return switch (leaveType) {
            case "SICK" -> "病假";
            case "PERSONAL" -> "事假";
            case "MARRIAGE" -> "婚假";
            case "MATERNITY" -> "产假";
            default -> "年假";
        };
    }

    private Optional<Integer> parseChineseNumber(String text) {
        return switch (text) {
            case "一" -> Optional.of(1);
            case "二", "两" -> Optional.of(2);
            case "三" -> Optional.of(3);
            case "四" -> Optional.of(4);
            case "五" -> Optional.of(5);
            case "六" -> Optional.of(6);
            case "七" -> Optional.of(7);
            case "八" -> Optional.of(8);
            case "九" -> Optional.of(9);
            case "十" -> Optional.of(10);
            default -> Optional.empty();
        };
    }

    private String detectReimbursementType(String message) {
        if (message.contains("差旅") || message.contains("出差")) return "TRAVEL";
        if (message.contains("餐")) return "MEAL";
        if (message.contains("交通") || message.contains("打车") || message.contains("车费")) return "TRANSPORT";
        if (message.contains("办公")) return "OFFICE";
        return "OTHER";
    }

    private boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String truncate(String text, int maxLength) {
        if (text == null) {
            return "";
        }
        return text.length() <= maxLength ? text : text.substring(0, maxLength) + "...";
    }

    private String emptyToDefault(String text, String defaultValue) {
        return text == null || text.isBlank() ? defaultValue : text;
    }
}
