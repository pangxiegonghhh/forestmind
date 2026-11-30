#!/usr/bin/env bash
# 把前端打包进后端 jar，得到一个可直接运行的 forestmind-server-1.0.0.jar（访问 http://localhost:8080）
set -e
cd "$(dirname "$0")"
(cd frontend && npm install && npm run build)
rm -rf backend/src/main/resources/static && mkdir -p backend/src/main/resources/static
cp -r frontend/dist/* backend/src/main/resources/static/
(cd backend && mvn -q package -DskipTests)
echo "完成：backend/target/forestmind-server-1.0.0.jar"
