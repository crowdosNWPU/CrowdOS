<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import {
  NButton,
  NCard,
  NCollapse,
  NCollapseItem,
  NEmpty,
  NInputNumber,
  NSelect,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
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
}>()

const emit = defineEmits<{
  (e: 'jump-task', taskId: string): void
  (e: 'preview-media', payload: MediaPreviewPayload): void
}>()

const message = useMessage()

interface WorkerFeedItem {
  id: string
  kind: 'approved' | 'rejected' | 'settled' | 'assigned' | 'info'
  icon: string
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
      typeof credDeltaRaw === 'number' && Number.isFinite(credDeltaRaw)
        ? credDeltaRaw
        : null

    let kind: WorkerFeedItem['kind'] = 'info'
    let icon = '🔔'
    let badgeText = '系统动态'
    let badgeType: NaiveTagType = 'info'
    let title = ev.summary || ev.type
    let detail = ''
    let metaText = ''
    let actionLabel: string | undefined

    if (ev.type === 'SUBMISSION_REVIEWED') {
      if (decision === 'REJECT') {
        kind = 'rejected'
        icon = '❌'
        badgeText = '审核驳回'
        badgeType = 'error'
        title = `提交被驳回${taskId ? ` (${taskId})` : ''}`
        detail = reason ? `驳回原因：${reason}` : ev.summary
        metaText = credDelta !== null ? `信誉变动 ${credDelta >= 0 ? `+${credDelta}` : credDelta}` : ''
        actionLabel = taskId ? '📸 去重拍' : undefined
      } else {
        kind = 'approved'
        icon = '✅'
        badgeText = '审核通过'
        badgeType = 'success'
        title = `提交已通过人工审核${taskId ? ` (${taskId})` : ''}`
        detail = reason || ev.summary
        metaText = credDelta !== null ? `信誉变动 +${Math.abs(credDelta)}` : ''
      }
    } else if (ev.type === 'TASK_SETTLED' || ev.type === 'REWARDS_SETTLED') {
      kind = 'settled'
      icon = '💰'
      badgeText = '奖励发放'
      badgeType = 'warning'
      const allocs = data.rewardAllocations as Record<string, number> | undefined
      const myPay = workerId && allocs && typeof allocs[workerId] === 'number' ? allocs[workerId] : null
      title = myPay !== null ? `任务结单，获得奖励 ¥${myPay.toFixed(2)}` : `任务已结单发奖${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (
      ev.type === 'TASK_MANUALLY_ASSIGNED' ||
      ev.type === 'TASK_MANUAL_ASSIGNED' ||
      ev.type === 'TASKS_DISPATCHED' ||
      ev.type === 'DISPATCH_COMPLETED'
    ) {
      kind = 'assigned'
      icon = '📩'
      badgeText = ev.type.includes('MANUAL') ? '手动指派' : '系统派单'
      badgeType = 'primary'
      title = ev.type.includes('MANUAL') ? '管理员向你指派了新任务' : '收到新的调度派单'
      detail = ev.summary
      actionLabel = taskId ? '📋 去查看' : undefined
    } else if (ev.type === 'TASK_CLAIMED') {
      kind = 'assigned'
      icon = '⚡'
      badgeText = '抢单成功'
      badgeType = 'success'
      title = `成功抢到任务${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (ev.type === 'BUNDLE_CLAIMED') {
      kind = 'assigned'
      icon = '📦'
      badgeText = '顺路整包'
      badgeType = 'success'
      title = '已领取顺路巡检任务包'
      detail = ev.summary
    } else if (ev.type === 'TASK_INTERRUPTED') {
      kind = 'rejected'
      icon = '⚠️'
      badgeText = '任务中断'
      badgeType = 'warning'
      title = `任务触发中断/SLA 回收${taskId ? ` (${taskId})` : ''}`
      detail = reason ? `中断原因：${reason}` : ev.summary
    } else if (ev.type === 'TASK_REASSIGNED') {
      kind = 'assigned'
      icon = '🔄'
      badgeText = '中断重派'
      badgeType = 'primary'
      title = `任务已重新调度派发${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
      actionLabel = taskId ? '📋 去查看' : undefined
    } else if (ev.type === 'DATA_REUSED') {
      kind = 'approved'
      icon = '♻️'
      badgeText = '数据复用'
      badgeType = 'success'
      title = `跨任务历史数据已复用${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (ev.type === 'SUBMISSION_APPEALED') {
      kind = 'info'
      icon = '⚖️'
      badgeText = '申诉已提交'
      badgeType = 'warning'
      title = `已发起提交申诉${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
      actionLabel = taskId ? '📋 查看状态' : undefined
    } else if (ev.type === 'APPEAL_RESOLVED') {
      const uphold =
        decision === 'UPHOLD' ||
        String(extractEventField(data, 'appealStatus') || '').toUpperCase() === 'UPHELD'
      const noteRaw = extractEventField(data, 'note') ?? extractEventField(data, 'appealResolutionNote')
      const note = typeof noteRaw === 'string' ? noteRaw : ''
      kind = uphold ? 'approved' : 'rejected'
      icon = uphold ? '✅' : '❌'
      badgeText = uphold ? '申诉成功' : '申诉未通过'
      badgeType = uphold ? 'success' : 'error'
      title = uphold
        ? `申诉成功，已改判通过${taskId ? ` (${taskId})` : ''}`
        : `申诉未通过，维持驳回${taskId ? ` (${taskId})` : ''}`
      detail = note ? `裁决说明：${note}` : ev.summary
      actionLabel = taskId ? (uphold ? '📋 去查看' : '📸 去重拍') : undefined
    } else if (ev.type === 'SUBMISSION_ANNOTATED') {
      kind = 'info'
      icon = '🎯'
      badgeText = '2D 标注'
      badgeType = 'info'
      title = `提交照片已完成 2D 框选标注${taskId ? ` (${taskId})` : ''}`
      detail = ev.summary
    } else if (ev.type === 'CAMPAIGN_ARCHIVED') {
      kind = 'info'
      icon = '📦'
      badgeText = '新场次开启'
      badgeType = 'info'
      title = '管理员已归档上一场次并开启新场次'
      detail = '你的个人档案、累计信誉与累计收益已永久保留。'
    } else if (ev.type === 'SUBMISSION_RECEIVED' || ev.type === 'SUBMISSION_PENDING_REVIEW') {
      kind = 'info'
      icon = '📤'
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
        icon,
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

  // 2. Synthesize persistent review & settlement items from current tasks/submissions so reloads keep history
  if (workerId) {
    const taskTitleMap = new Map<string, string>()
    for (const t of props.assignedTasks) {
      taskTitleMap.set(t.id, t.title)

      if ((t.settled || String(t.status).toUpperCase() === 'COMPLETED') && t.rewardAllocations?.[workerId] != null) {
        const pay = t.rewardAllocations[workerId]
        const key = `synth-settled-${t.id}`
        if (!items.some((i) => i.kind === 'settled' && i.taskId === t.id)) {
          items.push({
            id: key,
            kind: 'settled',
            icon: '💰',
            badgeText: '已发奖',
            badgeType: 'warning',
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
              ((rs === 'REJECTED' && i.kind === 'rejected') || (rs === 'APPROVED' && i.kind === 'approved')) &&
              Math.abs(i.timestamp - (sub.reviewedAt || sub.timestamp)) < 5000
          )
          if (!alreadyFromSse && !seenKeys.has(subKey)) {
            seenKeys.add(subKey)
            items.push({
              id: subKey,
              kind: rs === 'REJECTED' ? 'rejected' : 'approved',
              icon: rs === 'REJECTED' ? '❌' : '✅',
              badgeText: rs === 'REJECTED' ? '审核驳回' : '审核通过',
              badgeType: rs === 'REJECTED' ? 'error' : 'success',
              title: `${rs === 'REJECTED' ? '驳回通知' : '通过通知'} · ${t.title}`,
              detail:
                rs === 'REJECTED'
                  ? `驳回原因：${sub.reviewReason || '未符合采集要求，请重新拍摄'}`
                  : sub.reviewReason || '管理员已核验通过你的现场采集提交',
              metaText: sub.distanceWarning ? '⚠️ 距任务点偏远标记' : '',
              timestamp: sub.reviewedAt || sub.timestamp,
              taskId: t.id,
              actionLabel: rs === 'REJECTED' ? '📸 去重拍' : undefined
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
  if (s === 'APPROVED') return { text: '✅ 已通过', type: 'success' }
  if (s === 'AUTO_ACCEPTED') return { text: '✅ 自动通过', type: 'success' }
  if (s === 'REJECTED') return { text: '❌ 已驳回', type: 'error' }
  if (s === 'PENDING_SECOND_REVIEW') return { text: '🔍 一审通过 · 待复核', type: 'info' }
  if (s === 'PENDING_REVIEW') return { text: '⏳ 待审核', type: 'info' }
  return { text: '已提交', type: 'default' }
}

// Optional legacy M6 sensor stream tool (collapsed by default)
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
  <div class="space-y-3">
    <!-- Live Review & Earnings Feed -->
    <NCard size="small" class="rounded-2xl shadow-sm" title="🔔 实时审核与收益通知">
      <NEmpty
        v-if="feedItems.length === 0"
        description="暂无审核或收益动态：管理员派单、审核照片或结算发奖后会实时推送到这里"
        class="py-5"
      />
      <div v-else class="space-y-2">
        <div
          v-for="item in feedItems"
          :key="item.id"
          class="rounded-xl p-2.5 border transition-colors"
          :class="
            item.kind === 'rejected'
              ? 'bg-rose-500/10 border-rose-400/50'
              : item.kind === 'approved'
                ? 'bg-emerald-500/10 border-emerald-400/40'
                : item.kind === 'settled'
                  ? 'bg-amber-500/10 border-amber-400/40'
                  : 'bg-slate-50 dark:bg-slate-800/60 border-slate-200/70 dark:border-slate-700/60'
          "
        >
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0 flex-1 space-y-0.5">
              <div class="flex items-center gap-1.5 flex-wrap">
                <span>{{ item.icon }}</span>
                <strong class="text-xs sm:text-sm text-slate-900 dark:text-slate-100">
                  {{ item.title }}
                </strong>
                <NTag size="tiny" round :type="item.badgeType" :bordered="false">
                  {{ item.badgeText }}
                </NTag>
              </div>
              <div class="text-xs text-slate-600 dark:text-slate-300 break-words">
                {{ item.detail }}
              </div>
              <div class="flex items-center gap-2 text-[11px] text-slate-400 crowdos-mono">
                <span>{{ formatDateTimeShort(item.timestamp) }}</span>
                <span v-if="item.metaText" class="text-sky-500 dark:text-sky-400 font-medium">
                  · {{ item.metaText }}
                </span>
              </div>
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
    </NCard>

    <!-- My Recent Submissions -->
    <NCard
      v-if="recentSubmissions.length > 0"
      size="small"
      class="rounded-2xl shadow-sm"
      :title="`🧾 我的提交历史 (${recentSubmissions.length})`"
    >
      <div class="space-y-2">
        <div
          v-for="(sub, idx) in recentSubmissions.slice(0, 15)"
          :key="sub.submissionId || `${sub.taskId}-${sub.timestamp}-${idx}`"
          class="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60 border border-slate-200/60 dark:border-slate-700/60 flex items-center justify-between gap-2"
        >
          <div class="min-w-0 flex-1 space-y-0.5">
            <div class="flex items-center gap-1.5 flex-wrap">
              <span class="crowdos-mono text-xs font-semibold text-slate-800 dark:text-slate-100">
                {{ sub.taskId }}
              </span>
              <NTag size="tiny" round :type="getSubmissionReviewTag(sub).type">
                {{ getSubmissionReviewTag(sub).text }}
              </NTag>
              <NTag v-if="sub.distanceWarning" size="tiny" round type="warning">
                ⚠️ 距离偏远
              </NTag>
            </div>
            <div class="text-xs text-slate-600 dark:text-slate-300 truncate">
              {{
                sub.numericValue != null
                  ? `数值: ${sub.numericValue}`
                  : sub.categoryValue || sub.payload || (sub.mediaId ? '📷 现场实拍照片' : '已提交')
              }}
            </div>
            <div v-if="sub.reviewReason" class="text-[11px] text-rose-500 break-words">
              审语：{{ sub.reviewReason }}
            </div>
            <div
              v-if="sub.reusedFromSubmissionId || (sub.sensorReadings && Object.keys(sub.sensorReadings).length > 0)"
              class="flex flex-wrap gap-1 pt-0.5"
            >
              <NTag v-if="sub.reusedFromSubmissionId" size="tiny" round type="success" :bordered="false">
                ♻️ 复用数据
              </NTag>
              <NTag v-if="sub.sensorReadings?.barcode" size="tiny" round type="info" :bordered="false">
                📲 {{ String(sub.sensorReadings.barcode) }}
              </NTag>
              <NTag v-if="sub.sensorReadings?.audioDurationSec != null" size="tiny" round type="warning" :bordered="false">
                🎙️ {{ Number(sub.sensorReadings.audioDurationSec).toFixed(1) }}s
              </NTag>
              <NTag v-if="sub.sensorReadings?.compassHeadingDeg != null" size="tiny" round type="primary" :bordered="false">
                🧭 {{ sub.sensorReadings.compassHeadingDeg }}°
              </NTag>
              <NTag v-if="sub.sensorReadings?.ambientNoiseDb != null" size="tiny" round type="success" :bordered="false">
                🔊 {{ sub.sensorReadings.ambientNoiseDb }} dB
              </NTag>
            </div>
            <div class="text-[10px] text-slate-400 crowdos-mono">
              {{ formatTimeShort(sub.timestamp) }}
            </div>
          </div>

          <button
            v-if="findMediaForSubmission(sub, workerMedia)"
            type="button"
            class="shrink-0 w-12 h-12 rounded-lg overflow-hidden border border-slate-200 dark:border-slate-700"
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
    </NCard>

    <!-- My Uploaded Photos Gallery -->
    <NCard
      v-if="workerMedia.length > 0"
      size="small"
      class="rounded-2xl shadow-sm"
      :title="`📷 我上传的现场照片 (${workerMedia.length})`"
    >
      <div class="grid grid-cols-3 sm:grid-cols-4 gap-2">
        <button
          v-for="m in workerMedia.slice(0, 12)"
          :key="m.id"
          type="button"
          class="group rounded-xl overflow-hidden border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-left"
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
          <div class="px-1.5 py-1 text-[10px] text-slate-600 dark:text-slate-300 truncate">
            {{ m.caption || m.taskId || formatPhotoSize(m) }}
          </div>
        </button>
      </div>
    </NCard>

    <!-- Optional Advanced Device Sensor Stream (Collapsed by Default) -->
    <NCard size="small" class="rounded-2xl shadow-sm">
      <NCollapse>
        <NCollapseItem title="🌡 进阶功能：直接上报设备传感器数据流（可选）" name="sensor">
          <div class="space-y-2.5 pt-1">
            <div class="grid grid-cols-2 gap-2">
              <NSelect v-model:value="sensorForm.sensorType" :options="sensorTypeOptions" size="small" />
              <NInputNumber v-model:value="sensorForm.value" size="small" :step="0.1" />
            </div>
            <div class="flex flex-wrap gap-1.5">
              <NButton size="tiny" secondary @click="simulateSensorValue">🎲 随机模拟</NButton>
              <NButton size="tiny" secondary :loading="sensorBusy" @click="sampleMicForSensor">
                🎤 麦克风采样
              </NButton>
              <NButton size="tiny" type="primary" :loading="sensorBusy" @click="sendSensorData">
                📤 上报
              </NButton>
              <NButton size="tiny" quaternary :loading="sensorBusy" @click="querySensorStats">
                📊 查看统计
              </NButton>
            </div>

            <div
              v-if="sensorResult"
              class="text-xs p-2 rounded-lg bg-slate-50 dark:bg-slate-800/70 crowdos-mono"
            >
              状态：<strong>{{ sensorResult.status }}</strong>
              <span v-if="sensorResult.message"> · {{ sensorResult.message }}</span>
            </div>

            <div
              v-if="sensorSummary"
              class="grid grid-cols-3 gap-1.5 text-center text-xs crowdos-mono"
            >
              <div class="p-1.5 rounded-lg bg-slate-50 dark:bg-slate-800/70">
                <div class="text-[10px] text-slate-400">样本数</div>
                <strong>{{ sensorSummary.count }}</strong>
              </div>
              <div class="p-1.5 rounded-lg bg-slate-50 dark:bg-slate-800/70">
                <div class="text-[10px] text-slate-400">均值</div>
                <strong>{{ sensorSummary.avg.toFixed(1) }}</strong>
              </div>
              <div class="p-1.5 rounded-lg bg-slate-50 dark:bg-slate-800/70">
                <div class="text-[10px] text-slate-400">最新</div>
                <strong>{{ sensorSummary.latest.toFixed(1) }}</strong>
              </div>
            </div>
          </div>
        </NCollapseItem>
      </NCollapse>
    </NCard>
  </div>
</template>
