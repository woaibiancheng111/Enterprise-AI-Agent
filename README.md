# Enterprise AI Agent Gateway

面向企业员工的知识问答与业务办理助手。项目用 HR/行政场景作为示例业务域：普通自然语言默认进入 RAG，只有明确的数据查询或业务操作才进入工具治理，同时解决知识回答缺少依据以及 Agent 接入真实业务系统后的**越权访问、误写入、不可追责**问题。

默认控制台统一处理知识问题和业务工具请求；审批、员工管理、服务工单等业务功能收敛在业务后台 `/workspace`。

## 文档入口

- [在本机运行和验证](docs/run-locally.md)：Windows、Maven、前端和 Compose 的启动步骤。
- [配置参考](docs/configuration.md)：数据库、模型连接与确认队列上限。
- [请求、确认和审批的边界](docs/architecture.md)：事务、一次性令牌、权限和审计。
- [排查本地运行问题](docs/troubleshooting.md)：连接失败、鉴权失败和队列 `429`。

## 核心链路

```mermaid
flowchart LR
    U["员工 / HR / Admin"] -->|"JWT + 自然语言请求"| G["请求路由"]
    G -->|"默认只读路径"| R["混合 RAG: BM25 + Vector + RRF + Rerank"]
    G -->|"注册业务能力"| P["ToolPolicyService"]
    P -->|"ALLOW"| E["ToolOrchestrationService"]
    P -->|"DENY"| A["结构化审计"]
    P -->|"NEED_CONFIRMATION"| C["一次性确认令牌"]
    C -->|"重新鉴权 + 原子消费"| E
    E -->|"业务操作"| T["EmployeeServiceTools"]
    R --> K["带引用的知识回答"]
    T --> B["MySQL 业务数据"]
    E --> A
    C --> A
```

一次请求会经历：

1. 从 JWT 解析调用者，并从 MySQL 重新加载账号启用状态、角色和权限。
2. 普通自然语言默认进入只读 RAG，不要求员工使用固定关键词。
3. 只有明确的数据查询或业务操作才确定目标工具、目标员工和风险等级。
4. 写操作返回 `NEED_CONFIRMATION`，确认前再次鉴权，令牌按用户和会话绑定并且只能消费一次。
5. 执行器只运行策略批准的具体工具，不重新猜测工具意图。
6. 使用同一个 `traceId` 记录策略决策和工具执行；HR 查看 HR 业务域审计，Admin 查看全局审计。

## 核心设计

| 设计点 | 项目实现 | 工程意义 |
|---|---|---|
| RAG 默认路由 | 未匹配业务操作的自然语言直接进入只读知识检索 | 员工无需学习关键词或工具名 |
| 未注册操作拒绝 | 执行、修改、审批等未注册操作请求直接 `DENY` | fail-closed 只约束业务执行，不拦截普通问答 |
| 可信知识检索 | 查询改写、BM25 + Qdrant、RRF 融合、重排序和引用溯源 | 回答可以核验来源，不把模型记忆当作企业事实 |
| 双层权限 | 网关策略校验 + `EmployeeServiceTools` 业务入口强校验；工具层拦截由网关捕获并记 `TOOL_LAYER_DENY` 审计 | 即使绕过 Agent 编排也不能越权，且第二层拦截同样可追责 |
| 职责分离 | Employee、HR、Admin 映射到显式权限集合，接口按权限鉴权 | Admin 不继承员工敏感数据和审批权限，避免超级角色越权 |
| 权限即时生效 | 每个认证请求从数据库重新加载账号状态和角色 | 禁用账号或调整角色后，已有 JWT 不能继续沿用旧权限 |
| 风险分级 | 查询为低风险，业务写入为高风险 | 把模型决策与企业控制面解耦 |
| 二次确认 | 10 分钟一次性令牌，绑定用户与会话，确认前重新鉴权 | 防止误操作、重放和权限变化后的继续执行 |
| 可观测性 | `traceId` 通过 `TraceContext` 贯通网关与工具层：`POLICY_DECISION`、`TOOL_EXECUTION`、工具自审计 `TOOL_INVOCATION` 与拦截事件 `TOOL_LAYER_DENY` 同链可查 | 能按一个 `traceId` 还原“谁在何时对什么工具做了什么”的完整链路 |
| 真实业务闭环 | 请假、报销、员工数据和审批写入 MySQL | 业务操作真实持久化并可追踪 |
| 标准化扩展 | MCP Server 只暴露知识和时间等安全工具，写工具统一进入网关 | 协议扩展不会绕过治理边界 |

## 决策语义

策略结论和执行结果被刻意拆开，避免把“允许但没有执行”误报为成功。

| 字段 | 可选值 | 含义 |
|---|---|---|
| `decision` | `ALLOW` / `DENY` / `NEED_CONFIRMATION` | 策略层结论 |
| `executionStatus` | `NOT_EXECUTED` / `PENDING_CONFIRMATION` / `CANCELLED` / `SUCCEEDED` / `FAILED` | 业务工具实际状态 |
| `traceId` | UUID | 一次治理链路标识；确认前后保持一致 |
| `success` | `true` / `false` | 本次请求是否得到预期执行结果 |
| `citations` | 引用数组 | RAG 命中的来源、片段和相对相关度（按本次候选集内最高分归一化） |
| `rewrittenQuery` | 字符串 | RAG 查询改写结果 |
| `searchStrategy` | 字符串 | 实际检索与重排序策略 |

示例响应：

```json
{
  "success": true,
  "traceId": "6e2db74f-ea38-40b1-8e44-d90078b68d2f",
  "decision": "NEED_CONFIRMATION",
  "riskLevel": "HIGH",
  "executionStatus": "PENDING_CONFIRMATION",
  "toolName": "applyReimbursement",
  "targetEmployeeId": "E001",
  "targetEmployeeName": "张三",
  "reason": "写入型业务工具需要用户二次确认后才会执行",
  "confirmationRequired": true,
  "confirmationToken": "one-time-token",
  "expiresAt": "2026-07-18T18:10:00",
  "content": "检测到高风险写入工具，已暂停执行。请确认后再提交。"
}
```

## 功能验证示例

打开 `http://localhost:5173/`（业务后台在 `/workspace`），使用 `zhangsan / 123456`：

| 输入 | 预期结果 | 观察点 |
|---|---|---|
| `查一下我的假期余额` | `ALLOW + SUCCEEDED` | 显示 `张三（E001）`，姓名为主、编号为辅 |
| `帮我查询李四的假期余额` | `DENY + NOT_EXECUTED` | 姓名解析为 `李四（E002）`，业务工具没有被调用 |
| `我想申请交通费报销 80 元` | `NEED_CONFIRMATION` | 点击确认后使用同一 `traceId` 执行 |
| `我要请假`（不带日期天数） | `ALLOW + FAILED` | 参数不全返回追问，状态如实记为未执行成功，不虚报 `SUCCEEDED` |
| `我明天请 1 天假`（不说类型） | `ALLOW + FAILED` | 追问假期类型，不默认按年假扣减余额 |
| 对待确认的报销请求点击取消 | `NEED_CONFIRMATION + CANCELLED` | 保留原策略结论，令牌失效，写工具不执行，并记录取消审计事件 |
| `帮我执行一个未注册的神秘操作` | `DENY + NOT_EXECUTED` | 未注册业务操作拒绝执行 |
| `怎么请病假` | `ALLOW + SUCCEEDED` | 无需固定句式，直接返回知识回答和引用来源 |
| `新人第一天要准备啥` | `ALLOW + SUCCEEDED` | 未命中业务工具时默认进入 RAG |
| `请按公司制度说明年假申请流程` | `ALLOW + SUCCEEDED` | 返回混合检索策略、查询改写和引用来源 |

随后使用 `hr_admin / 123456` 登录，在“审计事件”页签查看 HR 业务域的策略决策和确认执行记录。使用 `admin / 123456` 可管理账号、角色、知识库并查看全局审计，但不能访问员工档案或处理审批。

## 快速开始

### 环境

- JDK 21+
- Node.js 20+
- Docker Desktop（推荐，用于 MySQL 与 Qdrant）
- DashScope API Key（生成 RAG 回答时需要）

### Docker Compose

```bash
cp .env.example .env
# 编辑 .env，至少替换数据库密码、JWT_SECRET；使用 AI 能力时填写 DASHSCOPE_API_KEY
docker compose up --build
```

访问地址：

- 治理控制台：`http://localhost:${FRONTEND_PORT:-80}/`
- 业务后台：`http://localhost:${FRONTEND_PORT:-80}/workspace`
- API 文档：`http://localhost:${BACKEND_PORT:-8123}/api/swagger-ui.html`
- 健康检查：`http://localhost:${BACKEND_PORT:-8123}/api/enterprise/health`

### 本地开发

先启动 MySQL 与 Qdrant：

```bash
docker compose up -d mysql qdrant
```

后端：

```bash
./mvnw spring-boot:run
```

前端：

```bash
cd frontend
npm install
npm run dev
```

本地前端地址为 `http://localhost:5173/`，Vite 会把 `/api` 代理到 `http://localhost:8123`。

## 本地测试账号

请假余额在 HR **批准时**原子扣减；提交和驳回不扣减，事假不占用配额。两张待审申请可以竞争同一余额，余额不足的审批会失败并保留 `PENDING`。审批使用数据库行锁与事务，同一申请的并发或重复审批只能成功一次，报销审批同样适用。新申请使用 `L`/`R` + 30 位十六进制编号，原有 `L0001`/`R0001` 仍能查询。

运行 `./mvnw test` 会在无需 MySQL、Qdrant 或模型密钥的 H2 测试库中验证审批扣减、事务回滚及并发竞争；这不替代目标 MySQL 的部署验收。

初始化账号密码均为 `123456`：

| 账号 | 角色 | 数据权限 |
|---|---|---|
| `zhangsan` | `EMPLOYEE` | 只能访问 `E001`（张三） |
| `lisi` | `EMPLOYEE` | 只能访问 `E002`（李四） |
| `hr_admin` | `HR` | 本人档案为 `E036`（林静）；另有员工目录、跨员工数据、业务审批、HR 业务域审计 |
| `admin` | `ADMIN` | 账号与角色、知识库、全局审计；无员工敏感数据和审批权限 |

测试账号由 `src/main/resources/data.sql` 初始化，仅用于本地开发与验证。

## 关键 API

除登录与健康检查外，接口都需要：

```http
Authorization: Bearer <token>
```

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/auth/login` | 登录并签发 JWT |
| `GET` | `/api/gateway/policies` | 查询当前工具治理策略 |
| `POST` | `/api/gateway/tool-chat` | 执行策略判断，并调用 RAG 或批准的业务工具 |
| `POST` | `/api/gateway/tool-chat/confirm` | 消费一次性令牌并执行写工具 |
| `POST` | `/api/gateway/tool-chat/cancel` | 取消待确认操作并使一次性令牌失效 |
| `GET` | `/api/audit/tool-calls?domain=agent-gateway` | HR 查询限域审计，Admin 查询全局审计 |
| `GET` | `/api/rag/search` | 只读混合检索，返回命中片段与检索策略 |
| `POST` | `/api/tickets/draft` | 自然语言诉求转结构化工单草稿 |
| `POST` | `/api/tickets` | 提交工单草稿并落库 |
| `GET` | `/api/employees` | HR 查询员工目录 |
| `GET` | `/api/workflow/applications` | HR 查询待审批业务 |
| `GET` | `/api/admin/users` | Admin 查询系统账号 |
| `PATCH` | `/api/admin/users/{userId}/access` | Admin 调整角色或启用状态 |
| `GET/POST/DELETE` | `/api/knowledge/**` | Admin 管理企业知识库 |
| `GET` | `/api/mcp/tools` | 查询底层 MCP 工具目录 |

高风险确认请求：

```json
{
  "confirmationToken": "token-from-previous-response",
  "chatId": "zhangsan"
}
```

## 项目结构

```text
frontend/src/
├── views/AgentGatewayConsole.vue       # 默认治理控制台（/）
├── views/BusinessWorkspace.vue         # 业务后台（/workspace）：审批 / 员工 / 自助 / 工单
├── components/KnowledgeAnswerCard.vue  # 面向员工的知识回答与来源
├── components/GatewayDecisionCard.vue  # 决策与执行状态
├── components/GovernancePanel.vue      # 策略、审计、账号与知识库管理
├── components/EmployeeOverviewCard.vue # 员工档案 + 假期余额 + 申请概览
├── components/EmployeeDirectoryPicker.vue # 员工目录左侧筛选面板（搜索 / 部门 / 员工下拉）
└── services/                           # http.ts 共用实例 + 按域封装的接口

src/main/java/com/shixi/
├── gateway/                            # 谁能调用什么：策略、风险、确认令牌、审计编排
│   ├── AgentGatewayService.java        # 治理主流程与 traceId
│   ├── ToolIntentClassifier.java       # 默认 RAG 与受控业务路由
│   ├── ToolPolicyService.java          # 权限、风险、未注册操作拒绝
│   └── ToolConfirmationService.java    # 一次性确认令牌
├── tool/                               # 能调用什么：工具实现 + 参数解析 + 执行编排
│   ├── ToolOrchestrationService.java   # 只执行策略批准的工具
│   ├── ToolArgumentParser.java         # 确定性参数抽取
│   └── EmployeeServiceTools.java       # 工具入口二次强校验
├── mcp/                                # 标准化暴露：MCP Server 工具注册 + Bridge
├── controller/                         # HTTP 边界
├── business/                           # MyBatis Plus 业务与审计持久化
├── rag/                                # 查询改写 + BM25 + 向量检索 + RRF + 重排 + 生成
└── security/                           # JWT、显式权限、当前用户/Trace 上下文、异常处理
```

## 技术栈

- Java 21、Spring Boot 3.5、Spring AI Alibaba、Spring AI MCP
- MySQL、MyBatis Plus、Qdrant
- Vue 3、TypeScript、Vite、Axios、DOMPurify
- JWT、Maven、Docker Compose

## 验证

```bash
# 后端单元与接口测试
./mvnw test

# 前端类型检查与生产构建
cd frontend
npm run build

# 前端生产依赖审计
npm audit --omit=dev
```

测试覆盖默认 RAG 路由、权限和审计、写操作确认与取消、确认容量和过期清理、Spring 清理任务注册、HTTP `429`、审批扣减与事务回滚，以及并发审批。运行命令后的实际用例数见 Maven 输出和 `target/surefire-reports`。

## 设计边界

- 普通知识问题不依赖工具关键词，默认进入语义检索；确定性适配器只识别需要权限治理的业务能力。生产环境可在其前面增加结构化语义路由，但策略判断必须留在后端。
- 确认令牌当前存于单实例内存；多实例部署应迁移到 Redis，并使用原子消费与 TTL。
- 项目用幂等 SQL 和启动迁移兼容本地开发数据库；正式团队应改用 Flyway 或 Liquibase 管理版本。
- MCP、审批和业务后台继续保留，但写工具不允许绕过网关确认链路。

## License

MIT，见 [LICENSE](LICENSE)。
