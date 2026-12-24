<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NButton,
  NEmpty,
  NInput,
  NInputNumber,
  NModal,
  NPopconfirm,
  NProgress,
  NScrollbar,
  NSpace,
  NTag,
  useMessage
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { LiveTaskView, MediaItemView, TaskSubmission } from '@/types/crowdos'
import {
  countTaskPendingReviews,
  formatShortTime,
  getReviewStatusMeta,
  getTaskStatusMeta,
  getVerificationModeMeta,
  isClosedOrCompletedStatus,
  isManualReviewTask,
  normalizeVerificationMode,
  resolveWorkerDisplayName,
  type PhotoPreviewPayload
} from './opsContext'

type ReviewFilterKey = 'ALL' | 'PENDING' | 'SETTLED'

const props = defineProps<{
  focusTaskId?: string | null
}>()

const emit = defineEmits<{
  (e: 'clear-focus'): void
  (e: 'preview-photo', payload: PhotoPreviewPayload): void
}>()

const store = useAppStore()
const message = useMessage()

const reviewFilter = ref<ReviewFilterKey>('ALL')
const busyKey = ref<string | null>(null)

// Reject Modal state
const rejectModalOpen = ref(false)
const rejectTarget = ref<{ task: LiveTaskView; sub: TaskSubmission } | null>(null)
const rejectForm = reactive({
  reason: '',
  credibilityDelta: -5
})
const QUICK_REJECT_REASONS = [
  '照片画面模糊，无法辨认目标位置',
  '未拍摄到要求的实景主体内容',
  '定位偏离任务范围，疑似异地上报',
  '填写数值或内容明显不符合现场情况'
]

// Close Modal state
const closeModalOpen = ref(false)
const closeTargetTask = ref<LiveTaskView | null>(null)
const closeReason = ref('')

watch(
  () => props.focusTaskId,
  (id) => {
    if (id) {
      reviewFilter.value = 'ALL'
    }
  }
)

const tasksWithSubmissions = computed<LiveTaskView[]>(() => {
  return store.tasks.filter(
    (t) =>
      (Array.isArray(t.submissions) && t.submissions.length > 0) ||
      t.submissionCount > 0 ||
      t.mediaAttachments.length > 0
  )
})

const visibleTasks = computed<LiveTaskView[]>(() => {
  let list = tasksWithSubmissions.value
  if (props.focusTaskId) {
    const focused = list.filter((t) => t.id === props.focusTaskId)
    if (focused.length > 0) return focused
  }
  if (reviewFilter.value === 'PENDING') {
    list = list.filter((t) => countTaskPendingReviews(t) > 0 || !t.settled)
  } else if (reviewFilter.value === 'SETTLED') {
    list = list.filter((t) => t.settled || isClosedOrCompletedStatus(t.status))
  }
  // Sort: tasks with pending reviews first, then newest
  return [...list].sort((a, b) => {
    const pa = countTaskPendingReviews(a)
    const pb = countTaskPendingReviews(b)
    if (pa !== pb) return pb - pa
    return b.createdAt - a.createdAt
  })
})

const reviewStats = computed(() => {
  let pending = 0
  let approved = 0
  let rejected = 0
  let distanceWarnings = 0
  for (const t of tasksWithSubmissions.value) {
    for (const s of t.submissions ?? []) {
      const st = s.reviewStatus || 'PENDING_REVIEW'
      if (st === 'PENDING_REVIEW') pending += 1
      else if (st === 'APPROVED' || st === 'AUTO_ACCEPTED') approved += 1
      else if (st === 'REJECTED') rejected += 1
      if (s.distanceWarning) distanceWarnings += 1
    }
  }
  return { pending, approved, rejected, distanceWarnings }
})

function getWorkerName(participantId: string): string {
  return resolveWorkerDisplayName(participantId, store.participants, store.workerProfiles)
}

function getWorkerCredibility(participantId: string): number | null {
  const live = store.participants.find((p) => p.id === participantId)
  if (live) return live.credibility
  const prof = store.workerProfiles.find((p) => p.participantId === participantId)
  return prof ? prof.cumulativeCredibility : null
}

function findMediaItem(task: LiveTaskView, mediaId?: string | null): MediaItemView | undefined {
  if (!mediaId) return undefined
  return task.mediaAttachments.find((m) => m.id === mediaId)
}

function getSubmissionPhotoUrl(task: LiveTaskView, sub: TaskSubmission): string | null {
  if (sub.mediaId) {
    return crowdosApi.getMediaUrl(sub.mediaId)
  }
  // Fallback: match media attachment uploaded by same worker on this task near the same time
  const fallback = task.mediaAttachments.find((m) => m.participantId === sub.participantId)
  return fallback ? crowdosApi.getMediaUrl(fallback.id) : null
}

function openPhotoPreview(task: LiveTaskView, sub: TaskSubmission, url: string): void {
  const media = findMediaItem(task, sub.mediaId)
  const workerName = getWorkerName(sub.participantId)
  const tags: NonNullable<PhotoPreviewPayload['metaTags']> = [
    { label: `提交人：${workerName}`, type: 'info' },
    { label: getReviewStatusMeta(sub.reviewStatus).label, type: getReviewStatusMeta(sub.reviewStatus).type }
  ]
  if (sub.distanceWarning && sub.distanceToTask != null) {
    tags.push({
      label: `⚠️ 异地风险：距任务点 ${sub.distanceToTask.toFixed(1)} m`,
      type: 'error'
    })
  } else if (sub.distanceToTask != null) {
    tags.push({
      label: `📍 距任务点 ${sub.distanceToTask.toFixed(1)} m`,
      type: 'success'
    })
  }
  emit('preview-photo', {
    imageUrl: url,
    title: `现场原图 · ${task.title}`,
    subtitle: `${media?.caption || media?.fileName || '实景提交照片'} · 提交时间 ${formatShortTime(sub.timestamp)}`,
    metaTags: tags
  })
}

async function handleApproveSubmission(task: LiveTaskView, sub: TaskSubmission): Promise<void> {
  if (!sub.submissionId) {
    message.warning('该历史提交缺少 submissionId，无法单独审核')
    return
  }
  busyKey.value = `approve-${sub.submissionId}`
  try {
    await crowdosApi.reviewSubmission(task.id, sub.submissionId, {
      decision: 'APPROVE',
      reviewer: '管理员'
    })
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    message.success(`已审核通过 ${getWorkerName(sub.participantId)} 的提交`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '审核通过操作失败')
  } finally {
    busyKey.value = null
  }
}

function openRejectModal(task: LiveTaskView, sub: TaskSubmission): void {
  rejectTarget.value = { task, sub }
  rejectForm.reason = ''
  rejectForm.credibilityDelta = -5
  rejectModalOpen.value = true
}

async function handleConfirmReject(): Promise<void> {
  if (!rejectTarget.value) return
  const { task, sub } = rejectTarget.value
  if (!sub.submissionId) {
    message.warning('该提交缺少 submissionId，无法驳回')
    return
  }
  if (!rejectForm.reason.trim()) {
    message.warning('请填写驳回原因，便于采集员重拍/重采')
    return
  }
  busyKey.value = `reject-${sub.submissionId}`
  try {
    const delta =
      rejectForm.credibilityDelta > 0
        ? -Math.abs(rejectForm.credibilityDelta)
        : rejectForm.credibilityDelta
    await crowdosApi.reviewSubmission(task.id, sub.submissionId, {
      decision: 'REJECT',
      reason: rejectForm.reason.trim(),
      credibilityDelta: delta,
      reviewer: '管理员'
    })
    rejectModalOpen.value = false
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    message.warning(`已驳回 ${getWorkerName(sub.participantId)} 的提交并通知重采`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '驳回操作失败')
  } finally {
    busyKey.value = null
  }
}

async function handlePreviewTruth(task: LiveTaskView): Promise<void> {
  busyKey.value = `preview-${task.id}`
  try {
    const res = await crowdosApi.evaluateTask(task.id, {
      method: 'truth-discovery',
      previewOnly: true
    })
    await store.refreshSnapshot()
    const qr = res.qualityReport
    const estimate =
      qr.aggregatedNumericTruth !== null
        ? qr.aggregatedNumericTruth.toFixed(2)
        : (qr.aggregatedCategoryTruth ?? '已收敛')
    message.success(`真值试算预览完成（未关单）：聚合结果 ${estimate}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '试算真值失败')
  } finally {
    busyKey.value = null
  }
}

async function handleSettleTask(task: LiveTaskView): Promise<void> {
  busyKey.value = `settle-${task.id}`
  try {
    await crowdosApi.settleTask(task.id, {
      distributeRewards: true,
      note: '管理员确认结单并发放奖励'
    })
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    message.success(`任务「${task.title}」已确认结单并发放奖励！`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '结单发奖失败')
  } finally {
    busyKey.value = null
  }
}

function openCloseModal(task: LiveTaskView): void {
  closeTargetTask.value = task
  closeReason.value = ''
  closeModalOpen.value = true
}

async function handleConfirmClose(): Promise<void> {
  if (!closeTargetTask.value) return
  const task = closeTargetTask.value
  busyKey.value = `close-${task.id}`
  try {
    await crowdosApi.closeTask(task.id, {
      reason: closeReason.value.trim() || '管理员手动关闭'
    })
    closeModalOpen.value = false
    await store.refreshSnapshot()
    message.info(`已手动关闭任务「${task.title}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '关闭任务失败')
  } finally {
    busyKey.value = null
  }
}
</script>

<template>
  <div class="space-y-3">
    <!-- Mini KPI Strip -->
    <div class="grid grid-cols-4 gap-2 text-center">
      <div class="p-2 rounded-xl bg-amber-50/80 dark:bg-amber-950/30 border border-amber-200/70 dark:border-amber-800/40">
        <div class="text-[11px] text-amber-700 dark:text-amber-300">待审提交</div>
        <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-300">
          {{ reviewStats.pending }}
        </div>
      </div>
      <div class="p-2 rounded-xl bg-emerald-50/80 dark:bg-emerald-950/30 border border-emerald-200/70 dark:border-emerald-800/40">
        <div class="text-[11px] text-emerald-700 dark:text-emerald-300">已通过</div>
        <div class="text-base font-bold crowdos-mono text-emerald-600 dark:text-emerald-300">
          {{ reviewStats.approved }}
        </div>
      </div>
      <div class="p-2 rounded-xl bg-slate-100/80 dark:bg-slate-800/60 border border-slate-200/70 dark:border-slate-700/60">
        <div class="text-[11px] text-slate-500 dark:text-slate-400">已驳回</div>
        <div class="text-base font-bold crowdos-mono text-slate-700 dark:text-slate-200">
          {{ reviewStats.rejected }}
        </div>
      </div>
      <div class="p-2 rounded-xl bg-rose-50/80 dark:bg-rose-950/30 border border-rose-200/70 dark:border-rose-800/40">
        <div class="text-[11px] text-rose-700 dark:text-rose-300">异地预警</div>
        <div class="text-base font-bold crowdos-mono text-rose-600 dark:text-rose-400">
          {{ reviewStats.distanceWarnings }}
        </div>
      </div>
    </div>

    <!-- Filter Controls -->
    <div class="flex flex-wrap items-center justify-between gap-2">
      <NSpace :size="6">
        <NButton
          v-for="f in [
            { key: 'ALL', label: `全部 (${tasksWithSubmissions.length})` },
            { key: 'PENDING', label: '待审/未结单' },
            { key: 'SETTLED', label: '已结单/关闭' }
          ] as const"
          :key="f.key"
          size="tiny"
          :type="reviewFilter === f.key ? 'primary' : 'default'"
          :secondary="reviewFilter !== f.key"
          @click="reviewFilter = f.key"
        >
          {{ f.label }}
        </NButton>
        <NTag
          v-if="props.focusTaskId"
          size="small"
          type="info"
          closable
          @close="emit('clear-focus')"
        >
          已聚焦任务 {{ props.focusTaskId }}
        </NTag>
      </NSpace>

      <NButton size="tiny" quaternary @click="store.refreshSnapshot()">↻ 刷新</NButton>
    </div>

    <!-- Review Task Cards -->
    <NScrollbar class="max-h-[540px] pr-1">
      <NEmpty
        v-if="visibleTasks.length === 0"
        description="暂无待审核或已上报的实景提交。待采集员在手机端上传照片或数据后，将自动出现在这里。"
        class="py-10"
      />

      <div v-else class="space-y-3.5">
        <div
          v-for="task in visibleTasks"
          :key="task.id"
          class="rounded-xl border border-slate-200 dark:border-slate-700/80 bg-white/80 dark:bg-slate-800/40 p-3 space-y-3"
        >
          <!-- Task Header -->
          <div class="flex items-start justify-between gap-2 flex-wrap">
            <div>
              <div class="flex items-center gap-1.5 flex-wrap">
                <strong class="text-sm text-slate-900 dark:text-slate-100">{{ task.title }}</strong>
                <NTag size="tiny" :type="getTaskStatusMeta(task.status).type" round>
                  {{ getTaskStatusMeta(task.status).label }}
                </NTag>
                <NTag
                  v-if="isManualReviewTask(task)"
                  size="tiny"
                  type="info"
                  :bordered="false"
                  round
                >
                  👁️ 人工审图验收
                </NTag>
                <NTag
                  v-else
                  size="tiny"
                  :type="getVerificationModeMeta(task.verificationMode).type"
                  :bordered="false"
                  round
                >
                  {{ getVerificationModeMeta(task.verificationMode).label }}
                </NTag>
                <NTag v-if="task.settled" size="tiny" type="success" :bordered="false">
                  💰 已结单发奖
                </NTag>
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5">
                {{ task.id }} · 覆盖半径 R={{ task.radius }} m · 奖励池 ¥{{ task.rewardPool }} · 共
                {{ task.submissions?.length ?? task.submissionCount }} 份提交
              </div>
            </div>
          </div>

          <!-- Submissions List -->
          <div v-if="task.submissions && task.submissions.length > 0" class="space-y-2.5">
            <div
              v-for="(sub, idx) in task.submissions"
              :key="sub.submissionId || `${task.id}-${sub.participantId}-${sub.timestamp}-${idx}`"
              class="p-2.5 rounded-xl border space-y-2"
              :class="
                sub.distanceWarning
                  ? 'border-rose-400/90 dark:border-rose-500/70 bg-rose-50/40 dark:bg-rose-950/20'
                  : 'border-slate-200/80 dark:border-slate-700/70 bg-slate-50/70 dark:bg-slate-900/45'
              "
            >
              <!-- Sub Top Row: Worker, Credibility, Timestamp, Review Status -->
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-xs text-slate-900 dark:text-slate-100">
                    👤 {{ getWorkerName(sub.participantId) }}
                  </strong>
                  <NTag
                    v-if="getWorkerCredibility(sub.participantId) !== null"
                    size="tiny"
                    :bordered="false"
                    type="default"
                    class="crowdos-mono"
                  >
                    信誉 {{ getWorkerCredibility(sub.participantId) }}
                  </NTag>
                  <NTag
                    size="tiny"
                    :type="getReviewStatusMeta(sub.reviewStatus).type"
                    round
                  >
                    {{ getReviewStatusMeta(sub.reviewStatus).label }}
                  </NTag>
                </div>
                <span class="text-[11px] text-slate-400 crowdos-mono">
                  {{ formatShortTime(sub.timestamp) }}
                </span>
              </div>

              <!-- Vivid Anti-Cheat Forensics Banners (Distance, Duplicate SHA-256, Stale EXIF, Device) -->
              <div class="flex flex-wrap gap-1.5 items-center">
                <div
                  v-if="sub.distanceWarning"
                  class="px-2.5 py-1 rounded-lg bg-rose-600 text-white text-xs font-semibold flex items-center gap-1.5 shadow-sm"
                >
                  <span>⚠️</span>
                  <span>
                    异地风险：距任务点
                    {{
                      sub.distanceMeters != null
                        ? `${Math.round(sub.distanceMeters)} m`
                        : sub.distanceToTask != null
                          ? `${sub.distanceToTask.toFixed(1)} m`
                          : '?'
                    }}，超出围栏 {{ task.geofenceMeters ? `${Math.round(task.geofenceMeters)} m` : `${task.radius} m` }}
                  </span>
                </div>
                <div
                  v-else-if="sub.distanceMeters != null || sub.distanceToTask != null"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-md bg-emerald-500/10 text-emerald-700 dark:text-emerald-300 text-[11px] font-medium"
                >
                  <span>📍</span>
                  <span>
                    距任务点
                    {{
                      sub.distanceMeters != null
                        ? `${Math.round(sub.distanceMeters)} m`
                        : `${sub.distanceToTask!.toFixed(1)} m`
                    }}（围栏内）
                  </span>
                </div>

                <NTag
                  v-if="sub.duplicateMediaId || sub.antiCheatFlags?.includes('DUPLICATE_IMAGE')"
                  size="small"
                  type="error"
                  round
                >
                  🔁 重复图片告警{{ sub.duplicateTaskId ? `（曾提交于 ${sub.duplicateTaskId}）` : '' }}
                </NTag>

                <NTag
                  v-if="sub.stalePhotoWarning || sub.antiCheatFlags?.includes('STALE_PHOTO')"
                  size="small"
                  type="warning"
                  round
                >
                  🕒 疑似历史旧图
                </NTag>

                <NTag
                  v-if="sub.exifSource === 'EXIF_VERIFIED'"
                  size="small"
                  type="success"
                  round
                  :bordered="false"
                >
                  📷 EXIF 已核验{{ sub.exifDevice ? ` · ${sub.exifDevice}` : '' }}
                </NTag>
              </div>

              <!-- Photo Preview + Payload Grid -->
              <div class="flex flex-col sm:flex-row gap-2.5 items-start">
                <!-- Full Clickable Original Photo Thumbnail -->
                <div
                  v-if="getSubmissionPhotoUrl(task, sub)"
                  class="relative group shrink-0 w-full sm:w-32 h-28 rounded-lg overflow-hidden border border-slate-200 dark:border-slate-700 bg-slate-900 cursor-pointer"
                  @click="openPhotoPreview(task, sub, getSubmissionPhotoUrl(task, sub)!)"
                >
                  <img
                    :src="getSubmissionPhotoUrl(task, sub)!"
                    alt="采集员上传的现场原图"
                    class="w-full h-full object-cover group-hover:scale-105 transition-transform duration-200"
                  />
                  <div class="absolute inset-x-0 bottom-0 py-1 px-1.5 bg-slate-950/70 text-[10px] text-white text-center backdrop-blur-sm">
                    🔍 点击看大图原图
                  </div>
                </div>

                <!-- Payload Details -->
                <div class="flex-1 min-w-0 space-y-1 text-xs">
                  <div v-if="sub.numericValue !== null && sub.numericValue !== undefined">
                    <span class="text-slate-400">采集数值：</span>
                    <strong class="crowdos-mono text-sky-600 dark:text-sky-400 text-sm">
                      {{ sub.numericValue }}
                    </strong>
                  </div>
                  <div v-if="sub.categoryValue">
                    <span class="text-slate-400">分类标注：</span>
                    <NTag size="tiny" type="info" :bordered="false">{{ sub.categoryValue }}</NTag>
                  </div>
                  <div v-if="sub.payload" class="text-slate-700 dark:text-slate-200 break-words">
                    <span class="text-slate-400">现场说明：</span>{{ sub.payload }}
                  </div>
                  <div
                    v-if="sub.formAnswers && Object.keys(sub.formAnswers).length > 0"
                    class="flex flex-wrap gap-1 pt-0.5"
                  >
                    <NTag
                      v-for="(ansVal, ansKey) in sub.formAnswers"
                      :key="String(ansKey)"
                      size="tiny"
                      type="info"
                      :bordered="false"
                    >
                      {{ ansKey }}: {{ Array.isArray(ansVal) ? ansVal.join(' / ') : String(ansVal) }}
                    </NTag>
                  </div>
                  <div
                    v-if="sub.mediaIds && sub.mediaIds.length > 1"
                    class="flex flex-wrap gap-1.5 pt-1"
                  >
                    <img
                      v-for="extraMid in sub.mediaIds.slice(1)"
                      :key="extraMid"
                      :src="crowdosApi.getMediaUrl(extraMid)"
                      alt="补充照片"
                      class="w-12 h-12 rounded object-cover border border-slate-300 dark:border-slate-600 cursor-pointer"
                      @click="openPhotoPreview(task, sub, crowdosApi.getMediaUrl(extraMid))"
                    />
                  </div>
                  <div
                    v-if="
                      sub.numericValue == null &&
                      !sub.categoryValue &&
                      !sub.payload &&
                      getSubmissionPhotoUrl(task, sub)
                    "
                    class="text-slate-500 dark:text-slate-400"
                  >
                    纯实景照片取证提交（点击左侧缩略图查看清晰原图）
                  </div>
                  <div
                    v-if="sub.submittedX != null && sub.submittedY != null"
                    class="text-[11px] text-slate-400 crowdos-mono"
                  >
                    上报点位：({{ sub.submittedX.toFixed(1) }}, {{ sub.submittedY.toFixed(1) }})
                  </div>
                </div>
              </div>

              <!-- Review Record Banner if already reviewed -->
              <div
                v-if="sub.reviewStatus === 'APPROVED' || sub.reviewStatus === 'REJECTED'"
                class="text-[11px] px-2.5 py-1.5 rounded-lg"
                :class="
                  sub.reviewStatus === 'APPROVED'
                    ? 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-300'
                    : 'bg-rose-500/10 text-rose-700 dark:text-rose-300'
                "
              >
                <span>
                  {{ sub.reviewStatus === 'APPROVED' ? '✅ 已审核通过' : '❌ 已驳回重采' }}
                  <span v-if="sub.reviewedBy"> · 审核人：{{ sub.reviewedBy }}</span>
                  <span v-if="sub.reviewedAt"> · {{ formatShortTime(sub.reviewedAt) }}</span>
                </span>
                <div v-if="sub.reviewReason" class="mt-0.5 font-medium">
                  备注/原因：{{ sub.reviewReason }}
                </div>
              </div>

              <!-- Per-Submission Review Buttons (Manual Review or Pending) -->
              <div
                v-if="
                  !task.settled &&
                  !isClosedOrCompletedStatus(task.status) &&
                  (isManualReviewTask(task) || !sub.reviewStatus || sub.reviewStatus === 'PENDING_REVIEW')
                "
                class="flex flex-wrap items-center gap-2 pt-1"
              >
                <NButton
                  v-if="sub.reviewStatus !== 'APPROVED'"
                  size="tiny"
                  type="success"
                  :loading="busyKey === `approve-${sub.submissionId}`"
                  @click="handleApproveSubmission(task, sub)"
                >
                  ✅ 审核通过
                </NButton>
                <NButton
                  v-if="sub.reviewStatus !== 'REJECTED'"
                  size="tiny"
                  type="error"
                  secondary
                  :loading="busyKey === `reject-${sub.submissionId}`"
                  @click="openRejectModal(task, sub)"
                >
                  ❌ 驳回重采
                </NButton>
              </div>
            </div>
          </div>

          <!-- Extra Media Attachments not linked via submissions (legacy safety) -->
          <div
            v-else-if="task.mediaAttachments.length > 0"
            class="flex flex-wrap gap-2"
          >
            <div
              v-for="m in task.mediaAttachments"
              :key="m.id"
              class="w-24 h-24 rounded-lg overflow-hidden border border-slate-200 dark:border-slate-700 cursor-pointer"
              @click="
                emit('preview-photo', {
                  imageUrl: crowdosApi.getMediaUrl(m.id),
                  title: `现场原图 · ${task.title}`,
                  subtitle: m.caption || m.fileName || ''
                })
              "
            >
              <img
                :src="crowdosApi.getMediaUrl(m.id)"
                :alt="m.caption || '现场原图'"
                class="w-full h-full object-cover"
              />
            </div>
          </div>

          <!-- TRO_CONSENSUS Decoupled Truth Preview Panel (ONLY shown for TRO_CONSENSUS tasks!) -->
          <div
            v-if="
              normalizeVerificationMode(task.verificationMode) === 'TRO_CONSENSUS' &&
              (task.lastTruthPreview || task.qualityReport)
            "
            class="p-2.5 rounded-xl border border-indigo-200/80 dark:border-indigo-700/50 bg-indigo-50/60 dark:bg-indigo-950/30 space-y-2"
          >
            <div class="flex items-center justify-between gap-2 flex-wrap">
              <span class="text-xs font-semibold text-indigo-700 dark:text-indigo-300">
                🔬 群体真值试算结果
              </span>
              <NTag
                size="tiny"
                :type="task.settled ? 'success' : 'warning'"
                :bordered="false"
                round
              >
                {{ task.settled ? '已采纳并结单' : '仅试算预览 · 任务未关闭' }}
              </NTag>
            </div>

            <div class="text-xs text-slate-700 dark:text-slate-200 flex flex-wrap gap-x-4 gap-y-1">
              <span>
                聚合真值估计：
                <strong class="crowdos-mono text-indigo-600 dark:text-indigo-300 text-sm">
                  {{
                    (task.lastTruthPreview?.qualityReport ?? task.qualityReport)
                      ?.aggregatedNumericTruth !== null &&
                    (task.lastTruthPreview?.qualityReport ?? task.qualityReport)
                      ?.aggregatedNumericTruth !== undefined
                      ? (
                          task.lastTruthPreview?.qualityReport ?? task.qualityReport
                        )!.aggregatedNumericTruth!.toFixed(2)
                      : ((task.lastTruthPreview?.qualityReport ?? task.qualityReport)
                          ?.aggregatedCategoryTruth ?? '已收敛')
                  }}
                </strong>
              </span>
              <span>
                置信度：
                <strong class="crowdos-mono">
                  {{
                    (
                      ((task.lastTruthPreview?.qualityReport ?? task.qualityReport)?.confidence ??
                        0) * 100
                    ).toFixed(0)
                  }}%
                </strong>
              </span>
              <span
                v-if="
                  ((task.lastTruthPreview?.qualityReport ?? task.qualityReport)
                    ?.anomalyParticipantIds?.length ?? 0) > 0
                "
                class="text-rose-500 font-medium"
              >
                疑似异常：{{
                  (task.lastTruthPreview?.qualityReport ?? task.qualityReport)!
                    .anomalyParticipantIds
                    .map((id) => getWorkerName(id))
                    .join('、')
                }}
              </span>
            </div>

            <!-- Worker Reliability Weights -->
            <div
              v-if="
                Object.keys(
                  (task.lastTruthPreview?.qualityReport ?? task.qualityReport)
                    ?.participantQualityScores ?? {}
                ).length > 0
              "
              class="space-y-1 pt-1"
            >
              <div class="text-[11px] text-slate-500 dark:text-slate-400">各采集员可靠度权重：</div>
              <div
                v-for="(weight, pid) in (task.lastTruthPreview?.qualityReport ?? task.qualityReport)
                  ?.participantQualityScores"
                :key="pid"
                class="flex items-center gap-2 text-[11px]"
              >
                <span class="w-24 truncate font-medium">{{ getWorkerName(String(pid)) }}</span>
                <NProgress
                  type="line"
                  :percentage="Math.min(100, Math.round(Number(weight) * 100))"
                  :height="6"
                  class="flex-1"
                />
                <span class="crowdos-mono w-10 text-right">{{ (Number(weight) * 100).toFixed(0) }}%</span>
              </div>
            </div>
          </div>

          <!-- Settled Reward Payout Summary -->
          <div
            v-if="task.settled && Object.keys(task.rewardAllocations ?? {}).length > 0"
            class="p-2 rounded-lg bg-emerald-50/70 dark:bg-emerald-950/25 border border-emerald-200/70 dark:border-emerald-800/40 flex flex-wrap items-center gap-1.5 text-xs"
          >
            <span class="text-emerald-700 dark:text-emerald-300 font-medium">💰 已发奖励：</span>
            <NTag
              v-for="(amt, pid) in task.rewardAllocations"
              :key="pid"
              size="tiny"
              type="success"
              :bordered="false"
            >
              {{ getWorkerName(String(pid)) }} +¥{{ Number(amt).toFixed(2) }}
            </NTag>
          </div>

          <!-- Decoupled Task Settlement & Close Footer -->
          <div
            v-if="!task.settled && !isClosedOrCompletedStatus(task.status)"
            class="pt-2 border-t border-slate-200/70 dark:border-slate-700/60 flex flex-wrap items-center justify-between gap-2"
          >
            <NSpace :size="6" :wrap="true">
              <!-- TRO_CONSENSUS gets decoupled preview button -->
              <NButton
                v-if="normalizeVerificationMode(task.verificationMode) === 'TRO_CONSENSUS'"
                size="small"
                type="info"
                secondary
                :loading="busyKey === `preview-${task.id}`"
                @click="handlePreviewTruth(task)"
              >
                🔬 试算真值（仅预览，不关单）
              </NButton>

              <NPopconfirm @positive-click="handleSettleTask(task)">
                <template #trigger>
                  <NButton
                    size="small"
                    type="primary"
                    :loading="busyKey === `settle-${task.id}`"
                  >
                    💰 确认结单并发放奖励
                    <span
                      v-if="(task.approvedSubmissionCount ?? 0) > 0"
                      class="ml-1 opacity-90 text-[11px]"
                    >
                      (已通过 {{ task.approvedSubmissionCount }} 份)
                    </span>
                  </NButton>
                </template>
                确定结单「{{ task.title }}」并按当前审核通过结果发放奖励池（¥{{ task.rewardPool }}）吗？
              </NPopconfirm>
            </NSpace>

            <NButton
              size="small"
              quaternary
              :loading="busyKey === `close-${task.id}`"
              @click="openCloseModal(task)"
            >
              🔒 手动关闭
            </NButton>
          </div>
        </div>
      </div>
    </NScrollbar>

    <!-- Reject Submission Modal -->
    <NModal
      v-model:show="rejectModalOpen"
      preset="card"
      title="❌ 驳回提交并通知重采"
      class="max-w-md w-[92vw]"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div v-if="rejectTarget" class="space-y-3">
        <div class="text-xs text-slate-500 dark:text-slate-400">
          驳回 <strong>{{ getWorkerName(rejectTarget.sub.participantId) }}</strong> 在任务「{{ rejectTarget.task.title }}」中的提交；工人手机端将实时收到驳回原因并可重新采集提交。
        </div>

        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="r in QUICK_REJECT_REASONS"
            :key="r"
            type="button"
            class="px-2 py-1 text-[11px] rounded-lg border border-slate-200 dark:border-slate-700 hover:border-rose-400 hover:text-rose-500 transition-colors"
            @click="rejectForm.reason = r"
          >
            {{ r }}
          </button>
        </div>

        <NInput
          v-model:value="rejectForm.reason"
          type="textarea"
          :autosize="{ minRows: 2, maxRows: 4 }"
          placeholder="请输入清晰的驳回原因（必填）"
        />

        <div class="flex items-center justify-between gap-2 text-xs">
          <span class="text-slate-600 dark:text-slate-300">可选信誉分扣减（0 表示不扣分）：</span>
          <NInputNumber
            v-model:value="rejectForm.credibilityDelta"
            size="small"
            :min="-30"
            :max="0"
            :step="1"
            class="w-28"
          />
        </div>
      </div>

      <template #footer>
        <NSpace justify="end">
          <NButton size="small" @click="rejectModalOpen = false">取消</NButton>
          <NButton
            size="small"
            type="error"
            :loading="Boolean(busyKey && busyKey.startsWith('reject-'))"
            @click="handleConfirmReject"
          >
            确认驳回重采
          </NButton>
        </NSpace>
      </template>
    </NModal>

    <!-- Manual Close Modal -->
    <NModal
      v-model:show="closeModalOpen"
      preset="card"
      title="🔒 手动关闭任务（不发放奖励）"
      class="max-w-md w-[92vw]"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div v-if="closeTargetTask" class="space-y-3">
        <div class="text-xs text-slate-500 dark:text-slate-400">
          关闭后任务「<strong>{{ closeTargetTask.title }}</strong>」将停止接收新提交，且不会发放奖励池。
        </div>
        <NInput
          v-model:value="closeReason"
          placeholder="关闭原因（可选，例如：天气变化取消采集）"
        />
      </div>
      <template #footer>
        <NSpace justify="end">
          <NButton size="small" @click="closeModalOpen = false">取消</NButton>
          <NButton
            size="small"
            type="warning"
            :loading="Boolean(busyKey && busyKey.startsWith('close-'))"
            @click="handleConfirmClose"
          >
            确认关闭任务
          </NButton>
        </NSpace>
      </template>
    </NModal>
  </div>
</template>
