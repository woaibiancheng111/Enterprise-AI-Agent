package com.shixi;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shixi.business.entity.ReimbursementApplicationEntity;
import com.shixi.integration.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static com.shixi.integration.BridgeSettings.Channel.*;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryTest {
    @Test
    void rejectsUnprotectedRemoteTransport() {
        assertThrows(IllegalArgumentException.class, () -> new BridgeSettings.Endpoint(URI.create("http://example.org"), "token"));
        assertThrows(IllegalArgumentException.class, () -> new BridgeSettings.Endpoint(URI.create("https://example.org"), ""));
    }

    @Test
    @EnabledIfEnvironmentVariable(named="APPROVAL_TEST_JDBC", matches=".+")
    void rollbackLeaseRecoveryAndReceiptValidation() throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("APPROVAL_TEST_JDBC"),
                System.getenv("APPROVAL_TEST_USER"),System.getenv("APPROVAL_TEST_PASSWORD"));
        new ResourceDatabasePopulator(new ClassPathResource("schema.sql")).execute(ds);
        var db = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var settings = new BridgeSettings();
        var json = new ObjectMapper();
        var events = new OutboundEvents(db,json,settings);
        var worker = new DeliveryWorker(db,json,settings);
        String id = UUID.randomUUID().toString();
        var row = new ReimbursementApplicationEntity();
        row.setEmployeeId("T001");
        row.setApplicationId(id);
        row.setType("TRAVEL");
        row.setAmount(new BigDecimal("2500.00"));
        row.setStatus("APPROVED");
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var attempts = new AtomicInteger();
        server.createContext("/", exchange -> {
            var body = json.readTree(exchange.getRequestBody());
            String event = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            boolean valid = event.equals(body.path("eventId").asText())
                    && "Bearer test".equals(exchange.getRequestHeaders().getFirst("Authorization"))
                    && "2500.00".equals(body.at("/data/amount").asText());
            byte[] response = json.createObjectNode().put("accepted", valid)
                    .put("eventId", attempts.incrementAndGet() == 1 ? "wrong" : event).toString().getBytes();
            exchange.sendResponseHeaders(200,response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            settings.getEndpoints().put(FINANCE,new BridgeSettings.Endpoint(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()),"test"));
            tx.executeWithoutResult(status -> { events.reimbursement(row,"APPROVED"); status.setRollbackOnly(); });
            events.reimbursement(row,"STEP_APPROVED");
            assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM delivery_outbox WHERE reference_id=?",Integer.class,id));
            events.reimbursement(row,"APPROVED");
            worker.dispatch();
            assertEquals("RETRY",db.queryForObject("SELECT state FROM delivery_outbox WHERE reference_id=?",String.class,id));
            db.update("UPDATE delivery_outbox SET state='SENDING', available_at=NOW()-INTERVAL 1 SECOND WHERE reference_id=?",id);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var a = pool.submit(worker::dispatch);
                var b = pool.submit(worker::dispatch);
                a.get();
                b.get();
            }
            assertEquals(2,attempts.get());
            assertEquals("DELIVERED",db.queryForObject("SELECT state FROM delivery_outbox WHERE reference_id=?",String.class,id));
            assertNull(db.queryForObject("SELECT payload FROM delivery_outbox WHERE reference_id=?",String.class,id));
        } finally {
            server.stop(0);
            db.update("DELETE FROM delivery_outbox WHERE reference_id=?",id);
        }
    }
}
