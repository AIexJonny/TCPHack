@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0"

set ROOT=%~dp0..
set AUTHSRC=%~dp0..\..\src\main\java\team\tcp\auth
set SRCCLS=%ROOT%\build\classes

if not exist "out" mkdir out

echo ============================================
echo  1/3 Compile server and tests
echo ============================================
if not exist "%SRCCLS%" (
    echo Compiling server sources ...
    if not exist "%ROOT%\build\classes" mkdir "%ROOT%\build\classes"
    javac -encoding UTF-8 -d "%SRCCLS%" "%ROOT%\TransportCrypto.java" "%ROOT%\AuthServer.java"
    if errorlevel 1 ( echo [ERROR] server compile failed & pause & exit /b 1 )
)

javac -encoding UTF-8 -cp "%SRCCLS%" -d out "%AUTHSRC%\TransportCrypto.java" CryptoInteropTest.java EncryptedLinkTest.java ServerLogicTest.java
if errorlevel 1 ( echo [ERROR] test compile failed & pause & exit /b 1 )

echo.
echo ============================================
echo  2/3 Core logic tests (no server needed)
echo ============================================
java "-Dfile.encoding=UTF-8" -cp out ServerLogicTest
if errorlevel 1 ( echo [FAILED] logic tests & pause & exit /b 1 )

echo.
echo ============================================
echo  3/3 Crypto interop tests (no server needed)
echo ============================================
java "-Dfile.encoding=UTF-8" -cp "out;%SRCCLS%" CryptoInteropTest
if errorlevel 1 ( echo [FAILED] interop tests & pause & exit /b 1 )

echo.
echo ============================================
echo  Encrypted link test needs the server running
echo ============================================
choice /c YN /m "Run encrypted link test now (start the server first)"
if errorlevel 2 goto done

for /f "tokens=1,2 delims==" %%a in ('findstr /b "authToken" "%ROOT%\data\secrets.properties"') do set TOKEN=%%b
if not defined TOKEN ( echo [ERROR] authToken not found in data\secrets.properties & pause & exit /b 1 )
java "-Dfile.encoding=UTF-8" -cp "out;%SRCCLS%" EncryptedLinkTest !TOKEN!
if errorlevel 1 ( echo [FAILED] link test & pause & exit /b 1 )

:done
echo.
echo All tests finished.
pause
