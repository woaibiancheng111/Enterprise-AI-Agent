package com.shixi.gateway;

import com.shixi.EnterpriseAiAgentApplication;
import com.shixi.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfirmationSchedulingTest {
    @Configuration
    @EnableScheduling
    @Import(ToolConfirmationService.class)
    static class SchedulingConfiguration {}

    @Test
    void springRegistersCleanupAndInjectsConfiguredCapacity() {
        assertTrue(EnterpriseAiAgentApplication.class.isAnnotationPresent(EnableScheduling.class));
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test", Map.of(
                    "gateway.confirmation.max-pending", "1",
                    "gateway.confirmation.max-per-user", "1",
                    "gateway.confirmation.cleanup-delay-ms", "60000")));
            context.register(SchedulingConfiguration.class);
            context.refresh();
            assertEquals(1, context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks().size());
            var service = context.getBean(ToolConfirmationService.class);
            var user = new CurrentUser("U1", "test", "E1", "测试", "EMPLOYEE");
            service.create(user, "test", null, "trace", "chat");
            assertThrows(ToolConfirmationService.ConfirmationCapacityException.class,
                    () -> service.create(user, "test", null, "trace", "chat"));
        }
    }
}
