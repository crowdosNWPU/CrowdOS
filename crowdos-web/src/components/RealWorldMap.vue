<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import { NButton, NInput, NSelect, NTag, useMessage, type SelectOption } from 'naive-ui'
import {
  Check,
  Compass,
  Crosshair,
  Flame,
  Globe,
  Loader2,
  MapPin,
  Pentagon,
  Route,
  Scan,
  Search,
  Trash2,
  Undo2,
  X
} from 'lucide-vue-next'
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
import { useI18n } from '@/utils/i18n'

export type MapDrawMode = 'none' | 'polygon' | 'polyline'

interface PlacePreset {
  id: string
  nameZh: string
  nameEn: string
  regionZh: string
  regionEn: string
  lat: number
  lng: number
  zoom: number
  keywords: string[]
}

interface NominatimHit {
  id: string
  displayName: string
  shortName: string
  lat: number
  lng: number
}

const BUILT_IN_PLACES: PlacePreset[] = [
  {
    id: 'nwpu-changan',
    nameZh: '西北工业大学 · 长安校区',
    nameEn: "NWPU Chang'an Campus",
    regionZh: '陕西 · 西安',
    regionEn: "Xi'an, China",
    lat: 34.032,
    lng: 108.765,
    zoom: 16,
    keywords: ['西北工业大学', '西工大', '长安校区', '图书馆', 'nwpu', 'changan', 'xian']
  },
  {
    id: 'nwpu-youyi',
    nameZh: '西北工业大学 · 友谊校区',
    nameEn: 'NWPU Youyi Campus',
    regionZh: '陕西 · 西安',
    regionEn: "Xi'an, China",
    lat: 34.243,
    lng: 108.912,
    zoom: 16,
    keywords: ['西北工业大学', '西工大', '友谊校区', 'nwpu', 'youyi', 'xian']
  },
  {
    id: 'xian-bell-tower',
    nameZh: '西安钟楼',
    nameEn: "Xi'an Bell Tower",
    regionZh: '陕西 · 西安',
    regionEn: "Xi'an, China",
    lat: 34.25943,
    lng: 108.94704,
    zoom: 16,
    keywords: ['西安钟楼', '钟楼', '西安', 'xian', 'bell tower']
  },
  {
    id: 'beijing-zgc',
    nameZh: '北京中关村',
    nameEn: 'Beijing Zhongguancun',
    regionZh: '北京 · 海淀',
    regionEn: 'Beijing, China',
    lat: 39.983424,
    lng: 116.316196,
    zoom: 15,
    keywords: ['北京中关村', '中关村', '海淀', '北京', 'beijing', 'zhongguancun', 'zgc']
  },
  {
    id: 'beijing-tiananmen',
    nameZh: '北京天安门',
    nameEn: 'Beijing Tiananmen Square',
    regionZh: '北京 · 东城',
    regionEn: 'Beijing, China',
    lat: 39.908722,
    lng: 116.397499,
    zoom: 15,
    keywords: ['北京天安门', '天安门', '北京', 'beijing', 'tiananmen']
  },
  {
    id: 'shanghai-lujiazui',
    nameZh: '上海陆家嘴',
    nameEn: 'Shanghai Lujiazui',
    regionZh: '上海 · 浦东',
    regionEn: 'Shanghai, China',
    lat: 31.239666,
    lng: 121.499763,
    zoom: 15,
    keywords: ['上海陆家嘴', '陆家嘴', '浦东', '上海', 'shanghai', 'lujiazui']
  },
  {
    id: 'shenzhen-nanshan',
    nameZh: '深圳南山',
    nameEn: 'Shenzhen Nanshan',
    regionZh: '广东 · 深圳',
    regionEn: 'Shenzhen, China',
    lat: 22.53332,
    lng: 113.93041,
    zoom: 15,
    keywords: ['深圳南山', '南山', '科技园', '深圳', 'shenzhen', 'nanshan']
  },
  {
    id: 'nyc-manhattan',
    nameZh: '纽约曼哈顿',
    nameEn: 'New York Manhattan',
    regionZh: '美国 · 纽约',
    regionEn: 'New York, USA',
    lat: 40.758,
    lng: -73.9855,
    zoom: 14,
    keywords: ['纽约曼哈顿', '曼哈顿', '纽约', '时代广场', 'new york', 'manhattan', 'nyc']
  },
  {
    id: 'tokyo-shibuya',
    nameZh: '东京涩谷',
    nameEn: 'Tokyo Shibuya',
    regionZh: '日本 · 东京',
    regionEn: 'Tokyo, Japan',
    lat: 35.6595,
    lng: 139.7004,
    zoom: 15,
    keywords: ['东京涩谷', '涩谷', '东京', 'tokyo', 'shibuya']
  }
]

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
    fillHeight?: boolean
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
    fillHeight: false,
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
const { t, isEn } = useI18n()

const mapContainerRef = ref<HTMLDivElement | null>(null)
const searchWrapRef = ref<HTMLDivElement | null>(null)
const searchQuery = ref('')
const searchDropdownOpen = ref(false)
const searchingRemote = ref(false)
const remotePlaces = ref<NominatimHit[]>([])
const remoteFailed = ref(false)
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
let resizeObserver: ResizeObserver | null = null
let searchDebounceTimer: number | null = null
let activeSearchAbort: AbortController | null = null

const TRAJECTORY_COLORS = ['#2563eb', '#10b981', '#f59e0b', '#8b5cf6', '#f43f5e', '#0ea5e9']
const BUNDLE_COLORS = ['#7c3aed', '#db2777', '#0d9488', '#ea580c', '#4f46e5']

const HEATMAP_STOPS: Array<[number, number, number]> = [
  [59, 130, 246],
  [6, 182, 212],
  [16, 185, 129],
  [245, 158, 11],
  [244, 63, 94]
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

const parsedSearchCoords = computed(() => parseLatLngText(searchQuery.value))

const matchedPresets = computed<PlacePreset[]>(() => {
  const q = searchQuery.value.trim().toLowerCase()
  if (!q) return BUILT_IN_PLACES
  return BUILT_IN_PLACES.filter(
    (p) =>
      p.nameZh.toLowerCase().includes(q) ||
      p.nameEn.toLowerCase().includes(q) ||
      p.regionZh.toLowerCase().includes(q) ||
      p.regionEn.toLowerCase().includes(q) ||
      p.keywords.some((kw) => kw.toLowerCase().includes(q) || q.includes(kw.toLowerCase()))
  )
})

function interpolateHeatmapColor(value: number, minVal: number, maxVal: number): string {
  const span = maxVal - minVal
  const ratio = span > 1e-9 ? Math.max(0, Math.min(1, (value - minVal) / span)) : 0.5
  const scaled = ratio * (HEATMAP_STOPS.length - 1)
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
      opacity: 0.3,
      fillColor: fill,
      fillOpacity: 0.42
    })
      .bindTooltip(
        `<div style="font-size:11px;line-height:1.5;">
          <strong>IDW 插值 · ${escapeHtml(hm.metric || 'numeric')}</strong><br/>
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
  const strokeColor = isPolygon ? '#2563eb' : '#0284c7'
  const dispCoords = verts.map((v) => toDisplay(v.lat, v.lng))

  if (isPolygon && dispCoords.length >= 3) {
    L.polygon(dispCoords, {
      color: strokeColor,
      weight: 2,
      opacity: 0.9,
      dashArray: '6 5',
      fillColor: strokeColor,
      fillOpacity: 0.1,
      interactive: false
    }).addTo(drawLayerGroup)
  } else if (dispCoords.length >= 2) {
    L.polyline(dispCoords, {
      color: strokeColor,
      weight: 2.5,
      opacity: 0.9,
      dashArray: '8 5',
      interactive: false
    }).addTo(drawLayerGroup)
  }

  verts.forEach((v, idx) => {
    const disp = dispCoords[idx]
    const icon = L.divIcon({
      className: 'crowdos-draw-vertex',
      html: `<div style="width:22px;height:22px;border-radius:9999px;background:${strokeColor};color:#ffffff;font-size:11px;font-weight:700;display:flex;align-items:center;justify-content:center;border:2px solid #ffffff;box-shadow:0 2px 6px rgba(15,23,42,0.35);">${idx + 1}</div>`,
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
  for (const tk of props.tasks) taskMap.set(tk.id, tk)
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
        weight: 2.2,
        opacity: 0.78,
        dashArray: '4 4'
      }).addTo(overlayLayerGroup!)
    })
  }

  // 2. Task Bundle Route Polylines (IRM Task Bundling)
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
        weight: 2.5,
        opacity: 0.7,
        dashArray: '7 6'
      })
        .bindTooltip(
          `<div style="font-size:11px;line-height:1.5;">
            <strong>顺路任务包 · ${escapeHtml(bundle.name)}</strong><br/>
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
        color: '#3b82f6',
        weight: 1.8,
        opacity: 0.65,
        dashArray: '5 5'
      }).addTo(overlayLayerGroup!)
    }
  }

  // 4. Tasks with airy true-meter geofence rings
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
      weight: 1.25,
      opacity: 0.65,
      dashArray: '4 4',
      fillColor: color,
      fillOpacity: 0.08,
      interactive: false
    }).addTo(overlayLayerGroup)

    const marker = L.circleMarker(pos, {
      radius: 7.5,
      color: '#ffffff',
      weight: 2,
      fillColor: color,
      fillOpacity: 0.96
    })
    marker.bindPopup(
      `<div style="min-width:190px;font-size:12px;line-height:1.55;">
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
      fillColor: pt.valid === false ? '#ef4444' : '#6366f1',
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
      weight: 1.6,
      fillColor,
      fillOpacity: 0.95
    })
    marker.bindPopup(
      `<div style="min-width:170px;font-size:12px;line-height:1.55;">
        <strong>${escapeHtml(worker.name)}</strong>
        <span style="opacity:0.7;margin-left:4px;">(${escapeHtml(meta.label)})</span><br/>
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
    weight: 2.2,
    fillColor: '#f43f5e',
    fillOpacity: 0.25,
    dashArray: '3 3'
  })
    .bindTooltip(
      `${t('已选点', 'Selected')} (${props.selectedGeoPoint.lat.toFixed(5)}, ${props.selectedGeoPoint.lng.toFixed(5)})`,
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
      props.drawMode === 'polygon'
        ? t('多边形至少需要 3 个顶点', 'Polygon requires at least 3 vertices')
        : t('巡检路线至少需要 2 个路径点', 'Route requires at least 2 waypoints')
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
  for (const tk of props.tasks) {
    const [lat, lng] = resolveTaskWgs84(tk)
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
    message.warning(t('当前浏览器不支持地理定位 API', 'Browser Geolocation API is unavailable'))
    return
  }
  locating.value = true
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      locating.value = false
      const lat = Number(pos.coords.latitude.toFixed(6))
      const lng = Number(pos.coords.longitude.toFixed(6))
      const grid = wgs84ToFallbackGrid(lat, lng)
      mapInstance?.flyTo(toDisplay(lat, lng), 16, { duration: 0.85 })
      emit('pick', { lat, lng, x: grid.x, y: grid.y })
      message.success(
        t(
          `已定位到当前位置 (${lat.toFixed(5)}, ${lng.toFixed(5)})`,
          `Located current position (${lat.toFixed(5)}, ${lng.toFixed(5)})`
        )
      )
    },
    (err) => {
      locating.value = false
      message.warning(
        t(
          `定位失败：${err.message}（若非 localhost 请使用 HTTPS）`,
          `Geolocation failed: ${err.message}`
        )
      )
    },
    { enableHighAccuracy: true, timeout: 8000 }
  )
}

function flyToAndPick(lat: number, lng: number, label?: string, zoom = 16): void {
  const fixedLat = Number(lat.toFixed(6))
  const fixedLng = Number(lng.toFixed(6))
  const grid = wgs84ToFallbackGrid(fixedLat, fixedLng)
  if (mapInstance) {
    mapInstance.flyTo(toDisplay(fixedLat, fixedLng), zoom, {
      duration: 0.85,
      easeLinearity: 0.25
    })
  }
  emit('pick', { lat: fixedLat, lng: fixedLng, x: grid.x, y: grid.y })
  searchDropdownOpen.value = false
  if (label) {
    searchQuery.value = label
    message.success(
      t(
        `已定位至「${label}」 (${fixedLat.toFixed(5)}, ${fixedLng.toFixed(5)})`,
        `Jumped to "${label}" (${fixedLat.toFixed(5)}, ${fixedLng.toFixed(5)})`
      )
    )
  }
}

function selectPresetPlace(preset: PlacePreset): void {
  const label = isEn.value ? preset.nameEn : preset.nameZh
  flyToAndPick(preset.lat, preset.lng, label, preset.zoom)
}

function selectRemotePlace(hit: NominatimHit): void {
  flyToAndPick(hit.lat, hit.lng, hit.shortName, 15)
}

function selectParsedCoords(): void {
  const parsed = parsedSearchCoords.value
  if (!parsed) return
  flyToAndPick(parsed.lat, parsed.lng, `${parsed.lat.toFixed(5)}, ${parsed.lng.toFixed(5)}`, 16)
}

async function fetchNominatimPlaces(rawQuery: string): Promise<void> {
  const q = rawQuery.trim()
  if (q.length < 2 || parseLatLngText(q)) {
    remotePlaces.value = []
    searchingRemote.value = false
    remoteFailed.value = false
    return
  }
  if (typeof fetch !== 'function') return

  if (activeSearchAbort) {
    activeSearchAbort.abort()
    activeSearchAbort = null
  }
  const controller = new AbortController()
  activeSearchAbort = controller
  searchingRemote.value = true
  remoteFailed.value = false

  const timeoutId = window.setTimeout(() => controller.abort(), 4000)
  try {
    const url = `https://nominatim.openstreetmap.org/search?format=json&limit=5&q=${encodeURIComponent(q)}`
    const res = await fetch(url, {
      headers: { Accept: 'application/json' },
      signal: controller.signal
    })
    if (!res.ok) {
      remoteFailed.value = true
      remotePlaces.value = []
      return
    }
    const data = (await res.json()) as Array<{
      place_id?: number | string
      display_name?: string
      lat?: string
      lon?: string
    }>
    if (controller.signal.aborted) return
    const hits: NominatimHit[] = []
    for (const item of Array.isArray(data) ? data : []) {
      const lat = Number(item.lat)
      const lng = Number(item.lon)
      if (!isValidLatLng(lat, lng)) continue
      const full = String(item.display_name || '').trim()
      const shortName = full.split(',')[0]?.trim() || full || q
      hits.push({
        id: String(item.place_id ?? `${lat},${lng}`),
        displayName: full || shortName,
        shortName,
        lat: Number(lat.toFixed(6)),
        lng: Number(lng.toFixed(6))
      })
    }
    remotePlaces.value = hits
  } catch {
    if (!controller.signal.aborted) {
      remoteFailed.value = true
      remotePlaces.value = []
    }
  } finally {
    window.clearTimeout(timeoutId)
    if (activeSearchAbort === controller) {
      activeSearchAbort = null
      searchingRemote.value = false
    }
  }
}

function handleSearchInput(val: string): void {
  searchQuery.value = val
  searchDropdownOpen.value = true
  remoteFailed.value = false
  if (searchDebounceTimer !== null) {
    window.clearTimeout(searchDebounceTimer)
    searchDebounceTimer = null
  }
  const trimmed = val.trim()
  if (trimmed.length < 2 || parseLatLngText(trimmed)) {
    remotePlaces.value = []
    searchingRemote.value = false
    return
  }
  searchDebounceTimer = window.setTimeout(() => {
    searchDebounceTimer = null
    void fetchNominatimPlaces(trimmed)
  }, 450)
}

async function handleSearchSubmit(): Promise<void> {
  const q = searchQuery.value.trim()
  if (!q) {
    searchDropdownOpen.value = true
    return
  }
  const parsed = parseLatLngText(q)
  if (parsed) {
    flyToAndPick(parsed.lat, parsed.lng, `${parsed.lat.toFixed(5)}, ${parsed.lng.toFixed(5)}`, 16)
    return
  }
  if (matchedPresets.value.length === 1 && remotePlaces.value.length === 0) {
    selectPresetPlace(matchedPresets.value[0])
    return
  }
  searchDropdownOpen.value = true
  await fetchNominatimPlaces(q)
  if (remotePlaces.value.length === 0 && matchedPresets.value.length > 0) {
    selectPresetPlace(matchedPresets.value[0])
  } else if (remotePlaces.value.length === 1 && matchedPresets.value.length === 0) {
    selectRemotePlace(remotePlaces.value[0])
  } else if (remotePlaces.value.length === 0 && matchedPresets.value.length === 0) {
    message.warning(
      t(
        '未找到匹配地点，可直接输入 WGS84 经纬度（如 34.032, 108.765）或选择内置常用地标',
        'No matching place found. Try WGS84 coordinates (e.g. 34.032, 108.765) or a built-in landmark.'
      )
    )
  }
}

function handleDocumentMouseDown(evt: MouseEvent): void {
  if (!searchDropdownOpen.value) return
  const target = evt.target as Node | null
  if (searchWrapRef.value && target && !searchWrapRef.value.contains(target)) {
    searchDropdownOpen.value = false
  }
}

onMounted(() => {
  if (typeof document !== 'undefined') {
    document.addEventListener('mousedown', handleDocumentMouseDown)
  }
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

  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(() => {
      mapInstance?.invalidateSize({ animate: false })
    })
    resizeObserver.observe(mapContainerRef.value)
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
  if (typeof document !== 'undefined') {
    document.removeEventListener('mousedown', handleDocumentMouseDown)
  }
  if (searchDebounceTimer !== null) {
    window.clearTimeout(searchDebounceTimer)
    searchDebounceTimer = null
  }
  if (activeSearchAbort) {
    activeSearchAbort.abort()
    activeSearchAbort = null
  }
  resizeObserver?.disconnect()
  resizeObserver = null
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
  <div :class="fillHeight ? 'flex flex-col flex-1 min-h-0 gap-3' : 'space-y-3'">
    <!-- Clean Map Controls Row -->
    <div v-if="!compact" class="flex flex-wrap items-center justify-between gap-2 shrink-0">
      <div class="flex items-center gap-2 flex-wrap">
        <NSelect
          :value="baseMap"
          :options="baseMapOptions"
          size="small"
          class="w-32"
          @update:value="(v) => emit('update:baseMap', v as BaseMapId)"
        />
        <NTag size="small" round :type="currentPreset.usesGcj02 ? 'warning' : 'info'" :bordered="false">
          {{
            currentPreset.usesGcj02
              ? t('GCJ-02 纠偏 · WGS84', 'GCJ-02 Offset · WGS84')
              : t('标准 WGS84', 'Standard WGS84')
          }}
        </NTag>
        <NTag v-if="!tilesAvailable" size="small" round type="warning" :bordered="false">
          {{ t('离线/瓦片受限', 'Offline / Tiles Limited') }}
        </NTag>
      </div>

      <div class="flex items-center gap-1.5 flex-wrap flex-1 justify-end min-w-[260px]">
        <!-- Smart Place / Coordinate Search Bar -->
        <div ref="searchWrapRef" class="relative flex-1 min-w-[200px] max-w-[320px]">
          <NInput
            :value="searchQuery"
            size="small"
            clearable
            :placeholder="t('搜索地点如「西北工业大学 / 北京中关村」或输入 纬度,经度', 'Search place (NWPU / Manhattan) or lat,lng')"
            @focus="searchDropdownOpen = true"
            @update:value="handleSearchInput"
            @keyup.enter="handleSearchSubmit"
            @keyup.escape="searchDropdownOpen = false"
          >
            <template #prefix>
              <Search class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)]" :stroke-width="1.85" />
            </template>
          </NInput>

          <!-- Floating Place Suggestions Popover -->
          <Transition name="crowdos-view">
            <div
              v-if="searchDropdownOpen"
              class="absolute left-0 right-0 top-full mt-1.5 z-[1150] rounded-2xl border border-[var(--crowdos-border-strong)] bg-[var(--crowdos-surface)] shadow-xl overflow-hidden max-h-[300px] overflow-y-auto"
            >
              <!-- Direct lat,lng option -->
              <div v-if="parsedSearchCoords" class="p-1.5 border-b border-[var(--crowdos-border)]">
                <button
                  type="button"
                  class="w-full px-2.5 py-2 rounded-xl text-left flex items-center justify-between gap-2 bg-[var(--crowdos-accent-soft)] hover:opacity-90 border-0 cursor-pointer transition-colors"
                  @click="selectParsedCoords"
                >
                  <div class="flex items-center gap-2 min-w-0">
                    <Compass class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.9" />
                    <span class="text-xs font-semibold text-[var(--crowdos-accent)] truncate">
                      {{ t('直接跳转 WGS84 坐标', 'Jump to WGS84 Coordinate') }}
                    </span>
                  </div>
                  <span class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)] shrink-0">
                    {{ parsedSearchCoords.lat.toFixed(5) }}, {{ parsedSearchCoords.lng.toFixed(5) }}
                  </span>
                </button>
              </div>

              <!-- Built-in Offline Presets -->
              <div v-if="matchedPresets.length > 0" class="p-1.5 space-y-0.5">
                <div class="px-2 py-1 text-[10px] font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)]">
                  {{ t('常用全球地标（离线可用）', 'Global Landmarks (Offline Ready)') }}
                </div>
                <button
                  v-for="preset in matchedPresets"
                  :key="preset.id"
                  type="button"
                  class="w-full px-2.5 py-1.5 rounded-xl text-left flex items-center justify-between gap-2 bg-transparent hover:bg-[var(--crowdos-surface-muted)] border-0 cursor-pointer transition-colors"
                  @click="selectPresetPlace(preset)"
                >
                  <div class="flex items-center gap-2 min-w-0">
                    <MapPin class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
                    <div class="min-w-0">
                      <div class="text-xs font-medium text-[var(--crowdos-text)] truncate">
                        {{ isEn ? preset.nameEn : preset.nameZh }}
                      </div>
                      <div class="text-[10px] text-[var(--crowdos-text-muted)] truncate">
                        {{ isEn ? preset.regionEn : preset.regionZh }}
                      </div>
                    </div>
                  </div>
                  <span class="text-[10px] crowdos-mono text-[var(--crowdos-text-muted)] shrink-0">
                    {{ preset.lat.toFixed(3) }}, {{ preset.lng.toFixed(3) }}
                  </span>
                </button>
              </div>

              <!-- Live OpenStreetMap Nominatim Results -->
              <div
                v-if="searchQuery.trim().length >= 2 && !parsedSearchCoords"
                class="p-1.5 border-t border-[var(--crowdos-border)] space-y-0.5"
              >
                <div class="px-2 py-1 flex items-center justify-between text-[10px] font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)]">
                  <span class="inline-flex items-center gap-1">
                    <Globe class="w-3 h-3" :stroke-width="1.8" />
                    {{ t('OpenStreetMap 在线检索', 'OpenStreetMap Live Search') }}
                  </span>
                  <Loader2 v-if="searchingRemote" class="w-3 h-3 animate-spin text-[var(--crowdos-accent)]" />
                </div>

                <div
                  v-if="searchingRemote && remotePlaces.length === 0"
                  class="px-2.5 py-2 text-[11px] text-[var(--crowdos-text-muted)]"
                >
                  {{ t('正在检索全球地名...', 'Searching global places...') }}
                </div>

                <button
                  v-for="hit in remotePlaces"
                  :key="hit.id"
                  type="button"
                  class="w-full px-2.5 py-1.5 rounded-xl text-left flex items-start justify-between gap-2 bg-transparent hover:bg-[var(--crowdos-surface-muted)] border-0 cursor-pointer transition-colors"
                  @click="selectRemotePlace(hit)"
                >
                  <div class="min-w-0">
                    <div class="text-xs font-medium text-[var(--crowdos-text)] truncate">
                      {{ hit.shortName }}
                    </div>
                    <div class="text-[10px] text-[var(--crowdos-text-muted)] line-clamp-1">
                      {{ hit.displayName }}
                    </div>
                  </div>
                  <span class="text-[10px] crowdos-mono text-[var(--crowdos-text-muted)] shrink-0 mt-0.5">
                    {{ hit.lat.toFixed(3) }}, {{ hit.lng.toFixed(3) }}
                  </span>
                </button>

                <div
                  v-if="!searchingRemote && remotePlaces.length === 0"
                  class="px-2.5 py-1.5 text-[11px] text-[var(--crowdos-text-muted)]"
                >
                  {{
                    remoteFailed
                      ? t('离线或检索服务暂不可用，可使用上方内置地标或经纬度跳转', 'Offline fallback active — use landmarks or lat,lng above')
                      : t('暂无更多在线地名结果', 'No additional online matches')
                  }}
                </div>
              </div>
            </div>
          </Transition>
        </div>

        <NButton size="small" secondary :loading="searchingRemote" @click="handleSearchSubmit">
          <template #icon><Compass class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('跳转', 'Go') }}
        </NButton>
        <NButton size="small" secondary :loading="locating" @click="locateBrowserGps">
          <template #icon><Crosshair class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('定位我', 'Locate') }}
        </NButton>
        <NButton size="small" secondary @click="fitAllPoints">
          <template #icon><Scan class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('聚焦点位', 'Fit All') }}
        </NButton>
      </div>
    </div>

    <!-- Map Canvas Container -->
    <div class="relative" :class="fillHeight ? 'flex-1 min-h-[420px] xl:min-h-0' : ''">
      <div
        ref="mapContainerRef"
        class="w-full rounded-2xl overflow-hidden border border-[var(--crowdos-border)] z-0"
        :class="[
          isDrawing ? 'cursor-crosshair ring-2 ring-blue-500/70' : '',
          fillHeight ? 'h-full min-h-[420px] xl:min-h-0' : ''
        ]"
        :style="fillHeight ? undefined : { height }"
      />

      <!-- Frosted Floating Interactive Drawing Control Pill -->
      <div
        v-if="isDrawing"
        class="crowdos-glass absolute top-3.5 left-1/2 -translate-x-1/2 z-[1050] pointer-events-auto max-w-[94%] px-3.5 py-2 rounded-full flex flex-wrap items-center justify-center gap-2 text-xs text-[var(--crowdos-text)]"
      >
        <span class="inline-flex items-center gap-1.5 font-semibold text-[var(--crowdos-accent)] whitespace-nowrap">
          <Pentagon v-if="drawMode === 'polygon'" class="w-3.5 h-3.5" :stroke-width="1.85" />
          <Route v-else class="w-3.5 h-3.5" :stroke-width="1.85" />
          {{ drawMode === 'polygon' ? t('多边形选区', 'Polygon Area') : t('巡检路线', 'Patrol Route') }}
        </span>
        <span class="text-[var(--crowdos-text-muted)] whitespace-nowrap">
          {{ t('已选', 'Selected') }}
          <strong class="crowdos-mono text-[var(--crowdos-text)]">{{ localDrawVertices.length }}</strong>
          {{ t('个顶点', 'pts') }}
        </span>
        <span class="h-3.5 w-px bg-[var(--crowdos-border-strong)]" />
        <NButton
          size="tiny"
          quaternary
          :disabled="localDrawVertices.length === 0"
          @click="undoDrawVertex"
        >
          <template #icon><Undo2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('撤销', 'Undo') }}
        </NButton>
        <NButton
          size="tiny"
          quaternary
          :disabled="localDrawVertices.length === 0"
          @click="clearDrawVertices"
        >
          <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('清空', 'Clear') }}
        </NButton>
        <NButton
          size="tiny"
          type="primary"
          :disabled="!canCompleteDraw"
          @click="completeDraw"
        >
          <template #icon><Check class="w-3.5 h-3.5" :stroke-width="2" /></template>
          {{ t('完成拆单', 'Decompose') }}
        </NButton>
        <NButton size="tiny" quaternary type="error" @click="cancelDraw">
          <template #icon><X class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
          {{ t('退出', 'Exit') }}
        </NButton>
      </div>

      <!-- Frosted Bottom-Left Spatial IDW Heatmap Legend -->
      <div
        v-if="hasVisibleHeatmap && heatmap"
        class="crowdos-glass absolute bottom-3.5 left-3.5 z-[1050] pointer-events-none px-3.5 py-2.5 rounded-2xl min-w-[215px]"
      >
        <div class="flex items-center justify-between gap-2 text-[11px] font-semibold text-[var(--crowdos-text)] mb-1.5">
          <span class="inline-flex items-center gap-1.5">
            <Flame class="w-3.5 h-3.5 text-amber-500" :stroke-width="1.85" />
            {{ t('IDW 空间热力', 'IDW Heatmap') }} · {{ heatmap.metric || 'numeric' }}
          </span>
          <span class="crowdos-mono text-[10px] text-[var(--crowdos-text-muted)]">
            n={{ heatmap.sampleCount }}
          </span>
        </div>
        <div
          class="h-2 w-full rounded-full border border-black/10"
          style="background: linear-gradient(to right, #3b82f6 0%, #06b6d4 25%, #10b981 50%, #f59e0b 75%, #f43f5e 100%);"
        />
        <div class="flex items-center justify-between text-[10px] crowdos-mono text-[var(--crowdos-text-muted)] mt-1">
          <span>{{ heatmap.minValue.toFixed(1) }}</span>
          <span>{{ t('均值', 'Mean') }} {{ heatmap.meanValue.toFixed(1) }}</span>
          <span>{{ heatmap.maxValue.toFixed(1) }}</span>
        </div>
      </div>
    </div>

    <!-- Calm Legend Footer -->
    <div
      v-if="!compact"
      class="flex flex-wrap items-center justify-between text-[11px] text-[var(--crowdos-text-muted)] px-0.5 gap-2 shrink-0"
    >
      <div class="flex items-center gap-3.5 flex-wrap">
        <span class="inline-flex items-center gap-1.5">
          <span class="w-2.5 h-2.5 rounded-full bg-blue-600" />{{ t('待派单', 'Pending') }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="w-2.5 h-2.5 rounded-full bg-amber-500" />{{ t('采集中', 'Active') }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="w-2.5 h-2.5 rounded-full bg-emerald-500" />{{ t('已完成', 'Done') }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="w-2.5 h-2.5 rounded-full bg-teal-400 border border-slate-800" />{{ t('在线真人', 'Human') }}
        </span>
        <span v-if="bundles && bundles.length > 0" class="inline-flex items-center gap-1.5">
          <span class="w-3 h-0.5 border-t-2 border-dashed border-violet-500" />{{ t('顺路任务包', 'Bundle') }}
        </span>
        <span class="inline-flex items-center gap-1.5">
          <span class="w-2.5 h-2.5 rounded-full bg-rose-500" />{{ t('地图选点', 'Picked') }}
        </span>
      </div>
      <span class="crowdos-mono">
        {{
          isDrawing
            ? drawMode === 'polygon'
              ? t('绘图中：点击地图依次添加多边形顶点（至少3个）', 'Drawing: click map to add polygon vertices (min 3)')
              : t('绘图中：点击地图依次添加路线路径点（至少2个）', 'Drawing: click map to add route waypoints (min 2)')
            : selectedGeoPoint
              ? `${t('已选 WGS84', 'WGS84')}: ${selectedGeoPoint.lat.toFixed(6)}, ${selectedGeoPoint.lng.toFixed(6)}`
              : t('点击全球任意位置即可自动填入任务经纬度', 'Click anywhere on the map to sync task coordinates')
        }}
      </span>
    </div>
  </div>
</template>
