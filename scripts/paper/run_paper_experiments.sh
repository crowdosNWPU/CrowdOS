#!/usr/bin/env bash
# One-click CrowdOS paper experiment reproducibility runner for Linux / macOS.
# Requires JDK 17+ and Maven 3.9+ (strict LF-only, UTF-8 no BOM, Bash 3.2+ compatible).

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"

OUT_DIR="./paper-repro-out"
SEED="42"
SEEDS="5"
SCENARIOS="CAMPUS_MCS,CLUSTERED_HOTSPOTS,ROBUST_STRESS,HETERO_COLLAB,geolife_sample,foursquare_sample"
SKIP_BUILD=0
OFFLINE=0

usage() {
    cat <<'EOF'
Usage: run_paper_experiments.sh [options]

Options:
  --out <dir>         Output directory for publication artifacts (default: ./paper-repro-out)
  --seed <int>        Base random seed (default: 42)
  --seeds <int>       Number of consecutive seeds per scenario (default: 5)
  --scenarios <csv>   Comma-separated presets / built-in dataset samples
                      (default: CAMPUS_MCS,CLUSTERED_HOTSPOTS,ROBUST_STRESS,HETERO_COLLAB,geolife_sample,foursquare_sample)
  --skip-build        Skip Maven compilation and reuse compiled classes / cached classpath
  --offline           Pass -o (offline mode) to Maven
  -h, --help          Show this help message

Examples:
  ./scripts/paper/run_paper_experiments.sh
  ./scripts/paper/run_paper_experiments.sh --out ./repro-smoke --seed 42 --seeds 2 --scenarios "CAMPUS_MCS,geolife_sample" --skip-build
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        -h|--help)
            usage
            exit 0
            ;;
        --out)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --out requires a directory path." >&2
                exit 1
            fi
            OUT_DIR="$2"
            shift 2
            ;;
        --out=*)
            OUT_DIR="${1#*=}"
            if [[ -z "${OUT_DIR}" ]]; then
                echo "[ERROR] --out requires a non-empty directory path." >&2
                exit 1
            fi
            shift
            ;;
        --seed)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --seed requires an integer value." >&2
                exit 1
            fi
            SEED="$2"
            shift 2
            ;;
        --seed=*)
            SEED="${1#*=}"
            if [[ -z "${SEED}" ]]; then
                echo "[ERROR] --seed requires a non-empty integer value." >&2
                exit 1
            fi
            shift
            ;;
        --seeds)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --seeds requires a positive integer value." >&2
                exit 1
            fi
            SEEDS="$2"
            shift 2
            ;;
        --seeds=*)
            SEEDS="${1#*=}"
            if [[ -z "${SEEDS}" ]]; then
                echo "[ERROR] --seeds requires a positive integer value." >&2
                exit 1
            fi
            shift
            ;;
        --scenarios)
            if [[ $# -lt 2 || -z "$2" ]]; then
                echo "[ERROR] --scenarios requires a comma-separated list." >&2
                exit 1
            fi
            SCENARIOS="$2"
            shift 2
            ;;
        --scenarios=*)
            SCENARIOS="${1#*=}"
            if [[ -z "${SCENARIOS}" ]]; then
                echo "[ERROR] --scenarios requires a non-empty comma-separated list." >&2
                exit 1
            fi
            shift
            ;;
        --skip-build)
            SKIP_BUILD=1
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

if [[ ! "${SEED}" =~ ^-?[0-9]+$ ]]; then
    echo "[ERROR] --seed must be an integer (got: '${SEED}')." >&2
    exit 1
fi

if [[ ! "${SEEDS}" =~ ^[0-9]+$ ]] || [[ "${SEEDS}" -lt 1 ]]; then
    echo "[ERROR] --seeds must be a positive integer >= 1 (got: '${SEEDS}')." >&2
    exit 1
fi

if [[ -z "${SCENARIOS}" ]]; then
    echo "[ERROR] --scenarios must not be empty." >&2
    exit 1
fi

if [[ "${OUT_DIR}" == /* ]]; then
    RESOLVED_OUT="${OUT_DIR}"
else
    RESOLVED_OUT="${PWD}/${OUT_DIR}"
fi
RESOLVED_OUT="${RESOLVED_OUT%/}"

resolve_java() {
    if [[ -n "${JAVA_HOME:-}" && -x "${JAVA_HOME%/}/bin/java" ]]; then
        echo "${JAVA_HOME%/}/bin/java"
        return 0
    fi
    if command -v java >/dev/null 2>&1; then
        command -v java
        return 0
    fi
    echo "[ERROR] Java 17+ ('java') not found in PATH or JAVA_HOME." >&2
    exit 1
}

resolve_mvn() {
    if [[ -n "${MAVEN_HOME:-}" && -x "${MAVEN_HOME%/}/bin/mvn" ]]; then
        echo "${MAVEN_HOME%/}/bin/mvn"
        return 0
    fi
    if [[ -n "${M2_HOME:-}" && -x "${M2_HOME%/}/bin/mvn" ]]; then
        echo "${M2_HOME%/}/bin/mvn"
        return 0
    fi
    if command -v mvn >/dev/null 2>&1; then
        command -v mvn
        return 0
    fi
    echo "[ERROR] Maven ('mvn') not found in PATH, MAVEN_HOME, or M2_HOME." >&2
    exit 1
}

JAVA_BIN="$(resolve_java)"
CLASSPATH_FILE="${REPO_ROOT}/SimulationSystem/target/paper-repro.classpath"

CP_SEP=":"
case "$(uname -s 2>/dev/null || echo Linux)" in
    MINGW*|MSYS*|CYGWIN*)
        CP_SEP=";"
        ;;
esac

echo "========================================================================"
echo "  CrowdOS One-Click Paper Reproducibility Runner (Bash)"
echo "  Repo Root : ${REPO_ROOT}"
echo "  Out Dir   : ${RESOLVED_OUT}"
echo "  Seed/Count: ${SEED} x ${SEEDS} seed(s)"
echo "  Scenarios : ${SCENARIOS}"
echo "  Flags     : skip_build=${SKIP_BUILD}, offline=${OFFLINE}"
echo "========================================================================"

if [[ "${SKIP_BUILD}" -eq 0 ]]; then
    MVN_BIN="$(resolve_mvn)"
    MVN_ARGS=(-B)
    if [[ "${OFFLINE}" -eq 1 ]]; then
        MVN_ARGS+=(-o)
    fi
    MVN_ARGS+=(test-compile -pl SimulationSystem -am)
    echo "[MAVEN] Running: ${MVN_BIN} ${MVN_ARGS[*]}"
    (cd "${REPO_ROOT}" && "${MVN_BIN}" "${MVN_ARGS[@]}")
else
    echo "[BUILD] --skip-build set: reusing compiled SimulationSystem and upstream modules."
fi

if [[ ! -f "${CLASSPATH_FILE}" ]]; then
    echo "[BUILD] Resolving runtime classpath via Maven dependency plugin..."
    MVN_BIN="$(resolve_mvn)"
    MVN_CP_ARGS=(-B)
    if [[ "${OFFLINE}" -eq 1 ]]; then
        MVN_CP_ARGS+=(-o)
    fi
    MVN_CP_ARGS+=(
        dependency:build-classpath
        -Dmdep.outputFile=target/paper-repro.classpath
        -DincludeScope=runtime
        -pl SimulationSystem
    )
    echo "[MAVEN] Running: ${MVN_BIN} ${MVN_CP_ARGS[*]}"
    if ! (cd "${REPO_ROOT}" && "${MVN_BIN}" "${MVN_CP_ARGS[@]}"); then
        echo "[WARN] Maven dependency:build-classpath unavailable; falling back to ~/.m2/repository runtime JARs." >&2
    fi
fi

resolve_offline_m2_jars() {
    local m2_root="${HOME}/.m2/repository"
    [[ -d "${m2_root}" ]] || return 0
    local rel=""
    for rel in \
        "com/fasterxml/jackson/core/jackson-databind" \
        "com/fasterxml/jackson/core/jackson-core" \
        "com/fasterxml/jackson/core/jackson-annotations" \
        "org/slf4j/slf4j-api" \
        "ch/qos/logback/logback-classic" \
        "ch/qos/logback/logback-core"; do
        local dir="${m2_root}/${rel}"
        [[ -d "${dir}" ]] || continue
        local found=""
        found="$(find "${dir}" -type f -name '*.jar' ! -name '*-sources.jar' ! -name '*-javadoc.jar' ! -name '*-tests.jar' 2>/dev/null | sort -r | head -n 1 || true)"
        [[ -n "${found}" ]] && echo "${found}"
    done
}

resolve_module_entry() {
    local mod_dir="$1"
    local artifact_prefix="$2"
    local classes_dir="${REPO_ROOT}/${mod_dir}/target/classes"
    if [[ -d "${classes_dir}" ]]; then
        echo "${classes_dir}"
        return 0
    fi
    local target_dir="${REPO_ROOT}/${mod_dir}/target"
    local jar_candidate=""
    if [[ -d "${target_dir}" ]]; then
        for f in "${target_dir}/${artifact_prefix}"-*.jar; do
            [[ -f "${f}" ]] || continue
            case "$(basename "${f}")" in
                *-sources.jar|*-javadoc.jar|*-tests.jar) continue ;;
            esac
            jar_candidate="${f}"
        done
    fi
    if [[ -n "${jar_candidate}" ]]; then
        echo "${jar_candidate}"
        return 0
    fi
    echo "[ERROR] Missing compiled classes or target JAR for module '${mod_dir}'. Re-run without --skip-build." >&2
    exit 1
}

CLASSPATH=""
append_cp() {
    local item="$1"
    [[ -z "${item}" ]] && return 0
    if [[ -z "${CLASSPATH}" ]]; then
        CLASSPATH="${item}"
    else
        case "${CP_SEP}${CLASSPATH}${CP_SEP}" in
            *"${CP_SEP}${item}${CP_SEP}"*) return 0 ;;
        esac
        CLASSPATH="${CLASSPATH}${CP_SEP}${item}"
    fi
}

append_cp "$(resolve_module_entry "SimulationSystem" "crowdos-simsys")"
append_cp "$(resolve_module_entry "ALGO" "crowdos-aaas")"
append_cp "$(resolve_module_entry "DataService" "crowdos-dataservice")"
append_cp "$(resolve_module_entry "kernel" "crowdos-kernel")"

if [[ -f "${CLASSPATH_FILE}" ]]; then
    RAW_DEPS="$(tr -d '\r\n' < "${CLASSPATH_FILE}")"
    if [[ -n "${RAW_DEPS}" ]]; then
        OLD_IFS="${IFS}"
        IFS="${CP_SEP}"
        for dep in ${RAW_DEPS}; do
            [[ -z "${dep}" ]] && continue
            base_name="$(basename "${dep}")"
            case "${base_name}" in
                crowdos-kernel-*.jar|crowdos-dataservice-*.jar|crowdos-aaas-*.jar|crowdos-simsys-*.jar)
                    continue
                    ;;
            esac
            append_cp "${dep}"
        done
        IFS="${OLD_IFS}"
    fi
else
    while IFS= read -r fallback_jar; do
        [[ -n "${fallback_jar}" ]] && append_cp "${fallback_jar}"
    done < <(resolve_offline_m2_jars)
fi

echo "[RUN] Invoking cn.crowdos.simsys.experiment.PaperReproRunner..."
"${JAVA_BIN}" \
    -Dfile.encoding=UTF-8 \
    -cp "${CLASSPATH}" \
    cn.crowdos.simsys.experiment.PaperReproRunner \
    --out "${RESOLVED_OUT}" \
    --seed "${SEED}" \
    --seeds "${SEEDS}" \
    --scenarios "${SCENARIOS}"

echo ""
echo "========================================================================"
echo "  Paper Reproducibility Package Generated Successfully!"
echo "  Output Directory: ${RESOLVED_OUT}"
echo "========================================================================"

TEX_COUNT=0
if [[ -d "${RESOLVED_OUT}/tables" ]]; then
    TEX_COUNT="$(find "${RESOLVED_OUT}/tables" -maxdepth 1 -type f -name '*.tex' | wc -l | awk '{print $1}')"
fi
SVG_COUNT=0
if [[ -d "${RESOLVED_OUT}/figures" ]]; then
    SVG_COUNT="$(find "${RESOLVED_OUT}/figures" -maxdepth 1 -type f -name '*.svg' | wc -l | awk '{print $1}')"
fi

echo "  - LaTeX tables  : ${TEX_COUNT} file(s) in tables/"
echo "  - SVG figures   : ${SVG_COUNT} file(s) in figures/"
for artifact in references.bib statistical_significance.md statistical_significance.json SUMMARY.md MANIFEST_SHA256.txt; do
    if [[ -f "${RESOLVED_OUT}/${artifact}" ]]; then
        printf '  - %-29s: OK\n' "${artifact}"
    else
        printf '  - %-29s: MISSING\n' "${artifact}"
    fi
done
