<script setup lang="ts">
import { computed, h, inject, onMounted, ref, watch, type Component } from 'vue'
import {
  NAlert,
  NButton,
  NCheckbox,
  NDropdown,
  NEmpty,
  NModal,
  NSelect,
  NSpace,
  NTag,
  useMessage,
  type DropdownOption,
  type SelectOption
} from 'naive-ui'
import {
  Archive,
  Bell,
  Boxes,
  CheckSquare,
  ChevronDown,
  ClipboardList,
  Clock,
  Crosshair,
  Database,
  Download,
  Eye,
  Flame,
  Globe,
  Layers,
  Map as MapIcon,
  MapPin,
  Package,
  Pentagon,
  Plus,
  RefreshCw,
  Route,
  Scissors,
  ScrollText,
  SlidersHorizontal,
  Sparkles,
  Trash2,
  Upload,
  Users,
  Wallet,
  Zap
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import RealWorldMap, { type MapDrawMode } from '@/components/RealWorldMap.vue'
import AuditLogModal from '@/components/ops/AuditLogModal.vue'
import BulkImportModal from '@/components/ops/BulkImportModal.vue'
import BundlesAndReuseModal, { type BundlesReuseTabKey } from '@/components/ops/BundlesAndReuseModal.vue'
import CampaignArchivePanel from '@/components/ops/CampaignArchivePanel.vue'
import ComplexTaskDecomposeModal, { type DecomposeTabKey } from '@/components/ops/ComplexTaskDecomposeModal.vue'
import ExportDeliverablesModal from '@/components/ops/ExportDeliverablesModal.vue'
import FormTemplateDrawer from '@/components/ops/FormTemplateDrawer.vue'
import InviteWorkerModal from '@/components/ops/InviteWorkerModal.vue'
import ManualAssignModal from '@/components/ops/ManualAssignModal.vue'
import PayoutCenterModal, { type PayoutCenterTabKey } from '@/components/ops/PayoutCenterModal.vue'
import PhotoLightboxModal from '@/components/ops/PhotoLightboxModal.vue'
import SubmissionReviewPanel from '@/components/ops/SubmissionReviewPanel.vue'
import TaskCreateAndDispatchPanel from '@/components/ops/TaskCreateAndDispatchPanel.vue'
import TaskEditModal from '@/components/ops/TaskEditModal.vue'
import TaskTrashModal from '@/components/ops/TaskTrashModal.vue'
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
  DatasetExportFormat,
  GeoPointDto,
  LiveTaskView,
  SpatialHeatmapResponse,
  TaskBundleRecord
} from '@/types/crowdos'
import { useI18n } from '@/utils/i18n'

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()
const shellOpenInvite = inject(OPEN_INVITE_MODAL_KEY, null)

const showEdges = ref(true)
const showTrajectories = ref(true)
const includeSimulatedOnMap = ref(false)
const selectedMapPoint = ref<{ x: number; y: number; lat: number; lng: number } | null>(null)
const selectedTaskId = ref<string | null>(null)
const focusReviewTaskId = ref<string | null>(null)
const createDrawerOpen = ref(false)
const createExpandedTrigger = ref(0)
const dispatchingQuick = ref(false)
const seedingDemo = ref(false)
const clearingDemo = ref(false)
const clearDemoConfirmOpen = ref(false)

const editTaskModalOpen = ref(false)
const editingTask = ref<LiveTaskView | null>(null)

const bulkImportOpen = ref(false)
const exportModalOpen = ref(false)
const exportInitialFormat = ref<DatasetExportFormat>('YOLO')
const formDrawerOpen = ref(false)
const vlmConfigOpen = ref(false)
const webhookModalOpen = ref(false)
const trashModalOpen = ref(false)
const auditLogModalOpen = ref(false)
const payoutCenterModalOpen = ref(false)
const payoutCenterInitialTab = ref<PayoutCenterTabKey>('batches')
const pickedFormTemplateId = ref<string | null>(null)
const archivePanelRef = ref<InstanceType<typeof CampaignArchivePanel> | null>(null)

// TRAF Decompose, IRM Bundles/Reuse, IDW Heatmap & SLA Watchdog state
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

// Fallback invite modal if OpsView is rendered standalone
const fallbackInviteOpen = ref(false)

// Manual Assign Modal state
const manualAssignOpen = ref(false)
const manualAssignTask = ref<LiveTaskView | null>(null)
const manualAssignPreWorkerId = ref<string | null>(null)

// Quick Worker -> Pick Task Modal
const pickTaskForWorkerOpen = ref(false)
const pickTaskTargetWorkerId = ref<string | null>(null)

// Photo Lightbox Modal state
const photoLightboxOpen = ref(false)
const activePhotoPayload = ref<PhotoPreviewPayload | null>(null)

function renderMenuIcon(icon: Component) {
  return () => h(icon, { class: 'w-4 h-4', strokeWidth: 1.8 })
}

const advancedToolOptions = computed<DropdownOption[]>(() => [
  {
    type: 'group',
    label: t('时空拆单与路线', 'Spatial Decomposition'),
    key: 'grp-spatial',
    children: [
      { label: t('区域/路线拆单', 'Area / Route Decompose'), key: 'decompose', icon: renderMenuIcon(Scissors) },
      { label: t('地图框选多边形', 'Draw Polygon Area'), key: 'draw-polygon', icon: renderMenuIcon(Pentagon) },
      { label: t('地图绘制路线', 'Draw Patrol Route'), key: 'draw-polyline', icon: renderMenuIcon(Route) },
      { label: t('顺路打包/复用', 'Bundles & Data Reuse'), key: 'bundles', icon: renderMenuIcon(Package) }
    ]
  },
  {
    type: 'group',
    label: t('监控与空间分析', 'Monitoring & Spatial'),
    key: 'grp-monitor',
    children: [
      {
        label: showHeatmap.value
          ? t('空间热力插值（已开启）', 'IDW Heatmap (Active)')
          : t('空间热力插值', 'Spatial IDW Heatmap'),
        key: 'heatmap',
        icon: renderMenuIcon(Flame)
      },
      { label: t('SLA 巡检', 'SLA Watchdog Sweep'), key: 'sla-sweep', icon: renderMenuIcon(Clock) }
    ]
  },
  {
    type: 'group',
    label: t('数据与集成配置', 'Data & Integrations'),
    key: 'grp-data',
    children: [
      { label: t('批量导入点位', 'Bulk Import POIs'), key: 'bulk-import', icon: renderMenuIcon(Upload) },
      {
        label: `${t('采集表单库', 'Form Templates')} (${store.formTemplates.length})`,
        key: 'form-templates',
        icon: renderMenuIcon(ClipboardList)
      },
      { label: t('导出数据集/结算单', 'Export Datasets & Payouts'), key: 'export', icon: renderMenuIcon(Download) },
      { label: t('结算与支付中心', 'Payout Center'), key: 'payout-center', icon: renderMenuIcon(Wallet) },
      { label: t('全局操作审计日志', 'Global Audit Logs'), key: 'audit-logs', icon: renderMenuIcon(ScrollText) },
      { label: t('任务回收站', 'Task Recycle Bin'), key: 'trash', icon: renderMenuIcon(Trash2) },
      { label: t('AI 视觉预审', 'AI Vision Pre-Review'), key: 'vlm', icon: renderMenuIcon(Eye) },
      { label: t('Webhook 推送', 'Webhooks'), key: 'webhooks', icon: renderMenuIcon(Bell) }
    ]
  },
  {
    type: 'group',
    label: t('演示与数据维护', 'Demo & Cleanup'),
    key: 'grp-demo',
    children: [
      { label: t('载入示例场景', 'Load Demo Scene'), key: 'seed-demo', icon: renderMenuIcon(Sparkles) },
      { label: t('清空演示/测试数据', 'Clear Demo / Test Data'), key: 'clear-demo', icon: renderMenuIcon(Trash2) }
    ]
  }
])

const heatmapMetricOptions = computed<SelectOption[]>(() => [
  { label: t('默认数值读数 (numeric)', 'Default Numeric (numeric)'), value: 'numeric' },
  { label: t('环境噪声 (noise_db)', 'Ambient Noise (noise_db)'), value: 'noise_db' },
  { label: t('PM2.5 浓度 (pm25)', 'PM2.5 Level (pm25)'), value: 'pm25' },
  { label: t('环境温度 (temperature)', 'Temperature (temperature)'), value: 'temperature' },
  { label: t('光照强度 (lux)', 'Illuminance (lux)'), value: 'lux' }
])

const heatmapGridOptions = computed<SelectOption[]>(() => [
  { label: t('8×8 网格', '8×8 Grid'), value: 8 },
  { label: t('12×12 网格', '12×12 Grid'), value: 12 },
  { label: t('16×16 网格', '16×16 Grid'), value: 16 },
  { label: t('20×20 网格', '20×20 Grid'), value: 20 }
])

const QUICK_EXPORT_CARDS = computed<
  Array<{
    format: DatasetExportFormat
    title: string
    badge: string
    desc: string
    icon: Component
  }>
>(() => [
  {
    format: 'YOLO',
    title: t('YOLO 检测包', 'YOLO Detection'),
    badge: 'YOLOv8 / v11',
    desc: t('images/ + labels/*.txt + data.yaml，解压即训', 'images/ + labels/*.txt + data.yaml, ready to train'),
    icon: Crosshair
  },
  {
    format: 'COCO',
    title: t('COCO 1.0 JSON', 'COCO 1.0 JSON'),
    badge: 'Detectron2 / MMDet',
    desc: t('像素级 bbox 与 categories 实例标注包', 'Pixel bboxes & categories JSON package'),
    icon: Boxes
  },
  {
    format: 'HUGGINGFACE',
    title: 'Hugging Face',
    badge: 'imagefolder',
    desc: t('train/metadata.jsonl，datasets 一行载入', 'train/metadata.jsonl for one-line datasets load'),
    icon: Layers
  },
  {
    format: 'GEOPACKAGE',
    title: 'GeoPackage GIS',
    badge: 'WGS84 GeoJSON',
    desc: t('含 2D 标注与影像索引，QGIS / GeoPandas 直导', 'GeoJSON + media index for QGIS / GeoPandas'),
    icon: MapIcon
  },
  {
    format: 'STANDARD',
    title: t('Standard 全量包', 'Standard Full Bundle'),
    badge: 'Manifest + CSV',
    desc: t('manifest.jsonl + submissions.csv + 原图对账包', 'manifest.jsonl + submissions.csv + raw images'),
    icon: Database
  }
])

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
  () => store.tasks.filter((tk) => isPendingTaskStatus(tk.status)).length
)

const inProgressTaskCount = computed<number>(
  () => store.tasks.filter((tk) => tk.status === 'IN_PROGRESS').length
)

const totalPendingReviews = computed<number>(() =>
  store.tasks.reduce((sum, tk) => sum + countTaskPendingReviews(tk), 0)
)

const totalPendingAppeals = computed<number>(() =>
  store.tasks.reduce((sum, tk) => sum + countTaskPendingAppeals(tk), 0)
)

const totalReviewBadgeCount = computed<number>(
  () => totalPendingReviews.value + totalPendingAppeals.value
)

const totalPaidRewards = computed<number>(() => {
  let sum = 0
  for (const tk of store.tasks) {
    for (const v of Object.values(tk.rewardAllocations ?? {})) {
      sum += Number(v) || 0
    }
  }
  return sum
})

const totalAnnotatedBoxes = computed<number>(() => {
  let boxes = 0
  for (const tk of store.tasks) {
    for (const s of tk.submissions ?? []) {
      if (Array.isArray(s.annotations)) boxes += s.annotations.length
    }
  }
  return boxes
})

const assignableTasks = computed<LiveTaskView[]>(() =>
  store.tasks.filter((tk) => !isClosedOrCompletedStatus(tk.status))
)

function openInvite(): void {
  if (shellOpenInvite) {
    shellOpenInvite()
  } else {
    fallbackInviteOpen.value = true
  }
}

function openCreateTask(): void {
  store.setActiveOpsSection('tasks')
  createDrawerOpen.value = true
  createExpandedTrigger.value += 1
}

function handleOpenEditTask(task: LiveTaskView): void {
  editingTask.value = task
  editTaskModalOpen.value = true
}

function openExportWithFormat(fmt: DatasetExportFormat = 'YOLO'): void {
  exportInitialFormat.value = fmt
  exportModalOpen.value = true
}

function openPayoutCenter(tab: PayoutCenterTabKey = 'batches'): void {
  payoutCenterInitialTab.value = tab
  payoutCenterModalOpen.value = true
}

async function handleSeedDemoScene(): Promise<void> {
  seedingDemo.value = true
  try {
    const res = await store.seedDemoScene()
    message.success(
      t(
        `示例场景已载入：${res.workerCount} 位真人、${res.taskCount} 个任务、${res.submissionCount} 份带标注提交`,
        `Demo scene loaded: ${res.workerCount} workers, ${res.taskCount} tasks, ${res.submissionCount} submissions`
      )
    )
    void refreshBundlesOverlay()
    mapRef.value?.fitAllPoints()
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('载入示例场景失败', 'Failed to load demo scene'))
  } finally {
    seedingDemo.value = false
  }
}

async function handleClearDemoData(): Promise<void> {
  clearingDemo.value = true
  try {
    const res = await store.clearDemoData({ clearAll: true })
    clearDemoConfirmOpen.value = false
    selectedTaskId.value = null
    message.success(
      t(
        `已清空演示/测试数据：移除 ${res.removedTasks} 个任务、${res.removedParticipants} 个节点`,
        `Cleared demo data: ${res.removedTasks} tasks & ${res.removedParticipants} workers removed`
      )
    )
    void refreshBundlesOverlay()
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('清空数据失败', 'Failed to clear demo data'))
  } finally {
    clearingDemo.value = false
  }
}

function handleAfterDemoSeeded(): void {
  void refreshBundlesOverlay()
  mapRef.value?.fitAllPoints()
}

function handleAdvancedToolSelect(key: string | number): void {
  switch (key) {
    case 'decompose':
      openDecomposeModal('polygon')
      break
    case 'draw-polygon':
      handleStartMapDraw('polygon')
      break
    case 'draw-polyline':
      handleStartMapDraw('polyline')
      break
    case 'bundles':
      openBundlesAndReuse('bundles')
      break
    case 'heatmap':
      handleToggleHeatmap()
      break
    case 'sla-sweep':
      void handleRunSlaSweep()
      break
    case 'bulk-import':
      bulkImportOpen.value = true
      break
    case 'form-templates':
      formDrawerOpen.value = true
      break
    case 'export':
      openExportWithFormat('YOLO')
      break
    case 'payout-center':
      openPayoutCenter(store.pendingWithdrawalCount > 0 ? 'withdrawals' : 'batches')
      break
    case 'audit-logs':
      auditLogModalOpen.value = true
      break
    case 'trash':
      trashModalOpen.value = true
      break
    case 'vlm':
      vlmConfigOpen.value = true
      break
    case 'webhooks':
      webhookModalOpen.value = true
      break
    case 'seed-demo':
      void handleSeedDemoScene()
      break
    case 'clear-demo':
      clearDemoConfirmOpen.value = true
      break
  }
}

function handleMapPick(pos: { x: number; y: number; lat: number; lng: number }): void {
  selectedMapPoint.value = { x: pos.x, y: pos.y, lat: pos.lat, lng: pos.lng }
  if (store.activeOpsSection !== 'tasks') {
    store.setActiveOpsSection('tasks')
  }
}

function handleTemplateSelectedFromDrawer(templateId: string): void {
  pickedFormTemplateId.value = templateId
  store.setActiveOpsSection('tasks')
  createDrawerOpen.value = true
  createExpandedTrigger.value += 1
}

function handleMapSelectTask(taskId: string): void {
  selectedTaskId.value = taskId
  store.setActiveOpsSection('tasks')
}

function handleOpenManualAssign(task: LiveTaskView, preWorkerId?: string): void {
  manualAssignTask.value = task
  manualAssignPreWorkerId.value = preWorkerId ?? null
  manualAssignOpen.value = true
}

function handleOpenReview(taskId: string): void {
  focusReviewTaskId.value = taskId
  store.setActiveOpsSection('review')
}

function handleQuickAssignForWorker(participantId: string): void {
  if (assignableTasks.value.length === 0) {
    message.warning(t('当前没有待派单或进行中的实景任务，请先发布任务', 'No active tasks available — publish a task first'))
    openCreateTask()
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
  store.setActiveOpsSection('tasks')
  try {
    const res = await store.dispatchTasks({ algorithm: store.activeAlgorithm })
    const diagCount = res.unassignedDiagnostics?.length ?? 0
    if (res.dispatchedTaskCount > 0 && diagCount === 0) {
      message.success(
        t(
          `自动派单成功：派出 ${res.dispatchedTaskCount} 个实景任务`,
          `Auto-dispatched ${res.dispatchedTaskCount} field task(s)`
        )
      )
    } else if (diagCount > 0) {
      message.warning(
        t(
          `有 ${diagCount} 个任务暂未自动派出，请查看右侧「派单诊断」卡片`,
          `${diagCount} task(s) unassigned — check Dispatch Diagnostics`
        )
      )
    } else {
      message.info(t('当前暂无待派单任务', 'No pending tasks to dispatch'))
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('自动派单失败', 'Auto-dispatch failed'))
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
      ? t('已进入多边形选区模式：点击地图依次放置至少 3 个顶点，然后点击顶部「完成拆单」', 'Polygon mode: click map to place at least 3 vertices, then click Decompose')
      : t('已进入巡检路线模式：点击地图依次放置至少 2 个路径点，然后点击顶部「完成拆单」', 'Route mode: click map to place at least 2 waypoints, then click Decompose')
  )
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
      message.warning(t('当前指标暂无带经纬度的数值/传感器样本，IDW 空间热力图层为空', 'No geo-tagged numeric samples for this metric'))
    } else {
      message.success(
        t(
          `IDW 空间热力插值已更新：${res.sampleCount} 个样本 → ${res.cells.length} 个网格（均值 ${res.meanValue.toFixed(2)}）`,
          `IDW heatmap updated: ${res.sampleCount} samples -> ${res.cells.length} cells (mean ${res.meanValue.toFixed(2)})`
        )
      )
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('空间 IDW 热力插值计算失败', 'Spatial IDW heatmap failed'))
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
        t(
          `SLA 巡检完成：检查 ${res.checkedTasks} 个任务，中断超时 ${res.interruptedCount} 个，已自动重派 ${res.redispatchedCount} 个`,
          `SLA sweep: checked ${res.checkedTasks}, timed out ${res.interruptedCount}, reassigned ${res.redispatchedCount}`
        )
      )
    } else {
      message.success(
        t(
          `SLA 巡检完成：共检查 ${res.checkedTasks} 个活跃任务，当前均在 SLA 时限内`,
          `SLA sweep: all ${res.checkedTasks} active tasks within SLA`
        )
      )
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('执行 SLA 巡检失败', 'SLA sweep failed'))
  } finally {
    sweepingSla.value = false
  }
}

function triggerArchiveNewCampaign(): void {
  archivePanelRef.value?.openArchiveModal()
}

watch(
  () => store.createTaskDrawerTrigger,
  () => {
    createDrawerOpen.value = true
    createExpandedTrigger.value += 1
  }
)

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
  <div class="space-y-5">
    <NAlert v-if="store.lastError" type="warning" closable class="rounded-2xl">
      {{ t('后端实时同步提示：', 'Live Sync Notice: ') }}{{ store.lastError }}
    </NAlert>

    <Transition name="crowdos-view" mode="out-in">
      <!-- SECTION 1: Fulcrum Map-First Equal-Height Dispatch Workbench -->
      <div v-if="store.activeOpsSection === 'tasks'" key="tasks" class="space-y-5">
        <!-- Spacious 4-Card KPI Strip -->
        <div class="grid grid-cols-2 xl:grid-cols-4 gap-4">
          <!-- KPI 1: Active Field Tasks -->
          <div
            class="crowdos-surface-card crowdos-surface-card-interactive p-4 cursor-pointer flex flex-col justify-between gap-2.5"
            @click="openCreateTask"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2 min-w-0">
                <div class="w-8 h-8 rounded-xl bg-blue-500/10 text-blue-600 dark:text-blue-400 flex items-center justify-center shrink-0">
                  <MapPin class="w-4 h-4" :stroke-width="1.85" />
                </div>
                <span class="text-xs font-medium text-[var(--crowdos-text-muted)] truncate">
                  {{ t('活跃采集任务', 'Active Field Tasks') }}
                </span>
              </div>
              <NButton size="tiny" secondary type="primary" class="shrink-0" @click.stop="openCreateTask">
                <template #icon><Plus class="w-3.5 h-3.5" :stroke-width="2" /></template>
                {{ t('发单', 'New') }}
              </NButton>
            </div>
            <div class="flex items-baseline justify-between gap-2 pl-1">
              <span class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)] leading-none">
                {{ store.activeTaskCount }}
              </span>
              <span class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
                {{ t(`待派 ${pendingTaskCount} 单`, `${pendingTaskCount} pending`) }}
              </span>
            </div>
          </div>

          <!-- KPI 2: Online Human Field Workers + Quick Dispatch -->
          <div
            class="crowdos-surface-card crowdos-surface-card-interactive p-4 cursor-pointer flex flex-col justify-between gap-2.5"
            @click="store.setActiveOpsSection('workers')"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2 min-w-0">
                <div class="w-8 h-8 rounded-xl bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 flex items-center justify-center shrink-0">
                  <Users class="w-4 h-4" :stroke-width="1.85" />
                </div>
                <span class="text-xs font-medium text-[var(--crowdos-text-muted)] truncate">
                  {{ t('在线真人采集员', 'Online Field Workers') }}
                </span>
              </div>
              <NButton
                size="tiny"
                type="primary"
                :loading="dispatchingQuick"
                class="shrink-0"
                @click.stop="handleRibbonQuickDispatch"
              >
                <template #icon><Zap class="w-3.5 h-3.5" :stroke-width="1.9" /></template>
                {{ t('一键派单', 'Dispatch') }}
              </NButton>
            </div>
            <div class="flex items-baseline justify-between gap-2 pl-1">
              <span class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)] leading-none">
                {{ store.humanWorkerCount }}
              </span>
              <span class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
                {{ t(`采集中 ${inProgressTaskCount} 单`, `${inProgressTaskCount} in progress`) }}
              </span>
            </div>
          </div>

          <!-- KPI 3: Pending Review & Appeal Queue -->
          <div
            class="crowdos-surface-card crowdos-surface-card-interactive p-4 cursor-pointer flex flex-col justify-between gap-2.5"
            :class="totalReviewBadgeCount > 0 ? 'border-rose-500/35' : ''"
            @click="store.setActiveOpsSection('review')"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2 min-w-0">
                <div
                  class="w-8 h-8 rounded-xl flex items-center justify-center shrink-0"
                  :class="
                    totalReviewBadgeCount > 0
                      ? 'bg-rose-500/12 text-rose-600 dark:text-rose-400'
                      : 'bg-amber-500/10 text-amber-600 dark:text-amber-400'
                  "
                >
                  <CheckSquare class="w-4 h-4" :stroke-width="1.85" />
                </div>
                <span class="text-xs font-medium text-[var(--crowdos-text-muted)] truncate">
                  {{ t('待审核 / 申诉队列', 'Review & Appeal Queue') }}
                </span>
              </div>
              <NButton
                size="tiny"
                :type="totalReviewBadgeCount > 0 ? 'error' : 'default'"
                secondary
                class="shrink-0"
                @click.stop="store.setActiveOpsSection('review')"
              >
                {{ totalReviewBadgeCount > 0 ? t('去审核', 'Review') : t('质检台', 'Studio') }}
              </NButton>
            </div>
            <div class="flex items-baseline justify-between gap-2 pl-1">
              <span class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)] leading-none">
                {{ totalReviewBadgeCount }}
              </span>
              <span class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
                {{ t(`待审 ${totalPendingReviews} · 申诉 ${totalPendingAppeals}`, `QA ${totalPendingReviews} · Appeals ${totalPendingAppeals}`) }}
              </span>
            </div>
          </div>

          <!-- KPI 4: Paid Rewards & Deliverables -->
          <div
            class="crowdos-surface-card crowdos-surface-card-interactive p-4 cursor-pointer flex flex-col justify-between gap-2.5"
            @click="openPayoutCenter(store.pendingWithdrawalCount > 0 ? 'withdrawals' : 'batches')"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2 min-w-0">
                <div class="w-8 h-8 rounded-xl bg-violet-500/10 text-violet-600 dark:text-violet-400 flex items-center justify-center shrink-0">
                  <Wallet class="w-4 h-4" :stroke-width="1.85" />
                </div>
                <span class="text-xs font-medium text-[var(--crowdos-text-muted)] truncate">
                  {{ t('结算支付 / 交付物', 'Payouts / Deliverables') }}
                </span>
              </div>
              <NSpace :size="4" class="shrink-0">
                <NButton
                  size="tiny"
                  secondary
                  type="success"
                  @click.stop="openPayoutCenter(store.pendingWithdrawalCount > 0 ? 'withdrawals' : 'batches')"
                >
                  {{
                    store.pendingWithdrawalCount > 0
                      ? t(`结算(${store.pendingWithdrawalCount})`, `Pay(${store.pendingWithdrawalCount})`)
                      : t('结算', 'Payouts')
                  }}
                </NButton>
                <NButton size="tiny" secondary @click.stop="openExportWithFormat('YOLO')">
                  <template #icon><Download class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                  {{ t('导出', 'Export') }}
                </NButton>
              </NSpace>
            </div>
            <div class="flex items-baseline justify-between gap-2 pl-1">
              <span class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)] leading-none">
                ¥{{ totalPaidRewards.toFixed(1) }}
              </span>
              <span class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
                {{ t(`${totalAnnotatedBoxes} 个标注框`, `${totalAnnotatedBoxes} bboxes`) }}
              </span>
            </div>
          </div>
        </div>

        <!-- Main Equal-Height 8/4 Split [Map | Pure Task List] -->
        <div class="grid grid-cols-1 xl:grid-cols-12 gap-5 items-stretch">
          <!-- Left 8 cols: Fulcrum Interactive Global Map -->
          <section class="xl:col-span-8 xl:h-[670px] crowdos-surface-card p-4 sm:p-5 flex flex-col gap-3.5 min-h-0">
            <!-- Sleek Single Header Bar -->
            <div class="shrink-0 flex flex-wrap items-center justify-between gap-3">
              <div class="flex items-center gap-2.5">
                <Globe class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
                <h2 class="text-[15px] font-semibold text-[var(--crowdos-text)] m-0">
                  {{ t('全球实景采集地图', 'Global Field Sensing Map') }}
                </h2>
                <NTag size="tiny" round :bordered="false" class="crowdos-mono">
                  WGS84
                </NTag>
              </div>

              <div class="flex flex-wrap items-center gap-3">
                <NSpace align="center" :size="10">
                  <NCheckbox v-model:checked="showEdges" size="small">{{ t('派单连线', 'Edges') }}</NCheckbox>
                  <NCheckbox v-model:checked="showTrajectories" size="small">{{ t('轨迹', 'Trails') }}</NCheckbox>
                  <NCheckbox
                    v-if="store.virtualWorkerCount > 0"
                    v-model:checked="includeSimulatedOnMap"
                    size="small"
                  >
                    {{ t('模拟节点', 'Virtual') }} ({{ store.virtualWorkerCount }})
                  </NCheckbox>
                </NSpace>

                <NDropdown
                  trigger="click"
                  placement="bottom-end"
                  :options="advancedToolOptions"
                  @select="handleAdvancedToolSelect"
                >
                  <NButton
                    size="small"
                    :type="mapDrawMode !== 'none' || showHeatmap ? 'primary' : 'default'"
                    secondary
                    :loading="sweepingSla || loadingHeatmap || seedingDemo || clearingDemo"
                  >
                    <template #icon>
                      <SlidersHorizontal class="w-3.5 h-3.5" :stroke-width="1.8" />
                    </template>
                    {{ t('高级工具', 'Advanced Tools') }}
                    <ChevronDown class="w-3.5 h-3.5 ml-1" :stroke-width="1.8" />
                  </NButton>
                </NDropdown>
              </div>
            </div>

            <!-- Compact IDW Spatial Heatmap Controls when Active -->
            <div
              v-if="showHeatmap"
              class="shrink-0 flex flex-wrap items-center justify-between gap-2 px-3.5 py-2 rounded-xl bg-[var(--crowdos-surface-muted)] border border-amber-500/35 text-xs"
            >
              <div class="flex flex-wrap items-center gap-2.5">
                <span class="inline-flex items-center gap-1.5 font-semibold text-amber-700 dark:text-amber-300">
                  <Flame class="w-3.5 h-3.5" :stroke-width="1.85" />
                  {{ t('TRO 空间 IDW 插值', 'TRO Spatial IDW') }}
                </span>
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
                <NButton
                  size="tiny"
                  type="warning"
                  secondary
                  :loading="loadingHeatmap"
                  @click="fetchSpatialHeatmap"
                >
                  <template #icon><RefreshCw class="w-3 h-3" :stroke-width="1.8" /></template>
                  {{ t('重新插值', 'Recompute') }}
                </NButton>
                <NButton size="tiny" quaternary @click="showHeatmap = false">{{ t('隐藏', 'Hide') }}</NButton>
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
              fill-height
              @update:base-map="store.setBaseMap"
              @pick="handleMapPick"
              @select-task="handleMapSelectTask"
              @draw-complete="handleMapDrawComplete"
              @draw-cancel="handleMapDrawCancel"
            />
          </section>

          <!-- Right 4 cols: Pure Equal-Height Task List & Dispatch Panel -->
          <section class="xl:col-span-4 xl:h-[670px] crowdos-surface-card p-4 sm:p-5 flex flex-col gap-3 min-h-0">
            <div class="shrink-0 flex items-center justify-between gap-2">
              <div class="flex items-center gap-2 min-w-0">
                <ClipboardList class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
                <h2 class="text-[15px] font-semibold text-[var(--crowdos-text)] m-0 truncate">
                  {{ t('任务列表与派单', 'Task List & Dispatch') }}
                </h2>
                <NTag size="tiny" round :bordered="false" class="crowdos-mono shrink-0">
                  {{ store.tasks.length }} {{ t('项', 'items') }}
                </NTag>
              </div>
              <NSpace :size="6" align="center" class="shrink-0">
                <NButton
                  size="tiny"
                  secondary
                  :type="store.trashedTaskCount > 0 ? 'warning' : 'default'"
                  :aria-label="t('打开任务回收站', 'Open Task Recycle Bin')"
                  @click="trashModalOpen = true"
                >
                  <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                  <span>{{ t('回收站', 'Trash') }}</span>
                  <span
                    v-if="store.trashedTaskCount > 0"
                    class="ml-1 px-1.5 py-0 rounded-full text-[10px] font-semibold crowdos-mono bg-amber-500/20 text-amber-700 dark:text-amber-300"
                  >
                    {{ store.trashedTaskCount }}
                  </span>
                </NButton>
                <NButton
                  v-if="store.canPublishTask"
                  size="tiny"
                  type="primary"
                  @click="openCreateTask"
                >
                  <template #icon><Plus class="w-3.5 h-3.5" :stroke-width="2" /></template>
                  {{ t('发布任务', 'New Task') }}
                </NButton>
              </NSpace>
            </div>

            <TaskCreateAndDispatchPanel
              v-model:create-drawer-open="createDrawerOpen"
              :selected-map-point="selectedMapPoint"
              :selected-task-id="selectedTaskId"
              :create-expanded-trigger="createExpandedTrigger"
              :selected-form-template-id="pickedFormTemplateId"
              @open-manual-assign="handleOpenManualAssign"
              @open-edit-task="handleOpenEditTask"
              @open-review="handleOpenReview"
              @open-invite="openInvite"
              @open-bulk-import="bulkImportOpen = true"
              @open-form-templates="formDrawerOpen = true"
              @open-data-reuse="(tid) => openBundlesAndReuse('reuse', tid)"
              @select-task="(id) => (selectedTaskId = id)"
              @demo-seeded="handleAfterDemoSeeded"
            />
          </section>
        </div>
      </div>

      <!-- SECTION 2: Full-Width Scale AI / Roboflow 3-Panel Review & 2D Annotation Studio -->
      <div v-else-if="store.activeOpsSection === 'review'" key="review" class="w-full">
        <SubmissionReviewPanel
          :focus-task-id="focusReviewTaskId"
          @clear-focus="focusReviewTaskId = null"
          @preview-photo="handlePreviewPhoto"
          @open-vlm-config="vlmConfigOpen = true"
        />
      </div>

      <!-- SECTION 3: Full-Width Worker Profiles & Leaderboard -->
      <div v-else-if="store.activeOpsSection === 'workers'" key="workers" class="w-full">
        <WorkerProfilesPanel
          @quick-assign-worker="handleQuickAssignForWorker"
          @open-invite="openInvite"
        />
      </div>

      <!-- SECTION 4: Full-Width Datasets, Payout Batches & Campaign Archive -->
      <div v-else key="archive" class="space-y-5 w-full">
        <!-- Clean Header + Quick Actions -->
        <div class="crowdos-surface-card p-5 flex flex-wrap items-center justify-between gap-4">
          <div class="space-y-1">
            <div class="flex items-center gap-2">
              <Package class="w-5 h-5 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
              <h2 class="text-base font-semibold text-[var(--crowdos-text)] m-0">
                {{ t('Field-to-Dataset 数据集交付、劳务结算与场次归档', 'Field-to-Dataset Deliverables, Payouts & Campaign Archive') }}
              </h2>
            </div>
            <p class="m-0 text-xs text-[var(--crowdos-text-muted)]">
              {{ t('一键导出 5 种标准 AI 训练与 GIS 数据集，冻结防重复财务结算批次，或安全归档当前场次开启新一轮外业采集。', 'Export 5 standard AI & GIS datasets, freeze deduplicated payout batches, or safely archive campaigns.') }}
            </p>
          </div>
          <NSpace :size="10">
            <NButton
              size="small"
              secondary
              type="success"
              @click="openPayoutCenter(store.pendingWithdrawalCount > 0 ? 'withdrawals' : 'batches')"
            >
              <template #icon><Wallet class="w-4 h-4" :stroke-width="1.8" /></template>
              {{ t('结算与支付中心', 'Payout Center') }}
            </NButton>
            <NButton size="small" secondary type="primary" @click="openExportWithFormat('YOLO')">
              <template #icon><Download class="w-4 h-4" :stroke-width="1.8" /></template>
              {{ t('导出数据集 / 结算批次', 'Export / Payouts') }}
            </NButton>
            <NButton size="small" type="primary" @click="triggerArchiveNewCampaign">
              <template #icon><Archive class="w-4 h-4" :stroke-width="1.8" /></template>
              {{ t('归档当前场次', 'Archive Campaign') }}
            </NButton>
          </NSpace>
        </div>

        <!-- 5-Format Quick Export Cards -->
        <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-5 gap-3.5">
          <button
            v-for="card in QUICK_EXPORT_CARDS"
            :key="card.format"
            type="button"
            class="crowdos-surface-card crowdos-surface-card-interactive p-4 text-left space-y-2 cursor-pointer"
            @click="openExportWithFormat(card.format)"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="w-9 h-9 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0">
                <component :is="card.icon" class="w-4 h-4" :stroke-width="1.85" />
              </div>
              <NTag size="tiny" round :bordered="false" class="crowdos-mono">
                {{ card.badge }}
              </NTag>
            </div>
            <div>
              <div class="text-xs font-semibold text-[var(--crowdos-text)]">{{ card.title }}</div>
              <p class="m-0 mt-1 text-[11px] text-[var(--crowdos-text-muted)] leading-relaxed">
                {{ card.desc }}
              </p>
            </div>
          </button>
        </div>

        <!-- Full-Width Campaign Archive & Inspector Panel -->
        <CampaignArchivePanel
          ref="archivePanelRef"
          @preview-photo="handlePreviewPhoto"
        />
      </div>
    </Transition>

    <!-- Shared Modals & Drawers -->
    <TaskEditModal
      v-model:show="editTaskModalOpen"
      :task="editingTask"
    />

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

    <BulkImportModal v-model:show="bulkImportOpen" />
    <ExportDeliverablesModal
      v-model:show="exportModalOpen"
      :initial-format="exportInitialFormat"
      @open-payout-center="() => openPayoutCenter('batches')"
    />
    <PayoutCenterModal
      v-model:show="payoutCenterModalOpen"
      :initial-tab="payoutCenterInitialTab"
    />
    <TaskTrashModal v-model:show="trashModalOpen" />
    <AuditLogModal v-model:show="auditLogModalOpen" />
    <FormTemplateDrawer
      v-model:show="formDrawerOpen"
      @select-template="handleTemplateSelectedFromDrawer"
    />

    <VlmConfigModal v-model:show="vlmConfigOpen" />
    <WebhookManagerModal v-model:show="webhookModalOpen" />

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

    <!-- Confirm Clear Demo / Test Data Modal (triggered from 高级工具 dropdown) -->
    <NModal
      v-model:show="clearDemoConfirmOpen"
      preset="card"
      :title="t('清空演示 / 测试数据', 'Clear Demo / Test Data')"
      class="max-w-md w-[92vw] rounded-2xl"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div class="space-y-2.5 text-xs text-[var(--crowdos-text-muted)] leading-relaxed">
        <p class="m-0 text-[var(--crowdos-text)] font-medium">
          {{ t('确定要一键清空当前场次的全部活跃任务、演示工人与轨迹数据吗？', 'Clear all active tasks, demo workers, and live trajectories in this session?') }}
        </p>
        <p class="m-0">
          {{ t('已归档的历史场次、持久化采集表单模板与跨场次结算历史不会被删除。', 'Archived campaigns, form templates, and historical payout records will be preserved.') }}
        </p>
      </div>
      <template #footer>
        <div class="flex justify-end gap-2">
          <NButton size="small" quaternary @click="clearDemoConfirmOpen = false">
            {{ t('取消', 'Cancel') }}
          </NButton>
          <NButton size="small" type="error" :loading="clearingDemo" @click="handleClearDemoData">
            <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            {{ t('确认清空', 'Confirm Clear') }}
          </NButton>
        </div>
      </template>
    </NModal>

    <!-- Pick Task for Quick Worker Assign Shortcut -->
    <NModal
      v-model:show="pickTaskForWorkerOpen"
      preset="card"
      :title="`${t('为', 'Select task for')} ${pickTaskTargetWorkerId ? resolveWorkerDisplayName(pickTaskTargetWorkerId, store.participants, store.workerProfiles) : t('采集员', 'worker')} ${t('选择任务', '')}`"
      class="max-w-md w-[92vw] rounded-2xl"
    >
      <NEmpty
        v-if="assignableTasks.length === 0"
        :description="t('暂无可指派的实景任务', 'No assignable tasks available')"
        class="py-4"
      />
      <div v-else class="space-y-2 max-h-72 overflow-y-auto pr-1">
        <div
          v-for="task in assignableTasks"
          :key="task.id"
          class="p-3 rounded-xl border border-[var(--crowdos-border)] hover:border-[var(--crowdos-accent)] cursor-pointer flex items-center justify-between gap-2 transition-colors"
          @click="handlePickedTaskForWorker(task)"
        >
          <div class="min-w-0">
            <div class="text-xs font-semibold text-[var(--crowdos-text)] truncate">{{ task.title }}</div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
              {{ task.id }} · {{ t('奖励池', 'Pool') }} ¥{{ task.rewardPool }}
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
