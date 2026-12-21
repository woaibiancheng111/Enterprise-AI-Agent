package com.shixi.gateway;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.security.CurrentUser;
import com.shixi.tool.ToolArgumentParser.ApplicationDraft;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.*;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

@Service
public class ToolConfirmationService {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final ObjectMapper json;
    private final LongSupplier now;
    private final int maxPending;
    private final int maxPerUser;

    @Autowired
    public ToolConfirmationService(JdbcTemplate db, PlatformTransactionManager manager, ObjectMapper json,
            @Value("${gateway.confirmation.max-pending:1000}") int maxPending,
            @Value("${gateway.confirmation.max-per-user:20}") int maxPerUser) {
        this(db, manager, json, maxPending, maxPerUser,
                () -> db.queryForObject("SELECT UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3)) * 1000.0", Long.class));
    }

    ToolConfirmationService(JdbcTemplate db, PlatformTransactionManager manager, ObjectMapper json,
                            int maxPending, int maxPerUser, LongSupplier now) {
        if (maxPending < 1 || maxPerUser < 1) throw new IllegalArgumentException("确认队列容量必须大于零");
        this.db = db;
        this.tx = new TransactionTemplate(manager);
        this.json = json;
        this.now = now;
        this.maxPending = maxPending;
        this.maxPerUser = maxPerUser;
    }

    public PendingToolCall create(CurrentUser user, String message, ToolAccessDecision decision,
                                  String traceId, String chatId, ApplicationDraft draft) {
        return tx.execute(status -> {
            // Serialize admissions only. Confirmation and cancellation lock just the requested token.
            db.queryForObject("SELECT id FROM confirmation_guard WHERE id=1 FOR UPDATE", Integer.class);
            long time = now.getAsLong();
            if (db.queryForObject("SELECT COUNT(*) FROM pending_confirmations WHERE expires_ms > ?", Integer.class, time) >= maxPending
                    || db.queryForObject("SELECT COUNT(*) FROM pending_confirmations WHERE user_id=? AND expires_ms > ?",
                    Integer.class, user.userId(), time) >= maxPerUser) {
                throw new ConfirmationCapacityException("待确认操作过多，请先确认或取消现有操作，或在到期后重试。");
            }
            long expires = time + Duration.ofMinutes(10).toMillis();
            var call = new PendingToolCall(UUID.randomUUID().toString(), traceId, user.userId(), user.username(),
                    chatId, message, decision, draft, LocalDateTime.ofInstant(Instant.ofEpochMilli(expires), ZoneId.systemDefault()));
            try {
                db.update("INSERT INTO pending_confirmations(token,user_id,expires_ms,payload) VALUES (?,?,?,?)",
                        call.token(), user.userId(), expires, json.writeValueAsString(call));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("无法保存待确认申请", e);
            }
            return call;
        });
    }

    public Optional<PendingToolCall> consume(String token, CurrentUser user, String chatId) {
        if (token == null || token.length() != 36) return Optional.empty();
        return tx.execute(status -> {
            var rows = db.queryForList("SELECT payload FROM pending_confirmations WHERE token=? AND user_id=? FOR UPDATE",
                    String.class, token, user.userId());
            if (rows.isEmpty()) return Optional.empty();
            try {
                var call = json.readValue(rows.getFirst(), PendingToolCall.class);
                if (!token.equals(call.token()) || !user.userId().equals(call.userId()) || !call.chatId().equals(chatId)) {
                    return Optional.empty();
                }
                int deleted = db.update("DELETE FROM pending_confirmations WHERE token=? AND expires_ms > ?", token, now.getAsLong());
                return deleted == 1 ? Optional.of(call) : Optional.empty();
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("无法读取待确认申请", e);
            }
        });
    }

    public Optional<PendingToolCall> cancel(String token, CurrentUser user, String chatId) {
        return consume(token, user, chatId);
    }

    @Scheduled(fixedDelayString = "${gateway.confirmation.cleanup-delay-ms:60000}")
    public void removeExpired() {
        long time = now.getAsLong();
        db.update("DELETE FROM pending_confirmations WHERE expires_ms <= ?", time);
        db.update("DELETE FROM application_conversations WHERE expires_ms <= ?", time);
    }

    int pendingCount() {
        return db.queryForObject("SELECT COUNT(*) FROM pending_confirmations WHERE expires_ms > ?", Integer.class, now.getAsLong());
    }

    public static final class ConfirmationCapacityException extends RuntimeException {
        public ConfirmationCapacityException(String message) { super(message); }
    }

    public record PendingToolCall(String token, String traceId, String userId, String username, String chatId,
                                  String message, ToolAccessDecision decision, ApplicationDraft draft,
                                  LocalDateTime expiresAt) {}
}
