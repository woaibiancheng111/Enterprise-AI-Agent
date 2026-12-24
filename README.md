# Enterprise AI Agent · 企业 AI 服务台

员工可以用自然语言查制度、请假和报销，也可以把需要人工处理的事项交给服务台。系统在执行写入前展示草稿，确认时重新检查权限。主管、总监、HR 和财务按制度逐级审批，管理员管理账号、知识库和外部投递。

[快速体验](#快速体验) · [查询制度与追踪申请](#查询制度与追踪申请) · [演示审批与投递](#演示审批与投递) · [业务部署](#业务部署) · [架构](#架构) · [开发与验证](#开发与验证)

| 想做什么 | 启动方式 | 需要准备 |
| --- | --- | --- |
| 体验员工端、审批和工单 | [本机演示](compose.demo.yml) | Docker，无需模型密钥 |
| 验证 OA、财务和消息重试 | [演示 + 本机接收端](compose.delivery-demo.yml) | Docker，无需企业账号 |
| 使用自己的员工和制度 | [业务模式](docker-compose.yml) | MySQL 凭据、管理员初始密码、JWT 密钥、DashScope API Key |

## 快速体验

使用 Docker Desktop 或 Docker Engine 和支持 `--wait` 的 Compose v2 以上版本。以下命令均在仓库根目录执行。首次构建需要联网下载镜像和依赖，宿主机无需安装 Java、Node.js 或 Python。

```sh
docker compose -f compose.demo.yml up -d --build --wait
docker compose -f compose.demo.yml port frontend 80
```

默认打开 [本机演示](http://127.0.0.1:18081/)。如果设置过 `DEMO_PORT`，以第二条命令输出为准。演示使用独立的 MySQL 数据卷、[示例制度](src/main/resources/documents/)和 BM25 检索，只向本机开放前端。**仅使用测试数据**。以下账号密码均为 `123456`，可在登录页手动输入。

| 账号 | 身份 | 可以验证的操作 |
| --- | --- | --- |
| `zhangsan` | 员工张三 | 提交申请、查进度、确认工单结果 |
| `demo_manager` | 张三的直属主管 | 首次审批、驳回并退还预占假期 |
| `demo_director` | 部门总监 | 大额报销加签 |
| `demo_finance` | 财务 | 报销终审 |
| `hr_admin` | HR 考勤专员 | 请假第二关核准，并负责服务台工单 |
| `admin` | 系统管理员 | 管理账号、文档、同步和投递记录 |

### 用一笔报销走完审批

1. 用 `zhangsan` 登录，在 AI 助手中发送“我要报销差旅费”，再依次补充“2500 元”和“12月出差车票”。金额和用途齐全才会生成预览。此时还没有报销单。
2. 核对类型、金额和用途，在 10 分钟内点击**确认执行**，记下申请编号。同一令牌只能使用一次。
3. 依次使用 `demo_manager`、`demo_director`、`demo_finance` 登录，进入**申请审批**处理同一笔报销。前两次通过后仍为待审批，财务通过后才完成。金额恰好 2,000 元时跳过总监节点。
4. 切回张三，在**个人服务**核对审批记录。也可以试试“我要请假 → 明天 → 两天 → 改成三天 → 年假”，或在**服务工单**提交申请并切换 HR 接单。

请假不分天数，先由 `demo_manager` 初审，再由 `hr_admin` 终审。提交时预占年假，任一节点驳回后退还。即使换一张确认卡，待审批或已通过的请假只要日期重叠就不能重复提交。报销重复时先核对已有单号，确实是另一笔费用再补充不同的用途或月份。详见[申请去重规则](docs/service-workflows.md#同一业务申请如何判重)。

停止演示并保留数据。再次启动后，演示账号需要重新登录。

```sh
docker compose -f compose.demo.yml down
```

## 查询制度与追踪申请

- **查制度**。用 `zhangsan` 打开「查制度」，输入“年假最多能结转几天”。内置制度的引用原文应包含“结转 3 天”。相对相关度表示片段与本次第一名的分数之比。演示环境直接展示原文，业务环境可使用模型生成回答。
- **查助手操作**。复制申请回执中的 Trace ID，用 `hr_admin` 或 `admin` 打开「运营与审计」查询。HR 可查看员工业务范围内的调用链，管理员看到的员工身份、输入和结果摘要会被隐藏。
- **查审批进度**。用申请编号查看各节点的处理结果。后续审批由独立请求完成，一次助手调用的 Trace ID 只覆盖该次操作。
- **看运营统计**。HR 默认看到近 7 天的数据。网关决策和执行回执不计入工具调用量，重复提交同一张工单可能产生多次调用，但只创建一张工单。

## 演示审批与投递

以下模式使用独立项目和数据卷，默认也占用 18081。先停止普通演示，或为本次命令指定空闲的 `DEMO_PORT`。接收端只监听后端网络空间内的回环地址，不会向真实企业平台发送数据。

```sh
docker compose -f compose.demo.yml -f compose.delivery-demo.yml up -d --build --wait
docker compose -f compose.demo.yml -f compose.delivery-demo.yml exec -T receiver python check_bridge.py
docker compose -f compose.demo.yml -f compose.delivery-demo.yml down
```

第二条命令会在演示库创建并审批一笔 2,500 元报销。接收端在每条事件首次落库后故意返回 503。正常情况下，18 次请求产生 **9 条唯一回执**，其中 OA 4 条、消息 4 条、财务 1 条。停止前可用管理员账号打开**系统集成**核对状态。财务签收只代表收到审批结果，不代表付款。

## 业务部署

业务模式使用 MySQL 8.4、Qdrant（`v1.13.6`）和 DashScope，默认不加载演示员工和内置制度。首次部署请复制 [环境变量模板](.env.example)，已有 `.env` 时只补缺项。

```powershell
if (!(Test-Path .env)) { Copy-Item .env.example .env }
```

填写 `DASHSCOPE_API_KEY`、`JWT_SECRET`、`MYSQL_ROOT_PASSWORD`、`MYSQL_PASSWORD` 和 `INITIAL_ADMIN_PASSWORD`。使用独立的随机密码和签名密钥。检查配置时使用 `--quiet`，避免打印凭据。

```sh
docker compose config --quiet
docker compose up -d --build --wait
docker compose ps
```

默认打开 [业务工作台](http://127.0.0.1:18080/)，[就绪探针](http://127.0.0.1:18080/readyz) 应返回 `status=UP`、`demo=false`、`searchMode=hybrid`。接口文档可通过 `/api/doc.html`（Knife4j 5.0.0）与 `/api/v3/api-docs` 免登录查看。空库首次启动会创建 `admin`，重复启动不会重置密码。

1. 在**账号管理**导入员工 CSV，分配各审批岗位。通过 HR 同步维护直属主管关系。缺少映射时申请会停在主管节点。
2. 在**知识库管理**上传 Markdown 并选择可见范围。新文档默认全员可见，敏感内容请先选择受限范围。正文、版本和权限保存在 MySQL。
3. 按需启用 [HR 文件同步](compose.hr.yml) 或 [企业投递](compose.delivery.yml)。默认关闭，部署前阅读[目录权限、凭据与升级注意事项](docs/deployment.md)。已有数据库务必先备份，并核查旧版演示账号。

## 架构

```mermaid
flowchart LR
  UI[Vue 3 工作台] --> N[Nginx]
  N --> API[Spring Boot / Java 21]
  API --> G[权限与确认网关]
  G --> B[员工业务与审批]
  API --> B
  B --> DB[(MySQL)]
  API --> R[制度检索]
  G --> R
  R --> DB
  R --> K[BM25 倒排索引]
  R -. 业务模式 .-> Q[Qdrant 与 DashScope]
  DB --> W[事件投递任务]
  W -. 按需启用 .-> E[OA / 财务 / 消息接收端]
```

| 设计问题 | 实现说明 |
| --- | --- |
| 如何防止重复执行，跨实例补齐草稿？ | [确认令牌、会话和工单流转](docs/service-workflows.md) |
| 审批节点与假期余额如何处理？ | [审批规则与直属关系](docs/approval.md) |
| 文档恢复如何限制权限，HR 批次如何对账？ | [知识库和员工同步](docs/knowledge-directory.md) |
| 接收端故障后如何补发，怎样复测检索？ | [投递协议与性能记录](docs/delivery.md) |

## 开发与验证

本地开发使用 JDK 21 和 Node.js 22。Windows 使用 `./mvnw.cmd`，Linux 和 macOS 使用 `./mvnw`。

```sh
./mvnw verify
npm --prefix frontend ci
npm --prefix frontend test
npm --prefix frontend run build
```

### 演示环境回归

在已启动的普通演示环境中，用 Node.js 22 运行[业务回归脚本](scripts/check-demo.mjs)。脚本会提交并驳回一笔次日年假申请，保留一张工单和审计记录。请使用测试数据，确保张三至少有 1 天年假，且明天没有待审批或已通过的请假。运行期间避免其他人同时提交业务。

```sh
node scripts/check-demo.mjs
```

脚本默认访问 `127.0.0.1:18081`。如果在 `.env` 中修改过端口，使用 `node --env-file=.env scripts/check-demo.mjs`。脚本在登录前检查服务身份及演示标记，并验证制度引用、流式响应、并发确认、余额退还、审计脱敏、工单去重和运营统计。三级审批与外部投递另见[接收端演示](#演示审批与投递)。

### 前端行为测试

前端测试使用 Vitest 和 Testing Library，按角色、标签和可见文本断言对话、确认卡片、接口错误和权限视图。`npm --prefix frontend test` 失败时进程以非零状态退出。

### MySQL 集成测试

`./mvnw verify` 运行完整后端测试，包括 MySQL 用例。本机有 Docker 时会启动一次性 MySQL 8.4 容器，库名为 `approval_test`。也可设置 `APPROVAL_TEST_JDBC`、`APPROVAL_TEST_USER` 和 `APPROVAL_TEST_PASSWORD` 覆盖到另一套**独立空测试库**。测试拒绝连接业务库或演示库 `enterprise_ai_agent`。没有 Docker 且未设置 JDBC 时，MySQL 用例失败，跳过不会被当成完整通过。CI 使用独立 MySQL 服务，并在这些用例被跳过时失败。详见 [CI](.github/workflows/ci.yml) 和 [数据库结构](src/main/resources/schema.sql)。

[部署与故障排查](docs/deployment.md) · [MIT 许可证](LICENSE)
