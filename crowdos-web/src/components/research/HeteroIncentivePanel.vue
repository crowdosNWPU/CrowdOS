<script setup lang="ts">
import { computed, reactive, ref, type Component } from 'vue'
import {
  NAlert,
  NButton,
  NEmpty,
  NInputNumber,
  NSelect,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  BatteryCharging,
  Car,
  CheckCircle2,
  Cpu,
  Download,
  Navigation,
  Plus,
  Scale,
  Sparkles,
  User,
  XCircle
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type { IncentiveEvaluateResponse, NodeType } from '@/types/crowdos'
import {
  buildCompactPayload,
  downloadTextFile,
  INCENTIVE_MECHANISM_LABELS,
  RESEARCH_NODE_META,
  sanitizeSvg,
  type PaperAnalysisContext
} from './researchUtils'

const emit = defineEmits<{
  (e: 'open-analysis', ctx: PaperAnalysisContext, lang?: 'zh' | 'en'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t, isEn } = useI18n()

// Heterogeneous fleet filter & actions
const nodeTypeFilter = ref<'ALL' | NodeType>('ALL')
const rechargingId = ref<string | null>(null)
const spawningType = ref<NodeType | null>(null)

// Incentive audit form & result
const runningAudit = ref(false)
const auditResult = ref<IncentiveEvaluateResponse | null>(null)
const chartView = ref<'interactive' | 'pubsvg'>('interactive')

const NODE_ICON_MAP: Record<NodeType, Component> = {
  HUMAN: User,
  UAV: Navigation,
  VEHICLE: Car
}

const chartViewOptions = computed<SegmentedOption[]>(() => [
  { value: 'interactive', label: t('交互对比图', 'Interactive') },
  { value: 'pubsvg', label: t('出版级 SVG', 'Publication SVG') }
])

const nodeFilterOptions = computed<SegmentedOption[]>(() => [
  { value: 'ALL', label: t(`全部 (${store.participants.length})`, `All (${store.participants.length})`) },
  { value: 'HUMAN', label: 'HUMAN' },
  { value: 'UAV', label: 'UAV' },
  { value: 'VEHICLE', label: 'VEHICLE' }
])

const incentiveForm = reactive({
  budgetLimit: 60,
  source: 'current' as 'current' | 'synthetic',
  participantCount: 12,
  seed: 42,
  taskId: null as string | null
})

const sourceOptions = computed<SelectOption[]>(() => [
  { label: t('优先使用当前仿真地图节点', 'Prefer Current Map Nodes'), value: 'current' },
  { label: t('确定性合成异构投标池', 'Deterministic Synthetic Bidders'), value: 'synthetic' }
])

const taskSelectOptions = computed<SelectOption[]>(() => [
  { label: t('全部任务综合估值 (默认)', 'All Tasks Composite Value (Default)'), value: '__ALL__' },
  ...store.tasks.map((tk) => ({
    label: `${tk.title} (${tk.id})`,
    value: tk.id
  }))
])

interface NodeTypeStat {
  nodeType: NodeType
  label: string
  color: string
  softBg: string
  iconComp: Component
  count: number
  sharePct: number
  avgBattery: number
  lowBatteryCount: number
  avgSpeed: number
  avgSensingRadius: number
  avgMaxRange: number
  avgEnergyPerDist: number
  avgPayload: number
  avgBidCost: number
  totalRewards: number
  allowedTaskCount: number
  coveredTaskCount: number
}

const heteroStats = computed<NodeTypeStat[]>(() => {
  const total = Math.max(1, store.participants.length)
  const types: NodeType[] = ['HUMAN', 'UAV', 'VEHICLE']

  return types.map((nt) => {
    const meta = RESEARCH_NODE_META[nt]
    const list = store.participants.filter((p) => (p.nodeType || 'HUMAN') === nt)
    const count = list.length
    const avg = (fn: (p: (typeof list)[number]) => number) =>
      count === 0 ? 0 : list.reduce((sum, p) => sum + fn(p), 0) / count

    const allowedTaskCount = store.tasks.filter(
      (tk) => !tk.allowedNodeTypes?.length || tk.allowedNodeTypes.includes(nt)
    ).length
    const memberIds = new Set(list.map((p) => p.id))
    const coveredTaskCount = store.tasks.filter((tk) =>
      tk.assignedParticipantIds?.some((pid) => memberIds.has(pid))
    ).length

    return {
      nodeType: nt,
      label: isEn.value ? meta.labelEn : meta.label,
      color: meta.color,
      softBg: meta.softBg,
      iconComp: NODE_ICON_MAP[nt],
      count,
      sharePct: store.participants.length === 0 ? 0 : (count / total) * 100,
      avgBattery: avg((p) => p.batteryLevel ?? 100),
      lowBatteryCount: list.filter((p) => (p.batteryLevel ?? 100) < 30).length,
      avgSpeed: avg((p) => p.speed ?? 15),
      avgSensingRadius: avg((p) => p.sensingRadius ?? 12),
      avgMaxRange: avg((p) => p.maxRange ?? 60),
      avgEnergyPerDist: avg((p) => p.energyPerDistance ?? 0.2),
      avgPayload: avg((p) => p.payloadCapacity ?? 2),
      avgBidCost: avg((p) => p.bidCost ?? 10),
      totalRewards: list.reduce((sum, p) => sum + (p.totalRewards ?? 0), 0),
      allowedTaskCount,
      coveredTaskCount
    }
  })
})

const filteredParticipants = computed(() => {
  if (nodeTypeFilter.value === 'ALL') return store.participants
  return store.participants.filter((p) => p.nodeType === nodeTypeFilter.value)
})

const fleetSummary = computed(() => {
  const totalTasks = store.tasks.length
  const assignedTasks = store.tasks.filter((tk) => (tk.assignedParticipantIds?.length ?? 0) > 0).length
  const avgEnergy =
    store.participants.length === 0
      ? 0
      : store.participants.reduce((s, p) => s + (p.energyPerDistance ?? 0), 0) /
        store.participants.length
  const totalBid = store.participants.reduce((s, p) => s + (p.bidCost ?? 0), 0)
  return {
    totalTasks,
    assignedTasks,
    coveragePct: totalTasks === 0 ? 0 : (assignedTasks / totalTasks) * 100,
    avgEnergy,
    totalBid
  }
})

// Inline SVG Grouped Bar Chart for Incentive Mechanisms (Okabe-Ito palette)
const INC_W = 680
const INC_PAD_L = 188
const INC_PAD_R = 76
const INC_TOP = 30
const INC_ROW_H = 58

const incentiveChart = computed(() => {
  const mechs = auditResult.value?.mechanisms ?? []
  if (mechs.length === 0) return null
  const maxVal = Math.max(
    1,
    ...mechs.flatMap((m) => [
      Math.max(0, m.platformUtility),
      Math.max(0, m.totalWorkerUtility),
      Math.max(0, m.totalPayment)
    ])
  )
  const barMaxW = INC_W - INC_PAD_L - INC_PAD_R
  const svgH = INC_TOP + mechs.length * INC_ROW_H + 26
  return {
    svgH,
    items: mechs.map((m, idx) => {
      const y = INC_TOP + idx * INC_ROW_H
      const u0 = Math.max(0, m.platformUtility)
      const uw = Math.max(0, m.totalWorkerUtility)
      const pay = Math.max(0, m.totalPayment)
      return {
        m,
        y,
        u0,
        uw,
        pay,
        u0W: Math.max(2, (u0 / maxVal) * barMaxW),
        uwW: Math.max(2, (uw / maxVal) * barMaxW),
        payW: Math.max(2, (pay / maxVal) * barMaxW)
      }
    })
  }
})

function mechanismNameDisplay(name: string): string {
  const info = INCENTIVE_MECHANISM_LABELS[name]
  if (!info) return name
  return isEn.value ? info.en : info.zh
}

function mechanismDesc(name: string): string {
  const info = INCENTIVE_MECHANISM_LABELS[name]
  if (!info) return t('博弈论逆向拍卖/标价激励机制', 'Game-theoretic reverse auction / posted-price mechanism')
  return isEn.value ? info.descEn : info.desc
}

async function handleRecharge(participantId: string, name: string): Promise<void> {
  rechargingId.value = participantId
  try {
    await crowdosApi.rechargeParticipant(participantId, 100)
    await store.refreshSnapshot()
    message.success(t(`已将 ${name} 电量充满至 100%`, `Recharged ${name} to 100%`))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('节点充电失败', 'Recharge failed'))
  } finally {
    rechargingId.value = null
  }
}

async function handleQuickSpawn(nodeType: NodeType): Promise<void> {
  spawningType.value = nodeType
  try {
    const spawned = await crowdosApi.spawnWorkers({ count: 3, nodeType })
    await Promise.all([store.refreshSnapshot(), store.refreshPrivacy()])
    const label = isEn.value ? RESEARCH_NODE_META[nodeType].labelEn : RESEARCH_NODE_META[nodeType].label
    message.success(t(`已快速注入 ${spawned.length} 个 ${label}`, `Spawned ${spawned.length} ${label}`))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('注入异构节点失败', 'Failed to spawn heterogeneous nodes'))
  } finally {
    spawningType.value = null
  }
}

async function handleRunIncentiveAudit(): Promise<void> {
  runningAudit.value = true
  try {
    auditResult.value = await crowdosApi.runIncentiveAudit({
      budgetLimit: incentiveForm.budgetLimit,
      useCurrentParticipants: incentiveForm.source === 'current',
      participantCount: incentiveForm.participantCount,
      seed: incentiveForm.seed,
      taskId: incentiveForm.taskId && incentiveForm.taskId !== '__ALL__' ? incentiveForm.taskId : undefined
    })
    void store.refreshExperimentRuns()
    message.success(
      t(
        `IR/IC 博弈激励审计完成：共对比 ${auditResult.value.mechanisms.length} 种机制 (${auditResult.value.bidderCount} 名投标者)`,
        `IR/IC audit done: ${auditResult.value.mechanisms.length} mechanisms (${auditResult.value.bidderCount} bidders)`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('运行博弈激励审计失败', 'Incentive audit failed'))
  } finally {
    runningAudit.value = false
  }
}

function handleDownloadSvg(): void {
  const svg = auditResult.value?.svg ?? ''
  if (downloadTextFile(svg, `crowdos-incentive-audit-B${incentiveForm.budgetLimit}.svg`, 'image/svg+xml;charset=utf-8')) {
    message.success(t('已导出博弈激励对比 SVG', 'Exported incentive audit SVG'))
  }
}

function triggerPaperAnalysis(lang: 'zh' | 'en'): void {
  if (!auditResult.value) return
  emit(
    'open-analysis',
    {
      sourceType: 'INCENTIVE',
      focusMetric: 'incentiveCompatible',
      title: `Game-Theoretic Incentive IR/IC Audit (Budget ¥${auditResult.value.budgetLimit})`,
      payload: buildCompactPayload(auditResult.value)
    },
    lang
  )
}
</script>

<template>
  <div class="space-y-5">
    <!-- Section A: Heterogeneous Node Breakdown (HUMAN / UAV / VEHICLE) -->
    <section class="crowdos-surface-card p-5 space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="flex items-start gap-2.5">
          <div class="w-8 h-8 rounded-lg bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0 mt-0.5">
            <Cpu class="w-4 h-4" :stroke-width="1.8" />
          </div>
          <div>
            <h3 class="text-[15px] font-semibold tracking-tight text-[var(--crowdos-text)] m-0">
              {{ t('人-机-物异构协同节点剖析 (HUMAN · UAV · VEHICLE)', 'Heterogeneous Fleet Telemetry (HUMAN · UAV · VEHICLE)') }}
            </h3>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                t(
                  '实时监控三类异构节点的电量健康度、单位距离能耗、报价成本与任务覆盖率',
                  'Monitor battery health, energy cost per distance, bid cost, and task coverage across heterogeneous nodes'
                )
              }}
            </p>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <span
            class="px-2.5 py-1 rounded-lg text-xs crowdos-mono bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]"
          >
            {{ t('任务覆盖', 'Coverage') }} <strong class="text-[var(--crowdos-text)]">{{ fleetSummary.assignedTasks }}/{{ fleetSummary.totalTasks }}</strong>
            ({{ fleetSummary.coveragePct.toFixed(0) }}%)
          </span>
          <span
            class="px-2.5 py-1 rounded-lg text-xs crowdos-mono bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]"
          >
            {{ t('总报价', 'Total Bids') }} <strong class="text-[var(--crowdos-text)]">¥{{ fleetSummary.totalBid.toFixed(1) }}</strong>
          </span>
          <NButton
            size="tiny"
            secondary
            :loading="spawningType === 'UAV'"
            @click="handleQuickSpawn('UAV')"
          >
            <template #icon><Plus class="w-3 h-3" :stroke-width="1.85" /></template>
            3 UAV
          </NButton>
          <NButton
            size="tiny"
            secondary
            :loading="spawningType === 'VEHICLE'"
            @click="handleQuickSpawn('VEHICLE')"
          >
            <template #icon><Plus class="w-3 h-3" :stroke-width="1.85" /></template>
            {{ t('3 车载', '3 Vehicles') }}
          </NButton>
        </div>
      </div>

      <!-- 3 Heterogeneous Fleet Cards -->
      <div class="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div
          v-for="stat in heteroStats"
          :key="stat.nodeType"
          class="p-4 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/55 space-y-3"
        >
          <div class="flex items-center justify-between gap-2">
            <div class="flex items-center gap-2.5">
              <div
                class="w-9 h-9 rounded-xl flex items-center justify-center shrink-0"
                :style="{ backgroundColor: stat.softBg, color: stat.color }"
              >
                <component :is="stat.iconComp" class="w-4 h-4" :stroke-width="1.85" />
              </div>
              <div>
                <div class="text-xs font-semibold text-[var(--crowdos-text)]">{{ stat.label }}</div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">{{ stat.nodeType }}</div>
              </div>
            </div>
            <div class="text-right">
              <div class="text-lg font-bold crowdos-mono leading-none" :style="{ color: stat.color }">
                {{ stat.count }}
                <span class="text-[11px] font-normal text-[var(--crowdos-text-muted)]">{{ t('节点', 'nodes') }}</span>
              </div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-1">
                {{ t('占比', 'Share') }} {{ stat.sharePct.toFixed(0) }}%
              </div>
            </div>
          </div>

          <!-- Battery Progress Bar -->
          <div class="space-y-1.5">
            <div class="flex items-center justify-between text-[11px]">
              <span class="text-[var(--crowdos-text-muted)]">{{ t('平均电量', 'Avg Battery') }}</span>
              <span class="crowdos-mono font-semibold text-[var(--crowdos-text)]">
                {{ stat.avgBattery.toFixed(0) }}%
                <span v-if="stat.lowBatteryCount > 0" class="text-rose-600 dark:text-rose-400 ml-1">
                  ({{ stat.lowBatteryCount }} {{ t('低电', 'low') }})
                </span>
              </span>
            </div>
            <div class="h-1.5 w-full rounded-full bg-[var(--crowdos-border)] overflow-hidden">
              <div
                class="h-full rounded-full transition-all duration-300"
                :style="{
                  width: `${Math.min(100, Math.max(0, stat.avgBattery))}%`,
                  backgroundColor:
                    stat.avgBattery < 30 ? '#e11d48' : stat.avgBattery < 60 ? '#f59e0b' : stat.color
                }"
              />
            </div>
          </div>

          <!-- Mobility / Energy / Cost / Coverage Telemetry -->
          <div class="grid grid-cols-2 gap-2 pt-1 text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">
            <div class="flex justify-between">
              <span>{{ t('航速/感知', 'Spd/Rad') }}</span>
              <strong class="text-[var(--crowdos-text)]">{{ stat.avgSpeed.toFixed(0) }}/{{ stat.avgSensingRadius.toFixed(0) }}</strong>
            </div>
            <div class="flex justify-between">
              <span>{{ t('能耗/距', 'Eng/Dist') }}</span>
              <strong class="text-[var(--crowdos-text)]">{{ stat.avgEnergyPerDist.toFixed(2) }}</strong>
            </div>
            <div class="flex justify-between">
              <span>{{ t('均报价', 'Avg Bid') }}</span>
              <strong class="text-[var(--crowdos-text)]">¥{{ stat.avgBidCost.toFixed(1) }}</strong>
            </div>
            <div class="flex justify-between">
              <span>{{ t('覆盖任务', 'Covered') }}</span>
              <strong class="text-[var(--crowdos-text)]">{{ stat.coveredTaskCount }}/{{ stat.allowedTaskCount }}</strong>
            </div>
          </div>
        </div>
      </div>

      <!-- Compact Fleet Table with Quick Recharge -->
      <div v-if="store.participants.length > 0" class="space-y-3 pt-1">
        <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
          <span class="font-medium text-[var(--crowdos-text)]">
            {{ t('异构节点明细（支持单节点一键充满电量）', 'Heterogeneous Node Roster (1-click recharge)') }}
          </span>
          <GlidingSegmented
            :model-value="nodeTypeFilter"
            :options="nodeFilterOptions"
            size="sm"
            :aria-label="t('异构节点类型筛选', 'Node type filter')"
            @update:model-value="(val) => (nodeTypeFilter = val as 'ALL' | NodeType)"
          />
        </div>

        <div class="overflow-x-auto max-h-56 overflow-y-auto border border-[var(--crowdos-border)] rounded-xl">
          <table class="w-full text-xs border-collapse">
            <thead class="sticky top-0 bg-[var(--crowdos-surface-muted)] z-10">
              <tr class="border-b border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)]">
                <th class="py-2 px-3 text-left font-medium">{{ t('节点', 'Node') }}</th>
                <th class="py-2 px-3 text-left font-medium">{{ t('类型', 'Type') }}</th>
                <th class="py-2 px-3 text-right font-medium">{{ t('电量', 'Battery') }}</th>
                <th class="py-2 px-3 text-right font-medium">{{ t('能耗/距', 'Eng/Dist') }}</th>
                <th class="py-2 px-3 text-right font-medium">{{ t('报价', 'Bid') }}</th>
                <th class="py-2 px-3 text-right font-medium">{{ t('已派任务', 'Tasks') }}</th>
                <th class="py-2 px-3 text-right font-medium">{{ t('操作', 'Action') }}</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="p in filteredParticipants.slice(0, 30)"
                :key="p.id"
                class="border-b border-[var(--crowdos-border)] last:border-b-0 hover:bg-[var(--crowdos-surface-muted)]/40"
              >
                <td class="py-2 px-3 font-medium text-[var(--crowdos-text)]">
                  <span>{{ p.name }}</span>
                  <NTag v-if="p.malicious" size="tiny" type="error" :bordered="false" class="ml-1.5">
                    {{ t('恶意', 'Malicious') }}
                  </NTag>
                </td>
                <td class="py-2 px-3">
                  <span
                    class="inline-flex items-center gap-1.5 px-2 py-0.5 rounded-md text-[11px] crowdos-mono bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] text-[var(--crowdos-text)]"
                  >
                    <i
                      class="w-1.5 h-1.5 rounded-full inline-block"
                      :style="{ backgroundColor: RESEARCH_NODE_META[p.nodeType]?.color ?? '#10b981' }"
                    />
                    {{ p.nodeType }}
                  </span>
                </td>
                <td
                  class="py-2 px-3 text-right crowdos-mono font-semibold"
                  :class="
                    p.batteryLevel < 30
                      ? 'text-rose-600 dark:text-rose-400'
                      : p.batteryLevel < 60
                        ? 'text-amber-600 dark:text-amber-400'
                        : 'text-emerald-600 dark:text-emerald-400'
                  "
                >
                  {{ Math.round(p.batteryLevel) }}%
                </td>
                <td class="py-2 px-3 text-right crowdos-mono text-[var(--crowdos-text-muted)]">
                  {{ p.energyPerDistance.toFixed(2) }}
                </td>
                <td class="py-2 px-3 text-right crowdos-mono text-[var(--crowdos-text)]">
                  ¥{{ p.bidCost.toFixed(1) }}
                </td>
                <td class="py-2 px-3 text-right crowdos-mono text-[var(--crowdos-text)]">
                  {{ p.assignedTaskIds.length }}
                </td>
                <td class="py-2 px-3 text-right">
                  <NButton
                    size="tiny"
                    :type="p.batteryLevel < 30 ? 'warning' : 'default'"
                    secondary
                    :loading="rechargingId === p.id"
                    @click="handleRecharge(p.id, p.name)"
                  >
                    <template #icon><BatteryCharging class="w-3 h-3" :stroke-width="1.8" /></template>
                    {{ t('充电', 'Charge') }}
                  </NButton>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </section>

    <!-- Section B: Stackelberg / Myerson / FirstPrice IR-IC Incentive Audit -->
    <section class="crowdos-surface-card p-5 space-y-5">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="flex items-start gap-2.5">
          <div class="w-8 h-8 rounded-lg bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0 mt-0.5">
            <Scale class="w-4 h-4" :stroke-width="1.8" />
          </div>
          <div>
            <h3 class="text-[15px] font-semibold tracking-tight text-[var(--crowdos-text)] m-0">
              {{ t('Stackelberg / Myerson 博弈激励与 IR-IC 真实性审计', 'Stackelberg / Myerson Game-Theoretic IR-IC Audit') }}
            </h3>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                t(
                  '同台对比 Stackelberg 标价、PrivacyTruthfulAuction 临界支付与 FirstPriceBaseline 对照组的个体理性 (IR) 及防抬价激励相容性 (DSIC/IC)',
                  'Compare Stackelberg posted-price, Myerson critical payment, and FirstPriceBaseline on Individual Rationality (IR) & DSIC truthfulness'
                )
              }}
            </p>
          </div>
        </div>
        <NButton
          type="primary"
          size="small"
          :loading="runningAudit"
          @click="handleRunIncentiveAudit"
        >
          <template #icon><Scale class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
          {{ t('运行 IR/IC 博弈审计', 'Run IR/IC Audit') }}
        </NButton>
      </div>

      <!-- Audit Parameters Grid -->
      <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-12 gap-3.5">
        <div class="lg:col-span-3">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('平台激励预算上限 (¥)', 'Budget Limit (¥)') }}
          </label>
          <NInputNumber v-model:value="incentiveForm.budgetLimit" size="small" class="crowdos-mono" :min="5" :max="10000" :step="10" />
        </div>
        <div class="lg:col-span-3">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('投标参与者来源', 'Bidder Source') }}
          </label>
          <NSelect v-model:value="incentiveForm.source" :options="sourceOptions" size="small" />
        </div>
        <div class="lg:col-span-2">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('合成/回退人数', 'Fallback Bidders') }}
          </label>
          <NInputNumber v-model:value="incentiveForm.participantCount" size="small" class="crowdos-mono" :min="3" :max="100" />
        </div>
        <div class="lg:col-span-2">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('随机种子', 'Seed') }}
          </label>
          <NInputNumber v-model:value="incentiveForm.seed" size="small" class="crowdos-mono" :min="1" />
        </div>
        <div class="lg:col-span-2">
          <label class="block text-[11px] font-medium text-[var(--crowdos-text-muted)] mb-1.5">
            {{ t('目标任务估值', 'Target Task') }}
          </label>
          <NSelect
            :value="incentiveForm.taskId ?? '__ALL__'"
            :options="taskSelectOptions"
            size="small"
            @update:value="(v: string) => (incentiveForm.taskId = v === '__ALL__' ? null : v)"
          />
        </div>
      </div>

      <div v-if="!auditResult" class="py-8">
        <NEmpty
          :description="
            t(
              '配置预算上限与投标池后点击「运行 IR/IC 博弈审计」，生成个体理性与防抬价真实性审计报告',
              'Configure budget limit & bidder pool, then click Run IR/IC Audit to generate truthfulness verification results'
            )
          "
        />
      </div>

      <template v-else>
        <!-- Audit Summary Bar -->
        <div class="flex flex-wrap items-center justify-between gap-2.5 pt-4 border-t border-[var(--crowdos-border)]">
          <div class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
            {{ t('预算', 'Budget') }} B = ¥{{ auditResult.budgetLimit.toFixed(1) }} · {{ t('投标人数', 'Bidders') }} = {{ auditResult.bidderCount }} ·
            {{ t('来源', 'Source') }} = {{ auditResult.source }}
          </div>
          <div class="flex flex-wrap items-center gap-2">
            <GlidingSegmented
              :model-value="chartView"
              :options="chartViewOptions"
              size="sm"
              :aria-label="t('激励审计视图切换', 'Incentive audit chart view')"
              @update:model-value="(val) => (chartView = val as 'interactive' | 'pubsvg')"
            />
            <NButton size="tiny" secondary @click="handleDownloadSvg">
              <template #icon><Download class="w-3 h-3" :stroke-width="1.8" /></template>
              {{ t('下载 SVG', 'Download SVG') }}
            </NButton>
            <NButton size="tiny" type="primary" secondary @click="triggerPaperAnalysis('zh')">
              <template #icon><Sparkles class="w-3 h-3" :stroke-width="1.8" /></template>
              {{ t('AI 解读实验结论', 'AI Paper Insights') }}
            </NButton>
            <NButton size="tiny" secondary @click="triggerPaperAnalysis('en')">
              EN
            </NButton>
          </div>
        </div>

        <!-- IR & DSIC Pass/Fail Audit Cards -->
        <div class="grid grid-cols-1 md:grid-cols-3 gap-4">
          <div
            v-for="m in auditResult.mechanisms"
            :key="m.mechanismName"
            class="p-4 rounded-2xl border space-y-3"
            :class="
              m.incentiveCompatible && m.irSatisfactionRate >= 0.999
                ? 'border-emerald-500/35 bg-emerald-500/[0.04]'
                : 'border-rose-500/35 bg-rose-500/[0.04]'
            "
          >
            <div class="flex items-start justify-between gap-2">
              <div>
                <div class="text-sm font-semibold text-[var(--crowdos-text)]">
                  {{ mechanismNameDisplay(m.mechanismName) }}
                </div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
                  {{ m.mechanismName }}
                </div>
              </div>
              <span
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-semibold shrink-0 border"
                :class="
                  m.incentiveCompatible
                    ? 'bg-emerald-500/10 border-emerald-500/30 text-emerald-700 dark:text-emerald-300'
                    : 'bg-rose-500/10 border-rose-500/30 text-rose-700 dark:text-rose-300'
                "
              >
                <CheckCircle2 v-if="m.incentiveCompatible" class="w-3 h-3" :stroke-width="2" />
                <XCircle v-else class="w-3 h-3" :stroke-width="2" />
                <span>{{ m.incentiveCompatible ? t('DSIC 通过', 'DSIC PASS') : t('非真实对照', 'Non-Truthful') }}</span>
              </span>
            </div>

            <div class="flex flex-wrap gap-1.5">
              <NTag size="tiny" :bordered="false" :type="m.irSatisfactionRate >= 0.999 ? 'success' : 'error'">
                IR {{ (m.irSatisfactionRate * 100).toFixed(0) }}% ({{ m.irSatisfactionRate >= 0.999 ? 'PASS' : 'FAIL' }})
              </NTag>
              <NTag size="tiny" :bordered="false" :type="m.budgetFeasible ? 'success' : 'error'">
                {{ t('预算可行', 'Budget') }} {{ m.budgetFeasible ? 'PASS' : 'FAIL' }}
              </NTag>
              <NTag size="tiny" :bordered="false" type="info" class="crowdos-mono">
                {{ t('最大遗憾', 'Max Regret') }} {{ m.maxTruthfulnessRegret.toFixed(4) }}
              </NTag>
            </div>

            <div class="grid grid-cols-2 gap-2 text-xs crowdos-mono">
              <div class="text-[var(--crowdos-text-muted)]">
                {{ t('胜出人数', 'Winners') }}: <strong class="text-[var(--crowdos-text)]">{{ m.winnerCount }}</strong>
              </div>
              <div class="text-[var(--crowdos-text-muted)]">
                {{ t('总支付', 'Total Pay') }}: <strong class="text-[var(--crowdos-text)]">¥{{ m.totalPayment.toFixed(2) }}</strong>
              </div>
              <div class="text-blue-600 dark:text-blue-400">{{ t('平台效用', 'Platform') }} U₀: {{ m.platformUtility.toFixed(2) }}</div>
              <div class="text-emerald-600 dark:text-emerald-400">{{ t('工人效用', 'Worker') }} Uw: {{ m.totalWorkerUtility.toFixed(2) }}</div>
            </div>

            <p class="text-[11px] text-[var(--crowdos-text-muted)] m-0 leading-relaxed">
              {{ mechanismDesc(m.mechanismName) }}
            </p>
          </div>
        </div>

        <!-- Inline Okabe-Ito SVG Comparison Chart -->
        <div
          v-if="chartView === 'interactive' && incentiveChart"
          class="rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/40 p-4 overflow-x-auto"
        >
          <svg
            :viewBox="`0 0 ${INC_W} ${incentiveChart.svgH}`"
            class="w-full min-w-[520px] h-auto block"
            role="img"
            :aria-label="t('博弈激励机制效用与支付对比图', 'Game-Theoretic Incentive Mechanism Comparison Chart')"
          >
            <g font-size="10.5">
              <rect :x="INC_PAD_L" y="8" width="10" height="10" rx="2.5" fill="#0072B2" />
              <text :x="INC_PAD_L + 14" y="17" fill="#0072B2">{{ t('平台效用 (U₀)', 'Platform Utility (U₀)') }}</text>
              <rect :x="INC_PAD_L + 128" y="8" width="10" height="10" rx="2.5" fill="#009E73" />
              <text :x="INC_PAD_L + 142" y="17" fill="#009E73">{{ t('工人总效用 (Uw)', 'Worker Utility (Uw)') }}</text>
              <rect :x="INC_PAD_L + 266" y="8" width="10" height="10" rx="2.5" fill="#E69F00" />
              <text :x="INC_PAD_L + 280" y="17" fill="#E69F00">{{ t('总支付 (Pay)', 'Total Pay') }}</text>
            </g>

            <g v-for="item in incentiveChart.items" :key="item.m.mechanismName">
              <text
                :x="INC_PAD_L - 12"
                :y="item.y + 18"
                text-anchor="end"
                font-size="11.5"
                font-weight="700"
                fill="currentColor"
                class="text-[var(--crowdos-text)]"
              >
                {{ item.m.mechanismName }}
              </text>
              <text
                :x="INC_PAD_L - 12"
                :y="item.y + 34"
                text-anchor="end"
                font-size="10"
                font-weight="600"
                :fill="item.m.incentiveCompatible ? '#009E73' : '#D55E00'"
              >
                {{
                  item.m.incentiveCompatible
                    ? `IC PASS · IR ${(item.m.irSatisfactionRate * 100).toFixed(0)}%`
                    : `IC FAIL (reg=${item.m.maxTruthfulnessRegret.toFixed(2)})`
                }}
              </text>

              <rect :x="INC_PAD_L" :y="item.y + 3" :width="item.u0W" height="12" rx="3" fill="#0072B2" />
              <text :x="INC_PAD_L + item.u0W + 6" :y="item.y + 13" font-size="10" fill="#0072B2" class="crowdos-mono">
                {{ item.u0.toFixed(2) }}
              </text>

              <rect :x="INC_PAD_L" :y="item.y + 19" :width="item.uwW" height="12" rx="3" fill="#009E73" />
              <text :x="INC_PAD_L + item.uwW + 6" :y="item.y + 29" font-size="10" fill="#009E73" class="crowdos-mono">
                {{ item.uw.toFixed(2) }}
              </text>

              <rect :x="INC_PAD_L" :y="item.y + 35" :width="item.payW" height="12" rx="3" fill="#E69F00" />
              <text :x="INC_PAD_L + item.payW + 6" :y="item.y + 45" font-size="10" fill="#d97706" class="crowdos-mono">
                ¥{{ item.pay.toFixed(2) }}
              </text>
            </g>
          </svg>
        </div>

        <div
          v-else-if="auditResult.svg"
          class="crowdos-svg-stage bg-white rounded-xl p-4 border border-[var(--crowdos-border)]"
          v-html="sanitizeSvg(auditResult.svg)"
        />

        <!-- Right-Aligned Detailed Utility & Payment Table -->
        <div class="overflow-x-auto rounded-xl border border-[var(--crowdos-border)]">
          <table class="w-full text-xs border-collapse">
            <thead>
              <tr class="border-b border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 text-[var(--crowdos-text-muted)]">
                <th class="py-2.5 px-3 text-left font-medium">{{ t('机制名称', 'Mechanism') }}</th>
                <th class="py-2.5 px-3 text-right font-medium">{{ t('中标数', 'Winners') }}</th>
                <th class="py-2.5 px-3 text-right font-medium">{{ t('总支付 (预算利用率)', 'Payment (Util)') }}</th>
                <th class="py-2.5 px-3 text-right font-medium">{{ t('总感知价值', 'Total Value') }}</th>
                <th class="py-2.5 px-3 text-right font-medium">{{ t('平台效用 U₀', 'Platform U₀') }}</th>
                <th class="py-2.5 px-3 text-right font-medium">{{ t('工人总/均效用', 'Worker Sum/Avg') }}</th>
                <th class="py-2.5 px-3 text-right font-medium">{{ t('IR 满足率', 'IR Rate') }}</th>
                <th class="py-2.5 px-3 text-right font-medium">{{ t('最大 IC 遗憾', 'Max IC Regret') }}</th>
                <th class="py-2.5 px-3 text-left font-medium">{{ t('审计结论', 'Verdict') }}</th>
              </tr>
            </thead>
            <tbody class="crowdos-mono">
              <tr
                v-for="m in auditResult.mechanisms"
                :key="`tbl-${m.mechanismName}`"
                class="border-b border-[var(--crowdos-border)] last:border-b-0 hover:bg-[var(--crowdos-surface-muted)]/40"
              >
                <td class="py-2.5 px-3 text-left font-sans font-semibold text-[var(--crowdos-text)]">
                  {{ mechanismNameDisplay(m.mechanismName) }}
                </td>
                <td class="py-2.5 px-3 text-right text-[var(--crowdos-text)]">{{ m.winnerCount }}</td>
                <td class="py-2.5 px-3 text-right text-[var(--crowdos-text)]">
                  ¥{{ m.totalPayment.toFixed(2) }}
                  <span class="text-[var(--crowdos-text-muted)]">({{ (m.budgetUtilization * 100).toFixed(1) }}%)</span>
                </td>
                <td class="py-2.5 px-3 text-right text-[var(--crowdos-text)]">{{ m.totalValue.toFixed(2) }}</td>
                <td class="py-2.5 px-3 text-right text-blue-600 dark:text-blue-400 font-semibold">
                  {{ m.platformUtility.toFixed(2) }}
                </td>
                <td class="py-2.5 px-3 text-right text-emerald-600 dark:text-emerald-400">
                  {{ m.totalWorkerUtility.toFixed(2) }} / {{ m.avgWorkerUtility.toFixed(2) }}
                </td>
                <td class="py-2.5 px-3 text-right text-[var(--crowdos-text)]">
                  {{ (m.irSatisfactionRate * 100).toFixed(1) }}%
                </td>
                <td
                  class="py-2.5 px-3 text-right"
                  :class="m.maxTruthfulnessRegret > 1e-6 ? 'text-rose-600 dark:text-rose-400 font-bold' : 'text-emerald-600 dark:text-emerald-400'"
                >
                  {{ m.maxTruthfulnessRegret.toFixed(5) }}
                </td>
                <td class="py-2.5 px-3 text-left font-sans">
                  <NTag size="tiny" :bordered="false" :type="m.incentiveCompatible ? 'success' : 'error'">
                    {{ m.incentiveCompatible ? t('IR + DSIC 通过', 'IR + DSIC PASS') : t('存在虚报套利', 'Overbid Gain Found') }}
                  </NTag>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <NAlert type="info" :bordered="false" class="text-xs">
          <strong>{{ t('IR（个体理性）', 'IR (Individual Rationality)') }}</strong>{{
            t(
              '：每位中标工人获得报酬 ≥ 真实感知成本（净效用非负）。',
              ': every winning worker receives payment >= true cost (non-negative utility). '
            )
          }}
          <strong>{{ t('IC / DSIC（激励相容真实性）', 'IC / DSIC (Truthfulness)') }}</strong>{{
            t(
              '：固定他人报价后枚举单边虚报乘子，最大偏离遗憾 ≤ 10⁻⁶ 说明工人无法通过虚报抬价获得额外收益。',
              ': unilaterally deviating bids yield max regret <= 1e-6, proving workers cannot profit by misreporting.'
            )
          }}
        </NAlert>
      </template>
    </section>
  </div>
</template>
