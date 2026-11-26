@echo off
REM ===================================================================
REM  Rollback: restore the ORIGINAL MainMenuScreen.java (pre-redesign)
REM  Backup taken: 2026-09-27 05:57
REM  Usage: double-click this file, then rebuild with gradlew.bat build
REM ===================================================================
REM 路径改为相对本脚本（%~dp0），避免硬编码盘符——
REM 原先写死 F:\TCPHack\...，仓库换位置或换机器后必然失效。
set "SRC=%~dp0mainmenu-2026-09-27T05-57-39\MainMenuScreen.java"
set "DST=%~dp0..\src\main\java\team\tcp\mod\gui\mainmenu\MainMenuScreen.java"

if not exist "%SRC%" (
  echo [ERROR] Backup not found: "%SRC%"
  pause
  exit /b 1
)

echo Restoring original main menu...
copy /Y "%SRC%" "%DST%"
if errorlevel 1 (
  echo [ERROR] Copy failed.
  pause
  exit /b 1
)

echo.
echo Done. Original MainMenuScreen.java restored.
echo Rebuild with:  gradlew.bat build
pause
