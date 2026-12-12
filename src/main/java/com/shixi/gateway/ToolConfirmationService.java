package com.shixi.gateway;

import com.shixi.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.HashMap;
import java.util.Optional;
import java.util.UUID;

@Service
public class ToolConfirmationService {

    private static final int EXPIRATION_MINUTES = 10;
    private final Map<String, PendingToolCall> pendingCalls = new HashMap<>();
    private final Clock clock;
    private final int maxPending;
    private final int maxPerUser;

    public ToolConfirmationService() {
        this(Clock.systemDefaultZone());
    }

    ToolConfirmationService(Clock clock) {
        this(clock, 1000, 20);
    }

    @Autowired
    public ToolConfirmationService(@Value("${gateway.confirmation.max-pending:1000}") int maxPending,
                                   @Value("${gateway.confirmation.max-per-user:20}") int maxPerUser) {
        this(Clock.systemDefaultZone(), maxPending, maxPerUser);
    }

    ToolConfirmationService(Clock clock, int maxPending, int maxPerUser) {
        if (maxPending < 1 || maxPerUser < 1) {
            throw new IllegalArgumentException("确认队列容量必须大于零");
        }
        this.clock = clock;
        this.maxPending = maxPending;
        this.maxPerUser = maxPerUser;
    }

    public synchronized PendingToolCall create(CurrentUser user, String message, ToolAccessDecision decision,
                                  String traceId, String chatId) {
        removeExpired();
        long userPending = pendingCalls.values().stream().filter(call -> call.userId().equals(user.userId())).count();
        if (pendingCalls.size() >= maxPending || userPending >= maxPerUser) {
            throw new ConfirmationCapacityException("待确认操作过多，请先确认或取消现有操作，或在到期后重试。");
        }
        String token = UUID.randomUUID().toString();
        PendingToolCall call = new PendingToolCall(
                token,
                traceId,
                user.userId(),
                user.username(),
                chatId,
                message,
                decision,
                LocalDateTime.now(clock).plusMinutes(EXPIRATION_MINUTES)
        );
        pendingCalls.put(token, call);
        return call;
    }

    public synchronized Optional<PendingToolCall> consume(String token, CurrentUser user, String chatId) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        PendingToolCall call = pendingCalls.get(token);
        if (call == null) return Optional.empty();
        if (call.isExpired(clock)) {
            pendingCalls.remove(token);
            return Optional.empty();
        }
        if (!call.belongsTo(user, chatId)) return Optional.empty();
        pendingCalls.remove(token);
        return Optional.of(call);
    }

    @Scheduled(fixedDelayString = "${gateway.confirmation.cleanup-delay-ms:60000}")
    public synchronized void removeExpired() {
        pendingCalls.values().removeIf(call -> call.isExpired(clock));
    }

    synchronized int pendingCount() {
        return pendingCalls.size();
    }

    public static final class ConfirmationCapacityException extends RuntimeException {
        public ConfirmationCapacityException(String message) { super(message); }
    }

    /**
     * Atomically removes a pending confirmation without executing the tool.
     * A cancelled token cannot be confirmed later.
     */
    public Optional<PendingToolCall> cancel(String token, CurrentUser user, String chatId) {
        return consume(token, user, chatId);
    }

    public record PendingToolCall(
            String token,
            String traceId,
            String userId,
            String username,
            String chatId,
            String message,
            ToolAccessDecision decision,
            LocalDateTime expiresAt
    ) {
        public boolean isExpired(Clock clock) {
            return !LocalDateTime.now(clock).isBefore(expiresAt);
        }

        public boolean belongsTo(CurrentUser user, String requestedChatId) {
            return userId.equals(user.userId()) && chatId.equals(requestedChatId);
        }
    }
}
