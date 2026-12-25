<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { NTabPane, NTabs } from 'naive-ui'
import {
  BarChart3,
  BookOpen,
  History,
  Scale,
  SlidersHorizontal
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'
import type { DatasetSummary, EvaluateTaskResponse } from '@/types/crowdos'
import AlgorithmCatalogPanel from '@/components/research/AlgorithmCatalogPanel.vue'
import BenchmarkPanel from '@/components/research/BenchmarkPanel.vue'
import ExperimentHistoryPanel from '@/components/research/ExperimentHistoryPanel.vue'
import HeteroIncentivePanel from '@/components/research/HeteroIncentivePanel.vue'
import PaperAnalysisModal from '@/components/research/PaperAnalysisModal.vue'
import ResearchSpatialPanel from '@/components/research/ResearchSpatialPanel.vue'
import ResearchToolbar from '@/components/research/ResearchToolbar.vue'
import SweepPanel from '@/components/research/SweepPanel.vue'
import type { PaperAnalysisContext } from '@/components/research/researchUtils'

const store = useAppStore()
const { t } = useI18n()

const datasets = ref<DatasetSummary[]>([])
const activeTab = ref<string>('benchmark')
const selectedTaskId = ref<string | null>(null)
const troPreview = ref<EvaluateTaskResponse | null>(null)

// Shared AI Paper Conclusion Modal state
const analysisModalOpen = ref(false)
const analysisContext = ref<PaperAnalysisContext | null>(null)
const analysisLanguage = ref<'zh' | 'en'>('zh')

function handleOpenAnalysis(ctx: PaperAnalysisContext, lang: 'zh' | 'en' = 'zh'): void {
  analysisLanguage.value = lang
  analysisContext.value = ctx
  analysisModalOpen.value = true
}

function handleTroPreview(res: EvaluateTaskResponse): void {
  troPreview.value = res
  selectedTaskId.value = res.taskId
}

function handleSelectTask(taskId: string): void {
  selectedTaskId.value = taskId
}

onMounted(async () => {
  try {
    datasets.value = (await crowdosApi.listDatasets()) ?? []
  } catch {
    // Non-fatal if server not ready or passcode-locked
  }
  await Promise.all([
    store.algorithms.length === 0 ? store.refreshAlgorithms() : Promise.resolve(),
    store.privacyConfig === null ? store.refreshPrivacy() : Promise.resolve(),
    store.refreshExperimentRuns()
  ])
})
</script>

<template>
  <div class="space-y-5">
    <!-- 1. Airy W&B Academic Control Deck & Collapsible Dataset Importer -->
    <ResearchToolbar
      :datasets="datasets"
      :selected-task-id="selectedTaskId"
      @tro-preview="handleTroPreview"
      @dataset-imported="troPreview = null"
    />

    <!-- 2. Global Spatial Stage & Geo-DP Privacy Workbench -->
    <ResearchSpatialPanel
      :selected-task-id="selectedTaskId"
      :tro-preview="troPreview"
      @select-task="handleSelectTask"
      @open-analysis="handleOpenAnalysis"
      @clear-tro-preview="troPreview = null"
    />

    <!-- 3. Structured W&B Research Workbench Tabs -->
    <section class="space-y-4">
      <NTabs
        v-model:value="activeTab"
        type="line"
        animated
        size="medium"
        class="research-wb-tabs"
      >
        <NTabPane name="benchmark">
          <template #tab>
            <span class="inline-flex items-center gap-1.5 text-[13px] font-medium">
              <BarChart3 class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
              <span>{{ t('多算法多种子横评', 'Multi-Seed Benchmark') }}</span>
            </span>
          </template>
          <div class="pt-4">
            <BenchmarkPanel
              :datasets="datasets"
              @open-analysis="handleOpenAnalysis"
            />
          </div>
        </NTabPane>

        <NTabPane name="sweep">
          <template #tab>
            <span class="inline-flex items-center gap-1.5 text-[13px] font-medium">
              <SlidersHorizontal class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
              <span>{{ t('多维参数扫描', 'Parameter Sweep') }}</span>
            </span>
          </template>
          <div class="pt-4">
            <SweepPanel
              :datasets="datasets"
              @open-analysis="handleOpenAnalysis"
            />
          </div>
        </NTabPane>

        <NTabPane name="hetero-incentive">
          <template #tab>
            <span class="inline-flex items-center gap-1.5 text-[13px] font-medium">
              <Scale class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
              <span>{{ t('异构协同与激励审计', 'Hetero & Incentive Audit') }}</span>
            </span>
          </template>
          <div class="pt-4">
            <HeteroIncentivePanel @open-analysis="handleOpenAnalysis" />
          </div>
        </NTabPane>

        <NTabPane name="history">
          <template #tab>
            <span class="inline-flex items-center gap-1.5 text-[13px] font-medium">
              <History class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
              <span>{{ t('实验历史留档', 'Experiment History') }}</span>
            </span>
          </template>
          <div class="pt-4">
            <ExperimentHistoryPanel />
          </div>
        </NTabPane>

        <NTabPane name="catalog">
          <template #tab>
            <span class="inline-flex items-center gap-1.5 text-[13px] font-medium">
              <BookOpen class="w-3.5 h-3.5 shrink-0" :stroke-width="1.8" />
              <span>{{ t('算法与论文目录', 'Algorithms & Papers') }}</span>
            </span>
          </template>
          <div class="pt-4">
            <AlgorithmCatalogPanel />
          </div>
        </NTabPane>
      </NTabs>
    </section>

    <!-- 4. Reusable AI Paper Conclusion Modal (CN / EN) -->
    <PaperAnalysisModal
      v-model:show="analysisModalOpen"
      :context="analysisContext"
      :initial-language="analysisLanguage"
    />
  </div>
</template>
