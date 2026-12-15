package com.shixi.gateway;

import com.shixi.rag.service.QueryRewriter;
import com.shixi.tool.ToolArgumentParser;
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

    private static final Pattern LEAVE_DURATION_PATTERN =
            Pattern.compile("(?:请|休)\\s*(?:\\d+|[一二两三四五六七八九十]+)\\s*天");
    private static final Pattern DATE_PATTERN =
            Pattern.compile("\\d{4}(?:-|年)\\d{1,2}(?:-|月)\\d{1,2}(?:日|号)?");

    public Classification classify(String message) {
        String text = normalize(message);
        if (text.isBlank()) {
            return unknown();
        }

        boolean leaveDuration = LEAVE_DURATION_PATTERN.matcher(message).find();
        boolean leaveDomain = leaveDuration || containsAny(text,
                "假期", "请假", "休假", "年假", "病假", "事假", "婚假", "产假");
        boolean reimbursementDomain = containsAny(text,
                "报销", "发票", "交通费", "差旅", "餐费", "打车", "车费");
        if (QueryRewriter.declinesSubmission(text)) {
            return QueryRewriter.isPolicyQuery(text) ? knowledge()
                    : new Classification(RouteType.DECLINED_SUBMISSION, "unknownTool", ToolRiskLevel.LOW, false);
        }
        if (QueryRewriter.requestsTicket(text) || QueryRewriter.requestsHumanSupport(text)
                || QueryRewriter.isExplicitFeedbackRequest(text)) {
            return new Classification(RouteType.SERVICE_TICKET, "unknownTool", ToolRiskLevel.LOW, false);
        }

        // 按申请单查询时，员工归属由工具层读取申请后验证，拒绝仍由网关审计。
        if (ToolArgumentParser.hasApplicationId(text)) {
            return business("getApplicationStatus", ToolRiskLevel.LOW, false);
        }
        if (isKnowledgeQuestion(text)) {
            return knowledge();
        }
        if (isApplicationStatus(text, leaveDomain, reimbursementDomain)) {
            return business("getApplicationStatus", ToolRiskLevel.LOW, false);
        }
        if (QueryRewriter.isLeaveBalanceQuery(text)) {
            return business("getLeaveBalance", ToolRiskLevel.LOW, true);
        }
        if ((leaveDomain || reimbursementDomain) && QueryRewriter.isPolicyQuery(text)) {
            return knowledge();
        }

        boolean explicitWrite = containsAny(text, "申请", "办理", "提交", "发起");
        if (!explicitWrite && isLeaveBalanceRead(text, leaveDomain)) {
            return business("getLeaveBalance", ToolRiskLevel.LOW, true);
        }
        if (isEmployeeInfoRead(text)) {
            return business("getEmployeeInfo", ToolRiskLevel.LOW, true);
        }
        if (isUnsupportedActionRequest(text)) {
            return isInformationalQuestion(text) ? knowledge() : unknown();
        }

        boolean requestedAction = explicitWrite || containsAny(text,
                "我要", "我想", "帮我", "给我", "替我", "我报销", "帮员工", "替员工", "给员工", "为员工", "代办");
        if (reimbursementDomain && requestedAction) {
            return business("applyReimbursement", ToolRiskLevel.HIGH, true);
        }
        if (leaveDomain && (requestedAction
                || leaveDuration
                || DATE_PATTERN.matcher(message).find()
                || containsAny(text, "今天请", "明天请", "后天请"))) {
            return business("applyLeave", ToolRiskLevel.HIGH, true);
        }

        if (containsAny(text, "今天", "现在", "星期", "工作日", "月底", "日期", "几点", "几号", "当前时间")) {
            return new Classification(RouteType.UTILITY, "timeTools", ToolRiskLevel.LOW, false);
        }

        if (isInformationalQuestion(text)) {
            return knowledge();
        }
        if (explicitWrite) {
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
        if (containsAny(text, "知识库", "公司文档", "规章制度", "制度", "政策", "规定", "流程", "规则")) {
            return true;
        }
        boolean knowledgeDomain = containsAny(text,
                "假期", "请假", "休假", "年假", "病假", "事假", "婚假", "产假",
                "报销", "考勤", "福利", "信息安全", "离职", "绩效", "办公", "公司", "工单", "投诉", "转人工");
        boolean questionOrPolicyMarker = containsAny(text,
                "怎么", "如何", "什么", "哪些", "是否", "需要什么", "需要哪些", "要求", "流程",
                "材料", "标准", "注意事项", "怎么办");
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
                "发送", "发邮件", "导出", "重置", "解锁", "停用", "启用", "执行", "运行", "调用", "授权");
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

    private boolean isApplicationStatus(String text, boolean leaveDomain, boolean reimbursementDomain) {
        if (!QueryRewriter.isStatusQuery(text) && !containsAny(text, "查", "看下", "提交的", "申请的", "办理的")) {
            return false;
        }
        return reimbursementDomain || containsAny(text, "申请", "提交", "审批")
                || (leaveDomain && containsAny(text, "状态", "进度", "历史", "记录", "明细", "到哪"));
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
        DECLINED_SUBMISSION,
        SERVICE_TICKET,
        UNSUPPORTED_ACTION
    }

    public record Classification(
            RouteType routeType,
            String toolName,
            ToolRiskLevel riskLevel,
            boolean employeeScoped) {
    }
}
