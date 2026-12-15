package com.shixi.rag.service;

import com.shixi.rag.model.SearchResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

/**
 * 重排的两条硬约束：任何输入都必须终止，且对外暴露的 score 要是可展示的量级。
 */
class RerankServiceTest {

    private final RerankService rerankService = new RerankService(
            mock(ChatClient.Builder.class, RETURNS_DEEP_STUBS),
            List.of()
    );

    @Test
    @Timeout(5)
    void handlesQueryStartingWithPunctuation() {
        // 首字符是标点会在分词后留下一个空 token，空 token 曾让密度统计陷入死循环
        List<SearchResult> reranked = rerankService.rerank(
                "？年假怎么算",
                List.of(candidate("年假申请流程说明，年假需提前三个工作日提交。")),
                5
        );

        assertEquals(1, reranked.size());
    }

    @Test
    @Timeout(5)
    void handlesQueryThatIsNothingButPunctuation() {
        List<SearchResult> reranked = rerankService.rerank(
                "，。？",
                List.of(candidate("报销标准说明")),
                5
        );

        assertEquals(1, reranked.size());
    }

    @Test
    void normalizesScoreSoTheTopCitationIsNotOnePercent() {
        List<SearchResult> reranked = rerankService.rerank(
                "年假",
                List.of(
                        candidate("年假申请流程说明，年假需提前三个工作日提交，年假余额按入职年限计算。"),
                        candidate("信息安全制度与办公设备领用说明。")
                ),
                5
        );

        // 融合阶段写进 score 的是 0.01 量级的 RRF 分，重排后必须归一化才能当相关度展示
        assertEquals(1.0, reranked.get(0).getScore(), 1e-9);
        assertTrue(reranked.get(0).getScore() >= reranked.get(1).getScore());
        assertTrue(reranked.get(0).getRerankScore() > 0);
    }

    private SearchResult candidate(String content) {
        return SearchResult.builder()
                .content(content)
                .sourceFile("hr-rules.md")
                .sourceType("classpath")
                .score(0.0082)
                .highlight(content)
                .build();
    }
}
