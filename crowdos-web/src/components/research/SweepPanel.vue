<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCheckbox,
  NEmpty,
  NInput,
  NInputNumber,
  NSelect,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  BookOpen,
  Check,
  Copy,
  Download,
  FileCode2,
  Image as ImageIcon,
  Play,
  SlidersHorizontal,
  Sparkles,
  Table2
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type { DatasetSummary, ParameterSweepResponse } from '@/types/crowdos'
import {
  BENCHMARK_METRIC_KEYS,
  buildCompactPayload,
  buildScenarioSelectGroups,
  CHART_PALETTE,
  DEFAULT_SWEEP_ALGOS,
  downloadTextFile,
  extractMetricStat,
  formatMetricValue,
  formatShortVenue,
  METRIC_META,
  parseNumericList,
  parseSweepReport,
  sanitizeSvg,
  SWEEP_DIMENSIONS,
  type PaperAnalysisContext,
  type ResearchMetricKey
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
const result = ref<ParameterSweepResponse | null>(null)
const activeMetric = ref<ResearchMetricKey>('completionRate')
const chartView = ref<'interactive' | 'pubsvg'>('interactive')
const hiddenAlgos = ref<string[]>([])
const hoveredColIdx = ref<number | null>(null)

const chartViewOptions = computed<SegmentedOption[]>(() => [
  { value: 'interactive', label: t('交互多折线图', 'Interactive Multi-Line') },
  { value: 'pubsvg', label: t('出版级原图 SVG', 'Publication SVG') }
])

const form = reactive({
  parameter: 'PARTICIPANT_COUNT',
  valuesText: '10, 20, 30, 40',
  source: 'CAMPUS_MCS',
  useCurrentCanvas: false,
  seed: 42,
  seedsPerPoint: 2,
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
      const avail = new Set(list.map((a) => a.name))
      const defaults = DEFAULT_SWEEP_ALGOS.filter((n) => avail.has(n))
      selectedAlgos.value = defaults.length > 0 ? defaults : list.slice(0, 5).map((a) => a.name)
      initializedSelection.value = true
    }
  },
  { immediate: true }
)

const dimensionOptions = computed<SelectOption[]>(() =>
  SWEEP_DIMENSIONS.map((d) => ({
    label: isEn.value ? d.labelEn : d.label,
    value: d.value
  }))
)

const seedsPerPointOptions = computed<SelectOption[]>(() => [
  { label: t('1 种子/点（快速）', '1 seed/pt (Fast)'), value: 1 },
  { label: t('2 种子/点（均衡）', '2 seeds/pt (Balanced)'), value: 2 },
  { label: t('3 种子/点（推荐）', '3 seeds/pt (Recommended)'), value: 3 },
  { label: t('5 种子/点（论文级）', '5 seeds/pt (Paper-Grade)'), value: 5 }
])

const scenarioOptions = computed(() => buildScenarioSelectGroups(props.datasets, isEn.value))

const activeDimensionMeta = computed(() => {
  return SWEEP_DIMENSIONS.find((d) => d.value === form.parameter) ?? SWEEP_DIMENSIONS[0]
})

const parsedValues = computed(() => parseNumericList(form.valuesText))

const parsedReport = computed(() => parseSweepReport(result.value?.report))

const algoMetaMap = computed(() => {
  const map = new Map<string, { venue: string; year: number; hasPaper: boolean }>()
  for (const a of store.algorithms) {
    map.set(a.name, { venue: a.venue, year: a.year, hasPaper: a.hasPaperReference })
  }
  return map
})

const availableMetrics = computed<ResearchMetricKey[]>(() => {
  const base = [...BENCHMARK_METRIC_KEYS]
  if (parsedReport.value?.parameter === 'PRIVACY_EPSILON') {
    base.push('meanPerturbationDistance')
  }
  return base
})

const showStd = computed(() => (parsedReport.value?.seeds.length ?? 0) > 1)

function metricLabel(m: ResearchMetricKey): string {
  return isEn.value ? METRIC_META[m].labelEn : METRIC_META[m].label
}

function metricShortLabel(m: ResearchMetricKey): string {
  return isEn.value ? METRIC_META[m].shortLabelEn : METRIC_META[m].shortLabel
}

// Inline Multi-Series SVG Line Chart geometry (Okabe-Ito publication palette)
const SVG_W = 720
const SVG_H = 300
const PAD_L = 62
const PAD_R = 24
const PAD_T = 26
const PAD_B = 44

interface SeriesGeometry {
  algo: string
  color: string
  path: string
  points: Array<{
    x: number
    y: number
    yLo: number | null
    yHi: number | null
    valLabel: string
    colIdx: number
  }>
}

const lineChart = computed(() => {
  const rep = parsedReport.value
  if (!rep || rep.points.length === 0) return null

  const metric = activeMetric.value
  const meta = METRIC_META[metric]
  const factor = meta.isPercent ? 100 : 1
  const visibleAlgos = rep.algorithms.filter((a) => !hiddenAlgos.value.includes(a))

  const allVals: number[] = []
  for (const pt of rep.points) {
    for (const algo of visibleAlgos) {
      const rec = pt.algorithmMetrics.find((m) => m.algorithmName === algo) ?? null
      const st = extractMetricStat(rec, null, metric)
      if (!st) continue
      const mean = st.mean * factor
      const sd = showStd.value ? st.stdDev * factor : 0
      allVals.push(Math.max(0, mean - sd), mean + sd)
    }
  }

  if (allVals.length === 0) {
    return {
      empty: true as const,
      yMin: 0,
      yMax: 1,
      series: [] as SeriesGeometry[],
      xTicks: [] as Array<{ x: number; label: string; colIdx: number }>
    }
  }

  let yMin = meta.isPercent ? 0 : Math.min(...allVals)
  let yMax = meta.isPercent ? Math.min(100, Math.max(100, ...allVals)) : Math.max(...allVals)
  if (Math.abs(yMax - yMin) < 1e-6) {
    yMax = yMin + 1
  } else if (!meta.isPercent) {
    const pad = (yMax - yMin) * 0.1
    yMin = Math.max(0, yMin - pad)
    yMax = yMax + pad
  }

  const plotW = SVG_W - PAD_L - PAD_R
  const plotH = SVG_H - PAD_T - PAD_B
  const xOf = (idx: number) =>
    rep.points.length === 1 ? PAD_L + plotW / 2 : PAD_L + (idx / (rep.points.length - 1)) * plotW
  const yOf = (val: number) =>
    PAD_T + plotH - ((val - yMin) / (yMax - yMin)) * plotH

  const xTicks = rep.points.map((pt, idx) => ({
    x: xOf(idx),
    label: pt.parameterLabel || String(pt.parameterValue),
    colIdx: idx
  }))

  const series: SeriesGeometry[] = rep.algorithms.map((algo, sIdx) => {
    const color = CHART_PALETTE[sIdx % CHART_PALETTE.length]
    const pts: SeriesGeometry['points'] = []
    if (!hiddenAlgos.value.includes(algo)) {
      rep.points.forEach((pt, colIdx) => {
        const rec = pt.algorithmMetrics.find((m) => m.algorithmName === algo) ?? null
        const st = extractMetricStat(rec, null, metric)
        if (!st) return
        const val = st.mean * factor
        const sd = showStd.value ? st.stdDev * factor : 0
        pts.push({
          x: xOf(colIdx),
          y: yOf(val),
          yLo: sd > 0 ? yOf(Math.max(yMin, val - sd)) : null,
          yHi: sd > 0 ? yOf(Math.min(yMax, val + sd)) : null,
          valLabel: formatMetricValue(st, metric, showStd.value),
          colIdx
        })
      })
    }
    const path = pts
      .map((p, i) => `${i === 0 ? 'M' : 'L'} ${p.x.toFixed(1)} ${p.y.toFixed(1)}`)
      .join(' ')
    return { algo, color, path, points: pts }
  })

  return { empty: false as const, yMin, yMax, series, xTicks }
})

const colBestByPoint = computed<Array<number | null>>(() => {
  const rep = parsedReport.value
  if (!rep) return []
  const metric = activeMetric.value
  const higher = METRIC_META[metric].higherBetter
  return rep.points.map((pt) => {
    const means = pt.algorithmMetrics
      .map((m) => extractMetricStat(m, null, metric)?.mean)
      .filter((v): v is number => v !== undefined)
    if (means.length === 0) return null
    return higher ? Math.max(...means) : Math.min(...means)
  })
})

function handleDimensionChange(nextParam: string): void {
  form.parameter = nextParam
  const meta = SWEEP_DIMENSIONS.find((d) => d.value === nextParam)
  if (meta) {
    form.valuesText = meta.defaultValues
    if (meta.suggestNoise) {
      form.enableNoise = true
    }
  }
}

function toggleAlgo(name: string): void {
  const idx = selectedAlgos.value.indexOf(name)
  if (idx >= 0) selectedAlgos.value.splice(idx, 1)
  else selectedAlgos.value.push(name)
}

function selectDefaultAlgos(): void {
  const avail = new Set(store.algorithms.map((a) => a.name))
  const list = DEFAULT_SWEEP_ALGOS.filter((n) => avail.has(n))
  selectedAlgos.value = list.length ? list : store.algorithms.slice(0, 5).map((a) => a.name)
}

function selectAllAlgos(): void {
  selectedAlgos.value = store.algorithms.map((a) => a.name)
}

function selectPaperAlgos(): void {
  selectedAlgos.value = store.algorithms.filter((a) => a.hasPaperReference).map((a) => a.name)
}

function toggleLegendAlgo(algo: string): void {
  const idx = hiddenAlgos.value.indexOf(algo)
  if (idx >= 0) hiddenAlgos.value.splice(idx, 1)
  else hiddenAlgos.value.push(algo)
}

function cellStat(colIdx: number, algo: string) {
  const pt = parsedReport.value?.points[colIdx]
  if (!pt) return null
  const rec = pt.algorithmMetrics.find((m) => m.algorithmName === algo) ?? null
  return extractMetricStat(rec, null, activeMetric.value)
}

function isColBest(colIdx: number, algo: string): boolean {
  const best = colBestByPoint.value[colIdx]
  const st = cellStat(colIdx, algo)
  return best !== null && st !== null && Math.abs(st.mean - best) < 1e-9
}

async function handleRunSweep(): Promise<void> {
  const vals = parsedValues.value
  if (vals.length < 2) {
    message.warning(t('请输入至少 2 个扫描取值点（用逗号分隔）', 'Enter at least 2 sweep values (comma-separated)'))
    return
  }
  if (selectedAlgos.value.length === 0) {
    message.warning(t('请至少选择 1 个对比算法', 'Select at least 1 algorithm'))
    return
  }

  running.value = true
  try {
    const isDataset = form.source.startsWith('dataset:')
    const res = await crowdosApi.runSweep({
      parameter: form.parameter,
      values: vals,
      algorithms: [...selectedAlgos.value],
      preset: form.useCurrentCanvas || isDataset ? undefined : form.source,
      dataset: !form.useCurrentCanvas && isDataset ? form.source.replace('dataset:', '') : undefined,
      useCurrentCanvas: form.useCurrentCanvas,
      seed: form.seed,
      seedsPerPoint: form.seedsPerPoint,
      timeSlots: form.timeSlots,
      enableReliability: form.enableReliability,
      enableNoise: form.enableNoise,
      metric: activeMetric.value
    })
    result.value = res
    hiddenAlgos.value = []
    void store.refreshExperimentRuns()
    message.success(
      t(
        `参数敏感性扫描完成：${activeDimensionMeta.value.aliasLabel} × ${vals.length} 梯度 × ${selectedAlgos.value.length} 算法`,
        `Sweep done: ${activeDimensionMeta.value.aliasLabelEn} × ${vals.length} steps × ${selectedAlgos.value.length} algos`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('运行参数扫描失败', 'Parameter sweep failed'))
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
  if (!result.value || !parsedReport.value) return
  emit(
    'open-analysis',
    {
      sourceType: 'SWEEP',
      focusMetric: activeMetric.value,
      title: `${parsedReport.value.parameterLabel} Sensitivity Analysis`,
      payload: buildCompactPayload(result.value)
    },
    lang
  )
}
</script>

<template>
  <div class="space-y-5">
    <!-- W&B Sweep Config Card -->
    <section class="crowdos-surface-card p-5 space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="flex items-start gap-2.5">
          <div class="w-8 h-8 rounded-lg bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0 mt-0.5">
            <SlidersHorizontal class="w-4 h-4" :stroke-width="1.8" />
          </div>
          <div>
            <h3 class="text-[15px] font-semibold tracking-tight text-[var(--crowdos-text)] m-0">
              {{ t('多维参数敏感性扫描 (7 维变量 × 多算法误差棒曲线)', 'Multi-Dimensional Parameter Sweep (7 Variables × Multi-Seed Curves)') }}
            </h3>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                t(
                  '系统考察工人数、任务数、造假比例、履约可靠度、预算倍率、时间片及 Geo-DP 隐私预算 ε 对各算法的影响规律',
                  'Analyze algorithm sensitivity across workers, tasks, malicious ratio, reliability, budget scale, time slots & Geo-DP ε'
                )
              }}
            </p>
          </div>
        </div>
        <NButton
          type="primary"
          size="small"
          :loading="running"
          @click="handleRunSweep"
        >
          <template #icon>
            <Play class="w-3.5 h-3.5" :stroke-width="1.85" />
          </template>
          {{ t(`运行参数扫描 (${parsedValues.length} 点)`, `Run Sweep (${parsedValues.length} pts)`) }}
        </NButton>
      </div>

      <!-- Parameters Grid -->
      <div class="grid grid-cols-1 md:grid-cols-12 gap-3.5">
        <div class="md:col-span-4">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('扫描维度 (SweepParameter)', 'Sweep Dimension (SweepParameter)') }}
          </label>
          <NSelect
            :value="form.parameter"
            :options="dimensionOptions"
            size="small"
            @update:value="handleDimensionChange"
          />
        </div>

        <div class="md:col-span-4">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('扫描取值序列 (逗号分隔)', 'Sweep Values (comma-separated)') }}
          </label>
          <NInput
            v-model:value="form.valuesText"
            size="small"
            class="crowdos-mono"
            :placeholder="t('例如：10, 20, 30, 40', 'e.g. 10, 20, 30, 40')"
          />
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mt-1">
            {{ isEn ? activeDimensionMeta.hintEn : activeDimensionMeta.hint }}
          </div>
        </div>

        <div class="md:col-span-4">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('基础场景 / 真实数据集', 'Base Scenario / Real Dataset') }}
          </label>
          <NSelect
            v-model:value="form.source"
            :options="scenarioOptions"
            size="small"
            :disabled="form.useCurrentCanvas"
          />
        </div>

        <div class="md:col-span-3">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('每点随机种子数', 'Seeds per Point') }}
          </label>
          <NSelect v-model:value="form.seedsPerPoint" :options="seedsPerPointOptions" size="small" />
        </div>

        <div class="md:col-span-3">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('起始随机种子', 'Start Seed') }}
          </label>
          <NInputNumber v-model:value="form.seed" size="small" class="crowdos-mono" :min="1" />
        </div>

        <div class="md:col-span-2">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('基准时间片', 'Base Slots') }}
          </label>
          <NInputNumber
            v-model:value="form.timeSlots"
            size="small"
            class="crowdos-mono"
            :min="1"
            :max="10"
            :disabled="form.parameter === 'TIME_SLOTS'"
          />
        </div>

        <div class="md:col-span-4 flex flex-wrap items-center gap-4 text-xs pt-5">
          <NCheckbox v-model:checked="form.useCurrentCanvas">{{ t('用当前画布', 'Current canvas') }}</NCheckbox>
          <NCheckbox v-model:checked="form.enableReliability">{{ t('含爽约', 'Dropouts') }}</NCheckbox>
          <NCheckbox v-model:checked="form.enableNoise">{{ t('含噪声/MAE', 'Noise/MAE') }}</NCheckbox>
        </div>
      </div>

      <!-- Restrained Academic Bordered Algorithm Chips -->
      <div class="pt-3.5 border-t border-[var(--crowdos-border)] space-y-2.5">
        <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
          <span class="font-medium text-[var(--crowdos-text)]">
            {{ t('选择曲线对比算法', 'Algorithms to Plot') }}
            <span class="ml-1.5 crowdos-mono text-[var(--crowdos-text-muted)] font-normal">
              ({{ t(`推荐 4–6 个 · 已选 ${selectedAlgos.length}`, `4–6 rec · ${selectedAlgos.length} selected`) }})
            </span>
          </span>
          <div class="flex items-center gap-3 text-xs">
            <button
              type="button"
              class="text-[var(--crowdos-accent)] hover:underline cursor-pointer bg-transparent border-0 p-0"
              @click="selectDefaultAlgos"
            >
              {{ t('默认 5 算法', 'Default 5') }}
            </button>
            <button
              type="button"
              class="text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] cursor-pointer bg-transparent border-0 p-0"
              @click="selectPaperAlgos"
            >
              {{ t('仅顶刊论文', 'Papers Only') }}
            </button>
            <button
              type="button"
              class="text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] cursor-pointer bg-transparent border-0 p-0"
              @click="selectAllAlgos"
            >
              {{ t('全选', 'All') }}
            </button>
            <button
              type="button"
              class="text-[var(--crowdos-text-muted)] hover:text-rose-600 dark:hover:text-rose-400 cursor-pointer bg-transparent border-0 p-0"
              @click="selectedAlgos = []"
            >
              {{ t('清空', 'Clear') }}
            </button>
          </div>
        </div>

        <div class="flex flex-wrap gap-2">
          <button
            v-for="algo in store.algorithms"
            :key="algo.name"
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
        </div>
      </div>
    </section>

    <!-- Empty State -->
    <section v-if="!result || !parsedReport" class="crowdos-surface-card p-10">
      <NEmpty
        :description="
          t(
            '选择扫描维度、取值序列与对比算法后点击「运行参数扫描」，自动绘制多曲线误差棒折线图',
            'Select a sweep dimension, value steps, and algorithms, then click Run Sweep to plot multi-seed error-bar curves'
          )
        "
      />
    </section>

    <!-- Results Card -->
    <section v-else class="crowdos-surface-card p-5 space-y-5">
      <!-- Result Header & Academic Exports -->
      <div class="flex flex-wrap items-center justify-between gap-3 pb-4 border-b border-[var(--crowdos-border)]">
        <div>
          <div class="text-[15px] font-semibold text-[var(--crowdos-text)]">
            {{ parsedReport.parameterLabel }} {{ t('敏感性扫描', 'Sensitivity Sweep') }} · {{ parsedReport.scenarioSource }}
          </div>
          <div class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
            {{ parsedReport.points.length }} {{ t('梯度点', 'steps') }} × {{ Math.max(1, parsedReport.seeds.length) }} {{ t('种子/点', 'seeds/pt') }} ×
            {{ parsedReport.algorithms.length }} {{ t('算法', 'algos') }}
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-1.5">
          <NButton size="tiny" secondary @click="copyText(t('Markdown 表格', 'Markdown Table'), result.markdown)">
            <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('复制 Markdown 表格', 'Copy Markdown') }}
          </NButton>
          <NButton size="tiny" secondary @click="copyText('CSV', result.csv)">
            <template #icon><Table2 class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('复制 CSV', 'Copy CSV') }}
          </NButton>
          <NButton
            size="tiny"
            secondary
            @click="handleDownload(result.csv, `crowdos-sweep-${parsedReport.parameter}.csv`, 'text/csv;charset=utf-8', 'CSV')"
          >
            <template #icon><Download class="w-3 h-3" :stroke-width="1.8" /></template>
            .csv
          </NButton>
          <NButton
            size="tiny"
            secondary
            @click="copyText(t('LaTeX 三线表', 'LaTeX Table'), crowdosApi.exportLatex(result, activeMetric))"
          >
            <template #icon><FileCode2 class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('复制 LaTeX', 'Copy LaTeX') }}
          </NButton>
          <NButton
            size="tiny"
            secondary
            @click="handleDownload(crowdosApi.exportLatex(result, activeMetric), `crowdos-sweep-${parsedReport.parameter}-${activeMetric}.tex`, 'application/x-tex;charset=utf-8', 'LaTeX (.tex)')"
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
            @click="handleDownload(crowdosApi.exportSvg(result, activeMetric), `crowdos-sweep-${parsedReport.parameter}-${activeMetric}.svg`, 'image/svg+xml;charset=utf-8', t('SVG 折线图', 'SVG Chart'))"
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

      <!-- Metric Selector & Chart View Mode -->
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="m in availableMetrics"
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
          </button>
        </div>

        <GlidingSegmented
          :model-value="chartView"
          :options="chartViewOptions"
          size="sm"
          :aria-label="t('参数扫描图表切换', 'Sweep chart view')"
          @update:model-value="(val) => (chartView = val as 'interactive' | 'pubsvg')"
        />
      </div>

      <!-- Interactive Okabe-Ito Multi-Series SVG Line Chart -->
      <div
        v-if="chartView === 'interactive' && lineChart"
        class="rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/40 p-4 space-y-3"
      >
        <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
          <div class="flex flex-wrap items-center gap-2">
            <button
              v-for="s in lineChart.series"
              :key="`leg-${s.algo}`"
              type="button"
              class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text)] transition-opacity cursor-pointer"
              :class="hiddenAlgos.includes(s.algo) ? 'opacity-40 line-through' : 'opacity-100'"
              @click="toggleLegendAlgo(s.algo)"
            >
              <span class="w-3 h-1 rounded-full inline-block" :style="{ backgroundColor: s.color }" />
              <span>{{ s.algo }}</span>
            </button>
          </div>
          <div
            v-if="hoveredColIdx !== null && lineChart.xTicks[hoveredColIdx]"
            class="text-[11px] crowdos-mono text-[var(--crowdos-accent)]"
          >
            {{ t('悬停点', 'Hover') }} {{ parsedReport.parameterLabel }} = {{ lineChart.xTicks[hoveredColIdx].label }}
          </div>
        </div>

        <div v-if="lineChart.empty" class="py-10 text-center text-xs text-[var(--crowdos-text-muted)]">
          {{
            t(
              `当前指标「${metricLabel(activeMetric)}」暂无数值数据（例如未勾选“含噪声/MAE”时无真值误差）。`,
              `No numeric values for "${metricLabel(activeMetric)}" (e.g., enable Noise/MAE for truth error).`
            )
          }}
        </div>

        <svg
          v-else
          :viewBox="`0 0 ${SVG_W} ${SVG_H}`"
          class="w-full h-auto block"
          role="img"
          :aria-label="t(`参数敏感性折线图 - ${metricLabel(activeMetric)}`, `Parameter Sweep Chart - ${metricLabel(activeMetric)}`)"
        >
          <!-- Horizontal Grid & Y ticks -->
          <g v-for="f in [0, 0.25, 0.5, 0.75, 1]" :key="`gy-${f}`">
            <line
              :x1="PAD_L"
              :y1="PAD_T + (1 - f) * (SVG_H - PAD_T - PAD_B)"
              :x2="SVG_W - PAD_R"
              :y2="PAD_T + (1 - f) * (SVG_H - PAD_T - PAD_B)"
              stroke="rgba(148,163,184,0.22)"
              stroke-dasharray="3 3"
            />
            <text
              :x="PAD_L - 8"
              :y="PAD_T + (1 - f) * (SVG_H - PAD_T - PAD_B) + 3.5"
              text-anchor="end"
              font-size="10"
              fill="#64748b"
              class="crowdos-mono"
            >
              {{ (lineChart.yMin + f * (lineChart.yMax - lineChart.yMin)).toFixed(METRIC_META[activeMetric].decimals) }}{{ METRIC_META[activeMetric].isPercent ? '%' : '' }}
            </text>
          </g>

          <!-- Hover Vertical Guide -->
          <line
            v-if="hoveredColIdx !== null && lineChart.xTicks[hoveredColIdx]"
            :x1="lineChart.xTicks[hoveredColIdx].x"
            :y1="PAD_T"
            :x2="lineChart.xTicks[hoveredColIdx].x"
            :y2="SVG_H - PAD_B"
            stroke="rgba(37,99,235,0.4)"
            stroke-width="1.2"
          />

          <!-- X Ticks & Labels -->
          <g v-for="tick in lineChart.xTicks" :key="`xt-${tick.colIdx}`">
            <line
              :x1="tick.x"
              :y1="SVG_H - PAD_B"
              :x2="tick.x"
              :y2="SVG_H - PAD_B + 5"
              stroke="#64748b"
            />
            <text
              :x="tick.x"
              :y="SVG_H - PAD_B + 18"
              text-anchor="middle"
              font-size="10.5"
              fill="#64748b"
              class="crowdos-mono"
            >
              {{ tick.label }}
            </text>
          </g>

          <!-- Axis Title -->
          <text
            :x="PAD_L + (SVG_W - PAD_L - PAD_R) / 2"
            :y="SVG_H - 6"
            text-anchor="middle"
            font-size="10.5"
            fill="#64748b"
          >
            {{ parsedReport.parameterLabel }}
            {{ parsedReport.parameterUnit ? `(${parsedReport.parameterUnit})` : '' }}
          </text>

          <!-- Series Lines & Error Bars -->
          <g v-for="s in lineChart.series" :key="`ser-${s.algo}`">
            <path
              v-if="s.path"
              :d="s.path"
              fill="none"
              :stroke="s.color"
              stroke-width="2.2"
              stroke-linejoin="round"
              stroke-linecap="round"
            />
            <g v-for="pt in s.points" :key="`pt-${s.algo}-${pt.colIdx}`">
              <g v-if="pt.yLo !== null && pt.yHi !== null" :stroke="s.color" stroke-width="1.3" opacity="0.7">
                <line :x1="pt.x" :y1="pt.yLo" :x2="pt.x" :y2="pt.yHi" />
                <line :x1="pt.x - 3" :y1="pt.yLo" :x2="pt.x + 3" :y2="pt.yLo" />
                <line :x1="pt.x - 3" :y1="pt.yHi" :x2="pt.x + 3" :y2="pt.yHi" />
              </g>
              <circle
                :cx="pt.x"
                :cy="pt.y"
                :r="hoveredColIdx === pt.colIdx ? 5 : 3.8"
                :fill="s.color"
                stroke="#ffffff"
                stroke-width="1.3"
                class="cursor-pointer"
                @mouseenter="hoveredColIdx = pt.colIdx"
                @mouseleave="hoveredColIdx = null"
              >
                <title>{{ s.algo }} @ {{ lineChart.xTicks[pt.colIdx]?.label }}: {{ pt.valLabel }}</title>
              </circle>
            </g>
          </g>
        </svg>
      </div>

      <div
        v-else
        class="crowdos-svg-stage bg-white rounded-xl p-4 border border-[var(--crowdos-border)]"
        v-html="sanitizeSvg(crowdosApi.exportSvg(result, activeMetric))"
      />

      <!-- Right-Aligned Tabular Numeric Summary Matrix Table -->
      <div class="overflow-x-auto rounded-xl border border-[var(--crowdos-border)]">
        <table class="w-full text-xs border-collapse">
          <thead>
            <tr class="border-b border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 text-[var(--crowdos-text-muted)]">
              <th class="py-2.5 px-3 text-left font-medium">{{ t('算法名称', 'Algorithm') }}</th>
              <th
                v-for="(pt, idx) in parsedReport.points"
                :key="`col-${idx}`"
                class="py-2.5 px-3 text-right crowdos-mono font-medium whitespace-nowrap"
                :class="{ 'text-[var(--crowdos-accent)]': hoveredColIdx === idx }"
              >
                {{ pt.parameterLabel || pt.parameterValue }}
                <span
                  v-if="parsedReport.parameterUnit && !String(pt.parameterLabel).endsWith(parsedReport.parameterUnit)"
                  class="text-[10px] opacity-70"
                >
                  {{ parsedReport.parameterUnit }}
                </span>
              </th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="algo in parsedReport.algorithms"
              :key="`row-${algo}`"
              class="border-b border-[var(--crowdos-border)] last:border-b-0 hover:bg-[var(--crowdos-surface-muted)]/50 transition-colors"
            >
              <td class="py-2.5 px-3 text-left font-semibold text-[var(--crowdos-text)] whitespace-nowrap">
                <span>{{ algo }}</span>
                <span
                  v-if="algoMetaMap.get(algo)?.hasPaper"
                  class="ml-1.5 inline-flex items-center px-1.5 py-[1px] rounded text-[10px] crowdos-mono font-normal bg-blue-500/10 border border-blue-500/25 text-blue-700 dark:text-blue-300"
                >
                  {{ formatShortVenue(algoMetaMap.get(algo)?.venue, algoMetaMap.get(algo)?.year) }}
                </span>
              </td>
              <td
                v-for="(_, colIdx) in parsedReport.points"
                :key="`cell-${algo}-${colIdx}`"
                class="py-2.5 px-3 text-right crowdos-mono whitespace-nowrap"
                :class="hoveredColIdx === colIdx ? 'bg-blue-500/5' : ''"
              >
                <span
                  v-if="isColBest(colIdx, algo)"
                  class="inline-flex items-center justify-end px-2 py-0.5 rounded-md bg-emerald-500/12 border border-emerald-500/25 text-emerald-700 dark:text-emerald-300 font-semibold"
                >
                  {{ formatMetricValue(cellStat(colIdx, algo), activeMetric, showStd) }}
                </span>
                <span v-else class="text-[var(--crowdos-text)]">
                  {{ formatMetricValue(cellStat(colIdx, algo), activeMetric, showStd) }}
                </span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </div>
</template>
