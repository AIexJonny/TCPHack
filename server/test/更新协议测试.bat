@echo off
rem F:/TCPHack/server/test/更新协议测试.bat
rem Runs the silent-auto-update end-to-end test in a throwaway sandbox.
rem All logic lives in update-test.ps1 (UTF-8 with BOM); this launcher is pure ASCII
rem on purpose, because cmd.exe reads .bat files using the OEM code page.
setlocal
cd /d "%~dp0"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0update-test.ps1"
set CODE=%ERRORLEVEL%
echo.
pause
exit /b %CODE%
