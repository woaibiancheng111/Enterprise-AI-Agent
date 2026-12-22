# Enterprise AI Agent

[OA、财务与消息投递演示](docs/delivery.md) · 在项目根目录运行 `pwsh -NoProfile -File scripts/run-bridge-demo.ps1`，使用本机接收端验证重试与去重。


[知识库权限、版本恢复和 HR 档案同步](docs/knowledge-directory.md) · 上传原文及历史保存在 MySQL，定时同步默认关闭。


[会话补全、跨实例确认与工单流转](docs/service-workflows.md) · 多实例需共用 MySQL、登录签名密钥和应用时区。


> [多级审批配置](docs/approval.md) · 上线前请配置直属主管关系和各节点账号。缺少审批人时，申请会停留在待审批状态。


面向员工、HR 和管理员的企业 AI 服务台。员工可以查询制度、查看假期余额、办理请假与报销、提交服务工单。HR 可以代办申请并参与长假审批，管理员负责账号、知识库和系统集成。

AI 助手通过 Agent Gateway 处理自然语言请求。制度问题走只读检索，业务操作由网关校验权限。通过助手发起的请假和报销需要用户确认，网关再复核权限并执行获准的工具。

## 快速开始

### Docker Compose

安装 Docker Desktop 或 Docker Engine 与 Docker Compose v2，准备好 DashScope API Key。在仓库根目录运行以下 PowerShell 命令。

```powershell
if (!(Test-Path .env)) { Copy-Item .env.example .env }
notepad .env
```

填写 `MYSQL_ROOT_PASSWORD`、`MYSQL_PASSWORD`、`JWT_SECRET` 和 `DASHSCOPE_API_KEY`。后端启动时会初始化数据库、加载示例数据并为制度文档建立向量索引。

```powershell
docker compose config --quiet
docker compose up -d --build --wait
docker compose ps
```

打开 <http://localhost/> 登录。Nginx 将 `/api` 转发到后端。可通过 <http://localhost/api/enterprise/health> 检查服务状态，接口文档位于 <http://localhost:8123/api/swagger-ui.html>。

停止服务使用 `docker compose down`。MySQL 数据卷包含上传原文和版本历史，Qdrant 索引和旧版文件目录分别使用独立数据卷。

### 本地开发

准备 JDK 21、Node.js 22 和 npm。先用 `docker compose up -d --wait mysql qdrant` 启动数据服务。直接运行后端时，在终端或 IDE 中设置以下环境变量。

| 后端环境变量 | 本地配置 |
|---|---|
| `DB_USERNAME`、`DB_PASSWORD` | 对应 `.env` 的 `MYSQL_USER` 和 `MYSQL_PASSWORD`，默认用户为 `enterprise` |
| `DB_URL` | 默认使用本机 `3306` 端口的 `enterprise_ai_agent` 库，自定义端口时请同步修改 JDBC 地址 |
| `QDRANT_HOST`、`QDRANT_PORT` | 默认 `localhost` 和 `6334`，端口对应 `QDRANT_GRPC_PORT` |
| `SPRING_AI_DASHSCOPE_API_KEY`、`JWT_SECRET` | 对应 `.env` 的 `DASHSCOPE_API_KEY` 和 `JWT_SECRET` |

在仓库根目录执行 `./mvnw.cmd spring-boot:run`。Linux 和 macOS 使用 `./mvnw spring-boot:run`。在第二个终端启动前端。

```powershell
Set-Location frontend
npm ci
npm run dev
```

访问 <http://localhost:5173/>。Vite 将 `/api` 代理到 `http://localhost:8123`。完整配置见 [application.yml](src/main/resources/application.yml) 和 [docker-compose.yml](docker-compose.yml)。

## 工作台与示例账号

本地初始化账号来自 [data.sql](src/main/resources/data.sql)，演示密码均为 `123456`。所有登录用户均可访问 AI 助手 `/` 和制度查询 `/policy`。

| 账号 | 角色 | 业务范围与入口 |
|---|---|---|
| `zhangsan`、`lisi` | `EMPLOYEE` | 分别绑定张三 `E001` 和李四 `E002`，在 `/people` 查询本人档案、余额和申请，在 `/tickets` 提交服务工单 |
| `hr_admin` | `HR` | 绑定林静 `E036`，可使用个人服务和工单、查询员工目录、代办业务，在 `/approvals` 处理长假考勤节点，在 `/operations` 查看运营指标和 HR 业务域审计 |
| `admin` | `ADMIN` | 在 `/users` 管理账号和角色，在 `/knowledge` 管理知识库，在 `/integrations` 查看 MCP 集成，在 `/operations` 查看脱敏的全局审计 |

## 助手如何处理请求

```mermaid
flowchart LR
    U[用户] -->|JWT + 自然语言请求| G[Agent Gateway]
    G -->|制度咨询| R[混合检索与重排]
    R --> K[知识回答与引用来源]
    G -->|业务请求| P[ToolPolicyService]
    P -->|ALLOW| E[ToolOrchestrationService]
    P -->|DENY| A[审计记录]
    P -->|NEED_CONFIRMATION| C[一次性确认令牌]
    C -->|确认并复核通过| E
    E --> T[EmployeeServiceTools]
    T --> B[(MySQL)]
    E --> A
    C --> A
```

使用 `zhangsan` 登录，在 AI 助手中尝试以下请求。

| 输入 | 预期结果 |
|---|---|
| `请按公司制度说明请假审批流程` | 检索制度文档，命中时返回回答和引用来源 |
| `查一下我的假期余额` | `ALLOW`，查询张三的可用余额 |
| `帮我查询李四的假期余额` | `DENY`，执行状态为 `NOT_EXECUTED` |
| `我想申请交通费报销 80 元` | `NEED_CONFIRMATION`，可在卡片中确认或取消 |
| `我明天请 1 天年假` | 确认后检查日期、天数、假种和余额，符合条件时创建待审批申请 |

`decision` 表示策略结论，`executionStatus` 表示执行进度。收到 `PENDING_CONFIRMATION` 时，客户端用同一个 `chatId` 和返回的 `confirmationToken` 确认或取消。令牌绑定用户和会话，10 分钟内可用一次，保存在共享 MySQL 中。确认时会复核权限、工具名和目标员工。取消后状态为 `CANCELLED`，执行结束后状态为 `SUCCEEDED` 或 `FAILED`。可通过 `traceId` 关联策略决策、确认和工具调用记录。

## 申请、工单与知识库

- 在个人服务页直接提交表单，或在助手中确认申请，两种入口共用员工业务服务。请假按包含首尾日期的自然日计算。事假免扣余额，其他假种在提交时预占余额，驳回后退还。审批仅处理 `PENDING` 状态的申请。
- 服务工单先生成草稿，用户补齐 `missingFields`，核对 `READY_TO_SUBMIT` 草稿后点击提交。`ticketId` 是幂等键，重复提交同一编号只保留一张工单。
- 制度问答使用查询改写、Qdrant 向量检索、BM25 关键词检索、RRF 融合和可选重排。内置制度位于 [documents](src/main/resources/documents/)，旧版 Markdown 目录默认为 `data/documents/`。管理员可上传、删除 Markdown 文档或重建索引。
- MCP 注册时间和知识库查询工具。网关策略与业务工具分别校验访问范围，工具决策和执行记录写入 MySQL。

## 关键 API

登录后在受保护的请求中携带 `Authorization: Bearer <token>`。下表路径包含 `/api` 上下文。

| 方法 | 路径 | 用途 |
|---|---|---|
| `POST` | `/api/auth/login` | 使用账号密码登录并获取 JWT |
| `GET` | `/api/auth/me` | 读取当前用户和权限 |
| `GET` | `/api/gateway/policies` | 查询工具策略 |
| `POST` | `/api/gateway/tool-chat` | 发送 `message` 和 `chatId`，返回知识回答或工具决策 |
| `POST` | `/api/gateway/tool-chat/confirm`、`/api/gateway/tool-chat/cancel` | 确认或取消待处理请求 |
| `GET` | `/api/rag/search` | 按 `query` 检索文档，返回命中片段和检索策略 |
| `POST` | `/api/rag/chat/stream` | 流式制度问答，按 SSE 返回来源和回答片段 |
| `GET` | `/api/employees/me/overview`、`/api/employees/{employeeId}/overview` | 查询员工档案、余额和申请 |
| `GET` | `/api/employees` | HR 按关键词和部门查询员工目录 |
| `POST` | `/api/workflow/leave`、`/api/workflow/reimbursement` | 提交请假或报销表单 |
| `GET` | `/api/workflow/applications` | 按审批权限筛选申请 |
| `POST` | `/api/workflow/{type}/{applicationId}/review` | 当前节点审批人处理，`type` 为 `leave` 或 `reimbursement` |
| `POST` | `/api/tickets/draft`、`/api/tickets` | 生成服务工单草稿、提交工单 |
| `GET` | `/api/enterprise/metrics?days=7` | HR 查询运营指标 |
| `GET` | `/api/audit/tool-calls` | 按角色和业务域查询审计记录 |
| `GET`、`PATCH` | `/api/admin/users`、`/api/admin/users/{userId}/access` | 查询账号、更新角色或启用状态 |
| `GET`、`POST`、`DELETE` | `/api/knowledge/**` | 管理文档和知识索引 |
| `GET` | `/api/mcp/status`、`/api/mcp/tools` | 查询 MCP 状态与工具目录 |

## 技术栈与源码

后端使用 Java 21、Spring Boot 3.5、Spring AI Alibaba、Spring AI MCP、MyBatis-Plus、MySQL 和 Qdrant。前端使用 Vue 3、TypeScript、Vite、Vue Router 和 Axios。

| 目录 | 内容 |
|---|---|
| [frontend/src](frontend/src/) | 工作台页面、路由、业务组件、API 和流式事件解析 |
| [gateway](src/main/java/com/shixi/gateway/) | 意图分类、目标员工解析、工具策略和确认流程 |
| [tool](src/main/java/com/shixi/tool/) | 业务参数解析、工具编排和执行 |
| [business](src/main/java/com/shixi/business/) | 员工、审批、工单和审计持久化 |
| [rag](src/main/java/com/shixi/rag/) | 文档索引、混合检索、重排和回答生成 |
| [mcp](src/main/java/com/shixi/mcp/) | MCP 服务与工具注册 |
| [observability](src/main/java/com/shixi/observability/) | 运营指标接口与统计 |

详细数据流和模块说明见 [架构文档](docs/architecture.md)。

## 开发验证

```powershell
./mvnw.cmd test
Push-Location frontend
npm ci
npm run build
Pop-Location
```

## License

MIT，见 [LICENSE](LICENSE)。
