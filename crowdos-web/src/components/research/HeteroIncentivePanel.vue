<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NEmpty,
  NInputNumber,
  NSelect,
  NSpace,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import {
  NODE_TYPE_LABELS,
  type IncentiveEvaluateResponse,
  type NodeType
} from '@/types/crowdos'
import {
  buildCompactPayload,
  downloadTextFile,
  INCENTIVE_MECHANISM_LABELS,
  sanitizeSvg,
  type PaperAnalysisContext
} from './researchUtils'

const emit = defineEmits<{
  (e: 'open-analysis', ctx: PaperAnalysisContext, lang?: 'zh' | 'en'): void
}>()

const store = useAppStore()
const message = useMessage()

// Heterogeneous fleet filter & actions
const nodeTypeFilter = ref<'ALL' | NodeType>('ALL')
const rechargingId = ref<string | null>(null)
const spawningType = ref<NodeType | null>(null)

// Incentive audit form & result
const runningAudit = ref(false)
const auditResult = ref<IncentiveEvaluateResponse | null>(null)
const chartView = ref<'interactive' | 'pubsvg'>('interactive')

const incentiveForm = reactive({
  budgetLimit: 60,
  source: 'current' as 'current' | 'synthetic',
  participantCount: 12,
  seed: 42,
  taskId: null as string | null
})

const sourceOptions: SelectOption[] = [
  { label: '优先使用当前仿真地图节点', value: 'current' },
  { label: '确定性合成异构投标池', value: 'synthetic' }
]

const taskSelectOptions = computed<SelectOption[]>(() => [
  { label: '全部任务综合估值 (默认)', value: '__ALL__' },
  ...store.tasks.map((t) => ({
    label: `${t.title} (${t.id})`,
    value: t.id
  }))
])

interface NodeTypeStat {
  nodeType: NodeType
  label: string
  icon: string
  color: string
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
    const meta = NODE_TYPE_LABELS[nt]
    const list = store.participants.filter((p) => (p.nodeType || 'HUMAN') === nt)
    const count = list.length
    const avg = (fn: (p: (typeof list)[number]) => number) =>
      count === 0 ? 0 : list.reduce((sum, p) => sum + fn(p), 0) / count

    const allowedTaskCount = store.tasks.filter(
      (t) => !t.allowedNodeTypes?.length || t.allowedNodeTypes.includes(nt)
    ).length
    const memberIds = new Set(list.map((p) => p.id))
    const coveredTaskCount = store.tasks.filter((t) =>
      t.assignedParticipantIds?.some((pid) => memberIds.has(pid))
    ).length

    return {
      nodeType: nt,
      label: meta.label,
      icon: meta.icon,
      color: meta.color,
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
  const assignedTasks = store.tasks.filter((t) => (t.assignedParticipantIds?.length ?? 0) > 0).length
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

// Inline SVG Grouped Bar Chart for Incentive Mechanisms
const INC_W = 680
const INC_PAD_L = 185
const INC_PAD_R = 72
const INC_TOP = 30
const INC_ROW_H = 56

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
  const svgH = INC_TOP + mechs.length * INC_ROW_H + 28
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

function mechanismZh(name: string): string {
  return INCENTIVE_MECHANISM_LABELS[name]?.zh ?? name
}

function mechanismDesc(name: string): string {
  return INCENTIVE_MECHANISM_LABELS[name]?.desc ?? '博弈论逆向拍卖/标价激励机制'
}

async function handleRecharge(participantId: string, name: string): Promise<void> {
  rechargingId.value = participantId
  try {
    await crowdosApi.rechargeParticipant(participantId, 100)
    await store.refreshSnapshot()
    message.success(`已将 ${name} 电量充满至 100%`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '节点充电失败')
  } finally {
    rechargingId.value = null
  }
}

async function handleQuickSpawn(nodeType: NodeType): Promise<void> {
  spawningType.value = nodeType
  try {
    const spawned = await crowdosApi.spawnWorkers({ count: 3, nodeType })
    await Promise.all([store.refreshSnapshot(), store.refreshPrivacy()])
    message.success(`已快速注入 ${spawned.length} 个 ${NODE_TYPE_LABELS[nodeType].label}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '注入异构节点失败')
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
      `IR/IC 博弈激励审计完成：共对比 ${auditResult.value.mechanisms.length} 种机制 (${auditResult.value.bidderCount} 名投标者)`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '运行博弈激励审计失败')
  } finally {
    runningAudit.value = false
  }
}

function handleDownloadSvg(): void {
  const svg = auditResult.value?.svg ?? ''
  if (downloadTextFile(svg, `crowdos-incentive-audit-B${incentiveForm.budgetLimit}.svg`, 'image/svg+xml;charset=utf-8')) {
    message.success('已导出博弈激励对比 SVG')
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
  <div class="space-y-4">
    <!-- Section A: Heterogeneous Node Breakdown (HUMAN / UAV / VEHICLE) -->
    <NCard size="small" class="rounded-xl">
      <div class="space-y-3">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 class="text-sm font-bold m-0">🚁 人-机-物异构协同节点剖析 (HUMAN · UAV · VEHICLE)</h3>
            <p class="text-xs text-slate-500 dark:text-slate-400 m-0 mt-0.5">
              实时监控三类异构节点的电量健康度、单位距离能耗、报价成本与任务覆盖率
            </p>
          </div>
          <NSpace :size="6" :wrap="true" align="center">
            <NTag size="small" type="info" :bordered="false" class="crowdos-mono">
              任务覆盖 {{ fleetSummary.assignedTasks }}/{{ fleetSummary.totalTasks }} ({{ fleetSummary.coveragePct.toFixed(0) }}%)
            </NTag>
            <NTag size="small" :bordered="false" class="crowdos-mono">
              池总报价 ¥{{ fleetSummary.totalBid.toFixed(1) }}
            </NTag>
            <NButton
              size="tiny"
              secondary
              :loading="spawningType === 'UAV'"
              @click="handleQuickSpawn('UAV')"
            >
              +3 🚁 UAV
            </NButton>
            <NButton
              size="tiny"
              secondary
              :loading="spawningType === 'VEHICLE'"
              @click="handleQuickSpawn('VEHICLE')"
            >
              +3 🚗 车载
            </NButton>
          </NSpace>
        </div>

        <!-- 3 Node-Type KPI Cards -->
        <div class="grid grid-cols-1 md:grid-cols-3 gap-3">
          <div
            v-for="stat in heteroStats"
            :key="stat.nodeType"
            class="p-3 rounded-xl border border-slate-200 dark:border-slate-700/80 bg-slate-50/70 dark:bg-slate-900/40 space-y-2.5"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2">
                <span class="text-lg">{{ stat.icon }}</span>
                <div>
                  <div class="text-xs font-bold">{{ stat.label }}</div>
                  <div class="text-[11px] text-slate-500 crowdos-mono">{{ stat.nodeType }}</div>
                </div>
              </div>
              <div class="text-right">
                <div class="text-base font-bold crowdos-mono" :style="{ color: stat.color }">
                  {{ stat.count }} <span class="text-[11px] font-normal text-slate-500">节点</span>
                </div>
                <div class="text-[11px] text-slate-400 crowdos-mono">
                  占比 {{ stat.sharePct.toFixed(0) }}%
                </div>
              </div>
            </div>

            <!-- Battery Bar -->
            <div class="space-y-1">
              <div class="flex items-center justify-between text-[11px]">
                <span class="text-slate-500">平均电量</span>
                <span class="crowdos-mono font-semibold">
                  {{ stat.avgBattery.toFixed(0) }}%
                  <span v-if="stat.lowBatteryCount > 0" class="text-rose-500 ml-1">
                    ({{ stat.lowBatteryCount }} 低电)
                  </span>
                </span>
              </div>
              <div class="h-1.5 w-full rounded-full bg-slate-200 dark:bg-slate-800 overflow-hidden">
                <div
                  class="h-full rounded-full transition-all"
                  :style="{
                    width: `${Math.min(100, Math.max(0, stat.avgBattery))}%`,
                    backgroundColor:
                      stat.avgBattery < 30 ? '#f43f5e' : stat.avgBattery < 60 ? '#f59e0b' : stat.color
                  }"
                />
              </div>
            </div>

            <!-- Energy / Mobility / Cost / Coverage KPIs -->
            <div class="grid grid-cols-2 gap-1.5 text-[11px] crowdos-mono text-slate-600 dark:text-slate-300">
              <div>航速: {{ stat.avgSpeed.toFixed(0) }} · 感知: {{ stat.avgSensingRadius.toFixed(0) }}</div>
              <div>能耗: {{ stat.avgEnergyPerDist.toFixed(2) }}/距</div>
              <div>均报价: ¥{{ stat.avgBidCost.toFixed(1) }}</div>
              <div>覆盖任务: {{ stat.coveredTaskCount }}/{{ stat.allowedTaskCount }}</div>
            </div>
          </div>
        </div>

        <!-- Compact Fleet Table with Quick Recharge -->
        <div v-if="store.participants.length > 0" class="space-y-2 pt-1">
          <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
            <span class="font-medium text-slate-600 dark:text-slate-300">
              异构节点明细（点击可一键充满电量）
            </span>
            <div class="flex gap-1.5">
              <button
                v-for="tab in (['ALL', 'HUMAN', 'UAV', 'VEHICLE'] as const)"
                :key="tab"
                type="button"
                class="px-2 py-0.5 rounded-md border text-[11px]"
                :class="
                  nodeTypeFilter === tab
                    ? 'bg-sky-600 text-white border-sky-500'
                    : 'border-slate-200 dark:border-slate-700 text-slate-500'
                "
                @click="nodeTypeFilter = tab"
              >
                {{ tab === 'ALL' ? `全部 (${store.participants.length})` : NODE_TYPE_LABELS[tab].label }}
              </button>
            </div>
          </div>

          <div class="overflow-x-auto max-h-52 overflow-y-auto border border-slate-200/80 dark:border-slate-800 rounded-lg">
            <table class="w-full text-xs text-left border-collapse">
              <thead class="sticky top-0 bg-slate-50 dark:bg-slate-900 z-10">
                <tr class="border-b border-slate-200 dark:border-slate-700 text-slate-500">
                  <th class="py-1.5 px-2">节点</th>
                  <th class="py-1.5 px-2">类型</th>
                  <th class="py-1.5 px-2">电量</th>
                  <th class="py-1.5 px-2">能耗/距</th>
                  <th class="py-1.5 px-2">报价</th>
                  <th class="py-1.5 px-2">已派任务</th>
                  <th class="py-1.5 px-2 text-right">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="p in filteredParticipants.slice(0, 30)"
                  :key="p.id"
                  class="border-b border-slate-100 dark:border-slate-800/70"
                >
                  <td class="py-1.5 px-2 font-medium">
                    {{ p.name }}
                    <NTag v-if="p.malicious" size="tiny" type="error" :bordered="false" class="ml-1">恶意</NTag>
                  </td>
                  <td class="py-1.5 px-2">
                    <NTag size="tiny" :bordered="false">
                      {{ NODE_TYPE_LABELS[p.nodeType]?.icon }} {{ p.nodeType }}
                    </NTag>
                  </td>
                  <td
                    class="py-1.5 px-2 crowdos-mono font-semibold"
                    :class="p.batteryLevel < 30 ? 'text-rose-500' : p.batteryLevel < 60 ? 'text-amber-500' : 'text-emerald-500'"
                  >
                    {{ Math.round(p.batteryLevel) }}%
                  </td>
                  <td class="py-1.5 px-2 crowdos-mono">{{ p.energyPerDistance.toFixed(2) }}</td>
                  <td class="py-1.5 px-2 crowdos-mono">¥{{ p.bidCost.toFixed(1) }}</td>
                  <td class="py-1.5 px-2 crowdos-mono">{{ p.assignedTaskIds.length }}</td>
                  <td class="py-1.5 px-2 text-right">
                    <NButton
                      size="tiny"
                      :type="p.batteryLevel < 30 ? 'warning' : 'default'"
                      secondary
                      :loading="rechargingId === p.id"
                      @click="handleRecharge(p.id, p.name)"
                    >
                      ⚡ 充电
                    </NButton>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </NCard>

    <!-- Section B: Stackelberg / Myerson / FirstPrice IR-IC Incentive Audit -->
    <NCard size="small" class="rounded-xl">
      <div class="space-y-4">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 class="text-sm font-bold m-0">⚖️ Stackelberg / Myerson 博弈激励与 IR-IC 真实性审计</h3>
            <p class="text-xs text-slate-500 dark:text-slate-400 m-0 mt-0.5">
              同台对比 Stackelberg 标价、PrivacyTruthfulAuction 临界支付与 FirstPriceBaseline 对照组的个体理性 (IR) 及防抬价激励相容性 (DSIC/IC)
            </p>
          </div>
          <NButton
            type="primary"
            size="small"
            :loading="runningAudit"
            @click="handleRunIncentiveAudit"
          >
            ⚖️ 运行 IR/IC 博弈审计
          </NButton>
        </div>

        <!-- Audit Parameters -->
        <div class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-12 gap-2.5">
          <div class="lg:col-span-3">
            <label class="block text-[11px] text-slate-500 mb-1">平台激励预算上限 (¥)</label>
            <NInputNumber v-model:value="incentiveForm.budgetLimit" size="small" :min="5" :max="10000" :step="10" />
          </div>
          <div class="lg:col-span-3">
            <label class="block text-[11px] text-slate-500 mb-1">投标参与者来源</label>
            <NSelect v-model:value="incentiveForm.source" :options="sourceOptions" size="small" />
          </div>
          <div class="lg:col-span-2">
            <label class="block text-[11px] text-slate-500 mb-1">合成/回退人数</label>
            <NInputNumber v-model:value="incentiveForm.participantCount" size="small" :min="3" :max="100" />
          </div>
          <div class="lg:col-span-2">
            <label class="block text-[11px] text-slate-500 mb-1">随机种子</label>
            <NInputNumber v-model:value="incentiveForm.seed" size="small" :min="1" />
          </div>
          <div class="lg:col-span-2">
            <label class="block text-[11px] text-slate-500 mb-1">目标任务估值</label>
            <NSelect
              :value="incentiveForm.taskId ?? '__ALL__'"
              :options="taskSelectOptions"
              size="small"
              @update:value="(v: string) => (incentiveForm.taskId = v === '__ALL__' ? null : v)"
            />
          </div>
        </div>

        <NEmpty
          v-if="!auditResult"
          description="配置预算上限与投标池后点击「运行 IR/IC 博弈审计」，生成个体理性与防抬价真实性审计报告"
          class="py-8"
        />

        <template v-else>
          <!-- Audit Summary Bar -->
          <div class="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-slate-200 dark:border-slate-800">
            <div class="text-xs text-slate-500 crowdos-mono">
              预算 B = ¥{{ auditResult.budgetLimit.toFixed(1) }} · 投标人数 = {{ auditResult.bidderCount }} ·
              数据来源 = {{ auditResult.source }}
            </div>
            <NSpace :size="6" :wrap="true">
              <div class="inline-flex rounded-md border border-slate-200 dark:border-slate-700 overflow-hidden text-[11px]">
                <button
                  type="button"
                  class="px-2 py-0.5"
                  :class="chartView === 'interactive' ? 'bg-sky-600 text-white' : 'text-slate-500'"
                  @click="chartView = 'interactive'"
                >
                  交互对比图
                </button>
                <button
                  type="button"
                  class="px-2 py-0.5"
                  :class="chartView === 'pubsvg' ? 'bg-sky-600 text-white' : 'text-slate-500'"
                  @click="chartView = 'pubsvg'"
                >
                  出版级 SVG
                </button>
              </div>
              <NButton size="tiny" secondary @click="handleDownloadSvg">🖼 下载 SVG</NButton>
              <NButton size="tiny" type="primary" @click="triggerPaperAnalysis('zh')">
                📝 AI 论文结论 (中)
              </NButton>
              <NButton size="tiny" type="primary" secondary @click="triggerPaperAnalysis('en')">
                📝 AI (EN)
              </NButton>
            </NSpace>
          </div>

          <!-- IR & IC Pass/Fail Audit Cards -->
          <div class="grid grid-cols-1 md:grid-cols-3 gap-3">
            <div
              v-for="m in auditResult.mechanisms"
              :key="m.mechanismName"
              class="p-3.5 rounded-xl border space-y-2.5"
              :class="
                m.incentiveCompatible && m.irSatisfactionRate >= 0.999
                  ? 'border-emerald-300/80 dark:border-emerald-800/60 bg-emerald-50/40 dark:bg-emerald-950/20'
                  : 'border-rose-300/80 dark:border-rose-800/60 bg-rose-50/40 dark:bg-rose-950/20'
              "
            >
              <div class="flex items-start justify-between gap-2">
                <div>
                  <div class="text-sm font-bold">{{ mechanismZh(m.mechanismName) }}</div>
                  <div class="text-[11px] text-slate-500 crowdos-mono">{{ m.mechanismName }}</div>
                </div>
                <NTag
                  size="small"
                  round
                  :type="m.incentiveCompatible ? 'success' : 'error'"
                  class="font-semibold shrink-0"
                >
                  {{ m.incentiveCompatible ? '✅ DSIC 通过' : '❌ 非真实对照' }}
                </NTag>
              </div>

              <div class="flex flex-wrap gap-1.5">
                <NTag size="tiny" :type="m.irSatisfactionRate >= 0.999 ? 'success' : 'error'">
                  IR {{ (m.irSatisfactionRate * 100).toFixed(0) }}% ({{ m.irSatisfactionRate >= 0.999 ? 'PASS' : 'FAIL' }})
                </NTag>
                <NTag size="tiny" :type="m.budgetFeasible ? 'success' : 'error'">
                  预算可行 {{ m.budgetFeasible ? 'PASS' : 'FAIL' }}
                </NTag>
                <NTag size="tiny" type="info" class="crowdos-mono">
                  最大遗憾 {{ m.maxTruthfulnessRegret.toFixed(4) }}
                </NTag>
              </div>

              <div class="grid grid-cols-2 gap-1.5 text-xs crowdos-mono">
                <div>胜出人数: <strong>{{ m.winnerCount }}</strong></div>
                <div>总支付: <strong>¥{{ m.totalPayment.toFixed(2) }}</strong></div>
                <div class="text-sky-600 dark:text-sky-400">平台效用 U₀: {{ m.platformUtility.toFixed(2) }}</div>
                <div class="text-emerald-600 dark:text-emerald-400">工人效用 Uw: {{ m.totalWorkerUtility.toFixed(2) }}</div>
              </div>

              <p class="text-[11px] text-slate-500 dark:text-slate-400 m-0 leading-relaxed">
                {{ mechanismDesc(m.mechanismName) }}
              </p>
            </div>
          </div>

          <!-- Inline SVG Comparison Chart -->
          <div
            v-if="chartView === 'interactive' && incentiveChart"
            class="rounded-xl border border-slate-200 dark:border-slate-800 bg-white dark:bg-slate-950 p-3 overflow-x-auto"
          >
            <svg
              :viewBox="`0 0 ${INC_W} ${incentiveChart.svgH}`"
              class="w-full min-w-[520px] h-auto block"
              role="img"
              aria-label="博弈激励机制效用与支付对比图"
            >
              <g font-size="10.5">
                <rect :x="INC_PAD_L" y="8" width="10" height="10" rx="2" fill="#0072B2" />
                <text :x="INC_PAD_L + 14" y="17" fill="#0072B2">平台效用 (U₀)</text>
                <rect :x="INC_PAD_L + 110" y="8" width="10" height="10" rx="2" fill="#009E73" />
                <text :x="INC_PAD_L + 124" y="17" fill="#009E73">工人总效用 (Uw)</text>
                <rect :x="INC_PAD_L + 235" y="8" width="10" height="10" rx="2" fill="#E69F00" />
                <text :x="INC_PAD_L + 249" y="17" fill="#E69F00">总支付 (Pay)</text>
              </g>

              <g v-for="item in incentiveChart.items" :key="item.m.mechanismName">
                <text
                  :x="INC_PAD_L - 12"
                  :y="item.y + 18"
                  text-anchor="end"
                  font-size="11.5"
                  font-weight="700"
                  fill="currentColor"
                  class="text-slate-800 dark:text-slate-100"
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

                <rect :x="INC_PAD_L" :y="item.y + 3" :width="item.u0W" height="12" rx="2" fill="#0072B2" />
                <text :x="INC_PAD_L + item.u0W + 6" :y="item.y + 13" font-size="10" fill="#0072B2" class="crowdos-mono">
                  {{ item.u0.toFixed(2) }}
                </text>

                <rect :x="INC_PAD_L" :y="item.y + 19" :width="item.uwW" height="12" rx="2" fill="#009E73" />
                <text :x="INC_PAD_L + item.uwW + 6" :y="item.y + 29" font-size="10" fill="#009E73" class="crowdos-mono">
                  {{ item.uw.toFixed(2) }}
                </text>

                <rect :x="INC_PAD_L" :y="item.y + 35" :width="item.payW" height="12" rx="2" fill="#E69F00" />
                <text :x="INC_PAD_L + item.payW + 6" :y="item.y + 45" font-size="10" fill="#d97706" class="crowdos-mono">
                  ¥{{ item.pay.toFixed(2) }}
                </text>
              </g>
            </svg>
          </div>

          <div
            v-else-if="auditResult.svg"
            class="crowdos-svg-stage bg-white rounded-xl p-3 border border-slate-200"
            v-html="sanitizeSvg(auditResult.svg)"
          />

          <!-- Detailed Utility & Payment Table -->
          <div class="overflow-x-auto">
            <table class="w-full text-xs text-left border-collapse">
              <thead>
                <tr class="border-b border-slate-200 dark:border-slate-700 text-slate-500">
                  <th class="py-2 px-2">机制名称</th>
                  <th class="py-2 px-2">中标数</th>
                  <th class="py-2 px-2">总支付 (预算利用率)</th>
                  <th class="py-2 px-2">总感知价值</th>
                  <th class="py-2 px-2">平台效用 U₀</th>
                  <th class="py-2 px-2">工人总/均效用</th>
                  <th class="py-2 px-2">IR 满足率</th>
                  <th class="py-2 px-2">最大 IC 遗憾</th>
                  <th class="py-2 px-2">审计结论</th>
                </tr>
              </thead>
              <tbody class="crowdos-mono">
                <tr
                  v-for="m in auditResult.mechanisms"
                  :key="`tbl-${m.mechanismName}`"
                  class="border-b border-slate-100 dark:border-slate-800/70"
                >
                  <td class="py-2 px-2 font-sans font-semibold">{{ mechanismZh(m.mechanismName) }}</td>
                  <td class="py-2 px-2">{{ m.winnerCount }}</td>
                  <td class="py-2 px-2">
                    ¥{{ m.totalPayment.toFixed(2) }}
                    <span class="text-slate-400">({{ (m.budgetUtilization * 100).toFixed(1) }}%)</span>
                  </td>
                  <td class="py-2 px-2">{{ m.totalValue.toFixed(2) }}</td>
                  <td class="py-2 px-2 text-sky-500 font-semibold">{{ m.platformUtility.toFixed(2) }}</td>
                  <td class="py-2 px-2 text-emerald-500">
                    {{ m.totalWorkerUtility.toFixed(2) }} / {{ m.avgWorkerUtility.toFixed(2) }}
                  </td>
                  <td class="py-2 px-2">{{ (m.irSatisfactionRate * 100).toFixed(1) }}%</td>
                  <td class="py-2 px-2" :class="m.maxTruthfulnessRegret > 1e-6 ? 'text-rose-500 font-bold' : 'text-emerald-500'">
                    {{ m.maxTruthfulnessRegret.toFixed(5) }}
                  </td>
                  <td class="py-2 px-2 font-sans">
                    <NTag size="tiny" :type="m.incentiveCompatible ? 'success' : 'error'">
                      {{ m.incentiveCompatible ? 'IR + DSIC 通过' : '存在虚报套利' }}
                    </NTag>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <NAlert type="info" :bordered="false" class="text-xs">
            <strong>IR（个体理性）</strong>：每位中标工人获得报酬 ≥ 真实感知成本（净效用非负）。
            <strong>IC / DSIC（激励相容真实性）</strong>：固定他人报价后枚举单边虚报乘子，最大偏离遗憾 ≤ 10⁻⁶ 说明工人无法通过虚报抬价获得额外收益。
          </NAlert>
        </template>
      </div>
    </NCard>
  </div>
</template>
