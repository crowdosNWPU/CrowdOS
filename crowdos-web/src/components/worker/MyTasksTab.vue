<script setup lang="ts">
import { computed, ref } from 'vue'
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
  CampusKey,
  LiveParticipantView,
  LiveTaskView,
  TaskSubmission
} from '@/types/crowdos'
import {
  campusCoordsToGps,
  computeCanvasDistance,
  formatDistanceLabel,
  formatTimeShort,
  getMyAssignmentResponse,
  getMyLatestSubmissionForTask,
  getSkillShortDisplay,
  getVerificationModeBadge,
  getWorkerTaskStatusBadge,
  safeMediaUrl,
  type MediaPreviewPayload
} from './workerUtils'

const props = defineProps<{
  worker: LiveParticipantView | null
  tasks: LiveTaskView[]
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

const DECLINE_QUICK_REASONS = ['距离太远', '当前不便前往', '缺少现场采集条件', '时间冲突']

interface EnrichedTaskRow {
  task: LiveTaskView
  latestSub: TaskSubmission | null
  assignmentResp: string
  statusBadge: ReturnType<typeof getWorkerTaskStatusBadge>
  verificationBadge: ReturnType<typeof getVerificationModeBadge>
  distanceUnits: number | null
  distanceMeters: number | null
  outOfRadius: boolean
  isFinished: boolean
  isPendingConfirm: boolean
  isRejected: boolean
  isPendingReview: boolean
  isApproved: boolean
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
    const isPendingConfirm = !isFinished && assignmentResp === 'ASSIGNED'
    const isRejected = !isFinished && reviewStatus === 'REJECTED'
    const isPendingReview = !isFinished && reviewStatus === 'PENDING_REVIEW'
    const isApproved = !isFinished && (reviewStatus === 'APPROVED' || reviewStatus === 'AUTO_ACCEPTED')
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
      distanceUnits,
      distanceMeters,
      outOfRadius,
      isFinished,
      isPendingConfirm,
      isRejected,
      isPendingReview,
      isApproved,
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

          <!-- CASE 2: Rejected Submission Vivid Red Alert Banner -->
          <div
            v-else-if="row.isRejected"
            class="rounded-xl p-3 bg-rose-500/12 border-2 border-rose-500/60 space-y-2"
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
          </div>

          <!-- CASE 3: Pending Manual Review -->
          <div
            v-else-if="row.isPendingReview"
            class="rounded-xl p-2.5 bg-sky-500/10 border border-sky-400/40 flex flex-wrap items-center justify-between gap-2"
          >
            <div class="text-xs text-sky-800 dark:text-sky-200">
              ⏳ 已于 {{ formatTimeShort(row.latestSub?.timestamp) }} 提交，正在等待管理员人工审核…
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
          <NAlert
            v-else-if="row.isApproved"
            type="success"
            :bordered="false"
            class="rounded-xl text-xs"
          >
            ✅ 你的提交已审核通过！等待管理员确认结单并发放奖励。
          </NAlert>

          <!-- CASE 5: Settled / Completed -->
          <div
            v-else-if="row.task.settled || String(row.task.status).toUpperCase() === 'COMPLETED'"
            class="rounded-xl p-2.5 bg-emerald-500/12 border border-emerald-400/40 flex items-center justify-between gap-2 text-xs"
          >
            <span class="text-emerald-800 dark:text-emerald-200 font-medium">
              🎉 任务已结单完成
            </span>
            <span v-if="row.myReward !== null" class="crowdos-mono font-bold text-amber-500 text-sm">
              +¥{{ row.myReward.toFixed(2) }}
            </span>
          </div>

          <!-- CASE 6: Closed -->
          <div
            v-else-if="String(row.task.status).toUpperCase() === 'CLOSED'"
            class="rounded-xl p-2 bg-slate-100 dark:bg-slate-800/80 text-xs text-slate-500"
          >
            🔒 本任务已关闭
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
