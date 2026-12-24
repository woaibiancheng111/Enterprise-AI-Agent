package com.shixi.gateway;

import com.shixi.security.CurrentUser;
import com.shixi.tool.ToolArgumentParser.Reimbursement;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ToolConfirmationServiceTest {
    private static final Reimbursement DRAFT = new Reimbursement("TRANSPORT", 80, "12月交通费");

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
    void capacityRejectsNewTokensWithoutInvalidatingExistingOnes() {
        ToolConfirmationService service = ConfirmationFixture.service(Clock.systemUTC(), 3, 1);
        var first = service.create(USER, "申请", WRITE_DECISION, "trace-1", "chat-1", DRAFT);
        assertThrows(ToolConfirmationService.ConfirmationCapacityException.class,
                () -> service.create(USER, "申请", WRITE_DECISION, "trace-2", "chat-2", DRAFT));
        CurrentUser second = new CurrentUser("U002", "lisi", "E002", "李四", "EMPLOYEE");
        service.create(second, "申请", WRITE_DECISION, "trace-3", "chat-1", DRAFT);
        assertEquals(first, service.consume(first.token(), USER, "chat-1").orElseThrow());
        service.create(USER, "申请", WRITE_DECISION, "trace-4", "chat-1", DRAFT);
        assertEquals(2, service.pendingCount());
    }

    @Test
    void idleCleanupAndNewRequestsReclaimExpiredCapacity() {
        MutableClock clock = new MutableClock(Instant.parse("2026-07-18T08:00:00Z"), ZoneOffset.UTC);
        ToolConfirmationService service = ConfirmationFixture.service(clock, 1, 1);
        service.create(USER, "申请", WRITE_DECISION, "trace-1", "chat-1", DRAFT);
        clock.advance(Duration.ofMinutes(10));
        service.removeExpired();
        assertEquals(0, service.pendingCount());
        service.create(USER, "申请", WRITE_DECISION, "trace-2", "chat-1", DRAFT);
        clock.advance(Duration.ofMinutes(10));
        service.create(USER, "申请", WRITE_DECISION, "trace-3", "chat-1", DRAFT);
        assertEquals(1, service.pendingCount());
    }

    @Test
    void concurrentCreationCannotExceedGlobalCapacity() throws Exception {
        ToolConfirmationService service = ConfirmationFixture.service(Clock.systemUTC(), 1, 2);
        var start = new java.util.concurrent.CountDownLatch(1);
        var ready = new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.Callable<Boolean> create = () -> {
            ready.countDown();
            assertTrue(start.await(5, java.util.concurrent.TimeUnit.SECONDS));
            try { service.create(USER, "申请", WRITE_DECISION, "trace", "chat", DRAFT); return true; }
            catch (ToolConfirmationService.ConfirmationCapacityException full) { return false; }
        };
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = pool.submit(create);
            var second = pool.submit(create);
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            assertTrue(first.get() != second.get());
        }
        assertEquals(1, service.pendingCount());
    }

    @Test
    void wrongUserOrChatDoesNotInvalidateToken() {
        ToolConfirmationService service = ConfirmationFixture.service();
        ToolConfirmationService.PendingToolCall pending = service.create(
                USER,
                "我想申请交通费报销 80 元",
                WRITE_DECISION,
                "trace-1",
                "chat-1", DRAFT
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
        ToolConfirmationService service = ConfirmationFixture.service(clock);
        ToolConfirmationService.PendingToolCall pending = service.create(
                USER,
                "我想申请交通费报销 80 元",
                WRITE_DECISION,
                "trace-2",
                "chat-1", DRAFT
        );

        clock.advance(Duration.ofMinutes(10));

        assertTrue(service.consume(pending.token(), USER, "chat-1").isEmpty());
    }

    @Test
    void cancelledTokenCannotBeConsumedAndWrongIdentityCannotCancelIt() {
        ToolConfirmationService service = ConfirmationFixture.service();
        ToolConfirmationService.PendingToolCall pending = service.create(
                USER,
                "我想申请交通费报销 80 元",
                WRITE_DECISION,
                "trace-3",
                "chat-1", DRAFT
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
