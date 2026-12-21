-- 仅适用于隔离演示库。为张三配置审批链，账号使用演示密码。
INSERT IGNORE INTO employee_users (user_id, username, password_hash, employee_id, display_name, role, enabled, created_at) VALUES
('DEMO_M', 'demo_manager', SHA2('123456', 256), 'E005', '钱七', 'MANAGER', 1, NOW()),
('DEMO_D', 'demo_director', SHA2('123456', 256), 'E009', '郑楠', 'DIRECTOR', 1, NOW()),
('DEMO_F', 'demo_finance', SHA2('123456', 256), 'E003', '王五', 'FINANCE', 1, NOW()),
('DEMO_H', 'demo_hr_lead', SHA2('123456', 256), 'E012', '褚航', 'HR_LEAD', 1, NOW());

INSERT IGNORE INTO employee_managers (employee_id, manager_id) VALUES ('E001', 'E005');
