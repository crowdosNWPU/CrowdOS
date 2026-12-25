#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
REPO_DIR="$(cd "${SERVER_DIR}/.." && pwd)"

JAR_NAME="crowdos-server-1.8.2.jar"
JAR_PATH=""

if [[ -f "${SERVER_DIR}/target/${JAR_NAME}" ]]; then
    JAR_PATH="${SERVER_DIR}/target/${JAR_NAME}"
elif [[ -f "${SERVER_DIR}/${JAR_NAME}" ]]; then
    JAR_PATH="${SERVER_DIR}/${JAR_NAME}"
elif [[ -f "${SCRIPT_DIR}/${JAR_NAME}" ]]; then
    JAR_PATH="${SCRIPT_DIR}/${JAR_NAME}"
fi

if [[ -f "${REPO_DIR}/pom.xml" || -f "${SERVER_DIR}/pom.xml" ]]; then
    CERT_DIR="${REPO_DIR}/crowdos-runtime-data/certs"
else
    CERT_DIR="${SERVER_DIR}/crowdos-runtime-data/certs"
fi

PORT="8443"
HOST=""
PASSCODE=""
STORAGE="JSON"
REGEN_CERT=0
EXTRA_ARGS=()

show_help() {
    cat <<'EOF'
Usage: start-server-https.sh [options] [extra Spring args...]

Options:
  --port <port>               HTTPS listen port (default: 8443)
  --host <lan-ip|hostname>    Override auto-detected LAN IPv4 address for cert SAN and banner
  --passcode <secret>         Enable field passcode auth (--crowdos.auth.enabled=true)
  --storage JSON|H2|MEMORY    Runtime storage backend (default: JSON)
  --regen-cert                Force regenerate self-signed PKCS12 keystore
  -h, --help                  Show this help message

Examples:
  ./crowdos-server/bin/start-server-https.sh
  ./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026
  ./crowdos-server/bin/start-server-https.sh --host 192.168.43.10 --regen-cert
EOF
}

is_ipv4() {
    local candidate="$1"
    if [[ ! "${candidate}" =~ ^([0-9]{1,3}\.){3}[0-9]{1,3}$ ]]; then
        return 1
    fi
    local IFS='.'
    local o1 o2 o3 o4
    read -r o1 o2 o3 o4 <<< "${candidate}"
    for oct in "${o1}" "${o2}" "${o3}" "${o4}"; do
        if (( 10#${oct} > 255 )); then
            return 1
        fi
    done
    return 0
}

is_usable_lan_ip() {
    local ip="$1"
    is_ipv4 "${ip}" || return 1
    [[ "${ip}" != 127.* ]] || return 1
    [[ "${ip}" != 169.254.* ]] || return 1
    [[ "${ip}" != 0.* ]] || return 1
    return 0
}

detect_lan_ip() {
    local ip=""

    # 1. Linux routing table primary outbound source IP
    if command -v ip >/dev/null 2>&1; then
        ip="$(ip route get 1.1.1.1 2>/dev/null | awk '{for (i = 1; i <= NF; i++) if ($i == "src" && (i + 1) <= NF) { print $(i + 1); exit }}' || true)"
        if [[ -n "${ip}" ]] && is_usable_lan_ip "${ip}"; then
            printf '%s\n' "${ip}"
            return 0
        fi

        # Offline router / hotspot fallback: inspect active non-virtual IPv4 interfaces
        ip="$(ip -4 -o addr show up scope global 2>/dev/null | awk '
            $2 !~ /^(lo|docker|br-|veth|virbr|vmnet|vboxnet|tailscale|zt|tun|tap|wg)/ {
                split($4, a, "/");
                if (a[1] !~ /^(127\.|169\.254\.)/) { print a[1]; exit }
            }' || true)"
        if [[ -n "${ip}" ]] && is_usable_lan_ip "${ip}"; then
            printf '%s\n' "${ip}"
            return 0
        fi
    fi

    # 2. Linux hostname -I
    if command -v hostname >/dev/null 2>&1; then
        local all_ips=""
        all_ips="$(hostname -I 2>/dev/null || true)"
        for cand in ${all_ips}; do
            if is_usable_lan_ip "${cand}"; then
                printf '%s\n' "${cand}"
                return 0
            fi
        done
    fi

    # 3. macOS ipconfig getifaddr (Wi-Fi en0 / Ethernet en1)
    if command -v ipconfig >/dev/null 2>&1; then
        for iface in en0 en1; do
            ip="$(ipconfig getifaddr "${iface}" 2>/dev/null || true)"
            if [[ -n "${ip}" ]] && is_usable_lan_ip "${ip}"; then
                printf '%s\n' "${ip}"
                return 0
            fi
        done
    fi

    # 4. POSIX/BSD/Linux ifconfig fallback
    if command -v ifconfig >/dev/null 2>&1; then
        ip="$(ifconfig 2>/dev/null | awk '
            /inet / {
                for (i = 1; i <= NF; i++) {
                    if ($i == "inet" && (i + 1) <= NF) {
                        cand = $(i + 1);
                        sub(/^addr:/, "", cand);
                        if (cand ~ /^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+$/ && cand !~ /^(127\.|169\.254\.|0\.)/) {
                            print cand;
                            exit;
                        }
                    }
                }
            }' || true)"
        if [[ -n "${ip}" ]] && is_usable_lan_ip "${ip}"; then
            printf '%s\n' "${ip}"
            return 0
        fi
    fi

    printf '127.0.0.1\n'
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help)
            show_help
            exit 0
            ;;
        --regen-cert)
            REGEN_CERT=1
            shift
            ;;
        --port)
            if [[ $# -lt 2 || "$2" == --* ]]; then
                echo "[ERROR] --port 需要指定端口号 / --port requires a port number." >&2
                exit 1
            fi
            PORT="$2"
            shift 2
            ;;
        --port=*)
            PORT="${1#*=}"
            if [[ -z "${PORT}" ]]; then
                echo "[ERROR] --port 需要指定端口号 / --port requires a port number." >&2
                exit 1
            fi
            shift
            ;;
        --host)
            if [[ $# -lt 2 || "$2" == --* ]]; then
                echo "[ERROR] --host 需要指定 IP 或主机名 / --host requires an IP or hostname." >&2
                exit 1
            fi
            HOST="$2"
            shift 2
            ;;
        --host=*)
            HOST="${1#*=}"
            if [[ -z "${HOST}" ]]; then
                echo "[ERROR] --host 需要指定 IP 或主机名 / --host requires an IP or hostname." >&2
                exit 1
            fi
            shift
            ;;
        --passcode)
            if [[ $# -lt 2 || "$2" == --* ]]; then
                echo "[ERROR] --passcode 需要指定非空口令 / --passcode requires a non-empty secret." >&2
                exit 1
            fi
            PASSCODE="$2"
            shift 2
            ;;
        --passcode=*)
            PASSCODE="${1#*=}"
            if [[ -z "${PASSCODE}" ]]; then
                echo "[ERROR] --passcode 需要指定非空口令 / --passcode requires a non-empty secret." >&2
                exit 1
            fi
            shift
            ;;
        --storage)
            if [[ $# -lt 2 || "$2" == --* ]]; then
                echo "[ERROR] --storage 需要指定存储类型 / --storage requires one of: JSON, H2, MEMORY." >&2
                exit 1
            fi
            STORAGE="$2"
            shift 2
            ;;
        --storage=*)
            STORAGE="${1#*=}"
            if [[ -z "${STORAGE}" ]]; then
                echo "[ERROR] --storage 需要指定存储类型 / --storage requires one of: JSON, H2, MEMORY." >&2
                exit 1
            fi
            shift
            ;;
        *)
            EXTRA_ARGS+=("$1")
            shift
            ;;
    esac
done

if [[ ! "${PORT}" =~ ^[1-9][0-9]*$ ]] || (( PORT < 1 || PORT > 65535 )); then
    echo "[ERROR] 无效端口号 / Invalid --port value (expected 1-65535): ${PORT}" >&2
    exit 1
fi

STORAGE="$(printf '%s' "${STORAGE}" | tr '[:lower:]' '[:upper:]')"
case "${STORAGE}" in
    JSON|H2|MEMORY) ;;
    *)
        echo "[ERROR] 无效存储类型 / Invalid --storage value (expected JSON, H2, or MEMORY): ${STORAGE}" >&2
        exit 1
        ;;
esac

JAVA_BIN=""
KEYTOOL_BIN=""
if [[ -n "${JAVA_HOME:-}" ]]; then
    CLEAN_JAVA_HOME="${JAVA_HOME%/}"
    if [[ -x "${CLEAN_JAVA_HOME}/bin/java" ]]; then
        JAVA_BIN="${CLEAN_JAVA_HOME}/bin/java"
    fi
    if [[ -x "${CLEAN_JAVA_HOME}/bin/keytool" ]]; then
        KEYTOOL_BIN="${CLEAN_JAVA_HOME}/bin/keytool"
    fi
fi

if [[ -z "${JAVA_BIN}" ]]; then
    JAVA_BIN="$(command -v java || true)"
fi
if [[ -z "${KEYTOOL_BIN}" ]]; then
    KEYTOOL_BIN="$(command -v keytool || true)"
fi

if [[ -z "${JAVA_BIN}" ]]; then
    echo "[ERROR] 未检测到 Java 运行环境 / Java runtime not found in JAVA_HOME or PATH." >&2
    echo "        请安装 JDK 17+ 并确保 java 命令可用。" >&2
    echo "        Please install JDK 17+ (Eclipse Temurin / OpenJDK) and configure JAVA_HOME / PATH." >&2
    exit 1
fi

if [[ -z "${KEYTOOL_BIN}" ]]; then
    echo "[ERROR] 未检测到 keytool / JDK keytool not found in JAVA_HOME/bin or PATH." >&2
    echo "        生成本地 HTTPS 自签名证书需要完整 JDK 17+ (纯 JRE 可能不含 keytool)。" >&2
    echo "        Please install a full JDK 17+ and configure JAVA_HOME so keytool is available." >&2
    exit 1
fi

if [[ -z "${JAR_PATH}" ]]; then
    echo "[ERROR] 未找到可执行 JAR: ${JAR_NAME}" >&2
    echo "[ERROR] Executable JAR not found at ${SERVER_DIR}/target/${JAR_NAME}" >&2
    echo "" >&2
    echo "请先在 CrowdOS 根目录执行打包命令 / Build first from the CrowdOS repo root:" >&2
    echo "    mvn -B clean package -pl crowdos-server -am -DskipTests" >&2
    exit 1
fi

if [[ -z "${HOST}" ]]; then
    HOST="$(detect_lan_ip)"
fi

HOST_LOWER="$(printf '%s' "${HOST}" | tr '[:upper:]' '[:lower:]')"
if [[ "${HOST}" == "127.0.0.1" ]]; then
    SAN_EXT="SAN=ip:127.0.0.1,dns:localhost"
elif is_ipv4 "${HOST}"; then
    SAN_EXT="SAN=ip:${HOST},dns:localhost,ip:127.0.0.1"
elif [[ "${HOST_LOWER}" == "localhost" ]]; then
    SAN_EXT="SAN=dns:localhost,ip:127.0.0.1"
else
    SAN_EXT="SAN=dns:${HOST},dns:localhost,ip:127.0.0.1"
fi

KEYSTORE_PATH="${CERT_DIR}/crowdos-selfsigned.p12"
SAN_FILE="${CERT_DIR}/crowdos-selfsigned.san"
KEYSTORE_PASS="crowdos-https"
KEY_ALIAS="crowdos"

NEED_CERT=0
if [[ "${REGEN_CERT}" -eq 1 || ! -f "${KEYSTORE_PATH}" || ! -f "${SAN_FILE}" ]]; then
    NEED_CERT=1
else
    CACHED_SAN="$(tr -d '\r\n' < "${SAN_FILE}" || true)"
    if [[ "${CACHED_SAN}" != "${SAN_EXT}" ]]; then
        NEED_CERT=1
    fi
fi

if [[ "${NEED_CERT}" -eq 1 ]]; then
    mkdir -p "${CERT_DIR}"
    rm -f "${KEYSTORE_PATH}" "${SAN_FILE}"

    echo "[INFO] 正在生成自签名 PKCS12 证书 / Generating self-signed PKCS12 certificate..."
    echo "       Path: ${KEYSTORE_PATH}"
    echo "       Ext:  ${SAN_EXT}"

    if ! "${KEYTOOL_BIN}" -genkeypair \
        -alias "${KEY_ALIAS}" \
        -storetype PKCS12 \
        -keyalg RSA \
        -keysize 2048 \
        -validity 365 \
        -dname "CN=CrowdOS Field Server, OU=NWPU CrowdOS, O=NWPU, C=CN" \
        -ext "${SAN_EXT}" \
        -keystore "${KEYSTORE_PATH}" \
        -storepass "${KEYSTORE_PASS}" \
        -keypass "${KEYSTORE_PASS}"; then
        rm -f "${KEYSTORE_PATH}" "${SAN_FILE}"
        echo "[ERROR] keytool 生成自签名证书失败 / Failed to generate self-signed certificate via keytool." >&2
        exit 1
    fi

    printf '%s\n' "${SAN_EXT}" > "${SAN_FILE}"
else
    echo "[INFO] 复用现有自签名证书 / Reusing existing self-signed certificate for ${SAN_EXT}"
    echo "       Path: ${KEYSTORE_PATH} (使用 --regen-cert 可强制重新生成)"
fi

if [[ -n "${PASSCODE}" ]]; then
    AUTH_STATUS="ENABLED (X-CrowdOS-Passcode / ?passcode=...)"
else
    AUTH_STATUS="DISABLED (如需外场口令保护请加 --passcode <secret>)"
fi

echo "========================================================================"
echo "  CrowdOS 2.1 Field Live Server (HTTPS / TLS Enabled)"
echo "  JAR:      ${JAR_PATH}"
echo "  Storage:  ${STORAGE}"
echo "  Auth:     ${AUTH_STATUS}"
echo "  Keystore: ${KEYSTORE_PATH}"
echo "  SAN:      ${SAN_EXT}"
echo "------------------------------------------------------------------------"
echo "  Console:  https://${HOST}:${PORT}/"
echo "  Worker:   https://${HOST}:${PORT}/worker"
echo "  OpenAPI:  https://${HOST}:${PORT}/api/v1/openapi.json"
echo "------------------------------------------------------------------------"
echo "  [手机扫码与证书信任提示 / Mobile Self-Signed Cert Tip]"
echo "  1. 打开控制台点击顶部「扫码加入」，手机扫描离线二维码接入 /worker"
echo "  2. Android Chrome: 点击「高级」->「继续前往 ${HOST} (不安全)」"
echo "  3. iOS Safari:     点击「显示详细信息」->「访问此网站」"
echo "  4. 信任证书后即可解锁手机真机 GPS 连续轨迹与后置摄像头拍照上传"
echo "========================================================================"

SPRING_ARGS=(
    "--server.port=${PORT}"
    "--server.ssl.enabled=true"
    "--server.ssl.key-store=${KEYSTORE_PATH}"
    "--server.ssl.key-store-type=PKCS12"
    "--server.ssl.key-store-password=${KEYSTORE_PASS}"
    "--server.ssl.key-alias=${KEY_ALIAS}"
    "--crowdos.storage-type=${STORAGE}"
)

if [[ -n "${PASSCODE}" ]]; then
    SPRING_ARGS+=(
        "--crowdos.auth.enabled=true"
        "--crowdos.auth.passcode=${PASSCODE}"
    )
fi

if [[ ${#EXTRA_ARGS[@]} -gt 0 ]]; then
    SPRING_ARGS+=("${EXTRA_ARGS[@]}")
fi

# shellcheck disable=SC2086
exec "${JAVA_BIN}" ${JAVA_OPTS:-} -jar "${JAR_PATH}" "${SPRING_ARGS[@]}"
