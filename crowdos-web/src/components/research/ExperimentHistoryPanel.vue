<script setup lang="ts">
import { computed, onMounted, ref, type Component } from 'vue'
import {
  NButton,
  NEmpty,
  NInput,
  NSpin,
  NTag,
  useMessage
} from 'naive-ui'
import {
  BarChart3,
  ChevronDown,
  ChevronRight,
  Clock,
  Copy,
  Database,
  History,
  Layers,
  RefreshCw,
  Scale,
  Search,
  Shield,
  Sparkles,
  TrendingUp
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type { ExperimentRunRecord } from '@/types/crowdos'
import { formatTimestamp } from './researchUtils'

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

type HistoryFilterKind =
  | 'ALL'
  | 'BENCHMARK'
  | 'SWEEP'
  | 'REAL_DATASET'
  | 'PRIVACY_TRADEOFF'
  | 'INCENTIVE_AUDIT'

const kindFilters = computed<Array<{ key: HistoryFilterKind; label: string; icon: Component }>>(() => [
  { key: 'ALL', label: t('全部留档', 'All Runs'), icon: Layers },
  { key: 'BENCHMARK', label: 'BENCHMARK', icon: BarChart3 },
  { key: 'SWEEP', label: 'SWEEP', icon: TrendingUp },
  { key: 'REAL_DATASET', label: 'REAL_DATASET', icon: Database },
  { key: 'PRIVACY_TRADEOFF', label: 'PRIVACY_TRADEOFF', icon: Shield },
  { key: 'INCENTIVE_AUDIT', label: 'INCENTIVE_AUDIT', icon: Scale }
])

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
    ['scenarioName', t('场景', 'Scenario')],
    ['scenarioSource', t('基准场景', 'Source')],
    ['preset', t('预设', 'Preset')],
    ['datasetId', t('数据集', 'Dataset')],
    ['format', t('格式', 'Format')],
    ['parameter', t('扫描维', 'Dim')],
    ['algorithm', t('算法', 'Algo')],
    ['bestAlgorithm', t('最优算法', 'Best')],
    ['algorithmCount', t('算法数', 'Algos')],
    ['pointCount', t('扫描点', 'Points')],
    ['seedsPerPoint', t('种子/点', 'Seeds/Pt')],
    ['budgetLimit', t('预算¥', 'Budget¥')],
    ['bidderCount', t('投标人', 'Bidders')],
    ['participantCount', t('节点数', 'Nodes')],
    ['taskCount', t('任务数', 'Tasks')],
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
    message.error(err instanceof Error ? err.message : t('加载实验历史留档失败', 'Failed to load experiment history'))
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
    message.success(t(`已复制实验 ${run.runId} JSON 摘要`, `Copied JSON summary for ${run.runId}`))
  } catch {
    message.warning(t('剪贴板未授权', 'Clipboard unavailable'))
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
  <div class="space-y-5">
    <!-- History Header & Filter Deck -->
    <section class="crowdos-surface-card p-5 space-y-4">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="flex items-start gap-2.5">
          <div class="w-8 h-8 rounded-lg bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0 mt-0.5">
            <History class="w-4 h-4" :stroke-width="1.8" />
          </div>
          <div>
            <h3 class="text-[15px] font-semibold tracking-tight text-[var(--crowdos-text)] m-0">
              {{ t('持久化科研实验历史留档', 'Persisted Experiment History') }}
              <span class="ml-1.5 text-xs font-normal crowdos-mono text-[var(--crowdos-text-muted)]">
                H2 · crowdos_experiment_runs
              </span>
            </h3>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                t(
                  '跨场次永久留存多算法横评、参数扫描、真实数据集导入、Geo-DP 权衡与博弈审计结果，支持随时回看与唤醒 CrowdBot 解读',
                  'Cross-campaign persistence for benchmarks, sweeps, dataset imports, Geo-DP tradeoffs, and incentive audits'
                )
              }}
            </p>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <NInput
            v-model:value="searchQuery"
            size="small"
            clearable
            :placeholder="t('搜索标题 / RunID / 场次...', 'Search title / RunID / campaign...')"
            class="w-56"
          >
            <template #prefix>
              <Search class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)]" :stroke-width="1.8" />
            </template>
          </NInput>
          <NButton size="small" secondary :loading="loading" @click="fetchHistory">
            <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            {{ t('刷新留档', 'Refresh') }}
          </NButton>
        </div>
      </div>

      <!-- Restrained Bordered Kind Filter Pills -->
      <div class="flex flex-wrap gap-2">
        <button
          v-for="f in kindFilters"
          :key="f.key"
          type="button"
          class="px-2.5 py-1.5 rounded-lg text-xs border transition-colors inline-flex items-center gap-1.5 cursor-pointer"
          :class="
            activeKind === f.key
              ? 'bg-blue-500/10 border-blue-500/45 text-blue-700 dark:text-blue-300 font-semibold'
              : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] hover:border-blue-500/30 hover:text-[var(--crowdos-text)]'
          "
          @click="activeKind = f.key"
        >
          <component :is="f.icon" class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
          <span>{{ f.label }}</span>
          <span class="crowdos-mono opacity-75">({{ kindCounts[f.key] }})</span>
        </button>
      </div>
    </section>

    <div v-if="loading && runs.length === 0" class="py-12 flex justify-center">
      <NSpin size="medium" />
    </div>

    <section v-else-if="filteredRuns.length === 0" class="crowdos-surface-card p-10">
      <NEmpty
        :description="
          t(
            '暂无匹配的实验历史记录。运行一次多算法横评、参数扫描、Geo-DP 权衡或博弈审计后将自动持久化归档。',
            'No matching experiment runs yet. Run a benchmark, parameter sweep, Geo-DP tradeoff, or incentive audit to archive results.'
          )
        "
      />
    </section>

    <div v-else class="space-y-3">
      <article
        v-for="run in filteredRuns"
        :key="run.runId"
        class="crowdos-surface-card p-4 space-y-3"
      >
        <div class="flex flex-wrap items-start justify-between gap-3">
          <div class="space-y-1.5">
            <div class="flex flex-wrap items-center gap-2">
              <NTag size="small" :type="kindTagType(run.kind)" :bordered="false" class="font-semibold crowdos-mono">
                {{ run.kind }}
              </NTag>
              <strong class="text-sm font-semibold text-[var(--crowdos-text)]">{{ run.title }}</strong>
              <code class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">{{ run.runId }}</code>
              <NTag v-if="run.campaignId" size="tiny" :bordered="false" class="crowdos-mono">
                {{ t('场次', 'Campaign') }} {{ run.campaignId }}
              </NTag>
            </div>
            <div class="inline-flex items-center gap-1.5 text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
              <Clock class="w-3 h-3 shrink-0" :stroke-width="1.8" />
              <span>{{ formatTimestamp(run.createdAt) }}</span>
            </div>
          </div>

          <div class="flex flex-wrap items-center gap-1.5">
            <NButton size="tiny" secondary @click="toggleExpand(run.runId)">
              <template #icon>
                <ChevronDown v-if="expandedIds.includes(run.runId)" class="w-3.5 h-3.5" :stroke-width="1.8" />
                <ChevronRight v-else class="w-3.5 h-3.5" :stroke-width="1.8" />
              </template>
              {{ expandedIds.includes(run.runId) ? t('收起 JSON', 'Hide JSON') : t('展开指标详情', 'Inspect JSON') }}
            </NButton>
            <NButton size="tiny" quaternary @click="copyRunJson(run)">
              <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
              {{ t('复制 JSON', 'Copy JSON') }}
            </NButton>
            <NButton size="tiny" type="primary" secondary @click="askCrowdBotAboutRun(run)">
              <template #icon><Sparkles class="w-3 h-3" :stroke-width="1.8" /></template>
              {{ t('让 CrowdBot 解读该实验', 'Ask CrowdBot') }}
            </NButton>
          </div>
        </div>

        <!-- Extracted Key Metric Chips -->
        <div v-if="extractSummaryChips(run).length > 0" class="flex flex-wrap gap-1.5">
          <span
            v-for="chip in extractSummaryChips(run)"
            :key="`${run.runId}-${chip.label}`"
            class="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-md text-[11px] bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] text-[var(--crowdos-text)]"
          >
            <span class="text-[var(--crowdos-text-muted)]">{{ chip.label }}</span>
            <strong class="crowdos-mono">{{ chip.value }}</strong>
          </span>
        </div>

        <!-- Expandable JSON Viewer -->
        <pre
          v-if="expandedIds.includes(run.runId)"
          class="text-[11px] crowdos-mono p-3.5 rounded-xl bg-[#0d1117] text-sky-200 overflow-x-auto max-h-72 m-0 border border-[var(--crowdos-border)]"
        >{{ JSON.stringify(resolveSummaryObject(run), null, 2) }}</pre>
      </article>
    </div>
  </div>
</template>
