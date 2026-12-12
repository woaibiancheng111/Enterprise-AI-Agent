package com.shixi.gateway;

import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Routes trusted business operations explicitly and treats ordinary language as
 * a read-only knowledge request. Unknown wording must never be confused with an
 * unknown executable operation.
 */
@Component
public class ToolIntentClassifier {

    private static final Pattern APPLICATION_ID_PATTERN =
            Pattern.compile("\\b[LR](?:[A-F0-9]{30}|\\d{4})\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEAVE_DURATION_PATTERN =
            Pattern.compile("(?:请|休)\\s*(?:\\d+|[一二两三四五六七八九十]+)\\s*天");
    private static final Pattern DATE_PATTERN =
            Pattern.compile("\\d{4}(?:-|年)\\d{1,2}(?:-|月)\\d{1,2}(?:日|号)?");

    public Classification classify(String message) {
        String text = normalize(message);
        if (text.isBlank()) {
            return unknown();
        }

        if (isApplicationStatus(text, message)) {
            // employeeScoped = false：网关拿不到申请单背后的 employeeId（EmployeeTargetResolver 只认姓名和工号），
            // 所以申请单类查询的行级校验由工具层 assertCanAccessEmployee 兜底，拒绝时由网关记 TOOL_LAYER_DENY。
            return business("getApplicationStatus", ToolRiskLevel.LOW, false);
        }
        boolean leaveDuration = LEAVE_DURATION_PATTERN.matcher(message).find();
        boolean leaveDomain = leaveDuration || containsAny(text,
                "假期", "请假", "休假", "年假", "病假", "事假", "婚假", "产假");
        boolean reimbursementDomain = containsAny(text,
                "报销", "发票", "交通费", "差旅", "餐费", "打车", "车费");

        if (isKnowledgeQuestion(text)) {
            return knowledge();
        }

        boolean explicitWrite = containsAny(text, "申请", "办理", "提交", "发起");

        if (reimbursementDomain && explicitWrite) {
            return business("applyReimbursement", ToolRiskLevel.HIGH, true);
        }
        if (leaveDomain && explicitWrite) {
            return business("applyLeave", ToolRiskLevel.HIGH, true);
        }

        if (isLeaveBalanceRead(text, leaveDomain)) {
            return business("getLeaveBalance", ToolRiskLevel.LOW, true);
        }
        if (isEmployeeInfoRead(text)) {
            return business("getEmployeeInfo", ToolRiskLevel.LOW, true);
        }

        boolean requestedAction = containsAny(text, "我要", "我想", "帮我", "给我", "帮员工", "替我");
        if (reimbursementDomain && requestedAction) {
            return business("applyReimbursement", ToolRiskLevel.HIGH, true);
        }
        if (leaveDomain && (requestedAction
                || leaveDuration
                || DATE_PATTERN.matcher(message).find()
                || containsAny(text, "今天请", "明天请", "后天请"))) {
            return business("applyLeave", ToolRiskLevel.HIGH, true);
        }

        if (containsAny(text, "今天", "现在", "星期", "工作日", "月底", "日期")) {
            return new Classification(RouteType.UTILITY, "timeTools", ToolRiskLevel.LOW, false);
        }

        if (isInformationalQuestion(text)) {
            return knowledge();
        }
        if (isUnsupportedActionRequest(text)) {
            return unknown();
        }

        // RAG is the safe default for free-form language. It can answer only from
        // retrieved enterprise evidence and cannot mutate business state.
        return knowledge();
    }

    public boolean isBusinessWrite(String message) {
        String toolName = classify(message).toolName();
        return "applyLeave".equals(toolName) || "applyReimbursement".equals(toolName);
    }

    public boolean isKnowledgeRequest(String message) {
        return classify(message).routeType() == RouteType.KNOWLEDGE;
    }

    private boolean isKnowledgeQuestion(String text) {
        if (containsAny(text, "知识库", "公司文档", "规章制度")) {
            return true;
        }
        boolean knowledgeDomain = containsAny(text,
                "假期", "请假", "休假", "年假", "病假", "事假", "婚假", "产假",
                "报销", "考勤", "福利", "信息安全", "离职", "绩效", "办公", "公司");
        boolean questionOrPolicyMarker = containsAny(text,
                "怎么", "如何", "什么", "哪些", "是否", "需要什么", "需要哪些", "要求", "流程",
                "制度", "政策", "规定", "材料", "标准", "注意事项", "怎么办");
        return knowledgeDomain && questionOrPolicyMarker;
    }

    private boolean isInformationalQuestion(String text) {
        return containsAny(text,
                "怎么", "如何", "为什么", "什么", "哪些", "哪里", "多久", "多少", "是否",
                "能不能", "可不可以", "有没有", "介绍", "说明", "指南", "教程", "要求", "流程", "规定");
    }

    private boolean isUnsupportedActionRequest(String text) {
        return containsAny(text,
                "删除", "修改", "更新", "新增", "创建", "审批", "批准", "驳回", "转账", "付款", "打款",
                "发送", "发邮件", "导出", "重置", "解锁", "停用", "启用", "执行", "运行", "调用", "授权",
                "申请", "办理", "提交", "发起");
    }

    private boolean isLeaveBalanceRead(String text, boolean leaveDomain) {
        if (!leaveDomain && !text.contains("余额")) {
            return false;
        }
        boolean balanceMeaning = containsAny(text,
                "余额", "还剩", "剩余", "剩几天", "还有几天", "多少天", "几天假");
        boolean queryAction = containsAny(text, "查", "查询", "查看", "看一下", "了解", "多少", "几天");
        boolean selfLeaveSummary = containsAny(text, "我的假期", "我的年假", "本人假期");
        return balanceMeaning || queryAction || selfLeaveSummary;
    }

    private boolean isEmployeeInfoRead(String text) {
        return containsAny(text,
                "员工信息", "基本信息", "个人资料", "员工资料", "我的信息", "我的资料", "邮箱", "电话", "是谁");
    }

    private boolean isApplicationStatus(String text, String originalMessage) {
        return text.contains("状态")
                && (APPLICATION_ID_PATTERN.matcher(originalMessage).find()
                || containsAny(text, "申请", "请假", "报销"));
    }

    private Classification unknown() {
        return new Classification(RouteType.UNSUPPORTED_ACTION, "unknownTool", ToolRiskLevel.MEDIUM, false);
    }

    private Classification knowledge() {
        return new Classification(RouteType.KNOWLEDGE, "searchKnowledgeBase", ToolRiskLevel.LOW, false);
    }

    private Classification business(String toolName, ToolRiskLevel riskLevel, boolean employeeScoped) {
        return new Classification(RouteType.BUSINESS_TOOL, toolName, riskLevel, employeeScoped);
    }

    private String normalize(String message) {
        return message == null ? "" : message.trim().toLowerCase(Locale.ROOT);
    }

    private boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    public enum RouteType {
        KNOWLEDGE,
        BUSINESS_TOOL,
        UTILITY,
        UNSUPPORTED_ACTION
    }

    public record Classification(
            RouteType routeType,
            String toolName,
            ToolRiskLevel riskLevel,
            boolean employeeScoped) {
    }
}
