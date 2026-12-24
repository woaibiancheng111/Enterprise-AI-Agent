package com.shixi.tool;

import com.shixi.tool.ToolArgumentParser.ApplicationDraft;
import com.shixi.tool.ToolArgumentParser.Leave;
import com.shixi.tool.ToolArgumentParser.Reimbursement;
import com.shixi.tool.ToolArgumentParser.Incomplete;
import org.springframework.stereotype.Service;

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
            case "applyLeave", "applyReimbursement" -> employeeId.map(id ->
                    executeApplication(toolName, argumentParser.prepareApplication(toolName, message), id));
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

    public ToolExecutionResult executeApplication(String toolName, ApplicationDraft draft, String employeeId) {
        return switch (draft) {
            case Incomplete missing -> ToolExecutionResult.unfulfilled(toolName, missing.reason());
            case Leave leave when "applyLeave".equals(toolName) -> applyLeave(leave, employeeId);
            case Reimbursement reimbursement when "applyReimbursement".equals(toolName) ->
                    applyReimbursement(reimbursement, employeeId);
            default -> throw new IllegalArgumentException("申请内容与确认的工具不匹配");
        };
    }

    private ToolExecutionResult applyLeave(Leave leave, String employeeId) {
        Integer remainingDays = null;
        if (!"PERSONAL".equals(leave.type())) {
            EmployeeServiceTools.LeaveBalanceInfo balance = employeeServiceTools.getLeaveBalance(employeeId);
            if (balance == null) {
                return ToolExecutionResult.unfulfilled("applyLeave", formatter.toolNotFound(
                        "getLeaveBalance", "未找到员工 `" + employeeId + "` 的假期余额，暂不提交请假申请。"));
            }
            int availableDays = availableLeaveDays(balance, leave.type());
            if (availableDays < leave.days()) {
                return ToolExecutionResult.unfulfilled("applyLeave",
                        formatter.insufficientLeaveBalance(employeeId, leave.type(), leave.days(), availableDays));
            }
            remainingDays = availableDays - leave.days();
        }
        var result = employeeServiceTools.applyLeave(
                employeeId, leave.type(), leave.start(), leave.end(), leave.reason());
        if (!result.isSuccess()) {
            return ToolExecutionResult.unfulfilled("applyLeave", formatter.leaveApplicationFailed(
                    employeeId, result.getMessage(), leave.type(), leave.start(), leave.end(), leave.days()));
        }
        return ToolExecutionResult.text("applyLeave", formatter.leaveApplied(
                employeeId, result.getApplicationId(), leave.type(), leave.start(), leave.end(), leave.days(),
                remainingDays, leave.relativeDate()));
    }

    private ToolExecutionResult applyReimbursement(Reimbursement draft, String employeeId) {
        if (draft.description() == null || draft.description().isBlank()
                || ToolArgumentParser.LEGACY_ASSISTANT_EXPENSE_DESCRIPTION.equals(draft.description().strip())) {
            return ToolExecutionResult.unfulfilled("applyReimbursement",
                    "还差报销说明。请写明这笔费用的用途，例如“12 月交通费”。");
        }
        var result = employeeServiceTools.applyReimbursement(
                employeeId, draft.type(), draft.amount(), draft.description().strip(), null);
        if (!result.isSuccess()) {
            return ToolExecutionResult.unfulfilled("applyReimbursement",
                    formatter.reimbursementFailed(employeeId, result.getMessage(), draft.type(), draft.amount()));
        }
        return ToolExecutionResult.text("applyReimbursement",
                formatter.reimbursementApplied(employeeId, result.getApplicationId(), draft.type(), draft.amount(),
                        draft.description().strip()));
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
                        document.getHighlight(),
                        document.getChunkIndex(),
                        document.getContent()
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
            String highlight,
            int chunkIndex,
            String content) {
    }
}
