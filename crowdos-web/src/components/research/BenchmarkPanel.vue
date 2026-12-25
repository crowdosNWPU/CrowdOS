<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCheckbox,
  NEmpty,
  NInput,
  NInputNumber,
  NSelect,
  NTooltip,
  useMessage
} from 'naive-ui'
import {
  ArrowDown,
  ArrowUp,
  ArrowUpDown,
  BarChart3,
  BookOpen,
  Check,
  Copy,
  Download,
  FileCode2,
  Image as ImageIcon,
  Play,
  Sparkles,
  Table2
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type { BenchmarkRunResponse, DatasetSummary } from '@/types/crowdos'
import {
  BENCHMARK_METRIC_KEYS,
  buildBenchmarkCsvTable,
  buildBenchmarkMarkdownTable,
  buildCompactPayload,
  buildScenarioSelectGroups,
  downloadTextFile,
  extractMetricStat,
  formatMetricValue,
  formatShortVenue,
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
const { t, isEn } = useI18n()

const running = ref(false)
const result = ref<BenchmarkRunResponse | null>(null)
const activeMetric = ref<ResearchMetricKey>('completionRate')
const chartView = ref<'interactive' | 'pubsvg'>('interactive')
const sortKey = ref<'algorithmName' | ResearchMetricKey>('completionRate')
const sortDir = ref<'asc' | 'desc'>('desc')

const chartViewOptions = computed<SegmentedOption[]>(() => [
  { value: 'interactive', label: t('交互图 (±SD)', 'Interactive (±SD)') },
  { value: 'pubsvg', label: t('出版级原图 SVG', 'Publication SVG') }
])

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

const scenarioOptions = computed(() => buildScenarioSelectGroups(props.datasets, isEn.value))

const paperAlgoCount = computed(
  () => store.algorithms.filter((a) => a.hasPaperReference).length
)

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

function metricLabel(m: ResearchMetricKey): string {
  return isEn.value ? METRIC_META[m].labelEn : METRIC_META[m].label
}

function metricShortLabel(m: ResearchMetricKey): string {
  return isEn.value ? METRIC_META[m].shortLabelEn : METRIC_META[m].shortLabel
}

// Inline SVG horizontal bar chart geometry (Okabe-Ito colorblind-safe palette)
const SVG_W = 720
const LEFT_W = 180
const RIGHT_W = 132
const TOP_PAD = 30
const ROW_H = 31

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
  const svgH = Math.max(128, TOP_PAD + rows.length * ROW_H + 16)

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
        // Okabe-Ito: Emerald best, Cobalt paper, Sky baseline
        barColor: isBest ? '#009E73' : row.hasPaper ? '#0072B2' : '#56B4E9',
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

function isBestCell(row: UnifiedBenchmarkRow, metric: ResearchMetricKey): boolean {
  const best = columnBest.value[metric]
  const val = extractMetricStat(row.agg, row.raw, metric)?.mean
  return best !== undefined && val !== undefined && Math.abs(val - best) < 1e-9
}

function resolveVenueBadge(row: UnifiedBenchmarkRow): string {
  const meta = algoVenueMap.value.get(row.algorithmName)
  if (meta?.hasPaper) {
    return formatShortVenue(meta.venue, meta.year)
  }
  if (row.paperVenue) {
    return row.paperVenue.replace(/^(IEEE|ACM)\s+/i, '').trim()
  }
  return ''
}

function getMarkdownPayload(): string {
  const raw = result.value?.markdown
  if (raw && raw.trim()) return raw
  return buildBenchmarkMarkdownTable(sortedRows.value, BENCHMARK_METRIC_KEYS, isMultiSeed.value, isEn.value)
}

function getCsvPayload(): string {
  const raw = result.value?.csv
  if (raw && raw.trim()) return raw
  return buildBenchmarkCsvTable(sortedRows.value, BENCHMARK_METRIC_KEYS, isMultiSeed.value)
}

async function handleRunBenchmark(): Promise<void> {
  if (selectedAlgos.value.length === 0) {
    message.warning(t('请至少选择 1 个参评算法', 'Select at least 1 algorithm'))
    return
  }
  const seeds = parsedSeeds.value
  const startSeed = seeds[0]
  const seedCount = Math.min(10, Math.max(1, seeds.length))

  running.value = true
  try {
    let useCanvas = form.useCurrentCanvas
    const isDataset = form.source.startsWith('dataset:')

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
      t(
        `多算法横评完成：共评测 ${getUnifiedBenchmarkRows(res).length} 个算法 × ${res.seeds?.length || seedCount} 组种子`,
        `Benchmark done: ${getUnifiedBenchmarkRows(res).length} algorithms × ${res.seeds?.length || seedCount} seeds`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('运行多算法横评失败', 'Benchmark failed'))
  } finally {
    running.value = false
  }
}

async function copyText(label: string, text?: string | null): Promise<void> {
  if (!text || !text.trim()) {
    message.warning(t(`暂无可复制的 ${label}`, `No ${label} available to copy`))
    return
  }
  try {
    await navigator.clipboard.writeText(text)
    message.success(t(`已复制 ${label}`, `Copied ${label}`))
  } catch {
    message.warning(t('剪贴板未授权，请改用下载导出', 'Clipboard unavailable; use download instead'))
  }
}

function handleDownload(content: string | undefined, filename: string, mime: string, label: string): void {
  if (content && downloadTextFile(content, filename, mime)) {
    message.success(t(`已导出 ${label}`, `Exported ${label}`))
  } else {
    message.warning(t(`暂无可导出的 ${label}`, `No ${label} available to export`))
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
  <div class="space-y-5">
    <!-- W&B Benchmark Configuration Card -->
    <section class="crowdos-surface-card p-5 space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="flex items-start gap-2.5">
          <div class="w-8 h-8 rounded-lg bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0 mt-0.5">
            <BarChart3 class="w-4 h-4" :stroke-width="1.8" />
          </div>
          <div>
            <h3 class="text-[15px] font-semibold tracking-tight text-[var(--crowdos-text)] m-0">
              {{ t('多算法多种子横向评测 (Mean ± SD)', 'Multi-Algorithm Multi-Seed Benchmark (Mean ± SD)') }}
            </h3>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                t(
                  '在确定性随机种子下公平对比顶刊论文算法与经典基线，一键导出 Markdown、CSV、LaTeX 三线表、BibTeX 与出版级 SVG',
                  'Fair deterministic multi-seed comparison across verified paper algorithms & baselines with 1-click Markdown, CSV, LaTeX, BibTeX & SVG exports'
                )
              }}
            </p>
          </div>
        </div>
        <NButton
          type="primary"
          size="small"
          :loading="running"
          @click="handleRunBenchmark"
        >
          <template #icon>
            <Play class="w-3.5 h-3.5" :stroke-width="1.85" />
          </template>
          {{ t(`运行多种子横评 (${selectedAlgos.length} 算法)`, `Run Benchmark (${selectedAlgos.length} algos)`) }}
        </NButton>
      </div>

      <!-- Parameters Grid -->
      <div class="grid grid-cols-1 md:grid-cols-12 gap-3.5 items-end">
        <div class="md:col-span-4">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('评测场景 / 真实数据集', 'Scenario / Real Dataset') }}
          </label>
          <NSelect
            v-model:value="form.source"
            :options="scenarioOptions"
            size="small"
            :disabled="form.useCurrentCanvas"
          />
        </div>

        <div class="md:col-span-4">
          <div class="flex items-center justify-between mb-1.5">
            <label class="text-[11px] font-medium text-[var(--crowdos-text-muted)]">
              {{ t('确定性种子序列 (逗号分隔)', 'Deterministic Seeds (comma-separated)') }}
            </label>
            <div class="flex gap-2 text-[11px]">
              <button
                type="button"
                class="text-[var(--crowdos-accent)] hover:underline cursor-pointer bg-transparent border-0 p-0"
                @click="form.seedsText = '42'"
              >
                {{ t('1组', '1x') }}
              </button>
              <button
                type="button"
                class="text-[var(--crowdos-accent)] hover:underline cursor-pointer bg-transparent border-0 p-0"
                @click="form.seedsText = '42, 43, 44'"
              >
                {{ t('3组', '3x') }}
              </button>
              <button
                type="button"
                class="text-[var(--crowdos-accent)] hover:underline cursor-pointer bg-transparent border-0 p-0"
                @click="form.seedsText = '42, 43, 44, 45, 46'"
              >
                {{ t('5组', '5x') }}
              </button>
            </div>
          </div>
          <NInput
            v-model:value="form.seedsText"
            size="small"
            class="crowdos-mono"
            :placeholder="t('例如：42, 43, 44', 'e.g. 42, 43, 44')"
          />
        </div>

        <div class="md:col-span-2">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('时间片数', 'Time Slots') }}
          </label>
          <NInputNumber v-model:value="form.timeSlots" size="small" :min="1" :max="10" />
        </div>

        <div class="md:col-span-2">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('已解析种子', 'Parsed Seeds') }}
          </label>
          <div class="text-xs crowdos-mono text-[var(--crowdos-text)] bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] rounded-lg px-2.5 py-1.5 truncate">
            {{ t(`${parsedSeeds.length} 组`, `${parsedSeeds.length} seeds`) }} · s={{ parsedSeeds[0] }}
          </div>
        </div>
      </div>

      <!-- Toggles & Optional Custom Scale -->
      <div class="flex flex-wrap items-center gap-x-5 gap-y-2 text-xs">
        <NCheckbox v-model:checked="form.useCurrentCanvas">
          {{ t('使用上方当前地图画布评测', 'Use current map canvas') }}
        </NCheckbox>
        <NCheckbox v-model:checked="form.enableReliability">
          {{ t('模拟工人履约可靠度 (爽约)', 'Simulate reliability (dropouts)') }}
        </NCheckbox>
        <NCheckbox v-model:checked="form.enableNoise">
          {{ t('注入恶意造假噪声 (评测 MAE)', 'Inject malicious noise (MAE)') }}
        </NCheckbox>
        <NCheckbox
          v-if="!form.useCurrentCanvas && !form.source.startsWith('dataset:')"
          v-model:checked="form.customScale"
        >
          {{ t('自定义节点/任务规模', 'Custom worker/task scale') }}
        </NCheckbox>
        <template v-if="form.customScale && !form.useCurrentCanvas && !form.source.startsWith('dataset:')">
          <NInputNumber v-model:value="form.workerCount" size="tiny" class="w-28 crowdos-mono" :min="4" :max="200">
            <template #prefix>{{ t('工人:', 'W:') }}</template>
          </NInputNumber>
          <NInputNumber v-model:value="form.taskCount" size="tiny" class="w-28 crowdos-mono" :min="4" :max="200">
            <template #prefix>{{ t('任务:', 'T:') }}</template>
          </NInputNumber>
        </template>
      </div>

      <!-- Restrained Academic Bordered Algorithm Chips -->
      <div class="pt-3.5 border-t border-[var(--crowdos-border)] space-y-2.5">
        <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
          <span class="font-medium text-[var(--crowdos-text)]">
            {{ t('参评算法多选', 'Select Algorithms') }}
            <span class="ml-1.5 crowdos-mono text-[var(--crowdos-text-muted)] font-normal">
              ({{ selectedAlgos.length }} / {{ store.algorithms.length }})
            </span>
          </span>
          <div class="flex items-center gap-3 text-xs">
            <button
              type="button"
              class="text-[var(--crowdos-accent)] hover:underline cursor-pointer bg-transparent border-0 p-0"
              @click="selectAllAlgos"
            >
              {{ t('全选', 'All') }}
            </button>
            <button
              type="button"
              class="text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] cursor-pointer bg-transparent border-0 p-0"
              @click="selectPaperAlgos"
            >
              {{ t(`仅顶刊论文 (${paperAlgoCount})`, `Papers Only (${paperAlgoCount})`) }}
            </button>
            <button
              type="button"
              class="text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] cursor-pointer bg-transparent border-0 p-0"
              @click="selectBaselineAlgos"
            >
              {{ t('仅基线/扩展', 'Baselines / SPI') }}
            </button>
            <button
              type="button"
              class="text-[var(--crowdos-text-muted)] hover:text-rose-600 dark:hover:text-rose-400 cursor-pointer bg-transparent border-0 p-0"
              @click="clearSelectedAlgos"
            >
              {{ t('清空', 'Clear') }}
            </button>
          </div>
        </div>

        <div class="flex flex-wrap gap-2">
          <NTooltip
            v-for="algo in store.algorithms"
            :key="algo.name"
            trigger="hover"
            :delay="260"
          >
            <template #trigger>
              <button
                type="button"
                class="px-2.5 py-1.5 rounded-lg text-xs border transition-all inline-flex items-center gap-1.5 cursor-pointer"
                :class="
                  selectedAlgos.includes(algo.name)
                    ? 'bg-blue-500/10 border-blue-500/45 text-blue-700 dark:text-blue-300 font-semibold'
                    : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] hover:border-blue-500/30 hover:text-[var(--crowdos-text)] font-medium'
                "
                @click="toggleAlgo(algo.name)"
              >
                <Check
                  v-if="selectedAlgos.includes(algo.name)"
                  class="w-3 h-3 shrink-0"
                  :stroke-width="2.2"
                />
                <span>{{ algo.name }}</span>
                <span
                  v-if="algo.hasPaperReference && algo.venue"
                  class="text-[10px] crowdos-mono px-1.5 py-[1px] rounded border"
                  :class="
                    selectedAlgos.includes(algo.name)
                      ? 'bg-blue-500/10 border-blue-500/25 text-blue-700/90 dark:text-blue-300/90'
                      : 'bg-[var(--crowdos-surface)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]'
                  "
                >
                  {{ formatShortVenue(algo.venue, algo.year) }}
                </span>
              </button>
            </template>
            <div class="max-w-xs text-xs space-y-1">
              <div class="font-semibold">{{ algo.name }}</div>
              <div v-if="algo.hasPaperReference" class="text-blue-400 crowdos-mono text-[11px]">
                {{ algo.venue }} {{ algo.year }} · {{ algo.paperTitle }}
              </div>
              <div class="opacity-90 leading-relaxed">{{ algo.summary }}</div>
            </div>
          </NTooltip>
        </div>
      </div>
    </section>

    <!-- Empty State -->
    <section v-if="!result" class="crowdos-surface-card p-10">
      <NEmpty
        :description="
          t(
            '配置场景、确定性种子与参评算法后，点击「运行多种子横评」生成可排序指标表、交互矢量图与学术论文导出',
            'Configure scenario, seeds & algorithms, then click Run Benchmark to generate sortable tables, SVG charts & LaTeX/BibTeX exports'
          )
        "
      />
    </section>

    <!-- Results Card -->
    <section v-else class="crowdos-surface-card p-5 space-y-5">
      <!-- Result Header & Academic Export Bar -->
      <div class="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-[var(--crowdos-border)]">
        <div>
          <div class="text-[15px] font-semibold text-[var(--crowdos-text)]">
            {{ t('评测结果', 'Benchmark Results') }} · {{ result.scenarioName }}
          </div>
          <div class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
            Seeds: [{{ (result.seeds?.length ? result.seeds : [result.seed]).join(', ') }}] ·
            {{ unifiedRows.length }} {{ t('算法', 'algos') }} ·
            {{ isMultiSeed ? 'Mean ± SD' : t('单次确定性运行', 'Single deterministic run') }}
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-1.5">
          <NButton
            size="tiny"
            secondary
            @click="copyText(t('Markdown 表格', 'Markdown Table'), getMarkdownPayload())"
          >
            <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('复制 Markdown 表格', 'Copy Markdown') }}
          </NButton>
          <NButton
            size="tiny"
            secondary
            @click="copyText('CSV', getCsvPayload())"
          >
            <template #icon><Table2 class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('复制 CSV', 'Copy CSV') }}
          </NButton>
          <NButton
            size="tiny"
            secondary
            @click="handleDownload(getCsvPayload(), `crowdos-benchmark-${result.scenarioName}.csv`, 'text/csv;charset=utf-8', 'CSV')"
          >
            <template #icon><Download class="w-3 h-3" :stroke-width="1.8" /></template>
            .csv
          </NButton>
          <NButton size="tiny" secondary @click="copyText(t('LaTeX 三线表', 'LaTeX Table'), crowdosApi.exportLatex(result))">
            <template #icon><FileCode2 class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('复制 LaTeX', 'Copy LaTeX') }}
          </NButton>
          <NButton
            size="tiny"
            secondary
            @click="handleDownload(crowdosApi.exportLatex(result), `crowdos-benchmark-${result.scenarioName}.tex`, 'application/x-tex;charset=utf-8', 'LaTeX (.tex)')"
          >
            <template #icon><Download class="w-3 h-3" :stroke-width="1.8" /></template>
            .tex
          </NButton>
          <NButton size="tiny" secondary @click="copyText(t('BibTeX 引用', 'BibTeX'), crowdosApi.exportBibtex(result))">
            <template #icon><BookOpen class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('复制 BibTeX', 'Copy BibTeX') }}
          </NButton>
          <NButton
            size="tiny"
            secondary
            @click="handleDownload(crowdosApi.exportSvg(result), `crowdos-benchmark-${result.scenarioName}.svg`, 'image/svg+xml;charset=utf-8', t('出版级 SVG', 'Publication SVG'))"
          >
            <template #icon><ImageIcon class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('下载 SVG', 'Download SVG') }}
          </NButton>
          <NButton size="tiny" type="primary" secondary @click="triggerPaperAnalysis('zh')">
            <template #icon><Sparkles class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('AI 解读实验结论', 'AI Paper Insights') }}
          </NButton>
          <NButton size="tiny" secondary @click="triggerPaperAnalysis('en')">
            EN
          </NButton>
        </div>
      </div>

      <!-- Metric Switcher & Chart View Toggle -->
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="m in BENCHMARK_METRIC_KEYS"
            :key="m"
            type="button"
            class="px-2.5 py-1 rounded-lg text-xs border transition-colors cursor-pointer"
            :class="
              activeMetric === m
                ? 'bg-blue-500/10 border-blue-500/45 text-blue-700 dark:text-blue-300 font-semibold'
                : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] hover:border-blue-500/30 hover:text-[var(--crowdos-text)]'
            "
            @click="activeMetric = m"
          >
            {{ metricShortLabel(m) }}
            <span class="opacity-70 ml-0.5">{{ METRIC_META[m].higherBetter ? '↑' : '↓' }}</span>
          </button>
        </div>

        <GlidingSegmented
          :model-value="chartView"
          :options="chartViewOptions"
          size="sm"
          :aria-label="t('横评图表视图切换', 'Benchmark chart view')"
          @update:model-value="(val) => (chartView = val as 'interactive' | 'pubsvg')"
        />
      </div>

      <!-- Publication Okabe-Ito Interactive Bar Chart -->
      <div
        v-if="chartView === 'interactive'"
        class="rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/40 p-4 overflow-x-auto"
      >
        <div v-if="!chartRows.hasData" class="py-8 text-center text-xs text-[var(--crowdos-text-muted)]">
          {{
            t(
              `当前评测未产生「${metricLabel(activeMetric)}」数据（例如未勾选“注入恶意造假噪声”时无 MAE）。`,
              `No data available for "${metricLabel(activeMetric)}" (e.g., enable malicious noise to measure MAE).`
            )
          }}
        </div>
        <svg
          v-else
          :viewBox="`0 0 ${SVG_W} ${chartRows.svgH}`"
          class="w-full min-w-[540px] h-auto block"
          role="img"
          :aria-label="t(`多算法横评指标图 - ${metricLabel(activeMetric)}`, `Benchmark Chart - ${metricLabel(activeMetric)}`)"
        >
          <text x="8" y="18" font-size="11.5" font-weight="600" fill="#64748b">
            {{ metricLabel(activeMetric) }}
            ({{ METRIC_META[activeMetric].higherBetter ? t('↑ 越高越优', '↑ higher is better') : t('↓ 越低越优', '↓ lower is better') }})
            {{ isMultiSeed ? t(' · 误差棒 = ±1 SD', ' · Error bars = ±1 SD') : '' }}
          </text>
          <g v-for="item in chartRows.items" :key="item.name">
            <text
              :x="LEFT_W - 12"
              :y="item.y + 15"
              text-anchor="end"
              font-size="11.5"
              :font-weight="item.isBest ? '700' : '500'"
              fill="currentColor"
              class="text-[var(--crowdos-text)]"
            >
              {{ item.name }}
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
              class="text-[var(--crowdos-text)]"
              stroke-width="1.4"
            >
              <line :x1="item.loX" :y1="item.y + 12" :x2="item.hiX" :y2="item.y + 12" />
              <line :x1="item.loX" :y1="item.y + 8" :x2="item.loX" :y2="item.y + 16" />
              <line :x1="item.hiX" :y1="item.y + 8" :x2="item.hiX" :y2="item.y + 16" />
            </g>
            <text
              :x="LEFT_W + chartRows.barMaxW + 10"
              :y="item.y + 16"
              font-size="11"
              class="crowdos-mono"
              :font-weight="item.isBest ? '700' : '500'"
              :fill="item.isBest ? '#009E73' : '#64748b'"
            >
              {{ item.labelText }}
            </text>
          </g>
        </svg>
      </div>

      <div
        v-else
        class="crowdos-svg-stage bg-white rounded-xl p-4 border border-[var(--crowdos-border)]"
        v-html="sanitizeSvg(result.svg)"
      />

      <!-- Interactive Sortable Metrics Table with Soft Emerald Best-Metric Highlight -->
      <div class="space-y-2">
        <div class="flex flex-wrap items-center justify-between gap-2 text-[11px] text-[var(--crowdos-text-muted)]">
          <span>
            {{
              t(
                '点击任意指标列标题可升/降序排序 · 绿色高亮为该列最优表现',
                'Click any column header to sort asc/desc · Emerald highlight marks the best value per column'
              )
            }}
          </span>
          <span class="inline-flex items-center gap-1.5 crowdos-mono">
            <span class="w-2 h-2 rounded-full bg-emerald-500 inline-block" />
            <span>{{ t('列最优指标', 'Best in Column') }}</span>
          </span>
        </div>

        <div class="overflow-x-auto rounded-xl border border-[var(--crowdos-border)]">
          <table class="w-full text-xs border-collapse">
            <thead>
              <tr class="border-b border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 text-[var(--crowdos-text-muted)] select-none">
                <th
                  class="py-2.5 px-3 text-left font-medium cursor-pointer hover:text-[var(--crowdos-accent)] transition-colors"
                  :class="sortKey === 'algorithmName' ? 'text-[var(--crowdos-accent)] font-semibold' : ''"
                  @click="toggleSort('algorithmName')"
                >
                  <span class="inline-flex items-center gap-1">
                    <span>{{ t('算法名称', 'Algorithm') }}</span>
                    <ArrowUp v-if="sortKey === 'algorithmName' && sortDir === 'asc'" class="w-3 h-3" :stroke-width="2" />
                    <ArrowDown v-else-if="sortKey === 'algorithmName' && sortDir === 'desc'" class="w-3 h-3" :stroke-width="2" />
                    <ArrowUpDown v-else class="w-3 h-3 opacity-45" :stroke-width="1.8" />
                  </span>
                </th>
                <th class="py-2.5 px-3 text-left font-medium">{{ t('论文出处', 'Venue') }}</th>
                <th
                  v-for="m in BENCHMARK_METRIC_KEYS"
                  :key="`th-${m}`"
                  class="py-2.5 px-3 text-right font-medium cursor-pointer hover:text-[var(--crowdos-accent)] whitespace-nowrap transition-colors"
                  :class="sortKey === m ? 'text-[var(--crowdos-accent)] font-semibold' : ''"
                  :title="
                    METRIC_META[m].higherBetter
                      ? t('点击排序（越高越优）', 'Click to sort (higher is better)')
                      : t('点击排序（越低越优）', 'Click to sort (lower is better)')
                  "
                  @click="toggleSort(m)"
                >
                  <span class="inline-flex items-center justify-end gap-1">
                    <span>{{ metricShortLabel(m) }}</span>
                    <span class="text-[10px] opacity-60">{{ METRIC_META[m].higherBetter ? '↑' : '↓' }}</span>
                    <ArrowUp v-if="sortKey === m && sortDir === 'asc'" class="w-3 h-3 shrink-0" :stroke-width="2" />
                    <ArrowDown v-else-if="sortKey === m && sortDir === 'desc'" class="w-3 h-3 shrink-0" :stroke-width="2" />
                    <ArrowUpDown v-else class="w-3 h-3 opacity-45 shrink-0" :stroke-width="1.8" />
                  </span>
                </th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="row in sortedRows"
                :key="row.algorithmName"
                class="border-b border-[var(--crowdos-border)] last:border-b-0 hover:bg-[var(--crowdos-surface-muted)]/50 transition-colors"
                :class="isBestCell(row, activeMetric) ? 'bg-emerald-500/[0.04]' : ''"
              >
                <td class="py-2.5 px-3 text-left font-semibold text-[var(--crowdos-text)] whitespace-nowrap">
                  {{ row.algorithmName }}
                </td>
                <td class="py-2.5 px-3 text-left whitespace-nowrap">
                  <span
                    v-if="resolveVenueBadge(row)"
                    class="inline-flex items-center px-1.5 py-0.5 rounded text-[10px] crowdos-mono bg-blue-500/10 border border-blue-500/25 text-blue-700 dark:text-blue-300"
                  >
                    {{ resolveVenueBadge(row) }}
                  </span>
                  <span v-else class="text-[var(--crowdos-text-muted)] text-[11px]">Baseline</span>
                </td>
                <td
                  v-for="m in BENCHMARK_METRIC_KEYS"
                  :key="`td-${row.algorithmName}-${m}`"
                  class="py-2.5 px-3 text-right crowdos-mono whitespace-nowrap"
                >
                  <span
                    v-if="isBestCell(row, m)"
                    class="inline-flex items-center justify-end px-2 py-0.5 rounded-md bg-emerald-500/12 border border-emerald-500/25 text-emerald-700 dark:text-emerald-300 font-semibold"
                  >
                    {{ formatMetricValue(extractMetricStat(row.agg, row.raw, m), m, isMultiSeed) }}
                  </span>
                  <span v-else class="text-[var(--crowdos-text)]">
                    {{ formatMetricValue(extractMetricStat(row.agg, row.raw, m), m, isMultiSeed) }}
                  </span>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </section>
  </div>
</template>
