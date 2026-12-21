# 前端镜像：Node 构建静态资源 + Nginx 运行并反向代理 /api 与 WebSocket
FROM node:20-alpine AS build
WORKDIR /app

COPY package*.json ./
RUN npm ci

COPY . .

ARG VITE_APP_TITLE=喵喵购物
ARG VITE_API_BASE_URL=/api
ARG VITE_WS_BASE_URL=
ARG VITE_FILE_BASE_URL=
ARG VITE_APP_BASE_PATH=/
ARG VITE_API_TIMEOUT=15000
ENV VITE_APP_TITLE=$VITE_APP_TITLE \
    VITE_API_BASE_URL=$VITE_API_BASE_URL \
    VITE_WS_BASE_URL=$VITE_WS_BASE_URL \
    VITE_FILE_BASE_URL=$VITE_FILE_BASE_URL \
    VITE_APP_BASE_PATH=$VITE_APP_BASE_PATH \
    VITE_API_TIMEOUT=$VITE_API_TIMEOUT

RUN npm run build

FROM nginx:1.27-alpine
ENV BACKEND_UPSTREAM=backend:8080
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80