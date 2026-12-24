#!/usr/bin/env bash
# Installs the CrowdOS Antigravity/MCP plugin bundle into ~/.gemini/config/plugins/crowdos
# and substitutes ${CROWDOS_CLI_JAR} in mcp_config.json with the exact absolute Fat JAR path.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PLUGIN_SOURCE_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
REPO_ROOT="$(cd "${PLUGIN_SOURCE_DIR}/.." && pwd)"

JAR_PATH="${REPO_ROOT}/crowdos-cli/target/crowdos-cli-1.6.0.jar"
TARGET_DIR="${HOME}/.gemini/config/plugins/crowdos"

usage() {
  cat <<EOF
Usage: $(basename "$0") [--jar <path-to-crowdos-cli-jar>] [--target <plugin-install-dir>]

Options:
  --jar <path>     Override path to crowdos-cli-1.6.0.jar
                   (default: ${JAR_PATH})
  --target <dir>   Override destination directory
                   (default: ${TARGET_DIR})
  -h, --help       Show this help message
EOF
}

while [[ $# -gt 0 ]]; do
  case "$1" in
    --jar)
      if [[ $# -lt 2 ]]; then
        echo "Error: --jar requires a path argument" >&2
        exit 1
      fi
      JAR_PATH="$2"
      shift 2
      ;;
    --target)
      if [[ $# -lt 2 ]]; then
        echo "Error: --target requires a directory argument" >&2
        exit 1
      fi
      TARGET_DIR="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "Error: unknown argument '$1'" >&2
      usage >&2
      exit 1
      ;;
  esac
done

if [[ ! -f "${JAR_PATH}" ]]; then
  cat >&2 <<EOF
Error: CrowdOS CLI Fat JAR not found at:
  ${JAR_PATH}

Build it first from the CrowdOS repository root:
  cd "${REPO_ROOT}"
  mvn -B package -pl crowdos-cli -am
EOF
  exit 1
fi

ABS_JAR_PATH="$(cd "$(dirname "${JAR_PATH}")" && pwd)/$(basename "${JAR_PATH}")"

echo "Installing CrowdOS plugin..."
echo "  Source : ${PLUGIN_SOURCE_DIR}"
echo "  Target : ${TARGET_DIR}"
echo "  CLI JAR: ${ABS_JAR_PATH}"

mkdir -p "${TARGET_DIR}"

BUNDLE_ITEMS=(
  "plugin.json"
  "README.md"
  "mcp_config.json"
  "assets"
  "skills"
  "agents"
  "rules"
)

for item in "${BUNDLE_ITEMS[@]}"; do
  src="${PLUGIN_SOURCE_DIR}/${item}"
  dst="${TARGET_DIR}/${item}"
  if [[ ! -e "${src}" ]]; then
    echo "Error: missing expected plugin file or directory: ${src}" >&2
    exit 1
  fi
  rm -rf "${dst}"
  cp -R "${src}" "${dst}"
done

INSTALLED_MCP="${TARGET_DIR}/mcp_config.json"

if command -v python3 >/dev/null 2>&1; then
  python3 - "${INSTALLED_MCP}" "${ABS_JAR_PATH}" "${TARGET_DIR}/plugin.json" <<'PY'
import json
import sys

mcp_path, jar_path, plugin_path = sys.argv[1], sys.argv[2], sys.argv[3]

with open(mcp_path, "r", encoding="utf-8") as f:
    data = json.load(f)

server = data.get("mcpServers", {}).get("crowdos-mcp")
if not isinstance(server, dict) or not isinstance(server.get("args"), list):
    raise SystemExit("Unexpected mcp_config.json schema: missing mcpServers.crowdos-mcp.args")

server["args"] = [
    a.replace("${CROWDOS_CLI_JAR}", jar_path) if isinstance(a, str) else a
    for a in server["args"]
]

with open(mcp_path, "w", encoding="utf-8") as f:
    json.dump(data, f, indent=2, ensure_ascii=False)
    f.write("\n")

# Verify both JSON manifests parse cleanly
with open(plugin_path, "r", encoding="utf-8") as f:
    json.load(f)
with open(mcp_path, "r", encoding="utf-8") as f:
    json.load(f)
PY
else
  # Safe JSON-escaped fallback when python3 is unavailable
  ESCAPED_JAR="${ABS_JAR_PATH//\\/\\\\}"
  ESCAPED_JAR="${ESCAPED_JAR//\"/\\\"}"
  TMP_MCP="${INSTALLED_MCP}.tmp"
  CROWDOS_ESCAPED_JAR="${ESCAPED_JAR}" awk '{
    jar = ENVIRON["CROWDOS_ESCAPED_JAR"]
    token = "${CROWDOS_CLI_JAR}"
    tlen = length(token)
    idx = index($0, token)
    while (idx > 0) {
      $0 = substr($0, 1, idx - 1) jar substr($0, idx + tlen)
      idx = index($0, token)
    }
    print
  }' "${INSTALLED_MCP}" > "${TMP_MCP}"
  mv "${TMP_MCP}" "${INSTALLED_MCP}"
fi

echo ""
echo "CrowdOS plugin installed successfully!"
echo "  Plugin manifest : ${TARGET_DIR}/plugin.json"
echo "  MCP server      : crowdos-mcp -> java -jar ${ABS_JAR_PATH} mcp"
echo ""
echo "Next steps:"
echo "  1. Open Antigravity -> Customizations / Plugins and verify 'CrowdOS' (dir: crowdos) is enabled."
echo "  2. Refresh the plugin list (or restart the desktop app if the UI cache has not picked up the new folder yet)."
