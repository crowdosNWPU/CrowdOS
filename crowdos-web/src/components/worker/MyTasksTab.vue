<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NDropdown,
  NEmpty,
  NInput,
  NModal,
  NTag,
  useMessage,
  type DropdownOption
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { buildExternalNavLinks, formatMeters, haversineMeters, isValidLatLng } from '@/utils/geo'
import type {
  BundleStopView,
  CampusKey,
  LiveParticipantView,
  LiveTaskView,
  TaskBundleRecord,
  TaskSubmission
} from '@/types/crowdos'
import {
  campusCoordsToGps,
  computeCanvasDistance,
  formatDistanceLabel,
  formatSlaCountdown,
  formatTimeShort,
  getMinWorkerTierBadge,
  getMyAssignmentResponse,
  getMyLatestSubmissionForTask,
  getSkillShortDisplay,
  getTaskGroupTypeBadge,
  getVerificationModeBadge,
  getWorkerTaskStatusBadge,
  safeMediaUrl,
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

const message = useMessage()

const filterMode = ref<'all' | 'active' | 'done'>('all')
const respondingTaskId = ref<string | null>(null)
const declineModalVisible = ref(false)
const declineTargetTask = ref<LiveTaskView | null>(null)
const declineReason = ref('')
const expandedAppealTaskId = ref<string | null>(null)
const appealReasonDraft = ref('')
const submittingAppealTaskId = ref<string | null>(null)
const nowMs = ref(Date.now())
let slaTimer: number | null = null

const APPEAL_QUICK_REASONS = [
  '照片清晰完整，已拍全任务要求的主体',
  '现场 GPS 偶发漂移，实际已在任务点位拍摄',
  '现场数值与文字说明均已核对无误，申请复核'
]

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
})

const DECLINE_QUICK_REASONS = ['距离太远', '当前不便前往', '缺少现场采集条件', '时间冲突']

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
  navOptions: DropdownOption[]
}

function resolveTaskLatLng(task: LiveTaskView): { lat: number; lng: number } {
  if (isValidLatLng(task.latitude, task.longitude)) {
    return { lat: task.latitude as number, lng: task.longitude as number }
  }
  return campusCoordsToGps(task.x, task.y, props.campus)
}

function handleNavSelect(url: string | number): void {
  if (typeof url === 'string' && url.startsWith('http')) {
    window.open(url, '_blank', 'noopener,noreferrer')
  }
}

const enrichedTasks = computed<EnrichedTaskRow[]>(() => {
  if (!props.worker) return []
  const workerId = props.worker.id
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
    const outOfRadius =
      distanceMeters !== null
        ? distanceMeters > (task.geofenceMeters || 150)
        : distanceUnits > (task.radius || 0)
    const rawReward = task.rewardAllocations?.[workerId]
    const myReward = typeof rawReward === 'number' && Number.isFinite(rawReward) ? rawReward : null

    const nav = buildExternalNavLinks(targetLatLng.lat, targetLatLng.lng, task.title)
    const navOptions: DropdownOption[] = [
      { label: '🗺️ 高德地图步行导航', key: nav.amap },
      { label: '📍 百度地图导航', key: nav.baidu },
      { label: '🍎 Apple 地图导航', key: nav.apple },
      { label: '🌐 Google Maps 导航', key: nav.google }
    ]

    return {
      task,
      latestSub,
      assignmentResp,
      statusBadge: getWorkerTaskStatusBadge(task, workerId, latestSub),
      verificationBadge: getVerificationModeBadge(task.verificationMode),
      groupBadge: getTaskGroupTypeBadge(task.groupType),
      slaBadge: formatSlaCountdown(task.expiresAt, nowMs.value, isFinished),
      minTierBadge: getMinWorkerTierBadge(task.minWorkerTier),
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
      navOptions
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

const activeCount = computed(() => enrichedTasks.value.filter((r) => !r.isFinished).length)
const doneCount = computed(() => enrichedTasks.value.filter((r) => r.isFinished).length)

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
  navOptions: DropdownOption[]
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

        let navOptions: DropdownOption[] = []
        if (taskRow) {
          navOptions = taskRow.navOptions
        } else if (isValidLatLng(stop.latitude, stop.longitude)) {
          const nav = buildExternalNavLinks(stop.latitude as number, stop.longitude as number, stop.title)
          navOptions = [
            { label: '🗺️ 高德地图步行导航', key: nav.amap },
            { label: '📍 百度地图导航', key: nav.baidu },
            { label: '🍎 Apple 地图导航', key: nav.apple },
            { label: '🌐 Google Maps 导航', key: nav.google }
          ]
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
          navOptions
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
    message.success(`✅ 已确认接单「${task.title}」，现在可以前往拍照采集！`)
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
    message.success('⚖️ 申诉已提交，管理员将在审核工作台尽快复核裁决！')
    emit('responded')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '发起申诉失败')
  } finally {
    submittingAppealTaskId.value = null
  }
}
</script>

<template>
  <div class="space-y-3">
    <!-- Toolbar -->
    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="flex items-center gap-1.5">
        <NButton
          size="tiny"
          :type="filterMode === 'all' ? 'primary' : 'default'"
          :secondary="filterMode !== 'all'"
          @click="filterMode = 'all'"
        >
          全部 ({{ enrichedTasks.length }})
        </NButton>
        <NButton
          size="tiny"
          :type="filterMode === 'active' ? 'primary' : 'default'"
          :secondary="filterMode !== 'active'"
          @click="filterMode = 'active'"
        >
          进行中 ({{ activeCount }})
        </NButton>
        <NButton
          size="tiny"
          :type="filterMode === 'done' ? 'primary' : 'default'"
          :secondary="filterMode !== 'done'"
          @click="filterMode = 'done'"
        >
          已完成 ({{ doneCount }})
        </NButton>
      </div>

      <NButton size="tiny" quaternary :loading="loading" :disabled="!worker" @click="emit('refresh')">
        ↻ 刷新
      </NButton>
    </div>

    <!-- Claimed Spatial Route Bundle Progress Stepper Card (v1.5.0) -->
    <div v-if="worker && myClaimedBundleRoutes.length > 0" class="space-y-2.5">
      <div
        v-for="route in myClaimedBundleRoutes"
        :key="route.bundle.bundleId"
        class="rounded-2xl p-3 border-2 border-sky-400/60 bg-gradient-to-br from-sky-500/10 via-indigo-500/5 to-emerald-500/10 space-y-2.5 shadow-sm"
      >
        <div class="flex items-start justify-between gap-2">
          <div class="min-w-0">
            <div class="flex items-center gap-1.5 flex-wrap">
              <span class="text-sm font-bold text-slate-900 dark:text-slate-100">
                🧭 我的顺路任务路线
              </span>
              <NTag
                size="tiny"
                round
                :type="route.doneCount >= route.stops.length ? 'success' : 'info'"
              >
                {{ route.doneCount }}/{{ route.stops.length }} 站
              </NTag>
              <NTag size="tiny" round type="warning" :bordered="false">
                ¥{{ Number(route.bundle.totalReward || 0).toFixed(0) }}
              </NTag>
            </div>
            <div class="text-[11px] text-slate-600 dark:text-slate-300 mt-0.5 truncate">
              {{ route.bundle.name }} · 预计路线 {{ formatMeters(route.bundle.estimatedRouteMeters) }}
            </div>
          </div>
        </div>

        <!-- Compact Stop 1 -> Stop 2 -> Stop N Stepper -->
        <div class="flex flex-wrap items-center gap-1.5">
          <template v-for="(stop, idx) in route.stops" :key="`${route.bundle.bundleId}-${stop.taskId}`">
            <button
              type="button"
              class="inline-flex items-center gap-1.5 px-2 py-1 rounded-xl text-left border transition-all"
              :class="
                stop.done
                  ? 'bg-emerald-500/15 border-emerald-400/60 text-emerald-800 dark:text-emerald-200'
                  : stop.rejected
                    ? 'bg-rose-500/15 border-rose-400/70 text-rose-800 dark:text-rose-200'
                    : route.nextStop?.taskId === stop.taskId
                      ? 'bg-sky-500/15 border-sky-500 text-sky-900 dark:text-sky-100 ring-1 ring-sky-400/60'
                      : 'bg-white/80 dark:bg-slate-900/70 border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300'
              "
              @click="!stop.done && handleJumpToBundleStopSubmit(stop)"
            >
              <span
                class="w-5 h-5 rounded-full text-[11px] font-bold inline-flex items-center justify-center shrink-0"
                :class="
                  stop.done
                    ? 'bg-emerald-500 text-white'
                    : stop.rejected
                      ? 'bg-rose-500 text-white'
                      : route.nextStop?.taskId === stop.taskId
                        ? 'bg-sky-500 text-white'
                        : 'bg-slate-300 dark:bg-slate-700 text-slate-700 dark:text-slate-200'
                "
              >
                {{ stop.done ? '✓' : stop.rejected ? '!' : stop.order }}
              </span>
              <div class="min-w-0">
                <div class="text-[11px] font-semibold max-w-[115px] truncate">
                  {{ stop.title }}
                </div>
                <div class="text-[10px] opacity-80 leading-tight">
                  {{ stop.statusLabel }}
                </div>
              </div>
            </button>
            <span
              v-if="idx < route.stops.length - 1"
              class="text-xs text-slate-400 font-bold"
            >
              →
            </span>
          </template>
        </div>

        <!-- 1-Tap Navigation & Submit Action Bar for Next Unfinished Stop -->
        <div
          v-if="route.nextStop"
          class="rounded-xl p-2 bg-white/90 dark:bg-slate-900/85 border border-sky-300/60 dark:border-sky-700/60 flex flex-wrap items-center justify-between gap-2"
        >
          <div class="min-w-0 flex-1">
            <div class="text-xs font-semibold text-slate-800 dark:text-slate-100 truncate">
              下一站 · 第 {{ route.nextStop.order }} 站：{{ route.nextStop.title }}
            </div>
            <div class="text-[10px] text-slate-500 dark:text-slate-400 crowdos-mono">
              {{ route.nextStop.taskId }}
              <span v-if="route.nextStop.distanceFromPrevMeters > 0">
                · 距上一站 {{ formatMeters(route.nextStop.distanceFromPrevMeters) }}
              </span>
            </div>
          </div>
          <div class="flex items-center gap-1.5 shrink-0">
            <NDropdown
              v-if="route.nextStop.navOptions.length > 0"
              trigger="click"
              :options="route.nextStop.navOptions"
              @select="handleNavSelect"
            >
              <NButton size="tiny" secondary type="info">🧭 导航去本站</NButton>
            </NDropdown>
            <NButton
              size="tiny"
              type="primary"
              @click="handleJumpToBundleStopSubmit(route.nextStop)"
            >
              📸 去提交本站
            </NButton>
          </div>
        </div>

        <div
          v-else
          class="rounded-xl px-2.5 py-1.5 bg-emerald-500/15 border border-emerald-400/50 text-xs font-medium text-emerald-800 dark:text-emerald-200"
        >
          🎉 本顺路任务包全部 {{ route.stops.length }} 站已完成采集！
        </div>
      </div>
    </div>

    <!-- Not Logged In State -->
    <NCard v-if="!worker" size="small" class="rounded-2xl">
      <NEmpty description="请先在上方填写昵称并点击「🚀 确认上线」，上线后即可接收派单与抢单" class="py-6" />
    </NCard>

    <!-- Empty Assigned Tasks State -->
    <NCard v-else-if="filteredTasks.length === 0" size="small" class="rounded-2xl">
      <NEmpty
        :description="
          filterMode === 'all'
            ? '当前还没有分配给你的任务：你可以等待管理员派单，或直接去公开大厅主动抢单！'
            : '当前筛选分类下暂无任务'
        "
        class="py-6"
      >
        <template v-if="filterMode === 'all'" #extra>
          <NButton type="primary" size="small" @click="emit('go-open-hall')">
            📢 去公开大厅抢单
          </NButton>
        </template>
      </NEmpty>
    </NCard>

    <!-- Task Cards -->
    <div v-else class="space-y-3">
      <NCard
        v-for="row in filteredTasks"
        :key="row.task.id"
        size="small"
        class="rounded-2xl transition-all shadow-sm"
        :class="
          highlightedTaskId === row.task.id
            ? 'ring-2 ring-sky-400 border-sky-400'
            : row.isRejected
              ? 'border-rose-400/70'
              : row.isPendingConfirm
                ? 'border-amber-400/70'
                : 'border-slate-200/90 dark:border-slate-700/80'
        "
      >
        <div class="space-y-2.5">
          <!-- Title & Badges -->
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <div class="font-bold text-sm sm:text-base text-slate-900 dark:text-slate-100 break-words">
                {{ row.task.title }}
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5">
                {{ row.task.id }}
                <span v-if="row.task.description"> · {{ row.task.description }}</span>
              </div>
            </div>

            <div class="flex flex-col items-end gap-1 shrink-0">
              <NTag size="small" round :type="row.statusBadge.type">
                {{ row.statusBadge.label }}
              </NTag>
              <NTag size="tiny" round :type="row.verificationBadge.type" :bordered="false">
                {{ row.verificationBadge.label }}
              </NTag>
            </div>
          </div>

          <!-- v1.5.0 / v1.6.0 / v1.8.0 SLA Countdown, Tier Gate, Dual Review, Annotations, Gold Verdict, Group Type, Bundle & Data Reuse Chips -->
          <div
            v-if="
              row.task.requireSecondReview ||
              row.annotationCount > 0 ||
              row.slaBadge ||
              row.minTierBadge ||
              row.goldEvaluated ||
              row.groupBadge ||
              row.reusedFromId ||
              row.task.bundleId ||
              (row.task.reassignCount && row.task.reassignCount > 0)
            "
            class="flex flex-wrap items-center gap-1.5"
          >
            <NTag
              v-if="row.task.requireSecondReview"
              size="tiny"
              round
              type="info"
              :bordered="false"
            >
              🔍 双级复核
            </NTag>
            <NTag
              v-if="row.annotationCount > 0"
              size="tiny"
              round
              type="info"
              :bordered="false"
            >
              🎯 {{ row.annotationCount }} 个标注框
            </NTag>
            <NTag
              v-if="row.minTierBadge"
              size="tiny"
              round
              :type="row.minTierBadge.type"
            >
              {{ row.minTierBadge.label }}
            </NTag>
            <NTag
              v-if="row.goldEvaluated"
              size="tiny"
              round
              :type="row.goldPassed ? 'success' : 'error'"
            >
              {{
                row.goldPassed
                  ? `🏆 暗桩通过 ${row.goldScore}分`
                  : `❌ 暗桩未过 ${row.goldScore}分`
              }}
            </NTag>
            <NTag
              v-if="row.slaBadge"
              size="tiny"
              round
              :type="row.slaBadge.type"
            >
              {{ row.slaBadge.label }}
            </NTag>
            <NTag
              v-if="row.groupBadge"
              size="tiny"
              round
              :type="row.groupBadge.type"
              :bordered="false"
            >
              {{ row.groupBadge.label }}
            </NTag>
            <NTag
              v-if="row.reusedFromId"
              size="tiny"
              round
              type="success"
              :bordered="false"
            >
              ♻️ 复用数据 {{ row.reusedFromId.slice(0, 12) }}
            </NTag>
            <NTag
              v-if="row.task.bundleId"
              size="tiny"
              round
              type="warning"
              :bordered="false"
            >
              📦 顺路包
            </NTag>
            <NTag
              v-if="row.task.reassignCount && row.task.reassignCount > 0"
              size="tiny"
              round
              type="default"
              :bordered="false"
            >
              🔄 重派 ×{{ row.task.reassignCount }}
            </NTag>
          </div>

          <!-- Meta Info Chips + External Navigation + Reference Sample -->
          <div class="flex flex-wrap items-center justify-between gap-2 text-xs text-slate-600 dark:text-slate-300">
            <div class="flex flex-wrap items-center gap-x-3 gap-y-1">
              <span class="crowdos-mono">
                <template v-if="row.task.latitude != null && row.task.longitude != null">
                  📍 {{ row.task.latitude.toFixed(4) }}, {{ row.task.longitude.toFixed(4) }}
                </template>
                <template v-else>
                  📍 ({{ row.task.x.toFixed(1) }}, {{ row.task.y.toFixed(1) }})
                </template>
              </span>
              <span
                v-if="row.distanceMeters !== null"
                class="crowdos-mono"
                :class="row.outOfRadius ? 'text-amber-600 dark:text-amber-400 font-medium' : 'text-emerald-600 dark:text-emerald-400'"
              >
                距你 {{ formatMeters(row.distanceMeters) }}
              </span>
              <span
                v-else-if="row.distanceUnits !== null"
                class="crowdos-mono"
                :class="row.outOfRadius ? 'text-amber-600 dark:text-amber-400 font-medium' : 'text-emerald-600 dark:text-emerald-400'"
              >
                距你 {{ formatDistanceLabel(row.distanceUnits, campus) }}
              </span>
              <span class="crowdos-mono font-semibold text-amber-500">
                💰 奖励池 ¥{{ row.task.rewardPool }}
              </span>
              <span class="crowdos-mono text-slate-500 dark:text-slate-400">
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
                📷 看样张
              </NButton>
              <NDropdown trigger="click" :options="row.navOptions" @select="handleNavSelect">
                <NButton size="tiny" secondary type="primary">🧭 导航</NButton>
              </NDropdown>
            </div>
          </div>

          <!-- Skills -->
          <div v-if="row.task.requiredSkills?.length" class="flex flex-wrap gap-1">
            <NTag
              v-for="sk in row.task.requiredSkills"
              :key="sk"
              size="tiny"
              round
              type="info"
              :bordered="false"
            >
              #{{ getSkillShortDisplay(sk) }}
            </NTag>
          </div>

          <!-- CASE 1: Pending Confirm Accept / Decline -->
          <div
            v-if="row.isPendingConfirm"
            class="rounded-xl p-3 bg-amber-500/10 border border-amber-400/50 space-y-2.5"
          >
            <div class="text-xs font-semibold text-amber-800 dark:text-amber-200">
              📩 收到新派单！请先确认是否接受此采集任务
            </div>
            <div class="grid grid-cols-2 gap-2">
              <NButton
                type="success"
                size="medium"
                class="w-full"
                :loading="respondingTaskId === row.task.id"
                @click="handleAccept(row.task)"
              >
                ✅ 确认接单
              </NButton>
              <NButton
                type="warning"
                secondary
                size="medium"
                class="w-full"
                :disabled="respondingTaskId === row.task.id"
                @click="openDeclineModal(row.task)"
              >
                🙅 婉拒派单
              </NButton>
            </div>
          </div>

          <!-- CASE 2: Rejected Submission Vivid Red Alert Banner + Worker Appeal Flow (v1.8.0) -->
          <div
            v-else-if="row.isRejected"
            class="rounded-xl p-3 bg-rose-500/12 border-2 border-rose-500/60 space-y-2.5"
          >
            <div class="flex items-start gap-2 text-rose-700 dark:text-rose-200">
              <span class="text-base leading-none">❌</span>
              <div class="min-w-0 flex-1 space-y-0.5">
                <div class="text-xs font-bold">你的上次提交已被管理员驳回</div>
                <div class="text-xs break-words">
                  <strong>驳回原因：</strong>
                  {{ row.latestSub?.reviewReason || '现场核验未通过，请按任务要求重新拍摄提交' }}
                </div>
                <div
                  v-if="row.latestSub?.distanceWarning"
                  class="text-[11px] text-rose-600 dark:text-rose-300"
                >
                  ⚠️ 异地上报提醒：上次提交距离任务点偏远，请靠近现场后重新采集。
                </div>
                <div v-if="row.latestSub?.reviewedAt" class="text-[10px] opacity-80 crowdos-mono">
                  审核时间 {{ formatTimeShort(row.latestSub.reviewedAt) }}
                </div>
              </div>
            </div>

            <!-- Appeal Status Banner inside Rejected Card -->
            <div
              v-if="row.appealStatus === 'PENDING'"
              class="rounded-lg p-2 bg-amber-500/15 border border-amber-400/60 space-y-1 text-xs"
            >
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <NTag size="small" round type="warning">⏳ 申诉审理中</NTag>
                <span v-if="row.latestSub?.appealedAt" class="text-[10px] text-slate-500 crowdos-mono">
                  {{ formatTimeShort(row.latestSub.appealedAt) }}
                </span>
              </div>
              <div v-if="row.latestSub?.appealReason" class="text-amber-900 dark:text-amber-100 break-words">
                我的申诉理由：{{ row.latestSub.appealReason }}
              </div>
            </div>

            <div
              v-else-if="row.appealStatus === 'DENIED'"
              class="rounded-lg p-2 bg-rose-500/15 border border-rose-400/60 space-y-1 text-xs"
            >
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <NTag size="small" round type="error">❌ 申诉未通过</NTag>
                <span
                  v-if="row.latestSub?.appealResolvedAt"
                  class="text-[10px] text-slate-500 crowdos-mono"
                >
                  {{ formatTimeShort(row.latestSub.appealResolvedAt) }}
                </span>
              </div>
              <div class="text-rose-800 dark:text-rose-200 break-words">
                裁决说明：{{ row.latestSub?.appealResolutionNote || '管理员复核后维持原驳回决定，请重新拍摄提交' }}
              </div>
            </div>

            <!-- Actions: Resubmit & Initiate Appeal -->
            <div class="grid gap-2" :class="row.canAppeal ? 'grid-cols-2' : 'grid-cols-1'">
              <NButton
                type="error"
                size="medium"
                class="w-full"
                @click="
                  emit('open-submit', {
                    task: row.task,
                    rejectedReason: row.latestSub?.reviewReason || '上次提交未通过审核'
                  })
                "
              >
                📸 重新拍摄提交
              </NButton>
              <NButton
                v-if="row.canAppeal"
                type="warning"
                secondary
                size="medium"
                class="w-full"
                @click="toggleAppealForm(row.task.id)"
              >
                {{ expandedAppealTaskId === row.task.id ? '收起申诉' : '⚖️ 发起申诉' }}
              </NButton>
            </div>

            <!-- Inline Appeal Submission Form -->
            <div
              v-if="row.canAppeal && expandedAppealTaskId === row.task.id"
              class="rounded-xl p-2.5 bg-white/90 dark:bg-slate-900/85 border border-amber-400/70 space-y-2"
            >
              <div class="text-xs font-semibold text-amber-800 dark:text-amber-200">
                ⚖️ 填写申诉理由（支持申诉后将改判通过并恢复信誉分）
              </div>
              <div class="flex flex-wrap gap-1">
                <button
                  v-for="qr in APPEAL_QUICK_REASONS"
                  :key="qr"
                  type="button"
                  class="px-2 py-0.5 text-[11px] rounded-md border border-slate-200 dark:border-slate-700 hover:border-amber-400 hover:text-amber-600 transition-colors"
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
                <NButton size="tiny" quaternary @click="toggleAppealForm(row.task.id)">取消</NButton>
                <NButton
                  size="tiny"
                  type="warning"
                  :loading="submittingAppealTaskId === row.task.id"
                  @click="handleSubmitAppeal(row)"
                >
                  📤 提交申诉
                </NButton>
              </div>
            </div>
          </div>

          <!-- CASE 3: Pending Manual Review / Pending Second Review -->
          <div
            v-else-if="row.isPendingReview"
            class="rounded-xl p-2.5 bg-sky-500/10 border border-sky-400/40 flex flex-wrap items-center justify-between gap-2"
          >
            <div class="text-xs text-sky-800 dark:text-sky-200">
              <template v-if="row.isPendingSecondReview">
                🔍 你的提交已通过一审，正在等待管理员二审复核终审…
              </template>
              <template v-else>
                ⏳ 已于 {{ formatTimeShort(row.latestSub?.timestamp) }} 提交，正在等待管理员人工审核…
              </template>
            </div>
            <NButton
              size="tiny"
              secondary
              type="primary"
              @click="emit('open-submit', { task: row.task, rejectedReason: null })"
            >
              📸 补充提交
            </NButton>
          </div>

          <!-- CASE 4: Approved, Waiting Settlement -->
          <div v-else-if="row.isApproved" class="space-y-1.5">
            <NAlert
              type="success"
              :bordered="false"
              class="rounded-xl text-xs"
            >
              ✅ 你的提交已审核通过！等待管理员确认结单并发放奖励。
            </NAlert>
            <div
              v-if="row.appealStatus === 'UPHELD'"
              class="rounded-lg px-2.5 py-1.5 bg-emerald-500/12 border border-emerald-400/50 text-xs space-y-0.5"
            >
              <div class="flex items-center gap-1.5 flex-wrap">
                <NTag size="tiny" round type="success">✅ 申诉成功已改判通过</NTag>
                <span class="text-[11px] text-emerald-700 dark:text-emerald-300">信誉分已恢复</span>
              </div>
              <div
                v-if="row.latestSub?.appealResolutionNote"
                class="text-[11px] text-slate-600 dark:text-slate-300"
              >
                裁决说明：{{ row.latestSub.appealResolutionNote }}
              </div>
            </div>
          </div>

          <!-- CASE 5: Settled / Completed -->
          <div
            v-else-if="row.task.settled || String(row.task.status).toUpperCase() === 'COMPLETED'"
            class="space-y-1.5"
          >
            <div
              class="rounded-xl p-2.5 bg-emerald-500/12 border border-emerald-400/40 flex items-center justify-between gap-2 text-xs"
            >
              <span class="text-emerald-800 dark:text-emerald-200 font-medium">
                🎉 任务已结单完成
              </span>
              <span v-if="row.myReward !== null" class="crowdos-mono font-bold text-amber-500 text-sm">
                +¥{{ row.myReward.toFixed(2) }}
              </span>
            </div>
            <div
              v-if="row.appealStatus === 'UPHELD'"
              class="rounded-lg px-2.5 py-1.5 bg-emerald-500/10 border border-emerald-400/40 text-xs flex flex-wrap items-center gap-1.5"
            >
              <NTag size="tiny" round type="success">✅ 申诉成功已改判通过</NTag>
              <span
                v-if="row.latestSub?.appealResolutionNote"
                class="text-[11px] text-slate-600 dark:text-slate-300"
              >
                {{ row.latestSub.appealResolutionNote }}
              </span>
            </div>
          </div>

          <!-- CASE 6: Closed -->
          <div
            v-else-if="String(row.task.status).toUpperCase() === 'CLOSED'"
            class="space-y-1.5"
          >
            <div class="rounded-xl p-2 bg-slate-100 dark:bg-slate-800/80 text-xs text-slate-500">
              🔒 本任务已关闭
            </div>
            <div
              v-if="row.appealStatus !== 'NONE'"
              class="rounded-lg px-2.5 py-1.5 border text-xs flex flex-wrap items-center gap-1.5"
              :class="
                row.appealStatus === 'UPHELD'
                  ? 'bg-emerald-500/10 border-emerald-400/40'
                  : row.appealStatus === 'PENDING'
                    ? 'bg-amber-500/10 border-amber-400/40'
                    : 'bg-rose-500/10 border-rose-400/40'
              "
            >
              <NTag
                size="tiny"
                round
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
                    ? '✅ 申诉成功已改判通过'
                    : row.appealStatus === 'PENDING'
                      ? '⏳ 申诉审理中'
                      : '❌ 申诉未通过'
                }}
              </NTag>
              <span
                v-if="row.latestSub?.appealResolutionNote"
                class="text-[11px] text-slate-600 dark:text-slate-300"
              >
                {{ row.latestSub.appealResolutionNote }}
              </span>
            </div>
          </div>

          <!-- CASE 7: Ready to Collect & Submit -->
          <div v-else class="pt-0.5">
            <NButton
              type="primary"
              size="medium"
              class="w-full"
              @click="emit('open-submit', { task: row.task, rejectedReason: null })"
            >
              📸 拍照 / 提交采集结果
            </NButton>
          </div>

          <!-- Uploaded Media Strip on This Task -->
          <div v-if="row.task.mediaAttachments?.length" class="flex flex-wrap gap-2 pt-1">
            <button
              v-for="m in row.task.mediaAttachments.slice(0, 6)"
              :key="m.id"
              type="button"
              class="group relative w-14 h-14 rounded-lg overflow-hidden border border-slate-200 dark:border-slate-700 hover:border-sky-400 transition-colors"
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
      title="🙅 婉拒派单"
      class="max-w-sm w-[92vw] rounded-2xl"
    >
      <div class="space-y-3">
        <div class="text-xs text-slate-600 dark:text-slate-300">
          确认婉拒任务 <strong>{{ declineTargetTask?.title }}</strong>？婉拒后任务将释放给其他采集员。
        </div>
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="r in DECLINE_QUICK_REASONS"
            :key="r"
            type="button"
            class="px-2.5 py-1 rounded-lg text-xs border transition-colors"
            :class="
              declineReason === r
                ? 'bg-amber-500 text-white border-amber-500'
                : 'bg-slate-50 dark:bg-slate-800 border-slate-200 dark:border-slate-700 text-slate-700 dark:text-slate-300'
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
          <NButton size="small" @click="declineModalVisible = false">取消</NButton>
          <NButton
            type="warning"
            size="small"
            :loading="respondingTaskId !== null"
            @click="confirmDecline"
          >
            确认婉拒
          </NButton>
        </div>
      </template>
    </NModal>
  </div>
</template>
