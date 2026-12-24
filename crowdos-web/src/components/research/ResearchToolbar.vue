<script setup lang="ts">
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NCheckbox,
  NInput,
  NInputNumber,
  NPopover,
  NSelect,
  NSpace,
  NTag,
  useMessage,
  type SelectGroupOption,
  type SelectOption
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type {
  AlgorithmEntry,
  DatasetSummary,
  EvaluateTaskResponse
} from '@/types/crowdos'
import { buildScenarioSelectGroups, SYNTHETIC_PRESETS } from './researchUtils'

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

const scenarioOptions = computed(() => buildScenarioSelectGroups(props.datasets))

const spawnNodeOptions: SelectOption[] = [
  { label: '混合平台 (MIXED)', value: 'MIXED' },
  { label: '🚶 行人终端 (HUMAN)', value: 'HUMAN' },
  { label: '🚁 无人机 (UAV)', value: 'UAV' },
  { label: '🚗 车载节点 (VEHICLE)', value: 'VEHICLE' }
]

const datasetFormatOptions: SelectOption[] = [
  { label: 'GeoLife GPS 轨迹 (.plt / .csv)', value: 'GEOLIFE' },
  { label: 'Foursquare / Gowalla 签到 (.tsv / .csv)', value: 'FOURSQUARE' },
  { label: 'Urban Taxi 出租车轨迹 (.csv / .json)', value: 'TAXI' }
]

const algorithmSelectOptions = computed<SelectGroupOption[]>(() => {
  const paperAlgos = store.algorithms.filter((a) => a.hasPaperReference)
  const builtInBaselines = store.algorithms.filter((a) => !a.hasPaperReference && a.builtIn)
  const spiExtensions = store.algorithms.filter((a) => !a.hasPaperReference && !a.builtIn)

  const groups: SelectGroupOption[] = []
  if (paperAlgos.length > 0) {
    groups.push({
      type: 'group',
      label: `★ 西工大顶会/顶刊论文算法 (${paperAlgos.length})`,
      key: 'paper',
      children: paperAlgos.map((a) => ({
        label: `★ ${a.name} · ${a.venue} ${a.year}`,
        value: a.name
      }))
    })
  }
  if (builtInBaselines.length > 0) {
    groups.push({
      type: 'group',
      label: `经典内置基线算法 (${builtInBaselines.length})`,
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
      label: `异构协同与博弈激励 SPI 扩展 (${spiExtensions.length})`,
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
  return found?.description ?? '加载内置真实轨迹示范样本到仿真地图'
})

const tasksWithSubmissionsCount = computed(
  () => store.tasks.filter((t) => t.submissionCount > 0).length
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
      `已加载场景 ${presetKey} (Seed=${scenarioSeed.value})：${store.tasks.length} 个任务 · ${store.participants.length} 个节点`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载预设场景失败')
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
    message.success(`已注入 ${spawned.length} 个虚拟节点 (${spawnNodeType.value})`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '生成虚拟节点失败')
  } finally {
    spawningWorkers.value = false
  }
}

async function handleResetSandbox(): Promise<void> {
  stopAutoStep()
  resetting.value = true
  try {
    await store.resetSystem()
    message.info('科研仿真画布已清空（历史归档与实验留档不受影响）')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '清空画布失败')
  } finally {
    resetting.value = false
  }
}

async function handleSelectAlgorithm(algoName: string): Promise<void> {
  try {
    await store.selectAlgorithm(algoName)
    message.success(`已切换调度算法：${algoName}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换算法失败')
  }
}

async function handleDispatch(): Promise<void> {
  if (store.tasks.length === 0 || store.participants.length === 0) {
    message.warning('当前仿真画布缺少任务或节点，请先加载预设场景')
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
        ? ` · Geo-DP 路程增幅 ${(res.travelOverheadRatio * 100).toFixed(1)}%`
        : ''
    message.success(
      `[${res.algorithm}] 派单完成：匹配 ${res.dispatchedTaskCount} 个任务 · ${res.totalAssignedWorkers} 人次 · 总距离 ${res.totalTravelDistance.toFixed(1)}${overhead}`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '一键派单失败')
  } finally {
    dispatching.value = false
  }
}

async function handleStepOnce(): Promise<boolean> {
  if (store.tasks.length === 0) {
    message.warning('当前无仿真任务，请先加载预设场景')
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
      `第 ${res.stepNumber} 轮推进完成：移动 ${res.movedWorkers} 人 · 新上报 ${res.newSubmissions} 份 · 爽约 ${res.dropouts} 次 · TRO 质检 ${res.evaluatedTasks} 项`
    )
    return true
  } catch (err) {
    message.error(err instanceof Error ? err.message : '模拟推进失败')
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
  const remaining = store.tasks.filter((t) => t.status !== 'COMPLETED' && t.status !== 'CLOSED').length
  if (remaining === 0) {
    message.info(`连续仿真已自动结束（全部任务已完成，共推进 ${autoStepRounds.value} 轮）`)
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
    message.info(`已停止连续仿真（共推进 ${autoStepRounds.value} 轮）`)
    return
  }
  if (store.tasks.length === 0) {
    message.warning('当前画布为空，请先加载场景再开启连续仿真')
    return
  }
  autoStepping.value = true
  autoStepRounds.value = 0
  void runAutoStepLoop()
}

async function handleTroPreview(): Promise<void> {
  const candidates = store.tasks.filter((t) => t.submissionCount > 0)
  if (candidates.length === 0) {
    message.warning('暂无已收到上报数据的任务，请先执行「⚡ 一键派单」与「▶ 模拟上报 1 轮」')
    return
  }
  const target =
    (props.selectedTaskId ? candidates.find((t) => t.id === props.selectedTaskId) : null) ??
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
      `TRO 真值试算完成 [${target.title}]：聚合真值 ${truthText} · 置信度 ${(qr.confidence * 100).toFixed(1)}% · 检出异常 ${qr.anomalyParticipantIds.length} 人（仅预览不关单）`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : 'TRO 真值试算失败')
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
    importBanner.value = `已加载真实样本 ${res.datasetId} (${res.format})：${store.participants.length} 节点 · ${store.tasks.length} 任务`
    message.success(importBanner.value)
    emit('dataset-imported')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载真实样本失败')
  } finally {
    importingDataset.value = false
  }
}

async function handleImportCustomDataset(): Promise<void> {
  if (!importForm.rawContent.trim()) {
    message.warning('请先选择本地数据文件或粘贴原始轨迹/签到文本')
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
    importBanner.value = `导入成功：${res.datasetId} (${res.format}) 已载入仿真地图（${store.participants.length} 节点 · ${store.tasks.length} 任务）`
    message.success(importBanner.value)
    emit('dataset-imported')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '导入自定义真实数据集失败')
  } finally {
    importingDataset.value = false
  }
}

onBeforeUnmount(() => {
  stopAutoStep()
})
</script>

<template>
  <NCard size="small" class="rounded-xl border border-slate-200/90 dark:border-slate-800 shadow-sm">
    <div class="space-y-3">
      <!-- Top Title & Mode Distinction Strip -->
      <div class="flex flex-wrap items-center justify-between gap-2 pb-2 border-b border-slate-200/80 dark:border-slate-800">
        <div class="flex items-center gap-2.5 flex-wrap">
          <span class="text-base font-bold text-slate-900 dark:text-slate-100">
            🔬 科研实验与仿真沙盒平台
          </span>
          <NTag size="small" type="info" round :bordered="false">
            与实景采集工作台彻底隔离
          </NTag>
          <NTag size="small" type="success" round :bordered="false" class="crowdos-mono">
            {{ store.algorithms.length || 15 }} 算法 · {{ store.algorithms.filter((a) => a.hasPaperReference).length || 8 }} 篇顶刊论文
          </NTag>
        </div>
        <NSpace :size="6" align="center" :wrap="true">
          <NTag size="small" :bordered="false" class="crowdos-mono">
            任务 {{ store.activeTaskCount }}/{{ store.tasks.length }}
          </NTag>
          <NTag size="small" :bordered="false" class="crowdos-mono">
            节点 {{ store.participants.length }} (虚{{ store.virtualWorkerCount }}/真{{ store.humanWorkerCount }})
          </NTag>
          <NButton
            size="tiny"
            :type="importerExpanded ? 'primary' : 'default'"
            secondary
            @click="importerExpanded = !importerExpanded"
          >
            📂 {{ importerExpanded ? '收起真实数据导入' : '导入真实数据集 (.plt/.tsv/.csv/.json)' }}
          </NButton>
        </NSpace>
      </div>

      <!-- Row 1: Synthetic Preset Loader + Heterogeneous Virtual Node Generator -->
      <div class="grid grid-cols-1 xl:grid-cols-12 gap-2.5 items-center">
        <div class="xl:col-span-7 flex flex-wrap items-center gap-2">
          <span class="text-xs font-semibold text-slate-500 dark:text-slate-400 shrink-0">
            ① 场景预设
          </span>
          <NSelect
            v-model:value="selectedPreset"
            :options="scenarioOptions"
            size="small"
            class="w-64 sm:w-72"
            :title="selectedPresetHint"
          />
          <NInputNumber
            v-model:value="scenarioSeed"
            size="small"
            class="w-28"
            :min="1"
            :step="1"
          >
            <template #prefix>Seed</template>
          </NInputNumber>
          <NPopover trigger="click" placement="bottom">
            <template #trigger>
              <NButton size="small" quaternary title="自定义任务数与节点数规模">
                ⚙ 规模
              </NButton>
            </template>
            <div class="space-y-2 w-56 p-1">
              <div class="text-xs font-semibold">自定义场景规模（留空使用预设默认）</div>
              <NInputNumber
                v-model:value="customTaskCount"
                size="small"
                clearable
                :min="2"
                :max="200"
                placeholder="任务数 (默认)"
              >
                <template #prefix>任务:</template>
              </NInputNumber>
              <NInputNumber
                v-model:value="customParticipantCount"
                size="small"
                clearable
                :min="2"
                :max="200"
                placeholder="节点数 (默认)"
              >
                <template #prefix>节点:</template>
              </NInputNumber>
            </div>
          </NPopover>
          <NButton
            size="small"
            type="primary"
            secondary
            :loading="loadingPreset"
            @click="handleLoadPreset"
          >
            📦 加载场景
          </NButton>
          <NButton
            size="small"
            quaternary
            type="error"
            :loading="resetting"
            title="仅清空仿真画布，不删除历史归档与实验记录"
            @click="handleResetSandbox"
          >
            清空
          </NButton>
        </div>

        <div class="xl:col-span-5 flex flex-wrap items-center xl:justify-end gap-2">
          <span class="text-xs font-semibold text-slate-500 dark:text-slate-400 shrink-0">
            ② 异构节点注入
          </span>
          <NSelect
            v-model:value="spawnNodeType"
            :options="spawnNodeOptions"
            size="small"
            class="w-44"
          />
          <NButton
            size="small"
            secondary
            type="info"
            :loading="spawningWorkers"
            @click="handleSpawnVirtual"
          >
            +5 虚拟节点
          </NButton>
        </div>
      </div>

      <!-- Row 2: Algorithm Selector with @PaperReference Tooltip + Dispatch / Step / Continuous / TRO -->
      <div class="flex flex-wrap items-center justify-between gap-2.5 pt-2 border-t border-slate-100 dark:border-slate-800/80">
        <div class="flex flex-wrap items-center gap-2">
          <span class="text-xs font-semibold text-slate-500 dark:text-slate-400 shrink-0">
            ③ 算法与仿真控制
          </span>
          <NSelect
            :value="store.activeAlgorithm"
            :options="algorithmSelectOptions"
            size="small"
            filterable
            class="w-64 sm:w-72"
            @update:value="handleSelectAlgorithm"
          />

          <!-- @PaperReference Badge + Rich Tooltip -->
          <NPopover v-if="currentAlgoMeta" trigger="hover" placement="bottom-start" :max-width="380">
            <template #trigger>
              <NTag
                size="small"
                round
                :type="currentAlgoMeta.hasPaperReference ? 'warning' : 'default'"
                class="cursor-help font-medium"
              >
                <template v-if="currentAlgoMeta.hasPaperReference">
                  ★ @PaperReference · {{ currentAlgoMeta.venue }} {{ currentAlgoMeta.year }}
                </template>
                <template v-else>
                  {{ currentAlgoMeta.builtIn ? '内置基线' : 'SPI 扩展' }} · {{ currentAlgoMeta.category }}
                </template>
              </NTag>
            </template>
            <div class="space-y-1.5 text-xs">
              <div class="flex items-center justify-between gap-2">
                <strong class="text-sm">{{ currentAlgoMeta.name }}</strong>
                <NTag
                  size="tiny"
                  :type="currentAlgoMeta.hasPaperReference ? 'warning' : 'info'"
                >
                  {{
                    currentAlgoMeta.hasPaperReference
                      ? `${currentAlgoMeta.venue} ${currentAlgoMeta.year}`
                      : currentAlgoMeta.category || 'Baseline'
                  }}
                </NTag>
              </div>
              <div v-if="currentAlgoMeta.hasPaperReference" class="font-semibold text-sky-600 dark:text-sky-300 leading-snug">
                {{ currentAlgoMeta.paperTitle }}
              </div>
              <div v-if="currentAlgoMeta.hasPaperReference && currentAlgoMeta.authors" class="text-[11px] text-slate-500 dark:text-slate-400">
                作者：{{ currentAlgoMeta.authors }}
              </div>
              <p class="m-0 text-slate-600 dark:text-slate-300 leading-relaxed">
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

        <NSpace :size="8" :wrap="true" align="center">
          <NButton
            size="small"
            type="primary"
            :loading="dispatching"
            @click="handleDispatch"
          >
            ⚡ 一键派单
          </NButton>
          <NButton
            size="small"
            secondary
            type="info"
            :loading="stepping"
            @click="handleStepOnce"
          >
            ▶ 模拟上报 1 轮
          </NButton>
          <NButton
            size="small"
            :type="autoStepping ? 'warning' : 'default'"
            secondary
            @click="toggleAutoStep"
          >
            {{ autoStepping ? `⏸ 停止连续跑 (#${autoStepRounds})` : '⏩ 连续跑' }}
          </NButton>
          <NButton
            size="small"
            secondary
            type="success"
            :loading="evaluatingTro"
            :title="
              tasksWithSubmissionsCount > 0
                ? `可试算 ${tasksWithSubmissionsCount} 个已有上报的任务（仅预览不结单）`
                : '需先模拟上报数据后试算 TRO 真值'
            "
            @click="handleTroPreview"
          >
            🔬 试算 TRO 真值
          </NButton>
        </NSpace>
      </div>

      <!-- Collapsible Real-World Dataset Importer Panel -->
      <div
        v-if="importerExpanded"
        class="pt-3 mt-1 border-t border-dashed border-slate-200 dark:border-slate-700/80 space-y-3"
      >
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <span class="text-xs font-bold text-slate-800 dark:text-slate-100">
              📂 真实公开数据集导入器 (GeoLife / Foursquare / Urban Taxi / CSV-JSON)
            </span>
            <p class="text-[11px] text-slate-500 dark:text-slate-400 m-0 mt-0.5">
              支持一键加载内置公开样本，或上传/粘贴本地 .plt / .tsv / .csv / .json 轨迹与签到文本直接映射至仿真地图
            </p>
          </div>
          <NSpace :size="6" :wrap="true">
            <NButton
              v-for="ds in props.datasets"
              :key="ds.id"
              size="tiny"
              type="info"
              secondary
              :loading="importingDataset"
              @click="handleQuickImportSample(ds.id)"
            >
              📍 {{ ds.name }} ({{ ds.participantCount }}人/{{ ds.taskCount }}任务)
            </NButton>
          </NSpace>
        </div>

        <div class="grid grid-cols-1 md:grid-cols-12 gap-2.5">
          <div class="md:col-span-4">
            <label class="block text-[11px] text-slate-500 mb-1">数据集格式</label>
            <NSelect v-model:value="importForm.format" :options="datasetFormatOptions" size="small" />
          </div>
          <div class="md:col-span-4">
            <label class="block text-[11px] text-slate-500 mb-1">自定义场景名（可选）</label>
            <NInput
              v-model:value="importForm.scenarioName"
              size="small"
              placeholder="例如：beijing-haidian-exp"
            />
          </div>
          <div class="md:col-span-4">
            <label class="block text-[11px] text-slate-500 mb-1">本地文件上传 (.plt/.tsv/.csv/.json)</label>
            <div class="flex items-center gap-2">
              <input
                type="file"
                accept=".plt,.tsv,.csv,.json,.txt"
                class="text-xs text-slate-600 dark:text-slate-300 file:mr-2 file:py-1 file:px-2.5 file:rounded-md file:border-0 file:text-xs file:font-medium file:bg-sky-500/15 file:text-sky-600 dark:file:text-sky-300 hover:file:bg-sky-500/25 cursor-pointer w-full"
                @change="handleFileSelected"
              />
            </div>
            <div v-if="importFileName" class="text-[11px] text-emerald-500 mt-0.5 crowdos-mono truncate">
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
              placeholder="粘贴 GeoLife (.plt)、Foursquare (.tsv)、Urban Taxi (.csv) 原始文本，或 JSON 轨迹数组 [{ id, lat, lng, timestamp }]..."
            />
          </div>

          <div class="md:col-span-12 flex flex-wrap items-center justify-between gap-2">
            <div class="flex flex-wrap items-center gap-2">
              <NInputNumber v-model:value="importForm.maxParticipants" size="small" class="w-32" :min="2" :max="200">
                <template #prefix>工人≤</template>
              </NInputNumber>
              <NInputNumber v-model:value="importForm.maxTasks" size="small" class="w-32" :min="2" :max="200">
                <template #prefix>任务≤</template>
              </NInputNumber>
              <NInputNumber v-model:value="importForm.timeSlots" size="small" class="w-28" :min="1" :max="10">
                <template #prefix>时段</template>
              </NInputNumber>
              <NInputNumber v-model:value="importForm.taskRadius" size="small" class="w-28" :min="5" :max="80">
                <template #prefix>半径</template>
              </NInputNumber>
              <NInputNumber v-model:value="importForm.seed" size="small" class="w-28" :min="1">
                <template #prefix>Seed</template>
              </NInputNumber>
              <NCheckbox v-model:checked="importForm.clearExisting">覆盖当前画布</NCheckbox>
            </div>
            <NSpace :size="6">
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
                清空文本
              </NButton>
              <NButton
                size="small"
                type="primary"
                :loading="importingDataset"
                @click="handleImportCustomDataset"
              >
                🗺 解析并导入到地图
              </NButton>
            </NSpace>
          </div>
        </div>

        <NAlert v-if="importBanner" type="success" :bordered="false" class="text-xs">
          {{ importBanner }}
        </NAlert>
      </div>
    </div>
  </NCard>
</template>
