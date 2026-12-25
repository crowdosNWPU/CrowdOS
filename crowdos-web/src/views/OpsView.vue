<script setup lang="ts">
import { computed, inject, onMounted, ref, watch } from 'vue'
import {
  NAlert,
  NBadge,
  NButton,
  NCard,
  NCheckbox,
  NDropdown,
  NEmpty,
  NModal,
  NSelect,
  NSpace,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type DropdownOption,
  type SelectOption
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import RealWorldMap, { type MapDrawMode } from '@/components/RealWorldMap.vue'
import BulkImportModal from '@/components/ops/BulkImportModal.vue'
import BundlesAndReuseModal, { type BundlesReuseTabKey } from '@/components/ops/BundlesAndReuseModal.vue'
import CampaignArchivePanel from '@/components/ops/CampaignArchivePanel.vue'
import ComplexTaskDecomposeModal, { type DecomposeTabKey } from '@/components/ops/ComplexTaskDecomposeModal.vue'
import ExportDeliverablesModal from '@/components/ops/ExportDeliverablesModal.vue'
import FormTemplateDrawer from '@/components/ops/FormTemplateDrawer.vue'
import InviteWorkerModal from '@/components/ops/InviteWorkerModal.vue'
import ManualAssignModal from '@/components/ops/ManualAssignModal.vue'
import PhotoLightboxModal from '@/components/ops/PhotoLightboxModal.vue'
import SubmissionReviewPanel from '@/components/ops/SubmissionReviewPanel.vue'
import TaskCreateAndDispatchPanel from '@/components/ops/TaskCreateAndDispatchPanel.vue'
import VlmConfigModal from '@/components/ops/VlmConfigModal.vue'
import WebhookManagerModal from '@/components/ops/WebhookManagerModal.vue'
import WorkerProfilesPanel from '@/components/ops/WorkerProfilesPanel.vue'
import {
  OPEN_INVITE_MODAL_KEY,
  countTaskPendingAppeals,
  countTaskPendingReviews,
  getTaskStatusMeta,
  isClosedOrCompletedStatus,
  isPendingTaskStatus,
  resolveWorkerDisplayName,
  type PhotoPreviewPayload
} from '@/components/ops/opsContext'
import { useAppStore } from '@/stores/app'
import type {
  GeoPointDto,
  LiveTaskView,
  SpatialHeatmapResponse,
  TaskBundleRecord
} from '@/types/crowdos'

type OpsTabKey = 'tasks' | 'review' | 'workers' | 'archive'

const store = useAppStore()
const message = useMessage()
const shellOpenInvite = inject(OPEN_INVITE_MODAL_KEY, null)

const activeTab = ref<OpsTabKey>('tasks')
const showEdges = ref(true)
const showTrajectories = ref(true)
const includeSimulatedOnMap = ref(false)
const selectedMapPoint = ref<{ x: number; y: number; lat: number; lng: number } | null>(null)
const selectedTaskId = ref<string | null>(null)
const focusReviewTaskId = ref<string | null>(null)
const createExpandedTrigger = ref(0)
const dispatchingQuick = ref(false)
const bulkImportOpen = ref(false)
const exportModalOpen = ref(false)
const formDrawerOpen = ref(false)
const vlmConfigOpen = ref(false)
const webhookModalOpen = ref(false)
const pickedFormTemplateId = ref<string | null>(null)

// v1.5.0 TRAF Decompose, IRM Bundles/Reuse, IDW Heatmap & SLA Watchdog state
const mapRef = ref<InstanceType<typeof RealWorldMap> | null>(null)
const mapDrawMode = ref<MapDrawMode>('none')
const activeDrawVertices = ref<GeoPointDto[]>([])
const polygonVertices = ref<GeoPointDto[]>([])
const polylineWaypoints = ref<GeoPointDto[]>([])

const decomposeModalOpen = ref(false)
const decomposeInitialTab = ref<DecomposeTabKey>('polygon')

const bundlesReuseModalOpen = ref(false)
const bundlesReuseInitialTab = ref<BundlesReuseTabKey>('bundles')
const reuseTargetTaskId = ref<string | null>(null)
const activeBundles = ref<TaskBundleRecord[]>([])

const showHeatmap = ref(false)
const loadingHeatmap = ref(false)
const heatmapData = ref<SpatialHeatmapResponse | null>(null)
const heatmapMetric = ref<string>('numeric')
const heatmapGridSize = ref<number>(12)
const sweepingSla = ref(false)

const mapDrawDropdownOptions: DropdownOption[] = [
  { label: '📐 地图框选多边形（区域自动拆单）', key: 'polygon' },
  { label: '🛣️ 地图绘制路线（沿线自动拆单）', key: 'polyline' }
]

const heatmapMetricOptions: SelectOption[] = [
  { label: '默认数值读数 (numeric)', value: 'numeric' },
  { label: '环境噪声 (noise_db)', value: 'noise_db' },
  { label: 'PM2.5 浓度 (pm25)', value: 'pm25' },
  { label: '环境温度 (temperature)', value: 'temperature' },
  { label: '光照强度 (lux)', value: 'lux' }
]

const heatmapGridOptions: SelectOption[] = [
  { label: '8×8 网格', value: 8 },
  { label: '12×12 网格', value: 12 },
  { label: '16×16 网格', value: 16 },
  { label: '20×20 网格', value: 20 }
]

// Fallback invite modal if OpsView is rendered standalone
const fallbackInviteOpen = ref(false)

// Manual Assign Modal state
const manualAssignOpen = ref(false)
const manualAssignTask = ref<LiveTaskView | null>(null)
const manualAssignPreWorkerId = ref<string | null>(null)

// Quick Worker -> Pick Task Modal (from Tab 3 "指派任务" shortcut)
const pickTaskForWorkerOpen = ref(false)
const pickTaskTargetWorkerId = ref<string | null>(null)

// Photo Lightbox Modal state
const photoLightboxOpen = ref(false)
const activePhotoPayload = ref<PhotoPreviewPayload | null>(null)

const mapParticipants = computed(() =>
  includeSimulatedOnMap.value
    ? store.participants
    : store.participants.filter((p) => p.kind === 'HUMAN')
)

const mapTrajectories = computed(() => {
  if (includeSimulatedOnMap.value) return store.trajectories
  const humanIds = new Set(
    store.participants.filter((p) => p.kind === 'HUMAN').map((p) => p.id)
  )
  return store.trajectories.filter((tr) => tr.kind === 'HUMAN' || humanIds.has(tr.participantId))
})

const pendingTaskCount = computed<number>(
  () => store.tasks.filter((t) => isPendingTaskStatus(t.status)).length
)

const inProgressTaskCount = computed<number>(
  () => store.tasks.filter((t) => t.status === 'IN_PROGRESS').length
)

const totalPendingReviews = computed<number>(() =>
  store.tasks.reduce((sum, t) => sum + countTaskPendingReviews(t), 0)
)

const totalPendingAppeals = computed<number>(() =>
  store.tasks.reduce((sum, t) => sum + countTaskPendingAppeals(t), 0)
)

const totalReviewBadgeCount = computed<number>(
  () => totalPendingReviews.value + totalPendingAppeals.value
)

const totalPaidRewards = computed<number>(() => {
  let sum = 0
  for (const t of store.tasks) {
    for (const v of Object.values(t.rewardAllocations ?? {})) {
      sum += Number(v) || 0
    }
  }
  return sum
})

const assignableTasks = computed<LiveTaskView[]>(() =>
  store.tasks.filter((t) => !isClosedOrCompletedStatus(t.status))
)

function openInvite(): void {
  if (shellOpenInvite) {
    shellOpenInvite()
  } else {
    fallbackInviteOpen.value = true
  }
}

function handleMapPick(pos: { x: number; y: number; lat: number; lng: number }): void {
  selectedMapPoint.value = { x: pos.x, y: pos.y, lat: pos.lat, lng: pos.lng }
  if (activeTab.value !== 'tasks') {
    activeTab.value = 'tasks'
  }
  createExpandedTrigger.value += 1
}

function handleTemplateSelectedFromDrawer(templateId: string): void {
  pickedFormTemplateId.value = templateId
  activeTab.value = 'tasks'
  createExpandedTrigger.value += 1
}

function handleMapSelectTask(taskId: string): void {
  selectedTaskId.value = taskId
  activeTab.value = 'tasks'
}

function handleOpenManualAssign(task: LiveTaskView, preWorkerId?: string): void {
  manualAssignTask.value = task
  manualAssignPreWorkerId.value = preWorkerId ?? null
  manualAssignOpen.value = true
}

function handleOpenReview(taskId: string): void {
  focusReviewTaskId.value = taskId
  activeTab.value = 'review'
}

function handleQuickAssignForWorker(participantId: string): void {
  if (assignableTasks.value.length === 0) {
    message.warning('当前没有待派单或进行中的实景任务，请先发布任务')
    activeTab.value = 'tasks'
    createExpandedTrigger.value += 1
    return
  }
  if (assignableTasks.value.length === 1) {
    handleOpenManualAssign(assignableTasks.value[0], participantId)
    return
  }
  pickTaskTargetWorkerId.value = participantId
  pickTaskForWorkerOpen.value = true
}

function handlePickedTaskForWorker(task: LiveTaskView): void {
  const workerId = pickTaskTargetWorkerId.value
  pickTaskForWorkerOpen.value = false
  if (workerId) {
    handleOpenManualAssign(task, workerId)
  }
}

function handlePreviewPhoto(payload: PhotoPreviewPayload): void {
  activePhotoPayload.value = payload
  photoLightboxOpen.value = true
}

async function handleRibbonQuickDispatch(): Promise<void> {
  dispatchingQuick.value = true
  activeTab.value = 'tasks'
  try {
    const res = await store.dispatchTasks({ algorithm: store.activeAlgorithm })
    const diagCount = res.unassignedDiagnostics?.length ?? 0
    if (res.dispatchedTaskCount > 0 && diagCount === 0) {
      message.success(`自动派单成功：派出 ${res.dispatchedTaskCount} 个实景任务`)
    } else if (diagCount > 0) {
      message.warning(`有 ${diagCount} 个任务暂未自动派出，请查看右侧「派单诊断」卡片`)
    } else {
      message.info('当前暂无待派单任务')
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '自动派单失败')
  } finally {
    dispatchingQuick.value = false
  }
}

async function refreshBundlesOverlay(): Promise<void> {
  try {
    activeBundles.value = (await crowdosApi.listBundles()) ?? []
  } catch {
    // Non-fatal on startup
  }
}

function openDecomposeModal(tab: DecomposeTabKey = 'polygon'): void {
  decomposeInitialTab.value = tab
  decomposeModalOpen.value = true
}

function handleStartMapDraw(mode: 'polygon' | 'polyline'): void {
  mapDrawMode.value = mode
  activeDrawVertices.value =
    mode === 'polygon'
      ? polygonVertices.value.map((v) => ({ ...v }))
      : polylineWaypoints.value.map((v) => ({ ...v }))
  message.info(
    mode === 'polygon'
      ? '已进入多边形选区模式：点击地图依次放置至少 3 个顶点，然后点击顶部「完成拆单」'
      : '已进入巡检路线模式：点击地图依次放置至少 2 个路径点，然后点击顶部「完成拆单」'
  )
}

function handleDrawDropdownSelect(key: string | number): void {
  if (key === 'polygon' || key === 'polyline') {
    handleStartMapDraw(key)
  }
}

function handleMapDrawComplete(payload: {
  mode: 'polygon' | 'polyline'
  vertices: GeoPointDto[]
}): void {
  if (payload.mode === 'polygon') {
    polygonVertices.value = payload.vertices.map((v) => ({ ...v }))
    decomposeInitialTab.value = 'polygon'
  } else {
    polylineWaypoints.value = payload.vertices.map((v) => ({ ...v }))
    decomposeInitialTab.value = 'polyline'
  }
  mapDrawMode.value = 'none'
  activeDrawVertices.value = []
  decomposeModalOpen.value = true
}

function handleMapDrawCancel(): void {
  mapDrawMode.value = 'none'
  activeDrawVertices.value = []
}

function handleDecomposedSuccess(): void {
  void refreshBundlesOverlay()
  mapRef.value?.fitAllPoints()
}

function openBundlesAndReuse(tab: BundlesReuseTabKey = 'bundles', taskId: string | null = null): void {
  bundlesReuseInitialTab.value = tab
  reuseTargetTaskId.value = taskId
  bundlesReuseModalOpen.value = true
}

async function fetchSpatialHeatmap(): Promise<void> {
  loadingHeatmap.value = true
  try {
    const res = await crowdosApi.getSpatialHeatmap({
      metric: heatmapMetric.value || 'numeric',
      gridSize: heatmapGridSize.value,
      power: 2
    })
    heatmapData.value = res
    if (!res.cells || res.cells.length === 0 || res.sampleCount === 0) {
      message.warning('当前指标暂无带经纬度的数值/传感器样本，IDW 空间热力图层为空')
    } else {
      message.success(
        `IDW 空间热力插值已更新：${res.sampleCount} 个样本 → ${res.cells.length} 个网格（均值 ${res.meanValue.toFixed(2)}）`
      )
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '空间 IDW 热力插值计算失败')
  } finally {
    loadingHeatmap.value = false
  }
}

function handleToggleHeatmap(): void {
  if (showHeatmap.value) {
    showHeatmap.value = false
    return
  }
  showHeatmap.value = true
  void fetchSpatialHeatmap()
}

async function handleRunSlaSweep(): Promise<void> {
  sweepingSla.value = true
  try {
    const res = await crowdosApi.runSlaSweep()
    await store.refreshSnapshot()
    if (res.interruptedCount > 0) {
      message.warning(
        `SLA 巡检完成：检查 ${res.checkedTasks} 个任务，中断超时 ${res.interruptedCount} 个，已自动重派 ${res.redispatchedCount} 个`
      )
    } else {
      message.success(`SLA 巡检完成：共检查 ${res.checkedTasks} 个活跃任务，当前均在 SLA 时限内`)
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '执行 SLA 巡检失败')
  } finally {
    sweepingSla.value = false
  }
}

onMounted(() => {
  void refreshBundlesOverlay()
})

watch(
  () => store.tasks.length,
  () => {
    void refreshBundlesOverlay()
  }
)

watch(
  () => store.recentEvents[0]?.eventId,
  () => {
    const latest = store.recentEvents[0]
    if (
      latest &&
      (latest.type === 'BUNDLE_CREATED' ||
        latest.type === 'BUNDLE_CLAIMED' ||
        latest.type === 'TASK_GROUP_CREATED' ||
        latest.type === 'SCHEDULE_TRIGGERED')
    ) {
      void refreshBundlesOverlay()
    }
  }
)
</script>

<template>
  <div class="space-y-4">
    <!-- Clean 4-Step Field Operations Ribbon (Zero Research Clutter) -->
    <div class="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-3">
      <!-- Step 1 -->
      <div
        class="p-3 rounded-2xl border border-slate-200/90 dark:border-slate-700/80 bg-white/90 dark:bg-slate-900/70 hover:border-sky-400/80 transition-all cursor-pointer flex items-center justify-between gap-2.5"
        @click="
          () => {
            activeTab = 'tasks'
            createExpandedTrigger += 1
          }
        "
      >
        <div class="min-w-0">
          <div class="flex items-center gap-1.5">
            <span class="w-5 h-5 rounded-full bg-sky-500 text-white text-[11px] font-bold inline-flex items-center justify-center shrink-0">
              1
            </span>
            <span class="text-xs font-bold text-slate-900 dark:text-slate-100 truncate">
              发布实景任务 / 扫码邀人
            </span>
          </div>
          <div class="text-[11px] text-slate-500 dark:text-slate-400 mt-1">
            地图选点发单 · 在线真人
            <strong class="crowdos-mono text-emerald-500">{{ store.humanWorkerCount }}</strong> 人
          </div>
        </div>
        <NButton size="tiny" type="info" secondary @click.stop="openInvite">
          📷 扫码
        </NButton>
      </div>

      <!-- Step 2 -->
      <div
        class="p-3 rounded-2xl border border-slate-200/90 dark:border-slate-700/80 bg-white/90 dark:bg-slate-900/70 hover:border-sky-400/80 transition-all cursor-pointer flex items-center justify-between gap-2.5"
        @click="activeTab = 'tasks'"
      >
        <div class="min-w-0">
          <div class="flex items-center gap-1.5">
            <span class="w-5 h-5 rounded-full bg-blue-500 text-white text-[11px] font-bold inline-flex items-center justify-center shrink-0">
              2
            </span>
            <span class="text-xs font-bold text-slate-900 dark:text-slate-100 truncate">
              自动派单或手动指派
            </span>
          </div>
          <div class="text-[11px] text-slate-500 dark:text-slate-400 mt-1">
            待派任务 <strong class="crowdos-mono text-sky-500">{{ pendingTaskCount }}</strong> 项 · 支持逐人诊断
          </div>
        </div>
        <NButton
          size="tiny"
          type="primary"
          :loading="dispatchingQuick"
          @click.stop="handleRibbonQuickDispatch"
        >
          ⚡ 派单
        </NButton>
      </div>

      <!-- Step 3 -->
      <div
        class="p-3 rounded-2xl border border-slate-200/90 dark:border-slate-700/80 bg-white/90 dark:bg-slate-900/70 hover:border-sky-400/80 transition-all cursor-pointer flex items-center justify-between gap-2.5"
        @click="activeTab = 'workers'"
      >
        <div class="min-w-0">
          <div class="flex items-center gap-1.5">
            <span class="w-5 h-5 rounded-full bg-amber-500 text-white text-[11px] font-bold inline-flex items-center justify-center shrink-0">
              3
            </span>
            <span class="text-xs font-bold text-slate-900 dark:text-slate-100 truncate">
              追踪真人采集
            </span>
          </div>
          <div class="text-[11px] text-slate-500 dark:text-slate-400 mt-1">
            采集中 <strong class="crowdos-mono text-amber-500">{{ inProgressTaskCount }}</strong> 单 · 实时 GPS 轨迹
          </div>
        </div>
        <NTag size="tiny" round type="warning" :bordered="false">
          档案 {{ store.workerProfiles.length }}
        </NTag>
      </div>

      <!-- Step 4 -->
      <div
        class="p-3 rounded-2xl border transition-all cursor-pointer flex items-center justify-between gap-2.5"
        :class="
          totalReviewBadgeCount > 0
            ? 'border-rose-400/80 dark:border-rose-500/70 bg-rose-50/70 dark:bg-rose-950/25'
            : 'border-slate-200/90 dark:border-slate-700/80 bg-white/90 dark:bg-slate-900/70 hover:border-emerald-400/80'
        "
        @click="activeTab = 'review'"
      >
        <div class="min-w-0">
          <div class="flex items-center gap-1.5">
            <span class="w-5 h-5 rounded-full bg-emerald-500 text-white text-[11px] font-bold inline-flex items-center justify-center shrink-0">
              4
            </span>
            <span class="text-xs font-bold text-slate-900 dark:text-slate-100 truncate">
              逐份审核 / 2D 标注 / 发奖
            </span>
          </div>
          <div class="text-[11px] text-slate-500 dark:text-slate-400 mt-1">
            待审 <strong class="crowdos-mono text-rose-500">{{ totalPendingReviews }}</strong>
            <template v-if="totalPendingAppeals > 0">
              · 申诉 <strong class="crowdos-mono text-purple-500">{{ totalPendingAppeals }}</strong>
            </template>
            · 已发 <strong class="crowdos-mono text-amber-500">¥{{ totalPaidRewards.toFixed(1) }}</strong>
          </div>
        </div>
        <NButton
          size="tiny"
          :type="totalReviewBadgeCount > 0 ? 'error' : 'success'"
          secondary
          @click.stop="activeTab = 'review'"
        >
          {{ totalReviewBadgeCount > 0 ? `审图 (${totalReviewBadgeCount})` : '去验收' }}
        </NButton>
      </div>
    </div>

    <NAlert v-if="store.lastError" type="warning" closable class="rounded-xl">
      后端实时同步提示：{{ store.lastError }}
    </NAlert>

    <!-- Main Split Workbench: Left Interactive Campus Map + Right 4 Operations Tabs -->
    <div class="grid grid-cols-1 lg:grid-cols-12 gap-4 items-start">
      <!-- Left: Interactive Global Real-World Map (WGS84 + OSM/Carto/Amap GCJ-02 Switch) -->
      <NCard
        size="small"
        class="lg:col-span-6 xl:col-span-7 rounded-2xl shadow-sm"
        title="🌍 全球实景采集地图（WGS84）"
      >
        <template #header-extra>
          <NSpace align="center" :size="8">
            <NCheckbox v-model:checked="showEdges" size="small">派单连线</NCheckbox>
            <NCheckbox v-model:checked="showTrajectories" size="small">轨迹</NCheckbox>
            <NCheckbox
              v-if="store.virtualWorkerCount > 0"
              v-model:checked="includeSimulatedOnMap"
              size="small"
            >
              模拟节点 ({{ store.virtualWorkerCount }})
            </NCheckbox>
          </NSpace>
        </template>

        <div class="flex flex-wrap items-center gap-1.5 mb-2.5">
          <NButton size="tiny" type="primary" secondary @click="openDecomposeModal('polygon')">
            📐 区域/路线拆单
          </NButton>
          <NDropdown
            trigger="click"
            :options="mapDrawDropdownOptions"
            @select="handleDrawDropdownSelect"
          >
            <NButton
              size="tiny"
              :type="mapDrawMode !== 'none' ? 'primary' : 'info'"
              :secondary="mapDrawMode === 'none'"
            >
              🗺️ 地图选多边形/路线
            </NButton>
          </NDropdown>
          <NButton size="tiny" type="info" secondary @click="openBundlesAndReuse('bundles')">
            📦 顺路打包/复用
          </NButton>
          <NButton
            size="tiny"
            :type="showHeatmap ? 'warning' : 'default'"
            :secondary="!showHeatmap"
            :loading="loadingHeatmap"
            @click="handleToggleHeatmap"
          >
            🌡️ 空间热力插值
          </NButton>
          <NButton
            size="tiny"
            type="warning"
            secondary
            :loading="sweepingSla"
            @click="handleRunSlaSweep"
          >
            ⏱️ SLA 巡检
          </NButton>
          <NButton size="tiny" type="info" secondary @click="bulkImportOpen = true">
            📥 批量导入点位
          </NButton>
          <NButton size="tiny" secondary @click="formDrawerOpen = true">
            📋 采集表单库 ({{ store.formTemplates.length }})
          </NButton>
          <NButton size="tiny" type="success" secondary @click="exportModalOpen = true">
            📦 导出数据集/结算单
          </NButton>
          <NButton size="tiny" type="warning" secondary @click="vlmConfigOpen = true">
            🤖 AI 视觉预审
          </NButton>
          <NButton size="tiny" secondary @click="webhookModalOpen = true">
            🔔 Webhook 推送
          </NButton>
        </div>

        <!-- Compact IDW Spatial Heatmap Bar when Heatmap is Active -->
        <div
          v-if="showHeatmap"
          class="flex flex-wrap items-center justify-between gap-2 mb-2.5 px-2.5 py-1.5 rounded-xl bg-amber-50/90 dark:bg-amber-950/30 border border-amber-300/70 dark:border-amber-600/50 text-xs"
        >
          <div class="flex flex-wrap items-center gap-2">
            <span class="font-semibold text-amber-800 dark:text-amber-200">🌡️ TRO 空间 IDW 插值</span>
            <NSelect
              v-model:value="heatmapMetric"
              :options="heatmapMetricOptions"
              size="tiny"
              class="w-44"
              @update:value="fetchSpatialHeatmap"
            />
            <NSelect
              v-model:value="heatmapGridSize"
              :options="heatmapGridOptions"
              size="tiny"
              class="w-28"
              @update:value="fetchSpatialHeatmap"
            />
          </div>
          <NSpace :size="6" align="center">
            <NButton size="tiny" type="warning" secondary :loading="loadingHeatmap" @click="fetchSpatialHeatmap">
              ↻ 重新插值
            </NButton>
            <NButton size="tiny" quaternary @click="showHeatmap = false">隐藏</NButton>
          </NSpace>
        </div>

        <RealWorldMap
          ref="mapRef"
          v-model:draw-mode="mapDrawMode"
          v-model:draw-vertices="activeDrawVertices"
          :base-map="store.baseMap"
          :tasks="store.tasks"
          :participants="mapParticipants"
          :assignments="store.assignments"
          :trajectories="mapTrajectories"
          :bundles="activeBundles"
          :heatmap="heatmapData"
          :show-heatmap="showHeatmap"
          :selected-geo-point="selectedMapPoint ? { lat: selectedMapPoint.lat, lng: selectedMapPoint.lng } : null"
          :show-edges="showEdges"
          :show-trajectories="showTrajectories"
          height="540px"
          @update:base-map="store.setBaseMap"
          @pick="handleMapPick"
          @select-task="handleMapSelectTask"
          @draw-complete="handleMapDrawComplete"
          @draw-cancel="handleMapDrawCancel"
        />
      </NCard>

      <!-- Right: 4 Clean Operations Tabs -->
      <NCard size="small" class="lg:col-span-6 xl:col-span-5 rounded-2xl shadow-sm">
        <NTabs v-model:value="activeTab" type="line" animated size="small">
          <!-- Tab 1: Task Creation & Dispatch -->
          <NTabPane name="tasks" tab="📋 任务发布与派单">
            <TaskCreateAndDispatchPanel
              :selected-map-point="selectedMapPoint"
              :selected-task-id="selectedTaskId"
              :create-expanded-trigger="createExpandedTrigger"
              :selected-form-template-id="pickedFormTemplateId"
              @open-manual-assign="handleOpenManualAssign"
              @open-review="handleOpenReview"
              @open-invite="openInvite"
              @open-bulk-import="bulkImportOpen = true"
              @open-form-templates="formDrawerOpen = true"
              @open-data-reuse="(tid) => openBundlesAndReuse('reuse', tid)"
              @select-task="(id) => (selectedTaskId = id)"
            />
          </NTabPane>

          <!-- Tab 2: Manual Review & Settlement -->
          <NTabPane name="review">
            <template #tab>
              <span class="inline-flex items-center gap-1.5">
                <span>🔍 人工审核与结单</span>
                <NBadge
                  v-if="totalReviewBadgeCount > 0"
                  :value="totalReviewBadgeCount"
                  :max="99"
                  type="error"
                />
              </span>
            </template>
            <SubmissionReviewPanel
              :focus-task-id="focusReviewTaskId"
              @clear-focus="focusReviewTaskId = null"
              @preview-photo="handlePreviewPhoto"
              @open-vlm-config="vlmConfigOpen = true"
            />
          </NTabPane>

          <!-- Tab 3: Human Worker Profiles & Leaderboard -->
          <NTabPane name="workers" :tab="`👥 真人档案与榜单 (${store.humanWorkerCount})`">
            <WorkerProfilesPanel
              @quick-assign-worker="handleQuickAssignForWorker"
              @open-invite="openInvite"
            />
          </NTabPane>

          <!-- Tab 4: Campaign Archive -->
          <NTabPane name="archive" tab="📦 场次历史归档">
            <CampaignArchivePanel @preview-photo="handlePreviewPhoto" />
          </NTabPane>
        </NTabs>
      </NCard>
    </div>

    <!-- Shared Modals -->
    <ManualAssignModal
      v-model:show="manualAssignOpen"
      :task="manualAssignTask"
      :preselected-worker-id="manualAssignPreWorkerId"
    />

    <PhotoLightboxModal
      v-model:show="photoLightboxOpen"
      :photo="activePhotoPayload"
    />

    <InviteWorkerModal v-if="!shellOpenInvite" v-model:show="fallbackInviteOpen" />

    <!-- v1.3.0 Bulk Import, Deliverables Export & Form Schema Builder -->
    <BulkImportModal v-model:show="bulkImportOpen" />
    <ExportDeliverablesModal v-model:show="exportModalOpen" />
    <FormTemplateDrawer
      v-model:show="formDrawerOpen"
      @select-template="handleTemplateSelectedFromDrawer"
    />

    <!-- v1.4.0 VLM Visual Pre-Review & Multi-Channel Webhooks -->
    <VlmConfigModal v-model:show="vlmConfigOpen" />
    <WebhookManagerModal v-model:show="webhookModalOpen" />

    <!-- v1.5.0 TRAF Complex Task Decomposition, Schedules, IRM Bundles & Data Reuse -->
    <ComplexTaskDecomposeModal
      v-model:show="decomposeModalOpen"
      v-model:polygon-vertices="polygonVertices"
      v-model:polyline-waypoints="polylineWaypoints"
      :initial-tab="decomposeInitialTab"
      @start-draw="handleStartMapDraw"
      @decomposed="handleDecomposedSuccess"
    />
    <BundlesAndReuseModal
      v-model:show="bundlesReuseModalOpen"
      :initial-tab="bundlesReuseInitialTab"
      :initial-task-id="reuseTargetTaskId"
      @bundles-changed="(list) => (activeBundles = list)"
      @data-reused="() => void refreshBundlesOverlay()"
    />

    <!-- Pick Task for Quick Worker Assign Shortcut -->
    <NModal
      v-model:show="pickTaskForWorkerOpen"
      preset="card"
      :title="`📌 为 ${pickTaskTargetWorkerId ? resolveWorkerDisplayName(pickTaskTargetWorkerId, store.participants, store.workerProfiles) : '采集员'} 选择任务`"
      class="max-w-md w-[92vw]"
    >
      <NEmpty
        v-if="assignableTasks.length === 0"
        description="暂无可指派的实景任务"
        class="py-4"
      />
      <div v-else class="space-y-2 max-h-72 overflow-y-auto pr-1">
        <div
          v-for="task in assignableTasks"
          :key="task.id"
          class="p-2.5 rounded-xl border border-slate-200 dark:border-slate-700 hover:border-sky-400 cursor-pointer flex items-center justify-between gap-2"
          @click="handlePickedTaskForWorker(task)"
        >
          <div class="min-w-0">
            <div class="text-xs font-semibold truncate">{{ task.title }}</div>
            <div class="text-[11px] text-slate-400 crowdos-mono">
              {{ task.id }} · 奖励池 ¥{{ task.rewardPool }}
            </div>
          </div>
          <NTag size="tiny" :type="getTaskStatusMeta(task.status).type" round>
            {{ getTaskStatusMeta(task.status).label }}
          </NTag>
        </div>
      </div>
    </NModal>
  </div>
</template>
