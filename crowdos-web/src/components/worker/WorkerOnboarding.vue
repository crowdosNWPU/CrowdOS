<script setup lang="ts">
import { computed, reactive, ref, watch, type Component } from 'vue'
import {
  NAlert,
  NButton,
  NInput,
  NInputNumber,
  NSelect,
  NTag,
  type SelectOption
} from 'naive-ui'
import {
  Award,
  Battery,
  BatteryCharging,
  Camera,
  Car,
  Check,
  ChevronDown,
  ChevronUp,
  Dices,
  Footprints,
  Info,
  LocateFixed,
  LogOut,
  Map as MapIcon,
  MapPin,
  Pause,
  Plane,
  Play,
  Satellite,
  ShieldCheck,
  Square,
  SquarePen,
  Thermometer,
  UserPlus,
  Video,
  Volume2,
  Wifi,
  Wind
} from 'lucide-vue-next'
import CampusMap from '@/components/CampusMap.vue'
import { SKILL_CATALOG, formatSkillLabel, useI18n } from '@/utils/i18n'
import {
  NWPU_LANDMARKS,
  type CampusKey,
  type LiveParticipantView,
  type LiveTaskView,
  type NodeType,
  type ParticipantTrajectoryResponse,
  type PrivacyConfigResponse,
  type TrajectoryPoint,
  type WorkerProfileResponse
} from '@/types/crowdos'
import {
  formatTimeShort,
  getTierProgressMeta,
  getWorkerDisplayCredibility,
  getWorkerTierBadge,
  normalizeNodeType,
  normalizeWorkerTier,
  type CachedWorkerDraft
} from './workerUtils'

const props = defineProps<{
  campus: CampusKey
  profile: LiveParticipantView | null
  persistentProfile: WorkerProfileResponse | null
  assignedTasks: LiveTaskView[]
  approvedCount: number
  rejectedCount: number
  trajectoryPoints: TrajectoryPoint[]
  trajectoryTotalPoints: number
  gpsTracking: boolean
  gpsStatusText: string
  currentLatLng: { lat: number; lng: number } | null
  walking: boolean
  recharging: boolean
  submittingProfile: boolean
  rejoinBannerText: string
  cachedDraft: CachedWorkerDraft | null
  privacyConfig: PrivacyConfigResponse | null
  hasSubmissions: boolean
}>()

const emit = defineEmits<{
  (
    e: 'save-profile',
    payload: {
      name: string
      nodeType: NodeType
      bidCost: number
      skills: string[]
      x: number
      y: number
    }
  ): void
  (e: 'toggle-status', status: 'AVAILABLE' | 'BUSY'): void
  (e: 'switch-account'): void
  (e: 'recharge'): void
  (e: 'locate-gps'): void
  (e: 'toggle-gps-watch'): void
  (e: 'simulate-walk'): void
  (e: 'coords-preview', coords: { x: number; y: number }): void
}>()

const { locale, isEn, t } = useI18n()

const editingProfile = ref<boolean>(!props.profile)
const showGpsDrawer = ref<boolean>(false)
const showMapPanel = ref<boolean>(false)

const SKILL_ICON_BY_KEY: Record<string, Component> = {
  photo: Camera,
  camera: Video,
  gps: MapPin,
  noise: Volume2,
  air: Wind,
  traffic: Car,
  temperature: Thermometer,
  wifi: Wifi
}

function getSkillIcon(key: string): Component {
  return SKILL_ICON_BY_KEY[key.toLowerCase()] ?? Camera
}

const form = reactive({
  name: props.profile?.name || props.cachedDraft?.name || '',
  nodeType: normalizeNodeType(props.profile?.nodeType || props.cachedDraft?.nodeType || 'HUMAN'),
  bidCost: props.profile?.bidCost ?? props.cachedDraft?.bidCost ?? 12,
  skills: props.profile?.skills?.length
    ? [...props.profile.skills]
    : props.cachedDraft?.skills?.length
      ? [...props.cachedDraft.skills]
      : ['photo', 'gps', 'noise', 'air'],
  x: props.profile?.x ?? props.cachedDraft?.x ?? 48,
  y: props.profile?.y ?? props.cachedDraft?.y ?? 50
})

const nodeTypeOptions = computed<SelectOption[]>(() => [
  { label: t('行人终端 (HUMAN)', 'Human (HUMAN)'), value: 'HUMAN' },
  { label: t('无人机 (UAV)', 'Drone (UAV)'), value: 'UAV' },
  { label: t('车载终端 (VEHICLE)', 'Vehicle (VEHICLE)'), value: 'VEHICLE' }
])

const onboardingSteps = computed(() => [
  { idx: 1, text: t('完善资料', 'Profile') },
  { idx: 2, text: t('大厅抢单', 'Claim') },
  { idx: 3, text: t('实拍领奖', 'Earn') }
])

watch(
  () => props.profile,
  (next, prev) => {
    if (next) {
      form.name = next.name
      form.nodeType = normalizeNodeType(next.nodeType)
      form.bidCost = next.bidCost
      form.skills = [...(next.skills || [])]
      form.x = Number(next.x.toFixed(2))
      form.y = Number(next.y.toFixed(2))
      if (!prev) {
        editingProfile.value = false
        showMapPanel.value = false
      }
    } else {
      editingProfile.value = true
    }
  },
  { immediate: true }
)

watch(
  () => props.cachedDraft,
  (draft) => {
    if (!props.profile && draft) {
      if (!form.name && draft.name) form.name = draft.name
      form.nodeType = normalizeNodeType(draft.nodeType)
      form.bidCost = draft.bidCost
      if (draft.skills.length) form.skills = [...draft.skills]
      form.x = draft.x
      form.y = draft.y
    }
  }
)

const activeStep = computed<1 | 2 | 3>(() => {
  if (!props.profile) return 1
  if (props.assignedTasks.length === 0 && !props.hasSubmissions) return 2
  return 3
})

const displayCredibility = computed(() =>
  getWorkerDisplayCredibility(props.profile, props.persistentProfile?.cumulativeCredibility)
)

const displayReward = computed(() => {
  const live = props.profile?.totalRewards ?? 0
  const cumulative = props.persistentProfile?.cumulativeReward ?? 0
  return Math.max(live, cumulative)
})

const displayApproved = computed(() =>
  Math.max(props.approvedCount, props.persistentProfile?.totalApprovedSubmissions ?? 0)
)

const displayRejected = computed(() =>
  Math.max(props.rejectedCount, props.persistentProfile?.totalRejectedSubmissions ?? 0)
)

const currentWorkerTier = computed(() =>
  normalizeWorkerTier(props.profile?.workerTier ?? props.persistentProfile?.workerTier)
)

const currentTierBadge = computed(() => getWorkerTierBadge(currentWorkerTier.value, locale.value))

const tierProgress = computed(() =>
  getTierProgressMeta(currentWorkerTier.value, displayCredibility.value, locale.value)
)

const goldAttempts = computed(() =>
  Math.max(props.profile?.goldAttempts ?? 0, props.persistentProfile?.goldAttempts ?? 0)
)

const goldPassed = computed(() =>
  Math.max(props.profile?.goldPassed ?? 0, props.persistentProfile?.goldPassed ?? 0)
)

const goldAccuracyPct = computed<number | null>(() => {
  if (goldAttempts.value > 0) {
    return Math.round((goldPassed.value / goldAttempts.value) * 100)
  }
  const raw = props.profile?.goldAccuracy ?? props.persistentProfile?.goldAccuracy
  if (typeof raw === 'number' && Number.isFinite(raw) && raw > 0) {
    return Math.round(raw <= 1 ? raw * 100 : raw)
  }
  return null
})

const batteryPct = computed(() => {
  const val = props.profile?.batteryLevel ?? 100
  return Math.round(Math.max(0, Math.min(100, val)))
})

const nodeIconComponent = computed<Component>(() => {
  const nt = normalizeNodeType(props.profile?.nodeType)
  if (nt === 'UAV') return Plane
  if (nt === 'VEHICLE') return Car
  return Footprints
})

const mapTrajectories = computed<ParticipantTrajectoryResponse[]>(() => {
  if (!props.profile || props.trajectoryPoints.length < 2) return []
  return [
    {
      participantId: props.profile.id,
      participantName: props.profile.name,
      nodeType: props.profile.nodeType,
      kind: props.profile.kind,
      pointCount: props.trajectoryPoints.length,
      points: props.trajectoryPoints
    }
  ]
})

const lastTrajPoint = computed<TrajectoryPoint | null>(() => {
  if (props.trajectoryPoints.length === 0) return null
  return props.trajectoryPoints[props.trajectoryPoints.length - 1]
})

const needsHttpsHint = computed(() => {
  if (typeof window === 'undefined') return false
  return (
    !window.isSecureContext &&
    window.location.hostname !== 'localhost' &&
    window.location.hostname !== '127.0.0.1'
  )
})

const selectedPoint = computed(() => ({ x: form.x, y: form.y }))

function toggleSkill(skillKey: string): void {
  const idx = form.skills.indexOf(skillKey)
  if (idx >= 0) {
    form.skills.splice(idx, 1)
  } else {
    form.skills.push(skillKey)
  }
}

function selectLandmark(x: number, y: number): void {
  form.x = x
  form.y = y
  emit('coords-preview', { x, y })
}

function handleMapPick(pos: { x: number; y: number }): void {
  if (props.profile && !editingProfile.value) return
  form.x = pos.x
  form.y = pos.y
  emit('coords-preview', { x: pos.x, y: pos.y })
}

function fillQuickNickname(): void {
  const num = Math.floor(10 + Math.random() * 89)
  form.name = `西工大采集员-${num}`
}

function handleSubmit(): void {
  emit('save-profile', {
    name: form.name.trim(),
    nodeType: form.nodeType,
    bidCost: Number.isFinite(form.bidCost) ? form.bidCost : 12,
    skills: [...form.skills],
    x: Number(form.x),
    y: Number(form.y)
  })
}

function handleLocateBtn(): void {
  emit('locate-gps')
}

function syncExternalCoords(x: number, y: number): void {
  form.x = Number(x.toFixed(2))
  form.y = Number(y.toFixed(2))
}

defineExpose({
  syncExternalCoords,
  openEditor: () => {
    editingProfile.value = true
  }
})
</script>

<template>
  <div class="space-y-4">
    <!-- Rejoin notice if previous session expired -->
    <NAlert v-if="!profile && rejoinBannerText" type="info" class="rounded-2xl text-xs">
      {{ rejoinBannerText }}
    </NAlert>

    <!-- ================================================================== -->
    <!-- REGISTERED STATE: Premise / Toloka Compact Wallet & Trust Hero Card -->
    <!-- ================================================================== -->
    <section
      v-if="profile"
      class="crowdos-surface-card p-4 space-y-4"
      aria-label="我的钱包与采集档案"
    >
      <!-- Top Row: Identity + Availability Toggle + Edit -->
      <div class="flex items-center justify-between gap-2">
        <div class="min-w-0 flex items-center gap-2.5">
          <div
            class="w-10 h-10 rounded-2xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0"
          >
            <component :is="nodeIconComponent" class="w-5 h-5" :stroke-width="1.8" />
          </div>
          <div class="min-w-0">
            <div class="flex items-center gap-1.5 flex-wrap">
              <strong class="text-[15px] font-semibold text-[var(--crowdos-text)] truncate">
                {{ profile.name }}
              </strong>
              <span
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium"
                :class="
                  profile.status === 'AVAILABLE'
                    ? 'bg-emerald-500/12 text-emerald-600 dark:text-emerald-400'
                    : 'bg-amber-500/12 text-amber-600 dark:text-amber-400'
                "
              >
                <span
                  class="w-1.5 h-1.5 rounded-full"
                  :class="profile.status === 'AVAILABLE' ? 'bg-emerald-500' : 'bg-amber-500'"
                />
                {{ profile.status === 'AVAILABLE' ? t('接单中', 'Available') : t('已暂停', 'Paused') }}
              </span>
              <span
                v-if="profile.trusted || displayCredibility >= 60"
                class="inline-flex items-center gap-0.5 text-[11px] font-medium text-[var(--crowdos-accent)]"
                :title="t('可信采集员', 'Trusted Worker')"
              >
                <ShieldCheck class="w-3.5 h-3.5" :stroke-width="1.85" />
                {{ t('可信', 'Trusted') }}
              </span>
            </div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono truncate mt-0.5">
              {{ t('期望报酬', 'Bid') }} ¥{{ profile.bidCost.toFixed(0) }} · {{ profile.skills.length }}
              {{ t('项技能', 'skills') }}
            </div>
          </div>
        </div>

        <div class="flex items-center gap-1.5 shrink-0">
          <button
            type="button"
            class="h-8 px-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-xs font-medium text-[var(--crowdos-text)] inline-flex items-center gap-1 cursor-pointer hover:border-blue-500/40 transition-colors"
            @click="emit('toggle-status', profile.status === 'AVAILABLE' ? 'BUSY' : 'AVAILABLE')"
          >
            <Pause v-if="profile.status === 'AVAILABLE'" class="w-3.5 h-3.5" :stroke-width="1.85" />
            <Play v-else class="w-3.5 h-3.5 text-emerald-500" :stroke-width="1.85" />
            <span>{{ profile.status === 'AVAILABLE' ? t('暂停', 'Pause') : t('接单', 'Resume') }}</span>
          </button>
          <button
            type="button"
            class="h-8 w-8 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] inline-flex items-center justify-center cursor-pointer transition-colors"
            :title="editingProfile ? t('收起资料编辑', 'Close profile editor') : t('编辑个人资料与技能', 'Edit profile & skills')"
            :aria-label="editingProfile ? t('收起资料编辑', 'Close profile editor') : t('编辑个人资料与技能', 'Edit profile & skills')"
            @click="editingProfile = !editingProfile"
          >
            <SquarePen class="w-4 h-4" :stroke-width="1.8" />
          </button>
        </div>
      </div>

      <!-- Hero Wallet & Trust Metrics -->
      <div
        class="rounded-2xl p-4 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-3.5"
      >
        <div class="flex items-end justify-between gap-3">
          <div>
            <div class="text-[11px] font-medium text-[var(--crowdos-text-muted)]">
              {{ t('累计收益', 'Total Earnings') }}
            </div>
            <div
              class="text-[28px] leading-none font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-1"
            >
              ¥{{ displayReward.toFixed(2) }}
            </div>
          </div>

          <div class="text-right">
            <div class="text-[11px] font-medium text-[var(--crowdos-text-muted)]">
              {{ t('信誉分', 'Credibility') }}
            </div>
            <div class="text-xl leading-none font-bold crowdos-mono text-[var(--crowdos-text)] mt-1">
              {{ displayCredibility }}
              <span class="text-xs font-normal text-[var(--crowdos-text-muted)]">/100</span>
            </div>
          </div>
        </div>

        <!-- Secondary Stats Strip -->
        <div class="grid grid-cols-3 gap-2 pt-3 border-t border-[var(--crowdos-border)] text-center">
          <div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('已通过', 'Approved') }}</div>
            <div class="text-sm font-semibold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-0.5">
              {{ displayApproved }}
            </div>
          </div>
          <div class="border-x border-[var(--crowdos-border)]">
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('被驳回', 'Rejected') }}</div>
            <div
              class="text-sm font-semibold crowdos-mono mt-0.5"
              :class="
                displayRejected > 0
                  ? 'text-rose-500'
                  : 'text-[var(--crowdos-text)]'
              "
            >
              {{ displayRejected }}
            </div>
          </div>
          <div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">
              {{ goldAttempts > 0 ? t('暗桩准确率', 'Gold Acc.') : t('终端电量', 'Battery') }}
            </div>
            <div class="text-sm font-semibold crowdos-mono text-[var(--crowdos-text)] mt-0.5">
              <template v-if="goldAttempts > 0 && goldAccuracyPct !== null">
                {{ goldAccuracyPct }}%
              </template>
              <template v-else>{{ batteryPct }}%</template>
            </div>
          </div>
        </div>

        <!-- Sleek Tier Progress Bar -->
        <div class="space-y-1.5 pt-1">
          <div class="flex items-center justify-between gap-2 text-[11px]">
            <span class="inline-flex items-center gap-1.5 font-semibold text-[var(--crowdos-text)]">
              <Award class="w-3.5 h-3.5 text-amber-500" :stroke-width="1.85" />
              <span>{{ isEn ? `${currentTierBadge.label} Tier` : `${currentTierBadge.label}等级` }}</span>
              <span
                v-if="goldAttempts > 0"
                class="font-normal text-[var(--crowdos-text-muted)] crowdos-mono"
              >
                · {{ t('暗桩', 'Gold') }} {{ goldPassed }}/{{ goldAttempts }}
              </span>
            </span>
            <span class="text-[var(--crowdos-text-muted)] truncate">{{ tierProgress.hint }}</span>
          </div>
          <div class="h-1.5 rounded-full bg-slate-200/80 dark:bg-slate-700/70 overflow-hidden">
            <div
              class="h-full rounded-full bg-gradient-to-r from-blue-600 to-emerald-500 transition-all duration-500"
              :style="{ width: `${tierProgress.pct}%` }"
            />
          </div>
        </div>
      </div>

      <!-- Compact Footer Bar: Location Summary + Expandable GPS / Map Controls -->
      <div class="flex items-center justify-between gap-2 text-xs">
        <div class="min-w-0 flex items-center gap-1.5 text-[var(--crowdos-text-muted)]">
          <MapPin class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
          <span class="crowdos-mono truncate">
            ({{ profile.x.toFixed(1) }}, {{ profile.y.toFixed(1) }})
          </span>
          <span
            v-if="gpsTracking"
            class="inline-flex items-center gap-1 px-1.5 py-0.5 rounded-full bg-emerald-500/12 text-emerald-600 dark:text-emerald-400 text-[10px] font-medium shrink-0"
          >
            <span class="w-1.5 h-1.5 rounded-full bg-emerald-500 sse-pulse" />
            {{ t('追踪中', 'Live') }}
          </span>
          <span
            v-else-if="Math.max(trajectoryTotalPoints, trajectoryPoints.length) > 0"
            class="text-[11px] crowdos-mono shrink-0"
          >
            · {{ Math.max(trajectoryTotalPoints, trajectoryPoints.length) }} {{ t('点', 'pts') }}
          </span>
        </div>

        <div class="flex items-center gap-1.5 shrink-0">
          <button
            v-if="batteryPct < 95"
            type="button"
            class="h-7 px-2 rounded-lg border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[11px] font-medium text-emerald-600 dark:text-emerald-400 inline-flex items-center gap-1 cursor-pointer"
            :disabled="recharging"
            @click="emit('recharge')"
          >
            <BatteryCharging class="w-3.5 h-3.5" :stroke-width="1.85" />
            <span>{{ t('充电', 'Charge') }}</span>
          </button>
          <button
            type="button"
            class="h-7 px-2.5 rounded-lg border border-[var(--crowdos-border)] text-[11px] font-medium inline-flex items-center gap-1 cursor-pointer transition-colors"
            :class="
              showGpsDrawer
                ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] border-blue-500/30'
                : 'bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)]'
            "
            @click="showGpsDrawer = !showGpsDrawer"
          >
            <LocateFixed class="w-3.5 h-3.5" :stroke-width="1.8" />
            <span>{{ t('定位', 'GPS') }}</span>
            <ChevronUp v-if="showGpsDrawer" class="w-3 h-3" :stroke-width="1.85" />
            <ChevronDown v-else class="w-3 h-3" :stroke-width="1.85" />
          </button>
          <button
            type="button"
            class="h-7 px-2.5 rounded-lg border border-[var(--crowdos-border)] text-[11px] font-medium inline-flex items-center gap-1 cursor-pointer transition-colors"
            :class="
              showMapPanel
                ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] border-blue-500/30'
                : 'bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)]'
            "
            @click="showMapPanel = !showMapPanel"
          >
            <MapIcon class="w-3.5 h-3.5" :stroke-width="1.8" />
            <span>{{ t('地图', 'Map') }}</span>
          </button>
        </div>
      </div>

      <!-- Expandable GPS, Walk & Battery Controls -->
      <div
        v-if="showGpsDrawer"
        class="rounded-2xl p-3.5 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-3"
      >
        <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
          <div class="flex flex-wrap items-center gap-1.5">
            <span
              v-for="sk in profile.skills"
              :key="sk"
              class="px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]"
            >
              {{ formatSkillLabel(sk, locale) }}
            </span>
          </div>
          <span class="inline-flex items-center gap-1 text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">
            <Battery class="w-3.5 h-3.5" :stroke-width="1.8" />
            {{ batteryPct }}%
          </span>
        </div>

        <div class="grid grid-cols-3 gap-2">
          <NButton size="small" secondary type="primary" class="w-full" @click="handleLocateBtn">
            <template #icon>
              <LocateFixed class="w-3.5 h-3.5" :stroke-width="1.8" />
            </template>
            {{ t('真实 GPS', 'Real GPS') }}
          </NButton>
          <NButton
            size="small"
            :type="gpsTracking ? 'error' : 'info'"
            :secondary="!gpsTracking"
            class="w-full"
            @click="emit('toggle-gps-watch')"
          >
            <template #icon>
              <Square v-if="gpsTracking" class="w-3.5 h-3.5" :stroke-width="1.8" />
              <Satellite v-else class="w-3.5 h-3.5" :stroke-width="1.8" />
            </template>
            {{ gpsTracking ? t('停止追踪', 'Stop GPS') : t('连续定位', 'Live GPS') }}
          </NButton>
          <NButton
            size="small"
            secondary
            type="success"
            class="w-full"
            :loading="walking"
            @click="emit('simulate-walk')"
          >
            <template #icon>
              <Footprints class="w-3.5 h-3.5" :stroke-width="1.8" />
            </template>
            {{ t('校园漫步', 'Sim Walk') }}
          </NButton>
        </div>

        <div class="text-[11px] text-[var(--crowdos-text-muted)] leading-relaxed">
          <template v-if="gpsStatusText">{{ gpsStatusText }}</template>
          <template v-else-if="lastTrajPoint">
            {{ lastTrajPoint.source === 'SIMULATED' ? '模拟漫步' : '真实 GPS' }}
            · 最近轨迹 ({{ lastTrajPoint.x.toFixed(1) }}, {{ lastTrajPoint.y.toFixed(1) }})
            · {{ formatTimeShort(lastTrajPoint.timestamp) }}
          </template>
          <template v-else>
            支持手机真实 GPS 与连续轨迹上报；局域网 HTTP 环境下可使用校园漫步模拟轨迹。
          </template>
        </div>

        <div
          v-if="currentLatLng"
          class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]"
        >
          WGS84: {{ currentLatLng.lat.toFixed(5) }}, {{ currentLatLng.lng.toFixed(5) }}
        </div>

        <div
          v-if="needsHttpsHint"
          class="flex items-start gap-1.5 text-[11px] px-2.5 py-2 rounded-xl bg-amber-500/10 text-amber-700 dark:text-amber-300"
        >
          <Info class="w-3.5 h-3.5 shrink-0 mt-0.5" :stroke-width="1.8" />
          <span>当前为非 HTTPS 地址，部分手机浏览器会限制真实 GPS，建议使用校园漫步或地图选点。</span>
        </div>

        <div
          v-if="privacyConfig?.enabled"
          class="flex items-start gap-1.5 text-[11px] px-2.5 py-2 rounded-xl bg-blue-500/10 text-blue-700 dark:text-blue-300"
        >
          <ShieldCheck class="w-3.5 h-3.5 shrink-0 mt-0.5" :stroke-width="1.8" />
          <span>
            Geo-DP 位置隐私保护已开启 (ε={{ privacyConfig.epsilon.toFixed(2) }})，调度器基于扰动坐标派单。
          </span>
        </div>
      </div>

      <!-- Collapsible Map Preview (v-if ensures clean Leaflet mount) -->
      <div
        v-if="showMapPanel && !editingProfile"
        class="rounded-2xl overflow-hidden border border-[var(--crowdos-border)]"
      >
        <CampusMap
          :campus="campus"
          :tasks="assignedTasks"
          :participants="[profile]"
          :trajectories="mapTrajectories"
          :show-edges="false"
          :show-trajectories="true"
          :interactive-pick="false"
          height="210px"
        />
      </div>
    </section>

    <!-- ================================================================== -->
    <!-- UNREGISTERED WELCOME / PROFILE EDITOR CARD                         -->
    <!-- ================================================================== -->
    <section
      v-if="!profile || editingProfile"
      class="crowdos-surface-card p-5 space-y-5"
      aria-label="采集身份配置"
    >
      <!-- Compact 3-step onboarding strip (only before registration) -->
      <div v-if="!profile" class="grid grid-cols-3 gap-2">
        <div
          v-for="step in onboardingSteps"
          :key="step.idx"
          class="flex items-center gap-1.5 px-2.5 py-2 rounded-xl border text-[11px] font-medium"
          :class="
            activeStep === step.idx
              ? 'bg-[var(--crowdos-accent-soft)] border-blue-500/35 text-[var(--crowdos-accent)]'
              : activeStep > step.idx
                ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-600 dark:text-emerald-400'
                : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]'
          "
        >
          <span
            class="w-4 h-4 rounded-full text-[10px] font-bold inline-flex items-center justify-center shrink-0"
            :class="
              activeStep === step.idx
                ? 'bg-blue-600 text-white'
                : activeStep > step.idx
                  ? 'bg-emerald-500 text-white'
                  : 'bg-slate-300/80 dark:bg-slate-700 text-[var(--crowdos-text-muted)]'
            "
          >
            <Check v-if="activeStep > step.idx" class="w-2.5 h-2.5" :stroke-width="2.5" />
            <template v-else>{{ step.idx }}</template>
          </span>
          <span class="truncate">{{ step.text }}</span>
        </div>
      </div>

      <!-- Heading -->
      <div class="flex items-start justify-between gap-3">
        <div class="flex items-center gap-3 min-w-0">
          <div
            class="w-10 h-10 rounded-2xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0"
          >
            <SquarePen v-if="profile" class="w-5 h-5" :stroke-width="1.8" />
            <UserPlus v-else class="w-5 h-5" :stroke-width="1.8" />
          </div>
          <div class="min-w-0">
            <h2 class="text-base font-bold text-[var(--crowdos-text)] m-0 leading-snug">
              {{ profile ? t('编辑个人档案与技能', 'Edit Profile & Skills') : t('注册真人采集身份', 'Join Field Sensing') }}
            </h2>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                profile
                  ? t('修改后即时同步至校园调度地图', 'Changes sync live to the dispatch map')
                  : t('10 秒上线，新人初始信誉 60 分并跨场次永久累计', 'Go live in 10s · Start with 60 credibility')
              }}
            </p>
          </div>
        </div>
        <button
          v-if="profile"
          type="button"
          class="text-xs text-rose-500 hover:text-rose-600 font-medium inline-flex items-center gap-1 bg-transparent border-0 cursor-pointer shrink-0 pt-1"
          @click="emit('switch-account')"
        >
          <LogOut class="w-3.5 h-3.5" :stroke-width="1.85" />
          <span>{{ t('切换身份', 'Switch') }}</span>
        </button>
      </div>

      <!-- Nickname Input -->
      <div class="space-y-1.5">
        <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
          {{ t('你的昵称', 'Your Nickname') }} <span class="text-rose-500">*</span>
        </label>
        <div class="flex gap-2">
          <NInput
            v-model:value="form.name"
            size="large"
            :placeholder="t('例如：pxl 或 西工大同学-01', 'e.g. Alex or FieldWorker-01')"
            maxlength="32"
            @keyup.enter="handleSubmit"
          />
          <NButton
            v-if="!profile"
            size="large"
            secondary
            :title="t('随机生成昵称', 'Generate random nickname')"
            :aria-label="t('随机生成昵称', 'Generate random nickname')"
            @click="fillQuickNickname"
          >
            <template #icon>
              <Dices class="w-4 h-4" :stroke-width="1.8" />
            </template>
          </NButton>
        </div>
      </div>

      <!-- Node Type & Expected Bid -->
      <div class="grid grid-cols-2 gap-3">
        <div class="space-y-1.5">
          <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
            {{ t('终端类型', 'Node Type') }}
          </label>
          <NSelect v-model:value="form.nodeType" :options="nodeTypeOptions" size="medium" />
        </div>
        <div class="space-y-1.5">
          <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
            {{ t('期望报酬 (¥)', 'Expected Bid (¥)') }}
          </label>
          <NInputNumber
            v-model:value="form.bidCost"
            size="medium"
            class="w-full"
            :min="0"
            :max="500"
            :step="1"
          />
        </div>
      </div>

      <!-- Multi-Select Skill Chips (bg-sky-500 preserved for E2E active detection, cobalt visual via accent) -->
      <div class="space-y-2">
        <div class="flex items-center justify-between gap-2">
          <span class="text-xs font-semibold text-[var(--crowdos-text)]">
            {{ t('擅长技能（匹配附近任务）', 'Skills (match nearby tasks)') }}
          </span>
          <NTag size="tiny" round type="info" :bordered="false">
            {{ isEn ? `${form.skills.length} selected` : `已选 ${form.skills.length} 项` }}
          </NTag>
        </div>
        <div class="flex flex-wrap gap-2">
          <button
            v-for="item in SKILL_CATALOG"
            :key="item.key"
            type="button"
            :aria-pressed="form.skills.includes(item.key) ? 'true' : 'false'"
            class="inline-flex items-center gap-1.5 px-3 py-2 rounded-xl text-xs font-medium border cursor-pointer transition-all active:scale-[0.97]"
            :class="
              form.skills.includes(item.key)
                ? 'bg-sky-500 bg-blue-600 text-white border-blue-600 shadow-sm'
                : 'bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text)] border-[var(--crowdos-border)] hover:border-blue-500/45'
            "
            :style="
              form.skills.includes(item.key)
                ? { backgroundColor: 'var(--crowdos-accent)', borderColor: 'var(--crowdos-accent)' }
                : undefined
            "
            @click="toggleSkill(item.key)"
          >
            <component :is="getSkillIcon(item.key)" class="w-3.5 h-3.5 shrink-0" :stroke-width="1.85" />
            <span>{{ formatSkillLabel(item.key, locale) }}</span>
          </button>
        </div>
      </div>

      <!-- Initial Campus Location Picker -->
      <div class="space-y-2.5">
        <div class="flex items-center justify-between gap-2">
          <span class="text-xs font-semibold text-[var(--crowdos-text)]">
            {{ t('当前校园位置', 'Campus Location') }}
            <span class="crowdos-mono font-medium text-[var(--crowdos-accent)] ml-1">
              ({{ form.x.toFixed(1) }}, {{ form.y.toFixed(1) }})
            </span>
          </span>
          <NButton size="tiny" type="primary" secondary @click="handleLocateBtn">
            <template #icon>
              <LocateFixed class="w-3.5 h-3.5" :stroke-width="1.8" />
            </template>
            {{ t('获取定位', 'Locate') }}
          </NButton>
        </div>

        <!-- Quick NWPU Landmarks -->
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="lm in NWPU_LANDMARKS"
            :key="lm.name"
            type="button"
            class="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg text-[11px] font-medium border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] hover:border-blue-500/45 cursor-pointer transition-colors"
            @click="selectLandmark(lm.x, lm.y)"
          >
            <MapPin class="w-3 h-3 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
            <span>{{ isEn ? lm.en : lm.name }}</span>
          </button>
        </div>

        <div class="rounded-2xl overflow-hidden border border-[var(--crowdos-border)]">
          <CampusMap
            :campus="campus"
            :tasks="assignedTasks"
            :participants="profile ? [profile] : []"
            :trajectories="mapTrajectories"
            :selected-point="selectedPoint"
            :show-edges="false"
            :interactive-pick="true"
            height="195px"
            @pick="handleMapPick"
          />
        </div>
      </div>

      <!-- Primary Submit Bar -->
      <div class="flex items-center gap-2 pt-1">
        <NButton v-if="profile" size="large" secondary class="flex-1" @click="editingProfile = false">
          {{ t('取消', 'Cancel') }}
        </NButton>
        <NButton
          type="primary"
          size="large"
          class="flex-1 font-semibold"
          :class="!profile ? 'w-full' : ''"
          :loading="submittingProfile"
          @click="handleSubmit"
        >
          {{ profile ? t('保存修改', 'Save Changes') : t('确认上线，开始接单', 'Go Online & Start') }}
        </NButton>
      </div>
    </section>
  </div>
</template>
