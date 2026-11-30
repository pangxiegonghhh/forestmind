@echo off
chcp 65001 >nul
rem 方式二：用 Docker 只启动 MySQL 和 Redis，后端用本机 Java 运行（需先执行 build-all.bat）
cd /d %~dp0
docker compose up -d mysql redis
echo 等待 MySQL 启动...
timeout /t 15 >nul
set DB_PORT=3307
set DB_PASSWORD=forestmind
set REDIS_PORT=6380
rem 如需接入 DeepSeek，取消下一行注释并填入你的 Key（也可以登录后在“个人设置”页面填写）
rem set DEEPSEEK_API_KEY=sk-xxxx
java -jar backend\target\forestmind-server-1.0.0.jar
