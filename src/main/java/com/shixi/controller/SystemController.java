package com.shixi.controller;

import com.shixi.rag.service.HybridSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 免鉴权的存活探针。
 *
 * 路径同时被 {@code JwtAuthenticationInterceptor} 白名单和 docker-compose 健康检查引用，
 * 调整前需要一并修改。
 */
@RestController
@RequestMapping("enterprise")
@Tag(name = "系统", description = "存活探针")
public class SystemController {

    private final boolean demo;
    private final JdbcTemplate jdbc;
    private final HybridSearchService search;

    public SystemController(Environment environment, JdbcTemplate jdbc, HybridSearchService search) {
        this.demo = environment.matchesProfiles("demo");
        this.jdbc = jdbc;
        this.search = search;
    }

    @GetMapping("/health")
    @Operation(summary = "健康检查", description = "无需鉴权，供容器编排与前端连通性检测使用")
    public HealthResponse health() {
        jdbc.queryForObject("SELECT 1", Integer.class);
        return new HealthResponse("UP", "enterprise-ai-agent", demo, search.keywordOnly() ? "bm25" : "hybrid");
    }

    public record HealthResponse(String status, String service, boolean demo, String searchMode) {
    }
}
