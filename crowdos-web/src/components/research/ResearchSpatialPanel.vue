<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCheckbox,
  NInputNumber,
  NSelect,
  NSlider,
  NSwitch,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  Compass,
  Download,
  Map as MapIcon,
  Microscope,
  Save,
  Shield,
  Sparkles,
  TrendingUp,
  X
} from 'lucide-vue-next'
import CampusMap from '@/components/CampusMap.vue'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import {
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
  RESEARCH_NODE_META,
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

const viewModeOptions: SegmentedOption[] = [
  { value: 'map', label: '西工大实景地图', icon: MapIcon },
  { value: 'canvas2d', label: '科研 2D 矢量图', icon: Compass }
]

const tradeoffViewOptions: SegmentedOption[] = [
  { value: 'interactive', label: '交互曲线' },
  { value: 'pubsvg', label: '出版级原图' }
]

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
  if (status === 'IN_PROGRESS') return '#d97706'
  if (status === 'CLOSED') return '#64748b'
  return '#2563eb'
}

function nodeColor(nodeType: LiveParticipantView['nodeType'], malicious: boolean): string {
  if (malicious) return '#e11d48'
  return RESEARCH_NODE_META[nodeType]?.color ?? '#10b981'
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
  <section class="crowdos-surface-card p-5 space-y-4">
    <!-- Top Spatial Toolbar: View Switch + Campus + Node Telemetry + Layer Toggles -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex flex-wrap items-center gap-2.5">
        <GlidingSegmented
          :model-value="viewMode"
          :options="viewModeOptions"
          size="sm"
          aria-label="空间视图模式切换"
          @update:model-value="(val) => (viewMode = val as 'map' | 'canvas2d')"
        />

        <NSelect
          :value="store.campus"
          :options="campusOptions"
          size="small"
          class="w-40"
          @update:value="(val: CampusKey) => store.setCampus(val)"
        />

        <div
          class="inline-flex items-center gap-3 px-2.5 py-1 rounded-lg text-xs crowdos-mono bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]"
        >
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2 h-2 rounded-full bg-emerald-500 inline-block" />
            <span>HUMAN <strong class="text-[var(--crowdos-text)]">{{ nodeBreakdown.human }}</strong></span>
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2 h-2 rounded-full bg-blue-600 inline-block" />
            <span>UAV <strong class="text-[var(--crowdos-text)]">{{ nodeBreakdown.uav }}</strong></span>
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2 h-2 rounded-full bg-amber-500 inline-block" />
            <span>VEHICLE <strong class="text-[var(--crowdos-text)]">{{ nodeBreakdown.vehicle }}</strong></span>
          </span>
          <span class="w-px h-3 bg-[var(--crowdos-border)]" />
          <span>连线 <strong class="text-[var(--crowdos-text)]">{{ store.assignments.length }}</strong></span>
        </div>
      </div>

      <div class="flex flex-wrap items-center gap-x-3.5 gap-y-1.5 text-xs">
        <NCheckbox v-model:checked="layers.radius">覆盖圈</NCheckbox>
        <NCheckbox v-model:checked="layers.edges">派单连线</NCheckbox>
        <NCheckbox v-model:checked="layers.trajectories">轨迹线</NCheckbox>
        <NCheckbox v-model:checked="layers.geoDp">Geo-DP 扰动</NCheckbox>
        <template v-if="viewMode === 'canvas2d'">
          <NCheckbox v-model:checked="layers.dag">DAG 依赖</NCheckbox>
          <NCheckbox v-model:checked="layers.sensingRange">感知圈</NCheckbox>
        </template>
      </div>
    </div>

    <!-- Single-Row Frosted/Subtle Geo-DP Epsilon Control Strip -->
    <div
      class="px-3.5 py-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/75 flex flex-wrap items-center justify-between gap-3"
    >
      <div class="flex flex-wrap items-center gap-3">
        <div class="inline-flex items-center gap-2">
          <Shield class="w-4 h-4 text-cyan-600 dark:text-cyan-400 shrink-0" :stroke-width="1.85" />
          <span class="text-xs font-semibold text-[var(--crowdos-text)]">Geo-DP</span>
          <NSwitch v-model:value="privacyForm.enabled" size="small" />
        </div>

        <span class="hidden sm:inline-block w-px h-4 bg-[var(--crowdos-border)]" />

        <div class="flex items-center gap-2.5">
          <span class="text-xs font-semibold crowdos-mono text-[var(--crowdos-text)] shrink-0">
            ε = {{ privacyForm.epsilon.toFixed(2) }}
          </span>
          <NSlider
            v-model:value="privacyForm.epsilon"
            :min="0.1"
            :max="5.0"
            :step="0.05"
            class="w-28 sm:w-36"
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

        <div class="flex flex-wrap items-center gap-2 text-[11px] crowdos-mono">
          <span
            class="px-2 py-0.5 rounded-md bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]"
            title="平面拉普拉斯机制理论平均扰动距离 E[r] = 2 / ε"
          >
            E[r]=2/ε = <strong class="text-[var(--crowdos-text)]">{{ expectedPerturbation.toFixed(2) }}</strong>
          </span>
          <span
            v-if="store.privacyConfig?.enabled"
            class="px-2 py-0.5 rounded-md bg-cyan-500/10 border border-cyan-500/30 text-cyan-700 dark:text-cyan-300"
            title="当前所有在线节点实测平均位置扰动距离"
          >
            实测 Δd̄ = <strong>{{ store.privacyConfig.meanPerturbationDistance.toFixed(2) }}</strong>
          </span>
        </div>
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
          secondary
          :loading="savingPrivacy"
          @click="handleSavePrivacy"
        >
          <template #icon>
            <Save class="w-3 h-3" :stroke-width="1.85" />
          </template>
          保存 Geo-DP 配置
        </NButton>
        <NButton
          size="tiny"
          secondary
          :loading="runningTradeoff"
          @click="handleRunPrivacyTradeoff"
        >
          <template #icon>
            <TrendingUp class="w-3 h-3" :stroke-width="1.85" />
          </template>
          隐私-效用权衡曲线
        </NButton>
      </div>
    </div>

    <!-- Spatial Stage: Kepler.gl CampusMap OR Crisp 2D Research Vector Canvas -->
    <CampusMap
      v-if="viewMode === 'map'"
      :campus="store.campus"
      :tasks="store.tasks"
      :participants="mapParticipants"
      :assignments="store.assignments"
      :trajectories="store.trajectories"
      :show-coverage="layers.radius"
      :show-edges="layers.edges"
      :show-trajectories="layers.trajectories"
      :interactive-pick="false"
      height="400px"
      @select-task="(id) => emit('select-task', id)"
      @select-participant="(id) => emit('select-participant', id)"
    />

    <div
      v-else
      class="relative rounded-2xl border border-[var(--crowdos-border)] bg-[#0d1117] overflow-hidden"
    >
      <svg
        :viewBox="`0 0 ${SVG_W} ${SVG_H}`"
        class="w-full h-[400px] block select-none"
        role="img"
        aria-label="CrowdOS 2D 科研空间坐标视图"
      >
        <defs>
          <marker id="dagArrow" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto">
            <polygon points="0 0, 7 3.5, 0 7" fill="#ec4899" />
          </marker>
        </defs>

        <!-- Scientific Dark Slate Coordinate Grid -->
        <rect x="0" y="0" :width="SVG_W" :height="SVG_H" fill="#0d1117" />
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
            <circle :cx="sx(lm.x)" :cy="sy(lm.y)" r="2.2" fill="#94a3b8" />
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
            :stroke="['#38bdf8', '#10b981', '#f59e0b', '#6366f1', '#ec4899'][idx % 5]"
            stroke-width="1.6"
            stroke-dasharray="4 3"
            opacity="0.7"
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
              stroke="#ec4899"
              stroke-width="1.3"
              stroke-dasharray="3 3"
              opacity="0.72"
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
              stroke="#3b82f6"
              stroke-width="1.5"
              stroke-dasharray="5 4"
              opacity="0.68"
            />
          </template>
        </g>

        <!-- Tasks (Ultra-airy Kepler.gl coverage circles) -->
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
              fill-opacity="0.06"
              :stroke="taskColor(task.status)"
              stroke-opacity="0.45"
              stroke-width="1.2"
              stroke-dasharray="4 4"
            />
            <circle
              :cx="sx(task.x)"
              :cy="sy(task.y)"
              :r="props.selectedTaskId === task.id ? 8 : 6"
              :fill="taskColor(task.status)"
              :stroke="props.selectedTaskId === task.id ? '#fde047' : '#ffffff'"
              :stroke-width="props.selectedTaskId === task.id ? 2.4 : 1.6"
            />
            <title>
              {{ task.title }} ({{ task.id }}) · {{ task.status }} · 提交 {{ task.submissionCount }}/{{ task.minSubmissions }}
            </title>
          </g>
        </g>

        <!-- Participants + Sensing Radius + Crisp Cyan Geo-DP Vectors -->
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
              :stroke="nodeColor(worker.nodeType, worker.malicious)"
              fill="none"
              stroke-width="1"
              stroke-dasharray="2 3"
              opacity="0.4"
            />
            <!-- Geo-DP vector (crisp cyan) -->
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
                stroke="#06b6d4"
                stroke-width="1.5"
                stroke-dasharray="4 3"
                opacity="0.85"
              />
              <circle
                :cx="sx(worker.perturbedX)"
                :cy="sy(worker.perturbedY)"
                r="4"
                fill="#ecfeff"
                fill-opacity="0.9"
                stroke="#06b6d4"
                stroke-width="1.5"
              />
            </template>

            <!-- True node marker -->
            <template v-if="privacyViewMode !== 'perturbed' || worker.perturbedX == null">
              <circle
                :cx="sx(worker.x)"
                :cy="sy(worker.y)"
                :r="worker.kind === 'HUMAN' ? 6.2 : 5.2"
                :fill="nodeColor(worker.nodeType, worker.malicious)"
                stroke="#ffffff"
                stroke-width="1.7"
              />
              <!-- Mini battery bar -->
              <rect
                :x="sx(worker.x) - 8"
                :y="sy(worker.y) + 8"
                width="16"
                height="2.4"
                rx="1"
                fill="rgba(15,23,42,0.85)"
              />
              <rect
                :x="sx(worker.x) - 8"
                :y="sy(worker.y) + 8"
                :width="Math.max(1, (Math.min(100, Math.max(0, worker.batteryLevel)) / 100) * 16)"
                height="2.4"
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

    <!-- Clean Minimal Spatial Legend -->
    <div class="flex flex-wrap items-center gap-x-5 gap-y-1.5 text-[11px] text-[var(--crowdos-text-muted)]">
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-blue-600 inline-block" />待派单任务</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-amber-600 inline-block" />采集中</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-emerald-500 inline-block" />已完成</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-emerald-500 ring-2 ring-emerald-500/20 inline-block" />行人 HUMAN</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-blue-600 ring-2 ring-blue-500/20 inline-block" />无人机 UAV</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-amber-500 ring-2 ring-amber-500/20 inline-block" />车载 VEHICLE</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-rose-600 inline-block" />恶意节点</span>
      <span class="inline-flex items-center gap-1.5">
        <i class="w-4 border-t-2 border-dashed border-cyan-500 inline-block" />
        Geo-DP 扰动向量
      </span>
    </div>

    <!-- Inline TRO Truth Discovery Preview Panel -->
    <div
      v-if="props.troPreview"
      class="p-4 rounded-xl border border-emerald-500/35 bg-emerald-500/5 space-y-3"
    >
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex flex-wrap items-center gap-2">
          <Microscope class="w-4 h-4 text-emerald-600 dark:text-emerald-400 shrink-0" :stroke-width="1.8" />
          <strong class="text-xs font-semibold text-[var(--crowdos-text)]">
            TRO 真值发现试算结果 · {{ selectedTaskObj?.title || props.troPreview.taskId }}
          </strong>
          <NTag size="tiny" type="info" :bordered="false">{{ props.troPreview.method }}</NTag>
          <NTag v-if="props.troPreview.previewOnly" size="tiny" type="warning" :bordered="false">
            仅试算预览 · 未结单发奖
          </NTag>
        </div>
        <NButton size="tiny" quaternary @click="emit('clear-tro-preview')">
          <template #icon>
            <X class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          收起
        </NButton>
      </div>

      <div class="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
        <div class="p-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]">
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">聚合真值</div>
          <div class="text-sm font-semibold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-0.5">
            {{
              props.troPreview.qualityReport.aggregatedNumericTruth != null
                ? props.troPreview.qualityReport.aggregatedNumericTruth.toFixed(3)
                : props.troPreview.qualityReport.aggregatedCategoryTruth ?? 'N/A'
            }}
          </div>
        </div>
        <div class="p-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]">
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">基准真值 / 误差</div>
          <div class="text-sm font-semibold crowdos-mono text-[var(--crowdos-text)] mt-0.5">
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
        <div class="p-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]">
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">置信度 / 样本量</div>
          <div class="text-sm font-semibold crowdos-mono text-[var(--crowdos-text)] mt-0.5">
            {{ (props.troPreview.qualityReport.confidence * 100).toFixed(1) }}% ·
            {{ props.troPreview.qualityReport.submissionCount }} 份
          </div>
        </div>
        <div class="p-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]">
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">检出异常/造假节点</div>
          <div
            class="text-sm font-semibold crowdos-mono mt-0.5"
            :class="
              props.troPreview.qualityReport.anomalyParticipantIds.length > 0
                ? 'text-rose-600 dark:text-rose-400'
                : 'text-emerald-600 dark:text-emerald-400'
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
      class="p-4 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 space-y-4"
    >
      <div class="flex flex-wrap items-center justify-between gap-2.5">
        <div class="flex items-start gap-2">
          <TrendingUp class="w-4 h-4 text-[var(--crowdos-accent)] mt-0.5 shrink-0" :stroke-width="1.8" />
          <div>
            <div class="text-xs font-semibold text-[var(--crowdos-text)]">
              Geo-DP 隐私-效用权衡曲线 · {{ tradeoffResult.algorithm }}
              <span class="crowdos-mono font-normal text-[var(--crowdos-text-muted)]">
                ({{ tradeoffResult.preset }}, {{ tradeoffResult.seedsPerPoint }} 种子/点)
              </span>
            </div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] mt-0.5">
              横轴隐私预算 ε（越大隐私越弱、扰动越小）· 左轴完成率 (%) · 右轴平均偏移 Δd̄ 与路程增幅 (%)
            </div>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <GlidingSegmented
            :model-value="tradeoffChartView"
            :options="tradeoffViewOptions"
            size="sm"
            aria-label="权衡曲线视图切换"
            @update:model-value="(val) => (tradeoffChartView = val as 'interactive' | 'pubsvg')"
          />
          <NButton size="tiny" secondary @click="handleDownloadTradeoffSvg">
            <template #icon>
              <Download class="w-3 h-3" :stroke-width="1.8" />
            </template>
            下载 SVG
          </NButton>
          <NButton size="tiny" type="primary" secondary @click="handleAnalyzeTradeoff">
            <template #icon>
              <Sparkles class="w-3 h-3" :stroke-width="1.8" />
            </template>
            AI 解读实验结论
          </NButton>
          <NButton size="tiny" quaternary @click="tradeoffResult = null">
            <template #icon>
              <X class="w-3.5 h-3.5" :stroke-width="1.8" />
            </template>
          </NButton>
        </div>
      </div>

      <!-- Inline Clean Interactive Dual-Axis Okabe-Ito SVG Curve -->
      <div
        v-if="tradeoffChartView === 'interactive' && tradeoffGeometry"
        class="rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] p-3.5 space-y-2"
      >
        <div
          v-if="hoveredTradeoffIdx !== null && tradeoffPoints[hoveredTradeoffIdx]"
          class="flex flex-wrap items-center gap-3 px-2.5 py-1.5 rounded-lg bg-[var(--crowdos-surface-muted)] text-[11px] crowdos-mono text-[var(--crowdos-text)]"
        >
          <strong>ε = {{ tradeoffPoints[hoveredTradeoffIdx].epsilon.toFixed(2) }}</strong>
          <span class="text-emerald-600 dark:text-emerald-400">
            完成率 {{ (tradeoffPoints[hoveredTradeoffIdx].completionRate * 100).toFixed(1) }}%
          </span>
          <span class="text-cyan-600 dark:text-cyan-400">
            Δd̄ = {{ tradeoffPoints[hoveredTradeoffIdx].meanPerturbationDistance.toFixed(2) }}
          </span>
          <span class="text-amber-600 dark:text-amber-400">
            路程增幅 {{ (tradeoffPoints[hoveredTradeoffIdx].travelOverheadRatio * 100).toFixed(1) }}%
          </span>
        </div>
        <svg
          :viewBox="`0 0 ${TD_W} ${TD_H}`"
          class="w-full h-auto block"
          role="img"
          aria-label="Geo-DP 隐私-效用权衡曲线"
        >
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

          <g fill="#0072B2" font-size="10" class="crowdos-mono">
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

          <path :d="tradeoffGeometry.completionPath" fill="none" stroke="#009E73" stroke-width="2.4" />
          <path :d="tradeoffGeometry.perturbPath" fill="none" stroke="#0072B2" stroke-width="2.2" stroke-dasharray="5 3" />
          <path :d="tradeoffGeometry.overheadPath" fill="none" stroke="#E69F00" stroke-width="2" />

          <g v-for="(n, idx) in tradeoffGeometry.nodes" :key="n.point.epsilon">
            <line
              v-if="hoveredTradeoffIdx === idx"
              :x1="n.x"
              :y1="TD_PAD_T"
              :x2="n.x"
              :y2="TD_H - TD_PAD_B"
              stroke="rgba(37,99,235,0.4)"
              stroke-width="1.2"
            />
            <circle
              :cx="n.x"
              :cy="n.yComp"
              r="4"
              fill="#009E73"
              stroke="#fff"
              stroke-width="1.3"
              class="cursor-pointer"
              @mouseenter="hoveredTradeoffIdx = idx"
              @mouseleave="hoveredTradeoffIdx = null"
            />
            <circle
              :cx="n.x"
              :cy="n.yPert"
              r="3.8"
              fill="#0072B2"
              stroke="#fff"
              stroke-width="1.3"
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
              stroke-width="1.3"
              class="cursor-pointer"
              @mouseenter="hoveredTradeoffIdx = idx"
              @mouseleave="hoveredTradeoffIdx = null"
            />
            <text
              :x="n.x"
              :y="TD_H - TD_PAD_B + 16"
              text-anchor="middle"
              font-size="10.5"
              fill="#64748b"
              class="crowdos-mono"
            >
              ε={{ n.point.epsilon }}
            </text>
          </g>

          <g font-size="10.5">
            <rect :x="TD_PAD_L" y="6" width="12" height="3" rx="1.5" fill="#009E73" />
            <text :x="TD_PAD_L + 16" y="11" fill="#009E73">完成率 (%)</text>
            <rect :x="TD_PAD_L + 110" y="6" width="12" height="3" rx="1.5" fill="#0072B2" />
            <text :x="TD_PAD_L + 126" y="11" fill="#0072B2">实测平均扰动 Δd̄</text>
            <rect :x="TD_PAD_L + 250" y="6" width="12" height="3" rx="1.5" fill="#E69F00" />
            <text :x="TD_PAD_L + 266" y="11" fill="#E69F00">路程开销增幅 (%)</text>
          </g>
        </svg>
      </div>

      <div
        v-else-if="tradeoffResult.svg"
        class="crowdos-svg-stage bg-white rounded-xl p-3 border border-[var(--crowdos-border)]"
        v-html="sanitizeSvg(tradeoffResult.svg)"
      />

      <!-- Right-Aligned Tabular Numeric Data Table -->
      <div class="overflow-x-auto rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)]">
        <table class="w-full text-xs border-collapse">
          <thead>
            <tr class="border-b border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]">
              <th class="py-2.5 px-3 text-left font-medium">ε</th>
              <th class="py-2.5 px-3 text-right font-medium">理论 E[r]</th>
              <th class="py-2.5 px-3 text-right font-medium">实测平均偏移</th>
              <th class="py-2.5 px-3 text-right font-medium">完成率</th>
              <th class="py-2.5 px-3 text-right font-medium">总路程</th>
              <th class="py-2.5 px-3 text-right font-medium">路程增幅</th>
            </tr>
          </thead>
          <tbody class="crowdos-mono">
            <tr
              v-for="(pt, idx) in tradeoffPoints"
              :key="pt.epsilon"
              class="border-b border-[var(--crowdos-border)] last:border-b-0 transition-colors"
              :class="{ 'bg-blue-500/5': hoveredTradeoffIdx === idx }"
            >
              <td class="py-2 px-3 text-left font-semibold text-[var(--crowdos-text)]">{{ pt.epsilon.toFixed(2) }}</td>
              <td class="py-2 px-3 text-right text-[var(--crowdos-text-muted)]">{{ pt.theoreticalMeanPerturbation.toFixed(2) }}</td>
              <td class="py-2 px-3 text-right text-cyan-600 dark:text-cyan-400 font-medium">
                {{ pt.meanPerturbationDistance.toFixed(2) }}
              </td>
              <td class="py-2 px-3 text-right text-emerald-600 dark:text-emerald-400 font-semibold">
                {{ (pt.completionRate * 100).toFixed(1) }}%
              </td>
              <td class="py-2 px-3 text-right text-[var(--crowdos-text)]">{{ pt.totalTravelDistance.toFixed(2) }}</td>
              <td class="py-2 px-3 text-right text-[var(--crowdos-text-muted)]">
                {{ pt.travelOverheadRatio >= 0 ? '+' : '' }}{{ (pt.travelOverheadRatio * 100).toFixed(1) }}%
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </section>
</template>
