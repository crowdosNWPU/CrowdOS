<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import { MapPin } from 'lucide-vue-next'
import {
  NWPU_CAMPUSES,
  NWPU_LANDMARKS,
  type AssignmentEdge,
  type CampusKey,
  type LiveParticipantView,
  type LiveTaskView,
  type NodeType,
  type ParticipantTrajectoryResponse,
  type TrajectoryPoint
} from '@/types/crowdos'
import { haversineMeters } from '@/utils/geo'
import { useI18n } from '@/utils/i18n'

export interface CampusMapRegionBounds {
  label: string
  latMin: number
  latMax: number
  lngMin: number
  lngMax: number
  zoom?: number
  showNwpuLandmarks?: boolean
  autoGeo?: boolean
}

export interface MapViewBoundsSnapshot {
  centerLat: number
  centerLng: number
  spanKm: number
  latMin: number
  latMax: number
  lngMin: number
  lngMax: number
}

const props = withDefaults(
  defineProps<{
    campus?: CampusKey
    regionBounds?: CampusMapRegionBounds | null
    tasks: LiveTaskView[]
    participants: LiveParticipantView[]
    assignments?: AssignmentEdge[]
    trajectories?: ParticipantTrajectoryResponse[]
    selectedPoint?: { x: number; y: number } | null
    height?: string
    showCoverage?: boolean
    showEdges?: boolean
    showTrajectories?: boolean
    interactivePick?: boolean
  }>(),
  {
    campus: 'changan',
    regionBounds: null,
    assignments: () => [],
    trajectories: () => [],
    selectedPoint: null,
    height: '460px',
    showCoverage: true,
    showEdges: true,
    showTrajectories: true,
    interactivePick: true
  }
)

const emit = defineEmits<{
  (e: 'pick', payload: { x: number; y: number; lat: number; lng: number }): void
  (e: 'select-task', taskId: string): void
  (e: 'select-participant', participantId: string): void
}>()

const { t, isEn, locale } = useI18n()

const mapContainerRef = ref<HTMLDivElement | null>(null)
const tilesAvailable = ref(true)

let mapInstance: L.Map | null = null
let baseLayerGroup: L.LayerGroup | null = null
let overlayLayerGroup: L.LayerGroup | null = null
let pickMarker: L.CircleMarker | null = null
let lastAutoFitSignature = ''

const TRAJECTORY_COLORS = ['#0ea5e9', '#10b981', '#f59e0b', '#6366f1', '#ec4899', '#06b6d4']

const NODE_STYLE_MAP: Record<NodeType, { labelZh: string; labelEn: string; tag: string; color: string }> = {
  HUMAN: { labelZh: '行人终端', labelEn: 'Human', tag: 'HUMAN', color: '#10b981' },
  UAV: { labelZh: '无人机', labelEn: 'UAV', tag: 'UAV', color: '#2563eb' },
  VEHICLE: { labelZh: '车载节点', labelEn: 'Vehicle', tag: 'VEHICLE', color: '#f59e0b' }
}

function hasValidRealLatLng(lat?: number | null, lng?: number | null): boolean {
  return (
    typeof lat === 'number' &&
    typeof lng === 'number' &&
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    lat >= -90 &&
    lat <= 90 &&
    lng >= -180 &&
    lng <= 180 &&
    !(Math.abs(lat) < 1e-6 && Math.abs(lng) < 1e-6)
  )
}

function estimateZoomForSpan(latMin: number, latMax: number, lngMin: number, lngMax: number): number {
  const latSpan = Math.max(0.001, Math.abs(latMax - latMin))
  const lngSpan = Math.max(0.001, Math.abs(lngMax - lngMin))
  const maxSpan = Math.max(latSpan, lngSpan)
  if (maxSpan <= 0.015) return 16
  if (maxSpan <= 0.04) return 14
  if (maxSpan <= 0.12) return 13
  if (maxSpan <= 0.35) return 11
  if (maxSpan <= 1.0) return 10
  return 8
}

const effectiveRegion = computed(() => {
  if (props.regionBounds) {
    const rb = props.regionBounds
    const latMin = Math.min(rb.latMin, rb.latMax)
    const latMax = Math.max(rb.latMin, rb.latMax)
    const lngMin = Math.min(rb.lngMin, rb.lngMax)
    const lngMax = Math.max(rb.lngMin, rb.lngMax)
    return {
      label: rb.label,
      latMin,
      latMax,
      lngMin,
      lngMax,
      center: [(latMin + latMax) / 2, (lngMin + lngMax) / 2] as [number, number],
      zoom: rb.zoom ?? estimateZoomForSpan(latMin, latMax, lngMin, lngMax),
      showNwpuLandmarks: rb.showNwpuLandmarks === true,
      autoGeo: rb.autoGeo === true
    }
  }

  const cfg = NWPU_CAMPUSES[props.campus ?? 'changan']
  return {
    label: cfg.label,
    latMin: cfg.latMin,
    latMax: cfg.latMax,
    lngMin: cfg.lngMin,
    lngMax: cfg.lngMax,
    center: cfg.center,
    zoom: cfg.zoom,
    showNwpuLandmarks: true,
    autoGeo: false
  }
})

const hasExternalRealGeoPoints = computed<boolean>(() => {
  if (!effectiveRegion.value.autoGeo) return false
  const hasRealTask = props.tasks.some((tk) => hasValidRealLatLng(tk.latitude, tk.longitude))
  if (hasRealTask) return true
  return props.participants.some((p) => hasValidRealLatLng(p.latitude, p.longitude))
})

const shouldShowNwpuLandmarks = computed<boolean>(() => {
  return effectiveRegion.value.showNwpuLandmarks && !hasExternalRealGeoPoints.value
})

const activeRegionPillLabel = computed<string>(() => {
  if (hasExternalRealGeoPoints.value) {
    return t('自动全球 WGS84', 'Auto Global WGS84')
  }
  return effectiveRegion.value.label
})

function toLatLng(x: number, y: number): [number, number] {
  const cfg = effectiveRegion.value
  const cx = Math.max(0, Math.min(100, x))
  const cy = Math.max(0, Math.min(100, y))
  const lat = cfg.latMin + (cy / 100) * (cfg.latMax - cfg.latMin)
  const lng = cfg.lngMin + (cx / 100) * (cfg.lngMax - cfg.lngMin)
  return [lat, lng]
}

function toCanvasXY(lat: number, lng: number): { x: number; y: number } {
  const cfg = effectiveRegion.value
  const lngSpan = Math.max(1e-6, cfg.lngMax - cfg.lngMin)
  const latSpan = Math.max(1e-6, cfg.latMax - cfg.latMin)
  const x = ((lng - cfg.lngMin) / lngSpan) * 100
  const y = ((lat - cfg.latMin) / latSpan) * 100
  return {
    x: Number(Math.max(0, Math.min(100, x)).toFixed(2)),
    y: Number(Math.max(0, Math.min(100, y)).toFixed(2))
  }
}

function taskLatLng(task: LiveTaskView): { pos: [number, number]; isRealGeo: boolean } {
  if (effectiveRegion.value.autoGeo && hasValidRealLatLng(task.latitude, task.longitude)) {
    return { pos: [task.latitude as number, task.longitude as number], isRealGeo: true }
  }
  return { pos: toLatLng(task.x, task.y), isRealGeo: false }
}

function participantLatLng(worker: LiveParticipantView): { pos: [number, number]; isRealGeo: boolean } {
  if (effectiveRegion.value.autoGeo && hasValidRealLatLng(worker.latitude, worker.longitude)) {
    return { pos: [worker.latitude as number, worker.longitude as number], isRealGeo: true }
  }
  return { pos: toLatLng(worker.x, worker.y), isRealGeo: false }
}

function participantPerturbedLatLng(
  worker: LiveParticipantView,
  spanLat: number,
  spanLng: number
): [number, number] | null {
  if (
    worker.perturbedX === null ||
    worker.perturbedX === undefined ||
    worker.perturbedY === null ||
    worker.perturbedY === undefined
  ) {
    return null
  }
  if (effectiveRegion.value.autoGeo && hasValidRealLatLng(worker.latitude, worker.longitude)) {
    const dx = worker.perturbedX - worker.x
    const dy = worker.perturbedY - worker.y
    return [
      (worker.latitude as number) + (dy / 100) * spanLat,
      (worker.longitude as number) + (dx / 100) * spanLng
    ]
  }
  return toLatLng(worker.perturbedX, worker.perturbedY)
}

function trajectoryPointLatLng(pt: TrajectoryPoint): [number, number] {
  if (effectiveRegion.value.autoGeo && hasValidRealLatLng(pt.lat, pt.lng)) {
    return [pt.lat as number, pt.lng as number]
  }
  return toLatLng(pt.x, pt.y)
}

function radiusUnitsToMeters(radiusUnits: number, refLatSpan?: number): number {
  const cfg = effectiveRegion.value
  const metersPerLatDeg = 111320
  const latSpan = refLatSpan && refLatSpan > 1e-4 ? refLatSpan : cfg.latMax - cfg.latMin
  const regionHeightMeters = Math.max(150, latSpan * metersPerLatDeg)
  return Math.max(15, (radiusUnits / 100) * regionHeightMeters)
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

function renderRegionGrid(): void {
  if (!baseLayerGroup) return
  baseLayerGroup.clearLayers()

  if (hasExternalRealGeoPoints.value) {
    // True global WGS84 mode: omit synthetic 0–100 frame and NWPU landmarks
    return
  }

  const cfg = effectiveRegion.value
  const bounds: L.LatLngBoundsExpression = [
    [cfg.latMin, cfg.lngMin],
    [cfg.latMax, cfg.lngMax]
  ]

  L.rectangle(bounds, {
    color: '#64748b',
    weight: 1.2,
    opacity: 0.45,
    dashArray: '6 5',
    fillColor: '#2563eb',
    fillOpacity: 0.02,
    interactive: false
  }).addTo(baseLayerGroup)

  // Only draw NWPU landmarks when explicitly enabled for NWPU campuses without external geo points
  if (shouldShowNwpuLandmarks.value) {
    for (const lm of NWPU_LANDMARKS) {
      const pos = toLatLng(lm.x, lm.y)
      L.circleMarker(pos, {
        radius: 3.5,
        color: '#64748b',
        fillColor: '#ffffff',
        fillOpacity: 0.9,
        weight: 1.2,
        interactive: false
      })
        .bindTooltip(isEn.value ? lm.en : lm.name, {
          permanent: true,
          direction: 'right',
          offset: [6, 0],
          opacity: 0.8
        })
        .addTo(baseLayerGroup)
    }
  }
}

function renderOverlays(allowAutoFit = true): void {
  if (!overlayLayerGroup) return
  overlayLayerGroup.clearLayers()

  const taskMap = new Map<string, LiveTaskView>()
  for (const tk of props.tasks) {
    taskMap.set(tk.id, tk)
  }

  const participantMap = new Map<string, LiveParticipantView>()
  for (const p of props.participants) {
    participantMap.set(p.id, p)
  }

  // Compute span for real-world WGS84 point cloud (for auto-fit & relative perturbation scale)
  const realGeoCoords: [number, number][] = []
  if (hasExternalRealGeoPoints.value) {
    for (const tk of props.tasks) {
      if (hasValidRealLatLng(tk.latitude, tk.longitude)) {
        realGeoCoords.push([tk.latitude as number, tk.longitude as number])
      }
    }
    for (const p of props.participants) {
      if (hasValidRealLatLng(p.latitude, p.longitude)) {
        realGeoCoords.push([p.latitude as number, p.longitude as number])
      }
    }
  }

  let refSpanLat = Math.max(0.005, effectiveRegion.value.latMax - effectiveRegion.value.latMin)
  let refSpanLng = Math.max(0.005, effectiveRegion.value.lngMax - effectiveRegion.value.lngMin)
  if (realGeoCoords.length >= 2) {
    const lats = realGeoCoords.map((c) => c[0])
    const lngs = realGeoCoords.map((c) => c[1])
    refSpanLat = Math.max(0.005, Math.max(...lats) - Math.min(...lats))
    refSpanLng = Math.max(0.005, Math.max(...lngs) - Math.min(...lngs))
  }

  // 1. Trajectories
  if (props.showTrajectories && props.trajectories.length > 0) {
    props.trajectories.forEach((traj, idx) => {
      if (!traj.points || traj.points.length < 2) return
      const coords = traj.points.map((pt) => trajectoryPointLatLng(pt))
      const color = TRAJECTORY_COLORS[idx % TRAJECTORY_COLORS.length]
      L.polyline(coords, {
        color,
        weight: 2,
        opacity: 0.72,
        dashArray: '4 4'
      }).addTo(overlayLayerGroup!)
    })
  }

  // 2. Dispatch Assignment Edges
  if (props.showEdges && props.assignments.length > 0) {
    for (const edge of props.assignments) {
      const task = taskMap.get(edge.taskId)
      const worker = participantMap.get(edge.participantId)
      if (!task || !worker) continue
      const from = participantLatLng(worker).pos
      const to = taskLatLng(task).pos
      L.polyline([from, to], {
        color: '#2563eb',
        weight: 1.8,
        opacity: 0.65,
        dashArray: '5 4'
      }).addTo(overlayLayerGroup!)
    }
  }

  // 3. Tasks (airy Kepler.gl coverage rings — stroke-only when tasks.length > 5 to avoid fog)
  const useSubtleFill = props.tasks.length <= 5
  const submitWord = t('提交', 'Submissions')
  for (const task of props.tasks) {
    const { pos, isRealGeo } = taskLatLng(task)
    const color =
      task.status === 'COMPLETED'
        ? '#10b981'
        : task.status === 'IN_PROGRESS'
          ? '#d97706'
          : '#2563eb'

    const radiusMeters =
      isRealGeo && task.geofenceMeters != null && task.geofenceMeters > 0
        ? task.geofenceMeters
        : radiusUnitsToMeters(task.radius || 15, refSpanLat)

    if (props.showCoverage && ((isRealGeo && radiusMeters > 0) || (task.radius ?? 15) > 0.5)) {
      L.circle(pos, {
        radius: radiusMeters,
        color,
        weight: useSubtleFill ? 1.4 : 1.15,
        opacity: useSubtleFill ? 0.5 : 0.34,
        dashArray: '4 4',
        fill: useSubtleFill,
        fillColor: color,
        fillOpacity: useSubtleFill ? 0.04 : 0,
        interactive: false
      }).addTo(overlayLayerGroup)
    }

    const coordLine = isRealGeo
      ? `${pos[0].toFixed(5)}, ${pos[1].toFixed(5)}`
      : `(${task.x.toFixed(1)}, ${task.y.toFixed(1)})`

    const marker = L.circleMarker(pos, {
      radius: 7,
      color: '#ffffff',
      weight: 2,
      fillColor: color,
      fillOpacity: 0.96
    })
    marker.bindPopup(
      `<div style="min-width:170px;font-size:12px;line-height:1.5;">
        <div style="font-weight:600;margin-bottom:2px;">${escapeHtml(task.title)}</div>
        <div style="color:#64748b;font-size:11px;">ID: ${escapeHtml(task.id)} · ${escapeHtml(task.status)}</div>
        <div style="font-family:ui-monospace,monospace;font-size:11px;margin-top:2px;">${coordLine} · ${escapeHtml(submitWord)} ${task.submissionCount}/${task.minSubmissions}</div>
      </div>`
    )
    marker.on('click', () => emit('select-task', task.id))
    marker.addTo(overlayLayerGroup)
  }

  // 4. Participants + Crisp Cyan Geo-DP Perturbation Vectors
  const humanWord = t('真人节点', 'Human')
  const virtualWord = t('虚拟节点', 'Virtual')
  const batteryWord = t('电量', 'Battery')
  const credWord = t('信誉', 'Cred')

  for (const worker of props.participants) {
    const { pos: truePos, isRealGeo } = participantLatLng(worker)
    const meta = NODE_STYLE_MAP[worker.nodeType] ?? NODE_STYLE_MAP.HUMAN
    const nodeLabel = isEn.value ? meta.labelEn : meta.labelZh
    const fillColor = worker.malicious ? '#e11d48' : meta.color

    const pertPos = participantPerturbedLatLng(worker, refSpanLat, refSpanLng)
    if (pertPos) {
      L.polyline([truePos, pertPos], {
        color: '#06b6d4',
        weight: 1.5,
        dashArray: '4 3',
        opacity: 0.85,
        interactive: false
      }).addTo(overlayLayerGroup)
      L.circleMarker(pertPos, {
        radius: 4.2,
        color: '#0891b2',
        weight: 1.5,
        fillColor: '#ecfeff',
        fillOpacity: 0.92,
        interactive: false
      }).addTo(overlayLayerGroup)
    }

    const coordLine = isRealGeo
      ? `${truePos[0].toFixed(5)}, ${truePos[1].toFixed(5)}`
      : `(${worker.x.toFixed(1)}, ${worker.y.toFixed(1)})`

    const marker = L.circleMarker(truePos, {
      radius: worker.kind === 'HUMAN' ? 7 : 6,
      color: '#ffffff',
      weight: 2,
      fillColor,
      fillOpacity: 0.98
    })
    marker.bindPopup(
      `<div style="min-width:170px;font-size:12px;line-height:1.5;">
        <div style="display:flex;align-items:center;gap:6px;margin-bottom:2px;">
          <span style="display:inline-block;width:8px;height:8px;border-radius:999px;background:${fillColor};"></span>
          <strong>${escapeHtml(worker.name)}</strong>
          <span style="font-family:ui-monospace,monospace;font-size:10px;padding:1px 5px;border-radius:4px;background:rgba(100,116,139,0.14);">${escapeHtml(meta.tag)}</span>
        </div>
        <div style="color:#64748b;font-size:11px;">${escapeHtml(worker.kind === 'HUMAN' ? humanWord : virtualWord)} · ${escapeHtml(nodeLabel)} · ${escapeHtml(batteryWord)} ${Math.round(worker.batteryLevel)}%</div>
        <div style="font-family:ui-monospace,monospace;font-size:11px;margin-top:2px;">${coordLine} · ${escapeHtml(credWord)} ${worker.credibility}</div>
      </div>`
    )
    marker.on('click', () => emit('select-participant', worker.id))
    marker.addTo(overlayLayerGroup)
  }

  renderPickMarker()

  // Auto-fit bounds when global WGS84 real geo points are present
  if (allowAutoFit && mapInstance && realGeoCoords.length > 0) {
    const lats = realGeoCoords.map((c) => c[0])
    const lngs = realGeoCoords.map((c) => c[1])
    const sig = [
      realGeoCoords.length,
      Math.min(...lats).toFixed(4),
      Math.max(...lats).toFixed(4),
      Math.min(...lngs).toFixed(4),
      Math.max(...lngs).toFixed(4)
    ].join('|')

    if (sig !== lastAutoFitSignature) {
      lastAutoFitSignature = sig
      if (realGeoCoords.length === 1) {
        mapInstance.setView(realGeoCoords[0], 15, { animate: true })
      } else {
        const bounds = L.latLngBounds(realGeoCoords)
        if (bounds.isValid()) {
          mapInstance.fitBounds(bounds.pad(0.18), { maxZoom: 16, animate: true })
        }
      }
    }
  } else if (realGeoCoords.length === 0) {
    lastAutoFitSignature = ''
  }
}

function renderPickMarker(): void {
  if (!mapInstance) return
  if (pickMarker) {
    pickMarker.remove()
    pickMarker = null
  }
  if (props.selectedPoint) {
    const pos = toLatLng(props.selectedPoint.x, props.selectedPoint.y)
    pickMarker = L.circleMarker(pos, {
      radius: 8.5,
      color: '#2563eb',
      weight: 2.2,
      fillColor: '#3b82f6',
      fillOpacity: 0.25
    })
      .bindTooltip(
        `${t('选中坐标', 'Selected')} (${props.selectedPoint.x.toFixed(1)}, ${props.selectedPoint.y.toFixed(1)})`,
        { direction: 'top' }
      )
      .addTo(mapInstance)
  }
}

function fitToConfiguredRegion(animate = true): void {
  if (!mapInstance) return
  if (hasExternalRealGeoPoints.value) {
    lastAutoFitSignature = ''
    renderOverlays(true)
    return
  }
  const cfg = effectiveRegion.value
  const bounds = L.latLngBounds([
    [cfg.latMin, cfg.lngMin],
    [cfg.latMax, cfg.lngMax]
  ])
  if (props.regionBounds && props.regionBounds.zoom === undefined && bounds.isValid()) {
    mapInstance.fitBounds(bounds.pad(0.12), { maxZoom: 16, animate })
  } else {
    mapInstance.setView(cfg.center, cfg.zoom, { animate })
  }
}

function getCurrentViewBounds(): MapViewBoundsSnapshot | null {
  if (!mapInstance) return null
  const center = mapInstance.getCenter()
  const bounds = mapInstance.getBounds()
  const south = bounds.getSouth()
  const north = bounds.getNorth()
  const west = bounds.getWest()
  const east = bounds.getEast()
  const heightMeters = haversineMeters(south, center.lng, north, center.lng)
  const rawSpanKm = heightMeters / 1000
  const spanKm = Number(Math.max(0.5, Math.min(50, rawSpanKm)).toFixed(1))
  return {
    centerLat: Number(center.lat.toFixed(4)),
    centerLng: Number(center.lng.toFixed(4)),
    spanKm,
    latMin: Number(south.toFixed(5)),
    latMax: Number(north.toFixed(5)),
    lngMin: Number(west.toFixed(5)),
    lngMax: Number(east.toFixed(5))
  }
}

defineExpose({
  getCurrentViewBounds,
  fitToConfiguredRegion
})

onMounted(() => {
  if (!mapContainerRef.value) return
  const cfg = effectiveRegion.value

  mapInstance = L.map(mapContainerRef.value, {
    center: cfg.center,
    zoom: cfg.zoom,
    zoomControl: true,
    attributionControl: true
  })

  const tileLayer = L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; OpenStreetMap · CrowdOS'
  })
  tileLayer.on('tileerror', () => {
    tilesAvailable.value = false
  })
  tileLayer.addTo(mapInstance)

  baseLayerGroup = L.layerGroup().addTo(mapInstance)
  overlayLayerGroup = L.layerGroup().addTo(mapInstance)

  mapInstance.on('click', (evt: L.LeafletMouseEvent) => {
    if (!props.interactivePick) return
    const { x, y } = toCanvasXY(evt.latlng.lat, evt.latlng.lng)
    emit('pick', { x, y, lat: evt.latlng.lat, lng: evt.latlng.lng })
  })

  renderRegionGrid()
  renderOverlays(true)
  if (!hasExternalRealGeoPoints.value && props.regionBounds && props.regionBounds.zoom === undefined) {
    fitToConfiguredRegion(false)
  }
})

watch(
  () => [
    props.campus,
    props.regionBounds?.latMin,
    props.regionBounds?.latMax,
    props.regionBounds?.lngMin,
    props.regionBounds?.lngMax,
    props.regionBounds?.zoom,
    props.regionBounds?.showNwpuLandmarks,
    props.regionBounds?.autoGeo
  ],
  () => {
    if (!mapInstance) return
    lastAutoFitSignature = ''
    renderRegionGrid()
    fitToConfiguredRegion(true)
    renderOverlays(true)
  }
)

watch(
  () => [
    props.tasks,
    props.participants,
    props.assignments,
    props.trajectories,
    props.showCoverage,
    props.showEdges,
    props.showTrajectories,
    locale.value
  ],
  () => {
    renderRegionGrid()
    renderOverlays(true)
  },
  { deep: true }
)

watch(
  () => props.selectedPoint,
  () => {
    renderPickMarker()
  },
  { deep: true }
)

onBeforeUnmount(() => {
  if (mapInstance) {
    mapInstance.remove()
    mapInstance = null
  }
  baseLayerGroup = null
  overlayLayerGroup = null
  pickMarker = null
})
</script>

<template>
  <div class="relative rounded-2xl overflow-hidden border border-[var(--crowdos-border)]">
    <div
      ref="mapContainerRef"
      class="w-full"
      :style="{ height: props.height }"
      :aria-label="t('群智感知实景地理地图', 'Crowdsensing Real-World Geographic Map')"
    />
    <div
      class="crowdos-glass absolute bottom-2.5 left-2.5 z-[400] px-2.5 py-1 rounded-lg text-[11px] font-medium text-[var(--crowdos-text)] inline-flex items-center gap-1.5 pointer-events-none"
    >
      <MapPin class="w-3 h-3 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
      <span>{{ activeRegionPillLabel }}</span>
      <span v-if="!tilesAvailable" class="text-amber-600 dark:text-amber-400">
        · {{ t('离线坐标网格模式', 'Offline Grid Mode') }}
      </span>
      <span v-if="props.interactivePick" class="text-[var(--crowdos-accent)]">
        · {{ t('点击地图选点', 'Click map to pick') }}
      </span>
    </div>
  </div>
</template>
