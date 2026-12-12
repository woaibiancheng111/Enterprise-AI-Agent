# 在本机运行和验证

本文使用仓库根目录作为工作目录。后端需要 JDK 21，前端需要 Node.js 20 或更新的受支持版本。容器运行需要 Docker Compose。

## 只运行测试

后端测试使用 mock 和 H2，不需要 MySQL、Qdrant 或模型密钥。PowerShell 使用：

```powershell
	.\mvnw.cmd -B -ntp test
```

Linux 和 macOS 使用：

```bash
	./mvnw -B -ntp test
```

如果机器已经安装 Maven，也可以运行 `mvn -B -ntp test`。测试结果写入 `target/surefire-reports`。H2 测试验证事务与竞争行为，不能替代目标 MySQL 的部署验收。

前端检查会运行 TypeScript 检查并生成 `frontend/dist`：

```bash
	cd frontend
	npm ci
	npm run build
```

## 用 Compose 启动完整应用

1. 复制环境模板。PowerShell 使用 `Copy-Item .env.example .env`，Linux 和 macOS 使用 `cp .env.example .env`。
2. 编辑 `.env` 中的数据库密码、`JWT_SECRET` 和 `DASHSCOPE_API_KEY`。
3. 运行 `docker compose up -d --build`。
4. 运行 `docker compose ps`，检查 MySQL 健康状态和应用容器状态。
5. 打开 `http://localhost/`。如果更改了 `FRONTEND_PORT`，使用对应端口。
6. 请求 `http://localhost:8123/api/enterprise/health`。如果更改了 `BACKEND_PORT`，使用对应端口。

使用 `zhangsan / 123456` 登录本地种子账号。查询本人假期余额，再提交报销请求。报销应先返回待确认，确认后才写入数据库。

## 分别启动前后端

1. 完成 `.env` 配置后，运行 `docker compose up -d mysql qdrant`。
2. 在启动后端的终端设置环境变量。Compose 的 `.env` 不会自动传给 Maven 进程。

```powershell
	$env:DB_USERNAME = 'enterprise'
	$env:DB_PASSWORD = '<与 .env 的 MYSQL_PASSWORD 相同>'
	$env:JWT_SECRET = '<你的 JWT 密钥>'
	$env:SPRING_AI_DASHSCOPE_API_KEY = '<你的 DashScope API Key>'
	.\mvnw.cmd spring-boot:run
```

如果调整了 MySQL 端口，还要设置 `DB_URL`。如果调整了 Qdrant gRPC 端口，还要设置 `QDRANT_PORT`。默认值见 [配置参考](configuration.md)。

3. 在另一个终端启动前端。

```bash
	cd frontend
	npm ci
	npm run dev
```

4. 打开 `http://localhost:5173/`。Vite 将 `/api` 请求转发到本机 `8123` 端口。

本地种子账号和 SQL 初始化用于演示。完整运行会连接数据库和 Qdrant，知识生成会调用模型服务。
