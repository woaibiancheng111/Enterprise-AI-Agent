# OA、财务与消息投递

## 本地验收

在 Windows 项目根目录运行以下命令。需要 JDK 21、PowerShell 7、Python 3.10+ 和可运行 Linux 容器的 Docker。脚本通过仓库内的 Maven Wrapper（`.\mvnw.cmd`）构建后端，首次运行需要下载依赖和 MySQL 8.4 镜像。演示使用一次性数据库，接收端仅绑定本机，不需要企业账号和模型密钥。

```powershell
pwsh -NoProfile -File ./scripts/run-bridge-demo.ps1
```

脚本构建后端、启动隔离的 MySQL、接收端及后端，提交 2,500 元差旅报销，依次由主管、总监和财务复核。接收端故意在每条记录首次保存后返回 503。脚本核对三个通道的唯一签收数，退出时停止临时服务。HTTP 日志和 SQLite 回执保留在脚本输出的 target/bridge-* 目录中。加 -KeepRunning 可在结束前暂停，后端默认端口 18771，接收端端口 18770。-SkipBuild 适用于刚构建过的版本。

验收时两个中间节点均保持 PENDING，终审后变为 APPROVED。正常结果为 18 次 HTTP 尝试、9 条唯一回执。OA 和消息通道各收 4 条，财务只收 1 条。演示不打款，不向真实员工发消息。bridge-sandbox 仅用于上述一次性演示库，包含演示账号初始化，切勿连接业务库。

## 接口与启用条件

生产配置默认禁用。先执行 schema.sql 创建 delivery_outbox，或启用 Spring SQL 初始化。各实例应配置同一组通道。每个启用通道都需要专用 HTTPS 地址和独立 Bearer 令牌，仅允许回环地址使用 HTTP。密钥通过运行环境注入。容器部署时需显式传入对应环境变量。

| 目的 | 地址变量 | 令牌变量 | 数据 |
|---|---|---|---|
| OA 流程镜像 | BRIDGE_ENDPOINTS_OA_URL | BRIDGE_ENDPOINTS_OA_TOKEN | 请假日期和天数、报销类别和金额、申请与节点状态 |
| 财务待处理记录 | BRIDGE_ENDPOINTS_FINANCE_URL | BRIDGE_ENDPOINTS_FINANCE_TOKEN | 仅终审通过的报销，金额为十进制字符串，币种 CNY |
| 消息服务 | BRIDGE_ENDPOINTS_MESSAGE_URL | BRIDGE_ENDPOINTS_MESSAGE_TOKEN | 员工工号、业务单号、事件类型，不传原因、金额或工单正文 |

每个通道向配置的固定地址 POST JSON，Idempotency-Key 与 eventId 一致。示例请求如下。

```json
{
  "schemaVersion": 1,
  "eventId": "7929e597-0d5d-4219-9b0a-e47e28984373",
  "referenceId": "R123456789ABC",
  "eventType": "EXPENSE_APPROVED",
  "occurredAt": "2026-01-01T00:00:00Z",
  "data": {"employeeId":"E001","category":"TRAVEL","currency":"CNY","amount":"2500.00"}
}
```

接收方在业务数据和去重键持久化后返回 HTTP 2xx 和下列 JSON。重复请求应返回相同回执。涉及资金时接收方还应按业务单号核对重复凭证，签收不代表已付款。

```json
{"accepted":true,"eventId":"7929e597-0d5d-4219-9b0a-e47e28984373"}
```

请假与报销事件前缀为 LEAVE 和 EXPENSE，后缀为 SUBMITTED、STEP_APPROVED、APPROVED 或 REJECTED。工单事件前缀为 TICKET，后缀为 SUBMITTED、OVERDUE 或工单操作名。消息服务按工号解析接收人并自行维护通知模板。平台原生 API 的认证、字段和回执不一致时，需在企业侧提供适配服务。本项目保留审批权，未实现外部反向审批、银行支付或供应商专用 SDK。

## 失败与对账

业务写入和投递入队共用 MySQL 事务。未配置的通道不生成历史事件。客户端超时、非 2xx、回执无效都不会标为成功。默认每 1.5 秒轮询，每通道每轮取一条，30 秒租约到期后可重新领取。失败后分别等待 5、10、20、40 秒，连续 5 次失败暂停投递。相同通道和单号按入队顺序发送，暂停的事件会阻塞对应单号后续事件。

管理员在系统集成页查看投递状态、事件编号及失败类型。修复接收方后对 DEAD 事件手动重试，事件编号保持不变。管理接口为 GET /api/admin/deliveries?page=0 和 POST /api/admin/deliveries/{eventId}/retry。成功后清空投递正文，保留对账元数据。不要把有积压的通道直接改到另一家接收方。

## 检索性能记录

本地演示后端，关闭模型和向量服务，使用 MySQL 和 BM25 重排。语料取自项目原有一份放假调休通知以及 [GitLab 公开手册](https://handbook.gitlab.com/handbook/) 的财务与人事页面。24 个页面经正文抽取后与通知合计 25 个 Markdown 文件、423109 字节。包含少量只有标题和入口的页面。第三方原文、登录凭证和用户文档均不入库到 Git 仓库。

预热后在 Windows 本机用 4 个并发客户端对 /api/rag/search 发起 240 次请求。16 道样例首条命中 14 道，前三条命中 16 道。端到端延迟 P50 为 5.95 ms、P95 为 7.96 ms、P99 为 9.95 ms。此次短测约 637 请求/秒。英文题按来源文件名核对，中文题另核对证据词。仅适用于该样本及本机环境，不代表生产吞吐或大模型回答质量。

复测时在隔离环境导入获得授权的 Markdown 资料，并设置测试用户的 RAG_BENCH_TOKEN 环境变量。用 UTF-8 JSON 数组提供各题的查询、预期文件名和可选证据词，示例见 scripts/handbook-cases.json。脚本仅查询本机接口，不输出原文或令牌。

```powershell
python scripts/benchmark_retrieval.py --cases scripts/handbook-cases.json --port 8123 --workers 4 --rounds 15
```
