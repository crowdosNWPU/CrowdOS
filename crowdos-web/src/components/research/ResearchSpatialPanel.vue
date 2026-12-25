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
  Globe,
  LocateFixed,
  Map as MapIcon,
  Microscope,
  Save,
  Shield,
  Sparkles,
  TrendingUp,
  X
} from 'lucide-vue-next'
import CampusMap, {
  type CampusMapRegionBounds,
  type MapViewBoundsSnapshot
} from '@/components/CampusMap.vue'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import {
  NWPU_LANDMARKS,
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
  RESEARCH_REGION_PRESETS,
  sanitizeSvg,
  type PaperAnalysisContext,
  type ResearchRegionPresetKey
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
const { t, isEn } = useI18n()

// Ref to CampusMap instance for reading live Leaflet viewport bounds
const campusMapRef = ref<{
  getCurrentViewBounds: () => MapViewBoundsSnapshot | null
  fitToConfiguredRegion: (animate?: boolean) => void
} | null>(null)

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

// Global Region Selector state
const regionPreset = ref<ResearchRegionPresetKey>('auto')
const fallbackCityKey = ref<Exclude<ResearchRegionPresetKey, 'auto' | 'custom'>>('changan')
const customRegion = reactive({
  centerLat: 34.034,
  centerLng: 108.766,
  spanKm: 2.0
})

const viewModeOptions = computed<SegmentedOption[]>(() => [
  { value: 'map', label: t('实景地理地图', 'Real-World Map'), icon: MapIcon },
  { value: 'canvas2d', label: t('科研 2D 矢量图', '2D Vector Canvas'), icon: Compass }
])

const tradeoffViewOptions = computed<SegmentedOption[]>(() => [
  { value: 'interactive', label: t('交互曲线', 'Interactive') },
  { value: 'pubsvg', label: t('出版级原图', 'Publication SVG') }
])

const regionPresetOptions = computed<SelectOption[]>(() => [
  {
    label: t('自动适配数据集坐标 (全球 WGS84)', 'Auto-Fit Dataset (Global WGS84)'),
    value: 'auto'
  },
  {
    label: isEn.value ? RESEARCH_REGION_PRESETS.changan.labelEn : RESEARCH_REGION_PRESETS.changan.labelZh,
    value: 'changan'
  },
  {
    label: isEn.value ? RESEARCH_REGION_PRESETS.youyi.labelEn : RESEARCH_REGION_PRESETS.youyi.labelZh,
    value: 'youyi'
  },
  {
    label: isEn.value ? RESEARCH_REGION_PRESETS.beijing.labelEn : RESEARCH_REGION_PRESETS.beijing.labelZh,
    value: 'beijing'
  },
  {
    label: isEn.value ? RESEARCH_REGION_PRESETS.nyc.labelEn : RESEARCH_REGION_PRESETS.nyc.labelZh,
    value: 'nyc'
  },
  {
    label: isEn.value ? RESEARCH_REGION_PRESETS.tokyo.labelEn : RESEARCH_REGION_PRESETS.tokyo.labelZh,
    value: 'tokyo'
  },
  {
    label: t('自定义经纬度区域...', 'Custom Lat/Lng Region...'),
    value: 'custom'
  }
])

function buildCustomBounds(): CampusMapRegionBounds {
  const lat = Math.max(-85, Math.min(85, Number(customRegion.centerLat) || 0))
  const lng = Math.max(-180, Math.min(180, Number(customRegion.centerLng) || 0))
  const spanKm = Math.max(0.5, Math.min(50, Number(customRegion.spanKm) || 2))
  const halfLatDeg = spanKm / 2 / 111.32
  const cosLat = Math.max(0.15, Math.cos((lat * Math.PI) / 180))
  const halfLngDeg = spanKm / 2 / (111.32 * cosLat)

  return {
    label: t(
      `自定义 (${lat.toFixed(3)}, ${lng.toFixed(3)}) · ${spanKm.toFixed(1)}km`,
      `Custom (${lat.toFixed(3)}, ${lng.toFixed(3)}) · ${spanKm.toFixed(1)}km`
    ),
    latMin: Math.max(-85, lat - halfLatDeg),
    latMax: Math.min(85, lat + halfLatDeg),
    lngMin: Math.max(-180, lng - halfLngDeg),
    lngMax: Math.min(180, lng + halfLngDeg),
    showNwpuLandmarks: false,
    autoGeo: false
  }
}

const activeRegionBounds = computed<CampusMapRegionBounds>(() => {
  const key = regionPreset.value
  if (key === 'custom') {
    return buildCustomBounds()
  }
  if (key === 'auto') {
    const fb = RESEARCH_REGION_PRESETS[fallbackCityKey.value] ?? RESEARCH_REGION_PRESETS.changan
    return {
      label: isEn.value
        ? `Auto Global WGS84 (${fb.shortEn})`
        : `自动全球 WGS84 (${fb.shortZh})`,
      latMin: fb.latMin,
      latMax: fb.latMax,
      lngMin: fb.lngMin,
      lngMax: fb.lngMax,
      zoom: fb.zoom,
      showNwpuLandmarks: false,
      autoGeo: true
    }
  }
  const preset = RESEARCH_REGION_PRESETS[key]
  return {
    label: isEn.value ? preset.shortEn : preset.shortZh,
    latMin: preset.latMin,
    latMax: preset.latMax,
    lngMin: preset.lngMin,
    lngMax: preset.lngMax,
    zoom: preset.zoom,
    showNwpuLandmarks: preset.showNwpuLandmarks,
    autoGeo: false
  }
})

const showNwpuCanvasLandmarks = computed(
  () => regionPreset.value === 'changan' || regionPreset.value === 'youyi'
)

const dense2dTasks = computed(() => store.tasks.length > 5)

function handleRegionChange(val: ResearchRegionPresetKey): void {
  if (val === 'custom') {
    const snap = campusMapRef.value?.getCurrentViewBounds()
    if (snap) {
      customRegion.centerLat = snap.centerLat
      customRegion.centerLng = snap.centerLng
      customRegion.spanKm = snap.spanKm
    }
  } else if (val !== 'auto') {
    fallbackCityKey.value = val
    if (val === 'changan' || val === 'youyi') {
      store.setCampus(val)
    }
  }
  regionPreset.value = val
}

function handleUseCurrentMapView(): void {
  if (viewMode.value !== 'map') {
    message.info(t('请先切换至「实景地理地图」读取当前视野', 'Switch to Real-World Map to capture current view'))
    return
  }
  const snap = campusMapRef.value?.getCurrentViewBounds()
  if (!snap) {
    message.warning(t('地图尚未就绪，请稍后重试', 'Map is not ready yet'))
    return
  }
  customRegion.centerLat = snap.centerLat
  customRegion.centerLng = snap.centerLng
  customRegion.spanKm = snap.spanKm
  message.success(
    t(
      `已套用当前地图视野：(${snap.centerLat.toFixed(4)}, ${snap.centerLng.toFixed(4)}) · 跨度 ${snap.spanKm.toFixed(1)} km`,
      `Applied current map view: (${snap.centerLat.toFixed(4)}, ${snap.centerLng.toFixed(4)}) · ${snap.spanKm.toFixed(1)} km`
    )
  )
}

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

const privacyViewOptions = computed<SelectOption[]>(() => [
  { label: t('真实 + 扰动对比', 'True + Perturbed'), value: 'both' },
  { label: t('仅扰动位置视图', 'Perturbed Only'), value: 'perturbed' },
  { label: t('仅真实位置视图', 'True Only'), value: 'true' }
])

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
  for (const tk of store.tasks) map.set(tk.id, tk)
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
const SVG_PAD = 34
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
        ? t(
            `Geo-DP 已开启 (ε=${updated.epsilon.toFixed(2)}, 理论 E[r]=${updated.expectedPerturbationDistance.toFixed(2)}, 实测 Δd̄=${updated.meanPerturbationDistance.toFixed(2)})`,
            `Geo-DP enabled (ε=${updated.epsilon.toFixed(2)}, E[r]=${updated.expectedPerturbationDistance.toFixed(2)}, Δd̄=${updated.meanPerturbationDistance.toFixed(2)})`
          )
        : t('Geo-DP 位置隐私扰动已关闭', 'Geo-DP location privacy disabled')
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('保存 Geo-DP 配置失败', 'Failed to save Geo-DP config'))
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
    message.success(t('Geo-DP 隐私-效用权衡曲线计算完成', 'Geo-DP privacy-utility tradeoff computed'))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('运行隐私-效用曲线失败', 'Failed to run privacy tradeoff'))
  } finally {
    runningTradeoff.value = false
  }
}

function handleDownloadTradeoffSvg(): void {
  const svg = tradeoffResult.value?.svg ?? ''
  if (downloadTextFile(svg, `crowdos-geodp-tradeoff-${store.activeAlgorithm}.svg`, 'image/svg+xml;charset=utf-8')) {
    message.success(t('已下载 Geo-DP 隐私-效用曲线 SVG', 'Downloaded Geo-DP tradeoff SVG'))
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
    <!-- Top Spatial Toolbar: View Switch + Global Region Selector + Node Telemetry + Layer Toggles -->
    <div class="flex flex-wrap items-center justify-between gap-3">
      <div class="flex flex-wrap items-center gap-2.5">
        <GlidingSegmented
          :model-value="viewMode"
          :options="viewModeOptions"
          size="sm"
          :aria-label="t('空间视图模式切换', 'Spatial view switcher')"
          @update:model-value="(val) => (viewMode = val as 'map' | 'canvas2d')"
        />

        <div class="inline-flex items-center gap-1.5">
          <Globe class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)] shrink-0" :stroke-width="1.8" />
          <NSelect
            :value="regionPreset"
            :options="regionPresetOptions"
            size="small"
            class="w-60 sm:w-64"
            @update:value="(val: ResearchRegionPresetKey) => handleRegionChange(val)"
          />
        </div>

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
          <span>{{ t('连线', 'Edges') }} <strong class="text-[var(--crowdos-text)]">{{ store.assignments.length }}</strong></span>
        </div>
      </div>

      <div class="flex flex-wrap items-center gap-x-3.5 gap-y-1.5 text-xs">
        <NCheckbox v-model:checked="layers.radius">{{ t('覆盖圈', 'Coverage') }}</NCheckbox>
        <NCheckbox v-model:checked="layers.edges">{{ t('派单连线', 'Edges') }}</NCheckbox>
        <NCheckbox v-model:checked="layers.trajectories">{{ t('轨迹线', 'Trajectories') }}</NCheckbox>
        <NCheckbox v-model:checked="layers.geoDp">{{ t('Geo-DP 扰动', 'Geo-DP') }}</NCheckbox>
        <template v-if="viewMode === 'canvas2d'">
          <NCheckbox v-model:checked="layers.dag">{{ t('DAG 依赖', 'DAG') }}</NCheckbox>
          <NCheckbox v-model:checked="layers.sensingRange">{{ t('感知圈', 'Sensing') }}</NCheckbox>
        </template>
      </div>
    </div>

    <!-- Compact Inline Custom Region Bar (when regionPreset === 'custom') -->
    <div
      v-if="regionPreset === 'custom'"
      class="px-3.5 py-2.5 rounded-xl border border-blue-500/30 bg-blue-500/[0.04] flex flex-wrap items-center justify-between gap-3"
    >
      <div class="flex flex-wrap items-center gap-3 text-xs">
        <span class="font-semibold text-[var(--crowdos-accent)] inline-flex items-center gap-1.5">
          <Globe class="w-3.5 h-3.5" :stroke-width="1.85" />
          {{ t('自定义投影区域 (WGS84)', 'Custom Projection Region (WGS84)') }}
        </span>

        <label class="inline-flex items-center gap-1.5 text-[var(--crowdos-text-muted)]">
          <span>{{ t('中心纬度', 'Center Lat') }}</span>
          <NInputNumber
            v-model:value="customRegion.centerLat"
            size="tiny"
            :min="-85"
            :max="85"
            :step="0.01"
            :precision="4"
            :show-button="false"
            class="w-24 crowdos-mono"
          />
        </label>

        <label class="inline-flex items-center gap-1.5 text-[var(--crowdos-text-muted)]">
          <span>{{ t('中心经度', 'Center Lng') }}</span>
          <NInputNumber
            v-model:value="customRegion.centerLng"
            size="tiny"
            :min="-180"
            :max="180"
            :step="0.01"
            :precision="4"
            :show-button="false"
            class="w-28 crowdos-mono"
          />
        </label>

        <label class="inline-flex items-center gap-1.5 text-[var(--crowdos-text-muted)]">
          <span>{{ t('区域跨度 (km)', 'Span (km)') }}</span>
          <NInputNumber
            v-model:value="customRegion.spanKm"
            size="tiny"
            :min="0.5"
            :max="50"
            :step="0.5"
            :precision="1"
            :show-button="false"
            class="w-20 crowdos-mono"
          />
        </label>
      </div>

      <NButton
        size="tiny"
        type="primary"
        secondary
        :disabled="viewMode !== 'map'"
        @click="handleUseCurrentMapView"
      >
        <template #icon>
          <LocateFixed class="w-3.5 h-3.5" :stroke-width="1.85" />
        </template>
        {{ t('使用当前地图视野', 'Use Current Map View') }}
      </NButton>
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
            :title="t('平面拉普拉斯机制理论平均扰动距离 E[r] = 2 / ε', 'Theoretical planar Laplace mean perturbation E[r] = 2 / ε')"
          >
            E[r]=2/ε = <strong class="text-[var(--crowdos-text)]">{{ expectedPerturbation.toFixed(2) }}</strong>
          </span>
          <span
            v-if="store.privacyConfig?.enabled"
            class="px-2 py-0.5 rounded-md bg-cyan-500/10 border border-cyan-500/30 text-cyan-700 dark:text-cyan-300"
            :title="t('当前所有在线节点实测平均位置扰动距离', 'Measured mean perturbation distance across online nodes')"
          >
            {{ t('实测', 'Measured') }} Δd̄ = <strong>{{ store.privacyConfig.meanPerturbationDistance.toFixed(2) }}</strong>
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
          {{ t('保存 Geo-DP 配置', 'Save Geo-DP') }}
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
          {{ t('隐私-效用权衡曲线', 'Privacy Tradeoff') }}
        </NButton>
      </div>
    </div>

    <!-- Spatial Stage: Globalized Geographic Map OR Crisp 2D Research Vector Canvas -->
    <CampusMap
      v-if="viewMode === 'map'"
      ref="campusMapRef"
      :campus="store.campus"
      :region-bounds="activeRegionBounds"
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
        :aria-label="t('CrowdOS 2D 科研空间坐标视图', 'CrowdOS 2D Research Coordinate Grid')"
      >
        <defs>
          <marker id="dagArrow" markerWidth="7" markerHeight="7" refX="6" refY="3.5" orient="auto">
            <polygon points="0 0, 7 3.5, 0 7" fill="#ec4899" />
          </marker>
        </defs>

        <!-- Scientific Dark Slate Coordinate Grid (0-100) -->
        <rect x="0" y="0" :width="SVG_W" :height="SVG_H" fill="#0d1117" />
        <rect
          :x="SVG_PAD"
          :y="SVG_PAD"
          :width="SVG_W - SVG_PAD * 2"
          :height="SVG_H - SVG_PAD * 2"
          fill="none"
          stroke="rgba(148,163,184,0.22)"
          stroke-width="1"
        />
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
        <!-- Crisp Axis Tick Marks -->
        <g stroke="rgba(148,163,184,0.45)" stroke-width="1">
          <line
            v-for="tick in [0, 20, 40, 60, 80, 100]"
            :key="`xtk-${tick}`"
            :x1="sx(tick)"
            :y1="SVG_H - SVG_PAD"
            :x2="sx(tick)"
            :y2="SVG_H - SVG_PAD + 4"
          />
          <line
            v-for="tick in [0, 20, 40, 60, 80, 100]"
            :key="`ytk-${tick}`"
            :x1="SVG_PAD - 4"
            :y1="sy(tick)"
            :x2="SVG_PAD"
            :y2="sy(tick)"
          />
        </g>
        <g fill="#64748b" font-size="10" class="crowdos-mono">
          <text
            v-for="tick in [0, 20, 40, 60, 80, 100]"
            :key="`lx-${tick}`"
            :x="sx(tick)"
            :y="SVG_H - 15"
            text-anchor="middle"
          >
            {{ tick }}
          </text>
          <text
            v-for="tick in [0, 20, 40, 60, 80, 100]"
            :key="`ly-${tick}`"
            :x="SVG_PAD - 8"
            :y="sy(tick) + 3"
            text-anchor="end"
          >
            {{ tick }}
          </text>
          <text
            v-if="!showNwpuCanvasLandmarks"
            :x="SVG_W - SVG_PAD"
            :y="SVG_PAD - 10"
            text-anchor="end"
            font-size="9.5"
            fill="#64748b"
          >
            {{ t('学术仿真坐标网格 (0–100)', 'Academic Coordinate Grid (0–100)') }}
          </text>
        </g>

        <!-- NWPU Landmarks: ONLY rendered when regionPreset is 'changan' or 'youyi' -->
        <g v-if="showNwpuCanvasLandmarks" opacity="0.65">
          <g v-for="lm in NWPU_LANDMARKS" :key="lm.name">
            <circle :cx="sx(lm.x)" :cy="sy(lm.y)" r="2.2" fill="#94a3b8" />
            <text :x="sx(lm.x) + 5" :y="sy(lm.y) + 3" fill="#94a3b8" font-size="9.5">
              {{ isEn ? lm.en : lm.name }}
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

        <!-- Tasks (Softened coverage circles when dense so scenes remain razor-sharp) -->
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
              :fill-opacity="dense2dTasks ? 0.015 : 0.05"
              :stroke="taskColor(task.status)"
              :stroke-opacity="dense2dTasks ? 0.22 : 0.42"
              :stroke-width="dense2dTasks ? 1.0 : 1.2"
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
              {{ task.title }} ({{ task.id }}) · {{ task.status }} · {{ t('提交', 'Sub') }} {{ task.submissionCount }}/{{ task.minSubmissions }}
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
              {{ worker.name }} ({{ worker.nodeType }}) · {{ t('电量', 'Battery') }} {{ Math.round(worker.batteryLevel) }}% · ({{ worker.x.toFixed(1) }}, {{ worker.y.toFixed(1) }})
            </title>
          </g>
        </g>
      </svg>
    </div>

    <!-- Clean Minimal Spatial Legend -->
    <div class="flex flex-wrap items-center gap-x-5 gap-y-1.5 text-[11px] text-[var(--crowdos-text-muted)]">
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-blue-600 inline-block" />{{ t('待派单任务', 'Ready Task') }}</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-amber-600 inline-block" />{{ t('采集中', 'In Progress') }}</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-emerald-500 inline-block" />{{ t('已完成', 'Completed') }}</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-emerald-500 ring-2 ring-emerald-500/20 inline-block" />{{ t('行人 HUMAN', 'HUMAN') }}</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-blue-600 ring-2 ring-blue-500/20 inline-block" />{{ t('无人机 UAV', 'UAV') }}</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-amber-500 ring-2 ring-amber-500/20 inline-block" />{{ t('车载 VEHICLE', 'VEHICLE') }}</span>
      <span class="inline-flex items-center gap-1.5"><i class="w-2.5 h-2.5 rounded-full bg-rose-600 inline-block" />{{ t('恶意节点', 'Malicious') }}</span>
      <span class="inline-flex items-center gap-1.5">
        <i class="w-4 border-t-2 border-dashed border-cyan-500 inline-block" />
        {{ t('Geo-DP 扰动向量', 'Geo-DP Vector') }}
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
            {{ t('TRO 真值发现试算结果', 'TRO Truth Discovery Preview') }} · {{ selectedTaskObj?.title || props.troPreview.taskId }}
          </strong>
          <NTag size="tiny" type="info" :bordered="false">{{ props.troPreview.method }}</NTag>
          <NTag v-if="props.troPreview.previewOnly" size="tiny" type="warning" :bordered="false">
            {{ t('仅试算预览 · 未结单发奖', 'Preview Only · Not Settled') }}
          </NTag>
        </div>
        <NButton size="tiny" quaternary @click="emit('clear-tro-preview')">
          <template #icon>
            <X class="w-3.5 h-3.5" :stroke-width="1.8" />
          </template>
          {{ t('收起', 'Dismiss') }}
        </NButton>
      </div>

      <div class="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
        <div class="p-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]">
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('聚合真值', 'Aggregated Truth') }}</div>
          <div class="text-sm font-semibold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-0.5">
            {{
              props.troPreview.qualityReport.aggregatedNumericTruth != null
                ? props.troPreview.qualityReport.aggregatedNumericTruth.toFixed(3)
                : props.troPreview.qualityReport.aggregatedCategoryTruth ?? 'N/A'
            }}
          </div>
        </div>
        <div class="p-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]">
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('基准真值 / 误差', 'Ground Truth / Error') }}</div>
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
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('置信度 / 样本量', 'Confidence / Samples') }}</div>
          <div class="text-sm font-semibold crowdos-mono text-[var(--crowdos-text)] mt-0.5">
            {{ (props.troPreview.qualityReport.confidence * 100).toFixed(1) }}% ·
            {{ props.troPreview.qualityReport.submissionCount }}
          </div>
        </div>
        <div class="p-3 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]">
          <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('检出异常/造假节点', 'Detected Anomalies') }}</div>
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
                : t('0 (无异常)', '0 (None)')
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
              {{ t('Geo-DP 隐私-效用权衡曲线', 'Geo-DP Privacy-Utility Tradeoff') }} · {{ tradeoffResult.algorithm }}
              <span class="crowdos-mono font-normal text-[var(--crowdos-text-muted)]">
                ({{ tradeoffResult.preset }}, {{ tradeoffResult.seedsPerPoint }} {{ t('种子/点', 'seeds/pt') }})
              </span>
            </div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] mt-0.5">
              {{
                t(
                  '横轴隐私预算 ε（越大隐私越弱、扰动越小）· 左轴完成率 (%) · 右轴平均偏移 Δd̄ 与路程增幅 (%)',
                  'X: Privacy budget ε · Left Y: Completion (%) · Right Y: Perturbation Δd̄ & Travel Overhead (%)'
                )
              }}
            </div>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <GlidingSegmented
            :model-value="tradeoffChartView"
            :options="tradeoffViewOptions"
            size="sm"
            :aria-label="t('权衡曲线视图切换', 'Tradeoff chart view')"
            @update:model-value="(val) => (tradeoffChartView = val as 'interactive' | 'pubsvg')"
          />
          <NButton size="tiny" secondary @click="handleDownloadTradeoffSvg">
            <template #icon>
              <Download class="w-3 h-3" :stroke-width="1.8" />
            </template>
            {{ t('下载 SVG', 'Download SVG') }}
          </NButton>
          <NButton size="tiny" type="primary" secondary @click="handleAnalyzeTradeoff">
            <template #icon>
              <Sparkles class="w-3 h-3" :stroke-width="1.8" />
            </template>
            {{ t('AI 解读实验结论', 'AI Paper Insights') }}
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
            {{ t('完成率', 'Comp') }} {{ (tradeoffPoints[hoveredTradeoffIdx].completionRate * 100).toFixed(1) }}%
          </span>
          <span class="text-cyan-600 dark:text-cyan-400">
            Δd̄ = {{ tradeoffPoints[hoveredTradeoffIdx].meanPerturbationDistance.toFixed(2) }}
          </span>
          <span class="text-amber-600 dark:text-amber-400">
            {{ t('路程增幅', 'Overhead') }} {{ (tradeoffPoints[hoveredTradeoffIdx].travelOverheadRatio * 100).toFixed(1) }}%
          </span>
        </div>
        <svg
          :viewBox="`0 0 ${TD_W} ${TD_H}`"
          class="w-full h-auto block"
          role="img"
          :aria-label="t('Geo-DP 隐私-效用权衡曲线', 'Geo-DP Privacy-Utility Tradeoff Curve')"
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
            <text :x="TD_PAD_L + 16" y="11" fill="#009E73">{{ t('完成率 (%)', 'Completion (%)') }}</text>
            <rect :x="TD_PAD_L + 115" y="6" width="12" height="3" rx="1.5" fill="#0072B2" />
            <text :x="TD_PAD_L + 131" y="11" fill="#0072B2">{{ t('实测平均扰动 Δd̄', 'Mean Perturb Δd̄') }}</text>
            <rect :x="TD_PAD_L + 260" y="6" width="12" height="3" rx="1.5" fill="#E69F00" />
            <text :x="TD_PAD_L + 276" y="11" fill="#E69F00">{{ t('路程开销增幅 (%)', 'Travel Overhead (%)') }}</text>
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
              <th class="py-2.5 px-3 text-right font-medium">{{ t('理论 E[r]', 'Theory E[r]') }}</th>
              <th class="py-2.5 px-3 text-right font-medium">{{ t('实测平均偏移', 'Measured Δd̄') }}</th>
              <th class="py-2.5 px-3 text-right font-medium">{{ t('完成率', 'Completion') }}</th>
              <th class="py-2.5 px-3 text-right font-medium">{{ t('总路程', 'Total Dist') }}</th>
              <th class="py-2.5 px-3 text-right font-medium">{{ t('路程增幅', 'Overhead') }}</th>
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
