@echo off
chcp 65001 >nul
rem 把前端打包进后端 jar，得到一个可直接运行的 jar（访问 http://localhost:8080）
cd /d %~dp0
cd frontend
call npm install || goto :err
call npm run build || goto :err
cd ..
if exist backend\src\main\resources\static rmdir /s /q backend\src\main\resources\static
mkdir backend\src\main\resources\static
xcopy /e /i /y frontend\dist backend\src\main\resources\static >nul
cd backend
call mvn -q package -DskipTests || goto :err
cd ..
echo 完成：backend\target\forestmind-server-1.0.0.jar
goto :eof
:err
echo 构建失败，请检查上面的报错
exit /b 1
