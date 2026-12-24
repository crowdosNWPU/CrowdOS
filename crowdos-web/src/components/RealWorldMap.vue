<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import { NButton, NInput, NSelect, NTag, useMessage, type SelectOption } from 'naive-ui'
import {
  NODE_TYPE_LABELS,
  NWPU_CAMPUSES,
  type AssignmentEdge,
  type GeoPointDto,
  type LiveParticipantView,
  type LiveTaskView,
  type ParticipantTrajectoryResponse,
  type SpatialHeatmapResponse,
  type TaskBundleRecord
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

export type MapDrawMode = 'none' | 'polygon' | 'polyline'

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
    drawMode?: MapDrawMode
    drawVertices?: GeoPointDto[]
    heatmap?: SpatialHeatmapResponse | null
    showHeatmap?: boolean
    bundles?: TaskBundleRecord[]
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
    compact: false,
    drawMode: 'none',
    drawVertices: undefined,
    heatmap: null,
    showHeatmap: false,
    bundles: () => []
  }
)

const emit = defineEmits<{
  (e: 'update:baseMap', value: BaseMapId): void
  (e: 'pick', payload: { lat: number; lng: number; x: number; y: number }): void
  (e: 'select-task', taskId: string): void
  (e: 'select-participant', participantId: string): void
  (e: 'update:drawMode', value: MapDrawMode): void
  (e: 'update:drawVertices', value: GeoPointDto[]): void
  (e: 'draw-complete', payload: { mode: 'polygon' | 'polyline'; vertices: GeoPointDto[] }): void
  (e: 'draw-cancel'): void
}>()

const message = useMessage()
const mapContainerRef = ref<HTMLDivElement | null>(null)
const jumpInput = ref('')
const locating = ref(false)
const tilesAvailable = ref(true)
const localDrawVertices = ref<GeoPointDto[]>(
  props.drawVertices ? props.drawVertices.map((v) => ({ lat: v.lat, lng: v.lng })) : []
)

let mapInstance: L.Map | null = null
let activeTileLayer: L.TileLayer | null = null
let heatmapLayerGroup: L.LayerGroup | null = null
let overlayLayerGroup: L.LayerGroup | null = null
let drawLayerGroup: L.LayerGroup | null = null
let pickMarker: L.CircleMarker | null = null

const TRAJECTORY_COLORS = ['#38bdf8', '#34d399', '#fbbf24', '#a78bfa', '#fb7185', '#22d3ee']
const BUNDLE_COLORS = ['#a855f7', '#ec4899', '#14b8a6', '#f97316', '#6366f1']

const HEATMAP_STOPS: Array<[number, number, number]> = [
  [59, 130, 246], // blue-500
  [6, 182, 212], // cyan-500
  [16, 185, 129], // emerald-500
  [245, 158, 11], // amber-500
  [244, 63, 94] // rose-500
]

const currentPreset = computed(
  () => BASE_MAP_PRESETS.find((b) => b.id === props.baseMap) ?? BASE_MAP_PRESETS[0]
)

const baseMapOptions: SelectOption[] = BASE_MAP_PRESETS.map((p) => ({
  label: p.shortLabel,
  value: p.id
}))

const isDrawing = computed(() => props.drawMode === 'polygon' || props.drawMode === 'polyline')
const minRequiredVertices = computed(() => (props.drawMode === 'polygon' ? 3 : 2))
const canCompleteDraw = computed(
  () => isDrawing.value && localDrawVertices.value.length >= minRequiredVertices.value
)

const hasVisibleHeatmap = computed(
  () => Boolean(props.showHeatmap && props.heatmap && props.heatmap.cells && props.heatmap.cells.length > 0)
)

function interpolateHeatmapColor(value: number, minVal: number, maxVal: number): string {
  const span = maxVal - minVal
  const t = span > 1e-9 ? Math.max(0, Math.min(1, (value - minVal) / span)) : 0.5
  const scaled = t * (HEATMAP_STOPS.length - 1)
  const idx = Math.min(HEATMAP_STOPS.length - 2, Math.floor(scaled))
  const localT = scaled - idx
  const c0 = HEATMAP_STOPS[idx]
  const c1 = HEATMAP_STOPS[idx + 1]
  const r = Math.round(c0[0] + (c1[0] - c0[0]) * localT)
  const g = Math.round(c0[1] + (c1[1] - c0[1]) * localT)
  const b = Math.round(c0[2] + (c1[2] - c0[2]) * localT)
  return `rgb(${r}, ${g}, ${b})`
}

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

function renderHeatmap(): void {
  if (!heatmapLayerGroup) return
  heatmapLayerGroup.clearLayers()
  if (!props.showHeatmap || !props.heatmap || !props.heatmap.cells || props.heatmap.cells.length === 0) {
    return
  }
  const hm = props.heatmap
  const gridSize = Math.max(1, hm.gridSize || Math.round(Math.sqrt(hm.cells.length)) || 1)
  const rawLatSpan = hm.maxLat - hm.minLat
  const rawLngSpan = hm.maxLng - hm.minLng
  const latStep = rawLatSpan > 1e-6 ? rawLatSpan / gridSize : 0.0006
  const lngStep = rawLngSpan > 1e-6 ? rawLngSpan / gridSize : 0.0006
  const halfLat = latStep / 2
  const halfLng = lngStep / 2

  for (const cell of hm.cells) {
    if (!isValidLatLng(cell.lat, cell.lng) || !Number.isFinite(cell.value)) continue
    const fill = interpolateHeatmapColor(cell.value, hm.minValue, hm.maxValue)
    const sw = toDisplay(cell.lat - halfLat, cell.lng - halfLng)
    const ne = toDisplay(cell.lat + halfLat, cell.lng + halfLng)
    L.rectangle([sw, ne], {
      color: fill,
      weight: 0.4,
      opacity: 0.35,
      fillColor: fill,
      fillOpacity: 0.46
    })
      .bindTooltip(
        `<div style="font-size:11px;line-height:1.45;">
          <strong>🌡️ ${escapeHtml(hm.metric || 'IDW 插值')}</strong><br/>
          估值: <b>${cell.value.toFixed(2)}</b> · 邻近样本: ${cell.sampleCount}<br/>
          <span style="opacity:0.75;">WGS84: ${cell.lat.toFixed(5)}, ${cell.lng.toFixed(5)}</span>
        </div>`,
        { sticky: true, direction: 'top' }
      )
      .addTo(heatmapLayerGroup)
  }
}

function renderDrawLayer(): void {
  if (!drawLayerGroup) return
  drawLayerGroup.clearLayers()
  const verts = localDrawVertices.value
  if (verts.length === 0) return

  const isPolygon = props.drawMode === 'polygon'
  const strokeColor = isPolygon ? '#6366f1' : '#0ea5e9'
  const dispCoords = verts.map((v) => toDisplay(v.lat, v.lng))

  if (isPolygon && dispCoords.length >= 3) {
    L.polygon(dispCoords, {
      color: strokeColor,
      weight: 2.5,
      opacity: 0.92,
      dashArray: '6 5',
      fillColor: strokeColor,
      fillOpacity: 0.16,
      interactive: false
    }).addTo(drawLayerGroup)
  } else if (dispCoords.length >= 2) {
    L.polyline(dispCoords, {
      color: strokeColor,
      weight: 3,
      opacity: 0.92,
      dashArray: '8 5',
      interactive: false
    }).addTo(drawLayerGroup)
  }

  verts.forEach((v, idx) => {
    const disp = dispCoords[idx]
    const icon = L.divIcon({
      className: 'crowdos-draw-vertex',
      html: `<div style="width:22px;height:22px;border-radius:9999px;background:${strokeColor};color:#ffffff;font-size:11px;font-weight:700;display:flex;align-items:center;justify-content:center;border:2px solid #ffffff;box-shadow:0 2px 6px rgba(15,23,42,0.45);">${idx + 1}</div>`,
      iconSize: [22, 22],
      iconAnchor: [11, 11]
    })
    L.marker(disp, { icon })
      .bindTooltip(`#${idx + 1} (${v.lat.toFixed(5)}, ${v.lng.toFixed(5)})`, { direction: 'top' })
      .addTo(drawLayerGroup!)
  })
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

  // 2. Task Bundle Route Polylines (v1.5.0 IRM Task Bundling)
  if (props.bundles && props.bundles.length > 0) {
    props.bundles.forEach((bundle, idx) => {
      const sortedStops = [...(bundle.orderedStops ?? [])].sort((a, b) => a.order - b.order)
      const coords: [number, number][] = []
      for (const stop of sortedStops) {
        if (isValidLatLng(stop.latitude, stop.longitude)) {
          coords.push(toDisplay(stop.latitude as number, stop.longitude as number))
        } else {
          const matchedTask = taskMap.get(stop.taskId)
          if (matchedTask) {
            const [tLat, tLng] = resolveTaskWgs84(matchedTask)
            coords.push(toDisplay(tLat, tLng))
          }
        }
      }
      if (coords.length < 2) return
      const color = BUNDLE_COLORS[idx % BUNDLE_COLORS.length]
      L.polyline(coords, {
        color,
        weight: 3,
        opacity: 0.72,
        dashArray: '7 6'
      })
        .bindTooltip(
          `<div style="font-size:11px;line-height:1.45;">
            <strong>📦 ${escapeHtml(bundle.name)}</strong><br/>
            ${sortedStops.length} 站 · ${escapeHtml(formatMeters(bundle.estimatedRouteMeters))} · ¥${bundle.totalReward.toFixed(1)}
          </div>`,
          { sticky: true, direction: 'top' }
        )
        .addTo(overlayLayerGroup!)
    })
  }

  // 3. Dispatch edges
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

  // 4. Tasks with true-meter geofence rings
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

  // 5. Bulk import preview points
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

  // 6. Participants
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

function undoDrawVertex(): void {
  if (localDrawVertices.value.length === 0) return
  localDrawVertices.value = localDrawVertices.value.slice(0, -1)
  emit('update:drawVertices', [...localDrawVertices.value])
  renderDrawLayer()
}

function clearDrawVertices(): void {
  localDrawVertices.value = []
  emit('update:drawVertices', [])
  renderDrawLayer()
}

function completeDraw(): void {
  if (!isDrawing.value) return
  if (localDrawVertices.value.length < minRequiredVertices.value) {
    message.warning(
      props.drawMode === 'polygon' ? '多边形至少需要 3 个顶点' : '巡检路线至少需要 2 个路径点'
    )
    return
  }
  const snapshot = localDrawVertices.value.map((v) => ({ lat: v.lat, lng: v.lng }))
  emit('update:drawVertices', snapshot)
  emit('draw-complete', {
    mode: props.drawMode as 'polygon' | 'polyline',
    vertices: snapshot
  })
}

function cancelDraw(): void {
  localDrawVertices.value = []
  emit('update:drawVertices', [])
  emit('update:drawMode', 'none')
  emit('draw-cancel')
  renderDrawLayer()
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
  for (const v of localDrawVertices.value) {
    if (isValidLatLng(v.lat, v.lng)) {
      coords.push(toDisplay(v.lat, v.lng))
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
  heatmapLayerGroup = L.layerGroup().addTo(mapInstance)
  overlayLayerGroup = L.layerGroup().addTo(mapInstance)
  drawLayerGroup = L.layerGroup().addTo(mapInstance)
  mountTileLayer()
  renderHeatmap()
  renderOverlays()
  renderDrawLayer()
  if (props.tasks.length > 0 || props.previewPoints.length > 0) {
    fitAllPoints()
  }

  mapInstance.on('click', (evt: L.LeafletMouseEvent) => {
    const [wgsLat, wgsLng] = displayToWgs84(
      evt.latlng.lat,
      evt.latlng.lng,
      currentPreset.value.usesGcj02
    )
    if (isDrawing.value) {
      const next = [...localDrawVertices.value, { lat: wgsLat, lng: wgsLng }]
      localDrawVertices.value = next
      emit('update:drawVertices', next)
      renderDrawLayer()
      return
    }
    if (!props.interactivePick) return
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
  heatmapLayerGroup = null
  overlayLayerGroup = null
  drawLayerGroup = null
  pickMarker = null
})

watch(
  () => props.baseMap,
  () => {
    mountTileLayer()
    renderHeatmap()
    renderOverlays()
    renderDrawLayer()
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
    props.showTrajectories,
    props.bundles
  ],
  () => {
    renderOverlays()
  },
  { deep: true }
)

watch(
  () => [props.heatmap, props.showHeatmap],
  () => {
    renderHeatmap()
  },
  { deep: true }
)

watch(
  () => props.drawVertices,
  (next) => {
    if (next !== undefined) {
      localDrawVertices.value = next.map((v) => ({ lat: v.lat, lng: v.lng }))
      renderDrawLayer()
    }
  },
  { deep: true }
)

watch(
  () => props.drawMode,
  (nextMode) => {
    if (nextMode === 'none' && props.drawVertices === undefined) {
      localDrawVertices.value = []
    }
    renderDrawLayer()
  }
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

defineExpose({ fitAllPoints, clearDrawVertices })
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

    <div class="relative">
      <div
        ref="mapContainerRef"
        class="w-full rounded-xl overflow-hidden border border-slate-200 dark:border-slate-700/80 z-0"
        :class="isDrawing ? 'cursor-crosshair ring-2 ring-indigo-500/70' : ''"
        :style="{ height }"
      />

      <!-- Floating Interactive Drawing Mini Control Pill -->
      <div
        v-if="isDrawing"
        class="absolute top-3 left-1/2 -translate-x-1/2 z-[1050] pointer-events-auto max-w-[94%] px-3 py-1.5 rounded-full shadow-lg border border-indigo-400/70 bg-white/95 dark:bg-slate-900/95 backdrop-blur-md flex flex-wrap items-center justify-center gap-2 text-xs"
      >
        <span class="font-semibold text-indigo-600 dark:text-indigo-300 whitespace-nowrap">
          {{ drawMode === 'polygon' ? '📐 多边形选区' : '🛣️ 巡检路线' }}
        </span>
        <span class="text-slate-600 dark:text-slate-300 whitespace-nowrap">
          已选 <strong class="crowdos-mono text-indigo-600 dark:text-indigo-300">{{ localDrawVertices.length }}</strong> 个顶点
        </span>
        <span class="text-slate-300 dark:text-slate-600">·</span>
        <NButton
          size="tiny"
          quaternary
          :disabled="localDrawVertices.length === 0"
          @click="undoDrawVertex"
        >
          撤销
        </NButton>
        <NButton
          size="tiny"
          quaternary
          :disabled="localDrawVertices.length === 0"
          @click="clearDrawVertices"
        >
          清空
        </NButton>
        <NButton
          size="tiny"
          type="primary"
          :disabled="!canCompleteDraw"
          @click="completeDraw"
        >
          完成拆单
        </NButton>
        <NButton size="tiny" quaternary type="error" @click="cancelDraw">
          退出
        </NButton>
      </div>

      <!-- Crisp Bottom-Left Spatial IDW Heatmap Legend Bar -->
      <div
        v-if="hasVisibleHeatmap && heatmap"
        class="absolute bottom-3 left-3 z-[1050] pointer-events-none px-3 py-2 rounded-xl shadow-md border border-slate-200/90 dark:border-slate-700/80 bg-white/92 dark:bg-slate-900/90 backdrop-blur-md min-w-[205px]"
      >
        <div class="flex items-center justify-between gap-2 text-[11px] font-semibold text-slate-700 dark:text-slate-200 mb-1">
          <span>🌡️ IDW 空间热力 · {{ heatmap.metric || 'numeric' }}</span>
          <span class="crowdos-mono text-[10px] text-slate-500 dark:text-slate-400">
            n={{ heatmap.sampleCount }}
          </span>
        </div>
        <div
          class="h-2.5 w-full rounded-full border border-black/10"
          style="background: linear-gradient(to right, #3b82f6 0%, #06b6d4 25%, #10b981 50%, #f59e0b 75%, #f43f5e 100%);"
        />
        <div class="flex items-center justify-between text-[10px] crowdos-mono text-slate-600 dark:text-slate-300 mt-1">
          <span>{{ heatmap.minValue.toFixed(1) }}</span>
          <span class="text-slate-400">均值 {{ heatmap.meanValue.toFixed(1) }}</span>
          <span>{{ heatmap.maxValue.toFixed(1) }}</span>
        </div>
      </div>
    </div>

    <div v-if="!compact" class="flex flex-wrap items-center justify-between text-[11px] text-slate-500 dark:text-slate-400 px-0.5 gap-2">
      <div class="flex items-center gap-3 flex-wrap">
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-blue-600 mr-1" />待派单</span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-amber-500 mr-1" />采集中</span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-emerald-500 mr-1" />已完成</span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-teal-400 border border-slate-800 mr-1" />在线真人</span>
        <span v-if="bundles && bundles.length > 0">
          <span class="inline-block w-3 h-0.5 border-t-2 border-dashed border-purple-500 align-middle mr-1" />顺路任务包
        </span>
        <span><span class="inline-block w-2.5 h-2.5 rounded-full bg-rose-500 mr-1" />点击地图选点</span>
      </div>
      <span class="crowdos-mono">
        {{
          isDrawing
            ? `绘图中：点击地图依次添加${drawMode === 'polygon' ? '多边形顶点（至少3个）' : '路线路径点（至少2个）'}`
            : selectedGeoPoint
              ? `已选 WGS84: ${selectedGeoPoint.lat.toFixed(6)}, ${selectedGeoPoint.lng.toFixed(6)}`
              : '点击全球任意位置即可自动填入任务经纬度'
        }}
      </span>
    </div>
  </div>
</template>
