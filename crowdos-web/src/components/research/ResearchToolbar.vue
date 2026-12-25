<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import {
  NAlert,
  NButton,
  NCheckbox,
  NInput,
  NInputNumber,
  NPopover,
  NSelect,
  NTag,
  useMessage,
  type SelectGroupOption,
  type SelectOption
} from 'naive-ui'
import {
  BookOpen,
  ChevronDown,
  ChevronUp,
  Database,
  FastForward,
  FlaskConical,
  Layers,
  Microscope,
  Pause,
  Play,
  Plus,
  SlidersHorizontal,
  Trash2,
  Upload,
  Zap
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type {
  AlgorithmEntry,
  DatasetSummary,
  EvaluateTaskResponse
} from '@/types/crowdos'
import {
  buildScenarioSelectGroups,
  formatShortVenue,
  SYNTHETIC_PRESETS
} from './researchUtils'

const props = defineProps<{
  datasets: DatasetSummary[]
  selectedTaskId: string | null
}>()

const emit = defineEmits<{
  (e: 'tro-preview', payload: EvaluateTaskResponse): void
  (e: 'dataset-imported'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t, isEn } = useI18n()

// Scenario & spawn state
const selectedPreset = ref<string>('HETERO_COLLAB')
const scenarioSeed = ref<number>(42)
const customTaskCount = ref<number | null>(null)
const customParticipantCount = ref<number | null>(null)
const spawnNodeType = ref<string>('MIXED')

// Action loading states
const loadingPreset = ref(false)
const spawningWorkers = ref(false)
const dispatching = ref(false)
const stepping = ref(false)
const evaluatingTro = ref(false)
const resetting = ref(false)
const autoStepping = ref(false)
const autoStepRounds = ref(0)
let autoStepTimer: number | null = null

// Real dataset importer drawer
const importerExpanded = ref(false)
const importingDataset = ref(false)
const importFileName = ref('')
const importBanner = ref('')
const importForm = reactive({
  format: 'GEOLIFE',
  scenarioName: '',
  rawContent: '',
  maxParticipants: 25,
  maxTasks: 15,
  timeSlots: 3,
  taskRadius: 22,
  seed: 42,
  clearExisting: true
})

const scenarioOptions = computed(() => buildScenarioSelectGroups(props.datasets, isEn.value))

const spawnNodeOptions = computed<SelectOption[]>(() => [
  { label: t('混合平台 (MIXED)', 'Mixed Fleet (MIXED)'), value: 'MIXED' },
  { label: t('行人终端 (HUMAN)', 'Human Carrier (HUMAN)'), value: 'HUMAN' },
  { label: t('无人机 (UAV)', 'Drone (UAV)'), value: 'UAV' },
  { label: t('车载节点 (VEHICLE)', 'Vehicle (VEHICLE)'), value: 'VEHICLE' }
])

const datasetFormatOptions = computed<SelectOption[]>(() => [
  { label: t('GeoLife GPS 轨迹 (.plt / .csv)', 'GeoLife GPS Traces (.plt / .csv)'), value: 'GEOLIFE' },
  { label: t('Foursquare / Gowalla 签到 (.tsv / .csv)', 'Foursquare / Gowalla Check-ins (.tsv / .csv)'), value: 'FOURSQUARE' },
  { label: t('Urban Taxi 出租车轨迹 (.csv / .json)', 'Urban Taxi Traces (.csv / .json)'), value: 'TAXI' }
])

const algorithmSelectOptions = computed<SelectGroupOption[]>(() => {
  const paperAlgos = store.algorithms.filter((a) => a.hasPaperReference)
  const builtInBaselines = store.algorithms.filter((a) => !a.hasPaperReference && a.builtIn)
  const spiExtensions = store.algorithms.filter((a) => !a.hasPaperReference && !a.builtIn)

  const groups: SelectGroupOption[] = []
  if (paperAlgos.length > 0) {
    groups.push({
      type: 'group',
      label: t(
        `核验顶刊/顶会论文算法 (${paperAlgos.length})`,
        `Verified Paper Algorithms (${paperAlgos.length})`
      ),
      key: 'paper',
      children: paperAlgos.map((a) => ({
        label: `${a.name} · ${formatShortVenue(a.venue, a.year)}`,
        value: a.name
      }))
    })
  }
  if (builtInBaselines.length > 0) {
    groups.push({
      type: 'group',
      label: t(
        `经典内置基线算法 (${builtInBaselines.length})`,
        `Built-In Baselines (${builtInBaselines.length})`
      ),
      key: 'builtin',
      children: builtInBaselines.map((a) => ({
        label: `${a.name} (${a.category || 'Baseline'})`,
        value: a.name
      }))
    })
  }
  if (spiExtensions.length > 0) {
    groups.push({
      type: 'group',
      label: t(
        `异构协同与博弈激励 SPI 扩展 (${spiExtensions.length})`,
        `Hetero & Incentive SPI Extensions (${spiExtensions.length})`
      ),
      key: 'spi',
      children: spiExtensions.map((a) => ({
        label: `${a.name} (${a.category || 'SPI'})`,
        value: a.name
      }))
    })
  }
  return groups
})

const currentAlgoMeta = computed<AlgorithmEntry | null>(() => {
  return store.algorithms.find((a) => a.name === store.activeAlgorithm) ?? null
})

const selectedPresetHint = computed(() => {
  const found = SYNTHETIC_PRESETS.find((p) => p.value === selectedPreset.value)
  if (!found) {
    return t('加载内置真实轨迹示范样本到仿真地图', 'Load built-in real-world trace sample onto the map')
  }
  return isEn.value ? found.descriptionEn : found.description
})

const tasksWithSubmissionsCount = computed(
  () => store.tasks.filter((tk) => tk.submissionCount > 0).length
)

async function handleLoadPreset(): Promise<void> {
  loadingPreset.value = true
  try {
    const rawVal = selectedPreset.value
    const presetKey = rawVal.startsWith('dataset:') ? rawVal.replace('dataset:', '') : rawVal
    await store.loadPreset({
      preset: presetKey,
      seed: scenarioSeed.value,
      tasks: customTaskCount.value ?? undefined,
      participants: customParticipantCount.value ?? undefined,
      clearExisting: true
    })
    message.success(
      t(
        `已加载场景 ${presetKey} (Seed=${scenarioSeed.value})：${store.tasks.length} 个任务 · ${store.participants.length} 个节点`,
        `Loaded ${presetKey} (Seed=${scenarioSeed.value}): ${store.tasks.length} tasks · ${store.participants.length} nodes`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('加载预设场景失败', 'Failed to load preset'))
  } finally {
    loadingPreset.value = false
  }
}

async function handleSpawnVirtual(): Promise<void> {
  spawningWorkers.value = true
  try {
    const spawned = await crowdosApi.spawnWorkers({
      count: 5,
      nodeType: spawnNodeType.value,
      maliciousRatio: 0.15,
      minReliability: 0.65,
      maxReliability: 0.98
    })
    await store.refreshSnapshot()
    await store.refreshPrivacy()
    message.success(
      t(
        `已注入 ${spawned.length} 个虚拟节点 (${spawnNodeType.value})`,
        `Spawned ${spawned.length} virtual nodes (${spawnNodeType.value})`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('生成虚拟节点失败', 'Failed to spawn virtual nodes'))
  } finally {
    spawningWorkers.value = false
  }
}

async function handleResetSandbox(): Promise<void> {
  stopAutoStep()
  resetting.value = true
  try {
    await store.resetSystem()
    message.info(
      t(
        '科研仿真画布已清空（历史归档与实验留档不受影响）',
        'Simulation canvas cleared (archived campaigns & experiment history preserved)'
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('清空画布失败', 'Failed to clear canvas'))
  } finally {
    resetting.value = false
  }
}

async function handleSelectAlgorithm(algoName: string): Promise<void> {
  try {
    await store.selectAlgorithm(algoName)
    message.success(t(`已切换调度算法：${algoName}`, `Switched algorithm: ${algoName}`))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('切换算法失败', 'Failed to switch algorithm'))
  }
}

async function handleDispatch(): Promise<void> {
  if (store.tasks.length === 0 || store.participants.length === 0) {
    message.warning(
      t('当前仿真画布缺少任务或节点，请先加载预设场景', 'Canvas lacks tasks or nodes; load a preset first')
    )
    return
  }
  dispatching.value = true
  try {
    const res = await store.dispatchTasks({
      algorithm: store.activeAlgorithm,
      privacyEpsilon: store.privacyConfig?.enabled ? store.privacyConfig.epsilon : undefined
    })
    const overhead =
      res.travelOverheadRatio != null && Number.isFinite(res.travelOverheadRatio)
        ? t(
            ` · Geo-DP 路程增幅 ${(res.travelOverheadRatio * 100).toFixed(1)}%`,
            ` · Geo-DP overhead ${(res.travelOverheadRatio * 100).toFixed(1)}%`
          )
        : ''
    message.success(
      t(
        `[${res.algorithm}] 派单完成：匹配 ${res.dispatchedTaskCount} 个任务 · ${res.totalAssignedWorkers} 人次 · 总距离 ${res.totalTravelDistance.toFixed(1)}${overhead}`,
        `[${res.algorithm}] Dispatched ${res.dispatchedTaskCount} tasks · ${res.totalAssignedWorkers} assignments · Dist ${res.totalTravelDistance.toFixed(1)}${overhead}`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('一键派单失败', 'Dispatch failed'))
  } finally {
    dispatching.value = false
  }
}

async function handleStepOnce(): Promise<boolean> {
  if (store.tasks.length === 0) {
    message.warning(t('当前无仿真任务，请先加载预设场景', 'No simulation tasks; load a preset first'))
    return false
  }
  stepping.value = true
  try {
    const res = await store.hybridStep({
      autoDispatch: true,
      autoEvaluate: true,
      evaluationMethod: 'truth-discovery'
    })
    message.success(
      t(
        `第 ${res.stepNumber} 轮推进完成：移动 ${res.movedWorkers} 人 · 新上报 ${res.newSubmissions} 份 · 爽约 ${res.dropouts} 次 · TRO 质检 ${res.evaluatedTasks} 项`,
        `Step #${res.stepNumber}: ${res.movedWorkers} moved · ${res.newSubmissions} reports · ${res.dropouts} dropouts · ${res.evaluatedTasks} TRO checks`
      )
    )
    return true
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('模拟推进失败', 'Simulation step failed'))
    return false
  } finally {
    stepping.value = false
  }
}

function stopAutoStep(): void {
  autoStepping.value = false
  if (autoStepTimer !== null) {
    window.clearTimeout(autoStepTimer)
    autoStepTimer = null
  }
}

async function runAutoStepLoop(): Promise<void> {
  if (!autoStepping.value) return
  const ok = await handleStepOnce()
  if (!ok || !autoStepping.value) {
    stopAutoStep()
    return
  }
  autoStepRounds.value += 1
  const remaining = store.tasks.filter((tk) => tk.status !== 'COMPLETED' && tk.status !== 'CLOSED').length
  if (remaining === 0) {
    message.info(
      t(
        `连续仿真已自动结束（全部任务已完成，共推进 ${autoStepRounds.value} 轮）`,
        `Auto-run finished (all tasks completed in ${autoStepRounds.value} steps)`
      )
    )
    stopAutoStep()
    return
  }
  autoStepTimer = window.setTimeout(() => {
    void runAutoStepLoop()
  }, 2200)
}

function toggleAutoStep(): void {
  if (autoStepping.value) {
    stopAutoStep()
    message.info(
      t(
        `已停止连续仿真（共推进 ${autoStepRounds.value} 轮）`,
        `Auto-run stopped (${autoStepRounds.value} steps)`
      )
    )
    return
  }
  if (store.tasks.length === 0) {
    message.warning(t('当前画布为空，请先加载场景再开启连续仿真', 'Canvas is empty; load a preset first'))
    return
  }
  autoStepping.value = true
  autoStepRounds.value = 0
  void runAutoStepLoop()
}

async function handleTroPreview(): Promise<void> {
  const candidates = store.tasks.filter((tk) => tk.submissionCount > 0)
  if (candidates.length === 0) {
    message.warning(
      t(
        '暂无已收到上报数据的任务，请先执行「一键派单」与「模拟上报 1 轮」',
        'No tasks have submissions yet; run Dispatch and Step 1x first'
      )
    )
    return
  }
  const target =
    (props.selectedTaskId ? candidates.find((tk) => tk.id === props.selectedTaskId) : null) ??
    candidates[0]

  evaluatingTro.value = true
  try {
    const res = await crowdosApi.evaluateTask(target.id, {
      method: 'truth-discovery',
      previewOnly: true
    })
    emit('tro-preview', res)
    await store.refreshSnapshot()
    const qr = res.qualityReport
    const truthText =
      qr.aggregatedNumericTruth != null
        ? qr.aggregatedNumericTruth.toFixed(2)
        : qr.aggregatedCategoryTruth ?? 'N/A'
    message.success(
      t(
        `TRO 真值试算完成 [${target.title}]：聚合真值 ${truthText} · 置信度 ${(qr.confidence * 100).toFixed(1)}% · 检出异常 ${qr.anomalyParticipantIds.length} 人（仅预览不关单）`,
        `TRO preview [${target.title}]: truth ${truthText} · conf ${(qr.confidence * 100).toFixed(1)}% · ${qr.anomalyParticipantIds.length} anomalies (preview only)`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('TRO 真值试算失败', 'TRO preview failed'))
  } finally {
    evaluatingTro.value = false
  }
}

// Real Dataset Importer helpers
function normalizeRawDatasetInput(rawText: string, format: string): string {
  const trimmed = rawText.trim()
  if (!trimmed.startsWith('[') && !trimmed.startsWith('{')) {
    return rawText
  }
  try {
    const parsed = JSON.parse(trimmed) as unknown
    const rows = Array.isArray(parsed)
      ? parsed
      : parsed && typeof parsed === 'object' && Array.isArray((parsed as Record<string, unknown>).records)
        ? ((parsed as Record<string, unknown>).records as unknown[])
        : null
    if (!rows || rows.length === 0) return rawText

    const lines: string[] = []
    if (format === 'FOURSQUARE') {
      lines.push('userId\tvenueId\tcategory\tlat\tlng\ttimestamp')
      rows.forEach((item, idx) => {
        if (!item || typeof item !== 'object') return
        const r = item as Record<string, unknown>
        const uid = String(r.userId ?? r.user ?? r.participantId ?? `u${(idx % 8) + 1}`)
        const vid = String(r.venueId ?? r.poiId ?? `v${idx + 1}`)
        const cat = String(r.category ?? r.skill ?? 'sensor')
        const lat = Number(r.lat ?? r.latitude ?? r.y ?? 34.032)
        const lng = Number(r.lng ?? r.lon ?? r.longitude ?? r.x ?? 108.765)
        const ts = String(r.timestamp ?? r.time ?? Date.now())
        lines.push(`${uid}\t${vid}\t${cat}\t${lat}\t${lng}\t${ts}`)
      })
      return lines.join('\n')
    }

    lines.push('id,lat,lng,timestamp')
    rows.forEach((item, idx) => {
      if (!item || typeof item !== 'object') return
      const r = item as Record<string, unknown>
      const id = String(r.id ?? r.taxiId ?? r.userId ?? r.participantId ?? `n${(idx % 10) + 1}`)
      const lat = Number(r.lat ?? r.latitude ?? r.y ?? 34.032)
      const lng = Number(r.lng ?? r.lon ?? r.longitude ?? r.x ?? 108.765)
      const ts = String(r.timestamp ?? r.time ?? Date.now())
      lines.push(`${id},${lat},${lng},${ts}`)
    })
    return lines.join('\n')
  } catch {
    return rawText
  }
}

function handleFileSelected(evt: Event): void {
  const input = evt.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  importFileName.value = `${file.name} (${(file.size / 1024).toFixed(1)} KB)`
  const lower = file.name.toLowerCase()
  if (lower.endsWith('.plt')) {
    importForm.format = 'GEOLIFE'
  } else if (lower.endsWith('.tsv')) {
    importForm.format = 'FOURSQUARE'
  }
  const reader = new FileReader()
  reader.onload = () => {
    importForm.rawContent = typeof reader.result === 'string' ? reader.result : ''
  }
  reader.readAsText(file, 'utf-8')
}

async function handleQuickImportSample(sampleId: string): Promise<void> {
  importingDataset.value = true
  importBanner.value = ''
  try {
    const res = await crowdosApi.importDataset({
      sampleId,
      maxParticipants: importForm.maxParticipants,
      maxTasks: importForm.maxTasks,
      timeSlots: importForm.timeSlots,
      taskRadius: importForm.taskRadius,
      seed: importForm.seed,
      loadToCanvas: true,
      clearExisting: importForm.clearExisting
    })
    await Promise.all([store.refreshSnapshot(), store.refreshPrivacy(), store.refreshExperimentRuns()])
    importBanner.value = t(
      `已加载真实样本 ${res.datasetId} (${res.format})：${store.participants.length} 节点 · ${store.tasks.length} 任务`,
      `Loaded real sample ${res.datasetId} (${res.format}): ${store.participants.length} nodes · ${store.tasks.length} tasks`
    )
    message.success(importBanner.value)
    emit('dataset-imported')
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('加载真实样本失败', 'Failed to load sample dataset'))
  } finally {
    importingDataset.value = false
  }
}

async function handleImportCustomDataset(): Promise<void> {
  if (!importForm.rawContent.trim()) {
    message.warning(
      t('请先选择本地数据文件或粘贴原始轨迹/签到文本', 'Select a local file or paste raw trace/check-in text first')
    )
    return
  }
  importingDataset.value = true
  importBanner.value = ''
  try {
    const normalized = normalizeRawDatasetInput(importForm.rawContent, importForm.format)
    const res = await crowdosApi.importDataset({
      format: importForm.format,
      rawContent: normalized,
      scenarioName: importForm.scenarioName.trim() || undefined,
      maxParticipants: importForm.maxParticipants,
      maxTasks: importForm.maxTasks,
      timeSlots: importForm.timeSlots,
      taskRadius: importForm.taskRadius,
      seed: importForm.seed,
      loadToCanvas: true,
      clearExisting: importForm.clearExisting
    })
    await Promise.all([store.refreshSnapshot(), store.refreshPrivacy(), store.refreshExperimentRuns()])
    importBanner.value = t(
      `导入成功：${res.datasetId} (${res.format}) 已载入仿真地图（${store.participants.length} 节点 · ${store.tasks.length} 任务）`,
      `Imported ${res.datasetId} (${res.format}) onto map (${store.participants.length} nodes · ${store.tasks.length} tasks)`
    )
    message.success(importBanner.value)
    emit('dataset-imported')
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('导入自定义真实数据集失败', 'Custom dataset import failed'))
  } finally {
    importingDataset.value = false
  }
}

onBeforeUnmount(() => {
  stopAutoStep()
})
</script>

<template>
  <section class="crowdos-surface-card p-5 space-y-4">
    <!-- Row 1: Clean Timeless Academic Header & Subtle Monochrome Status Strip -->
    <div class="flex flex-wrap items-center justify-between gap-3 pb-3.5 border-b border-[var(--crowdos-border)]">
      <div class="flex items-center gap-3 flex-wrap">
        <div
          class="w-9 h-9 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0"
        >
          <FlaskConical class="w-[18px] h-[18px]" :stroke-width="1.8" />
        </div>
        <div class="space-y-0.5">
          <h1 class="text-[15px] font-semibold tracking-tight text-[var(--crowdos-text)] m-0">
            {{ t('科研实验与仿真沙盒平台', 'Research Lab & Simulation Sandbox') }}
          </h1>
          <p class="text-xs text-[var(--crowdos-text-muted)] m-0">
            {{
              t(
                '确定性可复现仿真沙盒 · 与实景采集工作台数据隔离',
                'Deterministic reproducible sandbox · Isolated from Field Operations'
              )
            }}
          </p>
        </div>
      </div>

      <div class="flex flex-wrap items-center gap-2">
        <span
          class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-xs crowdos-mono bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] border border-[var(--crowdos-border)]"
        >
          <span>{{ t('任务', 'Tasks') }}</span>
          <strong class="text-[var(--crowdos-text)]">{{ store.activeTaskCount }}/{{ store.tasks.length }}</strong>
        </span>
        <span
          class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-xs crowdos-mono bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] border border-[var(--crowdos-border)]"
        >
          <span>{{ t('节点', 'Nodes') }}</span>
          <strong class="text-[var(--crowdos-text)]">{{ store.participants.length }}</strong>
          <span class="opacity-75">
            ({{ t(`虚${store.virtualWorkerCount}/真${store.humanWorkerCount}`, `V${store.virtualWorkerCount}/H${store.humanWorkerCount}`) }})
          </span>
        </span>
        <NButton
          size="small"
          :type="importerExpanded ? 'primary' : 'default'"
          secondary
          @click="importerExpanded = !importerExpanded"
        >
          <template #icon>
            <Upload class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          <span>{{ t('导入真实数据集', 'Import Real Dataset') }}</span>
          <ChevronUp v-if="importerExpanded" class="w-3.5 h-3.5 ml-1" :stroke-width="1.8" />
          <ChevronDown v-else class="w-3.5 h-3.5 ml-1" :stroke-width="1.8" />
        </NButton>
      </div>
    </div>

    <!-- Row 2: Unified Academic Control Bar (Calm Monochrome + Single Primary CTA) -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <!-- Left: Scenario + Seed + Algorithm Selector -->
      <div class="flex flex-wrap items-center gap-2">
        <NSelect
          v-model:value="selectedPreset"
          :options="scenarioOptions"
          size="small"
          class="w-60 sm:w-64"
          :title="selectedPresetHint"
        />
        <NInputNumber
          v-model:value="scenarioSeed"
          size="small"
          class="w-28 crowdos-mono"
          :min="1"
          :step="1"
        >
          <template #prefix>
            <span class="text-[11px] text-[var(--crowdos-text-muted)]">Seed</span>
          </template>
        </NInputNumber>
        <NPopover trigger="click" placement="bottom">
          <template #trigger>
            <NButton
              size="small"
              quaternary
              :title="t('自定义任务数与节点数规模', 'Customize task and node counts')"
            >
              <template #icon>
                <SlidersHorizontal class="w-3.5 h-3.5" :stroke-width="1.8" />
              </template>
              {{ t('规模', 'Scale') }}
            </NButton>
          </template>
          <div class="space-y-2.5 w-56 p-1">
            <div class="text-xs font-semibold text-[var(--crowdos-text)]">
              {{ t('自定义场景规模（留空使用预设默认）', 'Custom Scale (blank = preset default)') }}
            </div>
            <NInputNumber
              v-model:value="customTaskCount"
              size="small"
              clearable
              :min="2"
              :max="200"
              :placeholder="t('任务数 (默认)', 'Tasks (default)')"
            >
              <template #prefix>{{ t('任务:', 'Tasks:') }}</template>
            </NInputNumber>
            <NInputNumber
              v-model:value="customParticipantCount"
              size="small"
              clearable
              :min="2"
              :max="200"
              :placeholder="t('节点数 (默认)', 'Nodes (default)')"
            >
              <template #prefix>{{ t('节点:', 'Nodes:') }}</template>
            </NInputNumber>
          </div>
        </NPopover>

        <span class="hidden lg:inline-block w-px h-5 bg-[var(--crowdos-border)] mx-0.5" />

        <NSelect
          :value="store.activeAlgorithm"
          :options="algorithmSelectOptions"
          size="small"
          filterable
          class="w-60 sm:w-64"
          @update:value="handleSelectAlgorithm"
        />

        <!-- @PaperReference Hover Citation Popover -->
        <NPopover v-if="currentAlgoMeta" trigger="hover" placement="bottom-start" :max-width="380">
          <template #trigger>
            <span
              class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-lg text-[11px] font-medium cursor-help border transition-colors"
              :class="
                currentAlgoMeta.hasPaperReference
                  ? 'bg-blue-500/10 border-blue-500/35 text-blue-700 dark:text-blue-300'
                  : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]'
              "
            >
              <BookOpen class="w-3 h-3 shrink-0" :stroke-width="1.85" />
              <span v-if="currentAlgoMeta.hasPaperReference" class="crowdos-mono">
                {{ formatShortVenue(currentAlgoMeta.venue, currentAlgoMeta.year) }}
              </span>
              <span v-else>{{ currentAlgoMeta.builtIn ? 'Baseline' : 'SPI' }}</span>
            </span>
          </template>
          <div class="space-y-2 text-xs">
            <div class="flex items-center justify-between gap-2">
              <strong class="text-sm text-[var(--crowdos-text)]">{{ currentAlgoMeta.name }}</strong>
              <NTag
                size="tiny"
                :bordered="false"
                :type="currentAlgoMeta.hasPaperReference ? 'info' : 'default'"
              >
                {{
                  currentAlgoMeta.hasPaperReference
                    ? `${currentAlgoMeta.venue} ${currentAlgoMeta.year}`
                    : currentAlgoMeta.category || 'Baseline'
                }}
              </NTag>
            </div>
            <div
              v-if="currentAlgoMeta.hasPaperReference"
              class="font-semibold text-[var(--crowdos-accent)] leading-snug"
            >
              {{ currentAlgoMeta.paperTitle }}
            </div>
            <div
              v-if="currentAlgoMeta.hasPaperReference && currentAlgoMeta.authors"
              class="text-[11px] text-[var(--crowdos-text-muted)]"
            >
              {{ currentAlgoMeta.authors }}
            </div>
            <p class="m-0 text-[var(--crowdos-text-muted)] leading-relaxed">
              {{ currentAlgoMeta.summary }}
            </p>
            <div v-if="currentAlgoMeta.supportedConstraints?.length" class="flex flex-wrap gap-1 pt-1">
              <NTag
                v-for="c in currentAlgoMeta.supportedConstraints"
                :key="c"
                size="tiny"
                :bordered="false"
              >
                {{ c }}
              </NTag>
            </div>
          </div>
        </NPopover>
      </div>

      <!-- Right: Primary Dispatch CTA + Calm Secondary Execution Controls -->
      <div class="flex flex-wrap items-center gap-2">
        <NButton
          size="small"
          type="primary"
          :loading="dispatching"
          @click="handleDispatch"
        >
          <template #icon>
            <Zap class="w-3.5 h-3.5" :stroke-width="1.85" />
          </template>
          {{ t('一键派单', 'Dispatch') }}
        </NButton>

        <NButton
          size="small"
          secondary
          :loading="loadingPreset"
          @click="handleLoadPreset"
        >
          <template #icon>
            <Layers class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          {{ t('加载场景', 'Load Preset') }}
        </NButton>

        <NButton
          size="small"
          secondary
          :loading="stepping"
          @click="handleStepOnce"
        >
          <template #icon>
            <Play class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          {{ t('模拟上报 1 轮', 'Step 1x') }}
        </NButton>

        <NButton
          size="small"
          :type="autoStepping ? 'warning' : 'default'"
          secondary
          @click="toggleAutoStep"
        >
          <template #icon>
            <Pause v-if="autoStepping" class="w-3.5 h-3.5" :stroke-width="1.8" />
            <FastForward v-else class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          {{
            autoStepping
              ? t(`停止连续跑 (#${autoStepRounds})`, `Stop (#${autoStepRounds})`)
              : t('连续跑', 'Auto Run')
          }}
        </NButton>

        <NButton
          size="small"
          secondary
          :loading="evaluatingTro"
          :title="
            tasksWithSubmissionsCount > 0
              ? t(
                  `可试算 ${tasksWithSubmissionsCount} 个已有上报的任务（仅预览不结单）`,
                  `${tasksWithSubmissionsCount} tasks ready for TRO preview`
                )
              : t('需先模拟上报数据后试算 TRO 真值', 'Run a simulation step before TRO preview')
          "
          @click="handleTroPreview"
        >
          <template #icon>
            <Microscope class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          {{ t('试算 TRO 真值', 'TRO Preview') }}
        </NButton>

        <span class="hidden xl:inline-block w-px h-5 bg-[var(--crowdos-border)] mx-0.5" />

        <NSelect
          v-model:value="spawnNodeType"
          :options="spawnNodeOptions"
          size="small"
          class="w-36"
        />

        <NButton
          size="small"
          secondary
          :loading="spawningWorkers"
          @click="handleSpawnVirtual"
        >
          <template #icon>
            <Plus class="w-3.5 h-3.5" :stroke-width="1.85" />
          </template>
          {{ t('+5 虚拟节点', '+5 Virtual') }}
        </NButton>

        <NButton
          size="small"
          quaternary
          :loading="resetting"
          :title="t('仅清空仿真画布，不删除历史归档与实验记录', 'Clears canvas only; preserves history')"
          @click="handleResetSandbox"
        >
          <template #icon>
            <Trash2 class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          {{ t('清空', 'Clear') }}
        </NButton>
      </div>
    </div>

    <!-- Collapsible Real-World Dataset Importer Drawer -->
    <div
      v-if="importerExpanded"
      class="pt-4 border-t border-[var(--crowdos-border)] space-y-3.5"
    >
      <div class="flex flex-wrap items-center justify-between gap-2.5">
        <div class="flex items-center gap-2">
          <Database class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
          <div>
            <div class="text-xs font-semibold text-[var(--crowdos-text)]">
              {{
                t(
                  '真实公开数据集导入器 (GeoLife / Foursquare / Urban Taxi / CSV-JSON)',
                  'Real-World Dataset Importer (GeoLife / Foursquare / Urban Taxi / CSV-JSON)'
                )
              }}
            </div>
            <p class="text-[11px] text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                t(
                  '一键加载内置公开样本，或上传/粘贴本地 .plt / .tsv / .csv / .json 轨迹与签到文本映射至仿真地图',
                  'Load built-in public samples in 1 click, or upload/paste local .plt / .tsv / .csv / .json trace data'
                )
              }}
            </p>
          </div>
        </div>
        <div class="flex flex-wrap gap-1.5">
          <NButton
            v-for="ds in props.datasets"
            :key="ds.id"
            size="tiny"
            secondary
            :loading="importingDataset"
            @click="handleQuickImportSample(ds.id)"
          >
            {{ ds.name }} ({{ ds.participantCount }}/{{ ds.taskCount }})
          </NButton>
        </div>
      </div>

      <div class="grid grid-cols-1 md:grid-cols-12 gap-3">
        <div class="md:col-span-4">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1">
            {{ t('数据集格式', 'Dataset Format') }}
          </label>
          <NSelect v-model:value="importForm.format" :options="datasetFormatOptions" size="small" />
        </div>
        <div class="md:col-span-4">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1">
            {{ t('自定义场景名（可选）', 'Custom Scenario Name (Optional)') }}
          </label>
          <NInput
            v-model:value="importForm.scenarioName"
            size="small"
            :placeholder="t('例如：beijing-haidian-exp', 'e.g. beijing-haidian-exp')"
          />
        </div>
        <div class="md:col-span-4">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1">
            {{ t('本地文件上传 (.plt / .tsv / .csv / .json)', 'Upload Local File (.plt / .tsv / .csv / .json)') }}
          </label>
          <input
            type="file"
            accept=".plt,.tsv,.csv,.json,.txt"
            class="text-xs text-[var(--crowdos-text-muted)] file:mr-2.5 file:py-1 file:px-3 file:rounded-lg file:border file:border-[var(--crowdos-border)] file:text-xs file:font-medium file:bg-[var(--crowdos-surface-muted)] file:text-[var(--crowdos-text)] hover:file:border-blue-500/40 cursor-pointer w-full"
            @change="handleFileSelected"
          />
          <div v-if="importFileName" class="text-[11px] text-emerald-600 dark:text-emerald-400 mt-1 crowdos-mono truncate">
            {{ importFileName }}
          </div>
        </div>

        <div class="md:col-span-12">
          <NInput
            v-model:value="importForm.rawContent"
            type="textarea"
            :rows="3"
            size="small"
            class="crowdos-mono"
            :placeholder="
              t(
                '粘贴 GeoLife (.plt)、Foursquare (.tsv)、Urban Taxi (.csv) 原始文本，或 JSON 轨迹数组 [{ id, lat, lng, timestamp }]...',
                'Paste GeoLife (.plt), Foursquare (.tsv), Urban Taxi (.csv), or JSON traces [{ id, lat, lng, timestamp }]...'
              )
            "
          />
        </div>

        <div class="md:col-span-12 flex flex-wrap items-center justify-between gap-2.5">
          <div class="flex flex-wrap items-center gap-2">
            <NInputNumber v-model:value="importForm.maxParticipants" size="small" class="w-32 crowdos-mono" :min="2" :max="200">
              <template #prefix>{{ t('工人≤', 'Workers≤') }}</template>
            </NInputNumber>
            <NInputNumber v-model:value="importForm.maxTasks" size="small" class="w-32 crowdos-mono" :min="2" :max="200">
              <template #prefix>{{ t('任务≤', 'Tasks≤') }}</template>
            </NInputNumber>
            <NInputNumber v-model:value="importForm.timeSlots" size="small" class="w-28 crowdos-mono" :min="1" :max="10">
              <template #prefix>{{ t('时段', 'Slots') }}</template>
            </NInputNumber>
            <NInputNumber v-model:value="importForm.taskRadius" size="small" class="w-28 crowdos-mono" :min="5" :max="80">
              <template #prefix>{{ t('半径', 'Radius') }}</template>
            </NInputNumber>
            <NInputNumber v-model:value="importForm.seed" size="small" class="w-28 crowdos-mono" :min="1">
              <template #prefix>Seed</template>
            </NInputNumber>
            <NCheckbox v-model:checked="importForm.clearExisting">
              {{ t('覆盖当前画布', 'Replace canvas') }}
            </NCheckbox>
          </div>

          <div class="flex items-center gap-2">
            <NButton
              size="small"
              quaternary
              @click="
                () => {
                  importForm.rawContent = ''
                  importFileName = ''
                  importBanner = ''
                }
              "
            >
              {{ t('清空文本', 'Clear Text') }}
            </NButton>
            <NButton
              size="small"
              type="primary"
              :loading="importingDataset"
              @click="handleImportCustomDataset"
            >
              <template #icon>
                <Upload class="w-3.5 h-3.5" :stroke-width="1.8" />
              </template>
              {{ t('解析并导入到地图', 'Parse & Load to Map') }}
            </NButton>
          </div>
        </div>
      </div>

      <NAlert v-if="importBanner" type="success" :bordered="false" class="text-xs">
        {{ importBanner }}
      </NAlert>
    </div>
  </section>
</template>
