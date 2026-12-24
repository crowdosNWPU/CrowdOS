<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import {
  NButton,
  NCard,
  NEmpty,
  NInput,
  NSpace,
  NSpin,
  NTag,
  useMessage
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { ExperimentRunRecord } from '@/types/crowdos'
import { formatTimestamp } from './researchUtils'

const store = useAppStore()
const message = useMessage()

type HistoryFilterKind =
  | 'ALL'
  | 'BENCHMARK'
  | 'SWEEP'
  | 'REAL_DATASET'
  | 'PRIVACY_TRADEOFF'
  | 'INCENTIVE_AUDIT'

const KIND_FILTERS: Array<{ key: HistoryFilterKind; label: string }> = [
  { key: 'ALL', label: '全部留档' },
  { key: 'BENCHMARK', label: '📊 BENCHMARK' },
  { key: 'SWEEP', label: '📈 SWEEP' },
  { key: 'REAL_DATASET', label: '📂 REAL_DATASET' },
  { key: 'PRIVACY_TRADEOFF', label: '🛡 PRIVACY_TRADEOFF' },
  { key: 'INCENTIVE_AUDIT', label: '⚖️ INCENTIVE_AUDIT' }
]

const loading = ref(false)
const activeKind = ref<HistoryFilterKind>('ALL')
const searchQuery = ref('')
const expandedIds = ref<string[]>([])

const runs = computed<ExperimentRunRecord[]>(() => store.experimentRuns)

function normalizeKindBucket(rawKind?: string | null): string {
  const k = (rawKind ?? '').trim().toUpperCase()
  if (k.includes('BENCHMARK')) return 'BENCHMARK'
  if (k.includes('SWEEP')) return 'SWEEP'
  if (k.includes('DATASET')) return 'REAL_DATASET'
  if (k.includes('PRIVACY') || k.includes('TRADEOFF')) return 'PRIVACY_TRADEOFF'
  if (k.includes('INCENTIVE')) return 'INCENTIVE_AUDIT'
  return k || 'OTHER'
}

function kindTagType(rawKind?: string | null): 'info' | 'success' | 'warning' | 'error' | 'default' {
  const b = normalizeKindBucket(rawKind)
  if (b === 'BENCHMARK') return 'info'
  if (b === 'SWEEP') return 'success'
  if (b === 'PRIVACY_TRADEOFF') return 'warning'
  if (b === 'INCENTIVE_AUDIT') return 'error'
  return 'default'
}

const filteredRuns = computed<ExperimentRunRecord[]>(() => {
  const q = searchQuery.value.trim().toLowerCase()
  return runs.value.filter((run) => {
    if (activeKind.value !== 'ALL' && normalizeKindBucket(run.kind) !== activeKind.value) {
      return false
    }
    if (!q) return true
    const hay = `${run.title} ${run.runId} ${run.kind} ${run.campaignId ?? ''}`.toLowerCase()
    return hay.includes(q)
  })
})

const kindCounts = computed<Record<HistoryFilterKind, number>>(() => {
  const counts: Record<HistoryFilterKind, number> = {
    ALL: runs.value.length,
    BENCHMARK: 0,
    SWEEP: 0,
    REAL_DATASET: 0,
    PRIVACY_TRADEOFF: 0,
    INCENTIVE_AUDIT: 0
  }
  for (const r of runs.value) {
    const b = normalizeKindBucket(r.kind)
    if (b in counts) {
      counts[b as HistoryFilterKind] += 1
    }
  }
  return counts
})

function resolveSummaryObject(run: ExperimentRunRecord): Record<string, unknown> {
  if (run.summary && typeof run.summary === 'object' && Object.keys(run.summary).length > 0) {
    return run.summary
  }
  if (run.summaryJson) {
    try {
      const parsed = JSON.parse(run.summaryJson) as unknown
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return parsed as Record<string, unknown>
      }
    } catch {
      // Ignore malformed JSON
    }
  }
  return {}
}

function extractSummaryChips(run: ExperimentRunRecord): Array<{ label: string; value: string }> {
  const obj = resolveSummaryObject(run)
  const chips: Array<{ label: string; value: string }> = []
  const priorityKeys: Array<[string, string]> = [
    ['scenarioName', '场景'],
    ['scenarioSource', '基准场景'],
    ['preset', '预设'],
    ['datasetId', '数据集'],
    ['format', '格式'],
    ['parameter', '扫描维'],
    ['algorithm', '算法'],
    ['bestAlgorithm', '最优算法'],
    ['algorithmCount', '算法数'],
    ['pointCount', '扫描点'],
    ['seedsPerPoint', '种子/点'],
    ['budgetLimit', '预算¥'],
    ['bidderCount', '投标人'],
    ['participantCount', '节点数'],
    ['taskCount', '任务数'],
    ['epsilon', 'ε']
  ]
  for (const [k, label] of priorityKeys) {
    const v = obj[k]
    if (v !== undefined && v !== null && v !== '') {
      const formatted = typeof v === 'number' ? String(Number(v.toFixed(3))) : String(v)
      chips.push({ label, value: formatted })
    }
    if (chips.length >= 6) break
  }
  if (chips.length === 0) {
    for (const [k, v] of Object.entries(obj)) {
      if (v !== undefined && v !== null && typeof v !== 'object') {
        chips.push({ label: k, value: String(v) })
      }
      if (chips.length >= 5) break
    }
  }
  return chips
}

function toggleExpand(runId: string): void {
  const idx = expandedIds.value.indexOf(runId)
  if (idx >= 0) expandedIds.value.splice(idx, 1)
  else expandedIds.value.push(runId)
}

async function fetchHistory(): Promise<void> {
  loading.value = true
  try {
    const list = await crowdosApi.listExperimentRuns({ limit: 100 })
    store.experimentRuns = list ?? []
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载实验历史留档失败')
  } finally {
    loading.value = false
  }
}

async function copyRunJson(run: ExperimentRunRecord): Promise<void> {
  const payload = JSON.stringify(
    {
      runId: run.runId,
      campaignId: run.campaignId,
      kind: run.kind,
      title: run.title,
      createdAt: formatTimestamp(run.createdAt),
      summary: resolveSummaryObject(run)
    },
    null,
    2
  )
  try {
    await navigator.clipboard.writeText(payload)
    message.success(`已复制实验 ${run.runId} JSON 摘要`)
  } catch {
    message.warning('剪贴板未授权')
  }
}

function askCrowdBotAboutRun(run: ExperimentRunRecord): void {
  const summaryObj = resolveSummaryObject(run)
  const rawJson = JSON.stringify(summaryObj)
  const truncated = rawJson.length > 1000 ? `${rawJson.slice(0, 1000)}...` : rawJson
  const prompt = [
    `请作为 CrowdOS 科研助手深入解读以下持久化的历史实验留档：`,
    `- 实验编号：${run.runId}`,
    `- 实验类型：${run.kind}`,
    `- 实验标题：${run.title}`,
    `- 记录时间：${formatTimestamp(run.createdAt)}`,
    `- 关键指标摘要：${truncated}`,
    `请帮我总结核心性能结论、分析优劣原因，并给出下一步可做的对照或参数扫描建议。`
  ].join('\n')
  store.openCrowdBotWithPrompt(prompt)
}

onMounted(() => {
  void fetchHistory()
})
</script>

<template>
  <div class="space-y-4">
    <NCard size="small" class="rounded-xl">
      <div class="space-y-3">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div>
            <h3 class="text-sm font-bold m-0">🗂️ 持久化科研实验历史留档 (H2 · crowdos_experiment_runs)</h3>
            <p class="text-xs text-slate-500 dark:text-slate-400 m-0 mt-0.5">
              跨场次永久留存多算法横评、参数扫描、真实数据集导入、Geo-DP 权衡与博弈审计结果，支持随时回看与一键唤醒 CrowdBot 解读
            </p>
          </div>
          <NSpace :size="8" align="center">
            <NInput
              v-model:value="searchQuery"
              size="small"
              clearable
              placeholder="搜索标题 / RunID / 场次..."
              class="w-56"
            />
            <NButton size="small" secondary :loading="loading" @click="fetchHistory">
              🔄 刷新留档
            </NButton>
          </NSpace>
        </div>

        <!-- Kind Filter Pills -->
        <div class="flex flex-wrap gap-1.5">
          <button
            v-for="f in KIND_FILTERS"
            :key="f.key"
            type="button"
            class="px-2.5 py-1 rounded-full text-xs border transition-colors"
            :class="
              activeKind === f.key
                ? 'bg-sky-600 text-white border-sky-500 font-medium'
                : 'border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:border-sky-400'
            "
            @click="activeKind = f.key"
          >
            {{ f.label }}
            <span class="ml-1 opacity-75 crowdos-mono">({{ kindCounts[f.key] }})</span>
          </button>
        </div>
      </div>
    </NCard>

    <div v-if="loading && runs.length === 0" class="py-12 flex justify-center">
      <NSpin size="medium" />
    </div>

    <NEmpty
      v-else-if="filteredRuns.length === 0"
      description="暂无匹配的实验历史记录。运行一次多算法横评、参数扫描、Geo-DP 权衡或博弈审计后将自动持久化归档。"
      class="py-12"
    />

    <div v-else class="space-y-2.5">
      <NCard
        v-for="run in filteredRuns"
        :key="run.runId"
        size="small"
        class="rounded-xl border border-slate-200/80 dark:border-slate-800"
      >
        <div class="space-y-2.5">
          <div class="flex flex-wrap items-start justify-between gap-2">
            <div class="space-y-1">
              <div class="flex flex-wrap items-center gap-2">
                <NTag size="small" :type="kindTagType(run.kind)" round class="font-semibold">
                  {{ run.kind }}
                </NTag>
                <strong class="text-sm text-slate-900 dark:text-slate-100">{{ run.title }}</strong>
                <code class="text-[11px] crowdos-mono text-slate-400">{{ run.runId }}</code>
                <NTag v-if="run.campaignId" size="tiny" :bordered="false" class="crowdos-mono">
                  场次 {{ run.campaignId }}
                </NTag>
              </div>
              <div class="text-[11px] text-slate-500 crowdos-mono">
                🕒 {{ formatTimestamp(run.createdAt) }}
              </div>
            </div>

            <NSpace :size="6" :wrap="true">
              <NButton size="tiny" secondary @click="toggleExpand(run.runId)">
                {{ expandedIds.includes(run.runId) ? '▾ 收起 JSON' : '▸ 展开指标详情' }}
              </NButton>
              <NButton size="tiny" quaternary @click="copyRunJson(run)">
                📋 复制 JSON
              </NButton>
              <NButton size="tiny" type="primary" @click="askCrowdBotAboutRun(run)">
                🤖 让 CrowdBot 解读该实验
              </NButton>
            </NSpace>
          </div>

          <!-- Extracted Key Metric Chips -->
          <div v-if="extractSummaryChips(run).length > 0" class="flex flex-wrap gap-1.5">
            <span
              v-for="chip in extractSummaryChips(run)"
              :key="`${run.runId}-${chip.label}`"
              class="inline-flex items-center gap-1 px-2 py-0.5 rounded-md text-[11px] bg-slate-100 dark:bg-slate-800/80 text-slate-700 dark:text-slate-200"
            >
              <span class="text-slate-500 dark:text-slate-400">{{ chip.label }}:</span>
              <strong class="crowdos-mono">{{ chip.value }}</strong>
            </span>
          </div>

          <!-- Expandable JSON / Metric Summary Card -->
          <pre
            v-if="expandedIds.includes(run.runId)"
            class="text-[11px] crowdos-mono p-3 rounded-lg bg-slate-950 text-sky-200 overflow-x-auto max-h-72 m-0 border border-slate-800"
          >{{ JSON.stringify(resolveSummaryObject(run), null, 2) }}</pre>
        </div>
      </NCard>
    </div>
  </div>
</template>
