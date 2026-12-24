#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SERVER_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
JAR_NAME="crowdos-server-1.7.0.jar"
JAR_PATH=""

if [[ -f "${SERVER_DIR}/target/${JAR_NAME}" ]]; then
    JAR_PATH="${SERVER_DIR}/target/${JAR_NAME}"
elif [[ -f "${SERVER_DIR}/${JAR_NAME}" ]]; then
    JAR_PATH="${SERVER_DIR}/${JAR_NAME}"
elif [[ -f "${SCRIPT_DIR}/${JAR_NAME}" ]]; then
    JAR_PATH="${SCRIPT_DIR}/${JAR_NAME}"
fi

if ! command -v java >/dev/null 2>&1; then
    echo "[ERROR] 未检测到 Java 运行环境 / Java runtime not found in PATH." >&2
    echo "        请安装 JDK/JRE 17+ 并确保 java 命令可用。" >&2
    echo "        Please install Java 17+ (Eclipse Temurin / OpenJDK) and add it to PATH." >&2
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

echo "========================================================================"
echo "  CrowdOS 2.1 Live Server"
echo "  JAR:     ${JAR_PATH}"
echo "  Console: http://localhost:8080/"
echo "  Worker:  http://localhost:8080/worker"
echo "  OpenAPI: http://localhost:8080/api/v1/openapi.json"
echo "========================================================================"

# shellcheck disable=SC2086
exec java ${JAVA_OPTS:-} -jar "${JAR_PATH}" "$@"
