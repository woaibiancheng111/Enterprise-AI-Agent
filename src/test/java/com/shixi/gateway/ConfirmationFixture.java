package com.shixi.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Clock;
import java.util.UUID;

final class ConfirmationFixture {
    static JdbcTemplate database() {
        var db = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1"));
        db.execute("CREATE TABLE confirmation_guard(id INT PRIMARY KEY)");
        db.execute("INSERT INTO confirmation_guard VALUES(1)");
        db.execute("CREATE TABLE pending_confirmations(token VARCHAR(36) PRIMARY KEY, user_id VARCHAR(64), expires_ms BIGINT, payload TEXT)");
        db.execute("CREATE TABLE application_conversations(user_id VARCHAR(64), chat_id VARCHAR(128), expires_ms BIGINT, payload TEXT, PRIMARY KEY(user_id, chat_id))");
        return db;
    }

    static ToolConfirmationService service() { return service(Clock.systemUTC()); }
    static ToolConfirmationService service(Clock clock) { return service(clock, 1000, 20); }
    static ToolConfirmationService service(Clock clock, int max, int perUser) {
        var db = database();
        return new ToolConfirmationService(db, new DataSourceTransactionManager(db.getDataSource()),
                new ObjectMapper().findAndRegisterModules(), max, perUser, clock::millis);
    }
}
