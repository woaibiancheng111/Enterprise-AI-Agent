package com.shixi.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.security.CurrentUser;
import com.shixi.tool.ToolArgumentParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.*;

class SharedConfirmationTest {
    private DriverManagerDataSource source() {
        return new DriverManagerDataSource(System.getenv("APPROVAL_TEST_JDBC"),
                System.getenv("APPROVAL_TEST_USER"), System.getenv("APPROVAL_TEST_PASSWORD"));
    }

    private ToolConfirmationService instance() {
        var ds = source();
        return new ToolConfirmationService(new JdbcTemplate(ds), new DataSourceTransactionManager(ds),
                new ObjectMapper().findAndRegisterModules(), 1000, 1);
    }

    @Test
    @EnabledIfEnvironmentVariable(named="APPROVAL_TEST_JDBC", matches=".+")
    void sharedCapacityAndOneWinner() throws Exception {
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(source());
        var user = new CurrentUser(UUID.randomUUID().toString(), "test", "E001", "测试", "EMPLOYEE");
        var draft = new ToolArgumentParser.Reimbursement("MEAL", 35.5, "午餐");
        var a = instance();
        var b = instance();
        var token = a.create(user, "申请餐费报销", null, "trace", "chat", draft).token();
        assertThrows(ToolConfirmationService.ConfirmationCapacityException.class,
                () -> b.create(user, "申请", null, "trace", "chat", draft));
        assertEquals(draft, instance().consume(token, user, "chat").orElseThrow().draft());
        var pending = a.create(user, "申请", null, "trace", "chat", draft);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> a.consume(pending.token(), user, "chat"));
            var two = pool.submit(() -> b.cancel(pending.token(), user, "chat"));
            assertNotEquals(one.get().isPresent(), two.get().isPresent());
        }
        assertTrue(instance().consume(pending.token(), user, "chat").isEmpty());
    }
}
