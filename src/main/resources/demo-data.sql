-- 仅供 demo 配置初始化独立的演示数据库。
INSERT IGNORE INTO employees (employee_id, name, department, job_position, email, phone, join_date) VALUES
('E001', '张三', '技术部', '高级工程师', 'zhangsan@company.com', '13800138001', '2020-03-15'),
('E002', '李四', '人事部', 'HR专员', 'lisi@company.com', '13800138002', '2021-06-20'),
('E003', '王五', '财务部', '会计', 'wangwu@company.com', '13800138003', '2019-09-10'),
('E004', '赵六', '市场部', '市场经理', 'zhaoliu@company.com', '13800138004', '2018-02-28'),
('E005', '钱七', '技术部', '初级工程师', 'qianqi@company.com', '13800138005', '2023-07-01'),
('E006', '孙明', '技术部', '后端工程师', 'sunming@company.com', '13800138006', '2022-04-11'),
('E007', '周琳', '技术部', '前端工程师', 'zhoulin@company.com', '13800138007', '2021-12-06'),
('E008', '吴越', '技术部', '测试工程师', 'wuyue@company.com', '13800138008', '2023-03-20'),
('E009', '郑楠', '技术部', '架构师', 'zhengnan@company.com', '13800138009', '2017-08-14'),
('E010', '冯雪', '技术部', '产品经理', 'fengxue@company.com', '13800138010', '2020-10-09'),
('E011', '陈晨', '人事部', '招聘专员', 'chenchen@company.com', '13800138011', '2022-01-17'),
('E012', '褚航', '人事部', '培训主管', 'chuhang@company.com', '13800138012', '2019-11-25'),
('E013', '卫宁', '人事部', '薪酬绩效专员', 'weining@company.com', '13800138013', '2021-05-18'),
('E014', '蒋悦', '财务部', '出纳', 'jiangyue@company.com', '13800138014', '2023-09-04'),
('E015', '沈强', '财务部', '财务主管', 'shenqiang@company.com', '13800138015', '2018-06-12'),
('E016', '韩梅', '财务部', '预算分析师', 'hanmei@company.com', '13800138016', '2020-02-24'),
('E017', '杨帆', '市场部', '市场专员', 'yangfan@company.com', '13800138017', '2022-07-19'),
('E018', '朱雨', '市场部', '品牌策划', 'zhuyu@company.com', '13800138018', '2021-03-08'),
('E019', '秦朗', '市场部', '渠道经理', 'qinlang@company.com', '13800138019', '2019-04-22'),
('E020', '尤佳', '行政部', '行政专员', 'youjia@company.com', '13800138020', '2023-01-09'),
('E021', '许诺', '行政部', '行政主管', 'xunuo@company.com', '13800138021', '2020-07-13'),
('E022', '何欣', '行政部', '前台接待', 'hexin@company.com', '13800138022', '2024-02-26'),
('E023', '吕涛', '销售部', '销售代表', 'lvtao@company.com', '13800138023', '2022-09-15'),
('E024', '施雅', '销售部', '客户经理', 'shiya@company.com', '13800138024', '2021-01-04'),
('E025', '张博', '销售部', '销售主管', 'zhangbo@company.com', '13800138025', '2018-12-10'),
('E026', '孔维', '客服部', '客服专员', 'kongwei@company.com', '13800138026', '2023-05-29'),
('E027', '曹青', '客服部', '客户成功经理', 'caoqing@company.com', '13800138027', '2020-09-21'),
('E028', '严磊', '客服部', '售后工程师', 'yanlei@company.com', '13800138028', '2022-11-07'),
('E029', '华敏', '运营部', '运营专员', 'huamin@company.com', '13800138029', '2023-04-03'),
('E030', '金鹏', '运营部', '数据运营', 'jinpeng@company.com', '13800138030', '2021-08-30'),
('E031', '魏然', '运营部', '运营经理', 'weiran@company.com', '13800138031', '2019-07-01'),
('E032', '陶乐', '法务部', '法务专员', 'taole@company.com', '13800138032', '2022-06-06'),
('E033', '姜宁', '法务部', '合同管理员', 'jiangning@company.com', '13800138033', '2023-10-16'),
('E034', '谢安', '采购部', '采购专员', 'xiean@company.com', '13800138034', '2021-04-12'),
('E035', '邹莉', '采购部', '供应商管理', 'zouli@company.com', '13800138035', '2020-11-02'),
-- hr_admin 账号绑定的本人档案。HR 必须有独立身份，不能借用被当作越权目标的员工档案。
('E036', '林静', '人事部', '人事经理', 'linjing@company.com', '13800138036', '2017-05-08');

INSERT IGNORE INTO leave_balances (employee_id, annual_leave, sick_leave, marriage_leave, maternity_leave) VALUES
('E001', 15, 10, 5, 3),
('E002', 12, 8, 3, 2),
('E003', 18, 12, 6, 4),
('E004', 20, 15, 8, 5),
('E005', 5, 3, 1, 0),
('E006', 12, 8, 3, 2),
('E007', 10, 8, 3, 2),
('E008', 7, 6, 2, 1),
('E009', 20, 12, 5, 3),
('E010', 15, 10, 4, 2),
('E011', 9, 7, 3, 2),
('E012', 16, 10, 4, 3),
('E013', 12, 8, 3, 2),
('E014', 6, 6, 2, 1),
('E015', 18, 12, 5, 3),
('E016', 14, 9, 4, 2),
('E017', 9, 7, 3, 2),
('E018', 12, 8, 3, 2),
('E019', 17, 10, 4, 3),
('E020', 6, 6, 2, 1),
('E021', 14, 9, 4, 2),
('E022', 5, 5, 1, 0),
('E023', 8, 7, 2, 1),
('E024', 12, 8, 3, 2),
('E025', 18, 11, 5, 3),
('E026', 7, 6, 2, 1),
('E027', 15, 10, 4, 2),
('E028', 9, 7, 3, 2),
('E029', 6, 6, 2, 1),
('E030', 12, 8, 3, 2),
('E031', 17, 10, 4, 3),
('E032', 10, 8, 3, 2),
('E033', 6, 6, 2, 1),
('E034', 12, 8, 3, 2),
('E035', 14, 9, 4, 2),
('E036', 20, 12, 5, 3);

INSERT IGNORE INTO employee_users (user_id, username, password_hash, employee_id, display_name, role, enabled, created_at) VALUES
('U001', 'zhangsan', SHA2('123456', 256), 'E001', '张三', 'EMPLOYEE', 1, NOW()),
('U002', 'lisi', SHA2('123456', 256), 'E002', '李四', 'EMPLOYEE', 1, NOW()),
('U003', 'hr_admin', SHA2('123456', 256), 'E036', '林静', 'HR', 1, NOW()),
('U004', 'admin', SHA2('123456', 256), NULL, '系统管理员', 'ADMIN', 1, NOW());

-- 升级旧版示例库时，让 HR 使用独立档案。只迁移仍保留原始身份的示例记录。
UPDATE employee_users AS account
JOIN employees AS employee ON employee.employee_id = 'E036' AND employee.name = '林静'
SET account.employee_id = employee.employee_id, account.display_name = employee.name
WHERE account.user_id = 'U003' AND account.username = 'hr_admin' AND account.role = 'HR'
  AND account.employee_id = 'E002' AND account.display_name = 'HR 管理员';
-- 仅适用于隔离演示库。为张三配置审批链，账号使用演示密码。
INSERT IGNORE INTO employee_users (user_id, username, password_hash, employee_id, display_name, role, enabled, created_at) VALUES
('DEMO_M', 'demo_manager', SHA2('123456', 256), 'E005', '钱七', 'MANAGER', 1, NOW()),
('DEMO_D', 'demo_director', SHA2('123456', 256), 'E009', '郑楠', 'DIRECTOR', 1, NOW()),
('DEMO_F', 'demo_finance', SHA2('123456', 256), 'E003', '王五', 'FINANCE', 1, NOW()),
('DEMO_H', 'demo_hr_lead', SHA2('123456', 256), 'E012', '褚航', 'HR_LEAD', 1, NOW());

INSERT IGNORE INTO employee_managers (employee_id, manager_id) VALUES ('E001', 'E005');
