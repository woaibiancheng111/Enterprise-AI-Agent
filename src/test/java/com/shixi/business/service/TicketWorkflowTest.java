package com.shixi.business.service;

import com.shixi.security.CurrentUser;
import com.shixi.security.CurrentUserContext;
import com.shixi.security.ForbiddenException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TicketWorkflowTest {
    @Test
    void weekendsAndHourlySla() {
        var friday = LocalDateTime.of(2026, 5, 8, 14, 0);
        assertEquals(friday.plusDays(3), TicketWorkflow.due(friday, "P2"));
        assertEquals(friday.plusDays(4), TicketWorkflow.due(friday, "P3"));
        assertEquals(friday.plusHours(2), TicketWorkflow.due(friday, "P0"));
        assertEquals(friday.plusHours(4), TicketWorkflow.due(friday, "P1"));
    }

    private final String id = UUID.randomUUID().toString();
    private final CurrentUser employee = new CurrentUser("U1", "one", "E1", "一", "EMPLOYEE");
    private final CurrentUser hr = new CurrentUser("U2", "two", "E2", "二", "HR");
    private TicketWorkflow service;
    private TicketWorkflow.View view;

    private void act(CurrentUser actor, String action) {
        CurrentUserContext.set(actor);
        view = service.act(id, new TicketWorkflow.Request(action, "说明", "IT 服务台", 5, view.revision()));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="APPROVAL_TEST_JDBC", matches=".+")
    void lifecycleAndIsolation() {
        var ds = new DriverManagerDataSource(System.getenv("APPROVAL_TEST_JDBC"),
                System.getenv("APPROVAL_TEST_USER"), System.getenv("APPROVAL_TEST_PASSWORD"));
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        var db = new JdbcTemplate(ds);
        service = new TicketWorkflow(db,
            org.mockito.Mockito.mock(com.shixi.integration.OutboundEvents.class));
        try {
            new TransactionTemplate(new DataSourceTransactionManager(ds)).executeWithoutResult(tx -> {
                tx.setRollbackOnly();
                db.update("INSERT INTO employees VALUES ('E1','测试','技术','员工','','','2020-01-01')");
                db.update("""
                        INSERT INTO service_tickets VALUES (?, 'E1','测试','技术','办公','设备','申请设备','P2',
                        'SUBMITTED','行政服务台','1 个工作日',NULL,NULL,'U1',NOW()-INTERVAL 7 DAY,NOW())
                        """, id);
                service.remind();
                service.remind();
                CurrentUserContext.set(employee);
                view = service.list(0).getFirst();
                assertEquals(1, view.events().size());
                assertEquals("OVERDUE", view.events().getFirst().action());
                assertTrue(view.events().getFirst().time().isAfter(LocalDateTime.now().minusMinutes(1)));
                assertThrows(ForbiddenException.class, () -> act(employee, "CLAIM"));
                assertThrows(ForbiddenException.class, () -> act(new CurrentUser("U3","x","E3","三","EMPLOYEE"), "ESCALATE"));
                act(employee, "ESCALATE");
                assertEquals("P1", view.ticket().priority());
                long stale = view.revision();
                act(hr, "CLAIM");
                assertThrows(IllegalStateException.class, () -> service.act(id,
                        new TicketWorkflow.Request("CLAIM", "", null, null, stale)));
                act(hr, "TRANSFER");
                assertEquals("IT 服务台", view.ticket().group());
                act(hr, "CLAIM");
                act(hr, "RESOLVE");
                act(employee, "REOPEN");
                act(hr, "RESOLVE");
                act(employee, "CLOSE");
                act(employee, "RATE");
                assertEquals(5, view.events().getLast().rating());
                assertThrows(ForbiddenException.class, () -> act(employee, "RATE"));
            });
        } finally {
            CurrentUserContext.clear();
        }
    }
}
