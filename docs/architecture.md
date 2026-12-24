# 企业服务台当前架构

[OA、财务与消息投递演示](delivery.md) · 在项目根目录运行 `pwsh -NoProfile -File scripts/run-bridge-demo.ps1`，使用本机接收端验证重试与去重。


[知识库权限、版本恢复和 HR 档案同步](knowledge-directory.md) · 上传原文及历史保存在 MySQL，定时同步默认关闭。


[会话补全、跨实例确认与工单流转](service-workflows.md) · 多实例需共用 MySQL、登录签名密钥和应用时区。


[审批规则与组织关系](approval.md) · 直属主管、部门总监、HR 考勤专员、HR 负责人和财务按节点处理申请。系统管理员没有审批权限。


本文只描述当前工作树中的本地实现。项目概览见 [README.md](../README.md)，部署入口见 [deployment.md](../deployment.md)。当前工作树未提供 `deployment.md` 文件，链接保留为部署文档的相对入口。

## 总体数据流

```mermaid
flowchart LR
    UI["Vue 3 工作台"] --> Router["Vue Router\n角色守卫"]
    Router --> Api["Axios /api\nJWT"]
    Api --> Enterprise["EnterpriseController"]
    Api --> RagController["EnhancedRagController"]
    Api --> McpController["McpController"]

    Enterprise --> Team["DigitalTeamService\n综合办理"]
    Team -->|制度问答| Rag["EnhancedRagService"]
    Team -->|查询或办理| Orchestrator["ToolOrchestrationService"]
    Team -->|工单草稿| Report["EnterpriseApp.doChatWithReport"]

    Rag --> Search["QueryRewriter\nHybridSearchService\nRerankService"]
    Search --> Qdrant["Qdrant 向量库"]
    Search --> Docs["classpath 文档\n上传 Markdown"]
    Rag --> Chat["共享 ChatClient\n文件会话记忆"]

    Orchestrator --> Tools["MCP 本地工具"]
    McpController --> Bridge["McpIntegrationService"]
    Bridge --> Tools
    Tools --> Business["EmployeeBusinessService"]
    Report -->|用户确认后| Ticket["ServiceTicketService"]
    Business --> MySQL["MySQL + MyBatis"]
    Ticket --> MySQL
```

## 前端工作台与角色

路由定义在 [`frontend/src/router/index.ts`](../frontend/src/router/index.ts)，页面由 [`WorkspaceLayout.vue`](../frontend/src/views/WorkspaceLayout.vue) 提供导航和工作区外壳。未登录用户先进入 `/login`，登录后由路由守卫按角色限制管理页面。

- `EMPLOYEE` 可以使用 AI 助手、制度查询和个人服务。个人服务只读取本人档案、余额和申请记录，并可提交本人请假或报销。
- `HR` 可以使用员工服务，按员工目录查看档案、余额和记录并代办申请，还可以进入申请审批和运营审计。
- `ADMIN` 管理账号、知识库和系统集成。
- `/` 是综合办理，`/policy` 是制度查询，`/people` 是个人服务或员工服务，`/approvals`、`/operations`、`/knowledge`、`/integrations` 分别对应审批、审计、知识库和 MCP 管理。

前端 API 集中在 [`frontend/src/services/enterpriseApi.ts`](../frontend/src/services/enterpriseApi.ts)。请求使用 `/api` 前缀和 Bearer JWT。每个浏览器对话生成一个 chatId，后端 [`ConversationIdResolver`](../src/main/java/com/shixi/security/ConversationIdResolver.java) 会将其绑定到当前用户，避免不同用户共享会话记忆。

## Java 入口与实际路径

### 综合办理

`POST /api/enterprise/team-chat` 进入 [`DigitalTeamService`](../src/main/java/com/shixi/agent/DigitalTeamService.java)。它先识别情绪和意图，再按以下顺序分流。

1. 人工介入、投诉建议或服务工单请求进入 `EnterpriseApp.doChatWithReport`，只生成工单草稿。
2. 余额、申请状态、员工信息和明确的时间请求进入 [`ToolOrchestrationService`](../src/main/java/com/shixi/agent/ToolOrchestrationService.java)，优先使用本地工具。
3. 其他问题进入 `EnhancedRagService.search`，随后使用同一个检索结果生成答复和 citations。

制度问题中的“需要哪些材料”“如何走流程”等咨询会留在只读 RAG 路径。明确且参数齐全的请假、报销指令会调用 `applyLeave` 或 `applyReimbursement`，创建 `PENDING` 待审批申请。`EnterpriseApp` 给模型兜底的工具列表会排除这两个写入工具，确定性编排仍保留显式办理能力。

### 制度问答与流式输出

`/policy` 调用 `/api/enterprise/rag-chat/stream`。控制器将流包装为 `chunk` 事件并以 `done` 事件结束。[`EnhancedRagService`](../src/main/java/com/shixi/rag/service/EnhancedRagService.java) 在同步和流式路径中都只检索一次，并在正文末尾追加统一的参考来源块。前端把 `---\n【参考来源】` 之后的内容折叠到参考来源区域。

直接 RAG API 由 [`EnhancedRagController`](../src/main/java/com/shixi/controller/EnhancedRagController.java) 提供。`topK` 为非正数时使用 `rag.hybrid-search.final-top-k`，当前配置值为 5。

### 工单确认

综合办理返回的 `ticket` 字段与 `/api/enterprise/ticket` 草稿结构相同，字段包括 `requiredFields`、`missingFields`、`priority` 和 `status`。[`ServiceTicketCard.vue`](../frontend/src/components/ServiceTicketCard.vue) 会在同一张卡片中补齐所有 `missingFields`，补齐后把详情并入 description，将状态改为 `READY_TO_SUBMIT`。

只有用户点击“提交服务请求”后，前端才调用 `/api/tickets`。[`ServiceTicketService`](../src/main/java/com/shixi/business/service/ServiceTicketService.java) 校验缺失字段和状态，再写入 `service_tickets`，ticketId 同时作为幂等键。工单草稿生成本身不写业务库。

### 业务表单与审批

`/people` 的表单直接调用 `/api/workflow/leave` 或 `/api/workflow/reimbursement`。`EmployeeBusinessService` 写入请假或报销表并记录工具审计。各节点审批人在 `/approvals` 调用审批接口，审批更新使用待审批状态条件，避免重复审批。员工目录、个人概览和运营审计分别由 `EmployeeController`、`OperationsMetricsController` 和 `AuditController` 提供。

## RAG、文档与会话存储

- [`EnterpriseChatConfig`](../src/main/java/com/shixi/rag/EnterpriseChatConfig.java) 创建共享 `ChatClient`，挂载敏感词拦截、日志和文件会话记忆。记忆由 `FileBasedChatMemory` 以 Kryo 文件保存到 `data/chat-memory`。
- [`EnhancedRagService`](../src/main/java/com/shixi/rag/service/EnhancedRagService.java) 执行一次查询改写、意图识别、混合检索、可选重排和最终 topK 截断。混合检索由 [`HybridSearchService`](../src/main/java/com/shixi/rag/service/HybridSearchService.java) 合并 Qdrant 向量结果和动态 BM25 结果。
- [`KnowledgeDocumentLoader`](../src/main/java/com/shixi/rag/KnowledgeDocumentLoader.java) 按可见范围加载 MySQL 当前版本、旧目录与启用的内置文档。KnowledgeIndexService 负责向量更新，BM25 按可见范围和数据库版本刷新倒排索引。
- 管理员通过 `/api/knowledge` 上传、删除或重建知识库。当前只接受 Markdown，单文件大小由本地 multipart 配置限制为 10 MB。

## MCP 注册与工具边界

[`McpServerConfig`](../src/main/java/com/shixi/mcp/config/McpServerConfig.java) 将 [`TimeTools`](../src/main/java/com/shixi/mcp/TimeTools.java)、[`EmployeeServiceTools`](../src/main/java/com/shixi/mcp/EmployeeServiceTools.java) 和 [`KnowledgeBaseTools`](../src/main/java/com/shixi/mcp/KnowledgeBaseTools.java) 注册为 `enterpriseMcpTools`。Spring AI MCP Server 使用同步模式，并按 `application.yml` 提供 `/api/sse` 与 `/api/mcp/message` 协议端点。

前端系统集成页读取 `/api/mcp/status` 和 `/api/mcp/tools`。`/api/mcp/chat` 由 `McpIntegrationService` 调用同一套确定性编排，`/api/mcp/call` 可以按工具名直接调用注册表中的工具。注册表包含查询和写入工具，因此直接调用 `applyLeave` 或 `applyReimbursement` 仍然是写入路径，权限和审计由业务工具及服务层处理。

## 数据表与余额预占兼容

业务数据落在 MySQL，表结构见 [`schema.sql`](../src/main/resources/schema.sql)。主要表为 `employees`、`employee_users`、`leave_balances`、`leave_applications`、`reimbursement_applications`、`service_tickets` 和 `tool_call_logs`。MyBatis Plus Mapper 负责读写，工具调用和审批动作写入 `tool_call_logs`。

请假提交时先锁定该员工档案行，再检查待审批或已通过请假是否日期重叠；除 `PERSONAL` 外的假期类型随后占用申请身份锁并在 `leave_balances` 中原子预占天数，再插入 `leave_applications`。同一员工的请假按整天计算，日期重叠即视为同一占用，假种不同也不能再提交。同一员工、类型、金额和说明的报销在待审批期间只能有一张；未填发票号时，已通过后仍占用这一身份。助手提交的报销说明取自员工用途，确认预览会显示该说明。冲突时返回已有申请编号。申请通过时保留预占，驳回时释放余额和身份锁，并将 `balance_reserved` 更新为 `false`。该字段允许为空。读取旧数据时，实体会对非 `PERSONAL`、非 `REJECTED` 且编号符合 `L` 加 12 位十六进制字符的记录推断为已预占。旧的 4 位数字编号不满足这一推断，迁移数据应以实际字段为准。

数据库、Qdrant、JWT 和知识库目录等连接位置由当前本地配置及环境注入。本文不复制具体凭据或外部网关信息。
