# 请假与报销审批 v1

表单与助手共用同一个业务事务。提交时把节点和版本写入 `approval_steps`。旧待办首次处理时按 v1 补齐，历史终态单据保留原结果。请假制度 §5.1 明确 5 天包含在第二档，因此 HR 双签从 6 天开始。所有支持的假种共用相同天数规则，事假不占余额。

| 条件 | 依次审批 |
| --- | --- |
| 1–2 天 | 直属主管 |
| 3–5 天 | 直属主管 → 部门总监 |
| 6 天及以上 | 直属主管 → 部门总监 → HR 考勤专员 → HR 负责人 |
| 不超过 2,000 元 | 直属主管 → 财务 |
| 超过 2,000 元 | 直属主管 → 部门总监 → 财务 |

## 上线准备

1. 先在业务库执行 [schema.sql](../src/main/resources/schema.sql) 建表。启用 Spring SQL 初始化时启动会自动执行。已有数据库新增 `employee_managers` 和 `approval_steps` 两张表。
2. 管理员在用户管理中为已绑定工号的独立账号配置 MANAGER、DIRECTOR、HR、HR_LEAD、FINANCE。总监按员工表的部门匹配，HR 和财务按岗位跨部门处理。每人每单只能审批一次，申请人不能自审。
3. 由组织数据维护方写入直属主管关系。例如 `INSERT INTO employee_managers(employee_id, manager_id) VALUES ('E001','E005');`。主管变更时更新对应关系。没有主管映射或缺少审批人时，申请会停留在待审批状态。系统不会自动放行。
4. 仅在隔离演示库中可执行 [approval-demo.sql](approval-demo.sql) 给张三配置示例账号和关系。使用演示密码登录 demo_manager、demo_director、demo_finance 依次处理张三的 2,500 元报销。6 天请假后两步由 hr_admin 和 demo_hr_lead 处理。生产环境禁止导入演示账号。

## 验证

审批接口仍接收 APPROVED 或 REJECTED。前端依据 `application.approval.canReview` 显示操作，服务端独立校验身份和当前节点。单步通过后单据仍为 PENDING，最后一步才更新为 APPROVED。任一步驳回都结束流程并退还已预占的假期。提交请假时传入 autoApprove=true 会得到 403。

运行 `./mvnw verify` 检查规则边界和完整数据库用例。有 Docker 时会启动一次性 MySQL 8.4 测试库；也可设置 APPROVAL_TEST_JDBC、APPROVAL_TEST_USER 和 APPROVAL_TEST_PASSWORD 指向专用空库 `approval_test`。不要指向业务库或演示库。测试创建表并回滚业务数据。
