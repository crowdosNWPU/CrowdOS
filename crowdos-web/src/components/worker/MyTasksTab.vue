<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import {
  NButton,
  NCard,
  NEmpty,
  NInput,
  NModal,
  NTag,
  useMessage
} from 'naive-ui'
import {
  AlertTriangle,
  ArrowRight,
  Award,
  Camera,
  Check,
  CheckCircle2,
  Clock,
  Compass,
  Eye,
  List,
  Lock,
  Map as MapIcon,
  MapPin,
  Navigation,
  Package,
  Recycle,
  RefreshCw,
  RotateCw,
  Route,
  Scale,
  Send,
  ShieldCheck,
  Target,
  User,
  UserCheck,
  X,
  XCircle
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import ExternalNavSheet from '@/components/worker/ExternalNavSheet.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import {
  BASE_MAP_PRESETS,
  formatMeters,
  haversineMeters,
  isValidLatLng,
  wgs84ToDisplay
} from '@/utils/geo'
import { formatSkillLabel, useI18n } from '@/utils/i18n'
import type {
  BundleStopView,
  CampusKey,
  LiveParticipantView,
  LiveTaskView,
  TaskBundleRecord,
  TaskSubmission
} from '@/types/crowdos'
import {
  buildTaskMapPinHtml,
  campusCoordsToGps,
  computeCanvasDistance,
  formatDistanceLabel,
  formatSlaCountdown,
  formatTimeShort,
  getMinWorkerTierBadge,
  getMyAssignmentResponse,
  getMyLatestSubmissionForTask,
  getTaskGroupTypeBadge,
  getVerificationModeBadge,
  getWorkerTaskStatusBadge,
  safeMediaUrl,
  type ExternalNavTarget,
  type MediaPreviewPayload
} from './workerUtils'

const props = defineProps<{
  worker: LiveParticipantView | null
  tasks: LiveTaskView[]
  bundles?: TaskBundleRecord[]
  recentSubmissions: TaskSubmission[]
  campus: CampusKey
  currentLatLng?: { lat: number; lng: number } | null
  highlightedTaskId?: string | null
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'go-open-hall'): void
  (e: 'open-submit', payload: { task: LiveTaskView; rejectedReason: string | null }): void
  (e: 'responded'): void
  (e: 'preview-media', payload: MediaPreviewPayload): void
}>()

const store = useAppStore()
const message = useMessage()
const { locale, isEn, t } = useI18n()

const viewMode = ref<'list' | 'map'>('list')
const filterMode = ref<'all' | 'active' | 'done'>('all')
const selectedMapTaskId = ref<string | null>(null)
const mapEl = ref<HTMLElement | null>(null)
let myMap: L.Map | null = null
let myTileLayer: L.TileLayer | null = null
let myTileMapId = ''
let myLayer: L.LayerGroup | null = null
let lastFittedIdsKey = ''

const navSheetVisible = ref(false)
const navSheetTarget = ref<ExternalNavTarget | null>(null)

const respondingTaskId = ref<string | null>(null)
const declineModalVisible = ref(false)
const declineTargetTask = ref<LiveTaskView | null>(null)
const declineReason = ref('')
const expandedAppealTaskId = ref<string | null>(null)
const appealReasonDraft = ref('')
const submittingAppealTaskId = ref<string | null>(null)
const nowMs = ref(Date.now())
let slaTimer: number | null = null

const viewModeOptions = computed<SegmentedOption[]>(() => [
  { value: 'list', label: t('列表', 'List'), icon: List },
  { value: 'map', label: t('地图', 'Map'), icon: MapIcon }
])

const APPEAL_QUICK_REASONS = [
  '照片清晰完整，已拍全任务要求的主体',
  '现场 GPS 偶发漂移，实际已在任务点位拍摄',
  '现场数值与文字说明均已核对无误，申请复核'
]

const DECLINE_QUICK_REASONS = ['距离太远', '当前不便前往', '缺少现场采集条件', '时间冲突']

onMounted(() => {
  slaTimer = window.setInterval(() => {
    nowMs.value = Date.now()
  }, 15000)
})

onBeforeUnmount(() => {
  if (slaTimer !== null) {
    window.clearInterval(slaTimer)
    slaTimer = null
  }
  destroyMyMap()
})

interface EnrichedTaskRow {
  task: LiveTaskView
  latestSub: TaskSubmission | null
  assignmentResp: string
  statusBadge: ReturnType<typeof getWorkerTaskStatusBadge>
  verificationBadge: ReturnType<typeof getVerificationModeBadge>
  groupBadge: ReturnType<typeof getTaskGroupTypeBadge>
  slaBadge: ReturnType<typeof formatSlaCountdown>
  minTierBadge: ReturnType<typeof getMinWorkerTierBadge>
  goldEvaluated: boolean
  goldPassed: boolean
  goldScore: number
  reusedFromId: string | null
  distanceUnits: number | null
  distanceMeters: number | null
  distanceText: string | null
  outOfRadius: boolean
  isFinished: boolean
  isPendingConfirm: boolean
  isRejected: boolean
  isPendingReview: boolean
  isPendingSecondReview: boolean
  isApproved: boolean
  appealStatus: 'NONE' | 'PENDING' | 'UPHELD' | 'DENIED'
  canAppeal: boolean
  annotationCount: number
  myReward: number | null
  creatorName: string | null
  isOwnTask: boolean
  targetLatLng: { lat: number; lng: number }
}

const currentActorUserId = computed<string>(() => {
  const fromStore = store.currentUser?.userId?.trim()
  if (fromStore) return fromStore
  const fromWorker = props.worker?.userId?.trim()
  if (fromWorker) return fromWorker
  return ''
})

function resolveTaskLatLng(task: LiveTaskView): { lat: number; lng: number } {
  if (isValidLatLng(task.latitude, task.longitude)) {
    return { lat: task.latitude as number, lng: task.longitude as number }
  }
  return campusCoordsToGps(task.x, task.y, props.campus)
}

function openNavSheet(target: ExternalNavTarget): void {
  navSheetTarget.value = target
  navSheetVisible.value = true
}

function openRowNav(row: EnrichedTaskRow): void {
  openNavSheet({
    title: row.task.title,
    lat: row.targetLatLng.lat,
    lng: row.targetLatLng.lng,
    distanceText: row.distanceText
  })
}

const enrichedTasks = computed<EnrichedTaskRow[]>(() => {
  if (!props.worker) return []
  const workerId = props.worker.id
  const currentLoc = locale.value
  return props.tasks.map((task) => {
    const latestSub = getMyLatestSubmissionForTask(task, workerId, props.recentSubmissions)
    const assignmentResp = getMyAssignmentResponse(task, workerId)
    const status = String(task.status || '').toUpperCase()
    const isFinished = Boolean(task.settled) || status === 'COMPLETED' || status === 'CLOSED'
    const reviewStatus = latestSub?.reviewStatus ? String(latestSub.reviewStatus).toUpperCase() : ''
    const rawAppeal = latestSub?.appealStatus ? String(latestSub.appealStatus).toUpperCase() : 'NONE'
    const appealStatus: 'NONE' | 'PENDING' | 'UPHELD' | 'DENIED' =
      rawAppeal === 'PENDING' || rawAppeal === 'UPHELD' || rawAppeal === 'DENIED'
        ? rawAppeal
        : 'NONE'
    const isPendingConfirm = !isFinished && assignmentResp === 'ASSIGNED'
    const isRejected = !isFinished && reviewStatus === 'REJECTED'
    const isPendingSecondReview = !isFinished && reviewStatus === 'PENDING_SECOND_REVIEW'
    const isPendingReview =
      !isFinished && (reviewStatus === 'PENDING_REVIEW' || reviewStatus === 'PENDING_SECOND_REVIEW')
    const isApproved = !isFinished && (reviewStatus === 'APPROVED' || reviewStatus === 'AUTO_ACCEPTED')
    const canAppeal =
      reviewStatus === 'REJECTED' && Boolean(latestSub?.submissionId) && appealStatus === 'NONE'
    const annotationCount = Array.isArray(latestSub?.annotations) ? latestSub.annotations.length : 0
    const distanceUnits = computeCanvasDistance(props.worker!.x, props.worker!.y, task.x, task.y)

    const workerLat = props.currentLatLng?.lat ?? props.worker!.latitude
    const workerLng = props.currentLatLng?.lng ?? props.worker!.longitude
    const targetLatLng = resolveTaskLatLng(task)
    const distanceMeters =
      isValidLatLng(workerLat, workerLng) && isValidLatLng(task.latitude, task.longitude)
        ? haversineMeters(workerLat as number, workerLng as number, targetLatLng.lat, targetLatLng.lng)
        : null
    const distanceText =
      distanceMeters !== null
        ? currentLoc === 'en'
          ? `${formatMeters(distanceMeters)} away`
          : `距你 ${formatMeters(distanceMeters)}`
        : distanceUnits !== null
          ? currentLoc === 'en'
            ? `${formatDistanceLabel(distanceUnits, props.campus)} away`
            : `距你 ${formatDistanceLabel(distanceUnits, props.campus)}`
          : null
    const outOfRadius =
      distanceMeters !== null
        ? distanceMeters > (task.geofenceMeters || 150)
        : distanceUnits > (task.radius || 0)
    const rawReward = task.rewardAllocations?.[workerId]
    const myReward = typeof rawReward === 'number' && Number.isFinite(rawReward) ? rawReward : null

    return {
      task,
      latestSub,
      assignmentResp,
      statusBadge: getWorkerTaskStatusBadge(task, workerId, latestSub, currentLoc),
      verificationBadge: getVerificationModeBadge(task.verificationMode, currentLoc),
      groupBadge: getTaskGroupTypeBadge(task.groupType, currentLoc),
      slaBadge: formatSlaCountdown(task.expiresAt, nowMs.value, isFinished, currentLoc),
      minTierBadge: getMinWorkerTierBadge(task.minWorkerTier, currentLoc),
      goldEvaluated: Boolean(
        latestSub &&
          (latestSub.goldEvaluated ||
            (latestSub.goldPassed !== null && latestSub.goldPassed !== undefined))
      ),
      goldPassed: Boolean(latestSub?.goldPassed),
      goldScore:
        typeof latestSub?.goldScore === 'number' && Number.isFinite(latestSub.goldScore)
          ? Math.round(latestSub.goldScore)
          : latestSub?.goldPassed
            ? 100
            : 0,
      reusedFromId: task.reusedFromSubmissionId || latestSub?.reusedFromSubmissionId || null,
      distanceUnits,
      distanceMeters,
      distanceText,
      outOfRadius,
      isFinished,
      isPendingConfirm,
      isRejected,
      isPendingReview,
      isPendingSecondReview,
      isApproved,
      appealStatus,
      canAppeal,
      annotationCount,
      myReward,
      creatorName: task.creatorDisplayName?.trim() || null,
      isOwnTask: Boolean(
        task.creatorUserId?.trim() &&
          currentActorUserId.value &&
          task.creatorUserId.trim() === currentActorUserId.value
      ),
      targetLatLng
    }
  })
})

const filteredTasks = computed(() => {
  if (filterMode.value === 'active') {
    return enrichedTasks.value.filter((row) => !row.isFinished)
  }
  if (filterMode.value === 'done') {
    return enrichedTasks.value.filter((row) => row.isFinished)
  }
  return enrichedTasks.value
})

const selectedMapRow = computed<EnrichedTaskRow | null>(() => {
  if (!selectedMapTaskId.value) return null
  return filteredTasks.value.find((r) => r.task.id === selectedMapTaskId.value) ?? null
})

const activeCount = computed(() => enrichedTasks.value.filter((r) => !r.isFinished).length)
const doneCount = computed(() => enrichedTasks.value.filter((r) => r.isFinished).length)

const filterOptions = computed<SegmentedOption[]>(() => [
  { value: 'all', label: t('全部', 'All'), badge: enrichedTasks.value.length || null },
  { value: 'active', label: t('进行中', 'Active'), badge: activeCount.value || null },
  { value: 'done', label: t('已完成', 'Done'), badge: doneCount.value || null }
])

function getTaskPinStyle(row: EnrichedTaskRow): { bgColor: string; ringColor: string } {
  if (row.isRejected) {
    return { bgColor: '#e11d48', ringColor: 'rgba(225, 29, 72, 0.28)' }
  }
  if (row.isPendingConfirm) {
    return { bgColor: '#d97706', ringColor: 'rgba(217, 119, 6, 0.28)' }
  }
  if (row.isFinished || row.isApproved) {
    return { bgColor: '#059669', ringColor: 'rgba(5, 150, 105, 0.28)' }
  }
  if (row.isPendingReview) {
    return { bgColor: '#0284c7', ringColor: 'rgba(2, 132, 199, 0.28)' }
  }
  return { bgColor: '#2563eb', ringColor: 'rgba(37, 99, 235, 0.28)' }
}

function destroyMyMap(): void {
  if (myMap) {
    myMap.remove()
    myMap = null
    myTileLayer = null
    myTileMapId = ''
    myLayer = null
    lastFittedIdsKey = ''
  }
}

function syncMyMapTiles(): void {
  if (!myMap) return
  const preset = BASE_MAP_PRESETS.find((p) => p.id === store.baseMap) ?? BASE_MAP_PRESETS[0]
  if (myTileLayer && myTileMapId === preset.id) return
  if (myTileLayer) {
    myMap.removeLayer(myTileLayer)
  }
  myTileLayer = L.tileLayer(preset.tileUrl, {
    subdomains: preset.subdomains || 'abc',
    maxZoom: preset.maxZoom,
    attribution: preset.attribution
  }).addTo(myMap)
  myTileMapId = preset.id
}

function renderMyTasksMap(forceFit = false): void {
  if (viewMode.value !== 'map' || !mapEl.value || !props.worker) return
  const preset = BASE_MAP_PRESETS.find((p) => p.id === store.baseMap) ?? BASE_MAP_PRESETS[0]

  if (!myMap) {
    const fallbackGeo =
      isValidLatLng(props.currentLatLng?.lat, props.currentLatLng?.lng)
        ? { lat: props.currentLatLng!.lat, lng: props.currentLatLng!.lng }
        : isValidLatLng(props.worker.latitude, props.worker.longitude)
          ? { lat: props.worker.latitude as number, lng: props.worker.longitude as number }
          : campusCoordsToGps(props.worker.x, props.worker.y, props.campus)
    const center = wgs84ToDisplay(fallbackGeo.lat, fallbackGeo.lng, preset.usesGcj02)
    myMap = L.map(mapEl.value, { center, zoom: 15, zoomControl: true })
    myLayer = L.layerGroup().addTo(myMap)
    myMap.on('click', () => {
      selectedMapTaskId.value = null
    })
  }

  syncMyMapTiles()
  if (!myLayer) return
  myLayer.clearLayers()

  const bounds: L.LatLngExpression[] = []
  const wLat = props.currentLatLng?.lat ?? props.worker.latitude
  const wLng = props.currentLatLng?.lng ?? props.worker.longitude
  const workerGeo = isValidLatLng(wLat, wLng)
    ? { lat: wLat as number, lng: wLng as number }
    : campusCoordsToGps(props.worker.x, props.worker.y, props.campus)
  const workerDisplay = wgs84ToDisplay(workerGeo.lat, workerGeo.lng, preset.usesGcj02)
  bounds.push(workerDisplay)
  L.circleMarker(workerDisplay, {
    radius: 8,
    color: '#ffffff',
    weight: 2.5,
    fillColor: '#10b981',
    fillOpacity: 1
  })
    .bindTooltip(t('我的位置', 'My Location'), { direction: 'top' })
    .addTo(myLayer)

  for (const row of filteredTasks.value) {
    const pos = wgs84ToDisplay(row.targetLatLng.lat, row.targetLatLng.lng, preset.usesGcj02)
    bounds.push(pos)
    const isSelected = selectedMapTaskId.value === row.task.id
    const pinStyle = getTaskPinStyle(row)

    if (isSelected) {
      L.circle(pos, {
        radius: Math.max(25, row.task.geofenceMeters || 120),
        color: pinStyle.bgColor,
        weight: 1.5,
        fillColor: pinStyle.bgColor,
        fillOpacity: 0.12,
        interactive: false
      }).addTo(myLayer)
    }

    const icon = L.divIcon({
      className: 'crowdos-map-pin-icon',
      html: buildTaskMapPinHtml(row.task.rewardPool, {
        bgColor: pinStyle.bgColor,
        ringColor: pinStyle.ringColor,
        selected: isSelected
      }),
      iconSize: [58, 34],
      iconAnchor: [29, 34]
    })

    const marker = L.marker(pos, {
      icon,
      zIndexOffset: isSelected ? 1000 : 100
    })
    marker.on('click', (e: L.LeafletMouseEvent) => {
      L.DomEvent.stopPropagation(e)
      selectedMapTaskId.value = row.task.id
      myMap?.panTo(pos, { animate: true, duration: 0.28 })
    })
    marker.addTo(myLayer)
  }

  const idsKey = filteredTasks.value.map((r) => r.task.id).join(',')
  if (forceFit || idsKey !== lastFittedIdsKey) {
    lastFittedIdsKey = idsKey
    if (bounds.length >= 2) {
      myMap.fitBounds(L.latLngBounds(bounds).pad(0.22), { maxZoom: 16 })
    } else if (bounds.length === 1) {
      myMap.setView(bounds[0], 15)
    }
  }
}

watch(viewMode, async (mode) => {
  if (mode === 'map') {
    await nextTick()
    renderMyTasksMap(true)
    window.setTimeout(() => myMap?.invalidateSize(), 60)
  } else {
    selectedMapTaskId.value = null
    destroyMyMap()
  }
})

watch(
  () => [
    filteredTasks.value,
    props.currentLatLng,
    props.worker?.x,
    props.worker?.y,
    selectedMapTaskId.value,
    store.baseMap,
    locale.value
  ],
  () => {
    if (viewMode.value === 'map') {
      renderMyTasksMap(false)
    }
  }
)

watch(
  () => props.worker?.id,
  (id) => {
    if (!id) {
      selectedMapTaskId.value = null
      destroyMyMap()
    }
  }
)

interface ClaimedBundleStopModel {
  order: number
  taskId: string
  title: string
  rewardPool: number
  distanceFromPrevMeters: number
  done: boolean
  rejected: boolean
  statusLabel: string
  taskRow: EnrichedTaskRow | null
  navTarget: ExternalNavTarget | null
}

interface ClaimedBundleRouteModel {
  bundle: TaskBundleRecord
  stops: ClaimedBundleStopModel[]
  doneCount: number
  nextStop: ClaimedBundleStopModel | null
}

const myClaimedBundleRoutes = computed<ClaimedBundleRouteModel[]>(() => {
  if (!props.worker) return []
  const wid = props.worker.id
  const rowMap = new Map<string, EnrichedTaskRow>()
  for (const row of enrichedTasks.value) {
    rowMap.set(row.task.id, row)
  }

  return (props.bundles ?? [])
    .filter((bundle) => {
      if (bundle.claimedByParticipantId === wid) return true
      const st = String(bundle.status || '').toUpperCase()
      return (st === 'CLAIMED' || st === 'COMPLETED') && (bundle.taskIds ?? []).some((id) => rowMap.has(id))
    })
    .map((bundle) => {
      const rawStops: BundleStopView[] =
        bundle.orderedStops && bundle.orderedStops.length > 0
          ? [...bundle.orderedStops].sort((a, b) => a.order - b.order)
          : (bundle.taskIds ?? []).map((tid, idx) => {
              const r = rowMap.get(tid)
              return {
                order: idx + 1,
                taskId: tid,
                title: r?.task.title ?? tid,
                latitude: r?.task.latitude ?? null,
                longitude: r?.task.longitude ?? null,
                rewardPool: r?.task.rewardPool ?? 0,
                distanceFromPrevMeters: 0,
                status: r?.task.status ?? 'IN_PROGRESS'
              }
            })

      const stops: ClaimedBundleStopModel[] = rawStops.map((stop, idx) => {
        const taskRow = rowMap.get(stop.taskId) ?? null
        const stopStatus = String(stop.status || '').toUpperCase()
        const done = taskRow
          ? taskRow.isFinished || taskRow.isApproved || taskRow.isPendingReview
          : stopStatus === 'COMPLETED' || stopStatus === 'CLOSED'
        const rejected = Boolean(taskRow?.isRejected)
        let statusLabel = '待采集'
        if (taskRow?.isFinished || stopStatus === 'COMPLETED' || stopStatus === 'CLOSED') {
          statusLabel = '已完成'
        } else if (taskRow?.isApproved) {
          statusLabel = '已通过'
        } else if (taskRow?.isPendingReview) {
          statusLabel = '待审核'
        } else if (rejected) {
          statusLabel = '待重拍'
        } else if (taskRow?.isPendingConfirm) {
          statusLabel = '待确认'
        }

        let navTarget: ExternalNavTarget | null = null
        if (taskRow) {
          navTarget = {
            title: taskRow.task.title,
            lat: taskRow.targetLatLng.lat,
            lng: taskRow.targetLatLng.lng,
            distanceText: taskRow.distanceText
          }
        } else if (isValidLatLng(stop.latitude, stop.longitude)) {
          navTarget = {
            title: stop.title || stop.taskId,
            lat: stop.latitude as number,
            lng: stop.longitude as number
          }
        }

        return {
          order: stop.order || idx + 1,
          taskId: stop.taskId,
          title: taskRow?.task.title || stop.title || stop.taskId,
          rewardPool: taskRow?.task.rewardPool ?? stop.rewardPool ?? 0,
          distanceFromPrevMeters: stop.distanceFromPrevMeters ?? 0,
          done,
          rejected,
          statusLabel,
          taskRow,
          navTarget
        }
      })

      const completedStops = stops.filter((s) => s.done).length
      const nextStop = stops.find((s) => !s.done) ?? null
      return { bundle, stops, doneCount: completedStops, nextStop }
    })
    .filter((r) => r.stops.length > 0)
})

function handleJumpToBundleStopSubmit(stop: ClaimedBundleStopModel): void {
  if (stop.taskRow) {
    emit('open-submit', {
      task: stop.taskRow.task,
      rejectedReason: stop.taskRow.isRejected
        ? stop.taskRow.latestSub?.reviewReason || '上次提交未通过审核'
        : null
    })
    return
  }
  const foundTask = props.tasks.find((t) => t.id === stop.taskId)
  if (foundTask) {
    emit('open-submit', { task: foundTask, rejectedReason: null })
    return
  }
  message.info('正在同步顺路站点任务数据，请稍候...')
  emit('refresh')
}

async function handleAccept(task: LiveTaskView): Promise<void> {
  if (!props.worker) return
  respondingTaskId.value = task.id
  try {
    await crowdosApi.respondToAssignment(task.id, {
      participantId: props.worker.id,
      action: 'ACCEPT'
    })
    message.success(`已确认接单「${task.title}」，现在可以前往拍照采集`)
    emit('responded')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '确认接单失败')
  } finally {
    respondingTaskId.value = null
  }
}

function openDeclineModal(task: LiveTaskView): void {
  declineTargetTask.value = task
  declineReason.value = ''
  declineModalVisible.value = true
}

async function confirmDecline(): Promise<void> {
  if (!props.worker || !declineTargetTask.value) return
  const task = declineTargetTask.value
  respondingTaskId.value = task.id
  try {
    await crowdosApi.respondToAssignment(task.id, {
      participantId: props.worker.id,
      action: 'DECLINE',
      reason: declineReason.value.trim() || undefined
    })
    declineModalVisible.value = false
    message.info(`已婉拒派单「${task.title}」，任务已释放回待派池`)
    emit('responded')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '婉拒派单失败')
  } finally {
    respondingTaskId.value = null
  }
}

function toggleAppealForm(taskId: string): void {
  if (expandedAppealTaskId.value === taskId) {
    expandedAppealTaskId.value = null
    appealReasonDraft.value = ''
  } else {
    expandedAppealTaskId.value = taskId
    appealReasonDraft.value = ''
  }
}

async function handleSubmitAppeal(row: EnrichedTaskRow): Promise<void> {
  if (!props.worker || !row.latestSub?.submissionId) {
    message.warning('当前提交缺少 submissionId，暂时无法发起申诉')
    return
  }
  const reason = appealReasonDraft.value.trim()
  if (!reason) {
    message.warning('请填写申诉理由后再提交')
    return
  }
  submittingAppealTaskId.value = row.task.id
  try {
    await crowdosApi.submitAppeal(row.task.id, row.latestSub.submissionId, {
      participantId: props.worker.id,
      reason
    })
    expandedAppealTaskId.value = null
    appealReasonDraft.value = ''
    message.success('申诉已提交，管理员将在审核工作台尽快复核裁决')
    emit('responded')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '发起申诉失败')
  } finally {
    submittingAppealTaskId.value = null
  }
}
</script>

<template>
  <div class="space-y-4">
    <!-- Top List/Map & Refresh Toolbar -->
    <div class="space-y-2.5">
      <div class="flex items-center justify-between gap-2">
        <GlidingSegmented
          :model-value="viewMode"
          :options="viewModeOptions"
          size="sm"
          :aria-label="t('我的任务视图切换', 'My Tasks View Mode')"
          @update:model-value="(v) => (viewMode = v as 'list' | 'map')"
        />

        <NButton size="small" secondary :loading="loading" :disabled="!worker" @click="emit('refresh')">
          <template #icon>
            <RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" />
          </template>
          {{ t('刷新', 'Refresh') }}
        </NButton>
      </div>

      <div class="flex items-center justify-between gap-2">
        <GlidingSegmented
          :model-value="filterMode"
          :options="filterOptions"
          size="sm"
          :aria-label="t('我的任务筛选', 'My Tasks Filter')"
          @update:model-value="(v) => (filterMode = v as 'all' | 'active' | 'done')"
        />
      </div>
    </div>

    <!-- Claimed Spatial Route Bundle Progress Stepper Card -->
    <div v-if="worker && myClaimedBundleRoutes.length > 0" class="space-y-3">
      <div
        v-for="route in myClaimedBundleRoutes"
        :key="route.bundle.bundleId"
        class="crowdos-surface-card p-4 space-y-3 border-blue-500/30"
      >
        <div class="flex items-start justify-between gap-2">
          <div class="min-w-0">
            <div class="flex items-center gap-1.5 flex-wrap">
              <Route class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
              <span class="text-sm font-semibold text-[var(--crowdos-text)]">顺路巡检路线</span>
              <NTag
                size="tiny"
                round
                :type="route.doneCount >= route.stops.length ? 'success' : 'info'"
                :bordered="false"
              >
                {{ route.doneCount }}/{{ route.stops.length }} 站
              </NTag>
            </div>
            <div class="text-xs text-[var(--crowdos-text-muted)] mt-0.5 truncate">
              {{ route.bundle.name }} · 预计 {{ formatMeters(route.bundle.estimatedRouteMeters) }}
            </div>
          </div>

          <div class="text-lg font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 shrink-0">
            ¥{{ Number(route.bundle.totalReward || 0).toFixed(0) }}
          </div>
        </div>

        <!-- Stop Stepper Pills -->
        <div class="flex flex-wrap items-center gap-1.5">
          <template v-for="(stop, idx) in route.stops" :key="`${route.bundle.bundleId}-${stop.taskId}`">
            <button
              type="button"
              class="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl text-left border cursor-pointer transition-all"
              :class="
                stop.done
                  ? 'bg-emerald-500/10 border-emerald-500/35 text-emerald-700 dark:text-emerald-300'
                  : stop.rejected
                    ? 'bg-rose-500/10 border-rose-500/40 text-rose-700 dark:text-rose-300'
                    : route.nextStop?.taskId === stop.taskId
                      ? 'bg-[var(--crowdos-accent-soft)] border-blue-500/50 text-[var(--crowdos-text)]'
                      : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]'
              "
              @click="!stop.done && handleJumpToBundleStopSubmit(stop)"
            >
              <span
                class="w-5 h-5 rounded-full text-[10px] font-bold inline-flex items-center justify-center shrink-0"
                :class="
                  stop.done
                    ? 'bg-emerald-500 text-white'
                    : stop.rejected
                      ? 'bg-rose-500 text-white'
                      : route.nextStop?.taskId === stop.taskId
                        ? 'bg-blue-600 text-white'
                        : 'bg-slate-300/80 dark:bg-slate-700 text-[var(--crowdos-text-muted)]'
                "
              >
                <Check v-if="stop.done" class="w-3 h-3" :stroke-width="2.5" />
                <template v-else-if="stop.rejected">!</template>
                <template v-else>{{ stop.order }}</template>
              </span>
              <div class="min-w-0">
                <div class="text-[11px] font-semibold max-w-[115px] truncate">
                  {{ stop.title }}
                </div>
                <div class="text-[10px] opacity-80 leading-tight">{{ stop.statusLabel }}</div>
              </div>
            </button>
            <ArrowRight
              v-if="idx < route.stops.length - 1"
              class="w-3 h-3 text-[var(--crowdos-text-muted)] shrink-0"
              :stroke-width="2"
            />
          </template>
        </div>

        <!-- Next Stop 1-Tap Action Strip -->
        <div
          v-if="route.nextStop"
          class="rounded-xl p-3 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] flex flex-wrap items-center justify-between gap-2"
        >
          <div class="min-w-0 flex-1">
            <div class="text-xs font-semibold text-[var(--crowdos-text)] truncate">
              下一站 · 第 {{ route.nextStop.order }} 站：{{ route.nextStop.title }}
            </div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
              {{ route.nextStop.taskId }}
              <span v-if="route.nextStop.distanceFromPrevMeters > 0">
                · 距上一站 {{ formatMeters(route.nextStop.distanceFromPrevMeters) }}
              </span>
            </div>
          </div>
          <div class="flex items-center gap-1.5 shrink-0">
            <NButton
              v-if="route.nextStop.navTarget"
              size="tiny"
              secondary
              @click="openNavSheet(route.nextStop.navTarget)"
            >
              <template #icon>
                <Navigation class="w-3 h-3" :stroke-width="1.85" />
              </template>
              {{ t('导航', 'Nav') }}
            </NButton>
            <NButton
              size="tiny"
              type="primary"
              @click="handleJumpToBundleStopSubmit(route.nextStop)"
            >
              <template #icon>
                <Camera class="w-3 h-3" :stroke-width="1.85" />
              </template>
              {{ t('去提交本站', 'Submit Stop') }}
            </NButton>
          </div>
        </div>

        <div
          v-else
          class="rounded-xl px-3 py-2 bg-emerald-500/10 border border-emerald-500/30 text-xs font-medium text-emerald-700 dark:text-emerald-300 flex items-center gap-1.5"
        >
          <CheckCircle2 class="w-4 h-4 shrink-0" :stroke-width="1.85" />
          <span>本顺路任务包全部 {{ route.stops.length }} 站已完成采集</span>
        </div>
      </div>
    </div>

    <!-- Not Registered Notice -->
    <div v-if="!worker" class="crowdos-surface-card p-6">
      <NEmpty
        :description="
          t(
            '请先在上方填写昵称并点击「确认上线」，上线后即可接收派单与抢单',
            'Enter your nickname above and tap Go Online to receive or claim tasks'
          )
        "
      />
    </div>

    <!-- Interactive Premise / Meituan-Style Map Task Picker -->
    <div
      v-else-if="viewMode === 'map'"
      class="relative w-full h-[460px] rounded-2xl overflow-hidden border border-[var(--crowdos-border)] shadow-sm"
    >
      <div ref="mapEl" class="w-full h-full z-0" />

      <!-- Top-Right Pin Counter Pill -->
      <div
        class="absolute top-3 right-3 z-[850] pointer-events-none px-2.5 py-1 rounded-full crowdos-glass text-[11px] font-semibold text-[var(--crowdos-text)] crowdos-mono"
      >
        {{ isEn ? `${filteredTasks.length} tasks` : `${filteredTasks.length} 个任务` }}
      </div>

      <!-- Bottom Floating Task Action Card -->
      <Transition name="crowdos-sheet-up">
        <div
          v-if="selectedMapRow"
          class="absolute left-3 right-3 bottom-3 z-[900] rounded-2xl p-3.5 crowdos-glass border border-[var(--crowdos-border-strong)] shadow-xl space-y-3"
          @click.stop
          @pointerdown.stop
          @touchstart.stop
        >
          <!-- Header: Badges + Reward + Dismiss -->
          <div class="flex items-start justify-between gap-2">
            <div class="flex flex-wrap items-center gap-1.5 min-w-0">
              <NTag size="small" round :type="selectedMapRow.statusBadge.type">
                {{ selectedMapRow.statusBadge.label }}
              </NTag>
              <NTag
                size="tiny"
                round
                :type="selectedMapRow.verificationBadge.type"
                :bordered="false"
              >
                {{ selectedMapRow.verificationBadge.label }}
              </NTag>
              <span
                v-if="selectedMapRow.distanceText"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold crowdos-mono"
                :class="
                  selectedMapRow.outOfRadius
                    ? 'bg-amber-500/12 text-amber-700 dark:text-amber-300'
                    : 'bg-blue-500/12 text-blue-600 dark:text-blue-400'
                "
              >
                <MapPin class="w-3 h-3 shrink-0" :stroke-width="1.85" />
                {{ selectedMapRow.distanceText }}
              </span>
              <span
                v-if="selectedMapRow.isOwnTask"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-amber-500/15 text-amber-700 dark:text-amber-300"
              >
                <UserCheck class="w-3 h-3 shrink-0" :stroke-width="1.85" />
                {{ t('我发布的任务', 'Published by Me') }}
              </span>
              <span
                v-else-if="selectedMapRow.creatorName"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
              >
                <User class="w-3 h-3 shrink-0" :stroke-width="1.8" />
                {{ isEn ? `By ${selectedMapRow.creatorName}` : `由 ${selectedMapRow.creatorName} 发布` }}
              </span>
            </div>

            <div class="flex items-center gap-1.5 shrink-0">
              <span class="text-lg font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 leading-none">
                ¥{{ selectedMapRow.task.rewardPool }}
              </span>
              <button
                type="button"
                :aria-label="t('关闭浮层', 'Close card')"
                class="w-7 h-7 rounded-xl inline-flex items-center justify-center border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] cursor-pointer transition-colors"
                @click="selectedMapTaskId = null"
              >
                <X class="w-3.5 h-3.5" :stroke-width="2" />
              </button>
            </div>
          </div>

          <!-- Title & Bilingual Skills -->
          <div class="space-y-1.5">
            <div class="text-[15px] font-semibold text-[var(--crowdos-text)] leading-snug line-clamp-2">
              {{ selectedMapRow.task.title }}
            </div>
            <div v-if="selectedMapRow.task.requiredSkills?.length" class="flex flex-wrap gap-1.5">
              <span
                v-for="sk in selectedMapRow.task.requiredSkills.slice(0, 4)"
                :key="sk"
                class="px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]"
              >
                {{ formatSkillLabel(sk, locale) }}
              </span>
              <span
                v-if="selectedMapRow.task.requiredSkills.length > 4"
                class="px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] crowdos-mono"
              >
                +{{ selectedMapRow.task.requiredSkills.length - 4 }}
              </span>
            </div>
          </div>

          <!-- 1-Tap Action Buttons -->
          <div class="grid grid-cols-2 gap-2">
            <NButton size="medium" secondary class="w-full font-medium" @click="openRowNav(selectedMapRow)">
              <template #icon>
                <Navigation class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ t('去导航', 'Navigate') }}
            </NButton>

            <NButton
              v-if="selectedMapRow.isPendingConfirm"
              type="primary"
              size="medium"
              class="w-full font-semibold"
              :loading="respondingTaskId === selectedMapRow.task.id"
              @click="handleAccept(selectedMapRow.task)"
            >
              <template #icon>
                <CheckCircle2 class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ t('确认接单', 'Accept') }}
            </NButton>

            <NButton
              v-else-if="selectedMapRow.isRejected"
              type="error"
              size="medium"
              class="w-full font-semibold"
              @click="
                emit('open-submit', {
                  task: selectedMapRow.task,
                  rejectedReason: selectedMapRow.latestSub?.reviewReason || '上次提交未通过审核'
                })
              "
            >
              <template #icon>
                <Camera class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ t('去重拍上报', 'Retake') }}
            </NButton>

            <NButton
              v-else-if="selectedMapRow.isFinished"
              type="success"
              secondary
              size="medium"
              class="w-full font-semibold"
              disabled
            >
              <template #icon>
                <CheckCircle2 class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ selectedMapRow.statusBadge.label }}
            </NButton>

            <NButton
              v-else
              type="primary"
              size="medium"
              class="w-full font-semibold"
              @click="emit('open-submit', { task: selectedMapRow.task, rejectedReason: null })"
            >
              <template #icon>
                <Camera class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ t('去拍照上报', 'Capture') }}
            </NButton>
          </div>
        </div>
      </Transition>

      <!-- Idle Bottom Floating Hint Pill -->
      <div
        v-if="!selectedMapRow"
        class="absolute left-3 right-3 bottom-3 z-[850] pointer-events-none flex justify-center"
      >
        <div
          class="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full crowdos-glass text-xs font-medium text-[var(--crowdos-text-muted)] shadow-md"
        >
          <Compass class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
          <span>
            {{
              filteredTasks.length > 0
                ? t('点击地图上的任务标点查看详情并操作', 'Tap any task pin to inspect & act')
                : t('当前筛选下暂无任务点位', 'No tasks in current filter')
            }}
          </span>
        </div>
      </div>
    </div>

    <!-- Empty Assigned Tasks -->
    <div v-else-if="filteredTasks.length === 0" class="crowdos-surface-card p-7">
      <NEmpty
        :description="
          filterMode === 'all'
            ? t('当前暂无进行中任务，可前往公开大厅主动抢单', 'No assigned tasks yet. Claim tasks from Open Hall.')
            : t('当前筛选分类下暂无任务', 'No tasks match this filter')
        "
      >
        <template v-if="filterMode === 'all'" #extra>
          <NButton type="primary" size="medium" @click="emit('go-open-hall')">
            <template #icon>
              <Compass class="w-4 h-4" :stroke-width="1.85" />
            </template>
            {{ t('去公开大厅抢单', 'Browse Open Hall') }}
          </NButton>
        </template>
      </NEmpty>
    </div>

    <!-- Task Cards (NCard preserved for .n-card E2E selector contract) -->
    <div v-else class="space-y-3.5">
      <NCard
        v-for="row in filteredTasks"
        :key="row.task.id"
        size="small"
        class="rounded-2xl transition-all shadow-sm"
        :class="
          highlightedTaskId === row.task.id
            ? 'ring-2 ring-blue-500 border-blue-500'
            : row.isRejected
              ? 'border-rose-500/60'
              : row.isPendingConfirm
                ? 'border-amber-500/50'
                : ''
        "
      >
        <div class="space-y-3.5">
          <!-- Top Status Row + Emerald Payout -->
          <div class="flex items-start justify-between gap-3">
            <div class="flex flex-wrap items-center gap-1.5 min-w-0">
              <NTag size="small" round :type="row.statusBadge.type">
                {{ row.statusBadge.label }}
              </NTag>
              <NTag size="tiny" round :type="row.verificationBadge.type" :bordered="false">
                {{ row.verificationBadge.label }}
              </NTag>
              <span
                v-if="row.slaBadge"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium crowdos-mono"
                :class="
                  row.slaBadge.type === 'error'
                    ? 'bg-rose-500/12 text-rose-600 dark:text-rose-400'
                    : row.slaBadge.type === 'warning'
                      ? 'bg-amber-500/12 text-amber-700 dark:text-amber-300'
                      : 'bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]'
                "
              >
                <Clock class="w-3 h-3 shrink-0" :stroke-width="1.8" />
                {{ row.slaBadge.label }}
              </span>
              <span
                v-if="row.isOwnTask"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-amber-500/15 text-amber-700 dark:text-amber-300"
              >
                <UserCheck class="w-3 h-3 shrink-0" :stroke-width="1.85" />
                {{ t('我发布的任务', 'Published by Me') }}
              </span>
              <span
                v-if="row.creatorName"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
              >
                <User class="w-3 h-3 shrink-0" :stroke-width="1.8" />
                {{ isEn ? `By ${row.creatorName}` : `由 ${row.creatorName} 发布` }}
              </span>
            </div>

            <div class="shrink-0 text-right">
              <div
                class="text-xl leading-none font-bold crowdos-mono text-emerald-600 dark:text-emerald-400"
              >
                ¥{{ row.task.rewardPool }}
              </div>
            </div>
          </div>

          <!-- Title & Description -->
          <div class="space-y-1">
            <div class="font-semibold text-[15px] text-[var(--crowdos-text)] leading-snug break-words">
              {{ row.task.title }}
            </div>
            <div class="text-xs text-[var(--crowdos-text-muted)] leading-relaxed break-words">
              <span class="crowdos-mono">{{ row.task.id }}</span>
              <span v-if="row.task.description"> · {{ row.task.description }}</span>
            </div>
          </div>

          <!-- Optional Rich Metadata Chips -->
          <div
            v-if="
              row.task.requireSecondReview ||
              row.annotationCount > 0 ||
              row.minTierBadge ||
              row.goldEvaluated ||
              row.groupBadge ||
              row.reusedFromId ||
              row.task.bundleId ||
              (row.task.reassignCount && row.task.reassignCount > 0)
            "
            class="flex flex-wrap items-center gap-1.5"
          >
            <span
              v-if="row.task.requireSecondReview"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-blue-500/10 text-blue-600 dark:text-blue-400"
            >
              <ShieldCheck class="w-3 h-3" :stroke-width="1.8" />
              双级复核
            </span>
            <span
              v-if="row.annotationCount > 0"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-blue-500/10 text-blue-600 dark:text-blue-400"
            >
              <Target class="w-3 h-3" :stroke-width="1.8" />
              {{ row.annotationCount }} 个标注框
            </span>
            <span
              v-if="row.minTierBadge"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-amber-500/12 text-amber-700 dark:text-amber-300"
            >
              <Award class="w-3 h-3" :stroke-width="1.8" />
              {{ row.minTierBadge.label }}
            </span>
            <span
              v-if="row.goldEvaluated"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium"
              :class="
                row.goldPassed
                  ? 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-300'
                  : 'bg-rose-500/12 text-rose-600 dark:text-rose-400'
              "
            >
              <CheckCircle2 v-if="row.goldPassed" class="w-3 h-3" :stroke-width="1.8" />
              <XCircle v-else class="w-3 h-3" :stroke-width="1.8" />
              {{ row.goldPassed ? `暗桩通过 ${row.goldScore}分` : `暗桩未过 ${row.goldScore}分` }}
            </span>
            <NTag v-if="row.groupBadge" size="tiny" round :type="row.groupBadge.type" :bordered="false">
              {{ row.groupBadge.label }}
            </NTag>
            <span
              v-if="row.reusedFromId"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-emerald-500/10 text-emerald-700 dark:text-emerald-300"
            >
              <Recycle class="w-3 h-3" :stroke-width="1.8" />
              复用数据
            </span>
            <span
              v-if="row.task.bundleId"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-amber-500/10 text-amber-700 dark:text-amber-300"
            >
              <Package class="w-3 h-3" :stroke-width="1.8" />
              顺路包
            </span>
            <span
              v-if="row.task.reassignCount && row.task.reassignCount > 0"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
            >
              <RotateCw class="w-3 h-3" :stroke-width="1.8" />
              重派 ×{{ row.task.reassignCount }}
            </span>
          </div>

          <!-- Location, Distance & Navigation Strip -->
          <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
            <div class="flex flex-wrap items-center gap-2">
              <span
                v-if="row.distanceText"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold crowdos-mono"
                :class="
                  row.outOfRadius
                    ? 'bg-amber-500/12 text-amber-700 dark:text-amber-300'
                    : 'bg-blue-500/10 text-blue-600 dark:text-blue-400'
                "
              >
                <MapPin class="w-3 h-3 shrink-0" :stroke-width="1.85" />
                {{ row.distanceText }}
              </span>
              <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                已交 {{ row.task.submissionCount }}/{{ row.task.minSubmissions }}
              </span>
            </div>

            <div class="flex items-center gap-1.5 shrink-0">
              <NButton
                v-if="row.task.referenceImageUrl || row.task.referenceMediaId"
                size="tiny"
                secondary
                type="info"
                @click="
                  emit('preview-media', {
                    url: safeMediaUrl(row.task.referenceImageUrl, row.task.referenceMediaId),
                    caption: `拍摄示范样张 · ${row.task.title}`,
                    taskId: row.task.id
                  })
                "
              >
                <template #icon>
                  <Eye class="w-3 h-3" :stroke-width="1.85" />
                </template>
                {{ t('看样张', 'Sample') }}
              </NButton>
              <NButton size="tiny" secondary @click="openRowNav(row)">
                <template #icon>
                  <Navigation class="w-3 h-3" :stroke-width="1.85" />
                </template>
                {{ t('导航', 'Nav') }}
              </NButton>
            </div>
          </div>

          <!-- Required Skills -->
          <div v-if="row.task.requiredSkills?.length" class="flex flex-wrap gap-1.5">
            <span
              v-for="sk in row.task.requiredSkills"
              :key="sk"
              class="px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
            >
              {{ formatSkillLabel(sk, locale) }}
            </span>
          </div>

          <!-- CASE 1: Pending Confirm Accept / Decline -->
          <div
            v-if="row.isPendingConfirm"
            class="rounded-2xl p-3.5 bg-amber-500/10 border border-amber-500/35 space-y-3"
          >
            <div class="flex items-center gap-1.5 text-xs font-semibold text-amber-800 dark:text-amber-200">
              <AlertTriangle class="w-4 h-4 shrink-0 text-amber-500" :stroke-width="1.85" />
              <span>收到新派单，请确认是否接受此采集任务</span>
            </div>
            <div class="grid grid-cols-2 gap-2">
              <NButton
                type="primary"
                size="medium"
                class="w-full font-semibold"
                :loading="respondingTaskId === row.task.id"
                @click="handleAccept(row.task)"
              >
                <template #icon>
                  <CheckCircle2 class="w-4 h-4" :stroke-width="1.85" />
                </template>
                {{ t('确认接单', 'Accept Task') }}
              </NButton>
              <NButton
                secondary
                size="medium"
                class="w-full"
                :disabled="respondingTaskId === row.task.id"
                @click="openDeclineModal(row.task)"
              >
                <template #icon>
                  <XCircle class="w-4 h-4" :stroke-width="1.85" />
                </template>
                {{ t('婉拒派单', 'Decline') }}
              </NButton>
            </div>
          </div>

          <!-- CASE 2: Rejected Submission Alert + One-Tap Appeal -->
          <div
            v-else-if="row.isRejected"
            class="rounded-2xl p-3.5 bg-rose-500/10 border border-rose-500/45 space-y-3"
          >
            <div class="flex items-start gap-2.5 text-rose-700 dark:text-rose-200">
              <XCircle class="w-4 h-4 shrink-0 mt-0.5 text-rose-500" :stroke-width="1.85" />
              <div class="min-w-0 flex-1 space-y-1">
                <div class="text-xs font-bold">上次提交已被驳回</div>
                <div class="text-xs break-words leading-relaxed">
                  <strong>原因：</strong>
                  {{ row.latestSub?.reviewReason || '现场核验未通过，请按任务要求重新拍摄提交' }}
                </div>
                <div
                  v-if="row.latestSub?.distanceWarning"
                  class="flex items-center gap-1 text-[11px] text-rose-600 dark:text-rose-300"
                >
                  <AlertTriangle class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
                  <span>异地上报提醒：上次提交距任务点偏远，请靠近现场后重采</span>
                </div>
                <div v-if="row.latestSub?.reviewedAt" class="text-[10px] opacity-80 crowdos-mono">
                  审核时间 {{ formatTimeShort(row.latestSub.reviewedAt) }}
                </div>
              </div>
            </div>

            <!-- Appeal Pending Status -->
            <div
              v-if="row.appealStatus === 'PENDING'"
              class="rounded-xl p-2.5 bg-amber-500/12 border border-amber-500/35 space-y-1 text-xs"
            >
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <NTag size="small" round type="warning" :bordered="false">申诉审理中</NTag>
                <span v-if="row.latestSub?.appealedAt" class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">
                  {{ formatTimeShort(row.latestSub.appealedAt) }}
                </span>
              </div>
              <div v-if="row.latestSub?.appealReason" class="text-amber-900 dark:text-amber-100 break-words">
                申诉理由：{{ row.latestSub.appealReason }}
              </div>
            </div>

            <!-- Appeal Denied Status -->
            <div
              v-else-if="row.appealStatus === 'DENIED'"
              class="rounded-xl p-2.5 bg-rose-500/12 border border-rose-500/35 space-y-1 text-xs"
            >
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <NTag size="small" round type="error" :bordered="false">申诉未通过</NTag>
                <span
                  v-if="row.latestSub?.appealResolvedAt"
                  class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono"
                >
                  {{ formatTimeShort(row.latestSub.appealResolvedAt) }}
                </span>
              </div>
              <div class="text-rose-800 dark:text-rose-200 break-words">
                裁决说明：{{
                  row.latestSub?.appealResolutionNote || '管理员复核后维持原驳回决定，请重新拍摄提交'
                }}
              </div>
            </div>

            <!-- Actions: Resubmit & One-Tap Appeal -->
            <div class="grid gap-2" :class="row.canAppeal ? 'grid-cols-2' : 'grid-cols-1'">
              <NButton
                type="error"
                size="medium"
                class="w-full font-semibold"
                @click="
                  emit('open-submit', {
                    task: row.task,
                    rejectedReason: row.latestSub?.reviewReason || '上次提交未通过审核'
                  })
                "
              >
                <template #icon>
                  <Camera class="w-4 h-4" :stroke-width="1.85" />
                </template>
                重新拍摄提交
              </NButton>
              <NButton
                v-if="row.canAppeal"
                type="warning"
                secondary
                size="medium"
                class="w-full font-medium"
                @click="toggleAppealForm(row.task.id)"
              >
                <template #icon>
                  <Scale class="w-4 h-4" :stroke-width="1.85" />
                </template>
                {{ expandedAppealTaskId === row.task.id ? '收起申诉' : '发起申诉' }}
              </NButton>
            </div>

            <!-- Inline Appeal Form -->
            <div
              v-if="row.canAppeal && expandedAppealTaskId === row.task.id"
              class="rounded-xl p-3 bg-[var(--crowdos-surface)] border border-amber-500/45 space-y-2.5"
            >
              <div class="flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
                <Scale class="w-3.5 h-3.5 text-amber-500" :stroke-width="1.85" />
                <span>填写申诉理由（裁决支持将改判通过并恢复信誉分）</span>
              </div>
              <div class="flex flex-wrap gap-1.5">
                <button
                  v-for="qr in APPEAL_QUICK_REASONS"
                  :key="qr"
                  type="button"
                  class="px-2.5 py-1 text-[11px] rounded-lg border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] hover:border-amber-500/50 cursor-pointer transition-colors"
                  @click="appealReasonDraft = qr"
                >
                  {{ qr }}
                </button>
              </div>
              <NInput
                v-model:value="appealReasonDraft"
                type="textarea"
                size="small"
                :autosize="{ minRows: 2, maxRows: 4 }"
                maxlength="300"
                placeholder="请说明为何认为本次提交符合现场采集要求..."
              />
              <div class="flex items-center justify-end gap-2">
                <NButton size="small" quaternary @click="toggleAppealForm(row.task.id)">取消</NButton>
                <NButton
                  size="small"
                  type="warning"
                  :loading="submittingAppealTaskId === row.task.id"
                  @click="handleSubmitAppeal(row)"
                >
                  <template #icon>
                    <Send class="w-3.5 h-3.5" :stroke-width="1.85" />
                  </template>
                  提交申诉
                </NButton>
              </div>
            </div>
          </div>

          <!-- CASE 3: Pending Manual Review / Pending Second Review -->
          <div
            v-else-if="row.isPendingReview"
            class="rounded-2xl p-3 bg-blue-500/10 border border-blue-500/25 flex items-center justify-between gap-2"
          >
            <div class="flex items-center gap-2 text-xs text-blue-800 dark:text-blue-200 min-w-0">
              <ShieldCheck v-if="row.isPendingSecondReview" class="w-4 h-4 shrink-0 text-blue-500" :stroke-width="1.85" />
              <Clock v-else class="w-4 h-4 shrink-0 text-blue-500" :stroke-width="1.85" />
              <span class="leading-snug">
                <template v-if="row.isPendingSecondReview">
                  已通过一审，正在等待管理员二审终审
                </template>
                <template v-else>
                  已于 {{ formatTimeShort(row.latestSub?.timestamp) }} 提交，等待审核
                </template>
              </span>
            </div>
            <NButton
              size="tiny"
              secondary
              type="primary"
              class="shrink-0"
              @click="emit('open-submit', { task: row.task, rejectedReason: null })"
            >
              补充提交
            </NButton>
          </div>

          <!-- CASE 4: Approved, Waiting Settlement -->
          <div v-else-if="row.isApproved" class="space-y-2">
            <div
              class="rounded-2xl p-3 bg-emerald-500/10 border border-emerald-500/30 flex items-center gap-2 text-xs text-emerald-800 dark:text-emerald-200 font-medium"
            >
              <CheckCircle2 class="w-4 h-4 shrink-0 text-emerald-500" :stroke-width="1.85" />
              <span>提交已审核通过，等待管理员结单并发放奖励</span>
            </div>
            <div
              v-if="row.appealStatus === 'UPHELD'"
              class="rounded-xl px-3 py-2 bg-emerald-500/10 border border-emerald-500/30 text-xs space-y-0.5"
            >
              <div class="flex items-center gap-1.5 flex-wrap">
                <NTag size="tiny" round type="success" :bordered="false">申诉通过已改判</NTag>
                <span class="text-[11px] text-emerald-700 dark:text-emerald-300">信誉分已恢复</span>
              </div>
              <div
                v-if="row.latestSub?.appealResolutionNote"
                class="text-[11px] text-[var(--crowdos-text-muted)]"
              >
                裁决说明：{{ row.latestSub.appealResolutionNote }}
              </div>
            </div>
          </div>

          <!-- CASE 5: Settled / Completed -->
          <div
            v-else-if="row.task.settled || String(row.task.status).toUpperCase() === 'COMPLETED'"
            class="space-y-2"
          >
            <div
              class="rounded-2xl p-3 bg-emerald-500/10 border border-emerald-500/30 flex items-center justify-between gap-2 text-xs"
            >
              <span class="inline-flex items-center gap-1.5 text-emerald-800 dark:text-emerald-200 font-medium">
                <CheckCircle2 class="w-4 h-4 text-emerald-500" :stroke-width="1.85" />
                任务已结单完成
              </span>
              <span
                v-if="row.myReward !== null"
                class="crowdos-mono font-bold text-emerald-600 dark:text-emerald-400 text-sm"
              >
                +¥{{ row.myReward.toFixed(2) }}
              </span>
            </div>
            <div
              v-if="row.appealStatus === 'UPHELD'"
              class="rounded-xl px-3 py-2 bg-emerald-500/10 border border-emerald-500/30 text-xs flex flex-wrap items-center gap-1.5"
            >
              <NTag size="tiny" round type="success" :bordered="false">申诉通过已改判</NTag>
              <span
                v-if="row.latestSub?.appealResolutionNote"
                class="text-[11px] text-[var(--crowdos-text-muted)]"
              >
                {{ row.latestSub.appealResolutionNote }}
              </span>
            </div>
          </div>

          <!-- CASE 6: Closed -->
          <div
            v-else-if="String(row.task.status).toUpperCase() === 'CLOSED'"
            class="space-y-2"
          >
            <div
              class="rounded-xl px-3 py-2 bg-[var(--crowdos-surface-muted)] text-xs text-[var(--crowdos-text-muted)] flex items-center gap-1.5"
            >
              <Lock class="w-3.5 h-3.5" :stroke-width="1.8" />
              <span>本任务已关闭</span>
            </div>
            <div
              v-if="row.appealStatus !== 'NONE'"
              class="rounded-xl px-3 py-2 border text-xs flex flex-wrap items-center gap-1.5"
              :class="
                row.appealStatus === 'UPHELD'
                  ? 'bg-emerald-500/10 border-emerald-500/30'
                  : row.appealStatus === 'PENDING'
                    ? 'bg-amber-500/10 border-amber-500/30'
                    : 'bg-rose-500/10 border-rose-500/30'
              "
            >
              <NTag
                size="tiny"
                round
                :bordered="false"
                :type="
                  row.appealStatus === 'UPHELD'
                    ? 'success'
                    : row.appealStatus === 'PENDING'
                      ? 'warning'
                      : 'error'
                "
              >
                {{
                  row.appealStatus === 'UPHELD'
                    ? '申诉通过已改判'
                    : row.appealStatus === 'PENDING'
                      ? '申诉审理中'
                      : '申诉未通过'
                }}
              </NTag>
              <span
                v-if="row.latestSub?.appealResolutionNote"
                class="text-[11px] text-[var(--crowdos-text-muted)]"
              >
                {{ row.latestSub.appealResolutionNote }}
              </span>
            </div>
          </div>

          <!-- CASE 7: Ready to Collect & Submit (EXACT text preserved for E2E Flow 2.4) -->
          <div v-else class="pt-0.5">
            <NButton
              type="primary"
              size="large"
              class="w-full font-semibold"
              @click="emit('open-submit', { task: row.task, rejectedReason: null })"
            >
              <template #icon>
                <Camera class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ t('拍照 / 提交采集结果', 'Capture / Submit Result') }}
            </NButton>
          </div>

          <!-- Uploaded Media Strip on This Task -->
          <div v-if="row.task.mediaAttachments?.length" class="flex flex-wrap gap-2 pt-1">
            <button
              v-for="m in row.task.mediaAttachments.slice(0, 6)"
              :key="m.id"
              type="button"
              class="group relative w-14 h-14 rounded-xl overflow-hidden border border-[var(--crowdos-border)] hover:border-blue-500 transition-colors p-0 cursor-pointer bg-transparent"
              @click="
                emit('preview-media', {
                  id: m.id,
                  url: m.url,
                  caption: m.caption || m.fileName || '现场照片',
                  taskId: row.task.id,
                  sizeBytes: m.sizeBytes,
                  width: m.width,
                  height: m.height,
                  createdAt: m.createdAt
                })
              "
            >
              <img
                :src="safeMediaUrl(m.url, m.id)"
                :alt="m.caption || '现场照片'"
                class="w-full h-full object-cover group-hover:scale-105 transition-transform"
              />
            </button>
          </div>
        </div>
      </NCard>
    </div>

    <!-- Decline Reason Modal -->
    <NModal
      v-model:show="declineModalVisible"
      preset="card"
      class="max-w-sm w-[92vw] rounded-2xl"
    >
      <template #header>
        <div class="flex items-center gap-2">
          <XCircle class="w-4 h-4 text-amber-500" :stroke-width="1.85" />
          <span class="text-sm font-semibold">婉拒派单</span>
        </div>
      </template>

      <div class="space-y-3">
        <div class="text-xs text-[var(--crowdos-text-muted)] leading-relaxed">
          确认婉拒任务 <strong class="text-[var(--crowdos-text)]">{{ declineTargetTask?.title }}</strong>？婉拒后任务将释放给其他采集员。
        </div>
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="r in DECLINE_QUICK_REASONS"
            :key="r"
            type="button"
            class="px-2.5 py-1 rounded-lg text-xs border cursor-pointer transition-colors"
            :class="
              declineReason === r
                ? 'bg-amber-500 text-white border-amber-500 font-medium'
                : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text)]'
            "
            @click="declineReason = r"
          >
            {{ r }}
          </button>
        </div>
        <NInput
          v-model:value="declineReason"
          size="small"
          placeholder="补充原因（选填）"
          maxlength="120"
        />
      </div>

      <template #footer>
        <div class="flex justify-end gap-2">
          <NButton size="small" @click="declineModalVisible = false">{{ t('取消', 'Cancel') }}</NButton>
          <NButton
            type="warning"
            size="small"
            :loading="respondingTaskId !== null"
            @click="confirmDecline"
          >
            {{ t('确认婉拒', 'Confirm Decline') }}
          </NButton>
        </div>
      </template>
    </NModal>

    <!-- 1-Tap External Turn-by-Turn Navigation Sheet -->
    <ExternalNavSheet v-model:show="navSheetVisible" :target="navSheetTarget" />
  </div>
</template>

<style scoped>
:deep(.crowdos-map-pin-icon) {
  background: transparent;
  border: none;
}
</style>
