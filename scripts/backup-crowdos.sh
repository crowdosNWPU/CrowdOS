#!/usr/bin/env bash
# CrowdOS v1.7.0 Automated Backup Utility (POSIX / Bash 3.2+)
# Safely snapshots runtime data (H2 DB, media/, agent-memo.json, server-state.json)
# and optional PostgreSQL dump into a verified .tar.gz archive with .sha256 & retention pruning.
# Strict LF-only, UTF-8 no-BOM.

set -euo pipefail

CROWDOS_VERSION="1.7.0"
DATA_DIR="./crowdos-runtime-data"
OUTPUT_DIR="./backups"
RETAIN=7
PG_URL=""

usage() {
    cat <<'EOF'
Usage: backup-crowdos.sh [options]

Options:
  --data-dir <dir>     CrowdOS runtime data directory (default: ./crowdos-runtime-data)
  --output-dir <dir>   Backup output directory (default: ./backups)
  --retain <count>     Number of most recent backups to keep (default: 7, min: 1)
  --pg-url <url>       Optional PostgreSQL URL (postgres://... or jdbc:postgresql://...)
                       Runs pg_dump into postgres-dump.sql inside the backup bundle
  -h, --help           Show this help message

Examples:
  ./scripts/backup-crowdos.sh
  ./scripts/backup-crowdos.sh --data-dir /opt/crowdos/crowdos-runtime-data --output-dir /opt/crowdos/backups --retain 14
  ./scripts/backup-crowdos.sh --pg-url "postgresql://crowdos:secret@127.0.0.1:5432/crowdos" --retain 14
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help)
            usage
            exit 0
            ;;
        --data-dir)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --data-dir requires a directory path." >&2
                exit 1
            fi
            DATA_DIR="$2"
            shift 2
            ;;
        --data-dir=*)
            DATA_DIR="${1#*=}"
            if [[ -z "${DATA_DIR}" ]]; then
                echo "[ERROR] --data-dir requires a non-empty path." >&2
                exit 1
            fi
            shift
            ;;
        --output-dir)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --output-dir requires a directory path." >&2
                exit 1
            fi
            OUTPUT_DIR="$2"
            shift 2
            ;;
        --output-dir=*)
            OUTPUT_DIR="${1#*=}"
            if [[ -z "${OUTPUT_DIR}" ]]; then
                echo "[ERROR] --output-dir requires a non-empty path." >&2
                exit 1
            fi
            shift
            ;;
        --retain)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --retain requires a positive integer." >&2
                exit 1
            fi
            RETAIN="$2"
            shift 2
            ;;
        --retain=*)
            RETAIN="${1#*=}"
            shift
            ;;
        --pg-url)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --pg-url requires a PostgreSQL connection URL." >&2
                exit 1
            fi
            PG_URL="$2"
            shift 2
            ;;
        --pg-url=*)
            PG_URL="${1#*=}"
            shift
            ;;
        *)
            echo "[ERROR] Unknown argument: $1" >&2
            usage >&2
            exit 1
            ;;
    esac
done

if ! [[ "${RETAIN}" =~ ^[0-9]+$ ]] || [[ "${RETAIN}" -lt 1 ]]; then
    echo "[ERROR] --retain must be an integer >= 1 (got: '${RETAIN}')." >&2
    exit 1
fi

if ! command -v tar >/dev/null 2>&1; then
    echo "[ERROR] Required command 'tar' not found in PATH." >&2
    exit 1
fi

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
        echo "[ERROR] No SHA-256 tool found (need sha256sum, shasum, openssl, or python3)." >&2
        return 1
    fi
}

file_size_bytes() {
    wc -c < "$1" | awk '{print $1}'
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

json_escape() {
    local s="$1"
    s="${s//\\/\\\\}"
    s="${s//\"/\\\"}"
    s="${s//$'\t'/\\t}"
    s="${s//$'\r'/\\r}"
    s="${s//$'\n'/\\n}"
    printf '%s' "${s}"
}

redact_pg_url() {
    printf '%s' "$1" | sed -E 's|(://[^:/@]+):[^@]*@|\1:***@|'
}

if [[ ! -d "${DATA_DIR}" && -z "${PG_URL}" ]]; then
    echo "[ERROR] Data directory does not exist: ${DATA_DIR}" >&2
    exit 1
fi

mkdir -p "${OUTPUT_DIR}"
RESOLVED_OUTPUT_DIR="$(cd "${OUTPUT_DIR}" && pwd)"
RESOLVED_DATA_DIR="${DATA_DIR}"
if [[ -d "${DATA_DIR}" ]]; then
    RESOLVED_DATA_DIR="$(cd "${DATA_DIR}" && pwd)"
fi

STAGING_DIR="$(mktemp -d "${TMPDIR:-/tmp}/crowdos-backup-stage.XXXXXX")"
cleanup() {
    if [[ -n "${STAGING_DIR}" && -d "${STAGING_DIR}" ]]; then
        rm -rf "${STAGING_DIR}"
    fi
}
trap cleanup EXIT

UTC_STAMP="$(date -u '+%Y%m%dT%H%M%SZ')"
CREATED_UTC="$(date -u '+%Y-%m-%dT%H:%M:%SZ')"

ARCHIVE_BASENAME="crowdos-backup-${UTC_STAMP}.tar.gz"
ARCHIVE_PATH="${RESOLVED_OUTPUT_DIR}/${ARCHIVE_BASENAME}"
if [[ -e "${ARCHIVE_PATH}" ]]; then
    SEQ=1
    while [[ -e "${RESOLVED_OUTPUT_DIR}/crowdos-backup-${UTC_STAMP}-$(printf '%02d' "${SEQ}").tar.gz" ]]; do
        SEQ=$((SEQ + 1))
    done
    ARCHIVE_BASENAME="crowdos-backup-${UTC_STAMP}-$(printf '%02d' "${SEQ}").tar.gz"
    ARCHIVE_PATH="${RESOLVED_OUTPUT_DIR}/${ARCHIVE_BASENAME}"
fi
SHA256_PATH="${ARCHIVE_PATH}.sha256"

echo "========================================================================"
echo "  CrowdOS ${CROWDOS_VERSION} Backup Utility (POSIX Bash)"
echo "  Data Dir  : ${RESOLVED_DATA_DIR}"
echo "  Output Dir: ${RESOLVED_OUTPUT_DIR}"
echo "  Retain    : ${RETAIN} backup(s)"
if [[ -n "${PG_URL}" ]]; then
    echo "  PostgreSQL: $(redact_pg_url "${PG_URL}")"
fi
echo "========================================================================"

STAGED_TOP_ITEMS=()
FOUND_ANY=0

if [[ -d "${RESOLVED_DATA_DIR}" ]]; then
    if [[ -f "${RESOLVED_DATA_DIR}/crowdos-h2.mv.db" ]]; then
        echo "[STAGE] Copying crowdos-h2.mv.db"
        echo "[NOTE]  For active high-write H2 deployments, stopping crowdos-server before backup guarantees snapshot consistency."
        cp -p "${RESOLVED_DATA_DIR}/crowdos-h2.mv.db" "${STAGING_DIR}/crowdos-h2.mv.db"
        STAGED_TOP_ITEMS+=("crowdos-h2.mv.db")
        FOUND_ANY=1
    fi

    if [[ -d "${RESOLVED_DATA_DIR}/media" ]]; then
        echo "[STAGE] Copying media/ directory"
        cp -Rp "${RESOLVED_DATA_DIR}/media" "${STAGING_DIR}/media"
        STAGED_TOP_ITEMS+=("media")
        FOUND_ANY=1
    fi

    if [[ -f "${RESOLVED_DATA_DIR}/agent-memo.json" ]]; then
        echo "[STAGE] Copying agent-memo.json"
        cp -p "${RESOLVED_DATA_DIR}/agent-memo.json" "${STAGING_DIR}/agent-memo.json"
        STAGED_TOP_ITEMS+=("agent-memo.json")
        FOUND_ANY=1
    fi

    if [[ -f "${RESOLVED_DATA_DIR}/server-state.json" ]]; then
        echo "[STAGE] Copying server-state.json"
        cp -p "${RESOLVED_DATA_DIR}/server-state.json" "${STAGING_DIR}/server-state.json"
        STAGED_TOP_ITEMS+=("server-state.json")
        FOUND_ANY=1
    fi
fi

POSTGRES_INCLUDED="false"
if [[ -n "${PG_URL}" ]]; then
    if ! command -v pg_dump >/dev/null 2>&1; then
        echo "[ERROR] --pg-url specified but 'pg_dump' was not found in PATH. Install postgresql-client and retry." >&2
        exit 1
    fi
    NORMALIZED_PG_URL="${PG_URL#jdbc:}"
    echo "[STAGE] Dumping PostgreSQL database via pg_dump -> postgres-dump.sql"
    pg_dump --format=plain --no-owner --no-acl --file="${STAGING_DIR}/postgres-dump.sql" "${NORMALIZED_PG_URL}"
    STAGED_TOP_ITEMS+=("postgres-dump.sql")
    POSTGRES_INCLUDED="true"
    FOUND_ANY=1
fi

if [[ "${FOUND_ANY}" -eq 0 ]]; then
    echo "[ERROR] No CrowdOS runtime artifacts found in '${RESOLVED_DATA_DIR}' (checked crowdos-h2.mv.db, media/, agent-memo.json, server-state.json) and no --pg-url provided." >&2
    exit 1
fi

# Enumerate all staged files deterministically and build BACKUP_MANIFEST.json
REL_FILES="$(cd "${STAGING_DIR}" && find . -type f | sed 's|^\./||' | LC_ALL=C sort)"

FILE_COUNT=0
TOTAL_BYTES=0
MANIFEST_ENTRIES_FILE="${STAGING_DIR}/.manifest-entries.tmp"
: > "${MANIFEST_ENTRIES_FILE}"

while IFS= read -r rel_path; do
    [[ -z "${rel_path}" ]] && continue
    [[ "${rel_path}" == ".manifest-entries.tmp" ]] && continue
    fsize="$(file_size_bytes "${STAGING_DIR}/${rel_path}")"
    fhash="$(compute_sha256 "${STAGING_DIR}/${rel_path}")"
    FILE_COUNT=$((FILE_COUNT + 1))
    TOTAL_BYTES=$((TOTAL_BYTES + fsize))
    esc_path="$(json_escape "${rel_path}")"
    if [[ "${FILE_COUNT}" -gt 1 ]]; then
        printf ',\n' >> "${MANIFEST_ENTRIES_FILE}"
    fi
    printf '    {"path": "%s", "sizeBytes": %s, "sha256": "%s"}' "${esc_path}" "${fsize}" "${fhash}" >> "${MANIFEST_ENTRIES_FILE}"
done <<EOF
${REL_FILES}
EOF

MANIFEST_PATH="${STAGING_DIR}/BACKUP_MANIFEST.json"
{
    printf '{\n'
    printf '  "schemaVersion": 1,\n'
    printf '  "product": "CrowdOS",\n'
    printf '  "version": "%s",\n' "$(json_escape "${CROWDOS_VERSION}")"
    printf '  "createdAtUtc": "%s",\n' "$(json_escape "${CREATED_UTC}")"
    printf '  "archiveName": "%s",\n' "$(json_escape "${ARCHIVE_BASENAME}")"
    printf '  "format": "tar.gz",\n'
    printf '  "sourceDataDir": "%s",\n' "$(json_escape "${RESOLVED_DATA_DIR}")"
    printf '  "postgresIncluded": %s,\n' "${POSTGRES_INCLUDED}"
    printf '  "fileCount": %s,\n' "${FILE_COUNT}"
    printf '  "totalBytes": %s,\n' "${TOTAL_BYTES}"
    printf '  "files": [\n'
    if [[ -s "${MANIFEST_ENTRIES_FILE}" ]]; then
        cat "${MANIFEST_ENTRIES_FILE}"
        printf '\n'
    fi
    printf '  ]\n'
    printf '}\n'
} > "${MANIFEST_PATH}"
rm -f "${MANIFEST_ENTRIES_FILE}"

STAGED_TOP_ITEMS=("BACKUP_MANIFEST.json" "${STAGED_TOP_ITEMS[@]}")

echo "[ARCHIVE] Creating ${ARCHIVE_PATH}"
(cd "${STAGING_DIR}" && tar -czf "${ARCHIVE_PATH}" "${STAGED_TOP_ITEMS[@]}")

ARCHIVE_SHA256="$(compute_sha256 "${ARCHIVE_PATH}")"
ARCHIVE_BYTES="$(file_size_bytes "${ARCHIVE_PATH}")"
printf '%s  %s\n' "${ARCHIVE_SHA256}" "${ARCHIVE_BASENAME}" > "${SHA256_PATH}"

# Prune older backups beyond RETAIN count (newest first by UTC filename)
PRUNED_COUNT=0
BACKUP_LIST="$(find "${RESOLVED_OUTPUT_DIR}" -maxdepth 1 -type f -name 'crowdos-backup-*.tar.gz' -exec basename {} \; | LC_ALL=C sort -r)"
INDEX=0
while IFS= read -r bname; do
    [[ -z "${bname}" ]] && continue
    INDEX=$((INDEX + 1))
    if [[ "${INDEX}" -gt "${RETAIN}" ]]; then
        echo "[PRUNE] Removing old backup: ${bname}"
        rm -f "${RESOLVED_OUTPUT_DIR}/${bname}" "${RESOLVED_OUTPUT_DIR}/${bname}.sha256"
        PRUNED_COUNT=$((PRUNED_COUNT + 1))
    fi
done <<EOF
${BACKUP_LIST}
EOF

echo ""
echo "[DONE] CrowdOS backup completed successfully."
echo "  Archive  : ${ARCHIVE_PATH} ($(format_size "${ARCHIVE_BYTES}"))"
echo "  Checksum : ${SHA256_PATH} (${ARCHIVE_SHA256:0:16}...)"
echo "  Files    : ${FILE_COUNT} file(s) ($(format_size "${TOTAL_BYTES}") raw) + BACKUP_MANIFEST.json"
echo "  Retention: kept up to ${RETAIN} backup(s), pruned ${PRUNED_COUNT} old archive(s)"
