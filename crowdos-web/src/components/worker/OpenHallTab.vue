<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import { NButton, NCard, NDropdown, NEmpty, NTag, useMessage, type DropdownOption } from 'naive-ui'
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
    message.warning('请先在上方完成注册上线，即可一键抢整包！')
    emit('need-login')
    return
  }
  claimingBundleId.value = bundle.bundleId
  try {
    const claimed = await crowdosApi.claimBundle(bundle.bundleId, {
      participantId: props.worker.id
    })
    const stopCount = claimed.orderedStops?.length || claimed.taskIds?.length || bundle.taskIds?.length || 0
    message.success(
      `📦 抢包成功！「${claimed.name || bundle.name}」（共 ${stopCount} 站）已加入「我的任务」顺路路线`
    )
    emit('bundle-claimed', claimed)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '抢整包失败，请刷新后重试')
  } finally {
    claimingBundleId.value = null
  }
}

interface OpenTaskCardModel {
  task: LiveTaskView
  distanceUnits: number | null
  distanceMeters: number | null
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
    const inRadius =
      distanceMeters !== null
        ? distanceMeters <= (task.geofenceMeters || 150)
        : distanceUnits !== null
          ? distanceUnits <= (task.radius || 0)
          : false

    const nav = buildExternalNavLinks(targetGeo.lat, targetGeo.lng, task.title)
    const navOptions: DropdownOption[] = [
      { label: '🗺️ 高德导航', key: nav.amap },
      { label: '📍 百度导航', key: nav.baidu },
      { label: '🍎 Apple 地图', key: nav.apple },
      { label: '🌐 Google Maps', key: nav.google }
    ]

    return {
      task,
      distanceUnits,
      distanceMeters,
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
    message.warning('请先在上方完成注册上线，即可一键抢单！')
    emit('need-login')
    return
  }
  if (isTaskTierLocked(task)) {
    const reqBadge = getWorkerTierBadge(task.minWorkerTier)
    message.warning(`该任务需要达到「${reqBadge.label}」等级方可抢单（你当前为 ${currentWorkerTierBadge.value.label}）`)
    return
  }
  claimingTaskId.value = task.id
  try {
    const claimed = await crowdosApi.claimTask(task.id, { participantId: props.worker.id })
    message.success(`⚡ 抢单成功！「${claimed.title || task.title}」已移入「我的任务」`)
    emit('claimed', claimed)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '抢单失败，请稍后重试')
  } finally {
    claimingTaskId.value = null
  }
}
</script>

<template>
  <div class="space-y-3">
    <!-- Sort & Refresh Toolbar -->
    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="flex items-center gap-1.5">
        <NButton
          size="tiny"
          :type="sortMode === 'nearest' ? 'primary' : 'default'"
          :secondary="sortMode !== 'nearest'"
          @click="sortMode = 'nearest'"
        >
          📍 距离最近
        </NButton>
        <NButton
          size="tiny"
          :type="sortMode === 'matched' ? 'primary' : 'default'"
          :secondary="sortMode !== 'matched'"
          @click="sortMode = 'matched'"
        >
          ✨ 技能优先
        </NButton>
        <NButton
          size="tiny"
          :type="sortMode === 'reward' ? 'primary' : 'default'"
          :secondary="sortMode !== 'reward'"
          @click="sortMode = 'reward'"
        >
          💰 奖励最高
        </NButton>
      </div>
      <div class="flex items-center gap-1.5">
        <NButton
          size="tiny"
          :type="viewMode === 'list' ? 'info' : 'default'"
          :secondary="viewMode !== 'list'"
          @click="viewMode = 'list'"
        >
          📋 列表
        </NButton>
        <NButton
          size="tiny"
          :type="viewMode === 'map' ? 'info' : 'default'"
          :secondary="viewMode !== 'map'"
          @click="viewMode = 'map'"
        >
          🗺️ 地图找单
        </NButton>
        <NButton size="tiny" quaternary :loading="loading" @click="emit('refresh')">
          ↻ 刷新
        </NButton>
      </div>
    </div>

    <!-- Interactive Map Discovery Mode (v1.4.0) -->
    <div v-if="viewMode === 'map'" class="space-y-2.5">
      <div
        ref="mapEl"
        class="w-full h-[320px] rounded-2xl overflow-hidden border border-slate-200 dark:border-slate-700 z-0"
      />
      <NCard
        v-if="selectedMapTask"
        size="small"
        class="rounded-2xl border-sky-400/70 shadow-sm"
      >
        <div class="flex items-center justify-between gap-2">
          <div class="min-w-0">
            <div class="flex items-center gap-1.5 flex-wrap">
              <span class="text-sm font-bold truncate">{{ selectedMapTask.title }}</span>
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
            <div class="text-[11px] text-slate-500 crowdos-mono">
              {{ selectedMapTask.id }} · 奖励池 ¥{{ selectedMapTask.rewardPool }}
            </div>
          </div>
          <NButton
            :type="isTaskTierLocked(selectedMapTask) ? 'default' : 'primary'"
            size="small"
            :disabled="isTaskTierLocked(selectedMapTask)"
            :loading="claimingTaskId === selectedMapTask.id"
            @click="handleClaim(selectedMapTask)"
          >
            {{ isTaskTierLocked(selectedMapTask) ? '🔒 等级不足' : '⚡ 抢单' }}
          </NButton>
        </div>
      </NCard>
      <div v-else class="text-center text-xs text-slate-500 py-1">
        点击地图上的蓝色任务点位即可查看详情并一键抢单
      </div>
    </div>

    <!-- Empty Hall -->
    <NCard
      v-else-if="openTaskRows.length === 0 && openBundleCards.length === 0"
      size="small"
      class="rounded-2xl"
    >
      <NEmpty
        description="公开大厅暂无可抢任务：管理员发布允许抢单的实景任务后将立刻出现在这里"
        class="py-6"
      />
    </NCard>

    <!-- Highlighted IRM Spatial Route Bundles + Individual Open Tasks -->
    <div v-else class="space-y-3">
      <!-- Highlighted Route Bundles Section (v1.5.0) -->
      <div
        v-if="openBundleCards.length > 0"
        class="rounded-2xl p-3 border-2 border-amber-400/70 bg-gradient-to-br from-amber-500/10 via-sky-500/5 to-emerald-500/10 space-y-2.5 shadow-sm"
      >
        <div class="flex items-center justify-between gap-2 flex-wrap">
          <div class="flex items-center gap-1.5 flex-wrap">
            <span class="text-sm font-bold text-slate-900 dark:text-slate-100">
              📦 顺路巡检任务包
            </span>
            <NTag size="tiny" round type="warning">
              推荐 {{ openBundleCards.length }} 包
            </NTag>
          </div>
          <span class="text-[11px] text-slate-600 dark:text-slate-300">
            一次接整包，按最短路线连采省步数
          </span>
        </div>

        <div class="space-y-2">
          <div
            v-for="item in openBundleCards"
            :key="item.bundle.bundleId"
            class="rounded-xl p-3 bg-white/95 dark:bg-slate-900/90 border border-amber-300/60 dark:border-amber-500/40 space-y-2 shadow-sm"
          >
            <div class="flex items-start justify-between gap-2">
              <div class="min-w-0">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-sm text-slate-900 dark:text-slate-100 break-words">
                    {{ item.bundle.name }}
                  </strong>
                  <NTag size="tiny" round type="info" :bordered="false">
                    共 {{ item.stops.length }} 站
                  </NTag>
                  <NTag size="tiny" round type="success" :bordered="false">
                    🚶 约 {{ formatMeters(item.bundle.estimatedRouteMeters) }}
                  </NTag>
                </div>
                <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5">
                  {{ item.bundle.bundleId }}
                  <span v-if="item.firstStopDistanceMeters !== null">
                    · 距起点 {{ formatMeters(item.firstStopDistanceMeters) }}
                  </span>
                </div>
              </div>

              <div class="shrink-0 text-right">
                <div class="text-base font-bold crowdos-mono text-amber-500">
                  ¥{{ Number(item.bundle.totalReward || 0).toFixed(0) }}
                </div>
                <div class="text-[10px] text-slate-400">整包总奖励</div>
              </div>
            </div>

            <!-- Ordered Stop Preview Pills -->
            <div class="flex flex-wrap items-center gap-1">
              <template v-for="(stop, sIdx) in item.stops" :key="`${item.bundle.bundleId}-${stop.taskId}`">
                <span
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-200 border border-slate-200/80 dark:border-slate-700"
                >
                  <span class="w-4 h-4 rounded-full bg-sky-500 text-white text-[10px] font-bold inline-flex items-center justify-center">
                    {{ stop.order || sIdx + 1 }}
                  </span>
                  <span class="max-w-[130px] truncate">{{ stop.title }}</span>
                  <span v-if="stop.rewardPool" class="text-amber-600 dark:text-amber-400 crowdos-mono text-[10px]">
                    ¥{{ stop.rewardPool }}
                  </span>
                </span>
                <span
                  v-if="sIdx < item.stops.length - 1"
                  class="text-[10px] text-slate-400 font-bold"
                >
                  →
                </span>
              </template>
            </div>

            <div class="flex items-center justify-between gap-2 pt-1 border-t border-slate-100 dark:border-slate-800">
              <span class="text-[11px] text-slate-500 dark:text-slate-400">
                一键领取全部 {{ item.stops.length }} 个顺路站点，进入「我的任务」按路线逐站打卡
              </span>
              <NButton
                type="warning"
                size="small"
                class="shrink-0"
                :loading="claimingBundleId === item.bundle.bundleId"
                @click="handleClaimBundle(item.bundle)"
              >
                ⚡ 一键抢整包
              </NButton>
            </div>
          </div>
        </div>
      </div>

      <!-- Open Claimable Individual Task Cards -->
      <NCard
        v-for="row in openTaskRows"
        :key="row.task.id"
        size="small"
        class="rounded-2xl shadow-sm"
        :class="
          row.tierLocked
            ? 'border-amber-300/70 dark:border-amber-700/60 opacity-90'
            : 'border-slate-200/90 dark:border-slate-700/80'
        "
      >
        <div class="space-y-2.5">
          <!-- Header -->
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <div class="flex items-center gap-1.5 flex-wrap">
                <strong class="text-sm sm:text-base text-slate-900 dark:text-slate-100 break-words">
                  {{ row.task.title }}
                </strong>
                <NTag size="tiny" round :type="row.verificationBadge.type" :bordered="false">
                  {{ row.verificationBadge.label }}
                </NTag>
                <NTag
                  v-if="row.minTierBadge"
                  size="tiny"
                  round
                  :type="row.minTierBadge.type"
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
                <NTag
                  v-if="row.task.bundleId"
                  size="tiny"
                  round
                  type="warning"
                  :bordered="false"
                >
                  📦 顺路包
                </NTag>
                <NTag
                  v-if="row.slaBadge"
                  size="tiny"
                  round
                  :type="row.slaBadge.type"
                  :bordered="false"
                >
                  {{ row.slaBadge.label }}
                </NTag>
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5">
                {{ row.task.id }}
                <span v-if="row.task.description"> · {{ row.task.description }}</span>
              </div>
            </div>

            <div class="shrink-0 text-right">
              <div class="text-base font-bold crowdos-mono text-amber-500">
                ¥{{ row.task.rewardPool }}
              </div>
              <div class="text-[10px] text-slate-400">任务奖励池</div>
            </div>
          </div>

          <!-- Location & Distance + External Navigation -->
          <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
            <div class="flex flex-wrap items-center gap-x-3 gap-y-1">
              <span class="crowdos-mono text-slate-600 dark:text-slate-300">
                <template v-if="row.task.latitude != null && row.task.longitude != null">
                  📍 {{ row.task.latitude.toFixed(4) }}, {{ row.task.longitude.toFixed(4) }}
                  · 围栏 {{ formatMeters(row.task.geofenceMeters || 150) }}
                </template>
                <template v-else>
                  📍 ({{ row.task.x.toFixed(1) }}, {{ row.task.y.toFixed(1) }}) · 半径 {{ row.task.radius }}
                </template>
              </span>
              <span
                v-if="row.distanceMeters !== null"
                class="crowdos-mono font-medium"
                :class="row.inRadius ? 'text-emerald-600 dark:text-emerald-400' : 'text-amber-600 dark:text-amber-400'"
              >
                距你 {{ formatMeters(row.distanceMeters) }}
                {{ row.inRadius ? '· 在围栏内' : '' }}
              </span>
              <span
                v-else-if="row.distanceUnits !== null"
                class="crowdos-mono font-medium"
                :class="row.inRadius ? 'text-emerald-600 dark:text-emerald-400' : 'text-amber-600 dark:text-amber-400'"
              >
                距你 {{ formatDistanceLabel(row.distanceUnits, campus) }}
                {{ row.inRadius ? '· 在范围内' : '' }}
              </span>
            </div>
            <NDropdown trigger="click" :options="row.navOptions" @select="handleNavSelect">
              <NButton size="tiny" secondary>🧭 导航</NButton>
            </NDropdown>
          </div>

          <!-- Required Skills: Matched vs Missing Highlighting -->
          <div class="space-y-1">
            <div v-if="!row.task.requiredSkills?.length" class="text-[11px] text-emerald-600 dark:text-emerald-400">
              ✨ 不限技能要求，所有采集员均可直接抢单
            </div>
            <div v-else class="flex flex-wrap items-center gap-1.5">
              <NTag
                v-for="sk in row.matchedSkills"
                :key="`m-${sk}`"
                size="tiny"
                round
                type="success"
              >
                ✓ {{ getSkillShortDisplay(sk) }}
              </NTag>
              <NTag
                v-for="sk in row.missingSkills"
                :key="`x-${sk}`"
                size="tiny"
                round
                :type="worker ? 'warning' : 'default'"
              >
                {{ worker ? '缺' : '#' }} {{ getSkillShortDisplay(sk) }}
              </NTag>
            </div>
            <div
              v-if="worker && row.missingSkills.length > 0"
              class="text-[11px] text-amber-600 dark:text-amber-400"
            >
              提示：你的档案暂未勾选以上黄色技能（可在上方「✏️ 资料」中随时补充）
            </div>
          </div>

          <!-- v1.6.0 Higher Tier Required Gate Warning -->
          <div
            v-if="row.tierLocked"
            class="px-2.5 py-1.5 rounded-xl bg-amber-500/12 border border-amber-400/50 text-[11px] text-amber-800 dark:text-amber-200 flex items-center gap-1.5"
          >
            <span>🔒</span>
            <span>
              本任务要求 <strong>{{ row.requiredTierBadge.label }}</strong> 方可接单（当前：{{ currentWorkerTierBadge.label }}，通过质检暗桩题可升级解锁）
            </span>
          </div>

          <!-- Footer + 1-Tap Claim Button -->
          <div class="flex items-center justify-between gap-2 pt-1 border-t border-slate-100 dark:border-slate-800">
            <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono">
              已接 {{ row.task.assignedParticipantIds?.length ?? 0 }} 人 · 提交
              {{ row.task.submissionCount }}/{{ row.task.minSubmissions }}
            </div>
            <NButton
              :type="row.tierLocked ? 'default' : 'primary'"
              size="small"
              :disabled="row.tierLocked"
              :loading="claimingTaskId === row.task.id"
              @click="handleClaim(row.task)"
            >
              {{ row.tierLocked ? '🔒 等级不足' : '⚡ 立即抢单' }}
            </NButton>
          </div>
        </div>
      </NCard>
    </div>
  </div>
</template>
