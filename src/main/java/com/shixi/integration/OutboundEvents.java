package com.shixi.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.entity.LeaveApplicationEntity;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static com.shixi.integration.BridgeSettings.Channel.*;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class OutboundEvents {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final BridgeSettings settings;

    public OutboundEvents(JdbcTemplate db, ObjectMapper json, BridgeSettings settings) {
        this.db = db;
        this.json = json;
        this.settings = settings;
    }

    public void leave(LeaveApplicationEntity row, String action) {
        String id = row.getApplicationId();
        enqueue(OA, id, "LEAVE_" + action, Map.of("employeeId",row.getEmployeeId(),
                "start",row.getStartDate().toString(),"end",row.getEndDate().toString(),"days",row.getDays()));
        notifyEmployee(id, row.getEmployeeId(), "LEAVE_" + action);
    }

    public void reimbursement(ReimbursementApplicationEntity row, String action) {
        String id = row.getApplicationId();
        var fields = Map.of("employeeId",row.getEmployeeId(),"category",row.getType(),
                "currency","CNY","amount",row.getAmount().toPlainString());
        enqueue(OA, id, "EXPENSE_" + action, fields);
        if ("APPROVED".equals(action) && "APPROVED".equals(row.getStatus())) {
            enqueue(FINANCE, id, "EXPENSE_APPROVED", fields);
        }
        notifyEmployee(id, row.getEmployeeId(), "EXPENSE_" + action);
    }

    public void ticket(String id, String employeeId, String action) {
        notifyEmployee(id, employeeId, "TICKET_" + action);
    }

    private void notifyEmployee(String id, String employeeId, String event) {
        if (employeeId != null) enqueue(MESSAGE, id, event, Map.of("employeeId", employeeId));
    }

    private void enqueue(BridgeSettings.Channel channel, String id, String type, Map<String, ?> data) {
        if (!settings.getEndpoints().containsKey(channel)) return;
        String event = UUID.randomUUID().toString();
        try {
            String payload = json.writeValueAsString(Map.of("schemaVersion", 1, "eventId", event,
                    "referenceId", id, "eventType", type, "occurredAt", Instant.now().toString(), "data", data));
            db.update("INSERT INTO delivery_outbox(event_id,channel,reference_id,event_type,payload,created_at) VALUES (?,?,?,?,?,UTC_TIMESTAMP(3))",
                    event, channel.name(), id, type, payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("集成事件写入失败", e);
        }
    }
}
