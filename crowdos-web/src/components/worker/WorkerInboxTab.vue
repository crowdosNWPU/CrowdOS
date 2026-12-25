<script setup lang="ts">
import { computed, reactive, ref, type Component } from 'vue'
import {
  NButton,
  NCollapse,
  NCollapseItem,
  NEmpty,
  NInputNumber,
  NSelect,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  AlertTriangle,
  Bell,
  Camera,
  CheckCircle2,
  ClipboardCheck,
  Compass,
  Dices,
  FileText,
  Mic,
  Package,
  QrCode,
  Recycle,
  RefreshCw,
  RotateCw,
  Scale,
  Send,
  SlidersHorizontal,
  Target,
  Volume2,
  Wallet,
  XCircle,
  Zap
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useI18n } from '@/utils/i18n'
import type {
  LiveParticipantView,
  LiveTaskView,
  MediaItemView,
  SensorIngestResult,
  SensorSummary,
  ServerEventPayload,
  TaskSubmission
} from '@/types/crowdos'
import {
  extractEventField,
  findMediaForSubmission,
  formatDateTimeShort,
  formatPhotoSize,
  formatTimeShort,
  safeMediaUrl,
  sampleAmbientNoiseDb,
  type MediaPreviewPayload,
  type NaiveTagType
} from './workerUtils'

const props = defineProps<{
  worker: LiveParticipantView | null
  events: ServerEventPayload[]
  assignedTasks: LiveTaskView[]
  recentSubmissions: TaskSubmission[]
  workerMedia: MediaItemView[]
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'jump-task', taskId: string): void
  (e: 'preview-media', payload: MediaPreviewPayload): void
  (e: 'refresh'): void
}>()

const message = useMessage()
const { t } = useI18n()

type FeedIconKey =
  | 'bell'
  | 'check'
  | 'reject'
  | 'wallet'
  | 'task'
  | 'zap'
  | 'package'
  | 'warn'
  | 'reassign'
  | 'reuse'
  | 'appeal'
  | 'target'
  | 'send'

const FEED_ICON_MAP: Record<FeedIconKey, Component> = {
  bell: Bell,
  check: CheckCircle2,
  reject: XCircle,
  wallet: Wallet,
  task: ClipboardCheck,
  zap: Zap,
  package: Package,
  warn: AlertTriangle,
  reassign: RotateCw,
  reuse: Recycle,
  appeal: Scale,
  target: Target,
  send: Send
}

interface WorkerFeedItem {
  id: string
  kind: 'approved' | 'rejected' | 'settled' | 'assigned' | 'info'
  iconKey: FeedIconKey
  badgeText: string
  badgeType: NaiveTagType
  title: string
  detail: string
  metaText: string
  timestamp: number
  taskId?: string
  actionLabel?: string
}

const feedItems = computed<WorkerFeedItem[]>(() => {
  const items: WorkerFeedItem[] = []
  const seenKeys = new Set<string>()
  const workerId = props.worker?.id

  // 1. Live SSE events relevant to this worker
  for (const ev of props.events) {
    const data = ev.data || {}
    const taskIdRaw = extractEventField(data, 'taskId')
    const taskId = typeof taskIdRaw === 'string' ? taskIdRaw : undefined
    const decisionRaw = extractEventField(data, 'decision')
    const decision = typeof decisionRaw === 'string' ? decisionRaw.toUpperCase() : ''
    const reasonRaw = extractEventField(data, 'reason')
    const reason = typeof reasonRaw === 'string' ? reasonRaw : ''
    const credDeltaRaw = extractEventField(data, 'credibilityDelta')
    const credDelta =
      typeof credDeltaRaw === 'number' && Number.isFinite(credDeltaRaw) ? credDeltaRaw : null

    let kind: WorkerFeedItem['kind'] = 'info'
    let iconKey: FeedIconKey = 'bell'
    let badgeText = '系统动态'
    let badgeType: NaiveTagType = 'info'
    let title = ev.summary || ev.type
    let detail = ''
    let metaText = ''
    let actionLabel: string | undefined

    if (ev.type === 'SUBMISSION_REVIEWED') {
      if (decision === 'REJECT') {
        kind = 'rejected'
        iconKey = 'reject'
        badgeText = '审核驳回'
        badgeType = 'error'
        title = `提交被驳回${taskId ? ` (${taskId})` : ''}`
        detail = reason ? `驳回原因：${reason}` : ev.summary
        metaText = credDelta !== null ? `信誉变动 ${credDelta >= 0 ? `+${credDelta}` : credDelta}` : ''
        actionLabel = taskId ? '去重拍' : undefined
      } else {
        kind = 'approved'
        iconKey = 'check'
        badgeText = '审核通过'
        badgeType = 'success'
        title = `提交已通过人工审核${taskId ? ` (${taskId})` : ''}`
        detail = reason || ev.summary
        metaText = credDelta !== null ? `信誉变动 +${Math.abs(credDelta)}` : ''
      }
    } else if (ev.type === 'TASK_SETTLED' || ev.type === 'REWARDS_SETTLED') {
      kind = 'settled'
      iconKey = 'wallet'
      badgeText = '奖励发放'
      badgeType = 'success'
      const allocs = data.rewardAllocations as Record<string, number> | undefined
      const myPay =
        workerId && allocs && typeof allocs[workerId] === 'number' ? allocs[workerId] : null
      title =
        myPay !== null
          ? `任务结单，获得奖励 ¥${myPay.toFixed(2)}`
          : `任务已结单发奖${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (
      ev.type === 'TASK_MANUALLY_ASSIGNED' ||
      ev.type === 'TASK_MANUAL_ASSIGNED' ||
      ev.type === 'TASKS_DISPATCHED' ||
      ev.type === 'DISPATCH_COMPLETED'
    ) {
      kind = 'assigned'
      iconKey = 'task'
      badgeText = ev.type.includes('MANUAL') ? '手动指派' : '系统派单'
      badgeType = 'primary'
      title = ev.type.includes('MANUAL') ? '管理员向你指派了新任务' : '收到新的调度派单'
      detail = ev.summary
      actionLabel = taskId ? '去查看' : undefined
    } else if (ev.type === 'TASK_CLAIMED') {
      kind = 'assigned'
      iconKey = 'zap'
      badgeText = '抢单成功'
      badgeType = 'success'
      title = `成功抢到任务${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (ev.type === 'BUNDLE_CLAIMED') {
      kind = 'assigned'
      iconKey = 'package'
      badgeText = '顺路整包'
      badgeType = 'success'
      title = '已领取顺路巡检任务包'
      detail = ev.summary
    } else if (ev.type === 'TASK_INTERRUPTED') {
      kind = 'rejected'
      iconKey = 'warn'
      badgeText = '任务中断'
      badgeType = 'warning'
      title = `任务触发中断/SLA 回收${taskId ? ` (${taskId})` : ''}`
      detail = reason ? `中断原因：${reason}` : ev.summary
    } else if (ev.type === 'TASK_REASSIGNED') {
      kind = 'assigned'
      iconKey = 'reassign'
      badgeText = '中断重派'
      badgeType = 'primary'
      title = `任务已重新调度派发${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
      actionLabel = taskId ? '去查看' : undefined
    } else if (ev.type === 'DATA_REUSED') {
      kind = 'approved'
      iconKey = 'reuse'
      badgeText = '数据复用'
      badgeType = 'success'
      title = `跨任务历史数据已复用${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (ev.type === 'SUBMISSION_APPEALED') {
      kind = 'info'
      iconKey = 'appeal'
      badgeText = '申诉已提交'
      badgeType = 'warning'
      title = `已发起提交申诉${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
      actionLabel = taskId ? '查看状态' : undefined
    } else if (ev.type === 'APPEAL_RESOLVED') {
      const uphold =
        decision === 'UPHOLD' ||
        String(extractEventField(data, 'appealStatus') || '').toUpperCase() === 'UPHELD'
      const noteRaw =
        extractEventField(data, 'note') ?? extractEventField(data, 'appealResolutionNote')
      const note = typeof noteRaw === 'string' ? noteRaw : ''
      kind = uphold ? 'approved' : 'rejected'
      iconKey = uphold ? 'check' : 'reject'
      badgeText = uphold ? '申诉成功' : '申诉未通过'
      badgeType = uphold ? 'success' : 'error'
      title = uphold
        ? `申诉成功，已改判通过${taskId ? ` (${taskId})` : ''}`
        : `申诉未通过，维持驳回${taskId ? ` (${taskId})` : ''}`
      detail = note ? `裁决说明：${note}` : ev.summary
      actionLabel = taskId ? (uphold ? '去查看' : '去重拍') : undefined
    } else if (ev.type === 'SUBMISSION_ANNOTATED') {
      kind = 'info'
      iconKey = 'target'
      badgeText = '2D 标注'
      badgeType = 'info'
      title = `提交照片已完成 2D 框选标注${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (ev.type === 'CAMPAIGN_ARCHIVED') {
      kind = 'info'
      iconKey = 'package'
      badgeText = '新场次开启'
      badgeType = 'info'
      title = '管理员已归档上一场次并开启新场次'
      detail = '你的个人档案、累计信誉与累计收益已永久保留。'
    } else if (ev.type === 'SUBMISSION_RECEIVED' || ev.type === 'SUBMISSION_PENDING_REVIEW') {
      kind = 'info'
      iconKey = 'send'
      badgeText = '已提交'
      badgeType = 'info'
      title = `采集数据已上报${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else {
      detail = ev.summary
    }

    const dedupKey = `${ev.type}-${taskId || ''}-${ev.eventId}`
    if (!seenKeys.has(dedupKey)) {
      seenKeys.add(dedupKey)
      items.push({
        id: ev.eventId || dedupKey,
        kind,
        iconKey,
        badgeText,
        badgeType,
        title,
        detail,
        metaText,
        timestamp: ev.timestamp || Date.now(),
        taskId,
        actionLabel
      })
    }
  }

  // 2. Synthesize persistent review & settlement items from current tasks/submissions
  if (workerId) {
    for (const t of props.assignedTasks) {
      if (
        (t.settled || String(t.status).toUpperCase() === 'COMPLETED') &&
        t.rewardAllocations?.[workerId] != null
      ) {
        const pay = t.rewardAllocations[workerId]
        const key = `synth-settled-${t.id}`
        if (!items.some((i) => i.kind === 'settled' && i.taskId === t.id)) {
          items.push({
            id: key,
            kind: 'settled',
            iconKey: 'wallet',
            badgeText: '已发奖',
            badgeType: 'success',
            title: `「${t.title}」已结单，实发 ¥${pay.toFixed(2)}`,
            detail: `任务 ${t.id} 奖励已计入你的永久累计收益`,
            metaText: '',
            timestamp: t.settledAt || t.createdAt || Date.now(),
            taskId: t.id
          })
        }
      }

      if (Array.isArray(t.submissions)) {
        for (const sub of t.submissions) {
          if (sub.participantId !== workerId) continue
          const rs = String(sub.reviewStatus || '').toUpperCase()
          if (rs !== 'APPROVED' && rs !== 'REJECTED') continue
          const subKey = `synth-rev-${t.id}-${sub.submissionId || sub.timestamp}`
          const alreadyFromSse = items.some(
            (i) =>
              i.taskId === t.id &&
              ((rs === 'REJECTED' && i.kind === 'rejected') ||
                (rs === 'APPROVED' && i.kind === 'approved')) &&
              Math.abs(i.timestamp - (sub.reviewedAt || sub.timestamp)) < 5000
          )
          if (!alreadyFromSse && !seenKeys.has(subKey)) {
            seenKeys.add(subKey)
            items.push({
              id: subKey,
              kind: rs === 'REJECTED' ? 'rejected' : 'approved',
              iconKey: rs === 'REJECTED' ? 'reject' : 'check',
              badgeText: rs === 'REJECTED' ? '审核驳回' : '审核通过',
              badgeType: rs === 'REJECTED' ? 'error' : 'success',
              title: `${rs === 'REJECTED' ? '驳回通知' : '通过通知'} · ${t.title}`,
              detail:
                rs === 'REJECTED'
                  ? `驳回原因：${sub.reviewReason || '未符合采集要求，请重新拍摄'}`
                  : sub.reviewReason || '管理员已核验通过你的现场采集提交',
              metaText: sub.distanceWarning ? '距任务点偏远标记' : '',
              timestamp: sub.reviewedAt || sub.timestamp,
              taskId: t.id,
              actionLabel: rs === 'REJECTED' ? '去重拍' : undefined
            })
          }
        }
      }
    }
  }

  return items.sort((a, b) => b.timestamp - a.timestamp).slice(0, 40)
})

function getSubmissionReviewTag(sub: TaskSubmission): { text: string; type: NaiveTagType } {
  const s = String(sub.reviewStatus || '').toUpperCase()
  if (s === 'APPROVED') return { text: '已通过', type: 'success' }
  if (s === 'AUTO_ACCEPTED') return { text: '自动通过', type: 'success' }
  if (s === 'REJECTED') return { text: '已驳回', type: 'error' }
  if (s === 'PENDING_SECOND_REVIEW') return { text: '待二审', type: 'info' }
  if (s === 'PENDING_REVIEW') return { text: '待审核', type: 'info' }
  return { text: '已提交', type: 'default' }
}

// Optional advanced device sensor stream tool (collapsed by default)
const sensorForm = reactive({
  sensorType: 'noise_db',
  value: 56.4
})
const sensorTypeOptions: SelectOption[] = [
  { label: '环境噪音 (dB)', value: 'noise_db' },
  { label: '空气 PM2.5 (μg/m³)', value: 'pm25' },
  { label: '环境温度 (°C)', value: 'temperature' },
  { label: '光照强度 (Lux)', value: 'light_lux' }
]
const sensorBusy = ref(false)
const sensorResult = ref<SensorIngestResult | null>(null)
const sensorSummary = ref<SensorSummary | null>(null)

function simulateSensorValue(): void {
  const ranges: Record<string, [number, number]> = {
    noise_db: [44, 76],
    pm25: [18, 85],
    temperature: [16, 31],
    light_lux: [180, 950]
  }
  const [min, max] = ranges[sensorForm.sensorType] ?? [10, 90]
  sensorForm.value = Number((min + Math.random() * (max - min)).toFixed(1))
}

async function sampleMicForSensor(): Promise<void> {
  sensorForm.sensorType = 'noise_db'
  sensorBusy.value = true
  try {
    const res = await sampleAmbientNoiseDb()
    sensorForm.value = Number(res.db.toFixed(1))
    message.info(`${res.simulated ? '模拟音量' : '实测音量'}：${res.db.toFixed(1)} dB`)
  } finally {
    sensorBusy.value = false
  }
}

async function sendSensorData(): Promise<void> {
  sensorBusy.value = true
  try {
    const deviceId = props.worker?.id || 'browser-guest-device'
    const firstTaskId = props.assignedTasks[0]?.id
    sensorResult.value = await crowdosApi.ingestSensor({
      deviceId,
      sensorType: sensorForm.sensorType,
      value: Number(sensorForm.value),
      timestamp: Date.now(),
      taskId: firstTaskId
    })
    message.success(`传感器上报状态：${sensorResult.value.status}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '传感器上报失败')
  } finally {
    sensorBusy.value = false
  }
}

async function querySensorStats(): Promise<void> {
  sensorBusy.value = true
  try {
    const deviceId = props.worker?.id || 'browser-guest-device'
    sensorSummary.value = await crowdosApi.getSensorSummary(deviceId, sensorForm.sensorType)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '查询传感器统计失败')
  } finally {
    sensorBusy.value = false
  }
}
</script>

<template>
  <div class="space-y-4">
    <!-- Top Section Header + Refresh -->
    <div class="flex items-center justify-between gap-2">
      <div class="flex items-center gap-2">
        <Bell class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
        <h2 class="text-sm font-semibold text-[var(--crowdos-text)] m-0">
          {{ t('审核与收益消息', 'Reviews & Earnings') }}
        </h2>
      </div>
      <NButton size="small" secondary :loading="loading" @click="emit('refresh')">
        <template #icon>
          <RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" />
        </template>
        {{ t('刷新', 'Refresh') }}
      </NButton>
    </div>

    <!-- Live Review & Earnings Feed -->
    <section class="crowdos-surface-card p-4 space-y-3">
      <NEmpty
        v-if="feedItems.length === 0"
        :description="
          t(
            '暂无审核或收益动态，派单、审核或结单发奖后会实时推送到这里',
            'No review or payout updates yet. Live notifications will appear here.'
          )
        "
        class="py-6"
      />
      <div v-else class="space-y-2.5">
        <div
          v-for="item in feedItems"
          :key="item.id"
          class="rounded-2xl p-3.5 border transition-colors"
          :class="
            item.kind === 'rejected'
              ? 'bg-rose-500/[0.08] border-rose-500/35'
              : item.kind === 'approved' || item.kind === 'settled'
                ? 'bg-emerald-500/[0.08] border-emerald-500/30'
                : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)]'
          "
        >
          <div class="flex items-start gap-3">
            <span
              class="w-8 h-8 rounded-full inline-flex items-center justify-center shrink-0 mt-0.5"
              :class="
                item.kind === 'rejected'
                  ? 'bg-rose-500/15 text-rose-500'
                  : item.kind === 'approved' || item.kind === 'settled'
                    ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400'
                    : item.kind === 'assigned'
                      ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)]'
                      : 'bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)]'
              "
            >
              <component :is="FEED_ICON_MAP[item.iconKey]" class="w-4 h-4" :stroke-width="1.85" />
            </span>

            <div class="min-w-0 flex-1 space-y-1">
              <div class="flex items-center justify-between gap-2">
                <strong class="text-[13px] font-semibold text-[var(--crowdos-text)] leading-snug break-words">
                  {{ item.title }}
                </strong>
                <NTag size="tiny" round :type="item.badgeType" :bordered="false" class="shrink-0">
                  {{ item.badgeText }}
                </NTag>
              </div>
              <div class="text-xs text-[var(--crowdos-text-muted)] break-words leading-relaxed">
                {{ item.detail }}
              </div>
              <div class="flex items-center justify-between gap-2 pt-0.5">
                <div class="flex items-center gap-2 text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                  <span>{{ formatDateTimeShort(item.timestamp) }}</span>
                  <span v-if="item.metaText" class="text-[var(--crowdos-accent)] font-medium">
                    · {{ item.metaText }}
                  </span>
                </div>

                <NButton
                  v-if="item.taskId && item.actionLabel"
                  size="tiny"
                  :type="item.kind === 'rejected' ? 'error' : 'primary'"
                  secondary
                  class="shrink-0"
                  @click="emit('jump-task', item.taskId)"
                >
                  {{ item.actionLabel }}
                </NButton>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>

    <!-- My Recent Submissions -->
    <section v-if="recentSubmissions.length > 0" class="crowdos-surface-card p-4 space-y-3">
      <div class="flex items-center justify-between gap-2">
        <div class="flex items-center gap-2">
          <FileText class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
          <h3 class="text-sm font-semibold text-[var(--crowdos-text)] m-0">
            {{ t('提交历史', 'Submission History') }}
          </h3>
        </div>
        <span class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
          {{ recentSubmissions.length }} 条
        </span>
      </div>

      <div class="space-y-2.5">
        <div
          v-for="(sub, idx) in recentSubmissions.slice(0, 15)"
          :key="sub.submissionId || `${sub.taskId}-${sub.timestamp}-${idx}`"
          class="p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] flex items-center justify-between gap-3"
        >
          <div class="min-w-0 flex-1 space-y-1">
            <div class="flex items-center gap-1.5 flex-wrap">
              <span class="crowdos-mono text-xs font-semibold text-[var(--crowdos-text)]">
                {{ sub.taskId }}
              </span>
              <NTag size="tiny" round :type="getSubmissionReviewTag(sub).type" :bordered="false">
                {{ getSubmissionReviewTag(sub).text }}
              </NTag>
              <NTag v-if="sub.distanceWarning" size="tiny" round type="warning" :bordered="false">
                距离偏远
              </NTag>
            </div>
            <div class="text-xs text-[var(--crowdos-text-muted)] truncate">
              {{
                sub.numericValue != null
                  ? `数值: ${sub.numericValue}`
                  : sub.categoryValue || sub.payload || (sub.mediaId ? '现场实拍照片' : '已提交')
              }}
            </div>
            <div v-if="sub.reviewReason" class="text-[11px] text-rose-500 break-words">
              审语：{{ sub.reviewReason }}
            </div>
            <div
              v-if="
                sub.reusedFromSubmissionId ||
                (sub.sensorReadings && Object.keys(sub.sensorReadings).length > 0)
              "
              class="flex flex-wrap gap-1 pt-0.5"
            >
              <span
                v-if="sub.reusedFromSubmissionId"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-medium bg-emerald-500/10 text-emerald-700 dark:text-emerald-300"
              >
                <Recycle class="w-3 h-3" :stroke-width="1.8" />
                复用数据
              </span>
              <span
                v-if="sub.sensorReadings?.barcode"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] crowdos-mono"
              >
                <QrCode class="w-3 h-3" :stroke-width="1.8" />
                {{ String(sub.sensorReadings.barcode) }}
              </span>
              <span
                v-if="sub.sensorReadings?.audioDurationSec != null"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] crowdos-mono"
              >
                <Mic class="w-3 h-3" :stroke-width="1.8" />
                {{ Number(sub.sensorReadings.audioDurationSec).toFixed(1) }}s
              </span>
              <span
                v-if="sub.sensorReadings?.compassHeadingDeg != null"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] crowdos-mono"
              >
                <Compass class="w-3 h-3" :stroke-width="1.8" />
                {{ sub.sensorReadings.compassHeadingDeg }}°
              </span>
              <span
                v-if="sub.sensorReadings?.ambientNoiseDb != null"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] crowdos-mono"
              >
                <Volume2 class="w-3 h-3" :stroke-width="1.8" />
                {{ sub.sensorReadings.ambientNoiseDb }} dB
              </span>
            </div>
            <div class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">
              {{ formatTimeShort(sub.timestamp) }}
            </div>
          </div>

          <button
            v-if="findMediaForSubmission(sub, workerMedia)"
            type="button"
            class="shrink-0 w-12 h-12 rounded-xl overflow-hidden border border-[var(--crowdos-border)] p-0 bg-transparent cursor-pointer"
            @click="
              (() => {
                const m = findMediaForSubmission(sub, workerMedia)
                if (m) {
                  emit('preview-media', {
                    id: m.id,
                    url: m.url,
                    caption: m.caption || m.fileName || '现场照片',
                    taskId: m.taskId,
                    sizeBytes: m.sizeBytes,
                    width: m.width,
                    height: m.height,
                    createdAt: m.createdAt
                  })
                }
              })()
            "
          >
            <img
              :src="
                safeMediaUrl(
                  findMediaForSubmission(sub, workerMedia)?.url,
                  findMediaForSubmission(sub, workerMedia)?.id
                )
              "
              alt="缩略图"
              class="w-full h-full object-cover"
            />
          </button>
        </div>
      </div>
    </section>

    <!-- My Uploaded Photos Gallery -->
    <section v-if="workerMedia.length > 0" class="crowdos-surface-card p-4 space-y-3">
      <div class="flex items-center justify-between gap-2">
        <div class="flex items-center gap-2">
          <Camera class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
          <h3 class="text-sm font-semibold text-[var(--crowdos-text)] m-0">
            {{ t('现场相册', 'Field Photo Gallery') }}
          </h3>
        </div>
        <span class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
          {{ workerMedia.length }} 张
        </span>
      </div>

      <div class="grid grid-cols-3 gap-2.5">
        <button
          v-for="m in workerMedia.slice(0, 12)"
          :key="m.id"
          type="button"
          class="group rounded-xl overflow-hidden border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-left p-0 cursor-pointer"
          @click="
            emit('preview-media', {
              id: m.id,
              url: m.url,
              caption: m.caption || m.fileName || '现场照片',
              taskId: m.taskId,
              sizeBytes: m.sizeBytes,
              width: m.width,
              height: m.height,
              createdAt: m.createdAt
            })
          "
        >
          <div class="aspect-square overflow-hidden">
            <img
              :src="safeMediaUrl(m.url, m.id)"
              :alt="m.caption || '现场照片'"
              class="w-full h-full object-cover group-hover:scale-105 transition-transform"
            />
          </div>
          <div class="px-2 py-1.5 text-[10px] text-[var(--crowdos-text-muted)] truncate">
            {{ m.caption || m.taskId || formatPhotoSize(m) }}
          </div>
        </button>
      </div>
    </section>

    <!-- Optional Advanced Device Sensor Stream (Collapsed by Default) -->
    <section class="crowdos-surface-card p-4">
      <NCollapse>
        <NCollapseItem name="sensor">
          <template #header>
            <div class="flex items-center gap-2 text-xs font-semibold text-[var(--crowdos-text)]">
              <SlidersHorizontal class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
              <span>{{ t('进阶工具：设备传感器数据流上报', 'Advanced: Device Sensor Stream') }}</span>
            </div>
          </template>

          <div class="space-y-3 pt-1">
            <div class="grid grid-cols-2 gap-2">
              <NSelect v-model:value="sensorForm.sensorType" :options="sensorTypeOptions" size="small" />
              <NInputNumber v-model:value="sensorForm.value" size="small" :step="0.1" />
            </div>
            <div class="flex flex-wrap gap-1.5">
              <NButton size="tiny" secondary @click="simulateSensorValue">
                <template #icon>
                  <Dices class="w-3 h-3" :stroke-width="1.85" />
                </template>
                随机模拟
              </NButton>
              <NButton size="tiny" secondary :loading="sensorBusy" @click="sampleMicForSensor">
                <template #icon>
                  <Mic class="w-3 h-3" :stroke-width="1.85" />
                </template>
                麦克风采样
              </NButton>
              <NButton size="tiny" type="primary" :loading="sensorBusy" @click="sendSensorData">
                <template #icon>
                  <Send class="w-3 h-3" :stroke-width="1.85" />
                </template>
                上报
              </NButton>
              <NButton size="tiny" quaternary :loading="sensorBusy" @click="querySensorStats">
                查看统计
              </NButton>
            </div>

            <div
              v-if="sensorResult"
              class="text-xs p-2.5 rounded-xl bg-[var(--crowdos-surface-muted)] crowdos-mono"
            >
              状态：<strong>{{ sensorResult.status }}</strong>
              <span v-if="sensorResult.message"> · {{ sensorResult.message }}</span>
            </div>

            <div
              v-if="sensorSummary"
              class="grid grid-cols-3 gap-2 text-center text-xs crowdos-mono"
            >
              <div class="p-2 rounded-xl bg-[var(--crowdos-surface-muted)]">
                <div class="text-[10px] text-[var(--crowdos-text-muted)]">样本数</div>
                <strong>{{ sensorSummary.count }}</strong>
              </div>
              <div class="p-2 rounded-xl bg-[var(--crowdos-surface-muted)]">
                <div class="text-[10px] text-[var(--crowdos-text-muted)]">均值</div>
                <strong>{{ sensorSummary.avg.toFixed(1) }}</strong>
              </div>
              <div class="p-2 rounded-xl bg-[var(--crowdos-surface-muted)]">
                <div class="text-[10px] text-[var(--crowdos-text-muted)]">最新</div>
                <strong>{{ sensorSummary.latest.toFixed(1) }}</strong>
              </div>
            </div>
          </div>
        </NCollapseItem>
      </NCollapse>
    </section>
  </div>
</template>
