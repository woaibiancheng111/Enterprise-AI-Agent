CREATE TABLE IF NOT EXISTS employees (
  employee_id VARCHAR(32) NOT NULL,
  name VARCHAR(64) NOT NULL,
  department VARCHAR(64) NOT NULL,
  job_position VARCHAR(128) NOT NULL,
  email VARCHAR(128) NOT NULL,
  phone VARCHAR(32) NOT NULL,
  join_date DATE NOT NULL,
  PRIMARY KEY (employee_id),
  KEY idx_employees_name (name),
  KEY idx_employees_department (department)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS employee_users (
  user_id VARCHAR(64) NOT NULL,
  username VARCHAR(64) NOT NULL,
  password_hash CHAR(64) NOT NULL,
  employee_id VARCHAR(32) NULL,
  display_name VARCHAR(64) NOT NULL,
  role VARCHAR(32) NOT NULL,
  enabled TINYINT(1) NOT NULL DEFAULT 1,
  created_at DATETIME NOT NULL,
  PRIMARY KEY (user_id),
  UNIQUE KEY uk_employee_users_username (username),
  KEY idx_employee_users_employee_id (employee_id),
  CONSTRAINT fk_employee_users_employee
    FOREIGN KEY (employee_id) REFERENCES employees (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS leave_balances (
  employee_id VARCHAR(32) NOT NULL,
  annual_leave INT NOT NULL DEFAULT 0,
  sick_leave INT NOT NULL DEFAULT 0,
  marriage_leave INT NOT NULL DEFAULT 0,
  maternity_leave INT NOT NULL DEFAULT 0,
  PRIMARY KEY (employee_id),
  CONSTRAINT fk_leave_balances_employee
    FOREIGN KEY (employee_id) REFERENCES employees (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS leave_applications (
  application_id VARCHAR(32) NOT NULL,
  employee_id VARCHAR(32) NOT NULL,
  leave_type VARCHAR(32) NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  days INT NOT NULL,
  reason VARCHAR(512) NOT NULL,
  status VARCHAR(32) NOT NULL,
  balance_reserved TINYINT(1) NULL,
  apply_date DATE NOT NULL,
  reviewer_id VARCHAR(64) NULL,
  review_comment VARCHAR(512) NULL,
  reviewed_at DATETIME NULL,
  -- 完全相同的待审批或已通过请假仍由唯一索引挡住；日期重叠由提交事务锁定员工行后检查。
  active_leave_identity VARCHAR(191) GENERATED ALWAYS AS (
    CASE WHEN status IN ('PENDING', 'APPROVED') THEN
      CONCAT(employee_id, CHAR(31), leave_type, CHAR(31), start_date, CHAR(31), end_date)
    ELSE NULL END
  ) STORED,
  PRIMARY KEY (application_id),
  UNIQUE KEY uk_leave_active_identity (active_leave_identity),
  KEY idx_leave_applications_employee (employee_id),
  KEY idx_leave_applications_apply_date (apply_date),
  CONSTRAINT fk_leave_applications_employee
    FOREIGN KEY (employee_id) REFERENCES employees (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS reimbursement_applications (
  application_id VARCHAR(32) NOT NULL,
  employee_id VARCHAR(32) NOT NULL,
  type VARCHAR(32) NOT NULL,
  amount DECIMAL(12, 2) NOT NULL,
  description VARCHAR(512) NOT NULL,
  invoice_number VARCHAR(128) NULL,
  status VARCHAR(32) NOT NULL,
  apply_date DATE NOT NULL,
  reviewer_id VARCHAR(64) NULL,
  review_comment VARCHAR(512) NULL,
  reviewed_at DATETIME NULL,
  -- 待审批报销，以及未填发票号的已通过报销，占用同一员工、类型、金额和说明；驳回后释放。
  active_expense_identity VARCHAR(600) GENERATED ALWAYS AS (
    CASE WHEN status = 'PENDING'
           OR (status = 'APPROVED' AND (invoice_number IS NULL OR invoice_number = '')) THEN
      CONCAT(employee_id, CHAR(31), type, CHAR(31), amount, CHAR(31), description)
    ELSE NULL END
  ) STORED,
  -- 发票号在待审批和已通过期间不可复用；驳回后释放。
  active_invoice_identity VARCHAR(191) GENERATED ALWAYS AS (
    CASE WHEN invoice_number IS NOT NULL AND invoice_number <> '' AND status IN ('PENDING', 'APPROVED') THEN
      CONCAT(employee_id, CHAR(31), invoice_number)
    ELSE NULL END
  ) STORED,
  PRIMARY KEY (application_id),
  UNIQUE KEY uk_reimbursement_active_expense (active_expense_identity),
  UNIQUE KEY uk_reimbursement_active_invoice (active_invoice_identity),
  KEY idx_reimbursement_applications_employee (employee_id),
  KEY idx_reimbursement_applications_apply_date (apply_date),
  CONSTRAINT fk_reimbursement_applications_employee
    FOREIGN KEY (employee_id) REFERENCES employees (employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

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
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS tool_call_logs (
  id BIGINT NOT NULL AUTO_INCREMENT,
  trace_id VARCHAR(64) NULL,
  event_type VARCHAR(32) NULL,
  gateway_decision VARCHAR(32) NULL,
  risk_level VARCHAR(16) NULL,
  execution_status VARCHAR(32) NULL,
  -- 与 ToolAuditService.MAX_TEXT_LENGTH 对齐：列宽小于代码截断长度会让审计写入直接失败
  reason VARCHAR(2048) NULL,
  tool_name VARCHAR(128) NOT NULL,
  domain VARCHAR(64) NOT NULL,
  actor_id VARCHAR(64) NULL,
  target_employee_id VARCHAR(32) NULL,
  target_employee_name VARCHAR(64) NULL,
  input_json TEXT NULL,
  result_summary TEXT NULL,
  success TINYINT(1) NOT NULL,
  created_at DATETIME NOT NULL,
  PRIMARY KEY (id),
  KEY idx_tool_call_logs_trace_id (trace_id),
  KEY idx_tool_call_logs_gateway_decision (gateway_decision),
  KEY idx_tool_call_logs_event_type (event_type),
  KEY idx_tool_call_logs_execution_status (execution_status),
  KEY idx_tool_call_logs_tool_name (tool_name),
  KEY idx_tool_call_logs_actor_id (actor_id),
  KEY idx_tool_call_logs_target_employee (target_employee_id),
  -- risk_level 只有三个取值，基数太低，单列索引没有收益，刻意不加
  KEY idx_tool_call_logs_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS approval_steps (
  application_id VARCHAR(32) NOT NULL,
  step_no INT NOT NULL,
  policy_version VARCHAR(32) NOT NULL,
  required_role VARCHAR(32) NOT NULL,
  decision VARCHAR(16) NULL,
  reviewer_id VARCHAR(64) NULL,
  reviewer_employee VARCHAR(32) NULL,
  review_comment VARCHAR(512) NULL,
  reviewed_at DATETIME NULL,
  PRIMARY KEY (application_id, step_no),
  UNIQUE KEY uk_step_employee (application_id, reviewer_employee),
  UNIQUE KEY uk_step_user (application_id, reviewer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS employee_managers (
  employee_id VARCHAR(32) NOT NULL PRIMARY KEY,
  manager_id VARCHAR(32) NOT NULL,
  FOREIGN KEY (employee_id) REFERENCES employees(employee_id),
  FOREIGN KEY (manager_id) REFERENCES employees(employee_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 业务身份锁。历史库若已有重复的有效申请，申请表无法直接加唯一索引，
-- 仍用本表挡住新的重复提交；回填时每个身份只保留最早一张申请。
-- 请假日期重叠不能靠唯一索引表达，提交时锁定员工行后再检查。
CREATE TABLE IF NOT EXISTS application_identity_locks (
  lock_kind VARCHAR(32) NOT NULL,
  identity_key CHAR(64) NOT NULL,
  application_id VARCHAR(32) NOT NULL,
  PRIMARY KEY (lock_kind, identity_key),
  KEY idx_application_identity_locks_application (application_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS confirmation_guard (
  id INT PRIMARY KEY
) ENGINE=InnoDB;
INSERT IGNORE INTO confirmation_guard (id) VALUES (1);

CREATE TABLE IF NOT EXISTS pending_confirmations (
  token VARCHAR(36) PRIMARY KEY,
  user_id VARCHAR(64) NOT NULL,
  expires_ms BIGINT NOT NULL,
  payload TEXT NOT NULL,
  KEY idx_confirmation_expiry (expires_ms),
  KEY idx_confirmation_owner (user_id, expires_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS application_conversations (
  user_id VARCHAR(64) NOT NULL,
  chat_id VARCHAR(128) NOT NULL,
  expires_ms BIGINT NOT NULL,
  payload TEXT NOT NULL,
  PRIMARY KEY (user_id, chat_id),
  KEY idx_conversation_expiry (expires_ms)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS ticket_events (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  ticket_id VARCHAR(64) NOT NULL,
  event_type VARCHAR(32) NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  note VARCHAR(512) NOT NULL,
  rating INT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  reminder_key VARCHAR(64) NULL UNIQUE,
  KEY idx_ticket_history (ticket_id, id),
  FOREIGN KEY (ticket_id) REFERENCES service_tickets(ticket_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS knowledge_clock (
  id INT PRIMARY KEY,
  generation BIGINT NOT NULL
) ENGINE=InnoDB;
INSERT IGNORE INTO knowledge_clock VALUES (1, 0);

CREATE TABLE IF NOT EXISTS knowledge_revisions (
  revision BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  filename VARCHAR(240) NOT NULL,
  audience VARCHAR(16) NOT NULL,
  body MEDIUMBLOB NULL,
  author VARCHAR(64) NOT NULL,
  published_at DATETIME NOT NULL,
  KEY idx_knowledge_file (filename, revision)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin;

CREATE TABLE IF NOT EXISTS hr_sync_state (
  id INT PRIMARY KEY,
  last_version BIGINT NOT NULL
) ENGINE=InnoDB;
INSERT IGNORE INTO hr_sync_state VALUES (1, 0);

CREATE TABLE IF NOT EXISTS hr_sync_receipts (
  batch_version BIGINT PRIMARY KEY,
  payload_hash CHAR(64) NOT NULL,
  actor_id VARCHAR(64) NOT NULL,
  inserted INT NOT NULL,
  updated INT NOT NULL,
  unchanged INT NOT NULL,
  applied_at DATETIME NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS delivery_outbox (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  event_id CHAR(36) NOT NULL UNIQUE,
  channel VARCHAR(16) NOT NULL,
  reference_id VARCHAR(64) NOT NULL,
  event_type VARCHAR(48) NOT NULL,
  payload TEXT NULL,
  state VARCHAR(16) NOT NULL DEFAULT 'PENDING',
  attempts INT NOT NULL DEFAULT 0,
  available_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  lease CHAR(36) NULL,
  outcome VARCHAR(64) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  delivered_at DATETIME(3) NULL,
  KEY idx_delivery_pending(channel,state,available_at),
  KEY idx_delivery_sequence(channel,reference_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
