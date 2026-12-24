@echo off
setlocal enabledelayedexpansion
chcp 65001 >nul 2>&1

set "SCRIPT_DIR=%~dp0"
for %%I in ("%SCRIPT_DIR%..") do set "SERVER_DIR=%%~fI"
for %%I in ("%SERVER_DIR%\..") do set "REPO_DIR=%%~fI"

set "JAR_NAME=crowdos-server-1.7.0.jar"
set "JAR_PATH="

if exist "%SERVER_DIR%\target\%JAR_NAME%" (
    set "JAR_PATH=%SERVER_DIR%\target\%JAR_NAME%"
) else if exist "%SERVER_DIR%\%JAR_NAME%" (
    set "JAR_PATH=%SERVER_DIR%\%JAR_NAME%"
) else if exist "%SCRIPT_DIR%%JAR_NAME%" (
    set "JAR_PATH=%SCRIPT_DIR%%JAR_NAME%"
)

if exist "%REPO_DIR%\pom.xml" (
    set "CERT_DIR=%REPO_DIR%\crowdos-runtime-data\certs"
) else if exist "%SERVER_DIR%\pom.xml" (
    set "CERT_DIR=%REPO_DIR%\crowdos-runtime-data\certs"
) else (
    set "CERT_DIR=%SERVER_DIR%\crowdos-runtime-data\certs"
)

set "PORT=8443"
set "HOST="
set "PASSCODE="
set "STORAGE=JSON"
set "REGEN_CERT=0"
set "EXTRA_ARGS="

:parse_args
if "%~1"=="" goto :args_done
set "ARG=%~1"

if /i "!ARG!"=="-h" goto :show_help
if /i "!ARG!"=="--help" goto :show_help
if "!ARG!"=="/?" goto :show_help

if /i "!ARG!"=="--regen-cert" (
    set "REGEN_CERT=1"
    shift
    goto :parse_args
)

if /i "!ARG!"=="--port" (
    if "%~2"=="" goto :missing_port
    set "NEXT_ARG=%~2"
    if "!NEXT_ARG:~0,2!"=="--" goto :missing_port
    set "PORT=%~2"
    shift
    shift
    goto :parse_args
)
if /i "!ARG:~0,7!"=="--port=" (
    set "PORT=!ARG:~7!"
    if "!PORT!"=="" goto :missing_port
    shift
    goto :parse_args
)

if /i "!ARG!"=="--host" (
    if "%~2"=="" goto :missing_host
    set "NEXT_ARG=%~2"
    if "!NEXT_ARG:~0,2!"=="--" goto :missing_host
    set "HOST=%~2"
    shift
    shift
    goto :parse_args
)
if /i "!ARG:~0,7!"=="--host=" (
    set "HOST=!ARG:~7!"
    if "!HOST!"=="" goto :missing_host
    shift
    goto :parse_args
)

if /i "!ARG!"=="--passcode" (
    if "%~2"=="" goto :missing_passcode
    set "NEXT_ARG=%~2"
    if "!NEXT_ARG:~0,2!"=="--" goto :missing_passcode
    set "PASSCODE=%~2"
    shift
    shift
    goto :parse_args
)
if /i "!ARG:~0,11!"=="--passcode=" (
    set "PASSCODE=!ARG:~11!"
    if "!PASSCODE!"=="" goto :missing_passcode
    shift
    goto :parse_args
)

if /i "!ARG!"=="--storage" (
    if "%~2"=="" goto :missing_storage
    set "NEXT_ARG=%~2"
    if "!NEXT_ARG:~0,2!"=="--" goto :missing_storage
    set "STORAGE=%~2"
    shift
    shift
    goto :parse_args
)
if /i "!ARG:~0,10!"=="--storage=" (
    set "STORAGE=!ARG:~10!"
    if "!STORAGE!"=="" goto :missing_storage
    shift
    goto :parse_args
)

rem Preserve unquoted --spring.prop=value arguments split on '=' by cmd.exe
set "HAS_EQ=0"
for /f "tokens=1,* delims==" %%a in ("!ARG!") do (
    if not "%%b"=="" set "HAS_EQ=1"
)
if "!ARG:~0,2!"=="--" if "!HAS_EQ!"=="0" (
    if not "%~2"=="" (
        set "NEXT_ARG=%~2"
        if not "!NEXT_ARG:~0,2!"=="--" (
            set "EXTRA_ARGS=!EXTRA_ARGS! "!ARG!=%~2""
            shift
            shift
            goto :parse_args
        )
    )
)

set "EXTRA_ARGS=!EXTRA_ARGS! "!ARG!""
shift
goto :parse_args

:args_done
rem Validate --port
for /f "delims=0123456789" %%C in ("%PORT%") do goto :invalid_port
if "%PORT:~0,1%"=="0" goto :invalid_port
set /a "PORT_NUM=PORT" 2>nul
if !PORT_NUM! LSS 1 goto :invalid_port
if !PORT_NUM! GTR 65535 goto :invalid_port

rem Validate and normalize --storage
if /i "%STORAGE%"=="JSON" (
    set "STORAGE=JSON"
) else if /i "%STORAGE%"=="H2" (
    set "STORAGE=H2"
) else if /i "%STORAGE%"=="MEMORY" (
    set "STORAGE=MEMORY"
) else (
    goto :invalid_storage
)

rem Locate java.exe and keytool.exe (prefer JAVA_HOME, fallback to PATH)
set "JAVA_BIN="
set "KEYTOOL_BIN="
if defined JAVA_HOME (
    set "CLEAN_JAVA_HOME=%JAVA_HOME%"
    if "!CLEAN_JAVA_HOME:~-1!"=="\" set "CLEAN_JAVA_HOME=!CLEAN_JAVA_HOME:~0,-1!"
    if exist "!CLEAN_JAVA_HOME!\bin\java.exe" set "JAVA_BIN=!CLEAN_JAVA_HOME!\bin\java.exe"
    if exist "!CLEAN_JAVA_HOME!\bin\keytool.exe" set "KEYTOOL_BIN=!CLEAN_JAVA_HOME!\bin\keytool.exe"
)
if not defined JAVA_BIN (
    for /f "delims=" %%J in ('where java 2^>nul') do if not defined JAVA_BIN set "JAVA_BIN=%%J"
)
if not defined KEYTOOL_BIN (
    for /f "delims=" %%K in ('where keytool 2^>nul') do if not defined KEYTOOL_BIN set "KEYTOOL_BIN=%%K"
)

if not defined JAVA_BIN goto :no_java
if not defined KEYTOOL_BIN goto :no_keytool
if "%JAR_PATH%"=="" goto :no_jar

rem Auto-detect primary LAN IPv4 address if --host was not given
if not defined HOST (
    for /f "usebackq delims=" %%I in (`powershell -NoProfile -ExecutionPolicy Bypass -Command "$bad = 'vEthernet|WSL|Hyper-V|Docker|VMware|VMnet|VirtualBox|Loopback|Tailscale|ZeroTier|Bluetooth|Teredo|isatap|Npcap|Clash|Mihomo|Meta|Wintun|WireGuard|TAP|TUN'; $ip = $null; try { $routes = Get-NetRoute -DestinationPrefix '0.0.0.0/0' -ErrorAction SilentlyContinue | Sort-Object { $_.RouteMetric + $_.InterfaceMetric }; foreach ($r in $routes) { $a = Get-NetIPAddress -InterfaceIndex $r.InterfaceIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue | Where-Object { $_.IPAddress -notmatch '^(127\.|169\.254\.)' -and $_.InterfaceAlias -notmatch $bad } | Select-Object -First 1; if ($a) { $ip = $a.IPAddress; break } } } catch {}; if (-not $ip) { try { $ip = (Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue | Where-Object { $_.IPAddress -match '^(192\.168\.|10\.|172\.(1[6-9]|2[0-9]|3[0-1])\.)' -and $_.InterfaceAlias -notmatch $bad } | Sort-Object { if ($_.InterfaceAlias -match 'Wi-Fi|WLAN|Wireless') { 0 } else { 1 } }, InterfaceMetric | Select-Object -First 1).IPAddress } catch {} }; if ($ip) { Write-Output $ip }" 2^>nul`) do (
        if not defined HOST set "HOST=%%I"
    )
)

rem Fallback to ipconfig if PowerShell detection returned empty
if not defined HOST (
    for /f "tokens=2 delims=:" %%I in ('ipconfig 2^>nul ^| findstr /i "IPv4"') do (
        if not defined HOST (
            for /f "tokens=1 delims=( " %%A in ("%%I") do (
                set "CAND=%%A"
                if not "!CAND:~0,4!"=="127." if not "!CAND:~0,8!"=="169.254." set "HOST=!CAND!"
            )
        )
    )
)

if not defined HOST set "HOST=127.0.0.1"

rem Determine whether HOST is an IPv4 address or DNS hostname for X.509 SAN
set "IS_IPV4=0"
for /f "tokens=1,2,3,4,5 delims=." %%a in ("%HOST%") do (
    if not "%%d"=="" if "%%e"=="" (
        set "OCT_OK=1"
        for %%O in (%%a %%b %%c %%d) do (
            for /f "delims=0123456789" %%X in ("%%O") do set "OCT_OK=0"
        )
        if "!OCT_OK!"=="1" set "IS_IPV4=1"
    )
)

if "%HOST%"=="127.0.0.1" (
    set "SAN_EXT=SAN=ip:127.0.0.1,dns:localhost"
) else if "%IS_IPV4%"=="1" (
    set "SAN_EXT=SAN=ip:%HOST%,dns:localhost,ip:127.0.0.1"
) else if /i "%HOST%"=="localhost" (
    set "SAN_EXT=SAN=dns:localhost,ip:127.0.0.1"
) else (
    set "SAN_EXT=SAN=dns:%HOST%,dns:localhost,ip:127.0.0.1"
)

set "KEYSTORE_PATH=%CERT_DIR%\crowdos-selfsigned.p12"
set "SAN_FILE=%CERT_DIR%\crowdos-selfsigned.san"
set "KEYSTORE_PASS=crowdos-https"
set "KEY_ALIAS=crowdos"

set "NEED_CERT=0"
if "%REGEN_CERT%"=="1" set "NEED_CERT=1"
if not exist "%KEYSTORE_PATH%" set "NEED_CERT=1"
if not exist "%SAN_FILE%" set "NEED_CERT=1"

if "%NEED_CERT%"=="0" (
    set "CACHED_SAN="
    set /p "CACHED_SAN=" < "%SAN_FILE%"
    if not "!CACHED_SAN!"=="%SAN_EXT%" set "NEED_CERT=1"
)

if "%NEED_CERT%"=="1" (
    if not exist "%CERT_DIR%" mkdir "%CERT_DIR%"
    if exist "%KEYSTORE_PATH%" del /f /q "%KEYSTORE_PATH%" >nul 2>&1
    if exist "%SAN_FILE%" del /f /q "%SAN_FILE%" >nul 2>&1

    echo [INFO] 正在生成自签名 PKCS12 证书 / Generating self-signed PKCS12 certificate...
    echo        Path: %KEYSTORE_PATH%
    echo        Ext:  %SAN_EXT%

    "%KEYTOOL_BIN%" -genkeypair ^
        -alias %KEY_ALIAS% ^
        -storetype PKCS12 ^
        -keyalg RSA ^
        -keysize 2048 ^
        -validity 365 ^
        -dname "CN=CrowdOS Field Server, OU=NWPU CrowdOS, O=NWPU, C=CN" ^
        -ext "%SAN_EXT%" ^
        -keystore "%KEYSTORE_PATH%" ^
        -storepass %KEYSTORE_PASS% ^
        -keypass %KEYSTORE_PASS%
    if errorlevel 1 goto :keytool_failed

    >"%SAN_FILE%" echo(%SAN_EXT%
) else (
    echo [INFO] 复用现有自签名证书 / Reusing existing self-signed certificate for %SAN_EXT%
    echo        Path: %KEYSTORE_PATH% ^(使用 --regen-cert 可强制重新生成^)
)

set "AUTH_STATUS=DISABLED (如需外场口令保护请加 --passcode <secret>)"
if defined PASSCODE set "AUTH_STATUS=ENABLED (X-CrowdOS-Passcode / ?passcode=...)"

echo ========================================================================
echo   CrowdOS 2.1 Field Live Server (HTTPS / TLS Enabled)
echo   JAR:      %JAR_PATH%
echo   Storage:  %STORAGE%
echo   Auth:     %AUTH_STATUS%
echo   Keystore: %KEYSTORE_PATH%
echo   SAN:      %SAN_EXT%
echo ------------------------------------------------------------------------
echo   Console:  https://%HOST%:%PORT%/
echo   Worker:   https://%HOST%:%PORT%/worker
echo   OpenAPI:  https://%HOST%:%PORT%/api/v1/openapi.json
echo ------------------------------------------------------------------------
echo   [手机扫码与证书信任提示 / Mobile Self-Signed Cert Tip]
echo   1. 打开控制台点击顶部「扫码加入」，手机扫描离线二维码接入 /worker
echo   2. Android Chrome: 点击「高级」-^>「继续前往 %HOST% (不安全)」
echo   3. iOS Safari:     点击「显示详细信息」-^>「访问此网站」
echo   4. 信任证书后即可解锁手机真机 GPS 连续轨迹与后置摄像头拍照上传
echo ========================================================================

if defined PASSCODE (
    "%JAVA_BIN%" %JAVA_OPTS% -jar "%JAR_PATH%" ^
        --server.port=%PORT% ^
        --server.ssl.enabled=true ^
        "--server.ssl.key-store=%KEYSTORE_PATH%" ^
        --server.ssl.key-store-type=PKCS12 ^
        --server.ssl.key-store-password=%KEYSTORE_PASS% ^
        --server.ssl.key-alias=%KEY_ALIAS% ^
        --crowdos.storage-type=%STORAGE% ^
        --crowdos.auth.enabled=true ^
        "--crowdos.auth.passcode=%PASSCODE%" ^
        %EXTRA_ARGS%
) else (
    "%JAVA_BIN%" %JAVA_OPTS% -jar "%JAR_PATH%" ^
        --server.port=%PORT% ^
        --server.ssl.enabled=true ^
        "--server.ssl.key-store=%KEYSTORE_PATH%" ^
        --server.ssl.key-store-type=PKCS12 ^
        --server.ssl.key-store-password=%KEYSTORE_PASS% ^
        --server.ssl.key-alias=%KEY_ALIAS% ^
        --crowdos.storage-type=%STORAGE% ^
        %EXTRA_ARGS%
)
exit /b %ERRORLEVEL%

:show_help
echo Usage: start-server-https.cmd [options] [extra Spring args...]
echo.
echo Options:
echo   --port ^<port^>               HTTPS listen port ^(default: 8443^)
echo   --host ^<lan-ip^|hostname^>    Override auto-detected LAN IPv4 address for cert SAN and banner
echo   --passcode ^<secret^>         Enable field passcode auth ^(--crowdos.auth.enabled=true^)
echo   --storage JSON^|H2^|MEMORY    Runtime storage backend ^(default: JSON^)
echo   --regen-cert                Force regenerate self-signed PKCS12 keystore
echo   -h, --help                  Show this help message
echo.
echo Examples:
echo   crowdos-server\bin\start-server-https.cmd
echo   crowdos-server\bin\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026
echo   crowdos-server\bin\start-server-https.cmd --host 192.168.43.10 --regen-cert
exit /b 0

:missing_port
echo [ERROR] --port 需要指定端口号 / --port requires a port number.
exit /b 1

:invalid_port
echo [ERROR] 无效端口号 / Invalid --port value ^(expected 1-65535^): %PORT%
exit /b 1

:missing_host
echo [ERROR] --host 需要指定 IP 或主机名 / --host requires an IP or hostname.
exit /b 1

:missing_passcode
echo [ERROR] --passcode 需要指定非空口令 / --passcode requires a non-empty secret.
exit /b 1

:missing_storage
echo [ERROR] --storage 需要指定存储类型 / --storage requires one of: JSON, H2, MEMORY.
exit /b 1

:invalid_storage
echo [ERROR] 无效存储类型 / Invalid --storage value ^(expected JSON, H2, or MEMORY^): %STORAGE%
exit /b 1

:no_java
echo [ERROR] 未检测到 Java 运行环境 / Java runtime not found in JAVA_HOME or PATH.
echo         请安装 JDK 17+ 并配置 JAVA_HOME 与 PATH。
echo         Please install JDK 17+ ^(Eclipse Temurin / OpenJDK^) and configure JAVA_HOME / PATH.
exit /b 1

:no_keytool
echo [ERROR] 未检测到 keytool.exe / JDK keytool not found in JAVA_HOME\bin or PATH.
echo         生成本地 HTTPS 自签名证书需要完整 JDK 17+ ^(纯 JRE 可能不含 keytool^)。
echo         Please install a full JDK 17+ and set JAVA_HOME so keytool is available.
exit /b 1

:no_jar
echo [ERROR] 未找到可执行 JAR: %JAR_NAME%
echo [ERROR] Executable JAR not found: %SERVER_DIR%\target\%JAR_NAME%
echo.
echo 请先在 CrowdOS 根目录执行打包命令 / Build first from the CrowdOS repo root:
echo     mvn -B clean package -pl crowdos-server -am -DskipTests
exit /b 1

:keytool_failed
if exist "%KEYSTORE_PATH%" del /f /q "%KEYSTORE_PATH%" >nul 2>&1
if exist "%SAN_FILE%" del /f /q "%SAN_FILE%" >nul 2>&1
echo [ERROR] keytool 生成自签名证书失败 / Failed to generate self-signed certificate via keytool.
exit /b 1
