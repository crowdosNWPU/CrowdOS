<script setup lang="ts">
import { computed, ref } from 'vue'
import { NButton, NCard, NModal, NSelect, NSpace, NSwitch, NTag, type SelectOption } from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'

const props = defineProps<{
  show: boolean
  initialCampaignId?: string | null
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const store = useAppStore()
const selectedCampaignId = ref<string>(props.initialCampaignId || 'current')
const onlyApproved = ref<boolean>(true)

const campaignOptions = computed<SelectOption[]>(() => {
  const opts: SelectOption[] = [
    {
      label: `当前活跃场次${store.activeCampaign ? `（${store.activeCampaign.name}）` : ''}`,
      value: 'current'
    }
  ]
  for (const c of store.campaigns) {
    if (c.status === 'ARCHIVED') {
      opts.push({
        label: `[已归档] ${c.name}（${c.taskCount} 任务 / ${c.submissionCount} 份）`,
        value: c.campaignId
      })
    }
  }
  return opts
})

const datasetZipHref = computed(() =>
  crowdosApi.getDatasetZipUrl(selectedCampaignId.value || 'current', onlyApproved.value)
)

const payoutCsvHref = computed(() =>
  crowdosApi.getPayoutCsvUrl(selectedCampaignId.value || 'current')
)

const canDownloadPayout = computed(() => store.currentUserRole !== 'REVIEWER')
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="📦 一键导出标准交付物（数据集 ZIP / 劳务结算单）"
    class="max-w-xl w-[94vw] rounded-2xl"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-4">
      <div>
        <div class="text-xs text-slate-500 mb-1">选择导出场次</div>
        <NSelect v-model:value="selectedCampaignId" :options="campaignOptions" size="small" />
      </div>

      <!-- Standard Dataset ZIP -->
      <NCard size="small" class="rounded-xl border border-sky-500/30 bg-sky-500/5">
        <div class="flex items-start justify-between gap-3 flex-wrap">
          <div class="space-y-1.5 flex-1 min-w-[220px]">
            <div class="flex items-center gap-2">
              <strong class="text-sm">🗂️ 标准采集数据集归档包 (.zip)</strong>
              <NTag size="tiny" type="info" :bordered="false">WGS84 · Label Studio / HF 友好</NTag>
            </div>
            <p class="text-xs text-slate-500 dark:text-slate-400 m-0 leading-relaxed">
              内置：<code>media/&lt;taskId&gt;/</code> 原始实拍高清图 · <code>manifest.jsonl</code> 结构化标注与防作弊记录 ·
              <code>submissions.csv</code>（UTF-8 BOM Excel 直开）· <code>points.geojson</code>（QGIS / Kepler.gl 直读）。
            </p>
            <label class="inline-flex items-center gap-2 text-xs pt-1">
              <NSwitch v-model:value="onlyApproved" size="small" />
              <span>仅导出已审核通过 / 自动验收的干净数据</span>
            </label>
          </div>
          <NButton
            size="small"
            type="primary"
            tag="a"
            :href="datasetZipHref"
            download
          >
            ⬇ 下载 dataset.zip
          </NButton>
        </div>
      </NCard>

      <!-- Worker Payout CSV -->
      <NCard size="small" class="rounded-xl border border-emerald-500/30 bg-emerald-500/5">
        <div class="flex items-start justify-between gap-3 flex-wrap">
          <div class="space-y-1 flex-1 min-w-[220px]">
            <div class="flex items-center gap-2">
              <strong class="text-sm">💰 外业劳务结算表 (.csv)</strong>
              <NTag size="tiny" type="success" :bordered="false">UTF-8 BOM · Excel 零乱码</NTag>
            </div>
            <p class="text-xs text-slate-500 dark:text-slate-400 m-0 leading-relaxed">
              按采集员汇总已通过份数、待审/驳回份数、已结单任务数、累计信誉分与实发奖励金额及合计行，直接用于课题组/团队发劳务费对账。
            </p>
          </div>
          <NButton
            v-if="canDownloadPayout"
            size="small"
            type="success"
            tag="a"
            :href="payoutCsvHref"
            download
          >
            ⬇ 下载 payout.csv
          </NButton>
          <NTag v-else size="small" type="warning" :bordered="false">
            需 ADMIN 权限下载财务结算表
          </NTag>
        </div>
      </NCard>

      <NSpace justify="end">
        <NButton size="small" secondary @click="emit('update:show', false)">关闭</NButton>
      </NSpace>
    </div>
  </NModal>
</template>
