@echo off
setlocal enabledelayedexpansion

set "SCRIPT_DIR=%~dp0"
if defined CROWDOS_CLI_JAR (
    set "JAR_PATH=%CROWDOS_CLI_JAR%"
) else if exist "%SCRIPT_DIR%..\target\crowdos-cli-1.5.0.jar" (
    set "JAR_PATH=%SCRIPT_DIR%..\target\crowdos-cli-1.5.0.jar"
) else if exist "%SCRIPT_DIR%..\crowdos-cli-1.5.0.jar" (
    set "JAR_PATH=%SCRIPT_DIR%..\crowdos-cli-1.5.0.jar"
) else if exist "%SCRIPT_DIR%crowdos-cli-1.5.0.jar" (
    set "JAR_PATH=%SCRIPT_DIR%crowdos-cli-1.5.0.jar"
) else (
    echo [ERROR] Could not locate crowdos-cli-1.5.0.jar. >&2
    echo         Build it first with: mvn -B package -pl crowdos-cli -am >&2
    exit /b 1
)

java -Dfile.encoding=UTF-8 -jar "%JAR_PATH%" %*
exit /b %ERRORLEVEL%
