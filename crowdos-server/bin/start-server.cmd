@echo off
setlocal enabledelayedexpansion
chcp 65001 >nul 2>&1

set "SCRIPT_DIR=%~dp0"
set "SERVER_DIR=%SCRIPT_DIR%.."
set "JAR_NAME=crowdos-server-1.8.0.jar"
set "JAR_PATH="

if exist "%SERVER_DIR%\target\%JAR_NAME%" (
    set "JAR_PATH=%SERVER_DIR%\target\%JAR_NAME%"
) else if exist "%SERVER_DIR%\%JAR_NAME%" (
    set "JAR_PATH=%SERVER_DIR%\%JAR_NAME%"
) else if exist "%SCRIPT_DIR%%JAR_NAME%" (
    set "JAR_PATH=%SCRIPT_DIR%%JAR_NAME%"
)

where java >nul 2>&1
if errorlevel 1 (
    echo [ERROR] 未检测到 Java 运行环境 / Java runtime not found in PATH.
    echo         请安装 JDK/JRE 17+ 并配置 JAVA_HOME 与 PATH。
    echo         Please install Java 17+ ^(Eclipse Temurin / OpenJDK^) and ensure 'java' is on PATH.
    exit /b 1
)

if "%JAR_PATH%"=="" (
    echo [ERROR] 未找到可执行 JAR: %JAR_NAME%
    echo [ERROR] Executable JAR not found: %SERVER_DIR%\target\%JAR_NAME%
    echo.
    echo 请先在 CrowdOS 根目录执行打包命令 / Build first from the CrowdOS repo root:
    echo     mvn -B clean package -pl crowdos-server -am -DskipTests
    exit /b 1
)

echo ========================================================================
echo   CrowdOS 2.1 Live Server
echo   JAR:     %JAR_PATH%
echo   Console: http://localhost:8080/
echo   Worker:  http://localhost:8080/worker
echo   OpenAPI: http://localhost:8080/api/v1/openapi.json
echo ========================================================================

java %JAVA_OPTS% -jar "%JAR_PATH%" %*
exit /b %ERRORLEVEL%
