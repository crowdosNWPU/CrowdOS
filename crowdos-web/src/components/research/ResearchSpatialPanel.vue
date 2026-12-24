<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCard,
  NCheckbox,
  NInputNumber,
  NSelect,
  NSlider,
  NSpace,
  NSwitch,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import CampusMap from '@/components/CampusMap.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import {
  NODE_TYPE_LABELS,
  NWPU_LANDMARKS,
  type CampusKey,
  type EvaluateTaskResponse,
  type LiveParticipantView,
  type LiveTaskView,
  type PrivacyTradeoffPoint,
  type PrivacyTradeoffResponse
} from '@/types/crowdos'
import {
  buildCompactPayload,
  downloadTextFile,
  sanitizeSvg,
  type PaperAnalysisContext
} from './researchUtils'

const props = defineProps<{
  selectedTaskId: string | null
  troPreview: EvaluateTaskResponse | null
}>()

const emit = defineEmits<{
  (e: 'select-task', taskId: string): void
  (e: 'select-participant', participantId: string): void
  (e: 'open-analysis', ctx: PaperAnalysisContext): void
  (e: 'clear-tro-preview'): void
}>()

const store = useAppStore()
const message = useMessage()

// Spatial view & layer toggles
const viewMode = ref<'map' | 'canvas2d'>('map')
const layers = reactive({
  radius: true,
  edges: true,
  trajectories: true,
  geoDp: true,
  dag: true,
  sensingRange: false
})

// Geo-DP privacy state
const privacyForm = reactive({
  enabled: store.privacyConfig?.enabled ?? false,
  epsilon: store.privacyConfig?.epsilon ?? 0.5,
  seed: store.privacyConfig?.seed ?? 42
})
const privacyViewMode = ref<'both' | 'perturbed' | 'true'>('both')
const savingPrivacy = ref(false)
const runningTradeoff = ref(false)
const tradeoffResult = ref<PrivacyTradeoffResponse | null>(null)
const tradeoffChartView = ref<'interactive' | 'pubsvg'>('interactive')
const hoveredTradeoffIdx = ref<number | null>(null)

// Sync from store privacyConfig when loaded
watch(
  () => store.privacyConfig,
  (cfg) => {
    if (!cfg) return
    privacyForm.enabled = cfg.enabled
    privacyForm.epsilon = Number(cfg.epsilon.toFixed(2))
    privacyForm.seed = cfg.seed
  },
  { immediate: true }
)

const campusOptions: SelectOption[] = [
  { label: '长安校区 (NWPU)', value: 'changan' },
  { label: '友谊校区 (NWPU)', value: 'youyi' }
]

const privacyViewOptions: SelectOption[] = [
  { label: '真实 + 扰动对比', value: 'both' },
  { label: '仅扰动位置视图', value: 'perturbed' },
  { label: '仅真实位置视图', value: 'true' }
]

const expectedPerturbation = computed(() => {
  const eps = Math.max(0.05, privacyForm.epsilon || 0.5)
  return 2 / eps
})

const nodeBreakdown = computed(() => {
  let human = 0
  let uav = 0
  let vehicle = 0
  for (const p of store.participants) {
    if (p.nodeType === 'UAV') uav += 1
    else if (p.nodeType === 'VEHICLE') vehicle += 1
    else human += 1
  }
  return { human, uav, vehicle }
})

// Filtered props for CampusMap so layer toggles & Geo-DP comparison work smoothly
const mapTasks = computed<LiveTaskView[]>(() => {
  if (layers.radius) return store.tasks
  return store.tasks.map((t) => ({ ...t, radius: 0.05 }))
})

const mapParticipants = computed<LiveParticipantView[]>(() => {
  return store.participants.map((p) => {
    const hasPert =
      p.perturbedX !== null &&
      p.perturbedX !== undefined &&
      p.perturbedY !== null &&
      p.perturbedY !== undefined

    if (!layers.geoDp || privacyViewMode.value === 'true' || !hasPert) {
      return { ...p, perturbedX: null, perturbedY: null }
    }
    if (privacyViewMode.value === 'perturbed' && hasPert) {
      return {
        ...p,
        x: p.perturbedX as number,
        y: p.perturbedY as number,
        perturbedX: null,
        perturbedY: null
      }
    }
    return p
  })
})

const taskMap = computed(() => {
  const map = new Map<string, LiveTaskView>()
  for (const t of store.tasks) map.set(t.id, t)
  return map
})

const participantMap = computed(() => {
  const map = new Map<string, LiveParticipantView>()
  for (const p of store.participants) map.set(p.id, p)
  return map
})

const selectedTaskObj = computed(() => {
  if (props.troPreview) {
    return taskMap.value.get(props.troPreview.taskId) ?? null
  }
  return props.selectedTaskId ? taskMap.value.get(props.selectedTaskId) ?? null : null
})

// 2D SVG Canvas coordinate projection (0..100 -> 680x400 with padding)
const SVG_W = 680
const SVG_H = 400
const SVG_PAD = 32
function sx(x: number): number {
  return SVG_PAD + (Math.max(0, Math.min(100, x)) / 100) * (SVG_W - SVG_PAD * 2)
}
function sy(y: number): number {
  return SVG_H - SVG_PAD - (Math.max(0, Math.min(100, y)) / 100) * (SVG_H - SVG_PAD * 2)
}
function sr(r: number): number {
  return (Math.max(0, r) / 100) * (SVG_H - SVG_PAD * 2)
}

function taskColor(status: string): string {
  if (status === 'COMPLETED') return '#10b981'
  if (status === 'IN_PROGRESS') return '#f59e0b'
  if (status === 'CLOSED') return '#64748b'
  return '#3b82f6'
}

// Geo-DP actions
async function handleSavePrivacy(): Promise<void> {
  savingPrivacy.value = true
  try {
    const updated = await crowdosApi.updatePrivacyConfig({
      enabled: privacyForm.enabled,
      epsilon: privacyForm.epsilon,
      seed: privacyForm.seed
    })
    store.privacyConfig = updated
    await store.refreshSnapshot()
    message.success(
      updated.enabled
        ? `Geo-DP 已开启 (ε=${updated.epsilon.toFixed(2)}, 理论 E[r]=${updated.expectedPerturbationDistance.toFixed(2)}, 实测 Δd̄=${updated.meanPerturbationDistance.toFixed(2)})`
        : 'Geo-DP 位置隐私扰动已关闭'
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '保存 Geo-DP 配置失败')
  } finally {
    savingPrivacy.value = false
  }
}

async function handleRunPrivacyTradeoff(): Promise<void> {
  runningTradeoff.value = true
  try {
    tradeoffResult.value = await crowdosApi.evaluatePrivacyTradeoff({
      epsilons: [0.1, 0.25, 0.5, 1.0, 2.0, 5.0],
      algorithm: store.activeAlgorithm,
      preset: 'HETERO_COLLAB',
      seed: privacyForm.seed || 42,
      seedsPerPoint: 2
    })
    void store.refreshExperimentRuns()
    message.success('Geo-DP 隐私-效用权衡曲线计算完成')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '运行隐私-效用曲线失败')
  } finally {
    runningTradeoff.value = false
  }
}

function handleDownloadTradeoffSvg(): void {
  const svg = tradeoffResult.value?.svg ?? ''
  if (downloadTextFile(svg, `crowdos-geodp-tradeoff-${store.activeAlgorithm}.svg`, 'image/svg+xml;charset=utf-8')) {
    message.success('已下载 Geo-DP 隐私-效用曲线 SVG')
  }
}

function handleAnalyzeTradeoff(): void {
  if (!tradeoffResult.value) return
  emit('open-analysis', {
    sourceType: 'PRIVACY_TRADEOFF',
    focusMetric: 'travelOverheadRatio',
    title: `Geo-DP Privacy-Utility Tradeoff (${tradeoffResult.value.algorithm})`,
    payload: buildCompactPayload(tradeoffResult.value)
  })
}

// Inline SVG Geometry for Privacy-Utility Tradeoff Curve
const TD_W = 680
const TD_H = 250
const TD_PAD_L = 56
const TD_PAD_R = 62
const TD_PAD_T = 28
const TD_PAD_B = 40

const tradeoffPoints = computed<PrivacyTradeoffPoint[]>(() => tradeoffResult.value?.points ?? [])

const tradeoffGeometry = computed(() => {
  const pts = tradeoffPoints.value
  if (pts.length === 0) return null
  const plotW = TD_W - TD_PAD_L - TD_PAD_R
  const plotH = TD_H - TD_PAD_T - TD_PAD_B

  const maxPert = Math.max(...pts.map((p) => p.meanPerturbationDistance), 1)
  const maxOverheadPct = Math.max(...pts.map((p) => Math.max(0, p.travelOverheadRatio * 100)), 10)
  const rightMax = Math.max(maxPert, maxOverheadPct)

  const xOf = (idx: number) =>
    pts.length === 1 ? TD_PAD_L + plotW / 2 : TD_PAD_L + (idx / (pts.length - 1)) * plotW
  const yComp = (rate: number) => TD_PAD_T + plotH - Math.max(0, Math.min(1, rate)) * plotH
  const yRight = (val: number) => TD_PAD_T + plotH - Math.max(0, Math.min(1, val / rightMax)) * plotH

  const completionPath = pts
    .map((p, i) => `${i === 0 ? 'M' : 'L'} ${xOf(i).toFixed(1)} ${yComp(p.completionRate).toFixed(1)}`)
    .join(' ')
  const perturbPath = pts
    .map((p, i) => `${i === 0 ? 'M' : 'L'} ${xOf(i).toFixed(1)} ${yRight(p.meanPerturbationDistance).toFixed(1)}`)
    .join(' ')
  const overheadPath = pts
    .map((p, i) => `${i === 0 ? 'M' : 'L'} ${xOf(i).toFixed(1)} ${yRight(Math.max(0, p.travelOverheadRatio * 100)).toFixed(1)}`)
    .join(' ')

  return {
    plotW,
    plotH,
    rightMax,
    completionPath,
    perturbPath,
    overheadPath,
    nodes: pts.map((p, i) => ({
      point: p,
      x: xOf(i),
      yComp: yComp(p.completionRate),
      yPert: yRight(p.meanPerturbationDistance),
      yOver: yRight(Math.max(0, p.travelOverheadRatio * 100))
    }))
  }
})
</script>

<template>
  <NCard size="small" class="rounded-xl border border-slate-200/90 dark:border-slate-800 shadow-sm">
    <div class="space-y-3">
      <!-- Map Header & Layer Toggles -->
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex flex-wrap items-center gap-2">
          <div class="inline-flex rounded-lg border border-slate-200 dark:border-slate-700 overflow-hidden">
            <button
              type="button"
              class="px-2.5 py-1 text-xs font-medium transition-colors"
              :class="
                viewMode === 'map'
                  ? 'bg-sky-600 text-white'
                  : 'bg-transparent text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
              "
              @click="viewMode = 'map'"
            >
              🗺 西工大实景地图
            </button>
            <button
              type="button"
              class="px-2.5 py-1 text-xs font-medium transition-colors"
              :class="
                viewMode === 'canvas2d'
                  ? 'bg-sky-600 text-white'
                  : 'bg-transparent text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
              "
              @click="viewMode = 'canvas2d'"
            >
              📐 科研 2D 矢量图
            </button>
          </div>

          <NSelect
            :value="store.campus"
            :options="campusOptions"
            size="small"
            class="w-40"
            @update:value="(val: CampusKey) => store.setCampus(val)"
          />

          <NSpace :size="6" :wrap="true" align="center" class="text-xs">
            <NTag size="small" :bordered="false" class="crowdos-mono">
              🚶{{ nodeBreakdown.human }} · 🚁{{ nodeBreakdown.uav }} · 🚗{{ nodeBreakdown.vehicle }}
            </NTag>
            <NTag size="small" type="info" :bordered="false" class="crowdos-mono">
              连线 {{ store.assignments.length }}
            </NTag>
          </NSpace>
        </div>

        <div class="flex flex-wrap items-center gap-3 text-xs">
          <NCheckbox v-model:checked="layers.radius">覆盖圈</NCheckbox>
          <NCheckbox v-model:checked="layers.edges">派单连线</NCheckbox>
          <NCheckbox v-model:checked="layers.trajectories">轨迹线</NCheckbox>
          <NCheckbox v-model:checked="layers.geoDp">Geo-DP 扰动对比</NCheckbox>
          <template v-if="viewMode === 'canvas2d'">
            <NCheckbox v-model:checked="layers.dag">DAG 依赖</NCheckbox>
            <NCheckbox v-model:checked="layers.sensingRange">感知圈</NCheckbox>
          </template>
        </div>
      </div>

      <!-- Geo-DP Location Privacy Control Bar -->
      <div
        class="p-2.5 rounded-xl border border-violet-200/80 dark:border-violet-800/50 bg-violet-50/50 dark:bg-violet-950/20 flex flex-wrap items-center justify-between gap-3"
      >
        <div class="flex flex-wrap items-center gap-3">
          <NSwitch v-model:value="privacyForm.enabled" size="small">
            <template #checked>🛡 Geo-DP 开启</template>
            <template #unchecked>🛡 Geo-DP 关闭</template>
          </NSwitch>

          <div class="flex items-center gap-2 min-w-[230px]">
            <span class="text-xs font-semibold text-violet-700 dark:text-violet-300 crowdos-mono shrink-0">
              ε = {{ privacyForm.epsilon.toFixed(2) }}
            </span>
            <NSlider
              v-model:value="privacyForm.epsilon"
              :min="0.1"
              :max="5.0"
              :step="0.05"
              class="w-32 sm:w-36"
            />
            <NInputNumber
              v-model:value="privacyForm.epsilon"
              size="tiny"
              :min="0.1"
              :max="5.0"
              :step="0.05"
              :show-button="false"
              class="w-16 crowdos-mono"
            />
          </div>

          <NTag size="small" type="warning" round class="crowdos-mono" title="平面拉普拉斯机制理论平均扰动距离 E[r] = 2 / ε">
            E[r] = 2/ε = {{ expectedPerturbation.toFixed(2) }}
          </NTag>

          <NTag
            v-if="store.privacyConfig?.enabled"
            size="small"
            type="info"
            round
            class="crowdos-mono"
            title="当前所有在线节点实测平均位置扰动距离"
          >
            实测 Δd̄ = {{ store.privacyConfig.meanPerturbationDistance.toFixed(2) }}
          </NTag>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <NSelect
            v-model:value="privacyViewMode"
            :options="privacyViewOptions"
            size="tiny"
            class="w-36"
          />
          <NButton
            size="tiny"
            type="primary"
            :loading="savingPrivacy"
            @click="handleSavePrivacy"
          >
            💾 保存 Geo-DP 配置
          </NButton>
          <NButton
            size="tiny"
            type="info"
            secondary
            :loading="runningTradeoff"
            @click="handleRunPrivacyTradeoff"
          >
            📈 运行隐私-效用权衡曲线
          </NButton>
        </div>
      </div>

      <!-- Spatial Stage: CampusMap OR Interactive 2D Vector Research Canvas -->
      <CampusMap
        v-if="viewMode === 'map'"
        :campus="store.campus"
        :tasks="mapTasks"
        :participants="mapParticipants"
        :assignments="store.assignments"
        :trajectories="store.trajectories"
        :show-edges="layers.edges"
        :show-trajectories="layers.trajectories"
        :interactive-pick="false"
        height="390px"
        @select-task="(id) => emit('select-task', id)"
        @select-participant="(id) => emit('select-participant', id)"
      />

      <div
        v-else
        class="relative rounded-xl border border-slate-200 dark:border-slate-700/80 bg-slate-950 overflow-hidden"
      >
        <svg
          :viewBox="`0 0 ${SVG_W} ${SVG_H}`"
          class="w-full h-[390px] block select-none"
          role="img"
          aria-label="CrowdOS 2D 科研空间坐标视图"
        >
          <defs>
            <marker id="dagArrow" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto">
              <polygon points="0 0, 7 3.5, 0 7" fill="#f472b6" />
            </marker>
          </defs>

          <!-- Background Coordinate Grid -->
          <rect x="0" y="0" :width="SVG_W" :height="SVG_H" fill="#0b1222" />
          <g stroke="rgba(148,163,184,0.12)" stroke-width="1">
            <line
              v-for="tick in [0, 20, 40, 60, 80, 100]"
              :key="`vx-${tick}`"
              :x1="sx(tick)"
              :y1="SVG_PAD"
              :x2="sx(tick)"
              :y2="SVG_H - SVG_PAD"
            />
            <line
              v-for="tick in [0, 20, 40, 60, 80, 100]"
              :key="`hy-${tick}`"
              :x1="SVG_PAD"
              :y1="sy(tick)"
              :x2="SVG_W - SVG_PAD"
              :y2="sy(tick)"
            />
          </g>
          <g fill="#64748b" font-size="10" class="crowdos-mono">
            <text
              v-for="tick in [0, 25, 50, 75, 100]"
              :key="`lx-${tick}`"
              :x="sx(tick)"
              :y="SVG_H - 12"
              text-anchor="middle"
            >
              {{ tick }}
            </text>
            <text
              v-for="tick in [0, 25, 50, 75, 100]"
              :key="`ly-${tick}`"
              :x="SVG_PAD - 8"
              :y="sy(tick) + 3"
              text-anchor="end"
            >
              {{ tick }}
            </text>
          </g>

          <!-- NWPU Landmarks -->
          <g opacity="0.65">
            <g v-for="lm in NWPU_LANDMARKS" :key="lm.name">
              <circle :cx="sx(lm.x)" :cy="sy(lm.y)" r="2.5" fill="#94a3b8" />
              <text :x="sx(lm.x) + 5" :y="sy(lm.y) + 3" fill="#94a3b8" font-size="9.5">
                {{ lm.name }}
              </text>
            </g>
          </g>

          <!-- Trajectories -->
          <g v-if="layers.trajectories">
            <polyline
              v-for="(traj, idx) in store.trajectories"
              :key="traj.participantId"
              :points="traj.points.map((pt) => `${sx(pt.x).toFixed(1)},${sy(pt.y).toFixed(1)}`).join(' ')"
              fill="none"
              :stroke="['#38bdf8', '#34d399', '#fbbf24', '#a78bfa', '#fb7185'][idx % 5]"
              stroke-width="1.8"
              stroke-dasharray="4 3"
              opacity="0.72"
            />
          </g>

          <!-- DAG Task Dependencies -->
          <g v-if="layers.dag">
            <template v-for="task in store.tasks" :key="`dag-${task.id}`">
              <line
                v-for="depId in task.dependencyTaskIds"
                :key="`dag-${depId}-${task.id}`"
                v-show="taskMap.has(depId)"
                :x1="sx(taskMap.get(depId)?.x ?? 0)"
                :y1="sy(taskMap.get(depId)?.y ?? 0)"
                :x2="sx(task.x)"
                :y2="sy(task.y)"
                stroke="#f472b6"
                stroke-width="1.3"
                stroke-dasharray="3 3"
                opacity="0.75"
                marker-end="url(#dagArrow)"
              />
            </template>
          </g>

          <!-- Dispatch Assignment Edges -->
          <g v-if="layers.edges">
            <template v-for="edge in store.assignments" :key="`${edge.taskId}-${edge.participantId}`">
              <line
                v-if="taskMap.has(edge.taskId) && participantMap.has(edge.participantId)"
                :x1="sx(participantMap.get(edge.participantId)!.x)"
                :y1="sy(participantMap.get(edge.participantId)!.y)"
                :x2="sx(taskMap.get(edge.taskId)!.x)"
                :y2="sy(taskMap.get(edge.taskId)!.y)"
                stroke="#38bdf8"
                stroke-width="1.6"
                stroke-dasharray="5 4"
                opacity="0.7"
              />
            </template>
          </g>

          <!-- Tasks -->
          <g>
            <g
              v-for="task in store.tasks"
              :key="task.id"
              class="cursor-pointer"
              @click="emit('select-task', task.id)"
            >
              <circle
                v-if="layers.radius"
                :cx="sx(task.x)"
                :cy="sy(task.y)"
                :r="Math.max(8, sr(task.radius || 15))"
                :fill="taskColor(task.status)"
                fill-opacity="0.08"
                :stroke="taskColor(task.status)"
                stroke-width="1"
                stroke-dasharray="4 3"
              />
              <circle
                :cx="sx(task.x)"
                :cy="sy(task.y)"
                :r="props.selectedTaskId === task.id ? 8.5 : 6.5"
                :fill="taskColor(task.status)"
                :stroke="props.selectedTaskId === task.id ? '#fde047' : '#ffffff'"
                :stroke-width="props.selectedTaskId === task.id ? 2.5 : 1.5"
              />
              <title>
                {{ task.title }} ({{ task.id }}) · {{ task.status }} · 提交 {{ task.submissionCount }}/{{ task.minSubmissions }}
              </title>
            </g>
          </g>

          <!-- Participants + Sensing Radius + Geo-DP Perturbation Vectors -->
          <g>
            <g
              v-for="worker in store.participants"
              :key="worker.id"
              class="cursor-pointer"
              @click="emit('select-participant', worker.id)"
            >
              <circle
                v-if="layers.sensingRange"
                :cx="sx(worker.x)"
                :cy="sy(worker.y)"
                :r="Math.max(6, sr(worker.sensingRadius || 12))"
                :stroke="NODE_TYPE_LABELS[worker.nodeType]?.color ?? '#34d399'"
                fill="none"
                stroke-width="1"
                stroke-dasharray="2 3"
                opacity="0.45"
              />
              <!-- Geo-DP vector -->
              <template
                v-if="
                  layers.geoDp &&
                  privacyViewMode !== 'true' &&
                  worker.perturbedX != null &&
                  worker.perturbedY != null
                "
              >
                <line
                  v-if="privacyViewMode === 'both'"
                  :x1="sx(worker.x)"
                  :y1="sy(worker.y)"
                  :x2="sx(worker.perturbedX)"
                  :y2="sy(worker.perturbedY)"
                  stroke="#a78bfa"
                  stroke-width="1.5"
                  stroke-dasharray="3 2"
                />
                <circle
                  :cx="sx(worker.perturbedX)"
                  :cy="sy(worker.perturbedY)"
                  r="4.5"
                  fill="#c4b5fd"
                  fill-opacity="0.7"
                  stroke="#8b5cf6"
                  stroke-width="1.4"
                />
              </template>

              <!-- True node marker -->
              <template v-if="privacyViewMode !== 'perturbed' || worker.perturbedX == null">
                <circle
                  :cx="sx(worker.x)"
                  :cy="sy(worker.y)"
                  :r="worker.kind === 'HUMAN' ? 6.5 : 5.2"
                  :fill="worker.malicious ? '#f43f5e' : (NODE_TYPE_LABELS[worker.nodeType]?.color ?? '#34d399')"
                  :stroke="worker.kind === 'HUMAN' ? '#fef08a' : '#0f172a'"
                  stroke-width="1.8"
                />
                <!-- Mini battery bar -->
                <rect
                  :x="sx(worker.x) - 8"
                  :y="sy(worker.y) + 8"
                  width="16"
                  height="2.6"
                  rx="1"
                  fill="rgba(15,23,42,0.8)"
                />
                <rect
                  :x="sx(worker.x) - 8"
                  :y="sy(worker.y) + 8"
                  :width="Math.max(1, (Math.min(100, Math.max(0, worker.batteryLevel)) / 100) * 16)"
                  height="2.6"
                  rx="1"
                  :fill="worker.batteryLevel < 30 ? '#f43f5e' : worker.batteryLevel < 60 ? '#f59e0b' : '#10b981'"
                />
              </template>
              <title>
                {{ worker.name }} ({{ worker.nodeType }}) · 电量 {{ Math.round(worker.batteryLevel) }}% · 位置 ({{ worker.x.toFixed(1) }}, {{ worker.y.toFixed(1) }})
              </title>
            </g>
          </g>
        </svg>
      </div>

      <!-- Compact Spatial Legend -->
      <div class="flex flex-wrap items-center gap-x-4 gap-y-1 text-[11px] text-slate-500 dark:text-slate-400">
        <span class="inline-flex items-center gap-1"><i class="w-2.5 h-2.5 rounded-full bg-blue-500 inline-block" />待派单任务</span>
        <span class="inline-flex items-center gap-1"><i class="w-2.5 h-2.5 rounded-full bg-amber-500 inline-block" />采集中</span>
        <span class="inline-flex items-center gap-1"><i class="w-2.5 h-2.5 rounded-full bg-emerald-500 inline-block" />已完成</span>
        <span class="inline-flex items-center gap-1"><i class="w-2.5 h-2.5 rounded-full bg-emerald-400 inline-block" />行人 HUMAN</span>
        <span class="inline-flex items-center gap-1"><i class="w-2.5 h-2.5 rounded-full bg-cyan-400 inline-block" />无人机 UAV</span>
        <span class="inline-flex items-center gap-1"><i class="w-2.5 h-2.5 rounded-full bg-amber-400 inline-block" />车载 VEHICLE</span>
        <span class="inline-flex items-center gap-1"><i class="w-2.5 h-2.5 rounded-full bg-rose-500 inline-block" />恶意节点</span>
        <span class="inline-flex items-center gap-1"><i class="w-3 h-0.5 bg-violet-400 inline-block" />Geo-DP 偏移向量</span>
      </div>

      <!-- Inline TRO Truth Discovery Preview Panel -->
      <div
        v-if="props.troPreview"
        class="p-3 rounded-xl border border-emerald-200 dark:border-emerald-800/60 bg-emerald-50/60 dark:bg-emerald-950/25 space-y-2"
      >
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex flex-wrap items-center gap-2">
            <strong class="text-xs text-emerald-800 dark:text-emerald-200">
              🔬 TRO 真值发现试算结果 · {{ selectedTaskObj?.title || props.troPreview.taskId }}
            </strong>
            <NTag size="tiny" type="info">{{ props.troPreview.method }}</NTag>
            <NTag v-if="props.troPreview.previewOnly" size="tiny" type="warning">
              仅试算预览 · 未结单发奖
            </NTag>
          </div>
          <NButton size="tiny" quaternary @click="emit('clear-tro-preview')">✕ 收起</NButton>
        </div>

        <div class="grid grid-cols-2 sm:grid-cols-4 gap-2 text-xs">
          <div class="p-2 rounded-lg bg-white/80 dark:bg-slate-900/60 border border-slate-200/70 dark:border-slate-800">
            <div class="text-[11px] text-slate-500">聚合真值</div>
            <div class="font-bold crowdos-mono text-emerald-600 dark:text-emerald-400">
              {{
                props.troPreview.qualityReport.aggregatedNumericTruth != null
                  ? props.troPreview.qualityReport.aggregatedNumericTruth.toFixed(3)
                  : props.troPreview.qualityReport.aggregatedCategoryTruth ?? 'N/A'
              }}
            </div>
          </div>
          <div class="p-2 rounded-lg bg-white/80 dark:bg-slate-900/60 border border-slate-200/70 dark:border-slate-800">
            <div class="text-[11px] text-slate-500">基准真值 / 误差</div>
            <div class="font-bold crowdos-mono">
              <template
                v-if="
                  selectedTaskObj?.trueValue != null &&
                  props.troPreview.qualityReport.aggregatedNumericTruth != null
                "
              >
                {{ selectedTaskObj.trueValue.toFixed(2) }} (|Δ|={{
                  Math.abs(
                    props.troPreview.qualityReport.aggregatedNumericTruth - selectedTaskObj.trueValue
                  ).toFixed(2)
                }})
              </template>
              <template v-else>—</template>
            </div>
          </div>
          <div class="p-2 rounded-lg bg-white/80 dark:bg-slate-900/60 border border-slate-200/70 dark:border-slate-800">
            <div class="text-[11px] text-slate-500">置信度 / 样本量</div>
            <div class="font-bold crowdos-mono">
              {{ (props.troPreview.qualityReport.confidence * 100).toFixed(1) }}% ·
              {{ props.troPreview.qualityReport.submissionCount }} 份
            </div>
          </div>
          <div class="p-2 rounded-lg bg-white/80 dark:bg-slate-900/60 border border-slate-200/70 dark:border-slate-800">
            <div class="text-[11px] text-slate-500">检出异常/造假节点</div>
            <div
              class="font-bold crowdos-mono"
              :class="
                props.troPreview.qualityReport.anomalyParticipantIds.length > 0
                  ? 'text-rose-500'
                  : 'text-emerald-500'
              "
            >
              {{
                props.troPreview.qualityReport.anomalyParticipantIds.length > 0
                  ? props.troPreview.qualityReport.anomalyParticipantIds.join(', ')
                  : '0 (无异常)'
              }}
            </div>
          </div>
        </div>
      </div>

      <!-- Inline Geo-DP Privacy-Utility Tradeoff Curve Card -->
      <div
        v-if="tradeoffResult"
        class="p-3.5 rounded-xl border border-violet-200 dark:border-violet-800/60 bg-slate-50/80 dark:bg-slate-900/60 space-y-3"
      >
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <div class="text-xs font-bold text-slate-800 dark:text-slate-100">
              📈 Geo-DP 隐私-效用权衡曲线 · {{ tradeoffResult.algorithm }} ({{ tradeoffResult.preset }}, {{ tradeoffResult.seedsPerPoint }} 种子/点)
            </div>
            <div class="text-[11px] text-slate-500">
              横轴隐私预算 ε（越大隐私越弱、扰动越小）· 左轴完成率 (%) · 右轴平均偏移 Δd̄ 与路程增幅 (%)
            </div>
          </div>
          <NSpace :size="6" :wrap="true">
            <div class="inline-flex rounded-md border border-slate-200 dark:border-slate-700 overflow-hidden">
              <button
                type="button"
                class="px-2 py-0.5 text-[11px]"
                :class="tradeoffChartView === 'interactive' ? 'bg-violet-600 text-white' : 'text-slate-500'"
                @click="tradeoffChartView = 'interactive'"
              >
                交互曲线
              </button>
              <button
                type="button"
                class="px-2 py-0.5 text-[11px]"
                :class="tradeoffChartView === 'pubsvg' ? 'bg-violet-600 text-white' : 'text-slate-500'"
                @click="tradeoffChartView = 'pubsvg'"
              >
                出版级原图
              </button>
            </div>
            <NButton size="tiny" secondary @click="handleDownloadTradeoffSvg">🖼 下载 SVG</NButton>
            <NButton size="tiny" type="primary" secondary @click="handleAnalyzeTradeoff">
              📝 AI 论文结论
            </NButton>
            <NButton size="tiny" quaternary @click="tradeoffResult = null">✕</NButton>
          </NSpace>
        </div>

        <!-- Inline Clean Interactive Dual-Axis SVG Curve -->
        <div
          v-if="tradeoffChartView === 'interactive' && tradeoffGeometry"
          class="rounded-lg border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-950 p-2 space-y-1.5"
        >
          <div
            v-if="hoveredTradeoffIdx !== null && tradeoffPoints[hoveredTradeoffIdx]"
            class="flex flex-wrap items-center gap-3 px-2 py-1 rounded-md bg-violet-500/10 text-[11px] crowdos-mono text-slate-700 dark:text-slate-200"
          >
            <strong>ε = {{ tradeoffPoints[hoveredTradeoffIdx].epsilon.toFixed(2) }}</strong>
            <span class="text-emerald-600 dark:text-emerald-400">
              完成率 {{ (tradeoffPoints[hoveredTradeoffIdx].completionRate * 100).toFixed(1) }}%
            </span>
            <span class="text-violet-600 dark:text-violet-300">
              Δd̄ = {{ tradeoffPoints[hoveredTradeoffIdx].meanPerturbationDistance.toFixed(2) }}
            </span>
            <span class="text-amber-600 dark:text-amber-300">
              路程增幅 {{ (tradeoffPoints[hoveredTradeoffIdx].travelOverheadRatio * 100).toFixed(1) }}%
            </span>
          </div>
          <svg
            :viewBox="`0 0 ${TD_W} ${TD_H}`"
            class="w-full h-auto block"
            role="img"
            aria-label="Geo-DP 隐私-效用权衡曲线"
          >
            <!-- Gridlines -->
            <g stroke="rgba(148,163,184,0.22)" stroke-width="1">
              <line
                v-for="f in [0, 0.25, 0.5, 0.75, 1]"
                :key="f"
                :x1="TD_PAD_L"
                :y1="TD_PAD_T + (1 - f) * tradeoffGeometry.plotH"
                :x2="TD_W - TD_PAD_R"
                :y2="TD_PAD_T + (1 - f) * tradeoffGeometry.plotH"
                stroke-dasharray="3 3"
              />
            </g>

            <!-- Left Y Axis (Completion Rate %) -->
            <g fill="#009E73" font-size="10" class="crowdos-mono">
              <text
                v-for="f in [0, 0.5, 1]"
                :key="`yl-${f}`"
                :x="TD_PAD_L - 8"
                :y="TD_PAD_T + (1 - f) * tradeoffGeometry.plotH + 3"
                text-anchor="end"
              >
                {{ (f * 100).toFixed(0) }}%
              </text>
            </g>

            <!-- Right Y Axis (Perturbation / Overhead) -->
            <g fill="#CC79A7" font-size="10" class="crowdos-mono">
              <text
                v-for="f in [0, 0.5, 1]"
                :key="`yr-${f}`"
                :x="TD_W - TD_PAD_R + 8"
                :y="TD_PAD_T + (1 - f) * tradeoffGeometry.plotH + 3"
                text-anchor="start"
              >
                {{ (f * tradeoffGeometry.rightMax).toFixed(1) }}
              </text>
            </g>

            <!-- Curves -->
            <path :d="tradeoffGeometry.completionPath" fill="none" stroke="#009E73" stroke-width="2.4" />
            <path :d="tradeoffGeometry.perturbPath" fill="none" stroke="#CC79A7" stroke-width="2.2" stroke-dasharray="5 3" />
            <path :d="tradeoffGeometry.overheadPath" fill="none" stroke="#E69F00" stroke-width="2" />

            <!-- Data Nodes & X Labels -->
            <g v-for="(n, idx) in tradeoffGeometry.nodes" :key="n.point.epsilon">
              <line
                v-if="hoveredTradeoffIdx === idx"
                :x1="n.x"
                :y1="TD_PAD_T"
                :x2="n.x"
                :y2="TD_H - TD_PAD_B"
                stroke="rgba(56,189,248,0.45)"
                stroke-width="1.2"
              />
              <circle
                :cx="n.x"
                :cy="n.yComp"
                r="4"
                fill="#009E73"
                stroke="#fff"
                stroke-width="1.2"
                class="cursor-pointer"
                @mouseenter="hoveredTradeoffIdx = idx"
                @mouseleave="hoveredTradeoffIdx = null"
              />
              <circle
                :cx="n.x"
                :cy="n.yPert"
                r="3.8"
                fill="#CC79A7"
                stroke="#fff"
                stroke-width="1.2"
                class="cursor-pointer"
                @mouseenter="hoveredTradeoffIdx = idx"
                @mouseleave="hoveredTradeoffIdx = null"
              />
              <circle
                :cx="n.x"
                :cy="n.yOver"
                r="3.5"
                fill="#E69F00"
                stroke="#fff"
                stroke-width="1.2"
                class="cursor-pointer"
                @mouseenter="hoveredTradeoffIdx = idx"
                @mouseleave="hoveredTradeoffIdx = null"
              />
              <text
                :x="n.x"
                :y="TD_H - TD_PAD_B + 16"
                text-anchor="middle"
                font-size="10.5"
                fill="currentColor"
                class="crowdos-mono text-slate-500"
              >
                ε={{ n.point.epsilon }}
              </text>
            </g>

            <!-- Legend -->
            <g font-size="10.5">
              <rect :x="TD_PAD_L" y="6" width="12" height="3" fill="#009E73" />
              <text :x="TD_PAD_L + 16" y="11" fill="#009E73">完成率 (%)</text>
              <rect :x="TD_PAD_L + 110" y="6" width="12" height="3" fill="#CC79A7" />
              <text :x="TD_PAD_L + 126" y="11" fill="#CC79A7">实测平均扰动 Δd̄</text>
              <rect :x="TD_PAD_L + 250" y="6" width="12" height="3" fill="#E69F00" />
              <text :x="TD_PAD_L + 266" y="11" fill="#E69F00">路程开销增幅 (%)</text>
            </g>
          </svg>
        </div>

        <div
          v-else-if="tradeoffResult.svg"
          class="crowdos-svg-stage bg-white rounded-lg p-2 border border-slate-200"
          v-html="sanitizeSvg(tradeoffResult.svg)"
        />

        <!-- Compact Data Table -->
        <div class="overflow-x-auto">
          <table class="w-full text-xs text-left border-collapse">
            <thead>
              <tr class="border-b border-slate-200 dark:border-slate-700 text-slate-500">
                <th class="py-1.5 px-2">ε</th>
                <th class="py-1.5 px-2">理论 E[r]</th>
                <th class="py-1.5 px-2">实测平均偏移</th>
                <th class="py-1.5 px-2">完成率</th>
                <th class="py-1.5 px-2">总路程</th>
                <th class="py-1.5 px-2">路程增幅</th>
              </tr>
            </thead>
            <tbody class="crowdos-mono">
              <tr
                v-for="(pt, idx) in tradeoffPoints"
                :key="pt.epsilon"
                class="border-b border-slate-100 dark:border-slate-800/70"
                :class="{ 'bg-violet-500/10': hoveredTradeoffIdx === idx }"
              >
                <td class="py-1.5 px-2 font-semibold">{{ pt.epsilon.toFixed(2) }}</td>
                <td class="py-1.5 px-2">{{ pt.theoreticalMeanPerturbation.toFixed(2) }}</td>
                <td class="py-1.5 px-2 text-violet-500 font-medium">
                  {{ pt.meanPerturbationDistance.toFixed(2) }}
                </td>
                <td class="py-1.5 px-2 text-emerald-500 font-semibold">
                  {{ (pt.completionRate * 100).toFixed(1) }}%
                </td>
                <td class="py-1.5 px-2">{{ pt.totalTravelDistance.toFixed(2) }}</td>
                <td class="py-1.5 px-2">
                  {{ pt.travelOverheadRatio >= 0 ? '+' : '' }}{{ (pt.travelOverheadRatio * 100).toFixed(1) }}%
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </NCard>
</template>
