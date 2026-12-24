<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { NTabPane, NTabs } from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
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
  <div class="space-y-4">
    <!-- 1. Top Research Simulation Toolbar & Collapsible Real Dataset Importer -->
    <ResearchToolbar
      :datasets="datasets"
      :selected-task-id="selectedTaskId"
      @tro-preview="handleTroPreview"
      @dataset-imported="troPreview = null"
    />

    <!-- 2. Interactive Spatial & Geo-DP Privacy Map Panel -->
    <ResearchSpatialPanel
      :selected-task-id="selectedTaskId"
      :tro-preview="troPreview"
      @select-task="handleSelectTask"
      @open-analysis="handleOpenAnalysis"
      @clear-tro-preview="troPreview = null"
    />

    <!-- 3. Structured Research Workbench Tabs -->
    <NTabs v-model:value="activeTab" type="segment" animated>
      <NTabPane name="benchmark" :tab="`📊 ${store.algorithms.length || 15} 算法多种子横评`">
        <div class="mt-3">
          <BenchmarkPanel
            :datasets="datasets"
            @open-analysis="handleOpenAnalysis"
          />
        </div>
      </NTabPane>

      <NTabPane name="sweep" tab="📈 多维参数扫描">
        <div class="mt-3">
          <SweepPanel
            :datasets="datasets"
            @open-analysis="handleOpenAnalysis"
          />
        </div>
      </NTabPane>

      <NTabPane name="hetero-incentive" tab="🚁 异构协同与激励审计">
        <div class="mt-3">
          <HeteroIncentivePanel @open-analysis="handleOpenAnalysis" />
        </div>
      </NTabPane>

      <NTabPane name="history" tab="🗂️ 实验历史留档">
        <div class="mt-3">
          <ExperimentHistoryPanel />
        </div>
      </NTabPane>

      <NTabPane name="catalog" :tab="`📚 ${store.algorithms.length || 15} 算法与论文目录`">
        <div class="mt-3">
          <AlgorithmCatalogPanel />
        </div>
      </NTabPane>
    </NTabs>

    <!-- 4. Reusable AI Paper Conclusion Modal (CN / EN) -->
    <PaperAnalysisModal
      v-model:show="analysisModalOpen"
      :context="analysisContext"
      :initial-language="analysisLanguage"
    />
  </div>
</template>
