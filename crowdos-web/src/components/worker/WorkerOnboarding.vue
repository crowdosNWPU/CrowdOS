<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NInput,
  NInputNumber,
  NProgress,
  NSelect,
  NTag,
  type SelectOption
} from 'naive-ui'
import CampusMap from '@/components/CampusMap.vue'
import {
  NODE_TYPE_LABELS,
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
  WORKER_SKILL_CATALOG,
  formatTimeShort,
  getSkillShortDisplay,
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

const editingProfile = ref<boolean>(!props.profile)
const showMapPanel = ref<boolean>(!props.profile)

const form = reactive({
  name: props.profile?.name || props.cachedDraft?.name || '',
  nodeType: normalizeNodeType(props.profile?.nodeType || props.cachedDraft?.nodeType || 'HUMAN'),
  bidCost: props.profile?.bidCost ?? props.cachedDraft?.bidCost ?? 12,
  skills:
    props.profile?.skills?.length
      ? [...props.profile.skills]
      : props.cachedDraft?.skills?.length
        ? [...props.cachedDraft.skills]
        : ['photo', 'gps', 'noise', 'air'],
  x: props.profile?.x ?? props.cachedDraft?.x ?? 48,
  y: props.profile?.y ?? props.cachedDraft?.y ?? 50
})

const nodeTypeOptions: SelectOption[] = [
  { label: '🚶 行人终端 (HUMAN)', value: 'HUMAN' },
  { label: '🚁 无人机 (UAV)', value: 'UAV' },
  { label: '🚗 车载终端 (VEHICLE)', value: 'VEHICLE' }
]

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
      }
    } else {
      editingProfile.value = true
      showMapPanel.value = true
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

const currentTierBadge = computed(() => getWorkerTierBadge(currentWorkerTier.value))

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
  return !window.isSecureContext && window.location.hostname !== 'localhost' && window.location.hostname !== '127.0.0.1'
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
    showMapPanel.value = true
  }
})
</script>

<template>
  <div class="space-y-3">
    <!-- 3-Step Visual Newcomer Onboarding Ribbon -->
    <div
      class="rounded-2xl border border-slate-200/80 dark:border-slate-700/70 bg-white/90 dark:bg-slate-900/80 p-2.5 shadow-sm"
      aria-label="新人采集 3 步引导"
    >
      <div class="grid grid-cols-3 gap-1.5">
        <div
          class="rounded-xl px-2 py-1.5 text-center transition-colors"
          :class="
            activeStep === 1
              ? 'bg-sky-500/15 border border-sky-400/50 text-sky-600 dark:text-sky-300 font-semibold'
              : 'bg-emerald-500/10 border border-emerald-400/30 text-emerald-700 dark:text-emerald-300'
          "
        >
          <div class="text-[11px] leading-tight">
            {{ activeStep > 1 ? '✓' : '①' }} 填昵称选技能上线
          </div>
        </div>
        <div
          class="rounded-xl px-2 py-1.5 text-center transition-colors"
          :class="
            activeStep === 2
              ? 'bg-sky-500/15 border border-sky-400/50 text-sky-600 dark:text-sky-300 font-semibold'
              : activeStep > 2
                ? 'bg-emerald-500/10 border border-emerald-400/30 text-emerald-700 dark:text-emerald-300'
                : 'bg-slate-100/70 dark:bg-slate-800/60 text-slate-500 dark:text-slate-400'
          "
        >
          <div class="text-[11px] leading-tight">
            {{ activeStep > 2 ? '✓' : '②' }} 接单或公开大厅抢单
          </div>
        </div>
        <div
          class="rounded-xl px-2 py-1.5 text-center transition-colors"
          :class="
            activeStep === 3
              ? 'bg-sky-500/15 border border-sky-400/50 text-sky-600 dark:text-sky-300 font-semibold'
              : 'bg-slate-100/70 dark:bg-slate-800/60 text-slate-500 dark:text-slate-400'
          "
        >
          <div class="text-[11px] leading-tight">
            {{ hasSubmissions ? '✓' : '③' }} 拍照/填数等审核领奖
          </div>
        </div>
      </div>
    </div>

    <!-- Rejoin hint if previous session was cleared on fresh campaign/restart -->
    <NAlert v-if="!profile && rejoinBannerText" type="info" class="rounded-xl">
      {{ rejoinBannerText }}
    </NAlert>

    <!-- Logged-In Persistent Profile Card -->
    <NCard
      v-if="profile"
      size="small"
      class="rounded-2xl shadow-sm border-slate-200/90 dark:border-slate-700/80"
    >
      <div class="space-y-3">
        <!-- Identity Top Row -->
        <div class="flex items-start justify-between gap-2">
          <div class="min-w-0 flex items-center gap-2.5">
            <div
              class="w-10 h-10 rounded-xl bg-gradient-to-br from-sky-500 to-cyan-500 text-white flex items-center justify-center text-lg shrink-0 shadow-sm"
            >
              {{ NODE_TYPE_LABELS[profile.nodeType]?.icon ?? '🚶' }}
            </div>
            <div class="min-w-0">
              <div class="flex items-center gap-1.5 flex-wrap">
                <strong class="text-base truncate text-slate-900 dark:text-slate-100">
                  {{ profile.name }}
                </strong>
                <NTag size="tiny" round :type="profile.status === 'AVAILABLE' ? 'success' : 'warning'">
                  {{ profile.status === 'AVAILABLE' ? '接单中' : '暂停接单' }}
                </NTag>
                <NTag size="tiny" round :type="currentTierBadge.type">
                  {{ currentTierBadge.label }}
                </NTag>
                <NTag v-if="profile.trusted || displayCredibility >= 60" size="tiny" round type="info" :bordered="false">
                  🛡 可信
                </NTag>
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono truncate">
                ID: {{ profile.id }} · 报酬预期 ¥{{ profile.bidCost.toFixed(0) }}
              </div>
            </div>
          </div>

          <!-- Quick Status & Actions -->
          <div class="flex items-center gap-1 shrink-0">
            <NButton
              size="tiny"
              :type="profile.status === 'AVAILABLE' ? 'success' : 'default'"
              secondary
              @click="emit('toggle-status', profile.status === 'AVAILABLE' ? 'BUSY' : 'AVAILABLE')"
            >
              {{ profile.status === 'AVAILABLE' ? '暂停' : '恢复接单' }}
            </NButton>
            <NButton size="tiny" quaternary @click="editingProfile = !editingProfile">
              {{ editingProfile ? '收起' : '✏️ 资料' }}
            </NButton>
            <NButton size="tiny" quaternary @click="emit('switch-account')">
              切换
            </NButton>
          </div>
        </div>

        <!-- Persistent Cumulative Stats Strip -->
        <div class="grid grid-cols-4 gap-1.5 text-center">
          <div class="rounded-xl p-2 bg-slate-50 dark:bg-slate-800/70 border border-slate-200/60 dark:border-slate-700/50">
            <div class="text-[10px] text-slate-500 dark:text-slate-400">累计信誉</div>
            <div class="text-sm font-bold crowdos-mono text-sky-600 dark:text-sky-400">
              {{ displayCredibility }}
              <span class="text-[10px] font-normal text-slate-400">/100</span>
            </div>
          </div>
          <div class="rounded-xl p-2 bg-slate-50 dark:bg-slate-800/70 border border-slate-200/60 dark:border-slate-700/50">
            <div class="text-[10px] text-slate-500 dark:text-slate-400">累计收益</div>
            <div class="text-sm font-bold crowdos-mono text-amber-500">
              ¥{{ displayReward.toFixed(2) }}
            </div>
          </div>
          <div class="rounded-xl p-2 bg-slate-50 dark:bg-slate-800/70 border border-slate-200/60 dark:border-slate-700/50">
            <div class="text-[10px] text-slate-500 dark:text-slate-400">审核通过</div>
            <div class="text-sm font-bold crowdos-mono text-emerald-500">
              {{ displayApproved }}
            </div>
          </div>
          <div class="rounded-xl p-2 bg-slate-50 dark:bg-slate-800/70 border border-slate-200/60 dark:border-slate-700/50">
            <div class="text-[10px] text-slate-500 dark:text-slate-400">被驳回</div>
            <div
              class="text-sm font-bold crowdos-mono"
              :class="displayRejected > 0 ? 'text-rose-500' : 'text-slate-500 dark:text-slate-400'"
            >
              {{ displayRejected }}
            </div>
          </div>
        </div>

        <!-- v1.6.0 Worker Tier & Gold Standard Accuracy Strip -->
        <div class="rounded-xl px-2.5 py-2 bg-amber-50/70 dark:bg-amber-950/25 border border-amber-200/70 dark:border-amber-700/40 flex flex-wrap items-center justify-between gap-2 text-xs">
          <div class="flex items-center gap-1.5 flex-wrap">
            <NTag size="tiny" round :type="currentTierBadge.type">
              {{ currentTierBadge.label }}
            </NTag>
            <span class="font-medium text-amber-900 dark:text-amber-200 crowdos-mono">
              🏆 暗桩通过 {{ goldPassed }}/{{ goldAttempts }}
              <template v-if="goldAccuracyPct !== null">
                · 准确率 {{ goldAccuracyPct }}%
              </template>
            </span>
          </div>
          <span class="text-[11px] text-amber-700/90 dark:text-amber-300/80">
            {{
              currentWorkerTier === 'EXPERT'
                ? '已解锁全部高阶专家任务'
                : currentWorkerTier === 'VERIFIED'
                  ? '保持高准确度可晋升专家'
                  : '通过质检任务可晋升认证/专家'
            }}
          </span>
        </div>

        <!-- Skills & Battery Compact Bar -->
        <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
          <div class="flex flex-wrap items-center gap-1">
            <NTag
              v-for="sk in profile.skills"
              :key="sk"
              size="tiny"
              round
              type="info"
              :bordered="false"
            >
              #{{ getSkillShortDisplay(sk) }}
            </NTag>
            <span v-if="!profile.skills.length" class="text-slate-400 text-[11px]">未选技能</span>
          </div>

          <div class="flex items-center gap-1.5 shrink-0">
            <span class="text-[11px] text-slate-500 dark:text-slate-400">🔋 {{ batteryPct }}%</span>
            <div class="w-14">
              <NProgress
                type="line"
                :percentage="batteryPct"
                :height="6"
                :show-indicator="false"
                :status="batteryPct > 50 ? 'success' : batteryPct >= 20 ? 'warning' : 'error'"
              />
            </div>
            <NButton
              v-if="batteryPct < 95"
              size="tiny"
              secondary
              :loading="recharging"
              @click="emit('recharge')"
            >
              ⚡ 充电
            </NButton>
          </div>
        </div>

        <!-- Live GPS & Campus Walk Controls -->
        <div class="rounded-xl p-2.5 bg-slate-50 dark:bg-slate-800/60 border border-slate-200/70 dark:border-slate-700/60 space-y-2">
          <div class="flex flex-wrap items-center justify-between gap-1.5 text-xs">
            <div class="crowdos-mono text-slate-700 dark:text-slate-200">
              📍 当前坐标: <strong>({{ profile.x.toFixed(1) }}, {{ profile.y.toFixed(1) }})</strong>
              <span v-if="currentLatLng" class="text-[11px] text-slate-400 ml-1">
                [{{ currentLatLng.lat.toFixed(4) }}, {{ currentLatLng.lng.toFixed(4) }}]
              </span>
            </div>
            <div class="flex items-center gap-1.5">
              <NTag size="tiny" round :type="gpsTracking ? 'success' : trajectoryTotalPoints > 0 ? 'info' : 'default'">
                轨迹 {{ Math.max(trajectoryTotalPoints, trajectoryPoints.length) }} 点
              </NTag>
              <NButton size="tiny" quaternary @click="showMapPanel = !showMapPanel">
                {{ showMapPanel ? '收起地图' : '🗺 地图' }}
              </NButton>
            </div>
          </div>

          <div class="grid grid-cols-3 gap-1.5">
            <NButton size="small" secondary type="primary" class="w-full" @click="handleLocateBtn">
              📍 真实 GPS
            </NButton>
            <NButton
              size="small"
              :type="gpsTracking ? 'error' : 'info'"
              :secondary="!gpsTracking"
              class="w-full"
              @click="emit('toggle-gps-watch')"
            >
              {{ gpsTracking ? '⏹ 停止追踪' : '🛰 连续定位' }}
            </NButton>
            <NButton
              size="small"
              secondary
              type="success"
              class="w-full"
              :loading="walking"
              @click="emit('simulate-walk')"
            >
              🚶 校园漫步
            </NButton>
          </div>

          <div class="text-[11px] text-slate-500 dark:text-slate-400 leading-snug">
            <template v-if="gpsStatusText">{{ gpsStatusText }}</template>
            <template v-else-if="lastTrajPoint">
              {{ lastTrajPoint.source === 'SIMULATED' ? '🚶 模拟漫步' : '🛰 真实 GPS' }}
              · 最近轨迹 ({{ lastTrajPoint.x.toFixed(1) }}, {{ lastTrajPoint.y.toFixed(1) }})
              · {{ formatTimeShort(lastTrajPoint.timestamp) }}
            </template>
            <template v-else>
              支持手机真实 GPS 与连续轨迹上报；普通 HTTP 局域网下可直接点「🚶 校园漫步」平滑记录轨迹。
            </template>
          </div>

          <div
            v-if="needsHttpsHint"
            class="text-[11px] px-2 py-1 rounded-lg bg-amber-500/10 text-amber-700 dark:text-amber-300"
          >
            💡 当前为非 HTTPS 局域网地址，部分手机浏览器会限制真实 GPS，推荐使用「🚶 校园漫步」或点击地图选点。
          </div>
        </div>

        <!-- Geo-DP Privacy Indicator -->
        <NAlert v-if="privacyConfig?.enabled" type="info" :bordered="false" class="rounded-xl text-xs">
          🛡 Geo-DP 位置隐私已开启 (ε={{ privacyConfig.epsilon.toFixed(2) }})：调度器基于扰动坐标派单，保护你的真实轨迹。
        </NAlert>

        <!-- Collapsible Map Preview when logged in (v-if prevents 0px Leaflet mount) -->
        <div v-if="showMapPanel && !editingProfile" class="pt-1">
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
      </div>
    </NCard>

    <!-- Newcomer Registration Form OR Profile Editor -->
    <NCard
      v-if="!profile || editingProfile"
      size="small"
      class="rounded-2xl shadow-sm border-slate-200/90 dark:border-slate-700/80"
      :title="profile ? '✏️ 修改个人档案与位置' : '🚀 注册真人采集身份（10 秒上线）'"
    >
        <div class="space-y-3">
          <!-- Nickname & Node Type -->
          <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
            <div>
              <div class="text-xs font-medium text-slate-600 dark:text-slate-300 mb-1">
                你的昵称 <span class="text-rose-500">*</span>
              </div>
              <div class="flex gap-1.5">
                <NInput
                  v-model:value="form.name"
                  size="medium"
                  placeholder="例如：pxl 或 西工大同学-01"
                  maxlength="32"
                  @keyup.enter="handleSubmit"
                />
                <NButton v-if="!profile" size="medium" secondary @click="fillQuickNickname" title="随机生成昵称">
                  🎲
                </NButton>
              </div>
            </div>

            <div class="grid grid-cols-2 gap-2">
              <div>
                <div class="text-xs font-medium text-slate-600 dark:text-slate-300 mb-1">终端类型</div>
                <NSelect v-model:value="form.nodeType" :options="nodeTypeOptions" size="medium" />
              </div>
              <div>
                <div class="text-xs font-medium text-slate-600 dark:text-slate-300 mb-1">期望报酬 (¥)</div>
                <NInputNumber v-model:value="form.bidCost" size="medium" :min="0" :max="500" :step="1" />
              </div>
            </div>
          </div>

          <!-- Multi-Select Skill Chips -->
          <div>
            <div class="flex items-center justify-between mb-1.5">
              <span class="text-xs font-medium text-slate-600 dark:text-slate-300">
                选择擅长技能（点选匹配更多任务）
              </span>
              <span class="text-[11px] text-slate-400">已选 {{ form.skills.length }} 项</span>
            </div>
            <div class="flex flex-wrap gap-1.5">
              <button
                v-for="item in WORKER_SKILL_CATALOG"
                :key="item.key"
                type="button"
                class="px-2.5 py-1.5 rounded-xl text-xs font-medium border transition-all active:scale-95"
                :class="
                  form.skills.includes(item.key)
                    ? 'bg-sky-500 text-white border-sky-500 shadow-sm'
                    : 'bg-slate-50 dark:bg-slate-800/80 text-slate-700 dark:text-slate-300 border-slate-200 dark:border-slate-700 hover:border-sky-400'
                "
                @click="toggleSkill(item.key)"
              >
                {{ item.icon }} {{ item.key }} {{ item.label }}
              </button>
            </div>
          </div>

          <!-- Initial Campus Location Picker + GPS -->
          <div class="space-y-2">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <span class="text-xs font-medium text-slate-600 dark:text-slate-300">
                初始校园位置
                <span class="crowdos-mono text-sky-500 ml-1">({{ form.x.toFixed(1) }}, {{ form.y.toFixed(1) }})</span>
              </span>
              <NButton size="tiny" type="primary" secondary @click="handleLocateBtn">
                📍 获取真实 GPS
              </NButton>
            </div>

            <!-- Quick NWPU Landmarks -->
            <div class="flex flex-wrap gap-1.5">
              <button
                v-for="lm in NWPU_LANDMARKS"
                :key="lm.name"
                type="button"
                class="px-2 py-1 rounded-lg text-[11px] border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800/70 hover:border-sky-400 text-slate-700 dark:text-slate-300 transition-colors"
                @click="selectLandmark(lm.x, lm.y)"
              >
                📍 {{ lm.name }}
              </button>
            </div>

            <CampusMap
              :campus="campus"
              :tasks="assignedTasks"
              :participants="profile ? [profile] : []"
              :trajectories="mapTrajectories"
              :selected-point="selectedPoint"
              :show-edges="false"
              :interactive-pick="true"
              height="210px"
              @pick="handleMapPick"
            />
          </div>

          <!-- Submit Button -->
          <div class="flex items-center justify-between gap-2 pt-1">
            <span class="text-[11px] text-slate-500 dark:text-slate-400">
              {{ profile ? '保存后立即同步大屏地图' : '新人默认初始信誉 60 分，跨场次永久累计' }}
            </span>
            <div class="flex items-center gap-2">
              <NButton v-if="profile" size="medium" quaternary @click="editingProfile = false">
                取消
              </NButton>
              <NButton
                type="primary"
                size="medium"
                :loading="submittingProfile"
                @click="handleSubmit"
              >
                {{ profile ? '💾 保存修改' : '🚀 确认上线，开始接单' }}
              </NButton>
            </div>
          </div>
        </div>
      </NCard>
  </div>
</template>
