# CrowdOS AI Agent / MCP 插件包（`crowdos-plugin`）

`crowdos-plugin` 是面向 **Antigravity、Claude Code、Cursor 及任意标准 MCP 客户端** 的 **CrowdOS v1.8.0**（JDK 17 LTS + Spring Boot 3.3.6 + Vue 3 / TypeScript）官方插件包。它将西北工业大学 CrowdOS 团队的 **13 项内置、顶刊论文与异构/博弈 SPI 算法**、**真实数据集与 7 维参数敏感性扫描引擎**、**LaTeX/BibTeX/SVG 出版级导出**、**TRO 真值发现质量评估**、**Java 17 SPI 插件脚手架**，以及 **实时 `crowdos-server` MCP 联动与 AI 实验结论解读** 封装为即装即用的 **11 工具 AI Agent 能力套件**。

---

## 1. 插件包目录结构

```text
crowdos-plugin/
├── plugin.json                     # Antigravity 插件清单（name: crowdos, version: 1.8.0）
├── mcp_config.json                 # Stdio MCP Server 模板（crowdos-mcp，支持 CROWDOS_SERVER_URL / PASSCODE）
├── assets/
│   └── logo.svg                    # 128×128 高对比度 CrowdOS 群智感知徽标
├── skills/
│   └── crowdos/
│       └── SKILL.md                # 教导 AI Agent 选用 13 算法、跑基准/扫描、联动实景服务端与撰写论文结论
├── agents/
│   └── crowdos-researcher.md       # CrowdOS 群智计算实验、实景联动与评测专职子 Agent
├── rules/
│   └── AGENTS.md                   # 常驻工程与学术规范（JDK 17、Spring Boot 3.3.6、Vue 3/TS、@PaperReference、零虚构引用、Apache-2.0）
├── scripts/
│   ├── install-local.ps1           # Windows 一键安装脚本（自动替换为本机绝对 JAR 路径）
│   └── install-local.sh            # macOS / Linux 一键安装脚本
└── README.md                       # 本说明文档
```

---

## 2. 前置条件与构建 Fat JAR

安装或挂载 `crowdos-mcp` 前，请先确认本机已安装 **JDK 17+** 与 **Maven 3.9+**，并在 CrowdOS 仓库根目录构建可执行 Fat JAR：

```bash
# 在 CrowdOS 仓库根目录执行（注意：切勿对 crowdos-cli 执行 mvn clean，仅使用 package 避免 Windows JAR 锁冲突）
mvn -B package -pl crowdos-cli -am
```

构建完成后，将生成可执行 Fat JAR：

```text
crowdos-cli/target/crowdos-cli-1.8.0.jar
```

可先用以下命令快速自检 CLI 与算法发现：

```bash
java -jar crowdos-cli/target/crowdos-cli-1.8.0.jar algo list --papers --format md
```

---

## 3. 一键安装到 Antigravity

安装脚本会完成三件事：① 校验 `crowdos-cli/target/crowdos-cli-1.8.0.jar` 是否已构建；② 将插件包复制到本机 Antigravity 全局插件目录；③ 自动把安装副本中的 `${CROWDOS_CLI_JAR}` 替换为本机 Fat JAR 的精确绝对路径并校验 JSON 合法性。

### Windows (PowerShell)

```powershell
# 在 CrowdOS 仓库根目录执行（使用 -ExecutionPolicy Bypass 兼容默认受限执行策略）
powershell -ExecutionPolicy Bypass -File .\crowdos-plugin\scripts\install-local.ps1
```

默认安装路径：`%USERPROFILE%\.gemini\config\plugins\crowdos`（也可用 `-JarPath` / `-TargetDir` 自定义）。

### macOS / Linux (Bash)

```bash
# 在 CrowdOS 仓库根目录执行
chmod +x ./crowdos-plugin/scripts/install-local.sh
./crowdos-plugin/scripts/install-local.sh
```

默认安装路径：`~/.gemini/config/plugins/crowdos`（也可用 `--jar` / `--target` 自定义）。

> **启用提示**：安装完成后，在 Antigravity 的 **Customizations / Plugins** 页面确认 **CrowdOS**（安装目录 `crowdos`）处于启用状态；如果桌面端 UI 缓存尚未刷出新目录，刷新列表或重启应用即可。

---

## 4. 在 Claude Code / Cursor / 通用 MCP 客户端中配置 `crowdos-mcp`

如果你使用 **Claude Code**、**Cursor** 或其他支持 **Model Context Protocol (Stdio JSON-RPC 2.0)** 的客户端，只需将下方配置中的 `<ABS_PATH_TO_CROWDOS_CLI_JAR>` 替换为本机 `crowdos-cli-1.8.0.jar` 的绝对路径即可直接接入 **11 大工具**（可通过可选 `env` 配置实景服务端地址与外场口令）。

### 通用 `mcpServers` 配置片段

```json
{
  "mcpServers": {
    "crowdos-mcp": {
      "command": "java",
      "args": [
        "-jar",
        "<ABS_PATH_TO_CROWDOS_CLI_JAR>",
        "mcp"
      ],
      "env": {
        "CROWDOS_SERVER_URL": "http://127.0.0.1:8080",
        "CROWDOS_SERVER_PASSCODE": ""
      }
    }
  }
}
```

- **环境变量说明（均可选，调用参数优先）**：
  - `CROWDOS_SERVER_URL`：运行中的 `crowdos-server` 地址（默认 `http://127.0.0.1:8080`）。
  - `CROWDOS_SERVER_PASSCODE`：当服务端开启外场口令保护时自动附加 `X-CrowdOS-Passcode` 请求头；留空则不发送。
- **Windows 路径示例**（JSON 中反斜杠需双写 `\\` 或直接使用正斜杠 `/`）：
  `"D:/CrowdOS_Code/CrowdOS/crowdos-cli/target/crowdos-cli-1.8.0.jar"`
- **Claude Code**：写入 `~/.claude.json`（用户级）或项目根目录 `.mcp.json`（项目级），并可将 `crowdos-plugin/skills/crowdos/SKILL.md` 与 `crowdos-plugin/agents/crowdos-researcher.md` 按需复制到 `.claude/`。
- **Cursor**：写入 `~/.cursor/mcp.json` 或工作区 `.cursor/mcp.json`。

---

## 5. 暴露的 11 大 MCP 工具与 CLI 对应命令

| MCP 工具名（`crowdos-mcp`） | 主要参数 | 等价 CLI 命令（`java -jar crowdos-cli-1.8.0.jar ...`） |
|---|---|---|
| `crowdos_list_algorithms` | `papersOnly` | `crowdos algo list [--papers] [--format table\|md\|json]` |
| `crowdos_generate_scenario` | `preset`（含 `HETERO_COLLAB`）, `seed`, `tasks`, `participants`, `outputPath` | `crowdos sim generate --preset <PRESET> [--seed 42] [--tasks N] [--participants N] [--out file.json]` |
| `crowdos_import_dataset` | `listSamples`, `sampleId`, `format`, `inputPath`, `rawContent`, `maxTasks`, `maxParticipants`, `timeSlots`, `seed`, `outPath` | `crowdos sim import --format geolife\|foursquare\|taxi [--input <file> \| --sample] [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]` |
| `crowdos_run_assignment` | `algorithm`, `scenarioPath`, `scenarioJson` | `crowdos task assign --algo <name> --scenario <file.json> [--out file.json]` |
| `crowdos_run_benchmark` | `algorithms`, `preset`, `dataset`, `scenarioPath`, `seed`, `seeds`, `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format`, `outPath` | `crowdos sim benchmark --algos <a,b\|all> [--scenario <file.json> \| --preset <name> \| --dataset geolife_sample\|foursquare_sample] [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|bibtex\|svg] [--out file]` |
| `crowdos_run_sweep` | `parameter`（含 `PRIVACY_EPSILON`）, `values`, `algorithms`, `preset`, `dataset`, `scenarioPath`, `seed`, `seeds`, `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format`, `outPath` | `crowdos sim sweep --param <PARAM> --values <v1,v2,...> --algos <a,b\|all> [--preset <P> \| --dataset geolife_sample\|foursquare_sample \| --scenario <file.json>] [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|svg\|bibtex] [--out <file>]` |
| `crowdos_evaluate_quality` | `taskId`, `method`, `submissionsJson`, `inputPath` | `crowdos data quality --input <submissions.json> [--method truth-discovery\|majority\|outlier-mean] [--task-id t1] [--format json\|text]` |
| `crowdos_scaffold_plugin` | `name`, `packageName`, `outputDir` | `crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>` |
| `crowdos_live_snapshot` | `serverUrl`, `passcode`, `healthOnly`, `includeEvents` | `crowdos live status [--server-url <url>] [--passcode <secret>] [--format json\|text]` / `crowdos live snapshot ...` |
| `crowdos_live_action` | `action`（11 项实景操作）, `params`, `serverUrl`, `passcode` | `crowdos live action --action <name> [--params '<json>' \| --params-file <path>] [--server-url <url>] [--passcode <secret>]` |
| `crowdos_analyze_experiment` | `sourceType`, `language`, `focusMetric`, `title`, `payload`, `serverUrl`, `passcode` | 调用实时 `POST /api/v1/agent/analyze-experiment`（服务端离线且传入 `payload` 时自动降级本地确定性统计引擎，严格零虚构引用） |

### `crowdos live` 命令行快捷用法

```bash
# 查询运行中的 crowdos-server 健康状态与完整快照
crowdos live status --server-url http://127.0.0.1:8080 --format text
crowdos live snapshot --server-url http://127.0.0.1:8080 --format json

# 远程操控实景地图：加载异构预设 -> 切换 HeteroCollab -> 开启 Geo-DP -> 派单 -> 推进步进
crowdos live action --action load_preset --params '{"preset":"HETERO_COLLAB","seed":42,"clearExisting":true}'
crowdos live action --action select_algorithm --params '{"algorithm":"HeteroCollab"}'
crowdos live action --action configure_privacy --params '{"enabled":true,"epsilon":0.5}'
crowdos live action --action dispatch --params '{}'
crowdos live action --action step --params '{"steps":2}'
```

> 另附 CLI 独立交互式智能体入口（内置借鉴 *MeCo, AAMAS 2026* 的相似任务记忆复用）：
> `java -jar crowdos-cli/target/crowdos-cli-1.8.0.jar agent --prompt "对比 RobustTA 与 T_Most 在高爽约场景下的表现" --memo-file .crowdos/memo.json`

---

## 6. 支持的算法（13 项）、场景与扫描维度速览

- **5 项内置内核算法**：`DefaultAlgo`、`PTMost`、`T_Most`、`T_Random`、`GGA_I`
- **6 项已核验顶刊论文算法（SPI 自动注册，含 `@PaperReference`）**：
  - `STCorrelatedMTA`（*IEEE TMC 2019* — 时空相关多任务联合优化）
  - `CompactDAG`（*IEEE TMC 2022* — 依赖任务图 DAG 紧凑调度）
  - `OnlineMultiSkill`（*IEEE TMC 2023* — 在线异构多技能团队组织）
  - `RobustTA`（*IEEE TMC 2023* — 工人可靠度次模冗余鲁棒派单）
  - `TaskMe`（*ACM UbiComp 2016* — FPMT/MPMT 双模式多任务分配）
  - `PrivacyTruthfulAuction`（*IEEE TMC 2023* — 差分隐私与临界值真实反向拍卖）
- **2 项 Milestone 5 SPI 扩展算法（非论文算法，无 `@PaperReference`，绝不虚构论文引用）**：
  - `HeteroCollab`（人-机-物 `HUMAN`/`UAV`/`VEHICLE` 能耗-续航-速度感知异构协同调度）
  - `StackelbergIncentive`（Stackelberg 定价与在线动态预算博弈激励机制）
- **6 项内置基准场景预设**：`CAMPUS_MCS`、`MULTI_SKILL`、`DAG_WORKFLOW`、`ROBUST_STRESS`、`CLUSTERED_HOTSPOTS`、`HETERO_COLLAB`
- **7 维参数敏感性扫描**：`PARTICIPANT_COUNT`、`TASK_COUNT`、`MALICIOUS_RATIO`、`RELIABILITY_FLOOR`、`BUDGET_SCALE`、`TIME_SLOTS`、`PRIVACY_EPSILON`
- **3 种 TRO 质量评估方法**：`truth-discovery`（迭代加权真值发现）、`majority`（离散多数投票）、`outlier-mean`（MAD/IQR 离群过滤均值）

---

## 7. 示例提示词（Sample Prompts）

安装启用插件后，可直接在对话框尝试以下提示词：

1. **论文算法选型与异构场景推荐**：
   > “列出 CrowdOS 全部 13 项算法（标明 6 项带 `@PaperReference` 的顶刊论文算法），并为校园人-机-物异构协同或预算受限的多技能感知任务推荐合适算法与基线。”
2. **可复现多算法基准评测与论文讨论段生成**：
   > “使用 `seed=42, seeds=3` 在 `ROBUST_STRESS` 场景（开启 `enableReliability`）下对比 `T_Most`、`STCorrelatedMTA`、`RobustTA` 和 `TaskMe`，随后调用 `crowdos_analyze_experiment` 输出可直接粘贴进论文的中文 LaTeX Discussion 段落与核验引用。”
3. **实时联动运行中的 `crowdos-server`**：
   > “连接本机 `crowdos-server`，查看当前实景快照，加载 `HETERO_COLLAB` 预设、切换 `HeteroCollab` 算法、开启 Geo-DP（`epsilon=0.5`）并执行派单与激励审计，汇总运行结果。”
4. **Java 17 SPI 算法插件生成**：
   > “帮我生成一个名为 `GeoClusterAssign`、包名为 `cn.example.crowdos` 的 Java 17 SPI 算法插件脚手架，并说明如何补充 `@PaperReference` 和 JUnit 5 验证测试。”
