<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { NButton, NEmpty, NProgress, NScrollbar, NSpace, NTag } from 'naive-ui'
import { useAppStore } from '@/stores/app'
import {
  NODE_TYPE_LABELS,
  type LiveParticipantView,
  type NodeType,
  type WorkerProfileResponse
} from '@/types/crowdos'
import { formatShortTime, getWorkerTierMeta } from './opsContext'

const emit = defineEmits<{
  (e: 'quick-assign-worker', participantId: string): void
  (e: 'open-invite'): void
}>()

const store = useAppStore()
const activeSegment = ref<'ONLINE' | 'PROFILES'>('ONLINE')

const onlineHumans = computed<LiveParticipantView[]>(() =>
  store.participants
    .filter((p) => p.kind === 'HUMAN')
    .sort((a, b) => b.totalRewards - a.totalRewards || b.credibility - a.credibility)
)

const sortedProfiles = computed<WorkerProfileResponse[]>(() =>
  [...store.workerProfiles].sort(
    (a, b) => b.cumulativeReward - a.cumulativeReward || b.cumulativeCredibility - a.cumulativeCredibility
  )
)

function isCurrentlyOnline(participantId: string): boolean {
  return store.participants.some((p) => p.id === participantId && p.status !== 'OFFLINE')
}

function getNodeIcon(nodeType?: string): string {
  if (!nodeType) return '🚶'
  return NODE_TYPE_LABELS[nodeType as NodeType]?.icon ?? '🚶'
}

function getMedal(index: number): string {
  if (index === 0) return '🥇'
  if (index === 1) return '🥈'
  if (index === 2) return '🥉'
  return `#${index + 1}`
}

function resolveWorkerTierAndGold(worker: LiveParticipantView): {
  tierMeta: ReturnType<typeof getWorkerTierMeta>
  goldPassed: number
  goldAttempts: number
  goldAccuracyPct: number | null
} {
  const prof = store.workerProfiles.find((p) => p.participantId === worker.id)
  const tierMeta = getWorkerTierMeta(worker.workerTier ?? prof?.workerTier)
  const goldAttempts = Math.max(worker.goldAttempts ?? 0, prof?.goldAttempts ?? 0)
  const goldPassed = Math.max(worker.goldPassed ?? 0, prof?.goldPassed ?? 0)
  const rawAcc =
    goldAttempts > 0
      ? (goldPassed / goldAttempts) * 100
      : typeof worker.goldAccuracy === 'number' && worker.goldAccuracy > 0
        ? worker.goldAccuracy <= 1
          ? worker.goldAccuracy * 100
          : worker.goldAccuracy
        : null
  return {
    tierMeta,
    goldPassed,
    goldAttempts,
    goldAccuracyPct: rawAcc !== null ? Math.round(rawAcc) : null
  }
}

function formatProfileGoldPct(prof: WorkerProfileResponse): number | null {
  const attempts = prof.goldAttempts ?? 0
  const passed = prof.goldPassed ?? 0
  if (attempts > 0) return Math.round((passed / attempts) * 100)
  if (typeof prof.goldAccuracy === 'number' && prof.goldAccuracy > 0) {
    return Math.round(prof.goldAccuracy <= 1 ? prof.goldAccuracy * 100 : prof.goldAccuracy)
  }
  return null
}

onMounted(() => {
  void store.refreshWorkerProfiles()
})
</script>

<template>
  <div class="space-y-3">
    <!-- Segment Switcher & Refresh -->
    <div class="flex flex-wrap items-center justify-between gap-2">
      <NSpace :size="6">
        <NButton
          size="tiny"
          :type="activeSegment === 'ONLINE' ? 'primary' : 'default'"
          :secondary="activeSegment !== 'ONLINE'"
          @click="activeSegment = 'ONLINE'"
        >
          🟢 实时在线真人 ({{ onlineHumans.length }})
        </NButton>
        <NButton
          size="tiny"
          :type="activeSegment === 'PROFILES' ? 'primary' : 'default'"
          :secondary="activeSegment !== 'PROFILES'"
          @click="activeSegment = 'PROFILES'"
        >
          🏆 跨场次永久档案与榜单 ({{ sortedProfiles.length }})
        </NButton>
      </NSpace>

      <NSpace :size="4">
        <NButton size="tiny" secondary @click="emit('open-invite')">📷 扫码邀人</NButton>
        <NButton
          size="tiny"
          quaternary
          @click="
            () => {
              void store.refreshSnapshot()
              void store.refreshWorkerProfiles()
            }
          "
        >
          ↻ 刷新
        </NButton>
      </NSpace>
    </div>

    <!-- Section 1: Online Live Human Workers -->
    <NScrollbar v-if="activeSegment === 'ONLINE'" class="max-h-[540px] pr-1">
      <div
        v-if="onlineHumans.length === 0"
        class="py-8 flex flex-col items-center justify-center gap-3 text-center"
      >
        <NEmpty description="当前暂无真人手机端在线" />
        <NButton size="small" type="primary" @click="emit('open-invite')">
          📷 扫码邀请第一位真人加入
        </NButton>
      </div>

      <div v-else class="space-y-2.5">
        <div
          v-for="worker in onlineHumans"
          :key="worker.id"
          class="p-3 rounded-xl border border-slate-200 dark:border-slate-700/80 bg-white/80 dark:bg-slate-800/40 space-y-2"
        >
          <div class="flex items-start justify-between gap-2">
            <div>
              <div class="flex items-center gap-1.5 flex-wrap">
                <span>{{ getNodeIcon(worker.nodeType) }}</span>
                <strong class="text-sm text-slate-900 dark:text-slate-100">{{ worker.name }}</strong>
                <NTag
                  size="tiny"
                  round
                  :type="
                    worker.status === 'AVAILABLE'
                      ? 'success'
                      : worker.status === 'BUSY'
                        ? 'warning'
                        : 'default'
                  "
                >
                  {{
                    worker.status === 'AVAILABLE'
                      ? '接单中'
                      : worker.status === 'BUSY'
                        ? '暂停接单'
                        : '离线'
                  }}
                </NTag>
                <NTag
                  size="tiny"
                  round
                  :type="resolveWorkerTierAndGold(worker).tierMeta.type"
                >
                  {{ resolveWorkerTierAndGold(worker).tierMeta.label }}
                </NTag>
                <NTag v-if="worker.trusted" size="tiny" type="info" :bordered="false">
                  ⭐ 可信采集员
                </NTag>
                <NTag size="tiny" round type="warning" :bordered="false" class="crowdos-mono">
                  🏆 暗桩通过 {{ resolveWorkerTierAndGold(worker).goldPassed }}/{{ resolveWorkerTierAndGold(worker).goldAttempts }}
                  <span v-if="resolveWorkerTierAndGold(worker).goldAccuracyPct !== null">
                    ({{ resolveWorkerTierAndGold(worker).goldAccuracyPct }}%)
                  </span>
                </NTag>
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5 flex flex-wrap gap-2.5">
                <span>{{ worker.id }}</span>
                <span>位置 ({{ worker.x.toFixed(1) }}, {{ worker.y.toFixed(1) }})</span>
                <span>在办 {{ worker.assignedTaskIds.length }} 单</span>
              </div>
            </div>

            <div class="text-right shrink-0">
              <div class="text-sm font-bold crowdos-mono text-amber-500">
                ¥{{ worker.totalRewards.toFixed(2) }}
              </div>
              <div class="text-[11px] text-slate-400 crowdos-mono">
                信誉 {{ worker.credibility }} / 100
              </div>
            </div>
          </div>

          <div v-if="worker.skills.length > 0" class="flex flex-wrap gap-1">
            <NTag
              v-for="sk in worker.skills"
              :key="sk"
              size="tiny"
              :bordered="false"
              type="default"
            >
              #{{ sk }}
            </NTag>
          </div>

          <div class="flex items-center justify-between gap-3 pt-1">
            <div class="flex items-center gap-2 flex-1">
              <span class="text-[11px] text-slate-400 shrink-0">电量</span>
              <NProgress
                type="line"
                :percentage="Math.round(worker.batteryLevel)"
                :status="
                  worker.batteryLevel < 25
                    ? 'error'
                    : worker.batteryLevel < 55
                      ? 'warning'
                      : 'success'
                "
                :height="6"
                class="flex-1"
              />
            </div>

            <NButton
              size="tiny"
              type="primary"
              secondary
              @click="emit('quick-assign-worker', worker.id)"
            >
              📌 指派任务
            </NButton>
          </div>
        </div>
      </div>
    </NScrollbar>

    <!-- Section 2: Persistent Cross-Campaign Worker Profiles & Leaderboard -->
    <NScrollbar v-else class="max-h-[540px] pr-1">
      <div class="mb-2.5 px-2.5 py-2 rounded-lg bg-sky-50/70 dark:bg-sky-950/30 border border-sky-200/70 dark:border-sky-800/40 text-xs text-sky-800 dark:text-sky-200">
        💾 以下真人档案持久化保存在嵌入式 H2 数据库中；即使归档当前场次开启新场次，累计信誉、累计收益与历史审核记录也会永久保留。
      </div>

      <NEmpty
        v-if="sortedProfiles.length === 0"
        description="暂无持久化真人档案。扫码邀请真人上线并参与任务后将自动建档。"
        class="py-8"
      />

      <div v-else class="space-y-2.5">
        <div
          v-for="(prof, idx) in sortedProfiles"
          :key="prof.participantId"
          class="p-3 rounded-xl border border-slate-200 dark:border-slate-700/80 bg-white/80 dark:bg-slate-800/40 space-y-2"
        >
          <div class="flex items-start justify-between gap-2">
            <div class="flex items-start gap-2">
              <span class="text-base leading-none mt-0.5 w-6 text-center shrink-0">
                {{ getMedal(idx) }}
              </span>
              <div>
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-sm text-slate-900 dark:text-slate-100">
                    {{ prof.displayName }}
                  </strong>
                  <NTag
                    size="tiny"
                    round
                    :type="getWorkerTierMeta(prof.workerTier).type"
                  >
                    {{ getWorkerTierMeta(prof.workerTier).label }}
                  </NTag>
                  <NTag
                    size="tiny"
                    round
                    :type="isCurrentlyOnline(prof.participantId) ? 'success' : 'default'"
                    :bordered="false"
                  >
                    {{ isCurrentlyOnline(prof.participantId) ? '🟢 当前在线' : '离线存档' }}
                  </NTag>
                </div>
                <div class="text-[11px] text-slate-400 crowdos-mono mt-0.5">
                  {{ prof.participantId }} · 最近活跃 {{ formatShortTime(prof.lastSeenAt) }}
                </div>
              </div>
            </div>

            <div class="text-right shrink-0">
              <div class="text-sm font-bold crowdos-mono text-amber-500">
                ¥{{ prof.cumulativeReward.toFixed(2) }}
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono">
                累计信誉 {{ prof.cumulativeCredibility }}
              </div>
            </div>
          </div>

          <div class="grid grid-cols-4 gap-1.5 text-center text-[11px]">
            <div class="py-1.5 px-1.5 rounded-lg bg-slate-50 dark:bg-slate-900/50">
              <div class="text-slate-400">完成任务</div>
              <div class="font-bold crowdos-mono text-slate-800 dark:text-slate-100">
                {{ prof.totalCompletedTasks }}
              </div>
            </div>
            <div class="py-1.5 px-1.5 rounded-lg bg-emerald-50/70 dark:bg-emerald-950/30">
              <div class="text-emerald-600 dark:text-emerald-400">审核通过</div>
              <div class="font-bold crowdos-mono text-emerald-700 dark:text-emerald-300">
                {{ prof.totalApprovedSubmissions }}
              </div>
            </div>
            <div class="py-1.5 px-1.5 rounded-lg bg-rose-50/70 dark:bg-rose-950/30">
              <div class="text-rose-500">审核驳回</div>
              <div class="font-bold crowdos-mono text-rose-600 dark:text-rose-400">
                {{ prof.totalRejectedSubmissions }}
              </div>
            </div>
            <div class="py-1.5 px-1.5 rounded-lg bg-amber-50/70 dark:bg-amber-950/30">
              <div class="text-amber-700 dark:text-amber-300">🏆 暗桩通过</div>
              <div class="font-bold crowdos-mono text-amber-600 dark:text-amber-300">
                {{ prof.goldPassed ?? 0 }}/{{ prof.goldAttempts ?? 0 }}
                <span v-if="formatProfileGoldPct(prof) !== null" class="text-[10px] font-normal">
                  ({{ formatProfileGoldPct(prof) }}%)
                </span>
              </div>
            </div>
          </div>

          <div class="flex flex-wrap items-center justify-between gap-2 pt-1">
            <div class="flex flex-wrap gap-1">
              <NTag
                v-for="sk in prof.skills"
                :key="sk"
                size="tiny"
                :bordered="false"
                type="default"
              >
                #{{ sk }}
              </NTag>
            </div>
            <NButton
              v-if="isCurrentlyOnline(prof.participantId)"
              size="tiny"
              type="primary"
              secondary
              @click="emit('quick-assign-worker', prof.participantId)"
            >
              📌 指派任务
            </NButton>
          </div>
        </div>
      </div>
    </NScrollbar>
  </div>
</template>
