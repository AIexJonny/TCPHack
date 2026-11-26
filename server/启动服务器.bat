@echo off
setlocal
cd /d "%~dp0"
title TCP Client Auth Server

echo ============================================
echo  TCP Client Auth Server
echo ============================================
echo.
echo   [1] Run packaged JAR      (fast, recommended)
echo   [2] Compile and run       (when source changed)
echo   [3] Rebuild JAR then run
echo.
echo [INFO] Java runtime in PATH: (need 17 or newer)
java -version 2^>^&1
echo.
choice /c 123 /m "Select"
echo.

if errorlevel 3 goto rebuild
if errorlevel 2 goto fromsource
goto fromjar

:fromjar
if not exist "AuthServer.jar" (
    echo [INFO] AuthServer.jar not found, compiling from source instead.
    goto fromsource
)
echo Starting AuthServer.jar on port 10407 ...
java "-Dfile.encoding=UTF-8" -jar AuthServer.jar
goto end

:fromsource
where javac >nul 2>nul
if errorlevel 1 (
    echo [ERROR] javac not found. Install JDK 17 or newer and add it to PATH.
    pause
    exit /b 1
)
if not exist "build\classes" mkdir "build\classes"
echo Compiling ...
javac -encoding UTF-8 --release 17 -sourcepath "..\src\main\java" -d "build\classes" TransportCrypto.java AuthServer.java
if errorlevel 1 (
    echo [ERROR] Compile failed.
    pause
    exit /b 1
)
echo Starting on port 10407 ...
java "-Dfile.encoding=UTF-8" -cp "build\classes" AuthServer
goto end

:rebuild
echo Rebuilding AuthServer.jar ...
if exist "build" rmdir /s /q "build"
mkdir "build\classes"
javac -encoding UTF-8 --release 17 -sourcepath "..\src\main\java" -d "build\classes" TransportCrypto.java AuthServer.java
if errorlevel 1 (
    echo [ERROR] Compile failed.
    pause
    exit /b 1
)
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
echo Starting AuthServer.jar on port 10407 ...
java "-Dfile.encoding=UTF-8" -jar AuthServer.jar
goto end

:end
pause
