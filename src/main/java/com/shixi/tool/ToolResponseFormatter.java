package com.shixi.tool;

import com.shixi.business.service.EmployeeBusinessService;
import org.springframework.stereotype.Component;

/**
 * 把工具返回的结构体渲染成给员工看的 Markdown 回执。
 *
 * 每条回执都以"已调用工具"开头并列出真实调用的工具名——这是让审计记录和用户看到的
 * 内容对得上的最低成本做法，也避免把"没执行"说成"已执行"。
 */
@Component
public class ToolResponseFormatter {

    private final EmployeeBusinessService employeeBusinessService;

    public ToolResponseFormatter(EmployeeBusinessService employeeBusinessService) {
        this.employeeBusinessService = employeeBusinessService;
    }

    /** 姓名为主、编号为辅：姓名给人看，编号才是授权和执行使用的稳定标识。 */
    public String employeeLabel(String employeeId) {
        return employeeBusinessService.findEmployee(employeeId)
                .map(employee -> employee.getName() + "（" + employee.getEmployeeId() + "）")
                .orElse(employeeId);
    }

    public String toolNotFound(String toolName, String subject) {
        return "已调用工具：`" + toolName + "`\n\n" + subject;
    }

    public String employeeInfo(EmployeeServiceTools.EmployeeInfo info) {
        return """
                已调用工具：`getEmployeeInfo`

                %s的基本信息如下：
                - 姓名：%s
                - 部门：%s
                - 职位：%s
                - 邮箱：%s
                - 电话：%s
                - 入职日期：%s
                """.formatted(
                info.getName() + "（" + info.getEmployeeId() + "）",
                info.getName(),
                info.getDepartment(),
                info.getPosition(),
                info.getEmail(),
                info.getPhone(),
                info.getJoinDate()
        );
    }

    public String leaveBalance(EmployeeServiceTools.LeaveBalanceInfo balance) {
        return """
                已调用工具：`getLeaveBalance`

                %s的假期余额：
                - 年假：%d 天
                - 病假：%d 天
                - 婚假：%d 天
                - 产假：%d 天
                """.formatted(
                employeeLabel(balance.getEmployeeId()),
                balance.getAnnualLeave(),
                balance.getSickLeave(),
                balance.getMarriageLeave(),
                balance.getMaternityLeave()
        );
    }

    public String leaveApplicationStatus(EmployeeServiceTools.LeaveApplicationStatus status) {
        return """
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
                employeeLabel(status.getEmployeeId()),
                status.getLeaveType(),
                status.getStartDate(),
                status.getEndDate(),
                status.getDays(),
                status.getReason(),
                status.getApplyDate(),
                orDefault(status.getReviewerId()),
                orDefault(status.getReviewComment()),
                orDefault(status.getReviewedAt())
        );
    }

    public String reimbursementStatus(EmployeeServiceTools.ReimbursementStatus status) {
        return """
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
                employeeLabel(status.getEmployeeId()),
                status.getType(),
                status.getAmount(),
                status.getDescription(),
                status.getInvoiceNumber() == null ? "未填写" : status.getInvoiceNumber(),
                status.getApplyDate(),
                orDefault(status.getReviewerId()),
                orDefault(status.getReviewComment()),
                orDefault(status.getReviewedAt())
        );
    }

    public String insufficientLeaveBalance(String employeeId, String leaveType, int requestedDays, int availableDays) {
        return """
                已调用工具：`getLeaveBalance`

                %s的%s余额不足，本次请假未提交：申请 %d 天，当前可用 %d 天。
                """.formatted(employeeLabel(employeeId), leaveTypeLabel(leaveType), requestedDays, availableDays);
    }

    public String leaveApplied(
            String employeeId,
            String applicationId,
            String leaveType,
            String startDate,
            String endDate,
            int days,
            Integer remainingDays,
            boolean usedRelativeDate) {
        String calledTools = (usedRelativeDate ? "`getCurrentDate`、" : "")
                + (remainingDays == null ? "" : "`getLeaveBalance`、") + "`applyLeave`";
        String balanceNote = remainingDays == null
                ? "事假不扣减假期余额"
                : "剩余%s：%d 天".formatted(leaveTypeLabel(leaveType), remainingDays);
        return """
                已调用工具：%s

                请假申请已提交。
                - 编号：%s
                - 员工：%s
                - 类型：%s
                - 时间：%s 至 %s，共 %d 天
                - %s
                - 状态：待审批
                """.formatted(
                calledTools,
                applicationId,
                employeeLabel(employeeId),
                leaveTypeLabel(leaveType),
                startDate,
                endDate,
                days,
                balanceNote
        );
    }

    public String leaveApplicationFailed(
            String employeeId, String reason, String leaveType, String startDate, String endDate, int days) {
        return """
                已调用工具：`applyLeave`

                请假申请未提交成功：%s
                - 员工：%s
                - 假期类型：%s
                - 日期：%s 至 %s，共 %d 天
                """.formatted(reason, employeeLabel(employeeId), leaveType, startDate, endDate, days);
    }

    public String reimbursementApplied(String employeeId, String applicationId, String type, double amount) {
        return reimbursementApplied(employeeId, applicationId, type, amount, null);
    }

    public String reimbursementApplied(String employeeId, String applicationId, String type, double amount,
                                       String description) {
        String purpose = description == null || description.isBlank() ? "" : "\n- 说明：" + description;
        return """
                已调用工具：`applyReimbursement`

                报销申请已提交成功。
                - 申请编号：%s
                - 员工：%s
                - 类型：%s
                - 金额：%.2f 元%s
                - 状态：待审批
                """.formatted(applicationId, employeeLabel(employeeId), reimbursementTypeLabel(type), amount, purpose);
    }

    public String reimbursementFailed(String employeeId, String reason, String type, double amount) {
        return """
                已调用工具：`applyReimbursement`

                报销申请未提交成功：%s
                - 员工：%s
                - 类型：%s
                - 金额：%.2f 元
                """.formatted(reason, employeeLabel(employeeId), reimbursementTypeLabel(type), amount);
    }

    public String timeAnswer(
            String currentDateTime, String currentDate, String dayOfWeek, String monthEnd, int workDaysToMonthEnd) {
        return """
                已调用工具：`getCurrentDateTime`、`getDayOfWeek`、`calculateWorkDaysBetween`

                当前时间：%s
                今天是：%s，%s
                从今天到本月底（%s）共有 **%d 个工作日**。
                """.formatted(currentDateTime, currentDate, dayOfWeek, monthEnd, workDaysToMonthEnd);
    }

    public static String applicationPreview(ToolArgumentParser.ApplicationDraft draft) {
        return switch (draft) {
            case ToolArgumentParser.Leave leave -> "**%s · %d 天**  \n%s 至 %s".formatted(
                    leaveTypeLabel(leave.type()), leave.days(), leave.start(), leave.end());
            case ToolArgumentParser.Reimbursement expense -> String.format(java.util.Locale.ROOT,
                    "**%s报销 · %.2f 元**  \n说明：%s",
                    reimbursementTypeLabel(expense.type()), expense.amount(),
                    expense.description() == null ? "" : expense.description());
            case ToolArgumentParser.Incomplete missing -> missing.reason();
        };
    }

    private static String reimbursementTypeLabel(String type) {
        return switch (type) {
            case "TRANSPORT" -> "交通费";
            case "MEAL" -> "餐费";
            case "TRAVEL" -> "差旅费";
            case "OFFICE" -> "办公费";
            default -> "其他费用";
        };
    }

    public static String leaveTypeLabel(String leaveType) {
        return switch (leaveType) {
            case "SICK" -> "病假";
            case "PERSONAL" -> "事假";
            case "MARRIAGE" -> "婚假";
            case "MATERNITY" -> "产假";
            default -> "年假";
        };
    }

    private String orDefault(String text) {
        return text == null || text.isBlank() ? "暂无" : text;
    }
}
