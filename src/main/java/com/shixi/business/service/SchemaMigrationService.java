package com.shixi.business.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class SchemaMigrationService implements ApplicationRunner {

    private final JdbcTemplate jdbcTemplate;

    public SchemaMigrationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        ensureServiceTicketsTable();
        ensureColumn("leave_applications", "reviewer_id", "VARCHAR(64) NULL");
        ensureColumn("leave_applications", "review_comment", "VARCHAR(512) NULL");
        ensureColumn("leave_applications", "reviewed_at", "DATETIME NULL");
        ensureColumn("leave_applications", "balance_reserved", "TINYINT(1) NULL");
        ensureColumn("reimbursement_applications", "reviewer_id", "VARCHAR(64) NULL");
        ensureColumn("reimbursement_applications", "review_comment", "VARCHAR(512) NULL");
        ensureColumn("reimbursement_applications", "reviewed_at", "DATETIME NULL");
        ensureColumn("tool_call_logs", "trace_id", "VARCHAR(64) NULL");
        ensureColumn("tool_call_logs", "event_type", "VARCHAR(32) NULL");
        ensureColumn("tool_call_logs", "gateway_decision", "VARCHAR(32) NULL");
        ensureColumn("tool_call_logs", "risk_level", "VARCHAR(16) NULL");
        ensureColumn("tool_call_logs", "execution_status", "VARCHAR(32) NULL");
        ensureColumn("tool_call_logs", "reason", "VARCHAR(2048) NULL");
        ensureColumn("tool_call_logs", "target_employee_name", "VARCHAR(64) NULL");
        // 老库里 reason 只有 512，小于 ToolAuditService 的 2000 字符截断长度，严格模式下写审计会直接抛异常
        ensureMinimumColumnWidth("tool_call_logs", "reason", 2048, "VARCHAR(2048) NULL");
        ensureIndex("tool_call_logs", "idx_tool_call_logs_trace_id", "trace_id");
        ensureIndex("tool_call_logs", "idx_tool_call_logs_gateway_decision", "gateway_decision");
        ensureIndex("tool_call_logs", "idx_tool_call_logs_event_type", "event_type");
        ensureIndex("tool_call_logs", "idx_tool_call_logs_execution_status", "execution_status");
    }

    private void ensureMinimumColumnWidth(String tableName, String columnName, int minimumLength, String definition) {
        Integer length = jdbcTemplate.queryForObject("""
                SELECT COALESCE(MAX(CHARACTER_MAXIMUM_LENGTH), 0)
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = ?
                  AND COLUMN_NAME = ?
                """, Integer.class, tableName, columnName);
        if (length != null && length > 0 && length < minimumLength) {
            jdbcTemplate.execute(
                    "ALTER TABLE " + tableName + " MODIFY COLUMN " + columnName + " " + definition);
        }
    }

    private void ensureColumn(String tableName, String columnName, String definition) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = ?
                  AND COLUMN_NAME = ?
                """, Integer.class, tableName, columnName);
        if (count == null || count == 0) {
            jdbcTemplate.execute("ALTER TABLE " + tableName + " ADD COLUMN " + columnName + " " + definition);
        }
    }

    private void ensureIndex(String tableName, String indexName, String columnName) {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = ?
                  AND INDEX_NAME = ?
                """, Integer.class, tableName, indexName);
        if (count == null || count == 0) {
            jdbcTemplate.execute("CREATE INDEX " + indexName + " ON " + tableName + " (" + columnName + ")");
        }
    }

    private void ensureServiceTicketsTable() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS service_tickets (
                  ticket_id VARCHAR(64) NOT NULL,
                  employee_id VARCHAR(32) NULL,
                  employee_name VARCHAR(64) NOT NULL,
                  department VARCHAR(64) NOT NULL,
                  requirement_type VARCHAR(64) NOT NULL,
                  title VARCHAR(128) NOT NULL,
                  description TEXT NOT NULL,
                  priority VARCHAR(16) NOT NULL,
                  status VARCHAR(32) NOT NULL,
                  assignee_group VARCHAR(64) NOT NULL,
                  sla VARCHAR(64) NOT NULL,
                  required_fields TEXT NULL,
                  action_items TEXT NULL,
                  submitted_by VARCHAR(64) NOT NULL,
                  submitted_at DATETIME NOT NULL,
                  created_at DATETIME NOT NULL,
                  PRIMARY KEY (ticket_id),
                  KEY idx_service_tickets_employee (employee_id),
                  KEY idx_service_tickets_status (status),
                  KEY idx_service_tickets_assignee_group (assignee_group),
                  KEY idx_service_tickets_submitted_at (submitted_at),
                  CONSTRAINT fk_service_tickets_employee
                    FOREIGN KEY (employee_id) REFERENCES employees (employee_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                """);
    }
}
