@echo off
setlocal
cd /d "%~dp0"
title Build AuthServer.jar

where javac >nul 2>nul
if errorlevel 1 (
    echo [ERROR] javac not found. Install JDK 17 or newer and add it to PATH.
    pause
    exit /b 1
)

echo [1/4] Cleaning build directory ...
if exist "build" rmdir /s /q "build"
mkdir "build\classes"

echo [2/4] Compiling sources ...
rem -sourcepath must point to src\main\java: AuthServer imports team.tcp.auth.payload.*,
rem and javac cannot resolve it without this source path.
rem --release 17: the production box runs Java 17 (class file 61). Without it javac emits class 65 and the jar dies with UnsupportedClassVersionError.
javac -encoding UTF-8 --release 17 -sourcepath "..\src\main\java" -d "build\classes" TransportCrypto.java AuthServer.java WorkshopServer.java
if errorlevel 1 (
    echo [ERROR] Compile failed.
    pause
    exit /b 1
)

echo [3/4] Writing MANIFEST.MF ...
> "build\MANIFEST.MF" (
    echo Manifest-Version: 1.0
    echo Main-Class: AuthServer
    echo Implementation-Title: TCP Client Auth Server
    echo Implementation-Version: 1.0
)
rem MANIFEST must end with a blank line
>> "build\MANIFEST.MF" echo.

echo [4/4] Packaging AuthServer.jar ...
if exist "AuthServer.jar" del /q "AuthServer.jar"
jar --create --file AuthServer.jar --manifest "build\MANIFEST.MF" -C "build\classes" .
if errorlevel 1 (
    echo [ERROR] Packaging failed.
    pause
    exit /b 1
)

echo.
echo Done: %CD%\AuthServer.jar
echo Run with: java -jar AuthServer.jar
echo NOTE: run inside the server folder so that data\ resolves correctly.
pause
