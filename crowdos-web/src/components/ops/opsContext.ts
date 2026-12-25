import type { InjectionKey } from 'vue'
import type {
  AppealStatus,
  LiveParticipantView,
  LiveTaskView,
  PayoutBatchStatus,
  SubmissionReviewStatus,
  TaskGroupRecord,
  TaskSubmission,
  VerificationMode,
  WorkerProfileResponse,
  WorkerTier
} from '@/types/crowdos'

export const OPEN_INVITE_MODAL_KEY: InjectionKey<() => void> = Symbol('crowdos:openInviteModal')

export const V18_FIELD_FACTORY_SSE_EVENTS = [
  'SUBMISSION_ANNOTATED',
  'SUBMISSION_APPEALED',
  'APPEAL_RESOLVED',
  'PAYOUT_BATCH_CREATED',
  'PAYOUT_BATCH_PAID'
] as const

export interface PhotoPreviewPayload {
  imageUrl: string
  title: string
  subtitle?: string
  metaTags?: Array<{ label: string; type?: 'default' | 'info' | 'success' | 'warning' | 'error' }>
}

export function normalizeVerificationMode(mode?: string | null): VerificationMode {
  if (mode === 'MANUAL_REVIEW') return 'MANUAL_REVIEW'
  if (mode === 'AUTO_RULE') return 'AUTO_RULE'
  return 'TRO_CONSENSUS'
}

export function isManualReviewTask(task: Pick<LiveTaskView, 'verificationMode'>): boolean {
  return normalizeVerificationMode(task.verificationMode) === 'MANUAL_REVIEW'
}

export function isPendingTaskStatus(status?: string | null): boolean {
  return status === 'READY' || status === 'PENDING'
}

export function isClosedOrCompletedStatus(status?: string | null): boolean {
  return status === 'COMPLETED' || status === 'CLOSED'
}

export function isEditableTask(task: Pick<LiveTaskView, 'status' | 'settled'>): boolean {
  return !task.settled && !isClosedOrCompletedStatus(task.status)
}

export function getTaskStatusMeta(
  status?: string | null
): { type: 'success' | 'warning' | 'info' | 'default'; label: string } {
  if (status === 'COMPLETED') return { type: 'success', label: '已完成' }
  if (status === 'CLOSED') return { type: 'default', label: '已关闭' }
  if (status === 'IN_PROGRESS') return { type: 'warning', label: '采集中' }
  return { type: 'info', label: '待派单' }
}

export function getVerificationModeMeta(mode?: string | null): {
  mode: VerificationMode
  label: string
  shortLabel: string
  type: 'info' | 'warning' | 'success'
} {
  const normalized = normalizeVerificationMode(mode)
  if (normalized === 'MANUAL_REVIEW') {
    return {
      mode: 'MANUAL_REVIEW',
      label: '人工审图验收',
      shortLabel: '人工审图验收',
      type: 'info'
    }
  }
  if (normalized === 'AUTO_RULE') {
    return {
      mode: 'AUTO_RULE',
      label: '规则自动通过',
      shortLabel: '规则自动',
      type: 'success'
    }
  }
  return {
    mode: 'TRO_CONSENSUS',
    label: '群体真值发现 TRO',
    shortLabel: '群体真值 TRO',
    type: 'warning'
  }
}

export function getReviewStatusMeta(
  status?: SubmissionReviewStatus | string | null
): { label: string; type: 'warning' | 'success' | 'error' | 'info' } {
  if (status === 'PENDING_SECOND_REVIEW') {
    return { label: '一审通过 · 待复核', type: 'info' }
  }
  if (status === 'APPROVED') return { label: '已通过', type: 'success' }
  if (status === 'REJECTED') return { label: '已驳回', type: 'error' }
  if (status === 'AUTO_ACCEPTED') return { label: '自动通过', type: 'info' }
  return { label: '待人工审核', type: 'warning' }
}

export function getAppealStatusMeta(
  status?: AppealStatus | string | null
): { label: string; shortLabel: string; type: 'warning' | 'success' | 'error' | 'default' } | null {
  const norm = String(status || '').trim().toUpperCase()
  if (norm === 'PENDING') {
    return { label: '申诉待裁决', shortLabel: '申诉待裁', type: 'warning' }
  }
  if (norm === 'UPHELD') {
    return { label: '申诉成功 · 已改判通过', shortLabel: '申诉已支持', type: 'success' }
  }
  if (norm === 'DENIED') {
    return { label: '申诉未通过 · 维持驳回', shortLabel: '维持驳回', type: 'error' }
  }
  return null
}

export function getPayoutBatchStatusMeta(
  status?: PayoutBatchStatus | string | null
): { label: string; type: 'warning' | 'success' | 'info' | 'error' } {
  const norm = String(status || '').trim().toUpperCase()
  if (norm === 'PAID') {
    return { label: '已打款 PAID', type: 'success' }
  }
  if (norm === 'APPROVED_FOR_PAYOUT') {
    return { label: '已审批 APPROVED', type: 'info' }
  }
  if (norm === 'PROCESSING') {
    return { label: '打款处理中 PROCESSING', type: 'info' }
  }
  if (norm === 'FAILED') {
    return { label: '打款失败 FAILED', type: 'error' }
  }
  return { label: '已锁定 LOCKED', type: 'warning' }
}

export function getAssignmentResponseMeta(
  status?: string | null
): { label: string; type: 'warning' | 'success' | 'error' } {
  if (status === 'ACCEPTED') return { label: '已接单', type: 'success' }
  if (status === 'DECLINED') return { label: '已拒单', type: 'error' }
  return { label: '待确认', type: 'warning' }
}

export function translateReasonCode(code?: string | null): string {
  switch (code) {
    case 'NO_WORKERS_ONLINE':
      return '暂无在线工人'
    case 'MISSING_SKILLS':
      return '缺少所需技能'
    case 'OUT_OF_RANGE':
      return '超出覆盖半径'
    case 'WORKER_NOT_AVAILABLE':
      return '工人忙碌或离线'
    case 'EXCEEDS_BUDGET':
      return '报价超出预算'
    case 'LOW_RELIABILITY':
      return '可靠度未达门槛'
    case 'NODE_TYPE_MISMATCH':
      return '终端类型不匹配'
    case 'LOW_BATTERY':
      return '设备电量不足'
    case 'DEPENDENCY_UNMET':
      return '前置任务未完成'
    case 'INSUFFICIENT_WORKER_TIER':
    case 'WORKER_TIER_TOO_LOW':
      return '工人等级未达任务门槛'
    default:
      return code || '暂未匹配到工人'
  }
}

export function resolveWorkerDisplayName(
  participantId: string,
  participants: LiveParticipantView[],
  profiles: WorkerProfileResponse[]
): string {
  const live = participants.find((p) => p.id === participantId)
  if (live?.name) return live.name
  const prof = profiles.find((p) => p.participantId === participantId)
  if (prof?.displayName) return prof.displayName
  return participantId
}

export function countTaskPendingReviews(task: LiveTaskView): number {
  if (Array.isArray(task.submissions) && task.submissions.length > 0) {
    return task.submissions.filter(
      (s: TaskSubmission) =>
        !s.reviewStatus ||
        s.reviewStatus === 'PENDING_REVIEW' ||
        s.reviewStatus === 'PENDING_SECOND_REVIEW'
    ).length
  }
  if (typeof task.pendingReviewCount === 'number' && task.pendingReviewCount > 0) {
    return task.pendingReviewCount
  }
  return 0
}

export function countTaskSecondReviews(task: LiveTaskView): number {
  if (!Array.isArray(task.submissions) || task.submissions.length === 0) return 0
  return task.submissions.filter((s) => s.reviewStatus === 'PENDING_SECOND_REVIEW').length
}

export function countTaskPendingAppeals(task: LiveTaskView): number {
  if (!Array.isArray(task.submissions) || task.submissions.length === 0) return 0
  return task.submissions.filter((s) => String(s.appealStatus || '').toUpperCase() === 'PENDING').length
}

export function formatShortTime(ts?: number | null): string {
  if (!ts) return '—'
  const dt = new Date(ts)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(dt.getMonth() + 1)}-${pad(dt.getDate())} ${pad(dt.getHours())}:${pad(dt.getMinutes())}`
}

export function formatFullDateTime(ts?: number | null): string {
  if (!ts) return '—'
  const dt = new Date(ts)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${dt.getFullYear()}-${pad(dt.getMonth() + 1)}-${pad(dt.getDate())} ${pad(dt.getHours())}:${pad(dt.getMinutes())}:${pad(dt.getSeconds())}`
}

export function getTaskGroupTypeMeta(
  groupType?: string | null
): { label: string; icon: string; type: 'info' | 'warning' | 'success' | 'default' } | null {
  if (!groupType || groupType === 'SINGLE') return null
  if (groupType === 'POLYGON_AREA') {
    return { label: '区域拆单', icon: '', type: 'info' }
  }
  if (groupType === 'POLYLINE_ROUTE') {
    return { label: '路线拆单', icon: '', type: 'warning' }
  }
  if (groupType === 'SCHEDULED') {
    return { label: '周期巡检', icon: '', type: 'success' }
  }
  return { label: groupType, icon: '', type: 'default' }
}

export function normalizeCoveragePercent(group: Pick<TaskGroupRecord, 'coverageRate' | 'completedTasks' | 'totalTasks'>): number {
  if (group.totalTasks > 0) {
    const ratio = group.completedTasks / group.totalTasks
    if (typeof group.coverageRate === 'number' && Number.isFinite(group.coverageRate)) {
      if (Math.abs(group.coverageRate - ratio) <= 0.02) {
        return Math.max(0, Math.min(100, Math.round(group.coverageRate * 100)))
      }
      if (Math.abs(group.coverageRate - ratio * 100) <= 2) {
        return Math.max(0, Math.min(100, Math.round(group.coverageRate)))
      }
    }
    return Math.max(0, Math.min(100, Math.round(ratio * 100)))
  }
  if (typeof group.coverageRate === 'number' && Number.isFinite(group.coverageRate)) {
    const pct = group.coverageRate <= 1 ? group.coverageRate * 100 : group.coverageRate
    return Math.max(0, Math.min(100, Math.round(pct)))
  }
  return 0
}

export function formatSlaBadge(
  task: Pick<LiveTaskView, 'expiresAt' | 'slaMinutes' | 'status'>,
  nowMs: number
): { label: string; type: 'error' | 'warning' | 'info' | 'default'; expired: boolean } | null {
  const closed = isClosedOrCompletedStatus(task.status)
  if (typeof task.expiresAt === 'number' && Number.isFinite(task.expiresAt) && task.expiresAt > 0) {
    if (closed) {
      return task.slaMinutes
        ? { label: `SLA ${task.slaMinutes}m`, type: 'default', expired: false }
        : null
    }
    const diffMs = task.expiresAt - nowMs
    if (diffMs <= 0) {
      const overMin = Math.max(1, Math.floor(Math.abs(diffMs) / 60_000))
      return {
        label: overMin >= 60 ? `已超SLA ${Math.floor(overMin / 60)}h` : `已超SLA ${overMin}m`,
        type: 'error',
        expired: true
      }
    }
    const remainMin = Math.ceil(diffMs / 60_000)
    if (remainMin < 60) {
      return {
        label: `剩 ${remainMin}m`,
        type: remainMin <= 10 ? 'warning' : 'info',
        expired: false
      }
    }
    const hours = Math.floor(remainMin / 60)
    const mins = remainMin % 60
    return {
      label: mins > 0 ? `剩 ${hours}h${mins}m` : `剩 ${hours}h`,
      type: 'info',
      expired: false
    }
  }
  if (typeof task.slaMinutes === 'number' && task.slaMinutes > 0) {
    return {
      label: `SLA ${task.slaMinutes}m`,
      type: closed ? 'default' : 'info',
      expired: false
    }
  }
  return null
}

export function normalizeWorkerTier(tier?: WorkerTier | string | null): WorkerTier {
  const norm = String(tier || 'TRAINEE').trim().toUpperCase()
  if (norm === 'EXPERT') return 'EXPERT'
  if (norm === 'VERIFIED') return 'VERIFIED'
  return 'TRAINEE'
}

export function workerTierRank(tier?: WorkerTier | string | null): number {
  const norm = normalizeWorkerTier(tier)
  if (norm === 'EXPERT') return 2
  if (norm === 'VERIFIED') return 1
  return 0
}

export function getWorkerTierMeta(tier?: WorkerTier | string | null): {
  tier: WorkerTier
  label: string
  shortLabel: string
  type: 'default' | 'success' | 'warning'
} {
  const norm = normalizeWorkerTier(tier)
  if (norm === 'EXPERT') {
    return {
      tier: 'EXPERT',
      label: '专家 EXPERT',
      shortLabel: '专家',
      type: 'warning'
    }
  }
  if (norm === 'VERIFIED') {
    return {
      tier: 'VERIFIED',
      label: '认证 VERIFIED',
      shortLabel: '认证',
      type: 'success'
    }
  }
  return {
    tier: 'TRAINEE',
    label: '新手 TRAINEE',
    shortLabel: '新手',
    type: 'default'
  }
}

export function getMinWorkerTierBadge(tier?: WorkerTier | string | null): {
  label: string
  type: 'warning' | 'info'
} | null {
  const norm = normalizeWorkerTier(tier)
  if (norm === 'EXPERT') {
    return { label: '仅限专家', type: 'warning' }
  }
  if (norm === 'VERIFIED') {
    return { label: '认证以上', type: 'info' }
  }
  return null
}
