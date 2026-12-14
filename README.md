# Enterprise AI Agent

面向员工、HR 和管理员的企业 AI 服务台，基于 Spring Boot、Spring AI Alibaba、Vue 3 和 MCP 构建。系统提供制度问答、请假与报销、审批跟进、服务台工单、员工数据查询和运营审计能力。

当前版本为 **0.0.1-SNAPSHOT**。

## 快速开始

### Docker Compose（推荐）

前置条件是 Docker Desktop 和 Docker Compose v2。进入仓库根目录，在 PowerShell 中执行：

```powershell
Copy-Item -LiteralPath .env.example -Destination .env
notepad .env
```

在 `.env` 中填写以下值：

```dotenv
MYSQL_ROOT_PASSWORD=填写 MySQL root 密码
MYSQL_PASSWORD=填写业务数据库密码
JWT_SECRET=填写足够长的随机签名密钥
DASHSCOPE_API_KEY=填写阿里云 DashScope API Key
```

启动全部服务：

```powershell
docker compose up -d --build --wait
```

浏览器访问 <http://localhost/>。前端由 Nginx 提供，默认把 `/api` 转发到后端。后端地址为 <http://localhost:8123>，健康检查地址为 <http://localhost:8123/api/enterprise/health>，接口文档地址为 <http://localhost:8123/api/swagger-ui.html>。

停止容器可以执行：

```powershell
docker compose down
```

MySQL、Qdrant、知识库上传文件和会话记忆使用 Compose 数据卷持久化。`.env` 已被 Git 忽略，请不要提交它。

### 本地开发（PowerShell）

本地开发需要 JDK 21、Node.js 18 及以上、npm 9 及以上。MySQL 8.x 和 Qdrant 1.9 及以上可以使用 Compose 只启动依赖服务：

```powershell
docker compose up -d mysql qdrant
```

下面的命令从仓库根 `.env` 读取本地开发所需的值，不需要把密钥直接写进命令行：

```powershell
function Read-DotEnvValue {
    param([string]$Name)
    $line = Get-Content -LiteralPath .env | Where-Object { $_ -match "^\s*$Name=" } | Select-Object -First 1
    if (-not $line) { throw "缺少 .env 配置：$Name" }
    return ($line -split "=", 2)[1].Trim()
}

$env:SPRING_PROFILES_ACTIVE = "local"
$env:DB_URL = "jdbc:mysql://localhost:3306/enterprise_ai_agent?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"
$env:DB_USERNAME = "enterprise"
$env:DB_PASSWORD = Read-DotEnvValue "MYSQL_PASSWORD"
$env:JWT_SECRET = Read-DotEnvValue "JWT_SECRET"
$env:SPRING_AI_DASHSCOPE_API_KEY = Read-DotEnvValue "DASHSCOPE_API_KEY"
$env:QDRANT_HOST = "localhost"
$env:QDRANT_PORT = "6334"

.\mvnw.cmd spring-boot:run
```

后端启动后，在另一个 PowerShell 窗口启动前端：

```powershell
Set-Location frontend
npm ci
npm run dev
```

本地前端地址为 <http://localhost:5173/>。Vite 已将 `/api` 代理到 `http://localhost:8123`。如果后端或依赖服务使用了不同地址，可通过 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`QDRANT_HOST`、`QDRANT_PORT` 和 `VITE_API_BASE_PATH` 覆盖默认值。

应用启动时会执行 `schema.sql` 和 `data.sql`，创建业务表并写入演示账号。使用独立的本地 MySQL 时，需要先创建数据库 `enterprise_ai_agent`，Compose 的 MySQL 服务会自动创建它。

## 技术栈

| 模块 | 技术 |
|---|---|
| 后端 | Spring Boot 3.5.11、Java 21、Maven |
| AI 与 MCP | Spring AI 1.0.0-M6、Spring AI Alibaba 1.0.0-M6.1、DashScope、Spring AI MCP |
| 数据与鉴权 | MySQL 8、MyBatis-Plus、JWT、Spring MVC Interceptor |
| 检索 | Qdrant、BM25、RRF、Rerank、Query Rewrite |
| 前端 | Vue 3、Vite、TypeScript、Axios、marked、DOMPurify |
| 会话与文档 | Kryo 5.6.2、Springdoc OpenAPI、Knife4j |

## 业务入口与角色

| 页面 | 访问角色 | 主要能力 |
|---|---|---|
| AI 助手 `/` | 全部已登录用户 | 综合办理、制度咨询、业务查询、工单整理，查看处理步骤和引用来源 |
| 查制度 `/policy` | 全部已登录用户 | 只读制度问答，流式显示回答和参考来源 |
| 个人服务 `/people` | 全部已登录用户 | 查看档案、假期余额、本人请假和报销记录 |
| 员工服务 `/people` | HR、管理员 | 按员工编号、姓名或部门查找员工，查看概览并代办业务 |
| 申请审批 `/approvals` | HR、管理员 | 按类型和状态筛选申请，填写意见并通过或驳回 |
| 运营与审计 `/operations` | HR、管理员 | 查看 7、30 或 90 天指标，筛选工具调用审计记录 |
| 知识库管理 `/knowledge` | 管理员 | 上传、删除 Markdown 文档并重建索引，单个文件最大 10 MB |
| 系统集成 `/integrations` | 管理员 | 查看 MCP 状态、工具数量、领域和参数结构 |

演示账号的密码均为 `123456`。

| 账号 | 角色 | 数据范围 |
|---|---|---|
| `zhangsan` | `EMPLOYEE` | 绑定 `E001`，只能访问和提交自己的业务 |
| `lisi` | `EMPLOYEE` | 绑定 `E002`，只能访问和提交自己的业务 |
| `hr_admin` | `HR` | 绑定 `E002`，可以查询和代办所有员工业务，审批申请并查看运营与审计 |
| `admin` | `ADMIN` | 未绑定员工，代办时需要先选择员工，可以使用全部管理页面 |

后端会为除登录、健康检查和 API 文档之外的请求校验 JWT。请求头格式如下：

```http
Authorization: Bearer <token>
```

## 综合办理规则

`POST /api/enterprise/team-chat` 是工作台的综合办理入口。系统会根据诉求选择制度检索、业务工具或服务台工单，并返回 `route`、`steps`、`citations` 和可选的 `ticket`。

- 只想了解制度、条件或流程时走知识库问答，不会创建业务申请。
- 明确要求办理且参数齐全的请假或报销指令会直接调用本地业务工具，创建状态为 `PENDING` 的申请。自然语言工具编排会识别员工编号、员工姓名或当前登录员工，并校验数据权限。
- 自然语言请假需要能解析目标员工、开始日期和正整数天数，假期类型未写时按年假处理。自然语言报销需要有效金额，类型按交通、餐费、差旅和办公用品等关键词识别，未识别时使用其他类型。表单 API 仍应完整填写业务字段。缺少目标员工、日期、天数或金额时只返回补充提示，不会提交新申请。
- 员工只能为自己办理。HR 和管理员可以为所有员工办理。`POST /api/workflow/leave` 的 `autoApprove=true` 只有 HR 或管理员可以使用。
- 事假不扣假期余额。其他假种在提交时原子预扣，驳回时退还。请假天数按包含首尾日期的自然日计算，重复审批会返回冲突。
- 需要人工介入、投诉反馈或高风险诉求时会先生成工单草稿。工单必须补齐 `missingFields`，保持 `READY_TO_SUBMIT`，由用户在卡片中核对并点击“提交服务请求”后才写入服务台。
- `POST /api/enterprise/ticket/submit` 使用工单编号作为幂等键。相同工单的重试会返回已提交结果，不会重复插入。

`POST /api/enterprise/tool-chat` 使用同一套确定性业务工具编排。模型兜底只暴露查询类 MCP 工具，申请类操作由本地业务代码执行。

## API 接口

接口统一使用 `/api` 上下文路径。非流式对话推荐使用 POST JSON，流式接口返回 SSE 事件，`chunk` 表示内容片段，`done` 表示结束。

### 登录与助手

| 方法 | 端点 | 说明 |
|---|---|---|
| `POST` | `/api/auth/login` | 使用账号密码登录，返回 JWT 和用户信息 |
| `GET` | `/api/auth/me` | 读取当前登录用户 |
| `GET` | `/api/enterprise/health` | 健康检查 |
| `GET` / `POST` | `/api/enterprise/chat` | 基础对话，支持会话记忆 |
| `GET` / `POST` | `/api/enterprise/rag-chat` | 制度问答，支持 `topK` 和引用来源 |
| `GET` / `POST` | `/api/enterprise/team-chat` | 综合办理，返回路由和处理步骤 |
| `GET` / `POST` | `/api/enterprise/tool-chat` | 企业业务工具对话 |
| `GET` / `POST` | `/api/enterprise/ticket` | 生成结构化工单草稿 |
| `POST` | `/api/enterprise/ticket/submit` | 提交信息完整的工单并落库 |
| `GET` | `/api/enterprise/chat/stream` | 基础对话 SSE |
| `GET` | `/api/enterprise/rag-chat/stream` | 制度问答 SSE |

助手请求体示例：

```json
{
  "message": "查询我的假期余额",
  "chatId": "demo",
  "topK": 5
}
```

### 增强 RAG

| 方法 | 端点 | 说明 |
|---|---|---|
| `GET` / `POST` | `/api/rag/chat` | 混合检索、重排和引用溯源的 RAG 对话 |
| `GET` | `/api/rag/chat/stream` | 增强 RAG SSE |
| `GET` | `/api/rag/search` | 只检索知识库，不生成回答 |
| `GET` | `/api/rag/intent` | 意图识别测试 |
| `GET` | `/api/rag/rewrite` | 查询改写测试 |

`topK` 未填写时使用 `rag.hybrid-search.final-top-k`，正整数 `topK` 可以覆盖单次请求数量。

### MCP 集成

| 方法 | 端点 | 说明 |
|---|---|---|
| `GET` | `/api/mcp/status` | MCP 服务状态、领域和工具数量 |
| `GET` | `/api/mcp/tools` | 已注册工具和参数结构 |
| `GET` / `POST` | `/api/mcp/chat` | MCP 工具增强对话 |
| `POST` | `/api/mcp/call` | 按工具名称直接调用 |

当前工具覆盖员工信息、员工姓名或部门查询、假期余额、请假、报销、日期与工作日计算以及知识库查询。

### 员工服务与审批

| 方法 | 端点 | 说明 |
|---|---|---|
| `GET` | `/api/employees/me/overview` | 当前员工档案、余额和申请记录 |
| `GET` | `/api/employees` | HR/Admin 按关键词和部门查询员工 |
| `GET` | `/api/employees/{employeeId}/overview` | 本人或 HR/Admin 查看指定员工概览 |
| `POST` | `/api/workflow/leave` | 提交请假，HR/Admin 可启用 `autoApprove` |
| `POST` | `/api/workflow/reimbursement` | 提交报销 |
| `GET` | `/api/workflow/applications` | HR/Admin 按类型和状态查询申请 |
| `POST` | `/api/workflow/leave/{applicationId}/review` | HR/Admin 审批请假 |
| `POST` | `/api/workflow/reimbursement/{applicationId}/review` | HR/Admin 审批报销 |

审批请求体如下：

```json
{
  "decision": "APPROVED",
  "comment": "审批通过"
}
```

请假请求体包含 `employeeId`、`leaveType`、`startDate`、`endDate`、`reason` 和 `autoApprove`。报销请求体包含 `employeeId`、`type`、`amount`、`description` 和可选的 `invoiceNumber`。

`POST /api/workflow/leave` 请求体如下。

```json
{
  "employeeId": "E001",
  "leaveType": "ANNUAL",
  "startDate": "2026-05-12",
  "endDate": "2026-05-14",
  "reason": "个人安排",
  "autoApprove": false
}
```

`POST /api/workflow/reimbursement` 请求体如下。

```json
{
  "employeeId": "E001",
  "type": "TRANSPORT",
  "amount": 80.50,
  "description": "市内出差交通费",
  "invoiceNumber": "INV-1001"
}
```

### 知识库、运营与审计

| 方法 | 端点 | 说明 |
|---|---|---|
| `GET` | `/api/knowledge/list` | 列出上传目录中的文档 |
| `POST` | `/api/knowledge/upload` | 管理员上传 `.md` 文档，最大 10 MB |
| `DELETE` | `/api/knowledge/file/{filename}` | 管理员删除文档 |
| `POST` | `/api/knowledge/reload` | 管理员重新加载索引 |
| `GET` | `/api/enterprise/metrics?days=7` | HR/Admin 查看 1 至 365 天的运营指标 |
| `GET` | `/api/audit/tool-calls` | HR/Admin 查询工具调用和审批审计，可按 `toolName`、`employeeId` 和 `limit` 筛选 |

## API 调用示例

下面的 PowerShell 示例登录后调用综合办理：

```powershell
$loginBody = @{ username = "zhangsan"; password = "123456" } | ConvertTo-Json
$login = Invoke-RestMethod -Method Post `
    -Uri "http://localhost:8123/api/auth/login" `
    -ContentType "application/json" `
    -Body $loginBody

$headers = @{ Authorization = "Bearer $($login.token)" }
$requestBody = @{
    message = "查询我的假期余额"
    chatId = "demo"
    topK = 5
} | ConvertTo-Json

Invoke-RestMethod -Method Post `
    -Uri "http://localhost:8123/api/enterprise/team-chat" `
    -Headers $headers `
    -ContentType "application/json" `
    -Body $requestBody
```

请假和报销的自然语言办理会直接写入 MySQL。只读咨询使用 `/api/enterprise/rag-chat` 或 `/api/rag/chat`。服务台工单先通过 `/api/enterprise/ticket` 生成草稿，再由 `/api/enterprise/ticket/submit` 提交。

## 数据与检索

MySQL 保存员工、登录账号、假期余额、请假、报销、服务台工单和工具审计记录。应用启动会自动初始化表结构和演示数据，后续业务操作会持久化，重启后仍可查询。

Qdrant 通过 gRPC 端口 `6334` 保存向量索引。RAG 流程由查询改写、意图识别、向量检索、BM25 关键词检索、RRF 融合、可选重排和引用生成组成。预置文档位于 `src/main/resources/documents/`，上传文档默认保存到 `data/documents/`，上传、删除和 reload 会同步刷新 Qdrant 与 BM25 缓存。

会话历史由 Kryo 序列化保存到 `data/chat-memory/`，每个文件对应一个会话。服务端会把会话标识绑定到登录用户，前端传入的 `chatId` 不能跨用户读取记忆。

工具调用会记录真实登录账号、目标员工、请求参数摘要、结果摘要、成功状态和时间。请假余额使用数据库条件更新原子预扣，审批更新要求申请仍为 `PENDING`，用于避免并发重复审批。

业务表包括 `employees`、`employee_users`、`leave_balances`、`leave_applications`、`reimbursement_applications`、`service_tickets` 和 `tool_call_logs`。服务台工单保存受理组、SLA、提交人和提交时间，审计记录保存实际调用账号和目标员工。

预置制度文档位于 `src/main/resources/documents/`，包括 `hr-leave-rules.md`、`employee-benefits.md`、`expense-reimbursement.md`、`attendance-rules.md`、`resignation-procedure.md`、`performance-review.md`、`office-facilities.md` 和 `information-security.md`。

## 项目结构

```text
.
├── frontend/                         # Vue 3、Vite、TypeScript 工作台
│   └── src/
│       ├── components/               # 申请表单、申请记录、工单卡片和知识库组件
│       ├── router/                   # 路由和角色访问控制
│       ├── services/                 # Axios API、SSE 和当前用户会话
│       └── views/                    # 登录、助手、员工、审批、运营和管理页面
├── src/main/java/com/shixi/
│   ├── app/                          # 对话、RAG 和工具调用入口
│   ├── agent/                        # 综合办理分流与确定性工具编排
│   ├── business/                     # 实体、Mapper、员工业务、审批和审计
│   ├── controller/                   # 鉴权、助手、员工、审批、MCP 和知识库接口
│   ├── mcp/                          # 企业 MCP 工具
│   ├── rag/                          # 检索、改写、重排和 RAG 编排
│   ├── security/                     # JWT、当前用户和会话隔离
│   └── observability/                # 运营指标
└── src/main/resources/
    ├── application.yml               # 服务、数据库、MCP 和 RAG 配置
    ├── schema.sql / data.sql         # 表结构和演示数据
    └── documents/                    # 预置企业制度文档
```

## 开发验证

```powershell
# 后端测试
.\mvnw.cmd clean test

# 后端编译
.\mvnw.cmd -DskipTests compile

# 前端类型检查与构建
Push-Location frontend
npm ci
npm run build
Pop-Location
```

部署细节见 [docs/deployment.md](docs/deployment.md)，业务结构和模块边界见 [docs/architecture.md](docs/architecture.md)。

## License

Private Enterprise Project - All Rights Reserved
