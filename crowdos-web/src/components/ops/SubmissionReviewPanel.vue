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
import {
  AlertTriangle,
  Award,
  Camera,
  Check,
  CheckCheck,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Clock,
  Copy,
  Crosshair,
  Eye,
  FileText,
  FlaskConical,
  Hash,
  Image as ImageIcon,
  Layers,
  Lock,
  MapPin,
  RefreshCw,
  Scale,
  ShieldAlert,
  ShieldCheck,
  SlidersHorizontal,
  Sparkles,
  Tag as TagIcon,
  User,
  Wallet,
  X
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { useAppStore } from '@/stores/app'
import type { LiveTaskView, MediaItemView, TaskSubmission } from '@/types/crowdos'
import ImageAnnotatorCanvas from './ImageAnnotatorCanvas.vue'
import ImageAnnotatorModal from './ImageAnnotatorModal.vue'
import {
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

interface QueueSubmissionItem {
  key: string
  task: LiveTaskView
  sub: TaskSubmission
  isPending: boolean
  isPendingAppeal: boolean
  isAiFlagged: boolean
}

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
const selectedItemKey = ref<string | null>(null)
const activeExtraMediaUrl = ref<string | null>(null)
const busyKey = ref<string | null>(null)
const selectedSubKeys = ref<string[]>([])
const batchBusy = ref(false)
const knownPendingKeys = ref<Set<string>>(new Set())

const reviewerName = computed<string>(
  () => store.currentUser?.displayName || store.currentUser?.username || '管理员'
)

// Dedicated full-modal 2D annotator (optional expand from inline Center Stage)
const annotatorOpen = ref(false)
const annotatorTarget = ref<{
  task: LiveTaskView
  sub: TaskSubmission
  imageUrl: string
} | null>(null)

// Optional resolution note per submission appeal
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

function subSelectionKey(taskId: string, submissionId?: string | null, fallbackIdx = 0): string {
  return `${taskId}::${submissionId || `idx-${fallbackIdx}`}`
}

function isPendingSubmission(sub: TaskSubmission): boolean {
  return (
    !sub.reviewStatus ||
    sub.reviewStatus === 'PENDING_REVIEW' ||
    sub.reviewStatus === 'PENDING_SECOND_REVIEW'
  )
}

function getNormalizedAppealStatus(sub: TaskSubmission): string {
  return String(sub.appealStatus || 'NONE').trim().toUpperCase()
}

function isAiFlaggedSubmission(sub: TaskSubmission): boolean {
  return (
    sub.aiReviewStatus === 'RECOMMEND_REJECT' ||
    sub.aiReviewStatus === 'NEEDS_HUMAN_REVIEW' ||
    Boolean(sub.distanceWarning) ||
    Boolean(sub.duplicateMediaId) ||
    Boolean(sub.stalePhotoWarning)
  )
}

const allQueueItems = computed<QueueSubmissionItem[]>(() => {
  const out: QueueSubmissionItem[] = []
  for (const task of store.tasks) {
    const subs = Array.isArray(task.submissions) ? task.submissions : []
    subs.forEach((sub, idx) => {
      out.push({
        key: subSelectionKey(task.id, sub.submissionId, idx),
        task,
        sub,
        isPending: isPendingSubmission(sub),
        isPendingAppeal: getNormalizedAppealStatus(sub) === 'PENDING',
        isAiFlagged: isAiFlaggedSubmission(sub)
      })
    })
  }
  // Sort priority: Pending Appeal -> Pending Review -> Unsettled -> Newest timestamp first
  return out.sort((a, b) => {
    if (a.isPendingAppeal !== b.isPendingAppeal) return a.isPendingAppeal ? -1 : 1
    if (a.isPending !== b.isPending) return a.isPending ? -1 : 1
    const aUnsettled = !a.task.settled && !isClosedOrCompletedStatus(a.task.status)
    const bUnsettled = !b.task.settled && !isClosedOrCompletedStatus(b.task.status)
    if (aUnsettled !== bUnsettled) return aUnsettled ? -1 : 1
    return (b.sub.timestamp ?? 0) - (a.sub.timestamp ?? 0)
  })
})

const reviewStats = computed(() => {
  let pending = 0
  let secondReview = 0
  let pendingAppeals = 0
  let approved = 0
  let rejected = 0
  let aiFlagged = 0
  let settled = 0
  for (const item of allQueueItems.value) {
    const st = item.sub.reviewStatus || 'PENDING_REVIEW'
    if (st === 'PENDING_REVIEW') pending += 1
    else if (st === 'PENDING_SECOND_REVIEW') secondReview += 1
    else if (st === 'APPROVED' || st === 'AUTO_ACCEPTED') approved += 1
    else if (st === 'REJECTED') rejected += 1
    if (item.isPendingAppeal) pendingAppeals += 1
    if (item.isAiFlagged) aiFlagged += 1
    if (item.task.settled || isClosedOrCompletedStatus(item.task.status) || st === 'APPROVED' || st === 'AUTO_ACCEPTED') {
      settled += 1
    }
  }
  return {
    total: allQueueItems.value.length,
    pending,
    secondReview,
    pendingAppeals,
    approved,
    rejected,
    aiFlagged,
    settled
  }
})

const segmentedOptions = computed<SegmentedOption[]>(() => [
  { value: 'ALL', label: '全部', badge: reviewStats.value.total },
  {
    value: 'PENDING',
    label: '待审/未结单',
    badge: reviewStats.value.pending + reviewStats.value.secondReview
  },
  { value: 'SECOND_REVIEW', label: '待二审', badge: reviewStats.value.secondReview },
  { value: 'APPEALS', label: '申诉待裁', badge: reviewStats.value.pendingAppeals },
  { value: 'AI_FLAGGED', label: 'AI 预警', badge: reviewStats.value.aiFlagged },
  { value: 'SETTLED', label: '已通过/结单', badge: reviewStats.value.settled }
])

const filteredQueueItems = computed<QueueSubmissionItem[]>(() => {
  let list = allQueueItems.value
  if (props.focusTaskId) {
    const focused = list.filter((item) => item.task.id === props.focusTaskId)
    if (focused.length > 0) {
      list = focused
    }
  }
  if (reviewFilter.value === 'PENDING') {
    return list.filter(
      (i) => i.isPending || (!i.task.settled && !isClosedOrCompletedStatus(i.task.status))
    )
  }
  if (reviewFilter.value === 'SECOND_REVIEW') {
    return list.filter((i) => i.sub.reviewStatus === 'PENDING_SECOND_REVIEW')
  }
  if (reviewFilter.value === 'APPEALS') {
    return list.filter((i) => i.isPendingAppeal)
  }
  if (reviewFilter.value === 'AI_FLAGGED') {
    return list.filter((i) => i.isAiFlagged)
  }
  if (reviewFilter.value === 'SETTLED') {
    return list.filter(
      (i) =>
        i.task.settled ||
        isClosedOrCompletedStatus(i.task.status) ||
        i.sub.reviewStatus === 'APPROVED' ||
        i.sub.reviewStatus === 'AUTO_ACCEPTED'
    )
  }
  return list
})

const activeIndex = computed<number>(() => {
  const list = filteredQueueItems.value
  if (list.length === 0) return -1
  if (selectedItemKey.value) {
    const idx = list.findIndex((item) => item.key === selectedItemKey.value)
    if (idx >= 0) return idx
  }
  return 0
})

const activeItem = computed<QueueSubmissionItem | null>(() => {
  const idx = activeIndex.value
  if (idx < 0) return null
  return filteredQueueItems.value[idx] ?? null
})

const activePhotoUrl = computed<string | null>(() => {
  if (!activeItem.value) return null
  if (activeExtraMediaUrl.value) return activeExtraMediaUrl.value
  return getSubmissionPhotoUrl(activeItem.value.task, activeItem.value.sub)
})

const activeExtraMediaUrls = computed<string[]>(() => {
  if (!activeItem.value) return []
  const ids = activeItem.value.sub.mediaIds ?? []
  if (ids.length <= 1) return []
  return ids.map((mid) => crowdosApi.getMediaUrl(mid))
})

const activeTaskCanSettle = computed<boolean>(() => {
  if (!activeItem.value) return false
  const t = activeItem.value.task
  return !t.settled && !isClosedOrCompletedStatus(t.status)
})

const activeTaskReadyToSettleBanner = computed<boolean>(() => {
  if (!activeItem.value) return false
  const t = activeItem.value.task
  if (t.settled || isClosedOrCompletedStatus(t.status)) return false
  const approvedCount =
    t.approvedSubmissionCount ??
    (t.submissions ?? []).filter(
      (s) => s.reviewStatus === 'APPROVED' || s.reviewStatus === 'AUTO_ACCEPTED'
    ).length
  return approvedCount > 0
})

// Auto-selection and newly-arrived resubmission handling
watch(
  () => props.focusTaskId,
  (id) => {
    if (id) {
      reviewFilter.value = 'ALL'
      const match = filteredQueueItems.value.find((i) => i.task.id === id)
      if (match) {
        selectedItemKey.value = match.key
        activeExtraMediaUrl.value = null
      }
    }
  }
)

watch(
  filteredQueueItems,
  (list) => {
    const currentPending = new Set(list.filter((i) => i.isPending).map((i) => i.key))
    const newlyArrivedPending = list.filter(
      (i) => i.isPending && !knownPendingKeys.value.has(i.key)
    )
    const isInitialLoad = knownPendingKeys.value.size === 0 && list.length > 0
    knownPendingKeys.value = currentPending

    if (list.length === 0) {
      selectedItemKey.value = null
      return
    }

    const currentExists =
      selectedItemKey.value !== null && list.some((i) => i.key === selectedItemKey.value)

    if (!currentExists || isInitialLoad) {
      // Pick newest pending/resubmitted submission first (already prioritized at top of sorted list)
      selectedItemKey.value = list[0].key
      activeExtraMediaUrl.value = null
      return
    }

    // If reviewer was viewing a REJECTED or settled submission and a fresh resubmission just arrived, focus it!
    if (newlyArrivedPending.length > 0 && selectedItemKey.value) {
      const currentItem = list.find((i) => i.key === selectedItemKey.value)
      if (
        currentItem &&
        (currentItem.sub.reviewStatus === 'REJECTED' ||
          currentItem.task.settled ||
          isClosedOrCompletedStatus(currentItem.task.status))
      ) {
        const sameTaskNew = newlyArrivedPending.find(
          (i) => i.task.id === currentItem.task.id
        )
        selectedItemKey.value = (sameTaskNew ?? newlyArrivedPending[0]).key
        activeExtraMediaUrl.value = null
      }
    }
  },
  { immediate: true }
)

watch(selectedItemKey, () => {
  activeExtraMediaUrl.value = null
})

function selectQueueItem(item: QueueSubmissionItem): void {
  selectedItemKey.value = item.key
}

function stepQueue(delta: number): void {
  const list = filteredQueueItems.value
  if (list.length === 0) return
  const nextIdx = (Math.max(0, activeIndex.value) + delta + list.length) % list.length
  selectedItemKey.value = list[nextIdx].key
}

function autoAdvanceAfterVerdict(reviewedTaskId: string, reviewedKey: string): void {
  const list = filteredQueueItems.value
  // 1. If the same task has another pending submission, advance to it immediately
  const nextInSameTask = list.find(
    (i) => i.task.id === reviewedTaskId && i.key !== reviewedKey && i.isPending
  )
  if (nextInSameTask) {
    selectedItemKey.value = nextInSameTask.key
    return
  }
  // 2. If the task is ready to settle (has approved submissions and isn't settled yet),
  //    stay on it so reviewer can immediately click "确认结单并发放奖励"
  const current = list.find((i) => i.key === reviewedKey)
  if (current) {
    const t = current.task
    const approvedCount =
      t.approvedSubmissionCount ??
      (t.submissions ?? []).filter(
        (s) => s.reviewStatus === 'APPROVED' || s.reviewStatus === 'AUTO_ACCEPTED'
      ).length
    if (!t.settled && !isClosedOrCompletedStatus(t.status) && approvedCount >= (t.minSubmissions || 1)) {
      return
    }
  }
  // 3. Otherwise advance to next pending submission across other tasks
  const nextAnyPending = list.find((i) => i.key !== reviewedKey && i.isPending)
  if (nextAnyPending) {
    selectedItemKey.value = nextAnyPending.key
  }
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
  for (const item of filteredQueueItems.value) {
    if (
      item.sub.submissionId &&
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
      `AI 预审完成：${Math.round(res.aiReviewScore)} 分（${getAiStatusMeta(res.aiReviewStatus).label}）`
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
    message.warning('请先勾选至少 1 份待审提交，或点「勾选 AI 推荐项」')
    return
  }
  batchBusy.value = true
  try {
    const res = await crowdosApi.batchReviewSubmissions({
      decision: 'APPROVE',
      reviewer: reviewerName.value,
      items
    })
    selectedSubKeys.value = []
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    message.success(
      `批量通过完成：成功 ${res.succeeded} 份${res.failed > 0 ? `，跳过/失败 ${res.failed} 份` : ''}`
    )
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
  if (filteredQueueItems.value.length === 0) return

  const key = e.key.toLowerCase()
  if (key === 'j' || e.key === 'ArrowDown') {
    e.preventDefault()
    stepQueue(1)
  } else if (key === 'k' || e.key === 'ArrowUp') {
    e.preventDefault()
    stepQueue(-1)
  } else if (key === 'a') {
    const cur = activeItem.value
    if (cur && !cur.task.settled && cur.sub.reviewStatus !== 'APPROVED') {
      e.preventDefault()
      void handleApproveSubmission(cur.task, cur.sub)
    }
  } else if (key === 'r') {
    const cur = activeItem.value
    if (cur && !cur.task.settled && cur.sub.reviewStatus !== 'REJECTED') {
      e.preventDefault()
      openRejectModal(cur.task, cur.sub)
    }
  } else if (e.code === 'Space') {
    const cur = activeItem.value
    if (cur) {
      const url = activePhotoUrl.value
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
  return Boolean(sub.goldEvaluated) || (sub.goldPassed !== null && sub.goldPassed !== undefined)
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
  const fallback = task.mediaAttachments.find((m) => m.participantId === sub.participantId)
  return fallback ? crowdosApi.getMediaUrl(fallback.id) : null
}

function openPhotoPreview(task: LiveTaskView, sub: TaskSubmission, url: string): void {
  const media = findMediaItem(task, sub.mediaId)
  const workerName = getWorkerName(sub.participantId)
  const tags: NonNullable<PhotoPreviewPayload['metaTags']> = [
    { label: `提交人：${workerName}`, type: 'info' },
    {
      label: getReviewStatusMeta(sub.reviewStatus).label,
      type: getReviewStatusMeta(sub.reviewStatus).type
    }
  ]
  if (sub.distanceWarning && sub.distanceToTask != null) {
    tags.push({
      label: `异地风险：距任务点 ${sub.distanceToTask.toFixed(1)} m`,
      type: 'error'
    })
  } else if (sub.distanceToTask != null) {
    tags.push({
      label: `距任务点 ${sub.distanceToTask.toFixed(1)} m`,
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
      message.success(`已支持 ${getWorkerName(sub.participantId)} 的申诉，改判通过并恢复信誉分`)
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
  const reviewedKey = subSelectionKey(task.id, sub.submissionId)
  const wasSecondReview = sub.reviewStatus === 'PENDING_SECOND_REVIEW'
  busyKey.value = `approve-${sub.submissionId}`
  try {
    await crowdosApi.reviewSubmission(task.id, sub.submissionId, {
      decision: 'APPROVE',
      reviewer: reviewerName.value
    })
    await Promise.all([store.refreshSnapshot(), store.refreshWorkerProfiles()])
    if (wasSecondReview) {
      message.success(`二审终审通过：${getWorkerName(sub.participantId)} 的提交已生效`)
    } else if (task.requireSecondReview) {
      message.info(`一审已通过：${getWorkerName(sub.participantId)} 的提交已进入「待二审」复核队列`)
    } else {
      message.success(`已审核通过 ${getWorkerName(sub.participantId)} 的提交`)
    }
    autoAdvanceAfterVerdict(task.id, reviewedKey)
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
  const reviewedKey = subSelectionKey(task.id, sub.submissionId)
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
    autoAdvanceAfterVerdict(task.id, reviewedKey)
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
    message.success(`任务「${task.title}」已确认结单并发放奖励`)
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

function formatDistanceLabel(sub: TaskSubmission): string | null {
  if (sub.distanceMeters != null) return `${Math.round(sub.distanceMeters)} m`
  if (sub.distanceToTask != null) return `${sub.distanceToTask.toFixed(1)} m`
  return null
}

function handleFilterUpdate(val: string): void {
  reviewFilter.value = val as ReviewFilterKey
}
</script>

<template>
  <div class="space-y-4">
    <!-- Top Review Studio Command Bar -->
    <div class="crowdos-surface-card p-3.5 sm:p-4 space-y-3">
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div class="flex flex-wrap items-center gap-2.5 min-w-0">
          <GlidingSegmented
            :model-value="reviewFilter"
            :options="segmentedOptions"
            size="sm"
            aria-label="审核队列筛选"
            @update:model-value="handleFilterUpdate"
          />
          <NTag
            v-if="props.focusTaskId"
            size="small"
            type="info"
            round
            closable
            @close="emit('clear-focus')"
          >
            聚焦任务 {{ props.focusTaskId }}
          </NTag>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <div class="hidden xl:flex items-center gap-1.5 text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mr-1">
            <kbd class="px-1.5 py-0.5 rounded-md bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">A</kbd>
            <span>通过</span>
            <kbd class="px-1.5 py-0.5 rounded-md bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">R</kbd>
            <span>驳回</span>
            <kbd class="px-1.5 py-0.5 rounded-md bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">J/K</kbd>
            <span>切换</span>
          </div>
          <NButton size="small" secondary @click="emit('open-vlm-config')">
            <template #icon><SlidersHorizontal class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            AI 预审配置
          </NButton>
          <NButton size="small" secondary @click="store.refreshSnapshot()">
            <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            刷新
          </NButton>
        </div>
      </div>

      <!-- Batch QA Action Strip -->
      <div class="flex flex-wrap items-center justify-between gap-2 pt-2.5 border-t border-[var(--crowdos-border)]">
        <div class="flex flex-wrap items-center gap-2">
          <NButton size="tiny" secondary type="info" @click="selectAllAiRecommended">
            <template #icon><Sparkles class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            勾选 AI 推荐项
          </NButton>
          <NButton
            size="tiny"
            type="success"
            :disabled="selectedSubKeys.length === 0"
            :loading="batchBusy"
            @click="handleBatchApprove"
          >
            <template #icon><CheckCheck class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
            批量通过 ({{ selectedSubKeys.length }})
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

        <div class="flex flex-wrap items-center gap-3 text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
          <span>待初审 <strong class="text-amber-600 dark:text-amber-400">{{ reviewStats.pending }}</strong></span>
          <span>待二审 <strong class="text-blue-600 dark:text-blue-400">{{ reviewStats.secondReview }}</strong></span>
          <span>申诉 <strong class="text-violet-600 dark:text-violet-400">{{ reviewStats.pendingAppeals }}</strong></span>
          <span>已通过 <strong class="text-emerald-600 dark:text-emerald-400">{{ reviewStats.approved }}</strong></span>
          <span>已驳回 <strong class="text-[var(--crowdos-text)]">{{ reviewStats.rejected }}</strong></span>
        </div>
      </div>
    </div>

    <!-- Empty State -->
    <div v-if="filteredQueueItems.length === 0" class="crowdos-surface-card p-12 flex flex-col items-center justify-center text-center">
      <div class="w-12 h-12 rounded-2xl bg-[var(--crowdos-surface-muted)] flex items-center justify-center text-[var(--crowdos-text-muted)] mb-3">
        <CheckCircle2 class="w-6 h-6" :stroke-width="1.75" />
      </div>
      <NEmpty
        description="当前筛选下暂无待审核或已上报的实景提交。待采集员上传照片或数据后，将自动进入审核队列。"
      />
    </div>

    <!-- Scale AI / Roboflow 3-Panel Studio -->
    <div v-else class="grid grid-cols-1 lg:grid-cols-12 gap-5 items-start">
      <!-- LEFT PANEL (3 cols): Scrollable Submission Queue -->
      <div class="lg:col-span-3 crowdos-surface-card overflow-hidden flex flex-col">
        <div class="px-4 py-3 border-b border-[var(--crowdos-border)] flex items-center justify-between gap-2">
          <div class="flex items-center gap-2 min-w-0">
            <Layers class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
            <span class="text-xs font-semibold text-[var(--crowdos-text)] truncate">
              提交队列 ({{ filteredQueueItems.length }})
            </span>
          </div>
          <div class="flex items-center gap-1 shrink-0">
            <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mr-1">
              {{ activeIndex + 1 }}/{{ filteredQueueItems.length }}
            </span>
            <NButton size="tiny" quaternary circle title="上一份 (K)" @click="stepQueue(-1)">
              <template #icon><ChevronLeft class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
            </NButton>
            <NButton size="tiny" quaternary circle title="下一份 (J)" @click="stepQueue(1)">
              <template #icon><ChevronRight class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
            </NButton>
          </div>
        </div>

        <NScrollbar class="max-h-[680px]">
          <div class="p-2.5 space-y-2">
            <div
              v-for="item in filteredQueueItems"
              :key="item.key"
              class="p-3 rounded-xl border transition-all cursor-pointer space-y-2"
              :class="
                activeItem?.key === item.key
                  ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)] shadow-sm'
                  : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:border-blue-500/35 hover:bg-[var(--crowdos-surface-muted)]/60'
              "
              @click="selectQueueItem(item)"
            >
              <!-- Row 1: Checkbox + Worker Name + Status -->
              <div class="flex items-center justify-between gap-2">
                <div class="flex items-center gap-2 min-w-0">
                  <NCheckbox
                    v-if="
                      item.sub.submissionId &&
                      !item.task.settled &&
                      !isClosedOrCompletedStatus(item.task.status) &&
                      item.sub.reviewStatus !== 'APPROVED'
                    "
                    size="small"
                    :checked="selectedSubKeys.includes(item.key)"
                    @click.stop
                    @update:checked="(v) => toggleSubSelected(item.task.id, item.sub.submissionId, v)"
                  />
                  <span class="text-xs font-semibold text-[var(--crowdos-text)] truncate">
                    {{ getWorkerName(item.sub.participantId) }}
                  </span>
                </div>
                <NTag
                  size="tiny"
                  round
                  :type="getReviewStatusMeta(item.sub.reviewStatus).type"
                  :bordered="false"
                >
                  {{ getReviewStatusMeta(item.sub.reviewStatus).label }}
                </NTag>
              </div>

              <!-- Row 2: Task Title -->
              <div class="text-xs text-[var(--crowdos-text-muted)] truncate">
                {{ item.task.title }}
              </div>

              <!-- Row 3: VLM Score, BBox Count, Appeal/Risk Badges & Time -->
              <div class="flex items-center justify-between gap-1.5 flex-wrap pt-0.5">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <NTag
                    v-if="item.isPendingAppeal"
                    size="tiny"
                    round
                    type="warning"
                  >
                    申诉待裁
                  </NTag>
                  <NTag
                    v-if="item.sub.aiReviewScore != null"
                    size="tiny"
                    round
                    :type="getAiStatusMeta(item.sub.aiReviewStatus).type"
                    :bordered="false"
                    class="crowdos-mono"
                  >
                    AI {{ Math.round(item.sub.aiReviewScore) }}
                  </NTag>
                  <span
                    v-if="getSubmissionPhotoUrl(item.task, item.sub)"
                    class="inline-flex items-center gap-0.5 text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono"
                  >
                    <Crosshair class="w-3 h-3" :stroke-width="1.8" />
                    {{ getAnnotationCount(item.sub) }}
                  </span>
                  <span
                    v-if="item.sub.distanceWarning || item.sub.duplicateMediaId"
                    class="inline-flex items-center text-rose-500"
                    title="存在防作弊预警"
                  >
                    <AlertTriangle class="w-3.5 h-3.5" :stroke-width="1.85" />
                  </span>
                </div>
                <span class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">
                  {{ formatShortTime(item.sub.timestamp) }}
                </span>
              </div>
            </div>
          </div>
        </NScrollbar>
      </div>

      <!-- CENTER STAGE (5 cols): Large Inline 2D Annotation Photo Canvas + Submission Payload -->
      <div class="lg:col-span-5">
        <Transition name="crowdos-stage-swap" mode="out-in">
          <div
            v-if="activeItem"
            :key="activeItem.key"
            class="crowdos-surface-card p-4 sm:p-5 space-y-4"
          >
            <!-- Stage Header -->
            <div class="flex items-start justify-between gap-3 flex-wrap">
              <div class="min-w-0 flex-1 space-y-1">
                <div class="flex items-center gap-2 flex-wrap">
                  <h2 class="text-[15px] font-semibold text-[var(--crowdos-text)] m-0 truncate">
                    {{ activeItem.task.title }}
                  </h2>
                  <NTag size="tiny" :type="getTaskStatusMeta(activeItem.task.status).type" round>
                    {{ getTaskStatusMeta(activeItem.task.status).label }}
                  </NTag>
                  <NTag
                    v-if="isManualReviewTask(activeItem.task)"
                    size="tiny"
                    type="info"
                    :bordered="false"
                    round
                  >
                    人工审图验收
                  </NTag>
                  <NTag
                    v-else
                    size="tiny"
                    :type="getVerificationModeMeta(activeItem.task.verificationMode).type"
                    :bordered="false"
                    round
                  >
                    {{ getVerificationModeMeta(activeItem.task.verificationMode).shortLabel }}
                  </NTag>
                  <NTag
                    v-if="activeItem.task.requireSecondReview"
                    size="tiny"
                    type="info"
                    round
                    :bordered="false"
                  >
                    双审
                  </NTag>
                  <NTag v-if="activeItem.task.goldStandard" size="tiny" type="warning" round>
                    暗桩题
                  </NTag>
                  <NTag
                    v-if="getMinWorkerTierBadge(activeItem.task.minWorkerTier)"
                    size="tiny"
                    :type="getMinWorkerTierBadge(activeItem.task.minWorkerTier)!.type"
                    :bordered="false"
                    round
                  >
                    {{ getMinWorkerTierBadge(activeItem.task.minWorkerTier)!.label }}
                  </NTag>
                  <NTag v-if="activeItem.task.settled" size="tiny" type="success" :bordered="false" round>
                    已结单发奖
                  </NTag>
                </div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap gap-x-3 gap-y-0.5">
                  <span>{{ activeItem.task.id }}</span>
                  <span>围栏 {{ activeItem.task.geofenceMeters ? `${Math.round(activeItem.task.geofenceMeters)}m` : `R=${activeItem.task.radius}` }}</span>
                  <span>奖励池 ¥{{ activeItem.task.rewardPool }}</span>
                  <span>提交 {{ activeItem.task.submissions?.length ?? activeItem.task.submissionCount }}/{{ activeItem.task.minSubmissions }}</span>
                </div>
              </div>
            </div>

            <!-- Ready-to-Settle Gentle Banner -->
            <div
              v-if="activeTaskReadyToSettleBanner"
              class="px-3.5 py-2.5 rounded-xl border border-emerald-500/30 bg-emerald-500/10 flex flex-wrap items-center justify-between gap-2 text-xs"
            >
              <span class="inline-flex items-center gap-1.5 text-emerald-700 dark:text-emerald-300 font-medium">
                <CheckCircle2 class="w-4 h-4 shrink-0" :stroke-width="1.85" />
                该任务已有 {{ activeItem.task.approvedSubmissionCount ?? 1 }} 份通过审核，可在右下角确认结单并发放奖励
              </span>
            </div>

            <!-- Inline 2D Bounding-Box Annotation Canvas (for Photo Submissions) -->
            <template v-if="activePhotoUrl">
              <ImageAnnotatorCanvas
                :task-id="activeItem.task.id"
                :submission="activeItem.sub"
                :image-url="activePhotoUrl"
                :suggested-labels="activeItem.task.annotationLabels ?? []"
                :compact="true"
                :enable-keyboard="!rejectModalOpen && !closeModalOpen && !annotatorOpen"
                :show-fullscreen-trigger="true"
                @saved="handleAnnotationsSaved"
                @open-lightbox="openPhotoPreview(activeItem.task, activeItem.sub, activePhotoUrl!)"
                @open-fullscreen="openAnnotatorModal(activeItem.task, activeItem.sub, activePhotoUrl!)"
              />

              <!-- Extra Photos Strip when submission has multiple photos -->
              <div
                v-if="activeExtraMediaUrls.length > 1"
                class="flex items-center gap-2 overflow-x-auto pb-1"
              >
                <span class="text-[11px] text-[var(--crowdos-text-muted)] shrink-0 inline-flex items-center gap-1">
                  <ImageIcon class="w-3.5 h-3.5" :stroke-width="1.8" />
                  多图 ({{ activeExtraMediaUrls.length }})
                </span>
                <button
                  v-for="(url, idx) in activeExtraMediaUrls"
                  :key="url"
                  type="button"
                  class="w-14 h-12 rounded-lg overflow-hidden border-2 p-0 bg-transparent cursor-pointer shrink-0 transition-all"
                  :class="
                    activePhotoUrl === url
                      ? 'border-[var(--crowdos-accent)] ring-2 ring-blue-500/20'
                      : 'border-[var(--crowdos-border)] opacity-75 hover:opacity-100'
                  "
                  @click="activeExtraMediaUrl = url"
                >
                  <img :src="url" :alt="`照片 ${idx + 1}`" class="w-full h-full object-cover" />
                </button>
              </div>
            </template>

            <!-- Text / Numeric / Categorical Reading Stage (for Non-Photo Submissions) -->
            <div
              v-else
              class="rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] p-6 space-y-4 min-h-[240px] flex flex-col justify-center"
            >
              <div class="flex flex-wrap items-center gap-3">
                <div
                  v-if="activeItem.sub.numericValue !== null && activeItem.sub.numericValue !== undefined"
                  class="px-4 py-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]"
                >
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] flex items-center gap-1">
                    <Hash class="w-3.5 h-3.5" :stroke-width="1.8" />
                    采集数值读数
                  </div>
                  <div class="text-2xl font-bold crowdos-mono text-[var(--crowdos-accent)] mt-0.5">
                    {{ activeItem.sub.numericValue }}
                  </div>
                </div>
                <div
                  v-if="activeItem.sub.categoryValue"
                  class="px-4 py-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]"
                >
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] flex items-center gap-1">
                    <TagIcon class="w-3.5 h-3.5" :stroke-width="1.8" />
                    分类标注结果
                  </div>
                  <div class="text-lg font-semibold text-[var(--crowdos-text)] mt-0.5">
                    {{ activeItem.sub.categoryValue }}
                  </div>
                </div>
              </div>

              <div v-if="activeItem.sub.payload" class="space-y-1">
                <div class="text-[11px] font-medium text-[var(--crowdos-text-muted)] flex items-center gap-1">
                  <FileText class="w-3.5 h-3.5" :stroke-width="1.8" />
                  现场采集说明
                </div>
                <p class="m-0 text-sm text-[var(--crowdos-text)] leading-relaxed whitespace-pre-wrap break-words">
                  {{ activeItem.sub.payload }}
                </p>
              </div>
              <div
                v-else-if="activeItem.sub.numericValue == null && !activeItem.sub.categoryValue"
                class="text-xs text-[var(--crowdos-text-muted)]"
              >
                该提交暂无附带照片或文本备注，请结合右侧表单回答与防作弊记录进行审核。
              </div>
            </div>

            <!-- Submission Metadata & Caption Details Card -->
            <div
              class="p-3.5 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2.5 text-xs"
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <div class="flex items-center gap-2 flex-wrap">
                  <span class="inline-flex items-center gap-1.5 font-semibold text-[var(--crowdos-text)]">
                    <User class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
                    {{ getWorkerName(activeItem.sub.participantId) }}
                  </span>
                  <NTag
                    v-if="getWorkerTierForSubmission(activeItem.sub.participantId)"
                    size="tiny"
                    round
                    :type="getWorkerTierForSubmission(activeItem.sub.participantId)!.type"
                    :bordered="false"
                  >
                    {{ getWorkerTierForSubmission(activeItem.sub.participantId)!.shortLabel }}
                  </NTag>
                  <NTag
                    v-if="getWorkerCredibility(activeItem.sub.participantId) !== null"
                    size="tiny"
                    :bordered="false"
                    class="crowdos-mono"
                  >
                    信誉 {{ getWorkerCredibility(activeItem.sub.participantId) }}
                  </NTag>
                  <NTag
                    v-if="activeItem.sub.payoutBatchId"
                    size="tiny"
                    round
                    type="success"
                    :bordered="false"
                    class="crowdos-mono"
                  >
                    批次 {{ activeItem.sub.payoutBatchId.slice(0, 10) }}
                  </NTag>
                </div>
                <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                  {{ formatShortTime(activeItem.sub.timestamp) }}
                </span>
              </div>

              <!-- Numeric / Category / Payload Summary (always shown for photo submissions too) -->
              <div
                v-if="
                  activePhotoUrl &&
                  (activeItem.sub.numericValue != null ||
                    activeItem.sub.categoryValue ||
                    activeItem.sub.payload)
                "
                class="space-y-1.5 pt-1.5 border-t border-[var(--crowdos-border)]"
              >
                <div class="flex flex-wrap items-center gap-3">
                  <span v-if="activeItem.sub.numericValue != null">
                    <span class="text-[var(--crowdos-text-muted)]">采集数值：</span>
                    <strong class="crowdos-mono text-[var(--crowdos-accent)]">
                      {{ activeItem.sub.numericValue }}
                    </strong>
                  </span>
                  <span v-if="activeItem.sub.categoryValue">
                    <span class="text-[var(--crowdos-text-muted)]">分类标注：</span>
                    <NTag size="tiny" type="info" :bordered="false">
                      {{ activeItem.sub.categoryValue }}
                    </NTag>
                  </span>
                </div>
                <div
                  v-if="activeItem.sub.payload"
                  class="text-[var(--crowdos-text)] leading-relaxed break-words"
                >
                  <span class="text-[var(--crowdos-text-muted)]">现场说明：</span>
                  {{ activeItem.sub.payload }}
                </div>
              </div>

              <!-- Coordinates Strip -->
              <div
                v-if="
                  (activeItem.sub.submittedLat != null && activeItem.sub.submittedLng != null) ||
                  (activeItem.sub.submittedX != null && activeItem.sub.submittedY != null)
                "
                class="flex flex-wrap items-center gap-3 text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono pt-1 border-t border-[var(--crowdos-border)]"
              >
                <span
                  v-if="activeItem.sub.submittedLat != null && activeItem.sub.submittedLng != null"
                  class="inline-flex items-center gap-1"
                >
                  <MapPin class="w-3 h-3" :stroke-width="1.8" />
                  WGS84: {{ activeItem.sub.submittedLat.toFixed(5) }}, {{ activeItem.sub.submittedLng.toFixed(5) }}
                </span>
                <span v-else-if="activeItem.sub.submittedX != null && activeItem.sub.submittedY != null">
                  上报坐标：({{ activeItem.sub.submittedX.toFixed(1) }}, {{ activeItem.sub.submittedY.toFixed(1) }})
                </span>
              </div>
            </div>
          </div>
        </Transition>
      </div>

      <!-- RIGHT INSPECTOR (4 cols): VLM Pre-Review + Forensics + Dynamic Form + Appeals + Pinned Verdict Bar -->
      <div
        v-if="activeItem"
        class="lg:col-span-4 crowdos-surface-card overflow-hidden flex flex-col"
      >
        <div class="px-4 py-3 border-b border-[var(--crowdos-border)] flex items-center justify-between gap-2">
          <div class="flex items-center gap-2">
            <ShieldCheck class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
            <span class="text-xs font-semibold text-[var(--crowdos-text)]">质检分析与裁决</span>
          </div>
          <NTag
            size="tiny"
            round
            :type="getReviewStatusMeta(activeItem.sub.reviewStatus).type"
          >
            {{ getReviewStatusMeta(activeItem.sub.reviewStatus).label }}
          </NTag>
        </div>

        <!-- Scrollable Inspector Cards -->
        <NScrollbar class="max-h-[540px]">
          <div class="p-4 space-y-4">
            <!-- 1. VLM Visual Pre-Review Card -->
            <div class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] space-y-2.5">
              <div class="flex items-center justify-between gap-2">
                <div class="flex items-center gap-1.5">
                  <Eye class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
                  <span class="text-xs font-semibold text-[var(--crowdos-text)]">VLM 视觉预审</span>
                  <NTag
                    size="tiny"
                    round
                    :type="getAiStatusMeta(activeItem.sub.aiReviewStatus).type"
                    :bordered="false"
                  >
                    {{ getAiStatusMeta(activeItem.sub.aiReviewStatus).label }}
                  </NTag>
                </div>
                <NButton
                  v-if="activeItem.sub.submissionId"
                  size="tiny"
                  secondary
                  :loading="busyKey === `ai-${activeItem.sub.submissionId}`"
                  @click="handleRunAiReview(activeItem.task, activeItem.sub)"
                >
                  <template #icon><RefreshCw class="w-3 h-3" :stroke-width="1.8" /></template>
                  {{ activeItem.sub.aiReviewStatus ? 'AI 重审' : '运行 AI 预审' }}
                </NButton>
              </div>

              <div v-if="activeItem.sub.aiReviewScore != null" class="space-y-1">
                <div class="flex items-center justify-between text-[11px] crowdos-mono">
                  <span class="text-[var(--crowdos-text-muted)]">综合质量评分</span>
                  <strong class="text-[var(--crowdos-text)]">{{ Math.round(activeItem.sub.aiReviewScore) }} / 100</strong>
                </div>
                <NProgress
                  type="line"
                  :percentage="Math.min(100, Math.max(0, Math.round(activeItem.sub.aiReviewScore)))"
                  :status="
                    activeItem.sub.aiReviewStatus === 'RECOMMEND_APPROVE'
                      ? 'success'
                      : activeItem.sub.aiReviewStatus === 'RECOMMEND_REJECT'
                        ? 'error'
                        : 'warning'
                  "
                  :height="6"
                  :show-indicator="false"
                />
              </div>

              <p
                v-if="activeItem.sub.aiReviewSummary"
                class="m-0 text-xs text-[var(--crowdos-text-muted)] leading-relaxed break-words"
              >
                {{ activeItem.sub.aiReviewSummary }}
              </p>
              <p v-else class="m-0 text-[11px] text-[var(--crowdos-text-muted)]">
                暂未执行 AI 视觉预审，可点击右上角即时触发评估。
              </p>
            </div>

            <!-- 2. Anti-Cheat Forensics Checklist -->
            <div class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-2.5">
              <div class="flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
                <ShieldAlert class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
                防作弊与现场核验清单
              </div>

              <div class="space-y-2 text-xs">
                <!-- GPS Distance -->
                <div
                  class="flex items-start justify-between gap-2 p-2.5 rounded-xl border"
                  :class="
                    activeItem.sub.distanceWarning
                      ? 'border-rose-500/40 bg-rose-500/10 text-rose-700 dark:text-rose-300'
                      : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 text-[var(--crowdos-text)]'
                  "
                >
                  <span class="inline-flex items-center gap-1.5 font-medium">
                    <MapPin class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
                    GPS 围栏距离
                  </span>
                  <span class="crowdos-mono text-right">
                    <template v-if="activeItem.sub.distanceWarning">
                      异地风险 · 距任务点 {{ formatDistanceLabel(activeItem.sub) || '?' }}
                    </template>
                    <template v-else-if="formatDistanceLabel(activeItem.sub)">
                      {{ formatDistanceLabel(activeItem.sub) }}（围栏内）
                    </template>
                    <template v-else>未上报 GPS</template>
                  </span>
                </div>

                <!-- EXIF Device & Timestamp -->
                <div
                  class="flex items-start justify-between gap-2 p-2.5 rounded-xl border"
                  :class="
                    activeItem.sub.stalePhotoWarning || activeItem.sub.antiCheatFlags?.includes('STALE_PHOTO')
                      ? 'border-amber-500/40 bg-amber-500/10 text-amber-700 dark:text-amber-300'
                      : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 text-[var(--crowdos-text)]'
                  "
                >
                  <span class="inline-flex items-center gap-1.5 font-medium">
                    <Camera class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
                    EXIF / 拍摄时效
                  </span>
                  <span class="text-right">
                    <template v-if="activeItem.sub.stalePhotoWarning || activeItem.sub.antiCheatFlags?.includes('STALE_PHOTO')">
                      疑似历史旧图
                    </template>
                    <template v-else-if="activeItem.sub.exifSource === 'EXIF_VERIFIED'">
                      已核验{{ activeItem.sub.exifDevice ? ` · ${activeItem.sub.exifDevice}` : '' }}
                    </template>
                    <template v-else>常规上报</template>
                  </span>
                </div>

                <!-- SHA-256 Duplicate Check -->
                <div
                  class="flex items-start justify-between gap-2 p-2.5 rounded-xl border"
                  :class="
                    activeItem.sub.duplicateMediaId || activeItem.sub.antiCheatFlags?.includes('DUPLICATE_IMAGE')
                      ? 'border-rose-500/40 bg-rose-500/10 text-rose-700 dark:text-rose-300'
                      : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 text-[var(--crowdos-text)]'
                  "
                >
                  <span class="inline-flex items-center gap-1.5 font-medium">
                    <Copy class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
                    SHA-256 重复图检测
                  </span>
                  <span class="text-right">
                    <template v-if="activeItem.sub.duplicateMediaId || activeItem.sub.antiCheatFlags?.includes('DUPLICATE_IMAGE')">
                      重复告警{{ activeItem.sub.duplicateTaskId ? ` (${activeItem.sub.duplicateTaskId})` : '' }}
                    </template>
                    <template v-else>唯一原图</template>
                  </span>
                </div>

                <!-- Gold Standard Grading -->
                <div
                  v-if="isGoldGraded(activeItem.sub)"
                  class="flex items-start justify-between gap-2 p-2.5 rounded-xl border"
                  :class="
                    activeItem.sub.goldPassed
                      ? 'border-emerald-500/35 bg-emerald-500/10 text-emerald-700 dark:text-emerald-300'
                      : 'border-rose-500/40 bg-rose-500/10 text-rose-700 dark:text-rose-300'
                  "
                >
                  <span class="inline-flex items-center gap-1.5 font-medium">
                    <Award class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
                    暗桩质检判分
                  </span>
                  <span class="crowdos-mono font-semibold">
                    {{ activeItem.sub.goldPassed ? '通过' : '未通过' }} · {{ getGoldScoreDisplay(activeItem.sub) }} 分
                  </span>
                </div>
              </div>
            </div>

            <!-- 3. Structured Dynamic Form Answers -->
            <div
              v-if="activeItem.sub.formAnswers && Object.keys(activeItem.sub.formAnswers).length > 0"
              class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-2"
            >
              <div class="text-xs font-semibold text-[var(--crowdos-text)]">结构化表单回答</div>
              <div class="grid grid-cols-1 gap-1.5">
                <div
                  v-for="(ansVal, ansKey) in activeItem.sub.formAnswers"
                  :key="String(ansKey)"
                  class="flex items-start justify-between gap-2 px-2.5 py-1.5 rounded-xl bg-[var(--crowdos-surface-muted)] text-xs"
                >
                  <span class="text-[var(--crowdos-text-muted)] shrink-0">{{ ansKey }}</span>
                  <span class="font-medium text-[var(--crowdos-text)] text-right break-words">
                    {{ Array.isArray(ansVal) ? ansVal.join(' / ') : String(ansVal) }}
                  </span>
                </div>
              </div>
            </div>

            <!-- 4. TRO Consensus Preview (ONLY for TRO_CONSENSUS tasks) -->
            <div
              v-if="normalizeVerificationMode(activeItem.task.verificationMode) === 'TRO_CONSENSUS'"
              class="p-3.5 rounded-2xl border border-blue-500/25 bg-[var(--crowdos-accent-soft)] space-y-2.5"
            >
              <div class="flex items-center justify-between gap-2">
                <span class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-accent)]">
                  <FlaskConical class="w-3.5 h-3.5" :stroke-width="1.8" />
                  群体真值发现 (TRO)
                </span>
                <NButton
                  v-if="activeTaskCanSettle"
                  size="tiny"
                  type="info"
                  secondary
                  :loading="busyKey === `preview-${activeItem.task.id}`"
                  @click="handlePreviewTruth(activeItem.task)"
                >
                  试算真值（仅预览）
                </NButton>
              </div>

              <template v-if="activeItem.task.lastTruthPreview || activeItem.task.qualityReport">
                <div class="text-xs text-[var(--crowdos-text)] flex flex-wrap gap-x-4 gap-y-1">
                  <span>
                    聚合真值：
                    <strong class="crowdos-mono text-[var(--crowdos-accent)]">
                      {{
                        (activeItem.task.lastTruthPreview?.qualityReport ?? activeItem.task.qualityReport)
                          ?.aggregatedNumericTruth !== null &&
                        (activeItem.task.lastTruthPreview?.qualityReport ?? activeItem.task.qualityReport)
                          ?.aggregatedNumericTruth !== undefined
                          ? (
                              activeItem.task.lastTruthPreview?.qualityReport ?? activeItem.task.qualityReport
                            )!.aggregatedNumericTruth!.toFixed(2)
                          : ((activeItem.task.lastTruthPreview?.qualityReport ?? activeItem.task.qualityReport)
                              ?.aggregatedCategoryTruth ?? '已收敛')
                      }}
                    </strong>
                  </span>
                  <span>
                    置信度：
                    <strong class="crowdos-mono">
                      {{
                        (
                          ((activeItem.task.lastTruthPreview?.qualityReport ?? activeItem.task.qualityReport)
                            ?.confidence ?? 0) * 100
                        ).toFixed(0)
                      }}%
                    </strong>
                  </span>
                </div>

                <div
                  v-if="
                    Object.keys(
                      (activeItem.task.lastTruthPreview?.qualityReport ?? activeItem.task.qualityReport)
                        ?.participantQualityScores ?? {}
                    ).length > 0
                  "
                  class="space-y-1 pt-1"
                >
                  <div
                    v-for="(weight, pid) in (
                      activeItem.task.lastTruthPreview?.qualityReport ?? activeItem.task.qualityReport
                    )?.participantQualityScores"
                    :key="pid"
                    class="flex items-center gap-2 text-[11px]"
                  >
                    <span class="w-20 truncate font-medium">{{ getWorkerName(String(pid)) }}</span>
                    <NProgress
                      type="line"
                      :percentage="Math.min(100, Math.round(Number(weight) * 100))"
                      :height="5"
                      :show-indicator="false"
                      class="flex-1"
                    />
                    <span class="crowdos-mono w-9 text-right">{{ (Number(weight) * 100).toFixed(0) }}%</span>
                  </div>
                </div>
              </template>
              <p v-else class="m-0 text-[11px] text-[var(--crowdos-text-muted)]">
                点击「试算真值（仅预览）」可在不关单的情况下预览聚合真值与工人可靠度权重。
              </p>
            </div>

            <!-- 5. Review History Banners -->
            <div
              v-if="activeItem.sub.reviewStatus === 'PENDING_SECOND_REVIEW'"
              class="p-3 rounded-xl bg-blue-500/10 border border-blue-500/25 text-xs text-blue-700 dark:text-blue-300"
            >
              一审已通过，等待二审复核终审
              <span v-if="activeItem.sub.firstReviewedBy"> · 一审人：{{ activeItem.sub.firstReviewedBy }}</span>
              <span v-if="activeItem.sub.firstReviewedAt"> · {{ formatShortTime(activeItem.sub.firstReviewedAt) }}</span>
            </div>

            <div
              v-if="activeItem.sub.reviewStatus === 'APPROVED' || activeItem.sub.reviewStatus === 'REJECTED'"
              class="p-3 rounded-xl text-xs border"
              :class="
                activeItem.sub.reviewStatus === 'APPROVED'
                  ? 'bg-emerald-500/10 border-emerald-500/25 text-emerald-700 dark:text-emerald-300'
                  : 'bg-rose-500/10 border-rose-500/25 text-rose-700 dark:text-rose-300'
              "
            >
              <div class="font-medium">
                {{ activeItem.sub.reviewStatus === 'APPROVED' ? '已审核通过' : '已驳回重采' }}
                <span v-if="activeItem.sub.reviewedBy"> · {{ activeItem.sub.reviewedBy }}</span>
                <span v-if="activeItem.sub.reviewedAt"> · {{ formatShortTime(activeItem.sub.reviewedAt) }}</span>
              </div>
              <div v-if="activeItem.sub.reviewReason" class="mt-1 opacity-90">
                备注/原因：{{ activeItem.sub.reviewReason }}
              </div>
            </div>

            <!-- 6. Worker Appeal Adjudication Box -->
            <div
              v-if="
                getNormalizedAppealStatus(activeItem.sub) === 'PENDING' ||
                getNormalizedAppealStatus(activeItem.sub) === 'UPHELD' ||
                getNormalizedAppealStatus(activeItem.sub) === 'DENIED'
              "
              class="p-3.5 rounded-2xl border space-y-2.5 text-xs"
              :class="
                getNormalizedAppealStatus(activeItem.sub) === 'PENDING'
                  ? 'bg-amber-500/10 border-amber-500/35'
                  : getNormalizedAppealStatus(activeItem.sub) === 'UPHELD'
                    ? 'bg-emerald-500/10 border-emerald-500/30'
                    : 'bg-rose-500/10 border-rose-500/30'
              "
            >
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <div class="flex items-center gap-1.5">
                  <Scale class="w-4 h-4 text-amber-600 dark:text-amber-400" :stroke-width="1.8" />
                  <strong class="text-[var(--crowdos-text)]">采集员申诉裁决</strong>
                  <NTag
                    v-if="getAppealStatusMeta(activeItem.sub.appealStatus)"
                    size="tiny"
                    round
                    :type="getAppealStatusMeta(activeItem.sub.appealStatus)!.type"
                  >
                    {{ getAppealStatusMeta(activeItem.sub.appealStatus)!.label }}
                  </NTag>
                </div>
                <span v-if="activeItem.sub.appealedAt" class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">
                  {{ formatShortTime(activeItem.sub.appealedAt) }}
                </span>
              </div>

              <div class="text-[var(--crowdos-text)] break-words">
                <span class="text-[var(--crowdos-text-muted)]">申诉理由：</span>
                {{ activeItem.sub.appealReason || '（未填写具体理由）' }}
              </div>

              <div
                v-if="getNormalizedAppealStatus(activeItem.sub) !== 'PENDING'"
                class="text-[11px] text-[var(--crowdos-text-muted)] space-y-0.5"
              >
                <div v-if="activeItem.sub.appealResolutionNote">
                  裁决说明：<strong class="text-[var(--crowdos-text)]">{{ activeItem.sub.appealResolutionNote }}</strong>
                </div>
                <div class="crowdos-mono">
                  <span v-if="activeItem.sub.appealResolvedBy">裁决人：{{ activeItem.sub.appealResolvedBy }}</span>
                  <span v-if="activeItem.sub.appealResolvedAt"> · {{ formatShortTime(activeItem.sub.appealResolvedAt) }}</span>
                </div>
              </div>

              <div
                v-if="getNormalizedAppealStatus(activeItem.sub) === 'PENDING' && activeItem.sub.submissionId"
                class="space-y-2 pt-1"
              >
                <NInput
                  v-model:value="appealNotes[activeItem.sub.submissionId]"
                  size="small"
                  placeholder="可选：填写申诉裁决说明（将实时通知采集员）"
                />
                <div class="flex flex-wrap items-center gap-2">
                  <NButton
                    size="small"
                    type="success"
                    :loading="busyKey === `appeal-UPHOLD-${activeItem.sub.submissionId}`"
                    @click="handleResolveAppeal(activeItem.task, activeItem.sub, 'UPHOLD')"
                  >
                    <template #icon><Check class="w-3.5 h-3.5" :stroke-width="2" /></template>
                    支持申诉并恢复信誉
                  </NButton>
                  <NButton
                    size="small"
                    type="error"
                    secondary
                    :loading="busyKey === `appeal-DENY-${activeItem.sub.submissionId}`"
                    @click="handleResolveAppeal(activeItem.task, activeItem.sub, 'DENY')"
                  >
                    <template #icon><X class="w-3.5 h-3.5" :stroke-width="2" /></template>
                    维持驳回
                  </NButton>
                </div>
              </div>
            </div>

            <!-- 7. Settled Reward Allocations -->
            <div
              v-if="activeItem.task.settled && Object.keys(activeItem.task.rewardAllocations ?? {}).length > 0"
              class="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/25 flex flex-wrap items-center gap-1.5 text-xs"
            >
              <span class="inline-flex items-center gap-1 text-emerald-700 dark:text-emerald-300 font-medium">
                <Wallet class="w-3.5 h-3.5" :stroke-width="1.8" />
                已发奖励：
              </span>
              <NTag
                v-for="(amt, pid) in activeItem.task.rewardAllocations"
                :key="pid"
                size="tiny"
                type="success"
                :bordered="false"
              >
                {{ getWorkerName(String(pid)) }} +¥{{ Number(amt).toFixed(2) }}
              </NTag>
            </div>
          </div>
        </NScrollbar>

        <!-- Pinned Bottom Verdict Bar -->
        <div class="p-4 border-t border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 space-y-2.5">
          <!-- Submission-level Verdict Buttons -->
          <div
            v-if="
              activeTaskCanSettle &&
              (isManualReviewTask(activeItem.task) ||
                !activeItem.sub.reviewStatus ||
                activeItem.sub.reviewStatus === 'PENDING_REVIEW' ||
                activeItem.sub.reviewStatus === 'PENDING_SECOND_REVIEW')
            "
            class="grid grid-cols-2 gap-2.5"
          >
            <NButton
              v-if="activeItem.sub.reviewStatus !== 'APPROVED'"
              type="success"
              size="medium"
              block
              :loading="busyKey === `approve-${activeItem.sub.submissionId}`"
              @click="handleApproveSubmission(activeItem.task, activeItem.sub)"
            >
              <template #icon><Check class="w-4 h-4" :stroke-width="2.1" /></template>
              {{
                activeItem.sub.reviewStatus === 'PENDING_SECOND_REVIEW'
                  ? '二审终审通过'
                  : '审核通过'
              }}
            </NButton>
            <NButton
              v-if="activeItem.sub.reviewStatus !== 'REJECTED'"
              type="error"
              secondary
              size="medium"
              block
              :loading="busyKey === `reject-${activeItem.sub.submissionId}`"
              @click="openRejectModal(activeItem.task, activeItem.sub)"
            >
              <template #icon><X class="w-4 h-4" :stroke-width="2.1" /></template>
              驳回重采
            </NButton>
          </div>

          <!-- Task-level Settle & Close Bar -->
          <div
            v-if="activeTaskCanSettle"
            class="flex items-center gap-2 pt-1.5 border-t border-[var(--crowdos-border)]"
          >
            <NPopconfirm @positive-click="handleSettleTask(activeItem.task)">
              <template #trigger>
                <NButton
                  type="primary"
                  size="small"
                  class="flex-1"
                  :loading="busyKey === `settle-${activeItem.task.id}`"
                >
                  <template #icon><Wallet class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                  确认结单并发放奖励
                  <span
                    v-if="(activeItem.task.approvedSubmissionCount ?? 0) > 0"
                    class="ml-1 opacity-90 text-[11px]"
                  >
                    (已通过 {{ activeItem.task.approvedSubmissionCount }} 份)
                  </span>
                </NButton>
              </template>
              确定结单「{{ activeItem.task.title }}」并按当前审核通过结果发放奖励池（¥{{ activeItem.task.rewardPool }}）吗？
            </NPopconfirm>

            <NButton
              size="small"
              quaternary
              :loading="busyKey === `close-${activeItem.task.id}`"
              @click="openCloseModal(activeItem.task)"
            >
              <template #icon><Lock class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              手动关闭
            </NButton>
          </div>

          <div
            v-else
            class="flex items-center justify-center gap-1.5 py-1 text-xs text-[var(--crowdos-text-muted)]"
          >
            <Clock class="w-3.5 h-3.5" :stroke-width="1.8" />
            <span>{{ activeItem.task.settled ? '该任务已完成结单并发放奖励' : '该任务已关闭' }}</span>
          </div>
        </div>
      </div>
    </div>

    <!-- Reject Submission Modal -->
    <NModal
      v-model:show="rejectModalOpen"
      preset="card"
      title="驳回提交并通知重采"
      class="max-w-md w-[92vw] rounded-2xl"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div v-if="rejectTarget" class="space-y-3.5">
        <div class="text-xs text-[var(--crowdos-text-muted)] leading-relaxed">
          驳回 <strong class="text-[var(--crowdos-text)]">{{ getWorkerName(rejectTarget.sub.participantId) }}</strong> 在任务「{{ rejectTarget.task.title }}」中的提交；工人手机端将实时收到驳回原因并可重新采集提交。
        </div>

        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="r in QUICK_REJECT_REASONS"
            :key="r"
            type="button"
            class="px-2.5 py-1 text-[11px] rounded-lg border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text)] hover:border-rose-400 hover:text-rose-500 transition-colors cursor-pointer"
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
          <span class="text-[var(--crowdos-text-muted)]">可选信誉分扣减（0 表示不扣分）：</span>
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
      title="手动关闭任务（不发放奖励）"
      class="max-w-md w-[92vw] rounded-2xl"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div v-if="closeTargetTask" class="space-y-3">
        <div class="text-xs text-[var(--crowdos-text-muted)]">
          关闭后任务「<strong class="text-[var(--crowdos-text)]">{{ closeTargetTask.title }}</strong>」将停止接收新提交，且不会发放奖励池。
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

    <!-- Fullscreen 2D Bounding-Box Annotator Modal (optional expansion) -->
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
