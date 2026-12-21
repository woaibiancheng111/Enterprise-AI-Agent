# 会话、确认与工单

## 部署

运行 [schema.sql](../src/main/resources/schema.sql) 创建 confirmation_guard、pending_confirmations、application_conversations 和 ticket_events。启用 Spring SQL 初始化时自动执行。多个实例应使用同一个 MySQL 主库、JWT 密钥和应用时区。建议统一为 Asia/Shanghai。旧版本进程内的确认无法迁移，升级前应先处理已有待办。

## 确认与补充字段

在综合办理页依次输入“我要请假”“明天”“两天”“改成三天”“年假”。开始日期、天数和假种齐全后生成预览。也可先说“我要报销交通费”，再补“80 元”。待补齐期间可单独纠正日期、天数、假种或费用类别。输入“取消草稿”会清除未补齐的申请。已经生成确认卡片后，修改需先在卡片取消，再重新申请。

- 每个登录用户和显式 chatId 保留一份未补齐的申请，10 分钟无有效补充即过期。default-user 不合并上下文。只接受限定格式的字段回复，其他问题仍独立路由。
- 确认预览冻结申请数据。令牌绑定用户和会话，10 分钟内可确认或取消一次。默认每用户 20 条，全库 1,000 条，达到上限返回 429。数据库行锁保护容量检查与令牌消费，确认时重新校验权限和目标，提交异常时事务回滚。
- 客户端跨实例重试需保留原 chatId 和 confirmationToken。服务端重启不会丢失有效令牌。浏览器刷新后不会自动恢复历史卡片。上述幂等性按令牌生效，两次独立申请会生成两个令牌。

## 工单

员工在服务工单页查看自己的记录，HR 查看服务台队列。受理组是路由标签。HR 统一接单，实际接单人才能转派或反馈结果。本人不能受理自己的工单。员工可升级、退回重新处理、确认关闭和评分一次。站内页面每 30 秒刷新当前页，详情记录操作人、时间和说明。

- GET /api/tickets?page=0 每页 20 条，返回每单允许的 actions、revision 和历史事件。
- POST /api/tickets/{id}/events 传入 action、revision 以及按需填写的 note、group、rating。版本冲突返回 409。服务端重新校验身份、工单状态和操作权限。
- 首次响应从提交时计，P0 和 P1 分别为 2、4 小时，P2 和 P3 为 1、2 个工作日。工作日跳过周六、周日，尚未接入节假日与调休表。默认每分钟检查超时，首次接单前最多记录一次催办。转派不重置首次响应。没有站外推送。

## 回归验证

使用独立空 MySQL 库，按 [审批测试说明](approval.md) 配置 APPROVAL_TEST_JDBC、APPROVAL_TEST_USER 和 APPROVAL_TEST_PASSWORD 后运行 mvn test。未设置数据库地址时跳过真实数据库用例。SharedConfirmationTest 验证独立连接竞争，TicketWorkflowTest 验证处理链和权限，GatewayBusinessFlowTest 验证字段补全及预览。
