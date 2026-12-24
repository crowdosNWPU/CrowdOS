<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import { NButton, NInput, NSelect, NTag, useMessage, type SelectOption } from 'naive-ui'
import {
  NODE_TYPE_LABELS,
  NWPU_CAMPUSES,
  type AssignmentEdge,
  type LiveParticipantView,
  type LiveTaskView,
  type ParticipantTrajectoryResponse
} from '@/types/crowdos'
import {
  BASE_MAP_PRESETS,
  displayToWgs84,
  formatMeters,
  isValidLatLng,
  parseLatLngText,
  wgs84ToDisplay,
  type BaseMapId
} from '@/utils/geo'

const props = withDefaults(
  defineProps<{
    baseMap: BaseMapId
    tasks: LiveTaskView[]
    participants: LiveParticipantView[]
    assignments?: AssignmentEdge[]
    trajectories?: ParticipantTrajectoryResponse[]
    selectedGeoPoint?: { lat: number; lng: number } | null
    previewPoints?: Array<{ lat: number; lng: number; title: string; valid?: boolean }>
    height?: string
    showEdges?: boolean
    showTrajectories?: boolean
    interactivePick?: boolean
    compact?: boolean
  }>(),
  {
    assignments: () => [],
    trajectories: () => [],
    selectedGeoPoint: null,
    previewPoints: () => [],
    height: '480px',
    showEdges: true,
    showTrajectories: true,
    interactivePick: true,
    compact: false
  }
)

const emit = defineEmits<{
  (e: 'update:baseMap', value: BaseMapId): void
  (e: 'pick', payload: { lat: number; lng: number; x: number; y: number }): void
  (e: 'select-task', taskId: string): void
  (e: 'select-participant', participantId: string): void
}>()

const message = useMessage()
const mapContainerRef = ref<HTMLDivElement | null>(null)
const jumpInput = ref('')
const locating = ref(false)
const tilesAvailable = ref(true)

let mapInstance: L.Map | null = null
let activeTileLayer: L.TileLayer | null = null
let overlayLayerGroup: L.LayerGroup | null = null
let pickMarker: L.CircleMarker | null = null

const TRAJECTORY_COLORS = ['#38bdf8', '#34d399', '#fbbf24', '#a78bfa', '#fb7185', '#22d3ee']

const currentPreset = computed(
  () => BASE_MAP_PRESETS.find((b) => b.id === props.baseMap) ?? BASE_MAP_PRESETS[0]
)

const baseMapOptions: SelectOption[] = BASE_MAP_PRESETS.map((p) => ({
  label: p.shortLabel,
  value: p.id
}))

function fallbackGridToWgs84(x: number, y: number): [number, number] {
  const cfg = NWPU_CAMPUSES.changan
  const cx = Math.max(0, Math.min(100, x))
  const cy = Math.max(0, Math.min(100, y))
  const lat = cfg.latMin + (cy / 100) * (cfg.latMax - cfg.latMin)
  const lng = cfg.lngMin + (cx / 100) * (cfg.lngMax - cfg.lngMin)
  return [Number(lat.toFixed(6)), Number(lng.toFixed(6))]
}

function wgs84ToFallbackGrid(lat: number, lng: number): { x: number; y: number } {
  const cfg = NWPU_CAMPUSES.changan
  const x = ((lng - cfg.lngMin) / (cfg.lngMax - cfg.lngMin)) * 100
  const y = ((lat - cfg.latMin) / (cfg.latMax - cfg.latMin)) * 100
  return {
    x: Number(Math.max(2, Math.min(98, x)).toFixed(2)),
    y: Number(Math.max(2, Math.min(98, y)).toFixed(2))
  }
}

function resolveTaskWgs84(task: LiveTaskView): [number, number] {
  if (isValidLatLng(task.latitude, task.longitude)) {
    return [task.latitude as number, task.longitude as number]
  }
  return fallbackGridToWgs84(task.x, task.y)
}

function resolveWorkerWgs84(worker: LiveParticipantView): [number, number] {
  if (isValidLatLng(worker.latitude, worker.longitude)) {
    return [worker.latitude as number, worker.longitude as number]
  }
  return fallbackGridToWgs84(worker.x, worker.y)
}

function toDisplay(wgsLat: number, wgsLng: number): [number, number] {
  return wgs84ToDisplay(wgsLat, wgsLng, currentPreset.value.usesGcj02)
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

function mountTileLayer(): void {
  if (!mapInstance) return
  if (activeTileLayer) {
    mapInstance.removeLayer(activeTileLayer)
    activeTileLayer = null
  }
  const preset = currentPreset.value
  tilesAvailable.value = true
  const layer = L.tileLayer(preset.tileUrl, {
    subdomains: preset.subdomains || 'abc',
    maxZoom: preset.maxZoom,
    attribution: preset.attribution
  })
  layer.on('tileerror', () => {
    tilesAvailable.value = false
  })
  layer.on('tileload', () => {
    tilesAvailable.value = true
  })
  layer.addTo(mapInstance)
  activeTileLayer = layer
}

function renderOverlays(): void {
  if (!overlayLayerGroup) return
  overlayLayerGroup.clearLayers()

  const taskMap = new Map<string, LiveTaskView>()
  for (const t of props.tasks) taskMap.set(t.id, t)
  const workerMap = new Map<string, LiveParticipantView>()
  for (const p of props.participants) workerMap.set(p.id, p)

  // 1. Trajectories
  if (props.showTrajectories && props.trajectories.length > 0) {
    props.trajectories.forEach((traj, idx) => {
      if (!traj.points || traj.points.length < 2) return
      const coords = traj.points.map((pt) => {
        const [lat, lng] = isValidLatLng(pt.lat, pt.lng)
          ? [pt.lat as number, pt.lng as number]
          : fallbackGridToWgs84(pt.x, pt.y)
        return toDisplay(lat, lng)
      })
      L.polyline(coords, {
        color: TRAJECTORY_COLORS[idx % TRAJECTORY_COLORS.length],
        weight: 2.5,
        opacity: 0.8,
        dashArray: '4 4'
      }).addTo(overlayLayerGroup!)
    })
  }

  // 2. Dispatch edges
  if (props.showEdges && props.assignments.length > 0) {
    for (const edge of props.assignments) {
      const task = taskMap.get(edge.taskId)
      const worker = workerMap.get(edge.participantId)
      if (!task || !worker) continue
      const [wLat, wLng] = resolveWorkerWgs84(worker)
      const [tLat, tLng] = resolveTaskWgs84(task)
      L.polyline([toDisplay(wLat, wLng), toDisplay(tLat, tLng)], {
        color: '#38bdf8',
        weight: 2,
        opacity: 0.75,
        dashArray: '5 5'
      }).addTo(overlayLayerGroup!)
    }
  }

  // 3. Tasks with true-meter geofence rings
  for (const task of props.tasks) {
    const [wgsLat, wgsLng] = resolveTaskWgs84(task)
    const pos = toDisplay(wgsLat, wgsLng)
    const color =
      task.status === 'COMPLETED'
        ? '#10b981'
        : task.status === 'CLOSED'
          ? '#64748b'
          : task.status === 'IN_PROGRESS'
            ? '#f59e0b'
            : '#2563eb'

    const fenceMeters = task.geofenceMeters && task.geofenceMeters > 0 ? task.geofenceMeters : 150
    L.circle(pos, {
      radius: fenceMeters,
      color,
      weight: 1.5,
      fillColor: color,
      fillOpacity: 0.1,
      interactive: false
    }).addTo(overlayLayerGroup)

    const marker = L.circleMarker(pos, {
      radius: 8,
      color: '#ffffff',
      weight: 2,
      fillColor: color,
      fillOpacity: 0.96
    })
    marker.bindPopup(
      `<div style="min-width:190px;font-size:12px;line-height:1.5;">
        <strong>${escapeHtml(task.title)}</strong><br/>
        <span>ID: ${escapeHtml(task.id)} · 状态: ${escapeHtml(task.status)}</span><br/>
        <span>WGS84: ${wgsLat.toFixed(5)}, ${wgsLng.toFixed(5)}</span><br/>
        <span>围栏: ${escapeHtml(formatMeters(fenceMeters))} · 提交: ${task.submissionCount}/${task.minSubmissions}</span>
      </div>`
    )
    marker.on('click', () => emit('select-task', task.id))
    marker.addTo(overlayLayerGroup)
  }

  // 4. Bulk import preview points
  for (const pt of props.previewPoints) {
    if (!isValidLatLng(pt.lat, pt.lng)) continue
    const pos = toDisplay(pt.lat, pt.lng)
    L.circleMarker(pos, {
      radius: 7,
      color: '#ffffff',
      weight: 1.5,
      fillColor: pt.valid === false ? '#ef4444' : '#8b5cf6',
      fillOpacity: 0.9
    })
      .bindTooltip(escapeHtml(pt.title), { direction: 'top' })
      .addTo(overlayLayerGroup)
  }

  // 5. Participants
  for (const worker of props.participants) {
    const [wLat, wLng] = resolveWorkerWgs84(worker)
    const pos = toDisplay(wLat, wLng)
    const meta = NODE_TYPE_LABELS[worker.nodeType] ?? NODE_TYPE_LABELS.HUMAN
    const fillColor = worker.malicious ? '#f43f5e' : meta.color

    const marker = L.circleMarker(pos, {
      radius: 7,
      color: '#0f172a',
      weight: 1.8,
      fillColor,
      fillOpacity: 0.95
    })
    marker.bindPopup(
      `<div style="min-width:170px;font-size:12px;line-height:1.5;">
        <strong>${meta.icon} ${escapeHtml(worker.name)}</strong><br/>
        <span>${escapeHtml(worker.id)} · ${escapeHtml(worker.status)} · 信誉 ${worker.credibility}</span><br/>
        <span>WGS84: ${wLat.toFixed(5)}, ${wLng.toFixed(5)}</span>
      </div>`
    )
    marker.on('click', () => emit('select-participant', worker.id))
    marker.addTo(overlayLayerGroup)
  }

  renderPickMarker()
}

function renderPickMarker(): void {
  if (!mapInstance) return
  if (pickMarker) {
    pickMarker.remove()
    pickMarker = null
  }
  if (!props.selectedGeoPoint || !isValidLatLng(props.selectedGeoPoint.lat, props.selectedGeoPoint.lng)) {
    return
  }
  const pos = toDisplay(props.selectedGeoPoint.lat, props.selectedGeoPoint.lng)
  pickMarker = L.circleMarker(pos, {
    radius: 9,
    color: '#ef4444',
    weight: 2.5,
    fillColor: '#f43f5e',
    fillOpacity: 0.35,
    dashArray: '3 3'
  })
    .bindTooltip(
      `已选点 (${props.selectedGeoPoint.lat.toFixed(5)}, ${props.selectedGeoPoint.lng.toFixed(5)})`,
      { direction: 'top' }
    )
    .addTo(mapInstance)
}

function fitAllPoints(): void {
  if (!mapInstance) return
  const coords: [number, number][] = []
  for (const t of props.tasks) {
    const [lat, lng] = resolveTaskWgs84(t)
    coords.push(toDisplay(lat, lng))
  }
  for (const p of props.participants) {
    if (isValidLatLng(p.latitude, p.longitude)) {
      coords.push(toDisplay(p.latitude as number, p.longitude as number))
    }
  }
  for (const pt of props.previewPoints) {
    if (isValidLatLng(pt.lat, pt.lng)) {
      coords.push(toDisplay(pt.lat, pt.lng))
    }
  }
  if (coords.length === 0) {
    const def = toDisplay(34.032, 108.765)
    mapInstance.setView(def, 14)
    return
  }
  if (coords.length === 1) {
    mapInstance.setView(coords[0], 16)
    return
  }
  mapInstance.fitBounds(L.latLngBounds(coords), { padding: [36, 36], maxZoom: 17 })
}

function locateBrowserGps(): void {
  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    message.warning('当前浏览器不支持地理定位 API')
    return
  }
  locating.value = true
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      locating.value = false
      const lat = Number(pos.coords.latitude.toFixed(6))
      const lng = Number(pos.coords.longitude.toFixed(6))
      const grid = wgs84ToFallbackGrid(lat, lng)
      mapInstance?.setView(toDisplay(lat, lng), 16)
      emit('pick', { lat, lng, x: grid.x, y: grid.y })
      message.success(`已定位到当前位置 (${lat.toFixed(5)}, ${lng.toFixed(5)})`)
    },
    (err) => {
      locating.value = false
      message.warning(`定位失败：${err.message}（若非 localhost 请使用 HTTPS）`)
    },
    { enableHighAccuracy: true, timeout: 8000 }
  )
}

function handleJumpCoords(): void {
  const parsed = parseLatLngText(jumpInput.value)
  if (!parsed) {
    message.warning('请输入合法经纬度，例如 39.9042, 116.4074')
    return
  }
  const grid = wgs84ToFallbackGrid(parsed.lat, parsed.lng)
  mapInstance?.setView(toDisplay(parsed.lat, parsed.lng), 16)
  emit('pick', { lat: parsed.lat, lng: parsed.lng, x: grid.x, y: grid.y })
}

onMounted(() => {
  if (!mapContainerRef.value) return
  const initialCenter = props.selectedGeoPoint
    ? toDisplay(props.selectedGeoPoint.lat, props.selectedGeoPoint.lng)
    : toDisplay(34.032, 108.765)

  mapInstance = L.map(mapContainerRef.value, {
    center: initialCenter,
    zoom: 15,
    zoomControl: true,
    attributionControl: true
  })
  overlayLayerGroup = L.layerGroup().addTo(mapInstance)
  mountTileLayer()
  renderOverlays()
  if (props.tasks.length > 0 || props.previewPoints.length > 0) {
    fitAllPoints()
  }

  mapInstance.on('click', (evt: L.LeafletMouseEvent) => {
    if (!props.interactivePick) return
    const [wgsLat, wgsLng] = displayToWgs84(
      evt.latlng.lat,
      evt.latlng.lng,
      currentPreset.value.usesGcj02
    )
    const grid = wgs84ToFallbackGrid(wgsLat, wgsLng)
    emit('pick', { lat: wgsLat, lng: wgsLng, x: grid.x, y: grid.y })
  })
})

onBeforeUnmount(() => {
  if (mapInstance) {
    mapInstance.remove()
    mapInstance = null
  }
  activeTileLayer = null
  overlayLayerGroup = null
  pickMarker = null
})

watch(
  () => props.baseMap,
  () => {
    mountTileLayer()
    renderOverlays()
  }
)

watch(
  () => [
    props.tasks,
    props.participants,
    props.assignments,
    props.trajectories,
    props.previewPoints,
    props.showEdges,
    props.showTrajectories
  ],
  () => {
    renderOverlays()
  },
  { deep: true }
)

watch(
  () => props.selectedGeoPoint,
  (pt) => {
    renderPickMarker()
    if (pt && isValidLatLng(pt.lat, pt.lng) && mapInstance) {
      const disp = toDisplay(pt.lat, pt.lng)
      if (!mapInstance.getBounds().contains(disp)) {
        mapInstance.panTo(disp)
      }
    }
  },
  { deep: true }
)

defineExpose({ fitAllPoints })
</script>

<template>
  <div class="space-y-2">
    <!-- Global Map Toolbar -->
    <div v-if="!compact" class="flex flex-wrap items-center justify-between gap-2">
      <div class="flex items-center gap-1.5 flex-wrap">
        <NSelect
          :value="baseMap"
          :options="baseMapOptions"
          size="small"
          class="w-32"
          @update:value="(v) => emit('update:baseMap', v as BaseMapId)"
        />
        <NTag size="small" round :type="currentPreset.usesGcj02 ? 'warning' : 'info'" :bordered="false">
          {{ currentPreset.usesGcj02 ? 'GCJ-02 已自动纠偏 · 库内 WGS84' : '标准 WGS84' }}
        </NTag>
        <NTag v-if="!tilesAvailable" size="small" round type="warning" :bordered="false">
          离线/瓦片受限（可切换底图）
        </NTag>
      </div>

      <div class="flex items-center gap-1.5 flex-wrap">
        <NInput
          v-model:value="jumpInput"
          size="small"
          class="w-44"
          placeholder="跳转纬度,经度 如 39.904,116.407"
          @keyup.enter="handleJumpCoords"
        />
        <NButton size="small" secondary @click="handleJumpCoords">跳转</NButton>
        <NButton size="small" secondary :loading="locating" @click="locateBrowserGps">
          📍 定位我
        </NButton>
        <NButton size="small" secondary @click="fitAllPoints">🎯 聚焦点位</NButton>
      </div>
    </div>

    <div
      ref="mapContainerRef"
      class="w-full rounded-xl overflow-hidden border border-slate-200 dark:border-slate-700/80 z-0"
      :style="{ height }"
    />

    <div v-if="!compact" class="flex flex-wrap items-center justify-between text-[11px] text-slate-500 dark:text-slate-400 px-0.5 gap-2">
      <div class="flex items-center gap-3 flex-wrap">
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-blue-600 mr-1" />待派单</span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-amber-500 mr-1" />采集中</span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-emerald-500 mr-1" />已完成</span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-teal-400 border border-slate-800 mr-1" />在线真人</span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-rose-500 mr-1" />点击地图选点</span>
      </div>
      <span class="crowdos-mono">
        {{
          selectedGeoPoint
            ? `已选 WGS84: ${selectedGeoPoint.lat.toFixed(6)}, ${selectedGeoPoint.lng.toFixed(6)}`
            : '点击全球任意位置即可自动填入任务经纬度'
        }}
      </span>
    </div>
  </div>
</template>
