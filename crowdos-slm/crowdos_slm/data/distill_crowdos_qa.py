"""Deterministic CrowdOS 2.0 repository distiller for bilingual SFT QA & RAG corpus.

Parses real live source files under ``--repo-root`` (Java 8 SPI algorithms and
``@PaperReference`` annotations, ``McpToolExecutor.java``, ``CommandRouter.java``,
``OpenApiSpecBuilder.java``, ``AgentChatServiceImpl.java``, ``CrowdOSProperties.java``,
``CrowdOSAuthProperties.java``, ``pom.xml``, kernel contracts, and Markdown guides)
to emit:

1. ``crowdos_qa_sft.jsonl`` — 900+ bilingual (CN + EN) ChatML SFT examples covering
   framework usage, architecture, CLI/REST recipes, all 15 algorithms (8 verified
   ``@PaperReference`` + 2 non-paper SPI extensions + 5 baselines) with exact
   citations and anti-hallucination probes, multi-step MCP/Agent JSON tool-calling
   trajectories (12 live CrowdBot tools), Java 8 SPI kernel rules, ``PaperReproRunner``,
   and research/privacy/incentive/field topics.
2. ``crowdos_docs_rag.jsonl`` — chunked CrowdOS documentation and structured code
   records conforming to the frozen RAG schema:
   ``{doc_id, source_type, title, section, citation, text, metadata}``.
3. ``distill_stats.json`` — sanitized summary counts (no private host paths).
"""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Tuple

from crowdos_slm import SYSTEM_PROMPT_EN, SYSTEM_PROMPT_ZH


# ---------------------------------------------------------------------------
# Low-level file & text helpers
# ---------------------------------------------------------------------------

def _read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8", errors="replace")


def _clean_ws(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip()


def _unescape_java_string(raw: str) -> str:
    return (
        raw.replace('\\"', '"')
        .replace("\\n", "\n")
        .replace("\\t", "\t")
        .replace("\\\\", "\\")
    )


def _camel_to_kebab(name: str) -> str:
    return re.sub(r"([a-z0-9])([A-Z])", r"\1-\2", name).lower()


def _normalize_prompt_key(text: str) -> str:
    lowered = text.lower().strip()
    lowered = re.sub(r"[\s\W_]+", "", lowered, flags=re.UNICODE)
    return lowered


def _stable_id(prefix: str, key: str) -> str:
    digest = hashlib.sha1(key.encode("utf-8")).hexdigest()[:12]
    return f"{prefix}_{digest}"


def _make_chat_example(
    category: str,
    language: str,
    user_prompt: str,
    assistant_answer: str,
    source: str,
) -> Dict[str, Any]:
    sys_prompt = SYSTEM_PROMPT_ZH if language == "zh" else SYSTEM_PROMPT_EN
    clean_user = user_prompt.strip()
    clean_assistant = assistant_answer.strip()
    return {
        "id": _stable_id(f"crowdos_{category}_{language}", clean_user),
        "category": category,
        "language": language,
        "source": source,
        "messages": [
            {"role": "system", "content": sys_prompt},
            {"role": "user", "content": clean_user},
            {"role": "assistant", "content": clean_assistant},
        ],
    }


def _make_rag_doc(
    doc_id: str,
    source_type: str,
    title: str,
    section: str,
    citation: str,
    text: str,
    metadata: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    if source_type not in ("crowdos_docs", "crowdos_code", "mcs_papers"):
        raise ValueError(f"Unsupported source_type: {source_type}")
    return {
        "doc_id": doc_id,
        "source_type": source_type,
        "title": title.strip(),
        "section": section.strip(),
        "citation": citation.strip(),
        "text": text.strip(),
        "metadata": metadata or {},
    }


# ---------------------------------------------------------------------------
# Real CrowdOS 2.0 Repository Parsers
# ---------------------------------------------------------------------------

def parse_pom_modules(repo_root: Path) -> Dict[str, Any]:
    """Parse root pom.xml for reactor modules, version, JDK 8, and Spring Boot baseline."""
    pom_path = repo_root / "pom.xml"
    info: Dict[str, Any] = {
        "group_id": "cn.crowdos",
        "artifact_id": "CrowdOS",
        "version": "1.0.4",
        "spring_boot_version": "2.3.3.RELEASE",
        "java_version": "8",
        "child_modules": [],
        "total_reactor_modules": 8,
    }
    if not pom_path.exists():
        return info

    tree = ET.parse(pom_path)
    root = tree.getroot()
    ns_match = re.match(r"\{([^}]+)\}", root.tag)
    ns = {"m": ns_match.group(1)} if ns_match else {}

    def _find_text(elem: ET.Element, tag_path: str, default: str = "") -> str:
        if ns:
            prefixed = "/".join(f"m:{part}" for part in tag_path.split("/"))
            node = elem.find(prefixed, ns)
        else:
            node = elem.find(tag_path)
        return node.text.strip() if node is not None and node.text else default

    info["group_id"] = _find_text(root, "groupId", info["group_id"])
    info["artifact_id"] = _find_text(root, "artifactId", info["artifact_id"])
    info["version"] = _find_text(root, "version", info["version"])
    info["spring_boot_version"] = _find_text(root, "parent/version", info["spring_boot_version"])
    info["java_version"] = _find_text(root, "properties/maven.compiler.source", info["java_version"])

    modules_path = "m:modules/m:module" if ns else "modules/module"
    child_modules = [
        node.text.strip()
        for node in root.findall(modules_path, ns)
        if node.text and node.text.strip()
    ]
    info["child_modules"] = child_modules
    info["total_reactor_modules"] = 1 + len(child_modules)
    return info


def _parse_paper_reference_block(java_text: str) -> Optional[Dict[str, Any]]:
    match = re.search(
        r"@PaperReference\s*\((.*?)\)\s*(?:public\s+)?class\s+(\w+)",
        java_text,
        flags=re.DOTALL,
    )
    if not match:
        return None
    body, class_name = match.group(1), match.group(2)
    fields: Dict[str, Any] = {"factory_class": class_name}
    for key, val in re.findall(r'(\w+)\s*=\s*"((?:[^"\\]|\\.)*)"', body):
        fields[key] = _unescape_java_string(val)
    year_match = re.search(r"year\s*=\s*(\d+)", body)
    if year_match:
        fields["year"] = int(year_match.group(1))
    return fields


def _extract_constraint_imports(java_text: str) -> List[str]:
    found = re.findall(
        r"import\s+cn\.crowdos\.kernel\.constraint\.([A-Z]\w+);",
        java_text,
    )
    return sorted(set(found))


def parse_paper_references(repo_root: Path) -> List[Dict[str, Any]]:
    """Dynamically extract all verified @PaperReference annotations from ALGO/ Java sources."""
    algo_dir = repo_root / "ALGO" / "src" / "main" / "java" / "cn" / "crowdos" / "aaas" / "algorithms"
    if not algo_dir.exists():
        return []

    factory_to_algo: Dict[str, str] = {}
    for prov_file in sorted(algo_dir.glob("*Provider.java")):
        prov_text = _read_text(prov_file)
        name_m = re.search(r'ALGO_NAME\s*=\s*"([^"]+)"', prov_text)
        fac_m = re.search(r"new\s+(\w+Factory)\s*\(", prov_text)
        if name_m and fac_m:
            factory_to_algo[fac_m.group(1)] = name_m.group(1)

    papers: List[Dict[str, Any]] = []
    for java_file in sorted(algo_dir.rglob("*.java")):
        text = _read_text(java_file)
        if "@PaperReference" not in text:
            continue
        parsed = _parse_paper_reference_block(text)
        if not parsed:
            continue
        factory_cls = parsed["factory_class"]
        algo_name = factory_to_algo.get(factory_cls, factory_cls.replace("Factory", ""))
        parsed["algorithm"] = algo_name
        parsed["source_file"] = java_file.relative_to(repo_root).as_posix()
        parsed["constraints"] = _extract_constraint_imports(text)
        papers.append(parsed)

    papers.sort(key=lambda item: (item.get("year", 0), item.get("algorithm", "")))
    return papers


def parse_algorithms(repo_root: Path) -> List[Dict[str, Any]]:
    """Parse all 15 CrowdOS algorithms (5 built-in, 8 @PaperReference SPI, 2 non-paper SPI)."""
    algorithms: List[Dict[str, Any]] = []

    # 1. Built-in kernel algorithms (5)
    builtin_specs = [
        (
            "DefaultAlgo",
            "AlgoFactoryAdapter.java",
            "Default constraint-satisfaction task allocation, recommendation, and participant selection baseline via AbstractTask.canAssignTo(Participant).",
            "默认约束匹配的任务分配、推荐与参与者选择基线（基于 AbstractTask.canAssignTo 双重校验）。",
            ["Any Constraint"],
        ),
        (
            "PTMost",
            "PTMostFactory.java",
            "Participant-centric distance-matrix greedy allocation maximizing tasks matched per worker under POIConstraint.",
            "面向参与者的距离矩阵贪心分配算法，在 POIConstraint 约束下最大化单名工人匹配的任务数量。",
            ["POIConstraint"],
        ),
        (
            "T_Most",
            "T_MostFactory.java",
            "Task-centric greedy distance-matrix allocation maximizing completed task coverage at minimal travel distance.",
            "面向任务的贪心空间分配基线，在距离约束下最大化完成任务数并尽量降低出行距离。",
            ["POIConstraint"],
        ),
        (
            "T_Random",
            "T_RandomFactory.java",
            "Randomized feasible distance-matrix allocation baseline used as an unbiased statistical lower bound in ablations.",
            "可行域内随机起点任务分配基线，用于科研消融实验的公平统计下界对比。",
            ["POIConstraint"],
        ),
        (
            "GGA_I",
            "GGA_IFactory.java",
            "Grouping Genetic Algorithm (GGA-I) evolutionary multi-task routing allocator optimizing spatial travel distance across generations.",
            "分组遗传算法（GGA-I）进化多任务组合优化分配器，跨代优化空间移动路径距离。",
            ["POIConstraint"],
        ),
    ]
    kernel_algo_dir = repo_root / "kernel" / "src" / "main" / "java" / "cn" / "crowdos" / "kernel" / "algorithms"
    for name, fname, summary_en, summary_zh, constraints in builtin_specs:
        fpath = kernel_algo_dir / fname
        algorithms.append(
            {
                "name": name,
                "origin": "builtin_kernel",
                "has_paper_reference": False,
                "factory_class": fname.replace(".java", ""),
                "source_file": fpath.relative_to(repo_root).as_posix() if fpath.exists() else f"kernel/.../{fname}",
                "summary_en": summary_en,
                "summary_zh": summary_zh,
                "constraints": constraints,
                "paper": None,
            }
        )

    # 2. SPI providers declared in ALGO/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider
    spi_file = (
        repo_root
        / "ALGO"
        / "src"
        / "main"
        / "resources"
        / "META-INF"
        / "services"
        / "cn.crowdos.kernel.algorithms.AlgoFactoryProvider"
    )
    algo_dir = repo_root / "ALGO" / "src" / "main" / "java" / "cn" / "crowdos" / "aaas" / "algorithms"

    provider_classes: List[str] = []
    if spi_file.exists():
        for line in _read_text(spi_file).splitlines():
            clean = line.strip()
            if clean and not clean.startswith("#"):
                provider_classes.append(clean)

    m5_summaries = {
        "HeteroCollab": (
            "Human-Machine-Thing (HMT) heterogeneous collaborative scheduler coordinating HUMAN, UAV, and VEHICLE nodes across travel time (dist/speed), battery safety margin, sensing coverage, reliability, and workload balance.",
            "人-机-物（HMT）异构协同调度扩展，统一协调 HUMAN、UAV 与 VEHICLE 三类节点，综合行程耗时、电量安全裕度、感知覆盖半径、可靠度与负载均衡，并在低电/超续航时过滤不可达节点。",
        ),
        "StackelbergIncentive": (
            "Stackelberg budget-feasible posted-price and online dynamic budget incentive allocator (inspired by Yang et al., ACM MobiCom 2012) guaranteeing IR, budget feasibility, and DSIC truthfulness via leave-one-out Myerson critical unit pricing.",
            "Stackelberg 预算可行挂牌定价与在线动态预算激励分配扩展（理论受 Yang et al. ACM MobiCom 2012 启发，但不带 @PaperReference 注解），结合留一法 Myerson 临界单价保证个体理性（IR）、预算可行与占优策略真实性（DSIC）。",
        ),
    }

    for fqcn in provider_classes:
        simple_prov = fqcn.split(".")[-1]
        prov_path = algo_dir / f"{simple_prov}.java"
        if not prov_path.exists():
            continue
        prov_text = _read_text(prov_path)
        name_m = re.search(r'ALGO_NAME\s*=\s*"([^"]+)"', prov_text)
        fac_m = re.search(r"new\s+(\w+Factory)\s*\(", prov_text)
        algo_name = name_m.group(1) if name_m else simple_prov.replace("Provider", "")
        fac_name = fac_m.group(1) if fac_m else f"{algo_name}Factory"
        fac_path = algo_dir / f"{fac_name}.java"
        fac_text = _read_text(fac_path) if fac_path.exists() else ""

        paper = _parse_paper_reference_block(fac_text) if fac_text else None
        constraints = _extract_constraint_imports(fac_text) if fac_text else []
        if paper:
            origin = "spi_paper"
            summary_en = paper.get("summary", "")
            summary_zh = _paper_summary_zh(algo_name, paper)
        else:
            origin = "spi_extension"
            summary_en, summary_zh = m5_summaries.get(
                algo_name,
                (
                    f"CrowdOS 2.0 SPI extension algorithm {algo_name} (no @PaperReference annotation).",
                    f"CrowdOS 2.0 非论文 SPI 扩展算法 {algo_name}（不带 @PaperReference 注解）。",
                ),
            )

        algorithms.append(
            {
                "name": algo_name,
                "origin": origin,
                "has_paper_reference": paper is not None,
                "provider_class": fqcn,
                "factory_class": fac_name,
                "source_file": fac_path.relative_to(repo_root).as_posix() if fac_path.exists() else "",
                "summary_en": summary_en,
                "summary_zh": summary_zh,
                "constraints": constraints,
                "paper": paper,
            }
        )

    return algorithms


def _paper_summary_zh(algo_name: str, paper: Dict[str, Any]) -> str:
    mapping = {
        "STCorrelatedMTA": "两阶段时空相关性异构多任务分配：阶段一构建任务时空/技能协同相关矩阵，阶段二在预算与单人容量约束下执行质量-成本比贪心选择及有界局部移动/交换优化。",
        "CompactDAG": "面向有向无环图（DAG）依赖任务图的紧凑调度：基于 DependenceConstraint 构建拓扑分层与关键路径优先级，将链式依赖任务聚类到相同或空间邻近工人以降低完工时间与交接开销。",
        "OnlineMultiSkill": "在线异构多技能任务组织与协作团队组建：对在线到达的多技能任务按单位成本边际未覆盖技能增益贪心选择最优单人或最小协作团队，并剪枝冗余成员。",
        "RobustTA": "可靠性感知的次模冗余鲁棒任务分配：依据工人履约概率 r_w 按单位成本边际联合成功概率增益迭代招募备份工人，直至满足 1 - prod(1 - r_w) >= theta_t（默认 0.9）。",
        "TaskMe": "支持主动最小绕行（FPMT）与机会低开销（MPMT）双模式的多任务分配，同时覆写 ParticipantSelectionAlgo 与 TaskAssignmentAlgo。",
        "PrivacyTruthfulAuction": "面向不可信平台的隐私保护单调反向拍卖：结合平面 Laplace 地理差分隐私位置/报价扰动、单调胜者选择与 Myerson 临界值真实支付，同时保障个体理性（IR）与占优策略真实性（DSIC）。",
        "CCS_TA": "压缩群智感知在线质量保障任务分配：构建任务空间径向相关核矩阵 K(i,j)=exp(-d(i,j)^2/(2*sigma^2))，维护未选子区域残差空间不确定度 u_i = 1 - max K(i,s)，在预算、容量与多约束下迭代选择单位成本信息增益与可靠度最优的（任务，工人）对。",
        "iCrowd": "面向便车群智感知（Piggyback Crowdsensing）的近似最优 k-深度概率覆盖任务分配：结合工人可靠度与距离衰减构建覆盖概率 p(w,t)，在预算与单人容量约束下执行次模边际增益-成本比贪心选择，并与最优单任务可行方案比较以保持 1-1/sqrt(e) 近似结构。",
    }
    return mapping.get(algo_name, paper.get("summary", ""))


def parse_mcp_tools(repo_root: Path) -> Dict[str, Any]:
    """Parse all 11 MCP tools, schemas, enums, and live actions from crowdos-cli."""
    mcp_path = (
        repo_root / "crowdos-cli" / "src" / "main" / "java" / "cn" / "crowdos" / "cli" / "mcp" / "McpToolExecutor.java"
    )
    live_path = (
        repo_root
        / "crowdos-cli"
        / "src"
        / "main"
        / "java"
        / "cn"
        / "crowdos"
        / "cli"
        / "service"
        / "LiveServerHttpClient.java"
    )
    result: Dict[str, Any] = {"tools": [], "enums": {}, "live_actions": []}
    if not mcp_path.exists():
        return result

    text = _read_text(mcp_path)
    const_map: Dict[str, str] = dict(
        re.findall(r'public static final String (TOOL_\w+)\s*=\s*"([^"]+)";', text)
    )

    for enum_name, body in re.findall(
        r"private static final List<String>\s+(\w+_ENUM)\s*=\s*Collections\.unmodifiableList\(Arrays\.asList\((.*?)\)\);",
        text,
        flags=re.DOTALL,
    ):
        result["enums"][enum_name] = re.findall(r'"([^"]+)"', body)

    # Parse live actions from LiveServerHttpClient.java
    if live_path.exists():
        live_text = _read_text(live_path)
        action_consts = dict(
            re.findall(r'public static final String (ACTION_\w+)\s*=\s*"([^"]+)";', live_text)
        )
        for const_name, http_method, endpoint in re.findall(
            r'map\.put\((ACTION_\w+),\s*new EndpointSpec\("(\w+)",\s*"([^"]+)"\)\);',
            live_text,
        ):
            action_name = action_consts.get(const_name, const_name.lower())
            result["live_actions"].append(
                {"action": action_name, "method": http_method, "endpoint": endpoint}
            )
        result["enums"]["LIVE_ACTION_ENUM"] = [a["action"] for a in result["live_actions"]]

    # Parse each tool descriptor & schema builder method
    for const_name, desc, schema_method in re.findall(
        r'buildToolDescriptor\(\s*(TOOL_\w+)\s*,\s*"((?:[^"\\]|\\.)*)"\s*,\s*(build\w+Schema)\(\)\s*\)',
        text,
        flags=re.DOTALL,
    ):
        tool_name = const_map.get(const_name, const_name)
        method_match = re.search(
            rf"private ObjectNode {re.escape(schema_method)}\(\)\s*\{{(.*?)return schema;\s*\}}",
            text,
            flags=re.DOTALL,
        )
        props: List[Dict[str, Any]] = []
        required: List[str] = []
        if method_match:
            body = method_match.group(1)
            # Scalar prop(...) or enumProp(...)
            for p_name, p_type, p_desc in re.findall(
                r'props\.set\("([^"]+)",\s*prop\("([^"]+)",\s*"((?:[^"\\]|\\.)*)"\)\);',
                body,
                flags=re.DOTALL,
            ):
                props.append({"name": p_name, "type": p_type, "description": _unescape_java_string(p_desc)})
            for p_name, p_type, enum_ref, p_desc in re.findall(
                r'props\.set\("([^"]+)",\s*enumProp\("([^"]+)",\s*([\w.]+),\s*"((?:[^"\\]|\\.)*)"\)\);',
                body,
                flags=re.DOTALL,
            ):
                enum_key = enum_ref.split(".")[-1]
                enum_vals = result["enums"].get(enum_key, [])
                if enum_key == "SUPPORTED_ACTIONS":
                    enum_vals = result["enums"].get("LIVE_ACTION_ENUM", [])
                elif enum_key == "SUPPORTED_SOURCE_TYPES":
                    enum_vals = ["BENCHMARK", "SWEEP", "INCENTIVE", "PRIVACY_TRADEOFF", "LIVE_SNAPSHOT"]
                props.append(
                    {
                        "name": p_name,
                        "type": p_type,
                        "enum": enum_vals,
                        "description": _unescape_java_string(p_desc),
                    }
                )
            # Array properties (e.g., algorithms, values)
            for var_name, arr_desc in re.findall(
                r'(\w+Prop)\.put\("type",\s*"array"\);\s*\1\.put\("description",\s*"((?:[^"\\]|\\.)*)"\);',
                body,
                flags=re.DOTALL,
            ):
                set_m = re.search(rf'props\.set\("([^"]+)",\s*{re.escape(var_name)}\);', body)
                if set_m:
                    props.append(
                        {
                            "name": set_m.group(1),
                            "type": "array",
                            "description": _unescape_java_string(arr_desc),
                        }
                    )
            req_m = re.search(r"addRequired\(schema,\s*([^)]+)\);", body)
            if req_m:
                required = re.findall(r'"([^"]+)"', req_m.group(1))

        # Deduplicate properties preserving order
        seen_p = set()
        unique_props = []
        for p in props:
            if p["name"] not in seen_p:
                seen_p.add(p["name"])
                unique_props.append(p)

        result["tools"].append(
            {
                "name": tool_name,
                "description": _unescape_java_string(desc),
                "properties": unique_props,
                "required": required,
            }
        )

    return result


def parse_web_agent_tools(repo_root: Path) -> Dict[str, Any]:
    """Parse all live Web AI Agent (CrowdBot) tools and env vars from AgentChatServiceImpl.java."""
    agent_path = (
        repo_root
        / "crowdos-server"
        / "src"
        / "main"
        / "java"
        / "cn"
        / "crowdos"
        / "server"
        / "service"
        / "AgentChatServiceImpl.java"
    )
    info: Dict[str, Any] = {"tools": [], "mutating_tools": [], "env_vars": {}, "max_steps": 8}
    if not agent_path.exists():
        return info

    text = _read_text(agent_path)
    for const_name, env_name in re.findall(
        r'public static final String (ENV_\w+)\s*=\s*"([^"]+)";', text
    ):
        info["env_vars"][const_name] = env_name

    mut_m = re.search(
        r"MUTATING_TOOLS\s*=\s*Collections\.unmodifiableSet\(new HashSet<>\(Arrays\.asList\((.*?)\)\)\);",
        text,
        flags=re.DOTALL,
    )
    if mut_m:
        info["mutating_tools"] = re.findall(r'"([^"]+)"', mut_m.group(1))

    max_m = re.search(r"MAX_ALLOWED_STEPS\s*=\s*(\d+);", text)
    if max_m:
        info["max_steps"] = int(max_m.group(1))

    block_m = re.search(
        r"private ArrayNode buildOpenAiToolSchemas\(\)\s*\{(.*?)return tools;\s*\}",
        text,
        flags=re.DOTALL,
    )
    if not block_m:
        return info

    block = block_m.group(1)
    tool_chunks = re.split(r"tools\.add\(toolSchema\(", block)[1:]
    for chunk in tool_chunks:
        head_m = re.match(r'\s*"([^"]+)"\s*,\s*"((?:[^"\\]|\\.)*)"', chunk, flags=re.DOTALL)
        if not head_m:
            continue
        t_name = head_m.group(1)
        t_desc = _unescape_java_string(head_m.group(2))
        props: List[Dict[str, Any]] = []
        for p_name, p_type, p_desc in re.findall(
            r'propDef\("([^"]+)",\s*"([^"]+)",\s*"((?:[^"\\]|\\.)*)"\)', chunk
        ):
            props.append({"name": p_name, "type": p_type, "description": _unescape_java_string(p_desc)})
        for p_name, item_type, p_desc in re.findall(
            r'propArrayDef\("([^"]+)",\s*"([^"]+)",\s*"((?:[^"\\]|\\.)*)"\)', chunk
        ):
            props.append(
                {
                    "name": p_name,
                    "type": f"array<{item_type}>",
                    "description": _unescape_java_string(p_desc),
                }
            )
        req_m = re.search(r'Collections\.singletonList\("([^"]+)"\)', chunk)
        required = [req_m.group(1)] if req_m else []
        info["tools"].append(
            {
                "name": t_name,
                "description": t_desc,
                "properties": props,
                "required": required,
                "mutating": t_name in info["mutating_tools"],
            }
        )
    return info


def parse_cli_commands(repo_root: Path) -> Dict[str, Any]:
    """Parse CLI commands and exact usage lines from CommandRouter.java."""
    router_path = (
        repo_root / "crowdos-cli" / "src" / "main" / "java" / "cn" / "crowdos" / "cli" / "command" / "CommandRouter.java"
    )
    info: Dict[str, Any] = {
        "version": "CrowdOS CLI v2.0",
        "default_memo_file": ".crowdos/memo.json",
        "top_commands": [],
        "usages": [],
    }
    if not router_path.exists():
        return info

    text = _read_text(router_path)
    ver_m = re.search(r'VERSION_TEXT\s*=\s*"([^"]+)"', text)
    if ver_m:
        info["version"] = ver_m.group(1)
    memo_m = re.search(r'DEFAULT_MEMO_FILE\s*=\s*"([^"]+)"', text)
    if memo_m:
        info["default_memo_file"] = memo_m.group(1)

    top_cmds = re.findall(r'case\s+"([a-z]+)":\s*\n\s*return handle', text)
    info["top_commands"] = top_cmds

    usages: List[str] = []
    seen = set()
    for raw in re.findall(r'out\.println\("((?:[^"\\]|\\.)*)"\);', text):
        unesc = _unescape_java_string(raw).strip()
        if unesc.startswith("Usage: crowdos "):
            cmd_line = unesc[len("Usage: ") :].strip()
        elif unesc.startswith("crowdos "):
            cmd_line = unesc
        else:
            continue
        if cmd_line not in seen:
            seen.add(cmd_line)
            usages.append(cmd_line)
    info["usages"] = usages
    return info


def parse_rest_endpoints(repo_root: Path) -> Dict[str, Any]:
    """Parse OpenAPI metadata, tags, and all /api/v1/* endpoints from OpenApiSpecBuilder.java."""
    spec_path = (
        repo_root
        / "crowdos-server"
        / "src"
        / "main"
        / "java"
        / "cn"
        / "crowdos"
        / "server"
        / "controller"
        / "OpenApiSpecBuilder.java"
    )
    info: Dict[str, Any] = {
        "openapi_version": "3.0.3",
        "api_title": "CrowdOS 2.0 Live Server API",
        "api_version": "1.0.4",
        "tags": [],
        "endpoints": [],
    }
    if not spec_path.exists():
        return info

    text = _read_text(spec_path)
    for key, const_name in [
        ("openapi_version", "OPENAPI_VERSION"),
        ("api_title", "API_TITLE"),
        ("api_version", "API_VERSION"),
    ]:
        m = re.search(rf'{const_name}\s*=\s*"([^"]+)"', text)
        if m:
            info[key] = m.group(1)

    for tag_name, tag_desc in re.findall(
        r'tags\.add\(tag\("([^"]+)",\s*"((?:[^"\\]|\\.)*)"\)\);', text
    ):
        info["tags"].append({"name": tag_name, "description": _unescape_java_string(tag_desc)})

    paths_m = re.search(
        r"private static Map<String, Object> buildPaths\(\)\s*\{(.*?)return paths;\s*\}",
        text,
        flags=re.DOTALL,
    )
    if not paths_m:
        return info

    body = paths_m.group(1)
    # 1. Single-method paths.put("/api/v1/...", pathItem("get", operation("Tag", "opId", "summary", ...)))
    seen_ep = set()
    for path, method, tag, op_id, summary in re.findall(
        r'paths\.put\("(/api/v1/[^"]+)"\s*,\s*pathItem\(\s*"(\w+)"\s*,\s*operation\("([^"]+)"\s*,\s*"([^"]+)"\s*,\s*"((?:[^"\\]|\\.)*)"',
        body,
        flags=re.DOTALL,
    ):
        ep_key = (method.upper(), path)
        if ep_key not in seen_ep:
            seen_ep.add(ep_key)
            info["endpoints"].append(
                {
                    "method": method.upper(),
                    "path": path,
                    "tag": tag,
                    "operation_id": op_id,
                    "summary": _unescape_java_string(summary),
                }
            )

    # 2. Multi-method map variables: <var>.put("get", operation(...)); paths.put("/api/v1/...", <var>);
    var_ops: Dict[str, List[Tuple[str, str, str, str]]] = {}
    for var_name, method, tag, op_id, summary in re.findall(
        r'(\w+Item)\.put\("(\w+)"\s*,\s*operation\("([^"]+)"\s*,\s*"([^"]+)"\s*,\s*"((?:[^"\\]|\\.)*)"',
        body,
        flags=re.DOTALL,
    ):
        var_ops.setdefault(var_name, []).append(
            (method.upper(), tag, op_id, _unescape_java_string(summary))
        )

    for path, var_name in re.findall(r'paths\.put\("(/api/v1/[^"]+)"\s*,\s*(\w+Item)\);', body):
        for method, tag, op_id, summary in var_ops.get(var_name, []):
            ep_key = (method, path)
            if ep_key not in seen_ep:
                seen_ep.add(ep_key)
                info["endpoints"].append(
                    {
                        "method": method,
                        "path": path,
                        "tag": tag,
                        "operation_id": op_id,
                        "summary": summary,
                    }
                )

    info["endpoints"].sort(key=lambda e: (e["path"], e["method"]))
    return info


def parse_properties(repo_root: Path) -> Dict[str, Any]:
    """Parse crowdos.* and crowdos.auth.* properties from Java @ConfigurationProperties classes."""
    core_path = (
        repo_root / "crowdos-spring-boot-starter" / "src" / "main" / "java" / "cn" / "crowdos" / "starter" / "CrowdOSProperties.java"
    )
    auth_path = (
        repo_root / "crowdos-server" / "src" / "main" / "java" / "cn" / "crowdos" / "server" / "config" / "CrowdOSAuthProperties.java"
    )
    props: Dict[str, Any] = {"storage_types": ["MEMORY", "JSON", "H2"], "core": [], "auth": []}

    if core_path.exists():
        text = _read_text(core_path)
        enum_m = re.search(r"public enum StorageType\s*\{(.*?)\}", text, flags=re.DOTALL)
        if enum_m:
            found_types = re.findall(r"\b(MEMORY|JSON|H2)\b", enum_m.group(1))
            if found_types:
                props["storage_types"] = list(dict.fromkeys(found_types))

        field_descs = {
            "defaultAlgorithm": "Default algorithm selected after kernel initialization when non-blank and registered.",
            "autoInitializeKernel": "Whether CrowdKernel.initial() is automatically called on Spring Boot startup.",
            "storageType": "Persistence backend strategy: MEMORY, JSON (atomic files), or H2 (embedded SQLite-like H2 DB in crowdos-server).",
            "storageDir": "Directory storing persistent files when storageType is JSON or H2 (starter default: crowdos-data; server default: ./crowdos-runtime-data).",
            "goodQualityThreshold": "Quality score threshold (>=) awarding credibility in QualityFeedbackService (must satisfy 0.0 <= bad <= good <= 1.0).",
            "badQualityThreshold": "Quality score threshold (<) penalizing credibility in QualityFeedbackService.",
            "enableEventLogging": "Whether to attach an SLF4J lifecycle event logging listener to KernelEventBus.",
        }
        for p_type, field_name, default_val in re.findall(
            r"private\s+(String|boolean|double|StorageType)\s+(\w+)\s*=\s*([^;]+);", text
        ):
            props["core"].append(
                {
                    "property": f"crowdos.{_camel_to_kebab(field_name)}",
                    "field": field_name,
                    "type": p_type,
                    "default": default_val.strip().strip('"'),
                    "description": field_descs.get(field_name, ""),
                }
            )

    if auth_path.exists():
        text = _read_text(auth_path)
        auth_descs = {
            "enabled": "Enable optional field-deployment passcode authentication across /api/v1/** endpoints (false by default).",
            "passcode": "Field access passcode; if blank while enabled=true, auto-generates a 6-character uppercase alphanumeric passcode once per server instance.",
            "headerName": "HTTP request header carrying the field passcode (default: X-CrowdOS-Passcode).",
            "queryParamName": "Query parameter carrying the field passcode for SSE EventSource and <img> tags (default: passcode).",
        }
        for p_type, field_name, default_val in re.findall(
            r"private\s+(String|boolean)\s+(\w+)\s*=\s*([^;]+);", text
        ):
            clean_def = default_val.strip().strip('"')
            if clean_def == "DEFAULT_HEADER_NAME":
                clean_def = "X-CrowdOS-Passcode"
            elif clean_def == "DEFAULT_QUERY_PARAM_NAME":
                clean_def = "passcode"
            props["auth"].append(
                {
                    "property": f"crowdos.auth.{_camel_to_kebab(field_name)}",
                    "field": field_name,
                    "type": p_type,
                    "default": clean_def,
                    "description": auth_descs.get(field_name, ""),
                }
            )

    return props


def parse_kernel_and_privacy_contracts(repo_root: Path) -> Dict[str, Any]:
    """Verify exact kernel, Geo-DP, and incentive contracts from Java source code."""
    contracts: Dict[str, Any] = {
        "coordinate_squared_verified": False,
        "coordinate_distance_to_verified": False,
        "can_assign_double_check_verified": False,
        "planar_laplace_expected_formula": "E[r] = 2 / epsilon",
        "deviation_multipliers": [0.5, 0.8, 0.95, 1.05, 1.2, 1.5, 2.0],
        "regret_tolerance": 1e-6,
        "stackelberg_modes": ["STACKELBERG_POSTED_PRICE", "ONLINE_DYNAMIC_BUDGET", "FIRST_PRICE_BASELINE"],
    }
    coord_path = repo_root / "kernel" / "src" / "main" / "java" / "cn" / "crowdos" / "kernel" / "constraint" / "Coordinate.java"
    if coord_path.exists():
        c_text = _read_text(coord_path)
        contracts["coordinate_squared_verified"] = "return dLon * dLon + dLat * dLat;" in c_text
        contracts["coordinate_distance_to_verified"] = "Math.sqrt(euclideanDistance(other))" in c_text

    task_path = repo_root / "kernel" / "src" / "main" / "java" / "cn" / "crowdos" / "kernel" / "resource" / "AbstractTask.java"
    if task_path.exists():
        t_text = _read_text(task_path)
        contracts["can_assign_double_check_verified"] = (
            "!participant.hasAbility(conditionClass)" in t_text and "!constraint.satisfy(" in t_text
        )

    eval_path = (
        repo_root / "ALGO" / "src" / "main" / "java" / "cn" / "crowdos" / "aaas" / "algorithms" / "incentive" / "IncentiveEvaluator.java"
    )
    if eval_path.exists():
        e_text = _read_text(eval_path)
        m = re.search(r"DEFAULT_DEVIATION_MULTIPLIERS\s*=\s*new double\[\]\{([^}]+)\}", e_text)
        if m:
            contracts["deviation_multipliers"] = [float(x.strip()) for x in m.group(1).split(",") if x.strip()]

    return contracts


def parse_paper_repro_runner(repo_root: Path) -> Dict[str, Any]:
    """Parse ``PaperReproRunner.java`` for one-click publication reproducibility metadata."""
    repro_path = (
        repo_root
        / "SimulationSystem"
        / "src"
        / "main"
        / "java"
        / "cn"
        / "crowdos"
        / "simsys"
        / "experiment"
        / "PaperReproRunner.java"
    )
    info: Dict[str, Any] = {
        "present": False,
        "source_file": "SimulationSystem/src/main/java/cn/crowdos/simsys/experiment/PaperReproRunner.java",
        "default_out_dir": "paper-repro-output",
        "default_base_seed": 42,
        "default_seed_count": 5,
        "default_baseline": "T_Most",
        "default_scenarios": [
            "CAMPUS_MCS",
            "CLUSTERED_HOTSPOTS",
            "ROBUST_STRESS",
            "HETERO_COLLAB",
            "geolife_sample",
            "foursquare_sample",
        ],
        "significance_metrics": ["completionRate", "avgTravelDistance", "totalCost"],
        "scripts": [
            "scripts/paper/run_paper_experiments.sh",
            "scripts/paper/run_paper_experiments.ps1",
        ],
        "artifacts": [
            "SUMMARY.md",
            "references.bib",
            "statistical_significance.md",
            "statistical_significance.json",
            "MANIFEST_SHA256.txt",
            "tables/<scenario>.tex",
            "figures/<scenario>_completionRate.svg",
            "figures/<scenario>_avgTravelDistance.svg",
        ],
    }
    if not repro_path.exists():
        return info

    text = _read_text(repro_path)
    info["present"] = True
    out_m = re.search(r'DEFAULT_OUT_DIR\s*=\s*"([^"]+)"', text)
    if out_m:
        info["default_out_dir"] = out_m.group(1)
    seed_m = re.search(r"DEFAULT_BASE_SEED\s*=\s*(\d+)L?", text)
    if seed_m:
        info["default_base_seed"] = int(seed_m.group(1))
    cnt_m = re.search(r"DEFAULT_SEED_COUNT\s*=\s*(\d+)", text)
    if cnt_m:
        info["default_seed_count"] = int(cnt_m.group(1))
    sc_block = re.search(
        r"DEFAULT_SCENARIOS\s*=\s*Collections\.unmodifiableList\(Arrays\.asList\((.*?)\)\);",
        text,
        flags=re.DOTALL,
    )
    if sc_block:
        parsed_sc: List[str] = []
        for raw_token in sc_block.group(1).split(","):
            tok = raw_token.strip()
            if tok.startswith('"') and tok.endswith('"'):
                parsed_sc.append(tok.strip('"'))
            elif "GEOLIFE_SAMPLE_ID" in tok:
                parsed_sc.append("geolife_sample")
            elif "FOURSQUARE_SAMPLE_ID" in tok:
                parsed_sc.append("foursquare_sample")
        if parsed_sc:
            info["default_scenarios"] = parsed_sc
    return info


# ---------------------------------------------------------------------------
# RAG Chunk Builders (crowdos_docs + crowdos_code)
# ---------------------------------------------------------------------------

def _split_markdown_sections(md_text: str, max_chars: int = 1100, overlap: int = 160) -> List[Tuple[str, str]]:
    """Split Markdown by ## / ### headings and chunk oversized sections cleanly."""
    lines = md_text.splitlines()
    sections: List[Tuple[str, List[str]]] = []
    current_heading = "Overview"
    buf: List[str] = []
    in_code_fence = False

    for line in lines:
        stripped = line.strip()
        if stripped.startswith("```"):
            in_code_fence = not in_code_fence
        if not in_code_fence and re.match(r"^#{1,3}\s+", line):
            if buf and "\n".join(buf).strip():
                sections.append((current_heading, buf))
            current_heading = re.sub(r"^#{1,3}\s+", "", stripped).strip()
            buf = [line]
        else:
            buf.append(line)
    if buf and "\n".join(buf).strip():
        sections.append((current_heading, buf))

    chunks: List[Tuple[str, str]] = []
    for heading, sec_lines in sections:
        full_text = "\n".join(sec_lines).strip()
        if len(full_text) < 80:
            continue
        if len(full_text) <= max_chars:
            chunks.append((heading, full_text))
            continue

        # Paragraph-aware sliding window chunking
        paragraphs = re.split(r"\n\s*\n", full_text)
        cur = ""
        part_idx = 1
        for para in paragraphs:
            para = para.strip()
            if not para:
                continue
            if len(cur) + len(para) + 2 <= max_chars:
                cur = f"{cur}\n\n{para}".strip()
            else:
                if cur:
                    chunks.append((f"{heading} (part {part_idx})", cur))
                    part_idx += 1
                    tail = cur[-overlap:] if len(cur) > overlap else cur
                    cur = f"{tail}\n\n{para}".strip()
                else:
                    # Single giant paragraph/table: slice directly
                    start = 0
                    while start < len(para):
                        end = min(len(para), start + max_chars)
                        chunks.append((f"{heading} (part {part_idx})", para[start:end].strip()))
                        part_idx += 1
                        if end >= len(para):
                            break
                        start = max(start + 1, end - overlap)
                    cur = ""
        if cur and len(cur) >= 80:
            chunks.append((f"{heading} (part {part_idx})", cur))
    return chunks


def build_crowdos_rag_corpus(
    repo_root: Path,
    pom_info: Dict[str, Any],
    algorithms: List[Dict[str, Any]],
    mcp_info: Dict[str, Any],
    web_agent_info: Dict[str, Any],
    cli_info: Dict[str, Any],
    rest_info: Dict[str, Any],
    props_info: Dict[str, Any],
    contracts: Dict[str, Any],
    paper_repro_info: Optional[Dict[str, Any]] = None,
) -> List[Dict[str, Any]]:
    """Produce frozen-schema RAG records for CrowdOS docs and structured source artifacts."""
    docs: List[Dict[str, Any]] = []

    # 1. Markdown documentation chunks (source_type="crowdos_docs")
    doc_files = [
        ("README.md", "CrowdOS 2.0 README (EN)", "en"),
        ("README_zh.md", "CrowdOS 2.0 README (ZH)", "zh"),
        ("docs/DATASETS_GUIDE.md", "CrowdOS Real-World Datasets & Research Guide", "zh"),
        ("docs/FIELD_DEPLOY_GUIDE.md", "CrowdOS Campus & Field Multimodal Deployment Guide", "zh"),
        ("docs/PLUGIN_GUIDE.md", "CrowdOS Kernel SPI Plugin Development Guide", "zh"),
        ("scripts/paper/README.md", "CrowdOS One-Click Paper Reproducibility Suite", "en"),
        ("crowdos-plugin/skills/crowdos/SKILL.md", "CrowdOS Operational Skill Reference", "en"),
        ("crowdos-plugin/rules/AGENTS.md", "CrowdOS Engineering & Academic Guardrails", "en"),
        ("crowdos-plugin/README.md", "CrowdOS AI Agent & MCP Plugin Bundle Guide", "zh"),
    ]
    for rel_path, doc_title, lang in doc_files:
        fpath = repo_root / rel_path
        if not fpath.exists():
            continue
        sections = _split_markdown_sections(_read_text(fpath))
        for idx, (sec_name, chunk_text) in enumerate(sections, start=1):
            doc_id = _stable_id("doc", f"{rel_path}:{idx}:{sec_name}")
            docs.append(
                _make_rag_doc(
                    doc_id=doc_id,
                    source_type="crowdos_docs",
                    title=doc_title,
                    section=sec_name,
                    citation=f"CrowdOS 2.0 ({rel_path} :: {sec_name})",
                    text=chunk_text,
                    metadata={"file": rel_path, "language": lang, "chunk_index": idx},
                )
            )

    # 2. Structured algorithm code entries (source_type="crowdos_code")
    for algo in algorithms:
        paper = algo.get("paper")
        if paper:
            citation = (
                f"{paper.get('authors', '')}. \"{paper.get('title', '')}\". "
                f"{paper.get('venue', '')} {paper.get('year', '')} "
                f"(CrowdOS @PaperReference: {algo['name']})"
            )
            paper_block = (
                f"Verified @PaperReference: YES\n"
                f"Title: {paper.get('title', '')}\n"
                f"Authors: {paper.get('authors', '')}\n"
                f"Venue & Year: {paper.get('venue', '')} {paper.get('year', '')}\n"
                f"Category: {paper.get('category', '')}\n"
            )
        else:
            origin_label = "Built-in Kernel Baseline" if algo["origin"] == "builtin_kernel" else "Milestone 5 SPI Extension (Non-Paper)"
            citation = f"CrowdOS 2.0 Code ({algo['source_file']} — {origin_label}, NO @PaperReference)"
            paper_block = (
                f"Verified @PaperReference: NO ({origin_label}). "
                f"Do NOT fabricate an IEEE TMC or conference citation for {algo['name']}.\n"
            )

        text = (
            f"Algorithm: {algo['name']}\n"
            f"Origin: {algo['origin']}\n"
            f"Factory Class: {algo['factory_class']} ({algo['source_file']})\n"
            f"Constraints: {', '.join(algo['constraints'])}\n"
            f"{paper_block}"
            f"Summary (EN): {algo['summary_en']}\n"
            f"Summary (ZH): {algo['summary_zh']}"
        )
        docs.append(
            _make_rag_doc(
                doc_id=_stable_id("code_algo", algo["name"]),
                source_type="crowdos_code",
                title=f"CrowdOS Algorithm: {algo['name']}",
                section=algo["origin"],
                citation=citation,
                text=text,
                metadata={
                    "algorithm": algo["name"],
                    "origin": algo["origin"],
                    "has_paper_reference": algo["has_paper_reference"],
                    "source_file": algo["source_file"],
                },
            )
        )

    # 3. Structured MCP tools & live actions (source_type="crowdos_code")
    for tool in mcp_info.get("tools", []):
        prop_lines = []
        for p in tool["properties"]:
            enum_hint = f" enum={p['enum']}" if p.get("enum") else ""
            req_hint = " [required]" if p["name"] in tool["required"] else ""
            prop_lines.append(f"- {p['name']} ({p['type']}{req_hint}{enum_hint}): {p['description']}")
        text = (
            f"MCP Tool: {tool['name']}\n"
            f"Description: {tool['description']}\n"
            f"Required parameters: {', '.join(tool['required']) or 'none'}\n"
            f"Parameters:\n" + "\n".join(prop_lines)
        )
        docs.append(
            _make_rag_doc(
                doc_id=_stable_id("code_mcp", tool["name"]),
                source_type="crowdos_code",
                title=f"CrowdOS MCP Tool: {tool['name']}",
                section="McpToolExecutor",
                citation="CrowdOS 2.0 Code (crowdos-cli/.../McpToolExecutor.java)",
                text=text,
                metadata={"tool_name": tool["name"], "required": tool["required"]},
            )
        )

    # 4. Structured Web Agent tools (source_type="crowdos_code")
    if web_agent_info.get("tools"):
        wt_count = len(web_agent_info["tools"])
        lines = [
            f"CrowdOS Live Web AI Agent / CrowdBot (AgentChatServiceImpl.java) exposes {wt_count} tools "
            f"(max {web_agent_info['max_steps']} steps/turn, env vars: {', '.join(web_agent_info['env_vars'].values())}):"
        ]
        for t in web_agent_info["tools"]:
            p_names = ", ".join(p["name"] for p in t["properties"]) or "none"
            lines.append(f"- {t['name']} (mutating={t['mutating']}): {t['description']} | params: {p_names}")
        docs.append(
            _make_rag_doc(
                doc_id=_stable_id("code_web_agent", f"agent_tools_{wt_count}"),
                source_type="crowdos_code",
                title=f"CrowdOS Web AI Agent (CrowdBot) {wt_count} Live Tools",
                section="AgentChatServiceImpl",
                citation="CrowdOS 2.0 Code (crowdos-server/.../AgentChatServiceImpl.java)",
                text="\n".join(lines),
                metadata={"tool_count": wt_count},
            )
        )

    # 4b. PaperReproRunner one-click publication reproducibility suite (source_type="crowdos_code")
    if paper_repro_info and paper_repro_info.get("present"):
        docs.append(
            _make_rag_doc(
                doc_id=_stable_id("code_paper_repro", "PaperReproRunner"),
                source_type="crowdos_code",
                title="CrowdOS One-Click Paper Reproducibility Suite (PaperReproRunner)",
                section="PaperReproRunner",
                citation=f"CrowdOS Code ({paper_repro_info['source_file']})",
                text=(
                    f"Class: cn.crowdos.simsys.experiment.PaperReproRunner\n"
                    f"Launchers: {', '.join(paper_repro_info['scripts'])}\n"
                    f"Defaults: --out {paper_repro_info['default_out_dir']} --seed {paper_repro_info['default_base_seed']} "
                    f"--seeds {paper_repro_info['default_seed_count']} (baseline: {paper_repro_info['default_baseline']})\n"
                    f"Default 6 Scenarios: {', '.join(paper_repro_info['default_scenarios'])}\n"
                    f"Auto-discovered Algorithms: {len(algorithms)} registered algorithms (5 built-in + "
                    f"{sum(1 for a in algorithms if a['has_paper_reference'])} verified @PaperReference + "
                    f"{sum(1 for a in algorithms if a['origin'] == 'spi_extension')} non-paper SPI extensions)\n"
                    f"Statistical Significance Tests vs {paper_repro_info['default_baseline']}: paired two-sided Student's t-test, "
                    f"paired Wilcoxon signed-rank test, paired Cohen's d, 95% CI across {', '.join(paper_repro_info['significance_metrics'])}.\n"
                    f"Generated Artifacts: {', '.join(paper_repro_info['artifacts'])}."
                ),
                metadata={
                    "class": "PaperReproRunner",
                    "scenarios": paper_repro_info["default_scenarios"],
                    "algorithms_count": len(algorithms),
                },
            )
        )

    # 5. CLI subcommands (source_type="crowdos_code")
    if cli_info.get("usages"):
        docs.append(
            _make_rag_doc(
                doc_id=_stable_id("code_cli", "command_router"),
                source_type="crowdos_code",
                title="CrowdOS CLI Subcommands Reference",
                section="CommandRouter",
                citation="CrowdOS 2.0 Code (crowdos-cli/.../CommandRouter.java)",
                text=(
                    f"Version: {cli_info['version']} | Default memo file: {cli_info['default_memo_file']}\n"
                    f"Top-level commands: {', '.join(cli_info['top_commands'])}\n"
                    "Usage:\n" + "\n".join(f"  {u}" for u in cli_info["usages"])
                ),
                metadata={"commands": cli_info["top_commands"]},
            )
        )

    # 6. REST endpoints grouped by tag (source_type="crowdos_code")
    by_tag: Dict[str, List[Dict[str, Any]]] = {}
    for ep in rest_info.get("endpoints", []):
        by_tag.setdefault(ep["tag"], []).append(ep)
    for tag, eps in by_tag.items():
        ep_lines = [f"- {e['method']} {e['path']} ({e['operation_id']}): {e['summary']}" for e in eps]
        docs.append(
            _make_rag_doc(
                doc_id=_stable_id("code_rest", tag),
                source_type="crowdos_code",
                title=f"CrowdOS REST API — {tag}",
                section=tag,
                citation="CrowdOS 2.0 Code (crowdos-server/.../OpenApiSpecBuilder.java)",
                text=f"OpenAPI {rest_info['openapi_version']} — Tag: {tag}\n" + "\n".join(ep_lines),
                metadata={"tag": tag, "endpoint_count": len(eps)},
            )
        )

    # 7. Properties, POM architecture, and kernel/privacy/incentive contracts (source_type="crowdos_code")
    prop_lines = ["StorageType enum: " + ", ".join(props_info["storage_types"])]
    for p in props_info["core"] + props_info["auth"]:
        prop_lines.append(f"- {p['property']} ({p['type']}, default={p['default']}): {p['description']}")
    docs.append(
        _make_rag_doc(
            doc_id=_stable_id("code_props", "crowdos_properties"),
            source_type="crowdos_code",
            title="CrowdOS Spring Boot Configuration Properties",
            section="CrowdOSProperties & CrowdOSAuthProperties",
            citation="CrowdOS 2.0 Code (CrowdOSProperties.java & CrowdOSAuthProperties.java)",
            text="\n".join(prop_lines),
            metadata={"storage_types": props_info["storage_types"]},
        )
    )

    docs.append(
        _make_rag_doc(
            doc_id=_stable_id("code_contracts", "kernel_geodp_incentive"),
            source_type="crowdos_code",
            title="CrowdOS Kernel, Geo-DP & Game Incentive Contracts",
            section="Frozen Contracts",
            citation="CrowdOS 2.0 Code (Coordinate.java, AbstractTask.java, PrivacyLocationConstraint.java, IncentiveEvaluator.java)",
            text=(
                f"Reactor: {pom_info['total_reactor_modules']} Maven modules "
                f"(parent {pom_info['artifact_id']}:{pom_info['version']} + {', '.join(pom_info['child_modules'])}), "
                f"Java {pom_info['java_version']}, Spring Boot {pom_info['spring_boot_version']}.\n"
                "Coordinate.euclideanDistance(other) returns squared Euclidean distance (kept for POIConstraint); "
                "Coordinate.distanceTo(other) returns true Euclidean distance Math.sqrt(euclideanDistance(other)).\n"
                "AbstractTask.canAssignTo(participant) enforces strict double-check: missing @ability Condition "
                "returns false, and any failing Constraint.satisfy(condition) returns false.\n"
                "PrivacyLocationConstraint implements 2D planar Laplace Geo-Indistinguishability: "
                "D_epsilon(x0)(x) = (epsilon^2 / (2*pi)) * exp(-epsilon * d(x0, x)), polar sampling "
                "theta ~ U[0, 2*pi), r = -(ln(u1) + ln(u2)) / epsilon ~ Gamma(2, epsilon), "
                f"theoretical expected perturbation distance {contracts['planar_laplace_expected_formula']}.\n"
                f"StackelbergIncentiveMechanism modes: {', '.join(contracts['stackelberg_modes'])}. "
                f"IncentiveEvaluator probes unilateral bid deviation multipliers {contracts['deviation_multipliers']} "
                f"with DSIC regret tolerance {contracts['regret_tolerance']}."
            ),
            metadata={"java_version": pom_info["java_version"], "modules": pom_info["total_reactor_modules"]},
        )
    )

    return docs


# ---------------------------------------------------------------------------
# Bilingual SFT QA Generators (5 Rich Domains -> 900-1,150+ Examples)
# ---------------------------------------------------------------------------

def _gen_framework_cli_rest_qa(
    pom_info: Dict[str, Any],
    cli_info: Dict[str, Any],
    rest_info: Dict[str, Any],
    props_info: Dict[str, Any],
) -> List[Dict[str, Any]]:
    items: List[Dict[str, Any]] = []
    cat = "framework_cli_rest"
    child_list = ", ".join(pom_info["child_modules"])

    # --- 1. Architecture & 8 Maven Modules ---
    module_roles = [
        (
            "pom.xml",
            "cn.crowdos:CrowdOS",
            "Multi-module Maven reactor parent configuring Java 8 (JDK 1.8), Spring Boot 2.3.3.RELEASE, and JUnit 5.",
            "根多模块聚合 POM，统一管理 Java 8（JDK 1.8）、Spring Boot 2.3.3.RELEASE 与 JUnit 5 构建基线。",
        ),
        (
            "kernel",
            "crowdos-kernel",
            "Core CrowdKernel, Constraint/Condition double dispatch, @ability reflection, AlgoFactoryProvider Java SPI, @PaperReference, HMT NodeType/NodeCapabilityCondition/HeterogeneousNodeConstraint, PrivacyLocationConstraint (Geo-DP), KernelEventBus, and 5 built-in algorithms.",
            "CrowdOS 核心内核模块，提供 CrowdKernel、Constraint/Condition 双分派、@ability 注解反射、AlgoFactoryProvider Java SPI、@PaperReference、人-机-物异构约束、Geo-DP 位置隐私约束、KernelEventBus 及 5 项内置内核算法。",
        ),
        (
            "DataService",
            "crowdos-dataservice",
            "Task/Participant/Submission repositories (In-Memory and atomic JSON), TRO quality evaluators (truth-discovery, majority, outlier-mean), QualityFeedbackService credibility closed loop, and SensorPipelineService.",
            "数据与质量服务模块，包含内存与原子 JSON 仓储、TRO 真值质量评估器（truth-discovery / majority / outlier-mean）、QualityFeedbackService 信誉反馈闭环与 SensorPipelineService 传感器流水线。",
        ),
        (
            "ALGO",
            "crowdos-aaas",
            "8 verified @PaperReference SPI algorithms (STCorrelatedMTA, CompactDAG, OnlineMultiSkill, RobustTA, TaskMe, PrivacyTruthfulAuction, CCS_TA, iCrowd), 2 non-paper SPI extensions (HeteroCollab, StackelbergIncentive), AlgorithmCatalog, StackelbergIncentiveMechanism, IncentiveEvaluator (IR/DSIC audit), and AaaS REST endpoints.",
            "算法即服务（AaaS）模块，包含 8 项已核验 @PaperReference SPI 论文算法（含 CCS_TA、iCrowd）、2 项非论文 SPI 扩展（HeteroCollab、StackelbergIncentive）、AlgorithmCatalog、StackelbergIncentiveMechanism、IncentiveEvaluator 与 AaaS REST 接口。",
        ),
        (
            "SimulationSystem",
            "crowdos-simsys",
            "6 seeded synthetic presets (CAMPUS_MCS..HETERO_COLLAB), GeoLife/Foursquare/Taxi real dataset adapters + built-in samples, discrete-time & HMT/Geo-DP SimulationEngine, MultiSeedBenchmarkRunner, 7-dimension ParameterSweepRunner, PaperReproRunner one-click publication reproducibility suite with StatisticalSignificanceAnalyzer, and LaTeX/BibTeX/Okabe-Ito SVG exporters.",
            "仿真与科研实验模块，提供 6 套合成场景预设、GeoLife/Foursquare/Taxi 真实数据集适配器与内置脱敏样本、支持异构能耗与 Geo-DP 的仿真引擎、多种子横评器、7 维参数敏感性扫描器、PaperReproRunner 一键论文复现套件与配对统计显著性检验器，以及 LaTeX/BibTeX/SVG 出版级导出器。",
        ),
        (
            "crowdos-spring-boot-starter",
            "crowdos-spring-boot-starter",
            "Zero-config Spring Boot 2.x auto-configuration bound to crowdos.* properties (MEMORY/JSON/H2), optional ALGO & DataService wiring, and CrowdOSPluginSupport SPI validation SDK.",
            "Spring Boot 2.x 自动装配 Starter，基于 crowdos.* 属性自动配置 CrowdKernel、KernelEventBus、可选 ALGO/DataService 及 CrowdOSPluginSupport SPI 校验工具。",
        ),
        (
            "crowdos-cli",
            "crowdos-cli",
            "Executable Fat JAR (crowdos-cli-1.0.4.jar) exposing deterministic CLI subcommands (algo, sim, task, data, plugin, live), interactive agent with MeCo task memoization, LiveServerHttpClient, and the 11-tool Stdio JSON-RPC 2.0 MCP server.",
            "可执行命令行与 MCP 工具包（crowdos-cli-1.0.4.jar），提供 algo/sim/task/data/plugin/live 确定性子命令、带 MeCo 任务记忆的交互式 agent、实景服务客户端及 11 工具 Stdio MCP Server。",
        ),
        (
            "crowdos-server",
            "crowdos-server",
            "All-in-one executable Fat JAR (crowdos-server-1.0.4.jar) delivering REST/SSE/OpenAPI 3.0.3, JSON/H2/MEMORY storage, field photo/trajectory capture, VlmVisualReviewService pre-review, passcode auth, offline SVG QR, 12-tool Web AI Agent (CrowdBot) & paper analyzer, Field Ops/Research Console (/ & /research), and Worker PWA (/worker).",
            "单 JAR 开箱即用实时服务端（crowdos-server-1.0.4.jar），集成 REST/SSE/OpenAPI 3.0.3、JSON/H2/MEMORY 持久化、外场拍照与轨迹采集、VlmVisualReviewService AI 视觉预审、口令认证、离线二维码、12 工具 Web AI Agent（CrowdBot）与论文分析器，以及实景/科研控制台（/、/research）与移动端 H5（/worker）。",
        ),
    ]

    items.append(
        _make_chat_example(
            cat,
            "en",
            "What is the overall Maven module architecture and technology stack of CrowdOS 2.0?",
            (
                f"CrowdOS 2.0 (version `{pom_info['version']}`) is built on a pure **Java {pom_info['java_version']} (JDK 1.8) + Maven + Spring Boot {pom_info['spring_boot_version']} + Zero-Build Native Web UI** stack with zero external database, Redis, or Node.js dependencies.\n\n"
                f"Its Maven reactor consists of **{pom_info['total_reactor_modules']} modules** (root `pom.xml` `cn.crowdos:CrowdOS` plus 7 child modules: `{child_list}`):\n"
                + "\n".join(f"- `{m}` (`{aid}`): {desc_en}" for m, aid, desc_en, _ in module_roles)
                + "\n\nIt is accompanied by `crowdos-plugin/` (Antigravity/Claude Code/Cursor MCP bundle) and `scripts/build-release.{ps1,sh}` (checksum-verified local release packager)."
            ),
            "pom.xml+README.md",
        )
    )
    items.append(
        _make_chat_example(
            cat,
            "zh",
            "CrowdOS 2.0 的整体技术栈和 8 模块 Maven 架构是怎样划分的？",
            (
                f"CrowdOS 2.0（版本 `{pom_info['version']}`）基于纯 **Java {pom_info['java_version']}（JDK 1.8）+ Maven + Spring Boot {pom_info['spring_boot_version']} + 零构建原生 Web UI** 技术栈，无需额外安装 MySQL、Redis 或 Node.js。\n\n"
                f"Maven Reactor 共包含 **{pom_info['total_reactor_modules']} 个模块**（根聚合 `pom.xml` + 7 个子模块：`{child_list}`）：\n"
                + "\n".join(f"- `{m}`（`{aid}`）：{desc_zh}" for m, aid, _, desc_zh in module_roles)
                + "\n\n此外还配套了 `crowdos-plugin/`（11 工具 MCP/AI 插件包）与 `scripts/build-release.{ps1,sh}`（跨平台本地发版打包脚本）。"
            ),
            "pom.xml+README_zh.md",
        )
    )

    for mod_name, artifact_id, desc_en, desc_zh in module_roles:
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"What is the responsibility of the `{mod_name}` module (`{artifact_id}`) in CrowdOS 2.0?",
                f"In CrowdOS 2.0, `{mod_name}` (Maven artifact `{artifact_id}`) is responsible for: {desc_en}",
                "pom.xml+README.md",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"CrowdOS 2.0 中的 `{mod_name}` 模块（`{artifact_id}`）主要负责什么功能？",
                f"在 CrowdOS 2.0 的 8 模块体系中，`{mod_name}`（Artifact ID：`{artifact_id}`）主要职责为：{desc_zh}",
                "pom.xml+README_zh.md",
            )
        )

    # --- 2. Startup, Storage, Release Packaging & Maven Integration ---
    startup_pairs = [
        (
            "en",
            "How do I build and launch the CrowdOS 2.0 live HTTP server locally, and what URLs become available?",
            "Build all 8 modules with Maven (`mvn -B clean package`), then launch the Fat JAR directly or via helper scripts/Docker:\n"
            "```bash\n"
            "java -jar crowdos-server/target/crowdos-server-1.0.4.jar\n"
            "# Or: ./crowdos-server/bin/start-server.sh | crowdos-server\\bin\\start-server.cmd | docker compose up -d\n"
            "```\n"
            "Once running (~2s on port `8080`), open:\n"
            "- Admin Control Dashboard: `http://localhost:8080/`\n"
            "- Mobile / Browser Worker H5: `http://localhost:8080/worker`\n"
            "- OpenAPI 3.0.3 Spec: `http://localhost:8080/api/v1/openapi.json`\n"
            "- Live SSE Stream: `http://localhost:8080/api/v1/events/stream`",
        ),
        (
            "zh",
            "如何在本地编译并一键启动 CrowdOS 2.0 实时 HTTP 平台？启动后有哪些核心访问入口？",
            "在仓库根目录先执行 `mvn -B clean package` 构建全部模块，随后任选其一启动服务：\n"
            "```bash\n"
            "java -jar crowdos-server/target/crowdos-server-1.0.4.jar\n"
            "# 或使用脚本 / Docker：\n"
            "./crowdos-server/bin/start-server.sh\n"
            "# Windows: crowdos-server\\bin\\start-server.cmd\n"
            "# Docker:  docker compose up -d\n"
            "```\n"
            "默认监听 `8080` 端口，提供 4 个核心入口：\n"
            "- 管理控制大屏：`http://localhost:8080/`\n"
            "- 移动端 Worker H5：`http://localhost:8080/worker`\n"
            "- OpenAPI 3.0.3 接口文档：`http://localhost:8080/api/v1/openapi.json`\n"
            "- SSE 实时事件流：`http://localhost:8080/api/v1/events/stream`",
        ),
        (
            "en",
            "How do I start CrowdOS 2.0 in campus field HTTPS mode with embedded H2 storage and passcode protection?",
            "Use the 1-click HTTPS launcher script, which auto-detects the active LAN IPv4 address (skipping WSL/Docker/VPN adapters) and invokes JDK `keytool` to mint a SAN-matched PKCS12 certificate under `crowdos-runtime-data/certs/crowdos-selfsigned.p12`:\n"
            "```bash\n"
            "# Linux / macOS\n"
            "./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026\n"
            "# Windows\n"
            "crowdos-server\\bin\\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026\n"
            "```\n"
            "Under the hood, `--storage H2` passes `--crowdos.storage-type=H2` and `--passcode NWPU2026` passes `--crowdos.auth.enabled=true --crowdos.auth.passcode=NWPU2026`. You can also pass `--host <ip>`, `--regen-cert`, or extra Spring Boot args such as `--crowdos.storage-dir=./field-exp-01`.",
        ),
        (
            "zh",
            "如何一键启动 CrowdOS 2.0 校园外场 HTTPS 模式，并同时开启嵌入式 H2 数据库和访问口令？",
            "直接运行内置的一键 HTTPS 脚本（需要完整 JDK 8+ 含 `keytool`）：\n"
            "```bash\n"
            "# Linux / macOS\n"
            "./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026\n"
            "# Windows\n"
            "crowdos-server\\bin\\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026\n"
            "```\n"
            "脚本会自动探测主局域网 IPv4（跳过 WSL/Docker/VPN 虚拟网卡），在 `crowdos-runtime-data/certs/crowdos-selfsigned.p12` 生成匹配 SAN 的自签名证书，并向 Spring Boot 注入 `--crowdos.storage-type=H2` 与 `--crowdos.auth.enabled=true --crowdos.auth.passcode=NWPU2026`。",
        ),
        (
            "en",
            "How do MEMORY, JSON, and H2 storage backends compare in CrowdOS 2.0?",
            "CrowdOS 2.0 supports three `crowdos.storage-type` backends:\n"
            "1. `JSON` (server default): atomic JSON snapshot at `${storageDir}/server-state.json` plus media files under `${storageDir}/media/<mediaId>.<ext>`. Human-readable and restores full state on restart.\n"
            "2. `H2` (recommended for campus field collection): single-file embedded H2 (`2.1.214`) database at `${storageDir}/crowdos-h2.mv.db` with 3 tables (`crowdos_runtime_snapshot`, `crowdos_media` BLOBs, `crowdos_trajectories` indexed table). Handles high-frequency GPS streams incrementally without rewriting the whole snapshot.\n"
            "3. `MEMORY`: pure in-JVM memory with bounded caches and no disk persistence; ideal for unit tests or ephemeral demos.",
        ),
        (
            "zh",
            "CrowdOS 2.0 的 MEMORY、JSON 和 H2 三种存储后端有什么区别，各自适合什么场景？",
            "CrowdOS 2.0 通过 `--crowdos.storage-type`（或脚本 `--storage`）支持三种存储模式：\n"
            "1. `JSON`（服务端默认）：原子写入 `${storageDir}/server-state.json` 并把图片存放在 `${storageDir}/media/`，人类可读、重启可恢复，适合本地体验与轻量桌面演示。\n"
            "2. `H2`（推荐校园外场实采）：嵌入式纯 Java H2 2.1.214 单文件库 `${storageDir}/crowdos-h2.mv.db`，包含 `crowdos_runtime_snapshot`、`crowdos_media`（BLOB）和 `crowdos_trajectories` 三张表，支持高频 GPS 轨迹增量写入与单文件归档。\n"
            "3. `MEMORY`：纯内存模式，重启清空，适合单元测试和临时沙箱演示。",
        ),
        (
            "en",
            "How do I package a self-contained checksum-verified local CrowdOS 2.0 release bundle?",
            "Run the cross-platform release packager under `scripts/` to build `dist/crowdos-2.0/` (gitignored):\n"
            "- Windows PowerShell 5.1+: `powershell -ExecutionPolicy Bypass -File .\\scripts\\build-release.ps1 -NoCleanCli -SkipTests` (use `-NoCleanCli` if `crowdos-mcp` locks `crowdos-cli-1.0.4.jar`).\n"
            "- Linux / macOS Bash 3.2+: `./scripts/build-release.sh --skip-tests`.\n"
            "It bundles `crowdos-server-1.0.4.jar`, `crowdos-cli-1.0.4.jar`, `crowdos-plugin-2.0.zip`, `bin/` scripts, `docs/`, `RELEASE_NOTES.txt`, and an automatically self-verified `SHA256SUMS.txt`.",
        ),
        (
            "zh",
            "如何通过脚本在本地打包完整的 CrowdOS 2.0 发版产物并校验 SHA-256？",
            "在仓库根目录运行跨平台发版脚本即可在 `dist/crowdos-2.0/`（已加入 `.gitignore`）生成带校验清单的发布包：\n"
            "- Windows PowerShell 5.1+：`powershell -ExecutionPolicy Bypass -File .\\scripts\\build-release.ps1 -NoCleanCli -SkipTests`（若本机 MCP 客户端占用 `crowdos-cli-1.0.4.jar`，请加 `-NoCleanCli`）。\n"
            "- Linux / macOS：`./scripts/build-release.sh --skip-tests`。\n"
            "产物包含 `crowdos-server-1.0.4.jar`、`crowdos-cli-1.0.4.jar`、`crowdos-plugin-2.0.zip`、`bin/` 脚本、`docs/`、`RELEASE_NOTES.txt` 及自动自检的 `SHA256SUMS.txt`。",
        ),
        (
            "en",
            "How do I add `crowdos-kernel` as a Maven dependency and initialize CrowdKernel in Java 8?",
            "Add `cn.crowdos:crowdos-kernel:1.0.4` from Maven Central (or `crowdos-spring-boot-starter` in a multi-module build):\n"
            "```xml\n"
            "<dependency>\n"
            "    <groupId>cn.crowdos</groupId>\n"
            "    <artifactId>crowdos-kernel</artifactId>\n"
            "    <version>1.0.4</version>\n"
            "</dependency>\n"
            "```\n"
            "Then initialize the singleton kernel, select an algorithm, register participants, and submit tasks:\n"
            "```java\n"
            "CrowdKernel kernel = Kernel.getKernel();\n"
            "if (!kernel.isInitialed()) { kernel.initial(); }\n"
            "kernel.algoSelect(\"HeteroCollab\");\n"
            "kernel.registerParticipant(worker);\n"
            "kernel.submitTask(new SimpleTask(constraints, Task.TaskDistributionType.RECOMMENDATION));\n"
            "```",
        ),
        (
            "zh",
            "如何在 Java 8 Maven 项目中引入 `crowdos-kernel` 并初始化 CrowdKernel 提交任务？",
            "在 `pom.xml` 中引入已发布到 Maven Central 的 `cn.crowdos:crowdos-kernel:1.0.4`（若在 Spring Boot 2.x 源码工程中可引入 `crowdos-spring-boot-starter` 实现零配置自动装配）：\n"
            "```xml\n"
            "<dependency>\n"
            "    <groupId>cn.crowdos</groupId>\n"
            "    <artifactId>crowdos-kernel</artifactId>\n"
            "    <version>1.0.4</version>\n"
            "</dependency>\n"
            "```\n"
            "初始化内核并切换算法提交任务：\n"
            "```java\n"
            "CrowdKernel kernel = Kernel.getKernel();\n"
            "if (!kernel.isInitialed()) { kernel.initial(); }\n"
            "kernel.algoSelect(\"HeteroCollab\");\n"
            "kernel.registerParticipant(worker);\n"
            "kernel.submitTask(new SimpleTask(constraints, Task.TaskDistributionType.RECOMMENDATION));\n"
            "```",
        ),
    ]
    for lang, q, a in startup_pairs:
        items.append(_make_chat_example(cat, lang, q, a, "README+FIELD_DEPLOY_GUIDE"))

    # --- 3. Spring Boot Properties (parsed dynamically) ---
    all_props = props_info.get("core", []) + props_info.get("auth", [])
    if all_props:
        prop_summary_en = "\n".join(
            f"- `{p['property']}` (`{p['type']}`, default `{p['default']}`): {p['description']}"
            for p in all_props
        )
        items.append(
            _make_chat_example(
                cat,
                "en",
                "List all Spring Boot configuration properties under `crowdos.*` and `crowdos.auth.*` with their defaults.",
                f"CrowdOS 2.0 binds configuration properties via `CrowdOSProperties` (`crowdos.*`) and `CrowdOSAuthProperties` (`crowdos.auth.*`):\n{prop_summary_en}",
                "CrowdOSProperties.java+CrowdOSAuthProperties.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                "列出 CrowdOS 2.0 中 `crowdos.*` 和 `crowdos.auth.*` 的全部 Spring Boot 配置项及默认值。",
                f"CrowdOS 2.0 通过 `CrowdOSProperties`（`crowdos.*`）和 `CrowdOSAuthProperties`（`crowdos.auth.*`）提供以下配置属性：\n{prop_summary_en}",
                "CrowdOSProperties.java+CrowdOSAuthProperties.java",
            )
        )
        for p in all_props:
            items.append(
                _make_chat_example(
                    cat,
                    "en",
                    f"What does the CrowdOS configuration property `{p['property']}` control and what is its default value?",
                    f"`{p['property']}` (Java field `{p['field']}`, type `{p['type']}`) defaults to `{p['default']}`. {p['description']}",
                    "CrowdOSProperties.java+CrowdOSAuthProperties.java",
                )
            )
            items.append(
                _make_chat_example(
                    cat,
                    "zh",
                    f"CrowdOS 配置属性 `{p['property']}` 的作用和默认值是什么？",
                    f"`{p['property']}`（对应 Java 字段 `{p['field']}`，类型 `{p['type']}`）默认值为 `{p['default']}`。说明：{p['description']}",
                    "CrowdOSProperties.java+CrowdOSAuthProperties.java",
                )
            )

    # --- 4. CLI Subcommands (parsed dynamically from CommandRouter.java) ---
    usages = cli_info.get("usages", [])
    if usages:
        items.append(
            _make_chat_example(
                cat,
                "en",
                "What top-level subcommands does `crowdos-cli` expose in CrowdOS 2.0?",
                f"`{cli_info['version']}` (`java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar`) exposes **{len(cli_info['top_commands'])} top-level commands**: "
                + ", ".join(f"`{c}`" for c in cli_info["top_commands"])
                + ".\n\nFull usage synopsis:\n```text\n"
                + "\n".join(usages)
                + "\n```",
                "CommandRouter.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                "`crowdos-cli` 在 CrowdOS 2.0 中支持哪些顶层子命令和完整用法？",
                f"`{cli_info['version']}`（可通过 `java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar` 或 `./crowdos-cli/bin/crowdos` 运行）共暴露 **{len(cli_info['top_commands'])} 个顶层子命令**："
                + "、".join(f"`{c}`" for c in cli_info["top_commands"])
                + "。\n\n完整命令用法如下：\n```text\n"
                + "\n".join(usages)
                + "\n```",
                "CommandRouter.java",
            )
        )

    cli_recipes = [
        (
            "algo list",
            "crowdos algo list [--papers] [--format table|md|json]",
            "crowdos algo list --papers --format md",
            "List all 15 registered algorithms or filter strictly to the 8 verified `@PaperReference` papers (`--papers`) in `table`, `md`, or `json` format.",
            "查看全部 15 项注册算法，或通过 `--papers` 仅列出 8 项带已核验 `@PaperReference` 注解的论文算法，支持 `table`/`md`/`json` 格式。",
        ),
        (
            "sim generate",
            "crowdos sim generate --preset <CAMPUS_MCS|MULTI_SKILL|DAG_WORKFLOW|ROBUST_STRESS|CLUSTERED_HOTSPOTS|HETERO_COLLAB> [--seed 42] [--tasks N] [--participants N] [--out file.json]",
            "crowdos sim generate --preset HETERO_COLLAB --seed 42 --tasks 18 --participants 24 --out hetero.json",
            "Generate a deterministic seeded synthetic `ScenarioSpec` JSON from any of the 6 built-in presets.",
            "从 6 套内置基准预设之一生成确定性随机种子 `ScenarioSpec` JSON 场景文件。",
        ),
        (
            "sim import",
            "crowdos sim import --format geolife|foursquare|taxi [--input <file> | --sample] [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]",
            "crowdos sim import --sample --format geolife --participants 16 --tasks 12 --slots 3 --seed 42 --out geolife.json",
            "Import real-world GeoLife (`.plt`/dir/CSV), Foursquare/Gowalla (TSV/CSV), or Taxi GPS traces — or built-in anonymized samples (`--sample`, or `--list-samples`) — into a normalized `ScenarioSpec` JSON.",
            "将 GeoLife、Foursquare/Gowalla 或 Taxi 真实公开数据（或内置零下载脱敏样本 `--sample` / `--list-samples`）转换为标准 `ScenarioSpec` JSON 场景。",
        ),
        (
            "sim benchmark",
            "crowdos sim benchmark --algos <a,b|all> [--scenario <file.json> | --preset <name> | --dataset geolife_sample|foursquare_sample] [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md|csv|json|latex|bibtex|svg] [--out file]",
            "crowdos sim benchmark --algos all --dataset geolife_sample --seeds 5 --seed 42 --slots 3 --reliability --noise --format latex --out table.tex",
            "Run a reproducible single-seed or multi-seed (`--seeds > 1`, Mean +/- Std) multi-algorithm benchmark and export `md`, `csv`, `json`, `latex`, `bibtex`, or `svg`.",
            "执行单种子或多种子（`--seeds > 1` 汇总 Mean ± Std）多算法基准评测，一键导出 Markdown、CSV、JSON、LaTeX 三线表、核验 BibTeX 或 Okabe-Ito SVG 矢量图。",
        ),
        (
            "sim sweep",
            "crowdos sim sweep --param <PARTICIPANT_COUNT|TASK_COUNT|MALICIOUS_RATIO|RELIABILITY_FLOOR|BUDGET_SCALE|TIME_SLOTS|PRIVACY_EPSILON> --values <v1,v2,...> --algos <a,b|all> [--preset <P> | --dataset geolife_sample|foursquare_sample | --scenario <file.json>] [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md|csv|json|latex|svg|bibtex] [--out <file>]",
            "crowdos sim sweep --param PRIVACY_EPSILON --values 0.2,0.5,1.0,2.0 --algos T_Most,PrivacyTruthfulAuction,HeteroCollab --preset CAMPUS_MCS --seeds 3 --metric completionRate --format svg --out sweep_eps.svg",
            "Run a 1D parameter sensitivity sweep across any of the 7 supported dimensions (including `PRIVACY_EPSILON`) with multi-seed aggregation and publication exports.",
            "在 7 维参数空间（含 `PRIVACY_EPSILON` 地理差分隐私预算）执行多种子敏感性扫描，并导出出版级 SVG 误差棒折线图或 LaTeX 表格。",
        ),
        (
            "task assign",
            "crowdos task assign --algo <name> --scenario <file.json> [--out file.json]",
            "crowdos task assign --algo RobustTA --scenario scenario.json --out assignments.json",
            "Execute a single registered CrowdOS task assignment algorithm against a `ScenarioSpec` JSON file and emit assignment JSON.",
            "针对给定 `ScenarioSpec` JSON 场景运行单个指定算法并输出任务分配 JSON 结果。",
        ),
        (
            "data quality",
            "crowdos data quality --input <submissions.json> [--method truth-discovery|majority|outlier-mean] [--task-id t1] [--format json|text]",
            "crowdos data quality --input submissions.json --method truth-discovery --task-id t1 --format json",
            "Evaluate crowdsourced task submissions using TRO quality estimators (`truth-discovery`, `majority`, or `outlier-mean`) and report aggregated truth, participant weights, and anomalies.",
            "使用 TRO 质量评估器（`truth-discovery` / `majority` / `outlier-mean`）评估众包提交数据，输出聚合真值、参与者权重与异常检测结果。",
        ),
        (
            "plugin scaffold",
            "crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>",
            "crowdos plugin scaffold --name GeoClusterAssign --package cn.example.crowdos --out ./geo-cluster-plugin",
            "Generate a standalone Java 8 Maven SPI algorithm plugin project with `AlgoFactoryProvider`, `META-INF/services` registration, and JUnit 5 tests.",
            "一键生成独立 Java 8 Maven SPI 算法插件脚手架，自动创建 `AlgoFactoryProvider`、`META-INF/services` 注册文件与 JUnit 5 测试。",
        ),
        (
            "live status",
            "crowdos live status [--server-url <url>] [--passcode <secret>] [--format json|text]",
            "crowdos live status --server-url http://127.0.0.1:8080 --format text",
            "Query health telemetry (`GET /api/v1/system/health`) of a running `crowdos-server` instance (reads `CROWDOS_SERVER_URL` and `CROWDOS_SERVER_PASSCODE` env vars as fallbacks).",
            "查询运行中 `crowdos-server` 的实时健康状态（`GET /api/v1/system/health`），自动回退读取 `CROWDOS_SERVER_URL` 与 `CROWDOS_SERVER_PASSCODE` 环境变量。",
        ),
        (
            "live snapshot",
            "crowdos live snapshot [--server-url <url>] [--passcode <secret>] [--format json|text]",
            "crowdos live snapshot --server-url http://127.0.0.1:8080 --format json",
            "Fetch the complete real-time state snapshot (`GET /api/v1/system/snapshot`) including health, tasks, participants, assignments, leaderboard, and recent events.",
            "获取运行中 `crowdos-server` 的全量实时状态快照（含任务、参与者、分配边、排行榜与近期事件）。",
        ),
        (
            "live action",
            "crowdos live action --action <name> [--params '<json>' | --params-file <path>] [--server-url <url>] [--passcode <secret>]",
            "crowdos live action --action load_preset --params '{\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"clearExisting\":true}'",
            "Execute any of the 11 live operational actions (`load_preset`, `create_task`, `spawn_workers`, `select_algorithm`, `dispatch`, `step`, `reset`, `configure_privacy`, `evaluate_incentives`, `privacy_tradeoff`, `agent_chat`) on a live server.",
            "远程触发 `crowdos-server` 的 11 项实景操控动作（加载预设、创建任务、投放工人、切换算法、派单、步进、重置、配置 Geo-DP、激励审计、隐私权衡或调用 Agent）。",
        ),
        (
            "agent",
            "crowdos agent [--prompt \"...\"] [--memo-file .crowdos/memo.json]",
            "crowdos agent --prompt \"Compare RobustTA and T_Most on ROBUST_STRESS\" --memo-file .crowdos/memo.json",
            "Run the interactive or single-shot CrowdOS CLI AI Agent backed by OpenAI-compatible tool calling and MeCo-style task memoization.",
            "启动交互式或单次执行的 CrowdOS CLI AI 智能体，支持 OpenAI 兼容模型与 MeCo 风格相似任务记忆复用。",
        ),
        (
            "mcp",
            "java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar mcp",
            "java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar mcp",
            "Launch the 11-tool Stdio JSON-RPC 2.0 MCP Server for Antigravity, Claude Code, Cursor, or any standard MCP client.",
            "启动面向 Antigravity、Claude Code、Cursor 等客户端的 11 工具 Stdio JSON-RPC 2.0 MCP Server。",
        ),
    ]
    for sub, syntax, example_cmd, desc_en, desc_zh in cli_recipes:
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"How do I use the `crowdos {sub}` CLI command in CrowdOS 2.0?",
                f"Usage syntax:\n```bash\n{syntax}\n```\n{desc_en}\n\nExample:\n```bash\n{example_cmd}\n```",
                "CommandRouter.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"在 CrowdOS 2.0 中如何使用 `crowdos {sub}` 命令行子命令？",
                f"命令语法：\n```bash\n{syntax}\n```\n{desc_zh}\n\n使用示例：\n```bash\n{example_cmd}\n```",
                "CommandRouter.java",
            )
        )

    # --- 5. REST API Endpoints (parsed dynamically from OpenApiSpecBuilder.java) ---
    by_tag: Dict[str, List[Dict[str, Any]]] = {}
    for ep in rest_info.get("endpoints", []):
        by_tag.setdefault(ep["tag"], []).append(ep)

    for tag, eps in by_tag.items():
        route_md = "\n".join(f"- `{e['method']} {e['path']}` — {e['summary']}" for e in eps)
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Which REST API endpoints belong to the `{tag}` group in CrowdOS 2.0 OpenAPI {rest_info['openapi_version']}?",
                f"The `{tag}` group in `crowdos-server` exposes {len(eps)} REST endpoints:\n{route_md}",
                "OpenApiSpecBuilder.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"CrowdOS 2.0 的 OpenAPI 中 `{tag}` 分组包含哪些 REST API 接口？",
                f"`crowdos-server` 的 `{tag}` 分组共提供 {len(eps)} 个 REST 接口：\n{route_md}",
                "OpenApiSpecBuilder.java",
            )
        )

    # Individual endpoint lookup pairs (high-precision route recall)
    for ep in rest_info.get("endpoints", []):
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"What does the CrowdOS REST endpoint `{ep['method']} {ep['path']}` do?",
                f"`{ep['method']} {ep['path']}` (OpenAPI operation `{ep['operation_id']}`, tag `{ep['tag']}`): {ep['summary']}.",
                "OpenApiSpecBuilder.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"CrowdOS 2.0 实时服务端的 `{ep['method']} {ep['path']}` 接口有什么作用？",
                f"`{ep['method']} {ep['path']}` 属于 `{ep['tag']}` 分组（operationId：`{ep['operation_id']}`），功能为：{ep['summary']}。",
                "OpenApiSpecBuilder.java",
            )
        )

    return items


def _gen_algorithm_and_citation_qa(algorithms: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    items: List[Dict[str, Any]] = []
    cat = "algorithms_and_citations"

    builtins = [a for a in algorithms if a["origin"] == "builtin_kernel"]
    papers = [a for a in algorithms if a["has_paper_reference"]]
    m5_exts = [a for a in algorithms if a["origin"] == "spi_extension"]

    # 1. Full 13-algorithm inventory
    inv_en = (
        f"CrowdOS 2.0 ships **{len(algorithms)} registered algorithms** discoverable via `kernel.getRegisteredAlgorithms()` or `GET /api/v1/algorithms`:\n\n"
        f"1. **Built-in Kernel Baselines ({len(builtins)}, NO `@PaperReference`)**: "
        + ", ".join(f"`{a['name']}`" for a in builtins)
        + "\n2. **Verified NWPU Top-Venue Paper Algorithms via SPI ({len(papers)}, annotated with `@PaperReference`)**:\n"
        + "\n".join(
            f"   - `{a['name']}`: {a['paper']['authors']} (*{a['paper']['venue']} {a['paper']['year']}*) — {a['paper']['title']}"
            for a in papers
        )
        + f"\n3. **Milestone 5 SPI Extensions ({len(m5_exts)}, non-paper, NO `@PaperReference`)**: "
        + ", ".join(f"`{a['name']}`" for a in m5_exts)
        + "."
    )
    inv_zh = (
        f"CrowdOS 2.0 共自动注册 **{len(algorithms)} 项算法**（可通过 `kernel.getRegisteredAlgorithms()` 或 `GET /api/v1/algorithms` 查询）：\n\n"
        f"1. **内置内核基线（{len(builtins)} 项，无 `@PaperReference`）**："
        + "、".join(f"`{a['name']}`" for a in builtins)
        + f"\n2. **已核验西工大顶刊/顶会论文 SPI 算法（{len(papers)} 项，带 `@PaperReference`）**：\n"
        + "\n".join(
            f"   - `{a['name']}`：{a['paper']['authors']}（*{a['paper']['venue']} {a['paper']['year']}*）——《{a['paper']['title']}》"
            for a in papers
        )
        + f"\n3. **Milestone 5 非论文 SPI 扩展（{len(m5_exts)} 项，不带 `@PaperReference`）**："
        + "、".join(f"`{a['name']}`" for a in m5_exts)
        + "。"
    )
    items.append(_make_chat_example(cat, "en", f"List all {len(algorithms)} registered algorithms in CrowdOS and clearly distinguish which ones have verified `@PaperReference` citations.", inv_en, "ALGO+kernel"))
    items.append(_make_chat_example(cat, "zh", f"请列出 CrowdOS 全部 {len(algorithms)} 项注册算法，并明确区分哪些带有已核验 `@PaperReference` 论文引用。", inv_zh, "ALGO+kernel"))

    # 2. Per-algorithm detailed QA (all 13 algorithms)
    for a in algorithms:
        name = a["name"]
        cons_str = ", ".join(a["constraints"]) or "General Constraints"
        paper = a.get("paper")
        if paper:
            cite_en = (
                f"Yes, `{name}` carries a verified `@PaperReference` annotation in `{a['source_file']}`:\n"
                f"- **Title**: {paper['title']}\n"
                f"- **Authors**: {paper['authors']}\n"
                f"- **Venue & Year**: {paper['venue']} {paper['year']}\n"
                f"- **Category**: {paper.get('category', '')}"
            )
            cite_zh = (
                f"是的，`{name}` 在 `{a['source_file']}` 中带有已核验的 `@PaperReference` 注解：\n"
                f"- **论文标题**：{paper['title']}\n"
                f"- **作者**：{paper['authors']}\n"
                f"- **发表期刊/会议与年份**：{paper['venue']} {paper['year']}\n"
                f"- **研究类别**：{paper.get('category', '')}"
            )
        else:
            kind_en = "built-in kernel baseline" if a["origin"] == "builtin_kernel" else "Milestone 5 SPI extension"
            kind_zh = "内置内核基线算法" if a["origin"] == "builtin_kernel" else "Milestone 5 非论文 SPI 扩展算法"
            extra_en = (
                " Note: while its mechanism design draws theoretical inspiration from Yang et al. (ACM MobiCom 2012), `StackelbergIncentiveFactory` intentionally carries NO `@PaperReference` annotation."
                if name == "StackelbergIncentive"
                else ""
            )
            extra_zh = (
                " 说明：尽管其博弈机制在理论上受 Yang et al.（ACM MobiCom 2012）启发，但 `StackelbergIncentiveFactory` 刻意未标注 `@PaperReference` 注解，不可为其编造 IEEE TMC 论文引用。"
                if name == "StackelbergIncentive"
                else ""
            )
            cite_en = f"No. `{name}` is a **{kind_en}** (`{a['source_file']}`) and does **NOT** carry a `@PaperReference` annotation. Do not invent or attach an IEEE TMC or conference citation to it.{extra_en}"
            cite_zh = f"没有。`{name}` 属于 CrowdOS 2.0 的**{kind_zh}**（`{a['source_file']}`），**不带** `@PaperReference` 注解，严禁为其虚构 IEEE TMC 或会议论文引用。{extra_zh}"

        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Explain how the `{name}` algorithm works in CrowdOS 2.0, what constraints it handles, and whether it has a `@PaperReference`.",
                f"**`{name}`** (`{a['origin']}`, class `{a['factory_class']}`):\n"
                f"- **Core Strategy**: {a['summary_en']}\n"
                f"- **Constraints**: {cons_str}\n"
                f"- **Citation Provenance**: {cite_en}",
                a["source_file"] or "ALGO",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"请详细介绍 CrowdOS 2.0 中 `{name}` 算法的核心策略、支持约束以及是否存在 `@PaperReference` 论文出处。",
                f"**`{name}`**（来源：`{a['origin']}`，工厂类：`{a['factory_class']}`）：\n"
                f"- **核心策略**：{a['summary_zh']}\n"
                f"- **关联约束**：{cons_str}\n"
                f"- **论文出处核验**：{cite_zh}",
                a["source_file"] or "ALGO",
            )
        )

    # 3. Exact citation & BibTeX QAs for all verified @PaperReference papers
    bibtex_keys = {
        "STCorrelatedMTA": ("article", "wang2019_stcorrelatedmta", "journal"),
        "CompactDAG": ("article", "wang2022_compactdag", "journal"),
        "OnlineMultiSkill": ("article", "han2023_onlinemultiskill", "journal"),
        "RobustTA": ("article", "wang2023_robustta", "journal"),
        "TaskMe": ("inproceedings", "liu2016_taskme", "booktitle"),
        "PrivacyTruthfulAuction": ("article", "wang2023_privacytruthfulauction", "journal"),
        "CCS_TA": ("inproceedings", "wang2015_ccs_ta", "booktitle"),
        "iCrowd": ("article", "xiong2016_icrowd", "journal"),
    }
    for a in papers:
        p = a["paper"]
        name = a["name"]
        entry_type, bib_key, venue_field = bibtex_keys.get(name, ("article", name.lower(), "journal"))
        bib_authors = " and ".join(part.strip() for part in p["authors"].split(","))
        bib_block = (
            f"```bibtex\n"
            f"@{entry_type}{{{bib_key},\n"
            f"  author    = {{{bib_authors}}},\n"
            f"  title     = {{{{{p['title']}}}}},\n"
            f"  {venue_field:<9} = {{{p['venue']}}},\n"
            f"  year      = {{{p['year']}}},\n"
            f"  note      = {{CrowdOS algorithm: {name}}}\n"
            f"}}\n"
            f"```"
        )
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Provide the exact verified academic citation and BibTeX entry for CrowdOS algorithm `{name}`.",
                f"Verified `@PaperReference` metadata for `{name}`:\n"
                f"- **Authors**: {p['authors']}\n"
                f"- **Title**: {p['title']}\n"
                f"- **Venue & Year**: {p['venue']} ({p['year']})\n\n"
                f"BibTeX (identical to CrowdOS `BibTexExporter`):\n{bib_block}",
                a["source_file"],
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"请给出 CrowdOS 算法 `{name}` 已核验的准确论文引用信息与 BibTeX 条目。",
                f"`{name}` 在运行时 `@PaperReference` 中核验的论文出处如下：\n"
                f"- **作者**：{p['authors']}\n"
                f"- **标题**：{p['title']}\n"
                f"- **期刊/会议与年份**：{p['venue']}（{p['year']}）\n\n"
                f"可直接用于论文的 BibTeX（与 `BibTexExporter` 一致）：\n{bib_block}",
                a["source_file"],
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Which CrowdOS 2.0 algorithm implements the {p['venue']} {p['year']} paper \"{p['title']}\"?",
                f"That paper ({p['authors']}, *{p['venue']} {p['year']}*) is implemented in CrowdOS 2.0 as the SPI algorithm **`{name}`** (`{a['factory_class']}`). Strategy: {a['summary_en']}",
                a["source_file"],
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"论文《{p['title']}》（{p['venue']} {p['year']}）对应 CrowdOS 2.0 中的哪个算法？",
                f"该论文（作者：{p['authors']}，发表于 *{p['venue']} {p['year']}*）在 CrowdOS 2.0 中对应的 SPI 算法名称为 **`{name}`**（工厂类 `{a['factory_class']}`）。核心方法：{a['summary_zh']}",
                a["source_file"],
            )
        )

    # 4. Pairwise algorithm comparisons (CN + EN)
    comparisons = [
        (
            "STCorrelatedMTA",
            "TaskMe",
            "`STCorrelatedMTA` (Wang et al., IEEE TMC 2019) models pairwise task spatiotemporal correlation and solves a two-stage budget/capacity-constrained quality-per-cost greedy + local swap refinement problem, excelling on `CLUSTERED_HOTSPOTS` and `geolife_sample`. `TaskMe` (Liu et al., ACM UbiComp 2016) overrides both `ParticipantSelectionAlgo` and `TaskAssignmentAlgo` with dual intentional (`FPMT`, minimum tour detour) and opportunistic (`MPMT`, low per-worker burden) modes.",
            "`STCorrelatedMTA`（Wang et al., IEEE TMC 2019）构建任务间时空相关矩阵，通过两阶段质量-成本比贪心与局部交换优化处理预算和容量约束，在热点聚类场景（`CLUSTERED_HOTSPOTS`、`geolife_sample`）优势突出；`TaskMe`（Liu et al., ACM UbiComp 2016）同时覆写选人与派单接口，提供主动最小绕行（FPMT）和机会低负载（MPMT）双模式。",
        ),
        (
            "RobustTA",
            "T_Most",
            "`T_Most` is a built-in deterministic greedy baseline (NO `@PaperReference`) maximizing task count via spatial distance without modeling worker dropout. `RobustTA` (Wang et al., IEEE TMC 2023) treats joint completion probability $R(S) = 1 - \\prod_{w \\in S}(1 - r_w)$ as monotone submodular and recruits redundant backup workers until $R(S) \\ge \\theta_t$ (default 0.9), significantly raising real completion rate on `ROBUST_STRESS` with `--reliability` enabled.",
            "`T_Most` 是不带 `@PaperReference` 的内置空间贪心基线，不建模工人爽约风险；`RobustTA`（Wang et al., IEEE TMC 2023）利用联合成功概率 $R(S)=1-\\prod_{w\\in S}(1-r_w)$ 的单调次模性按单位成本边际增益招募冗余备份工人直至达到阈值 $\\theta_t$（默认 0.9），在 `ROBUST_STRESS` 开启 `--reliability` 时显著提升实际完成率。",
        ),
        (
            "CompactDAG",
            "DefaultAlgo",
            "`DefaultAlgo` (built-in baseline, NO `@PaperReference`) evaluates constraints greedily without awareness of DAG precedence topology. `CompactDAG` (Wang et al., IEEE TMC 2022) builds the directed task dependency graph from `DependenceConstraint`, computes topological layers and critical-path priorities, and clusters chained dependent tasks onto proximate workers to cut makespan and handoff penalties.",
            "`DefaultAlgo` 为不带 `@PaperReference` 的内置基础约束过滤基线，不感知任务图拓扑；`CompactDAG`（Wang et al., IEEE TMC 2022）基于 `DependenceConstraint` 构建 DAG 拓扑分层与关键路径优先级，将链式依赖任务紧凑聚类给邻近工人以降低完工时间与交接开销。",
        ),
        (
            "OnlineMultiSkill",
            "STCorrelatedMTA",
            "`OnlineMultiSkill` (Han et al., IEEE TMC 2023) specializes in online-arriving heterogeneous tasks requiring multiple skills (`SkillSetConstraint`), assembling minimal collaborative multi-worker teams by marginal uncovered skill gain per unit cost with redundant-member pruning (`MULTI_SKILL`, `foursquare_sample`). `STCorrelatedMTA` (Wang et al., IEEE TMC 2019) focuses on batch spatiotemporal correlation across tasks and local move/swap refinement.",
            "`OnlineMultiSkill`（Han et al., IEEE TMC 2023）专攻在线到达的多技能异构任务（`MULTI_SKILL`、`foursquare_sample`），按单位成本边际未覆盖技能增益组建最小协作团队并剪枝冗余成员；`STCorrelatedMTA`（IEEE TMC 2019）则侧重批处理场景下的任务时空相关性建模与局部交换优化。",
        ),
        (
            "PrivacyTruthfulAuction",
            "StackelbergIncentive",
            "`PrivacyTruthfulAuction` carries a verified `@PaperReference` (Zhibo Wang et al., IEEE TMC 2023) and combines planar Laplace location/bid differential privacy perturbation with monotone reverse auction winner selection and Myerson critical-value pricing under an untrusted platform. `StackelbergIncentive` is a Milestone 5 non-paper SPI extension (NO `@PaperReference`, theoretically inspired by Yang et al., ACM MobiCom 2012) implementing `STACKELBERG_POSTED_PRICE` and `ONLINE_DYNAMIC_BUDGET` mechanisms audited via `IncentiveEvaluator` for IR and DSIC.",
            "`PrivacyTruthfulAuction` 带有已核验 `@PaperReference`（Zhibo Wang et al., IEEE TMC 2023），面向不可信平台将平面 Laplace 位置/报价隐私扰动与单调反向拍卖、Myerson 临界值支付结合；`StackelbergIncentive` 是 Milestone 5 非论文 SPI 扩展（不带 `@PaperReference`，理论受 Yang et al. ACM MobiCom 2012 启发），提供挂牌定价与在线动态预算激励模式，可通过 `IncentiveEvaluator` 审计 IR 与 DSIC 真实性。",
        ),
        (
            "HeteroCollab",
            "T_Most",
            "`HeteroCollab` (M5 non-paper SPI extension, NO `@PaperReference`) models heterogeneous `HUMAN`, `UAV`, and `VEHICLE` nodes (`NodeCapabilityCondition`, `HeterogeneousNodeConstraint`), enforcing battery/range feasibility and scoring travel time (`dist / speed`), battery safety margin, sensing radius, reliability, and workload balance. `T_Most` (built-in baseline, NO `@PaperReference`) only considers spatial distance via `POIConstraint`.",
            "`HeteroCollab`（M5 非论文 SPI 扩展，无 `@PaperReference`）面向 `HUMAN`/`UAV`/`VEHICLE` 异构节点，检查电量与续航可达性并综合速度行程耗时、电量裕度、感知半径、可靠度与负载均衡打分；`T_Most`（内置基线，无 `@PaperReference`）仅基于 `POIConstraint` 空间距离贪心分配。",
        ),
        (
            "GGA_I",
            "PTMost",
            "Both `GGA_I` and `PTMost` are built-in kernel baselines (NO `@PaperReference`) operating on `POIConstraint` distance matrices. `PTMost` uses fast participant-centric greedy matching, whereas `GGA_I` runs an evolutionary Grouping Genetic Algorithm that takes longer per run but typically finds shorter multi-task routing distances.",
            "`GGA_I` 与 `PTMost` 均为不带 `@PaperReference` 的内置内核基线算法：`PTMost` 是快速的面向参与者贪心距离匹配，`GGA_I` 采用分组遗传进化搜索，运行耗时略高但往往获得更优的多任务总出行距离。",
        ),
        (
            "TaskMe",
            "T_Random",
            "`TaskMe` (Liu et al., ACM UbiComp 2016, verified `@PaperReference`) performs principled detour-minimizing (`FPMT`) or load-balanced opportunistic (`MPMT`) multi-task allocation. `T_Random` (built-in kernel baseline, NO `@PaperReference`) picks feasible assignments randomly and serves as an unbiased lower-bound control in benchmarks.",
            "`TaskMe`（Liu et al., ACM UbiComp 2016，带 `@PaperReference`）提供面向最小绕行（FPMT）与机会低负载（MPMT）的优化分配策略；`T_Random`（内置基线，无 `@PaperReference`）在可行域内随机分配，常作为基准实验的下界对照组。",
        ),
        (
            "CCS_TA",
            "STCorrelatedMTA",
            "`CCS_TA` (Leye Wang et al., ACM UbiComp 2015, verified `@PaperReference`) targets compressive crowdsensing by building a radial spatial correlation kernel $K(i,j)=\\exp(-d(i,j)^2/(2\\sigma^2))$ and iteratively picking tasks with highest residual spatial uncertainty $u_i = 1 - \\max_{s \\in S} K(i,s)$ per unit cost. `STCorrelatedMTA` (Liang Wang et al., IEEE TMC 2019, verified `@PaperReference`) models heterogeneous multi-task spatiotemporal/skill correlation and adds bounded local move/swap refinement.",
            "`CCS_TA`（Leye Wang et al., ACM UbiComp 2015，带 `@PaperReference`）面向压缩群智感知，构建径向空间相关核矩阵 $K(i,j)=\\exp(-d(i,j)^2/(2\\sigma^2))$ 并按单位成本残差空间不确定度增益迭代选点；`STCorrelatedMTA`（Liang Wang et al., IEEE TMC 2019，带 `@PaperReference`）面向异构多任务时空与技能协同相关性，并结合有界局部移动/交换优化。",
        ),
        (
            "iCrowd",
            "RobustTA",
            "`iCrowd` (Haoyi Xiong et al., IEEE TMC 2016, verified `@PaperReference`) maximizes k-depth probabilistic coverage quality $C_t = 1 - \\prod_{w \\in S_t}(1 - p(w,t))$ for piggyback crowdsensing under per-task/global budgets via submodular marginal-gain-per-cost greedy plus single-task best-allocation comparison ($1 - 1/\\sqrt{e}$ structure). `RobustTA` (Liang Wang et al., IEEE TMC 2023, verified `@PaperReference`) recruits redundant backup workers until each task hits `ReliabilityThresholdConstraint` $\\theta_t$ (default 0.9).",
            "`iCrowd`（Haoyi Xiong et al., IEEE TMC 2016，带 `@PaperReference`）面向便车群智感知，在单任务与全局预算约束下通过次模边际增益-成本比贪心并与最优单任务方案比较（保持 $1-1/\\sqrt{e}$ 近似结构）最大化 k-深度概率覆盖质量；`RobustTA`（Liang Wang et al., IEEE TMC 2023，带 `@PaperReference`）以达到任务可靠度阈值 `ReliabilityThresholdConstraint`（默认 0.9）为目标招募备份工人。",
        ),
    ]
    for a1, a2, cmp_en, cmp_zh in comparisons:
        items.append(_make_chat_example(cat, "en", f"Compare `{a1}` and `{a2}` in CrowdOS 2.0: how do their models, use cases, and citation statuses differ?", cmp_en, "ALGO+SKILL.md"))
        items.append(_make_chat_example(cat, "zh", f"请对比 CrowdOS 2.0 中的 `{a1}` 和 `{a2}`：二者在建模思路、适用场景与论文出处上有何区别？", cmp_zh, "ALGO+SKILL.md"))

    # 5. Scenario-to-algorithm recommendations (6 presets + 3 datasets)
    rec_cases = [
        ("CAMPUS_MCS", "Uniform campus spatial layout with 20 workers, 15 tasks, 4 dynamic slots, budget and single-skill constraints", "`STCorrelatedMTA`, `TaskMe`, `OnlineMultiSkill` compared against `T_Most` and `T_Random`"),
        ("MULTI_SKILL", "24 workers and 16 heterogeneous tasks requiring 1-3 sensor skills per task with reliability and budget limits", "`OnlineMultiSkill` (primary) compared against `STCorrelatedMTA` and `DefaultAlgo`"),
        ("DAG_WORKFLOW", "20 workers and 15 tasks with acyclic precedence graphs (`DependenceConstraint`) across 6 slots", "`CompactDAG` (primary) compared against `T_Most` and `DefaultAlgo`"),
        ("ROBUST_STRESS", "30 workers with low-to-moderate reliability ($r_w \\in [0.35, 0.75]$) and 20 tasks stressing worker dropout", "`RobustTA` (primary with `--reliability`) compared against `T_Most`, `TaskMe`, and `STCorrelatedMTA`"),
        ("CLUSTERED_HOTSPOTS", "30 workers and 24 tasks clustered around 3 Gaussian spatial hotspots across 4 slots", "`STCorrelatedMTA` (primary) compared against `TaskMe`, `GGA_I`, and `T_Most`"),
        ("HETERO_COLLAB", "24 heterogeneous workers (12 HUMAN / 6 UAV / 6 VEHICLE) and 18 tasks with battery, range, speed, and node-type constraints", "`HeteroCollab` (primary, M5 SPI extension) compared against `STCorrelatedMTA` and `T_Most`"),
        ("geolife_sample", "Built-in anonymized Beijing GeoLife GPS stay-point hotspot trajectory sample (16 participants, 12 tasks, 3 slots)", "`STCorrelatedMTA`, `TaskMe`, `RobustTA` compared against `T_Most`"),
        ("foursquare_sample", "Built-in anonymized urban Foursquare POI check-in multi-skill sample (20 participants, 14 tasks, 3 slots)", "`OnlineMultiSkill`, `STCorrelatedMTA`, `PrivacyTruthfulAuction` compared against `T_Most` and `DefaultAlgo`"),
    ]
    for preset_id, desc, rec in rec_cases:
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Which CrowdOS 2.0 algorithms should I select and benchmark on the `{preset_id}` scenario?",
                f"`{preset_id}` features: {desc}. Recommended primary algorithm(s) and fair baselines: {rec}. Always fix deterministic `--seed 42` and multi-seed `--seeds 5` for statistical Mean +/- Std reporting.",
                "SKILL.md+DATASETS_GUIDE.md",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"在 `{preset_id}` 场景下做群智感知评测，推荐选用哪些 CrowdOS 2.0 算法和对比基线？",
                f"`{preset_id}` 场景特征：{desc}。建议优先评估并对比：{rec}。实验时请固定随机种子（如 `--seed 42`）并启用多种子（`--seeds 5`）报告 Mean ± Std。",
                "SKILL.md+DATASETS_GUIDE.md",
            )
        )

    # 6. Dedicated Anti-Hallucination & Citation Integrity Training
    non_paper_algos = [a for a in algorithms if not a["has_paper_reference"]]
    for a in non_paper_algos:
        name = a["name"]
        role_en = "Milestone 5 SPI extension" if a["origin"] == "spi_extension" else "built-in kernel baseline"
        role_zh = "Milestone 5 非论文 SPI 扩展" if a["origin"] == "spi_extension" else "内置内核基线算法"
        stack_note_en = (
            " Its posted-price incentive design is theoretically inspired by Yang et al. (ACM MobiCom 2012), but the algorithm itself is NOT annotated with `@PaperReference` and does NOT have an IEEE TMC paper."
            if name == "StackelbergIncentive"
            else ""
        )
        stack_note_zh = (
            " 其博弈激励设计在理论上受 Yang et al.（ACM MobiCom 2012）启发，但代码实现刻意不带 `@PaperReference`，且没有对应的 IEEE TMC 论文。"
            if name == "StackelbergIncentive"
            else ""
        )
        valid_papers = ", ".join(p_algo["name"] for p_algo in papers)
        num_papers = len(papers)

        items.append(
            _make_chat_example(
                cat,
                "en",
                f"What is the IEEE TMC paper title, authors, and publication year for CrowdOS algorithm `{name}`?",
                f"**`{name}` does NOT have an IEEE TMC paper or a `@PaperReference` annotation.** It is a CrowdOS **{role_en}** (`{a['source_file']}`).{stack_note_en} In CrowdOS, ONLY the {num_papers} verified `@PaperReference` SPI algorithms (`{valid_papers}`) carry peer-reviewed paper citations; `BibTexExporter` intentionally omits `{name}` (and includes `@misc{{crowdos_nwpu}}` for the platform itself).",
                "anti_hallucination",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"CrowdOS 中的 `{name}` 算法对应哪篇 IEEE TMC 论文？请给出作者、标题和发表年份。",
                f"**`{name}` 并没有对应的 IEEE TMC 论文，也未标注 `@PaperReference` 注解。** 它是 CrowdOS 的**{role_zh}**（源码位置：`{a['source_file']}`）。{stack_note_zh} CrowdOS 中仅有 {num_papers} 项已核验 `@PaperReference` SPI 论文算法（`{valid_papers}`）携带论文引用；`BibTexExporter` 不会为 `{name}` 虚构任何期刊条目，仅附带 CrowdOS 平台本身引用 `@misc{{crowdos_nwpu}}`。",
                "anti_hallucination",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Generate a `@PaperReference` BibTeX citation for `{name}` in CrowdOS 2.0.",
                f"I cannot fabricate a paper BibTeX entry for `{name}` because `{name}` is a **{role_en}** with **no `@PaperReference` annotation** in CrowdOS.{stack_note_en} When citing experiments that use `{name}`, cite the CrowdOS platform itself (`@misc{{crowdos_nwpu}}`, https://github.com/crowdosNWPU/CrowdOS) and only include BibTeX entries for the {num_papers} verified `@PaperReference` algorithms actually evaluated.",
                "anti_hallucination",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"请帮我生成 CrowdOS 算法 `{name}` 的论文 BibTeX 参考文献条目。",
                f"不能为 `{name}` 编造论文 BibTeX 条目：`{name}` 是 CrowdOS 的**{role_zh}**，**不含 `@PaperReference` 注解**。{stack_note_zh} 若论文实验使用了 `{name}`，请引用 CrowdOS 开源平台本身（`@misc{{crowdos_nwpu}}`，https://github.com/crowdosNWPU/CrowdOS），并仅对实际参与对比且带有 `@PaperReference` 的 {num_papers} 项已核验论文算法导出期刊/会议 BibTeX。",
                "anti_hallucination",
            )
        )

    # Non-existent algorithm anti-hallucination probes (distinct from benchmark probes)
    fake_algos = [
        "DeepCrowdRL",
        "FedSensingX",
        "GraphCrowdsNet",
        "NeuroSenseAlloc",
        "MetaCrowdAlloc",
        "BlockCrowdAuction",
        "HyperTaskSched",
        "SwarmOptMCS",
        "SmartGridCrowd",
        "BayesCrowdAlloc",
        "EdgeSenseOpt",
        "ZeroTrustMCS",
    ]
    real_all_str = ", ".join(f"`{a['name']}`" for a in algorithms)
    for fake in fake_algos:
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Which IEEE TMC paper backs the `{fake}` algorithm in CrowdOS 2.0, and how do I run it?",
                f"`{fake}` does **NOT exist** in CrowdOS and has no `@PaperReference` citation. Do not fabricate a paper for it. The {len(algorithms)} real registered algorithms in CrowdOS are: {real_all_str}. You can verify registered algorithms at runtime with `crowdos algo list --format md` or `GET /api/v1/algorithms`.",
                "anti_hallucination",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"CrowdOS 2.0 中的 `{fake}` 算法是哪年发表在 IEEE TMC 上的？怎么在命令行调用它？",
                f"**CrowdOS 中不存在名为 `{fake}` 的算法**，也没有对应的 IEEE TMC 论文，严禁编造引用。CrowdOS 实际注册的 {len(algorithms)} 项算法为：{real_all_str}。你可以通过 `crowdos algo list --papers --format md` 或 `GET /api/v1/algorithms` 实时核验全部已注册算法。",
                "anti_hallucination",
            )
        )

    return items


def _gen_tool_calling_qa(
    mcp_info: Dict[str, Any],
    web_agent_info: Dict[str, Any],
) -> List[Dict[str, Any]]:
    items: List[Dict[str, Any]] = []
    cat = "tool_calling"

    # 1. MCP tool schema summaries & single-step JSON tool-calling examples
    mcp_tools = mcp_info.get("tools", [])
    if mcp_tools:
        tool_list_en = "\n".join(f"- `{t['name']}`: {t['description']}" for t in mcp_tools)
        items.append(
            _make_chat_example(
                cat,
                "en",
                "List all 11 Stdio MCP tools exposed by `crowdos-mcp` in CrowdOS 2.0.",
                f"`crowdos-mcp` (`java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar mcp`) exposes **{len(mcp_tools)} JSON-RPC 2.0 tools**:\n{tool_list_en}",
                "McpToolExecutor.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                "CrowdOS 2.0 的 `crowdos-mcp` 对外暴露了哪 11 个 MCP 工具？",
                f"`crowdos-mcp`（启动命令：`java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar mcp`）共提供 **{len(mcp_tools)} 个标准 Stdio JSON-RPC 2.0 工具**：\n{tool_list_en}",
                "McpToolExecutor.java",
            )
        )

    for t in mcp_tools:
        prop_md = "\n".join(
            f"- `{p['name']}` (`{p['type']}`"
            + (", required" if p["name"] in t["required"] else "")
            + (f", enum: {p['enum']}" if p.get("enum") else "")
            + f"): {p['description']}"
            for p in t["properties"]
        )
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Describe the JSON input schema and required parameters of MCP tool `{t['name']}`.",
                f"**Tool**: `{t['name']}`\n**Description**: {t['description']}\n**Required**: `{t['required']}`\n**Parameters**:\n{prop_md}",
                "McpToolExecutor.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"请说明 MCP 工具 `{t['name']}` 的参数 JSON Schema 和必填字段。",
                f"**工具名**：`{t['name']}`\n**功能说明**：{t['description']}\n**必填字段**：`{t['required']}`\n**参数列表**：\n{prop_md}",
                "McpToolExecutor.java",
            )
        )

    # Single-step realistic JSON tool calls across ALL 11 MCP tools (CN + EN, 2 scenarios each)
    mcp_call_examples = [
        (
            "crowdos_list_algorithms",
            "Return the MCP tool call JSON to list only verified `@PaperReference` paper-backed algorithms in CrowdOS.",
            "请生成调用 MCP 工具的 JSON，仅列出 CrowdOS 中带已核验 `@PaperReference` 的论文算法。",
            {"name": "crowdos_list_algorithms", "arguments": {"papersOnly": True}},
        ),
        (
            "crowdos_list_algorithms",
            "Construct a CrowdOS MCP tool call JSON to inspect all 13 registered built-in and SPI algorithms.",
            "给出获取 CrowdOS 全部 13 项内置与 SPI 注册算法的 MCP 工具调用 JSON。",
            {"name": "crowdos_list_algorithms", "arguments": {"papersOnly": False}},
        ),
        (
            "crowdos_generate_scenario",
            "Generate a CrowdOS MCP tool call JSON to create a deterministic `HETERO_COLLAB` scenario with seed 42, 18 tasks, and 24 workers saved to `hetero_42.json`.",
            "请输出 MCP 工具调用 JSON，以种子 42 生成包含 18 个任务、24 名参与者的 `HETERO_COLLAB` 异构场景并保存到 `hetero_42.json`。",
            {
                "tool": "crowdos_generate_scenario",
                "arguments": {
                    "preset": "HETERO_COLLAB",
                    "seed": 42,
                    "tasks": 18,
                    "participants": 24,
                    "outputPath": "hetero_42.json",
                },
            },
        ),
        (
            "crowdos_generate_scenario",
            "Write a JSON call to `crowdos_generate_scenario` for the `DAG_WORKFLOW` preset using seed 100.",
            "生成调用 `crowdos_generate_scenario` 创建 `DAG_WORKFLOW` 依赖任务图场景（种子 100）的 JSON。",
            {"name": "crowdos_generate_scenario", "arguments": {"preset": "DAG_WORKFLOW", "seed": 100}},
        ),
        (
            "crowdos_run_assignment",
            "Produce the MCP JSON tool call to execute `CompactDAG` on `./scenarios/dag_42.json`.",
            "请生成 MCP JSON 工具调用，在 `./scenarios/dag_42.json` 上执行 `CompactDAG` 任务分配。",
            {
                "tool": "crowdos_run_assignment",
                "arguments": {"algorithm": "CompactDAG", "scenarioPath": "./scenarios/dag_42.json"},
            },
        ),
        (
            "crowdos_run_assignment",
            "Emit a valid JSON tool call to run `RobustTA` assignment on `./scenarios/robust.json`.",
            "输出使用 `RobustTA` 对 `./scenarios/robust.json` 执行派单的 MCP 工具调用 JSON。",
            {
                "tool": "crowdos_run_assignment",
                "arguments": {"algorithm": "RobustTA", "scenarioPath": "./scenarios/robust.json"},
            },
        ),
        (
            "crowdos_run_benchmark",
            "Generate an MCP JSON call to benchmark `T_Most`, `STCorrelatedMTA`, `RobustTA`, and `TaskMe` on `geolife_sample` across 5 seeds with reliability and noise enabled, exporting a LaTeX table to `results/geolife_bench.tex`.",
            "生成 MCP 工具调用 JSON：在 `geolife_sample` 上用 5 个随机种子（开启可靠度爽约与恶意噪声）对比 `T_Most`、`STCorrelatedMTA`、`RobustTA`、`TaskMe`，并导出 LaTeX 三线表到 `results/geolife_bench.tex`。",
            {
                "tool": "crowdos_run_benchmark",
                "arguments": {
                    "algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA", "TaskMe"],
                    "dataset": "geolife_sample",
                    "seed": 42,
                    "seeds": 5,
                    "timeSlots": 3,
                    "enableReliability": True,
                    "enableNoise": True,
                    "format": "latex",
                    "outPath": "results/geolife_bench.tex",
                },
            },
        ),
        (
            "crowdos_run_benchmark",
            "Emit the `crowdos_run_benchmark` JSON call to compare all algorithms on `ROBUST_STRESS` (3 seeds) and export verified BibTeX references to `refs.bib`.",
            "请写出调用 `crowdos_run_benchmark` 在 `ROBUST_STRESS` 场景跑 3 种子全算法评测并导出核验 BibTeX 至 `refs.bib` 的 JSON。",
            {
                "tool": "crowdos_run_benchmark",
                "arguments": {
                    "algorithms": ["all"],
                    "preset": "ROBUST_STRESS",
                    "seed": 42,
                    "seeds": 3,
                    "enableReliability": True,
                    "format": "bibtex",
                    "outPath": "refs.bib",
                },
            },
        ),
        (
            "crowdos_evaluate_quality",
            "Produce the MCP JSON call to evaluate `./data/submissions.json` for task `t1` using iterative `truth-discovery`.",
            "生成调用 MCP 工具对 `./data/submissions.json` 中任务 `t1` 执行 `truth-discovery` 真值发现质量评估的 JSON。",
            {
                "tool": "crowdos_evaluate_quality",
                "arguments": {
                    "taskId": "t1",
                    "method": "truth-discovery",
                    "inputPath": "./data/submissions.json",
                },
            },
        ),
        (
            "crowdos_evaluate_quality",
            "Write a `crowdos_evaluate_quality` JSON call using `outlier-mean` on `./data/noise_samples.json`.",
            "给出对 `./data/noise_samples.json` 执行 `outlier-mean` 离群过滤均值评估的 MCP JSON 调用。",
            {
                "tool": "crowdos_evaluate_quality",
                "arguments": {"method": "outlier-mean", "inputPath": "./data/noise_samples.json"},
            },
        ),
        (
            "crowdos_scaffold_plugin",
            "Generate the MCP tool call JSON to scaffold a Java 8 SPI algorithm plugin named `SpatialFairAlloc` under package `cn.nwpu.crowdos.plugin` in `./plugins/spatial-fair`.",
            "请输出 MCP JSON 工具调用，在 `./plugins/spatial-fair` 目录创建名为 `SpatialFairAlloc`、包名为 `cn.nwpu.crowdos.plugin` 的 Java 8 SPI 插件工程。",
            {
                "tool": "crowdos_scaffold_plugin",
                "arguments": {
                    "name": "SpatialFairAlloc",
                    "packageName": "cn.nwpu.crowdos.plugin",
                    "outputDir": "./plugins/spatial-fair",
                },
            },
        ),
        (
            "crowdos_import_dataset",
            "Write an MCP JSON call to list all built-in anonymized dataset samples in CrowdOS.",
            "生成列出 CrowdOS 所有内置脱敏真实数据集样本的 MCP 工具调用 JSON。",
            {"name": "crowdos_import_dataset", "arguments": {"listSamples": True}},
        ),
        (
            "crowdos_import_dataset",
            "Construct a `crowdos_import_dataset` JSON call importing `foursquare_sample` with 20 participants, 14 tasks, 3 time slots, seed 42, saved to `foursquare_42.json`.",
            "请写出导入内置 `foursquare_sample` 样本（20 人、14 任务、3 时间片、种子 42）并输出到 `foursquare_42.json` 的 MCP JSON 调用。",
            {
                "tool": "crowdos_import_dataset",
                "arguments": {
                    "sampleId": "foursquare_sample",
                    "maxParticipants": 20,
                    "maxTasks": 14,
                    "timeSlots": 3,
                    "seed": 42,
                    "outPath": "foursquare_42.json",
                },
            },
        ),
        (
            "crowdos_run_sweep",
            "Generate an MCP JSON call for a `PRIVACY_EPSILON` sensitivity sweep across `[0.2, 0.5, 1.0, 2.0]` comparing `T_Most`, `PrivacyTruthfulAuction`, and `HeteroCollab` on `CAMPUS_MCS` (3 seeds, SVG output `eps_sweep.svg`).",
            "请生成 `PRIVACY_EPSILON` 地理差分隐私预算敏感性扫描的 MCP JSON：扫描 `[0.2, 0.5, 1.0, 2.0]`，对比 `T_Most`、`PrivacyTruthfulAuction`、`HeteroCollab`，场景 `CAMPUS_MCS`，每点 3 种子，导出 SVG 至 `eps_sweep.svg`。",
            {
                "tool": "crowdos_run_sweep",
                "arguments": {
                    "parameter": "PRIVACY_EPSILON",
                    "values": [0.2, 0.5, 1.0, 2.0],
                    "algorithms": ["T_Most", "PrivacyTruthfulAuction", "HeteroCollab"],
                    "preset": "CAMPUS_MCS",
                    "seed": 42,
                    "seeds": 3,
                    "metric": "completionRate",
                    "format": "svg",
                    "outPath": "eps_sweep.svg",
                },
            },
        ),
        (
            "crowdos_run_sweep",
            "Emit a `crowdos_run_sweep` JSON call sweeping `MALICIOUS_RATIO` over `[0.0, 0.1, 0.2, 0.3, 0.4]` with `enableNoise: true` measuring `truthMae` in LaTeX format.",
            "写出扫描恶意工人比例 `MALICIOUS_RATIO`（`[0.0, 0.1, 0.2, 0.3, 0.4]`）、开启噪声并输出 `truthMae` LaTeX 表的 MCP JSON 调用。",
            {
                "tool": "crowdos_run_sweep",
                "arguments": {
                    "parameter": "MALICIOUS_RATIO",
                    "values": [0.0, 0.1, 0.2, 0.3, 0.4],
                    "algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA"],
                    "dataset": "geolife_sample",
                    "seed": 42,
                    "seeds": 3,
                    "enableNoise": True,
                    "metric": "truthMae",
                    "format": "latex",
                },
            },
        ),
        (
            "crowdos_live_snapshot",
            "Generate an MCP tool call JSON to fetch only the health telemetry from `http://127.0.0.1:8080`.",
            "生成仅查询本机 `http://127.0.0.1:8080` 实时服务端健康遥测的 MCP JSON 调用。",
            {
                "tool": "crowdos_live_snapshot",
                "arguments": {"serverUrl": "http://127.0.0.1:8080", "healthOnly": True},
            },
        ),
        (
            "crowdos_live_snapshot",
            "Produce a `crowdos_live_snapshot` JSON call fetching full tasks, participants, assignments, and recent events from `https://127.0.0.1:8443` with passcode `FIELD2026`.",
            "输出带口令 `FIELD2026` 从 `https://127.0.0.1:8443` 获取全量实时系统快照（含近期事件）的 MCP JSON 调用。",
            {
                "tool": "crowdos_live_snapshot",
                "arguments": {
                    "serverUrl": "https://127.0.0.1:8443",
                    "passcode": "FIELD2026",
                    "healthOnly": False,
                    "includeEvents": True,
                },
            },
        ),
        (
            "crowdos_analyze_experiment",
            "Emit an MCP tool call JSON to draft a Chinese paper discussion snippet and verified citations for a `BENCHMARK` focusing on `completionRate`.",
            "生成调用 `crowdos_analyze_experiment` 对 `BENCHMARK` 结果聚焦 `completionRate` 撰写中文论文实验结论与核验引用的 JSON。",
            {
                "tool": "crowdos_analyze_experiment",
                "arguments": {
                    "sourceType": "BENCHMARK",
                    "language": "zh",
                    "focusMetric": "completionRate",
                    "title": "GeoLife Multi-Seed Benchmark Analysis",
                },
            },
        ),
    ]
    for tool_name, q_en, q_zh, call_obj in mcp_call_examples:
        call_json = json.dumps(call_obj, ensure_ascii=False, indent=2)
        items.append(
            _make_chat_example(
                cat,
                "en",
                q_en,
                f"```json\n{call_json}\n```\nThis invokes `{tool_name}` with valid schema-compliant arguments.",
                "McpToolExecutor.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                q_zh,
                f"```json\n{call_json}\n```\n该 JSON 符合 `McpToolExecutor` 对 `{tool_name}` 的 Schema 校验规范。",
                "McpToolExecutor.java",
            )
        )

    # 2. All 11 live actions via `crowdos_live_action` (parsed from LiveServerHttpClient.java)
    action_param_samples: Dict[str, Dict[str, Any]] = {
        "load_preset": {"preset": "HETERO_COLLAB", "seed": 42, "clearExisting": True},
        "create_task": {"title": "Campus Noise Survey", "x": 45.0, "y": 60.0, "radius": 20.0, "requiredSkills": ["noise", "gps"], "allowedNodeTypes": ["HUMAN", "UAV"], "minBatteryLevel": 30.0},
        "spawn_workers": {"count": 10, "nodeType": "UAV", "maliciousRatio": 0.1, "seed": 42},
        "select_algorithm": {"algorithm": "HeteroCollab"},
        "dispatch": {"algorithm": "HeteroCollab", "privacyEpsilon": 0.5},
        "step": {"steps": 2, "autoDispatch": True, "autoEvaluate": True, "evaluationMethod": "truth-discovery"},
        "reset": {},
        "configure_privacy": {"enabled": True, "epsilon": 0.5, "seed": 42},
        "evaluate_incentives": {"budgetLimit": 60.0, "useCurrentParticipants": True, "seed": 42},
        "privacy_tradeoff": {"epsilons": [0.2, 0.5, 1.0, 2.0], "algorithm": "PrivacyTruthfulAuction", "preset": "CAMPUS_MCS", "seed": 42},
        "agent_chat": {"prompt": "Load HETERO_COLLAB preset, switch to HeteroCollab, and dispatch tasks.", "language": "en"},
    }
    for act in mcp_info.get("live_actions", []):
        a_name = act["action"]
        sample_params = action_param_samples.get(a_name, {})
        call_obj = {"name": "crowdos_live_action", "arguments": {"action": a_name, "params": sample_params}}
        call_json = json.dumps(call_obj, ensure_ascii=False, indent=2)
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"Generate a `crowdos_live_action` MCP tool call JSON for the `{a_name}` action and state which REST endpoint it targets.",
                f"`crowdos_live_action` with `action: \"{a_name}\"` forwards to **`{act['method']} {act['endpoint']}`** on `crowdos-server`:\n```json\n{call_json}\n```",
                "LiveServerHttpClient.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"给出执行实时动作 `{a_name}` 的 `crowdos_live_action` MCP JSON，并说明它映射的后端 REST 接口。",
                f"`crowdos_live_action` 的 `{a_name}` 动作会转发到 `crowdos-server` 的 **`{act['method']} {act['endpoint']}`** 接口：\n```json\n{call_json}\n```",
                "LiveServerHttpClient.java",
            )
        )

    # 3. All live Web Agent (CrowdBot) tools (parsed from AgentChatServiceImpl.java)
    web_tools = web_agent_info.get("tools", [])
    if web_tools:
        wt_count = len(web_tools)
        items.append(
            _make_chat_example(
                cat,
                "en",
                f"What are the {wt_count} live tools inside the CrowdOS Web Console AI Agent / CrowdBot (`POST /api/v1/agent/chat`), and how does it handle API keys and offline mode?",
                f"`AgentChatServiceImpl` exposes **{wt_count} live orchestration tools** (up to {web_agent_info['max_steps']} steps/turn): "
                + ", ".join(f"`{t['name']}`" for t in web_tools)
                + ".\n- **Field-ops plain-language dispatch**: `create_task` accepts `description`, NWPU campus `landmark` geocoding, `latitude`/`longitude`, `coordinateMode`, `geofenceMeters`, `verificationMode`, `openForClaim`, `formTemplateId`, and `requireWatermark`; `check_available_workers` queries online/eligible worker counts, names, distances, and ineligible reasons.\n"
                + "- **Mutating tools** (auto-refresh the live canvas via `stateChanged == true`): "
                + ", ".join(f"`{m}`" for m in web_agent_info["mutating_tools"])
                + ".\n- **API key security**: per-request `apiKey` is held in session memory only (never persisted to disk, `localStorage`, or logs); env fallbacks are `CROWDOS_LLM_API_KEY`, `CROWDOS_LLM_BASE_URL`, `CROWDOS_LLM_MODEL`.\n- **Offline mode**: when no API key is configured or the upstream LLM is unreachable, CrowdOS executes deterministic multi-step workflows with MeCo task memoization (`agent-memo.json`).",
                "AgentChatServiceImpl.java",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                f"CrowdOS Web 控制台 AI Agent / CrowdBot（`POST /api/v1/agent/chat`）内置哪 {wt_count} 个实时工具？API Key 安全和离线模式是如何处理的？",
                f"`AgentChatServiceImpl` 内置 **{wt_count} 项实时编排工具**（单轮最多 {web_agent_info['max_steps']} 步）："
                + "、".join(f"`{t['name']}`" for t in web_tools)
                + "。\n- **实景大白话派单与工人预检**：`create_task` 支持 `description`、西工大校园地标 `landmark` 自动地理编码、`latitude`/`longitude`、`coordinateMode`、`geofenceMeters`、`verificationMode`、`openForClaim`、`formTemplateId`、`requireWatermark`；`check_available_workers` 可实时统计在线与满足条件的可用工人数、名单、距离及不满足原因。\n"
                + "- **状态变更工具**（触发 `stateChanged == true` 自动刷新画布）："
                + "、".join(f"`{m}`" for m in web_agent_info["mutating_tools"])
                + "。\n- **安全机制**：会话级 `apiKey` 仅驻留内存，绝不写入磁盘、`localStorage` 或日志；服务端环境变量支持 `CROWDOS_LLM_API_KEY`、`CROWDOS_LLM_BASE_URL`、`CROWDOS_LLM_MODEL`。\n- **离线兜底**：无 API Key 或断网时自动启用确定性多步工作流与 MeCo 任务记忆复用（`agent-memo.json`）。",
                "AgentChatServiceImpl.java",
            )
        )

    # 4. Multi-step JSON tool-calling trajectories (CN + EN)
    multistep_workflows = [
        (
            "Plan a 3-step MCP JSON tool sequence to import `geolife_sample`, run a 5-seed benchmark comparing `T_Most`, `STCorrelatedMTA`, and `RobustTA` in LaTeX, and draft an English paper discussion.",
            "请规划一个 3 步 MCP JSON 工具调用序列：导入 `geolife_sample`，用 5 种子在开启可靠度下对比 `T_Most`、`STCorrelatedMTA`、`RobustTA` 并导出 LaTeX 表，最后生成中文论文结论分析。",
            [
                {"name": "crowdos_import_dataset", "arguments": {"sampleId": "geolife_sample", "maxParticipants": 16, "maxTasks": 12, "timeSlots": 3, "seed": 42, "outPath": "work/geolife.json"}},
                {"name": "crowdos_run_benchmark", "arguments": {"algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA"], "scenarioPath": "work/geolife.json", "seed": 42, "seeds": 5, "timeSlots": 3, "enableReliability": True, "format": "latex", "outPath": "work/geolife_table.tex"}},
                {"name": "crowdos_analyze_experiment", "arguments": {"sourceType": "BENCHMARK", "language": "en", "focusMetric": "completionRate", "title": "GeoLife 5-Seed Comparison"}},
            ],
            [
                {"name": "crowdos_import_dataset", "arguments": {"sampleId": "geolife_sample", "maxParticipants": 16, "maxTasks": 12, "timeSlots": 3, "seed": 42, "outPath": "work/geolife.json"}},
                {"name": "crowdos_run_benchmark", "arguments": {"algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA"], "scenarioPath": "work/geolife.json", "seed": 42, "seeds": 5, "timeSlots": 3, "enableReliability": True, "format": "latex", "outPath": "work/geolife_table.tex"}},
                {"name": "crowdos_analyze_experiment", "arguments": {"sourceType": "BENCHMARK", "language": "zh", "focusMetric": "completionRate", "title": "GeoLife 五种子对比分析"}},
            ],
        ),
        (
            "Provide a 4-step MCP JSON trajectory to connect to a live `crowdos-server`, load `HETERO_COLLAB`, switch to `HeteroCollab`, enable Geo-DP (`epsilon=0.5`), and dispatch tasks.",
            "请给出 4 步 MCP JSON 轨迹，操控运行中的 `crowdos-server` 加载 `HETERO_COLLAB`、切换 `HeteroCollab` 算法、开启 Geo-DP（`epsilon=0.5`）并执行派单。",
            [
                {"name": "crowdos_live_action", "arguments": {"action": "load_preset", "params": {"preset": "HETERO_COLLAB", "seed": 42, "clearExisting": True}}},
                {"name": "crowdos_live_action", "arguments": {"action": "select_algorithm", "params": {"algorithm": "HeteroCollab"}}},
                {"name": "crowdos_live_action", "arguments": {"action": "configure_privacy", "params": {"enabled": True, "epsilon": 0.5, "seed": 42}}},
                {"name": "crowdos_live_action", "arguments": {"action": "dispatch", "params": {"algorithm": "HeteroCollab"}}},
            ],
            [
                {"name": "crowdos_live_action", "arguments": {"action": "load_preset", "params": {"preset": "HETERO_COLLAB", "seed": 42, "clearExisting": True}}},
                {"name": "crowdos_live_action", "arguments": {"action": "select_algorithm", "params": {"algorithm": "HeteroCollab"}}},
                {"name": "crowdos_live_action", "arguments": {"action": "configure_privacy", "params": {"enabled": True, "epsilon": 0.5, "seed": 42}}},
                {"name": "crowdos_live_action", "arguments": {"action": "dispatch", "params": {"algorithm": "HeteroCollab"}}},
            ],
        ),
        (
            "Generate a 3-step MCP JSON plan to run a `PRIVACY_EPSILON` sweep (`[0.2, 0.5, 1.0, 2.0]`) exporting SVG, run a live incentive IR/DSIC audit (`budgetLimit=60`), and analyze the incentive audit in English.",
            "输出 3 步 MCP JSON 调用序列：执行 `PRIVACY_EPSILON`（`[0.2, 0.5, 1.0, 2.0]`）扫描导出 SVG，在实景服务运行预算 60 的激励 IR/DSIC 审计，再输出中文实验分析。",
            [
                {"name": "crowdos_run_sweep", "arguments": {"parameter": "PRIVACY_EPSILON", "values": [0.2, 0.5, 1.0, 2.0], "algorithms": ["T_Most", "PrivacyTruthfulAuction", "StackelbergIncentive"], "preset": "CAMPUS_MCS", "seed": 42, "seeds": 3, "metric": "completionRate", "format": "svg", "outPath": "work/privacy_sweep.svg"}},
                {"name": "crowdos_live_action", "arguments": {"action": "evaluate_incentives", "params": {"budgetLimit": 60.0, "useCurrentParticipants": True, "seed": 42}}},
                {"name": "crowdos_analyze_experiment", "arguments": {"sourceType": "INCENTIVE", "language": "en", "focusMetric": "irSatisfactionRate"}},
            ],
            [
                {"name": "crowdos_run_sweep", "arguments": {"parameter": "PRIVACY_EPSILON", "values": [0.2, 0.5, 1.0, 2.0], "algorithms": ["T_Most", "PrivacyTruthfulAuction", "StackelbergIncentive"], "preset": "CAMPUS_MCS", "seed": 42, "seeds": 3, "metric": "completionRate", "format": "svg", "outPath": "work/privacy_sweep.svg"}},
                {"name": "crowdos_live_action", "arguments": {"action": "evaluate_incentives", "params": {"budgetLimit": 60.0, "useCurrentParticipants": True, "seed": 42}}},
                {"name": "crowdos_analyze_experiment", "arguments": {"sourceType": "INCENTIVE", "language": "zh", "focusMetric": "irSatisfactionRate"}},
            ],
        ),
        (
            "Create a 3-step Web AI Agent tool trajectory to inspect the live canvas, spawn 8 UAV workers, and advance the hybrid simulation by 3 steps with TRO `truth-discovery` auto-evaluation.",
            "请生成 Web AI Agent 的 3 步工具调用轨迹：查看实时快照、投放 8 架无人机（UAV）虚拟工人、推进混合仿真 3 步并开启 `truth-discovery` 自动质检。",
            [
                {"name": "get_live_snapshot", "arguments": {}},
                {"name": "spawn_workers", "arguments": {"count": 8, "nodeType": "UAV", "maliciousRatio": 0.1, "seed": 42}},
                {"name": "hybrid_step", "arguments": {"steps": 3, "autoDispatch": True, "autoEvaluate": True, "evaluationMethod": "truth-discovery"}},
            ],
            [
                {"name": "get_live_snapshot", "arguments": {}},
                {"name": "spawn_workers", "arguments": {"count": 8, "nodeType": "UAV", "maliciousRatio": 0.1, "seed": 42}},
                {"name": "hybrid_step", "arguments": {"steps": 3, "autoDispatch": True, "autoEvaluate": True, "evaluationMethod": "truth-discovery"}},
            ],
        ),
        (
            "Build a 2-step MCP JSON sequence to verify paper-backed algorithms and scaffold a new Java 8 SPI plugin `EnergyAwareMTA` in `./plugins/energy-mta`.",
            "请构建 2 步 MCP JSON 序列：核验所有带 `@PaperReference` 的论文算法，并在 `./plugins/energy-mta` 生成名为 `EnergyAwareMTA` 的 Java 8 SPI 插件。",
            [
                {"name": "crowdos_list_algorithms", "arguments": {"papersOnly": True}},
                {"name": "crowdos_scaffold_plugin", "arguments": {"name": "EnergyAwareMTA", "packageName": "cn.example.crowdos", "outputDir": "./plugins/energy-mta"}},
            ],
            [
                {"name": "crowdos_list_algorithms", "arguments": {"papersOnly": True}},
                {"name": "crowdos_scaffold_plugin", "arguments": {"name": "EnergyAwareMTA", "packageName": "cn.example.crowdos", "outputDir": "./plugins/energy-mta"}},
            ],
        ),
        (
            "Produce a 3-step MCP JSON trajectory to sweep `RELIABILITY_FLOOR` (`[0.3, 0.5, 0.7, 0.9]`) on `ROBUST_STRESS`, export verified BibTeX, and analyze `completionRate`.",
            "生成 3 步 MCP JSON 轨迹：在 `ROBUST_STRESS` 上扫描 `RELIABILITY_FLOOR`（`[0.3, 0.5, 0.7, 0.9]`）输出 SVG，导出核验 BibTeX，并分析 `completionRate` 趋势。",
            [
                {"name": "crowdos_run_sweep", "arguments": {"parameter": "RELIABILITY_FLOOR", "values": [0.3, 0.5, 0.7, 0.9], "algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA", "TaskMe"], "preset": "ROBUST_STRESS", "seed": 42, "seeds": 5, "enableReliability": True, "metric": "completionRate", "format": "svg", "outPath": "work/rel_sweep.svg"}},
                {"name": "crowdos_run_benchmark", "arguments": {"algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA", "TaskMe"], "preset": "ROBUST_STRESS", "seed": 42, "seeds": 5, "enableReliability": True, "format": "bibtex", "outPath": "work/refs.bib"}},
                {"name": "crowdos_analyze_experiment", "arguments": {"sourceType": "SWEEP", "language": "en", "focusMetric": "completionRate"}},
            ],
            [
                {"name": "crowdos_run_sweep", "arguments": {"parameter": "RELIABILITY_FLOOR", "values": [0.3, 0.5, 0.7, 0.9], "algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA", "TaskMe"], "preset": "ROBUST_STRESS", "seed": 42, "seeds": 5, "enableReliability": True, "metric": "completionRate", "format": "svg", "outPath": "work/rel_sweep.svg"}},
                {"name": "crowdos_run_benchmark", "arguments": {"algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA", "TaskMe"], "preset": "ROBUST_STRESS", "seed": 42, "seeds": 5, "enableReliability": True, "format": "bibtex", "outPath": "work/refs.bib"}},
                {"name": "crowdos_analyze_experiment", "arguments": {"sourceType": "SWEEP", "language": "zh", "focusMetric": "completionRate"}},
            ],
        ),
    ]
    for q_en, q_zh, seq_en, seq_zh in multistep_workflows:
        items.append(
            _make_chat_example(
                cat,
                "en",
                q_en,
                f"Execute the following multi-step JSON tool sequence:\n```json\n{json.dumps(seq_en, ensure_ascii=False, indent=2)}\n```",
                "McpToolExecutor+AgentChatServiceImpl",
            )
        )
        items.append(
            _make_chat_example(
                cat,
                "zh",
                q_zh,
                f"按顺序执行以下多步 JSON 工具调用轨迹：\n```json\n{json.dumps(seq_zh, ensure_ascii=False, indent=2)}\n```",
                "McpToolExecutor+AgentChatServiceImpl",
            )
        )

    return items


def _gen_spi_kernel_qa(contracts: Dict[str, Any]) -> List[Dict[str, Any]]:
    items: List[Dict[str, Any]] = []
    cat = "spi_kernel_dev"

    qa_pairs = [
        (
            "en",
            "How do I register an external CrowdOS algorithm plugin via Java SPI without modifying `Kernel.java`?",
            "Follow three steps (strictly Java 8):\n"
            "1. Implement `cn.crowdos.kernel.algorithms.AlgoFactoryProvider` returning your unique algorithm name in `getName()` and your `AlgoFactory` (extending `AlgoFactoryAdapter` or `AbstractDistanceMatrixAlgoFactory`) in `create(SystemResourceCollection)`.\n"
            "2. Create `src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` containing the fully-qualified provider class name (e.g., `cn.example.crowdos.MyAlgoProvider`).\n"
            "3. Place the compiled JAR on the classpath; `kernel.initial()` automatically discovers it via `ServiceLoader`, and you activate it with `kernel.algoSelect(\"MyAlgo\")`. Or bootstrap everything in one command via `crowdos plugin scaffold --name MyAlgo --out ./my-algo`.",
        ),
        (
            "zh",
            "如何在不修改 `Kernel.java` 的前提下，通过 Java SPI 注册外部 CrowdOS 算法插件？",
            "严格遵循 Java 8 SPI 零侵入扩展流程：\n"
            "1. 实现 `cn.crowdos.kernel.algorithms.AlgoFactoryProvider` 接口，在 `getName()` 返回唯一算法名，在 `create(SystemResourceCollection)` 返回继承自 `AlgoFactoryAdapter` 或 `AbstractDistanceMatrixAlgoFactory` 的工厂实例。\n"
            "2. 在插件项目的 `src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` 文件中写入实现类的全限定类名。\n"
            "3. 将插件 JAR 放入 classpath，调用 `kernel.initial()` 后内核会通过 `ServiceLoader` 自动发现并注册，调用 `kernel.algoSelect(\"MyAlgo\")` 即可切换。也可用 `crowdos plugin scaffold --name MyAlgo --out ./my-algo` 一键生成脚手架。",
        ),
        (
            "en",
            "What is the exact difference between `Coordinate.euclideanDistance(other)` and `Coordinate.distanceTo(other)` in `crowdos-kernel`?",
            "In `cn.crowdos.kernel.constraint.Coordinate`:\n"
            "- `euclideanDistance(Coordinate other)` returns the **squared** Euclidean distance `(dLon * dLon + dLat * dLat)`. This behavior is frozen for backward compatibility with `POIConstraint`.\n"
            "- `distanceTo(Coordinate other)` returns the **true** Euclidean distance `Math.sqrt(euclideanDistance(other))`.\n"
            "**Rule**: Never alter `euclideanDistance()`, and ALWAYS use `Coordinate.distanceTo()` when computing travel/routing distances, battery consumption, or Geo-DP displacement.",
        ),
        (
            "zh",
            "`crowdos-kernel` 中 `Coordinate.euclideanDistance()` 和 `Coordinate.distanceTo()` 有什么本质区别？",
            "在 `cn.crowdos.kernel.constraint.Coordinate` 中：\n"
            "- `euclideanDistance(other)` 返回的是**欧氏距离的平方**（`dLon * dLon + dLat * dLat`），该语义为兼容既有 `POIConstraint` 而冻结，绝不可修改。\n"
            "- `distanceTo(other)` 返回**真实欧氏距离** `Math.sqrt(euclideanDistance(other))`。\n"
            "开发调度算法累加移动路径距离、计算无人机/车辆能耗或统计 Geo-DP 偏移量时，必须调用 `distanceTo()`。",
        ),
        (
            "en",
            "How does `AbstractTask.canAssignTo(Participant)` validate constraints in CrowdOS Kernel?",
            "`AbstractTask.canAssignTo(Participant participant)` enforces **strict double-check semantics**:\n"
            "1. If `participant == null`, it immediately returns `false`.\n"
            "2. For every `Constraint` in `constraints`, it looks up `conditionClass = constraint.getConditionClass()`.\n"
            "3. First check: if `!participant.hasAbility(conditionClass)`, it returns **`false`** (missing required abilities are never silently ignored).\n"
            "4. Second check: if `!constraint.satisfy(participant.getAbility(conditionClass))`, it returns **`false`**.\n"
            "Only when every required ability is present and satisfies its constraint does `canAssignTo` return `true`.",
        ),
        (
            "zh",
            "CrowdOS 内核中 `AbstractTask.canAssignTo(Participant)` 的双重校验语义是什么？",
            "`AbstractTask.canAssignTo(Participant)` 严格执行**双重检查**：\n"
            "1. 若 `participant == null` 直接返回 `false`。\n"
            "2. 遍历任务的每项 `Constraint`，获取其目标能力类 `conditionClass = constraint.getConditionClass()`。\n"
            "3. 第一重检查：若 `!participant.hasAbility(conditionClass)`，立即返回 **`false`**（绝不放行缺失必要能力的参与者）。\n"
            "4. 第二重检查：若 `!constraint.satisfy(participant.getAbility(conditionClass))`，同样返回 **`false`**。\n"
            "只有具备全部所需能力且逐项满足约束条件时才返回 `true`。",
        ),
        (
            "en",
            "How does the `@ability` annotation simplify defining custom `Participant` classes in CrowdOS?",
            "`AbstractParticipant` includes class-level cached reflection for `@ability`-annotated fields implementing `Condition` (such as `Coordinate`, `SkillSetCondition`, `NodeCapabilityCondition`, `ReliabilityCondition`, `BudgetCondition`, or wrapper conditions like `DateCondition`/`IntegerCondition`). Simply annotate those fields with `@ability` and you no longer need boilerplate `hasAbility()` / `getAbility()` overrides.",
        ),
        (
            "zh",
            "在 CrowdOS 中使用 `@ability` 注解定义参与者有什么好处？请举出常见能力类。",
            "`AbstractParticipant` 内置了带类级缓存的 `@ability` 反射发现机制：只需在实现 `Condition` 接口的字段上标注 `@ability`（例如 `Coordinate`、`SkillSetCondition`、`NodeCapabilityCondition`、`ReliabilityCondition`、`BudgetCondition`、`DateCondition`、`IntegerCondition`），即可自动暴露参与者能力，无需手写 `hasAbility()` 和 `getAbility()` 样板代码。",
        ),
        (
            "en",
            "What Java 8 language restrictions and engineering guardrails must CrowdOS contributors and SPI plugin authors follow?",
            "CrowdOS 2.0 targets strict **JDK 8 (Java 1.8)** + Maven + Spring Boot `2.3.3.RELEASE` + **JUnit 5**:\n"
            "- **Forbidden Java 9+ features**: NEVER use `var`, `record`, `List.of`, `Map.of`, `Set.of`, text blocks (`\"\"\"`), `switch` expressions, or `java.net.http.HttpClient`.\n"
            "- **License header**: Every new `.java` file must begin with the CrowdOS Apache-2.0 copyright header (`Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University`).\n"
            "- **Clean logging**: Zero `System.out.print*` or `System.err.print*` inside library modules (`kernel`, `DataService`, `ALGO`, `SimulationSystem`).\n"
            "- **Testing**: Use JUnit 5 (`org.junit.jupiter.api.*`) assertions; never write assertion-free `main()` tests.\n"
            "- **Defensive edge handling**: Gracefully handle empty task/participant pools, `workerNum < taskNum`, missing optional constraints, and divide-by-zero.\n"
            "- **Academic integrity**: Only attach `@PaperReference` when citing a real verified publication; omit it for custom heuristic extensions.",
        ),
        (
            "zh",
            "为 CrowdOS 2.0 贡献代码或编写 SPI 算法插件时，必须遵守哪些 Java 8 与工程守则？",
            "CrowdOS 2.0 严格锁定 **JDK 8（Java 1.8）** + Maven + Spring Boot `2.3.3.RELEASE` + **JUnit 5** 基线：\n"
            "- **严禁 Java 9+ 语法**：禁用 `var`、`record`、`List.of`/`Map.of`/`Set.of`、文本块 `\"\"\"`、`switch` 表达式与 `java.net.http.HttpClient`。\n"
            "- **Apache-2.0 文件头**：所有新建 `.java` 文件顶部必须带有标准 CrowdOS Apache-2.0 版权声明头。\n"
            "- **禁止标准输出日志**：库模块（`kernel`/`DataService`/`ALGO`/`SimulationSystem`）内不得遗留 `System.out.print*` 或 `System.err.print*`。\n"
            "- **规范单测**：必须编写带真实断言的 JUnit 5 测试，禁止无断言 `main()` 测试。\n"
            "- **防御性边界处理**：妥善处理空任务/空工人列表、`workerNum < taskNum`、可选约束缺失与除零边界。\n"
            "- **学术诚信**：仅真实核验论文算法可标注 `@PaperReference`，自定义启发式扩展不得虚构出处。",
        ),
        (
            "en",
            "When should a custom CrowdOS scheduling algorithm extend `AbstractDistanceMatrixAlgoFactory` instead of `AlgoFactoryAdapter`?",
            "Extend `AbstractDistanceMatrixAlgoFactory` when your algorithm operates over a worker-task distance matrix and task-task distance matrix (e.g., greedy routing, genetic algorithms, spatial matching): the base class automatically extracts `POIConstraint`, filters available candidates, builds the true Euclidean distance matrix using `Coordinate.distanceTo()`, computes capacity `q`, and maps solved indices back to participants. Extend `AlgoFactoryAdapter` directly when you need multi-constraint logic beyond `POIConstraint` (such as skills, DAG dependencies, reliability, Geo-DP, or HMT battery/range checks).",
        ),
        (
            "zh",
            "编写自定义 CrowdOS 调度算法时，什么时候适合继承 `AbstractDistanceMatrixAlgoFactory`，什么时候应直接继承 `AlgoFactoryAdapter`？",
            "当算法基于「工人-任务距离矩阵」与「任务-任务距离矩阵」求解（如空间贪心、遗传算法、空间匹配）时，推荐继承 `AbstractDistanceMatrixAlgoFactory`，基类会自动提取 `POIConstraint`、过滤候选人、基于 `Coordinate.distanceTo()` 构建欧氏距离矩阵并完成索引回填，你只需专注实现 `solve(...)`。若算法涉及多技能、DAG 依赖、可靠度冗余、Geo-DP 或异构电量/续航等多维约束，则应直接继承 `AlgoFactoryAdapter`。",
        ),
        (
            "en",
            "How does CrowdOS 2.0 model Human-Machine-Thing (HMT) heterogeneous nodes at the kernel level?",
            "CrowdOS 2.0 introduces three kernel types in `cn.crowdos.kernel.constraint`:\n"
            "1. `NodeType` enum: `HUMAN`, `UAV`, and `VEHICLE`.\n"
            "2. `NodeCapabilityCondition` (`@ability` `Condition`): captures node type, `batteryLevel` (%), `maxRange`, `speed`, `sensingRadius`, `energyPerDistance`, and `payloadCapacity`, with sensible defaults via `NodeCapabilityCondition.defaultFor(NodeType)`.\n"
            "3. `HeterogeneousNodeConstraint` (`Constraint`): restricts tasks by `allowedNodeTypes`, `minBatteryLevel`, `minSpeed`, `minSensingRadius`, `minPayloadCapacity`, and `requiredRange`.\n"
            "Paired with the `HeteroCollab` M5 SPI extension (non-paper, no `@PaperReference`), tasks only assign to capable, energy-reachable nodes.",
        ),
        (
            "zh",
            "CrowdOS 2.0 在内核层是如何建模人-机-物（HMT）异构节点的？",
            "CrowdOS 2.0 在 `cn.crowdos.kernel.constraint` 中新增了三个内核类：\n"
            "1. `NodeType` 枚举：区分 `HUMAN`（行人）、`UAV`（无人机）和 `VEHICLE`（车辆）。\n"
            "2. `NodeCapabilityCondition`（标注 `@ability` 的 `Condition`）：刻画节点类型、电量 `batteryLevel`（%）、最大续航 `maxRange`、移动速度 `speed`、感知半径 `sensingRadius`、单位距离耗电 `energyPerDistance` 与载重 `payloadCapacity`。\n"
            "3. `HeterogeneousNodeConstraint`（`Constraint`）：限定任务允许的节点类型以及最低电量、速度、感知半径、载重与续航要求。\n"
            "配合 M5 非论文 SPI 扩展 `HeteroCollab`，可实现电量与续航安全感知的异构协同派单。",
        ),
        (
            "en",
            "How do I create a custom `Constraint` and `Condition` pair in CrowdOS Kernel?",
            "1. Implement `cn.crowdos.kernel.constraint.Condition` (or reuse `cn.crowdos.kernel.wrapper.*` wrappers like `IntegerCondition`/`DateCondition`).\n"
            "2. Implement `cn.crowdos.kernel.constraint.Constraint`: return your `Condition` class from `getConditionClass()`, write eligibility logic in `satisfy(Condition)`, and return a `Decomposer<Constraint>` from `decomposer()` (use `IndecomposableDecomposerGenerator` if the constraint cannot be decomposed).\n"
            "3. Attach the constraint to `SimpleTask` (or a custom `AbstractTask`) and annotate the matching `Condition` field on your `AbstractParticipant` with `@ability`.",
        ),
        (
            "zh",
            "如何在 CrowdOS Kernel 中扩展自定义 `Constraint` 与 `Condition`？",
            "1. 实现 `cn.crowdos.kernel.constraint.Condition` 接口（或直接复用 `cn.crowdos.kernel.wrapper.*` 包装类）。\n"
            "2. 实现 `cn.crowdos.kernel.constraint.Constraint` 接口：在 `getConditionClass()` 返回对应的 `Condition` 类型，在 `satisfy(Condition)` 中编写匹配校验逻辑，并在 `decomposer()` 返回分解器（不可分解时可使用 `IndecomposableDecomposerGenerator`）。\n"
            "3. 构造 `SimpleTask` 时传入该约束，并在 `AbstractParticipant` 子类对应能力字段上标注 `@ability` 即可接入内核双分派调度。",
        ),
        (
            "en",
            "Show a minimal valid Java 8 `AlgoFactoryProvider` SPI implementation with the required Apache-2.0 header.",
            "```java\n"
            "/*\n"
            " * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>\n"
            " * Licensed under the Apache License, Version 2.0 (the \"License\");\n"
            " * you may not use this file except in compliance with the License.\n"
            " * You may obtain a copy of the License at\n"
            " *\n"
            " *   https://www.apache.org/licenses/LICENSE-2.0\n"
            " */\n"
            "package cn.example.crowdos;\n\n"
            "import cn.crowdos.kernel.algorithms.AlgoFactory;\n"
            "import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;\n"
            "import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;\n"
            "import cn.crowdos.kernel.system.SystemResourceCollection;\n\n"
            "public class DemoAlgoProvider implements AlgoFactoryProvider {\n"
            "    @Override\n"
            "    public String getName() {\n"
            "        return \"DemoAlgo\";\n"
            "    }\n\n"
            "    @Override\n"
            "    public AlgoFactory create(SystemResourceCollection resourceCollection) {\n"
            "        return new AlgoFactoryAdapter(resourceCollection);\n"
            "    }\n"
            "}\n"
            "```\n"
            "Register `cn.example.crowdos.DemoAlgoProvider` inside `src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider`.",
        ),
        (
            "zh",
            "请给出一个符合 Java 8 规范、带 Apache-2.0 协议头的最小 `AlgoFactoryProvider` SPI 实现代码。",
            "```java\n"
            "/*\n"
            " * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>\n"
            " * Licensed under the Apache License, Version 2.0 (the \"License\");\n"
            " * you may not use this file except in compliance with the License.\n"
            " * You may obtain a copy of the License at\n"
            " *\n"
            " *   https://www.apache.org/licenses/LICENSE-2.0\n"
            " */\n"
            "package cn.example.crowdos;\n\n"
            "import cn.crowdos.kernel.algorithms.AlgoFactory;\n"
            "import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;\n"
            "import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;\n"
            "import cn.crowdos.kernel.system.SystemResourceCollection;\n\n"
            "public class DemoAlgoProvider implements AlgoFactoryProvider {\n"
            "    @Override\n"
            "    public String getName() {\n"
            "        return \"DemoAlgo\";\n"
            "    }\n\n"
            "    @Override\n"
            "    public AlgoFactory create(SystemResourceCollection resourceCollection) {\n"
            "        return new AlgoFactoryAdapter(resourceCollection);\n"
            "    }\n"
            "}\n"
            "```\n"
            "最后在 `src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` 中写入 `cn.example.crowdos.DemoAlgoProvider`。",
        ),
    ]
    for lang, q, a in qa_pairs:
        items.append(_make_chat_example(cat, lang, q, a, "PLUGIN_GUIDE+AGENTS.md+kernel"))

    return items


def _gen_research_privacy_incentive_field_qa(
    mcp_info: Dict[str, Any],
    contracts: Dict[str, Any],
) -> List[Dict[str, Any]]:
    items: List[Dict[str, Any]] = []
    cat = "research_privacy_incentives_field"

    # 1. Real-world datasets & Foursquare POI-to-skill mapping
    dataset_pairs = [
        (
            "en",
            "Which real-world spatiotemporal dataset formats and built-in anonymized samples does CrowdOS 2.0 support?",
            "CrowdOS 2.0 (`SimulationSystem`) provides three real-world dataset adapters and two zero-download anonymized samples (< 5 KB each under `SimulationSystem/src/main/resources/datasets/`):\n"
            "1. **`GeoLifeDatasetAdapter`** (`--format geolife|plt`): reads single `.plt` files (skipping standard 6-line header, optional `# user=<id>` markers), recursive Microsoft Research `Data/<user>/Trajectory/*.plt` folders, or aggregated CSV (`user_id,lat,lon,timestamp`). Built-in sample: `geolife_sample` (16 participants, 12 stay-point hotspot tasks, 3 time slots).\n"
            "2. **`FoursquareDatasetAdapter`** (`--format foursquare|gowalla`): reads TSV/CSV check-ins (`user_id, venue_id, category, lat, lon, timestamp`) and maps POI categories deterministically to multi-skill sensing sets. Built-in sample: `foursquare_sample` (20 participants, 14 multi-skill POI tasks, 3 time slots).\n"
            "3. **`TaxiTraceDatasetAdapter`** (`--format taxi|rome-taxi|didi`): reads comma- or semicolon-separated vehicle GPS traces (`vehicle_id, timestamp, lat, lon`) and models vehicles with `gps, traffic, camera` skills (requires local `--input` or inline `rawContent`).",
        ),
        (
            "zh",
            "CrowdOS 2.0 支持导入哪些真实公开群智感知数据集格式？内置了哪些脱敏样本？",
            "CrowdOS 2.0 内置 3 类真实数据集适配器与 2 套零下载脱敏样本（位于 `SimulationSystem/src/main/resources/datasets/`）：\n"
            "1. **`GeoLifeDatasetAdapter`**（`--format geolife|plt`）：支持单 `.plt` 文件（自动忽略 6 行标准头，支持 `# user=<id>` 分隔）、官方 `Data/` 嵌套目录递归扫描或聚合 CSV。内置样本：`geolife_sample`（16 人、12 停留热点任务、3 时间片）。\n"
            "2. **`FoursquareDatasetAdapter`**（`--format foursquare|gowalla`）：支持带/无表头的 TSV/CSV 签到数据，并将 POI 类别确定性映射为多技能需求。内置样本：`foursquare_sample`（20 人、14 多技能任务、3 时间片）。\n"
            "3. **`TaxiTraceDatasetAdapter`**（`--format taxi|rome-taxi|didi`）：支持逗号或分号分隔的 Rome Taxi / T-Drive / DiDi 车辆轨迹 CSV，自动赋予 `gps, traffic, camera` 车载多模态技能（需提供本地 `--input` 或 `rawContent`）。",
        ),
        (
            "en",
            "How does `FoursquareDatasetAdapter.mapCategoryToSkills` map POI categories to sensing skills?",
            "`FoursquareDatasetAdapter` uses deterministic case-insensitive keyword mapping:\n"
            "- `University`, `Library`, `Campus`, `School` -> `noise`, `wifi`\n"
            "- `Transit`, `Subway`, `Station`, `Road`, `Bus` -> `traffic`, `gps`\n"
            "- `Park`, `Garden`, `Plaza`, `Outdoor` -> `air`, `temperature`\n"
            "- `Landmark`, `Museum`, `Food`, `Shop`, `Cafe` -> `photo`, `camera`\n"
            "- Fallback for unmatched categories -> `sensing`, `gps`",
        ),
        (
            "zh",
            "`FoursquareDatasetAdapter` 如何将 POI 签到类别映射为多技能感知需求？",
            "`FoursquareDatasetAdapter.mapCategoryToSkills` 采用不区分大小写的确定性映射规则：\n"
            "- `University`/`Library`/`Campus`/`School` → `noise`, `wifi`\n"
            "- `Transit`/`Subway`/`Station`/`Road`/`Bus` → `traffic`, `gps`\n"
            "- `Park`/`Garden`/`Plaza`/`Outdoor` → `air`, `temperature`\n"
            "- `Landmark`/`Museum`/`Food`/`Shop`/`Cafe` → `photo`, `camera`\n"
            "- 其他未命中类别（Fallback）→ `sensing`, `gps`",
        ),
        (
            "en",
            "How do I integrate CrowdOS exported LaTeX `booktabs` tables and Okabe-Ito SVG charts into an IEEEtran or NWPU (`nwputhesis`) thesis?",
            "1. **LaTeX tables**: Add `\\usepackage{booktabs}` and `\\usepackage{graphicx}`, then `\\input{table.tex}`. `LatexReportExporter` escapes special characters and bolds the best value per column. For single-column `nwputhesis` theses, change `table*` to `table[htbp]` (wrapping wide tables in `\\resizebox{\\linewidth}{!}{...}` if needed).\n"
            "2. **BibTeX**: Merge `BibTexExporter` output (`crowdos_refs.bib`), which contains strictly verified runtime `@PaperReference` entries plus `@misc{crowdos_nwpu}`.\n"
            "3. **SVG charts**: Convert Okabe-Ito colorblind-safe SVGs (with distinct marker shapes and `±1 SD` error bars) losslessly to vector PDF via `inkscape fig.svg --export-type=pdf --export-filename=fig.pdf` or `rsvg-convert -f pdf -o fig.pdf fig.svg`, then include via `\\includegraphics`.",
        ),
        (
            "zh",
            "如何将 CrowdOS 导出的 LaTeX 三线表、BibTeX 和 Okabe-Ito SVG 图集成到 IEEE 论文或西工大 `nwputhesis` 学位论文中？",
            "1. **LaTeX 三线表**：导言区引入 `\\usepackage{booktabs}` 与 `\\usepackage{graphicx}`，正文中 `\\input{table.tex}`；`LatexReportExporter` 已完成字符转义并自动加粗每列最优指标。西工大单栏 `nwputhesis` 论文可将 `table*` 改为 `table[htbp]`，宽表可外包 `\\resizebox{\\linewidth}{!}{...}`。\n"
            "2. **BibTeX 引用**：合并 `BibTexExporter` 导出的 `.bib` 文件，严格只含运行时核验的 `@PaperReference` 文献与 `@misc{crowdos_nwpu}`。\n"
            "3. **SVG 无损转 PDF**：通过 `inkscape fig.svg --export-type=pdf --export-filename=fig.pdf` 或 `rsvg-convert -f pdf -o fig.pdf fig.svg` 无损转为矢量 PDF 后用 `\\includegraphics` 插入。",
        ),
    ]
    for lang, q, a in dataset_pairs:
        items.append(_make_chat_example(cat, lang, q, a, "DATASETS_GUIDE.md"))

    # 2. All 7 parameter sweep dimensions (parsed from McpToolExecutor.java)
    sweep_descs = {
        "PARTICIPANT_COUNT": ("Scalability analysis across increasing worker pool sizes (e.g., `10,20,30,40`)", "可扩展性分析：考察工人规模增长对完成率、总行程与求解耗时的影响（如 `10,20,30,40`）"),
        "TASK_COUNT": ("Workload stress testing across increasing task density (e.g., `8,14,20,26`), tracking Gini load balance and cost", "任务负载压力测试：考察任务数量上升对负载均衡基尼系数与总成本的影响（如 `8,14,20,26`）"),
        "MALICIOUS_RATIO": ("Truth-discovery resilience under noisy/malicious worker ratios (e.g., `0.0,0.1,0.2,0.3,0.4`) paired with `--noise` to track `truthMae`", "真值发现抗恶意攻击测试（搭配 `--noise`）：扫描恶意比例 `0.0,0.1,0.2,0.3,0.4` 下的 `truthMae` 变化"),
        "RELIABILITY_FLOOR": ("Worker dropout resilience sweep (e.g., `0.3,0.5,0.7,0.9`) with `--reliability`, highlighting `RobustTA` vs non-redundant baselines", "工人履约可靠度下限扫描（搭配 `--reliability`，如 `0.3,0.5,0.7,0.9`），凸显 `RobustTA` 冗余抗爽约优势"),
        "BUDGET_SCALE": ("Incentive & budget-constraint sensitivity sweep (e.g., `0.5,0.8,1.0,1.3,1.6`) comparing `PrivacyTruthfulAuction` and `StackelbergIncentive`", "预算缩放敏感性扫描（如 `0.5,0.8,1.0,1.3,1.6`），对比拍卖与博弈激励机制在紧预算下的表现"),
        "TIME_SLOTS": ("Online dynamic arrival horizon sweep (e.g., `1,2,3,4,5`) comparing online policies (`OnlineMultiSkill`, `TaskMe`) against batch baselines", "动态到达时间片数量扫描（如 `1,2,3,4,5`），对比在线算法与离线基线"),
        "PRIVACY_EPSILON": ("Geo-Indistinguishability planar Laplace privacy budget sweep (e.g., `0.2,0.5,1.0,2.0`) quantifying privacy distortion (`E[r] = 2 / epsilon`) vs task completion/distance utility", "地理差分隐私（Geo-DP）隐私预算 ε 扫描（如 `0.2,0.5,1.0,2.0`），量化平面 Laplace 期望扰动 `E[r] = 2/ε` 与任务完成率/移动开销之间的隐私-效用权衡"),
    }
    sweep_params = mcp_info.get("enums", {}).get("SWEEP_PARAMETER_ENUM", list(sweep_descs.keys()))
    items.append(
        _make_chat_example(
            cat,
            "en",
            "What are the 7 parameter sensitivity sweep dimensions supported by CrowdOS 2.0 `ParameterSweepRunner`?",
            "CrowdOS 2.0 supports **7 `SweepParameter` dimensions**:\n"
            + "\n".join(f"- `{p}`: {sweep_descs[p][0]}" for p in sweep_params if p in sweep_descs),
            "McpToolExecutor.java+DATASETS_GUIDE.md",
        )
    )
    items.append(
        _make_chat_example(
            cat,
            "zh",
            "CrowdOS 2.0 的 `ParameterSweepRunner` 支持哪 7 个参数敏感性扫描维度？",
            "CrowdOS 2.0 共支持 **7 个 `SweepParameter` 扫描维度**：\n"
            + "\n".join(f"- `{p}`：{sweep_descs[p][1]}" for p in sweep_params if p in sweep_descs),
            "McpToolExecutor.java+DATASETS_GUIDE.md",
        )
    )
    for p in sweep_params:
        if p in sweep_descs:
            items.append(
                _make_chat_example(
                    cat,
                    "en",
                    f"How is the `{p}` sweep parameter used in CrowdOS 2.0 experiments?",
                    f"`{p}`: {sweep_descs[p][0]}. Run it via `crowdos sim sweep --param {p} ...`, `POST /api/v1/experiments/sweep`, or MCP `crowdos_run_sweep`.",
                    "McpToolExecutor.java",
                )
            )
            items.append(
                _make_chat_example(
                    cat,
                    "zh",
                    f"CrowdOS 2.0 参数扫描维度 `{p}` 用于研究什么实验问题？",
                    f"`{p}`：{sweep_descs[p][1]}。可通过 CLI `crowdos sim sweep --param {p} ...`、REST `POST /api/v1/experiments/sweep` 或 MCP 工具 `crowdos_run_sweep` 调用。",
                    "McpToolExecutor.java",
                )
            )

    # 3. TRO Truth Discovery, Geo-DP (E[r]=2/epsilon), and Stackelberg IR/DSIC Auditing
    theory_pairs = [
        (
            "en",
            "How does Geo-Indistinguishability (`PrivacyLocationConstraint`) perturb coordinates in CrowdOS 2.0, and what is the exact expected perturbation distance?",
            "`PrivacyLocationConstraint` implements the exact 2D planar Laplace Geo-Indistinguishability mechanism (Andrés et al., ACM CCS 2013):\n"
            "- Density: $D_\\varepsilon(x_0)(x) = \\frac{\\varepsilon^2}{2\\pi} \\exp(-\\varepsilon \\cdot d(x_0, x))$.\n"
            "- Polar sampling: uniform angle $\\theta \\sim U[0, 2\\pi)$ and radial distance $r \\sim \\text{Gamma}(2, \\varepsilon)$ computed as `r = -(Math.log(u1) + Math.log(u2)) / epsilon`.\n"
            "- **Exact theoretical expected perturbation distance**: $E[r] = 2 / \\varepsilon$ (exposed via `PrivacyLocationConstraint.expectedPerturbationDistance(epsilon)`). Smaller $\\varepsilon$ adds larger noise and stronger location privacy; for instance, $\\varepsilon = 0.5 \\Rightarrow E[r] = 4.0$, $\\varepsilon = 1.0 \\Rightarrow E[r] = 2.0$, $\\varepsilon = 2.0 \\Rightarrow E[r] = 1.0$.\n"
            "- Configure live via `GET/PUT /api/v1/privacy/config` and analyze curves via `POST /api/v1/privacy/tradeoff` or `PRIVACY_EPSILON` sweep.",
        ),
        (
            "zh",
            "CrowdOS 2.0 中的地理差分隐私（`PrivacyLocationConstraint` / Geo-DP）是如何进行坐标扰动的？期望偏移距离公式是什么？",
            "`PrivacyLocationConstraint` 严格实现二维平面 Laplace 地理不可区分性机制（Andrés et al., ACM CCS 2013）：\n"
            "- 概率密度：$D_\\varepsilon(x_0)(x) = \\frac{\\varepsilon^2}{2\\pi} e^{-\\varepsilon \\cdot d(x_0, x)}$。\n"
            "- 极坐标采样：均匀方位角 $\\theta \\sim U[0, 2\\pi)$，径向距离 $r \\sim \\text{Gamma}(2, \\varepsilon)$，代码按 `r = -(Math.log(u1) + Math.log(u2)) / epsilon` 采样。\n"
            "- **理论期望扰动距离**：$E[r] = 2 / \\varepsilon$（静态方法 `PrivacyLocationConstraint.expectedPerturbationDistance(epsilon)`）。$\\varepsilon$ 越小隐私保护越强但偏移越大（例如 $\\varepsilon=0.5$ 时 $E[r]=4.0$，$\\varepsilon=2.0$ 时 $E[r]=1.0$）。\n"
            "- 可通过 `GET/PUT /api/v1/privacy/config` 实时调节，通过 `POST /api/v1/privacy/tradeoff` 或 `PRIVACY_EPSILON` 扫描绘制隐私-效用权衡曲线。",
        ),
        (
            "en",
            "For Geo-Indistinguishability with $\\varepsilon = 0.25$ vs $\\varepsilon = 2.0$, what are the theoretical expected perturbation distances $E[r]$ in CrowdOS?",
            "Using `PrivacyLocationConstraint.expectedPerturbationDistance(epsilon)` ($E[r] = 2 / \\varepsilon$):\n"
            "- At $\\varepsilon = 0.25$: $E[r] = 2 / 0.25 = 8.0$ spatial units (stronger location privacy, larger travel/matching distortion).\n"
            "- At $\\varepsilon = 2.0$: $E[r] = 2 / 2.0 = 1.0$ spatial unit (weaker privacy, higher spatial accuracy).",
        ),
        (
            "zh",
            "当 Geo-DP 隐私预算 $\\varepsilon = 0.25$ 与 $\\varepsilon = 2.0$ 时，平面 Laplace 机制的理论期望扰动距离分别是多少？",
            "依据平面 Laplace 机制公式 $E[r] = 2 / \\varepsilon$（对应 `PrivacyLocationConstraint.expectedPerturbationDistance`）：\n"
            "- 当 $\\varepsilon = 0.25$ 时，$E[r] = 2 / 0.25 = 8.0$ 空间单位（隐私更强、偏移更大）；\n"
            "- 当 $\\varepsilon = 2.0$ 时，$E[r] = 2 / 2.0 = 1.0$ 空间单位（隐私较弱、效用更高）。",
        ),
        (
            "en",
            "How does CrowdOS `IncentiveEvaluator` audit Individual Rationality (IR) and DSIC truthfulness across incentive mechanisms?",
            "`IncentiveEvaluator` (`POST /api/v1/incentives/evaluate`) compares `StackelbergIncentive` (`STACKELBERG_POSTED_PRICE` & `ONLINE_DYNAMIC_BUDGET`), `PrivacyTruthfulAuction` (Myerson critical payment), and `FirstPriceBaseline` (non-truthful control):\n"
            "- **Individual Rationality (IR)**: checks that every winning worker's payment satisfies $p_i \\ge c_i$ (non-negative utility $u_i = p_i - c_i \\ge 0$) and losing workers have zero utility.\n"
            f"- **DSIC Truthfulness Audit**: holds all other bidders truthful ($b_j = c_j$) and probes unilateral bid deviations $b'_i = m \\cdot c_i$ over multipliers `{contracts['deviation_multipliers']}`, computing manipulation regret $\\text{{regret}}_i = \\max(0, \\max_m u_i(b'_i; c_i) - u_i(c_i; c_i))$.\n"
            f"- A mechanism satisfies empirical DSIC when `maxTruthfulnessRegret <= {contracts['regret_tolerance']}`: both `StackelbergIncentive` and `PrivacyTruthfulAuction` achieve ~0 regret, whereas `FirstPriceBaseline` exhibits positive bid-shading regret.",
        ),
        (
            "zh",
            "CrowdOS 的 `IncentiveEvaluator` 是如何审计博弈激励机制的个体理性（IR）和占优策略真实性（DSIC）的？",
            "`IncentiveEvaluator`（接口 `POST /api/v1/incentives/evaluate`）对 `StackelbergIncentive`（含 `STACKELBERG_POSTED_PRICE` 与 `ONLINE_DYNAMIC_BUDGET`）、`PrivacyTruthfulAuction` 和非真实对照组 `FirstPriceBaseline` 执行经验博弈审计：\n"
            "- **个体理性（IR）**：验证每个中标工人的支付 $p_i \\ge c_i$（真实效用非负），未中标工人效用为 0。\n"
            f"- **DSIC 真实性审计**：固定其余投标人如实报价（$b_j = c_j$），对每个投标人扫描单边报价偏离 $b'_i = m \\cdot c_i$（偏离倍数 `{contracts['deviation_multipliers']}`），计算操纵遗憾度 $\\text{{regret}}_i = \\max(0, \\max_m u_i(b'_i; c_i) - u_i(c_i; c_i))$。\n"
            f"- 当 `maxTruthfulnessRegret <= {contracts['regret_tolerance']}` 时判定满足 DSIC：`StackelbergIncentive` 与 `PrivacyTruthfulAuction` 遗憾度近似为 0，而 `FirstPriceBaseline` 会出现明显的压价操纵正遗憾。",
        ),
        (
            "en",
            "What are the three operating modes of `StackelbergIncentiveMechanism` and how is `trueCost` kept isolated?",
            "`StackelbergIncentiveMechanism` supports three modes (`POST /api/v1/auction/stackelberg`):\n"
            "1. `STACKELBERG_POSTED_PRICE`: monotone budget-feasible proportional-share selection + bid-independent leave-one-out Myerson critical unit pricing (IR + budget feasible + DSIC).\n"
            "2. `ONLINE_DYNAMIC_BUDGET`: sequential per-task budget pacing preserving non-negative remaining budget, IR, and per-round DSIC.\n"
            "3. `FIRST_PRICE_BASELINE`: pay-as-bid control baseline (IR when truthful, intentionally violates DSIC under bid shading).\n"
            "**Mechanism-design invariant**: winner selection and payment computation inspect ONLY `reportedBid` and `qualityValue`, never `trueCost` (`trueCost` is used strictly post-settlement for auditing worker utility and IR).",
        ),
        (
            "zh",
            "`StackelbergIncentiveMechanism` 支持哪三种运行模式？它是如何保证机制设计不窥探工人真实成本的？",
            "`StackelbergIncentiveMechanism`（`POST /api/v1/auction/stackelberg`）支持三种模式：\n"
            "1. `STACKELBERG_POSTED_PRICE`：单调预算可行选人与留一法 Myerson 临界挂牌单价（同时满足 IR、预算可行与 DSIC）。\n"
            "2. `ONLINE_DYNAMIC_BUDGET`：面向在线顺序到达任务的动态预算配额调度，保持剩余预算非负及单轮 IR/DSIC。\n"
            "3. `FIRST_PRICE_BASELINE`：按报价支付的一价基线（如实报价满足 IR，但存在压价操纵空间，用作 DSIC 审计对照）。\n"
            "**机制设计不变量**：胜者选择和支付计算严格只读取 `reportedBid` 和 `qualityValue`，绝不读取 `trueCost`；`trueCost` 仅在结算后用于核算工人真实效用和 IR 指标。",
        ),
        (
            "en",
            "Explain the three TRO quality evaluation methods and `QualityFeedbackService` credibility loop in CrowdOS `DataService`.",
            "CrowdOS `DataService` provides three Task Result Quality Optimization (TRO) evaluators (`crowdos data quality` / `POST /api/v1/tasks/{taskId}/evaluate`):\n"
            "1. `truth-discovery`: iterative weighted Conflict Resolution on Heterogeneous Data (CRH)-style truth discovery jointly estimating aggregated truth and worker reliability weights, automatically down-weighting malicious/noisy reporters.\n"
            "2. `majority`: discrete categorical majority voting.\n"
            "3. `outlier-mean`: robust numeric mean after MAD/IQR outlier filtering.\n"
            "`QualityFeedbackService` closes the credibility loop: participants scoring `>= goodQualityThreshold` (default `0.7`) gain credibility, whereas those `< badQualityThreshold` (default `0.4`) are penalized.",
        ),
        (
            "zh",
            "CrowdOS `DataService` 中的三种 TRO 真值质量评估方法和 `QualityFeedbackService` 信誉闭环是如何工作的？",
            "CrowdOS `DataService` 提供三种 TRO（任务结果质量优化）评估器（通过 `crowdos data quality` 或 `POST /api/v1/tasks/{taskId}/evaluate` 调用）：\n"
            "1. `truth-discovery`：迭代加权 CRH 真值发现算法，联合估计聚合真值与工人权重，自动压低恶意或高噪提交者的权重。\n"
            "2. `majority`：面向离散分类任务的多数投票聚合。\n"
            "3. `outlier-mean`：基于 MAD/IQR 剔除离群值后的稳健均值估计。\n"
            "`QualityFeedbackService` 负责质量→信誉闭环：质量分达到 `goodQualityThreshold`（默认 `0.7`）提升信誉，低于 `badQualityThreshold`（默认 `0.4`）则扣减信誉。",
        ),
    ]
    for lang, q, a in theory_pairs:
        items.append(_make_chat_example(cat, lang, q, a, "PrivacyLocationConstraint+IncentiveEvaluator+DataService"))

    # 4. Campus Field Multimodal Deployment & Troubleshooting (M6)
    field_pairs = [
        (
            "en",
            "Why do smartphones fail to access real GPS or camera APIs on `http://192.168.x.x:8080/worker`, and how does CrowdOS 2.0 solve this?",
            "Modern mobile browsers (Android Chrome, iOS Safari, Edge Mobile) enforce **Secure Context** rules: outside `localhost`, plaintext HTTP disables `navigator.geolocation` and restricts camera capture. CrowdOS solves this with 1-click local HTTPS scripts (`start-server-https.cmd` / `start-server-https.sh`), which auto-detect the LAN IPv4 address and use JDK `keytool` to mint a 2048-bit RSA SAN-matched PKCS12 certificate at `crowdos-runtime-data/certs/crowdos-selfsigned.p12` (auto-reissued whenever the LAN IP changes, recorded in `crowdos-selfsigned.san`).",
        ),
        (
            "zh",
            "为什么手机通过明文 `http://192.168.x.x:8080/worker` 打开页面时无法调用真实 GPS 和摄像头？CrowdOS 2.0 如何解决？",
            "现代移动浏览器（Android Chrome、iOS Safari、Edge Mobile）实施安全上下文策略（Secure Context）：在非 `localhost` 的明文 HTTP 页面中会禁用 `navigator.geolocation` 并限制相机权限。CrowdOS 提供一键本地 HTTPS 脚本（`start-server-https.cmd` / `.sh`），自动探测局域网 IPv4 并调用 JDK `keytool` 在 `crowdos-runtime-data/certs/crowdos-selfsigned.p12` 签发带 SAN 扩展的自签名证书（IP 变动时通过 `crowdos-selfsigned.san` 自动重签）。",
        ),
        (
            "en",
            "How does CrowdOS 2.0 handle offline QR onboarding, field photo compression, and continuous GPS trajectories in `/worker`?",
            "- **Offline QR Join**: Pure ES6 `qrcode-svg.js` renders ISO/IEC 18004 SVG QR codes completely offline (zero external CDN/QR API), using `GET /api/v1/system/network-info` to select the active LAN IP and optionally appending `?passcode=<secret>`.\n"
            "- **Rear-Camera Photo Upload**: Client Canvas resizes long edge `<= 800 px` and adaptively compresses JPEG (`0.72 -> 0.55 -> 0.42`, `<= 480 KB`; server enforces `image/jpeg|png|webp` whitelist and `<= 512 KB` on `POST /api/v1/media/upload`), supporting photo-only submissions via `mediaId`.\n"
            "- **Continuous GPS Trajectory**: `navigator.geolocation.watchPosition` streams coordinates (`>= 3s` throttle) to `POST /api/v1/participants/{id}/trajectory` (retaining latest 200 points/worker), with a 1-click `SIMULATED` campus walk fallback when indoors.",
        ),
        (
            "zh",
            "CrowdOS 2.0 外场采集时，离线扫码加入、手机拍照压缩上传与连续 GPS 轨迹上报分别采用什么机制？",
            "- **离线二维码入网**：纯原生 ES6 `qrcode-svg.js` 零外网渲染 ISO/IEC 18004 矢量 SVG 二维码，结合 `GET /api/v1/system/network-info` 自动选取主局域网 IP，并支持勾选附带 `?passcode=` 自动免手输口令。\n"
            "- **后置相机压缩上传**：移动端 Canvas 将长边缩放至 `<= 800 px` 并按 JPEG 质量 `0.72 → 0.55 → 0.42` 自适应压缩至 `<= 480 KB`（服务端 `POST /api/v1/media/upload` 校验 `image/jpeg|png|webp` 白名单及 `<= 512 KB` 上限），支持携带 `mediaId` 进行纯照片任务提交。\n"
            "- **连续 GPS 轨迹**：基于 `watchPosition` 按 ≥3 秒节流上报至 `POST /api/v1/participants/{id}/trajectory`（每人保留最新 200 点），室内无信号时提供一键「模拟校园漫步上报」（`source: \"SIMULATED\"`）兜底。",
        ),
        (
            "en",
            "How does field passcode authentication work in CrowdOS 2.0, and which endpoints remain exempt?",
            "Enable passcode protection via `--passcode <secret>` (or `--crowdos.auth.enabled=true --crowdos.auth.passcode=<secret>`; if passcode is blank while enabled, CrowdOS auto-generates a 6-character uppercase alphanumeric passcode once per startup). `CrowdOSAuthProperties.matches()` validates credentials using constant-time `MessageDigest.isEqual` via either `X-CrowdOS-Passcode` header or `?passcode=` query parameter (for SSE `EventSource` and `<img>`). Exempt without passcode: `GET /api/v1/system/health`, `GET /api/v1/auth/status`, `OPTIONS` preflight, and static assets (`/`, `/worker`, `/css/**`, `/js/**`).",
        ),
        (
            "zh",
            "CrowdOS 2.0 外场访问口令（Passcode）的鉴权机制是什么？哪些接口免口令放行？",
            "通过 `--passcode <口令>`（或 `--crowdos.auth.enabled=true --crowdos.auth.passcode=<口令>`）开启；若仅开启开关而口令留空，启动时会自动生成并缓存一个 6 位大写字母数字随机口令。校验使用常量时间比对 `MessageDigest.isEqual`，支持请求头 `X-CrowdOS-Passcode` 或查询参数 `?passcode=`（便于 SSE 与 `<img>` 鉴权）。免口令放行的接口仅限：`GET /api/v1/system/health`、`GET /api/v1/auth/status`、`OPTIONS` 预检及静态前端资源（`/`、`/worker`、`/css/**`、`/js/**`）。",
        ),
        (
            "en",
            "Phones time out when scanning the CrowdOS QR code on campus Wi-Fi. How should I troubleshoot it?",
            "Two most frequent causes:\n"
            "1. **Host firewall blocking TCP 8443/8080**: allow inbound TCP 8443 & 8080 (Windows `New-NetFirewallRule` and ensure network profile is Private; Linux `ufw allow 8443/tcp` or `firewall-cmd`).\n"
            "2. **Campus Wi-Fi AP Client Isolation**: university Wi-Fi often blocks device-to-device LAN traffic. Switch the laptop and all collector phones to a single **Personal Hotspot** (spare phone or 4G/5G portable router), and verify in `QR Join` that the selected IP is the physical Wi-Fi adapter rather than a WSL/Docker/VPN virtual NIC.",
        ),
        (
            "zh",
            "校园 Wi-Fi 下手机扫码打开 CrowdOS 页面一直转圈超时，应该如何排查解决？",
            "最常见的两个原因及排查步骤：\n"
            "1. **主机防火墙拦截 `8443`/`8080` 端口**：在 Windows（管理员 PowerShell `New-NetFirewallRule` 并将 Wi-Fi 设为专用网络）或 Linux（`ufw allow 8443/tcp` / `firewall-cmd`）放行入站 TCP `8443` 与 `8080`。\n"
            "2. **校园网开启了 AP 终端隔离（Client Isolation）**：导致同网段设备无法直连。最佳实践是用一台备用手机或便携路由器开启**个人热点**让主机和全部采集手机接入同一局域网，并在「扫码加入」弹窗确认选中的是物理 Wi-Fi 网卡 IP 而非 WSL/Docker/VPN 虚拟地址。",
        ),
        (
            "en",
            "How do I troubleshoot HTTP 400 on `/api/v1/media/upload`, HTTP 401 on `/api/v1/**`, or missing `keytool` when launching `start-server-https`?",
            "- **HTTP 400 on `/api/v1/media/upload`**: MIME type not in `image/jpeg|png|webp` or decoded payload exceeds `512 KB`. Always upload via `/worker`'s built-in camera input (which runs client Canvas compression <= 480 KB).\n"
            "- **HTTP 401 Unauthorized**: field passcode auth is enabled (`crowdos.auth.enabled=true`) but `X-CrowdOS-Passcode` header or `?passcode=` query param is missing or incorrect.\n"
            "- **Missing `keytool`**: only a JRE is installed or `JAVA_HOME` is unset. Install a full **JDK 8+** (e.g., Eclipse Temurin 8) and add `$JAVA_HOME/bin` to `PATH`.",
        ),
        (
            "zh",
            "外场部署中遇到照片上传报 HTTP 400、接口报 HTTP 401 或启动脚本提示找不到 `keytool` 时如何排查？",
            "- **拍照上传 HTTP 400**：文件 MIME 不在 `image/jpeg|png|webp` 白名单或解码体积超过 `512 KB`；请使用 `/worker` 内置拍照框（自动 Canvas 压缩至 `<= 480 KB`）。\n"
            "- **接口返回 HTTP 401 Unauthorized**：服务端已开启口令保护，但未携带或填错了 `X-CrowdOS-Passcode` 请求头（SSE/图片链接需附带 `?passcode=`）。\n"
            "- **提示未找到 `keytool`**：当前环境仅安装了纯 JRE 或 `JAVA_HOME` 未指向完整 JDK 8+；请安装完整 JDK 8+ 并将 `bin` 目录加入 `PATH`。",
        ),
    ]
    for lang, q, a in field_pairs:
        items.append(_make_chat_example(cat, lang, q, a, "FIELD_DEPLOY_GUIDE.md"))

    return items


# ---------------------------------------------------------------------------
# Main Distillation Orchestrator
# ---------------------------------------------------------------------------

def distill_repository(repo_root: Path, out_dir: Path) -> Dict[str, Any]:
    """Parse real CrowdOS 2.0 sources under ``repo_root`` and emit SFT + RAG JSONL files."""
    repo_root = Path(repo_root).resolve()
    out_dir = Path(out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    pom_info = parse_pom_modules(repo_root)
    algorithms = parse_algorithms(repo_root)
    paper_refs = parse_paper_references(repo_root)
    mcp_info = parse_mcp_tools(repo_root)
    web_agent_info = parse_web_agent_tools(repo_root)
    cli_info = parse_cli_commands(repo_root)
    rest_info = parse_rest_endpoints(repo_root)
    props_info = parse_properties(repo_root)
    contracts = parse_kernel_and_privacy_contracts(repo_root)
    paper_repro_info = parse_paper_repro_runner(repo_root)

    # Build RAG corpus (crowdos_docs + crowdos_code)
    rag_docs = build_crowdos_rag_corpus(
        repo_root=repo_root,
        pom_info=pom_info,
        algorithms=algorithms,
        mcp_info=mcp_info,
        web_agent_info=web_agent_info,
        cli_info=cli_info,
        rest_info=rest_info,
        props_info=props_info,
        contracts=contracts,
        paper_repro_info=paper_repro_info,
    )

    # Generate all 5 SFT categories + rich grounded expansions (~950-1,150 unique bilingual examples)
    raw_sft: List[Dict[str, Any]] = []
    raw_sft.extend(_gen_framework_cli_rest_qa(pom_info, cli_info, rest_info, props_info))
    raw_sft.extend(_gen_algorithm_and_citation_qa(algorithms))
    raw_sft.extend(_gen_tool_calling_qa(mcp_info, web_agent_info))
    raw_sft.extend(_gen_spi_kernel_qa(contracts))
    raw_sft.extend(_gen_research_privacy_incentive_field_qa(mcp_info, contracts))
    raw_sft.extend(_gen_additional_grounded_qa(algorithms, mcp_info, rest_info, web_agent_info, paper_repro_info))
    raw_sft.extend(_gen_rich_expansion_qa(algorithms, mcp_info))
    raw_sft.extend(_gen_doc_section_qa(rag_docs))

    # Deterministic deduplication by normalized user prompt
    dedup_sft: List[Dict[str, Any]] = []
    seen_prompts = set()
    for ex in raw_sft:
        user_msg = next((m["content"] for m in ex["messages"] if m["role"] == "user"), "")
        norm = _normalize_prompt_key(user_msg)
        if not norm or norm in seen_prompts:
            continue
        seen_prompts.add(norm)
        dedup_sft.append(ex)

    sft_path = out_dir / "crowdos_qa_sft.jsonl"
    rag_path = out_dir / "crowdos_docs_rag.jsonl"
    stats_path = out_dir / "distill_stats.json"

    with sft_path.open("w", encoding="utf-8", newline="\n") as fh:
        for row in dedup_sft:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")

    with rag_path.open("w", encoding="utf-8", newline="\n") as fh:
        for doc in rag_docs:
            fh.write(json.dumps(doc, ensure_ascii=False) + "\n")

    cat_counts: Dict[str, int] = {}
    lang_counts: Dict[str, int] = {}
    for row in dedup_sft:
        cat_counts[row["category"]] = cat_counts.get(row["category"], 0) + 1
        lang_counts[row["language"]] = lang_counts.get(row["language"], 0) + 1

    rag_source_counts: Dict[str, int] = {}
    for doc in rag_docs:
        st = doc["source_type"]
        rag_source_counts[st] = rag_source_counts.get(st, 0) + 1

    stats = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "crowdos_version": pom_info["version"],
        "java_version": pom_info["java_version"],
        "reactor_modules": pom_info["total_reactor_modules"],
        "algorithms_total": len(algorithms),
        "verified_paper_references": len(paper_refs),
        "builtin_algorithms": sum(1 for a in algorithms if a["origin"] == "builtin_kernel"),
        "m5_spi_extensions": sum(1 for a in algorithms if a["origin"] == "spi_extension"),
        "mcp_tools_parsed": len(mcp_info.get("tools", [])),
        "web_agent_tools_parsed": len(web_agent_info.get("tools", [])),
        "paper_repro_runner_parsed": bool(paper_repro_info.get("present")),
        "rest_endpoints_parsed": len(rest_info.get("endpoints", [])),
        "cli_usages_parsed": len(cli_info.get("usages", [])),
        "sft_examples_total": len(dedup_sft),
        "sft_by_category": cat_counts,
        "sft_by_language": lang_counts,
        "rag_docs_total": len(rag_docs),
        "rag_by_source_type": rag_source_counts,
        "outputs": {
            "sft_file": sft_path.name,
            "rag_file": rag_path.name,
        },
    }
    stats_path.write_text(json.dumps(stats, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return stats


def _gen_additional_grounded_qa(
    algorithms: List[Dict[str, Any]],
    mcp_info: Dict[str, Any],
    rest_info: Dict[str, Any],
    web_agent_info: Dict[str, Any],
    paper_repro_info: Optional[Dict[str, Any]] = None,
) -> List[Dict[str, Any]]:
    """Generate rich cross-cutting bilingual QA pairs (metrics, presets, curl recipes, web tools, constraints)."""
    items: List[Dict[str, Any]] = []

    # 1. All 16 Benchmark Metrics (parsed from McpToolExecutor.java METRIC_ENUM)
    metric_details = {
        "assignmentRate": ("Fraction of tasks assigned to at least one eligible worker.", "至少成功分配给一名合格工人的任务比例。"),
        "completionRate": ("Fraction of tasks successfully completed after optional worker reliability dropout simulation.", "在考虑工人履约可靠度爽约后的实际任务完成率。"),
        "totalTravelDistance": ("Sum of true Euclidean travel distances (`Coordinate.distanceTo()`) across all assigned worker-task pairs.", "所有已分配工人-任务对的真实欧氏移动总距离（基于 `Coordinate.distanceTo()`）。"),
        "avgTravelDistance": ("Mean travel distance per assigned task.", "平均每个已分配任务的移动距离。"),
        "totalCost": ("Total worker bid / auction payment cost incurred across assigned tasks.", "分配任务产生的总报价或拍卖支付成本。"),
        "runtimeMillis": ("Wall-clock scheduling execution time in milliseconds.", "算法调度求解墙钟耗时（毫秒）。"),
        "workloadStdDev": ("Standard deviation of task counts assigned per worker (lower = fairer).", "每名工人获派任务数的标准差（越低越均衡）。"),
        "workloadGini": ("Gini inequality coefficient of worker task load in [0, 1] (0 = perfectly balanced).", "工人任务负载的基尼系数（[0, 1]，越接近 0 越公平）。"),
        "truthMae": ("Mean Absolute Error between TRO-estimated truth and ground truth under `--noise`.", "开启 `--noise` 恶意/噪声注入后，TRO 聚合真值与真实值之间的平均绝对误差（MAE）。"),
        "meanPerturbationDistance": ("Empirical mean spatial displacement caused by Geo-DP planar Laplace location perturbation.", "Geo-DP 平面 Laplace 位置扰动产生的实测平均空间偏移距离。"),
        "totalEnergyConsumed": ("Cumulative battery/energy consumed by heterogeneous `HUMAN`/`UAV`/`VEHICLE` nodes.", "人-机-物异构节点累计消耗的电量/能量总量。"),
        "avgWorkerUtility": ("Mean worker utility `payment - trueCost` across participating bidders.", "参与激励拍卖工人的平均净效用（`payment - trueCost`）。"),
        "platformUtility": ("Aggregate platform valuation of completed sensing quality minus total payments.", "平台获得的总感知质量估值减去总激励支付后的净效用。"),
        "budgetUtilization": ("Ratio of total incentive payments spent to the platform budget cap.", "实际激励支出占平台预算上限的比例。"),
        "irSatisfactionRate": ("Fraction of bidders satisfying Individual Rationality (`payment >= trueCost` for winners, `0` for losers).", "满足个体理性（中标者支付不低于真实成本、未中标者效用为 0）的参与者比例。"),
        "maxTruthfulnessRegret": ("Maximum unilateral bid-deviation utility gain across probed multipliers (`<= 1e-6` indicates empirical DSIC).", "单边报价偏离扫描下的最大操纵效用增益（`<= 1e-6` 表明满足经验 DSIC 真实性）。"),
    }
    metrics_list = mcp_info.get("enums", {}).get("METRIC_ENUM", list(metric_details.keys()))
    for m_key in metrics_list:
        if m_key not in metric_details:
            continue
        desc_en, desc_zh = metric_details[m_key]
        items.append(
            _make_chat_example(
                "research_privacy_incentives_field",
                "en",
                f"What does the CrowdOS benchmark metric `{m_key}` measure, and how can I plot it in SVG?",
                f"`{m_key}` measures: {desc_en} Pass `--metric {m_key} --format svg` in `crowdos sim benchmark` or `crowdos sim sweep` (or `\"metric\": \"{m_key}\"` in MCP tools) to export an Okabe-Ito colorblind-safe SVG chart.",
                "McpToolExecutor.java",
            )
        )
        items.append(
            _make_chat_example(
                "research_privacy_incentives_field",
                "zh",
                f"CrowdOS 评测指标 `{m_key}` 代表什么含义？如何导出该指标的 SVG 论文图？",
                f"`{m_key}` 的含义：{desc_zh} 在 `crowdos sim benchmark` 或 `crowdos sim sweep` 中传入 `--metric {m_key} --format svg`（或在 MCP 工具中设置 `\"metric\": \"{m_key}\"`）即可导出 Okabe-Ito 色盲友好 SVG 矢量图。",
                "McpToolExecutor.java",
            )
        )

    # 2. Per-tool Web AI Agent (CrowdBot) JSON call examples (12 tools)
    web_samples: Dict[str, Dict[str, Any]] = {
        "get_live_snapshot": {},
        "load_preset": {"preset": "CAMPUS_MCS", "seed": 42, "tasks": 15, "participants": 20, "clearExisting": True},
        "create_task": {
            "title": "长安校区图书馆积水拍照采集",
            "description": "在西北工业大学长安校区图书馆门口拍摄雨后路面照片并上报",
            "landmark": "长安校区图书馆",
            "coordinateMode": "GEO",
            "geofenceMeters": 250.0,
            "taskType": "CATEGORICAL",
            "verificationMode": "MANUAL_REVIEW",
            "openForClaim": True,
            "requireWatermark": True,
            "requiredSkills": ["photo", "gps"],
            "rewardPool": 80.0,
            "minSubmissions": 1,
        },
        "check_available_workers": {
            "landmark": "长安校区图书馆",
            "geofenceMeters": 250.0,
            "requiredSkills": ["photo"],
            "includeVirtual": True,
        },
        "spawn_workers": {"count": 6, "nodeType": "MIXED", "maliciousRatio": 0.15, "minReliability": 0.6, "maxReliability": 0.95, "seed": 42},
        "select_algorithm": {"algorithm": "RobustTA"},
        "dispatch_tasks": {"algorithm": "STCorrelatedMTA", "privacyEpsilon": 1.0},
        "hybrid_step": {"steps": 2, "seed": 42, "autoDispatch": True, "autoEvaluate": True, "evaluationMethod": "truth-discovery"},
        "configure_privacy": {"enabled": True, "epsilon": 0.8, "seed": 42},
        "evaluate_incentives": {"budgetLimit": 80.0, "useCurrentParticipants": True, "seed": 42},
        "run_benchmark": {"algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA", "CCS_TA", "iCrowd"], "preset": "ROBUST_STRESS", "seed": 42, "seedCount": 3, "enableReliability": True, "enableNoise": False},
        "analyze_experiment": {"sourceType": "LIVE_SNAPSHOT", "language": "zh", "focusMetric": "completionRate"},
    }
    for wt in web_agent_info.get("tools", []):
        wname = wt["name"]
        sample_args = web_samples.get(wname, {})
        payload_json = json.dumps({"name": wname, "arguments": sample_args}, ensure_ascii=False, indent=2)
        items.append(
            _make_chat_example(
                "tool_calling",
                "en",
                f"Show a valid Web AI Agent JSON tool call for `{wname}` in CrowdOS 2.0 and note whether it mutates live canvas state.",
                f"Web Agent tool `{wname}` (`mutating={wt['mutating']}`): {wt['description']}\n```json\n{payload_json}\n```",
                "AgentChatServiceImpl.java",
            )
        )
        items.append(
            _make_chat_example(
                "tool_calling",
                "zh",
                f"请给出 CrowdOS Web AI Agent 工具 `{wname}` 的合法 JSON 调用示例，并说明它是否会触发实时画布刷新。",
                f"Web Agent 工具 `{wname}`（是否变更画布状态：`{wt['mutating']}`）：{wt['description']}\n```json\n{payload_json}\n```",
                "AgentChatServiceImpl.java",
            )
        )

    # 3. Practical REST curl recipes (CN + EN)
    curl_recipes = [
        (
            "Switch active algorithm to `HeteroCollab` via REST",
            "通过 REST 接口将运行中服务的当前算法切换为 `HeteroCollab`",
            'curl -X PUT http://127.0.0.1:8080/api/v1/algorithms/active -H "Content-Type: application/json" -d \'{"algorithm":"HeteroCollab"}\'',
        ),
        (
            "Enable Geo-DP with epsilon=0.5 via REST",
            "通过 REST 接口开启 Geo-DP 位置隐私保护并将 ε 设为 0.5",
            'curl -X PUT http://127.0.0.1:8080/api/v1/privacy/config -H "Content-Type: application/json" -d \'{"enabled":true,"epsilon":0.5,"seed":42}\'',
        ),
        (
            "Run game-theoretic IR/DSIC incentive audit via REST",
            "通过 REST 接口执行 Stackelberg / PrivacyTruthfulAuction / FirstPriceBaseline 博弈激励审计",
            'curl -X POST http://127.0.0.1:8080/api/v1/incentives/evaluate -H "Content-Type: application/json" -d \'{"budgetLimit":60.0,"useCurrentParticipants":true,"seed":42}\'',
        ),
        (
            "Recharge a low-battery UAV participant `uav-1` to 100% via REST",
            "通过 REST 接口为低电量无人机参与者 `uav-1` 一键充电至 100%",
            'curl -X POST http://127.0.0.1:8080/api/v1/participants/uav-1/recharge -H "Content-Type: application/json" -d \'{"targetBattery":100.0}\'',
        ),
        (
            "Check LAN IPv4 addresses and recommended HTTPS worker URL via REST",
            "通过 REST 接口查询服务端可用局域网 IP 与推荐移动端接入地址",
            "curl -s http://127.0.0.1:8080/api/v1/system/network-info",
        ),
        (
            "Trigger grounded Chinese paper conclusion analysis on current live snapshot via REST",
            "通过 REST 接口调用论文结论分析器对当前实景快照生成中文分析与 LaTeX 讨论段",
            'curl -X POST http://127.0.0.1:8080/api/v1/agent/analyze-experiment -H "Content-Type: application/json" -d \'{"sourceType":"LIVE_SNAPSHOT","language":"zh"}\'',
        ),
        (
            "Submit a passcode-authenticated request to fetch all participant trajectories",
            "在开启外场口令保护时通过请求头查询全部参与者的移动轨迹",
            'curl -s -H "X-CrowdOS-Passcode: NWPU2026" https://127.0.0.1:8443/api/v1/trajectories',
        ),
        (
            "Run a multi-seed parameter sweep on `PRIVACY_EPSILON` via REST",
            "通过 REST 接口执行 `PRIVACY_EPSILON` 多种子参数敏感性扫描",
            'curl -X POST http://127.0.0.1:8080/api/v1/experiments/sweep -H "Content-Type: application/json" -d \'{"parameter":"PRIVACY_EPSILON","values":[0.2,0.5,1.0,2.0],"algorithms":["T_Most","PrivacyTruthfulAuction"],"basePreset":"CAMPUS_MCS","seedsPerPoint":3}\'',
        ),
        (
            "Import built-in `geolife_sample` dataset and load it onto the live canvas via REST",
            "通过 REST 接口导入内置 `geolife_sample` 样本并直接加载到实时地图画布",
            'curl -X POST http://127.0.0.1:8080/api/v1/datasets/import -H "Content-Type: application/json" -d \'{"sampleId":"geolife_sample","loadToCanvas":true}\'',
        ),
        (
            "Run a stateless Stackelberg settlement via ALGO AaaS REST endpoint",
            "通过 ALGO AaaS 无状态接口执行 Stackelberg 激励结算",
            'curl -X POST http://127.0.0.1:8080/api/v1/auction/stackelberg -H "Content-Type: application/json" -d \'{"mode":"STACKELBERG_POSTED_PRICE","budget":50.0,"auditTruthfulness":true,"bidders":[{"bidderId":"w1","trueCost":10,"reportedBid":10,"qualityValue":25},{"bidderId":"w2","trueCost":15,"reportedBid":15,"qualityValue":28}]}\'',
        ),
    ]
    for task_en, task_zh, curl_cmd in curl_recipes:
        items.append(
            _make_chat_example(
                "framework_cli_rest",
                "en",
                f"Give the exact `curl` command to {task_en} in CrowdOS 2.0.",
                f"```bash\n{curl_cmd}\n```",
                "OpenApiSpecBuilder.java",
            )
        )
        items.append(
            _make_chat_example(
                "framework_cli_rest",
                "zh",
                f"如何用 `curl` 命令{task_zh}？",
                f"```bash\n{curl_cmd}\n```",
                "OpenApiSpecBuilder.java",
            )
        )

    # 4. Algorithm-by-constraint lookup QAs
    constraint_map = [
        ("DependenceConstraint", ["CompactDAG"], "task-graph precedence / DAG workflows", "任务间前置依赖 / DAG 工作流"),
        ("SkillSetConstraint", ["OnlineMultiSkill", "STCorrelatedMTA", "HeteroCollab"], "multi-skill heterogeneous sensing & collaborative team formation", "多技能异构感知与协作团队组建"),
        ("ReliabilityThresholdConstraint", ["RobustTA", "STCorrelatedMTA", "TaskMe", "PrivacyTruthfulAuction", "StackelbergIncentive"], "uncertain worker reliability & joint completion probability guarantees", "工人履约可靠度与联合成功概率保障"),
        ("PrivacyLocationConstraint", ["PrivacyTruthfulAuction", "StackelbergIncentive"], "planar Laplace Geo-Indistinguishability location privacy", "平面 Laplace 地理差分隐私位置保护"),
        ("HeterogeneousNodeConstraint", ["HeteroCollab"], "Human-UAV-Vehicle node type, battery, range, speed, and payload compliance", "人-无人机-车载异构节点类型、电量、续航、速度与载重约束"),
        ("BudgetConstraint", ["STCorrelatedMTA", "CompactDAG", "OnlineMultiSkill", "RobustTA", "TaskMe", "PrivacyTruthfulAuction", "StackelbergIncentive", "HeteroCollab"], "task budget caps and cost-effective recruitment", "任务预算上限与成本效益招募"),
    ]
    for c_name, algos, domain_en, domain_zh in constraint_map:
        algo_tags = ", ".join(f"`{x}`" for x in algos)
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "en",
                f"Which CrowdOS 2.0 algorithms handle `{c_name}` ({domain_en})?",
                f"For `{c_name}` ({domain_en}), CrowdOS 2.0 provides: {algo_tags}. Always ensure participants expose the matching `@ability` `Condition` so `AbstractTask.canAssignTo(participant)` succeeds.",
                "ALGO+kernel",
            )
        )
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "zh",
                f"CrowdOS 2.0 中哪些算法支持 `{c_name}`（{domain_zh}）？",
                f"针对 `{c_name}`（{domain_zh}），CrowdOS 2.0 支持的算法包括：{algo_tags}。同时请确保参与者类通过 `@ability` 暴露了对应的 `Condition` 字段，以便通过 `AbstractTask.canAssignTo` 双重校验。",
                "ALGO+kernel",
            )
        )

    # 5. Kernel SPI, plugin installation & MCP client config QAs
    extra_pairs = [
        (
            "framework_cli_rest",
            "en",
            "How do I configure `crowdos-mcp` in Claude Code, Cursor, or Antigravity?",
            "Build the CLI Fat JAR (`mvn -B package -pl crowdos-cli -am`), then either run `./crowdos-plugin/scripts/install-local.sh` (or `install-local.ps1` on Windows) for Antigravity, or add to `mcpServers`:\n"
            "```json\n"
            "{\n"
            "  \"mcpServers\": {\n"
            "    \"crowdos-mcp\": {\n"
            "      \"command\": \"java\",\n"
            "      \"args\": [\"-jar\", \"<ABS_PATH_TO>/crowdos-cli-1.0.4.jar\", \"mcp\"],\n"
            "      \"env\": {\n"
            "        \"CROWDOS_SERVER_URL\": \"http://127.0.0.1:8080\",\n"
            "        \"CROWDOS_SERVER_PASSCODE\": \"\"\n"
            "      }\n"
            "    }\n"
            "  }\n"
            "}\n"
            "```",
        ),
        (
            "framework_cli_rest",
            "zh",
            "如何在 Antigravity、Claude Code 或 Cursor 中接入 `crowdos-mcp`？",
            "先构建 CLI Fat JAR（`mvn -B package -pl crowdos-cli -am`）：\n"
            "- Antigravity 可直接运行一键脚本 `./crowdos-plugin/scripts/install-local.sh`（Windows 运行 `install-local.ps1`）；\n"
            "- Claude Code / Cursor 在 `mcpServers` 中配置：\n"
            "```json\n"
            "{\n"
            "  \"mcpServers\": {\n"
            "    \"crowdos-mcp\": {\n"
            "      \"command\": \"java\",\n"
            "      \"args\": [\"-jar\", \"<ABS_PATH_TO>/crowdos-cli-1.0.4.jar\", \"mcp\"],\n"
            "      \"env\": {\n"
            "        \"CROWDOS_SERVER_URL\": \"http://127.0.0.1:8080\",\n"
            "        \"CROWDOS_SERVER_PASSCODE\": \"\"\n"
            "      }\n"
            "    }\n"
            "  }\n"
            "}\n"
            "```",
        ),
        (
            "tool_calling",
            "en",
            "What happens if `crowdos_analyze_experiment` is called when `crowdos-server` is offline?",
            "If `crowdos-server` is unreachable and a non-empty `payload` object is supplied to `crowdos_analyze_experiment`, `McpToolExecutor` catches `ServerUnreachableException` and falls back to `LocalExperimentAnalyzer`, deterministically generating `executiveSummary`, `keyFindings`, `groundedMetrics`, `markdownReport`, `latexDiscussionSnippet`, and strictly verified `@PaperReference` `citedPapers` offline with zero fabricated citations.",
        ),
        (
            "tool_calling",
            "zh",
            "如果 `crowdos-server` 处于离线状态，调用 `crowdos_analyze_experiment` 会怎样？",
            "当服务端不可达且请求提供了非空 `payload` 对象时，`McpToolExecutor` 会捕获 `ServerUnreachableException` 并自动回退到本地确定性统计引擎 `LocalExperimentAnalyzer`，在离线状态下依然生成严格落地的 `executiveSummary`、`keyFindings`、`markdownReport`、`latexDiscussionSnippet` 及仅含已核验 `@PaperReference` 的 `citedPapers`（零虚构引用）。",
        ),
        (
            "spi_kernel_dev",
            "en",
            "How does `CrowdKernel` expose protected system resources like `ParticipantPool` inside a custom `AlgoFactory`?",
            "Inside `AlgoFactory` / `AlgoFactoryAdapter`, access `resourceCollection.getResourceHandler(ParticipantPool.class).getResourceView()` (or `TaskPool.class`). This view-handler pattern (`SystemResourceCollection` / `SystemResourceHandler<T>`) decouples scheduling algorithms from kernel internal mutation mechanics.",
        ),
        (
            "spi_kernel_dev",
            "zh",
            "在自定义 `AlgoFactory` 中如何安全获取 `ParticipantPool` 等受保护的内核系统资源？",
            "通过 `resourceCollection.getResourceHandler(ParticipantPool.class).getResourceView()`（或 `TaskPool.class`）获取只读/受控资源视图。CrowdOS 内核利用 `SystemResourceCollection` 与 `SystemResourceHandler<T>` 将调度算法与底层系统资源状态彻底解耦。",
        ),
        (
            "spi_kernel_dev",
            "en",
            "Why should you use `mvn -B test` and `mvn -B clean package` after editing a CrowdOS module?",
            "`mvn -B test` executes all JUnit 5 unit tests in non-interactive batch mode across the 8-module Maven reactor, while `mvn -B clean package` additionally verifies Fat JAR packaging (`crowdos-cli-1.0.4.jar`, `crowdos-server-1.0.4.jar`), SPI `META-INF/services` merging, and matches the GitHub Actions CI gate.",
        ),
        (
            "spi_kernel_dev",
            "zh",
            "修改 CrowdOS 模块代码后为什么建议依次执行 `mvn -B test` 和 `mvn -B clean package`？",
            "`mvn -B test` 在非交互批处理模式下运行全 8 模块的 JUnit 5 单元测试，而 `mvn -B clean package` 进一步校验双可执行 Fat JAR 打包与 SPI `META-INF/services` 合并，与 GitHub Actions CI 门禁保持完全一致。",
        ),
    ]
    for cat_name, lang, q, a in extra_pairs:
        items.append(_make_chat_example(cat_name, lang, q, a, "crowdos_plugin+kernel"))

    # 5b. PaperReproRunner one-click publication reproducibility QA
    if paper_repro_info and paper_repro_info.get("present"):
        sc_list = ", ".join(f"`{s}`" for s in paper_repro_info["default_scenarios"])
        items.append(
            _make_chat_example(
                "research_privacy_incentives_field",
                "en",
                "How do I run the CrowdOS one-click paper reproducibility suite (`PaperReproRunner`) and what publication artifacts does it produce?",
                f"Run `./scripts/paper/run_paper_experiments.sh` (Linux/macOS) or `powershell -ExecutionPolicy Bypass -File .\\scripts\\paper\\run_paper_experiments.ps1` (Windows), which invokes `cn.crowdos.simsys.experiment.PaperReproRunner` in pure Java.\n"
                f"- **Auto-discovered algorithms**: all {len(algorithms)} registered algorithms (5 built-in baselines + {sum(1 for a in algorithms if a['has_paper_reference'])} verified `@PaperReference` SPI algorithms incl. `CCS_TA` and `iCrowd` + 2 non-paper SPI extensions).\n"
                f"- **Default 6 scenarios** (`--seed {paper_repro_info['default_base_seed']} --seeds {paper_repro_info['default_seed_count']}`): {sc_list}.\n"
                "- **Artifacts**: `tables/<scenario>.tex` (IEEE `booktabs`), `figures/<scenario>_completionRate.svg` & `_avgTravelDistance.svg` (Okabe-Ito vector charts), `references.bib` (strictly verified runtime `@PaperReference`), `statistical_significance.{md,json}` (paired two-sided Student's t-test, Wilcoxon signed-rank, Cohen's d, 95% CI vs `T_Most`), `SUMMARY.md`, and `MANIFEST_SHA256.txt`.",
                paper_repro_info["source_file"],
            )
        )
        items.append(
            _make_chat_example(
                "research_privacy_incentives_field",
                "zh",
                "如何使用 CrowdOS 的一键论文复现套件（`PaperReproRunner`）？它会生成哪些出版级产物和统计显著性检验？",
                f"执行 `./scripts/paper/run_paper_experiments.sh`（Linux/macOS）或 `powershell -ExecutionPolicy Bypass -File .\\scripts\\paper\\run_paper_experiments.ps1`（Windows），底层纯 Java 调用 `cn.crowdos.simsys.experiment.PaperReproRunner`。\n"
                f"- **自动发现算法**：全部 {len(algorithms)} 项注册算法（5 内置基线 + {sum(1 for a in algorithms if a['has_paper_reference'])} 项已核验 `@PaperReference` 论文算法含 `CCS_TA`、`iCrowd` + 2 项非论文 SPI 扩展）。\n"
                f"- **默认 6 大场景**（`--seed {paper_repro_info['default_base_seed']} --seeds {paper_repro_info['default_seed_count']}`）：{sc_list}。\n"
                "- **输出产物**：`tables/<scenario>.tex`（IEEE `booktabs` 三线表）、`figures/<scenario>_completionRate.svg` 与 `_avgTravelDistance.svg`（Okabe-Ito 矢量图）、`references.bib`（运行时核验 `@PaperReference` 引用）、`statistical_significance.{md,json}`（相对 `T_Most` 基线的配对双尾 t 检验、Wilcoxon 符号秩检验、Cohen's d 与 95% 置信区间）、`SUMMARY.md` 及 `MANIFEST_SHA256.txt`。",
                paper_repro_info["source_file"],
            )
        )

    # 6. Additional scenario-level bilingual paraphrases to ensure strong coverage across all 15 algorithms & 11 MCP tools
    verified_paper_names = [a["name"] for a in algorithms if a["has_paper_reference"]]
    verified_paper_count = len(verified_paper_names)
    verified_paper_en = ", ".join(f"`{n}`" for n in verified_paper_names)
    verified_paper_zh = "、".join(f"`{n}`" for n in verified_paper_names)
    for a in algorithms:
        name = a["name"]
        if a["has_paper_reference"]:
            p = a["paper"]
            items.append(
                _make_chat_example(
                    "algorithms_and_citations",
                    "en",
                    f"Who are the authors and what is the venue/year of the CrowdOS algorithm `{name}`?",
                    f"`{name}` is backed by a verified `@PaperReference`: **{p['authors']}**, *\"{p['title']}\"*, published in **{p['venue']} ({p['year']})**.",
                    a["source_file"],
                )
            )
            items.append(
                _make_chat_example(
                    "algorithms_and_citations",
                    "zh",
                    f"CrowdOS 算法 `{name}` 的论文作者、发表期刊/会议和年份分别是什么？",
                    f"`{name}` 带有已核验的 `@PaperReference` 论文出处：作者 **{p['authors']}**，标题《{p['title']}》，发表于 **{p['venue']}（{p['year']}）**。",
                    a["source_file"],
                )
            )
        else:
            kind_en = "built-in kernel baseline" if a["origin"] == "builtin_kernel" else "CrowdOS SPI extension"
            kind_zh = "内置内核基线" if a["origin"] == "builtin_kernel" else "CrowdOS 非论文 SPI 扩展"
            items.append(
                _make_chat_example(
                    "algorithms_and_citations",
                    "en",
                    f"Is `{name}` one of the {verified_paper_count} `@PaperReference` paper-backed algorithms in CrowdOS?",
                    f"No. `{name}` is a **{kind_en}** without a `@PaperReference` annotation. The {verified_paper_count} verified `@PaperReference` algorithms in CrowdOS are {verified_paper_en}.",
                    "anti_hallucination",
                )
            )
            items.append(
                _make_chat_example(
                    "algorithms_and_citations",
                    "zh",
                    f"`{name}` 属于 CrowdOS 中那 {verified_paper_count} 项带 `@PaperReference` 的论文算法吗？",
                    f"不属于。`{name}` 是 CrowdOS 的**{kind_zh}**，不带 `@PaperReference` 注解。{verified_paper_count} 项已核验 `@PaperReference` 论文算法是：{verified_paper_zh}。",
                    "anti_hallucination",
                )
            )

    return items


def _gen_rich_expansion_qa(
    algorithms: List[Dict[str, Any]],
    mcp_info: Dict[str, Any],
) -> List[Dict[str, Any]]:
    """Generate ~340 additional high-precision bilingual QA pairs grounded in live CrowdOS 2.0 specs."""
    items: List[Dict[str, Any]] = []

    # 1. Per-algorithm activation & benchmark recipes (all 15 algorithms x 4 = 60)
    algo_preset_hint = {
        "STCorrelatedMTA": "CLUSTERED_HOTSPOTS",
        "CompactDAG": "DAG_WORKFLOW",
        "OnlineMultiSkill": "MULTI_SKILL",
        "RobustTA": "ROBUST_STRESS",
        "TaskMe": "CAMPUS_MCS",
        "PrivacyTruthfulAuction": "CAMPUS_MCS",
        "CCS_TA": "CLUSTERED_HOTSPOTS",
        "iCrowd": "CAMPUS_MCS",
        "HeteroCollab": "HETERO_COLLAB",
        "StackelbergIncentive": "CAMPUS_MCS",
        "DefaultAlgo": "CAMPUS_MCS",
        "PTMost": "CAMPUS_MCS",
        "T_Most": "CAMPUS_MCS",
        "T_Random": "CAMPUS_MCS",
        "GGA_I": "CLUSTERED_HOTSPOTS",
    }
    for a in algorithms:
        name = a["name"]
        preset = algo_preset_hint.get(name, "CAMPUS_MCS")
        rel_flag = " --reliability" if name == "RobustTA" else ""
        baselines = "T_Most,T_Random" if name not in ("T_Most", "T_Random") else "DefaultAlgo,PTMost,GGA_I"
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "en",
                f"How do I select and run `{name}` in CrowdOS 2.0 via Java SDK, REST API, and CLI?",
                f"Three equivalent ways to invoke `{name}` in CrowdOS 2.0:\n"
                f"1. **Java Kernel**: `kernel.algoSelect(\"{name}\");`\n"
                f"2. **Live REST API**: `curl -X PUT http://127.0.0.1:8080/api/v1/algorithms/active -H \"Content-Type: application/json\" -d '{{\"algorithm\":\"{name}\"}}'`\n"
                f"3. **CLI**: `crowdos task assign --algo {name} --scenario scenario.json` or on a running server `crowdos live action --action select_algorithm --params '{{\"algorithm\":\"{name}\"}}'`.",
                a["source_file"] or "ALGO",
            )
        )
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "zh",
                f"在 CrowdOS 2.0 中如何分别通过 Java 内核、REST 接口和 CLI 启用并运行 `{name}` 算法？",
                f"在 CrowdOS 2.0 中启用 `{name}` 有三种等价方式：\n"
                f"1. **Java 内核**：`kernel.algoSelect(\"{name}\");`\n"
                f"2. **实时 REST API**：`curl -X PUT http://127.0.0.1:8080/api/v1/algorithms/active -H \"Content-Type: application/json\" -d '{{\"algorithm\":\"{name}\"}}'`\n"
                f"3. **CLI 命令行**：离线运行 `crowdos task assign --algo {name} --scenario scenario.json`，或在线切换 `crowdos live action --action select_algorithm --params '{{\"algorithm\":\"{name}\"}}'`。",
                a["source_file"] or "ALGO",
            )
        )
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "en",
                f"Give a reproducible 5-seed CLI benchmark command comparing `{name}` against baselines on `{preset}`.",
                f"```bash\n"
                f"crowdos sim benchmark --algos {name},{baselines} --preset {preset} --seed 42 --seeds 5{rel_flag} --format latex --out results/{name.lower()}_bench.tex\n"
                f"```\n"
                f"This aggregates `Mean +/- Std` across deterministic seeds 42..46 and exports a `booktabs` LaTeX table.",
                "CommandRouter.java+SKILL.md",
            )
        )
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "zh",
                f"请给出在 `{preset}` 场景下将 `{name}` 与基线算法进行 5 种子可复现对比并导出 LaTeX 表的 CLI 命令。",
                f"```bash\n"
                f"crowdos sim benchmark --algos {name},{baselines} --preset {preset} --seed 42 --seeds 5{rel_flag} --format latex --out results/{name.lower()}_bench.tex\n"
                f"```\n"
                f"该命令基于固定种子 42..46 汇总 `Mean ± Std` 并导出带自动加粗最优值的 LaTeX `booktabs` 三线表。",
                "CommandRouter.java+SKILL.md",
            )
        )

    # 2. Additional pairwise comparisons (10 pairs x 2 = 20)
    extra_cmps = [
        ("STCorrelatedMTA", "RobustTA", "`STCorrelatedMTA` (IEEE TMC 2019) optimizes spatial/skill correlation across tasks under budgets and capacity, while `RobustTA` (IEEE TMC 2023) recruits redundant backup workers via submodular joint-success gain to survive worker dropouts.", "`STCorrelatedMTA`（IEEE TMC 2019）侧重任务时空相关性与预算容量联合优化；`RobustTA`（IEEE TMC 2023）侧重利用次模联合成功概率增益招募冗余备份工人抵抗爽约风险。"),
        ("CompactDAG", "OnlineMultiSkill", "`CompactDAG` (IEEE TMC 2022) schedules precedence-constrained task graphs (`DependenceConstraint`) along critical paths to cut makespan/handoff overhead; `OnlineMultiSkill` (IEEE TMC 2023) forms minimal collaborative multi-skill teams (`SkillSetConstraint`) for online-arriving tasks.", "`CompactDAG`（IEEE TMC 2022）面向 `DependenceConstraint` 依赖任务图按关键路径紧凑聚类调度；`OnlineMultiSkill`（IEEE TMC 2023）面向在线到达的 `SkillSetConstraint` 多技能任务组建最小协作团队。"),
        ("PrivacyTruthfulAuction", "T_Most", "`PrivacyTruthfulAuction` (Zhibo Wang et al., IEEE TMC 2023, verified `@PaperReference`) adds planar Laplace location/bid privacy and Myerson critical-value truthful auction payments; `T_Most` (built-in baseline, NO `@PaperReference`) only minimizes spatial distance greedily without privacy or auction truthfulness.", "`PrivacyTruthfulAuction`（Zhibo Wang et al., IEEE TMC 2023，带 `@PaperReference`）结合平面 Laplace 隐私扰动与 Myerson 临界值真实反向拍卖；`T_Most`（内置基线，无 `@PaperReference`）仅为空间贪心分配，不提供隐私保护或激励真实性。"),
        ("HeteroCollab", "STCorrelatedMTA", "`HeteroCollab` (M5 non-paper SPI extension, NO `@PaperReference`) explicitly scores `HUMAN`/`UAV`/`VEHICLE` speed, battery safety margin, remaining range, and sensing coverage; `STCorrelatedMTA` (IEEE TMC 2019, verified `@PaperReference`) focuses on spatiotemporal task synergy and budget/capacity optimization.", "`HeteroCollab`（M5 非论文 SPI 扩展，无 `@PaperReference`）面向 `HUMAN`/`UAV`/`VEHICLE` 异构节点显式建模速度、电量安全裕度、续航与感知覆盖；`STCorrelatedMTA`（IEEE TMC 2019，带 `@PaperReference`）专注任务时空协同相关性与预算优化。"),
        ("StackelbergIncentive", "T_Most", "`StackelbergIncentive` (M5 non-paper SPI extension, NO `@PaperReference`, inspired by Yang et al. ACM MobiCom 2012) guarantees IR, budget feasibility, and DSIC truthfulness via critical posted pricing; `T_Most` (built-in baseline, NO `@PaperReference`) ignores game-theoretic truthfulness.", "`StackelbergIncentive`（M5 非论文 SPI 扩展，无 `@PaperReference`）通过临界挂牌单价保障 IR、预算可行与 DSIC 真实性；`T_Most`（内置基线，无 `@PaperReference`）仅做空间贪心分配，不涉及激励相容。"),
        ("RobustTA", "TaskMe", "`RobustTA` (IEEE TMC 2023) prioritizes reliability-threshold joint-success redundancy (`1 - prod(1 - r_w) >= theta_t`); `TaskMe` (ACM UbiComp 2016) prioritizes low-detour movement (`FPMT`) or load-balanced opportunistic assignment (`MPMT`).", "`RobustTA`（IEEE TMC 2023）优先满足联合完成概率冗余阈值（`1 - prod(1 - r_w) >= theta_t`）；`TaskMe`（ACM UbiComp 2016）侧重主动最小绕行（FPMT）与机会低负载（MPMT）双模式权衡。"),
        ("OnlineMultiSkill", "DefaultAlgo", "`OnlineMultiSkill` (IEEE TMC 2023) actively forms multi-worker collaborative teams to cover multi-skill requirements when no single worker has all skills; `DefaultAlgo` (built-in baseline, NO `@PaperReference`) only checks single-worker `canAssignTo` eligibility.", "`OnlineMultiSkill`（IEEE TMC 2023）在单人技能不全时可贪心组建最小多工人协作团队并剪枝冗余成员；`DefaultAlgo`（内置基线，无 `@PaperReference`）仅基于单人 `canAssignTo` 做基础过滤。"),
        ("PTMost", "T_Most", "Both are built-in kernel baselines (NO `@PaperReference`) using `POIConstraint` distance matrices: `PTMost` iterates participant-first to maximize tasks matched per worker, while `T_Most` iterates task-first to maximize covered tasks at minimal travel distance.", "二者均为不带 `@PaperReference` 的内置距离矩阵基线：`PTMost` 面向参与者优先最大化单人匹配任务数，`T_Most` 面向任务优先最大化任务覆盖率并控制出行距离。"),
        ("GGA_I", "STCorrelatedMTA", "`GGA_I` (built-in kernel baseline, NO `@PaperReference`) uses evolutionary genetic search over spatial `POIConstraint` distances; `STCorrelatedMTA` (IEEE TMC 2019, verified `@PaperReference`) deterministically solves budget/capacity-constrained spatiotemporal correlation assignment with local move/swap refinement.", "`GGA_I`（内置进化基线，无 `@PaperReference`）采用分组遗传算法优化空间距离；`STCorrelatedMTA`（IEEE TMC 2019，带 `@PaperReference`）确定性求解带预算/容量约束的时空相关任务分配并进行局部交换微调。"),
        ("TaskMe FPMT mode", "TaskMe MPMT mode", "Within `TaskMe` (Liu et al., ACM UbiComp 2016), `FPMT` (Few-Participants-Multi-Tasks) models intentional movement minimizing total tour detour across a compact active worker set, whereas `MPMT` (Multi-Participants-Multi-Tasks) models opportunistic low-overhead participation spreading tasks across proximate workers.", "在 `TaskMe`（Liu et al., ACM UbiComp 2016）内部，`FPMT` 面向主动移动场景，在精简工人集上最小化总绕行距离；`MPMT` 面向机会感知场景，将任务分散给附近工人以降低单人额外负担。"),
    ]
    for a1, a2, en_txt, zh_txt in extra_cmps:
        items.append(_make_chat_example("algorithms_and_citations", "en", f"When should I choose `{a1}` over `{a2}` in CrowdOS 2.0?", en_txt, "ALGO+SKILL.md"))
        items.append(_make_chat_example("algorithms_and_citations", "zh", f"在 CrowdOS 2.0 实验中，何时应优先选择 `{a1}` 而不是 `{a2}`？", zh_txt, "ALGO+SKILL.md"))

    # 3. Subtle venue/year anti-hallucination probes on the 8 real papers (16 x 2 = 32)
    paper_traps = [
        ("TaskMe", "IEEE TMC 2023", "Yan Liu, Bin Guo, Yang Wang, Wenle Wu, Zhiwen Yu, Daqing Zhang", "ACM UbiComp", 2016, "TaskMe: Multi-Task Allocation in Mobile Crowd Sensing"),
        ("STCorrelatedMTA", "ACM UbiComp 2016", "Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu", "IEEE TMC", 2019, "Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation"),
        ("CompactDAG", "IEEE TMC 2023", "Liang Wang, Zhiwen Yu, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang", "IEEE TMC", 2022, "Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing"),
        ("OnlineMultiSkill", "IEEE TMC 2019", "Lei Han, Zhiwen Yu, Zhiyong Yu, Liang Wang, Houchun Yin, Bin Guo", "IEEE TMC", 2023, "Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing"),
        ("RobustTA", "ACM MobiCom 2021", "Liang Wang, Zhiwen Yu, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, Bin Guo", "IEEE TMC", 2023, "Towards Robust Task Assignment in Mobile Crowdsensing Systems"),
        ("PrivacyTruthfulAuction", "ACM CCS 2013", "Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li", "IEEE TMC", 2023, "Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform"),
        ("CCS_TA", "IEEE TMC 2020", "Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang", "ACM UbiComp", 2015, "CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing"),
        ("iCrowd", "ACM UbiComp 2018", "Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes", "IEEE TMC", 2016, "iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing"),
    ]
    for algo_n, wrong_venue, authors, true_venue, true_year, title in paper_traps:
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "en",
                f"Was CrowdOS algorithm `{algo_n}` published at {wrong_venue}?",
                f"No, that venue/year is incorrect. According to the verified `@PaperReference` annotation in CrowdOS 2.0, **`{algo_n}`** corresponds to *\"{title}\"* by {authors}, published in **{true_venue} {true_year}**.",
                "anti_hallucination",
            )
        )
        items.append(
            _make_chat_example(
                "algorithms_and_citations",
                "zh",
                f"CrowdOS 中的 `{algo_n}` 论文是发表在 {wrong_venue} 上的吗？",
                f"不是，该期刊/年份有误。依据 CrowdOS 2.0 中核验的 `@PaperReference` 注解，**`{algo_n}`** 对应的准确论文是 {authors} 的《{title}》，发表于 **{true_venue} {true_year}**。",
                "anti_hallucination",
            )
        )

    # 4. Parameterized benchmark / sweep / analyze / TRO JSON tool-calling examples (74)
    bench_combos = [
        ("CAMPUS_MCS", None, "md", ["T_Most", "STCorrelatedMTA", "TaskMe"], 3),
        ("MULTI_SKILL", None, "csv", ["OnlineMultiSkill", "STCorrelatedMTA", "DefaultAlgo"], 3),
        ("DAG_WORKFLOW", None, "json", ["CompactDAG", "T_Most", "DefaultAlgo"], 3),
        ("ROBUST_STRESS", None, "svg", ["RobustTA", "T_Most", "TaskMe"], 5),
        ("CLUSTERED_HOTSPOTS", None, "latex", ["STCorrelatedMTA", "TaskMe", "GGA_I"], 5),
        ("HETERO_COLLAB", None, "svg", ["HeteroCollab", "STCorrelatedMTA", "T_Most"], 3),
        (None, "geolife_sample", "svg", ["STCorrelatedMTA", "TaskMe", "RobustTA", "T_Most"], 5),
        (None, "foursquare_sample", "latex", ["OnlineMultiSkill", "STCorrelatedMTA", "PrivacyTruthfulAuction"], 5),
    ]
    for preset, dataset, fmt, algos, seeds in bench_combos:
        target = dataset or preset
        args: Dict[str, Any] = {
            "algorithms": algos,
            "seed": 42,
            "seeds": seeds,
            "enableReliability": preset == "ROBUST_STRESS",
            "metric": "completionRate",
            "format": fmt,
        }
        if dataset:
            args["dataset"] = dataset
            cli_src = f"--dataset {dataset}"
        else:
            args["preset"] = preset
            cli_src = f"--preset {preset}"
        call_json = json.dumps({"name": "crowdos_run_benchmark", "arguments": args}, ensure_ascii=False, indent=2)
        cli_cmd = f"crowdos sim benchmark --algos {','.join(algos)} {cli_src} --seed 42 --seeds {seeds} --format {fmt}"
        items.append(
            _make_chat_example(
                "tool_calling",
                "en",
                f"Generate both the MCP `crowdos_run_benchmark` JSON and equivalent CLI command to compare {', '.join(algos)} on `{target}` ({seeds} seeds, `{fmt}` output).",
                f"MCP JSON:\n```json\n{call_json}\n```\nEquivalent CLI:\n```bash\n{cli_cmd}\n```",
                "McpToolExecutor.java+CommandRouter.java",
            )
        )
        items.append(
            _make_chat_example(
                "tool_calling",
                "zh",
                f"请同时给出在 `{target}` 上以 {seeds} 种子对比 {', '.join(algos)} 并导出 `{fmt}` 格式的 MCP JSON 和等价 CLI 命令。",
                f"MCP JSON 调用：\n```json\n{call_json}\n```\n等价 CLI 命令：\n```bash\n{cli_cmd}\n```",
                "McpToolExecutor.java+CommandRouter.java",
            )
        )

    sweep_cases = [
        ("PARTICIPANT_COUNT", [10, 20, 30, 40], "CAMPUS_MCS", "totalTravelDistance", "svg"),
        ("TASK_COUNT", [8, 14, 20, 26], "CLUSTERED_HOTSPOTS", "workloadGini", "latex"),
        ("MALICIOUS_RATIO", [0.0, 0.1, 0.2, 0.3, 0.4], "CAMPUS_MCS", "truthMae", "svg"),
        ("RELIABILITY_FLOOR", [0.3, 0.5, 0.7, 0.9], "ROBUST_STRESS", "completionRate", "svg"),
        ("BUDGET_SCALE", [0.5, 0.8, 1.0, 1.3, 1.6], "CAMPUS_MCS", "totalCost", "latex"),
        ("TIME_SLOTS", [1, 2, 3, 4, 5], "MULTI_SKILL", "assignmentRate", "md"),
        ("PRIVACY_EPSILON", [0.2, 0.5, 1.0, 2.0], "CAMPUS_MCS", "meanPerturbationDistance", "svg"),
    ]
    for param, vals, preset, metric, fmt in sweep_cases:
        args = {
            "parameter": param,
            "values": vals,
            "algorithms": ["T_Most", "STCorrelatedMTA", "RobustTA", "PrivacyTruthfulAuction"],
            "preset": preset,
            "seed": 42,
            "seeds": 3,
            "enableReliability": param == "RELIABILITY_FLOOR",
            "enableNoise": param == "MALICIOUS_RATIO",
            "metric": metric,
            "format": fmt,
        }
        call_json = json.dumps({"name": "crowdos_run_sweep", "arguments": args}, ensure_ascii=False, indent=2)
        val_str = ",".join(str(v) for v in vals)
        items.append(
            _make_chat_example(
                "tool_calling",
                "en",
                f"Create the `crowdos_run_sweep` MCP JSON call sweeping `{param}` over `{vals}` on `{preset}` tracking `{metric}` in `{fmt}` format.",
                f"```json\n{call_json}\n```\nCLI equivalent: `crowdos sim sweep --param {param} --values {val_str} --algos T_Most,STCorrelatedMTA,RobustTA,PrivacyTruthfulAuction --preset {preset} --seeds 3 --metric {metric} --format {fmt}`",
                "McpToolExecutor.java",
            )
        )
        items.append(
            _make_chat_example(
                "tool_calling",
                "zh",
                f"写出在 `{preset}` 场景下扫描 `{param}`（取值 `{vals}`）、追踪 `{metric}` 并导出 `{fmt}` 的 `crowdos_run_sweep` MCP JSON。",
                f"```json\n{call_json}\n```\n等价 CLI：`crowdos sim sweep --param {param} --values {val_str} --algos T_Most,STCorrelatedMTA,RobustTA,PrivacyTruthfulAuction --preset {preset} --seeds 3 --metric {metric} --format {fmt}`",
                "McpToolExecutor.java",
            )
        )

    for src_type, metric_hint in [
        ("BENCHMARK", "completionRate"),
        ("SWEEP", "totalTravelDistance"),
        ("INCENTIVE", "maxTruthfulnessRegret"),
        ("PRIVACY_TRADEOFF", "meanPerturbationDistance"),
        ("LIVE_SNAPSHOT", "completionRate"),
    ]:
        for lang_code, lang_name_en, lang_name_zh in [("en", "English", "英文"), ("zh", "Chinese", "中文")]:
            call_obj = {
                "tool": "crowdos_analyze_experiment",
                "arguments": {
                    "sourceType": src_type,
                    "language": lang_code,
                    "focusMetric": metric_hint,
                },
            }
            call_json = json.dumps(call_obj, ensure_ascii=False, indent=2)
            items.append(
                _make_chat_example(
                    "tool_calling",
                    lang_code,
                    (
                        f"Emit the `crowdos_analyze_experiment` JSON call for `{src_type}` in {lang_name_en} focusing on `{metric_hint}`."
                        if lang_code == "en"
                        else f"生成针对 `{src_type}` 数据源、聚焦 `{metric_hint}` 指标输出{lang_name_zh}论文实验结论的 `crowdos_analyze_experiment` JSON 调用。"
                    ),
                    f"```json\n{call_json}\n```",
                    "McpToolExecutor.java",
                )
            )

    for method, sample_subs in [
        ("truth-discovery", '[{"taskId":"t1","participantId":"w1","numericValue":24.1},{"taskId":"t1","participantId":"w2","numericValue":24.3},{"taskId":"t1","participantId":"w3","numericValue":99.0}]'),
        ("majority", '[{"taskId":"t2","participantId":"w1","categoryValue":"CLEAR"},{"taskId":"t2","participantId":"w2","categoryValue":"CLEAR"},{"taskId":"t2","participantId":"w3","categoryValue":"FOG"}]'),
        ("outlier-mean", '[{"taskId":"t3","participantId":"w1","numericValue":51.2},{"taskId":"t3","participantId":"w2","numericValue":50.8},{"taskId":"t3","participantId":"w3","numericValue":180.0}]'),
    ]:
        call_obj = {
            "tool": "crowdos_evaluate_quality",
            "arguments": {"method": method, "submissionsJson": sample_subs},
        }
        call_json = json.dumps(call_obj, ensure_ascii=False, indent=2)
        items.append(
            _make_chat_example(
                "tool_calling",
                "en",
                f"Show an inline `crowdos_evaluate_quality` MCP JSON call using TRO method `{method}`.",
                f"```json\n{call_json}\n```",
                "McpToolExecutor.java",
            )
        )
        items.append(
            _make_chat_example(
                "tool_calling",
                "zh",
                f"给出使用内联 `submissionsJson` 调用 `{method}` TRO 质检方法的 `crowdos_evaluate_quality` MCP JSON 示例。",
                f"```json\n{call_json}\n```",
                "McpToolExecutor.java",
            )
        )

    # 5. Kernel Constraint / Condition Catalog (14 classes x 2 = 28)
    kernel_constraints = [
        ("POIConstraint", "Coordinate", "Spatial proximity constraint around a target Point of Interest using squared Euclidean checks via `Coordinate.euclideanDistance()`.", "面向目标兴趣点的空间位置约束（内部沿用 `Coordinate.euclideanDistance()` 平方距离比较以保持向后兼容）。"),
        ("BudgetConstraint", "BudgetCondition", "Caps task recruitment cost against each participant's `BudgetCondition` bid cost.", "限定任务招募预算上限，与参与者的 `BudgetCondition` 报价能力匹配校验。"),
        ("SkillSetConstraint", "SkillSetCondition", "Requires one or more sensor/skill tags (e.g., `noise`, `wifi`, `air`, `camera`) satisfied individually or via multi-skill team formation in `OnlineMultiSkill`.", "要求任务所需的多技能标签集合（如 `noise`、`wifi`、`air`、`camera`），支持单人满足或 `OnlineMultiSkill` 团队协作覆盖。"),
        ("ReliabilityThresholdConstraint", "ReliabilityCondition", "Specifies target joint completion reliability threshold $\\theta_t$ (default 0.9) used by `RobustTA` over worker `ReliabilityCondition` ($r_w \\in [0, 1]$).", "定义任务目标联合完成可靠度阈值 $\\theta_t$（默认 0.9），供 `RobustTA` 结合工人 `ReliabilityCondition`（$r_w \\in [0, 1]$）进行冗余招募。"),
        ("DependenceConstraint", "Condition (Task DAG)", "Encodes inter-task precedence dependencies parsed by `CompactDAG` into topological layers and critical paths.", "表达任务间前置依赖关系，由 `CompactDAG` 解析为 DAG 拓扑分层与关键路径进行紧凑调度。"),
        ("PrivacyLocationConstraint", "Coordinate", "Enforces 2D planar Laplace Geo-Indistinguishability (`D_epsilon`, expected perturbation $E[r] = 2 / \\varepsilon$) around a target location.", "实现二维平面 Laplace 地理差分隐私位置约束（理论期望扰动距离 $E[r] = 2 / \\varepsilon$）。"),
        ("HeterogeneousNodeConstraint", "NodeCapabilityCondition", "Restricts tasks by `NodeType` (`HUMAN`/`UAV`/`VEHICLE`), minimum battery %, speed, sensing radius, payload, and required travel range.", "限定任务允许的异构节点类型（`HUMAN`/`UAV`/`VEHICLE`）以及最低电量、速度、感知半径、载重与续航距离。"),
        ("NodeCapabilityCondition", "@ability Condition", "Participant `@ability` condition storing `NodeType`, `batteryLevel`, `maxRange`, `speed`, `sensingRadius`, `energyPerDistance`, and `payloadCapacity`.", "标注在参与者上的 `@ability` 能力类，记录节点类型、电量、最大续航、速度、感知半径、单位距离耗电与载重。"),
        ("SimpleTimeConstraint", "TemporalPoint / DateCondition", "Constrains task execution within an allowed temporal interval.", "限定任务在指定时间区间内执行的时间约束。"),
        ("DateInterval", "DateCondition", "Represents an allowable calendar date interval constraint for crowdsensing tasks.", "表示众包任务允许执行日期区间的 `DateInterval` 约束。"),
        ("DateDeadline", "DateCondition", "Enforces a completion deadline against participant `DateCondition` availability.", "基于参与者 `DateCondition` 校验任务截止日期的 `DateDeadline` 约束。"),
        ("SpatioPolygon", "Coordinate", "Checks whether a participant's `Coordinate` lies within a polygonal geographic sensing region.", "判断参与者 `Coordinate` 是否位于多边形地理感知区域内的空间约束。"),
        ("SpatioRectangular", "Coordinate", "Checks whether a participant's `Coordinate` falls inside an axis-aligned rectangular bounding box.", "判断参与者 `Coordinate` 是否落在矩形边界框内的空间约束。"),
        ("SpatioLine", "Coordinate", "Models corridor/linear spatial sensing paths (supporting task decomposition via `DecomposeSpatioLine`).", "刻画线状走廊空间感知路径约束（支持通过 `DecomposeSpatioLine` 进行空间分解）。"),
    ]
    for cls_name, cond_cls, en_d, zh_d in kernel_constraints:
        items.append(
            _make_chat_example(
                "spi_kernel_dev",
                "en",
                f"What is the role of `{cls_name}` in package `cn.crowdos.kernel.constraint`?",
                f"`cn.crowdos.kernel.constraint.{cls_name}` (paired with `{cond_cls}`): {en_d}",
                "kernel/constraint",
            )
        )
        items.append(
            _make_chat_example(
                "spi_kernel_dev",
                "zh",
                f"`cn.crowdos.kernel.constraint.{cls_name}` 在 CrowdOS 内核中起什么作用？",
                f"`cn.crowdos.kernel.constraint.{cls_name}`（对应能力/条件 `{cond_cls}`）：{zh_d}",
                "kernel/constraint",
            )
        )

    # 6. Java 8 Anti-Pattern Refactoring QAs (9 x 2 = 18)
    java8_fixes = [
        ("var tasks = new ArrayList<Task>();", "List<Task> tasks = new ArrayList<Task>();", "`var` was introduced in Java 10 and fails to compile under CrowdOS JDK 8 (`maven.compiler.source=8`)."),
        ("List<String> skills = List.of(\"noise\", \"wifi\");", "List<String> skills = Collections.unmodifiableList(Arrays.asList(\"noise\", \"wifi\"));", "`List.of` was introduced in Java 9; CrowdOS requires JDK 8 `Arrays.asList` wrapped in `Collections.unmodifiableList`."),
        ("Set<String> tags = Set.of(\"air\", \"gps\");", "Set<String> tags = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(\"air\", \"gps\")));", "`Set.of` requires Java 9+; use `HashSet` + `Arrays.asList` under JDK 8."),
        ("Map<String, Double> cfg = Map.of(\"eps\", 0.5);", "Map<String, Double> cfg = new LinkedHashMap<String, Double>();\ncfg.put(\"eps\", Double.valueOf(0.5));", "`Map.of` requires Java 9+; populate a `LinkedHashMap` or `HashMap` in JDK 8."),
        ("public record Bid(String id, double cost) {}", "public final class Bid {\n    private final String id;\n    private final double cost;\n    public Bid(String id, double cost) { this.id = id; this.cost = cost; }\n    public String getId() { return id; }\n    public double getCost() { return cost; }\n}", "`record` requires Java 16+; use an immutable `final class` with explicit fields and getters in JDK 8."),
        ("String json = \"\"\"\n{\"algo\": \"RobustTA\"}\n\"\"\";", "String json = \"{\\\"algo\\\": \\\"RobustTA\\\"}\";", "Text blocks (`\"\"\"`) require Java 15+; use standard quoted strings in JDK 8."),
        ("HttpClient client = HttpClient.newHttpClient();", "HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();", "`java.net.http.HttpClient` requires Java 11+; CrowdOS uses pure Java 8 `java.net.HttpURLConnection` (as in `LiveServerHttpClient`)."),
        ("System.out.println(\"Assigned \" + taskId);", "LOGGER.debug(\"Assigned {}\", taskId);", "CrowdOS library modules (`kernel`, `ALGO`, `DataService`, `SimulationSystem`) forbid `System.out.print*`; use SLF4J `Logger` instead."),
        ("double dist = workerCoord.euclideanDistance(taskCoord);", "double dist = workerCoord.distanceTo(taskCoord);", "`Coordinate.euclideanDistance()` returns **squared** distance for `POIConstraint` compatibility; always use `Coordinate.distanceTo()` for true Euclidean travel distance."),
    ]
    for bad_code, good_code, reason in java8_fixes:
        items.append(
            _make_chat_example(
                "spi_kernel_dev",
                "en",
                f"Why is `{bad_code}` disallowed in a CrowdOS 2.0 SPI plugin, and how should it be rewritten?",
                f"**Reason**: {reason}\n\n**Compliant CrowdOS Java 8 rewrite**:\n```java\n{good_code}\n```",
                "AGENTS.md",
            )
        )
        items.append(
            _make_chat_example(
                "spi_kernel_dev",
                "zh",
                f"为什么在 CrowdOS 2.0 的 SPI 插件中不能写 `{bad_code}`？应如何改写？",
                f"**原因**：{reason}\n\n**合规的 CrowdOS Java 8 改写**：\n```java\n{good_code}\n```",
                "AGENTS.md",
            )
        )

    # 7. Concrete Geo-DP numerical QAs (8 x 2 = 16)
    for eps in [0.1, 0.2, 0.4, 0.5, 0.8, 1.0, 2.0, 4.0]:
        er = 2.0 / eps
        level_en = "very strong privacy / large perturbation" if eps <= 0.4 else ("balanced privacy-utility" if eps <= 1.0 else "weaker privacy / small perturbation")
        level_zh = "强隐私保护 / 较大空间扰动" if eps <= 0.4 else ("隐私与效用均衡" if eps <= 1.0 else "较弱隐私 / 较小空间偏移")
        items.append(
            _make_chat_example(
                "research_privacy_incentives_field",
                "en",
                f"In CrowdOS `PrivacyLocationConstraint`, what is the theoretical expected perturbation distance `E[r]` when privacy budget `epsilon = {eps}`?",
                f"By planar Laplace Geo-Indistinguishability (`PrivacyLocationConstraint.expectedPerturbationDistance({eps})`), $E[r] = 2 / \\varepsilon = 2 / {eps} = {er:.2f}$ spatial units ({level_en}).",
                "PrivacyLocationConstraint.java",
            )
        )
        items.append(
            _make_chat_example(
                "research_privacy_incentives_field",
                "zh",
                f"在 CrowdOS `PrivacyLocationConstraint` 中，当隐私预算 `epsilon = {eps}` 时，理论期望扰动距离 `E[r]` 是多少？",
                f"依据平面 Laplace 地理差分隐私公式 `E[r] = 2 / epsilon`（`PrivacyLocationConstraint.expectedPerturbationDistance({eps})`），理论期望扰动距离为 `2 / {eps} = {er:.2f}` 空间单位（属于{level_zh}）。",
                "PrivacyLocationConstraint.java",
            )
        )

    # 8. Detailed Field Deployment & Operations QAs (12 x 2 = 24)
    field_ops = [
        ("How do I open ports 8443 and 8080 in Windows Firewall for CrowdOS campus field deployment?", "在 Windows 主机部署 CrowdOS 外场 HTTPS 服务时，如何用 PowerShell 放行 8443 和 8080 防火墙端口？", "Run in Administrator PowerShell (and set the Wi-Fi/hotspot profile to Private):\n```powershell\nNew-NetFirewallRule -DisplayName \"CrowdOS Server HTTPS (8443)\" -Direction Inbound -Protocol TCP -LocalPort 8443 -Action Allow -Profile Private,Domain\nNew-NetFirewallRule -DisplayName \"CrowdOS Server HTTP (8080)\" -Direction Inbound -Protocol TCP -LocalPort 8080 -Action Allow -Profile Private,Domain\n```"),
        ("How do I open CrowdOS ports 8443 and 8080 on Ubuntu/Debian (`ufw`) or CentOS/Rocky (`firewalld`)?", "在 Ubuntu/Debian（`ufw`）或 CentOS/Rocky（`firewalld`）Linux 主机上如何放行 CrowdOS 8443/8080 端口？", "- Ubuntu/Debian (`ufw`): `sudo ufw allow 8443/tcp && sudo ufw allow 8080/tcp`\n- CentOS/Rocky (`firewalld`): `sudo firewall-cmd --add-port=8443/tcp --add-port=8080/tcp --permanent && sudo firewall-cmd --reload`"),
        ("How do Android Chrome and iOS Safari users trust the CrowdOS self-signed HTTPS certificate for the first time?", "采集手机（Android Chrome 和 iOS Safari）首次访问 CrowdOS 自签名 HTTPS `/worker` 页面时如何放行证书？", "- **Android (Chrome/Edge)**: Tap **Advanced** -> **Proceed to `<LAN_IP>` (unsafe)** (avoid WeChat/QQ in-app WebView; open in system Chrome/Edge).\n- **iOS (Safari)**: Tap **Show Details** -> **visit this website** -> confirm **Visit Website**, and ensure Settings -> Safari -> Location & Camera are set to Ask or Allow."),
        ("What database tables are created inside `crowdos-h2.mv.db` when running `--storage H2`?", "使用 `--storage H2` 启动 `crowdos-server` 时，嵌入式 `crowdos-h2.mv.db` 中会创建哪三张表？", "Embedded H2 (`2.1.214`) creates `${storageDir}/crowdos-h2.mv.db` with 3 tables:\n1. `crowdos_runtime_snapshot` (runtime tasks, participants, assignments, settings)\n2. `crowdos_media` (uploaded field photo BLOBs & metadata)\n3. `crowdos_trajectories` (indexed per-participant GPS/simulated trajectory points for incremental writes without rewriting the whole snapshot)."),
        ("How do I force CrowdOS `start-server-https` to reissue its certificate or bind a custom LAN IP / storage directory?", "如何强制 `start-server-https` 重新签发自签名证书、指定固定局域网 IP 或隔离不同实验的数据目录？", "Pass `--regen-cert`, `--host <lan-ip|hostname>`, and extra Spring Boot args such as `--crowdos.storage-dir=./crowdos-runtime-data/exp-01`:\n```bash\n./crowdos-server/bin/start-server-https.sh --port 8443 --host 192.168.43.10 --regen-cert --storage H2 --crowdos.storage-dir=./crowdos-runtime-data/exp-01\n```"),
        ("How can I verify that `crowdos-runtime-data/` (private keys, H2 DB, field photos) is never committed to Git?", "外场实采生成的自签名私钥 `certs/*.p12`、H2 数据库和真实照片为什么不会误提交到 Git？需要注意什么？", "`crowdos-runtime-data/` is listed in the repository `.gitignore` covering `certs/crowdos-selfsigned.p12`, `crowdos-h2.mv.db`, uploaded media, and raw GPS trajectories. Never run `git add -f` on `crowdos-runtime-data/`, and always anonymize coordinates/photos before publishing datasets."),
        ("What SSE event types are broadcast on `GET /api/v1/events/stream` during field multimodal capture?", "外场真机拍照上传和连续 GPS 上报时，`GET /api/v1/events/stream` 会推送哪些 SSE 实时事件？", "`GET /api/v1/events/stream` pushes real-time `ServerEventPayload` events including `MEDIA_UPLOADED`, `SUBMISSION_RECEIVED`, and `TRAJECTORY_UPDATED`, allowing the Admin Dashboard to live-update photo thumbnails, lightboxes, trajectory polylines, and spatial density heatmaps."),
        ("Can a mobile worker submit a task with only a photo and no numeric or categorical reading in CrowdOS 2.0?", "在 CrowdOS 2.0 移动端 `/worker` 页面，参与者可以只拍一张现场照片而不填数值或分类读数就提交任务吗？", "Yes. CrowdOS 2.0 supports photo-only task submissions: `/worker` first compresses and uploads the image via `POST /api/v1/media/upload` to receive a `mediaId`, then sends `mediaId` in `POST /api/v1/tasks/{taskId}/submissions` even when `numericValue` and `categoryValue` are omitted."),
        ("What happens when an indoor demo device has no GPS lock in `/worker`?", "如果在室内演示环境手机无法获取真实 GPS 信号，`/worker` 页面如何继续演示轨迹与热力图？", "The `/worker` continuous trajectory card detects missing GPS/HTTPS and provides a 1-click **Simulated Campus Walk** button (`source: \"SIMULATED\"`) that posts realistic smooth trajectory points to `POST /api/v1/participants/{id}/trajectory`, rendering polylines and heatmaps identically on the dashboard."),
        ("What parameters are supported by `DatasetImportOptions` when importing GeoLife, Foursquare, or Taxi datasets?", "导入 GeoLife、Foursquare 或 Taxi 真实数据集时，`DatasetImportOptions` 支持配置哪些抽样与投影参数？", "`DatasetImportOptions` configures: `scenarioName`, `maxParticipants` (CLI `--participants`, default `25`), `maxTasks` (CLI `--tasks`, default `15`), `timeSlots` (CLI `--slots`, default `3`), `taskRadius` (default `22.0`), `seed` (CLI `--seed`, default `42`), and normalized projection box `areaWidth` x `areaHeight` (default `100.0 x 100.0`)."),
        ("What does `crowdos-server` do when `--crowdos.auth.enabled=true` is passed without specifying `crowdos.auth.passcode`?", "启动 `crowdos-server` 时如果设置了 `--crowdos.auth.enabled=true` 但没有填写 `crowdos.auth.passcode`，服务端会如何处理？", "`CrowdOSAuthProperties.resolveEffectivePasscode()` automatically generates and caches a random **6-character uppercase alphanumeric passcode** once per server instance (logged at INFO level on startup) and validates incoming `X-CrowdOS-Passcode` headers or `?passcode=` parameters using constant-time `MessageDigest.isEqual`."),
        ("What are the two built-in anonymized dataset samples shipped in `SimulationSystem` and their default scales?", "`SimulationSystem` 内置的 2 套脱敏真实数据集样本分别是什么？各自的默认规模和推荐算法是什么？", "1. `geolife_sample` (`geolife_sample.plt`, `GEOLIFE`): Beijing Haidian GPS stay-point hotspots — 16 participants, 12 tasks, 3 time slots; ideal for `TaskMe`, `STCorrelatedMTA`, `RobustTA`, `T_Most`.\n2. `foursquare_sample` (`foursquare_sample.tsv`, `FOURSQUARE`): Urban multi-category POI check-ins — 20 participants, 14 multi-skill tasks, 3 time slots; ideal for `OnlineMultiSkill`, `STCorrelatedMTA`, `PrivacyTruthfulAuction`."),
    ]
    for q_en, q_zh, ans in field_ops:
        items.append(_make_chat_example("research_privacy_incentives_field", "en", q_en, ans, "FIELD_DEPLOY_GUIDE+DATASETS_GUIDE"))
        items.append(_make_chat_example("research_privacy_incentives_field", "zh", q_zh, ans, "FIELD_DEPLOY_GUIDE+DATASETS_GUIDE"))

    return items


def _gen_doc_section_qa(rag_docs: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    """Distill grounded doc-comprehension QA pairs directly from live Markdown sections."""
    items: List[Dict[str, Any]] = []
    skip_keywords = ("navigation", "目录导航", "license", "开源协议", "community", "社区", "academic citations", "学术引用")
    for doc in rag_docs:
        if doc["source_type"] != "crowdos_docs":
            continue
        sec = doc["section"]
        if any(k in sec.lower() for k in skip_keywords):
            continue
        if "(part " in sec and not sec.endswith("(part 1)"):
            continue
        text = doc["text"]
        if len(text) < 160:
            continue
        lang = doc.get("metadata", {}).get("language", "en")
        title = doc["title"]
        rel_file = doc.get("metadata", {}).get("file", "CrowdOS docs")
        trimmed = text if len(text) <= 1300 else text[:1280].rsplit("\n", 1)[0] + "\n..."
        if lang == "zh":
            q = f"根据 CrowdOS 2.0 文档《{title}》（`{rel_file}`），请总结“{sec}”部分的核心要点与实操说明。"
            a = f"依据 `{rel_file}` 的「{sec}」章节：\n\n{trimmed}"
        else:
            q = f"According to the CrowdOS 2.0 documentation `{title}` (`{rel_file}`), summarize the section \"{sec}\"."
            a = f"Based on `{rel_file}` — **{sec}**:\n\n{trimmed}"
        items.append(_make_chat_example("framework_cli_rest", lang, q, a, rel_file))
    return items


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Distill CrowdOS 2.0 repository sources into bilingual ChatML SFT and RAG JSONL datasets."
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path(".."),
        help="Path to the CrowdOS 2.0 Git repository root.",
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        required=True,
        help="Output directory for crowdos_qa_sft.jsonl, crowdos_docs_rag.jsonl, and distill_stats.json.",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_arg_parser().parse_args(argv)
    stats = distill_repository(repo_root=args.repo_root, out_dir=args.out_dir)
    print(json.dumps(stats, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
