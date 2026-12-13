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

    public static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final Pattern ISO_DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern CHINESE_DATE =
            Pattern.compile("(\\d{4})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*(?:日|号)?");
    private static final Pattern DAYS = Pattern.compile("(\\d+)\\s*天");
    private static final Pattern CHINESE_DAYS = Pattern.compile("([一二两三四五六七八九十]+)\\s*天");
    private static final Pattern LEAVE_APPLICATION_ID = Pattern.compile("\\bL\\d{4}\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REIMBURSEMENT_APPLICATION_ID = Pattern.compile("\\bR\\d{4}\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MONEY =
            Pattern.compile("(?<![A-Za-z])(?:金额)?\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块|rmb|RMB)");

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
        Matcher iso = ISO_DATE.matcher(message);
        Matcher chinese = CHINESE_DATE.matcher(message);
        try {
            if (iso.find()) {
                return Optional.of(LocalDate.parse(iso.group()).toString());
            }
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

    /** 抽取开始日期：绝对日期优先，其次把"今天/明天/后天"按系统当前日期换算成绝对日期。 */
    public Optional<String> extractStartDate(String message) {
        Optional<String> absolute = extractDate(message);
        if (absolute.isPresent() || message == null
                || ISO_DATE.matcher(message).find() || CHINESE_DATE.matcher(message).find()) {
            return absolute;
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
        if (matcher.find()) {
            try {
                int days = Integer.parseInt(matcher.group(1));
                return days > 0 ? Optional.of(days) : Optional.empty();
            } catch (NumberFormatException overflow) {
                return Optional.empty();
            }
        }
        Matcher chineseMatcher = CHINESE_DAYS.matcher(message);
        if (chineseMatcher.find()) {
            return Optional.ofNullable(CHINESE_NUMBERS.get(chineseMatcher.group(1)));
        }
        return Optional.empty();
    }

    /** 抽取金额，只接受带单位（元/块/RMB）的正数，避免把工号、天数误当成金额。 */
    public Optional<Double> extractAmount(String message) {
        if (message == null) {
            return Optional.empty();
        }
        Matcher matcher = MONEY.matcher(message);
        while (matcher.find()) {
            double amount = Double.parseDouble(matcher.group(1));
            if (Double.isFinite(amount) && amount > 0) {
                return Optional.of(amount);
            }
        }
        return Optional.empty();
    }

    public Optional<String> extractLeaveApplicationId(String message) {
        return firstMatch(LEAVE_APPLICATION_ID, message);
    }

    public Optional<String> extractReimbursementApplicationId(String message) {
        return firstMatch(REIMBURSEMENT_APPLICATION_ID, message);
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
        return message != null && RELATIVE_DATES.keySet().stream().anyMatch(message::contains);
    }

    public String endDateOf(String startDate, int days) {
        return LocalDate.parse(startDate, DATE_FORMATTER).plusDays(days - 1L).format(DATE_FORMATTER);
    }

    private Optional<String> firstMatch(Pattern pattern, String message) {
        if (message == null) {
            return Optional.empty();
        }
        Matcher matcher = pattern.matcher(message);
        return matcher.find() ? Optional.of(matcher.group().toUpperCase(Locale.ROOT)) : Optional.empty();
    }
}
