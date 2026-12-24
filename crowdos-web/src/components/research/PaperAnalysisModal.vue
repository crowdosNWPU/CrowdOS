<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NCollapse,
  NCollapseItem,
  NModal,
  NSpace,
  NSpin,
  NTag,
  useMessage
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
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

const language = ref<'zh' | 'en'>(props.initialLanguage ?? 'zh')
const loading = ref(false)
const errorText = ref('')
const result = ref<ExperimentAnalysisResponse | null>(null)

const SOURCE_LABELS: Record<string, string> = {
  BENCHMARK: '多算法横评 (BENCHMARK)',
  SWEEP: '参数敏感性扫描 (SWEEP)',
  INCENTIVE: '博弈激励 IR/IC 审计 (INCENTIVE)',
  PRIVACY_TRADEOFF: 'Geo-DP 隐私权衡 (PRIVACY_TRADEOFF)',
  LIVE_SNAPSHOT: '实时仿真快照 (LIVE_SNAPSHOT)'
}

const sourceBadgeLabel = computed(() => {
  const key = (result.value?.sourceType || props.context?.sourceType || 'LIVE_SNAPSHOT').toUpperCase()
  return SOURCE_LABELS[key] ?? key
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
    errorText.value = err instanceof Error ? err.message : '生成 AI 论文结论失败'
  } finally {
    loading.value = false
  }
}

async function copyText(label: string, content?: string | null): Promise<void> {
  if (!content || !content.trim()) {
    message.warning(`暂无可复制的 ${label}`)
    return
  }
  try {
    await navigator.clipboard.writeText(content)
    message.success(`已复制 ${label}`)
  } catch {
    message.warning('剪贴板未授权，请手动选中复制')
  }
}

function handleDownloadLatex(): void {
  const snippet = result.value?.latexDiscussionSnippet ?? ''
  const slug = (props.context?.sourceType ?? 'analysis').toLowerCase()
  if (downloadTextFile(snippet, `crowdos-${slug}-discussion-${language.value}.tex`, 'application/x-tex;charset=utf-8')) {
    message.success('已导出 LaTeX 讨论片段 (.tex)')
  }
}

function handleDownloadMarkdown(): void {
  const md = result.value?.markdownReport ?? ''
  const slug = (props.context?.sourceType ?? 'analysis').toLowerCase()
  if (downloadTextFile(md, `crowdos-${slug}-report-${language.value}.md`, 'text/markdown;charset=utf-8')) {
    message.success('已导出 Markdown 实验分析报告 (.md)')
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
    :title="`📝 ${result?.title || props.context?.title || 'AI 论文实验结论生成'}`"
    @update:show="(val) => emit('update:show', val)"
  >
    <template #header-extra>
      <NSpace align="center" :size="8">
        <div class="inline-flex rounded-lg border border-slate-200 dark:border-slate-700 overflow-hidden">
          <button
            type="button"
            class="px-2.5 py-1 text-xs font-medium transition-colors"
            :class="
              language === 'zh'
                ? 'bg-sky-600 text-white'
                : 'bg-transparent text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
            "
            :disabled="loading"
            @click="runAnalysis('zh')"
          >
            中文
          </button>
          <button
            type="button"
            class="px-2.5 py-1 text-xs font-medium transition-colors"
            :class="
              language === 'en'
                ? 'bg-sky-600 text-white'
                : 'bg-transparent text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
            "
            :disabled="loading"
            @click="runAnalysis('en')"
          >
            EN
          </button>
        </div>
      </NSpace>
    </template>

    <div class="space-y-4 max-h-[72vh] overflow-y-auto pr-1">
      <div class="flex flex-wrap items-center gap-2">
        <NTag size="small" type="info" round>{{ sourceBadgeLabel }}</NTag>
        <NTag
          v-if="result"
          size="small"
          :type="result.usedLlm ? 'warning' : 'success'"
          round
        >
          {{ result.usedLlm ? '🧠 LLM 润色 + 统计锚定' : '📐 确定性统计引擎 · 零虚构核验' }}
        </NTag>
        <NTag size="small" type="success" :bordered="false">
          仅引用已核验 @PaperReference
        </NTag>
      </div>

      <div v-if="loading" class="py-12 flex flex-col items-center justify-center gap-3">
        <NSpin size="medium" />
        <span class="text-xs text-slate-500 dark:text-slate-400">
          正在基于实验数据进行统计锚定与 {{ language === 'zh' ? '中文' : 'English' }} 论文结论生成...
        </span>
      </div>

      <NAlert v-else-if="errorText" type="error" :title="errorText" />

      <template v-else-if="result">
        <!-- Executive Summary -->
        <section class="p-3.5 rounded-xl border border-sky-200/80 dark:border-sky-800/60 bg-sky-50/70 dark:bg-sky-950/30">
          <h4 class="text-xs font-semibold uppercase tracking-wider text-sky-700 dark:text-sky-300 m-0 mb-1.5">
            📌 核心摘要 (Executive Summary)
          </h4>
          <p class="text-sm leading-relaxed text-slate-800 dark:text-slate-100 m-0 whitespace-pre-wrap">
            {{ result.executiveSummary }}
          </p>
        </section>

        <!-- Key Findings -->
        <section class="p-3.5 rounded-xl border border-slate-200 dark:border-slate-700/80 bg-white/70 dark:bg-slate-900/40">
          <h4 class="text-xs font-semibold uppercase tracking-wider text-slate-600 dark:text-slate-300 m-0 mb-2">
            🔍 关键实验发现 (Key Findings)
          </h4>
          <ol v-if="result.keyFindings?.length" class="m-0 pl-5 space-y-1.5 text-xs sm:text-sm text-slate-700 dark:text-slate-200">
            <li v-for="(finding, idx) in result.keyFindings" :key="idx" class="leading-relaxed">
              {{ finding }}
            </li>
          </ol>
          <p v-else class="text-xs text-slate-500 m-0">暂无结构化发现条目。</p>
        </section>

        <!-- Verified Citations -->
        <section class="p-3.5 rounded-xl border border-slate-200 dark:border-slate-700/80 bg-white/70 dark:bg-slate-900/40">
          <div class="flex flex-wrap items-center justify-between gap-2 mb-2">
            <h4 class="text-xs font-semibold uppercase tracking-wider text-slate-600 dark:text-slate-300 m-0">
              📚 已核验参考文献 (Verified @PaperReference)
            </h4>
            <span class="text-[11px] text-emerald-600 dark:text-emerald-400">
              严格与 BibTeX citeKey 对齐 · 零虚构引用
            </span>
          </div>

          <div v-if="result.citedPapers?.length" class="grid grid-cols-1 md:grid-cols-2 gap-2">
            <div
              v-for="paper in result.citedPapers"
              :key="paper.citeKey + paper.algorithmName"
              class="p-2.5 rounded-lg border border-slate-200 dark:border-slate-700/80 bg-slate-50/70 dark:bg-slate-800/40 space-y-1"
            >
              <div class="flex flex-wrap items-center gap-1.5">
                <NTag size="tiny" type="info">{{ paper.algorithmName }}</NTag>
                <NTag size="tiny" type="warning">{{ paper.venue }} {{ paper.year }}</NTag>
                <code class="text-[11px] crowdos-mono text-sky-600 dark:text-sky-400">
                  {{ '\\cite{' + paper.citeKey + '}' }}
                </code>
              </div>
              <div class="text-xs font-semibold text-slate-800 dark:text-slate-100 leading-snug">
                {{ paper.paperTitle }}
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400">
                {{ paper.authors }}
              </div>
            </div>
          </div>
          <div
            v-else
            class="text-xs text-emerald-700 dark:text-emerald-300 bg-emerald-50/60 dark:bg-emerald-950/30 rounded-lg px-3 py-2"
          >
            ✅ 本次实验未涉及带 @PaperReference 标注的论文算法，已严格遵守零虚构引用规范。
          </div>
        </section>

        <!-- Grounded Metrics Audit -->
        <NCollapse v-if="hasGroundedMetrics">
          <NCollapseItem title="▸ 统计锚点核验指标 (groundedMetrics)" name="metrics">
            <pre
              class="text-[11px] crowdos-mono p-3 rounded-lg bg-slate-900 text-slate-200 overflow-x-auto max-h-56 m-0"
            >{{ JSON.stringify(result.groundedMetrics, null, 2) }}</pre>
          </NCollapseItem>
        </NCollapse>

        <!-- LaTeX Discussion Snippet -->
        <section class="space-y-1.5">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h4 class="text-xs font-semibold uppercase tracking-wider text-slate-600 dark:text-slate-300 m-0">
              📄 LaTeX 论文讨论片段 (Discussion Snippet)
            </h4>
            <NSpace :size="6">
              <NButton
                size="tiny"
                secondary
                @click="copyText('LaTeX 讨论片段', result.latexDiscussionSnippet)"
              >
                📋 复制 LaTeX
              </NButton>
              <NButton size="tiny" secondary @click="handleDownloadLatex">
                ⬇ 下载 .tex
              </NButton>
            </NSpace>
          </div>
          <pre
            class="text-xs crowdos-mono p-3 rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-950/95 text-emerald-200 overflow-x-auto max-h-52 whitespace-pre-wrap m-0"
          >{{ result.latexDiscussionSnippet }}</pre>
        </section>

        <!-- Markdown Report -->
        <section class="space-y-1.5">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h4 class="text-xs font-semibold uppercase tracking-wider text-slate-600 dark:text-slate-300 m-0">
              📝 Markdown 实验分析报告
            </h4>
            <NSpace :size="6">
              <NButton
                size="tiny"
                secondary
                @click="copyText('Markdown 实验分析报告', result.markdownReport)"
              >
                📋 复制 Markdown
              </NButton>
              <NButton size="tiny" type="primary" secondary @click="handleDownloadMarkdown">
                ⬇ 下载 .md
              </NButton>
            </NSpace>
          </div>
          <pre
            class="text-xs crowdos-mono p-3 rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-900 text-slate-700 dark:text-slate-200 overflow-x-auto max-h-56 whitespace-pre-wrap m-0"
          >{{ result.markdownReport }}</pre>
        </section>
      </template>
    </div>

    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-2">
        <NButton size="small" type="info" secondary :disabled="!result" @click="handleAskCrowdBot">
          🤖 让 CrowdBot 进一步解读与润色
        </NButton>
        <NButton size="small" @click="emit('update:show', false)">关闭</NButton>
      </div>
    </template>
  </NModal>
</template>
