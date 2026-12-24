package com.shixi.tool;

import org.springframework.stereotype.Component;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从自然语言里抽取业务工具需要的结构化参数。
 *
 * 这一层刻意做成确定性的：策略层已经决定了"调哪个工具、对谁调"，
 * 这里只负责把日期、天数、金额这些参数解析出来，解析不出来就返回空，
 * 由调用方给出明确的追问，而不是让模型猜一个值去执行写操作。
 */
@Component
public class ToolArgumentParser {

    public static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern CHINESE_DATE =
            Pattern.compile("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*(?:日|号)?");
    // 先取完整数值再校验，避免把负数、小数和千分位金额中的尾数当作申请值。
    private static final String QUANTITY = "(?<![A-Za-z\\d.．])((?:[负−－-]\\s*)?\\d+(?:[.,，．]\\d+)*)\\s*";
    private static final Pattern DAYS = Pattern.compile(QUANTITY + "天(?!\\s*半)");
    private static final Pattern CHINESE_DAYS = Pattern.compile("((?:[负−－-]\\s*)?[一二两三四五六七八九十]+)\\s*天(?!\\s*半)");
    private static final Pattern MONEY = Pattern.compile(QUANTITY + "(?:元|块|rmb)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY_FORMAT = Pattern.compile("(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d{1,2}0*)?");
    private static final Pattern LEAVE_REASON = Pattern.compile("(?:原因|事由|理由)\\s*[：:是为]\\s*(.+)", Pattern.DOTALL);
    private static final Pattern EXPENSE_PURPOSE = Pattern.compile("(?:说明|用途|事由|原因)\\s*[：:是为]\\s*(.+)", Pattern.DOTALL);
    private static final Pattern EXPENSE_FILLER = Pattern.compile(
            "帮员工|替员工|给员工|为员工|帮我|我想|我要|申请|报销|办理|提交|发起|替我|给我|员工");
    private static final String[] BARE_EXPENSE_LABELS = {
            "交通费", "差旅费", "餐费", "办公费", "打车费", "办公用品", "其他费用", "车费", "其他", "费用"
    };
    /** 旧版助手报销曾把说明写成这句固定文本；新申请不能再使用它。 */
    public static final String LEGACY_ASSISTANT_EXPENSE_DESCRIPTION = "由智能工具调用根据用户描述创建";
    private static final Pattern LEAVE_APPLICATION_ID = applicationIdPattern("L");
    private static final Pattern REIMBURSEMENT_APPLICATION_ID = applicationIdPattern("R");

    private static final Map<String, Integer> CHINESE_NUMBERS = Map.ofEntries(
            Map.entry("一", 1), Map.entry("二", 2), Map.entry("两", 2), Map.entry("三", 3),
            Map.entry("四", 4), Map.entry("五", 5), Map.entry("六", 6), Map.entry("七", 7),
            Map.entry("八", 8), Map.entry("九", 9), Map.entry("十", 10)
    );

    /** 相对日期词及其相对今天的偏移量，顺序决定匹配优先级（先长后短，避免"后天"被"天"截断）。 */
    private static final Map<String, Integer> RELATIVE_DATES = Map.of("后天", 2, "明天", 1, "今天", 0);

    private final TimeTools timeTools;

    public ToolArgumentParser(TimeTools timeTools) {
        this.timeTools = timeTools;
    }

    /** 抽取绝对日期：支持 {@code 2026-05-12} 和 {@code 2026年5月12日} 两种写法。 */
    public Optional<String> extractDate(String message) {
        if (message == null) {
            return Optional.empty();
        }
        try {
            Matcher iso = ISO_DATE.matcher(message);
            if (iso.find()) {
                return Optional.of(LocalDate.parse(iso.group(), DATE_FORMATTER).toString());
            }
            Matcher chinese = CHINESE_DATE.matcher(message);
            if (chinese.find()) {
                return Optional.of(LocalDate.of(
                        Integer.parseInt(chinese.group(1)),
                        Integer.parseInt(chinese.group(2)),
                        Integer.parseInt(chinese.group(3))).toString());
            }
        } catch (DateTimeException invalidDate) {
            return Optional.empty();
        }
        return Optional.empty();
    }

    /** 只判断是否写了具体日期，便于区分日期无效和缺少日期。 */
    static boolean hasAbsoluteDate(String message) {
        return message != null && (ISO_DATE.matcher(message).find() || CHINESE_DATE.matcher(message).find());
    }

    /** 抽取开始日期：绝对日期优先，其次把"今天/明天/后天"按系统当前日期换算成绝对日期。 */
    public Optional<String> extractStartDate(String message) {
        if (message == null || hasAbsoluteDate(message)) {
            return extractDate(message);
        }
        // 只有确实出现相对日期词时才去读系统时间，避免为一次注定失败的解析多调一次时间工具
        return RELATIVE_DATES.entrySet().stream()
                .filter(entry -> message.contains(entry.getKey()))
                .max(Map.Entry.comparingByValue())
                .map(entry -> LocalDate.parse(timeTools.getCurrentDate(), DATE_FORMATTER)
                        .plusDays(entry.getValue())
                        .format(DATE_FORMATTER));
    }

    /** 抽取天数：支持 {@code 3 天} 和 {@code 三天}。 */
    public Optional<Integer> extractDays(String message) {
        if (message == null) {
            return Optional.empty();
        }
        Matcher matcher = DAYS.matcher(message);
        Matcher chineseMatcher = CHINESE_DAYS.matcher(message);
        if (matcher.find()) {
            String value = matcher.group(1);
            if (matcher.find() || chineseMatcher.find() || !value.matches("\\d+")) {
                return Optional.empty();
            }
            try {
                int days = Integer.parseInt(value);
                return days > 0 ? Optional.of(days) : Optional.empty();
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        if (chineseMatcher.find()) {
            Integer days = CHINESE_NUMBERS.get(chineseMatcher.group(1));
            return chineseMatcher.find() ? Optional.empty() : Optional.ofNullable(days);
        }
        return Optional.empty();
    }

    /** 抽取金额，只接受带单位（元/块/RMB）的正数，避免把工号、天数误当成金额。 */
    public Optional<Double> extractAmount(String message) {
        if (message == null) {
            return Optional.empty();
        }
        Matcher matcher = MONEY.matcher(message);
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

    private static Pattern applicationIdPattern(String prefix) {
        return Pattern.compile("(?<![A-Za-z0-9])" + prefix + "(?:\\d{4}|[0-9A-F]{12})(?![A-Za-z0-9])",
                Pattern.CASE_INSENSITIVE);
    }

    public static boolean hasApplicationId(String message) {
        return message != null && (LEAVE_APPLICATION_ID.matcher(message).find()
                || REIMBURSEMENT_APPLICATION_ID.matcher(message).find());
    }

    public Optional<String> extractLeaveApplicationId(String message) {
        return firstMatch(LEAVE_APPLICATION_ID, message);
    }

    public Optional<String> extractReimbursementApplicationId(String message) {
        return firstMatch(REIMBURSEMENT_APPLICATION_ID, message);
    }

    public Optional<String> extractLeaveReason(String message) {
        if (message == null) {
            return Optional.empty();
        }
        Matcher matcher = LEAVE_REASON.matcher(message);
        return matcher.find() ? Optional.of(matcher.group(1).strip()).filter(reason -> !reason.isEmpty()) : Optional.empty();
    }

    /**
     * 报销说明必须来自员工自己的用途。只写出类型和金额时返回空，由调用方追问，
     * 不能再落到旧的固定文本。
     */
    public Optional<String> extractReimbursementPurpose(String message) {
        if (message == null || message.isBlank()) {
            return Optional.empty();
        }
        Matcher labeled = EXPENSE_PURPOSE.matcher(message);
        if (labeled.find()) {
            return usableExpensePurpose(labeled.group(1));
        }
        String leftover = MONEY.matcher(message).replaceAll(" ");
        leftover = leftover.replaceAll("(?i)E\\d{3,}", " ");
        leftover = EXPENSE_FILLER.matcher(leftover).replaceAll(" ");
        leftover = leftover.replaceAll("[，,。.!！？?：:；;、]", " ").replaceAll("\\s+", " ").strip();
        if (leftover.isEmpty()) {
            return Optional.empty();
        }
        String remainder = leftover;
        for (String label : BARE_EXPENSE_LABELS) {
            remainder = remainder.replace(label, "");
        }
        remainder = remainder.replaceAll("\\s+", "");
        if (remainder.isEmpty()) {
            return Optional.empty();
        }
        return usableExpensePurpose(leftover);
    }

    private Optional<String> usableExpensePurpose(String purpose) {
        if (purpose == null) {
            return Optional.empty();
        }
        String normalized = purpose.strip();
        if (normalized.isEmpty() || LEGACY_ASSISTANT_EXPENSE_DESCRIPTION.equals(normalized)) {
            return Optional.empty();
        }
        return Optional.of(normalized);
    }

    /**
     * 假期类型没有兜底值：类型直接决定扣哪个余额池，猜错等于扣错池子，
     * 所以和日期、天数一样，抽不到就返回空，由调用方追问。
     */
    public Optional<String> detectLeaveType(String message) {
        if (message == null) {
            return Optional.empty();
        }
        if (message.contains("年假")) return Optional.of("ANNUAL");
        if (message.contains("病假")) return Optional.of("SICK");
        if (message.contains("事假")) return Optional.of("PERSONAL");
        if (message.contains("婚假")) return Optional.of("MARRIAGE");
        if (message.contains("产假")) return Optional.of("MATERNITY");
        return Optional.empty();
    }

    /**
     * 报销类型保留 OTHER 兜底：它不参与余额扣减，猜错只是分类不准，可以在审批环节纠正。
     * 这一点和假期类型的区别是有意为之，不是遗漏。
     */
    public String detectReimbursementType(String message) {
        if (message == null) return "OTHER";
        if (message.contains("差旅") || message.contains("出差")) return "TRAVEL";
        if (message.contains("餐")) return "MEAL";
        if (message.contains("交通") || message.contains("打车") || message.contains("车费")) return "TRANSPORT";
        if (message.contains("办公")) return "OFFICE";
        return "OTHER";
    }

    /** 请求里是否用了相对日期，用于在回执里如实说明还调用了 getCurrentDate。 */
    public boolean usesRelativeDate(String message) {
        return message != null && !hasAbsoluteDate(message)
                && RELATIVE_DATES.keySet().stream().anyMatch(message::contains);
    }

    public String endDateOf(String startDate, int days) {
        return LocalDate.parse(startDate, DATE_FORMATTER).plusDays(days - 1L).format(DATE_FORMATTER);
    }

    /** 一次解析生成不可变的申请，预览和提交使用同一组字段。 */
    public ApplicationDraft prepareApplication(String toolName, String message) {
        if ("applyReimbursement".equals(toolName)) {
            double amount = extractAmount(message).orElse(0.0);
            if (amount <= 0 || amount > 9_999_999_999.99) {
                return new Incomplete("缺少有效金额。请写明一笔报销金额，例如“申请交通费报销 80 元”。");
            }
            Optional<String> purpose = extractReimbursementPurpose(message);
            if (purpose.isEmpty()) {
                return new Incomplete("还差报销说明。请写明这笔费用的用途，例如“12 月交通费”。");
            }
            if (purpose.get().length() > 512) {
                return new Incomplete("报销说明不能超过 512 个字符。");
            }
            return new Reimbursement(detectReimbursementType(message), amount, purpose.get());
        }
        if (!"applyLeave".equals(toolName)) {
            throw new IllegalArgumentException("不支持的申请类型");
        }
        Optional<String> start = extractStartDate(message);
        if (start.isEmpty()) {
            return new Incomplete(hasAbsoluteDate(message) ? "请假日期或天数无效，请核对后再提交。"
                    : "请假还差开始日期，请补充日期，例如“明天”。");
        }
        int days = extractDays(message).orElse(0);
        if (days == 0) {
            return new Incomplete("还差请假天数。请提供一个正整数，例如 1 天或 3 天。");
        }
        Optional<String> type = detectLeaveType(message);
        if (type.isEmpty()) {
            return new Incomplete("还差假期类型。请说明是年假、病假、事假、婚假还是产假。");
        }
        String end = endDateOf(start.get(), days);
        if (LocalDate.parse(start.get()).getYear() < 1000 || LocalDate.parse(end).getYear() > 9999) {
            return new Incomplete("请假日期或天数无效，请核对后再提交。");
        }
        String reason = extractLeaveReason(message).orElse("由智能工具调用根据用户描述创建");
        if (reason.length() > 512) return new Incomplete("请假原因不能超过 512 个字符。");
        return new Leave(type.get(), start.get(), end, days, reason, usesRelativeDate(message));
    }

    @com.fasterxml.jackson.annotation.JsonTypeInfo(use = com.fasterxml.jackson.annotation.JsonTypeInfo.Id.NAME, property = "kind")
    @com.fasterxml.jackson.annotation.JsonSubTypes({
            @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = Leave.class, name = "leave"),
            @com.fasterxml.jackson.annotation.JsonSubTypes.Type(value = Reimbursement.class, name = "expense")
    })
    public sealed interface ApplicationDraft permits Leave, Reimbursement, Incomplete {}
    public record Leave(String type, String start, String end, int days, String reason,
                        boolean relativeDate) implements ApplicationDraft {}
    public record Reimbursement(String type, double amount, String description) implements ApplicationDraft {}
    public record Incomplete(String reason) implements ApplicationDraft {}

    private Optional<String> firstMatch(Pattern pattern, String message) {
        if (message == null) {
            return Optional.empty();
        }
        Matcher matcher = pattern.matcher(message);
        return matcher.find() ? Optional.of(matcher.group().toUpperCase(Locale.ROOT)) : Optional.empty();
    }
}
