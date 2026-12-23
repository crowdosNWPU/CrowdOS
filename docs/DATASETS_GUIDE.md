# CrowdOS 真实公开数据集导入与科研实验指南 (Real-World Datasets & Reproducible Research Guide)

本指南面向群智感知（Mobile Crowd Sensing, MCS）研究者、课程实验与学位论文作者，介绍如何在 **CrowdOS 2.0** 中一键加载内置脱敏真实数据样本、导入第三方公开标准数据集（**GeoLife** / **Foursquare & Gowalla** / **Urban Taxi**），并完成 **多种子统计横评（Mean ± Std）**、**参数敏感性扫描（折线图）** 以及 **LaTeX 三线表 / BibTeX / 出版级矢量 SVG** 导出。

---

## 1. 内置脱敏示范样本（零下载、开箱即用）

为了确保开源仓库合规且支持离线一键复现，CrowdOS 不在仓库中分发受版权限制的原始大型数据集，而是在 `SimulationSystem/src/main/resources/datasets/` 内置了 2 套脱敏示范样本（均小于 5 KB）：

| 样本 ID (`sampleId`) | 内置资源文件 | 数据格式 | 场景特征 | 参与者数 | 任务数 | 时间片 | 适用对比算法 |
| :--- | :--- | :--- | :--- | :---: | :---: | :---: | :--- |
| `geolife_sample` | `geolife_sample.plt` | `GEOLIFE` | 北京海淀高校区多用户 GPS 停留热点轨迹 | 16 | 12 | 3 | `TaskMe`, `STCorrelatedMTA`, `RobustTA`, `T_Most` |
| `foursquare_sample` | `foursquare_sample.tsv` | `FOURSQUARE` | 城市多类别 POI 签到（校园/交通/公园/地标） | 20 | 14 | 3 | `OnlineMultiSkill`, `STCorrelatedMTA`, `PrivacyTruthfulAuction` |

### 1.1 Web 控制台 1 键加载

1. 启动 `crowdos-server` 后打开浏览器控制台（默认 `http://localhost:8080`）。
2. 在顶部 **① 准备场景** 下拉框的 **「真实公开数据集示范样本」** 分组中选择：
   - `真实轨迹：北京 GeoLife 样本 (16人/12任务)`
   - `真实签到：城市 Foursquare POI 样本 (20人/14任务)`
3. 点击 **「加载场景」**，系统自动调用 `POST /api/v1/datasets/import`（`loadToCanvas: true`）将真实轨迹/签到映射为地图任务与参与者，随后即可按常规流程执行 **② 智能派单 → ③ 采集上报 → ④ 真值质检与发奖**。
4. 在右侧 **「科研实验」** 页签中，也可直接选择 `geolife_sample` 或 `foursquare_sample` 执行多种子横评与参数敏感性扫描，或展开 **「📂 导入自定义真实数据」** 导入本地 `.plt / .tsv / .csv` 文件。

### 1.2 CLI 命令行 1 键查看与导入

```bash
# 列出所有内置真实数据集样本及统计信息
crowdos sim import --list-samples

# 将内置 GeoLife 样本转换为标准 CrowdOS ScenarioSpec JSON
crowdos sim import --sample --format geolife --out geolife_scenario.json

# 将内置 Foursquare 样本转换为标准 ScenarioSpec JSON（自定义抽样上限）
crowdos sim import --sample --format foursquare --participants 20 --tasks 14 --slots 3 --out foursquare_scenario.json
```

### 1.3 REST API 与 AI MCP 工具

- **REST API**：
  - 查询内置样本：`GET /api/v1/datasets`
  - 导入样本或文本并加载到画布：`POST /api/v1/datasets/import`
- **MCP Tool（AI Agent 自动实验）**：
  - `crowdos_import_dataset`：支持 `sampleId`、`inputPath` 或 `rawContent`，可选导出至 `outPath`。
  - `crowdos_run_sweep`：支持直接在 `geolife_sample` / `foursquare_sample` 或外部场景上执行 6 维参数扫描并输出 LaTeX / BibTeX / SVG。

---

## 2. 获取官方公开数据集与列格式规范

如需在完整公开基准数据集上运行大规模实验，请按以下官方渠道自行下载原始数据（遵守各自开源/学术许可协议），再通过 CrowdOS 对应的适配器直接导入。

### 2.1 Microsoft Research GeoLife GPS Trajectories (`GeoLifeDatasetAdapter`)

- **官方获取渠道**：Microsoft Research Asia — *GeoLife GPS Trajectories v1.3*（北京地区 182 名用户、17,621 条轨迹、总里程约 129 万公里）。可在 Microsoft Research Download Center 搜索 `"GeoLife GPS Trajectories"` 下载解压（常见目录结构：`Data/000/Trajectory/20081023025304.plt`）。
- **支持输入形式**（`--format geolife` / 别名 `plt`）：
  1. **标准单文件 `.plt`**（忽略标准 6 行文件头，数据行格式为 `lat,lon,0,alt,days,date,time`）：
     ```text
     Geolife trajectory
     WGS 84
     Altitude is in Feet
     Reserved 3
     0,2,255,My Track,0,0,2,8421376
     0
     # user=gl_u01
     39.9992,116.3264,0,164,39915.3333333,2009-04-12,08:00:00
     39.9994,116.3266,0,165,39915.3368056,2009-04-12,08:05:00
     ```
     > 提示：单文件支持使用 `# user=<id>`（或 `# user:<id>`）注释行分隔多名用户轨迹。
  2. **官方嵌套目录递归读取**（CLI / Java API）：直接将 `--input` 指向解压后的 `Data/` 目录（递归扫描 `<user>/Trajectory/*.plt`，并自动以子目录名生成用户 ID `u_<user>`）。
  3. **聚合 CSV 文件**：包含表头 `user_id,lat,lon,timestamp`（列名支持常见别名 `user/id/participant_id`, `lat/latitude`, `lon/lng/longitude`, `timestamp/time/datetime/date`）。
- **场景构建机制**：
  - 将经纬度（WGS-84）按边界框等比例投影至 `[0, areaWidth] × [0, areaHeight]`（默认 `100 × 100`）；
  - 提取轨迹停留点（连续采样间距 ≤ 4.5 投影单位）并执行空间热点聚类生成感知任务（`GL_T1 ...`），同时将时间戳线性映射至 `timeSlots` 个到达时间片。

### 2.2 Foursquare / Gowalla Urban POI Check-ins (`FoursquareDatasetAdapter`)

- **官方获取渠道**：
  - **Foursquare NYC & Tokyo Check-in Dataset**（Dingqi Yang et al., IEEE TSMC / UbiComp）：可在作者主页或 Kaggle / OpenData 搜索 `"Foursquare NYC and Tokyo Check-ins"` 获取。
  - **Gowalla Check-in Dataset**（Stanford SNAP：`snap.stanford.edu/data/loc-Gowalla.html`）。
- **支持输入形式**（`--format foursquare` / 别名 `gowalla`）：
  - 支持 **制表符分隔（TSV）** 或 **逗号分隔（CSV）**，自动识别是否含表头：
    - **带表头**（列顺序任意）：支持 `user_id`（`user/uid`）、`venue_id`（`venue/poi_id/poi/location_id`）、`category`（`venue_category/category_name/type`）、`lat`（`latitude`）、`lon`（`lng/longitude`）、`timestamp`（`utc_time/checkin_time/time/datetime`）。
    - **无表头 6 列固定顺序**：`user_id`, `venue_id`, `category`, `lat`, `lon`, `timestamp`。
  - 示例片段（TSV）：
    ```tsv
    user_id	venue_id	category	lat	lon	timestamp
    fs_u01	poi_01	University	34.2442	108.9145	2024-05-10T08:00:00Z
    fs_u01	poi_05	Subway Station	34.2410	108.9225	2024-05-10T08:45:00Z
    fs_u02	poi_08	City Park	34.2505	108.9160	2024-05-10T08:30:00Z
    ```
- **POI 类别到多技能感知需求的确定性映射规则**（`FoursquareDatasetAdapter.mapCategoryToSkills`）：

| POI 类别关键词（不区分大小写） | 映射感知技能集合 (`requiredSkills`) | 典型群智感知任务 |
| :--- | :--- | :--- |
| `University`, `Library`, `Campus`, `School` | `noise`, `wifi` | 校园声学噪声 / Wi-Fi 覆盖测量 |
| `Transit`, `Subway`, `Station`, `Road`, `Bus` | `traffic`, `gps` | 城市路况拥堵 / 轨迹巡检 |
| `Park`, `Garden`, `Plaza`, `Outdoor` | `air`, `temperature` | 空气质量 / 户外微气候监测 |
| `Landmark`, `Museum`, `Food`, `Shop`, `Cafe` | `photo`, `camera` | 城市地标视觉采集 / 众包拍照 |
| 其他未命中类别（Fallback） | `sensing`, `gps` | 通用时空感知任务 |

> 按活跃度优先选取 Top-K 活跃用户为参与者（自动聚合其历史访问 POI 对应的技能集合），选取 Top-M 热门 POI 站点为多技能感知任务。

### 2.3 Urban Taxi GPS Traces (`TaxiTraceDatasetAdapter`)

- **官方获取渠道**：
  - **Rome Taxi Mobility Traces**（CRAWDAD / IEEE DataPort：`roma/taxi`，罗马约 320 辆出租车 30 天 GPS 轨迹）。
  - **T-Drive Taxi Trajectories**（Microsoft Research，北京 10,357 辆出租车轨迹）或 **DiDi GAIA Open Dataset**（经预处理导出为标准 CSV）。
- **支持输入形式**（`--format taxi` / 别名 `rome-taxi`, `didi`）：
  - 支持逗号（`,`）或分号（`;`，Rome Taxi 原始文件常用分隔符）分隔：
    - **带表头**（列顺序任意）：支持 `vehicle_id`（`driver_id/taxi_id/id/cab_id`）、`timestamp`（`time/datetime/date`）、`lat`（`latitude`）、`lon`（`lng/longitude`）。
    - **无表头 4 列固定顺序**：`vehicle_id, timestamp, lat, lon`。
  - 示例片段（CSV）：
    ```csv
    vehicle_id,timestamp,lat,lon
    taxi_01,2014-02-01 08:00:00,41.8902,12.4922
    taxi_01,2014-02-01 08:05:00,41.8955,12.4823
    taxi_02,2014-02-01 08:02:00,41.9028,12.4964
    ```
- **场景构建机制**：
  - 自动将车辆建模为具备 `gps`, `traffic`, `camera` 车载多模态传感能力的动态参与者，并对车辆高频通行走廊聚类生成感知任务（`TX_T1 ...`）。

---

## 3. 导入抽样参数说明 (`DatasetImportOptions`)

无论是通过 Web UI、CLI、REST API 还是 Java SDK 导入真实数据集，均可使用同一套参数控制实验规模与随机可复现性：

| 参数字段 (JSON / Java) | CLI 参数 | 默认值 | 含义说明 |
| :--- | :--- | :---: | :--- |
| `scenarioName` | — | 自动取文件名/样本名 | 生成场景的名称标识（写入图表与表格标题） |
| `maxParticipants` | `--participants` | `25` | 从原始轨迹/签到中抽样的最大参与者数量 |
| `maxTasks` | `--tasks` | `15` | 热点聚类或热门 POI 生成的最大感知任务数量 |
| `timeSlots` | `--slots` | `3` | 将原始时间戳线性划分的动态到达时间片数 |
| `taskRadius` | — | `22.0` | 归一化坐标系 `[0, 100]` 下的任务覆盖半径 |
| `seed` | `--seed` | `42` | 确定性随机数种子（控制可靠度、报价与真值采样，确保严格可复现） |
| `areaWidth` / `areaHeight` | — | `100.0` / `100.0` | 投影后的 2D 空间归一化边界尺寸 |

---

## 4. 论文级可复现实验全流程指南

### 4.1 方案 A：命令行自动化流水线（推荐用于论文批量跑表出图）

以下 4 条命令即可完成「导入真实数据集 → 5 种子多算法横评 → 参数敏感性扫描 → 生成论文 LaTeX 表、BibTeX 参考文献与矢量 SVG 折线图」全闭环：

```bash
# Step 1: 导入真实数据集（此处用内置 GeoLife 样本；也可替换为 --input /path/to/GeoLife/Data）
crowdos sim import --sample --format geolife \
  --participants 20 --tasks 15 --slots 3 --seed 42 \
  --out results/geolife_scenario.json

# Step 2: 5 随机种子多算法横评（Mean ± Std），分别导出 LaTeX 三线表、BibTeX 与误差棒柱状图 SVG
crowdos sim benchmark --dataset geolife_sample --algos all \
  --seeds 5 --seed 42 --slots 3 --reliability --noise \
  --format latex --out results/table_geolife_benchmark.tex

crowdos sim benchmark --dataset geolife_sample --algos all \
  --seeds 5 --seed 42 --slots 3 --reliability --noise \
  --format bibtex --out results/crowdos_refs.bib

crowdos sim benchmark --dataset geolife_sample --algos all \
  --seeds 5 --seed 42 --slots 3 --reliability --noise \
  --metric completionRate --format svg --out results/fig_geolife_completion.svg

# Step 3: 参数敏感性扫描（例如扫描工人最低可靠度 RELIABILITY_FLOOR，每点 5 种子）
crowdos sim sweep \
  --param RELIABILITY_FLOOR --values 0.3,0.5,0.7,0.9 \
  --algos T_Most,STCorrelatedMTA,RobustTA,OnlineMultiSkill,PrivacyTruthfulAuction \
  --dataset geolife_sample --seeds 5 --seed 42 --slots 3 --reliability --noise \
  --metric completionRate --format svg --out results/fig_sweep_reliability.svg

# Step 4: 同步导出同一参数扫描的 LaTeX 三线表（Mean ± Std，每列最优自动加粗）
crowdos sim sweep \
  --param RELIABILITY_FLOOR --values 0.3,0.5,0.7,0.9 \
  --algos T_Most,STCorrelatedMTA,RobustTA,OnlineMultiSkill,PrivacyTruthfulAuction \
  --dataset geolife_sample --seeds 5 --seed 42 --slots 3 --reliability --noise \
  --metric completionRate --format latex --out results/table_sweep_reliability.tex
```

**支持的 6 个参数敏感性扫描维度 (`--param`)**：

| 扫描参数枚举 | 推荐取值示例 (`--values`) | 实验研究意义 |
| :--- | :--- | :--- |
| `PARTICIPANT_COUNT` | `10, 20, 30, 40` | 可扩展性分析：工人规模增长对完成率、移动距离与求解耗时的影响 |
| `TASK_COUNT` | `8, 14, 20, 26` | 负载压力测试：任务密度上升对负载均衡度（Gini）与总成本的影响 |
| `MALICIOUS_RATIO` | `0.0, 0.1, 0.2, 0.3, 0.4` | 鲁棒性与真值发现（搭配 `--noise`）：恶意造假比例下的 Truth MAE 退化曲线 |
| `RELIABILITY_FLOOR` | `0.3, 0.5, 0.7, 0.9` | 抗爽约鲁棒性（对比 `RobustTA` 与传统基线） |
| `BUDGET_SCALE` | `0.5, 0.8, 1.0, 1.3, 1.6` | 激励机制与预算约束（对比 `PrivacyTruthfulAuction` 等机制） |
| `TIME_SLOTS` | `1, 2, 3, 4, 5` | 在线动态到达场景（对比 `OnlineMultiSkill`、`TaskMe` 与离线策略） |

### 4.2 方案 B：Web 控制台「科研实验」可视化交互流程

1. 打开右侧 **「科研实验」** 页签。
2. 如需导入自己的本地数据，展开顶部的 **「📂 导入自定义真实数据 (.plt / .tsv / .csv)」**，选择格式、选取本地文件（或粘贴文本）并点击 **「🗺 导入并加载到左侧地图」**；也可直接在场景下拉框中选择内置 `geolife_sample` / `foursquare_sample`。
3. **模式 1 · 多算法横评**：选择场景与 **随机种子次数（推荐 3 次 / 论文级 5 次）**，点击 **「🚀 开始多算法对比」**。结果区提供 5 键论文导出栏（`复制 Markdown` / `下载 CSV` / `复制 LaTeX 三线表` / `复制 BibTeX 引用` / `下载出版级 SVG`），并支持在交互图与出版级原图间切换预览。
4. **模式 2 · 参数敏感性扫描**：切换至 **「📈 参数敏感性扫描」**，选择扫描维度（自动填充推荐取值序列），运行后即可通过顶部指标切换栏实时查看 6 大核心指标（完成率 / 总移动距离 / 总成本 / 负载均衡 Gini / 真值误差 MAE / 运行耗时）的 **Okabe-Ito 色盲友好误差棒折线图** 并一键下载高清 SVG 或复制 LaTeX 三线表。

---

## 5. 将导出成果集成到 IEEE TMC / 西工大硕博论文 (`nwputhesis`)

### 5.1 插入 LaTeX 三线表 (`booktabs`)

`LatexReportExporter` 生成的标准表格采用学术界通用的 `booktabs` 三线表规范，所有下划线与百分号均已自动转义，每列最优指标已自动加粗（`\textbf{...}`），并在文件头附带完整实验元数据注释（场景、种子列表、随机开关与生成时间）。

在论文导言区确保引入 `booktabs`（IEEEtran 与 `nwputhesis` 均完全兼容）：

```latex
\usepackage{booktabs}
\usepackage{graphicx}
```

在实验章节正文直接引用导出文件：

```latex
% IEEE 双栏论文（直接使用 table* 跨双栏排版）
\input{results/table_geolife_benchmark.tex}
```

> **西工大硕博学位论文（`nwputhesis` 单栏）小贴士**：单栏排版中可将导出文件首尾的 `\begin{table*}[t]` / `\end{table*}` 改为 `\begin{table}[htbp]` / `\end{table}`，若列数较多可外包 `\resizebox{\linewidth}{!}{...}` 以完美适配页宽。

### 5.2 引用已核验 BibTeX 参考文献

`BibTexExporter` 严格从运行时各算法的 `@PaperReference` 注解提取作者、标题、发表期刊/会议与年份（绝不凭空编造未标注算法的文献），并始终附带 CrowdOS 平台软件引用 `@misc{crowdos_nwpu}`。将导出的 `crowdos_refs.bib` 合并至论文 `.bib` 文件后即可直接 `\cite{...}`。

### 5.3 将出版级 SVG 矢量图无损嵌入 PDF 论文

CrowdOS 导出的 SVG 采用 **Okabe-Ito 色盲安全学术配色**、**不同标记形状**（圆/方/三角/菱形，黑白打印依然清晰可辨）及 **±1 SD 误差棒**。在 `pdflatex` / `xelatex` 编译前，推荐用开源矢量工具无损转为 PDF（保留纯矢量字体与线条，无限放大不模糊）：

```bash
# 方式 1：使用 Inkscape CLI（推荐，跨平台）
inkscape results/fig_sweep_reliability.svg --export-type=pdf --export-filename=results/fig_sweep_reliability.pdf

# 方式 2：使用 librsvg (rsvg-convert)
rsvg-convert -f pdf -o results/fig_sweep_reliability.pdf results/fig_sweep_reliability.svg
```

随后在 LaTeX 中插入：

```latex
\begin{figure}[htbp]
  \centering
  \includegraphics[width=0.92\linewidth]{results/fig_sweep_reliability.pdf}
  \caption{不同工人最低可靠度约束下各调度算法任务完成率变化趋势（GeoLife 样本，5 种子 Mean $\pm$ SD）。}
  \label{fig:sweep_reliability}
\end{figure}
```
