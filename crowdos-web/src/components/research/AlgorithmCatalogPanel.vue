<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  NButton,
  NCard,
  NEmpty,
  NInput,
  NSelect,
  NSpace,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { useAppStore } from '@/stores/app'
import type { AlgorithmEntry } from '@/types/crowdos'

const store = useAppStore()
const message = useMessage()

const searchQuery = ref('')
const groupFilter = ref<'ALL' | 'PAPER' | 'BASELINE'>('ALL')
const categoryFilter = ref<string>('ALL')
const switchingAlgo = ref<string | null>(null)

const categoryOptions = computed<SelectOption[]>(() => {
  const cats = Array.from(
    new Set(store.algorithms.map((a) => a.category).filter((c): c is string => Boolean(c)))
  ).sort()
  return [
    { label: '全部分类', value: 'ALL' },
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

const totalPaperCount = computed(() => store.algorithms.filter((a) => a.hasPaperReference).length)
const totalOtherCount = computed(() => store.algorithms.filter((a) => !a.hasPaperReference).length)

async function handleActivate(name: string): Promise<void> {
  switchingAlgo.value = name
  try {
    await store.selectAlgorithm(name)
    message.success(`已启用调度算法：${name}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换算法失败')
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
  <div class="space-y-4">
    <!-- Filter & Search Bar -->
    <NCard size="small" class="rounded-xl">
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h3 class="text-sm font-bold m-0">
            📚 CrowdOS {{ store.algorithms.length }} 调度算法与西工大顶刊论文目录
          </h3>
          <p class="text-xs text-slate-500 dark:text-slate-400 m-0 mt-0.5">
            全部论文元数据由后端 <code class="crowdos-mono">@PaperReference</code> 注解实时反射提供，零虚构引用，支持一键切换算法或向 CrowdBot 提问原理
          </p>
        </div>

        <NSpace :size="8" align="center" :wrap="true">
          <div class="inline-flex rounded-lg border border-slate-200 dark:border-slate-700 overflow-hidden text-xs">
            <button
              type="button"
              class="px-2.5 py-1"
              :class="groupFilter === 'ALL' ? 'bg-sky-600 text-white font-medium' : 'text-slate-500'"
              @click="groupFilter = 'ALL'"
            >
              全部 ({{ store.algorithms.length }})
            </button>
            <button
              type="button"
              class="px-2.5 py-1"
              :class="groupFilter === 'PAPER' ? 'bg-amber-600 text-white font-medium' : 'text-slate-500'"
              @click="groupFilter = 'PAPER'"
            >
              ★ 顶刊论文 ({{ totalPaperCount }})
            </button>
            <button
              type="button"
              class="px-2.5 py-1"
              :class="groupFilter === 'BASELINE' ? 'bg-sky-600 text-white font-medium' : 'text-slate-500'"
              @click="groupFilter = 'BASELINE'"
            >
              基线与 SPI ({{ totalOtherCount }})
            </button>
          </div>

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
            placeholder="搜索算法 / 会议 / 作者 / 约束..."
            class="w-60"
          />
        </NSpace>
      </div>
    </NCard>

    <NEmpty
      v-if="filteredAlgorithms.length === 0"
      description="未找到匹配的调度算法，请清空筛选条件后重试"
      class="py-12"
    />

    <!-- Section 1: Verified NWPU @PaperReference Algorithms -->
    <section v-if="verifiedPaperAlgos.length > 0" class="space-y-2.5">
      <div class="flex items-center gap-2">
        <span class="text-xs font-bold uppercase tracking-wider text-amber-600 dark:text-amber-400">
          ★ 西北工业大学已核验 @PaperReference 顶会/顶刊论文算法 ({{ verifiedPaperAlgos.length }})
        </span>
      </div>

      <div class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3">
        <NCard
          v-for="algo in verifiedPaperAlgos"
          :key="algo.name"
          size="small"
          class="rounded-xl border transition-all"
          :class="
            algo.name === store.activeAlgorithm
              ? 'border-emerald-400 dark:border-emerald-600 ring-1 ring-emerald-400/40'
              : 'border-amber-200/80 dark:border-amber-800/50'
          "
        >
          <div class="flex flex-col h-full justify-between gap-3">
            <div class="space-y-2">
              <div class="flex items-start justify-between gap-2">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-sm text-slate-900 dark:text-slate-100">{{ algo.name }}</strong>
                  <NTag v-if="algo.name === store.activeAlgorithm" size="tiny" type="success" round>
                    当前启用
                  </NTag>
                </div>
                <NTag size="small" type="warning" round class="font-semibold shrink-0">
                  {{ algo.venue }} {{ algo.year }}
                </NTag>
              </div>

              <div class="p-2.5 rounded-lg bg-amber-50/70 dark:bg-amber-950/25 border border-amber-200/60 dark:border-amber-800/40 space-y-1">
                <div class="text-xs font-semibold text-slate-800 dark:text-slate-100 leading-snug">
                  {{ algo.paperTitle }}
                </div>
                <div class="text-[11px] text-slate-500 dark:text-slate-400">
                  {{ algo.authors }}
                </div>
              </div>

              <p class="text-xs text-slate-600 dark:text-slate-300 m-0 leading-relaxed">
                {{ algo.summary }}
              </p>

              <div class="flex flex-wrap items-center gap-1">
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

            <div class="flex items-center justify-between gap-2 pt-2 border-t border-slate-100 dark:border-slate-800">
              <NButton size="tiny" quaternary @click="handleAskCrowdBot(algo)">
                🤖 问 CrowdBot 原理
              </NButton>
              <NButton
                size="tiny"
                :type="algo.name === store.activeAlgorithm ? 'success' : 'primary'"
                :secondary="algo.name === store.activeAlgorithm"
                :loading="switchingAlgo === algo.name"
                @click="handleActivate(algo.name)"
              >
                {{ algo.name === store.activeAlgorithm ? '✓ 已启用' : '⚡ 设为当前算法' }}
              </NButton>
            </div>
          </div>
        </NCard>
      </div>
    </section>

    <!-- Section 2: Built-In Baselines & SPI Extensions -->
    <section v-if="baselineAndSpiAlgos.length > 0" class="space-y-2.5">
      <div class="flex items-center gap-2">
        <span class="text-xs font-bold uppercase tracking-wider text-sky-600 dark:text-sky-400">
          ⚙ 内置经典基线与人-机-物异构 / 博弈激励 SPI 扩展 ({{ baselineAndSpiAlgos.length }})
        </span>
      </div>

      <div class="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-3">
        <NCard
          v-for="algo in baselineAndSpiAlgos"
          :key="algo.name"
          size="small"
          class="rounded-xl border transition-all"
          :class="
            algo.name === store.activeAlgorithm
              ? 'border-emerald-400 dark:border-emerald-600 ring-1 ring-emerald-400/40'
              : 'border-slate-200 dark:border-slate-800'
          "
        >
          <div class="flex flex-col h-full justify-between gap-3">
            <div class="space-y-2">
              <div class="flex items-start justify-between gap-2">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-sm text-slate-900 dark:text-slate-100">{{ algo.name }}</strong>
                  <NTag v-if="algo.name === store.activeAlgorithm" size="tiny" type="success" round>
                    当前启用
                  </NTag>
                </div>
                <NTag size="small" :type="algo.builtIn ? 'default' : 'info'" round class="shrink-0">
                  {{ algo.builtIn ? '内置基线' : 'SPI 扩展' }}
                </NTag>
              </div>

              <p class="text-xs text-slate-600 dark:text-slate-300 m-0 leading-relaxed">
                {{ algo.summary }}
              </p>

              <div class="flex flex-wrap items-center gap-1">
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

            <div class="flex items-center justify-between gap-2 pt-2 border-t border-slate-100 dark:border-slate-800">
              <NButton size="tiny" quaternary @click="handleAskCrowdBot(algo)">
                🤖 问 CrowdBot
              </NButton>
              <NButton
                size="tiny"
                :type="algo.name === store.activeAlgorithm ? 'success' : 'primary'"
                :secondary="algo.name === store.activeAlgorithm"
                :loading="switchingAlgo === algo.name"
                @click="handleActivate(algo.name)"
              >
                {{ algo.name === store.activeAlgorithm ? '✓ 已启用' : '⚡ 设为当前算法' }}
              </NButton>
            </div>
          </div>
        </NCard>
      </div>
    </section>
  </div>
</template>
