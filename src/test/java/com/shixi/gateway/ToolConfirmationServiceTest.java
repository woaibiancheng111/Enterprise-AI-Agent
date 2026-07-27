package com.shixi.gateway;

import com.shixi.security.CurrentUser;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolConfirmationServiceTest {

    private static final CurrentUser USER =
            new CurrentUser("U001", "zhangsan", "E001", "张三", "EMPLOYEE");
    private static final ToolAccessDecision WRITE_DECISION = new ToolAccessDecision(
            ToolAccessDecision.Decision.NEED_CONFIRMATION,
            ToolRiskLevel.HIGH,
            "applyReimbursement",
            "E001",
            "张三",
            "需要确认"
    );

    @Test
    void wrongUserOrChatDoesNotInvalidateToken() {
        ToolConfirmationService service = new ToolConfirmationService();
        ToolConfirmationService.PendingToolCall pending = service.create(
                USER,
                "我想申请交通费报销 80 元",
                WRITE_DECISION,
                "trace-1",
                "chat-1"
        );
        CurrentUser anotherUser = new CurrentUser("U002", "lisi", "E002", "李四", "EMPLOYEE");

        assertTrue(service.consume(pending.token(), anotherUser, "chat-1").isEmpty());
        assertTrue(service.consume(pending.token(), USER, "chat-2").isEmpty());
        assertEquals(pending, service.consume(pending.token(), USER, "chat-1").orElseThrow());
        assertTrue(service.consume(pending.token(), USER, "chat-1").isEmpty());
    }

    @Test
    void expiredTokenCannotBeConsumed() {
        MutableClock clock = new MutableClock(Instant.parse("2026-07-18T08:00:00Z"), ZoneOffset.UTC);
        ToolConfirmationService service = new ToolConfirmationService(clock);
        ToolConfirmationService.PendingToolCall pending = service.create(
                USER,
                "我想申请交通费报销 80 元",
                WRITE_DECISION,
                "trace-2",
                "chat-1"
        );

        clock.advance(Duration.ofMinutes(10));

        assertTrue(service.consume(pending.token(), USER, "chat-1").isEmpty());
    }

    @Test
    void cancelledTokenCannotBeConsumedAndWrongIdentityCannotCancelIt() {
        ToolConfirmationService service = new ToolConfirmationService();
        ToolConfirmationService.PendingToolCall pending = service.create(
                USER,
                "我想申请交通费报销 80 元",
                WRITE_DECISION,
                "trace-3",
                "chat-1"
        );
        CurrentUser anotherUser = new CurrentUser("U002", "lisi", "E002", "李四", "EMPLOYEE");

        assertTrue(service.cancel(pending.token(), anotherUser, "chat-1").isEmpty());
        assertTrue(service.cancel(pending.token(), USER, "chat-2").isEmpty());
        assertEquals(pending, service.cancel(pending.token(), USER, "chat-1").orElseThrow());
        assertTrue(service.consume(pending.token(), USER, "chat-1").isEmpty());
        assertTrue(service.cancel(pending.token(), USER, "chat-1").isEmpty());
    }

    private static final class MutableClock extends Clock {
        private Instant instant;
        private final ZoneId zone;

        private MutableClock(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId newZone) {
            return new MutableClock(instant, newZone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
