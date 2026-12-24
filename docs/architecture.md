# 企业服务台架构

[OA、财务与消息投递演示](delivery.md) · 在项目根目录运行 `pwsh -NoProfile -File scripts/run-bridge-demo.ps1`，使用本机接收端验证重试与去重。

[知识库权限、版本恢复和 HR 档案同步](knowledge-directory.md) · 上传原文及历史保存在 MySQL，定时同步默认关闭。

[会话补全、跨实例确认与工单流转](service-workflows.md) · 多实例需共用 MySQL、登录签名密钥和应用时区。

[审批规则与组织关系](approval.md) · 新请假由直属主管、HR 考勤专员依次审批。报销由主管和财务审批，超过 2,000 元需在财务之前加签部门总监。系统管理员没有审批权限。


Vue 3 工作台通过 `/api` 访问 Spring Boot。AI 助手按意图分流，制度查询直接进入只读问答，业务表单和工单各有提交接口。通过助手或表单提交的申请都由同一套业务服务处理。项目入口见 [README](../README.md)，环境配置与启动步骤见 [部署指南](deployment.md)。

```mermaid
flowchart TD
    UI[Vue 3 工作台] --> API[Spring MVC 与 JWT 身份校验]
    API -->|AI 助手| GW[Agent Gateway]
    GW -->|制度咨询| RAG[EnhancedRagService]
    API -->|制度查询| RAG
    RAG --> Search[BM25 关键词检索]
    RAG -->|完整模式| Vector[Qdrant 向量检索]
    Vector --> Rank[融合与重排]
    Search --> Rank
    Rank -->|演示模式| Quote[返回制度原文]
    Rank -->|完整模式| Model[ChatClient 生成回答]
    GW -->|业务请求| Policy{员工范围与工具策略}
    Policy -->|拒绝| Stop[返回原因]
    Policy -->|允许查询| Tool[工具编排]
    Policy -->|请假或报销| Pending[等待用户确认]
    Pending -->|确认并复核通过| Tool
    Tool -->|员工业务| Biz[EmployeeBusinessService]
    API -->|表单与审批| Biz
    API -->|工单提交| Ticket[ServiceTicketService]
    Biz --> Guard[锁定员工并查请假重叠，或按报销要素判重]
    Guard --> DB[(MySQL)]
    Ticket --> DB
    GW -.-> Audit[ToolAuditService]
    Tool -.-> Audit
    Audit --> DB
    DB --> Metrics[运营指标聚合]
    DB --> Outbox[投递任务读取事件表]
    Outbox -. 按需启用 .-> Receivers[OA、财务与消息接收端]
    HR[HR 目录或手动批次] --> Sync[档案同步与对账]
    Sync --> DB
```

## 工作台与权限

前端采用 Sage 配色并统一使用语义化 CSS 变量，`KnowledgeAnswerCard.vue` 使用单根节点承载流式输出与过渡样式。`AgentWorkbench.vue` 区分制度问答和操作回执，`GatewayDecisionCard.vue` 展示待确认内容、用途与执行状态。切换工作区时保留助手页，刷新浏览器会清空页面内消息。Vitest 和 Testing Library 通过用户能看到的按钮、提示、路由与接口结果验证这些行为。

`WorkspaceLayout.vue` 提供导航，`views` 下的各工作区复用 `components` 中的表单、申请记录和结果卡片。Vue Router 按登录用户的权限控制页面入口，`enterpriseApi.ts` 封装业务请求与流式事件解析。[路由表](../frontend/src/router/index.ts) · [前端接口](../frontend/src/services/enterpriseApi.ts)

`POST /api/auth/login` 返回 JWT。后续受保护的请求携带 Bearer 令牌，`JwtAuthenticationInterceptor` 校验令牌和账号状态，将身份写入 `CurrentUserContext`；同时放行 `DispatcherType.ERROR`，避免公开端点（如 OpenAPI 文档）的异常处理被误转为 401。控制器和员工工具按当前用户的权限及员工范围校验请求。[权限定义](../src/main/java/com/shixi/security/CurrentUser.java)

| 角色 | 工作台权限 |
| --- | --- |
| `EMPLOYEE` | 在 `/people` 查看本人档案、余额和申请记录，提交本人申请，在 `/tickets` 办理工单 |
| `MANAGER` | 员工自助服务，审批直属员工的请假与报销 |
| `DIRECTOR` | 员工自助服务，加签本部门超过 2,000 元的报销 |
| `FINANCE` | 员工自助服务，报销终审 |
| `HR` | 员工自助服务、员工目录、跨员工代办、所有新请假的考勤终审、工单处理、业务审计和运营指标 |
| `HR_LEAD` | 员工自助服务，可处理历史单据中已保存的 HR 负责人节点。新请假由 HR 终审 |
| `ADMIN` | 在 `/users` 管理账号和角色，在 `/knowledge` 管理知识库，在 `/integrations` 查看 MCP，在 `/operations` 查看脱敏的全局审计 |

各角色都可使用 `/` 的 AI 助手和 `/policy` 的制度查询。HR 可跨员工代办，审批按节点授权，系统管理由 ADMIN 负责。

## 助手网关与一次性确认

`POST /api/gateway/tool-chat` 接收 `message` 和 `chatId`。`AgentGatewayService` 为每次新请求生成 `traceId`，再由 `ToolIntentClassifier` 判断意图。[网关实现](../src/main/java/com/shixi/gateway/AgentGatewayService.java)

- “年假怎么申请”进入只读 RAG，响应类型为 `KNOWLEDGE`，正文和引用随同一份响应返回。
- “我还有几天年假”由 `EmployeeTargetResolver` 解析员工，`ToolPolicyService` 校验访问范围后放行。按单号查进度时，员工工具读取申请后校验归属。
- “我想申请交通费报销 80 元”会先追问用途。在同一会话补充“12月交通费”后触发 `NEED_CONFIRMATION`，确认卡会显示用途。网关将请假和报销都列为高风险写入，返回 `PENDING_CONFIRMATION`、`confirmationToken` 和 `expiresAt`。
- 网关拒绝未注册的操作、目标不明确的员工请求和越权访问。遇到人工服务诉求时，网关提示用户前往服务工单页。

`AgentWorkbench.vue` 在页面内保存消息，新建对话时生成新的 `chatId`。网关用它关联草稿与确认，省略时取 `default-user`。只有显式会话号支持逐项补齐。MySQL 按用户和会话保留尚未补齐的字段，10 分钟无有效补充即过期。刷新页面后不会自动恢复聊天卡片。模型只接收本次问题和检索片段，服务端不将对话历史写入会话文件。

网关先用 `ToolArgumentParser` 解析日期、天数、假种、费用类型、金额和报销说明。资料不足时返回 `NOT_EXECUTED` 和补充提示。可执行的申请生成不可变草稿，预览与最终提交共用这一份数据，即使用户跨午夜确认也会沿用预览上的绝对日期。

待确认请求保存在 MySQL 中，绑定 `userId` 和 `chatId`，有效期 **10 分钟**。默认每个用户最多 20 条，全库最多 1,000 条。创建时只统计未过期的请求，每 60 秒还会执行一次后台清理。达到上限时返回 HTTP 429，原有请求仍可正常确认或取消。重启后仍可使用原令牌和会话号。[令牌实现](../src/main/java/com/shixi/gateway/ToolConfirmationService.java)

1. 前端向 `POST /api/gateway/tool-chat/confirm` 或 `POST /api/gateway/tool-chat/cancel` 发送令牌和原 `chatId`。确认和取消都会原子地消费令牌，并发请求中只有一次能成功取出待办。
2. 取消返回 `CANCELLED`。确认时，网关用原始消息重新核对权限、工具名和目标员工，复核通过后沿用原 `traceId` 执行。
3. `ToolOrchestrationService` 只调度获准的工具。执行时再次检查实际可用余额，余额不足时返回 `FAILED`。申请成功后进入审批流程。请假固定为主管初审和 HR 终审，报销按金额分级。

## 制度查询与知识库

| 接口 | 返回内容 |
| --- | --- |
| `GET /api/rag/documents` | 列出当前身份可检索的文件名，助手据此提供制度入口 |
| `GET /api/rag/search` | 按 `query` 检索，返回命中片段、改写结果、检索策略和耗时 |
| `POST /api/rag/chat/stream` | 按 `message` 生成 SSE 流，先发 `sources`，再用 `chunk` 发送正文，以 `done` 结束。生成过程中出错则以 `error` 结束 |

演示模式通过 `demo` 配置关闭 DashScope 与 Qdrant 自动配置，使用中文二元词 BM25 和问题原文覆盖率重排，直接返回最高排名的条款。上传、删除与重建操作会使词频索引快照失效，下一次查询按当前文件重新生成。全局语料统计和分块词频在同一份快照中发布，查询可以在快照更新时继续使用原有数据。

完整模式下，`EnhancedRagService` 按配置改写问题并识别意图。`HybridSearchService` 用倒数排名融合算法（RRF）合并 Qdrant 向量结果与 BM25 关键词结果，随后按配置重排。`topK` 省略或为非正数时使用配置值，默认 5，最多 20。[检索与生成](../src/main/java/com/shixi/rag/service/EnhancedRagService.java)

[重排服务](../src/main/java/com/shixi/rag/service/RerankService.java) 按原始问题的不同词项覆盖率（65%）和召回分（35%）计算排名，再用最高分归一化。页面上的相对相关度只用于比较本次命中的片段，不能用作答案正确率。

助手同步回答和制度页流式回答都用同一次检索的片段生成正文和引用。未命中时，服务直接提示知识库依据不足。

`KnowledgeDocumentLoader` 按可见范围读取 MySQL 当前版本与旧目录 `data/documents`。演示模式额外读取 `documents/*.md`。向量命中须匹配当前语料中的分块 ID。管理员通过 `/api/knowledge` 上传、删除或重载文档时，`KnowledgeIndexService` 更新向量索引，BM25 按权限和数据库版本刷新倒排索引。

## 申请、审批与余额结算

一次性令牌限制同一张确认卡的消费次数。两张不同的卡片、助手与表单各提交一次时，`EmployeeBusinessService` 会按业务内容再次检查。

- 请假先锁定员工行，再用 `FOR UPDATE` 查询待审或已通过的区间。只要旧开始日不晚于新结束日，且旧结束日不早于新开始日，两段日期就有交集。即使换假种也会返回已有单号。通过这一步后再占用申请身份、预占余额并写单。
- 报销按员工、费用类型、金额和说明检查待审单。没有发票号的已通过记录也会挡住同一笔费用。同一员工的发票号在待审和通过期间不能复用。驳回后允许重提。
- `application_identity_locks` 和申请表的唯一索引处理并发写入。迁移时，历史重复数据可能导致跳过某个唯一索引，服务层仍会检查。详情见[申请去重规则](service-workflows.md#同一业务申请如何判重)与[并发测试](../src/test/java/com/shixi/business/service/ApplicationIdentityMysqlTest.java)。

`/people` 通过 `/api/employees` 下的接口读取员工概览。用户明确提交表单后，前端直接调用 `POST /api/workflow/leave` 或 `POST /api/workflow/reimbursement`。`WorkflowController` 校验员工范围后调用 `EmployeeBusinessService`，与网关工具共用业务事务逻辑。[工作流接口](../src/main/java/com/shixi/controller/WorkflowController.java)

申请初始状态为 `PENDING`。提交请假时传入 `autoApprove=true` 会返回 HTTP 403。审批人通过 `GET /api/workflow/applications` 筛选申请，再调用 `POST /api/workflow/{type}/{applicationId}/review` 审批。`type` 取 `leave` 或 `reimbursement`。服务端校验当前节点、审批角色和组织关系。中间节点通过后申请仍为 `PENDING`，末节点通过才变为 `APPROVED`。任一节点驳回都结束流程并退还已预占的假期。详见[审批规则](approval.md)。

请假单使用 `L` 前缀，报销单使用 `R` 前缀。进度查询支持 4 位数字和 12 位十六进制字符两种后缀。请假审批根据 `balance_reserved` 处理余额。[预占判断](../src/main/java/com/shixi/business/entity/LeaveApplicationEntity.java) · [审批事务](../src/main/java/com/shixi/business/service/EmployeeBusinessService.java)

| 请假单 | 提交或读取时 | 通过时 | 驳回时 |
| --- | --- | --- | --- |
| 事假 `PERSONAL` | 免预占 | 余额不变 | 余额不变 |
| 其他新申请 | 在同一事务内原子预占天数并写入申请 | 保留预占 | 退还已占天数 |
| 其他历史申请 | 优先读取 `balance_reserved`，为空时按编号和状态推断 | 仅对尚未预占的申请补扣 | 仅退还已预占的天数 |

历史记录的 `balance_reserved` 为空时，只有非事假、状态非 `REJECTED` 且编号匹配 `L[0-9A-F]{12}` 的记录才视为已预占。四位数字单号按未预占处理。审批时余额操作失败会回滚状态更新。

## 服务工单

1. `/tickets` 调用 `POST /api/tickets/draft` 起草。`ServiceTicketDraftService` 从当前用户获取申请人，完整模式使用模型抽取字段，按规则确定受理组和响应时限。演示模式或模型抽取失败时，规则生成草稿并将必填项列为待补充信息。
2. 用户在 `ServiceTicketCard.vue` 补齐 `missingFields`，核对 `READY_TO_SUBMIT` 草稿后点击提交。此时前端才调用 `POST /api/tickets`。
3. 服务端检查员工范围、缺失字段、状态和编号，将工单以 `SUBMITTED` 状态写入 `service_tickets` 并记录审计。`ticketId` 是幂等键，重复提交同一编号只保留一张工单。[工单提交](../src/main/java/com/shixi/business/service/ServiceTicketService.java)
4. HR 接单、转派并反馈处理结果，申请人可以退回、确认关闭和评分。事件记录在 `ticket_events`，详见[工单状态与催办](service-workflows.md)。

## 企业系统对接

HR 通过预览导入或专用目录轮询同步员工档案和直属关系。批次带版本和对账回执，登录账号、角色与余额独立维护。详见[档案同步](knowledge-directory.md)。

配置接收端后，业务事务把待投递事件写入 `delivery_outbox`。后台任务按通道发送，接收端按事件编号去重。管理员可在系统集成页查看状态并重试失败事件。财务签收仅表示收到审批结果。详见[协议与验收](delivery.md)。

## MCP、审计与运营指标

Spring AI 1.0.9 在创建 DashScope 聊天模型时收集 `ToolCallbackProvider`。MCP 注册的 `KnowledgeBaseTools` 又依赖使用聊天模型的 `EnhancedRagService`。后者在构造参数上使用 `@Lazy`，把工具对该服务的访问推迟到调用时。[McpChatContextTest](../src/test/java/com/shixi/mcp/McpChatContextTest.java) 禁用循环依赖，加载实际的自动配置并调用检索工具，运行时无需外部密钥。依赖上已移除未使用的 `dashscope-sdk-java` 与 `spring-ai-starter-mcp-client`，`victools` JSON Schema 组件统一由 `spring-ai-bom:1.0.9` 管理在 `4.37.0`。

接口文档基于 Spring Boot `3.5.11` 与 `knife4j-openapi3-jakarta-spring-boot-starter:5.0.0`（托管 SpringDoc `2.10.2`），并显式对齐 `swagger-annotations-jakarta:2.2.56`。公开入口为 `/api/doc.html` 与 `/api/v3/api-docs`（含 `/default` 与 `/swagger-config`）。

`McpToolConfig` 只注册 `TimeTools` 和 `KnowledgeBaseTools`。系统集成页读取 `GET /api/mcp/status` 与 `GET /api/mcp/tools`。`POST /api/mcp/call` 按名称调用只读工具，明确拒绝 `applyLeave` 和 `applyReimbursement`。Spring AI MCP 协议端点为 `/api/sse` 和 `/api/mcp/message`。[工具注册](../src/main/java/com/shixi/mcp/McpToolConfig.java)

`ToolAuditService` 将网关决策、确认结果和业务调用写入 MySQL 的 `tool_call_logs`。同一次网关请求的多条记录可按 `traceId` 串联，表单和工单直接提交时该字段可为空。[数据库表结构](../src/main/resources/schema.sql)

- `GET /api/audit/tool-calls` 供 HR 查看 `agent-gateway`、`employee-service` 和 `workflow` 三个域，默认查询网关域。ADMIN 可查询所有域，涉及员工的记录会隐藏目标身份、输入和结果摘要。[审计视图](../src/main/java/com/shixi/controller/AuditController.java)
- `GET /api/audit/trace?traceId=…` 按完整 Trace ID 查询跨域时间线。后端先按角色限制可见域，按 `created_at`、`id` 升序排列，复用列表页脱敏逻辑。HR 和管理员可从助手回执或审计列表进入 `/operations?traceId=…`。直接提交的表单和工单按业务域查看。
- `GET /api/enterprise/metrics` 仅供 HR 使用，默认统计近 7 天。工具调用量、成功率和排名只计 `event_type = 'TOOL_INVOCATION'` 的记录及 `event_type IS NULL` 的历史记录，避免把网关决策重复计入。工单按提交时间统计，缺失时取创建时间。请假和报销按申请日期统计。[指标口径](../src/main/java/com/shixi/observability/service/OperationsMetricsService.java)

[指标查询](../src/main/java/com/shixi/observability/mapper/OperationsMetricsMapper.java)在 MySQL 中按工具名或状态分组，时间戳以起始日零点至结束日次日零点的左闭右开区间过滤，申请按自然日统计。请假和报销的状态计数在服务端合并。排名只展示前十个工具，调用总数覆盖所有工具。
