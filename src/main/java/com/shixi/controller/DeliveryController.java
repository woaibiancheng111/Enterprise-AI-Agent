package com.shixi.controller;

import com.shixi.integration.BridgeSettings;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("admin/deliveries")
public class DeliveryController {
    private final JdbcTemplate db;
    private final BridgeSettings settings;
    private final boolean sandbox;

    public DeliveryController(JdbcTemplate db, BridgeSettings settings, org.springframework.core.env.Environment environment) {
        this.sandbox = environment.matchesProfiles("bridge-sandbox");
        this.db = db;
        this.settings = settings;
    }

    private void requireAdmin() {
        if (!CurrentUserContext.require().isAdmin()) throw new ForbiddenException("仅管理员可查看或重试投递");
    }

    @GetMapping
    public Map<String, ?> list(@RequestParam(defaultValue="0") int page) {
        requireAdmin();
        if (page < 0 || page > 1000000) throw new IllegalArgumentException("页码无效");
        return Map.of("sandbox", sandbox, "enabled", settings.getEndpoints().keySet(), "items", db.queryForList("""
                SELECT event_id,channel,reference_id,event_type,state,attempts,outcome,
                    DATE_FORMAT(created_at,'%Y-%m-%dT%H:%i:%sZ') AS created_at,
                    DATE_FORMAT(delivered_at,'%Y-%m-%dT%H:%i:%sZ') AS delivered_at
                FROM delivery_outbox ORDER BY id DESC LIMIT 30 OFFSET ?
                """,page*30));
    }

    @PostMapping("/{event}/retry")
    public Map<String, Boolean> retry(@PathVariable String event) {
        requireAdmin();
        if (db.update("""
                UPDATE delivery_outbox SET state='PENDING',attempts=0,available_at=NOW(3),outcome='MANUAL_RETRY'
                WHERE event_id=? AND state='DEAD'
                """,event) != 1) throw new IllegalStateException("只能重试已停止投递的事件");
        return Map.of("success",true);
    }
}
