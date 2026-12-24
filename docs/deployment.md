# 企业服务台部署指南

## 本机演示

安装 Docker 和 Compose v2 后，在根目录执行以下命令。项目使用 [compose.demo.yml](../compose.demo.yml) 编排 Nginx、Spring Boot 和 MySQL 8.4，独立的数据卷随 Compose 项目名保存，默认仅在本机开放前端端口。

```sh
docker compose -f compose.demo.yml up -d --build --wait
docker compose -f compose.demo.yml ps
```

默认打开 <http://127.0.0.1:18081/>，账号和审批步骤见[快速体验](../README.md#快速体验)。端口冲突时设置 `DEMO_PORT`。访问 `/readyz` 应返回 `demo: true` 和 `searchMode: bm25`。演示无需模型密钥，重启后端后需要重新登录。要验证三级审批、重试与去重，请按[投递演示](../README.md#演示审批与投递)启动带接收端的组合。

## 验证演示环境

访问 [就绪检查](http://127.0.0.1:18081/readyz)，应看到 `service=enterprise-ai-agent`、`status=UP`、`demo=true`。自定义端口时，先用 `docker compose -f compose.demo.yml port frontend 80` 确认映射。

在停止服务前，按 [README 的回归步骤](../README.md#演示环境回归)运行脚本。它会写入测试申请和工单。若要核对投递重试，另用[接收端组合](../README.md#演示审批与投递)，无需真实平台凭据。

验证完成后可停止演示，数据卷会保留。

```sh
docker compose -f compose.demo.yml down
```

## 完整模式环境要求

- Docker Engine 与 Docker Compose v2
- DashScope API Key，用于文档向量化、问答和工单字段提取
- 随机的数据库密码、MySQL root 密码与 JWT 签名密钥

## 完整模式部署

首次部署时，在仓库根目录创建 `.env`。已有该文件时直接核对下表中的配置。

```powershell
if (!(Test-Path .env)) { Copy-Item .env.example .env }
```

| 变量 | 用途和默认值 |
| --- | --- |
| `MYSQL_ROOT_PASSWORD` | MySQL 初始化时的 root 密码，必填 |
| `MYSQL_USER`、`MYSQL_PASSWORD` | 业务库用户默认为 `enterprise`，密码必填 |
| `JWT_SECRET` | 完整模式必填，建议使用至少 32 个字符的独立随机值 |
| `INITIAL_ADMIN_PASSWORD` | 账号表为空时创建 `admin`，密码至少 8 个字符，最多 72 字节。已有账号时沿用原密码 |
| `DB_URL`、`DB_USERNAME`、`DB_PASSWORD` | 可选，指向符合 [schema.sql](../src/main/resources/schema.sql) 的服务台 MySQL 库。使用容器可访问的 JDBC 地址和数据库账号 |
| `BIND_ADDRESS` | `.env.example` 使用 `127.0.0.1`，只在本机开放端口 |
| `DASHSCOPE_API_KEY` | 启动后端时用于初始化 Qdrant 和知识索引 |
| `QDRANT_COLLECTION_NAME` | 默认 `enterprise-knowledge` |
| `FRONTEND_PORT`、`BACKEND_PORT` | `.env.example` 中前端端口为 `18080`，后端端口为 `8123` |
| `MYSQL_PORT`、`QDRANT_HTTP_PORT`、`QDRANT_GRPC_PORT` | 宿主机端口分别为 `3306`、`6333` 和 `6334` |

填写五个空值后检查配置并启动所有服务。Compose 在项目网络内通过 `mysql`、`qdrant` 和 `backend` 访问服务，修改宿主机端口时可继续使用默认的容器内端口。

```powershell
docker compose config --quiet
docker compose up -d --build --wait
```

MySQL 和 Qdrant 就绪后，后端开始建表、初始化空库管理员和构建上传文档索引。Nginx 等待后端就绪再启动。首次构建还需要下载镜像、Maven 依赖和 npm 依赖。

```powershell
docker compose ps
docker compose logs --tail 100 backend
curl -fsS http://127.0.0.1:18080/healthz
curl -fsS http://127.0.0.1:18080/api/enterprise/health
```

访问 `http://127.0.0.1:18080/` 登录。前端探针返回 `ok`，第二个请求经过 Nginx 的 `/api` 代理，应返回 `status` 为 `UP` 的 JSON。直连后端的检查地址为 `http://localhost:8123/api/enterprise/health`。Nginx 关闭 API 响应缓冲以支持制度问答的 SSE 流。

## 导入员工与制度

用 `admin` 登录，在“账号管理”下载 UTF-8 CSV 模板。填写工号、姓名、部门、入职日期（YYYY-MM-DD）和初始密码。工号保留前导零，字母统一转为大写。岗位、邮箱、手机号可选。角色可填员工或 HR，留空按员工处理。年假、病假、婚假、产假填当前可用的整数天数，四项全部留空表示尚未配置。

选择 CSV 后确认导入，每批最多 200 人、1 MiB。每次只新增档案、账号和余额。遇到重复工号、重复登录账号或任意一行校验失败时整批回滚。员工使用工号登录，后续请假和审批直接读写业务库。接入已有库时，旧库中已有的示例记录会保留。

在“知识库管理”上传 Markdown 文档。助手首页从 `/api/rag/documents` 读取可检索文件名。“查制度”可查看回答引用的片段。`/api/enterprise/health` 在数据库查询成功后返回 `status: UP`，业务模式下 `demo: false`，混合检索配置为 `searchMode: hybrid`。

## 启用 HR 同步和企业投递

两项功能可以单独启用。仅使用其中一项时，删去另一项对应的 `-f` 参数。启动、更新、查看日志和停止时使用相同的文件组合和项目名。

1. **HR 同步**。先创建专用目录，在 `.env` 设置 `HR_SYNC_HOST_DIR` 为其绝对路径，例如 `D:/enterprise/hr-inbox`。容器用户 UID 10001 需要读取和改名权限。只允许可信 HR 进程投放文件，只在一个实例启用轮询。按[批次格式](knowledge-directory.md)写好临时文件，再原子改名为 18 位版本号加 `.json`。成功后文件名追加 `.done`。失败时先检查最早未处理批次和目录权限。
2. **企业投递**。将 [.env.delivery.example](../.env.delivery.example) 复制为 `.env.delivery`，仅为已联调的通道取消注释并填写成对的 HTTPS 地址和独立令牌。接收端应按事件编号去重，详见[投递协议](delivery.md)。此文件只注入后端，限制本机读取权限，切勿提交。

```sh
docker compose -f docker-compose.yml -f compose.hr.yml -f compose.delivery.yml config --quiet
docker compose -f docker-compose.yml -f compose.hr.yml -f compose.delivery.yml up -d --build --wait
docker compose -f docker-compose.yml -f compose.hr.yml -f compose.delivery.yml logs --tail 100 backend
```

在系统集成页核对投递状态。关闭轮询或通道前，先检查未处理文件与积压事件。移除对应的覆盖文件参数后重新执行启动命令。

## 在宿主机开发

需要 JDK 21 和 Node.js 22。执行 `docker compose up -d --wait mysql qdrant` 只启动数据服务。后端直接运行时，从进程环境读取连接信息。请在启动 Maven 的终端或 IDE 运行配置中提供下列值。

| 进程环境变量 | 与 Compose 配置的对应关系 |
| --- | --- |
| `DB_USERNAME`、`DB_PASSWORD` | 使用 `.env` 中的 `MYSQL_USER` 和 `MYSQL_PASSWORD` |
| `DB_URL` | 默认库为 `localhost:3306/enterprise_ai_agent`，自定义端口时参考 [JDBC 配置](../src/main/resources/application.yml) |
| `QDRANT_HOST`、`QDRANT_PORT` | 默认 `localhost` 和 `6334`，端口对应 `QDRANT_GRPC_PORT` |
| `QDRANT_COLLECTION_NAME` | 与 Compose 使用相同集合名 |
| `SPRING_AI_DASHSCOPE_API_KEY`、`JWT_SECRET` | 对应 `.env` 中的 `DASHSCOPE_API_KEY` 和 `JWT_SECRET` |
| `INITIAL_ADMIN_PASSWORD` | 空库首次启动时创建管理员的密码 |
| `KNOWLEDGE_BASE_PATH` | 旧版文档目录默认为 `data/documents` |

在仓库根目录运行 `./mvnw.cmd spring-boot:run`。在第二个终端进入 `frontend`，依次运行 `npm ci` 和 `npm run dev`，打开 `http://localhost:5173/`。Vite 的开发代理使用 `localhost:8123`。Linux 和 macOS 使用 `./mvnw`。

## 确认队列配置

以下参数在 [application.yml](../src/main/resources/application.yml) 的 `gateway.confirmation` 中配置。可通过 Spring Boot 环境变量或外部配置文件覆盖。容量参数须为正整数。

| 参数 | 默认值 | 作用 |
| --- | --- | --- |
| `max-per-user` | 20 | 每个用户可保留的待确认申请数 |
| `max-pending` | 1000 | 共享业务库的队列总容量 |
| `cleanup-delay-ms` | 60000 | 两次定时清理之间的间隔毫秒数 |

各实例配置相同的签名密钥、数据库、时区与队列限额。队列已满时，先处理已有待办或等待 10 分钟有效期结束。

## 数据与更新

| 持久卷 | 容器目录 | 内容 |
| --- | --- | --- |
| `mysql-data` | `/var/lib/mysql` | 员工、账号、余额、申请、工单与审计 |
| `qdrant-data` | `/qdrant/storage` | 向量集合和索引 |
| `knowledge-data` | `/app/data/documents` | 旧版 Markdown 文件，新上传内容与历史保存在 MySQL |

日常停止用 `docker compose down`，下次启动时使用相同的 Compose 项目名和目录。有效确认记录保存在 MySQL 中，客户端需保留原会话号和令牌。

升级前备份三个卷和外部业务库（如有），记录当前提交，安全保存配置与投递凭据。旧库中的演示账号不会自动删除，开放访问前请逐个核查并停用不需要的账号。所有实例同步升级，避免旧版本绕过文档可见范围。拉取代码后执行 `docker compose up -d --build --wait`。启动时会检查审批、余额预占、审计字段和申请身份唯一约束。若旧库已有重复或日期重叠的有效请假，或重复的有效报销，启动不会删除这些记录，但会阻止继续提交同一占用的新申请。演示库的 HR 使用独立员工档案 `E036`。详见[架构说明](architecture.md)。

回滚时使用原提交和对应配置重新构建。若旧程序依赖原有数据库状态，同时恢复升级前同一时间点的业务库、上传文档及向量数据。

## 常见检查

- MySQL 仅在新数据卷首次初始化时创建账号。复用旧卷时需提供与库中一致的用户和密码。
- 后端未就绪时先看 `docker compose logs backend mysql qdrant`，核对数据库连接和 DashScope 向量化请求。即使知识库为空，首次创建 Qdrant 集合也可能调用向量接口获取维度。请检查容器 DNS、出站 HTTPS 和密钥。
- 前端可访问但 API 请求失败时，确认 backend 健康且 Compose 服务仍在同一网络中。
- 知识问答没有命中时，检查 `docker compose logs backend` 中文档加载和向量化记录，以及 Qdrant 健康状态。
- 大文件上传失败时，确认单个 Markdown 文件不超过 10 MiB，并检查反向代理或网关的请求体限制。

`.env` 和 `application-local.yml` 由 Git 忽略。Docker 构建只复制运行需要的代码和资源。Maven 打包时排除本地覆盖配置，分发 JAR 时通过环境变量或外部配置文件提供运行参数。

## 升级后验证

- 升级前备份数据库。新版本添加 `application_identity_locks` 与申请表生成列。启动日志若提示跳过唯一索引，先核查历史有效单的重复和日期重叠，再决定如何处理原记录。旧单已有的审批节点保持不变。
- 业务模式使用 Spring Boot 3.5.11 与 Spring AI 1.0.9。演示模式关闭模型自动配置，单独运行演示无法验证 DashScope。先确认业务探针返回 `demo=false` 和 `searchMode=hybrid`，再用隔离库上传一份虚构制度，核对向量数量、检索来源、同步回答和 SSE 结束事件。
- OpenAPI 接口文档使用 `knife4j-openapi3-jakarta-spring-boot-starter:5.0.0`（托管 `springdoc-openapi-starter-webmvc-ui:2.10.2`），并在 `pom.xml` 的 `<dependencyManagement>` 中先于 `spring-ai-bom:1.0.9` 锁定 `swagger-annotations-jakarta:2.2.56`，避免被降级为 `2.2.30`。Knife4j 5.0.0 排除了 `org.webjars:swagger-ui`，文档页面位于 `/api/doc.html`，规范地址为 `/api/v3/api-docs`（含 `/api/v3/api-docs/default` 与 `/api/v3/api-docs/swagger-config`）。`JwtAuthenticationInterceptor` 已放行 `DispatcherType.ERROR`，防止公开端点异常被误转换为 401。
- Maven 依赖已清理：移除未使用的 `dashscope-sdk-java:2.22.14` 与 `spring-ai-starter-mcp-client`，并移除显式的 `com.github.victools:jsonschema-generator:4.38.0` 覆盖，由 `spring-ai-bom:1.0.9` 统一对齐至 `4.37.0`。前端 `frontend/Dockerfile` 已移除 `# syntax=docker/dockerfile:1.7`，并已清理旧脚本 `scripts/ui-redesign-capture.mjs`。
- Compose 的 Qdrant 服务端镜像已从 `qdrant/qdrant:v1.9.1` 升级为 `qdrant/qdrant:v1.13.6`，与 Spring AI `1.0.9` 引入的 `io.qdrant:client:1.13.0` 版本匹配，不再触发版本不兼容警告。如升级已有 `v1.9.1` 数据卷，正式升级前请先备份集合，在独立实例上验证恢复、索引和检索。
- Windows 上如 `DeliveryTest` 在创建 JDK HTTP 客户端时出现 `Unable to establish loopback connection`，且栈包含 `UnixDomainSockets.connect`，可用短路径作临时目录。以下设置只传给本次 Maven 测试进程（完整后端验证含 262 项测试及 9 项必跑 MySQL 用例）。

```powershell
$socketDir = Join-Path $PWD 'target\sockets'
New-Item -ItemType Directory -Force -Path $socketDir | Out-Null
.\mvnw.cmd "-DargLine=-Djdk.net.unixdomain.tmpdir=$socketDir" verify
python scripts/require-mysql-tests.py
```

[返回项目首页](../README.md) · [架构与接口](architecture.md)
