# syntax=docker/dockerfile:1.7
# 第一阶段：构建 Vue 静态资源
FROM node:22-alpine AS build
WORKDIR /app

COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --prefer-offline --no-audit --no-fund

# 构建时注入前端 API 前缀，生产环境由 Nginx 代理到后端
ARG VITE_API_BASE_PATH=/api
ENV VITE_API_BASE_PATH=$VITE_API_BASE_PATH

COPY index.html vite.config.ts tsconfig*.json ./
COPY public ./public
COPY src ./src
RUN npm run build

# 第二阶段：使用 Nginx 托管前端 dist
FROM nginx:stable-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html

EXPOSE 80
HEALTHCHECK --interval=15s --timeout=3s --start-period=5s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1/healthz && wget -q -O /dev/null http://127.0.0.1/readyz || exit 1
