package com.shixi.gateway;

import com.shixi.tool.ToolArgumentParser;
import com.shixi.tool.ToolOrchestrationService;
import com.shixi.tool.ToolResponseFormatter;
import com.shixi.business.service.ToolAuditService;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import com.shixi.security.TraceContext;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
public class AgentGatewayService {

    private final ToolPolicyService toolPolicyService;
    private final ToolConfirmationService confirmationService;
    private final ToolOrchestrationService toolOrchestrationService;
    private final ToolAuditService toolAuditService;
    private final ToolIntentClassifier intentClassifier;
    private final ToolArgumentParser argumentParser;
    private final ApplicationConversation conversation;

    public AgentGatewayService(
            ToolPolicyService toolPolicyService,
            ToolConfirmationService confirmationService,
            ToolOrchestrationService toolOrchestrationService,
            ToolAuditService toolAuditService,
            ToolIntentClassifier intentClassifier,
            ToolArgumentParser argumentParser, ApplicationConversation conversation) {
        this.conversation = conversation;
        this.argumentParser = argumentParser;
        this.toolPolicyService = toolPolicyService;
        this.confirmationService = confirmationService;
        this.toolOrchestrationService = toolOrchestrationService;
        this.toolAuditService = toolAuditService;
        this.intentClassifier = intentClassifier;
    }

    public GatewayToolResponse handle(String message, String chatId) {
        String traceId = UUID.randomUUID().toString();
        TraceContext.set(traceId);
        try {
            return doHandle(message, chatId, traceId);
        } finally {
            TraceContext.clear();
        }
    }

    private GatewayToolResponse doHandle(String message, String chatId, String traceId) {
        String effectiveMessage = requireMessage(message);
        String effectiveChatId = normalizeChatId(chatId);
        CurrentUser user = CurrentUserContext.require();
        var followUp = conversation.followUp(user, effectiveChatId, effectiveMessage);
        if (followUp != null) effectiveMessage = followUp.original();
        ToolIntentClassifier.Classification route = intentClassifier.classify(effectiveMessage);
        boolean cancelDraft = effectiveMessage.matches("取消|取消草稿|清空草稿");
        if (route.routeType() == ToolIntentClassifier.RouteType.DECLINED_SUBMISSION || cancelDraft) {
            conversation.clear(user, effectiveChatId);
            if (cancelDraft) {
                return GatewayToolResponse.fromDecision(true, traceId, GatewayExecutionStatus.NOT_EXECUTED,
                        "已清除未补齐的申请。待确认操作请在对应卡片上取消。",
                        new ToolAccessDecision(ToolAccessDecision.Decision.ALLOW, ToolRiskLevel.LOW,
                                "clearDraft", null, null, "清除草稿"), null, null);
            }
        }
        if (route.routeType() == ToolIntentClassifier.RouteType.KNOWLEDGE) {
            ToolOrchestrationService.ToolExecutionResult result =
                    toolOrchestrationService.executeKnowledgeQuery(effectiveMessage);
            GatewayToolResponse response = GatewayToolResponse.fromKnowledge(traceId, result);
            auditKnowledge(user, effectiveMessage, effectiveChatId, response);
            return response;
        }
        ToolAccessDecision decision = toolPolicyService.evaluate(user, effectiveMessage);

        if (followUp != null && (!Objects.equals(followUp.employee(), decision.targetEmployeeId())
                || !followUp.tool().equals(decision.toolName()))) {
            conversation.clear(user, effectiveChatId);
            throw new ForbiddenException("申请目标已变更，请重新发起申请");
        }
        if (decision.decision() == ToolAccessDecision.Decision.DENY) {
            GatewayToolResponse response = GatewayToolResponse.fromDecision(
                    false,
                    traceId,
                    GatewayExecutionStatus.NOT_EXECUTED,
                    "工具调用已被网关拦截。\n\n" + decision.reason(),
                    decision,
                    null,
                    null
            );
            audit("POLICY_DECISION", user, effectiveMessage, effectiveChatId, decision, response);
            return response;
        }

        if (decision.decision() == ToolAccessDecision.Decision.NEED_CONFIRMATION) {
            var draft = argumentParser.prepareApplication(decision.toolName(),
                    followUp == null ? effectiveMessage : followUp.render());
            String preview = ToolResponseFormatter.applicationPreview(draft);
            if (draft instanceof ToolArgumentParser.Incomplete) {
                if (followUp == null) conversation.remember(user, effectiveChatId, effectiveMessage, decision);
                GatewayToolResponse response = GatewayToolResponse.fromDecision(false, traceId,
                        GatewayExecutionStatus.NOT_EXECUTED, preview, decision, null, null);
                audit("POLICY_DECISION", user, effectiveMessage, effectiveChatId, decision, response);
                return response;
            }
            if (followUp == null) conversation.clear(user, effectiveChatId);
            ToolConfirmationService.PendingToolCall pending = confirmationService.create(
                    user,
                    effectiveMessage,
                    decision,
                    traceId,
                    effectiveChatId,
                    draft
            );
            GatewayToolResponse response = GatewayToolResponse.fromDecision(
                    true,
                    traceId,
                    GatewayExecutionStatus.PENDING_CONFIRMATION,
                    preview,
                    decision,
                    pending.token(),
                    pending.expiresAt().toString()
            );
            audit("POLICY_DECISION", user, effectiveMessage, effectiveChatId, decision, response);
            return response;
        }

        Optional<ToolOrchestrationService.ToolExecutionResult> executionResult;
        try {
            executionResult = toolOrchestrationService.executeApprovedTool(
                    decision.toolName(),
                    effectiveMessage,
                    decision.targetEmployeeId()
            ).filter(result -> decision.toolName().equals(result.toolName()));
        } catch (ForbiddenException e) {
            return toolLayerDenied(user, effectiveMessage, effectiveChatId, traceId, decision, e);
        }
        boolean executed = isFulfilled(executionResult);
        GatewayToolResponse response = GatewayToolResponse.fromExecution(
                executed,
                traceId,
                executed ? GatewayExecutionStatus.SUCCEEDED : GatewayExecutionStatus.FAILED,
                executionResult.orElse(null),
                "策略已放行，但批准的工具无法解析完整参数，未调用任何其他工具。",
                decision,
                null,
                null
        );
        audit("POLICY_DECISION", user, effectiveMessage, effectiveChatId, decision, response);
        return response;
    }

    @org.springframework.transaction.annotation.Transactional
    public GatewayToolResponse confirm(String confirmationToken, String chatId) {
        String effectiveChatId = normalizeChatId(chatId);
        CurrentUser user = CurrentUserContext.require();
        ToolConfirmationService.PendingToolCall pending = confirmationService.consume(
                        confirmationToken,
                        user,
                        effectiveChatId
                )
                .orElseThrow(() -> new IllegalArgumentException("确认令牌无效、已过期或不属于当前账号及会话"));

        TraceContext.set(pending.traceId());
        try {
            return doConfirm(user, pending);
        } finally {
            TraceContext.clear();
        }
    }

    private GatewayToolResponse doConfirm(CurrentUser user, ToolConfirmationService.PendingToolCall pending) {
        ToolAccessDecision latestDecision = toolPolicyService.evaluate(user, pending.message());
        if (!isSameConfirmableOperation(pending.decision(), latestDecision)) {
            ToolAccessDecision deniedDecision = new ToolAccessDecision(
                    ToolAccessDecision.Decision.DENY,
                    latestDecision.riskLevel(),
                    latestDecision.toolName(),
                    latestDecision.targetEmployeeId(),
                    latestDecision.targetEmployeeName(),
                    "确认前权限或工具策略已变化，请重新发起请求"
            );
            GatewayToolResponse response = GatewayToolResponse.fromDecision(
                    false,
                    pending.traceId(),
                    GatewayExecutionStatus.NOT_EXECUTED,
                    "确认已被网关拒绝，业务工具未执行。",
                    deniedDecision,
                    null,
                    null
            );
            audit("CONFIRMATION_REJECTED", user, pending.message(), pending.chatId(), deniedDecision, response);
            return response;
        }

        Optional<ToolOrchestrationService.ToolExecutionResult> executionResult;
        try {
            executionResult = Optional.of(toolOrchestrationService.executeApplication(
                    pending.decision().toolName(), pending.draft(), pending.decision().targetEmployeeId()
            )).filter(result -> pending.decision().toolName().equals(result.toolName()));
        } catch (ForbiddenException e) {
            return toolLayerDenied(
                    user, pending.message(), pending.chatId(), pending.traceId(), pending.decision(), e);
        }
        boolean executed = isFulfilled(executionResult);
        ToolAccessDecision executionDecision = new ToolAccessDecision(
                ToolAccessDecision.Decision.ALLOW,
                pending.decision().riskLevel(),
                pending.decision().toolName(),
                pending.decision().targetEmployeeId(),
                pending.decision().targetEmployeeName(),
                executed ? "用户已完成二次确认，网关放行执行" : "用户已确认，但工具执行失败"
        );
        GatewayToolResponse response = GatewayToolResponse.fromExecution(
                executed,
                pending.traceId(),
                executed ? GatewayExecutionStatus.SUCCEEDED : GatewayExecutionStatus.FAILED,
                executionResult.orElse(null),
                "确认通过，但批准的工具无法解析完整参数，未调用任何其他工具。",
                executionDecision,
                null,
                null
        );
        audit("TOOL_EXECUTION", user, pending.message(), pending.chatId(), executionDecision, response);
        return response;
    }

    @org.springframework.transaction.annotation.Transactional
    public GatewayToolResponse cancel(String confirmationToken, String chatId) {
        String effectiveChatId = normalizeChatId(chatId);
        CurrentUser user = CurrentUserContext.require();
        ToolConfirmationService.PendingToolCall pending = confirmationService.cancel(
                        confirmationToken,
                        user,
                        effectiveChatId
                )
                .orElseThrow(() -> new IllegalArgumentException("确认令牌无效、已过期或不属于当前账号及会话"));

        TraceContext.set(pending.traceId());
        try {
            GatewayToolResponse response = GatewayToolResponse.fromDecision(
                    false,
                    pending.traceId(),
                    GatewayExecutionStatus.CANCELLED,
                    "操作已取消，业务工具未执行。",
                    pending.decision(),
                    null,
                    null
            );
            audit("CONFIRMATION_CANCELLED", user, pending.message(), pending.chatId(), pending.decision(), response);
            return response;
        } finally {
            TraceContext.clear();
        }
    }

    /**
     * 只有工具真正完成了业务动作才算执行成功。参数不全、余额不足、下游提交失败时，
     * 内容仍然要展示给用户，但状态必须如实记成 FAILED。
     */
    private boolean isFulfilled(Optional<ToolOrchestrationService.ToolExecutionResult> executionResult) {
        return executionResult
                .map(ToolOrchestrationService.ToolExecutionResult::fulfilled)
                .orElse(false);
    }

    /**
     * 工具层（纵深防御的第二层）拒绝时，在网关捕获并如实审计，而不是让 403 穿透出去——
     * 否则被拦下的越权尝试在审计表里一条记录都没有。
     */
    private GatewayToolResponse toolLayerDenied(
            CurrentUser user,
            String message,
            String chatId,
            String traceId,
            ToolAccessDecision decision,
            ForbiddenException exception) {
        ToolAccessDecision denied = new ToolAccessDecision(
                ToolAccessDecision.Decision.DENY,
                decision.riskLevel(),
                decision.toolName(),
                decision.targetEmployeeId(),
                decision.targetEmployeeName(),
                "工具层数据范围校验拒绝：" + exception.getMessage()
        );
        GatewayToolResponse response = GatewayToolResponse.fromDecision(
                false,
                traceId,
                GatewayExecutionStatus.NOT_EXECUTED,
                "工具调用已被业务层拦截。\n\n" + exception.getMessage(),
                denied,
                null,
                null
        );
        audit("TOOL_LAYER_DENY", user, message, chatId, denied, response);
        return response;
    }

    private boolean isSameConfirmableOperation(ToolAccessDecision pending, ToolAccessDecision latest) {
        return latest.decision() == ToolAccessDecision.Decision.NEED_CONFIRMATION
                && pending.toolName().equals(latest.toolName())
                && Objects.equals(pending.targetEmployeeId(), latest.targetEmployeeId());
    }

    private void audit(String eventType, CurrentUser user, String message, String chatId,
                       ToolAccessDecision decision, GatewayToolResponse response) {
        toolAuditService.recordGateway(
                response.traceId(),
                eventType,
                response.decision(),
                response.riskLevel(),
                response.executionStatus().name(),
                response.reason(),
                "gateway." + decision.toolName(),
                "agent-gateway",
                decision.targetEmployeeId(),
                decision.targetEmployeeName(),
                Map.of(
                        "actorRole", user.role(),
                        "chatId", chatId,
                        "message", message
                ),
                Map.of(
                        "success", response.success(),
                        "decision", response.decision(),
                        "executionStatus", response.executionStatus(),
                        "confirmationRequired", response.confirmationRequired()
                ),
                response.success()
        );
    }

    private void auditKnowledge(
            CurrentUser user,
            String message,
            String chatId,
            GatewayToolResponse response) {
        toolAuditService.recordGateway(
                response.traceId(),
                "KNOWLEDGE_RESPONSE",
                response.decision(),
                response.riskLevel(),
                response.executionStatus().name(),
                response.reason(),
                "rag.answer",
                "agent-gateway",
                null,
                null,
                Map.of(
                        "actorRole", user.role(),
                        "chatId", chatId,
                        "message", message
                ),
                Map.of(
                        "success", response.success(),
                        "responseType", response.responseType(),
                        "citationCount", response.citations().size()
                ),
                response.success()
        );
    }

    private String requireMessage(String message) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message 不能为空");
        }
        if (message.length() > 2000) {
            throw new IllegalArgumentException("message 不能超过 2000 个字符");
        }
        return message.trim();
    }

    private String normalizeChatId(String chatId) {
        if (chatId == null || chatId.isBlank()) {
            return "default-user";
        }
        String normalized = chatId.trim();
        if (normalized.length() > 128) {
            throw new IllegalArgumentException("chatId 不能超过 128 个字符");
        }
        return normalized;
    }

    public record GatewayToolResponse(
            boolean success,
            String responseType,
            String traceId,
            String decision,
            String riskLevel,
            GatewayExecutionStatus executionStatus,
            String toolName,
            String targetEmployeeId,
            String targetEmployeeName,
            String reason,
            boolean confirmationRequired,
            String confirmationToken,
            String expiresAt,
            String content,
            List<ToolOrchestrationService.ToolCitation> citations,
            String rewrittenQuery,
            String searchStrategy,
            Long retrievalTimeMs
    ) {
        static GatewayToolResponse fromDecision(
                boolean success,
                String traceId,
                GatewayExecutionStatus executionStatus,
                String content,
                ToolAccessDecision decision,
                String confirmationToken,
                String expiresAt) {
            return new GatewayToolResponse(
                    success,
                    "BUSINESS_TOOL",
                    traceId,
                    decision.decision().name(),
                    decision.riskLevel().name(),
                    executionStatus,
                    decision.toolName(),
                    decision.targetEmployeeId(),
                    decision.targetEmployeeName(),
                    decision.reason(),
                    confirmationToken != null,
                    confirmationToken,
                    expiresAt,
                    content,
                    List.of(),
                    null,
                    null,
                    null
            );
        }

        static GatewayToolResponse fromExecution(
                boolean success,
                String traceId,
                GatewayExecutionStatus executionStatus,
                ToolOrchestrationService.ToolExecutionResult result,
                String fallbackContent,
                ToolAccessDecision decision,
                String confirmationToken,
                String expiresAt) {
            return new GatewayToolResponse(
                    success,
                    "BUSINESS_TOOL",
                    traceId,
                    decision.decision().name(),
                    decision.riskLevel().name(),
                    executionStatus,
                    decision.toolName(),
                    decision.targetEmployeeId(),
                    decision.targetEmployeeName(),
                    decision.reason(),
                    confirmationToken != null,
                    confirmationToken,
                    expiresAt,
                    result == null ? fallbackContent : result.content(),
                    result == null ? List.of() : result.citations(),
                    result == null ? null : result.rewrittenQuery(),
                    result == null ? null : result.searchStrategy(),
                    result == null ? null : result.retrievalTimeMs()
            );
        }

        static GatewayToolResponse fromKnowledge(
                String traceId,
                ToolOrchestrationService.ToolExecutionResult result) {
            return new GatewayToolResponse(
                    true,
                    "KNOWLEDGE",
                    traceId,
                    "ALLOW",
                    ToolRiskLevel.LOW.name(),
                    GatewayExecutionStatus.SUCCEEDED,
                    null,
                    null,
                    null,
                    "只读 RAG 知识回答，不涉及业务工具执行",
                    false,
                    null,
                    null,
                    result.content(),
                    result.citations(),
                    result.rewrittenQuery(),
                    result.searchStrategy(),
                    result.retrievalTimeMs()
            );
        }
    }
}
