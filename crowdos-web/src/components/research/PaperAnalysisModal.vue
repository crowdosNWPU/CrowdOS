<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NCollapse,
  NCollapseItem,
  NModal,
  NSpin,
  NTag,
  useMessage
} from 'naive-ui'
import {
  Bookmark,
  BookOpen,
  Calculator,
  CheckCircle2,
  Copy,
  Download,
  FileCode2,
  FileText,
  Search,
  Sparkles
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type { ExperimentAnalysisResponse } from '@/types/crowdos'
import { downloadTextFile, type PaperAnalysisContext } from './researchUtils'

const props = defineProps<{
  show: boolean
  context: PaperAnalysisContext | null
  initialLanguage?: 'zh' | 'en'
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const language = ref<'zh' | 'en'>(props.initialLanguage ?? 'zh')
const loading = ref(false)
const errorText = ref('')
const result = ref<ExperimentAnalysisResponse | null>(null)

const langOptions: SegmentedOption[] = [
  { value: 'zh', label: '中文' },
  { value: 'en', label: 'EN' }
]

const sourceBadgeLabel = computed(() => {
  const key = (result.value?.sourceType || props.context?.sourceType || 'LIVE_SNAPSHOT').toUpperCase()
  const map: Record<string, string> = {
    BENCHMARK: t('多算法横评 (BENCHMARK)', 'Multi-Algorithm Benchmark'),
    SWEEP: t('参数敏感性扫描 (SWEEP)', 'Parameter Sweep'),
    INCENTIVE: t('博弈激励 IR/IC 审计 (INCENTIVE)', 'Incentive IR/IC Audit'),
    PRIVACY_TRADEOFF: t('Geo-DP 隐私权衡 (PRIVACY_TRADEOFF)', 'Geo-DP Privacy Tradeoff'),
    LIVE_SNAPSHOT: t('实时仿真快照 (LIVE_SNAPSHOT)', 'Live Snapshot')
  }
  return map[key] ?? key
})

const hasGroundedMetrics = computed(() => {
  const gm = result.value?.groundedMetrics
  return Boolean(gm && typeof gm === 'object' && Object.keys(gm).length > 0)
})

async function runAnalysis(targetLang?: 'zh' | 'en'): Promise<void> {
  if (!props.context) return
  const nextLang = targetLang ?? language.value
  language.value = nextLang
  loading.value = true
  errorText.value = ''
  try {
    result.value = await crowdosApi.analyzeExperiment({
      sourceType: props.context.sourceType,
      language: nextLang,
      focusMetric: props.context.focusMetric,
      title: props.context.title,
      payload: props.context.payload ?? undefined
    })
    void store.refreshExperimentRuns()
  } catch (err) {
    errorText.value = err instanceof Error ? err.message : t('生成 AI 论文结论失败', 'Failed to generate analysis')
  } finally {
    loading.value = false
  }
}

async function copyText(label: string, content?: string | null): Promise<void> {
  if (!content || !content.trim()) {
    message.warning(t(`暂无可复制的 ${label}`, `No ${label} available to copy`))
    return
  }
  try {
    await navigator.clipboard.writeText(content)
    message.success(t(`已复制 ${label}`, `Copied ${label}`))
  } catch {
    message.warning(t('剪贴板未授权，请手动选中复制', 'Clipboard unavailable; copy manually'))
  }
}

function handleDownloadLatex(): void {
  const snippet = result.value?.latexDiscussionSnippet ?? ''
  const slug = (props.context?.sourceType ?? 'analysis').toLowerCase()
  if (downloadTextFile(snippet, `crowdos-${slug}-discussion-${language.value}.tex`, 'application/x-tex;charset=utf-8')) {
    message.success(t('已导出 LaTeX 讨论片段 (.tex)', 'Exported LaTeX discussion snippet (.tex)'))
  }
}

function handleDownloadMarkdown(): void {
  const md = result.value?.markdownReport ?? ''
  const slug = (props.context?.sourceType ?? 'analysis').toLowerCase()
  if (downloadTextFile(md, `crowdos-${slug}-report-${language.value}.md`, 'text/markdown;charset=utf-8')) {
    message.success(t('已导出 Markdown 实验分析报告 (.md)', 'Exported Markdown report (.md)'))
  }
}

function handleAskCrowdBot(): void {
  const title = result.value?.title || props.context?.title || 'CrowdOS 科研实验'
  const summary = result.value?.executiveSummary || ''
  const prompt = `请结合 CrowdOS 论文实验分析结果进一步深入解读：\n实验主题：${title}\n核心摘要：${summary}\n请帮我提炼面向 IEEE TMC / INFOCOM 审稿人的关键创新论证点与可补充的消融实验建议。`
  emit('update:show', false)
  store.openCrowdBotWithPrompt(prompt)
}

watch(
  () => [props.show, props.context] as const,
  ([isShown, ctx]) => {
    if (isShown && ctx) {
      if (props.initialLanguage) {
        language.value = props.initialLanguage
      }
      void runAnalysis(language.value)
    }
  }
)
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    class="max-w-4xl w-[94vw]"
    @update:show="(val) => emit('update:show', val)"
  >
    <template #header>
      <div class="inline-flex items-center gap-2 text-[15px] font-semibold text-[var(--crowdos-text)]">
        <FileText class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
        <span>{{ result?.title || props.context?.title || t('AI 论文实验结论生成', 'AI Paper Insights') }}</span>
      </div>
    </template>

    <template #header-extra>
      <GlidingSegmented
        :model-value="language"
        :options="langOptions"
        size="sm"
        :aria-label="t('结论语言切换', 'Report language')"
        @update:model-value="(val) => { if (!loading) void runAnalysis(val as 'zh' | 'en') }"
      />
    </template>

    <div class="space-y-4 max-h-[72vh] overflow-y-auto pr-1">
      <!-- Provenance Badges -->
      <div class="flex flex-wrap items-center gap-2">
        <NTag size="small" type="info" :bordered="false" round>{{ sourceBadgeLabel }}</NTag>
        <span
          v-if="result"
          class="inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-full text-xs font-medium border"
          :class="
            result.usedLlm
              ? 'bg-blue-500/10 border-blue-500/30 text-blue-700 dark:text-blue-300'
              : 'bg-emerald-500/10 border-emerald-500/30 text-emerald-700 dark:text-emerald-300'
          "
        >
          <Sparkles v-if="result.usedLlm" class="w-3 h-3" :stroke-width="1.85" />
          <Calculator v-else class="w-3 h-3" :stroke-width="1.85" />
          <span>
            {{
              result.usedLlm
                ? t('LLM 润色 + 统计锚定', 'LLM Polish + Grounded Stats')
                : t('确定性统计引擎 · 零虚构核验', 'Deterministic Engine · Zero Hallucination')
            }}
          </span>
        </span>
        <NTag size="small" type="success" :bordered="false" round>
          {{ t('仅引用已核验 @PaperReference', 'Verified @PaperReference Only') }}
        </NTag>
      </div>

      <div v-if="loading" class="py-12 flex flex-col items-center justify-center gap-3">
        <NSpin size="medium" />
        <span class="text-xs text-[var(--crowdos-text-muted)]">
          {{
            t(
              `正在基于实验数据进行统计锚定与 ${language === 'zh' ? '中文' : 'English'} 论文结论生成...`,
              `Grounding metrics & generating ${language === 'zh' ? 'Chinese' : 'English'} research summary...`
            )
          }}
        </span>
      </div>

      <NAlert v-else-if="errorText" type="error" :title="errorText" />

      <template v-else-if="result">
        <!-- Executive Summary -->
        <section class="p-4 rounded-xl border border-blue-500/30 bg-blue-500/[0.04] space-y-2">
          <h4 class="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-blue-700 dark:text-blue-300 m-0">
            <Bookmark class="w-3.5 h-3.5" :stroke-width="1.85" />
            <span>{{ t('核心摘要 (Executive Summary)', 'Executive Summary') }}</span>
          </h4>
          <p class="text-sm leading-relaxed text-[var(--crowdos-text)] m-0 whitespace-pre-wrap">
            {{ result.executiveSummary }}
          </p>
        </section>

        <!-- Key Findings -->
        <section class="p-4 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/45 space-y-2.5">
          <h4 class="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)] m-0">
            <Search class="w-3.5 h-3.5" :stroke-width="1.85" />
            <span>{{ t('关键实验发现 (Key Findings)', 'Key Findings') }}</span>
          </h4>
          <ol v-if="result.keyFindings?.length" class="m-0 pl-5 space-y-1.5 text-xs sm:text-sm text-[var(--crowdos-text)]">
            <li v-for="(finding, idx) in result.keyFindings" :key="idx" class="leading-relaxed">
              {{ finding }}
            </li>
          </ol>
          <p v-else class="text-xs text-[var(--crowdos-text-muted)] m-0">
            {{ t('暂无结构化发现条目。', 'No structured findings available.') }}
          </p>
        </section>

        <!-- Verified Citations -->
        <section class="p-4 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/45 space-y-3">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h4 class="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)] m-0">
              <BookOpen class="w-3.5 h-3.5" :stroke-width="1.85" />
              <span>{{ t('已核验参考文献 (Verified @PaperReference)', 'Verified Citations (@PaperReference)') }}</span>
            </h4>
            <span class="text-[11px] text-emerald-600 dark:text-emerald-400">
              {{ t('严格与 BibTeX citeKey 对齐 · 零虚构引用', 'Aligned with BibTeX citeKey · Zero fabricated citations') }}
            </span>
          </div>

          <div v-if="result.citedPapers?.length" class="grid grid-cols-1 md:grid-cols-2 gap-2.5">
            <div
              v-for="paper in result.citedPapers"
              :key="paper.citeKey + paper.algorithmName"
              class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-1.5"
            >
              <div class="flex flex-wrap items-center gap-1.5">
                <NTag size="tiny" type="info" :bordered="false">{{ paper.algorithmName }}</NTag>
                <NTag size="tiny" :bordered="false" class="crowdos-mono">{{ paper.venue }} {{ paper.year }}</NTag>
                <code class="text-[11px] crowdos-mono text-[var(--crowdos-accent)]">
                  {{ '\\cite{' + paper.citeKey + '}' }}
                </code>
              </div>
              <div class="text-xs font-semibold text-[var(--crowdos-text)] leading-snug">
                {{ paper.paperTitle }}
              </div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)]">
                {{ paper.authors }}
              </div>
            </div>
          </div>
          <div
            v-else
            class="inline-flex items-center gap-2 text-xs text-emerald-700 dark:text-emerald-300 bg-emerald-500/10 border border-emerald-500/25 rounded-lg px-3 py-2"
          >
            <CheckCircle2 class="w-3.5 h-3.5 shrink-0" :stroke-width="2" />
            <span>
              {{
                t(
                  '本次实验未涉及带 @PaperReference 标注的论文算法，已严格遵守零虚构引用规范。',
                  'No @PaperReference paper algorithms were included in this run; zero-fabrication policy enforced.'
                )
              }}
            </span>
          </div>
        </section>

        <!-- Grounded Metrics Audit -->
        <NCollapse v-if="hasGroundedMetrics">
          <NCollapseItem :title="t('统计锚点核验指标 (groundedMetrics)', 'Grounded Metrics Audit (groundedMetrics)')" name="metrics">
            <pre
              class="text-[11px] crowdos-mono p-3.5 rounded-xl bg-[#0d1117] text-slate-200 overflow-x-auto max-h-56 m-0 border border-[var(--crowdos-border)]"
            >{{ JSON.stringify(result.groundedMetrics, null, 2) }}</pre>
          </NCollapseItem>
        </NCollapse>

        <!-- LaTeX Discussion Snippet -->
        <section class="space-y-2">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h4 class="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)] m-0">
              <FileCode2 class="w-3.5 h-3.5" :stroke-width="1.85" />
              <span>{{ t('LaTeX 论文讨论片段 (Discussion Snippet)', 'LaTeX Discussion Snippet') }}</span>
            </h4>
            <div class="flex items-center gap-1.5">
              <NButton
                size="tiny"
                secondary
                @click="copyText(t('LaTeX 讨论片段', 'LaTeX Snippet'), result.latexDiscussionSnippet)"
              >
                <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
                {{ t('复制 LaTeX', 'Copy LaTeX') }}
              </NButton>
              <NButton size="tiny" secondary @click="handleDownloadLatex">
                <template #icon><Download class="w-3 h-3" :stroke-width="1.8" /></template>
                {{ t('下载 .tex', 'Download .tex') }}
              </NButton>
            </div>
          </div>
          <pre
            class="text-xs crowdos-mono p-3.5 rounded-xl border border-[var(--crowdos-border)] bg-[#0d1117] text-emerald-200 overflow-x-auto max-h-52 whitespace-pre-wrap m-0"
          >{{ result.latexDiscussionSnippet }}</pre>
        </section>

        <!-- Markdown Report -->
        <section class="space-y-2">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h4 class="inline-flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)] m-0">
              <FileText class="w-3.5 h-3.5" :stroke-width="1.85" />
              <span>{{ t('Markdown 实验分析报告', 'Markdown Analysis Report') }}</span>
            </h4>
            <div class="flex items-center gap-1.5">
              <NButton
                size="tiny"
                secondary
                @click="copyText(t('Markdown 实验分析报告', 'Markdown Report'), result.markdownReport)"
              >
                <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
                {{ t('复制 Markdown', 'Copy Markdown') }}
              </NButton>
              <NButton size="tiny" type="primary" secondary @click="handleDownloadMarkdown">
                <template #icon><Download class="w-3 h-3" :stroke-width="1.8" /></template>
                {{ t('下载 .md', 'Download .md') }}
              </NButton>
            </div>
          </div>
          <pre
            class="text-xs crowdos-mono p-3.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text)] overflow-x-auto max-h-56 whitespace-pre-wrap m-0"
          >{{ result.markdownReport }}</pre>
        </section>
      </template>
    </div>

    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-2">
        <NButton size="small" type="primary" secondary :disabled="!result" @click="handleAskCrowdBot">
          <template #icon><Sparkles class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('让 CrowdBot 进一步解读与润色', 'Refine Further with CrowdBot') }}
        </NButton>
        <NButton size="small" @click="emit('update:show', false)">{{ t('关闭', 'Close') }}</NButton>
      </div>
    </template>
  </NModal>
</template>
