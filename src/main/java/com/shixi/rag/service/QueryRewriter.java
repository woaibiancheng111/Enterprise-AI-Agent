package com.shixi.rag.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 查询改写服务
 *
 * 将用户口语化表达转换为规范的检索查询
 *
 * 支持的改写策略：
 * 1. 同义词扩展
 * 2. 查询纠错
 * 3. 查询分解
 * 4. 意图识别
 */
@Service
@Slf4j
public class QueryRewriter {

    /**
     * 同义词映射表（企业 HR 领域）
     */
    private static final Map<String, List<String>> SYNONYMS = Map.ofEntries(
            Map.entry("请假", List.of("假期", "休假", "离开", "休息")),
            Map.entry("年假", List.of("带薪年假", "年度假期", "法定年假")),
            Map.entry("病假", List.of("病休", "疾病假", "医疗期")),
            Map.entry("事假", List.of("私事假", "个人事假")),
            Map.entry("报销", List.of("费用", "票据", "发票", "补贴")),
            Map.entry("差旅", List.of("出差", "外出", "公务旅行")),
            Map.entry("工资", List.of("薪资", "薪酬", "收入", "报酬")),
            Map.entry("薪资", List.of("工资", "薪酬", "收入", "报酬")),
            Map.entry("福利", List.of("待遇", "补贴", "保险", "社保")),
            Map.entry("加班", List.of("超时工作", "额外工作时间")),
            Map.entry("加班费", List.of("加班补贴", "加班工资", "超时补贴")),
            Map.entry("调休", List.of("补休", "换休")),
            Map.entry("打卡", List.of("考勤", "签到", "签退")),
            Map.entry("离职", List.of("辞职", "离开公司", "终止合同")),
            Map.entry("入职", List.of("报到", "开始工作", "新员工")),
            Map.entry("转正", List.of("正式员工", "试用期结束")),
            Map.entry("社保", List.of("社会保险", "五险", "公积金")),
            Map.entry("体检", List.of("健康检查", "年度体检")),
            Map.entry("培训", List.of("学习", "课程", "技能提升")),
            Map.entry("绩效", List.of("考核", "评估", "KPI")),
            Map.entry("奖金", List.of("年终奖", "绩效奖金", "分红")),
            Map.entry("补贴", List.of("津贴", "补助", "福利金"))
    );

    /**
     * 常见查询错误纠正。
     *
     * 这里只放真正的错别字：纠正是"替换"，会丢掉原词。
     * 同义关系（薪资/工资、加班费/加班补贴）一律走 {@link #SYNONYMS} 做扩展，保留原词的同时增加召回；
     * 语义改写（旷工 → 请假）更不能放进来，那会让用户问旷工却检索到请假制度，返回错误的依据。
     */
    private static final Map<String, String> QUERY_CORRECTIONS = Map.ofEntries(
            Map.entry("销报", "报销"),
            Map.entry("年家", "年假"),
            Map.entry("并假", "病假")
    );

    /**
     * 停用词列表（检索时不重要的词）
     */
    private static final Set<String> STOP_WORDS = Set.of(
            "的", "了", "是", "在", "有", "和", "与", "或", "地", "得",
            "我", "你", "他", "她", "它", "我们", "你们", "他们",
            "这个", "那个", "什么", "怎么", "如何", "多少",
            "请问", "想问", "想问一下", "问一下", "帮忙", "帮助"
    );

    /**
     * 改写查询
     */
    public String rewrite(String query) {
        if (query == null || query.isBlank()) {
            return query;
        }

        log.debug("开始改写查询: {}", query);

        // 1. 纠错
        String corrected = correctQuery(query);
        if (!corrected.equals(query)) {
            log.debug("查询纠错: {} -> {}", query, corrected);
        }

        // 2. 去除停用词
        String filtered = filterStopWords(corrected);

        // 3. 同义词扩展
        String expanded = expandSynonyms(filtered);

        // 4. 清理多余空格
        String cleaned = cleanQuery(expanded);

        log.debug("查询改写完成: {} -> {}", query, cleaned);
        return cleaned;
    }

    /**
     * 分解复杂查询为多个子查询
     */
    public List<String> decompose(String query) {
        List<String> subQueries = new ArrayList<>();

        // 按标点符号分解
        String[] parts = query.split("[，,。.;；!！?？]");

        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && trimmed.length() > 2) {
                subQueries.add(rewrite(trimmed));
            }
        }

        // 如果分解后为空，返回原查询
        if (subQueries.isEmpty()) {
            subQueries.add(rewrite(query));
        }

        return subQueries;
    }

    public static boolean requestsHumanSupport(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        if (containsAny(query, "如何", "怎么", "是否需要", "哪些", "流程", "制度", "规则", "规定")) {
            return false;
        }
        return containsAny(query, "转人工", "转接人工", "找人工", "联系人工", "人工客服", "人工处理", "人工介入",
                "人工服务", "请人工", "要人工");
    }

    public static boolean requestsTicket(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        return query.contains("工单") && containsAny(query, "建", "生成", "整理", "提交", "开", "补充", "申请")
                && !isPolicyQuery(query) && !isStatusQuery(query) && !declinesSubmission(query);
    }

    public static boolean isStatusQuery(String query) {
        return query != null && containsAny(query, "查询", "查看", "查一下", "查查", "查一查", "看看", "看一下",
                "状态", "进度", "情况", "到哪", "审批结果", "历史", "记录", "明细", "已提交", "已申请", "提交过", "申请过");
    }

    public static boolean declinesSubmission(String query) {
        return query != null && containsAny(query, "取消", "撤销", "撤回", "作废", "暂缓", "停止", "放弃", "不要", "不想",
                "不用", "不需要", "无需", "暂不", "不再", "不打算", "不申请", "不提交", "不办理", "不请", "不休", "不报销",
                "先别", "别帮", "别给", "别替", "别申请", "别提交", "别办理", "别报销", "别请", "请勿", "勿提交", "勿申请");
    }

    public static boolean isPolicyQuery(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        return containsAny(query, "规定", "政策", "制度", "规则", "标准", "流程", "步骤", "材料", "上限", "条件",
                "要求", "时限", "截止", "最晚", "怎么", "如何", "什么", "哪些", "多久", "能否", "是否", "请问",
                "需要提前", "需要提供", "要准备", "可以报销", "能报销", "可以请假", "能请假", "需要审批", "请说明", "请解释",
                "能不能", "可不可以", "允许", "咨询", "了解", "吗", "有没有", "多少", "几天", "几元", "可否", "有无");
    }

    public static boolean isLeaveBalanceQuery(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        return containsAny(query, "余额", "剩几天", "还剩", "剩余假期", "假期还",
                "查假期", "查询假期", "我的假期", "还有几天", "还有多少", "剩余年假") && query.contains("假")
                && !containsAny(query, "规定", "政策", "制度", "规则", "计算", "流程", "材料", "申请条件", "状态", "进度");
    }

    public static boolean isExplicitFeedbackRequest(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        if (containsAny(query, "我要投诉", "帮我投诉", "我要举报", "帮我举报", "我要反馈", "帮我反馈",
                "不满", "没人处理", "无人处理", "没有回复", "无法接受", "不合理", "太差", "离谱", "生气",
                "愤怒", "失望", "催了", "处理超时")) {
            return true;
        }
        return !isPolicyQuery(query) && (query.startsWith("建议") || containsAny(query, "反馈", "投诉", "举报",
                "提出建议", "我的建议", "我要建议", "想提建议", "我想建议", "有建议", "建议改进"));
    }

    public IntentType recognizeIntent(String query) {
        if (query == null || query.isBlank()) {
            return IntentType.GENERAL;
        }
        if (requestsTicket(query) || requestsHumanSupport(query) || isExplicitFeedbackRequest(query)) {
            return IntentType.FEEDBACK;
        }
        if (isLeaveBalanceQuery(query)) {
            return IntentType.STATUS_QUERY;
        }
        if (isPolicyQuery(query)) {
            return IntentType.POLICY_QUERY;
        }
        if (declinesSubmission(query)) {
            return IntentType.CONSULTATION;
        }
        if (isStatusQuery(query)) {
            return IntentType.STATUS_QUERY;
        }
        if (containsAny(query, "申请", "办理", "请假", "报销")) {
            return IntentType.APPLICATION;
        }
        if (containsAny(query, "请问", "想问")) {
            return IntentType.CONSULTATION;
        }
        return IntentType.GENERAL;
    }

    /**
     * 查询纠错
     */
    private String correctQuery(String query) {
        String corrected = query;

        for (Map.Entry<String, String> entry : QUERY_CORRECTIONS.entrySet()) {
            if (corrected.contains(entry.getKey())) {
                corrected = corrected.replace(entry.getKey(), entry.getValue());
            }
        }

        return corrected;
    }

    /**
     * 去除停用词。
     *
     * 已知局限：按空白切分，中文连写的"年假怎么算"整句是一个 token，实际剔不掉任何停用词，
     * 只对空格分隔的输入生效。要真正生效需要引入中文分词器，当前刻意不引入。
     */
    private String filterStopWords(String query) {
        StringBuilder result = new StringBuilder();

        for (String word : query.split("\\s+")) {
            if (!STOP_WORDS.contains(word) && word.length() > 1) {
                result.append(word).append(" ");
            }
        }

        return result.toString().trim();
    }

    /**
     * 同义词扩展
     */
    private String expandSynonyms(String query) {
        Set<String> terms = new LinkedHashSet<>();

        // 保留原始查询词
        for (String word : query.split("\\s+")) {
            terms.add(word);

            // 添加同义词
            for (Map.Entry<String, List<String>> entry : SYNONYMS.entrySet()) {
                if (word.contains(entry.getKey()) || entry.getKey().contains(word)) {
                    terms.addAll(entry.getValue());
                }
            }
        }

        return String.join(" ", terms);
    }

    /**
     * 清理查询
     */
    private String cleanQuery(String query) {
        return query
                .replaceAll("\\s+", " ")
                .replaceAll("^[\\s,，]+", "")
                .replaceAll("[\\s,，]+$", "")
                .trim();
    }

    /**
     * 检查是否包含任意关键词
     */
    private static boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 意图类型枚举
     */
    public enum IntentType {
        /**
         * 政策查询（如：年假是怎么计算的？）
         */
        POLICY_QUERY,

        /**
         * 申请办理（如：我想申请明天的年假）
         */
        APPLICATION,

        /**
         * 状态查询（如：我的请假申请到哪一步了？）
         */
        STATUS_QUERY,

        /**
         * 咨询类
         */
        CONSULTATION,

        /**
         * 投诉建议
         */
        FEEDBACK,

        /**
         * 一般对话
         */
        GENERAL
    }
}
