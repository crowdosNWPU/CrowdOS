# CrowdOS AI Agent / MCP 插件包（`crowdos-plugin`）

`crowdos-plugin` 是面向 **Antigravity、Claude Code、Cursor 及任意标准 MCP 客户端** 的 **CrowdOS 2.0** 官方插件包。它将西北工业大学 CrowdOS 团队的 **11 项内置与顶刊论文调度算法**、**离散仿真与可复现基准评测引擎**、**TRO 真值发现质量评估** 以及 **Java 8 SPI 算法插件脚手架** 封装为即装即用的 AI Agent 能力套件。

---

## 1. 插件包目录结构

```text
crowdos-plugin/
├── plugin.json                     # Antigravity 插件清单（name: crowdos, version: 2.0.0）
├── mcp_config.json                 # Stdio MCP Server 模板（crowdos-mcp）
├── assets/
│   └── logo.svg                    # 128×128 高对比度 CrowdOS 群智感知徽标
├── skills/
│   └── crowdos/
│       └── SKILL.md                # 教导 AI Agent 选用算法、跑仿真基准、评估 TRO 质量与生成 SPI 插件
├── agents/
│   └── crowdos-researcher.md       # CrowdOS 群智计算实验与评测专职子 Agent
├── rules/
│   └── AGENTS.md                   # 常驻工程与学术规范（Java 8、@PaperReference、确定性种子、Apache-2.0）
├── scripts/
│   ├── install-local.ps1           # Windows 一键安装脚本（自动替换为本机绝对 JAR 路径）
│   └── install-local.sh            # macOS / Linux 一键安装脚本
└── README.md                       # 本说明文档
```

---

## 2. 前置条件与构建 Fat JAR

安装或挂载 `crowdos-mcp` 前，请先确认本机已安装 **JDK 8+** 与 **Maven 3.9+**，并在 CrowdOS 仓库根目录构建可执行 Fat JAR：

```bash
# 在 CrowdOS 仓库根目录执行
mvn -B clean package
```

构建完成后，将生成可执行 Fat JAR：

```text
crowdos-cli/target/crowdos-cli-1.0.4.jar
```

可先用以下命令快速自检 CLI 与算法发现：

```bash
java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar algo list --papers --format md
```

---

## 3. 一键安装到 Antigravity

安装脚本会完成三件事：① 校验 `crowdos-cli/target/crowdos-cli-1.0.4.jar` 是否已构建；② 将插件包复制到本机 Antigravity 全局插件目录；③ 自动把安装副本中的 `${CROWDOS_CLI_JAR}` 替换为本机 Fat JAR 的精确绝对路径并校验 JSON 合法性。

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

如果你使用 **Claude Code**、**Cursor** 或其他支持 **Model Context Protocol (Stdio JSON-RPC 2.0)** 的客户端，只需将下方配置中的 `<ABS_PATH_TO_CROWDOS_CLI_JAR>` 替换为本机 `crowdos-cli-1.0.4.jar` 的绝对路径即可直接接入 8 大工具。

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
      ]
    }
  }
}
```

- **Windows 路径示例**（注意 JSON 中反斜杠需双写 `\\` 或直接使用正斜杠 `/`）：
  `"D:/CrowdOS_Code/CrowdOS/crowdos-cli/target/crowdos-cli-1.0.4.jar"`
- **Claude Code**：写入 `~/.claude.json`（用户级）或项目根目录 `.mcp.json`（项目级），并可将 `crowdos-plugin/skills/crowdos/SKILL.md` 与 `crowdos-plugin/agents/crowdos-researcher.md` 按需复制到 `.claude/`。
- **Cursor**：写入 `~/.cursor/mcp.json` 或工作区 `.cursor/mcp.json`。

---

## 5. 暴露的 8 大 MCP 工具与 CLI 对应命令

| MCP 工具名（`crowdos-mcp`） | 参数 | 等价 CLI 命令（`java -jar crowdos-cli-1.0.4.jar ...`） |
|---|---|---|
| `crowdos_list_algorithms` | `papersOnly` | `crowdos algo list [--papers] [--format table\|md\|json]` |
| `crowdos_generate_scenario` | `preset`, `seed`, `tasks`, `participants`, `outputPath` | `crowdos sim generate --preset <PRESET> [--seed 42] [--tasks N] [--participants N] [--out file.json]` |
| `crowdos_import_dataset` | `listSamples`, `sampleId`, `format`, `inputPath`, `rawContent`, `maxTasks`, `maxParticipants`, `timeSlots`, `seed`, `outPath` | `crowdos sim import --format geolife\|foursquare\|taxi [--input <file> \| --sample] [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]` |
| `crowdos_run_assignment` | `algorithm`, `scenarioPath`, `scenarioJson` | `crowdos task assign --algo <name> --scenario <file.json> [--out file.json]` |
| `crowdos_run_benchmark` | `algorithms`, `preset`, `dataset`, `scenarioPath`, `seed`, `seeds`, `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format`, `outPath` | `crowdos sim benchmark --algos <a,b\|all> [--scenario <file.json> \| --preset <name> \| --dataset geolife_sample\|foursquare_sample] [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|bibtex\|svg] [--out file]` |
| `crowdos_run_sweep` | `parameter`, `values`, `algorithms`, `preset`, `dataset`, `scenarioPath`, `seed`, `seeds`, `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format`, `outPath` | `crowdos sim sweep --param <PARAM> --values <v1,v2,...> --algos <a,b\|all> [--preset <P> \| --dataset geolife_sample\|foursquare_sample \| --scenario <file.json>] [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|svg\|bibtex] [--out <file>]` |
| `crowdos_evaluate_quality` | `taskId`, `method`, `submissionsJson`, `inputPath` | `crowdos data quality --input <submissions.json> [--method truth-discovery\|majority\|outlier-mean] [--task-id t1] [--format json\|text]` |
| `crowdos_scaffold_plugin` | `name`, `packageName`, `outputDir` | `crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>` |

> 另附 CLI 独立交互式智能体入口（内置借鉴 *MeCo, AAMAS 2026* 的相似任务记忆复用）：
> `java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar agent --prompt "对比 RobustTA 与 T_Most 在高爽约场景下的表现" --memo-file .crowdos/memo.json`

---

## 6. 支持的算法与预设场景速览

- **5 项内置内核算法**：`DefaultAlgo`、`PTMost`、`T_Most`、`T_Random`、`GGA_I`
- **6 项顶刊论文算法（SPI 自动注册）**：
  - `STCorrelatedMTA`（*IEEE TMC 2019* — 时空相关多任务联合优化）
  - `CompactDAG`（*IEEE TMC 2022* — 依赖任务图 DAG 紧凑调度）
  - `OnlineMultiSkill`（*IEEE TMC 2023* — 在线异构多技能团队组织）
  - `RobustTA`（*IEEE TMC 2023* — 工人可靠度次模冗余鲁棒派单）
  - `TaskMe`（*ACM UbiComp 2016* — FPMT/MPMT 双模式多任务分配）
  - `PrivacyTruthfulAuction`（*IEEE TMC 2023* — 差分隐私与临界值真实反向拍卖）
- **5 项内置基准场景预设**：`CAMPUS_MCS`、`MULTI_SKILL`、`DAG_WORKFLOW`、`ROBUST_STRESS`、`CLUSTERED_HOTSPOTS`
- **3 种 TRO 质量评估方法**：`truth-discovery`（迭代加权真值发现）、`majority`（离散多数投票）、`outlier-mean`（MAD/IQR 离群过滤均值）

---

## 7. 示例提示词（Sample Prompts）

安装启用插件后，可直接在对话框尝试以下提示词：

1. **论文算法选型**：
   > “列出 CrowdOS 中所有带论文出处的算法，并为带预算约束的多技能校园感知任务推荐最合适的算法和对比基线。”
2. **可复现多算法基准评测**：
   > “使用 `seed=42` 在 `ROBUST_STRESS` 场景（开启 `enableReliability`）下横向对比 `T_Most`、`STCorrelatedMTA`、`RobustTA` 和 `TaskMe`，输出 Markdown 对比表并分析完成率、移动距离和工作负载基尼系数的权衡。”
3. **TRO 真值发现与异常检测**：
   > “用 `truth-discovery` 和 `outlier-mean` 两种方法评估这批 PM2.5 上报数据，找出异常参与者并给出聚合真值。”
4. **Java 8 SPI 算法插件生成**：
   > “帮我生成一个名为 `GeoClusterAssign`、包名为 `cn.example.crowdos` 的 Java 8 SPI 算法插件脚手架，并说明如何补充 `@PaperReference` 和 JUnit 5 验证测试。”
