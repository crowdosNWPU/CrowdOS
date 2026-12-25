<script setup lang="ts">
import { computed, onMounted, reactive, ref, type Component } from 'vue'
import { NButton, NCheckbox, NEmpty, NPopconfirm, NProgress, NSpace, NTag, useMessage } from 'naive-ui'
import {
  Award,
  Bot,
  Car,
  Database,
  Plane,
  QrCode,
  RefreshCw,
  ShieldCheck,
  Trash2,
  Trophy,
  User,
  UserCheck,
  UserPlus,
  UserX,
  Users,
  Wallet
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { useAppStore } from '@/stores/app'
import type { LiveParticipantView, WorkerProfileResponse } from '@/types/crowdos'
import { formatSkillLabel, useI18n } from '@/utils/i18n'
import { formatShortTime, getWorkerTierMeta } from './opsContext'

const emit = defineEmits<{
  (e: 'quick-assign-worker', participantId: string): void
  (e: 'open-invite'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const activeSegment = ref<'ONLINE' | 'PROFILES'>('ONLINE')
const removingWorkerId = ref<string | null>(null)
const clearingVirtual = ref(false)
const purgeProfileMap = reactive<Record<string, boolean>>({})

const onlineHumans = computed<LiveParticipantView[]>(() =>
  store.participants
    .filter((p) => p.kind === 'HUMAN')
    .sort((a, b) => b.totalRewards - a.totalRewards || b.credibility - a.credibility)
)

const virtualWorkers = computed<LiveParticipantView[]>(() =>
  store.participants
    .filter((p) => p.kind !== 'HUMAN')
    .sort((a, b) => b.credibility - a.credibility || a.name.localeCompare(b.name))
)

const sortedProfiles = computed<WorkerProfileResponse[]>(() =>
  [...store.workerProfiles].sort(
    (a, b) => b.cumulativeReward - a.cumulativeReward || b.cumulativeCredibility - a.cumulativeCredibility
  )
)

const segmentOptions = computed<SegmentedOption[]>(() => [
  {
    value: 'ONLINE',
    label: t('实时在线真人', 'Live Field Workers'),
    badge: onlineHumans.value.length + virtualWorkers.value.length,
    icon: UserCheck
  },
  {
    value: 'PROFILES',
    label: t('跨场次永久档案与榜单', 'Permanent Profiles & Leaderboard'),
    badge: sortedProfiles.value.length,
    icon: Trophy
  }
])

const summaryStats = computed(() => {
  const totalReward = sortedProfiles.value.reduce((acc, p) => acc + (p.cumulativeReward || 0), 0)
  const avgCred =
    sortedProfiles.value.length > 0
      ? Math.round(
          sortedProfiles.value.reduce((acc, p) => acc + (p.cumulativeCredibility || 0), 0) /
            sortedProfiles.value.length
        )
      : onlineHumans.value.length > 0
        ? Math.round(
            onlineHumans.value.reduce((acc, w) => acc + (w.credibility || 0), 0) /
              onlineHumans.value.length
          )
        : 0
  return {
    onlineCount: onlineHumans.value.length,
    profileCount: sortedProfiles.value.length,
    totalReward,
    avgCred
  }
})

function isCurrentlyOnline(participantId: string): boolean {
  return store.participants.some((p) => p.id === participantId && p.status !== 'OFFLINE')
}

function isInLiveSession(participantId: string): boolean {
  return store.participants.some((p) => p.id === participantId)
}

function getNodeIconComponent(nodeType?: string, kind?: string): Component {
  if (nodeType === 'UAV') return Plane
  if (nodeType === 'VEHICLE') return Car
  if (kind && kind !== 'HUMAN') return Bot
  return User
}

function getRankBadgeClass(index: number): string {
  if (index === 0) return 'bg-amber-500/15 text-amber-600 dark:text-amber-400 border-amber-500/30'
  if (index === 1) return 'bg-slate-400/15 text-slate-600 dark:text-slate-300 border-slate-400/30'
  if (index === 2) return 'bg-orange-500/15 text-orange-600 dark:text-orange-400 border-orange-500/30'
  return 'bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] border-[var(--crowdos-border)]'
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

function handleSegmentChange(val: string): void {
  activeSegment.value = val as 'ONLINE' | 'PROFILES'
}

async function handleRemoveParticipant(participantId: string, displayName: string): Promise<void> {
  const purgeProfile = Boolean(purgeProfileMap[participantId])
  removingWorkerId.value = participantId
  try {
    const res = await store.deleteParticipant(participantId, purgeProfile)
    purgeProfileMap[participantId] = false
    const releasedCount = res.releasedTaskIds?.length ?? 0
    message.success(
      t(
        `已移除「${displayName}」${releasedCount > 0 ? `（释放 ${releasedCount} 个未结任务）` : ''}${res.purgedProfile ? '，已清空历史档案' : ''}`,
        `Removed "${displayName}"${releasedCount > 0 ? ` (${releasedCount} task(s) released)` : ''}${res.purgedProfile ? ', profile purged' : ''}`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('移除采集员失败', 'Failed to remove worker'))
  } finally {
    removingWorkerId.value = null
  }
}

async function handleClearVirtualNodes(): Promise<void> {
  clearingVirtual.value = true
  try {
    const res = await store.clearDemoData({ clearVirtualOnly: true })
    message.success(
      t(
        `已清空 ${res.removedParticipants} 个虚拟/测试节点`,
        `Removed ${res.removedParticipants} virtual/test node(s)`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('清空虚拟节点失败', 'Failed to clear virtual nodes'))
  } finally {
    clearingVirtual.value = false
  }
}

onMounted(() => {
  void store.refreshWorkerProfiles()
})
</script>

<template>
  <div class="space-y-5">
    <!-- Top Summary KPI Strip -->
    <div class="grid grid-cols-2 lg:grid-cols-4 gap-4">
      <div class="crowdos-surface-card p-4 sm:p-5 flex items-center gap-3.5">
        <div class="w-10 h-10 rounded-xl bg-emerald-500/10 text-emerald-600 dark:text-emerald-400 flex items-center justify-center shrink-0">
          <UserCheck class="w-5 h-5" :stroke-width="1.8" />
        </div>
        <div>
          <div class="text-xs text-[var(--crowdos-text-muted)]">{{ t('当前在线真人', 'Online Humans') }}</div>
          <div class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)]">
            {{ summaryStats.onlineCount }}
          </div>
        </div>
      </div>

      <div class="crowdos-surface-card p-4 sm:p-5 flex items-center gap-3.5">
        <div class="w-10 h-10 rounded-xl bg-blue-500/10 text-blue-600 dark:text-blue-400 flex items-center justify-center shrink-0">
          <Users class="w-5 h-5" :stroke-width="1.8" />
        </div>
        <div>
          <div class="text-xs text-[var(--crowdos-text-muted)]">{{ t('永久建档采集员', 'Archived Profiles') }}</div>
          <div class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)]">
            {{ summaryStats.profileCount }}
          </div>
        </div>
      </div>

      <div class="crowdos-surface-card p-4 sm:p-5 flex items-center gap-3.5">
        <div class="w-10 h-10 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 flex items-center justify-center shrink-0">
          <Wallet class="w-5 h-5" :stroke-width="1.8" />
        </div>
        <div>
          <div class="text-xs text-[var(--crowdos-text-muted)]">{{ t('累计发放奖励', 'Total Paid Rewards') }}</div>
          <div class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)]">
            ¥{{ summaryStats.totalReward.toFixed(1) }}
          </div>
        </div>
      </div>

      <div class="crowdos-surface-card p-4 sm:p-5 flex items-center gap-3.5">
        <div class="w-10 h-10 rounded-xl bg-violet-500/10 text-violet-600 dark:text-violet-400 flex items-center justify-center shrink-0">
          <ShieldCheck class="w-5 h-5" :stroke-width="1.8" />
        </div>
        <div>
          <div class="text-xs text-[var(--crowdos-text-muted)]">{{ t('团队平均信誉', 'Avg Credibility') }}</div>
          <div class="text-2xl font-bold crowdos-mono text-[var(--crowdos-text)]">
            {{ summaryStats.avgCred }}
          </div>
        </div>
      </div>
    </div>

    <!-- Toolbar: GlidingSegmented + Actions -->
    <div class="crowdos-surface-card p-4 flex flex-wrap items-center justify-between gap-3">
      <GlidingSegmented
        :model-value="activeSegment"
        :options="segmentOptions"
        :aria-label="t('采集员视图切换', 'Switch worker view')"
        @update:model-value="handleSegmentChange"
      />

      <NSpace :size="8" align="center">
        <NPopconfirm
          v-if="store.virtualWorkerCount > 0"
          @positive-click="handleClearVirtualNodes"
        >
          <template #trigger>
            <NButton size="small" type="warning" secondary :loading="clearingVirtual">
              <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              {{ t(`清空虚拟/测试节点 (${store.virtualWorkerCount})`, `Clear Virtual Nodes (${store.virtualWorkerCount})`) }}
            </NButton>
          </template>
          {{ t(`确定移除全部 ${store.virtualWorkerCount} 个虚拟/仿真测试节点吗？（真人采集员不受影响）`, `Remove all ${store.virtualWorkerCount} virtual/test nodes? Human workers remain untouched.`) }}
        </NPopconfirm>

        <NButton size="small" type="primary" secondary @click="emit('open-invite')">
          <template #icon><QrCode class="w-4 h-4" :stroke-width="1.8" /></template>
          {{ t('扫码邀人', 'Invite via QR') }}
        </NButton>
        <NButton
          size="small"
          secondary
          @click="
            () => {
              void store.refreshSnapshot()
              void store.refreshWorkerProfiles()
            }
          "
        >
          <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('刷新', 'Refresh') }}
        </NButton>
      </NSpace>
    </div>

    <!-- Section 1: Online Live Human Workers + Virtual Nodes -->
    <Transition name="crowdos-view" mode="out-in">
      <div v-if="activeSegment === 'ONLINE'" key="online" class="space-y-5">
        <div
          v-if="onlineHumans.length === 0 && virtualWorkers.length === 0"
          class="crowdos-surface-card p-12 flex flex-col items-center justify-center gap-4 text-center"
        >
          <NEmpty :description="t('当前暂无真人手机端在线', 'No live field workers online')" />
          <NButton size="small" type="primary" @click="emit('open-invite')">
            <template #icon><QrCode class="w-4 h-4" :stroke-width="1.8" /></template>
            {{ t('扫码邀请第一位真人加入', 'Invite First Field Worker') }}
          </NButton>
        </div>

        <!-- Online Human Workers Grid -->
        <div v-if="onlineHumans.length > 0" class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
          <div
            v-for="worker in onlineHumans"
            :key="worker.id"
            class="crowdos-surface-card p-4 sm:p-5 space-y-3.5 flex flex-col justify-between"
          >
            <div class="space-y-3">
              <div class="flex items-start justify-between gap-3">
                <div class="flex items-start gap-3 min-w-0">
                  <div class="w-10 h-10 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0">
                    <component :is="getNodeIconComponent(worker.nodeType, worker.kind)" class="w-5 h-5" :stroke-width="1.8" />
                  </div>
                  <div class="min-w-0">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <strong class="text-sm text-[var(--crowdos-text)] truncate">{{ worker.name }}</strong>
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
                            ? t('接单中', 'Available')
                            : worker.status === 'BUSY'
                              ? t('暂停接单', 'Busy')
                              : t('离线', 'Offline')
                        }}
                      </NTag>
                      <NTag
                        size="tiny"
                        round
                        :type="resolveWorkerTierAndGold(worker).tierMeta.type"
                      >
                        {{ resolveWorkerTierAndGold(worker).tierMeta.label }}
                      </NTag>
                    </div>
                    <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-1 flex flex-wrap gap-x-2.5 gap-y-0.5">
                      <span>{{ worker.id }}</span>
                      <span>{{ t('在办', 'Active') }} {{ worker.assignedTaskIds.length }} {{ t('单', 'tasks') }}</span>
                    </div>
                  </div>
                </div>

                <div class="text-right shrink-0">
                  <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-400">
                    ¥{{ worker.totalRewards.toFixed(2) }}
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                    {{ t('信誉', 'Cred') }} {{ worker.credibility }}/100
                  </div>
                </div>
              </div>

              <div class="flex flex-wrap items-center gap-1.5">
                <NTag v-if="worker.trusted" size="tiny" type="info" :bordered="false" round>
                  {{ t('可信采集员', 'Trusted') }}
                </NTag>
                <NTag size="tiny" round type="warning" :bordered="false" class="crowdos-mono">
                  {{ t('暗桩', 'Gold') }} {{ resolveWorkerTierAndGold(worker).goldPassed }}/{{ resolveWorkerTierAndGold(worker).goldAttempts }}
                  <span v-if="resolveWorkerTierAndGold(worker).goldAccuracyPct !== null">
                    ({{ resolveWorkerTierAndGold(worker).goldAccuracyPct }}%)
                  </span>
                </NTag>
                <NTag
                  v-for="sk in worker.skills"
                  :key="sk"
                  size="tiny"
                  :bordered="false"
                  type="default"
                >
                  {{ formatSkillLabel(sk) }}
                </NTag>
              </div>
            </div>

            <div class="flex items-center justify-between gap-2 pt-3 border-t border-[var(--crowdos-border)]">
              <div class="flex items-center gap-2 flex-1 min-w-0">
                <span class="text-[11px] text-[var(--crowdos-text-muted)] shrink-0">{{ t('电量', 'Bat') }}</span>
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

              <NSpace :size="4" align="center" class="shrink-0">
                <NButton
                  size="tiny"
                  type="primary"
                  secondary
                  @click="emit('quick-assign-worker', worker.id)"
                >
                  <template #icon><UserPlus class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                  {{ t('指派任务', 'Assign') }}
                </NButton>

                <NPopconfirm
                  @positive-click="handleRemoveParticipant(worker.id, worker.name)"
                  @negative-click="purgeProfileMap[worker.id] = false"
                >
                  <template #trigger>
                    <NButton
                      size="tiny"
                      type="error"
                      quaternary
                      :loading="removingWorkerId === worker.id"
                    >
                      <template #icon><UserX class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                      {{ t('移除', 'Remove') }}
                    </NButton>
                  </template>
                  <div class="space-y-2 max-w-[240px]">
                    <div class="text-xs font-medium leading-relaxed">
                      {{ t(`确定将「${worker.name}」移出当前场次吗？其未结算任务将自动释放回待派队列。`, `Remove "${worker.name}" from current session? Active tasks will be released.`) }}
                    </div>
                    <NCheckbox v-model:checked="purgeProfileMap[worker.id]" size="small">
                      <span class="text-xs">{{ t('同时清空历史档案 (不可恢复)', 'Also purge historical profile (irreversible)') }}</span>
                    </NCheckbox>
                  </div>
                </NPopconfirm>
              </NSpace>
            </div>
          </div>
        </div>

        <!-- Virtual / Simulation Nodes Section (when present) -->
        <div v-if="virtualWorkers.length > 0" class="space-y-3">
          <div class="flex flex-wrap items-center justify-between gap-2 px-1">
            <div class="flex items-center gap-2">
              <Bot class="w-4 h-4 text-amber-600 dark:text-amber-400" :stroke-width="1.85" />
              <h3 class="text-sm font-semibold text-[var(--crowdos-text)] m-0">
                {{ t('虚拟 / 仿真测试节点', 'Virtual / Simulated Nodes') }}
              </h3>
              <NTag size="tiny" round type="warning" :bordered="false" class="crowdos-mono">
                {{ virtualWorkers.length }}
              </NTag>
            </div>
            <NPopconfirm @positive-click="handleClearVirtualNodes">
              <template #trigger>
                <NButton size="tiny" type="warning" secondary :loading="clearingVirtual">
                  <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                  {{ t('清空虚拟/测试节点', 'Clear Virtual Nodes') }}
                </NButton>
              </template>
              {{ t(`确定清空全部 ${virtualWorkers.length} 个虚拟/测试节点吗？`, `Remove all ${virtualWorkers.length} virtual/test nodes?`) }}
            </NPopconfirm>
          </div>

          <div class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
            <div
              v-for="worker in virtualWorkers"
              :key="worker.id"
              class="crowdos-surface-card p-4 space-y-3 flex flex-col justify-between"
            >
              <div class="space-y-2.5">
                <div class="flex items-start justify-between gap-2.5">
                  <div class="flex items-start gap-2.5 min-w-0">
                    <div class="w-9 h-9 rounded-xl bg-amber-500/10 text-amber-600 dark:text-amber-400 flex items-center justify-center shrink-0">
                      <component :is="getNodeIconComponent(worker.nodeType, worker.kind)" class="w-4 h-4" :stroke-width="1.85" />
                    </div>
                    <div class="min-w-0">
                      <div class="flex items-center gap-1.5 flex-wrap">
                        <strong class="text-sm text-[var(--crowdos-text)] truncate">{{ worker.name }}</strong>
                        <NTag size="tiny" round type="warning" :bordered="false">
                          {{ worker.nodeType }}
                        </NTag>
                        <NTag size="tiny" round :bordered="false" type="default">
                          {{ t('虚拟节点', 'Virtual') }}
                        </NTag>
                      </div>
                      <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
                        {{ worker.id }} · {{ t('在办', 'Active') }} {{ worker.assignedTaskIds.length }}
                      </div>
                    </div>
                  </div>
                  <div class="text-right shrink-0">
                    <div class="text-xs font-semibold crowdos-mono text-[var(--crowdos-text)]">
                      {{ t('信誉', 'Cred') }} {{ worker.credibility }}
                    </div>
                    <div class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">
                      ¥{{ worker.totalRewards.toFixed(1) }}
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
                    {{ formatSkillLabel(sk) }}
                  </NTag>
                </div>
              </div>

              <div class="flex items-center justify-between gap-2 pt-2.5 border-t border-[var(--crowdos-border)]">
                <div class="flex items-center gap-2 flex-1 min-w-0">
                  <span class="text-[11px] text-[var(--crowdos-text-muted)] shrink-0">{{ t('电量', 'Bat') }}</span>
                  <NProgress
                    type="line"
                    :percentage="Math.round(worker.batteryLevel)"
                    :status="worker.batteryLevel < 25 ? 'error' : worker.batteryLevel < 55 ? 'warning' : 'success'"
                    :height="6"
                    class="flex-1"
                  />
                </div>

                <NPopconfirm
                  @positive-click="handleRemoveParticipant(worker.id, worker.name)"
                  @negative-click="purgeProfileMap[worker.id] = false"
                >
                  <template #trigger>
                    <NButton
                      size="tiny"
                      type="error"
                      quaternary
                      :loading="removingWorkerId === worker.id"
                    >
                      <template #icon><UserX class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                      {{ t('移除', 'Remove') }}
                    </NButton>
                  </template>
                  <div class="space-y-2 max-w-[240px]">
                    <div class="text-xs font-medium leading-relaxed">
                      {{ t(`确定移除虚拟节点「${worker.name}」吗？`, `Remove virtual node "${worker.name}"?`) }}
                    </div>
                    <NCheckbox v-model:checked="purgeProfileMap[worker.id]" size="small">
                      <span class="text-xs">{{ t('同时清空历史档案 (不可恢复)', 'Also purge historical profile (irreversible)') }}</span>
                    </NCheckbox>
                  </div>
                </NPopconfirm>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- Section 2: Persistent Cross-Campaign Worker Profiles & Leaderboard -->
      <div v-else key="profiles" class="space-y-4">
        <div class="px-4 py-3 rounded-2xl bg-[var(--crowdos-accent-soft)] border border-blue-500/20 text-xs text-[var(--crowdos-text)] flex items-center gap-2">
          <Database class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
          <span>
            {{ t('以下真人档案持久化保存在嵌入式 H2 数据库中；归档当前场次开启新场次后，累计信誉、收益与暗桩考评记录仍完整延续。', 'Persistent worker profiles stored in H2 database; cumulative credibility, rewards & gold-standard accuracy carry across campaigns.') }}
          </span>
        </div>

        <div v-if="sortedProfiles.length === 0" class="crowdos-surface-card p-12">
          <NEmpty :description="t('暂无持久化真人档案。扫码邀请真人上线并参与任务后将自动建档。', 'No permanent worker profiles yet. Invite workers via QR to start building profiles.')" />
        </div>

        <div v-else class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
          <div
            v-for="(prof, idx) in sortedProfiles"
            :key="prof.participantId"
            class="crowdos-surface-card p-4 sm:p-5 space-y-3.5 flex flex-col justify-between"
          >
            <div class="space-y-3">
              <div class="flex items-start justify-between gap-2">
                <div class="flex items-start gap-2.5 min-w-0">
                  <span
                    class="w-7 h-7 rounded-xl border text-xs font-bold crowdos-mono inline-flex items-center justify-center shrink-0 mt-0.5"
                    :class="getRankBadgeClass(idx)"
                  >
                    #{{ idx + 1 }}
                  </span>
                  <div class="min-w-0">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <strong class="text-sm text-[var(--crowdos-text)] truncate">
                        {{ prof.displayName }}
                      </strong>
                      <NTag size="tiny" round :type="getWorkerTierMeta(prof.workerTier).type">
                        {{ getWorkerTierMeta(prof.workerTier).label }}
                      </NTag>
                      <NTag
                        size="tiny"
                        round
                        :type="isCurrentlyOnline(prof.participantId) ? 'success' : 'default'"
                        :bordered="false"
                      >
                        {{ isCurrentlyOnline(prof.participantId) ? t('在线', 'Online') : t('离线', 'Offline') }}
                      </NTag>
                    </div>
                    <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
                      {{ prof.participantId }} · {{ formatShortTime(prof.lastSeenAt) }}
                    </div>
                  </div>
                </div>

                <div class="text-right shrink-0">
                  <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-400">
                    ¥{{ prof.cumulativeReward.toFixed(2) }}
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                    {{ t('信誉', 'Cred') }} {{ prof.cumulativeCredibility }}
                  </div>
                </div>
              </div>

              <div class="grid grid-cols-4 gap-2 text-center text-[11px]">
                <div class="py-2 px-1.5 rounded-xl bg-[var(--crowdos-surface-muted)]">
                  <div class="text-[var(--crowdos-text-muted)]">{{ t('完成', 'Done') }}</div>
                  <div class="font-bold crowdos-mono text-[var(--crowdos-text)] mt-0.5">
                    {{ prof.totalCompletedTasks }}
                  </div>
                </div>
                <div class="py-2 px-1.5 rounded-xl bg-emerald-500/10">
                  <div class="text-emerald-700 dark:text-emerald-400">{{ t('通过', 'Approved') }}</div>
                  <div class="font-bold crowdos-mono text-emerald-700 dark:text-emerald-300 mt-0.5">
                    {{ prof.totalApprovedSubmissions }}
                  </div>
                </div>
                <div class="py-2 px-1.5 rounded-xl bg-rose-500/10">
                  <div class="text-rose-600 dark:text-rose-400">{{ t('驳回', 'Rejected') }}</div>
                  <div class="font-bold crowdos-mono text-rose-600 dark:text-rose-300 mt-0.5">
                    {{ prof.totalRejectedSubmissions }}
                  </div>
                </div>
                <div class="py-2 px-1.5 rounded-xl bg-amber-500/10">
                  <div class="text-amber-700 dark:text-amber-400 inline-flex items-center gap-0.5 justify-center">
                    <Award class="w-3 h-3" :stroke-width="1.8" />
                    {{ t('暗桩', 'Gold') }}
                  </div>
                  <div class="font-bold crowdos-mono text-amber-700 dark:text-amber-300 mt-0.5">
                    {{ prof.goldPassed ?? 0 }}/{{ prof.goldAttempts ?? 0 }}
                    <span v-if="formatProfileGoldPct(prof) !== null" class="text-[10px] font-normal">
                      ({{ formatProfileGoldPct(prof) }}%)
                    </span>
                  </div>
                </div>
              </div>
            </div>

            <div class="flex flex-wrap items-center justify-between gap-2 pt-3 border-t border-[var(--crowdos-border)]">
              <div class="flex flex-wrap gap-1">
                <NTag
                  v-for="sk in prof.skills"
                  :key="sk"
                  size="tiny"
                  :bordered="false"
                  type="default"
                >
                  {{ formatSkillLabel(sk) }}
                </NTag>
              </div>
              <NSpace :size="4" align="center">
                <NButton
                  v-if="isCurrentlyOnline(prof.participantId)"
                  size="tiny"
                  type="primary"
                  secondary
                  @click="emit('quick-assign-worker', prof.participantId)"
                >
                  <template #icon><UserPlus class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                  {{ t('指派任务', 'Assign') }}
                </NButton>
                <NPopconfirm
                  v-if="isInLiveSession(prof.participantId)"
                  @positive-click="handleRemoveParticipant(prof.participantId, prof.displayName)"
                  @negative-click="purgeProfileMap[prof.participantId] = false"
                >
                  <template #trigger>
                    <NButton
                      size="tiny"
                      type="error"
                      quaternary
                      :loading="removingWorkerId === prof.participantId"
                    >
                      <template #icon><UserX class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                      {{ t('移除', 'Remove') }}
                    </NButton>
                  </template>
                  <div class="space-y-2 max-w-[240px]">
                    <div class="text-xs font-medium leading-relaxed">
                      {{ t(`确定将「${prof.displayName}」移出当前场次吗？`, `Remove "${prof.displayName}" from current session?`) }}
                    </div>
                    <NCheckbox v-model:checked="purgeProfileMap[prof.participantId]" size="small">
                      <span class="text-xs">{{ t('同时清空历史档案 (不可恢复)', 'Also purge historical profile (irreversible)') }}</span>
                    </NCheckbox>
                  </div>
                </NPopconfirm>
              </NSpace>
            </div>
          </div>
        </div>
      </div>
    </Transition>
  </div>
</template>
