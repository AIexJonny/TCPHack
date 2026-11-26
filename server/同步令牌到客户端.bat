@echo off
setlocal
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0同步令牌到客户端.ps1" %*
echo.
pause
