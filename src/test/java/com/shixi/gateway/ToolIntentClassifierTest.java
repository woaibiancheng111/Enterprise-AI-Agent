package com.shixi.gateway;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ToolIntentClassifierTest {

    private final ToolIntentClassifier classifier = new ToolIntentClassifier();

    @Test
    void recognizesNaturalLeaveBalanceQueries() {
        assertTool("getLeaveBalance", "查一下李四的假期");
        assertTool("getLeaveBalance", "李四的年假还有几天");
    }

    @Test
    void recognizesKnowledgeQuestionsWithoutContiguousPhrases() {
        assertTool("searchKnowledgeBase", "怎么请假");
        assertTool("searchKnowledgeBase", "怎么请病假");
        assertTool("searchKnowledgeBase", "新人第一天要准备啥");
        assertTool("searchKnowledgeBase", "公司午休多久");
        assertTool("searchKnowledgeBase", "请问请假流程和材料要求");
        assertTool("searchKnowledgeBase", "报销制度是什么");
    }

    @Test
    void keepsExplicitWritesBehindHighRiskTools() {
        assertTool("applyReimbursement", "我想申请交通费报销 80 元");
        assertTool("applyLeave", "帮张三申请 3 天年假");
        assertTool("applyLeave", "给我请3天");
        assertEquals(ToolRiskLevel.HIGH, classifier.classify("帮张三申请 3 天年假").riskLevel());
    }

    @Test
    void doesNotTreatUnknownRequestsAsTrustedTools() {
        assertTool("unknownTool", "帮我执行一个神秘操作");
        assertTool("unknownTool", "删除员工 E001");
        assertTool("searchKnowledgeBase", "如何删除员工记录");
    }

    private void assertTool(String expectedTool, String message) {
        assertEquals(expectedTool, classifier.classify(message).toolName());
    }
}
