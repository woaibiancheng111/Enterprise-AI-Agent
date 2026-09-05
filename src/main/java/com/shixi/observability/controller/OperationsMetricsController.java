package com.shixi.observability.controller;

import com.shixi.observability.dto.OperationsMetricsResponse;
import com.shixi.observability.service.OperationsMetricsService;
import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("enterprise")
public class OperationsMetricsController {

    private final OperationsMetricsService metricsService;

    public OperationsMetricsController(OperationsMetricsService metricsService) {
        this.metricsService = metricsService;
    }

    @GetMapping("/metrics")
    public OperationsMetricsResponse metrics(@RequestParam(required = false) Integer days) {
        CurrentUser user = CurrentUserContext.require();
        if (!user.isHr() && !user.isAdmin()) {
            throw new ForbiddenException("当前账号无权查看运营指标");
        }
        return metricsService.snapshot(days);
    }
}
