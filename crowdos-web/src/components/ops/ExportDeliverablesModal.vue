<script setup lang="ts">
import { computed, h, reactive, ref, watch, type Component } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NCollapse,
  NCollapseItem,
  NDropdown,
  NEmpty,
  NInput,
  NModal,
  NPopconfirm,
  NScrollbar,
  NSelect,
  NSpace,
  NSwitch,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type DropdownOption,
  type SelectOption
} from 'naive-ui'
import {
  Boxes,
  Check,
  Code2,
  Copy,
  Crosshair,
  Database,
  Download,
  ExternalLink,
  FileSpreadsheet,
  FileText,
  Layers,
  Lock,
  Map as MapIcon,
  RefreshCw,
  Users,
  Wallet
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { DatasetExportFormat, PayoutBatchRecord, PayoutCsvTemplate } from '@/types/crowdos'
import { formatPayoutMethodLabel, formatPayoutTemplateLabel, useI18n } from '@/utils/i18n'
import { formatShortTime, getPayoutBatchStatusMeta } from './opsContext'

const props = defineProps<{
  show: boolean
  initialCampaignId?: string | null
  initialFormat?: DatasetExportFormat | null
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'open-payout-center'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const activeTab = ref<'dataset' | 'payouts'>('dataset')
const selectedCampaignId = ref<string>(props.initialCampaignId || 'current')
const selectedFormat = ref<DatasetExportFormat>(props.initialFormat || 'YOLO')
const onlyApproved = ref<boolean>(true)

const loadingBatches = ref(false)
const creatingBatch = ref(false)
const payingBatchId = ref<string | null>(null)
const batchForm = reactive({
  title: '',
  notes: ''
})

interface FormatCardMeta {
  format: DatasetExportFormat
  icon: Component
  badge: string
  badgeType: 'info' | 'success' | 'warning' | 'primary'
  title: string
  subtitle: string
  files: string[]
}

const FORMAT_CARDS: FormatCardMeta[] = [
  {
    format: 'STANDARD',
    icon: Database,
    badge: '全量归档',
    badgeType: 'info',
    title: 'STANDARD · 标准全量交付包',
    subtitle: 'manifest.jsonl + submissions.csv + points.geojson + 原图，审计对账与通用分析',
    files: ['manifest.jsonl', 'submissions.csv', 'points.geojson', 'media/<taskId>/']
  },
  {
    format: 'YOLO',
    icon: Crosshair,
    badge: 'Ultralytics Ready',
    badgeType: 'success',
    title: 'YOLO · YOLOv8 / v11 目标检测包',
    subtitle: 'images/ + labels/*.txt（归一化 cx cy w h）+ classes.txt + data.yaml，解压即训',
    files: ['images/', 'labels/*.txt', 'classes.txt', 'data.yaml']
  },
  {
    format: 'COCO',
    icon: Boxes,
    badge: 'COCO 1.0 JSON',
    badgeType: 'primary',
    title: 'COCO · COCO 1.0 实例标注包',
    subtitle: 'images/ + annotations/instances.json（像素级 bbox 与 categories），兼容 Detectron2 / MMDetection',
    files: ['images/', 'annotations/instances.json', 'README.txt']
  },
  {
    format: 'HUGGINGFACE',
    icon: Layers,
    badge: 'imagefolder',
    badgeType: 'warning',
    title: 'HUGGINGFACE · Hugging Face imagefolder',
    subtitle: 'train/metadata.jsonl + README.md，支持 datasets.load_dataset 一行加载与微调',
    files: ['train/<images>', 'train/metadata.jsonl', 'README.md']
  },
  {
    format: 'GEOPACKAGE',
    icon: MapIcon,
    badge: 'WGS84 GIS',
    badgeType: 'info',
    title: 'GEOPACKAGE · GIS 空间交付包',
    subtitle: '增强 WGS84 GeoJSON（含 2D 标注、AI 评分与媒体索引）+ 影像，QGIS / GeoPandas 直导',
    files: ['crowdos_field_points.geojson', 'images/', 'metadata.json']
  }
]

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

const workspaceDatasetSummary = computed(() => {
  let totalSubmissions = 0
  let approvedSubmissions = 0
  let totalBoxes = 0
  for (const t of store.tasks) {
    for (const s of t.submissions ?? []) {
      totalSubmissions += 1
      if (s.reviewStatus === 'APPROVED' || s.reviewStatus === 'AUTO_ACCEPTED') {
        approvedSubmissions += 1
      }
      if (Array.isArray(s.annotations)) {
        totalBoxes += s.annotations.length
      }
    }
  }
  return { totalSubmissions, approvedSubmissions, totalBoxes }
})

const datasetZipHref = computed(() =>
  crowdosApi.getDatasetZipUrl(selectedCampaignId.value || 'current', {
    format: selectedFormat.value,
    onlyApproved: onlyApproved.value,
    workspaceId: store.activeWorkspaceId || undefined
  })
)

const legacyPayoutCsvHref = computed(() =>
  crowdosApi.getPayoutCsvUrl(selectedCampaignId.value || 'current')
)

const canManagePayouts = computed(() => store.isAdmin)

const csvTemplateOptions = computed<DropdownOption[]>(() =>
  (['STANDARD', 'CAMPUS_HR', 'ALIPAY_BATCH'] as PayoutCsvTemplate[]).map((tpl) => ({
    key: tpl,
    label: formatPayoutTemplateLabel(tpl),
    icon: () => h(FileSpreadsheet, { class: 'w-3.5 h-3.5', strokeWidth: 1.8 })
  }))
)

function handleBatchCsvTemplateSelect(batch: PayoutBatchRecord, key: string | number): void {
  const tpl = String(key) as PayoutCsvTemplate
  const url = crowdosApi.getPayoutBatchCsvUrl(batch.batchId, tpl)
  const link = document.createElement('a')
  link.href = url
  link.download = `crowdos-payout-${batch.batchId}-${tpl.toLowerCase()}.csv`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
}

const currentOperatorName = computed<string>(
  () => store.currentUser?.displayName || store.currentUser?.username || '管理员'
)

const pythonSnippetTitle = computed<string>(() => {
  switch (selectedFormat.value) {
    case 'YOLO':
      return 'YOLOv8 / v11 一键训练示例 (Ultralytics)'
    case 'HUGGINGFACE':
      return 'Hugging Face Datasets 一行加载示例'
    case 'COCO':
      return 'COCO 1.0 PyTorch / pycocotools 加载示例'
    case 'GEOPACKAGE':
      return 'GeoPandas / QGIS 空间读取示例'
    default:
      return 'Pandas 读取标准交付清单示例'
  }
})

const pythonSnippet = computed<string>(() => {
  switch (selectedFormat.value) {
    case 'YOLO':
      return `# pip install ultralytics
from ultralytics import YOLO

# 解压 dataset.zip 到 ./crowdos_yolo 后直接微调
model = YOLO("yolov8n.pt")
model.train(data="./crowdos_yolo/data.yaml", epochs=50, imgsz=640)`
    case 'HUGGINGFACE':
      return `# pip install datasets pillow
from datasets import load_dataset

# 解压 dataset.zip 到 ./crowdos_hf 后一行载入
ds = load_dataset("imagefolder", data_dir="./crowdos_hf")
print(ds["train"][0])`
    case 'COCO':
      return `# pip install pycocotools
from pycocotools.coco import COCO

coco = COCO("./crowdos_coco/annotations/instances.json")
print("Categories:", coco.loadCats(coco.getCatIds()))
print("Images:", len(coco.getImgIds()), "Annotations:", len(coco.getAnnIds()))`
    case 'GEOPACKAGE':
      return `# pip install geopandas
import geopandas as gpd

gdf = gpd.read_file("./crowdos_gis/crowdos_field_points.geojson")
print(gdf[["task_id", "review_status", "geometry"]].head())`
    default:
      return `import pandas as pd

df = pd.read_json("./crowdos_standard/manifest.jsonl", lines=True)
print(df[["taskId", "participantId", "reviewStatus"]].head())`
  }
})

const payoutSummary = computed(() => {
  const list = store.payoutBatches
  let lockedCount = 0
  let paidCount = 0
  let totalLockedAmount = 0
  let totalPaidAmount = 0
  for (const b of list) {
    const amt = Number(b.totalAmount) || 0
    if (String(b.status).toUpperCase() === 'PAID') {
      paidCount += 1
      totalPaidAmount += amt
    } else {
      lockedCount += 1
      totalLockedAmount += amt
    }
  }
  return { lockedCount, paidCount, totalLockedAmount, totalPaidAmount }
})

async function copyPythonSnippet(): Promise<void> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(pythonSnippet.value)
      message.success('已复制 Python 代码片段到剪贴板')
    } else {
      message.info('当前浏览器不支持一键复制，请手动框选代码')
    }
  } catch {
    message.warning('剪贴板写入失败，请手动复制')
  }
}

async function refreshBatches(): Promise<void> {
  loadingBatches.value = true
  try {
    await store.refreshPayoutBatches()
  } finally {
    loadingBatches.value = false
  }
}

async function handleCreatePayoutBatch(): Promise<void> {
  creatingBatch.value = true
  try {
    const created = await crowdosApi.createPayoutBatch({
      workspaceId: store.activeWorkspaceId || undefined,
      title: batchForm.title.trim() || undefined,
      notes: batchForm.notes.trim() || undefined,
      createdBy: currentOperatorName.value
    })
    batchForm.title = ''
    batchForm.notes = ''
    await Promise.all([store.refreshPayoutBatches(), store.refreshSnapshot()])
    message.success(
      `已冻结新结算批次「${created.title}」：锁定 ${created.submissionCount} 份提交，共 ¥${Number(created.totalAmount || 0).toFixed(2)}`
    )
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : '冻结结算批次失败（可能当前暂无新的未结算已通过提交）'
    )
  } finally {
    creatingBatch.value = false
  }
}

async function handleMarkBatchPaid(batch: PayoutBatchRecord): Promise<void> {
  payingBatchId.value = batch.batchId
  try {
    await crowdosApi.markPayoutBatchPaid(batch.batchId, {
      paidBy: currentOperatorName.value
    })
    await Promise.all([store.refreshPayoutBatches(), store.refreshSnapshot()])
    message.success(`批次「${batch.title}」已标记为已打款 (PAID)`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '标记已打款失败')
  } finally {
    payingBatchId.value = null
  }
}

watch(
  () => props.initialCampaignId,
  (cid) => {
    if (cid) selectedCampaignId.value = cid
  }
)

watch(
  () => props.initialFormat,
  (fmt) => {
    if (fmt) selectedFormat.value = fmt
  }
)

watch(
  [() => props.show, activeTab],
  ([visible, tab]) => {
    if (visible && tab === 'payouts') {
      void refreshBatches()
    } else if (visible) {
      if (props.initialFormat) {
        selectedFormat.value = props.initialFormat
      }
      void store.refreshPayoutBatches()
    }
  }
)
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="Field-to-Dataset AI 数据集导出 & 劳务结算批次管理"
    class="max-w-3xl w-[95vw] rounded-2xl"
    @update:show="(v) => emit('update:show', v)"
  >
    <NTabs v-model:value="activeTab" type="line" animated size="small">
      <!-- Tab 1: 5-Format AI Dataset Export -->
      <NTabPane name="dataset" tab="AI 数据集导出 (Field-to-Dataset)">
        <div class="space-y-4 pt-2">
          <!-- Campaign & Live Stats Bar -->
          <div class="flex flex-wrap items-end justify-between gap-3">
            <div class="flex-1 min-w-[220px]">
              <div class="text-xs text-[var(--crowdos-text-muted)] mb-1">导出场次 / 工作区</div>
              <NSelect v-model:value="selectedCampaignId" :options="campaignOptions" size="small" />
            </div>
            <div class="flex flex-wrap items-center gap-1.5">
              <NTag size="small" type="info" :bordered="false" class="crowdos-mono">
                工作区 {{ store.activeWorkspaceId }}
              </NTag>
              <NTag size="small" type="success" :bordered="false">
                已通过 {{ workspaceDatasetSummary.approvedSubmissions }}/{{ workspaceDatasetSummary.totalSubmissions }} 份
              </NTag>
              <NTag size="small" type="warning" :bordered="false">
                {{ workspaceDatasetSummary.totalBoxes }} 个 2D 框
              </NTag>
            </div>
          </div>

          <!-- 5-Format Visual Selector Cards -->
          <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
            <button
              v-for="card in FORMAT_CARDS"
              :key="card.format"
              type="button"
              class="text-left p-3.5 rounded-2xl border transition-all space-y-2 cursor-pointer"
              :class="
                selectedFormat === card.format
                  ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)] shadow-sm'
                  : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:border-blue-500/40'
              "
              @click="selectedFormat = card.format"
            >
              <div class="flex items-center justify-between gap-2">
                <div class="flex items-center gap-2 font-semibold text-xs sm:text-sm text-[var(--crowdos-text)]">
                  <component :is="card.icon" class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
                  <span>{{ card.title }}</span>
                </div>
                <NTag size="tiny" :type="card.badgeType" round :bordered="false">
                  {{ card.badge }}
                </NTag>
              </div>
              <p class="m-0 text-[11px] text-[var(--crowdos-text-muted)] leading-relaxed">
                {{ card.subtitle }}
              </p>
              <div class="flex flex-wrap gap-1 pt-0.5">
                <code
                  v-for="f in card.files"
                  :key="f"
                  class="px-1.5 py-0.5 rounded-md bg-[var(--crowdos-surface-muted)] text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono"
                >
                  {{ f }}
                </code>
              </div>
            </button>
          </div>

          <!-- Filter Toggle + 1-Click Download Bar -->
          <NCard size="small" class="rounded-2xl border border-blue-500/25 bg-[var(--crowdos-accent-soft)]">
            <div class="flex flex-wrap items-center justify-between gap-3">
              <label class="inline-flex items-center gap-2 text-xs cursor-pointer text-[var(--crowdos-text)]">
                <NSwitch v-model:value="onlyApproved" size="small" />
                <span>
                  <strong>仅导出已通过审核 (onlyApproved)</strong>
                  <span class="text-[var(--crowdos-text-muted)] ml-1">
                    — 过滤待审/已驳回数据，保障模型训练质量
                  </span>
                </span>
              </label>
              <NButton
                size="small"
                type="primary"
                tag="a"
                :href="datasetZipHref"
                download
              >
                <template #icon><Download class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                下载 {{ selectedFormat }} 数据集 (.zip)
              </NButton>
            </div>
          </NCard>

          <!-- Live Quick Python Snippet Preview -->
          <div class="rounded-2xl border border-[var(--crowdos-border)] bg-slate-950 text-slate-100 p-3.5 space-y-2">
            <div class="flex items-center justify-between gap-2">
              <span class="inline-flex items-center gap-1.5 text-xs font-semibold text-blue-300">
                <Code2 class="w-3.5 h-3.5" :stroke-width="1.85" />
                {{ pythonSnippetTitle }}
              </span>
              <NButton size="tiny" secondary type="info" @click="copyPythonSnippet">
                <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
                复制代码
              </NButton>
            </div>
            <pre class="m-0 text-[11px] leading-relaxed crowdos-mono overflow-x-auto text-emerald-300 whitespace-pre-wrap">{{ pythonSnippet }}</pre>
          </div>
        </div>
      </NTabPane>

      <!-- Tab 2: Frozen Payout Batches -->
      <NTabPane name="payouts">
        <template #tab>
          <span class="inline-flex items-center gap-1.5">
            <span>结算批次冻结 (Payout Batches)</span>
            <NTag
              v-if="store.payoutBatches.length > 0"
              size="tiny"
              round
              type="success"
              :bordered="false"
            >
              {{ store.payoutBatches.length }}
            </NTag>
          </span>
        </template>

        <div class="space-y-4 pt-2">
          <!-- Launch Full M16 Payout Center CTA -->
          <div class="p-3 rounded-2xl border border-emerald-500/30 bg-emerald-500/8 flex flex-wrap items-center justify-between gap-2.5 text-xs">
            <div class="flex items-center gap-2 min-w-0">
              <Wallet class="w-4 h-4 text-emerald-600 dark:text-emerald-400 shrink-0" :stroke-width="1.9" />
              <span class="text-[var(--crowdos-text)]">
                {{
                  t(
                    '需要审批工人提现、扫码查看收款码、上传打款凭证或演练 SPI 支付网关？',
                    'Need withdrawal approvals, worker QR codes, receipts, or SPI gateway execution?'
                  )
                }}
              </span>
            </div>
            <NButton
              size="tiny"
              type="primary"
              @click="() => { emit('update:show', false); emit('open-payout-center') }"
            >
              <template #icon><ExternalLink class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
              {{ t('打开完整结算与支付中心', 'Open Full Payout Center') }}
            </NButton>
          </div>

          <NAlert v-if="!canManagePayouts" type="warning" class="rounded-xl text-xs">
            当前账号非 ADMIN 角色，冻结结算批次、标记打款与下载财务 CSV 需 ADMIN 权限。
          </NAlert>

          <!-- Batch KPI Summary -->
          <div class="grid grid-cols-2 sm:grid-cols-4 gap-2.5 text-center">
            <div class="p-3 rounded-xl bg-amber-500/10 border border-amber-500/25">
              <div class="text-[11px] text-amber-700 dark:text-amber-300">待打款批次</div>
              <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-300 mt-0.5">
                {{ payoutSummary.lockedCount }}
              </div>
            </div>
            <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
              <div class="text-[11px] text-[var(--crowdos-text-muted)]">待打款总额</div>
              <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-400 mt-0.5">
                ¥{{ payoutSummary.totalLockedAmount.toFixed(2) }}
              </div>
            </div>
            <div class="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/25">
              <div class="text-[11px] text-emerald-700 dark:text-emerald-300">已打款批次</div>
              <div class="text-base font-bold crowdos-mono text-emerald-600 dark:text-emerald-300 mt-0.5">
                {{ payoutSummary.paidCount }}
              </div>
            </div>
            <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
              <div class="text-[11px] text-[var(--crowdos-text-muted)]">累计已打款</div>
              <div class="text-base font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-0.5">
                ¥{{ payoutSummary.totalPaidAmount.toFixed(2) }}
              </div>
            </div>
          </div>

          <!-- Inline Create / Freeze Payout Batch Form -->
          <NCard size="small" class="rounded-2xl border border-emerald-500/30 bg-emerald-500/5">
            <div class="space-y-2.5">
              <div class="flex items-center justify-between gap-2 flex-wrap">
                <strong class="inline-flex items-center gap-1.5 text-xs sm:text-sm text-[var(--crowdos-text)]">
                  <Lock class="w-4 h-4 text-emerald-600 dark:text-emerald-400" :stroke-width="1.8" />
                  冻结当前未结算奖励为不可变财务批次（防重复发奖）
                </strong>
                <NTag size="tiny" type="info" :bordered="false" class="crowdos-mono">
                  工作区 {{ store.activeWorkspaceId }}
                </NTag>
              </div>
              <div class="grid grid-cols-1 sm:grid-cols-2 gap-2">
                <NInput
                  v-model:value="batchForm.title"
                  size="small"
                  :disabled="!canManagePayouts"
                  placeholder="批次名称（可选，如：第1期外业采集劳务结算）"
                />
                <NInput
                  v-model:value="batchForm.notes"
                  size="small"
                  :disabled="!canManagePayouts"
                  placeholder="财务备注 / 报销单号（可选）"
                />
              </div>
              <div class="flex flex-wrap items-center justify-between gap-2">
                <span class="text-[11px] text-[var(--crowdos-text-muted)]">
                  自动锁定本工作区内尚未归入任何批次的已审核通过提交，杜绝跨期重复结算。
                </span>
                <NSpace :size="6">
                  <NButton size="small" quaternary :loading="loadingBatches" @click="refreshBatches">
                    <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                    刷新批次
                  </NButton>
                  <NButton
                    size="small"
                    type="primary"
                    :disabled="!canManagePayouts"
                    :loading="creatingBatch"
                    @click="handleCreatePayoutBatch"
                  >
                    <template #icon><Lock class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                    冻结当前未结算奖励为新批次
                  </NButton>
                </NSpace>
              </div>
            </div>
          </NCard>

          <!-- Frozen Payout Batches List -->
          <NScrollbar class="max-h-[320px] pr-1">
            <NEmpty
              v-if="store.payoutBatches.length === 0"
              description="暂无已冻结的结算批次。审核通过并结单任务后，点击上方按钮即可生成财务锁单批次。"
              class="py-8"
            />

            <div v-else class="space-y-2.5">
              <div
                v-for="batch in store.payoutBatches"
                :key="batch.batchId"
                class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-2"
              >
                <div class="flex items-start justify-between gap-2 flex-wrap">
                  <div class="min-w-0 flex-1 space-y-1">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <strong class="text-sm text-[var(--crowdos-text)]">
                        {{ batch.title }}
                      </strong>
                      <NTag
                        size="tiny"
                        round
                        :type="getPayoutBatchStatusMeta(batch.status).type"
                      >
                        {{ getPayoutBatchStatusMeta(batch.status).label }}
                      </NTag>
                      <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                        {{ batch.batchId }}
                      </span>
                    </div>
                    <div class="text-xs text-[var(--crowdos-text-muted)] flex flex-wrap gap-x-3 gap-y-0.5 crowdos-mono">
                      <span class="inline-flex items-center gap-1">
                        <Users class="w-3 h-3" :stroke-width="1.8" />
                        {{ batch.workerCount }} 人
                      </span>
                      <span class="inline-flex items-center gap-1">
                        <FileText class="w-3 h-3" :stroke-width="1.8" />
                        {{ batch.submissionCount }} 份提交
                      </span>
                      <span class="font-bold text-amber-600 dark:text-amber-400">
                        ¥{{ Number(batch.totalAmount || 0).toFixed(2) }}
                      </span>
                      <span class="text-[11px]">
                        创建于 {{ formatShortTime(batch.createdAt) }}
                        <template v-if="batch.createdBy"> · {{ batch.createdBy }}</template>
                      </span>
                      <span v-if="batch.paidAt" class="text-[11px] text-emerald-600 dark:text-emerald-400">
                        打款于 {{ formatShortTime(batch.paidAt) }}
                        <template v-if="batch.paidBy"> · {{ batch.paidBy }}</template>
                      </span>
                    </div>
                    <div v-if="batch.notes" class="text-[11px] text-[var(--crowdos-text-muted)]">
                      备注：{{ batch.notes }}
                    </div>
                  </div>

                  <NSpace :size="6" align="center" class="shrink-0">
                    <NDropdown
                      v-if="canManagePayouts"
                      trigger="click"
                      placement="bottom-end"
                      :options="csvTemplateOptions"
                      @select="(k) => handleBatchCsvTemplateSelect(batch, k)"
                    >
                      <NButton size="tiny" type="info" secondary>
                        <template #icon><FileSpreadsheet class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                        {{ t('导出财务 CSV (3 模板)', 'Export CSV (3 Templates)') }}
                      </NButton>
                    </NDropdown>
                    <NPopconfirm
                      v-if="
                        canManagePayouts &&
                        (String(batch.status).toUpperCase() === 'LOCKED' ||
                          String(batch.status).toUpperCase() === 'APPROVED_FOR_PAYOUT')
                      "
                      @positive-click="handleMarkBatchPaid(batch)"
                    >
                      <template #trigger>
                        <NButton
                          size="tiny"
                          type="success"
                          :loading="payingBatchId === batch.batchId"
                        >
                          <template #icon><Check class="w-3.5 h-3.5" :stroke-width="2" /></template>
                          标记已打款
                        </NButton>
                      </template>
                      确认已向 {{ batch.workerCount }} 位采集员完成打款（合计 ¥{{ Number(batch.totalAmount || 0).toFixed(2) }}）并归档该批次吗？
                    </NPopconfirm>
                  </NSpace>
                </div>

                <!-- Per-Worker Breakdown -->
                <NCollapse v-if="batch.items && batch.items.length > 0" class="pt-1">
                  <NCollapseItem
                    :title="`查看采集员打款明细 (${batch.items.length} 人)`"
                    :name="batch.batchId"
                  >
                    <div class="space-y-1.5">
                      <div
                        v-for="item in batch.items"
                        :key="item.participantId"
                        class="flex items-center justify-between gap-2 text-xs px-2.5 py-1.5 rounded-xl bg-[var(--crowdos-surface-muted)]"
                      >
                        <div class="flex items-center gap-1.5 min-w-0">
                          <strong class="truncate text-[var(--crowdos-text)]">{{ item.displayName || item.participantId }}</strong>
                          <span class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">
                            ({{ item.participantId }})
                          </span>
                          <NTag size="tiny" :bordered="false" type="default">
                            {{ item.approvedCount }} 份通过
                          </NTag>
                          <NTag v-if="item.payoutMethod" size="tiny" :bordered="false" type="info">
                            {{ formatPayoutMethodLabel(item.payoutMethod) }}
                          </NTag>
                          <span
                            v-if="item.accountMasked"
                            class="text-[10.5px] crowdos-mono text-[var(--crowdos-text-muted)]"
                          >
                            {{ item.accountMasked }}
                          </span>
                        </div>
                        <strong class="crowdos-mono text-amber-600 dark:text-amber-400 shrink-0">
                          ¥{{ Number(item.totalReward || 0).toFixed(2) }}
                        </strong>
                      </div>
                    </div>
                  </NCollapseItem>
                </NCollapse>
              </div>
            </div>
          </NScrollbar>

          <!-- Legacy Instant Campaign Payout CSV Fallback Link -->
          <div
            v-if="canManagePayouts"
            class="flex flex-wrap items-center justify-between gap-2 pt-2.5 border-t border-[var(--crowdos-border)] text-xs text-[var(--crowdos-text-muted)]"
          >
            <span>如需导出当前场次的非锁定实时汇总草稿表：</span>
            <NButton
              size="tiny"
              quaternary
              type="success"
              tag="a"
              :href="legacyPayoutCsvHref"
              download
            >
              <template #icon><Download class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              下载实时汇总 payout.csv
            </NButton>
          </div>
        </div>
      </NTabPane>
    </NTabs>

    <template #footer>
      <NSpace justify="end">
        <NButton size="small" secondary @click="emit('update:show', false)">关闭</NButton>
      </NSpace>
    </template>
  </NModal>
</template>
