# 配置参考

后端主配置是 `src/main/resources/application.yml`。Spring Boot 支持用环境变量覆盖属性。Compose 只向后端传入 `docker-compose.yml` 的 `backend.environment` 中列出的变量。

## 确认队列

| Spring 属性 | 默认值 | 含义 |
| --- | --- | --- |
| `gateway.confirmation.max-pending` | `1000` | 单个后端进程内最多保留的待确认令牌数，必须大于零 |
| `gateway.confirmation.max-per-user` | `20` | 单个用户最多保留的待确认令牌数，必须大于零 |
| `gateway.confirmation.cleanup-delay-ms` | `60000` | 一次清理结束到下一次清理开始的间隔，单位为毫秒，使用正整数 |

对应环境变量是 `GATEWAY_CONFIRMATION_MAX_PENDING`、`GATEWAY_CONFIRMATION_MAX_PER_USER` 和 `GATEWAY_CONFIRMATION_CLEANUP_DELAY_MS`。在 Compose 中覆盖时，将变量加入 `backend.environment`。只把变量写进 `.env` 不会传入容器。

令牌有效期固定为 10 分钟。创建令牌前会清理过期项，后台任务也会清理空闲队列。容量检查、创建、确认消费和取消使用同一把锁。确认或取消会释放容量。错误用户和会话不能消费令牌。过期令牌不能执行业务操作。

任一容量达到上限时，创建接口返回 HTTP `429`，响应为 `success: false` 和说明原因的 `message`。已有令牌保持有效。队列存于单实例内存，重启后消失，各实例之间不共享容量。

## 连接和身份配置

| 变量 | 本机默认值或来源 | 用途 |
| --- | --- | --- |
| `DB_URL` | `jdbc:mysql://localhost:3306/enterprise_ai_agent`，实际默认还包含时区和编码参数 | MySQL JDBC 连接 |
| `DB_USERNAME` | `root` | MySQL 用户 |
| `DB_PASSWORD` | 见 `application.yml` | MySQL 密码 |
| `QDRANT_HOST` | `localhost` | Qdrant 地址 |
| `QDRANT_PORT` | `6334` | Qdrant gRPC 端口 |
| `QDRANT_COLLECTION_NAME` | `enterprise-knowledge` | 向量集合 |
| `SPRING_AI_DASHSCOPE_API_KEY` | Compose 从 `.env` 的 `DASHSCOPE_API_KEY` 传入 | 模型服务认证 |
| `JWT_SECRET` | 本地默认值见 `application.yml` | JWT 签名密钥，运行环境应覆盖 |
| `KNOWLEDGE_BASE_PATH` | `data/documents` | 上传文档目录 |

HTTP 服务默认监听 `8123`，接口前缀为 `/api`。Compose 的宿主机端口由 `.env.example` 中的端口变量控制。
