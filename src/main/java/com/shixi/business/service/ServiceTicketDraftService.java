package com.shixi.business.service;

import com.shixi.business.model.ServiceTicketDraft;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 把员工的自然语言诉求整理成结构化工单草稿。
 *
 * 模型只负责抽取字段，不做任何业务写入；优先级、SLA、受理组、必填字段这些
 * 有企业规则的部分由确定性代码补齐，模型返回异常时整条链路退化到规则兜底，
 * 保证服务台入口不会因为一次 LLM 调用失败而不可用。
 */
@Service
@Slf4j
public class ServiceTicketDraftService {

    private static final Pattern TICKET_ID_PATTERN = Pattern.compile("\\bTK-[A-Z]+-\\d{8}-[A-Z0-9]{6}\\b");
    private static final List<String> VALID_PRIORITIES = List.of("P0", "P1", "P2", "P3");

    private static final String DRAFT_PROMPT = """
            你是企业服务台工单整理助手。
            请把用户诉求整理成结构化工单草稿，只输出字段值，不要执行真实业务。
            requirementType 应简短，例如：请假处理、报销异常、办公用品申领、账号权限、行政咨询。
            priority 只能是 P0、P1、P2、P3；普通办公用品和常规咨询为 P3，请假/报销为 P2，紧急投诉为 P1/P0。
            requiredFields 是正式提交该类工单需要收集的字段；missingFields 是当前用户描述仍缺少的字段。
            actionItems 是服务台接下来应该做的动作，3 到 5 条。
            """;

    private final ChatClient chatClient;

    public ServiceTicketDraftService(@Nullable ChatClient.Builder chatClientBuilder) {
        this.chatClient = chatClientBuilder == null ? null : chatClientBuilder.build();
    }

    /**
     * 起草工单。当前登录人即工单提出人，不接受前端传入的员工身份。
     */
    public ServiceTicketDraft draft(String message) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message 不能为空");
        }
        return enrich(extractFields(message), message);
    }

    private ExtractedFields extractFields(String message) {
        if (chatClient == null) {
            return null;
        }
        try {
            return chatClient.prompt()
                    .system(DRAFT_PROMPT)
                    .user(message)
                    .call()
                    .entity(ExtractedFields.class);
        } catch (Exception e) {
            log.warn("工单字段抽取失败，改用规则兜底: {}", e.getMessage());
            return null;
        }
    }

    private ServiceTicketDraft enrich(ExtractedFields extracted, String message) {
        CurrentUser user = CurrentUserContext.require();
        String requirementType = firstNonBlank(
                extracted == null ? null : extracted.requirementType(),
                detectRequirementType(message)
        );
        String priority = normalizePriority(
                extracted == null ? null : extracted.priority(),
                requirementType,
                message
        );
        List<String> requiredFields = firstNonEmpty(
                extracted == null ? null : extracted.requiredFields(),
                defaultRequiredFields(requirementType)
        );
        // 模型没抽出缺失字段时不臆造：兜底路径认为所有必填字段都还没收集。
        List<String> missingFields = extracted == null
                ? requiredFields
                : nullToEmpty(extracted.missingFields());

        return new ServiceTicketDraft(
                extractTicketId(message).orElseGet(() -> generateTicketId(requirementType)),
                user.displayName(),
                user.employeeId(),
                "待服务台确认",
                requirementType,
                firstNonBlank(extracted == null ? null : extracted.title(), requirementType + "工单"),
                firstNonBlank(extracted == null ? null : extracted.description(), message),
                priority,
                missingFields.isEmpty() ? ServiceTicketDraft.STATUS_READY : ServiceTicketDraft.STATUS_NEED_MORE_INFO,
                detectAssigneeGroup(requirementType),
                detectSla(priority),
                requiredFields,
                missingFields,
                firstNonEmpty(extracted == null ? null : extracted.actionItems(), defaultActionItems(requirementType)),
                LocalDateTime.now().toString()
        );
    }

    private Optional<String> extractTicketId(String message) {
        Matcher matcher = TICKET_ID_PATTERN.matcher(message);
        return matcher.find() ? Optional.of(matcher.group()) : Optional.empty();
    }

    private String generateTicketId(String requirementType) {
        String prefix = switch (requirementType) {
            case "请假处理" -> "TK-LEAVE";
            case "报销异常" -> "TK-REIM";
            case "办公用品申领" -> "TK-OFFICE";
            case "账号权限" -> "TK-ACCESS";
            default -> "TK-SVC";
        };
        return prefix
                + "-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
    }

    private String detectRequirementType(String message) {
        if (containsAny(message, "请假", "年假", "病假", "事假", "休假")) return "请假处理";
        if (containsAny(message, "报销", "发票", "差旅", "打车", "交通费")) return "报销异常";
        if (containsAny(message, "办公用品", "电脑", "鼠标", "键盘", "工牌", "设备")) return "办公用品申领";
        if (containsAny(message, "账号", "权限", "登录", "密码")) return "账号权限";
        return "行政咨询";
    }

    private String detectAssigneeGroup(String requirementType) {
        return switch (requirementType) {
            case "请假处理" -> "HR 服务台";
            case "报销异常" -> "财务服务台";
            case "办公用品申领" -> "行政服务台";
            case "账号权限" -> "IT 服务台";
            default -> "综合服务台";
        };
    }

    private String normalizePriority(String priority, String requirementType, String message) {
        if (priority != null && VALID_PRIORITIES.contains(priority)) {
            return priority;
        }
        if (containsAny(message, "紧急", "马上", "今天必须", "严重")) {
            return "P1";
        }
        if ("请假处理".equals(requirementType) || "报销异常".equals(requirementType)) {
            return "P2";
        }
        return "P3";
    }

    static String detectSla(String priority) {
        return switch (priority) {
            case "P0" -> "2 小时内响应";
            case "P1" -> "4 小时内响应";
            case "P2" -> "1 个工作日内响应";
            default -> "2 个工作日内响应";
        };
    }

    private List<String> defaultRequiredFields(String requirementType) {
        return switch (requirementType) {
            case "请假处理" -> List.of("假期类型", "开始日期", "结束日期或天数", "请假原因");
            case "报销异常" -> List.of("报销类型", "金额", "费用日期", "发票或凭证", "说明");
            case "办公用品申领" -> List.of("物品名称", "数量", "用途", "期望领取日期");
            case "账号权限" -> List.of("系统名称", "权限范围", "业务原因", "期望开通时间");
            default -> List.of("诉求说明", "期望处理时间");
        };
    }

    private List<String> defaultActionItems(String requirementType) {
        return switch (requirementType) {
            case "办公用品申领" -> List.of("确认物品名称、数量和用途", "检查行政库存", "提交行政服务台审批", "通知员工领取时间");
            case "请假处理" -> List.of("确认假期类型、日期和天数", "校验假期余额", "生成请假申请", "通知直属负责人审批");
            case "报销异常" -> List.of("确认报销类型和金额", "核对发票或凭证", "提交财务服务台", "同步处理进度");
            default -> List.of("补齐必要字段", "分派到对应服务台", "跟踪处理状态");
        };
    }

    private boolean containsAny(String text, String... keywords) {
        if (text == null) {
            return false;
        }
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private String firstNonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private List<String> firstNonEmpty(List<String> value, List<String> fallback) {
        return value == null || value.isEmpty() ? fallback : List.copyOf(value);
    }

    private List<String> nullToEmpty(List<String> value) {
        return value == null ? List.of() : List.copyOf(value);
    }

    /** 模型负责抽取的部分，企业规则字段不在其中。 */
    record ExtractedFields(
            String requirementType,
            String title,
            String description,
            String priority,
            List<String> requiredFields,
            List<String> missingFields,
            List<String> actionItems) {
    }
}
