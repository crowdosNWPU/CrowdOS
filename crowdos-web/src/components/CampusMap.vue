<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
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
  type ParticipantTrajectoryResponse
} from '@/types/crowdos'

const props = withDefaults(
  defineProps<{
    campus: CampusKey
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

const mapContainerRef = ref<HTMLDivElement | null>(null)
const tilesAvailable = ref(true)

let mapInstance: L.Map | null = null
let baseLayerGroup: L.LayerGroup | null = null
let overlayLayerGroup: L.LayerGroup | null = null
let pickMarker: L.CircleMarker | null = null

const TRAJECTORY_COLORS = ['#0ea5e9', '#10b981', '#f59e0b', '#6366f1', '#ec4899', '#06b6d4']

const NODE_STYLE_MAP: Record<NodeType, { label: string; tag: string; color: string }> = {
  HUMAN: { label: '行人终端', tag: 'HUMAN', color: '#10b981' },
  UAV: { label: '无人机', tag: 'UAV', color: '#2563eb' },
  VEHICLE: { label: '车载节点', tag: 'VEHICLE', color: '#f59e0b' }
}

function toLatLng(x: number, y: number): [number, number] {
  const cfg = NWPU_CAMPUSES[props.campus]
  const cx = Math.max(0, Math.min(100, x))
  const cy = Math.max(0, Math.min(100, y))
  const lat = cfg.latMin + (cy / 100) * (cfg.latMax - cfg.latMin)
  const lng = cfg.lngMin + (cx / 100) * (cfg.lngMax - cfg.lngMin)
  return [lat, lng]
}

function toCanvasXY(lat: number, lng: number): { x: number; y: number } {
  const cfg = NWPU_CAMPUSES[props.campus]
  const x = ((lng - cfg.lngMin) / (cfg.lngMax - cfg.lngMin)) * 100
  const y = ((lat - cfg.latMin) / (cfg.latMax - cfg.latMin)) * 100
  return {
    x: Number(Math.max(0, Math.min(100, x)).toFixed(2)),
    y: Number(Math.max(0, Math.min(100, y)).toFixed(2))
  }
}

function radiusUnitsToMeters(radiusUnits: number): number {
  const cfg = NWPU_CAMPUSES[props.campus]
  const metersPerLatDeg = 111320
  const campusHeightMeters = (cfg.latMax - cfg.latMin) * metersPerLatDeg
  return Math.max(15, (radiusUnits / 100) * campusHeightMeters)
}

function escapeHtml(text: string): string {
  return text
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

function renderCampusGrid(): void {
  if (!baseLayerGroup) return
  baseLayerGroup.clearLayers()

  const cfg = NWPU_CAMPUSES[props.campus]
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

  // NWPU Landmarks for spatial orientation (works both online & offline)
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
      .bindTooltip(`${lm.name}`, {
        permanent: true,
        direction: 'right',
        offset: [6, 0],
        opacity: 0.8
      })
      .addTo(baseLayerGroup)
  }
}

function renderOverlays(): void {
  if (!overlayLayerGroup) return
  overlayLayerGroup.clearLayers()

  const taskMap = new Map<string, LiveTaskView>()
  for (const t of props.tasks) {
    taskMap.set(t.id, t)
  }

  const participantMap = new Map<string, LiveParticipantView>()
  for (const p of props.participants) {
    participantMap.set(p.id, p)
  }

  // 1. Trajectories
  if (props.showTrajectories && props.trajectories.length > 0) {
    props.trajectories.forEach((traj, idx) => {
      if (!traj.points || traj.points.length < 2) return
      const coords = traj.points.map((pt) => toLatLng(pt.x, pt.y))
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
      const from = toLatLng(worker.x, worker.y)
      const to = toLatLng(task.x, task.y)
      L.polyline([from, to], {
        color: '#2563eb',
        weight: 1.8,
        opacity: 0.65,
        dashArray: '5 4'
      }).addTo(overlayLayerGroup!)
    }
  }

  // 3. Tasks (airy Kepler.gl coverage rings — stroke-only when dense to avoid alpha-stacking fog)
  const useSubtleFill = props.tasks.length <= 5
  for (const task of props.tasks) {
    const pos = toLatLng(task.x, task.y)
    const color =
      task.status === 'COMPLETED'
        ? '#10b981'
        : task.status === 'IN_PROGRESS'
          ? '#d97706'
          : '#2563eb'

    if (props.showCoverage && (task.radius ?? 15) > 0.5) {
      L.circle(pos, {
        radius: radiusUnitsToMeters(task.radius || 15),
        color,
        weight: useSubtleFill ? 1.4 : 1.15,
        opacity: useSubtleFill ? 0.5 : 0.36,
        dashArray: '4 4',
        fill: useSubtleFill,
        fillColor: color,
        fillOpacity: useSubtleFill ? 0.04 : 0,
        interactive: false
      }).addTo(overlayLayerGroup)
    }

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
        <div style="font-family:ui-monospace,monospace;font-size:11px;margin-top:2px;">(${task.x.toFixed(1)}, ${task.y.toFixed(1)}) · 提交 ${task.submissionCount}/${task.minSubmissions}</div>
      </div>`
    )
    marker.on('click', () => emit('select-task', task.id))
    marker.addTo(overlayLayerGroup)
  }

  // 4. Participants + Crisp Cyan Geo-DP Perturbation Vectors
  for (const worker of props.participants) {
    const truePos = toLatLng(worker.x, worker.y)
    const meta = NODE_STYLE_MAP[worker.nodeType] ?? NODE_STYLE_MAP.HUMAN
    const fillColor = worker.malicious ? '#e11d48' : meta.color

    if (
      worker.perturbedX !== null &&
      worker.perturbedX !== undefined &&
      worker.perturbedY !== null &&
      worker.perturbedY !== undefined
    ) {
      const pertPos = toLatLng(worker.perturbedX, worker.perturbedY)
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
        <div style="color:#64748b;font-size:11px;">${worker.kind === 'HUMAN' ? '真人节点' : '虚拟节点'} · ${escapeHtml(meta.label)} · 电量 ${Math.round(worker.batteryLevel)}%</div>
        <div style="font-family:ui-monospace,monospace;font-size:11px;margin-top:2px;">(${worker.x.toFixed(1)}, ${worker.y.toFixed(1)}) · 信誉 ${worker.credibility}</div>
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
        `选中坐标 (${props.selectedPoint.x.toFixed(1)}, ${props.selectedPoint.y.toFixed(1)})`,
        { direction: 'top' }
      )
      .addTo(mapInstance)
  }
}

onMounted(() => {
  if (!mapContainerRef.value) return
  const cfg = NWPU_CAMPUSES[props.campus]

  mapInstance = L.map(mapContainerRef.value, {
    center: cfg.center,
    zoom: cfg.zoom,
    zoomControl: true,
    attributionControl: true
  })

  const tileLayer = L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; OpenStreetMap · NWPU CrowdOS'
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

  renderCampusGrid()
  renderOverlays()
})

watch(
  () => props.campus,
  (nextCampus) => {
    if (!mapInstance) return
    const cfg = NWPU_CAMPUSES[nextCampus]
    mapInstance.setView(cfg.center, cfg.zoom, { animate: true })
    renderCampusGrid()
    renderOverlays()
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
    props.showTrajectories
  ],
  () => {
    renderOverlays()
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
      aria-label="西工大群智感知实景地图"
    />
    <div
      class="crowdos-glass absolute bottom-2.5 left-2.5 z-[400] px-2.5 py-1 rounded-lg text-[11px] font-medium text-[var(--crowdos-text)] inline-flex items-center gap-1.5 pointer-events-none"
    >
      <MapPin class="w-3 h-3 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
      <span>{{ NWPU_CAMPUSES[props.campus].label }}</span>
      <span v-if="!tilesAvailable" class="text-amber-600 dark:text-amber-400">· 离线地标网格模式</span>
      <span v-if="props.interactivePick" class="text-[var(--crowdos-accent)]">· 点击地图选点</span>
    </div>
  </div>
</template>
