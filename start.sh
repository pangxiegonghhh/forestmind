#!/usr/bin/env bash
# 方式二：用 Docker 只启动 MySQL 和 Redis，后端用本机 Java 运行（需先执行 ./build-all.sh）
cd "$(dirname "$0")"
docker compose up -d mysql redis
echo "等待 MySQL 启动..."; sleep 15
DB_PORT=3307 DB_PASSWORD=forestmind REDIS_PORT=6380 java -jar backend/target/forestmind-server-1.0.0.jar
