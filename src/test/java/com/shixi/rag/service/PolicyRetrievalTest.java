package com.shixi.rag.service;

import com.shixi.rag.DocumentStorageService;
import com.shixi.rag.KnowledgeDocumentLoader;
import com.shixi.rag.model.HybridSearchConfig;
import com.shixi.rag.model.SearchResult;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** 使用仓库中的完整制度语料，同时核验来源文件和包含答案的段落。 */
class PolicyRetrievalTest {
    private final KnowledgeDocumentLoader loader = new KnowledgeDocumentLoader(
            new PathMatchingResourcePatternResolver(), mock(DocumentStorageService.class), true);
    private final HybridSearchService search = new HybridSearchService(null, loader);
    private final EnhancedRagService rag = new EnhancedRagService(search, new RerankService(),
            new QueryRewriter(), null, HybridSearchConfig.defaultConfig());

    @Test
    void emptyBusinessLibraryDoesNotFallBackToBundledPolicies() {
        var business = new KnowledgeDocumentLoader(new PathMatchingResourcePatternResolver(),
                mock(DocumentStorageService.class), false);
        assertTrue(business.loadAll().isEmpty());
    }

    private record Case(String question, String source, String evidence) {
        boolean matches(SearchResult hit) {
            return hit.getSourceFile().equals(source + ".md") && hit.getContent().contains(evidence);
        }
    }

    private static final List<Case> CASES = List.of(
            new Case("年假最多能结转几天", "hr-leave-rules", "结转 3 天"),
            new Case("请按公司制度说明请假审批流程", "hr-leave-rules", "HR 考勤专员"),
            new Case("试用期员工离职要提前几天", "resignation-procedure", "提前 3 天"),
            new Case("公司多久能开具离职证明", "resignation-procedure", "15 日内"),
            new Case("年度体检安排在几月", "employee-benefits", "9-10 月"),
            new Case("公积金缴纳比例是多少", "employee-benefits", "12%"),
            new Case("工作日加班打车需要什么凭证", "expense-reimbursement", "加班记录截图"),
            new Case("出差在一线城市的住宿报销上限", "expense-reimbursement", "500 元"),
            new Case("弹性工作制的签到时间", "attendance-rules", "8:30"),
            new Case("月度全勤奖有多少钱", "attendance-rules", "200 元"),
            new Case("公司可以带宠物吗", "office-facilities", "禁止携带宠物"),
            new Case("会议室预约怎么取消", "office-facilities", "免费取消"),
            new Case("季度考核什么时候自评", "performance-review", "员工自评"),
            new Case("对绩效考核结果有异议如何申诉", "performance-review", "向 HR 申诉"),
            new Case("邮件附件包含敏感信息怎么办", "information-security", "加密压缩"),
            new Case("门禁卡遗失应该报告谁", "information-security", "报告行政")
    );

    @Test
    void retrievesSupportingPassagesFromBundledPolicies() {
        int first = 0;
        double reciprocalRank = 0;
        List<String> misses = new ArrayList<>();
        for (Case item : CASES) {
            var hits = rag.search(item.question(), 3).getResults();
            int rank = IntStream.range(0, hits.size()).filter(i -> item.matches(hits.get(i)))
                    .map(i -> i + 1).findFirst().orElse(0);
            if (rank == 0) misses.add(item.question());
            if (rank == 1) first++;
            if (rank > 0) reciprocalRank += 1.0 / rank;
            System.out.printf("rank=%d %s%n", rank, item.question());
        }
        System.out.printf(Locale.ROOT, "BM25+rerank: Hit@1=%d/%d Hit@3=%d/%d MRR@3=%.3f%n",
                first, CASES.size(), CASES.size() - misses.size(), CASES.size(), reciprocalRank / CASES.size());
        assertTrue(misses.isEmpty(), "Top 3 未命中依据的题目 " + misses);
        assertTrue(first >= 14, "首条命中少于 14 题");
    }

    @Test
    void answersWithAnActualExcerptAndRebuildsAfterInvalidation() {
        var answer = rag.answer("公司可以带宠物吗", 3);
        assertEquals("bm25+rerank", answer.retrieval().getSearchStrategy());
        assertTrue(answer.answer().contains("禁止携带宠物"));
        search.clearCache();
        assertEquals(answer.answer(), rag.streamAnswer(rag.search("公司可以带宠物吗", 3)).blockFirst());
    }

    @Test
    void emptyAndUnrelatedQueriesDoNotCitePolicies() {
        for (String question : List.of("公司可以观测量子纠缠吗", "什么是黑洞辐射", "怎么", "？？？")) {
            var answer = rag.answer(question, 3);
            assertTrue(answer.retrieval().getResults().isEmpty(), question);
            assertTrue(answer.answer().contains("没有足够依据"));
        }
    }
}
