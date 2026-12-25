<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCheckbox,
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
import ImageAnnotatorModal from './ImageAnnotatorModal.vue'
import {
  countTaskPendingAppeals,
  countTaskPendingReviews,
  countTaskSecondReviews,
  formatShortTime,
  getAppealStatusMeta,
  getMinWorkerTierBadge,
  getReviewStatusMeta,
  getTaskStatusMeta,
  getVerificationModeMeta,
  getWorkerTierMeta,
  isClosedOrCompletedStatus,
  isManualReviewTask,
  normalizeVerificationMode,
  resolveWorkerDisplayName,
  type PhotoPreviewPayload
} from './opsContext'

type ReviewFilterKey =
  | 'ALL'
  | 'PENDING'
  | 'SECOND_REVIEW'
  | 'APPEALS'
  | 'AI_FLAGGED'
  | 'SETTLED'

const props = defineProps<{
  focusTaskId?: string | null
}>()

const emit = defineEmits<{
  (e: 'clear-focus'): void
  (e: 'preview-photo', payload: PhotoPreviewPayload): void
  (e: 'open-vlm-config'): void
}>()

const store = useAppStore()
const message = useMessage()

const reviewFilter = ref<ReviewFilterKey>('ALL')
const busyKey = ref<string | null>(null)
const selectedSubKeys = ref<string[]>([])
const focusedFlatIndex = ref<number>(0)
const batchBusy = ref(false)

const reviewerName = computed<string>(
  () => store.currentUser?.displayName || store.currentUser?.username || '管理员'
)

// v1.8.0 Canvas 2D Bounding-Box Annotator Modal state
const annotatorOpen = ref(false)
const annotatorTarget = ref<{
  task: LiveTaskView
  sub: TaskSubmission
  imageUrl: string
} | null>(null)

// v1.8.0 Optional resolution note per submission appeal
const appealNotes = reactive<Record<string, string>>({})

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
  } else if (reviewFilter.value === 'SECOND_REVIEW') {
    list = list.filter((t) => countTaskSecondReviews(t) > 0)
  } else if (reviewFilter.value === 'APPEALS') {
    list = list.filter((t) => countTaskPendingAppeals(t) > 0)
  } else if (reviewFilter.value === 'AI_FLAGGED') {
    list = list.filter((t) =>
      (t.submissions ?? []).some(
        (s) =>
          s.aiReviewStatus === 'RECOMMEND_REJECT' ||
          s.aiReviewStatus === 'NEEDS_HUMAN_REVIEW' ||
          Boolean(s.distanceWarning) ||
          Boolean(s.duplicateMediaId)
      )
    )
  } else if (reviewFilter.value === 'SETTLED') {
    list = list.filter((t) => t.settled || isClosedOrCompletedStatus(t.status))
  }
  // Sort: tasks with pending appeals/reviews first, then newest
  return [...list].sort((a, b) => {
    const aa = countTaskPendingAppeals(a)
    const ab = countTaskPendingAppeals(b)
    if (aa !== ab) return ab - aa
    const pa = countTaskPendingReviews(a)
    const pb = countTaskPendingReviews(b)
    if (pa !== pb) return pb - pa
    return b.createdAt - a.createdAt
  })
})

const reviewStats = computed(() => {
  let pending = 0
  let secondReview = 0
  let pendingAppeals = 0
  let approved = 0
  let rejected = 0
  let distanceWarnings = 0
  for (const t of tasksWithSubmissions.value) {
    for (const s of t.submissions ?? []) {
      const st = s.reviewStatus || 'PENDING_REVIEW'
      if (st === 'PENDING_REVIEW') pending += 1
      else if (st === 'PENDING_SECOND_REVIEW') secondReview += 1
      else if (st === 'APPROVED' || st === 'AUTO_ACCEPTED') approved += 1
      else if (st === 'REJECTED') rejected += 1
      if (String(s.appealStatus || '').toUpperCase() === 'PENDING') pendingAppeals += 1
      if (s.distanceWarning) distanceWarnings += 1
    }
  }
  return { pending, secondReview, pendingAppeals, approved, rejected, distanceWarnings }
})

const flatReviewableItems = computed<Array<{ key: string; task: LiveTaskView; sub: TaskSubmission }>>(() => {
  const out: Array<{ key: string; task: LiveTaskView; sub: TaskSubmission }> = []
  for (const task of visibleTasks.value) {
    for (const sub of task.submissions ?? []) {
      if (!sub.submissionId) continue
      out.push({ key: `${task.id}::${sub.submissionId}`, task, sub })
    }
  }
  return out
})

const focusedItemKey = computed<string | null>(() => {
  const items = flatReviewableItems.value
  if (items.length === 0) return null
  const idx = Math.max(0, Math.min(items.length - 1, focusedFlatIndex.value))
  return items[idx]?.key ?? null
})

function subSelectionKey(taskId: string, submissionId?: string | null): string {
  return `${taskId}::${submissionId || ''}`
}

function toggleSubSelected(taskId: string, submissionId?: string | null, checked?: boolean): void {
  if (!submissionId) return
  const k = subSelectionKey(taskId, submissionId)
  const set = new Set(selectedSubKeys.value)
  if (checked === undefined) {
    if (set.has(k)) set.delete(k)
    else set.add(k)
  } else if (checked) {
    set.add(k)
  } else {
    set.delete(k)
  }
  selectedSubKeys.value = Array.from(set)
}

function selectAllAiRecommended(): void {
  const keys: string[] = []
  for (const item of flatReviewableItems.value) {
    if (
      !item.task.settled &&
      !isClosedOrCompletedStatus(item.task.status) &&
      item.sub.reviewStatus !== 'APPROVED' &&
      item.sub.aiReviewStatus === 'RECOMMEND_APPROVE'
    ) {
      keys.push(item.key)
    }
  }
  selectedSubKeys.value = keys
  if (keys.length === 0) {
    message.info('当前列表中暂无待审的「AI 推荐通过」提交')
  } else {
    message.success(`已勾选 ${keys.length} 份 AI 推荐通过的提交`)
  }
}

async function handleRunAiReview(task: LiveTaskView, sub: TaskSubmission): Promise<void> {
  if (!sub.submissionId) return
  busyKey.value = `ai-${sub.submissionId}`
  try {
    const res = await crowdosApi.triggerAiPreReview(task.id, sub.submissionId)
    await store.refreshSnapshot()
    message.success(
      `🤖 AI 预审完成：${Math.round(res.aiReviewScore)} 分（${getAiStatusMeta(res.aiReviewStatus).label}）`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : 'AI 预审触发失败')
  } finally {
    busyKey.value = null
  }
}

async function handleBatchApprove(): Promise<void> {
  const items = selectedSubKeys.value
    .map((k) => {
      const [taskId, submissionId] = k.split('::')
      return taskId && submissionId ? { taskId, submissionId } : null
    })
    .filter((x): x is { taskId: string; submissionId: string } => Boolean(x))
  if (items.length === 0) {
    message.warning('请先勾选至少 1 份待审提交，或点「勾选 AI 推荐」')
    return
  }
  batchBusy.value = true
  try {
    const res = await crowdosApi.batchReviewSubmissions({
      decision: 'APPROVE',
      reviewer: store.currentUser?.displayName || '管理员',
      items
    })
    selectedSubKeys.value = []
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    message.success(`批量通过完成：成功 ${res.succeeded} 份${res.failed > 0 ? `，跳过/失败 ${res.failed} 份` : ''}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '批量审核失败')
  } finally {
    batchBusy.value = false
  }
}

function getAiStatusMeta(status?: string | null): {
  label: string
  type: 'success' | 'warning' | 'error' | 'default'
} {
  if (status === 'RECOMMEND_APPROVE') return { label: 'AI 推荐通过', type: 'success' }
  if (status === 'NEEDS_HUMAN_REVIEW') return { label: 'AI 建议复核', type: 'warning' }
  if (status === 'RECOMMEND_REJECT') return { label: 'AI 疑似异常', type: 'error' }
  return { label: '未 AI 预审', type: 'default' }
}

function handleKeyboardShortcut(e: KeyboardEvent): void {
  if (rejectModalOpen.value || closeModalOpen.value || annotatorOpen.value) return
  const target = e.target as HTMLElement | null
  if (
    target &&
    (target.tagName === 'INPUT' ||
      target.tagName === 'TEXTAREA' ||
      target.tagName === 'SELECT' ||
      target.isContentEditable)
  ) {
    return
  }
  const items = flatReviewableItems.value
  if (items.length === 0) return

  const key = e.key.toLowerCase()
  if (key === 'j' || e.key === 'ArrowDown') {
    e.preventDefault()
    focusedFlatIndex.value = (focusedFlatIndex.value + 1) % items.length
  } else if (key === 'k' || e.key === 'ArrowUp') {
    e.preventDefault()
    focusedFlatIndex.value = (focusedFlatIndex.value - 1 + items.length) % items.length
  } else if (key === 'a') {
    const cur = items[Math.max(0, Math.min(items.length - 1, focusedFlatIndex.value))]
    if (cur && !cur.task.settled && cur.sub.reviewStatus !== 'APPROVED') {
      e.preventDefault()
      void handleApproveSubmission(cur.task, cur.sub)
    }
  } else if (key === 'r') {
    const cur = items[Math.max(0, Math.min(items.length - 1, focusedFlatIndex.value))]
    if (cur && !cur.task.settled && cur.sub.reviewStatus !== 'REJECTED') {
      e.preventDefault()
      openRejectModal(cur.task, cur.sub)
    }
  } else if (e.code === 'Space') {
    const cur = items[Math.max(0, Math.min(items.length - 1, focusedFlatIndex.value))]
    if (cur) {
      const url = getSubmissionPhotoUrl(cur.task, cur.sub)
      if (url) {
        e.preventDefault()
        openPhotoPreview(cur.task, cur.sub, url)
      }
    }
  }
}

onMounted(() => {
  window.addEventListener('keydown', handleKeyboardShortcut)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleKeyboardShortcut)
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

function getWorkerTierForSubmission(participantId: string) {
  const live = store.participants.find((p) => p.id === participantId)
  const prof = store.workerProfiles.find((p) => p.participantId === participantId)
  const tier = live?.workerTier ?? prof?.workerTier
  return tier ? getWorkerTierMeta(tier) : null
}

function isGoldGraded(sub: TaskSubmission): boolean {
  return Boolean(sub.goldEvaluated) || sub.goldPassed !== null && sub.goldPassed !== undefined
}

function getGoldScoreDisplay(sub: TaskSubmission): number {
  if (typeof sub.goldScore === 'number' && Number.isFinite(sub.goldScore)) {
    return Math.round(sub.goldScore)
  }
  return sub.goldPassed ? 100 : 0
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

function getAnnotationCount(sub: TaskSubmission): number {
  return Array.isArray(sub.annotations) ? sub.annotations.length : 0
}

function getAnnotationLabelSummary(sub: TaskSubmission): string[] {
  if (!Array.isArray(sub.annotations) || sub.annotations.length === 0) return []
  const counts = new Map<string, number>()
  for (const box of sub.annotations) {
    const lbl = (box?.label || 'Object').trim() || 'Object'
    counts.set(lbl, (counts.get(lbl) ?? 0) + 1)
  }
  return Array.from(counts.entries())
    .slice(0, 4)
    .map(([lbl, cnt]) => (cnt > 1 ? `${lbl} ×${cnt}` : lbl))
}

function getNormalizedAppealStatus(sub: TaskSubmission): string {
  return String(sub.appealStatus || 'NONE').trim().toUpperCase()
}

function openAnnotatorModal(task: LiveTaskView, sub: TaskSubmission, url: string): void {
  if (!sub.submissionId) {
    message.warning('该提交缺少 submissionId，无法保存 2D 标注')
    return
  }
  annotatorTarget.value = { task, sub, imageUrl: url }
  annotatorOpen.value = true
}

async function handleAnnotationsSaved(): Promise<void> {
  await store.refreshSnapshot()
}

async function handleResolveAppeal(
  task: LiveTaskView,
  sub: TaskSubmission,
  decision: 'UPHOLD' | 'DENY'
): Promise<void> {
  if (!sub.submissionId) {
    message.warning('该提交缺少 submissionId，无法裁决申诉')
    return
  }
  busyKey.value = `appeal-${decision}-${sub.submissionId}`
  try {
    const note = (appealNotes[sub.submissionId] ?? '').trim()
    await crowdosApi.resolveAppeal(task.id, sub.submissionId, {
      decision,
      note: note || undefined,
      reviewer: reviewerName.value,
      restoreCredibility: decision === 'UPHOLD'
    })
    delete appealNotes[sub.submissionId]
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    if (decision === 'UPHOLD') {
      message.success(`✅ 已支持 ${getWorkerName(sub.participantId)} 的申诉，改判通过并恢复信誉分`)
    } else {
      message.info(`已裁决维持驳回 ${getWorkerName(sub.participantId)} 的提交`)
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '申诉裁决操作失败')
  } finally {
    busyKey.value = null
  }
}

async function handleApproveSubmission(task: LiveTaskView, sub: TaskSubmission): Promise<void> {
  if (!sub.submissionId) {
    message.warning('该历史提交缺少 submissionId，无法单独审核')
    return
  }
  const wasSecondReview = sub.reviewStatus === 'PENDING_SECOND_REVIEW'
  busyKey.value = `approve-${sub.submissionId}`
  try {
    await crowdosApi.reviewSubmission(task.id, sub.submissionId, {
      decision: 'APPROVE',
      reviewer: reviewerName.value
    })
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    if (wasSecondReview) {
      message.success(`✅ 二审终审通过：${getWorkerName(sub.participantId)} 的提交已生效`)
    } else if (task.requireSecondReview) {
      message.info(`🔍 一审已通过：${getWorkerName(sub.participantId)} 的提交已进入「待二审」复核队列`)
    } else {
      message.success(`已审核通过 ${getWorkerName(sub.participantId)} 的提交`)
    }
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
      reviewer: reviewerName.value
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
    <div class="grid grid-cols-3 sm:grid-cols-6 gap-2 text-center">
      <div class="p-2 rounded-xl bg-amber-50/80 dark:bg-amber-950/30 border border-amber-200/70 dark:border-amber-800/40">
        <div class="text-[11px] text-amber-700 dark:text-amber-300">待初审</div>
        <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-300">
          {{ reviewStats.pending }}
        </div>
      </div>
      <div class="p-2 rounded-xl bg-sky-50/80 dark:bg-sky-950/30 border border-sky-200/70 dark:border-sky-800/40">
        <div class="text-[11px] text-sky-700 dark:text-sky-300">🔍 待二审</div>
        <div class="text-base font-bold crowdos-mono text-sky-600 dark:text-sky-300">
          {{ reviewStats.secondReview }}
        </div>
      </div>
      <div class="p-2 rounded-xl bg-purple-50/80 dark:bg-purple-950/30 border border-purple-200/70 dark:border-purple-800/40">
        <div class="text-[11px] text-purple-700 dark:text-purple-300">⚖️ 申诉待裁</div>
        <div class="text-base font-bold crowdos-mono text-purple-600 dark:text-purple-300">
          {{ reviewStats.pendingAppeals }}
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

    <!-- Filter Controls & High-Speed Batch / AI QA Bar -->
    <div class="flex flex-wrap items-center justify-between gap-2">
      <NSpace :size="6" :wrap="true">
        <NButton
          v-for="f in [
            { key: 'ALL', label: `全部 (${tasksWithSubmissions.length})`, accent: 'primary' as const },
            { key: 'PENDING', label: `待审/未结单 (${reviewStats.pending + reviewStats.secondReview})`, accent: 'primary' as const },
            { key: 'SECOND_REVIEW', label: `🔍 待二审 (${reviewStats.secondReview})`, accent: 'info' as const },
            { key: 'APPEALS', label: `⚖️ 申诉待裁 (${reviewStats.pendingAppeals})`, accent: 'warning' as const },
            { key: 'AI_FLAGGED', label: '🤖 AI 预警/高风险', accent: 'primary' as const },
            { key: 'SETTLED', label: '已结单/关闭', accent: 'primary' as const }
          ] as const"
          :key="f.key"
          size="tiny"
          :type="
            reviewFilter === f.key
              ? f.accent
              : f.key === 'SECOND_REVIEW' && reviewStats.secondReview > 0
                ? 'info'
                : f.key === 'APPEALS' && reviewStats.pendingAppeals > 0
                  ? 'warning'
                  : 'default'
          "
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

      <NSpace :size="6" align="center">
        <NButton size="tiny" secondary type="warning" @click="emit('open-vlm-config')">
          ⚙️ AI 预审配置
        </NButton>
        <NButton size="tiny" quaternary @click="store.refreshSnapshot()">↻ 刷新</NButton>
      </NSpace>
    </div>

    <!-- High-Speed Batch Review + Hotkey Strip (v1.4.0) -->
    <div
      v-if="flatReviewableItems.length > 0"
      class="flex flex-wrap items-center justify-between gap-2 px-2.5 py-1.5 rounded-xl bg-slate-100/80 dark:bg-slate-800/60 border border-slate-200/70 dark:border-slate-700/60 text-[11px]"
    >
      <div class="flex flex-wrap items-center gap-1.5">
        <NButton size="tiny" secondary type="info" @click="selectAllAiRecommended">
          🤖 勾选 AI 推荐项
        </NButton>
        <NButton
          size="tiny"
          type="success"
          :disabled="selectedSubKeys.length === 0"
          :loading="batchBusy"
          @click="handleBatchApprove"
        >
          ⚡ 批量通过 ({{ selectedSubKeys.length }})
        </NButton>
        <NButton
          v-if="selectedSubKeys.length > 0"
          size="tiny"
          quaternary
          @click="selectedSubKeys = []"
        >
          清空勾选
        </NButton>
      </div>
      <div class="text-[10px] text-slate-500 dark:text-slate-400 crowdos-mono">
        快捷键：<kbd class="px-1 rounded bg-white dark:bg-slate-900 border">J/K</kbd> 切换 ·
        <kbd class="px-1 rounded bg-white dark:bg-slate-900 border">A</kbd> 通过 ·
        <kbd class="px-1 rounded bg-white dark:bg-slate-900 border">R</kbd> 驳回 ·
        <kbd class="px-1 rounded bg-white dark:bg-slate-900 border">Space</kbd> 大图
      </div>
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
                <NTag v-if="task.requireSecondReview" size="tiny" type="info" round :bordered="false">
                  🔍 双审
                </NTag>
                <NTag v-if="task.goldStandard" size="tiny" type="warning" round>
                  🏆 暗桩题
                </NTag>
                <NTag
                  v-if="getMinWorkerTierBadge(task.minWorkerTier)"
                  size="tiny"
                  :type="getMinWorkerTierBadge(task.minWorkerTier)!.type"
                  :bordered="false"
                  round
                >
                  {{ getMinWorkerTierBadge(task.minWorkerTier)!.label }}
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
              class="p-2.5 rounded-xl border space-y-2 transition-all"
              :class="[
                sub.distanceWarning
                  ? 'border-rose-400/90 dark:border-rose-500/70 bg-rose-50/40 dark:bg-rose-950/20'
                  : 'border-slate-200/80 dark:border-slate-700/70 bg-slate-50/70 dark:bg-slate-900/45',
                focusedItemKey === subSelectionKey(task.id, sub.submissionId)
                  ? 'ring-2 ring-sky-400/80'
                  : ''
              ]"
            >
              <!-- Sub Top Row: Checkbox, Worker, Credibility, Timestamp, Review Status -->
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <NCheckbox
                    v-if="sub.submissionId && !task.settled && !isClosedOrCompletedStatus(task.status) && sub.reviewStatus !== 'APPROVED'"
                    size="small"
                    :checked="selectedSubKeys.includes(subSelectionKey(task.id, sub.submissionId))"
                    @update:checked="(v) => toggleSubSelected(task.id, sub.submissionId, v)"
                  />
                  <strong class="text-xs text-slate-900 dark:text-slate-100">
                    👤 {{ getWorkerName(sub.participantId) }}
                  </strong>
                  <NTag
                    v-if="getWorkerTierForSubmission(sub.participantId)"
                    size="tiny"
                    round
                    :type="getWorkerTierForSubmission(sub.participantId)!.type"
                    :bordered="false"
                  >
                    {{ getWorkerTierForSubmission(sub.participantId)!.shortLabel }}
                  </NTag>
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
                  <NTag
                    v-if="getSubmissionPhotoUrl(task, sub)"
                    size="tiny"
                    round
                    :type="getAnnotationCount(sub) > 0 ? 'info' : 'default'"
                    :bordered="false"
                  >
                    🎯 {{ getAnnotationCount(sub) }} 个标注框
                  </NTag>
                  <NTag
                    v-if="sub.payoutBatchId"
                    size="tiny"
                    round
                    type="success"
                    :bordered="false"
                    class="crowdos-mono"
                  >
                    🔒 批次 {{ sub.payoutBatchId.slice(0, 10) }}
                  </NTag>
                  <NTag
                    v-if="isGoldGraded(sub)"
                    size="tiny"
                    round
                    :type="sub.goldPassed ? 'success' : 'error'"
                  >
                    {{
                      sub.goldPassed
                        ? `🏆 暗桩通过 ${getGoldScoreDisplay(sub)}分`
                        : `❌ 暗桩未过 ${getGoldScoreDisplay(sub)}分`
                    }}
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

              <!-- v1.4.0 VLM AI Pre-Review Verdict Strip -->
              <div
                v-if="sub.aiReviewStatus || sub.aiReviewSummary"
                class="px-2.5 py-1.5 rounded-lg border text-xs flex flex-wrap items-start justify-between gap-2"
                :class="
                  sub.aiReviewStatus === 'RECOMMEND_APPROVE'
                    ? 'bg-emerald-500/10 border-emerald-400/40 text-emerald-800 dark:text-emerald-200'
                    : sub.aiReviewStatus === 'RECOMMEND_REJECT'
                      ? 'bg-rose-500/10 border-rose-400/50 text-rose-800 dark:text-rose-200'
                      : 'bg-amber-500/10 border-amber-400/50 text-amber-800 dark:text-amber-200'
                "
              >
                <div class="min-w-0 flex-1 space-y-0.5">
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <NTag
                      size="tiny"
                      round
                      :type="getAiStatusMeta(sub.aiReviewStatus).type"
                    >
                      🤖 {{ getAiStatusMeta(sub.aiReviewStatus).label }}
                      <span v-if="sub.aiReviewScore != null"> · {{ Math.round(sub.aiReviewScore) }}分</span>
                    </NTag>
                  </div>
                  <div v-if="sub.aiReviewSummary" class="text-[11px] opacity-90 break-words">
                    {{ sub.aiReviewSummary }}
                  </div>
                </div>
                <NButton
                  v-if="sub.submissionId"
                  size="tiny"
                  quaternary
                  :loading="busyKey === `ai-${sub.submissionId}`"
                  @click="handleRunAiReview(task, sub)"
                >
                  ↻ AI重审
                </NButton>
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
                  <!-- v1.8.0 2D Bounding-Box Annotation Quick Strip (always available on photo submissions) -->
                  <div
                    v-if="getSubmissionPhotoUrl(task, sub)"
                    class="flex flex-wrap items-center gap-1.5 pt-1"
                  >
                    <NButton
                      size="tiny"
                      type="primary"
                      secondary
                      @click="openAnnotatorModal(task, sub, getSubmissionPhotoUrl(task, sub)!)"
                    >
                      🎯 2D 框选标注
                    </NButton>
                    <NTag
                      v-for="summaryChip in getAnnotationLabelSummary(sub)"
                      :key="summaryChip"
                      size="tiny"
                      round
                      type="info"
                      :bordered="false"
                    >
                      {{ summaryChip }}
                    </NTag>
                  </div>
                </div>
              </div>

              <!-- First-Stage Review Info Banner when awaiting Second Review -->
              <div
                v-if="sub.reviewStatus === 'PENDING_SECOND_REVIEW'"
                class="text-[11px] px-2.5 py-1.5 rounded-lg bg-sky-500/12 border border-sky-400/40 text-sky-800 dark:text-sky-200"
              >
                🔍 一审已通过，等待二审复核终审
                <span v-if="sub.firstReviewedBy"> · 一审人：{{ sub.firstReviewedBy }}</span>
                <span v-if="sub.firstReviewedAt"> · {{ formatShortTime(sub.firstReviewedAt) }}</span>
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

              <!-- v1.8.0 Worker Appeal Card & Resolution Actions -->
              <div
                v-if="
                  getNormalizedAppealStatus(sub) === 'PENDING' ||
                  getNormalizedAppealStatus(sub) === 'UPHELD' ||
                  getNormalizedAppealStatus(sub) === 'DENIED'
                "
                class="p-2.5 rounded-xl border space-y-2 text-xs"
                :class="
                  getNormalizedAppealStatus(sub) === 'PENDING'
                    ? 'bg-amber-50/90 dark:bg-amber-950/30 border-amber-400/70 dark:border-amber-500/60'
                    : getNormalizedAppealStatus(sub) === 'UPHELD'
                      ? 'bg-emerald-50/80 dark:bg-emerald-950/25 border-emerald-400/60'
                      : 'bg-rose-50/75 dark:bg-rose-950/25 border-rose-400/60'
                "
              >
                <div class="flex items-center justify-between gap-2 flex-wrap">
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <strong class="text-slate-900 dark:text-slate-100">⚖️ 采集员申诉</strong>
                    <NTag
                      v-if="getAppealStatusMeta(sub.appealStatus)"
                      size="tiny"
                      round
                      :type="getAppealStatusMeta(sub.appealStatus)!.type"
                    >
                      {{ getAppealStatusMeta(sub.appealStatus)!.label }}
                    </NTag>
                  </div>
                  <span v-if="sub.appealedAt" class="text-[10px] text-slate-400 crowdos-mono">
                    申诉于 {{ formatShortTime(sub.appealedAt) }}
                  </span>
                </div>

                <div class="text-xs text-slate-700 dark:text-slate-200 break-words">
                  <span class="text-slate-500 dark:text-slate-400">申诉理由：</span>
                  {{ sub.appealReason || '（未填写具体理由）' }}
                </div>

                <div
                  v-if="getNormalizedAppealStatus(sub) !== 'PENDING'"
                  class="text-[11px] text-slate-600 dark:text-slate-300 space-y-0.5"
                >
                  <div v-if="sub.appealResolutionNote">
                    裁决说明：<strong>{{ sub.appealResolutionNote }}</strong>
                  </div>
                  <div class="text-[10px] text-slate-400 crowdos-mono">
                    <span v-if="sub.appealResolvedBy">裁决人：{{ sub.appealResolvedBy }}</span>
                    <span v-if="sub.appealResolvedAt">
                      · {{ formatShortTime(sub.appealResolvedAt) }}
                    </span>
                  </div>
                </div>

                <div
                  v-if="getNormalizedAppealStatus(sub) === 'PENDING' && sub.submissionId"
                  class="space-y-2 pt-1"
                >
                  <NInput
                    v-model:value="appealNotes[sub.submissionId]"
                    size="tiny"
                    placeholder="可选：填写申诉裁决说明（将实时通知采集员）"
                  />
                  <div class="flex flex-wrap items-center gap-2">
                    <NButton
                      size="tiny"
                      type="success"
                      :loading="busyKey === `appeal-UPHOLD-${sub.submissionId}`"
                      @click="handleResolveAppeal(task, sub, 'UPHOLD')"
                    >
                      ✅ 支持申诉并恢复信誉
                    </NButton>
                    <NButton
                      size="tiny"
                      type="error"
                      secondary
                      :loading="busyKey === `appeal-DENY-${sub.submissionId}`"
                      @click="handleResolveAppeal(task, sub, 'DENY')"
                    >
                      ❌ 维持驳回
                    </NButton>
                  </div>
                </div>
              </div>

              <!-- Per-Submission Review Buttons (Manual Review, Pending, or Pending Second Review) -->
              <div
                v-if="
                  !task.settled &&
                  !isClosedOrCompletedStatus(task.status) &&
                  (isManualReviewTask(task) ||
                    !sub.reviewStatus ||
                    sub.reviewStatus === 'PENDING_REVIEW' ||
                    sub.reviewStatus === 'PENDING_SECOND_REVIEW')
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
                  {{
                    sub.reviewStatus === 'PENDING_SECOND_REVIEW'
                      ? '✅ 二审终审通过'
                      : '✅ 审核通过'
                  }}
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
                <NButton
                  v-if="sub.submissionId && !sub.aiReviewStatus"
                  size="tiny"
                  type="warning"
                  secondary
                  :loading="busyKey === `ai-${sub.submissionId}`"
                  @click="handleRunAiReview(task, sub)"
                >
                  🤖 运行 AI 预审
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

    <!-- v1.8.0 Zero-Dependency Canvas 2D Image Annotator Modal -->
    <ImageAnnotatorModal
      v-model:show="annotatorOpen"
      :task-id="annotatorTarget?.task.id ?? ''"
      :submission="annotatorTarget?.sub ?? null"
      :image-url="annotatorTarget?.imageUrl ?? null"
      :suggested-labels="annotatorTarget?.task.annotationLabels ?? []"
      @saved="handleAnnotationsSaved"
    />
  </div>
</template>
