# 排查本地运行问题

## 后端无法连接 MySQL

1. 运行 `docker compose ps mysql`。
2. 运行 `docker compose logs --tail=100 mysql`。
3. 比较后端的 `DB_USERNAME`、`DB_PASSWORD` 和 `.env` 中的容器账号。
4. 在宿主机运行 Maven 时，使用 `localhost` 和宿主机映射端口。在后端容器内使用 `mysql:3306`。

修改 `.env` 密码不会修改已有 MySQL 数据卷中的账号密码。保留数据时在数据库内修改账号，再更新后端配置。

## 前端请求失败或返回 401

1. 请求 `http://localhost:8123/api/enterprise/health`，确认后端 HTTP 服务可用。
2. 检查浏览器请求是否使用 `/api` 前缀。
3. 本地 Vite 代理默认连接 `localhost:8123`。修改后端端口后同步修改 `frontend/vite.config.ts`。
4. 返回 `401` 时重新登录，并检查账号是否被禁用。

健康接口成功只证明 HTTP 服务可响应，不代表模型调用或所有数据库业务都已验收。

## 知识回答失败

1. 查看 `docker compose logs --tail=100 backend`，本地 Maven 则查看启动终端。
2. 核对 `SPRING_AI_DASHSCOPE_API_KEY` 是否传给后端进程。
3. 核对 Qdrant 使用 gRPC 端口 `6334`，不是 HTTP 端口 `6333`。
4. 确认知识库中已有文档。

## 待确认请求返回 429

先确认或取消已有操作，或等待令牌到期后重试。错误用户或会话不能释放他人的令牌。需要调整上限时，按[配置参考](configuration.md)修改参数并重启后端。重启会清空内存令牌，用户需要重新发起操作。

## Maven 下载或测试失败

1. 运行 `java -version`，确认使用 JDK 21。
2. 用仓库 wrapper 运行 `test`，或使用已安装的 Maven。
3. 查看 `target/surefire-reports` 中失败测试的报告。

测试不需要模型密钥。依赖下载错误发生在测试之前，应先处理 Maven 网络和仓库配置。
