package com.shixi.rag.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryRewriterTest {

    private final QueryRewriter queryRewriter = new QueryRewriter();

    @Test
    void rewriteExpandsEnterpriseHrSynonyms() {
        String rewritten = queryRewriter.rewrite("年假怎么申请");

        assertTrue(rewritten.contains("年假"));
        assertTrue(rewritten.contains("带薪年假"));
        assertTrue(rewritten.contains("年度假期"));
    }

    @Test
    void recognizeIntentClassifiesApplicationAndFeedback() {
        assertEquals(QueryRewriter.IntentType.APPLICATION, queryRewriter.recognizeIntent("我想申请报销"));
        assertEquals(QueryRewriter.IntentType.FEEDBACK, queryRewriter.recognizeIntent("我要投诉会议室一直没人处理"));
    }

    @Test
    void policyQuestionsTakePrecedenceOverBusinessApplications() {
        assertEquals(QueryRewriter.IntentType.POLICY_QUERY,
                queryRewriter.recognizeIntent("交通费报销需要哪些材料？"));
        assertEquals(QueryRewriter.IntentType.POLICY_QUERY,
                queryRewriter.recognizeIntent("请假制度如何申请？"));
        assertEquals(QueryRewriter.IntentType.STATUS_QUERY,
                queryRewriter.recognizeIntent("我还有几天年假"));
        assertEquals(QueryRewriter.IntentType.FEEDBACK,
                queryRewriter.recognizeIntent("帮我创建办公用品申领工单"));
    }

    @Test
    void viewingOrDecliningAnApplicationIsNotARequestToSubmit() {
        assertEquals(QueryRewriter.IntentType.STATUS_QUERY, queryRewriter.recognizeIntent("查看我提交的80元交通费报销申请"));
        assertEquals(QueryRewriter.IntentType.CONSULTATION, queryRewriter.recognizeIntent("别提交明天1天年假的申请"));
        assertEquals(QueryRewriter.IntentType.POLICY_QUERY, queryRewriter.recognizeIntent("如何取消报销申请？"));
        assertEquals(QueryRewriter.IntentType.APPLICATION, queryRewriter.recognizeIntent("帮员工 E001 报销80元交通费"));
    }

    @Test
    void doesNotSemanticallyRewriteAbsenteeismIntoLeave() {
        String rewritten = queryRewriter.rewrite("旷工怎么处理");

        // 旷工 → 请假 会让用户问旷工却检索到请假制度，返回错误的依据
        assertTrue(rewritten.contains("旷工"));
        assertFalse(rewritten.contains("请假"));
    }

    @Test
    void keepsOriginalTermWhenExpandingSalarySynonyms() {
        String rewritten = queryRewriter.rewrite("薪资构成");

        // 同义关系走扩展而不是替换，原词必须保留
        assertTrue(rewritten.contains("薪资"));
        assertTrue(rewritten.contains("工资"));
    }

    @Test
    void decomposeSplitsCompoundQuestion() {
        List<String> subQueries = queryRewriter.decompose("年假怎么申请？报销需要什么材料？");

        assertEquals(2, subQueries.size());
        assertTrue(subQueries.get(0).contains("年假"));
        assertTrue(subQueries.get(1).contains("报销"));
    }
}
