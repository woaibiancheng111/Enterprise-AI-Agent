package com.shixi.gateway;

import com.shixi.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

@Service
public class ToolConfirmationService {

    private static final int EXPIRATION_MINUTES = 10;
    private final Map<String, PendingToolCall> pendingCalls = new ConcurrentHashMap<>();
    private final Clock clock;

    public ToolConfirmationService() {
        this(Clock.systemDefaultZone());
    }

    ToolConfirmationService(Clock clock) {
        this.clock = clock;
    }

    public PendingToolCall create(CurrentUser user, String message, ToolAccessDecision decision,
                                  String traceId, String chatId) {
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

    public Optional<PendingToolCall> consume(String token, CurrentUser user, String chatId) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        AtomicReference<PendingToolCall> consumed = new AtomicReference<>();
        pendingCalls.computeIfPresent(token, (ignored, call) -> {
            if (call.isExpired(clock)) {
                return null;
            }
            if (call.belongsTo(user, chatId)) {
                consumed.set(call);
                return null;
            }
            return call;
        });
        return Optional.ofNullable(consumed.get());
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
