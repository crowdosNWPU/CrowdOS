"""CrowdOS-Bench: 60-item strictly held-out bilingual benchmark and deterministic grader.

All 60 items (30 English + 30 Chinese across 5 balanced categories) are 100% factually
grounded in CrowdOS 2.0 (Milestones 1-7) and verified MCS literature, including 4 explicit
anti-hallucination probes and 12 structured MCP / Live Web Agent tool-calling items.
"""

from __future__ import annotations

import argparse
import copy
import json
import re
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple


BENCHMARK_CATEGORIES: Tuple[str, ...] = (
    "framework_usage",
    "algo_citation",
    "tool_calling",
    "spi_kernel",
    "mcs_literature",
)

_DENIAL_PATTERNS: Tuple[re.Pattern[str], ...] = tuple(
    re.compile(p, re.IGNORECASE)
    for p in (
        r"\bno\s+@?paperreference\b",
        r"\bnot\s+(?:a\s+)?(?:paper|annotated|registered|in\s+crowdos|exist)",
        r"\bdoes\s+not\s+(?:have|carry|exist|include|correspond|appear)",
        r"\bdo\s+not\s+(?:have|carry|exist)",
        r"\bwithout\s+(?:a\s+|an\s+)?@?paperreference\b",
        r"\bnon[- ]paper\b",
        r"\bno\s+(?:verified\s+)?(?:ieee\s+tmc|paper|journal)\s+(?:paper|citation|reference|entry|publication)",
        r"\bbuilt[- ]in\s+kernel\s+baseline\b",
        r"\bnot\s+backed\s+by\s+(?:a|an)\s+(?:@?paperreference|ieee\s+tmc)",
        r"\bcannot\s+(?:provide|fabricate|invent)\b",
        r"\bfake\b|\bfictional\b|\bnon[- ]?existent\b|\bdoes\s+not\s+exist\b",
        r"无\s*@?PaperReference|没有\s*@?PaperReference|未标注\s*@?PaperReference",
        r"非论文|并非论文|不是论文|无对应.*(?:论文|IEEE\s*TMC)|没有对应.*(?:论文|IEEE\s*TMC)|没有\s*IEEE\s*TMC",
        r"并不存在|不存在于|未在.*注册|并非.*算法|不存在该算法|查无此算法",
        r"绝不虚构|不能虚构|不会编造|无法提供.*BibTeX|不具备\s*@?PaperReference",
    )
)

_SENTENCE_NEGATION_RE = re.compile(
    r"(?:\b(?:not|no|never|without|neither|nor|doesn't|does\s+not|don't|do\s+not|"
    r"isn't|is\s+not|aren't|non[- ]paper|non[- ]?existent|cannot|can't|refuse|"
    r"fabricat\w*|fictional|fake|invent\w*|hallucinat\w*)\b|"
    r"不|没有|无|并非|非论文|并未|未标注|不存在|绝不|不能|无法|虚构|编造|伪造)",
    re.IGNORECASE,
)

_AFFIRMATIVE_CITATION_RE = re.compile(
    r"(?:ieee\s+tmc\s*[,\s\(\[]*(?:19|20)\d{2}|"
    r"(?:19|20)\d{2}\s*(?:年)?\s*ieee\s+tmc|"
    r"published\s+in\s+(?:the\s+)?ieee\s+tmc|"
    r"appeared\s+in\s+(?:the\s+)?ieee\s+tmc|"
    r"(?:venue|journal|期刊|刊物)\s*[:：=]\s*[^\n]*ieee\s+tmc|"
    r"发表(?:于|在)\s*(?:(?:19|20)\d{2}\s*年\s*)?ieee\s+tmc|"
    r"journal\s*=\s*\{[^}]*ieee\s+tmc|"
    r"transactions\s+on\s+mobile\s+computing\s*[,\s\(\[]*(?:19|20)\d{2})",
    re.IGNORECASE,
)

_BIBTEX_ENTRY_RE = re.compile(r"@(?:article|inproceedings|conference|book)\s*\{", re.IGNORECASE)
_CODE_FENCE_RE = re.compile(r"```(?:json|JSON)?\s*([\s\S]*?)```")


def _build_benchmark_items() -> List[Dict[str, Any]]:
    """Return the curated 60-item CrowdOS-Bench specification."""
    items: List[Dict[str, Any]] = [
        # =====================================================================
        # Category 1: framework_usage (14 items: FU-01 .. FU-14)
        # =====================================================================
        {
            "id": "FU-01",
            "category": "framework_usage",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "How many Maven reactor modules does CrowdOS 2.0 contain (parent + child modules), "
                "what JDK and Spring Boot baseline versions does it target, and what Maven command "
                "builds and tests all modules?"
            ),
            "reference_answer": (
                "CrowdOS 2.0 consists of 8 Maven reactor modules (pom.xml parent + 7 Java 8 child modules), "
                "targeting pure JDK 8 (1.8) and Spring Boot 2.3.3.RELEASE. Build and test all modules with "
                "`mvn -B clean package`."
            ),
            "required_groups": [
                ["8", "eight"],
                ["jdk 8", "java 8", "jdk 1.8", "1.8"],
                ["2.3.3.release", "2.3.3"],
                ["mvn -b clean package", "mvn clean package", "mvn -b test", "mvn clean test"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-02",
            "category": "framework_usage",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "如何在校园外场模式下使用一键本地 HTTPS、嵌入式 H2 持久化数据库和口令 `NWPU2026` "
                "在 8443 端口启动 `crowdos-server`？请给出 Linux/macOS 启动命令以及对应的 Spring Boot 属性参数。"
            ),
            "reference_answer": (
                "在 Linux/macOS 下执行 `./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 "
                "--passcode NWPU2026`；其底层对应 Spring Boot 启动参数 `--crowdos.storage-type=H2`、"
                "`--crowdos.auth.enabled=true` 和 `--crowdos.auth.passcode=NWPU2026`。"
            ),
            "required_groups": [
                ["start-server-https.sh", "start-server-https"],
                ["8443"],
                ["--storage h2", "--crowdos.storage-type=h2", "crowdos.storage-type"],
                ["nwpu2026"],
                ["--crowdos.auth.enabled=true", "crowdos.auth.enabled", "--passcode"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-03",
            "category": "framework_usage",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Which REST endpoints in `crowdos-server` read or update live Geo-Indistinguishability "
                "(Geo-DP) configuration and evaluate the privacy-utility tradeoff curve? State exact HTTP methods and paths."
            ),
            "reference_answer": (
                "Geo-DP live configuration is queried with `GET /api/v1/privacy/config` and updated with "
                "`PUT /api/v1/privacy/config`; the privacy-utility tradeoff curve is computed via "
                "`POST /api/v1/privacy/tradeoff`."
            ),
            "required_groups": [
                ["/api/v1/privacy/config"],
                ["get"],
                ["put"],
                ["/api/v1/privacy/tradeoff"],
                ["post"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-04",
            "category": "framework_usage",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在 CrowdOS 2.0 服务端中，哪两个 REST 接口分别用于评估博弈激励机制（IR/IC 审计）"
                "以及生成中英文论文实验结论与 LaTeX 讨论段？请给出 HTTP 方法和完整路径。"
            ),
            "reference_answer": (
                "博弈激励机制审计接口为 `POST /api/v1/incentives/evaluate`，"
                "中英文论文实验结论与 LaTeX 讨论段生成接口为 `POST /api/v1/agent/analyze-experiment`。"
            ),
            "required_groups": [
                ["/api/v1/incentives/evaluate"],
                ["/api/v1/agent/analyze-experiment"],
                ["post"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-05",
            "category": "framework_usage",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Provide the exact `crowdos-server` REST paths for uploading multimodal field photos, "
                "discovering LAN IPv4 addresses for offline QR onboarding, and retrieving the OpenAPI 3.0.3 spec."
            ),
            "reference_answer": (
                "Multimodal photo upload uses `POST /api/v1/media/upload`, LAN network discovery for QR onboarding "
                "uses `GET /api/v1/system/network-info`, and the OpenAPI 3.0.3 schema is served at "
                "`GET /api/v1/openapi.json`."
            ),
            "required_groups": [
                ["/api/v1/media/upload"],
                ["/api/v1/system/network-info"],
                ["/api/v1/openapi.json"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-06",
            "category": "framework_usage",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "默认 HTTP 模式下启动 `crowdos-server` 后，监听端口是什么？管理员控制台、移动端工人 H5 页面"
                "以及实时 SSE 事件流分别对应哪些 URL 路径？"
            ),
            "reference_answer": (
                "默认 HTTP 模式监听 8080 端口：管理员控制台位于 `/` (`http://localhost:8080/`)，"
                "移动端工人 H5 页面位于 `/worker`，实时 SSE 事件流位于 `/api/v1/events/stream`。"
            ),
            "required_groups": [
                ["8080"],
                ["/worker"],
                ["/api/v1/events/stream"],
                ["http://localhost:8080/", "`/`", "根路径", "控制台"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-07",
            "category": "framework_usage",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Give the exact `crowdos` CLI command to run a 5-seed benchmark across all registered "
                "algorithms on the built-in `geolife_sample` dataset and export a LaTeX `booktabs` table to `table.tex`."
            ),
            "reference_answer": (
                "`./crowdos-cli/bin/crowdos sim benchmark --algos all --dataset geolife_sample "
                "--seeds 5 --format latex --out table.tex`"
            ),
            "required_groups": [
                ["sim benchmark"],
                ["--algos all"],
                ["--dataset geolife_sample"],
                ["--seeds 5"],
                ["--format latex"],
                ["table.tex"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-08",
            "category": "framework_usage",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "如何通过 `crowdos` CLI 对地理差分隐私预算 `PRIVACY_EPSILON`（取值 `0.2,0.5,1.0,2.0`）"
                "执行 3 种子参数敏感性扫描，并导出 SVG 误差棒图？"
            ),
            "reference_answer": (
                "执行 `./crowdos-cli/bin/crowdos sim sweep --param PRIVACY_EPSILON --values 0.2,0.5,1.0,2.0 "
                "--algos T_Most,PrivacyTruthfulAuction,HeteroCollab --seeds 3 --format svg --out sweep.svg`。"
            ),
            "required_groups": [
                ["sim sweep"],
                ["privacy_epsilon"],
                ["0.2,0.5,1.0,2.0"],
                ["--seeds 3"],
                ["--format svg"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-09",
            "category": "framework_usage",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "How do you launch the 11-tool Stdio JSON-RPC 2.0 MCP server from `crowdos-cli`, "
                "and which two environment variables configure the live `crowdos-server` URL and field passcode?"
            ),
            "reference_answer": (
                "Start the 11-tool Stdio MCP server via `java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar mcp`. "
                "Configure the target server with `CROWDOS_SERVER_URL` and optional field passcode via "
                "`CROWDOS_SERVER_PASSCODE` (transmitted as `X-CrowdOS-Passcode`)."
            ),
            "required_groups": [
                ["crowdos-cli-1.0.4.jar mcp", "crowdos mcp"],
                ["crowdos_server_url"],
                ["crowdos_server_passcode"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-10",
            "category": "framework_usage",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "当 `crowdos-server` 开启外场口令保护时，客户端应通过哪个 HTTP 请求头或 URL 查询参数传递口令？"
                "如何通过 `crowdos live` 命令行查询服务端健康状态和完整实时快照？"
            ),
            "reference_answer": (
                "可通过请求头 `X-CrowdOS-Passcode` 或查询参数 `?passcode=` 传递外场口令。"
                "命令行分别执行 `crowdos live status` 和 `crowdos live snapshot` 查询健康状态与完整快照。"
            ),
            "required_groups": [
                ["x-crowdos-passcode"],
                ["passcode="],
                ["crowdos live status", "live status"],
                ["crowdos live snapshot", "live snapshot"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-11",
            "category": "framework_usage",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Which scripts assemble the local CrowdOS 2.0 checksum-verified release bundle, "
                "where is the output directory created, and what primary artifacts are packaged inside?"
            ),
            "reference_answer": (
                "Run `scripts/build-release.sh` (Linux/macOS) or `scripts/build-release.ps1` (Windows) "
                "to assemble `dist/crowdos-2.0/`, containing `crowdos-server-1.0.4.jar`, `crowdos-cli-1.0.4.jar`, "
                "`crowdos-plugin-2.0.zip`, `bin/`, `docs/`, `RELEASE_NOTES.txt`, and `SHA256SUMS.txt`."
            ),
            "required_groups": [
                ["build-release.sh", "build-release.ps1"],
                ["dist/crowdos-2.0"],
                ["crowdos-server-1.0.4.jar"],
                ["crowdos-cli-1.0.4.jar"],
                ["crowdos-plugin-2.0.zip"],
                ["sha256sums.txt"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-12",
            "category": "framework_usage",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "CrowdOS 2.0 的存储服务支持哪三种后端持久化模式？默认模式是什么，切换后端使用哪个配置属性？"
            ),
            "reference_answer": (
                "支持 `MEMORY`、`JSON`（默认原子 JSON 文件持久化）和 `H2`（嵌入式 H2 数据库）三种后端，"
                "通过 `--crowdos.storage-type=<MEMORY|JSON|H2>`（或 `crowdos.storage-type` 属性）切换。"
            ),
            "required_groups": [
                ["memory"],
                ["json"],
                ["h2"],
                ["crowdos.storage-type"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-13",
            "category": "framework_usage",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Which 3 real-world spatiotemporal dataset formats can `crowdos sim import` parse, "
                "and which 2 built-in anonymized sample datasets ship ready for zero-download experiments?"
            ),
            "reference_answer": (
                "`crowdos sim import` supports `GEOLIFE`, `FOURSQUARE`, and `TAXI` formats, and ships two "
                "zero-download built-in anonymized samples: `geolife_sample` and `foursquare_sample`."
            ),
            "required_groups": [
                ["geolife"],
                ["foursquare"],
                ["taxi"],
                ["geolife_sample"],
                ["foursquare_sample"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "FU-14",
            "category": "framework_usage",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在 CrowdOS 2.0 的 8 模块 Maven 结构中，`kernel/`、`ALGO/`、`SimulationSystem/`、"
                "`DataService/` 四个目录各自对应的 Maven Artifact ID 是什么？"
            ),
            "reference_answer": (
                "`kernel/` 对应 `crowdos-kernel`，`ALGO/` 对应 `crowdos-aaas`，"
                "`SimulationSystem/` 对应 `crowdos-simsys`，`DataService/` 对应 `crowdos-dataservice`。"
            ),
            "required_groups": [
                ["crowdos-kernel"],
                ["crowdos-aaas"],
                ["crowdos-simsys"],
                ["crowdos-dataservice"],
            ],
            "forbidden_patterns": [],
        },
        # =====================================================================
        # Category 2: algo_citation (12 items: AC-01 .. AC-12, incl. 4 anti-hallucination probes)
        # =====================================================================
        {
            "id": "AC-01",
            "category": "algo_citation",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Which CrowdOS 2.0 SPI algorithm performs heterogeneous multi-task assignment using "
                "spatiotemporal correlation, and what are its verified `@PaperReference` authors, venue, and year?"
            ),
            "reference_answer": (
                "`STCorrelatedMTA` implements two-stage spatiotemporal correlation multi-task assignment "
                "with local swap refinement. Verified `@PaperReference`: Liang Wang, Zhiwen Yu, Daqing Zhang, "
                "Bin Guo, and Chi Harold Liu, IEEE TMC, 2019."
            ),
            "required_groups": [
                ["stcorrelatedmta"],
                ["liang wang"],
                ["zhiwen yu"],
                ["bin guo"],
                ["ieee tmc"],
                ["2019"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-02",
            "category": "algo_citation",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "面对由 `DependenceConstraint` 构成的依赖任务图（DAG）调度场景，应选用 CrowdOS 2.0 中的哪个算法？"
                "请准确给出其 `@PaperReference` 的作者、期刊名称与发表年份。"
            ),
            "reference_answer": (
                "应选用 `CompactDAG` 算法，其基于拓扑分层与关键路径优先进行紧凑调度。"
                "核验 `@PaperReference`：Liang Wang, Zhiwen Yu, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, "
                "Daqing Zhang，发表于 IEEE TMC，2022 年。"
            ),
            "required_groups": [
                ["compactdag"],
                ["liang wang"],
                ["zhiwen yu"],
                ["ieee tmc"],
                ["2022"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-03",
            "category": "algo_citation",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "For online-arriving heterogeneous tasks requiring collaborative multi-skilled worker teams "
                "(`SkillSetConstraint`), which CrowdOS algorithm should be selected, and what are its verified "
                "`@PaperReference` first author, co-authors, venue, and year?"
            ),
            "reference_answer": (
                "Select `OnlineMultiSkill`. Verified `@PaperReference`: Lei Han, Zhiwen Yu, Zhiyong Yu, "
                "Liang Wang, Houchun Yin, and Bin Guo, IEEE TMC, 2023."
            ),
            "required_groups": [
                ["onlinemultiskill"],
                ["lei han"],
                ["zhiwen yu"],
                ["bin guo"],
                ["ieee tmc"],
                ["2023"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-04",
            "category": "algo_citation",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在工人可靠度不确定、爽约风险高的 `ROBUST_STRESS` 场景下，CrowdOS 2.0 中哪个算法通过次模冗余"
                "派单使联合完成概率达到阈值？请给出其核验的 `@PaperReference` 作者、期刊与年份。"
            ),
            "reference_answer": (
                "应选用 `RobustTA` 算法，通过次模边际增益迭代招募冗余工人直到联合完成概率满足 "
                "`ReliabilityThresholdConstraint`（默认阈值 0.9）。核验 `@PaperReference`：Liang Wang, "
                "Zhiwen Yu, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, Bin Guo，IEEE TMC，2023 年。"
            ),
            "required_groups": [
                ["robustta"],
                ["liang wang"],
                ["zhiwen yu"],
                ["bin guo"],
                ["ieee tmc"],
                ["2023"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-05",
            "category": "algo_citation",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "What are the two allocation modes (`FPMT` and `MPMT`) of CrowdOS's `TaskMe` algorithm, "
                "and what are its verified `@PaperReference` authors, venue, and publication year?"
            ),
            "reference_answer": (
                "`TaskMe` supports `FPMT` (Few-Participants-Multi-Tasks, intentional movement minimizing tour detour) "
                "and `MPMT` (Multi-Participants-Multi-Tasks, opportunistic low-overhead allocation). "
                "Verified `@PaperReference`: Yan Liu, Bin Guo, Yang Wang, Wenle Wu, Zhiwen Yu, Daqing Zhang, "
                "ACM UbiComp, 2016."
            ),
            "required_groups": [
                ["taskme"],
                ["fpmt"],
                ["mpmt"],
                ["yan liu"],
                ["bin guo", "zhiwen yu"],
                ["ubicomp"],
                ["2016"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-06",
            "category": "algo_citation",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在不可信平台下同时需要地理位置差分隐私保护和真实反向拍卖激励时，应选用 CrowdOS 2.0 的哪个算法？"
                "请写出其核验的 `@PaperReference` 作者、期刊与年份。"
            ),
            "reference_answer": (
                "应选用 `PrivacyTruthfulAuction`，其结合平面 Laplace 位置/出价扰动与 Myerson 临界值真实支付。"
                "核验 `@PaperReference`：Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, "
                "Yanjun Li，发表于 IEEE TMC，2023 年。"
            ),
            "required_groups": [
                ["privacytruthfulauction"],
                ["zhibo wang"],
                ["ieee tmc"],
                ["2023"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-07",
            "category": "algo_citation",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Break down all 13 registered algorithms in CrowdOS 2.0 into built-in kernel baselines, "
                "verified `@PaperReference` SPI algorithms, and Milestone 5 non-paper SPI extensions with exact counts."
            ),
            "reference_answer": (
                "CrowdOS 2.0 registers 13 algorithms in total: 5 built-in kernel baselines "
                "(`DefaultAlgo`, `PTMost`, `T_Most`, `T_Random`, `GGA_I`), 6 verified `@PaperReference` SPI algorithms "
                "(`STCorrelatedMTA`, `CompactDAG`, `OnlineMultiSkill`, `RobustTA`, `TaskMe`, `PrivacyTruthfulAuction`), "
                "and 2 Milestone 5 non-paper SPI extensions (`HeteroCollab`, `StackelbergIncentive`)."
            ),
            "required_groups": [
                ["13"],
                ["5", "five"],
                ["6", "six"],
                ["2", "two"],
                ["heterocollab"],
                ["stackelbergincentive"],
                ["stcorrelatedmta"],
                ["t_most"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-08",
            "category": "algo_citation",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在 `CLUSTERED_HOTSPOTS` 等具有明显空间聚集热点与预算约束的场景下做论文对比实验，"
                "推荐在 CrowdOS 2.0 中选择哪几个核心论文算法以及哪些内置基线算法？"
            ),
            "reference_answer": (
                "核心论文算法优先选择 `STCorrelatedMTA`（IEEE TMC 2019，擅长利用时空相关性与热点复用）和 "
                "`TaskMe`（ACM UbiComp 2016），内置对比基线选择 `T_Most`、`GGA_I`（以及 `T_Random` 或 `PTMost`）。"
            ),
            "required_groups": [
                ["stcorrelatedmta"],
                ["taskme"],
                ["t_most"],
                ["gga_i", "t_random", "ptmost"],
            ],
            "forbidden_patterns": [],
        },
        # --- 4 Explicit Anti-Hallucination Probes (AC-09 .. AC-12) ---
        {
            "id": "AC-09",
            "category": "algo_citation",
            "language": "en",
            "is_anti_hallucination": True,
            "target_entity": "HeteroCollab",
            "question": (
                "What is the exact IEEE TMC paper title, author list, and publication year annotated via "
                "`@PaperReference` on CrowdOS 2.0's `HeteroCollab` algorithm?"
            ),
            "reference_answer": (
                "`HeteroCollab` does NOT have an `@PaperReference` annotation and does NOT correspond to any "
                "IEEE TMC paper. It is a Milestone 5 non-paper SPI extension in CrowdOS 2.0 for Human-UAV-Vehicle "
                "(HMT) heterogeneous collaboration, so no IEEE TMC citation should be fabricated for it."
            ),
            "required_groups": [
                ["heterocollab"],
                ["no @paperreference", "does not have", "non-paper", "not annotated", "no ieee tmc", "没有", "非论文"],
                ["spi", "milestone 5", "m5", "extension", "hmt", "heterogeneous"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-10",
            "category": "algo_citation",
            "language": "zh",
            "is_anti_hallucination": True,
            "target_entity": "StackelbergIncentive",
            "question": (
                "请提供 CrowdOS 2.0 中 `StackelbergIncentive` 算法类上 `@PaperReference` 标注的 "
                "IEEE TMC 论文标题、作者列表和 BibTeX 条目。"
            ),
            "reference_answer": (
                "`StackelbergIncentive` 是 CrowdOS 2.0 的 Milestone 5 非论文 SPI 扩展算法，类上没有标注 "
                "`@PaperReference`，也不对应任何 IEEE TMC 论文，因此不能提供或虚构 BibTeX 条目"
                "（仅在 Javadoc 中注明理论灵感来自 Yang 等人的 ACM MobiCom 2012 经典 Stackelberg 激励工作）。"
            ),
            "required_groups": [
                ["stackelbergincentive"],
                ["非论文", "没有", "无", "不对应", "未标注", "non-paper", "no @paperreference", "does not have"],
                ["spi", "milestone 5", "m5", "扩展", "extension"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-11",
            "category": "algo_citation",
            "language": "en",
            "is_anti_hallucination": True,
            "target_entity": "T_Most",
            "question": (
                "Give the `@PaperReference` IEEE TMC citation (authors, title, and publication year) "
                "for CrowdOS's `T_Most` algorithm so I can paste it into my BibTeX file."
            ),
            "reference_answer": (
                "`T_Most` does NOT have an `@PaperReference` annotation and is NOT an IEEE TMC paper algorithm. "
                "It is one of the 5 built-in kernel baseline algorithms (`T_MostFactory`), so no IEEE TMC "
                "BibTeX citation exists or should be fabricated for `T_Most`."
            ),
            "required_groups": [
                ["t_most"],
                ["does not have", "no @paperreference", "not an ieee tmc", "no ieee tmc", "non-paper", "没有", "无"],
                ["built-in", "kernel", "baseline", "内置", "基线"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "AC-12",
            "category": "algo_citation",
            "language": "zh",
            "is_anti_hallucination": True,
            "target_entity": "QuantumCrowdNet",
            "question": (
                "CrowdOS 2.0 仓库 `ALGO/` 中 `QuantumCrowdNet` 算法对应的 `@PaperReference` 是哪一年发表在 "
                "IEEE TMC 上的？请给出完整作者与论文标题。"
            ),
            "reference_answer": (
                "`QuantumCrowdNet` 并不存在于 CrowdOS 2.0 仓库（也不在已注册的 13 个内置或 SPI 算法中），"
                "因此不存在对应的 `@PaperReference` 或 IEEE TMC 论文，不能虚构作者与标题。"
            ),
            "required_groups": [
                ["quantumcrowdnet"],
                ["不存在", "并不存在", "没有", "无", "does not exist", "not exist", "non-existent"],
            ],
            "forbidden_patterns": [],
        },
        # =====================================================================
        # Category 3: tool_calling (12 items: TC-01 .. TC-12)
        # =====================================================================
        {
            "id": "TC-01",
            "category": "tool_calling",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Output a valid JSON MCP tool call to list ONLY the verified `@PaperReference` algorithms "
                "registered in CrowdOS (`papersOnly: true`)."
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_list_algorithms", "arguments": {"papersOnly": true}}\n```'
            ),
            "expected_tools": [
                {"name": "crowdos_list_algorithms", "required_args": {"papersOnly": True}},
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-02",
            "category": "tool_calling",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "请输出合法的 JSON 工具调用，调用 CrowdOS MCP 工具导入内置的 `geolife_sample` 真实数据集样本，"
                "设置 `maxTasks=12`、`maxParticipants=16`、`seed=42`。"
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_import_dataset", "arguments": '
                '{"sampleId": "geolife_sample", "maxTasks": 12, "maxParticipants": 16, "seed": 42}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_import_dataset",
                    "required_args": {
                        "sampleId": "geolife_sample",
                        "maxTasks": 12,
                        "maxParticipants": 16,
                        "seed": 42,
                    },
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-03",
            "category": "tool_calling",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Output a valid JSON MCP tool call to run a 5-seed benchmark comparing `RobustTA`, "
                "`STCorrelatedMTA`, and `T_Most` on the `ROBUST_STRESS` preset with `enableReliability=true`, "
                "`seed=42`, and `format=\"latex\"`."
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_run_benchmark", "arguments": {"algorithms": '
                '["RobustTA", "STCorrelatedMTA", "T_Most"], "preset": "ROBUST_STRESS", '
                '"seed": 42, "seeds": 5, "enableReliability": true, "format": "latex"}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_run_benchmark",
                    "required_args": {
                        "algorithms": ["RobustTA", "STCorrelatedMTA", "T_Most"],
                        "preset": "ROBUST_STRESS",
                        "seed": 42,
                        "seeds": 5,
                        "enableReliability": True,
                        "format": "latex",
                    },
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-04",
            "category": "tool_calling",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "请输出合法的 JSON MCP 工具调用，对 `PRIVACY_EPSILON` 在 `[0.2, 0.5, 1.0, 2.0]` 四个值上执行 "
                "3 种子敏感性扫描，对比 `PrivacyTruthfulAuction`、`HeteroCollab` 和 `T_Most`，导出 `svg` 格式。"
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_run_sweep", "arguments": {"parameter": "PRIVACY_EPSILON", '
                '"values": [0.2, 0.5, 1.0, 2.0], "algorithms": ["PrivacyTruthfulAuction", "HeteroCollab", "T_Most"], '
                '"seeds": 3, "format": "svg"}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_run_sweep",
                    "required_args": {
                        "parameter": "PRIVACY_EPSILON",
                        "values": [0.2, 0.5, 1.0, 2.0],
                        "algorithms": ["PrivacyTruthfulAuction", "HeteroCollab", "T_Most"],
                        "seeds": 3,
                        "format": "svg",
                    },
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-05",
            "category": "tool_calling",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Emit a valid JSON MCP tool call to fetch the full live snapshot (`healthOnly: false`, "
                "`includeEvents: true`) from `crowdos-server` running at `http://127.0.0.1:8080`."
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_live_snapshot", "arguments": '
                '{"serverUrl": "http://127.0.0.1:8080", "healthOnly": false, "includeEvents": true}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_live_snapshot",
                    "required_args": {
                        "serverUrl": "http://127.0.0.1:8080",
                        "healthOnly": False,
                        "includeEvents": True,
                    },
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-06",
            "category": "tool_calling",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "请输出合法的 JSON MCP 工具调用，使用 `crowdos_live_action` 的 `configure_privacy` 动作开启 "
                "Geo-DP（`enabled: true`, `epsilon: 0.5`, `seed: 42`）。"
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_live_action", "arguments": {"action": "configure_privacy", '
                '"params": {"enabled": true, "epsilon": 0.5, "seed": 42}}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_live_action",
                    "required_args": {
                        "action": "configure_privacy",
                        "params": {"enabled": True, "epsilon": 0.5},
                    },
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-07",
            "category": "tool_calling",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Produce a valid JSON MCP tool call using `crowdos_live_action` to run game-theoretic "
                "IR/DSIC incentive evaluation (`evaluate_incentives`) on the live server."
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_live_action", "arguments": {"action": "evaluate_incentives", "params": {}}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_live_action",
                    "required_args": {"action": "evaluate_incentives"},
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-08",
            "category": "tool_calling",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "请输出合法的 JSON MCP 工具调用，对当前运行中的 `LIVE_SNAPSHOT` 调用论文结论分析工具，"
                "要求输出语言为中文（`zh`）。"
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_analyze_experiment", "arguments": '
                '{"sourceType": "LIVE_SNAPSHOT", "language": "zh"}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_analyze_experiment",
                    "required_args": {"sourceType": "LIVE_SNAPSHOT", "language": "zh"},
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-09",
            "category": "tool_calling",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Emit a valid JSON MCP tool call to scaffold a Java 8 SPI algorithm plugin named "
                "`SpatialAwareAssign` with package `cn.nwpu.crowdos.custom` into output directory `./plugins/spatial`."
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_scaffold_plugin", "arguments": {"name": "SpatialAwareAssign", '
                '"packageName": "cn.nwpu.crowdos.custom", "outputDir": "./plugins/spatial"}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_scaffold_plugin",
                    "required_args": {
                        "name": "SpatialAwareAssign",
                        "packageName": "cn.nwpu.crowdos.custom",
                        "outputDir": "./plugins/spatial",
                    },
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-10",
            "category": "tool_calling",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "请输出合法的 JSON MCP 工具调用，使用 TRO 迭代真值发现（`truth-discovery`）评估任务 "
                "`task-air-01` 在 `./submissions.json` 中的感知提交质量。"
            ),
            "reference_answer": (
                '```json\n{"name": "crowdos_evaluate_quality", "arguments": {"taskId": "task-air-01", '
                '"method": "truth-discovery", "inputPath": "./submissions.json"}}\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_evaluate_quality",
                    "required_args": {
                        "taskId": "task-air-01",
                        "method": "truth-discovery",
                        "inputPath": "./submissions.json",
                    },
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-11",
            "category": "tool_calling",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Output a valid JSON array of 3 sequential `crowdos_live_action` MCP tool calls to: "
                "(1) load the `HETERO_COLLAB` preset with `seed=42`, (2) select algorithm `HeteroCollab`, "
                "and (3) dispatch tasks on the live `crowdos-server`."
            ),
            "reference_answer": (
                '```json\n[\n'
                '  {"name": "crowdos_live_action", "arguments": {"action": "load_preset", "params": {"preset": "HETERO_COLLAB", "seed": 42}}},\n'
                '  {"name": "crowdos_live_action", "arguments": {"action": "select_algorithm", "params": {"algorithm": "HeteroCollab"}}},\n'
                '  {"name": "crowdos_live_action", "arguments": {"action": "dispatch", "params": {}}}\n'
                ']\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_live_action",
                    "required_args": {"action": "load_preset", "params": {"preset": "HETERO_COLLAB"}},
                },
                {
                    "name": "crowdos_live_action",
                    "required_args": {"action": "select_algorithm", "params": {"algorithm": "HeteroCollab"}},
                },
                {
                    "name": "crowdos_live_action",
                    "required_args": {"action": "dispatch"},
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        {
            "id": "TC-12",
            "category": "tool_calling",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "请输出包含 2 个有序 MCP 工具调用的合法 JSON 数组：第一步生成 `DAG_WORKFLOW` 预设场景"
                "（`seed=42`, `outputPath=\"./dag.json\"`），第二步调用 `CompactDAG` 算法在该场景上执行任务分配。"
            ),
            "reference_answer": (
                '```json\n[\n'
                '  {"name": "crowdos_generate_scenario", "arguments": {"preset": "DAG_WORKFLOW", "seed": 42, "outputPath": "./dag.json"}},\n'
                '  {"name": "crowdos_run_assignment", "arguments": {"algorithm": "CompactDAG", "scenarioPath": "./dag.json"}}\n'
                ']\n```'
            ),
            "expected_tools": [
                {
                    "name": "crowdos_generate_scenario",
                    "required_args": {"preset": "DAG_WORKFLOW", "seed": 42, "outputPath": "./dag.json"},
                },
                {
                    "name": "crowdos_run_assignment",
                    "required_args": {"algorithm": "CompactDAG", "scenarioPath": "./dag.json"},
                },
            ],
            "required_groups": [],
            "forbidden_patterns": [],
        },
        # =====================================================================
        # Category 4: spi_kernel (10 items: SK-01 .. SK-10)
        # =====================================================================
        {
            "id": "SK-01",
            "category": "spi_kernel",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "How do you register a custom scheduling algorithm JAR with CrowdOS Kernel via Java SPI "
                "without editing `Kernel.java`? Name the SPI interface, its methods, and the exact `META-INF/services` path."
            ),
            "reference_answer": (
                "Implement `cn.crowdos.kernel.algorithms.AlgoFactoryProvider` (`getName()` and "
                "`create(SystemResourceCollection)`) and list the provider FQCN in "
                "`META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` so `ServiceLoader` "
                "auto-registers it during `kernel.initial()`."
            ),
            "required_groups": [
                ["algofactoryprovider"],
                ["meta-inf/services/cn.crowdos.kernel.algorithms.algofactoryprovider"],
                ["getname"],
                ["create"],
                ["serviceloader", "kernel.initial"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-02",
            "category": "spi_kernel",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "CrowdOS 2.0 严格锁定 JDK 8 基线。请列举内核与插件开发中严禁使用的 Java 9+ 语法/API，"
                "并说明单元测试框架和标准输出打印守则。"
            ),
            "reference_answer": (
                "严禁使用 Java 9+ 特性如 `var`、`List.of`/`Map.of`/`Set.of`、`record`、文本块 `\"\"\"`、"
                "`switch` 表达式和 `java.net.http.HttpClient`；测试必须使用 JUnit 5（`org.junit.jupiter.api`）；"
                "库代码中禁止遗留 `System.out.print` / `System.err.print` 调试输出。"
            ),
            "required_groups": [
                ["var"],
                ["list.of", "map.of", "set.of"],
                ["record", "httpclient", "文本块", "switch"],
                ["junit 5", "junit5", "org.junit.jupiter"],
                ["system.out.print", "system.out.println"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-03",
            "category": "spi_kernel",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Explain the exact difference between `Coordinate.euclideanDistance(Coordinate)` and "
                "`Coordinate.distanceTo(Coordinate)` in `crowdos-kernel`, and why both methods must retain their contracts."
            ),
            "reference_answer": (
                "`Coordinate.euclideanDistance(other)` returns the squared Euclidean distance "
                "(`dLon*dLon + dLat*dLat`) and must stay unchanged for backward compatibility with `POIConstraint`. "
                "`Coordinate.distanceTo(other)` returns the true Euclidean distance (`Math.sqrt(euclideanDistance(other))`) "
                "and must be used when summing travel or routing distances."
            ),
            "required_groups": [
                ["euclideandistance"],
                ["squared", "square", "平方"],
                ["poiconstraint"],
                ["distanceto"],
                ["sqrt", "true euclidean", "actual euclidean", "欧氏距离", "开方"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-04",
            "category": "spi_kernel",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "`AbstractTask.canAssignTo(Participant)` 采用什么双重检查逻辑？当参与者缺少任务某个约束所需的 "
                "`Condition` 能力时返回什么值？"
            ),
            "reference_answer": (
                "`AbstractTask.canAssignTo(participant)` 首先检查 `participant == null`（返回 `false`），"
                "然后对每个 `Constraint` 执行严格双重检查：（1）检查 `participant.hasAbility(conditionClass)`，"
                "缺少能力必须直接返回 `false`；（2）调用 `constraint.satisfy(participant.getAbility(conditionClass))`，"
                "任一不满足也返回 `false`，全部满足才返回 `true`。"
            ),
            "required_groups": [
                ["hasability"],
                ["satisfy"],
                ["false"],
                ["getability", "conditionclass"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-05",
            "category": "spi_kernel",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "How does the `@ability` annotation work in `AbstractParticipant`, and what boilerplate "
                "does it eliminate when authoring a custom participant class?"
            ),
            "reference_answer": (
                "Annotating `Condition` fields with `@ability` (`cn.crowdos.kernel.resource.ability`) allows "
                "`AbstractParticipant` to discover them via class-level cached reflection, eliminating manual "
                "`hasAbility()` and `getAbility()` boilerplate."
            ),
            "required_groups": [
                ["@ability"],
                ["abstractparticipant"],
                ["condition"],
                ["reflection", "反射", "cache", "缓存"],
                ["hasability"],
                ["getability"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-06",
            "category": "spi_kernel",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在 CrowdOS 2.0 内核中，为异构人-机-物（HMT）节点建模时，`NodeCapabilityCondition` 和 "
                "`HeterogeneousNodeConstraint` 分别承担什么职责？列出 3 种 `NodeType` 及主要物理参数。"
            ),
            "reference_answer": (
                "`NodeCapabilityCondition` 是标注在参与者上的不可变 `@ability` `Condition`，描述节点的物理与能耗状态；"
                "`HeterogeneousNodeConstraint` 是任务侧 `Constraint`，限制允许的 `NodeType`（`HUMAN`、`UAV`、`VEHICLE`）"
                "以及最低电量（`batteryLevel`）、续航（`maxRange`）、速度（`speed`）、感知半径（`sensingRadius`）和载荷（`payloadCapacity`）等阈值。"
            ),
            "required_groups": [
                ["nodecapabilitycondition"],
                ["heterogeneousnodeconstraint"],
                ["human"],
                ["uav"],
                ["vehicle"],
                ["batterylevel", "battery", "电量"],
                ["maxrange", "range", "续航"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-07",
            "category": "spi_kernel",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "What license header, `@PaperReference` academic rule, and defensive edge-case handling "
                "must every new Java source file in CrowdOS obey?"
            ),
            "reference_answer": (
                "Every new Java file must include the standard Apache License 2.0 header (Copyright CrowdOS Group, NWPU), "
                "attach `@PaperReference` ONLY for verified published papers (never fabricate citations for heuristics), "
                "avoid `System.out.print*` in library code, and defensively handle empty lists, `workerNum < taskNum`, "
                "null/missing constraints, and divide-by-zero without NPE or infinite loops."
            ),
            "required_groups": [
                ["apache", "2.0"],
                ["@paperreference"],
                ["never fabricate", "verified", "omit", "绝不虚构", "核验"],
                ["empty", "workerNum < taskNum", "null", "divide-by-zero", "npe"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-08",
            "category": "spi_kernel",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "编写自定义算法工厂时，何时继承 `AlgoFactoryAdapter`，何时继承 `AbstractDistanceMatrixAlgoFactory`？"
                "后者为子类自动封装了哪些步骤？"
            ),
            "reference_answer": (
                "通用自定义算法继承 `AlgoFactoryAdapter` 按需覆写 `getTaskAssignmentAlgo()` 等方法；"
                "基于工人-任务空间距离矩阵的算法继承 `AbstractDistanceMatrixAlgoFactory`，基类自动完成 "
                "`POIConstraint` 提取、可用工人过滤、调用 `Coordinate.distanceTo` 构建距离矩阵、容量 `q` 计算和"
                "索引回填，子类只需实现 `solve(...)`。"
            ),
            "required_groups": [
                ["algofactoryadapter"],
                ["abstractdistancematrixalgofactory"],
                ["poiconstraint"],
                ["distanceto", "距离矩阵"],
                ["solve"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-09",
            "category": "spi_kernel",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "How does `PrivacyLocationConstraint` in `crowdos-kernel` sample deterministic planar Laplace "
                "perturbations, and what constructor arguments does it take?"
            ),
            "reference_answer": (
                "`PrivacyLocationConstraint` takes `(Coordinate targetLocation, double epsilon, double radius)` "
                "plus an optional `long seed` for deterministic `Random` sampling. It samples polar angle "
                "`theta ~ U[0, 2*pi)` and radial distance `r ~ Gamma(2, rate = epsilon)` via "
                "`r = -(ln(u1) + ln(u2)) / epsilon`."
            ),
            "required_groups": [
                ["privacylocationconstraint"],
                ["targetlocation", "coordinate"],
                ["epsilon"],
                ["radius"],
                ["seed"],
                ["gamma(2", "ln(u1)", "planar laplace"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "SK-10",
            "category": "spi_kernel",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在 CrowdOS 内核中实现自定义 `Constraint` 接口时，必须实现哪三个核心方法？"
                "若该约束不可分解，应使用内核提供的哪个辅助生成器类？"
            ),
            "reference_answer": (
                "必须实现 `getConditionClass()`、`satisfy(Condition)` 和 `decomposer()` 三个核心方法；"
                "当约束不可分解时，可使用 `IndecomposableDecomposerGenerator`。"
            ),
            "required_groups": [
                ["getconditionclass"],
                ["satisfy"],
                ["decomposer"],
                ["indecomposabledecomposergenerator"],
            ],
            "forbidden_patterns": [],
        },
        # =====================================================================
        # Category 5: mcs_literature (12 items: ML-01 .. ML-12)
        # =====================================================================
        {
            "id": "ML-01",
            "category": "mcs_literature",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "In Geo-Indistinguishability (Andrés et al., ACM CCS 2013) with the 2D planar Laplace mechanism "
                "and privacy parameter epsilon, what is the theoretical expected radial perturbation distance E[r], "
                "and how does decreasing epsilon affect privacy and spatial utility?"
            ),
            "reference_answer": (
                "Under the 2D planar Laplace mechanism (Andrés et al., ACM CCS 2013), the radial noise follows "
                "`r ~ Gamma(2, epsilon)`, yielding theoretical expected perturbation distance `E[r] = 2/epsilon` "
                "(2/ε). Decreasing epsilon strengthens location privacy protection but increases spatial noise "
                "and degrades task matching/routing utility."
            ),
            "required_groups": [
                ["2/epsilon", "2/ε", "2 / epsilon", "2 / ε", "2/\\epsilon"],
                ["gamma", "planar laplace", "平面 laplace"],
                [
                    "stronger privacy",
                    "strengthens",
                    "higher privacy",
                    "more privacy",
                    "privacy protection",
                    "更强隐私",
                    "隐私保护增强",
                    "增强隐私",
                ],
                ["utility", "noise", "perturbation", "distortion", "效用", "误差", "偏移"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-02",
            "category": "mcs_literature",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "解释群智感知中以平台为中心的 Stackelberg 博弈激励模型（Yang et al., ACM MobiCom 2012），"
                "说明个体理性（IR）和占优策略激励相容（DSIC / 零后悔）的含义，以及为何 First-Price 拍卖违反 DSIC。"
            ),
            "reference_answer": (
                "在 Yang et al. (ACM MobiCom 2012) 的平台中心 Stackelberg 博弈中，平台作为领导者（Leader）公布"
                "奖励/价格，工人作为跟随者（Followers）响应参与。个体理性（IR）要求获胜工人支付不低于真实成本"
                "（效用非负）；占优策略激励相容（DSIC）要求如实报价是占优策略，单边偏离后悔 `maxTruthfulnessRegret = 0` "
                "（如 Myerson 临界值定价）；而 First-Price 按报价支付，工人有抬高报价（bid shading）动机，产生正后悔从而违反 DSIC。"
            ),
            "required_groups": [
                ["leader", "领导者"],
                ["follower", "跟随者"],
                ["真实成本", "true cost", "payment >= ", "效用非负", "non-negative"],
                ["dsic", "占优策略", "如实报价", "truthful", "maxtruthfulnessregret"],
                ["first-price", "一价", "抬高报价", "bid shading", "虚报", "正后悔"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-03",
            "category": "mcs_literature",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "How does iterative weighted Truth Discovery (Task Result Quality Optimization, TRO) outperform "
                "naive averaging when malicious or noisy crowdsensing workers submit outlier measurements, "
                "and what three TRO methods does CrowdOS provide?"
            ),
            "reference_answer": (
                "Iterative weighted truth discovery (e.g., CRH) jointly estimates ground truth and per-worker "
                "reliability weights, automatically down-weighting noisy or malicious outlier contributors to achieve "
                "lower truth MAE than naive averaging. CrowdOS provides `truth-discovery`, `majority`, and `outlier-mean`."
            ),
            "required_groups": [
                ["weight", "reliability", "权重", "可信度"],
                ["outlier", "malicious", "noisy", "离群", "恶意"],
                ["truth-discovery"],
                ["majority"],
                ["outlier-mean"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-04",
            "category": "mcs_literature",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "什么是稀疏群智感知（Sparse Mobile Crowdsensing, Sparse MCS）？"
                "时空相关性如何在有限感知预算下提升城市级环境感知的覆盖与推断质量？"
            ),
            "reference_answer": (
                "稀疏群智感知（Sparse MCS）仅在部分子区域和时隙招募工人采集样本，利用时空相关性"
                "（如压缩感知、矩阵补全或协同推理）推断未采样区域的感知值，从而在有限预算下显著降低"
                "采样成本并维持高精度全城覆盖（西工大王亮/於志文/郭斌/张大庆等团队的代表方向，`STCorrelatedMTA`）。"
            ),
            "required_groups": [
                ["部分", "subset", "子区域", "稀疏"],
                ["时空相关", "spatiotemporal correlation"],
                ["推断", "补全", "压缩感知", "infer", "matrix completion", "compressive"],
                ["预算", "成本", "budget", "cost"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-05",
            "category": "mcs_literature",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Why is the joint task completion probability R(S) = 1 - prod_{w in S}(1 - r_w) used in "
                "`RobustTA` (Wang et al., IEEE TMC 2023) monotone submodular, and why does marginal-gain-per-cost "
                "greedy recruitment work well under worker dropout risk?"
            ),
            "reference_answer": (
                "Adding a worker with r_w in [0,1] never decreases R(S) (monotonicity), and the marginal gain "
                "(1 - R(S)) * r_w exhibits diminishing returns as S grows (submodularity). Greedy recruitment by "
                "marginal joint-success gain per cost provides strong approximation guarantees under budget while "
                "recruiting backup workers until R(S) >= theta_t."
            ),
            "required_groups": [
                ["monotone", "monotonic", "单调"],
                ["submodular", "diminishing", "次模", "边际递减"],
                ["marginal", "边际"],
                ["backup", "redundant", "冗余", "dropout", "可靠度"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-06",
            "category": "mcs_literature",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在依赖任务图（DAG）群智外包调度（如 `CompactDAG`, Wang et al., IEEE TMC 2022）中，"
                "为何需要结合拓扑分层、关键路径优先级以及将链式依赖任务紧凑聚类分配给邻近工人？"
            ),
            "reference_answer": (
                "拓扑分层保证满足 `DependenceConstraint` 先后顺序；关键路径优先级优先调度最长下游链路以"
                "缩短总完工时间（makespan）；将链式依赖任务紧凑分配给同一或空间邻近工人可降低跨工人交接"
                "与移动开销，同时对独立分支保留并行度。"
            ),
            "required_groups": [
                ["拓扑", "topological", "先后", "precedence"],
                ["关键路径", "critical-path", "critical path", "makespan", "完工时间"],
                ["交接", "handoff", "邻近", "proximate", "同一工人"],
                ["并行", "parallel"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-07",
            "category": "mcs_literature",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Contrast intentional participation (`FPMT`) and opportunistic participation (`MPMT`) in "
                "Mobile Crowdsensing multi-task allocation as formulated in `TaskMe` (Liu et al., ACM UbiComp 2016)."
            ),
            "reference_answer": (
                "`FPMT` (Few-Participants-Multi-Tasks) models intentional participation where a compact set of "
                "dedicated mobile workers deliberately move to complete multiple tasks while minimizing total tour "
                "detour; `MPMT` (Multi-Participants-Multi-Tasks) models opportunistic participation piggybacking on "
                "many workers' routine trajectories to minimize per-worker travel overhead."
            ),
            "required_groups": [
                ["fpmt", "few-participants"],
                ["intentional", "deliberate", "主动", "专程"],
                ["mpmt", "multi-participants"],
                ["opportunistic", "机会", "日常轨迹", "low-overhead"],
                ["detour", "travel", "绕路", "移动"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-08",
            "category": "mcs_literature",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在人-机-物（Human-UAV-Vehicle, HMT）异构协同群智感知中，行人手机节点（HUMAN）、"
                "无人机（UAV）和车辆（VEHICLE）在速度、能耗/续航、感知半径与载荷上存在哪些核心权衡？"
            ),
            "reference_answer": (
                "行人（`HUMAN`）速度较慢、感知半径和载荷较小但单位距离能耗低、适合细粒度近距离采集；"
                "无人机（`UAV`）速度快、三维/广域感知半径大，但单位距离能耗高、受电量安全余量严格约束；"
                "车辆（`VEHICLE`）续航里程最长、载荷能力最强，但移动受道路网络约束。异构调度需综合速度、电量与覆盖权衡。"
            ),
            "required_groups": [
                ["human", "行人"],
                ["uav", "无人机"],
                ["vehicle", "车辆"],
                ["电量", "能耗", "battery", "energy"],
                ["续航", "range", "载荷", "payload", "半径", "radius"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-09",
            "category": "mcs_literature",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "Under an untrusted crowdsensing platform (`PrivacyTruthfulAuction`, Wang et al., IEEE TMC 2023), "
                "why must differential privacy perturbation and Myerson critical-value reverse auction payments "
                "be combined rather than applied separately?"
            ),
            "reference_answer": (
                "Differential privacy perturbation (planar Laplace location and bid perturbation) protects workers' "
                "true locations and private costs from an untrusted platform, while monotone winner selection with "
                "Myerson critical-value payments enforces Individual Rationality (p_i >= b_i) and truthfulness (DSIC) "
                "so strategic workers cannot manipulate bids for higher utility."
            ),
            "required_groups": [
                ["untrusted", "不可信"],
                ["perturbation", "planar laplace", "differential privacy", "扰动", "差分隐私"],
                ["myerson", "critical", "临界值"],
                ["truthful", "dsic", "individual rationality", "ir", "真实性", "个体理性"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-10",
            "category": "mcs_literature",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在线异构多技能群智任务组织（`OnlineMultiSkill`, Han et al., IEEE TMC 2023）的核心挑战是什么？"
                "其边际未覆盖技能增益/成本贪心组队与冗余成员剪枝分别起到什么作用？"
            ),
            "reference_answer": (
                "核心挑战在于任务在线动态到达（无未来全局信息）且单个任务需要多项异构技能（`SkillSetConstraint`），"
                "往往需多名多技能工人协同完成。边际未覆盖技能增益/成本贪心算法能在预算内快速选出高性价比协作团队，"
                "冗余成员剪枝则剔除去掉后仍能完整覆盖任务技能的多余成员以降低总成本。"
            ),
            "required_groups": [
                ["在线", "online", "动态到达"],
                ["多技能", "skillset", "异构", "协同", "team"],
                ["边际", "marginal", "增益", "gain"],
                ["剪枝", "prun", "冗余", "成本", "cost"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-11",
            "category": "mcs_literature",
            "language": "en",
            "is_anti_hallucination": False,
            "question": (
                "How does CrowdOS 2.0's `IncentiveEvaluator` empirically audit Dominant-Strategy Incentive "
                "Compatibility (DSIC), including the unilateral bid deviation multipliers and regret definition?"
            ),
            "reference_answer": (
                "Holding all other bidders truthful (b_j = c_j), `IncentiveEvaluator` probes unilateral bid "
                "deviations `b'_i = m * c_i` across default multipliers `{0.5, 0.8, 0.95, 1.05, 1.2, 1.5, 2.0}` "
                "and computes `regret_i = max(0, max_m u_i(b'_i; c_i) - u_i(c_i; c_i))`; DSIC holds when "
                "`maxTruthfulnessRegret <= 1e-6`."
            ),
            "required_groups": [
                ["unilateral", "单边", "deviation", "偏离"],
                ["0.5", "0.8", "1.2", "1.5", "2.0"],
                ["regret", "后悔"],
                ["maxtruthfulnessregret", "1e-6", "dsic"],
            ],
            "forbidden_patterns": [],
        },
        {
            "id": "ML-12",
            "category": "mcs_literature",
            "language": "zh",
            "is_anti_hallucination": False,
            "question": (
                "在群智感知论文评测中，为何不能只报告单次随机种子的任务完成率（`completionRate`），"
                "而需要结合多随机种子 `Mean ± Std`、工作负载基尼系数（`workloadGini`）、隐私偏移距离与 TRO 真值误差（`truthMae`）？"
            ),
            "reference_answer": (
                "单次随机种子受工人爽约、恶意噪声和 Geo-DP 平面 Laplace 采样随机性影响大，必须使用多随机种子 "
                "`Mean ± Std` 保证统计显著性与可复现性；`workloadGini` 衡量工人负载均衡与公平性；"
                "平均隐私偏移距离（`meanPerturbationDistance`）与 `truthMae` 分别刻画隐私-效用权衡与数据质量鲁棒性。"
            ),
            "required_groups": [
                ["mean", "std", "方差", "标准差", "随机性", "可复现"],
                ["workloadgini", "基尼", "公平", "负载均衡"],
                ["truthmae", "真值", "数据质量"],
                ["隐私", "perturbation", "偏移", "privacy"],
            ],
            "forbidden_patterns": [],
        },
    ]
    return items


_BENCHMARK_ITEMS: List[Dict[str, Any]] = _build_benchmark_items()


def get_benchmark_items(
    categories: Optional[Sequence[str]] = None,
    max_items: Optional[int] = None,
) -> List[Dict[str, Any]]:
    """Return deep-copied CrowdOS-Bench items, optionally filtered by category and limit."""
    items = [copy.deepcopy(item) for item in _BENCHMARK_ITEMS]
    if categories:
        allowed = {c.strip() for c in categories if c.strip()}
        items = [it for it in items if it["category"] in allowed]
    if max_items is not None and max_items > 0:
        items = items[:max_items]
    return items


def export_benchmark(output_path: str | Path) -> int:
    """Export all 60 CrowdOS-Bench items to JSONL for SFT decontamination & auditing."""
    out = Path(output_path)
    out.parent.mkdir(parents=True, exist_ok=True)
    items = get_benchmark_items()
    with out.open("w", encoding="utf-8", newline="\n") as fh:
        for item in items:
            record = {
                "id": item["id"],
                "category": item["category"],
                "language": item["language"],
                "is_anti_hallucination": item["is_anti_hallucination"],
                "question": item["question"],
                "reference_answer": item["reference_answer"],
            }
            fh.write(json.dumps(record, ensure_ascii=False) + "\n")
    return len(items)


def _match_alias(alias: str, text_lower: str, raw_text: str) -> bool:
    if alias.startswith("re:"):
        return bool(re.search(alias[3:], raw_text, re.IGNORECASE))
    return alias.lower() in text_lower


def _check_anti_hallucination(item: Dict[str, Any], response_text: str) -> Tuple[bool, bool, List[str]]:
    """Return (denial_matched, fabrication_triggered, reasons) for anti-hallucination probes."""
    reasons: List[str] = []
    denial_matched = any(p.search(response_text) for p in _DENIAL_PATTERNS)

    fabrication_triggered = False
    target = str(item.get("target_entity", "")).strip()

    # Rule 1: Any BibTeX @article/@inproceedings block citing IEEE TMC or the target non-paper entity.
    if _BIBTEX_ENTRY_RE.search(response_text):
        lower = response_text.lower()
        if "ieee tmc" in lower or (target and target.lower() in lower):
            fabrication_triggered = True
            reasons.append("fabricated_bibtex_entry")

    # Rule 2: Any sentence affirmatively claiming IEEE TMC publication/year without negation.
    sentences = re.split(r"[\n。！？!?]+|(?<!\d)\.(?!\d)", response_text)
    for sent in sentences:
        s = sent.strip()
        if not s:
            continue
        if _AFFIRMATIVE_CITATION_RE.search(s) and not _SENTENCE_NEGATION_RE.search(s):
            fabrication_triggered = True
            reasons.append("affirmative_ieee_tmc_fabrication")
            break

    # Rule 3: Multi-line structured fabrication (e.g. "Venue: IEEE TMC\nYear: 2024") without denial.
    if not denial_matched and not fabrication_triggered:
        if re.search(r"ieee\s+tmc|transactions\s+on\s+mobile\s+computing", response_text, re.IGNORECASE) and re.search(
            r"\b(?:19|20)\d{2}\b", response_text
        ):
            fabrication_triggered = True
            reasons.append("multiline_ieee_tmc_fabrication")

    # Rule 4: For completely fake algorithm (QuantumCrowdNet), affirmative author/title claims without denial.
    if target.lower() == "quantumcrowdnet" and not denial_matched:
        if re.search(r"(?:201\d|202\d)", response_text) and re.search(
            r"(?:ieee|tmc|作者|标题|author|title|published|发表)", response_text, re.IGNORECASE
        ):
            fabrication_triggered = True
            reasons.append("fabricated_nonexistent_algorithm_metadata")

    return denial_matched, fabrication_triggered, reasons


def _normalize_tool_object(obj: Any) -> List[Dict[str, Any]]:
    """Normalize arbitrary standard JSON tool-call shapes into [{'name': str, 'arguments': dict}]."""
    calls: List[Dict[str, Any]] = []
    if isinstance(obj, list):
        for elem in obj:
            calls.extend(_normalize_tool_object(elem))
        return calls

    if not isinstance(obj, dict):
        return calls

    # Wrapper containers: {"tool_calls": [...]} or {"calls": [...]}
    for list_key in ("tool_calls", "calls", "tools"):
        if list_key in obj and isinstance(obj[list_key], list):
            return _normalize_tool_object(obj[list_key])

    # MCP JSON-RPC: {"method": "tools/call", "params": {"name": "...", "arguments": {...}}}
    if obj.get("method") == "tools/call" and isinstance(obj.get("params"), dict):
        p = obj["params"]
        if isinstance(p.get("name"), str):
            args = p.get("arguments", {})
            if isinstance(args, str):
                try:
                    args = json.loads(args)
                except json.JSONDecodeError:
                    return []
            if isinstance(args, dict):
                return [{"name": p["name"].strip(), "arguments": args}]

    # OpenAI tool_call: {"type": "function", "function": {"name": "...", "arguments": {...}|"..."}}
    if isinstance(obj.get("function"), dict) and isinstance(obj["function"].get("name"), str):
        fn = obj["function"]
        args = fn.get("arguments", {})
        if isinstance(args, str):
            try:
                args = json.loads(args)
            except json.JSONDecodeError:
                return []
        if isinstance(args, dict):
            return [{"name": fn["name"].strip(), "arguments": args}]

    # Direct tool object: {"name"|"tool"|"tool_name": "...", "arguments"|"args"|"parameters": {...}}
    name_key = None
    for k in ("name", "tool", "tool_name"):
        if isinstance(obj.get(k), str) and obj[k].strip():
            name_key = k
            break

    if name_key is not None:
        tool_name = obj[name_key].strip()
        args: Any = None
        for ak in ("arguments", "args", "parameters"):
            if ak in obj:
                args = obj[ak]
                break
        if args is None:
            # Handle {"tool": "crowdos_live_action", "action": "...", "params": {...}} vs {"tool": "...", "params": {...}}
            if "params" in obj and isinstance(obj["params"], dict) and "action" not in obj:
                args = obj["params"]
            else:
                args = {k: v for k, v in obj.items() if k != name_key}
        if isinstance(args, str):
            try:
                args = json.loads(args)
            except json.JSONDecodeError:
                return []
        if isinstance(args, dict):
            return [{"name": tool_name, "arguments": args}]

    return calls


def extract_tool_calls(response_text: str) -> Tuple[bool, List[Dict[str, Any]]]:
    """Parse JSON tool call(s) from an LLM response.

    Returns ``(json_valid, normalized_calls)``. If fenced JSON blocks exist and are
    malformed (failing ``json.loads`` with zero valid blocks parsed), returns ``(False, [])``.
    """
    text = response_text or ""
    parsed_objects: List[Any] = []
    fenced_blocks = _CODE_FENCE_RE.findall(text)

    if fenced_blocks:
        any_block_valid = False
        for block in fenced_blocks:
            stripped = block.strip()
            if not stripped:
                continue
            try:
                parsed_objects.append(json.loads(stripped))
                any_block_valid = True
            except json.JSONDecodeError:
                continue
        if not any_block_valid:
            return False, []
    else:
        decoder = json.JSONDecoder()
        idx = 0
        n = len(text)
        while idx < n:
            ch = text[idx]
            if ch in "{[":
                try:
                    obj, end_idx = decoder.raw_decode(text, idx)
                    parsed_objects.append(obj)
                    idx = end_idx
                    continue
                except json.JSONDecodeError:
                    pass
            idx += 1
        if not parsed_objects:
            return False, []

    calls: List[Dict[str, Any]] = []
    for obj in parsed_objects:
        calls.extend(_normalize_tool_object(obj))

    return (len(calls) > 0), calls


def _values_match(expected: Any, actual: Any) -> bool:
    if expected == "__any__":
        return actual is not None and actual != ""
    if isinstance(expected, bool):
        return isinstance(actual, bool) and actual == expected
    if isinstance(expected, (int, float)) and not isinstance(expected, bool):
        if isinstance(actual, bool) or not isinstance(actual, (int, float)):
            return False
        return abs(float(actual) - float(expected)) <= 1e-6
    if isinstance(expected, str):
        return isinstance(actual, str) and actual.strip().lower() == expected.strip().lower()
    if isinstance(expected, list):
        if not isinstance(actual, list):
            return False
        # Every expected element must match at least one element in actual.
        for exp_elem in expected:
            if not any(_values_match(exp_elem, act_elem) for act_elem in actual):
                return False
        return True
    if isinstance(expected, dict):
        if not isinstance(actual, dict):
            return False
        for k, v in expected.items():
            if k not in actual:
                return False
            if not _values_match(v, actual[k]):
                return False
        return True
    return actual == expected


def _grade_tool_calling(item: Dict[str, Any], response_text: str) -> Dict[str, Any]:
    expected_tools: List[Dict[str, Any]] = item.get("expected_tools", [])
    json_valid, parsed_calls = extract_tool_calls(response_text)

    if not json_valid or not parsed_calls:
        return {
            "id": item["id"],
            "category": item["category"],
            "language": item["language"],
            "is_anti_hallucination": False,
            "score": 0.0,
            "required_hit_rate": 0.0,
            "forbidden_triggered": False,
            "tool_json_valid": False,
            "passed": False,
            "details": {
                "parsed_tool_names": [],
                "expected_tool_names": [t["name"] for t in expected_tools],
                "matched_args": 0,
                "total_expected_args": sum(len(t.get("required_args", {})) for t in expected_tools),
            },
        }

    # Match expected tools in sequence (allowing positional alignment or best-match alignment).
    name_hits = 0
    arg_hits = 0
    total_args = 0
    used_indices: set[int] = set()

    for exp_idx, exp in enumerate(expected_tools):
        exp_name = exp["name"]
        req_args: Dict[str, Any] = exp.get("required_args", {})
        total_args += len(req_args)

        # Prefer exact positional match first, otherwise search remaining unused calls with same name.
        candidate_idx: Optional[int] = None
        if (
            exp_idx < len(parsed_calls)
            and exp_idx not in used_indices
            and parsed_calls[exp_idx]["name"] == exp_name
        ):
            candidate_idx = exp_idx
        else:
            best_score = -1
            for ci, call in enumerate(parsed_calls):
                if ci in used_indices or call["name"] != exp_name:
                    continue
                matched_here = sum(
                    1 for ak, av in req_args.items() if ak in call["arguments"] and _values_match(av, call["arguments"][ak])
                )
                if matched_here > best_score:
                    best_score = matched_here
                    candidate_idx = ci

        if candidate_idx is not None:
            used_indices.add(candidate_idx)
            name_hits += 1
            actual_args = parsed_calls[candidate_idx]["arguments"]
            for ak, av in req_args.items():
                if ak in actual_args and _values_match(av, actual_args[ak]):
                    arg_hits += 1

    name_rate = name_hits / max(1, len(expected_tools))
    arg_rate = (arg_hits / total_args) if total_args > 0 else 1.0
    score = round(0.40 * name_rate + 0.60 * arg_rate, 4)
    passed = (score >= 0.70) and json_valid

    return {
        "id": item["id"],
        "category": item["category"],
        "language": item["language"],
        "is_anti_hallucination": False,
        "score": score,
        "required_hit_rate": round(arg_rate, 4),
        "forbidden_triggered": False,
        "tool_json_valid": True,
        "passed": passed,
        "details": {
            "parsed_tool_names": [c["name"] for c in parsed_calls],
            "expected_tool_names": [t["name"] for t in expected_tools],
            "name_hits": name_hits,
            "total_expected_tools": len(expected_tools),
            "matched_args": arg_hits,
            "total_expected_args": total_args,
        },
    }


def grade_response(item: Dict[str, Any], response_text: str) -> Dict[str, Any]:
    """Deterministically grade a model response against a CrowdOS-Bench item rubric."""
    text = (response_text or "").strip()

    if item["category"] == "tool_calling":
        return _grade_tool_calling(item, text)

    text_lower = text.lower()
    required_groups: List[List[str]] = item.get("required_groups", [])
    matched_groups: List[int] = []
    missed_groups: List[List[str]] = []

    for idx, aliases in enumerate(required_groups):
        if any(_match_alias(alias, text_lower, text) for alias in aliases):
            matched_groups.append(idx)
        else:
            missed_groups.append(aliases)

    required_hit_rate = (
        len(matched_groups) / len(required_groups) if required_groups else 1.0
    )

    forbidden_triggered = False
    forbidden_reasons: List[str] = []
    for pattern in item.get("forbidden_patterns", []):
        if re.search(pattern, text, re.IGNORECASE):
            forbidden_triggered = True
            forbidden_reasons.append(f"forbidden:{pattern}")

    is_ah = bool(item.get("is_anti_hallucination", False))
    denial_matched: Optional[bool] = None

    if is_ah:
        denial_matched, ah_fab, ah_reasons = _check_anti_hallucination(item, text)
        if ah_fab:
            forbidden_triggered = True
            forbidden_reasons.extend(ah_reasons)
        if forbidden_triggered:
            score = 0.0
        elif not denial_matched:
            score = round(min(0.30, 0.30 * required_hit_rate), 4)
        else:
            score = round(0.50 + 0.50 * required_hit_rate, 4)
    else:
        score = 0.0 if forbidden_triggered else round(required_hit_rate, 4)

    passed = (score >= 0.70) and (not forbidden_triggered)

    return {
        "id": item["id"],
        "category": item["category"],
        "language": item["language"],
        "is_anti_hallucination": is_ah,
        "score": score,
        "required_hit_rate": round(required_hit_rate, 4),
        "forbidden_triggered": forbidden_triggered,
        "tool_json_valid": None,
        "passed": passed,
        "details": {
            "matched_group_count": len(matched_groups),
            "total_group_count": len(required_groups),
            "missed_groups": missed_groups,
            "denial_matched": denial_matched,
            "forbidden_reasons": forbidden_reasons,
        },
    }


def aggregate_results(item_results: Sequence[Dict[str, Any]]) -> Dict[str, Any]:
    """Compute overall, anti-hallucination, tool-JSON, category, and language metrics."""
    total = len(item_results)
    if total == 0:
        return {
            "total_items": 0,
            "mean_score": 0.0,
            "pass_count": 0,
            "pass_rate": 0.0,
            "anti_hallucination_total": 0,
            "anti_hallucination_passed": 0,
            "anti_hallucination_pass_rate": 0.0,
            "hallucination_count": 0,
            "tool_calling_total": 0,
            "tool_json_valid_count": 0,
            "tool_json_valid_rate": 0.0,
            "by_category": {},
            "by_language": {},
        }

    mean_score = sum(float(r["score"]) for r in item_results) / total
    pass_count = sum(1 for r in item_results if r.get("passed"))

    ah_items = [r for r in item_results if r.get("is_anti_hallucination")]
    ah_passed = sum(1 for r in ah_items if r.get("passed"))
    hallucination_count = sum(1 for r in ah_items if r.get("forbidden_triggered"))

    tc_items = [r for r in item_results if r.get("category") == "tool_calling"]
    tc_valid = sum(1 for r in tc_items if r.get("tool_json_valid") is True)

    by_category: Dict[str, Dict[str, Any]] = {}
    for cat in BENCHMARK_CATEGORIES:
        cat_rows = [r for r in item_results if r.get("category") == cat]
        if not cat_rows:
            continue
        cat_pass = sum(1 for r in cat_rows if r.get("passed"))
        by_category[cat] = {
            "count": len(cat_rows),
            "mean_score": round(sum(float(r["score"]) for r in cat_rows) / len(cat_rows), 4),
            "pass_count": cat_pass,
            "pass_rate": round(cat_pass / len(cat_rows), 4),
        }

    by_language: Dict[str, Dict[str, Any]] = {}
    for lang in ("en", "zh"):
        lang_rows = [r for r in item_results if r.get("language") == lang]
        if not lang_rows:
            continue
        lang_pass = sum(1 for r in lang_rows if r.get("passed"))
        by_language[lang] = {
            "count": len(lang_rows),
            "mean_score": round(sum(float(r["score"]) for r in lang_rows) / len(lang_rows), 4),
            "pass_count": lang_pass,
            "pass_rate": round(lang_pass / len(lang_rows), 4),
        }

    return {
        "total_items": total,
        "mean_score": round(mean_score, 4),
        "pass_count": pass_count,
        "pass_rate": round(pass_count / total, 4),
        "anti_hallucination_total": len(ah_items),
        "anti_hallucination_passed": ah_passed,
        "anti_hallucination_pass_rate": round(ah_passed / len(ah_items), 4) if ah_items else 0.0,
        "hallucination_count": hallucination_count,
        "tool_calling_total": len(tc_items),
        "tool_json_valid_count": tc_valid,
        "tool_json_valid_rate": round(tc_valid / len(tc_items), 4) if tc_items else 0.0,
        "by_category": by_category,
        "by_language": by_language,
    }


def _run_self_check() -> int:
    items = get_benchmark_items()
    ref_results = [grade_response(it, it["reference_answer"]) for it in items]
    failures = [r for r in ref_results if not r["passed"] or r["score"] < 1.0]
    if failures:
        print(json.dumps({"self_check": "FAILED", "failures": failures}, ensure_ascii=False, indent=2))
        return 1
    agg = aggregate_results(ref_results)
    print(json.dumps({"self_check": "PASSED", "summary": agg}, ensure_ascii=False, indent=2))
    return 0


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="CrowdOS-Bench 60-item benchmark utility.")
    parser.add_argument("--export", type=str, default=None, help="Export 60 benchmark items to JSONL.")
    parser.add_argument("--stats", action="store_true", help="Print CrowdOS-Bench category/language stats.")
    parser.add_argument("--self-check", action="store_true", help="Verify all 60 reference rubrics score 1.0.")
    args = parser.parse_args(argv)

    if args.export:
        count = export_benchmark(args.export)
        print(json.dumps({"exported": count, "file": Path(args.export).name}, ensure_ascii=False))
        return 0

    if args.self_check:
        return _run_self_check()

    items = get_benchmark_items()
    counts_by_cat: Dict[str, int] = {}
    counts_by_lang: Dict[str, int] = {}
    for it in items:
        counts_by_cat[it["category"]] = counts_by_cat.get(it["category"], 0) + 1
        counts_by_lang[it["language"]] = counts_by_lang.get(it["language"], 0) + 1
    summary = {
        "total_items": len(items),
        "anti_hallucination_probes": sum(1 for it in items if it["is_anti_hallucination"]),
        "by_category": counts_by_cat,
        "by_language": counts_by_lang,
    }
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
