import type { InjectionKey } from 'vue'
import type {
  LiveParticipantView,
  LiveTaskView,
  SubmissionReviewStatus,
  TaskSubmission,
  VerificationMode,
  WorkerProfileResponse
} from '@/types/crowdos'

export const OPEN_INVITE_MODAL_KEY: InjectionKey<() => void> = Symbol('crowdos:openInviteModal')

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
  if (status === 'APPROVED') return { label: '已通过', type: 'success' }
  if (status === 'REJECTED') return { label: '已驳回', type: 'error' }
  if (status === 'AUTO_ACCEPTED') return { label: '自动通过', type: 'info' }
  return { label: '待人工审核', type: 'warning' }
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
  if (typeof task.pendingReviewCount === 'number' && task.pendingReviewCount > 0) {
    return task.pendingReviewCount
  }
  if (Array.isArray(task.submissions) && task.submissions.length > 0) {
    return task.submissions.filter(
      (s: TaskSubmission) => !s.reviewStatus || s.reviewStatus === 'PENDING_REVIEW'
    ).length
  }
  return 0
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
