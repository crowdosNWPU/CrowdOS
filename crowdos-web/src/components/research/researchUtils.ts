import type {
  BenchmarkRunResponse,
  DatasetSummary,
  NodeType,
  SimulationResult
} from '@/types/crowdos'

export type ResearchRegionPresetKey =
  | 'auto'
  | 'changan'
  | 'youyi'
  | 'beijing'
  | 'nyc'
  | 'tokyo'
  | 'custom'

export interface ResearchRegionPresetMeta {
  key: Exclude<ResearchRegionPresetKey, 'auto' | 'custom'>
  labelZh: string
  labelEn: string
  shortZh: string
  shortEn: string
  latMin: number
  latMax: number
  lngMin: number
  lngMax: number
  zoom: number
  showNwpuLandmarks: boolean
}

export const RESEARCH_REGION_PRESETS: Record<
  Exclude<ResearchRegionPresetKey, 'auto' | 'custom'>,
  ResearchRegionPresetMeta
> = {
  changan: {
    key: 'changan',
    labelZh: '西工大 · 长安校区 (西安)',
    labelEn: "NWPU · Chang'an Campus (Xi'an)",
    shortZh: '西工大 · 长安校区',
    shortEn: "NWPU Chang'an",
    latMin: 34.028,
    latMax: 34.04,
    lngMin: 108.758,
    lngMax: 108.774,
    zoom: 16,
    showNwpuLandmarks: true
  },
  youyi: {
    key: 'youyi',
    labelZh: '西工大 · 友谊校区 (西安)',
    labelEn: "NWPU · Youyi Campus (Xi'an)",
    shortZh: '西工大 · 友谊校区',
    shortEn: 'NWPU Youyi',
    latMin: 34.238,
    latMax: 34.25,
    lngMin: 108.908,
    lngMax: 108.922,
    zoom: 16,
    showNwpuLandmarks: true
  },
  beijing: {
    key: 'beijing',
    labelZh: '北京市区 · 海淀/中关村 (GeoLife)',
    labelEn: 'Beijing · Haidian / Zhongguancun (GeoLife)',
    shortZh: '北京市区 · 海淀/中关村',
    shortEn: 'Beijing Haidian',
    latMin: 39.94,
    latMax: 40.02,
    lngMin: 116.28,
    lngMax: 116.38,
    zoom: 13,
    showNwpuLandmarks: false
  },
  nyc: {
    key: 'nyc',
    labelZh: '纽约 · 曼哈顿 (Foursquare)',
    labelEn: 'New York · Manhattan (Foursquare)',
    shortZh: '纽约 · 曼哈顿',
    shortEn: 'NYC Manhattan',
    latMin: 40.71,
    latMax: 40.79,
    lngMin: -74.015,
    lngMax: -73.95,
    zoom: 13,
    showNwpuLandmarks: false
  },
  tokyo: {
    key: 'tokyo',
    labelZh: '东京 · 涩谷/新宿',
    labelEn: 'Tokyo · Shibuya / Shinjuku',
    shortZh: '东京 · 涩谷/新宿',
    shortEn: 'Tokyo Shibuya',
    latMin: 35.65,
    latMax: 35.71,
    lngMin: 139.68,
    lngMax: 139.75,
    zoom: 13,
    showNwpuLandmarks: false
  }
}

export interface PresetOptionMeta {
  value: string
  label: string
  labelEn: string
  shortLabel: string
  description: string
  descriptionEn: string
  defaultTasks: number
  defaultParticipants: number
}

export const SYNTHETIC_PRESETS: PresetOptionMeta[] = [
  {
    value: 'CAMPUS_MCS',
    label: '校园噪声监测 (CAMPUS_MCS)',
    labelEn: 'Campus Noise Sensing (CAMPUS_MCS)',
    shortLabel: '校园噪声监测',
    description: '标准校园群智感知基准场景（多技能 + 空间半径）',
    descriptionEn: 'Standard campus MCS benchmark (multi-skill + spatial radius)',
    defaultTasks: 15,
    defaultParticipants: 20
  },
  {
    value: 'HETERO_COLLAB',
    label: '人-机-物异构协同 (HETERO_COLLAB)',
    labelEn: 'Human-UAV-Vehicle Collab (HETERO_COLLAB)',
    shortLabel: '人-机-物异构协同',
    description: '行人 + 无人机 UAV + 车载节点协同调度与电量约束压测',
    descriptionEn: 'Heterogeneous HUMAN + UAV + VEHICLE scheduling with battery constraints',
    defaultTasks: 16,
    defaultParticipants: 24
  },
  {
    value: 'MULTI_SKILL',
    label: '多技能协同采集 (MULTI_SKILL)',
    labelEn: 'Multi-Skill Sensing (MULTI_SKILL)',
    shortLabel: '多技能协同',
    description: '复合技能覆盖与高技能门槛任务分配',
    descriptionEn: 'Composite skill coverage and high-threshold task allocation',
    defaultTasks: 15,
    defaultParticipants: 22
  },
  {
    value: 'DAG_WORKFLOW',
    label: 'DAG 任务依赖流 (DAG_WORKFLOW)',
    labelEn: 'DAG Dependency Workflow (DAG_WORKFLOW)',
    shortLabel: 'DAG 依赖流',
    description: '有向无环图前后置任务依赖调度验证',
    descriptionEn: 'Directed acyclic graph precedence-constrained scheduling',
    defaultTasks: 14,
    defaultParticipants: 20
  },
  {
    value: 'ROBUST_STRESS',
    label: '抗爽约与造假压测 (ROBUST_STRESS)',
    labelEn: 'Dropout & Noise Stress (ROBUST_STRESS)',
    shortLabel: '抗爽约压测',
    description: '低可靠度工人与恶意上报噪声压力测试',
    descriptionEn: 'Low-reliability workers and malicious submission noise stress test',
    defaultTasks: 16,
    defaultParticipants: 24
  },
  {
    value: 'CLUSTERED_HOTSPOTS',
    label: '城市热点聚集场景 (CLUSTERED_HOTSPOTS)',
    labelEn: 'Urban Clustered Hotspots (CLUSTERED_HOTSPOTS)',
    shortLabel: '热点聚集场景',
    description: '高斯热点空间分布下的负载均衡与旅行距离优化',
    descriptionEn: 'Gaussian hotspot spatial clusters for load balance and travel optimization',
    defaultTasks: 18,
    defaultParticipants: 24
  }
]

export interface ResearchNodeMeta {
  nodeType: NodeType
  label: string
  labelEn: string
  shortLabel: string
  color: string
  softBg: string
  textClass: string
}

export const RESEARCH_NODE_META: Record<NodeType, ResearchNodeMeta> = {
  HUMAN: {
    nodeType: 'HUMAN',
    label: '行人终端',
    labelEn: 'Human Carrier',
    shortLabel: 'HUMAN',
    color: '#10b981',
    softBg: 'rgba(16, 185, 129, 0.12)',
    textClass: 'text-emerald-600 dark:text-emerald-400'
  },
  UAV: {
    nodeType: 'UAV',
    label: '无人机 UAV',
    labelEn: 'Drone UAV',
    shortLabel: 'UAV',
    color: '#2563eb',
    softBg: 'rgba(37, 99, 235, 0.12)',
    textClass: 'text-blue-600 dark:text-blue-400'
  },
  VEHICLE: {
    nodeType: 'VEHICLE',
    label: '车载节点',
    labelEn: 'Vehicle Node',
    shortLabel: 'VEHICLE',
    color: '#f59e0b',
    softBg: 'rgba(245, 158, 11, 0.12)',
    textClass: 'text-amber-600 dark:text-amber-400'
  }
}

export interface SweepDimensionMeta {
  value: string
  label: string
  labelEn: string
  aliasLabel: string
  aliasLabelEn: string
  defaultValues: string
  unit: string
  hint: string
  hintEn: string
  suggestNoise?: boolean
}

export const SWEEP_DIMENSIONS: SweepDimensionMeta[] = [
  {
    value: 'PARTICIPANT_COUNT',
    label: '工人数 (PARTICIPANT_COUNT)',
    labelEn: 'Participant Count (PARTICIPANT_COUNT)',
    aliasLabel: '工人数',
    aliasLabelEn: 'Participants',
    defaultValues: '10, 20, 30, 40',
    unit: 'workers',
    hint: '单位：名工人（建议 3–6 个梯度，观察规模扩展性）',
    hintEn: 'Unit: workers (3–6 steps recommended for scalability curves)'
  },
  {
    value: 'TASK_COUNT',
    label: '任务数 (TASK_COUNT)',
    labelEn: 'Task Count (TASK_COUNT)',
    aliasLabel: '任务数',
    aliasLabelEn: 'Tasks',
    defaultValues: '8, 14, 20, 26',
    unit: 'tasks',
    hint: '单位：个任务（考察高负载下的分配率与均衡度）',
    hintEn: 'Unit: tasks (evaluates allocation rate & fairness under load)'
  },
  {
    value: 'MALICIOUS_RATIO',
    label: '恶意造假比例 (MALICIOUS_RATIO)',
    labelEn: 'Malicious Ratio (MALICIOUS_RATIO)',
    aliasLabel: '噪声/造假比例',
    aliasLabelEn: 'Malicious Ratio',
    defaultValues: '0.0, 0.1, 0.2, 0.3, 0.4',
    unit: 'ratio',
    hint: '恶意造假比例 0.0–0.5（自动建议开启噪声以评测真值 MAE）',
    hintEn: 'Malicious ratio 0.0–0.5 (auto-enables noise to measure Truth MAE)',
    suggestNoise: true
  },
  {
    value: 'RELIABILITY_FLOOR',
    label: '工人最低可靠度 (RELIABILITY_FLOOR)',
    labelEn: 'Reliability Floor (RELIABILITY_FLOOR)',
    aliasLabel: '可靠度下限',
    aliasLabelEn: 'Reliability Floor',
    defaultValues: '0.3, 0.5, 0.7, 0.9',
    unit: 'prob',
    hint: '工人最低履约概率 0.1–1.0（验证抗爽约鲁棒算法优势）',
    hintEn: 'Min worker fulfillment prob 0.1–1.0 (tests dropout robustness)'
  },
  {
    value: 'BUDGET_SCALE',
    label: '预算宽松倍率 (BUDGET_SCALE)',
    labelEn: 'Budget Scale (BUDGET_SCALE)',
    aliasLabel: '预算倍率',
    aliasLabelEn: 'Budget Scale',
    defaultValues: '0.5, 0.8, 1.0, 1.3, 1.6',
    unit: 'x',
    hint: '预算倍率 0.5x–2.0x（观察成本约束与拍卖机制变化）',
    hintEn: 'Budget multiplier 0.5x–2.0x (cost constraints & auction behavior)'
  },
  {
    value: 'TIME_SLOTS',
    label: '动态时间片数 (TIME_SLOTS)',
    labelEn: 'Time Slots (TIME_SLOTS)',
    aliasLabel: '动态时间片',
    aliasLabelEn: 'Time Slots',
    defaultValues: '1, 2, 3, 4, 5',
    unit: 'slots',
    hint: '动态到达时间片数（扫描时覆盖基准时间片配置）',
    hintEn: 'Dynamic arrival time slots (overrides base slot setting)'
  },
  {
    value: 'PRIVACY_EPSILON',
    label: '地理差分隐私 ε (PRIVACY_EPSILON)',
    labelEn: 'Geo-DP Epsilon ε (PRIVACY_EPSILON)',
    aliasLabel: '隐私预算 ε',
    aliasLabelEn: 'Privacy Budget ε',
    defaultValues: '0.1, 0.25, 0.5, 1.0, 2.0, 5.0',
    unit: 'eps',
    hint: '隐私预算 ε 越小保护越强，平面拉普拉斯理论扰动 E[r] = 2/ε',
    hintEn: 'Smaller ε gives stronger privacy; planar Laplace E[r] = 2/ε'
  }
]

export type ResearchMetricKey =
  | 'assignmentRate'
  | 'completionRate'
  | 'totalTravelDistance'
  | 'totalCost'
  | 'workloadGini'
  | 'truthMae'
  | 'runtimeMillis'
  | 'meanPerturbationDistance'

export interface MetricMeta {
  key: ResearchMetricKey
  label: string
  labelEn: string
  shortLabel: string
  shortLabelEn: string
  unit: string
  higherBetter: boolean
  isPercent?: boolean
  decimals: number
}

export const METRIC_META: Record<ResearchMetricKey, MetricMeta> = {
  assignmentRate: {
    key: 'assignmentRate',
    label: '任务分配率 (%)',
    labelEn: 'Assignment Rate (%)',
    shortLabel: '分配率',
    shortLabelEn: 'Assign%',
    unit: '%',
    higherBetter: true,
    isPercent: true,
    decimals: 1
  },
  completionRate: {
    key: 'completionRate',
    label: '任务完成率 (%)',
    labelEn: 'Completion Rate (%)',
    shortLabel: '完成率',
    shortLabelEn: 'Comp%',
    unit: '%',
    higherBetter: true,
    isPercent: true,
    decimals: 1
  },
  totalTravelDistance: {
    key: 'totalTravelDistance',
    label: '总移动距离',
    labelEn: 'Total Travel Distance',
    shortLabel: '总距离',
    shortLabelEn: 'Distance',
    unit: '',
    higherBetter: false,
    decimals: 2
  },
  totalCost: {
    key: 'totalCost',
    label: '总调度成本 (¥)',
    labelEn: 'Total Cost (¥)',
    shortLabel: '总成本',
    shortLabelEn: 'Cost',
    unit: '¥',
    higherBetter: false,
    decimals: 2
  },
  workloadGini: {
    key: 'workloadGini',
    label: '负载均衡度 (Gini)',
    labelEn: 'Workload Gini',
    shortLabel: 'Gini',
    shortLabelEn: 'Gini',
    unit: '',
    higherBetter: false,
    decimals: 3
  },
  truthMae: {
    key: 'truthMae',
    label: '真值误差 (MAE)',
    labelEn: 'Truth MAE',
    shortLabel: 'MAE',
    shortLabelEn: 'MAE',
    unit: '',
    higherBetter: false,
    decimals: 3
  },
  runtimeMillis: {
    key: 'runtimeMillis',
    label: '算法耗时 (ms)',
    labelEn: 'Runtime (ms)',
    shortLabel: '耗时',
    shortLabelEn: 'Time (ms)',
    unit: 'ms',
    higherBetter: false,
    decimals: 2
  },
  meanPerturbationDistance: {
    key: 'meanPerturbationDistance',
    label: '平均隐私扰动 Δd̄',
    labelEn: 'Mean Perturbation Δd̄',
    shortLabel: '平均扰动',
    shortLabelEn: 'Perturb Δd̄',
    unit: '',
    higherBetter: false,
    decimals: 2
  }
}

export const BENCHMARK_METRIC_KEYS: ResearchMetricKey[] = [
  'completionRate',
  'assignmentRate',
  'totalTravelDistance',
  'totalCost',
  'workloadGini',
  'truthMae',
  'runtimeMillis'
]

export const DEFAULT_SWEEP_ALGOS = [
  'T_Most',
  'STCorrelatedMTA',
  'RobustTA',
  'OnlineMultiSkill',
  'PrivacyTruthfulAuction'
]

// Okabe-Ito colorblind-safe publication palette
export const CHART_PALETTE = [
  '#0072B2',
  '#009E73',
  '#D55E00',
  '#CC79A7',
  '#E69F00',
  '#56B4E9',
  '#7c3aed',
  '#0f766e',
  '#e11d48',
  '#4f46e5',
  '#65a30d',
  '#0284c7',
  '#b45309'
]

export const INCENTIVE_MECHANISM_LABELS: Record<
  string,
  { zh: string; en: string; badge: string; desc: string; descEn: string }
> = {
  StackelbergIncentive: {
    zh: 'Stackelberg 标价机制',
    en: 'Stackelberg Posted Price',
    badge: '领导者-追随者博弈',
    desc: '平台先发布最优标价，工人理性响应，天然满足个体理性与防抬价真实性。',
    descEn: 'Platform posts optimal prices; rational workers respond with natural IR & DSIC guarantees.'
  },
  STACKELBERG_POSTED_PRICE: {
    zh: 'Stackelberg 标价机制',
    en: 'Stackelberg Posted Price',
    badge: '领导者-追随者博弈',
    desc: '平台先发布最优标价，工人理性响应，天然满足个体理性与防抬价真实性。',
    descEn: 'Platform posts optimal prices; rational workers respond with natural IR & DSIC guarantees.'
  },
  PrivacyTruthfulAuction: {
    zh: '隐私真实拍卖 (Myerson 临界支付)',
    en: 'Privacy Truthful Auction (Myerson)',
    badge: '临界值真实拍卖',
    desc: '基于单位成本单调选择与 Myerson 临界支付定价，满足预算可行、IR 与 DSIC。',
    descEn: 'Monotone unit-cost selection with Myerson critical payments, ensuring budget feasibility, IR & DSIC.'
  },
  OnlineDynamicBudget: {
    zh: '在线动态预算激励',
    en: 'Online Dynamic Budget',
    badge: '动态预算调度',
    desc: '面向多时间片动态到达场景的在线预算分配机制。',
    descEn: 'Online budget allocation mechanism for multi-slot dynamic arrivals.'
  },
  FirstPriceBaseline: {
    zh: '第一价格基线（非真实对照）',
    en: 'First-Price Baseline (Non-Truthful)',
    badge: '对照组',
    desc: '按中标者自身报价支付：工人可通过虚报抬高报价套利，用于验证 IC 审计检出能力。',
    descEn: 'Pays winner own bid: workers can overbid for profit, serving as control for IC audit verification.'
  },
  FIRST_PRICE_BASELINE: {
    zh: '第一价格基线（非真实对照）',
    en: 'First-Price Baseline (Non-Truthful)',
    badge: '对照组',
    desc: '按中标者自身报价支付：工人可通过虚报抬高报价套利，用于验证 IC 审计检出能力。',
    descEn: 'Pays winner own bid: workers can overbid for profit, serving as control for IC audit verification.'
  }
}

export interface MetricStat {
  mean: number
  stdDev: number
  min: number
  max: number
  sampleCount: number
}

export interface UnifiedBenchmarkRow {
  algorithmName: string
  paperVenue: string
  seedCount: number
  agg: Record<string, unknown> | null
  raw: SimulationResult | null
}

export interface SweepPointParsed {
  parameterValue: number
  parameterLabel: string
  participantCount: number
  taskCount: number
  timeSlots: number
  algorithmMetrics: Record<string, unknown>[]
}

export interface SweepReportParsed {
  parameter: string
  parameterLabel: string
  parameterUnit: string
  scenarioSource: string
  seeds: number[]
  algorithms: string[]
  points: SweepPointParsed[]
}

export interface PaperAnalysisContext {
  sourceType: 'BENCHMARK' | 'SWEEP' | 'INCENTIVE' | 'PRIVACY_TRADEOFF' | 'LIVE_SNAPSHOT'
  focusMetric?: string
  title: string
  payload: Record<string, unknown> | null
}

export function formatShortVenue(venue?: string | null, year?: number | null): string {
  const cleaned = (venue ?? '')
    .replace(/^(IEEE|ACM)\s+/i, '')
    .trim()
  if (!cleaned) return year ? `'${String(year).slice(-2)}` : ''
  const compact = cleaned.length > 10 ? cleaned.slice(0, 10) : cleaned
  if (year && Number.isFinite(year) && year > 1900) {
    return `${compact}'${String(year).slice(-2)}`
  }
  return compact
}

export function sanitizeSvg(raw?: string | null): string {
  if (!raw) return ''
  return raw
    .replace(/<script[\s\S]*?>[\s\S]*?<\/script>/gi, '')
    .replace(/\son[a-z]+\s*=\s*"[^"]*"/gi, '')
    .replace(/\son[a-z]+\s*=\s*'[^']*'/gi, '')
}

export function downloadTextFile(content: string, filename: string, mimeType = 'text/plain;charset=utf-8'): boolean {
  if (!content || !content.trim()) {
    return false
  }
  const blob = new Blob([content], { type: mimeType })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  return true
}

export function parseNumericList(raw: string): number[] {
  if (!raw || !raw.trim()) return []
  return raw
    .split(/[,，;\s]+/)
    .map((s) => s.trim())
    .filter(Boolean)
    .map((s) => Number(s))
    .filter((n) => Number.isFinite(n))
}

export function formatTimestamp(ts?: number | null): string {
  if (!ts || !Number.isFinite(ts)) return '—'
  const d = new Date(ts)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

export function buildCompactPayload<T extends object>(raw: T | null | undefined): Record<string, unknown> | null {
  if (!raw || typeof raw !== 'object') return null
  const clone: Record<string, unknown> = { ...(raw as Record<string, unknown>) }
  delete clone.svg
  delete clone.svgByMetric
  delete clone.latexByMetric
  return clone
}

function asFiniteNumber(v: unknown): number | null {
  if (typeof v === 'number' && Number.isFinite(v)) return v
  if (typeof v === 'string' && v.trim() !== '') {
    const parsed = Number(v)
    if (Number.isFinite(parsed)) return parsed
  }
  return null
}

function parseMetricSummaryObj(raw: unknown): MetricStat | null {
  if (raw == null) return null
  if (typeof raw === 'number' && Number.isFinite(raw)) {
    return { mean: raw, stdDev: 0, min: raw, max: raw, sampleCount: 1 }
  }
  if (typeof raw === 'object') {
    const rec = raw as Record<string, unknown>
    const mean = asFiniteNumber(rec.mean)
    if (mean === null) return null
    const sampleCount = asFiniteNumber(rec.sampleCount) ?? 1
    if (sampleCount <= 0) return null
    return {
      mean,
      stdDev: asFiniteNumber(rec.stdDev) ?? 0,
      min: asFiniteNumber(rec.min) ?? mean,
      max: asFiniteNumber(rec.max) ?? mean,
      sampleCount
    }
  }
  return null
}

export function extractMetricStat(
  agg: Record<string, unknown> | null,
  raw: SimulationResult | null,
  metric: ResearchMetricKey
): MetricStat | null {
  if (agg && metric in agg) {
    const parsed = parseMetricSummaryObj(agg[metric])
    if (parsed !== null) return parsed
  }
  if (raw && metric in raw) {
    const val = asFiniteNumber((raw as unknown as Record<string, unknown>)[metric])
    if (val !== null) {
      return { mean: val, stdDev: 0, min: val, max: val, sampleCount: 1 }
    }
  }
  return null
}

export function getUnifiedBenchmarkRows(resp: BenchmarkRunResponse | null): UnifiedBenchmarkRow[] {
  if (!resp) return []
  const rawList = Array.isArray(resp.results) ? resp.results : []
  const aggList = Array.isArray(resp.aggregatedResults) ? resp.aggregatedResults : []
  const rawByAlgo = new Map<string, SimulationResult>()
  for (const r of rawList) {
    if (r?.algorithmName && !rawByAlgo.has(r.algorithmName)) {
      rawByAlgo.set(r.algorithmName, r)
    }
  }
  if (aggList.length > 0) {
    return aggList.map((agg) => {
      const name = typeof agg.algorithmName === 'string' ? agg.algorithmName : 'Unknown'
      const venue = typeof agg.paperVenue === 'string' ? agg.paperVenue : ''
      const sc = asFiniteNumber(agg.seedCount) ?? Math.max(1, resp.seeds?.length ?? 1)
      return {
        algorithmName: name,
        paperVenue: venue,
        seedCount: sc,
        agg,
        raw: rawByAlgo.get(name) ?? null
      }
    })
  }
  return rawList.map((raw) => ({
    algorithmName: raw.algorithmName || 'Unknown',
    paperVenue: '',
    seedCount: Math.max(1, resp.seeds?.length ?? 1),
    agg: null,
    raw
  }))
}

export function formatMetricValue(
  stat: MetricStat | null,
  metric: ResearchMetricKey,
  showStd = false
): string {
  if (!stat) return 'N/A'
  const meta = METRIC_META[metric]
  const factor = meta.isPercent ? 100 : 1
  const meanStr = (stat.mean * factor).toFixed(meta.decimals)
  const suffix = meta.isPercent ? '%' : ''
  if (showStd && stat.sampleCount > 1) {
    const sdStr = (stat.stdDev * factor).toFixed(meta.decimals)
    return `${meanStr} ± ${sdStr}${suffix}`
  }
  return `${meanStr}${suffix}`
}

export function buildBenchmarkMarkdownTable(
  rows: UnifiedBenchmarkRow[],
  metrics: ResearchMetricKey[],
  showStd: boolean,
  isEn = false
): string {
  if (rows.length === 0) return ''
  const headers = [
    isEn ? 'Algorithm' : '算法',
    ...metrics.map((m) => (isEn ? METRIC_META[m].shortLabelEn : METRIC_META[m].shortLabel))
  ]
  const sep = ['---', ...metrics.map(() => '---:')]
  const lines = [`| ${headers.join(' | ')} |`, `| ${sep.join(' | ')} |`]
  for (const row of rows) {
    const cells = [
      row.algorithmName,
      ...metrics.map((m) => formatMetricValue(extractMetricStat(row.agg, row.raw, m), m, showStd))
    ]
    lines.push(`| ${cells.join(' | ')} |`)
  }
  return lines.join('\n')
}

export function buildBenchmarkCsvTable(
  rows: UnifiedBenchmarkRow[],
  metrics: ResearchMetricKey[],
  showStd: boolean
): string {
  if (rows.length === 0) return ''
  const escapeCsv = (val: string) => (/[",\n]/.test(val) ? `"${val.replace(/"/g, '""')}"` : val)
  const headers = ['algorithm', ...metrics]
  const lines = [headers.map(escapeCsv).join(',')]
  for (const row of rows) {
    const cells = [
      row.algorithmName,
      ...metrics.map((m) => formatMetricValue(extractMetricStat(row.agg, row.raw, m), m, showStd))
    ]
    lines.push(cells.map(escapeCsv).join(','))
  }
  return lines.join('\n')
}

export function parseSweepReport(rawReport: Record<string, unknown> | null | undefined): SweepReportParsed | null {
  if (!rawReport || typeof rawReport !== 'object') return null
  const rawPoints = Array.isArray(rawReport.points) ? rawReport.points : []
  const points: SweepPointParsed[] = rawPoints.map((pt) => {
    const rec = (pt && typeof pt === 'object' ? pt : {}) as Record<string, unknown>
    const pv = asFiniteNumber(rec.parameterValue) ?? 0
    return {
      parameterValue: pv,
      parameterLabel: typeof rec.parameterLabel === 'string' && rec.parameterLabel ? rec.parameterLabel : String(pv),
      participantCount: asFiniteNumber(rec.participantCount) ?? 0,
      taskCount: asFiniteNumber(rec.taskCount) ?? 0,
      timeSlots: asFiniteNumber(rec.timeSlots) ?? 1,
      algorithmMetrics: Array.isArray(rec.algorithmMetrics)
        ? (rec.algorithmMetrics as Record<string, unknown>[])
        : []
    }
  })

  const seeds = Array.isArray(rawReport.seeds)
    ? rawReport.seeds.map((s) => asFiniteNumber(s)).filter((n): n is number => n !== null)
    : []
  let algorithms = Array.isArray(rawReport.algorithms)
    ? rawReport.algorithms.filter((a): a is string => typeof a === 'string')
    : []
  if (algorithms.length === 0 && points.length > 0) {
    algorithms = points[0].algorithmMetrics
      .map((m) => (typeof m.algorithmName === 'string' ? m.algorithmName : ''))
      .filter(Boolean)
  }

  return {
    parameter: typeof rawReport.parameter === 'string' ? rawReport.parameter : '',
    parameterLabel:
      typeof rawReport.parameterLabel === 'string' && rawReport.parameterLabel
        ? rawReport.parameterLabel
        : typeof rawReport.parameter === 'string'
          ? rawReport.parameter
          : 'Parameter Sweep',
    parameterUnit: typeof rawReport.parameterUnit === 'string' ? rawReport.parameterUnit : '',
    scenarioSource: typeof rawReport.scenarioSource === 'string' ? rawReport.scenarioSource : '',
    seeds,
    algorithms,
    points
  }
}

export function buildScenarioSelectGroups(datasets: DatasetSummary[], isEn = false) {
  const groups: Array<{
    type: 'group'
    label: string
    key: string
    children: Array<{ label: string; value: string }>
  }> = [
    {
      type: 'group',
      label: isEn ? 'Synthetic Research Presets' : '合成科研场景 (Synthetic Presets)',
      key: 'synthetic',
      children: SYNTHETIC_PRESETS.map((p) => ({
        label: isEn ? p.labelEn : p.label,
        value: p.value
      }))
    }
  ]

  if (datasets.length > 0) {
    groups.push({
      type: 'group',
      label: isEn ? 'Real Public Dataset Samples' : '真实公开数据集示范样本 (Real Datasets)',
      key: 'real',
      children: datasets.map((d) => ({
        label: isEn
          ? `Real Sample: ${d.name} (${d.participantCount} workers / ${d.taskCount} tasks)`
          : `真实样本：${d.name} (${d.participantCount}人 / ${d.taskCount}任务)`,
        value: `dataset:${d.id}`
      }))
    })
  }
  return groups
}
