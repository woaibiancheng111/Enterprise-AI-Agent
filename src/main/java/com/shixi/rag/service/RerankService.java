package com.shixi.rag.service;

import com.shixi.rag.model.SearchResult;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** 对混合召回候选按匹配度和排序分重排，同分时保留召回顺序。 */
@Service
public class RerankService {

    public List<SearchResult> rerank(String query, List<SearchResult> candidates, int topN) {
        if (candidates == null || candidates.isEmpty()) {
            return candidates;
        }
        String[] terms = HybridSearchService.queryTerms(query);
        double max = 0;
        for (SearchResult candidate : candidates) {
            double score = calculateRelevanceScore(terms, candidate);
            candidate.setRerankScore(score);
            max = Math.max(max, score);
        }
        for (SearchResult candidate : candidates) {
            candidate.setScore(max > 0 ? candidate.getRerankScore() / max : 0);
        }
        return candidates.stream()
                .sorted(Comparator.comparingDouble(SearchResult::getRerankScore).reversed())
                .limit(topN)
                .toList();
    }

    private double calculateRelevanceScore(String[] queryTerms, SearchResult result) {
        String text = result.getSourceDocument() == null ? result.getContent()
                : HybridSearchService.indexText(result.getSourceDocument());
        String content = text.toLowerCase(Locale.ROOT);
        if (content.isBlank()) return 0;

        if (queryTerms.length == 0) return result.getScore();

        // 统计不同查询词的覆盖率，避免单个高频词重复出现挤掉同时包含多个条件的条款。
        int matches = 0;
        for (String term : queryTerms) {
            if (content.contains(term)) matches++;
        }
        double coverage = (double) matches / queryTerms.length;
        return 0.65 * coverage + 0.35 * result.getScore();
    }
}
