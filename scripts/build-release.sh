#!/usr/bin/env bash
# Builds and assembles a clean local release bundle for CrowdOS 1.8.3 on Linux / macOS.
# Requires JDK 17+, Maven 3.9+, and Node.js 20 LTS (for crowdos-web Vue 3 build).
# POSIX Bash 3.2+ compatible (strict LF-only, UTF-8 no-BOM).

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"

VERSION="1.8.3"
OUTPUT_DIR="dist/crowdos-1.8"
SKIP_TESTS=0
SKIP_FRONTEND=0
NO_CLEAN_CLI=0
OFFLINE=0

SERVER_JAR_NAME="crowdos-server-1.8.3.jar"
CLI_JAR_NAME="crowdos-cli-1.8.3.jar"

usage() {
    cat <<'EOF'
Usage: build-release.sh [options]

Options:
  --version <ver>    Release version label (default: 1.8.3)
  --output <dir>     Output directory, relative to repo root or absolute (default: dist/crowdos-1.8)
  --skip-tests       Pass -DskipTests to Maven
  --skip-frontend    Skip building crowdos-web (reuse existing crowdos-server/src/main/resources/static/)
  --no-clean-cli     Build crowdos-server cleanly and reuse/package crowdos-cli without clean
  --offline          Pass -o (offline mode) to Maven (and skip npm ci when node_modules exists)
  -h, --help         Show this help message

Examples:
  ./scripts/build-release.sh --skip-tests
  ./scripts/build-release.sh --version 1.8.3 --output dist/crowdos-1.8 --no-clean-cli --offline
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help)
            usage
            exit 0
            ;;
        --version)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --version requires a value." >&2
                exit 1
            fi
            VERSION="$2"
            shift 2
            ;;
        --version=*)
            VERSION="${1#*=}"
            if [[ -z "${VERSION}" ]]; then
                echo "[ERROR] --version requires a non-empty value." >&2
                exit 1
            fi
            shift
            ;;
        --output)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --output requires a directory path." >&2
                exit 1
            fi
            OUTPUT_DIR="$2"
            shift 2
            ;;
        --output=*)
            OUTPUT_DIR="${1#*=}"
            if [[ -z "${OUTPUT_DIR}" ]]; then
                echo "[ERROR] --output requires a non-empty directory path." >&2
                exit 1
            fi
            shift
            ;;
        --skip-tests)
            SKIP_TESTS=1
            shift
            ;;
        --skip-frontend)
            SKIP_FRONTEND=1
            shift
            ;;
        --no-clean-cli)
            NO_CLEAN_CLI=1
            shift
            ;;
        --offline)
            OFFLINE=1
            shift
            ;;
        *)
            echo "[ERROR] Unknown argument: $1" >&2
            usage >&2
            exit 1
            ;;
    esac
done

if [[ ! -f "${REPO_ROOT}/pom.xml" ]]; then
    echo "[ERROR] Could not locate CrowdOS repository root (missing pom.xml in ${REPO_ROOT})." >&2
    exit 1
fi

if [[ "${OUTPUT_DIR}" == /* ]]; then
    RESOLVED_OUT="${OUTPUT_DIR}"
else
    RESOLVED_OUT="${REPO_ROOT}/${OUTPUT_DIR}"
fi
RESOLVED_OUT="${RESOLVED_OUT%/}"
while [[ "${RESOLVED_OUT}" == */. ]]; do
    RESOLVED_OUT="${RESOLVED_OUT%/.}"
done

if [[ -z "${RESOLVED_OUT}" || "${RESOLVED_OUT}" == "/" || "${RESOLVED_OUT}" == "${REPO_ROOT}" ]]; then
    echo "[ERROR] Refusing to use unsafe --output path: '${RESOLVED_OUT}'" >&2
    exit 1
fi

SHORT_VERSION="${VERSION}"
if [[ "${VERSION}" =~ ^([0-9]+\.[0-9]+) ]]; then
    SHORT_VERSION="${BASH_REMATCH[1]}"
fi
PLUGIN_ZIP_NAME="crowdos-plugin-${SHORT_VERSION}.zip"

SERVER_JAR_SRC="${REPO_ROOT}/crowdos-server/target/${SERVER_JAR_NAME}"
CLI_JAR_SRC="${REPO_ROOT}/crowdos-cli/target/${CLI_JAR_NAME}"
PLUGIN_SRC_DIR="${REPO_ROOT}/crowdos-plugin"
WEB_SRC_DIR="${REPO_ROOT}/crowdos-web"
STATIC_INDEX_FILE="${REPO_ROOT}/crowdos-server/src/main/resources/static/index.html"

if ! command -v mvn >/dev/null 2>&1; then
    echo "[ERROR] Maven ('mvn') not found in PATH. Please install Maven 3.9+ (JDK 17+) and retry." >&2
    exit 1
fi

run_npm() {
    echo "[WEB] Running: npm $*"
    (cd "${WEB_SRC_DIR}" && npm "$@")
}

run_mvn() {
    echo "[BUILD] Running: mvn $*"
    (cd "${REPO_ROOT}" && mvn "$@")
}

compute_sha256() {
    local target_file="$1"
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "${target_file}" | awk '{print tolower($1)}'
    elif command -v shasum >/dev/null 2>&1; then
        shasum -a 256 "${target_file}" | awk '{print tolower($1)}'
    elif command -v openssl >/dev/null 2>&1; then
        openssl dgst -sha256 "${target_file}" | awk '{print tolower($NF)}'
    elif command -v python3 >/dev/null 2>&1 && python3 -c 'import hashlib' >/dev/null 2>&1; then
        python3 - "${target_file}" <<'PY'
import hashlib, sys
h = hashlib.sha256()
with open(sys.argv[1], "rb") as f:
    for chunk in iter(lambda: f.read(65536), b""):
        h.update(chunk)
print(h.hexdigest().lower())
PY
    else
        echo "[ERROR] Neither sha256sum, shasum, openssl, nor python3 is available for SHA-256 checksums." >&2
        return 1
    fi
}

format_size() {
    local bytes="$1"
    awk -v b="${bytes}" 'BEGIN {
        if (b >= 1048576) {
            printf "%.2f MB", b / 1048576.0
        } else if (b >= 1024) {
            printf "%.1f KB", b / 1024.0
        } else {
            printf "%d B", b
        }
    }'
}

file_size_bytes() {
    wc -c < "$1" | awk '{print $1}'
}

create_plugin_zip() {
    local zip_path="$1"
    rm -f "${zip_path}"
    if command -v zip >/dev/null 2>&1; then
        (cd "${REPO_ROOT}" && zip -r -q "${zip_path}" crowdos-plugin -x '*.DS_Store' '*/.DS_Store' '*/Thumbs.db')
    elif command -v python3 >/dev/null 2>&1 && python3 -c 'import zipfile' >/dev/null 2>&1; then
        python3 - "${REPO_ROOT}" "${zip_path}" <<'PY'
import os, sys, zipfile
repo_root, zip_path = sys.argv[1], sys.argv[2]
plugin_dir = os.path.join(repo_root, "crowdos-plugin")
entries = []
for dirpath, dirnames, filenames in os.walk(plugin_dir):
    dirnames.sort()
    for fname in sorted(filenames):
        if fname in (".DS_Store", "Thumbs.db"):
            continue
        full = os.path.join(dirpath, fname)
        rel = os.path.relpath(full, repo_root).replace(os.sep, "/")
        entries.append((rel, full))
entries.sort(key=lambda x: x[0])
with zipfile.ZipFile(zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
    for rel, full in entries:
        zf.write(full, arcname=rel)
PY
    elif command -v jar >/dev/null 2>&1; then
        (cd "${REPO_ROOT}" && jar cfM "${zip_path}" crowdos-plugin)
    else
        echo "[ERROR] Cannot create ${PLUGIN_ZIP_NAME}: none of 'zip', 'python3', or 'jar' is available." >&2
        return 1
    fi
}

echo "========================================================================"
echo "  CrowdOS ${VERSION} Local Release Builder (POSIX Bash, JDK 17+)"
echo "  Repo Root : ${REPO_ROOT}"
echo "  Output Dir: ${RESOLVED_OUT}"
echo "  Flags     : skip_tests=${SKIP_TESTS}, skip_frontend=${SKIP_FRONTEND}, no_clean_cli=${NO_CLEAN_CLI}, offline=${OFFLINE}"
echo "========================================================================"

if [[ "${SKIP_FRONTEND}" -eq 1 ]]; then
    echo "[WEB] --skip-frontend set: reusing existing crowdos-server static assets."
elif [[ -f "${WEB_SRC_DIR}/package.json" ]]; then
    if ! command -v npm >/dev/null 2>&1; then
        echo "[ERROR] npm not found in PATH. Please install Node.js 20 LTS and retry." >&2
        exit 1
    fi
    if [[ "${OFFLINE}" -eq 1 && -d "${WEB_SRC_DIR}/node_modules" ]]; then
        echo "[WEB] --offline set and crowdos-web/node_modules exists: skipping npm ci."
    elif [[ -f "${WEB_SRC_DIR}/package-lock.json" ]]; then
        if [[ "${OFFLINE}" -eq 1 ]]; then
            run_npm ci --offline
        else
            run_npm ci
        fi
    else
        run_npm install
    fi
    run_npm run build
else
    echo "[ERROR] Missing crowdos-web/package.json at ${WEB_SRC_DIR}" >&2
    exit 1
fi

if [[ ! -f "${STATIC_INDEX_FILE}" ]]; then
    echo "[ERROR] Missing built Vue 3 static entry point: ${STATIC_INDEX_FILE}" >&2
    exit 1
fi

COMMON_ARGS=(-B)
if [[ "${OFFLINE}" -eq 1 ]]; then
    COMMON_ARGS+=(-o)
fi
if [[ "${SKIP_TESTS}" -eq 1 ]]; then
    COMMON_ARGS+=(-DskipTests)
fi

if [[ "${NO_CLEAN_CLI}" -eq 1 ]]; then
    run_mvn "${COMMON_ARGS[@]}" clean package -pl crowdos-server -am
    if [[ -f "${CLI_JAR_SRC}" ]]; then
        echo "[INFO] --no-clean-cli set: reusing existing ${CLI_JAR_SRC}"
    else
        echo "[INFO] --no-clean-cli set and ${CLI_JAR_NAME} missing: packaging crowdos-cli without 'clean'."
        run_mvn "${COMMON_ARGS[@]}" package -pl crowdos-cli -am
    fi
else
    run_mvn "${COMMON_ARGS[@]}" package
fi

if [[ ! -f "${SERVER_JAR_SRC}" ]]; then
    echo "[ERROR] Missing built server Fat JAR: ${SERVER_JAR_SRC}" >&2
    exit 1
fi
if [[ ! -f "${CLI_JAR_SRC}" ]]; then
    echo "[ERROR] Missing built CLI Fat JAR: ${CLI_JAR_SRC}" >&2
    exit 1
fi
if [[ ! -d "${PLUGIN_SRC_DIR}" ]]; then
    echo "[ERROR] Missing crowdos-plugin directory: ${PLUGIN_SRC_DIR}" >&2
    exit 1
fi

echo "[STAGE] Preparing release directory: ${RESOLVED_OUT}"
rm -rf "${RESOLVED_OUT}"
mkdir -p "${RESOLVED_OUT}/bin" "${RESOLVED_OUT}/docs"

cp "${SERVER_JAR_SRC}" "${RESOLVED_OUT}/${SERVER_JAR_NAME}"
cp "${CLI_JAR_SRC}" "${RESOLVED_OUT}/${CLI_JAR_NAME}"

PLUGIN_ZIP_PATH="${RESOLVED_OUT}/${PLUGIN_ZIP_NAME}"
echo "[STAGE] Creating cross-platform plugin archive: ${PLUGIN_ZIP_NAME}"
create_plugin_zip "${PLUGIN_ZIP_PATH}"

copy_required() {
    local src="$1"
    local dst="$2"
    if [[ ! -f "${src}" ]]; then
        echo "[ERROR] Missing required release file: ${src}" >&2
        exit 1
    fi
    cp "${src}" "${dst}"
}

copy_required "${REPO_ROOT}/crowdos-server/bin/start-server.cmd"       "${RESOLVED_OUT}/bin/start-server.cmd"
copy_required "${REPO_ROOT}/crowdos-server/bin/start-server.sh"        "${RESOLVED_OUT}/bin/start-server.sh"
copy_required "${REPO_ROOT}/crowdos-server/bin/start-server-https.cmd" "${RESOLVED_OUT}/bin/start-server-https.cmd"
copy_required "${REPO_ROOT}/crowdos-server/bin/start-server-https.sh"  "${RESOLVED_OUT}/bin/start-server-https.sh"
copy_required "${REPO_ROOT}/crowdos-cli/bin/crowdos.cmd"               "${RESOLVED_OUT}/bin/crowdos.cmd"
copy_required "${REPO_ROOT}/crowdos-cli/bin/crowdos"                   "${RESOLVED_OUT}/bin/crowdos"

chmod +x "${RESOLVED_OUT}/bin/start-server.sh" \
         "${RESOLVED_OUT}/bin/start-server-https.sh" \
         "${RESOLVED_OUT}/bin/crowdos"

copy_required "${REPO_ROOT}/docs/DATASETS_GUIDE.md"          "${RESOLVED_OUT}/docs/DATASETS_GUIDE.md"
copy_required "${REPO_ROOT}/docs/FIELD_DEPLOY_GUIDE.md"      "${RESOLVED_OUT}/docs/FIELD_DEPLOY_GUIDE.md"
copy_required "${REPO_ROOT}/docs/PLUGIN_GUIDE.md"            "${RESOLVED_OUT}/docs/PLUGIN_GUIDE.md"
copy_required "${REPO_ROOT}/docs/PRODUCTION_DEPLOY_GUIDE.md" "${RESOLVED_OUT}/docs/PRODUCTION_DEPLOY_GUIDE.md"

copy_required "${REPO_ROOT}/README.md"    "${RESOLVED_OUT}/README.md"
copy_required "${REPO_ROOT}/README_zh.md" "${RESOLVED_OUT}/README_zh.md"
if [[ -f "${REPO_ROOT}/LICENSE" ]]; then
    cp "${REPO_ROOT}/LICENSE" "${RESOLVED_OUT}/LICENSE"
fi

BUILD_UTC="$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
GIT_COMMIT="unknown"
if command -v git >/dev/null 2>&1; then
    GIT_COMMIT="$(git -C "${REPO_ROOT}" rev-parse --short HEAD 2>/dev/null || echo 'unknown')"
fi

cat > "${RESOLVED_OUT}/RELEASE_NOTES.txt" <<EOF
CrowdOS ${VERSION} Release Notes
========================================================================
Project      : CrowdOS - Ubiquitous Operating System for Crowdsourcing & MCS
Organization : CrowdOS Group, Northwestern Polytechnical University (NWPU)
Repository   : https://github.com/crowdosNWPU/CrowdOS
License      : Apache License 2.0
Build Time   : ${BUILD_UTC}
Git Commit   : ${GIT_COMMIT}

Bundle Contents
------------------------------------------------------------------------
- ${SERVER_JAR_NAME}      : All-in-one executable Spring Boot 3.3.6 live server + Vue 3 UI (JDK 17+)
- ${CLI_JAR_NAME}         : Executable CLI, interactive agent, and 11-tool Stdio MCP server (JDK 17+)
- ${PLUGIN_ZIP_NAME}      : Antigravity / Claude Code / Cursor MCP plugin bundle
- bin/                : Cross-platform HTTP, local HTTPS (keytool), and CLI scripts
- docs/               : DATASETS_GUIDE.md, FIELD_DEPLOY_GUIDE.md, PLUGIN_GUIDE.md, PRODUCTION_DEPLOY_GUIDE.md
- README.md / README_zh.md / LICENSE / SHA256SUMS.txt

CrowdOS 1.8.3 Highlights (Governance RBAC, Auto-Sandbox, Worker Wallet & Payout SPI)
------------------------------------------------------------------------
- Governance, Bilateral RBAC & Auto-Sandbox (v1.8.3, Schema v9): 4-role RBAC
  (ADMIN/REVIEWER/MEMBER/WORKER) with TaskOwnershipGuard (403 FORBIDDEN_NOT_OWNER),
  anti-self-claim (400 SELF_CLAIM_FORBIDDEN), submission-protected soft-delete
  Recycle Bin (409 TASK_HAS_SUBMISSIONS + restore/purge), global AuditLog +
  UTF-8 BOM CSV export, and visitor Auto-Sandbox isolation with TTL cleanup.
- Worker Wallet & Pluggable Payout Gateway SPI (v1.8.3, Schema v9): AES-256-GCM
  encrypted payout profiles + QR upload, mobile /worker wallet & withdrawals,
  3 CSV disbursement templates (STANDARD/CAMPUS_HR/ALIPAY_BATCH), receipt upload,
  and PayoutGatewayProvider SPI (MANUAL_OFFLINE/MOCK_SANDBOX/ALIPAY_SANDBOX) with
  4-layer PayoutRiskGuard (RBAC lock, single/daily limits, dual approval, idempotency).
- Frontend UI/UX Overhaul (v1.8.2): Spacious airy Light-first + matched Dark
  design system (unified Naive UI + Tailwind tokens, lucide-vue-next vector
  icons with zero emoji clutter, spring motion transitions & gliding pill
  controls); Fulcrum-style collapsible sidebar + Map-First dispatch with
  advanced tools menu & docked CrowdBot; Scale AI-style full-width 3-panel
  Review & inline 2D BBox Annotation Studio; Premise-style standalone mobile
  /worker App shell; and W&B + Kepler.gl crisp Research Lab.
- Field-to-Dataset & QA Workbench (v1.8.0, Schema v8): Zero-dependency HTML5
  Canvas 2D bounding-box annotator (normalized [0,1] coords + class palette),
  two-stage QA verification (requireSecondReview -> PENDING_SECOND_REVIEW ->
  APPROVED), worker rejection appeal & resolution workflow (UPHOLD/DENY +
  credibility restore), auditable frozen Payout Batches (crowdos_payout_batches,
  LOCKED -> PAID, zero double-payout, UTF-8 BOM financial CSV), 5-format AI
  training-ready dataset exports (STANDARD / YOLO / COCO / HUGGINGFACE /
  GEOPACKAGE), Python & TypeScript SDK full parity, and tightened Dependabot.
- AI Multimodal, 15-Algo OS & E2E Reliability (M11-M14): CrowdOS-VLM v2
  multimodal UI guide + strict-JSON remote VLM pre-review, 12-tool CrowdBot
  plain-language NL task dispatch & live worker pre-check, 15 built-in & Java
  SPI algorithms (8 verified @PaperReference papers incl. CCS_TA [UbiComp 2015]
  & iCrowd [IEEE TMC 2016]) + 1-click paper reproduction & statistical
  significance pack (paired t-test / Wilcoxon / Cohen's d), plus 21-item real
  Chrome CDP E2E regression suite & 500-worker / 200-task load benchmark.
- Backend Architecture Slimming & Production Ops (v1.7.0): LiveCrowdServiceImpl
  decomposed across 10 domain delegates (service.domain.*) and H2RuntimeDatabase
  across 7 JDBC repositories (persistence.*); Spring Boot Actuator + Micrometer
  Prometheus (/actuator/prometheus) + 11-panel Grafana dashboard (--profile
  monitoring); HikariCP PostgreSQL pooling & DDL-only H2 WRITE_DELAY=0; token-
  bucket API rate limiting & HTTP security headers; cross-platform backup/restore
  scripts; 2C4G Cloud VPS guide (docs/PRODUCTION_DEPLOY_GUIDE.md); CodeQL & CI.
- Open Multi-Tenant Ecosystem & Paper OS Core (v1.5.0-v1.6.0): Multi-workspace
  isolation (X-CrowdOS-Workspace), scoped crdos_live_* App API Keys, official
  zero-dep Python & TypeScript SDKs, pure-JDK AWS SigV4 S3/MinIO media storage,
  conditional visibleWhen forms, Gold Standard auto-grading + WorkerTier gating,
  TRAF polygon/polyline auto-decomposition & periodic patrol schedules, IRM
  cross-task data reuse & TSP route bundling, Kernel InterruptManager SLA
  watchdog, multimodal sensing & TRO IDW spatial heatmap.
- Modernized Stack & MCP Bridge: Eclipse Temurin JDK 17 LTS, Spring Boot 3.3.6,
  embedded H2 2.2.224 / PostgreSQL 16, Vue 3 + TypeScript + Vite + Naive UI +
  Tailwind CSS + Leaflet SPA compiled into a single zero-Node Fat JAR, plus
  GeoLife/Foursquare/Taxi adapters, offline PWA worker, webhooks & 11-tool MCP.

Quick Start
------------------------------------------------------------------------
  HTTP Live Server  : ./bin/start-server.sh   (or bin\\start-server.cmd)
  HTTPS Field Mode  : ./bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026
  CLI & MCP Server  : ./bin/crowdos algo list --papers --format md
                      ./bin/crowdos live status
                      java -jar ${CLI_JAR_NAME} mcp
  Verify Checksums  : sha256sum -c SHA256SUMS.txt
EOF

CHECKSUMS_FILE="${RESOLVED_OUT}/SHA256SUMS.txt"
: > "${CHECKSUMS_FILE}"

REL_FILES_LIST="$(cd "${RESOLVED_OUT}" && find . -type f ! -name 'SHA256SUMS.txt' | sed 's|^\./||' | LC_ALL=C sort)"

while IFS= read -r rel_path; do
    [[ -z "${rel_path}" ]] && continue
    hash_val="$(compute_sha256 "${RESOLVED_OUT}/${rel_path}")"
    printf '%s  %s\n' "${hash_val}" "${rel_path}" >> "${CHECKSUMS_FILE}"
done <<EOF
${REL_FILES_LIST}
EOF

# Self-verify SHA256SUMS.txt
VERIFIED_COUNT=0
EXPECTED_COUNT=0
MISMATCH_COUNT=0
while IFS= read -r line; do
    [[ -z "${line}" ]] && continue
    EXPECTED_COUNT=$((EXPECTED_COUNT + 1))
    expected_hash="${line%%  *}"
    rel_path="${line#*  }"
    if [[ ! -f "${RESOLVED_OUT}/${rel_path}" ]]; then
        MISMATCH_COUNT=$((MISMATCH_COUNT + 1))
        continue
    fi
    actual_hash="$(compute_sha256 "${RESOLVED_OUT}/${rel_path}")"
    if [[ "${actual_hash}" == "${expected_hash}" ]]; then
        VERIFIED_COUNT=$((VERIFIED_COUNT + 1))
    else
        MISMATCH_COUNT=$((MISMATCH_COUNT + 1))
    fi
done < "${CHECKSUMS_FILE}"

if [[ "${MISMATCH_COUNT}" -ne 0 || "${VERIFIED_COUNT}" -ne "${EXPECTED_COUNT}" ]]; then
    echo "[ERROR] SHA256SUMS.txt verification failed (verified=${VERIFIED_COUNT}, expected=${EXPECTED_COUNT}, mismatches=${MISMATCH_COUNT})." >&2
    exit 1
fi

echo ""
echo "Release Bundle Summary (${RESOLVED_OUT})"
printf '%-38s %12s  %s\n' "Artifact" "Size" "SHA-256 (prefix)"
printf '%-38s %12s  %s\n' "--------------------------------------" "------------" "--------------------"

TOTAL_BYTES=0
while IFS= read -r line; do
    [[ -z "${line}" ]] && continue
    hash_val="${line%%  *}"
    rel_path="${line#*  }"
    fbytes="$(file_size_bytes "${RESOLVED_OUT}/${rel_path}")"
    TOTAL_BYTES=$((TOTAL_BYTES + fbytes))
    hsize="$(format_size "${fbytes}")"
    printf '%-38s %12s  %.16s...\n' "${rel_path}" "${hsize}" "${hash_val}"
done < "${CHECKSUMS_FILE}"

SUMS_BYTES="$(file_size_bytes "${CHECKSUMS_FILE}")"
TOTAL_BYTES=$((TOTAL_BYTES + SUMS_BYTES))
printf '%-38s %12s  %s\n' "SHA256SUMS.txt" "$(format_size "${SUMS_BYTES}")" "(manifest)"
printf '%-38s %12s  %s\n' "--------------------------------------" "------------" "--------------------"
echo "Total: $((EXPECTED_COUNT + 1)) files ($(format_size "${TOTAL_BYTES}")) | SHA-256 Verification: OK (${VERIFIED_COUNT}/${EXPECTED_COUNT} verified)"
