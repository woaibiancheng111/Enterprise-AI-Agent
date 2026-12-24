package com.shixi.business.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Component
public class SchemaMigrationService implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(SchemaMigrationService.class);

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
        ensureApplicationIdentityUniqueness();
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

    /**
     * 已有库可能已经留下重复的有效申请。生成列可以安全补上；唯一索引只在没有冲突时添加。
     * 身份锁表始终创建并回填，每个身份只保留最早一张申请，从而挡住后续重复提交。
     */
    void ensureApplicationIdentityUniqueness() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS application_identity_locks (
                  lock_kind VARCHAR(32) NOT NULL,
                  identity_key CHAR(64) NOT NULL,
                  application_id VARCHAR(32) NOT NULL,
                  PRIMARY KEY (lock_kind, identity_key),
                  KEY idx_application_identity_locks_application (application_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                """);
        ensureColumn("leave_applications", "active_leave_identity", """
                VARCHAR(191) GENERATED ALWAYS AS (
                  CASE WHEN status IN ('PENDING', 'APPROVED') THEN
                    CONCAT(employee_id, CHAR(31), leave_type, CHAR(31), start_date, CHAR(31), end_date)
                  ELSE NULL END
                ) STORED
                """);
        ensureColumn("reimbursement_applications", "active_expense_identity", """
                VARCHAR(600) GENERATED ALWAYS AS (
                  CASE WHEN status = 'PENDING'
                         OR (status = 'APPROVED' AND (invoice_number IS NULL OR invoice_number = '')) THEN
                    CONCAT(employee_id, CHAR(31), type, CHAR(31), amount, CHAR(31), description)
                  ELSE NULL END
                ) STORED
                """);
        ensureColumn("reimbursement_applications", "active_invoice_identity", """
                VARCHAR(191) GENERATED ALWAYS AS (
                  CASE WHEN invoice_number IS NOT NULL AND invoice_number <> '' AND status IN ('PENDING', 'APPROVED') THEN
                    CONCAT(employee_id, CHAR(31), invoice_number)
                  ELSE NULL END
                ) STORED
                """);
        ensureUniqueIndexIfClean("leave_applications", "uk_leave_active_identity", "active_leave_identity", """
                SELECT COUNT(*) FROM (
                  SELECT 1 FROM leave_applications
                  WHERE status IN ('PENDING', 'APPROVED')
                  GROUP BY employee_id, leave_type, start_date, end_date
                  HAVING COUNT(*) > 1
                ) duplicates
                """);
        ensureUniqueIndexIfClean("reimbursement_applications", "uk_reimbursement_active_expense",
                "active_expense_identity", """
                SELECT COUNT(*) FROM (
                  SELECT 1 FROM reimbursement_applications
                  WHERE status = 'PENDING'
                     OR (status = 'APPROVED' AND (invoice_number IS NULL OR invoice_number = ''))
                  GROUP BY employee_id, type, amount, description
                  HAVING COUNT(*) > 1
                ) duplicates
                """);
        ensureUniqueIndexIfClean("reimbursement_applications", "uk_reimbursement_active_invoice",
                "active_invoice_identity", """
                SELECT COUNT(*) FROM (
                  SELECT 1 FROM reimbursement_applications
                  WHERE invoice_number IS NOT NULL AND invoice_number <> ''
                    AND status IN ('PENDING', 'APPROVED')
                  GROUP BY employee_id, invoice_number
                  HAVING COUNT(*) > 1
                ) duplicates
                """);
        backfillIdentityLocks();
    }

    private void ensureUniqueIndexIfClean(String tableName, String indexName, String columnName, String duplicateSql) {
        Integer existing = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM INFORMATION_SCHEMA.STATISTICS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = ?
                  AND INDEX_NAME = ?
                """, Integer.class, tableName, indexName);
        if (existing != null && existing > 0) {
            return;
        }
        Integer duplicates = jdbcTemplate.queryForObject(duplicateSql, Integer.class);
        if (duplicates != null && duplicates > 0) {
            log.warn("跳过唯一索引 {}：{} 中已有 {} 组重复的有效申请，历史记录保持不变",
                    indexName, tableName, duplicates);
            return;
        }
        jdbcTemplate.execute("CREATE UNIQUE INDEX " + indexName + " ON " + tableName + " (" + columnName + ")");
    }

    private void backfillIdentityLocks() {
        List<Map<String, Object>> leaves = jdbcTemplate.queryForList("""
                SELECT application_id, employee_id, leave_type, start_date, end_date
                FROM leave_applications
                WHERE status IN ('PENDING', 'APPROVED')
                ORDER BY apply_date, application_id
                """);
        for (Map<String, Object> row : leaves) {
            insertLock(ApplicationIdentity.LEAVE, ApplicationIdentity.leaveKey(
                    text(row.get("employee_id")),
                    text(row.get("leave_type")),
                    date(row.get("start_date")),
                    date(row.get("end_date"))), text(row.get("application_id")));
        }

        List<Map<String, Object>> expenses = jdbcTemplate.queryForList("""
                SELECT application_id, employee_id, type, amount, description, invoice_number, status
                FROM reimbursement_applications
                WHERE status IN ('PENDING', 'APPROVED')
                ORDER BY apply_date, application_id
                """);
        for (Map<String, Object> row : expenses) {
            String applicationId = text(row.get("application_id"));
            String employeeId = text(row.get("employee_id"));
            String invoice = text(row.get("invoice_number"));
            boolean approvedWithoutInvoice = "APPROVED".equals(text(row.get("status")))
                    && (invoice == null || invoice.isBlank());
            if ("PENDING".equals(text(row.get("status"))) || approvedWithoutInvoice) {
                insertLock(ApplicationIdentity.REIMBURSEMENT, ApplicationIdentity.reimbursementKey(
                        employeeId,
                        text(row.get("type")),
                        amount(row.get("amount")),
                        text(row.get("description"))), applicationId);
            }
            if (invoice != null && !invoice.isBlank()) {
                insertLock(ApplicationIdentity.REIMBURSEMENT_INVOICE,
                        ApplicationIdentity.invoiceKey(employeeId, invoice.strip()), applicationId);
            }
        }
    }

    private void insertLock(String kind, String identityKey, String applicationId) {
        jdbcTemplate.update("""
                INSERT IGNORE INTO application_identity_locks (lock_kind, identity_key, application_id)
                VALUES (?, ?, ?)
                """, kind, identityKey, applicationId);
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static LocalDate date(Object value) {
        if (value instanceof LocalDate localDate) {
            return localDate;
        }
        if (value instanceof java.sql.Date sqlDate) {
            return sqlDate.toLocalDate();
        }
        return LocalDate.parse(value.toString());
    }

    private static BigDecimal amount(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        return new BigDecimal(value.toString());
    }
}
