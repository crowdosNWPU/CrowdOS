<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import { NButton, NCard, NEmpty, NTag, useMessage } from 'naive-ui'
import {
  ArrowRight,
  Award,
  Ban,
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
  User,
  UserCheck,
  Users,
  X,
  Zap
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import ExternalNavSheet from '@/components/worker/ExternalNavSheet.vue'
import { ApiError, crowdosApi } from '@/api/client'
import {
  BASE_MAP_PRESETS,
  formatMeters,
  haversineMeters,
  isValidLatLng,
  wgs84ToDisplay
} from '@/utils/geo'
import { formatSkillLabel, useI18n } from '@/utils/i18n'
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
  buildTaskMapPinHtml,
  campusCoordsToGps,
  computeCanvasDistance,
  formatDistanceLabel,
  formatSlaCountdown,
  getMinWorkerTierBadge,
  getTaskGroupTypeBadge,
  getVerificationModeBadge,
  getWorkerTierBadge,
  meetsWorkerTier,
  normalizeWorkerTier,
  type ExternalNavTarget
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
const { locale, isEn, t } = useI18n()
const claimingTaskId = ref<string | null>(null)
const claimingBundleId = ref<string | null>(null)
const sortMode = ref<'nearest' | 'reward' | 'matched'>('nearest')
const viewMode = ref<'list' | 'map'>('list')
const selectedMapTaskId = ref<string | null>(null)
const mapEl = ref<HTMLElement | null>(null)
const nowMs = ref(Date.now())
let slaTimer: number | null = null
let hallMap: L.Map | null = null
let hallTileLayer: L.TileLayer | null = null
let hallTileMapId = ''
let hallLayer: L.LayerGroup | null = null
let lastFittedIdsKey = ''

const navSheetVisible = ref(false)
const navSheetTarget = ref<ExternalNavTarget | null>(null)

const viewModeOptions = computed<SegmentedOption[]>(() => [
  { value: 'list', label: t('列表', 'List'), icon: List },
  { value: 'map', label: t('地图', 'Map'), icon: MapIcon }
])

const sortModes = computed<Array<{ value: 'nearest' | 'matched' | 'reward'; label: string }>>(() => [
  { value: 'nearest', label: t('距离最近', 'Nearest') },
  { value: 'matched', label: t('技能匹配', 'Skill Match') },
  { value: 'reward', label: t('奖励最高', 'Top Reward') }
])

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
    if (isSelfClaimError(err)) {
      message.warning(
        t(
          '无法认领包含自己发布任务的顺路包（防自接自审保护）',
          'Cannot claim a bundle containing your own published task (anti-self-claim guard).'
        )
      )
    } else {
      message.error(err instanceof Error ? err.message : '整包认领失败，请刷新后重试')
    }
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
  isOwnTask: boolean
  creatorName: string | null
  targetGeo: { lat: number; lng: number }
}

const currentActorUserId = computed<string>(() => {
  const fromStore = store.currentUser?.userId?.trim()
  if (fromStore) return fromStore
  const fromWorker = props.worker?.userId?.trim()
  if (fromWorker) return fromWorker
  return ''
})

function isOwnCreatedTask(task: LiveTaskView): boolean {
  const creatorId = task.creatorUserId?.trim()
  if (!creatorId || !currentActorUserId.value) return false
  return creatorId === currentActorUserId.value
}

function isSelfClaimError(err: unknown): boolean {
  if (err instanceof ApiError) {
    const payloadCode = (err.payload as { code?: string } | undefined)?.code
    const code = String(payloadCode || err.payload?.error || err.error || '').toUpperCase()
    const msg = String(err.message || '').toUpperCase()
    return code.includes('SELF_CLAIM_FORBIDDEN') || msg.includes('SELF_CLAIM_FORBIDDEN')
  }
  return err instanceof Error && err.message.toUpperCase().includes('SELF_CLAIM_FORBIDDEN')
}

const currentWorkerTier = computed(() =>
  normalizeWorkerTier(props.worker?.workerTier ?? props.persistentProfile?.workerTier)
)

const currentWorkerTierBadge = computed(() =>
  getWorkerTierBadge(currentWorkerTier.value, locale.value)
)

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

function openRowNav(row: OpenTaskCardModel): void {
  navSheetTarget.value = {
    title: row.task.title,
    lat: row.targetGeo.lat,
    lng: row.targetGeo.lng,
    distanceText: row.distanceText
  }
  navSheetVisible.value = true
}

const openTaskRows = computed<OpenTaskCardModel[]>(() => {
  const workerSkills = new Set((props.worker?.skills ?? []).map((s) => s.trim().toLowerCase()))
  const workerLat = props.currentLatLng?.lat ?? props.worker?.latitude
  const workerLng = props.currentLatLng?.lng ?? props.worker?.longitude
  const currentLoc = locale.value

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
        ? currentLoc === 'en'
          ? `${formatMeters(distanceMeters)} away`
          : `距你 ${formatMeters(distanceMeters)}`
        : distanceUnits !== null
          ? currentLoc === 'en'
            ? `${formatDistanceLabel(distanceUnits, props.campus)} away`
            : `距你 ${formatDistanceLabel(distanceUnits, props.campus)}`
          : null
    const inRadius =
      distanceMeters !== null
        ? distanceMeters <= (task.geofenceMeters || 150)
        : distanceUnits !== null
          ? distanceUnits <= (task.radius || 0)
          : false

    return {
      task,
      distanceUnits,
      distanceMeters,
      distanceText,
      inRadius,
      matchedSkills,
      missingSkills,
      allSkillsMatched: missingSkills.length === 0,
      verificationBadge: getVerificationModeBadge(task.verificationMode, currentLoc),
      groupBadge: getTaskGroupTypeBadge(task.groupType, currentLoc),
      slaBadge: formatSlaCountdown(task.expiresAt, nowMs.value, false, currentLoc),
      minTierBadge: getMinWorkerTierBadge(task.minWorkerTier, currentLoc),
      requiredTierBadge: getWorkerTierBadge(task.minWorkerTier, currentLoc),
      tierLocked: isTaskTierLocked(task),
      isOwnTask: isOwnCreatedTask(task),
      creatorName: task.creatorDisplayName?.trim() || null,
      targetGeo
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

const selectedMapRow = computed<OpenTaskCardModel | null>(() => {
  if (!selectedMapTaskId.value) return null
  return openTaskRows.value.find((r) => r.task.id === selectedMapTaskId.value) ?? null
})

function destroyHallMap(): void {
  if (hallMap) {
    hallMap.remove()
    hallMap = null
    hallTileLayer = null
    hallTileMapId = ''
    hallLayer = null
    lastFittedIdsKey = ''
  }
}

function syncHallTiles(): void {
  if (!hallMap) return
  const preset = BASE_MAP_PRESETS.find((p) => p.id === store.baseMap) ?? BASE_MAP_PRESETS[0]
  if (hallTileLayer && hallTileMapId === preset.id) return
  if (hallTileLayer) {
    hallMap.removeLayer(hallTileLayer)
  }
  hallTileLayer = L.tileLayer(preset.tileUrl, {
    subdomains: preset.subdomains || 'abc',
    maxZoom: preset.maxZoom,
    attribution: preset.attribution
  }).addTo(hallMap)
  hallTileMapId = preset.id
}

function renderHallMap(forceFit = false): void {
  if (viewMode.value !== 'map' || !mapEl.value) return
  const preset = BASE_MAP_PRESETS.find((p) => p.id === store.baseMap) ?? BASE_MAP_PRESETS[0]

  if (!hallMap) {
    const fallbackLat = props.currentLatLng?.lat ?? props.worker?.latitude ?? 34.032
    const fallbackLng = props.currentLatLng?.lng ?? props.worker?.longitude ?? 108.765
    const center = wgs84ToDisplay(fallbackLat, fallbackLng, preset.usesGcj02)
    hallMap = L.map(mapEl.value, { center, zoom: 15, zoomControl: true })
    hallLayer = L.layerGroup().addTo(hallMap)
    hallMap.on('click', () => {
      selectedMapTaskId.value = null
    })
  }

  syncHallTiles()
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
      weight: 2.5,
      fillColor: '#10b981',
      fillOpacity: 1
    })
      .bindTooltip(t('我的位置', 'My Location'), { direction: 'top' })
      .addTo(hallLayer)
  }

  for (const row of openTaskRows.value) {
    const pos = wgs84ToDisplay(row.targetGeo.lat, row.targetGeo.lng, preset.usesGcj02)
    bounds.push(pos)
    const isSelected = selectedMapTaskId.value === row.task.id
    const isBlocked = row.tierLocked || row.isOwnTask
    const bgColor = isBlocked ? '#64748b' : '#2563eb'
    const ringColor = isBlocked ? 'rgba(100, 116, 139, 0.28)' : 'rgba(37, 99, 235, 0.28)'

    if (isSelected) {
      L.circle(pos, {
        radius: Math.max(25, row.task.geofenceMeters || 120),
        color: bgColor,
        weight: 1.5,
        fillColor: bgColor,
        fillOpacity: 0.12,
        interactive: false
      }).addTo(hallLayer)
    }

    const icon = L.divIcon({
      className: 'crowdos-map-pin-icon',
      html: buildTaskMapPinHtml(row.task.rewardPool, {
        bgColor,
        ringColor,
        selected: isSelected,
        badgeDotColor: !isBlocked && row.allSkillsMatched ? '#34d399' : undefined
      }),
      iconSize: [58, 34],
      iconAnchor: [29, 34]
    })

    const marker = L.marker(pos, {
      icon,
      zIndexOffset: isSelected ? 1000 : 100
    })
    marker.on('click', (e: L.LeafletMouseEvent) => {
      L.DomEvent.stopPropagation(e)
      selectedMapTaskId.value = row.task.id
      hallMap?.panTo(pos, { animate: true, duration: 0.28 })
    })
    marker.addTo(hallLayer)
  }

  const idsKey = openTaskRows.value.map((r) => r.task.id).join(',')
  if (forceFit || idsKey !== lastFittedIdsKey) {
    lastFittedIdsKey = idsKey
    if (bounds.length >= 2) {
      hallMap.fitBounds(L.latLngBounds(bounds).pad(0.22), { maxZoom: 16 })
    } else if (bounds.length === 1) {
      hallMap.setView(bounds[0], 15)
    }
  }
}

watch(viewMode, async (mode) => {
  if (mode === 'map') {
    await nextTick()
    renderHallMap(true)
    window.setTimeout(() => hallMap?.invalidateSize(), 60)
  } else {
    selectedMapTaskId.value = null
    destroyHallMap()
  }
})

watch(
  () => [
    openTaskRows.value,
    props.currentLatLng,
    selectedMapTaskId.value,
    store.baseMap,
    locale.value
  ],
  () => {
    if (viewMode.value === 'map') {
      renderHallMap(false)
    }
  }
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
  if (isOwnCreatedTask(task)) {
    message.warning(
      t(
        '无法认领自己发布的任务：双边公平策略禁止自接自审',
        'Cannot claim your own published task (anti-self-claim policy).'
      )
    )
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
    if (isSelfClaimError(err)) {
      message.warning(
        t(
          '无法认领自己发布的任务：系统已启用防自接自审保护 (SELF_CLAIM_FORBIDDEN)',
          'Cannot claim your own task: anti-self-claim protection is active (SELF_CLAIM_FORBIDDEN).'
        )
      )
    } else {
      message.error(err instanceof Error ? err.message : '抢单失败，请稍后重试')
    }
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
        :aria-label="t('公开大厅视图切换', 'Open Hall View Mode')"
        @update:model-value="(v) => (viewMode = v as 'list' | 'map')"
      />

      <NButton size="small" secondary :loading="loading" @click="emit('refresh')">
        <template #icon>
          <RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" />
        </template>
        {{ t('刷新', 'Refresh') }}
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

    <!-- Interactive Premise / Meituan-Style Map Discovery Picker -->
    <div
      v-if="viewMode === 'map'"
      class="relative w-full h-[460px] rounded-2xl overflow-hidden border border-[var(--crowdos-border)] shadow-sm"
    >
      <div ref="mapEl" class="w-full h-full z-0" />

      <!-- Top-Right Pin Counter Pill -->
      <div
        class="absolute top-3 right-3 z-[850] pointer-events-none px-2.5 py-1 rounded-full crowdos-glass text-[11px] font-semibold text-[var(--crowdos-text)] crowdos-mono"
      >
        {{ isEn ? `${openTaskRows.length} open tasks` : `${openTaskRows.length} 个可抢任务` }}
      </div>

      <!-- Bottom Floating Task Action Card -->
      <Transition name="crowdos-sheet-up">
        <div
          v-if="selectedMapRow"
          class="absolute left-3 right-3 bottom-3 z-[900] rounded-2xl p-3.5 crowdos-glass border border-[var(--crowdos-border-strong)] shadow-xl space-y-3"
          @click.stop
          @pointerdown.stop
          @touchstart.stop
        >
          <!-- Header: Verification / Distance + Reward + Dismiss -->
          <div class="flex items-start justify-between gap-2">
            <div class="flex flex-wrap items-center gap-1.5 min-w-0">
              <span
                v-if="selectedMapRow.distanceText"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-blue-500/12 text-blue-600 dark:text-blue-400 crowdos-mono"
              >
                <MapPin class="w-3 h-3 shrink-0" :stroke-width="1.85" />
                {{ selectedMapRow.distanceText }}
              </span>
              <NTag
                size="tiny"
                round
                :type="selectedMapRow.verificationBadge.type"
                :bordered="false"
              >
                {{ selectedMapRow.verificationBadge.label }}
              </NTag>
              <NTag
                v-if="selectedMapRow.minTierBadge"
                size="tiny"
                round
                :type="selectedMapRow.minTierBadge.type"
                :bordered="false"
              >
                {{ selectedMapRow.minTierBadge.label }}
              </NTag>
              <span
                v-if="selectedMapRow.isOwnTask"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-amber-500/15 text-amber-700 dark:text-amber-300"
              >
                <UserCheck class="w-3 h-3 shrink-0" :stroke-width="1.85" />
                {{ t('我发布的任务', 'Published by Me') }}
              </span>
              <span
                v-else-if="selectedMapRow.creatorName"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
              >
                <User class="w-3 h-3 shrink-0" :stroke-width="1.8" />
                {{ isEn ? `By ${selectedMapRow.creatorName}` : `由 ${selectedMapRow.creatorName} 发布` }}
              </span>
            </div>

            <div class="flex items-center gap-1.5 shrink-0">
              <span class="text-lg font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 leading-none">
                ¥{{ selectedMapRow.task.rewardPool }}
              </span>
              <button
                type="button"
                :aria-label="t('关闭浮层', 'Close card')"
                class="w-7 h-7 rounded-xl inline-flex items-center justify-center border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] cursor-pointer transition-colors"
                @click="selectedMapTaskId = null"
              >
                <X class="w-3.5 h-3.5" :stroke-width="2" />
              </button>
            </div>
          </div>

          <!-- Task Title & Bilingual Skill Chips -->
          <div class="space-y-1.5">
            <div class="text-[15px] font-semibold text-[var(--crowdos-text)] leading-snug line-clamp-2">
              {{ selectedMapRow.task.title }}
            </div>
            <div class="flex flex-wrap items-center gap-1.5">
              <template v-if="!selectedMapRow.task.requiredSkills?.length">
                <span
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-emerald-500/10 text-emerald-600 dark:text-emerald-400"
                >
                  <Sparkles class="w-3 h-3" :stroke-width="1.8" />
                  {{ t('不限技能，直接可抢', 'Any skills welcome') }}
                </span>
              </template>
              <template v-else>
                <span
                  v-for="sk in selectedMapRow.matchedSkills.slice(0, 4)"
                  :key="`map-m-${sk}`"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-emerald-500/10 text-emerald-700 dark:text-emerald-300"
                >
                  <Check class="w-3 h-3" :stroke-width="2.2" />
                  {{ formatSkillLabel(sk, locale) }}
                </span>
                <span
                  v-for="sk in selectedMapRow.missingSkills.slice(0, Math.max(0, 4 - selectedMapRow.matchedSkills.length))"
                  :key="`map-x-${sk}`"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]"
                >
                  {{ formatSkillLabel(sk, locale) }}
                </span>
              </template>
            </div>
          </div>

          <!-- 1-Tap Action Buttons: 去导航 + 抢单 -->
          <div class="grid grid-cols-2 gap-2">
            <NButton size="medium" secondary class="w-full font-medium" @click="openRowNav(selectedMapRow)">
              <template #icon>
                <Navigation class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{ t('去导航', 'Navigate') }}
            </NButton>

            <NButton
              :type="selectedMapRow.isOwnTask || selectedMapRow.tierLocked ? 'default' : 'primary'"
              size="medium"
              class="w-full font-semibold"
              :disabled="selectedMapRow.isOwnTask || selectedMapRow.tierLocked"
              :loading="claimingTaskId === selectedMapRow.task.id"
              @click="handleClaim(selectedMapRow.task)"
            >
              <template #icon>
                <Ban v-if="selectedMapRow.isOwnTask" class="w-4 h-4" :stroke-width="1.85" />
                <Lock v-else-if="selectedMapRow.tierLocked" class="w-4 h-4" :stroke-width="1.85" />
                <Zap v-else class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{
                selectedMapRow.isOwnTask
                  ? t('不可自抢', 'Own Task')
                  : selectedMapRow.tierLocked
                    ? t('等级不足', 'Locked')
                    : t('抢单', 'Claim')
              }}
            </NButton>
          </div>
        </div>
      </Transition>

      <!-- Idle Floating Hint Pill -->
      <div
        v-if="!selectedMapRow"
        class="absolute left-3 right-3 bottom-3 z-[850] pointer-events-none flex justify-center"
      >
        <div
          class="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-full crowdos-glass text-xs font-medium text-[var(--crowdos-text-muted)] shadow-md"
        >
          <Compass class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
          <span>
            {{
              openTaskRows.length > 0
                ? t('点击地图上的任务标点查看详情并抢单', 'Tap any task pin to inspect & claim')
                : t('公开大厅暂无地图任务点位', 'No open tasks on map')
            }}
          </span>
        </div>
      </div>
    </div>

    <!-- Empty Open Hall -->
    <div
      v-else-if="openTaskRows.length === 0 && openBundleCards.length === 0"
      class="crowdos-surface-card p-8"
    >
      <NEmpty
        :description="
          t(
            '公开大厅暂无可抢任务，管理员发布公开任务后将实时出现在这里',
            'No open tasks available yet. New public tasks will appear here live.'
          )
        "
      />
    </div>

    <!-- List View: IRM Route Bundles + Individual Tasks -->
    <div v-else class="space-y-4">
      <!-- IRM Route Bundles Section -->
      <div v-if="openBundleCards.length > 0" class="space-y-3">
        <div class="flex items-center justify-between gap-2 px-0.5">
          <div class="flex items-center gap-1.5">
            <Route class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
            <span class="text-xs font-semibold uppercase tracking-wide text-[var(--crowdos-text)]">
              {{ t('顺路巡检任务包', 'Route Task Bundles') }}
            </span>
          </div>
          <span class="text-[11px] text-[var(--crowdos-text-muted)]">
            {{
              isEn
                ? `Shortest path · ${openBundleCards.length} bundles`
                : `按最短路线连采 · 共 ${openBundleCards.length} 包`
            }}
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
              <div class="text-[10px] text-[var(--crowdos-text-muted)] mt-1">
                {{ t('整包收益', 'Bundle Reward') }}
              </div>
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
            {{
              isEn
                ? `Claim Bundle (${item.stops.length} stops)`
                : `整包认领（${item.stops.length} 站）`
            }}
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
          :class="row.tierLocked || row.isOwnTask ? 'opacity-90' : ''"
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

                <span
                  v-if="row.isOwnTask"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold bg-amber-500/15 text-amber-700 dark:text-amber-300"
                >
                  <UserCheck class="w-3 h-3 shrink-0" :stroke-width="1.85" />
                  {{ t('我发布的任务', 'Published by Me') }}
                </span>

                <span
                  v-if="row.creatorName"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
                >
                  <User class="w-3 h-3 shrink-0" :stroke-width="1.8" />
                  {{ isEn ? `By ${row.creatorName}` : `由 ${row.creatorName} 发布` }}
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
                  {{ t('在采集围栏内', 'Inside geofence') }}
                </span>
                <span v-else-if="row.task.geofenceMeters">
                  {{ t('围栏', 'Fence') }} {{ formatMeters(row.task.geofenceMeters) }}
                </span>
                <span class="inline-flex items-center gap-1">
                  <Users class="w-3 h-3" :stroke-width="1.8" />
                  {{ t('已接', 'Joined') }} {{ row.task.assignedParticipantIds?.length ?? 0 }}
                  {{ t('人 · 进度', '·') }}
                  {{ row.task.submissionCount }}/{{ row.task.minSubmissions }}
                </span>
              </div>

              <NButton size="tiny" secondary @click="openRowNav(row)">
                <template #icon>
                  <Navigation class="w-3 h-3" :stroke-width="1.85" />
                </template>
                {{ t('导航', 'Nav') }}
              </NButton>
            </div>

            <!-- Skill Pills -->
            <div class="flex flex-wrap items-center gap-1.5">
              <template v-if="!row.task.requiredSkills?.length">
                <span
                  class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium bg-emerald-500/10 text-emerald-600 dark:text-emerald-400"
                >
                  <Sparkles class="w-3 h-3" :stroke-width="1.8" />
                  {{ t('不限技能，直接可抢', 'Any skills welcome') }}
                </span>
              </template>
              <template v-else>
                <span
                  v-for="sk in row.matchedSkills"
                  :key="`m-${sk}`"
                  class="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-[11px] font-medium bg-emerald-500/10 text-emerald-700 dark:text-emerald-300"
                >
                  <Check class="w-3 h-3" :stroke-width="2.2" />
                  {{ formatSkillLabel(sk, locale) }}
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
                  {{ worker ? t('待补', 'Need') : '' }} {{ formatSkillLabel(sk, locale) }}
                </span>
              </template>
            </div>

            <!-- Bilateral Anti-Self-Claim Notice -->
            <div
              v-if="row.isOwnTask"
              class="px-3 py-2 rounded-xl bg-amber-500/10 border border-amber-500/30 text-[11px] text-amber-800 dark:text-amber-200 flex items-center gap-2"
            >
              <Ban class="w-4 h-4 shrink-0 text-amber-500" :stroke-width="1.8" />
              <span>
                {{
                  t(
                    '此任务由你本人发布，双边公平机制禁止自接自审',
                    'You published this task. Bilateral anti-self-claim policy disables self-claiming.'
                  )
                }}
              </span>
            </div>

            <!-- Higher Tier Lock Notice -->
            <div
              v-else-if="row.tierLocked"
              class="px-3 py-2 rounded-xl bg-amber-500/10 border border-amber-500/30 text-[11px] text-amber-800 dark:text-amber-200 flex items-center gap-2"
            >
              <Award class="w-4 h-4 shrink-0 text-amber-500" :stroke-width="1.8" />
              <span>
                本任务要求 <strong>{{ row.requiredTierBadge.label }}等级</strong> 方可接单（当前：{{ currentWorkerTierBadge.label }}）
              </span>
            </div>

            <!-- Full-Width Primary CTA -->
            <NButton
              :type="row.isOwnTask || row.tierLocked ? 'default' : 'primary'"
              size="large"
              class="w-full font-semibold"
              :disabled="row.isOwnTask || row.tierLocked"
              :loading="claimingTaskId === row.task.id"
              @click="handleClaim(row.task)"
            >
              <template #icon>
                <Ban v-if="row.isOwnTask" class="w-4 h-4" :stroke-width="1.85" />
                <Lock v-else-if="row.tierLocked" class="w-4 h-4" :stroke-width="1.85" />
                <Zap v-else class="w-4 h-4" :stroke-width="1.85" />
              </template>
              {{
                row.isOwnTask
                  ? t('不可抢自己发布的任务', 'Cannot Claim Own Task')
                  : row.tierLocked
                    ? t('等级不足', 'Tier Locked')
                    : t('立即抢单', 'Claim Now')
              }}
            </NButton>
          </div>
        </NCard>
      </div>
    </div>

    <!-- 1-Tap External Turn-by-Turn Navigation Sheet -->
    <ExternalNavSheet v-model:show="navSheetVisible" :target="navSheetTarget" />
  </div>
</template>

<style scoped>
:deep(.crowdos-map-pin-icon) {
  background: transparent;
  border: none;
}
</style>
