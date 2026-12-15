package com.shixi.gateway;

import com.shixi.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ToolPolicyService {

    private final EmployeeTargetResolver employeeTargetResolver;
    private final ToolIntentClassifier intentClassifier;

    public ToolPolicyService(
            EmployeeTargetResolver employeeTargetResolver,
            ToolIntentClassifier intentClassifier) {
        this.employeeTargetResolver = employeeTargetResolver;
        this.intentClassifier = intentClassifier;
    }

    public ToolAccessDecision evaluate(CurrentUser user, String message) {
        ToolIntentClassifier.Classification intent = intentClassifier.classify(message);
        EmployeeTargetResolver.Resolution target = intent.employeeScoped()
                ? employeeTargetResolver.resolve(user, message)
                : EmployeeTargetResolver.Resolution.missing("当前工具不需要员工目标");

        if ("unknownTool".equals(intent.toolName())) {
            String reason = switch (intent.routeType()) {
                case DECLINED_SUBMISSION -> "本次未提交新申请。如需撤销已有申请，请联系审批人。";
                case SERVICE_TICKET -> "请前往“服务工单”起草诉求，核对信息后再提交。";
                default -> "检测到未注册的业务操作请求，网关已停止该操作。";
            };
            return new ToolAccessDecision(
                    ToolAccessDecision.Decision.DENY,
                    intent.riskLevel(),
                    intent.toolName(),
                    target.employeeId(),
                    target.employeeName(),
                    reason
            );
        }

        if (intent.employeeScoped() && !target.resolved()) {
            return new ToolAccessDecision(
                    ToolAccessDecision.Decision.DENY,
                    intent.riskLevel(),
                    intent.toolName(),
                    target.employeeId(),
                    target.employeeName(),
                    target.reason()
            );
        }

        if (target.resolved() && !user.canAccessEmployee(target.employeeId())) {
            return new ToolAccessDecision(
                    ToolAccessDecision.Decision.DENY,
                    intent.riskLevel(),
                    intent.toolName(),
                    target.employeeId(),
                    target.employeeName(),
                    "当前账号角色为 " + user.role() + "，不能访问" + target.displayLabel() + "的数据"
            );
        }

        if (intent.riskLevel() == ToolRiskLevel.HIGH) {
            return new ToolAccessDecision(
                    ToolAccessDecision.Decision.NEED_CONFIRMATION,
                    intent.riskLevel(),
                    intent.toolName(),
                    target.employeeId(),
                    target.employeeName(),
                    "写入型业务工具需要用户二次确认后才会执行"
            );
        }

        String allowReason = "searchKnowledgeBase".equals(intent.toolName())
                ? "自然语言问题进入只读知识检索，不触发业务写操作"
                : "低风险业务查询允许直接执行";
        return new ToolAccessDecision(
                ToolAccessDecision.Decision.ALLOW,
                intent.riskLevel(),
                intent.toolName(),
                target.employeeId(),
                target.employeeName(),
                allowReason
        );
    }

    public List<ToolPolicyCard> policyCatalog() {
        return List.of(
                new ToolPolicyCard(
                        "employee-self-read",
                        "员工自助查询",
                        "getLeaveBalance / getEmployeeInfo",
                        ToolRiskLevel.LOW,
                        "EMPLOYEE 只能访问本人；HR 可按姓名访问全部员工；ADMIN 不具备员工数据权限",
                        "ALLOW 或 DENY",
                        false
                ),
                new ToolPolicyCard(
                        "knowledge-grounding",
                        "企业知识检索",
                        "knowledge-rag-pipeline",
                        ToolRiskLevel.LOW,
                        "普通自然语言默认进入只读 RAG，通过 BM25 与向量检索融合并返回可核验引用",
                        "READ_ONLY + CITATION + AUDIT",
                        false
                ),
                new ToolPolicyCard(
                        "business-write-confirmation",
                        "业务写入确认",
                        "applyLeave / applyReimbursement",
                        ToolRiskLevel.HIGH,
                        "写入型工具会改变业务状态，执行前必须生成确认令牌",
                        "NEED_CONFIRMATION -> ALLOW",
                        true
                ),
                new ToolPolicyCard(
                        "hr-employee-access",
                        "HR 员工数据访问",
                        "employee-service tools",
                        ToolRiskLevel.MEDIUM,
                        "仅 HR 可以跨员工访问，每次调用必须记录 actor、target 和结果",
                        "ALLOW + AUDIT",
                        false
                ),
                new ToolPolicyCard(
                        "admin-system-governance",
                        "管理员系统治理",
                        "user-management / knowledge-management / global-audit",
                        ToolRiskLevel.MEDIUM,
                        "ADMIN 管理账号、角色与企业知识库并查看全局审计，但不能读取员工敏感数据或处理 HR 审批",
                        "RBAC + AUDIT",
                        false
                ),
                new ToolPolicyCard(
                        "unknown-tool-guard",
                        "未注册操作保护",
                        "unknownTool",
                        ToolRiskLevel.MEDIUM,
                        "普通问答进入 RAG；只有未注册的执行、修改或审批请求按 fail-closed 原则拒绝",
                        "DENY",
                        false
                )
        );
    }

    public record ToolPolicyCard(
            String code,
            String name,
            String tools,
            ToolRiskLevel riskLevel,
            String rule,
            String decisionFlow,
            boolean confirmationRequired
    ) {
    }
}
