#!/usr/bin/env bash
# CrowdOS v1.7.0 Safe Restore Utility (POSIX / Bash 3.2+)
# Verifies archive .sha256 checksum (if present) and BACKUP_MANIFEST.json integrity
# BEFORE touching the target data directory. Automatically preserves existing runtime
# files in <data-dir>.pre-restore-<UTC-timestamp> and supports --dry-run previews.
# Strict LF-only, UTF-8 no-BOM.

set -euo pipefail

ARCHIVE_PATH=""
DATA_DIR="./crowdos-runtime-data"
DRY_RUN=0

usage() {
    cat <<'EOF'
Usage: restore-crowdos.sh [options] <archive-path>
       restore-crowdos.sh --archive <archive-path> [--data-dir <dir>] [--dry-run]

IMPORTANT:
  Stop crowdos-server before running a live restore (e.g. `docker compose stop crowdos-server`)
  so embedded H2 (.mv.db) files are not locked or modified concurrently.

Options:
  --archive <path>     Path to crowdos-backup-<ts>.tar.gz (or .zip) archive
  --data-dir <dir>     Target CrowdOS runtime data directory (default: ./crowdos-runtime-data)
  --dry-run            Verify checksums & manifest and preview actions without modifying files
  -h, --help           Show this help message

Examples:
  ./scripts/restore-crowdos.sh --archive ./backups/crowdos-backup-20261225T020000Z.tar.gz --dry-run
  ./scripts/restore-crowdos.sh ./backups/crowdos-backup-20261225T020000Z.tar.gz --data-dir /opt/crowdos/crowdos-runtime-data
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help)
            usage
            exit 0
            ;;
        --archive)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --archive requires a file path." >&2
                exit 1
            fi
            ARCHIVE_PATH="$2"
            shift 2
            ;;
        --archive=*)
            ARCHIVE_PATH="${1#*=}"
            shift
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
            shift
            ;;
        --dry-run)
            DRY_RUN=1
            shift
            ;;
        -*)
            echo "[ERROR] Unknown option: $1" >&2
            usage >&2
            exit 1
            ;;
        *)
            if [[ -z "${ARCHIVE_PATH}" ]]; then
                ARCHIVE_PATH="$1"
                shift
            else
                echo "[ERROR] Unexpected positional argument: $1" >&2
                usage >&2
                exit 1
            fi
            ;;
    esac
done

if [[ -z "${ARCHIVE_PATH}" ]]; then
    echo "[ERROR] Backup archive path is required." >&2
    usage >&2
    exit 1
fi

if [[ ! -f "${ARCHIVE_PATH}" ]]; then
    echo "[ERROR] Backup archive not found: ${ARCHIVE_PATH}" >&2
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

is_safe_rel_path() {
    local p="$1"
    if [[ -z "${p}" || "${p}" == /* || "${p}" == *"\\"* ]]; then
        return 1
    fi
    if [[ "${p}" == ".." || "${p}" == "../"* || "${p}" == *"/.." || "${p}" == *"/../"* ]]; then
        return 1
    fi
    return 0
}

echo "========================================================================"
echo "  CrowdOS v1.7.0 Restore Utility (POSIX Bash)"
echo "  Archive  : ${ARCHIVE_PATH}"
echo "  Target   : ${DATA_DIR}"
echo "  Mode     : $( [[ "${DRY_RUN}" -eq 1 ]] && echo 'DRY-RUN (read-only preview)' || echo 'LIVE RESTORE' )"
echo "========================================================================"
echo "[REMINDER] Ensure crowdos-server is STOPPED before running a live restore:"
echo "           docker compose stop crowdos-server   # or stop your local Java server process"
echo ""

# 1. Verify companion .sha256 checksum if present
SHA256_FILE="${ARCHIVE_PATH}.sha256"
if [[ -f "${SHA256_FILE}" ]]; then
    EXPECTED_ARCHIVE_SHA="$(awk 'NF > 0 {print tolower($1); exit}' "${SHA256_FILE}")"
    if ! [[ "${EXPECTED_ARCHIVE_SHA}" =~ ^[0-9a-f]{64}$ ]]; then
        echo "[ERROR] Malformed companion checksum file: ${SHA256_FILE}" >&2
        exit 1
    fi
    ACTUAL_ARCHIVE_SHA="$(compute_sha256 "${ARCHIVE_PATH}")"
    if [[ "${ACTUAL_ARCHIVE_SHA}" != "${EXPECTED_ARCHIVE_SHA}" ]]; then
        echo "[ERROR] Archive SHA-256 mismatch! Refusing to restore." >&2
        echo "  Expected: ${EXPECTED_ARCHIVE_SHA}" >&2
        echo "  Actual  : ${ACTUAL_ARCHIVE_SHA}" >&2
        exit 1
    fi
    echo "[VERIFY] Archive SHA-256 verified OK (${ACTUAL_ARCHIVE_SHA:0:16}...)"
else
    echo "[WARN] Companion checksum file not found (${SHA256_FILE}); proceeding with BACKUP_MANIFEST.json verification."
fi

# 2. Extract into isolated staging folder with path-traversal protection
STAGING_DIR="$(mktemp -d "${TMPDIR:-/tmp}/crowdos-restore-stage.XXXXXX")"
cleanup() {
    if [[ -n "${STAGING_DIR}" && -d "${STAGING_DIR}" ]]; then
        rm -rf "${STAGING_DIR}"
    fi
}
trap cleanup EXIT

case "${ARCHIVE_PATH}" in
    *.tar.gz|*.tgz)
        if ! command -v tar >/dev/null 2>&1; then
            echo "[ERROR] Required command 'tar' not found in PATH." >&2
            exit 1
        fi
        while IFS= read -r entry; do
            clean_entry="${entry#./}"
            clean_entry="${clean_entry%/}"
            [[ -z "${clean_entry}" ]] && continue
            if ! is_safe_rel_path "${clean_entry}"; then
                echo "[ERROR] Unsafe archive entry path detected: '${entry}'" >&2
                exit 1
            fi
        done < <(tar -tzf "${ARCHIVE_PATH}")
        tar -xzf "${ARCHIVE_PATH}" -C "${STAGING_DIR}"
        ;;
    *.zip)
        if command -v python3 >/dev/null 2>&1 && python3 -c 'import zipfile' >/dev/null 2>&1; then
            python3 - "${ARCHIVE_PATH}" "${STAGING_DIR}" <<'PY'
import os, sys, zipfile
archive_path, staging_dir = sys.argv[1], os.path.realpath(sys.argv[2])
with zipfile.ZipFile(archive_path, "r") as zf:
    for info in zf.infolist():
        name = info.filename.replace("\\", "/")
        if name.startswith("/") or ".." in name.split("/"):
            raise SystemExit(f"[ERROR] Unsafe ZIP entry path detected: {info.filename}")
        dest = os.path.realpath(os.path.join(staging_dir, name))
        if dest != staging_dir and not dest.startswith(staging_dir + os.sep):
            raise SystemExit(f"[ERROR] ZIP path escapes staging dir: {info.filename}")
        if info.is_dir():
            os.makedirs(dest, exist_ok=True)
        else:
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            with zf.open(info, "r") as src, open(dest, "wb") as dst:
                dst.write(src.read())
PY
        elif command -v unzip >/dev/null 2>&1; then
            while IFS= read -r entry; do
                clean_entry="${entry%/}"
                [[ -z "${clean_entry}" ]] && continue
                if ! is_safe_rel_path "${clean_entry}"; then
                    echo "[ERROR] Unsafe ZIP entry path detected: '${entry}'" >&2
                    exit 1
                fi
            done < <(unzip -Z1 "${ARCHIVE_PATH}")
            unzip -q "${ARCHIVE_PATH}" -d "${STAGING_DIR}"
        else
            echo "[ERROR] Cannot extract .zip archive: neither python3 nor unzip found in PATH." >&2
            exit 1
        fi
        ;;
    *)
        echo "[ERROR] Unsupported archive format (expected .tar.gz, .tgz, or .zip): ${ARCHIVE_PATH}" >&2
        exit 1
        ;;
esac

# 3. Verify BACKUP_MANIFEST.json integrity BEFORE touching target directory
MANIFEST_PATH="${STAGING_DIR}/BACKUP_MANIFEST.json"
if [[ ! -f "${MANIFEST_PATH}" ]]; then
    echo "[ERROR] Archive is missing required BACKUP_MANIFEST.json! Refusing to restore." >&2
    exit 1
fi

PARSED_ENTRIES_FILE="${STAGING_DIR}/.parsed-manifest.tsv"
if command -v python3 >/dev/null 2>&1 && python3 -c 'import json' >/dev/null 2>&1; then
    python3 - "${MANIFEST_PATH}" "${PARSED_ENTRIES_FILE}" <<'PY'
import json, sys
manifest_path, out_path = sys.argv[1], sys.argv[2]
with open(manifest_path, "r", encoding="utf-8") as f:
    data = json.load(f)
files = data.get("files")
if not isinstance(files, list):
    raise SystemExit("[ERROR] BACKUP_MANIFEST.json has invalid 'files' list.")
print(f"[MANIFEST] Product={data.get('product', 'unknown')} Version={data.get('version', 'unknown')} Created={data.get('createdAtUtc', 'unknown')} Files={len(files)}")
with open(out_path, "w", encoding="utf-8", newline="\n") as out:
    for item in files:
        p = str(item["path"])
        s = str(item["sha256"]).lower()
        b = int(item.get("sizeBytes", -1))
        out.write(f"{p}\t{s}\t{b}\n")
PY
else
    echo "[MANIFEST] Parsed BACKUP_MANIFEST.json via POSIX awk fallback"
    awk '
        /"path"[[:space:]]*:/ && /"sha256"[[:space:]]*:/ {
            line = $0
            p = line
            sub(/.*"path"[[:space:]]*:[[:space:]]*"/, "", p)
            sub(/".*/, "", p)
            h = line
            sub(/.*"sha256"[[:space:]]*:[[:space:]]*"/, "", h)
            sub(/".*/, "", h)
            sz = line
            sub(/.*"sizeBytes"[[:space:]]*:[[:space:]]*/, "", sz)
            sub(/[^0-9].*/, "", sz)
            if (p != "" && h != "") {
                printf "%s\t%s\t%s\n", p, tolower(h), sz
            }
        }
    ' "${MANIFEST_PATH}" > "${PARSED_ENTRIES_FILE}"
fi

VERIFIED_FILES=0
RESTORE_FILES=()
while IFS=$'\t' read -r rel_path expected_sha expected_size; do
    [[ -z "${rel_path}" ]] && continue
    if ! is_safe_rel_path "${rel_path}"; then
        echo "[ERROR] Manifest contains unsafe path: '${rel_path}'" >&2
        exit 1
    fi
    staged_file="${STAGING_DIR}/${rel_path}"
    if [[ ! -f "${staged_file}" ]]; then
        echo "[ERROR] Manifest entry missing from archive: '${rel_path}'" >&2
        exit 1
    fi
    actual_sha="$(compute_sha256 "${staged_file}")"
    if [[ "${actual_sha}" != "${expected_sha}" ]]; then
        echo "[ERROR] Manifest SHA-256 mismatch for '${rel_path}'! Refusing to restore." >&2
        echo "  Expected: ${expected_sha}" >&2
        echo "  Actual  : ${actual_sha}" >&2
        exit 1
    fi
    VERIFIED_FILES=$((VERIFIED_FILES + 1))
    RESTORE_FILES+=("${rel_path}")
done < "${PARSED_ENTRIES_FILE}"
rm -f "${PARSED_ENTRIES_FILE}"

echo "[VERIFY] Manifest integrity verified OK (${VERIFIED_FILES} file(s) matched SHA-256)."

# Determine safety backup path
NORMALIZED_DATA_DIR="${DATA_DIR%/}"
UTC_STAMP="$(date -u '+%Y%m%dT%H%M%SZ')"
PRE_RESTORE_DIR="${NORMALIZED_DATA_DIR}.pre-restore-${UTC_STAMP}"
if [[ -e "${PRE_RESTORE_DIR}" ]]; then
    SEQ=1
    while [[ -e "${NORMALIZED_DATA_DIR}.pre-restore-${UTC_STAMP}-$(printf '%02d' "${SEQ}")" ]]; do
        SEQ=$((SEQ + 1))
    done
    PRE_RESTORE_DIR="${NORMALIZED_DATA_DIR}.pre-restore-${UTC_STAMP}-$(printf '%02d' "${SEQ}")"
fi

EXISTING_TARGETS=()
for item in "crowdos-h2.mv.db" "media" "agent-memo.json" "server-state.json"; do
    if [[ -e "${NORMALIZED_DATA_DIR}/${item}" ]]; then
        EXISTING_TARGETS+=("${item}")
    fi
done

if [[ "${DRY_RUN}" -eq 1 ]]; then
    echo ""
    echo "[DRY-RUN] Preview complete. No target files were modified."
    if [[ "${#EXISTING_TARGETS[@]}" -gt 0 ]]; then
        echo "  Would move existing target items to safety folder: ${PRE_RESTORE_DIR}"
        for item in "${EXISTING_TARGETS[@]}"; do
            echo "    - ${NORMALIZED_DATA_DIR}/${item}"
        done
    else
        echo "  Target directory has no existing runtime items to relocate."
    fi
    echo "  Would restore ${VERIFIED_FILES} verified file(s) into: ${NORMALIZED_DATA_DIR}"
    for rf in "${RESTORE_FILES[@]}"; do
        echo "    + ${rf}"
    done
    if [[ -f "${STAGING_DIR}/postgres-dump.sql" ]]; then
        echo "  PostgreSQL dump detected (postgres-dump.sql):"
        echo "    After live restore, import with: psql \"\$CROWDOS_DB_URL\" -f \"${NORMALIZED_DATA_DIR}/postgres-dump.sql\""
    fi
    exit 0
fi

# 4. Safely preserve existing runtime targets before writing restored files
if [[ "${#EXISTING_TARGETS[@]}" -gt 0 ]]; then
    echo "[SAFETY] Moving existing target files to: ${PRE_RESTORE_DIR}"
    mkdir -p "${PRE_RESTORE_DIR}"
    for item in "${EXISTING_TARGETS[@]}"; do
        mv "${NORMALIZED_DATA_DIR}/${item}" "${PRE_RESTORE_DIR}/${item}"
    done
fi

# 5. Restore verified files cleanly into target directory
mkdir -p "${NORMALIZED_DATA_DIR}"
for rf in "${RESTORE_FILES[@]}"; do
    dst="${NORMALIZED_DATA_DIR}/${rf}"
    mkdir -p "$(dirname "${dst}")"
    cp -p "${STAGING_DIR}/${rf}" "${dst}"
done

# Preserve empty media/ directory if archive included one
if [[ -d "${STAGING_DIR}/media" && ! -d "${NORMALIZED_DATA_DIR}/media" ]]; then
    mkdir -p "${NORMALIZED_DATA_DIR}/media"
fi

echo ""
echo "[DONE] CrowdOS restore completed successfully."
echo "  Restored Files : ${VERIFIED_FILES} verified file(s) -> ${NORMALIZED_DATA_DIR}"
if [[ "${#EXISTING_TARGETS[@]}" -gt 0 ]]; then
    echo "  Safety Backup  : ${PRE_RESTORE_DIR}"
fi
if [[ -f "${NORMALIZED_DATA_DIR}/postgres-dump.sql" ]]; then
    echo "  PostgreSQL SQL : ${NORMALIZED_DATA_DIR}/postgres-dump.sql"
    echo "                   Import into PostgreSQL with:"
    echo "                   psql \"\$CROWDOS_DB_URL\" -f \"${NORMALIZED_DATA_DIR}/postgres-dump.sql\""
fi
echo ""
echo "Next steps:"
echo "  1. Start crowdos-server (e.g. docker compose start crowdos-server)"
echo "  2. Verify health: curl -fsS http://127.0.0.1:8080/api/v1/system/health"
if [[ "${#EXISTING_TARGETS[@]}" -gt 0 ]]; then
    echo "  3. Once verified, you may delete the safety backup folder: ${PRE_RESTORE_DIR}"
fi
