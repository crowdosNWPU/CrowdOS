<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import { NButton, NCard, NDropdown, NEmpty, NTag, useMessage, type DropdownOption } from 'naive-ui'
import {
  ArrowRight,
  Award,
  Check,
  Clock,
  Compass,
  List,
  Lock,
  Map as MapIcon,
  MapPin,
  Navigation,
  Package,
  RefreshCw,
  Route,
  Sparkles,
  Users,
  Zap
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { crowdosApi } from '@/api/client'
import {
  BASE_MAP_PRESETS,
  buildExternalNavLinks,
  formatMeters,
  haversineMeters,
  isValidLatLng,
  wgs84ToDisplay
} from '@/utils/geo'
import { useAppStore } from '@/stores/app'
import type {
  BundleStopView,
  CampusKey,
  LiveParticipantView,
  LiveTaskView,
  TaskBundleRecord,
  WorkerProfileResponse
} from '@/types/crowdos'
import {
  campusCoordsToGps,
  computeCanvasDistance,
  formatDistanceLabel,
  formatSlaCountdown,
  getMinWorkerTierBadge,
  getSkillShortDisplay,
  getTaskGroupTypeBadge,
  getVerificationModeBadge,
  getWorkerTierBadge,
  meetsWorkerTier,
  normalizeWorkerTier
} from './workerUtils'

const props = defineProps<{
  worker: LiveParticipantView | null
  persistentProfile?: WorkerProfileResponse | null
  tasks: LiveTaskView[]
  bundles?: TaskBundleRecord[]
  campus: CampusKey
  currentLatLng?: { lat: number; lng: number } | null
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'claimed', task: LiveTaskView): void
  (e: 'bundle-claimed', bundle: TaskBundleRecord): void
  (e: 'need-login'): void
}>()

const store = useAppStore()
const message = useMessage()
const claimingTaskId = ref<string | null>(null)
const claimingBundleId = ref<string | null>(null)
const sortMode = ref<'nearest' | 'reward' | 'matched'>('nearest')
const viewMode = ref<'list' | 'map'>('list')
const selectedMapTask = ref<LiveTaskView | null>(null)
const mapEl = ref<HTMLElement | null>(null)
const nowMs = ref(Date.now())
let slaTimer: number | null = null
let hallMap: L.Map | null = null
let hallLayer: L.LayerGroup | null = null

const viewModeOptions: SegmentedOption[] = [
  { value: 'list', label: '列表', icon: List },
  { value: 'map', label: '地图', icon: MapIcon }
]

const sortModes: Array<{ value: 'nearest' | 'matched' | 'reward'; label: string }> = [
  { value: 'nearest', label: '距离最近' },
  { value: 'matched', label: '技能匹配' },
  { value: 'reward', label: '奖励最高' }
]

interface OpenBundleCardModel {
  bundle: TaskBundleRecord
  stops: BundleStopView[]
  firstStopDistanceMeters: number | null
}

const openBundleCards = computed<OpenBundleCardModel[]>(() => {
  const workerLat = props.currentLatLng?.lat ?? props.worker?.latitude
  const workerLng = props.currentLatLng?.lng ?? props.worker?.longitude

  const cards = (props.bundles ?? [])
    .filter((b) => String(b.status || '').toUpperCase() === 'OPEN')
    .map((bundle) => {
      const stops: BundleStopView[] =
        bundle.orderedStops && bundle.orderedStops.length > 0
          ? [...bundle.orderedStops].sort((a, b) => a.order - b.order)
          : (bundle.taskIds ?? []).map((tid, idx) => ({
              order: idx + 1,
              taskId: tid,
              title: tid,
              latitude: null,
              longitude: null,
              rewardPool: 0,
              distanceFromPrevMeters: 0,
              status: 'READY'
            }))
      const firstStop = stops[0]
      const firstStopDistanceMeters =
        firstStop &&
        isValidLatLng(workerLat, workerLng) &&
        isValidLatLng(firstStop.latitude, firstStop.longitude)
          ? haversineMeters(
              workerLat as number,
              workerLng as number,
              firstStop.latitude as number,
              firstStop.longitude as number
            )
          : null
      return { bundle, stops, firstStopDistanceMeters }
    })
    .filter((c) => c.stops.length > 0)

  if (sortMode.value === 'reward') {
    return [...cards].sort((a, b) => (b.bundle.totalReward || 0) - (a.bundle.totalReward || 0))
  }
  return [...cards].sort((a, b) => {
    const da = a.firstStopDistanceMeters ?? Number.POSITIVE_INFINITY
    const db = b.firstStopDistanceMeters ?? Number.POSITIVE_INFINITY
    if (da !== db) return da - db
    return (b.bundle.totalReward || 0) - (a.bundle.totalReward || 0)
  })
})

async function handleClaimBundle(bundle: TaskBundleRecord): Promise<void> {
  if (!props.worker) {
    message.warning('请先完成注册上线，即可一键认领顺路任务包')
    emit('need-login')
    return
  }
  claimingBundleId.value = bundle.bundleId
  try {
    const claimed = await crowdosApi.claimBundle(bundle.bundleId, {
      participantId: props.worker.id
    })
    const stopCount =
      claimed.orderedStops?.length || claimed.taskIds?.length || bundle.taskIds?.length || 0
    message.success(`整包认领成功：「${claimed.name || bundle.name}」（共 ${stopCount} 站）已加入我的任务`)
    emit('bundle-claimed', claimed)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '整包认领失败，请刷新后重试')
  } finally {
    claimingBundleId.value = null
  }
}

interface OpenTaskCardModel {
  task: LiveTaskView
  distanceUnits: number | null
  distanceMeters: number | null
  distanceText: string | null
  inRadius: boolean
  matchedSkills: string[]
  missingSkills: string[]
  allSkillsMatched: boolean
  verificationBadge: ReturnType<typeof getVerificationModeBadge>
  groupBadge: ReturnType<typeof getTaskGroupTypeBadge>
  slaBadge: ReturnType<typeof formatSlaCountdown>
  minTierBadge: ReturnType<typeof getMinWorkerTierBadge>
  requiredTierBadge: ReturnType<typeof getWorkerTierBadge>
  tierLocked: boolean
  navOptions: DropdownOption[]
}

const currentWorkerTier = computed(() =>
  normalizeWorkerTier(props.worker?.workerTier ?? props.persistentProfile?.workerTier)
)

const currentWorkerTierBadge = computed(() => getWorkerTierBadge(currentWorkerTier.value))

function isTaskTierLocked(task: LiveTaskView): boolean {
  if (!props.worker) return false
  return !meetsWorkerTier(currentWorkerTier.value, task.minWorkerTier)
}

function resolveTaskGeo(task: LiveTaskView): { lat: number; lng: number } {
  if (isValidLatLng(task.latitude, task.longitude)) {
    return { lat: task.latitude as number, lng: task.longitude as number }
  }
  return campusCoordsToGps(task.x, task.y, props.campus)
}

function handleNavSelect(url: string | number): void {
  if (typeof url === 'string' && url.startsWith('http')) {
    window.open(url, '_blank', 'noopener,noreferrer')
  }
}

const openTaskRows = computed<OpenTaskCardModel[]>(() => {
  const workerSkills = new Set((props.worker?.skills ?? []).map((s) => s.trim().toLowerCase()))
  const workerLat = props.currentLatLng?.lat ?? props.worker?.latitude
  const workerLng = props.currentLatLng?.lng ?? props.worker?.longitude

  const rows = props.tasks.map((task) => {
    const reqSkills = task.requiredSkills ?? []
    const matchedSkills: string[] = []
    const missingSkills: string[] = []
    for (const sk of reqSkills) {
      if (workerSkills.has(sk.trim().toLowerCase())) {
        matchedSkills.push(sk)
      } else {
        missingSkills.push(sk)
      }
    }
    const distanceUnits = props.worker
      ? computeCanvasDistance(props.worker.x, props.worker.y, task.x, task.y)
      : null
    const targetGeo = resolveTaskGeo(task)
    const distanceMeters =
      isValidLatLng(workerLat, workerLng) && isValidLatLng(task.latitude, task.longitude)
        ? haversineMeters(workerLat as number, workerLng as number, targetGeo.lat, targetGeo.lng)
        : null
    const distanceText =
      distanceMeters !== null
        ? `距你 ${formatMeters(distanceMeters)}`
        : distanceUnits !== null
          ? `距你 ${formatDistanceLabel(distanceUnits, props.campus)}`
          : null
    const inRadius =
      distanceMeters !== null
        ? distanceMeters <= (task.geofenceMeters || 150)
        : distanceUnits !== null
          ? distanceUnits <= (task.radius || 0)
          : false

    const nav = buildExternalNavLinks(targetGeo.lat, targetGeo.lng, task.title)
    const navOptions: DropdownOption[] = [
      { label: '高德导航', key: nav.amap },
      { label: '百度导航', key: nav.baidu },
      { label: 'Apple 地图', key: nav.apple },
      { label: 'Google Maps', key: nav.google }
    ]

    return {
      task,
      distanceUnits,
      distanceMeters,
      distanceText,
      inRadius,
      matchedSkills,
      missingSkills,
      allSkillsMatched: missingSkills.length === 0,
      verificationBadge: getVerificationModeBadge(task.verificationMode),
      groupBadge: getTaskGroupTypeBadge(task.groupType),
      slaBadge: formatSlaCountdown(task.expiresAt, nowMs.value),
      minTierBadge: getMinWorkerTierBadge(task.minWorkerTier),
      requiredTierBadge: getWorkerTierBadge(task.minWorkerTier),
      tierLocked: isTaskTierLocked(task),
      navOptions
    }
  })

  const sortMetric = (r: OpenTaskCardModel): number =>
    r.distanceMeters !== null ? r.distanceMeters : (r.distanceUnits ?? 999) * 15

  if (sortMode.value === 'reward') {
    return [...rows].sort((a, b) => (b.task.rewardPool || 0) - (a.task.rewardPool || 0))
  }
  if (sortMode.value === 'matched') {
    return [...rows].sort((a, b) => {
      if (a.allSkillsMatched !== b.allSkillsMatched) return a.allSkillsMatched ? -1 : 1
      return sortMetric(a) - sortMetric(b)
    })
  }
  return [...rows].sort((a, b) => sortMetric(a) - sortMetric(b))
})

function destroyHallMap(): void {
  if (hallMap) {
    hallMap.remove()
    hallMap = null
    hallLayer = null
  }
}

function renderHallMap(): void {
  if (viewMode.value !== 'map' || !mapEl.value) return
  const preset = BASE_MAP_PRESETS.find((p) => p.id === store.baseMap) ?? BASE_MAP_PRESETS[0]

  if (!hallMap) {
    const fallbackLat = props.currentLatLng?.lat ?? props.worker?.latitude ?? 34.032
    const fallbackLng = props.currentLatLng?.lng ?? props.worker?.longitude ?? 108.765
    const center = wgs84ToDisplay(fallbackLat, fallbackLng, preset.usesGcj02)
    hallMap = L.map(mapEl.value, { center, zoom: 15, zoomControl: true })
    L.tileLayer(preset.tileUrl, {
      subdomains: preset.subdomains || 'abc',
      maxZoom: preset.maxZoom,
      attribution: preset.attribution
    }).addTo(hallMap)
    hallLayer = L.layerGroup().addTo(hallMap)
  }

  if (!hallLayer) return
  hallLayer.clearLayers()

  const bounds: L.LatLngExpression[] = []
  const wLat = props.currentLatLng?.lat ?? props.worker?.latitude
  const wLng = props.currentLatLng?.lng ?? props.worker?.longitude
  if (isValidLatLng(wLat, wLng)) {
    const pos = wgs84ToDisplay(wLat as number, wLng as number, preset.usesGcj02)
    bounds.push(pos)
    L.circleMarker(pos, {
      radius: 8,
      color: '#ffffff',
      weight: 2,
      fillColor: '#10b981',
      fillOpacity: 1
    })
      .bindTooltip('我的位置', { direction: 'top' })
      .addTo(hallLayer)
  }

  for (const row of openTaskRows.value) {
    const geo = resolveTaskGeo(row.task)
    const pos = wgs84ToDisplay(geo.lat, geo.lng, preset.usesGcj02)
    bounds.push(pos)
    const marker = L.circleMarker(pos, {
      radius: 9,
      color: '#ffffff',
      weight: 2,
      fillColor: '#2563eb',
      fillOpacity: 0.92
    })
    marker.bindTooltip(`${row.task.title} · ¥${row.task.rewardPool}`, { direction: 'top' })
    marker.on('click', () => {
      selectedMapTask.value = row.task
    })
    marker.addTo(hallLayer)
  }

  if (bounds.length >= 2) {
    hallMap.fitBounds(L.latLngBounds(bounds).pad(0.2), { maxZoom: 16 })
  } else if (bounds.length === 1) {
    hallMap.setView(bounds[0], 15)
  }
}

watch(viewMode, async (mode) => {
  if (mode === 'map') {
    await nextTick()
    renderHallMap()
  } else {
    destroyHallMap()
  }
})

watch(
  () => [props.tasks, props.currentLatLng, store.baseMap],
  () => {
    if (viewMode.value === 'map') {
      renderHallMap()
    }
  },
  { deep: true }
)

onMounted(() => {
  slaTimer = window.setInterval(() => {
    nowMs.value = Date.now()
  }, 15000)
})

onBeforeUnmount(() => {
  if (slaTimer !== null) {
    window.clearInterval(slaTimer)
    slaTimer = null
  }
  destroyHallMap()
})

async function handleClaim(task: LiveTaskView): Promise<void> {
  if (!props.worker) {
    message.warning('请先完成注册上线，即可一键抢单')
    emit('need-login')
    return
  }
  if (isTaskTierLocked(task)) {
    const reqBadge = getWorkerTierBadge(task.minWorkerTier)
    message.warning(
      `该任务需要达到「${reqBadge.label}」等级方可抢单（当前为${currentWorkerTierBadge.value.label}）`
    )
    return
  }
  claimingTaskId.value = task.id
  try {
    const claimed = await crowdosApi.claimTask(task.id, { participantId: props.worker.id })
    message.success(`抢单成功：「${claimed.title || task.title}」已移入我的任务`)
    emit('claimed', claimed)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '抢单失败，请稍后重试')
  } finally {
    claimingTaskId.value = null
  }
}
</script>

<template>
  <div class="space-y-4">
    <!-- Top Discovery Bar: Gliding List/Map Toggle + Refresh -->
    <div class="flex items-center justify-between gap-2">
      <GlidingSegmented
        :model-value="viewMode"
        :options="viewModeOptions"
        size="sm"
        aria-label="公开大厅视图切换"
        @update:model-value="(v) => (viewMode = v as 'list' | 'map')"
      />

      <NButton size="small" secondary :loading="loading" @click="emit('refresh')">
        <template #icon>
          <RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" />
        </template>
        刷新
      </NButton>
    </div>

    <!-- Clean Sort Pill Strip -->
    <div class="flex items-center gap-2 overflow-x-auto pb-0.5">
      <button
        v-for="m in sortModes"
        :key="m.value"
        type="button"
        class="px-3 py-1.5 rounded-full text-xs font-medium border whitespace-nowrap cursor-pointer transition-colors"
        :class="
          sortMode === m.value
            ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] border-blue-500/35 font-semibold'
            : 'bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] border-[var(--crowdos-border)] hover:text-[var(--crowdos-text)]'
        "
        @click="sortMode = m.value"
      >
        {{ m.label }}
      </button>
    </div>

    <!-- Interactive Map Discovery Mode -->
    <div v-if="viewMode === 'map'" class="space-y-3">
      <div
        ref="mapEl"
        class="w-full h-[350px] rounded-2xl overflow-hidden border border-[var(--crowdos-border)] z-0 shadow-sm"
      />

      <div
        v-if="selectedMapTask"
        class="crowdos-surface-card p-4 space-y-3 border-blue-500/35"
      >
        <div class="flex items-start justify-between gap-3">
          <div class="min-w-0">
            <div class="flex items-center gap-1.5 flex-wrap">
              <span class="text-[15px] font-semibold text-[var(--crowdos-text)] break-words">
                {{ selectedMapTask.title }}
              </span>
              <NTag
                v-if="getMinWorkerTierBadge(selectedMapTask.minWorkerTier)"
                size="tiny"
                round
                :type="getMinWorkerTierBadge(selectedMapTask.minWorkerTier)!.type"
                :bordered="false"
              >
                {{ getMinWorkerTierBadge(selectedMapTask.minWorkerTier)!.label }}
              </NTag>
            </div>
            <div class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
              {{ selectedMapTask.id }}
            </div>
          </div>
          <div class="text-xl font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 shrink-0">
            ¥{{ selectedMapTask.rewardPool }}
          </div>
        </div>

        <NButton
          :type="isTaskTierLocked(selectedMapTask) ? 'default' : 'primary'"
          size="large"
          class="w-full font-semibold"
          :disabled="isTaskTierLocked(selectedMapTask)"
          :loading="claimingTaskId === selectedMapTask.id"
          @click="handleClaim(selectedMapTask)"
        >
          <template #icon>
            <Lock v-if="isTaskTierLocked(selectedMapTask)" class="w-4 h-4" :stroke-width="1.85" />
            <Zap v-else class="w-4 h-4" :stroke-width="1.85" />
          </template>
          {{ isTaskTierLocked(selectedMapTask) ? '等级不足' : '立即抢单' }}
        </NButton>
      </div>

      <div
        v-else
        class="flex items-center justify-center gap-1.5 text-xs text-[var(--crowdos-text-muted)] py-2"
      >
        <Compass class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
        <span>点击地图上的蓝色任务点位查看详情并抢单</span>
      </div>
    </div>

    <!-- Empty Open Hall -->
    <div
      v-else-if="openTaskRows.length === 0 && openBundleCards.length === 0"
      class="crowdos-surface-card p-8"
    >
      <NEmpty description="公开大厅暂无可抢任务，管理员发布公开任务后将实时出现在这里" />
    </div>

    <!-- List View: IRM Route Bundles + Individual Tasks -->
    <div v-else class="space-y-4">
      <!-- IRM Route Bundles Section -->
      <div v-if="openBundleCards.length > 0" class="space-y-3">
        <div class="flex items-center justify-between gap-2 px-0.5">
          <div class="flex items-center gap-1.5">
            <Route class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
            <span class="text-xs font-semibold uppercase tracking-wide text-[var(--crowdos-text)]">
              顺路巡检任务包
            </span>
          </div>
          <span class="text-[11px] text-[var(--crowdos-text-muted)]">
            按最短路线连采 · 共 {{ openBundleCards.length }} 包
          </span>
        </div>

        <div
          v-for="item in openBundleCards"
          :key="item.bundle.bundleId"
          class="crowdos-surface-card p-4 space-y-3.5 border-blue-500/25"
        >
          <!-- Top Meta & Emerald Payout -->
          <div class="flex items-start justify-between gap-3">
            <div class="min-w-0 space-y-1.5">
              <div class="flex items-center gap-1.5 flex-wrap">
                <span
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-blue-500/10 text-blue-600 dark:text-blue-400 crowdos-mono"
                >
                  <Package class="w-3 h-3" :stroke-width="1.85" />
                  共 {{ item.stops.length }} 站
                </span>
                <span
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] crowdos-mono"
                >
                  <Route class="w-3 h-3" :stroke-width="1.8" />
                  约 {{ formatMeters(item.bundle.estimatedRouteMeters) }}
                </span>
                <span
                  v-if="item.firstStopDistanceMeters !== null"
                  class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono"
                >
                  距起点 {{ formatMeters(item.firstStopDistanceMeters) }}
                </span>
              </div>
              <h3 class="text-[15px] font-semibold text-[var(--crowdos-text)] m-0 leading-snug">
                {{ item.bundle.name }}
              </h3>
            </div>

            <div class="shrink-0 text-right">
              <div class="text-xl font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 leading-none">
                ¥{{ Number(item.bundle.totalReward || 0).toFixed(0) }}
              </div>
              <div class="text-[10px] text-[var(--crowdos-text-muted)] mt-1">整包收益</div>
            </div>
          </div>

          <!-- Ordered Route Stop Pills -->
          <div class="flex flex-wrap items-center gap-1.5">
            <template v-for="(stop, sIdx) in item.stops" :key="`${item.bundle.bundleId}-${stop.taskId}`">
              <span
                class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-xl text-[11px] bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text)] border border-[var(--crowdos-border)]"
              >
                <span
                  class="w-4 h-4 rounded-full bg-blue-600 text-white text-[10px] font-bold inline-flex items-center justify-center shrink-0"
                >
                  {{ stop.order || sIdx + 1 }}
                </span>
                <span class="max-w-[130px] truncate font-medium">{{ stop.title }}</span>
                <span
                  v-if="stop.rewardPool"
                  class="text-emerald-600 dark:text-emerald-400 crowdos-mono text-[10px] font-semibold"
                >
                  ¥{{ stop.rewardPool }}
                </span>
              </span>
              <ArrowRight
                v-if="sIdx < item.stops.length - 1"
                class="w-3 h-3 text-[var(--crowdos-text-muted)] shrink-0"
                :stroke-width="2"
              />
            </template>
          </div>

          <NButton
            type="primary"
            size="large"
            class="w-full font-semibold"
            :loading="claimingBundleId === item.bundle.bundleId"
            @click="handleClaimBundle(item.bundle)"
          >
            <template #icon>
              <Route class="w-4 h-4" :stroke-width="1.85" />
            </template>
            整包认领（{{ item.stops.length }} 站）
          </NButton>
        </div>
      </div>

      <!-- Individual Open Tasks Section -->
      <div v-if="openTaskRows.length > 0" class="space-y-3">
        <NCard
          v-for="row in openTaskRows"
          :key="row.task.id"
          size="small"
          class="rounded-2xl shadow-sm"
          :class="row.tierLocked ? 'opacity-85' : ''"
        >
          <div class="space-y-3.5">
            <!-- Top Row: Cobalt Distance Pill + Mode/SLA on Left, Bold Emerald Payout on Right -->
            <div class="flex items-start justify-between gap-3">
              <div class="flex flex-wrap items-center gap-1.5 min-w-0">
                <span
                  v-if="row.distanceText"
                  class="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-semibold bg-blue-500/12 text-blue-600 dark:text-blue-400 crowdos-mono"
                >
                  <MapPin class="w-3.5 h-3.5 shrink-0" :stroke-width="1.85" />
                  <span>{{ row.distanceText }}</span>
                </span>
                <span
                  v-else
                  class="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-xs font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] crowdos-mono"
                >
                  <MapPin class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
                  <span>
                    {{
                      row.task.geofenceMeters
                        ? `围栏 ${formatMeters(row.task.geofenceMeters)}`
                        : `半径 ${row.task.radius}`
                    }}
                  </span>
                </span>

                <NTag size="tiny" round :type="row.verificationBadge.type" :bordered="false">
                  {{ row.verificationBadge.label }}
                </NTag>

                <NTag
                  v-if="row.minTierBadge"
                  size="tiny"
                  round
                  :type="row.minTierBadge.type"
                  :bordered="false"
                >
                  {{ row.minTierBadge.label }}
                </NTag>

                <NTag
                  v-if="row.groupBadge"
                  size="tiny"
                  round
                  :type="row.groupBadge.type"
                  :bordered="false"
                >
                  {{ row.groupBadge.label }}
                </NTag>

                <span
                  v-if="row.slaBadge"
                  class="inline-flex items-center gap-1 text-[11px] font-medium text-[var(--crowdos-text-muted)] crowdos-mono"
                >
                  <Clock class="w-3 h-3 shrink-0" :stroke-width="1.8" />
                  {{ row.slaBadge.label }}
                </span>
              </div>

              <div class="shrink-0 text-right">
                <div
                  class="text-[22px] leading-none font-bold crowdos-mono text-emerald-600 dark:text-emerald-400"
                >
                  ¥{{ row.task.rewardPool }}
                </div>
              </div>
            </div>

            <!-- Title & Description -->
            <div class="space-y-1">
              <h3 class="text-[15px] font-semibold text-[var(--crowdos-text)] m-0 leading-snug break-words">
                {{ row.task.title }}
              </h3>
              <p
                v-if="row.task.description"
                class="text-xs text-[var(--crowdos-text-muted)] m-0 leading-relaxed line-clamp-2"
              >
                {{ row.task.description }}
              </p>
            </div>

            <!-- Metadata & Navigation Row -->
            <div class="flex items-center justify-between gap-2 text-xs text-[var(--crowdos-text-muted)]">
              <div class="flex flex-wrap items-center gap-x-3 gap-y-1 crowdos-mono text-[11px]">
                <span v-if="row.inRadius" class="text-emerald-600 dark:text-emerald-400 font-medium">
                  在采集围栏内
                </span>
                <span v-else-if="row.task.geofenceMeters">
                  围栏 {{ formatMeters(row.task.geofenceMeters) }}
                </span>
                <span class="inline-flex items-center gap-1">
                  <Users class="w-3 h-3" :stroke-width="1.8" />
                  已接 {{ row.task.assignedParticipantIds?.length ?? 0 }} 人 · 进度
                  {{ row.task.submissionCount }}/{{ row.task.minSubmissions }}
                </span>
              </div>

              <NDropdown trigger="click" :options="row.navOptions" @select="handleNavSelect">
                <NButton size="tiny" secondary>
                  <template #icon>
                    <Navigation class="w-3 h-3" :stroke-width="1.85" />
                  </template>
                  导航
                </NButton>
              </NDropdown>
            </div>

            <!-- Skill Pills -->
            <div class="flex flex-wrap items-center gap-1.5">
              <template v-if="!row.task.requiredSkills?.length">
                <span
                  class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium bg-emerald-500/10 text-emerald-600 dark:text-emerald-400"
                >
                  <Sparkles class="w-3 h-3" :stroke-width="1.8" />
                  不限技能，直接可抢
                </span>
              </template>
              <template v-else>
                <span
                  v-for="sk in row.matchedSkills"
                  :key="`m-${sk}`"
                  class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium bg-emerald-500/10 text-emerald-700 dark:text-emerald-300"
                >
                  <Check class="w-3 h-3" :stroke-width="2.2" />
                  {{ getSkillShortDisplay(sk) }}
                </span>
                <span
                  v-for="sk in row.missingSkills"
                  :key="`x-${sk}`"
                  class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium"
                  :class="
                    worker
                      ? 'bg-amber-500/10 text-amber-700 dark:text-amber-300'
                      : 'bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]'
                  "
                >
                  {{ worker ? '待补' : '' }} {{ getSkillShortDisplay(sk) }}
                </span>
              </template>
            </div>

            <!-- Higher Tier Lock Notice -->
            <div
              v-if="row.tierLocked"
              class="px-3 py-2 rounded-xl bg-amber-500/10 border border-amber-500/30 text-[11px] text-amber-800 dark:text-amber-200 flex items-center gap-2"
            >
              <Award class="w-4 h-4 shrink-0 text-amber-500" :stroke-width="1.8" />
              <span>
                本任务要求 <strong>{{ row.requiredTierBadge.label }}等级</strong> 方可接单（当前：{{ currentWorkerTierBadge.label }}）
              </span>
            </div>

            <!-- Full-Width Primary CTA -->
            <NButton
              :type="row.tierLocked ? 'default' : 'primary'"
              size="large"
              class="w-full font-semibold"
              :disabled="row.tierLocked"
              :loading="claimingTaskId === row.task.id"
              @click="handleClaim(row.task)"
            >
              <template #icon>
                <Lock v-if="row.tierLocked" class="w-4 h-4" :stroke-width="1.85" />
                <Zap v-else class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ row.tierLocked ? '等级不足' : '立即抢单' }}
            </NButton>
          </div>
        </NCard>
      </div>
    </div>
  </div>
</template>
