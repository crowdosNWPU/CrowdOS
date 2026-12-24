<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import L from 'leaflet'
import {
  NODE_TYPE_LABELS,
  NWPU_CAMPUSES,
  NWPU_LANDMARKS,
  type AssignmentEdge,
  type CampusKey,
  type LiveParticipantView,
  type LiveTaskView,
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
    showEdges?: boolean
    showTrajectories?: boolean
    interactivePick?: boolean
  }>(),
  {
    assignments: () => [],
    trajectories: () => [],
    selectedPoint: null,
    height: '460px',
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

const TRAJECTORY_COLORS = ['#38bdf8', '#34d399', '#fbbf24', '#a78bfa', '#fb7185', '#22d3ee']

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
    color: '#38bdf8',
    weight: 1.5,
    dashArray: '6 4',
    fillColor: '#0ea5e9',
    fillOpacity: 0.04,
    interactive: false
  }).addTo(baseLayerGroup)

  // NWPU Landmarks for spatial orientation (works both online & offline)
  for (const lm of NWPU_LANDMARKS) {
    const pos = toLatLng(lm.x, lm.y)
    L.circleMarker(pos, {
      radius: 4,
      color: '#94a3b8',
      fillColor: '#e2e8f0',
      fillOpacity: 0.85,
      weight: 1,
      interactive: false
    })
      .bindTooltip(`${lm.name}`, {
        permanent: true,
        direction: 'right',
        offset: [6, 0],
        opacity: 0.78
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
        weight: 2.5,
        opacity: 0.75,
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
        color: '#38bdf8',
        weight: 2,
        opacity: 0.7,
        dashArray: '5 5'
      }).addTo(overlayLayerGroup!)
    }
  }

  // 3. Tasks (radius circle + center marker)
  for (const task of props.tasks) {
    const pos = toLatLng(task.x, task.y)
    const color =
      task.status === 'COMPLETED'
        ? '#10b981'
        : task.status === 'IN_PROGRESS'
          ? '#f59e0b'
          : '#3b82f6'

    L.circle(pos, {
      radius: radiusUnitsToMeters(task.radius || 15),
      color,
      weight: 1.2,
      fillColor: color,
      fillOpacity: 0.08,
      interactive: false
    }).addTo(overlayLayerGroup)

    const marker = L.circleMarker(pos, {
      radius: 8,
      color: '#ffffff',
      weight: 2,
      fillColor: color,
      fillOpacity: 0.95
    })
    marker.bindPopup(
      `<div style="min-width:160px;font-size:12px;">
        <strong>${escapeHtml(task.title)}</strong><br/>
        <span>ID: ${escapeHtml(task.id)} · 状态: ${escapeHtml(task.status)}</span><br/>
        <span>坐标: (${task.x.toFixed(1)}, ${task.y.toFixed(1)}) · 提交: ${task.submissionCount}/${task.minSubmissions}</span>
      </div>`
    )
    marker.on('click', () => emit('select-task', task.id))
    marker.addTo(overlayLayerGroup)
  }

  // 4. Participants + Geo-DP Perturbation Vectors
  for (const worker of props.participants) {
    const truePos = toLatLng(worker.x, worker.y)
    const meta = NODE_TYPE_LABELS[worker.nodeType] ?? NODE_TYPE_LABELS.HUMAN
    const fillColor = worker.malicious ? '#f43f5e' : meta.color

    if (
      worker.perturbedX !== null &&
      worker.perturbedX !== undefined &&
      worker.perturbedY !== null &&
      worker.perturbedY !== undefined
    ) {
      const pertPos = toLatLng(worker.perturbedX, worker.perturbedY)
      L.polyline([truePos, pertPos], {
        color: '#a78bfa',
        weight: 1.5,
        dashArray: '3 3',
        opacity: 0.85,
        interactive: false
      }).addTo(overlayLayerGroup)
      L.circleMarker(pertPos, {
        radius: 4.5,
        color: '#a78bfa',
        weight: 1.5,
        fillColor: '#c4b5fd',
        fillOpacity: 0.65,
        interactive: false
      }).addTo(overlayLayerGroup)
    }

    const marker = L.circleMarker(truePos, {
      radius: worker.kind === 'HUMAN' ? 7.5 : 6,
      color: worker.kind === 'HUMAN' ? '#fef08a' : '#0f172a',
      weight: 2,
      fillColor,
      fillOpacity: 0.95
    })
    marker.bindPopup(
      `<div style="min-width:160px;font-size:12px;">
        <strong>${escapeHtml(meta.icon)} ${escapeHtml(worker.name)}</strong><br/>
        <span>${worker.kind === 'HUMAN' ? '真人' : '虚拟'} · ${escapeHtml(meta.label)} · 电量 ${Math.round(worker.batteryLevel)}%</span><br/>
        <span>坐标: (${worker.x.toFixed(1)}, ${worker.y.toFixed(1)}) · 信誉: ${worker.credibility}</span>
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
      radius: 9,
      color: '#ec4899',
      weight: 2.5,
      fillColor: '#f472b6',
      fillOpacity: 0.35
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
  () => [props.tasks, props.participants, props.assignments, props.trajectories, props.showEdges, props.showTrajectories],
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
  <div class="relative rounded-xl overflow-hidden border border-slate-200 dark:border-slate-700/80">
    <div
      ref="mapContainerRef"
      class="w-full"
      :style="{ height: props.height }"
      aria-label="西工大群智感知实景地图"
    />
    <div
      class="absolute bottom-2 left-2 z-[400] px-2.5 py-1 rounded-md text-[11px] bg-slate-900/75 text-slate-100 backdrop-blur-sm pointer-events-none"
    >
      <span>{{ NWPU_CAMPUSES[props.campus].label }}</span>
      <span v-if="!tilesAvailable" class="ml-1.5 text-amber-300">· 离线地标网格模式</span>
      <span v-if="props.interactivePick" class="ml-1.5 text-sky-300">· 点击地图选点</span>
    </div>
  </div>
</template>
