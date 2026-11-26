@echo off
setlocal
cd /d "%~dp0"
title Build AuthServer.jar + PanelServer.jar

where javac >nul 2>nul
if errorlevel 1 (
    echo [ERROR] javac not found. Install JDK 21 and add it to PATH.
    pause
    exit /b 1
)

echo [1/5] Cleaning build directory ...
if exist "build" rmdir /s /q "build"
mkdir "build\classes"

echo [2/5] Compiling server ...
rem -sourcepath must point to src\main\java: AuthServer imports team.tcp.auth.payload.*
javac -encoding UTF-8 -sourcepath "..\src\main\java" -d "build\classes" TransportCrypto.java AuthServer.java WorkshopServer.java
if errorlevel 1 (
    echo [ERROR] Compile failed.
    pause
    exit /b 1
)

echo [3/5] Writing MANIFEST.MF and packaging AuthServer.jar ...
> "build\MANIFEST.MF" (
    echo Manifest-Version: 1.0
    echo Main-Class: AuthServer
    echo Implementation-Title: TCP Client Auth Server
    echo Implementation-Version: 1.0
)
>> "build\MANIFEST.MF" echo.
if exist "AuthServer.jar" del /q "AuthServer.jar"
jar --create --file AuthServer.jar --manifest "build\MANIFEST.MF" -C "build\classes" .
if errorlevel 1 (
    echo [ERROR] Packaging failed.
    pause
    exit /b 1
)

echo [4/5] Compiling web panel ...
mkdir "build\panel-classes"
javac -encoding UTF-8 -d "build\panel-classes" panel\AgentStore.java panel\AgentPanelServer.java panel\AdminCli.java
if errorlevel 1 (
    echo [ERROR] Panel compile failed.
    pause
    exit /b 1
)

echo [5/5] Packaging PanelServer.jar ...
if exist "PanelServer.jar" del /q "PanelServer.jar"
jar --create --file PanelServer.jar --main-class panel.AgentPanelServer -C "build\panel-classes" .
if errorlevel 1 (
    echo [ERROR] Panel packaging failed.
    pause
    exit /b 1
)

echo.
echo Done:
echo   %CD%\AuthServer.jar
echo   %CD%\PanelServer.jar
echo Run server: java -jar AuthServer.jar    (run inside the server folder so data\ resolves)
echo Run panel : java -jar PanelServer.jar   (web panel)
pause
