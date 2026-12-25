<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  NButton,
  NEmpty,
  NInput,
  NSelect,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  Award,
  BookOpen,
  Check,
  Cpu,
  MessageSquare,
  Search,
  Zap
} from 'lucide-vue-next'
import GlidingSegmented, { type SegmentedOption } from '@/components/ui/GlidingSegmented.vue'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type { AlgorithmEntry } from '@/types/crowdos'
import { formatShortVenue } from './researchUtils'

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const searchQuery = ref('')
const groupFilter = ref<'ALL' | 'PAPER' | 'BASELINE'>('ALL')
const categoryFilter = ref<string>('ALL')
const switchingAlgo = ref<string | null>(null)

const groupOptions = computed<SegmentedOption[]>(() => [
  { value: 'ALL', label: t('全部', 'All') },
  { value: 'PAPER', label: t('顶刊论文', 'Papers'), icon: Award },
  { value: 'BASELINE', label: t('基线与 SPI', 'Baselines / SPI'), icon: Cpu }
])

const categoryOptions = computed<SelectOption[]>(() => {
  const cats = Array.from(
    new Set(store.algorithms.map((a) => a.category).filter((c): c is string => Boolean(c)))
  ).sort()
  return [
    { label: t('全部分类', 'All Categories'), value: 'ALL' },
    ...cats.map((c) => ({ label: c, value: c }))
  ]
})

const filteredAlgorithms = computed<AlgorithmEntry[]>(() => {
  const q = searchQuery.value.trim().toLowerCase()
  return store.algorithms.filter((algo) => {
    if (groupFilter.value === 'PAPER' && !algo.hasPaperReference) return false
    if (groupFilter.value === 'BASELINE' && algo.hasPaperReference) return false
    if (categoryFilter.value !== 'ALL' && algo.category !== categoryFilter.value) return false
    if (!q) return true
    const hay = [
      algo.name,
      algo.paperTitle,
      algo.authors,
      algo.venue,
      String(algo.year || ''),
      algo.category,
      algo.summary,
      ...(algo.supportedConstraints ?? [])
    ]
      .join(' ')
      .toLowerCase()
    return hay.includes(q)
  })
})

const verifiedPaperAlgos = computed(() =>
  filteredAlgorithms.value.filter((a) => a.hasPaperReference)
)

const baselineAndSpiAlgos = computed(() =>
  filteredAlgorithms.value.filter((a) => !a.hasPaperReference)
)

async function handleActivate(name: string): Promise<void> {
  switchingAlgo.value = name
  try {
    await store.selectAlgorithm(name)
    message.success(t(`已启用调度算法：${name}`, `Activated algorithm: ${name}`))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('切换算法失败', 'Failed to switch algorithm'))
  } finally {
    switchingAlgo.value = null
  }
}

function handleAskCrowdBot(algo: AlgorithmEntry): void {
  const paperPart = algo.hasPaperReference
    ? `（发表于 ${algo.venue} ${algo.year}，论文题目：《${algo.paperTitle}》，作者：${algo.authors}）`
    : `（${algo.builtIn ? 'CrowdOS 内置基线算法' : 'CrowdOS SPI 扩展算法'}）`
  store.openCrowdBotWithPrompt(
    `请用通俗且严谨的科研语言介绍 CrowdOS 中的算法「${algo.name}」${paperPart}：它的核心调度思想、适用约束条件、与其它算法的对比优劣，以及适合在哪个预设场景中验证？`
  )
}
</script>

<template>
  <div class="space-y-5">
    <!-- Filter & Search Deck -->
    <section class="crowdos-surface-card p-5">
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div class="flex items-start gap-2.5">
          <div class="w-8 h-8 rounded-lg bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0 mt-0.5">
            <BookOpen class="w-4 h-4" :stroke-width="1.8" />
          </div>
          <div>
            <h3 class="text-[15px] font-semibold tracking-tight text-[var(--crowdos-text)] m-0">
              {{ t('调度算法与核验顶刊论文目录', 'Scheduling Algorithms & Verified Papers Catalog') }}
            </h3>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 mt-0.5">
              {{
                t(
                  '全部论文元数据由后端 @PaperReference 注解实时反射提供，零虚构引用，支持一键启用或向 CrowdBot 咨询算法原理',
                  'All citation metadata is reflected live from backend @PaperReference annotations with zero fabricated citations'
                )
              }}
            </p>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-2.5">
          <GlidingSegmented
            :model-value="groupFilter"
            :options="groupOptions"
            size="sm"
            :aria-label="t('算法分组筛选', 'Algorithm group filter')"
            @update:model-value="(val) => (groupFilter = val as 'ALL' | 'PAPER' | 'BASELINE')"
          />

          <NSelect
            v-model:value="categoryFilter"
            :options="categoryOptions"
            size="small"
            class="w-40"
          />

          <NInput
            v-model:value="searchQuery"
            size="small"
            clearable
            :placeholder="t('搜索算法 / 会议 / 作者 / 约束...', 'Search algo / venue / author...')"
            class="w-60"
          >
            <template #prefix>
              <Search class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)]" :stroke-width="1.8" />
            </template>
          </NInput>

          <span class="text-xs crowdos-mono text-[var(--crowdos-text-muted)] px-1">
            {{ t(`共 ${filteredAlgorithms.length} 项`, `${filteredAlgorithms.length} items`) }}
          </span>
        </div>
      </div>
    </section>

    <section v-if="filteredAlgorithms.length === 0" class="crowdos-surface-card p-10">
      <NEmpty :description="t('未找到匹配的调度算法，请清空筛选条件后重试', 'No matching algorithms; clear filters to retry')" />
    </section>

    <!-- Section 1: Verified @PaperReference Algorithms -->
    <section v-if="verifiedPaperAlgos.length > 0" class="space-y-3">
      <div class="flex items-center gap-2 px-1">
        <Award class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
        <span class="text-xs font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)]">
          {{
            t(
              `已核验 @PaperReference 顶会/顶刊论文算法 (${verifiedPaperAlgos.length})`,
              `Verified @PaperReference Paper Algorithms (${verifiedPaperAlgos.length})`
            )
          }}
        </span>
      </div>

      <div class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
        <article
          v-for="algo in verifiedPaperAlgos"
          :key="algo.name"
          class="crowdos-surface-card crowdos-surface-card-interactive p-5 flex flex-col justify-between gap-4"
          :class="
            algo.name === store.activeAlgorithm
              ? '!border-blue-500/55 ring-1 ring-blue-500/20'
              : ''
          "
        >
          <div class="space-y-3">
            <div class="flex items-start justify-between gap-2">
              <div class="flex items-center gap-2 flex-wrap">
                <strong class="text-sm font-semibold text-[var(--crowdos-text)]">{{ algo.name }}</strong>
                <span
                  v-if="algo.name === store.activeAlgorithm"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-500/12 text-emerald-700 dark:text-emerald-300 border border-emerald-500/25"
                >
                  <Check class="w-2.5 h-2.5" :stroke-width="2.4" />
                  {{ t('当前启用', 'Active') }}
                </span>
              </div>
              <span
                class="px-2 py-0.5 rounded-md text-[11px] crowdos-mono font-medium bg-blue-500/10 border border-blue-500/25 text-blue-700 dark:text-blue-300 shrink-0"
              >
                {{ formatShortVenue(algo.venue, algo.year) }}
              </span>
            </div>

            <!-- Academic Citation Block -->
            <div
              class="pl-3 pr-2.5 py-2 rounded-lg bg-[var(--crowdos-surface-muted)]/70 border-l-2 border-blue-500/55 space-y-1"
            >
              <div class="text-xs font-medium text-[var(--crowdos-text)] leading-snug">
                {{ algo.paperTitle }}
              </div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)]">
                {{ algo.authors }} · <span class="crowdos-mono">{{ algo.venue }} {{ algo.year }}</span>
              </div>
            </div>

            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 leading-relaxed">
              {{ algo.summary }}
            </p>

            <div class="flex flex-wrap items-center gap-1.5">
              <NTag size="tiny" type="info" :bordered="false">{{ algo.category }}</NTag>
              <NTag
                v-for="c in algo.supportedConstraints"
                :key="`${algo.name}-${c}`"
                size="tiny"
                :bordered="false"
              >
                {{ c }}
              </NTag>
            </div>
          </div>

          <div class="flex items-center justify-between gap-2 pt-3 border-t border-[var(--crowdos-border)]">
            <NButton size="tiny" quaternary @click="handleAskCrowdBot(algo)">
              <template #icon><MessageSquare class="w-3 h-3" :stroke-width="1.8" /></template>
              {{ t('问 CrowdBot 原理', 'Ask CrowdBot') }}
            </NButton>
            <NButton
              size="tiny"
              :type="algo.name === store.activeAlgorithm ? 'success' : 'primary'"
              secondary
              :loading="switchingAlgo === algo.name"
              @click="handleActivate(algo.name)"
            >
              <template #icon>
                <Check v-if="algo.name === store.activeAlgorithm" class="w-3 h-3" :stroke-width="2" />
                <Zap v-else class="w-3 h-3" :stroke-width="1.8" />
              </template>
              {{ algo.name === store.activeAlgorithm ? t('已启用', 'Active') : t('设为当前算法', 'Activate') }}
            </NButton>
          </div>
        </article>
      </div>
    </section>

    <!-- Section 2: Built-In Baselines & SPI Extensions -->
    <section v-if="baselineAndSpiAlgos.length > 0" class="space-y-3">
      <div class="flex items-center gap-2 px-1">
        <Cpu class="w-4 h-4 text-[var(--crowdos-text-muted)]" :stroke-width="1.8" />
        <span class="text-xs font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)]">
          {{
            t(
              `内置经典基线与人-机-物异构 / 博弈激励 SPI 扩展 (${baselineAndSpiAlgos.length})`,
              `Built-In Baselines & Hetero / Incentive SPI Extensions (${baselineAndSpiAlgos.length})`
            )
          }}
        </span>
      </div>

      <div class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
        <article
          v-for="algo in baselineAndSpiAlgos"
          :key="algo.name"
          class="crowdos-surface-card crowdos-surface-card-interactive p-5 flex flex-col justify-between gap-4"
          :class="
            algo.name === store.activeAlgorithm
              ? '!border-blue-500/55 ring-1 ring-blue-500/20'
              : ''
          "
        >
          <div class="space-y-3">
            <div class="flex items-start justify-between gap-2">
              <div class="flex items-center gap-2 flex-wrap">
                <strong class="text-sm font-semibold text-[var(--crowdos-text)]">{{ algo.name }}</strong>
                <span
                  v-if="algo.name === store.activeAlgorithm"
                  class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] font-semibold bg-emerald-500/12 text-emerald-700 dark:text-emerald-300 border border-emerald-500/25"
                >
                  <Check class="w-2.5 h-2.5" :stroke-width="2.4" />
                  {{ t('当前启用', 'Active') }}
                </span>
              </div>
              <span
                class="px-2 py-0.5 rounded-md text-[11px] font-medium bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] shrink-0"
              >
                {{ algo.builtIn ? t('内置基线', 'Built-In') : t('SPI 扩展', 'SPI Ext') }}
              </span>
            </div>

            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 leading-relaxed">
              {{ algo.summary }}
            </p>

            <div class="flex flex-wrap items-center gap-1.5">
              <NTag v-if="algo.category" size="tiny" type="info" :bordered="false">
                {{ algo.category }}
              </NTag>
              <NTag
                v-for="c in algo.supportedConstraints"
                :key="`${algo.name}-${c}`"
                size="tiny"
                :bordered="false"
              >
                {{ c }}
              </NTag>
            </div>
          </div>

          <div class="flex items-center justify-between gap-2 pt-3 border-t border-[var(--crowdos-border)]">
            <NButton size="tiny" quaternary @click="handleAskCrowdBot(algo)">
              <template #icon><MessageSquare class="w-3 h-3" :stroke-width="1.8" /></template>
              {{ t('问 CrowdBot', 'Ask CrowdBot') }}
            </NButton>
            <NButton
              size="tiny"
              :type="algo.name === store.activeAlgorithm ? 'success' : 'primary'"
              secondary
              :loading="switchingAlgo === algo.name"
              @click="handleActivate(algo.name)"
            >
              <template #icon>
                <Check v-if="algo.name === store.activeAlgorithm" class="w-3 h-3" :stroke-width="2" />
                <Zap v-else class="w-3 h-3" :stroke-width="1.8" />
              </template>
              {{ algo.name === store.activeAlgorithm ? t('已启用', 'Active') : t('设为当前算法', 'Activate') }}
            </NButton>
          </div>
        </article>
      </div>
    </section>
  </div>
</template>
