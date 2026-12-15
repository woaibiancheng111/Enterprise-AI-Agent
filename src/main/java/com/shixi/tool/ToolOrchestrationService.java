package com.shixi.tool;

import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static com.shixi.tool.ToolArgumentParser.DATE_FORMATTER;

/**
 * 执行策略层已经批准的那一个工具。
 *
 * 这里刻意不做意图猜测：工具名和目标员工都由 {@code ToolPolicyService} 给出，
 * 编排层只负责补参数、调工具、渲染回执。参数不全时返回追问而不是执行，
 * 于是网关能如实把 {@code executionStatus} 记成 FAILED 而不是 SUCCEEDED。
 */
@Service
public class ToolOrchestrationService {

    private final TimeTools timeTools;
    private final EmployeeServiceTools employeeServiceTools;
    private final KnowledgeBaseTools knowledgeBaseTools;
    private final ToolArgumentParser argumentParser;
    private final ToolResponseFormatter formatter;

    public ToolOrchestrationService(
            TimeTools timeTools,
            EmployeeServiceTools employeeServiceTools,
            KnowledgeBaseTools knowledgeBaseTools,
            ToolArgumentParser argumentParser,
            ToolResponseFormatter formatter) {
        this.timeTools = timeTools;
        this.employeeServiceTools = employeeServiceTools;
        this.knowledgeBaseTools = knowledgeBaseTools;
        this.argumentParser = argumentParser;
        this.formatter = formatter;
    }

    /**
     * 只执行策略层批准的工具，不做任何意图兜底。返回空表示参数不足或工具不认识，
     * 调用方据此把执行状态记为未成功。
     */
    public Optional<ToolExecutionResult> executeApprovedTool(
            String toolName,
            String message,
            String resolvedEmployeeId) {
        if (isBlank(toolName) || isBlank(message)) {
            return Optional.empty();
        }
        Optional<String> employeeId = Optional.ofNullable(resolvedEmployeeId)
                .map(String::trim)
                .filter(value -> !value.isEmpty());

        return switch (toolName) {
            case "getLeaveBalance" -> employeeId
                    .map(this::leaveBalance)
                    .map(content -> ToolExecutionResult.text(toolName, content));
            case "getEmployeeInfo" -> employeeId
                    .map(this::employeeInfo)
                    .map(content -> ToolExecutionResult.text(toolName, content));
            case "applyLeave" -> employeeId.map(id -> applyLeave(message, id));
            case "applyReimbursement" -> employeeId.map(id -> applyReimbursement(message, id));
            case "getApplicationStatus" -> applicationStatus(message)
                    .map(content -> ToolExecutionResult.text(toolName, content))
                    .or(() -> Optional.of(ToolExecutionResult.unfulfilled(toolName,
                            "请提供请假或报销申请编号，以便查询进度。")));
            case "timeTools" -> Optional.of(ToolExecutionResult.text(toolName, timeAnswer()));
            case "searchKnowledgeBase" -> Optional.of(answerKnowledge(message));
            default -> Optional.empty();
        };
    }

    /**
     * 只读知识问答。它不是业务工具执行，网关会把它标成 KNOWLEDGE 类型的响应。
     */
    public ToolExecutionResult executeKnowledgeQuery(String message) {
        if (isBlank(message)) {
            throw new IllegalArgumentException("message 不能为空");
        }
        return answerKnowledge(message);
    }

    private String employeeInfo(String employeeId) {
        EmployeeServiceTools.EmployeeInfo info = employeeServiceTools.getEmployeeInfo(employeeId);
        if (info == null) {
            return formatter.toolNotFound("getEmployeeInfo", "未找到员工 `" + employeeId + "`。");
        }
        return formatter.employeeInfo(info);
    }

    private String leaveBalance(String employeeId) {
        EmployeeServiceTools.LeaveBalanceInfo balance = employeeServiceTools.getLeaveBalance(employeeId);
        if (balance == null) {
            return formatter.toolNotFound("getLeaveBalance", "未找到员工 `" + employeeId + "` 的假期余额。");
        }
        return formatter.leaveBalance(balance);
    }

    private Optional<String> applicationStatus(String message) {
        Optional<String> leaveId = argumentParser.extractLeaveApplicationId(message);
        if (leaveId.isPresent()) {
            EmployeeServiceTools.LeaveApplicationStatus status =
                    employeeServiceTools.getLeaveApplicationStatus(leaveId.get());
            return Optional.of(status == null
                    ? formatter.toolNotFound("getLeaveApplicationStatus", "未找到请假申请 `" + leaveId.get() + "`。")
                    : formatter.leaveApplicationStatus(status));
        }

        Optional<String> reimbursementId = argumentParser.extractReimbursementApplicationId(message);
        if (reimbursementId.isPresent()) {
            EmployeeServiceTools.ReimbursementStatus status =
                    employeeServiceTools.getReimbursementStatus(reimbursementId.get());
            return Optional.of(status == null
                    ? formatter.toolNotFound("getReimbursementStatus", "未找到报销申请 `" + reimbursementId.get() + "`。")
                    : formatter.reimbursementStatus(status));
        }

        return Optional.empty();
    }

    private ToolExecutionResult applyLeave(String message, String employeeId) {
        Optional<String> startDate;
        try {
            startDate = argumentParser.extractStartDate(message);
        } catch (DateTimeException e) {
            return ToolExecutionResult.unfulfilled("applyLeave", "请假日期或天数无效，请核对后再提交。");
        }
        if (startDate.isEmpty()) {
            return ToolExecutionResult.unfulfilled("applyLeave",
                    "已识别到请假申请，还差开始日期。直接补一句 `明天`、`后天` 或 `2026-05-12` 即可。");
        }
        Optional<Integer> days = argumentParser.extractDays(message);
        if (days.isEmpty()) {
            return ToolExecutionResult.unfulfilled("applyLeave",
                    "已识别到请假申请，还差请假天数。请提供一个正整数，例如 1 天或 3 天。");
        }
        Optional<String> leaveType = argumentParser.detectLeaveType(message);
        if (leaveType.isEmpty()) {
            return ToolExecutionResult.unfulfilled("applyLeave",
                    "已识别到请假申请，还差假期类型。请说明是年假、病假、事假、婚假还是产假。");
        }

        String endDate = argumentParser.endDateOf(startDate.get(), days.get());

        Integer remainingDays = null;
        if (!"PERSONAL".equals(leaveType.get())) {
            EmployeeServiceTools.LeaveBalanceInfo balance = employeeServiceTools.getLeaveBalance(employeeId);
            if (balance == null) {
                return ToolExecutionResult.unfulfilled("applyLeave", formatter.toolNotFound(
                        "getLeaveBalance",
                        "未找到员工 `" + employeeId + "` 的假期余额，暂不提交请假申请。"));
            }
            int availableDays = availableLeaveDays(balance, leaveType.get());
            if (availableDays < days.get()) {
                return ToolExecutionResult.unfulfilled("applyLeave",
                        formatter.insufficientLeaveBalance(employeeId, leaveType.get(), days.get(), availableDays));
            }
            remainingDays = availableDays - days.get();
        }

        String reason = argumentParser.extractLeaveReason(message).orElse("由智能工具调用根据用户描述创建");
        EmployeeServiceTools.LeaveApplicationResult result = employeeServiceTools.applyLeave(
                employeeId, leaveType.get(), startDate.get(), endDate, reason);
        if (!result.isSuccess()) {
            return ToolExecutionResult.unfulfilled("applyLeave", formatter.leaveApplicationFailed(
                    employeeId, result.getMessage(), leaveType.get(), startDate.get(), endDate, days.get()));
        }
        return ToolExecutionResult.text("applyLeave", formatter.leaveApplied(
                employeeId,
                result.getApplicationId(),
                leaveType.get(),
                startDate.get(),
                endDate,
                days.get(),
                remainingDays,
                argumentParser.usesRelativeDate(message)
        ));
    }

    private ToolExecutionResult applyReimbursement(String message, String employeeId) {
        Optional<Double> amount = argumentParser.extractAmount(message);
        if (amount.isEmpty()) {
            return ToolExecutionResult.unfulfilled("applyReimbursement",
                    "已识别到报销工具调用意图，但缺少有效金额。请补充报销金额，例如：`帮张三申请交通费报销 80 元`。");
        }

        String type = argumentParser.detectReimbursementType(message);
        EmployeeServiceTools.ReimbursementResult result = employeeServiceTools.applyReimbursement(
                employeeId, type, amount.get(), "由智能工具调用根据用户描述创建", null);
        if (!result.isSuccess()) {
            return ToolExecutionResult.unfulfilled("applyReimbursement",
                    formatter.reimbursementFailed(employeeId, result.getMessage(), type, amount.get()));
        }
        return ToolExecutionResult.text("applyReimbursement",
                formatter.reimbursementApplied(employeeId, result.getApplicationId(), type, amount.get()));
    }

    private String timeAnswer() {
        String currentDate = timeTools.getCurrentDate();
        LocalDate today = LocalDate.parse(currentDate, DATE_FORMATTER);
        String monthEnd = today.withDayOfMonth(today.lengthOfMonth()).format(DATE_FORMATTER);
        return formatter.timeAnswer(
                timeTools.getCurrentDateTime(),
                currentDate,
                timeTools.getDayOfWeek(currentDate),
                monthEnd,
                timeTools.calculateWorkDaysBetween(currentDate, monthEnd)
        );
    }

    private ToolExecutionResult answerKnowledge(String message) {
        KnowledgeBaseTools.KnowledgeAnswer answer = knowledgeBaseTools.answerKnowledgeBase(message, 0);
        List<ToolCitation> citations = answer.documents().stream()
                .map(document -> new ToolCitation(
                        document.getSourceFile(),
                        document.getSourceType(),
                        document.getScore(),
                        document.getHighlight()
                ))
                .toList();
        String content = isBlank(answer.answer())
                ? "知识库暂未生成可用回答，请根据引用内容进一步确认。"
                : answer.answer();
        return new ToolExecutionResult(
                "searchKnowledgeBase",
                content,
                citations,
                answer.rewrittenQuery(),
                answer.searchStrategy(),
                answer.retrievalTimeMs(),
                true
        );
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

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * @param fulfilled 工具是否真的完成了业务动作。参数不全、前置校验不通过、下游提交失败时为 false，
     *                  内容仍然是给用户看的追问或说明，但网关据此把状态记成 FAILED 而不是 SUCCEEDED。
     */
    public record ToolExecutionResult(
            String toolName,
            String content,
            List<ToolCitation> citations,
            String rewrittenQuery,
            String searchStrategy,
            Long retrievalTimeMs,
            boolean fulfilled) {

        public ToolExecutionResult {
            citations = citations == null ? List.of() : List.copyOf(citations);
        }

        public static ToolExecutionResult text(String toolName, String content) {
            return new ToolExecutionResult(toolName, content, List.of(), null, null, null, true);
        }

        /** 工具没有完成业务动作：参数不全、前置校验不通过、或下游失败。 */
        public static ToolExecutionResult unfulfilled(String toolName, String content) {
            return new ToolExecutionResult(toolName, content, List.of(), null, null, null, false);
        }
    }

    public record ToolCitation(
            String sourceFile,
            String sourceType,
            double score,
            String highlight) {
    }
}
