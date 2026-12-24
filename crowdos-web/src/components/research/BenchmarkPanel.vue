<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCard,
  NCheckbox,
  NEmpty,
  NInput,
  NInputNumber,
  NSelect,
  NSpace,
  NTag,
  NTooltip,
  useMessage
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { BenchmarkRunResponse, DatasetSummary } from '@/types/crowdos'
import {
  BENCHMARK_METRIC_KEYS,
  buildCompactPayload,
  buildScenarioSelectGroups,
  downloadTextFile,
  extractMetricStat,
  formatMetricValue,
  getUnifiedBenchmarkRows,
  METRIC_META,
  parseNumericList,
  sanitizeSvg,
  type PaperAnalysisContext,
  type ResearchMetricKey,
  type UnifiedBenchmarkRow
} from './researchUtils'

const props = defineProps<{
  datasets: DatasetSummary[]
}>()

const emit = defineEmits<{
  (e: 'open-analysis', ctx: PaperAnalysisContext, lang?: 'zh' | 'en'): void
}>()

const store = useAppStore()
const message = useMessage()

const running = ref(false)
const result = ref<BenchmarkRunResponse | null>(null)
const activeMetric = ref<ResearchMetricKey>('completionRate')
const chartView = ref<'interactive' | 'pubsvg'>('interactive')
const sortKey = ref<'algorithmName' | ResearchMetricKey>('completionRate')
const sortDir = ref<'asc' | 'desc'>('desc')

const form = reactive({
  source: 'CAMPUS_MCS',
  useCurrentCanvas: false,
  customScale: false,
  workerCount: 20,
  taskCount: 15,
  seedsText: '42, 43, 44',
  timeSlots: 1,
  enableReliability: true,
  enableNoise: false
})

const selectedAlgos = ref<string[]>([])
const initializedSelection = ref(false)

watch(
  () => store.algorithms,
  (list) => {
    if (!initializedSelection.value && list.length > 0) {
      selectedAlgos.value = list.map((a) => a.name)
      initializedSelection.value = true
    }
  },
  { immediate: true }
)

const scenarioOptions = computed(() => buildScenarioSelectGroups(props.datasets))

const parsedSeeds = computed(() => {
  const nums = parseNumericList(form.seedsText).map((n) => Math.round(n))
  return nums.length > 0 ? nums : [42]
})

const algoVenueMap = computed(() => {
  const map = new Map<string, { venue: string; year: number; hasPaper: boolean }>()
  for (const a of store.algorithms) {
    map.set(a.name, { venue: a.venue, year: a.year, hasPaper: a.hasPaperReference })
  }
  return map
})

const unifiedRows = computed<UnifiedBenchmarkRow[]>(() => getUnifiedBenchmarkRows(result.value))

const isMultiSeed = computed(() => {
  if ((result.value?.seeds?.length ?? 0) > 1) return true
  return unifiedRows.value.some((r) => r.seedCount > 1)
})

const columnBest = computed<Partial<Record<ResearchMetricKey, number>>>(() => {
  const best: Partial<Record<ResearchMetricKey, number>> = {}
  for (const m of BENCHMARK_METRIC_KEYS) {
    const vals = unifiedRows.value
      .map((r) => extractMetricStat(r.agg, r.raw, m)?.mean)
      .filter((v): v is number => v !== undefined)
    if (vals.length === 0) continue
    best[m] = METRIC_META[m].higherBetter ? Math.max(...vals) : Math.min(...vals)
  }
  return best
})

const sortedRows = computed<UnifiedBenchmarkRow[]>(() => {
  const list = [...unifiedRows.value]
  const dir = sortDir.value === 'asc' ? 1 : -1
  list.sort((a, b) => {
    if (sortKey.value === 'algorithmName') {
      return a.algorithmName.localeCompare(b.algorithmName) * dir
    }
    const va = extractMetricStat(a.agg, a.raw, sortKey.value)?.mean
    const vb = extractMetricStat(b.agg, b.raw, sortKey.value)?.mean
    if (va === undefined && vb === undefined) return 0
    if (va === undefined) return 1
    if (vb === undefined) return -1
    return (va - vb) * dir
  })
  return list
})

// Inline SVG horizontal bar chart geometry
const SVG_W = 700
const LEFT_W = 175
const RIGHT_W = 128
const TOP_PAD = 28
const ROW_H = 30

const chartRows = computed(() => {
  const metric = activeMetric.value
  const showSd = isMultiSeed.value
  const rows = sortedRows.value.map((r) => {
    const stat = extractMetricStat(r.agg, r.raw, metric)
    const meta = algoVenueMap.value.get(r.algorithmName)
    return {
      name: r.algorithmName,
      hasPaper: Boolean(meta?.hasPaper || r.paperVenue),
      stat
    }
  })
  const valid = rows.map((r) => r.stat).filter((s): s is NonNullable<typeof s> => s !== null)
  const maxVal = Math.max(
    ...valid.map((s) => s.mean + (showSd ? s.stdDev : 0)),
    0.0001
  )
  const bestVal = columnBest.value[metric]
  const barMaxW = SVG_W - LEFT_W - RIGHT_W - 18
  const svgH = Math.max(120, TOP_PAD + rows.length * ROW_H + 14)

  return {
    hasData: valid.length > 0,
    svgH,
    barMaxW,
    items: rows.map((row, idx) => {
      const y = TOP_PAD + idx * ROW_H
      const s = row.stat
      const isBest = s !== null && bestVal !== undefined && Math.abs(s.mean - bestVal) < 1e-9
      const ratio = s !== null ? Math.max(0.015, Math.min(1, s.mean / maxVal)) : 0
      const barW = s !== null ? ratio * barMaxW : 0
      const loX =
        showSd && s && s.stdDev > 0
          ? LEFT_W + (Math.max(0, s.mean - s.stdDev) / maxVal) * barMaxW
          : null
      const hiX =
        showSd && s && s.stdDev > 0
          ? LEFT_W + (Math.min(maxVal, s.mean + s.stdDev) / maxVal) * barMaxW
          : null
      return {
        ...row,
        y,
        isBest,
        barW,
        loX,
        hiX,
        barColor: isBest ? '#10b981' : row.hasPaper ? '#6366f1' : '#38bdf8',
        labelText: formatMetricValue(s, metric, showSd)
      }
    })
  }
})

function toggleAlgo(name: string): void {
  const idx = selectedAlgos.value.indexOf(name)
  if (idx >= 0) {
    selectedAlgos.value.splice(idx, 1)
  } else {
    selectedAlgos.value.push(name)
  }
}

function selectAllAlgos(): void {
  selectedAlgos.value = store.algorithms.map((a) => a.name)
}

function selectPaperAlgos(): void {
  selectedAlgos.value = store.algorithms.filter((a) => a.hasPaperReference).map((a) => a.name)
}

function selectBaselineAlgos(): void {
  selectedAlgos.value = store.algorithms.filter((a) => !a.hasPaperReference).map((a) => a.name)
}

function clearSelectedAlgos(): void {
  selectedAlgos.value = []
}

function toggleSort(key: 'algorithmName' | ResearchMetricKey): void {
  if (sortKey.value === key) {
    sortDir.value = sortDir.value === 'asc' ? 'desc' : 'asc'
  } else {
    sortKey.value = key
    if (key === 'algorithmName') {
      sortDir.value = 'asc'
    } else {
      sortDir.value = METRIC_META[key].higherBetter ? 'desc' : 'asc'
    }
  }
}

function sortIndicator(key: 'algorithmName' | ResearchMetricKey): string {
  if (sortKey.value !== key) return '↕'
  return sortDir.value === 'asc' ? '↑' : '↓'
}

function isBestCell(row: UnifiedBenchmarkRow, metric: ResearchMetricKey): boolean {
  const best = columnBest.value[metric]
  const val = extractMetricStat(row.agg, row.raw, metric)?.mean
  return best !== undefined && val !== undefined && Math.abs(val - best) < 1e-9
}

async function handleRunBenchmark(): Promise<void> {
  if (selectedAlgos.value.length === 0) {
    message.warning('请至少选择 1 个参评算法')
    return
  }
  const seeds = parsedSeeds.value
  const startSeed = seeds[0]
  const seedCount = Math.min(10, Math.max(1, seeds.length))

  running.value = true
  try {
    let useCanvas = form.useCurrentCanvas
    const isDataset = form.source.startsWith('dataset:')

    // If user enabled custom worker/task counts on a synthetic preset, materialize it on canvas first
    if (!useCanvas && !isDataset && form.customScale) {
      await store.loadPreset({
        preset: form.source,
        seed: startSeed,
        tasks: form.taskCount,
        participants: form.workerCount,
        clearExisting: true
      })
      useCanvas = true
    }

    const res = await crowdosApi.runBenchmark({
      algorithms: [...selectedAlgos.value],
      preset: useCanvas || isDataset ? undefined : form.source,
      dataset: !useCanvas && isDataset ? form.source.replace('dataset:', '') : undefined,
      useCurrentCanvas: useCanvas,
      seed: startSeed,
      seedCount,
      timeSlots: form.timeSlots,
      enableReliability: form.enableReliability,
      enableNoise: form.enableNoise,
      metric: activeMetric.value
    })
    result.value = res
    sortKey.value = activeMetric.value
    sortDir.value = METRIC_META[activeMetric.value].higherBetter ? 'desc' : 'asc'
    void store.refreshExperimentRuns()
    message.success(
      `多算法横评完成：共评测 ${getUnifiedBenchmarkRows(res).length} 个算法 × ${res.seeds?.length || seedCount} 组种子`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '运行多算法横评失败')
  } finally {
    running.value = false
  }
}

async function copyText(label: string, text?: string | null): Promise<void> {
  if (!text || !text.trim()) {
    message.warning(`暂无可复制的 ${label}`)
    return
  }
  try {
    await navigator.clipboard.writeText(text)
    message.success(`已复制 ${label}`)
  } catch {
    message.warning('剪贴板未授权，请改用下载导出')
  }
}

function handleDownload(content: string | undefined, filename: string, mime: string, label: string): void {
  if (content && downloadTextFile(content, filename, mime)) {
    message.success(`已导出 ${label}`)
  } else {
    message.warning(`暂无可导出的 ${label}`)
  }
}

function triggerPaperAnalysis(lang: 'zh' | 'en'): void {
  if (!result.value) return
  emit(
    'open-analysis',
    {
      sourceType: 'BENCHMARK',
      focusMetric: activeMetric.value,
      title: `${result.value.scenarioName || 'Multi-Algorithm'} Benchmark Analysis`,
      payload: buildCompactPayload(result.value)
    },
    lang
  )
}
</script>

<template>
  <div class="space-y-4">
    <!-- Configuration Card -->
    <NCard size="small" class="rounded-xl">
      <div class="space-y-3">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 class="text-sm font-bold m-0">📊 {{ store.algorithms.length || 15 }} 算法多种子横向评测 (Mean ± SD)</h3>
            <p class="text-xs text-slate-500 dark:text-slate-400 m-0 mt-0.5">
              在确定性随机种子下公平对比西工大顶刊论文算法与经典基线，支持一键导出 LaTeX 三线表、BibTeX、SVG 与 AI 论文结论
            </p>
          </div>
          <NButton
            type="primary"
            size="small"
            :loading="running"
            @click="handleRunBenchmark"
          >
            🚀 运行多种子横评 ({{ selectedAlgos.length }} 算法)
          </NButton>
        </div>

        <div class="grid grid-cols-1 md:grid-cols-12 gap-2.5 items-end">
          <div class="md:col-span-4">
            <label class="block text-[11px] text-slate-500 mb-1">评测场景 / 真实数据集</label>
            <NSelect
              v-model:value="form.source"
              :options="scenarioOptions"
              size="small"
              :disabled="form.useCurrentCanvas"
            />
          </div>

          <div class="md:col-span-4">
            <div class="flex items-center justify-between mb-1">
              <label class="text-[11px] text-slate-500">确定性种子序列 (逗号分隔)</label>
              <div class="flex gap-1.5 text-[11px]">
                <button
                  type="button"
                  class="text-sky-500 hover:underline"
                  @click="form.seedsText = '42'"
                >
                  1组
                </button>
                <button
                  type="button"
                  class="text-sky-500 hover:underline"
                  @click="form.seedsText = '42, 43, 44'"
                >
                  3组
                </button>
                <button
                  type="button"
                  class="text-sky-500 hover:underline"
                  @click="form.seedsText = '42, 43, 44, 45, 46'"
                >
                  5组
                </button>
              </div>
            </div>
            <NInput
              v-model:value="form.seedsText"
              size="small"
              class="crowdos-mono"
              placeholder="例如：42, 43, 44"
            />
          </div>

          <div class="md:col-span-2">
            <label class="block text-[11px] text-slate-500 mb-1">时间片数</label>
            <NInputNumber v-model:value="form.timeSlots" size="small" :min="1" :max="10" />
          </div>

          <div class="md:col-span-2">
            <label class="block text-[11px] text-slate-500 mb-1">已解析种子</label>
            <div class="text-xs crowdos-mono text-sky-600 dark:text-sky-400 truncate py-1">
              {{ parsedSeeds.length }} 组 (start={{ parsedSeeds[0] }})
            </div>
          </div>
        </div>

        <!-- Toggles & Optional Custom Scale -->
        <div class="flex flex-wrap items-center gap-x-4 gap-y-2 text-xs">
          <NCheckbox v-model:checked="form.useCurrentCanvas">使用上方当前地图画布评测</NCheckbox>
          <NCheckbox v-model:checked="form.enableReliability">模拟工人履约可靠度 (爽约)</NCheckbox>
          <NCheckbox v-model:checked="form.enableNoise">注入恶意造假噪声 (评测 MAE)</NCheckbox>
          <NCheckbox
            v-if="!form.useCurrentCanvas && !form.source.startsWith('dataset:')"
            v-model:checked="form.customScale"
          >
            自定义节点/任务规模
          </NCheckbox>
          <template v-if="form.customScale && !form.useCurrentCanvas && !form.source.startsWith('dataset:')">
            <NInputNumber v-model:value="form.workerCount" size="tiny" class="w-28" :min="4" :max="200">
              <template #prefix>工人:</template>
            </NInputNumber>
            <NInputNumber v-model:value="form.taskCount" size="tiny" class="w-28" :min="4" :max="200">
              <template #prefix>任务:</template>
            </NInputNumber>
          </template>
        </div>

        <!-- Algorithm Multi-Select Chips -->
        <div class="pt-2 border-t border-slate-100 dark:border-slate-800/80 space-y-2">
          <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
            <span class="font-medium text-slate-600 dark:text-slate-300">
              参评算法多选（已选 {{ selectedAlgos.length }} / {{ store.algorithms.length }} · ★ 为已核验 @PaperReference 论文算法）
            </span>
            <NSpace :size="8">
              <button type="button" class="text-sky-500 hover:underline" @click="selectAllAlgos">
                全选
              </button>
              <button type="button" class="text-amber-500 hover:underline" @click="selectPaperAlgos">
                仅顶刊论文 (6)
              </button>
              <button type="button" class="text-slate-500 hover:underline" @click="selectBaselineAlgos">
                仅基线/扩展
              </button>
              <button type="button" class="text-rose-500 hover:underline" @click="clearSelectedAlgos">
                清空
              </button>
            </NSpace>
          </div>
          <div class="flex flex-wrap gap-1.5">
            <NTooltip
              v-for="algo in store.algorithms"
              :key="algo.name"
              trigger="hover"
              :delay="250"
            >
              <template #trigger>
                <button
                  type="button"
                  class="px-2.5 py-1 rounded-lg text-xs border transition-all flex items-center gap-1"
                  :class="
                    selectedAlgos.includes(algo.name)
                      ? algo.hasPaperReference
                        ? 'bg-indigo-600/90 text-white border-indigo-500 shadow-sm'
                        : 'bg-sky-600/90 text-white border-sky-500 shadow-sm'
                      : 'bg-slate-50 dark:bg-slate-900 text-slate-600 dark:text-slate-300 border-slate-200 dark:border-slate-700 hover:border-sky-400'
                  "
                  @click="toggleAlgo(algo.name)"
                >
                  <span v-if="algo.hasPaperReference" class="text-amber-300">★</span>
                  <span>{{ algo.name }}</span>
                  <span
                    v-if="algo.hasPaperReference && algo.venue"
                    class="text-[10px] opacity-80"
                  >
                    ({{ algo.venue }})
                  </span>
                </button>
              </template>
              <div class="max-w-xs text-xs space-y-0.5">
                <div class="font-bold">{{ algo.name }}</div>
                <div v-if="algo.hasPaperReference" class="text-amber-300">
                  {{ algo.venue }} {{ algo.year }} · {{ algo.paperTitle }}
                </div>
                <div>{{ algo.summary }}</div>
              </div>
            </NTooltip>
          </div>
        </div>
      </div>
    </NCard>

    <!-- Results Area -->
    <NEmpty
      v-if="!result"
      description="配置场景、确定性种子与参评算法后，点击「运行多种子横评」生成可排序指标表、交互矢量图与学术论文导出"
      class="py-12"
    />

    <NCard v-else size="small" class="rounded-xl space-y-4">
      <div class="space-y-4">
        <!-- Result Header & 1-Click Academic Exports -->
        <div class="flex flex-wrap items-center justify-between gap-2 pb-2.5 border-b border-slate-200 dark:border-slate-800">
          <div>
            <div class="text-sm font-bold text-slate-900 dark:text-slate-100">
              评测结果 · {{ result.scenarioName }}
            </div>
            <div class="text-xs text-slate-500 crowdos-mono mt-0.5">
              Seeds: [{{ (result.seeds?.length ? result.seeds : [result.seed]).join(', ') }}] ·
              {{ unifiedRows.length }} 算法 · {{ isMultiSeed ? 'Mean ± SD' : '单次确定性运行' }}
            </div>
          </div>

          <NSpace :size="6" :wrap="true">
            <NButton size="tiny" secondary @click="copyText('Markdown 表格', result.markdown)">
              📋 复制 Markdown
            </NButton>
            <NButton
              size="tiny"
              secondary
              @click="handleDownload(result.csv, `crowdos-benchmark-${result.scenarioName}.csv`, 'text/csv;charset=utf-8', 'CSV')"
            >
              ⬇ CSV
            </NButton>
            <NButton size="tiny" secondary @click="copyText('LaTeX 三线表', crowdosApi.exportLatex(result))">
              📄 复制 LaTeX
            </NButton>
            <NButton
              size="tiny"
              secondary
              @click="handleDownload(crowdosApi.exportLatex(result), `crowdos-benchmark-${result.scenarioName}.tex`, 'application/x-tex;charset=utf-8', 'LaTeX (.tex)')"
            >
              ⬇ .tex
            </NButton>
            <NButton size="tiny" secondary @click="copyText('BibTeX 引用', crowdosApi.exportBibtex(result))">
              📚 复制 BibTeX
            </NButton>
            <NButton
              size="tiny"
              type="info"
              secondary
              @click="handleDownload(crowdosApi.exportSvg(result), `crowdos-benchmark-${result.scenarioName}.svg`, 'image/svg+xml;charset=utf-8', '出版级 SVG')"
            >
              🖼 下载 SVG
            </NButton>
            <NButton size="tiny" type="primary" @click="triggerPaperAnalysis('zh')">
              📝 AI 论文结论 (中文)
            </NButton>
            <NButton size="tiny" type="primary" secondary @click="triggerPaperAnalysis('en')">
              📝 AI Conclusion (EN)
            </NButton>
          </NSpace>
        </div>

        <!-- Metric Switcher & Chart View Toggle -->
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex flex-wrap gap-1.5">
            <button
              v-for="m in BENCHMARK_METRIC_KEYS"
              :key="m"
              type="button"
              class="px-2.5 py-1 rounded-full text-xs border transition-colors"
              :class="
                activeMetric === m
                  ? 'bg-sky-600 text-white border-sky-500 font-medium'
                  : 'border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:border-sky-400'
              "
              @click="activeMetric = m"
            >
              {{ METRIC_META[m].shortLabel }}
              <span class="opacity-75">{{ METRIC_META[m].higherBetter ? '↑' : '↓' }}</span>
            </button>
          </div>

          <div class="inline-flex rounded-lg border border-slate-200 dark:border-slate-700 overflow-hidden text-xs">
            <button
              type="button"
              class="px-2.5 py-1"
              :class="chartView === 'interactive' ? 'bg-sky-600 text-white' : 'text-slate-500'"
              @click="chartView = 'interactive'"
            >
              交互图 (±SD)
            </button>
            <button
              type="button"
              class="px-2.5 py-1"
              :class="chartView === 'pubsvg' ? 'bg-sky-600 text-white' : 'text-slate-500'"
              @click="chartView = 'pubsvg'"
            >
              出版级原图 SVG
            </button>
          </div>
        </div>

        <!-- Inline SVG Comparison Chart -->
        <div
          v-if="chartView === 'interactive'"
          class="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-950 p-3 overflow-x-auto"
        >
          <div v-if="!chartRows.hasData" class="py-8 text-center text-xs text-slate-500">
            当前评测未产生「{{ METRIC_META[activeMetric].label }}」数据（例如未勾选“注入恶意造假噪声”时无 MAE）。
          </div>
          <svg
            v-else
            :viewBox="`0 0 ${SVG_W} ${chartRows.svgH}`"
            class="w-full min-w-[540px] h-auto block"
            role="img"
            :aria-label="`多算法横评指标图 - ${METRIC_META[activeMetric].label}`"
          >
            <text x="10" y="18" font-size="11.5" font-weight="600" fill="#94a3b8">
              {{ METRIC_META[activeMetric].label }}
              ({{ METRIC_META[activeMetric].higherBetter ? '↑ 越高越优' : '↓ 越低越优' }})
              {{ isMultiSeed ? ' · 误差棒 = ±1 SD' : '' }}
            </text>
            <g v-for="item in chartRows.items" :key="item.name">
              <text
                :x="LEFT_W - 10"
                :y="item.y + 15"
                text-anchor="end"
                font-size="11.5"
                :font-weight="item.isBest ? '700' : '500'"
                fill="currentColor"
                class="text-slate-700 dark:text-slate-200"
              >
                {{ item.isBest ? '★ ' : '' }}{{ item.name }}
              </text>
              <rect
                :x="LEFT_W"
                :y="item.y + 4"
                :width="chartRows.barMaxW"
                height="16"
                rx="4"
                fill="rgba(148,163,184,0.14)"
              />
              <rect
                v-if="item.barW > 0"
                :x="LEFT_W"
                :y="item.y + 4"
                :width="item.barW"
                height="16"
                rx="4"
                :fill="item.barColor"
              />
              <!-- Error Whisker (±1 SD) -->
              <g
                v-if="item.loX !== null && item.hiX !== null"
                stroke="currentColor"
                class="text-slate-900 dark:text-slate-100"
                stroke-width="1.5"
              >
                <line :x1="item.loX" :y1="item.y + 12" :x2="item.hiX" :y2="item.y + 12" />
                <line :x1="item.loX" :y1="item.y + 8" :x2="item.loX" :y2="item.y + 16" />
                <line :x1="item.hiX" :y1="item.y + 8" :x2="item.hiX" :y2="item.y + 16" />
              </g>
              <text
                :x="LEFT_W + chartRows.barMaxW + 8"
                :y="item.y + 16"
                font-size="11"
                class="crowdos-mono"
                :font-weight="item.isBest ? '700' : '500'"
                :fill="item.isBest ? '#10b981' : '#94a3b8'"
              >
                {{ item.labelText }}
              </text>
            </g>
          </svg>
        </div>

        <div
          v-else
          class="crowdos-svg-stage bg-white rounded-xl p-3 border border-slate-200"
          v-html="sanitizeSvg(result.svg)"
        />

        <!-- Sortable Metrics Table -->
        <div class="overflow-x-auto">
          <table class="w-full text-xs text-left border-collapse">
            <thead>
              <tr class="border-b border-slate-200 dark:border-slate-700 text-slate-500 select-none">
                <th
                  class="py-2 px-2 cursor-pointer hover:text-sky-500"
                  @click="toggleSort('algorithmName')"
                >
                  算法名称 {{ sortIndicator('algorithmName') }}
                </th>
                <th class="py-2 px-2">论文出处</th>
                <th
                  v-for="m in BENCHMARK_METRIC_KEYS"
                  :key="`th-${m}`"
                  class="py-2 px-2 cursor-pointer hover:text-sky-500 whitespace-nowrap"
                  @click="toggleSort(m)"
                >
                  {{ METRIC_META[m].shortLabel }} {{ sortIndicator(m) }}
                </th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="row in sortedRows"
                :key="row.algorithmName"
                class="border-b border-slate-100 dark:border-slate-800/70 hover:bg-slate-50 dark:hover:bg-slate-800/40 transition-colors"
                :class="isBestCell(row, activeMetric) ? 'bg-emerald-500/5' : ''"
              >
                <td class="py-2 px-2 font-semibold whitespace-nowrap">
                  {{ row.algorithmName }}
                </td>
                <td class="py-2 px-2 whitespace-nowrap">
                  <NTag
                    v-if="algoVenueMap.get(row.algorithmName)?.hasPaper || row.paperVenue"
                    size="tiny"
                    type="warning"
                    :bordered="false"
                  >
                    {{
                      row.paperVenue ||
                      `${algoVenueMap.get(row.algorithmName)?.venue ?? ''} ${algoVenueMap.get(row.algorithmName)?.year ?? ''}`
                    }}
                  </NTag>
                  <span v-else class="text-slate-400">Baseline</span>
                </td>
                <td
                  v-for="m in BENCHMARK_METRIC_KEYS"
                  :key="`td-${row.algorithmName}-${m}`"
                  class="py-2 px-2 crowdos-mono whitespace-nowrap"
                  :class="isBestCell(row, m) ? 'text-emerald-500 font-bold' : ''"
                >
                  {{ formatMetricValue(extractMetricStat(row.agg, row.raw, m), m, isMultiSeed) }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </NCard>
  </div>
</template>
