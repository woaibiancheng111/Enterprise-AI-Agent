package com.shixi.agent;

import com.shixi.app.EnterpriseApp;
import com.shixi.rag.model.SearchResult;
import com.shixi.rag.service.EnhancedRagService;
import com.shixi.rag.service.QueryRewriter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@Slf4j
public class DigitalTeamService {

    private final QueryRewriter queryRewriter;
    private final EnhancedRagService enhancedRagService;
    private final EnterpriseApp enterpriseApp;
    private final ToolOrchestrationService toolOrchestrationService;

    public DigitalTeamService(
            QueryRewriter queryRewriter,
            EnhancedRagService enhancedRagService,
            EnterpriseApp enterpriseApp,
            ToolOrchestrationService toolOrchestrationService) {
        this.queryRewriter = queryRewriter;
        this.enhancedRagService = enhancedRagService;
        this.enterpriseApp = enterpriseApp;
        this.toolOrchestrationService = toolOrchestrationService;
    }

    public DigitalTeamResponse process(String message, String chatId, int topK) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("请输入要咨询或办理的事项");
        }
        long start = System.currentTimeMillis();
        QueryRewriter.IntentType intent = queryRewriter.recognizeIntent(message);
        SentimentSignal sentiment = analyzeSentiment(message);
        List<AgentStep> steps = new ArrayList<>();
        steps.add(new AgentStep("analyzer", "ANALYZER", "需求识别", "done", "已分析诉求与风险关键词",
                "意图 %s，风险等级 %s".formatted(intent, sentiment.riskLevel())));

        String rewrittenQuery = message;
        List<CitationCard> citations = List.of();
        EnterpriseApp.EmployeeTicket ticket = null;
        List<String> actions = List.of();
        RouteDecision route;
        String answer;
        boolean humanSupport = QueryRewriter.requestsHumanSupport(message) || "HIGH".equals(sentiment.riskLevel());
        if (humanSupport || intent == QueryRewriter.IntentType.FEEDBACK) {
            ticket = enterpriseApp.doChatWithReport(message, chatId);
            route = new RouteDecision(humanSupport ? "HUMAN_ESCALATION" : "SERVICE_TICKET",
                    ticket.priority(), ticket.assigneeGroup(), humanSupport ? "已识别人工介入需求" : "已识别服务工单需求");
            steps.add(routeStep(route));
            steps.add(new AgentStep("ticket", "TICKET", "工单草稿", "done", "已整理工单草稿", ticket.ticketId()));
            answer = ticket.missingFields().isEmpty()
                    ? "工单草稿已生成，请核对后确认提交。"
                    : "工单草稿已生成，请补充缺少的信息后再确认提交。";
            actions = List.of("确认后提交至" + ticket.assigneeGroup());
        } else if (toolOrchestrationService.isToolIntent(message)) {
            route = new RouteDecision("TOOL_WORKFLOW", "P2", "员工服务", "按业务请求核对参数并办理或查询");
            steps.add(routeStep(route));
            answer = enterpriseApp.doChatWithTools(message, chatId);
            steps.add(new AgentStep("tool", "TOOL", "业务办理", "done", "已返回办理结果或补充信息提示", answer));
        } else {
            EnhancedRagService.RagResult result = enhancedRagService.search(message, topK);
            rewrittenQuery = result.getRewrittenQuery();
            citations = result.getResults().stream().map(this::toCitationCard).toList();
            steps.add(new AgentStep("knowledge", "KNOWLEDGE", "知识库检索", "done", "完成混合检索",
                    "命中 %d 条知识片段".formatted(citations.size())));
            if (citations.isEmpty()) {
                route = new RouteDecision("KNOWLEDGE_GAP", "P2", "知识库维护", "知识库未召回相关内容");
                actions = List.of("建议补充相关制度文档");
            } else {
                route = new RouteDecision("AUTO_RAG_RESPONSE", "P3", "制度问答", "根据检索到的制度片段回答");
            }
            steps.add(routeStep(route));
            answer = enhancedRagService.answer(result, chatId);
            steps.add(new AgentStep("responder", "RESPONDER", "问答", "done", "已返回答复", route.reason()));
        }

        TrackerInsight tracker = new TrackerInsight("KNOWLEDGE_GAP".equals(route.routeType()), actions);
        long elapsed = System.currentTimeMillis() - start;
        log.info("综合办理完成: intent={}, risk={}, route={}, time={}ms", intent, sentiment.riskLevel(), route.routeType(), elapsed);
        return new DigitalTeamResponse(true, chatId, message, rewrittenQuery, intent.name(), sentiment, route,
                citations, steps, tracker, answer, elapsed, LocalDateTime.now().toString(), ticket);
    }

    private AgentStep routeStep(RouteDecision route) {
        return new AgentStep("router", "ROUTER", "任务分流", "done", route.reason(), route.assignee());
    }

    private SentimentSignal analyzeSentiment(String message) {
        int score = 82;
        List<String> signals = new ArrayList<>();

        score = applySignal(message, signals, score, 30, "投诉", "举报", "严重", "无法接受", "太差", "离谱");
        score = applySignal(message, signals, score, 22, "生气", "愤怒", "不满", "失望", "催了", "没人处理");
        score = applySignal(message, signals, score, 18, "紧急", "马上", "立刻", "今天必须", "影响工作");
        score = applySignal(message, signals, score, 12, "怎么办", "为什么", "怎么还", "一直");

        if (signals.isEmpty()) {
            signals.add("未发现明显负面情绪信号");
        }

        String riskLevel;
        if (score < 45) {
            riskLevel = "HIGH";
        } else if (score < 68) {
            riskLevel = "MEDIUM";
        } else {
            riskLevel = "LOW";
        }

        return new SentimentSignal(score, riskLevel, signals);
    }

    private int applySignal(String message, List<String> signals, int score, int penalty, String... keywords) {
        for (String keyword : keywords) {
            if (message.contains(keyword)) {
                signals.add(keyword);
                return Math.max(0, score - penalty);
            }
        }
        return score;
    }

    private CitationCard toCitationCard(SearchResult result) {
        return new CitationCard(
                result.getSourceFile(), result.getSourceType(), result.getScore(), result.getHighlight(),
                result.getChunkIndex()
        );
    }

    public record DigitalTeamResponse(
            boolean success,
            String chatId,
            String query,
            String rewrittenQuery,
            String intentType,
            SentimentSignal sentiment,
            RouteDecision route,
            List<CitationCard> citations,
            List<AgentStep> steps,
            TrackerInsight tracker,
            String answer,
            long elapsedMs,
            String createdAt,
            EnterpriseApp.EmployeeTicket ticket
    ) {
    }

    public record SentimentSignal(int score, String riskLevel, List<String> signals) {
    }

    public record RouteDecision(String routeType, String priority, String assignee, String reason) {
    }

    public record AgentStep(String code, String name, String title, String status, String summary, String output) {
    }

    public record CitationCard(String sourceFile, String sourceType, double score, String highlight, int chunkIndex) {
    }

    public record TrackerInsight(boolean knowledgeGap, List<String> actions) {
    }
}
