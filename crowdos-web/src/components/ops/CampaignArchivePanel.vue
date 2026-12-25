<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import {
  NAlert,
  NButton,
  NCheckbox,
  NEmpty,
  NInput,
  NModal,
  NScrollbar,
  NSpace,
  NSpin,
  NTag,
  useMessage
} from 'naive-ui'
import {
  Archive,
  ClipboardList,
  Download,
  Eye,
  FileSpreadsheet,
  FolderArchive,
  Image as ImageIcon,
  RefreshCw,
  ShieldCheck
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { CampaignDetail, CampaignSummary } from '@/types/crowdos'
import {
  formatFullDateTime,
  formatShortTime,
  getTaskStatusMeta,
  isManualReviewTask,
  type PhotoPreviewPayload
} from './opsContext'

const emit = defineEmits<{
  (e: 'preview-photo', payload: PhotoPreviewPayload): void
}>()

const store = useAppStore()
const message = useMessage()

const archiveModalOpen = ref(false)
const archiving = ref(false)
const archiveForm = reactive({
  name: '',
  description: '',
  keepHumanWorkers: true
})

const detailModalOpen = ref(false)
const loadingDetail = ref(false)
const selectedCampaignDetail = ref<CampaignDetail | null>(null)

const archivedCampaigns = computed<CampaignSummary[]>(() =>
  [...store.campaigns].sort((a, b) => (b.archivedAt ?? b.createdAt) - (a.archivedAt ?? a.createdAt))
)

function defaultNextCampaignName(): string {
  const now = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  return `实景采集场次 ${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())} ${pad(now.getHours())}:${pad(now.getMinutes())}`
}

function openArchiveModal(): void {
  archiveForm.name = defaultNextCampaignName()
  archiveForm.description = ''
  archiveForm.keepHumanWorkers = true
  archiveModalOpen.value = true
}

async function handleConfirmArchive(): Promise<void> {
  archiving.value = true
  try {
    const res = await store.archiveAndStartNewCampaign({
      name: archiveForm.name.trim() || defaultNextCampaignName(),
      description: archiveForm.description.trim() || undefined,
      keepHumanWorkers: archiveForm.keepHumanWorkers
    })
    archiveModalOpen.value = false
    message.success(
      `已归档「${res.archivedCampaign.name}」，并开启新场次「${res.activeCampaign.name}」`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '归档场次失败')
  } finally {
    archiving.value = false
  }
}

async function handleInspectCampaign(summary: CampaignSummary): Promise<void> {
  detailModalOpen.value = true
  loadingDetail.value = true
  selectedCampaignDetail.value = null
  try {
    selectedCampaignDetail.value = await crowdosApi.getCampaign(summary.campaignId)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载归档详情失败')
    detailModalOpen.value = false
  } finally {
    loadingDetail.value = false
  }
}

onMounted(() => {
  void store.refreshCampaigns()
})

defineExpose({ openArchiveModal })
</script>

<template>
  <div class="space-y-4">
    <!-- Active Campaign Banner -->
    <div class="crowdos-surface-card p-5 space-y-3.5">
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="space-y-1">
          <div class="flex items-center gap-2 flex-wrap">
            <NTag size="tiny" type="success" round>进行中场次</NTag>
            <strong class="text-sm sm:text-base text-[var(--crowdos-text)]">
              {{ store.activeCampaign?.name || '默认实景采集场次' }}
            </strong>
          </div>
          <p class="m-0 text-xs text-[var(--crowdos-text-muted)]">
            当前场次包含 {{ store.tasks.length }} 个任务 · {{ store.humanWorkerCount }} 位在线真人。归档会将本场全部任务、原图与审核记录完整封存到 H2 与磁盘后开启新场次。
          </p>
        </div>

        <NSpace :size="8" align="center">
          <NButton
            size="small"
            secondary
            tag="a"
            :href="crowdosApi.getDatasetZipUrl('current', true)"
            download
          >
            <template #icon><Download class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            当前数据集 ZIP
          </NButton>
          <NButton
            size="small"
            secondary
            tag="a"
            :href="crowdosApi.getPayoutCsvUrl('current')"
            download
          >
            <template #icon><FileSpreadsheet class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            劳务 CSV
          </NButton>
          <NButton size="small" type="primary" @click="openArchiveModal">
            <template #icon><Archive class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            归档当前场次，开启新场次
          </NButton>
        </NSpace>
      </div>
    </div>

    <!-- Campaign History List -->
    <div class="crowdos-surface-card p-5 space-y-4">
      <div class="flex items-center justify-between gap-2">
        <div class="flex items-center gap-2">
          <FolderArchive class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
          <h3 class="text-sm font-semibold text-[var(--crowdos-text)] m-0">
            历史场次归档列表 ({{ archivedCampaigns.length }})
          </h3>
        </div>
        <NButton size="tiny" quaternary @click="store.refreshCampaigns()">
          <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          刷新归档列表
        </NButton>
      </div>

      <NEmpty
        v-if="archivedCampaigns.length === 0"
        description="暂无历史场次归档记录。完成本轮实景采集后，点击上方「归档当前场次」即可永久留档。"
        class="py-10"
      />

      <div v-else class="grid grid-cols-1 lg:grid-cols-2 gap-4">
        <div
          v-for="camp in archivedCampaigns"
          :key="camp.campaignId"
          class="p-4 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/45 hover:border-blue-500/40 transition-colors cursor-pointer space-y-3"
          @click="handleInspectCampaign(camp)"
        >
          <div class="flex items-start justify-between gap-3">
            <div class="min-w-0">
              <div class="flex items-center gap-2 flex-wrap">
                <strong class="text-sm text-[var(--crowdos-text)] truncate">{{ camp.name }}</strong>
                <NTag
                  size="tiny"
                  round
                  :type="camp.status === 'ACTIVE' ? 'success' : 'info'"
                  :bordered="false"
                >
                  {{ camp.status === 'ACTIVE' ? '当前活跃' : '已归档' }}
                </NTag>
              </div>
              <div v-if="camp.description" class="text-xs text-[var(--crowdos-text-muted)] mt-1">
                {{ camp.description }}
              </div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-1">
                <span>
                  创建 {{ formatShortTime(camp.createdAt) }}
                  <span v-if="camp.archivedAt"> · 归档 {{ formatShortTime(camp.archivedAt) }}</span>
                </span>
                <a
                  :href="crowdosApi.getDatasetZipUrl(camp.campaignId, true)"
                  download
                  class="text-[var(--crowdos-accent)] hover:underline"
                  @click.stop
                >
                  dataset.zip
                </a>
                <a
                  :href="crowdosApi.getPayoutCsvUrl(camp.campaignId)"
                  download
                  class="text-emerald-600 dark:text-emerald-400 hover:underline"
                  @click.stop
                >
                  payout.csv
                </a>
              </div>
            </div>

            <NButton size="tiny" secondary type="primary" @click.stop="handleInspectCampaign(camp)">
              <template #icon><Eye class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              回看详情
            </NButton>
          </div>

          <div class="pt-2.5 border-t border-[var(--crowdos-border)] flex flex-wrap gap-4 text-xs crowdos-mono text-[var(--crowdos-text-muted)]">
            <span>任务 {{ camp.completedTaskCount }}/{{ camp.taskCount }}</span>
            <span>提交 {{ camp.submissionCount }} 份</span>
            <span class="text-amber-600 dark:text-amber-400 font-semibold">
              已发奖励 ¥{{ camp.totalRewardPaid.toFixed(2) }}
            </span>
          </div>
        </div>
      </div>
    </div>

    <!-- Archive & Start New Campaign Modal -->
    <NModal
      v-model:show="archiveModalOpen"
      preset="card"
      title="归档当前场次，开启新场次"
      class="max-w-lg w-[94vw] rounded-2xl"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div class="space-y-3.5">
        <NAlert type="info" :bordered="false" class="text-xs rounded-xl">
          归档会将当前场次的全部任务、现场照片、审核记录与派发奖励完整封存到 H2 数据库与磁盘目录，随时可回看复盘。
        </NAlert>

        <div class="space-y-1.5">
          <div class="text-xs font-medium text-[var(--crowdos-text)]">归档场次名称</div>
          <NInput
            v-model:value="archiveForm.name"
            placeholder="例如：长安校区实景联调第 1 场"
          />
        </div>

        <div class="space-y-1.5">
          <div class="text-xs font-medium text-[var(--crowdos-text)]">场次备注 / 采集目标（可选）</div>
          <NInput
            v-model:value="archiveForm.description"
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 4 }"
            placeholder="记录本场实景采集的区域、参与小组或任务主题"
          />
        </div>

        <div class="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/25">
          <NCheckbox v-model:checked="archiveForm.keepHumanWorkers">
            <span class="font-medium text-xs text-emerald-800 dark:text-emerald-200">
              保留真人档案、累计信誉与收益（推荐默认勾选）
            </span>
          </NCheckbox>
          <p class="m-0 mt-1 pl-6 text-[11px] text-emerald-700/85 dark:text-emerald-300/80">
            勾选后，已注册的真人采集员会无缝保留在新场次中，无需重新扫码建号，历史信誉分和累计收益延续累计。
          </p>
        </div>
      </div>

      <template #footer>
        <NSpace justify="end">
          <NButton size="small" @click="archiveModalOpen = false">取消</NButton>
          <NButton size="small" type="primary" :loading="archiving" @click="handleConfirmArchive">
            <template #icon><Archive class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            确认归档并开启新场次
          </NButton>
        </NSpace>
      </template>
    </NModal>

    <!-- Historical Campaign Detail Inspector Modal -->
    <NModal
      v-model:show="detailModalOpen"
      preset="card"
      :title="`场次历史回看 · ${selectedCampaignDetail?.name || ''}`"
      class="max-w-3xl w-[95vw] rounded-2xl"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div v-if="loadingDetail" class="py-12 flex justify-center">
        <NSpin description="正在从 H2 归档库读取历史任务、原图与审核记录..." />
      </div>

      <div v-else-if="selectedCampaignDetail" class="space-y-4">
        <div class="grid grid-cols-2 sm:grid-cols-4 gap-2.5 text-center">
          <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)]">
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">历史任务</div>
            <div class="text-base font-bold crowdos-mono text-[var(--crowdos-text)]">
              {{ selectedCampaignDetail.snapshot?.tasks?.length ?? selectedCampaignDetail.taskCount }}
            </div>
          </div>
          <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)]">
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">现场原图</div>
            <div class="text-base font-bold crowdos-mono text-[var(--crowdos-accent)]">
              {{ selectedCampaignDetail.mediaItems.length }}
            </div>
          </div>
          <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)]">
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">审核记录</div>
            <div class="text-base font-bold crowdos-mono text-emerald-600 dark:text-emerald-400">
              {{ selectedCampaignDetail.reviews.length }}
            </div>
          </div>
          <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)]">
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">已发奖励</div>
            <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-400">
              ¥{{ selectedCampaignDetail.totalRewardPaid.toFixed(2) }}
            </div>
          </div>
        </div>

        <div class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
          场次 ID：{{ selectedCampaignDetail.campaignId }} · 创建于
          {{ formatFullDateTime(selectedCampaignDetail.createdAt) }}
          <span v-if="selectedCampaignDetail.archivedAt">
            · 归档于 {{ formatFullDateTime(selectedCampaignDetail.archivedAt) }}
          </span>
        </div>

        <NScrollbar class="max-h-[55vh] pr-1">
          <div class="space-y-4">
            <!-- Archived Original Photos Gallery -->
            <div v-if="selectedCampaignDetail.mediaItems.length > 0" class="space-y-2">
              <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
                <ImageIcon class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
                本场次历史现场原图 ({{ selectedCampaignDetail.mediaItems.length }})
              </div>
              <div class="grid grid-cols-3 sm:grid-cols-5 gap-2">
                <div
                  v-for="media in selectedCampaignDetail.mediaItems"
                  :key="media.id"
                  class="relative group rounded-xl overflow-hidden border border-[var(--crowdos-border)] aspect-square bg-slate-900 cursor-pointer"
                  @click="
                    emit('preview-photo', {
                      imageUrl: crowdosApi.getMediaUrl(media.id),
                      title: `归档原图 · ${media.fileName || media.id}`,
                      subtitle: `${media.caption || '现场实景照片'} · ${formatFullDateTime(media.createdAt)}`,
                      metaTags: media.taskId ? [{ label: `任务 ${media.taskId}`, type: 'info' }] : []
                    })
                  "
                >
                  <img
                    :src="crowdosApi.getMediaUrl(media.id)"
                    :alt="media.caption || '历史原图'"
                    class="w-full h-full object-cover group-hover:scale-105 transition-transform"
                  />
                  <div class="absolute inset-x-0 bottom-0 bg-slate-950/70 text-[10px] text-white px-1.5 py-0.5 truncate">
                    {{ media.taskId || media.id }}
                  </div>
                </div>
              </div>
            </div>

            <!-- Archived Tasks & Rewards -->
            <div class="space-y-2">
              <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
                <ClipboardList class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
                历史任务与发奖明细 ({{ selectedCampaignDetail.snapshot?.tasks?.length ?? 0 }})
              </div>
              <NEmpty
                v-if="!(selectedCampaignDetail.snapshot?.tasks?.length)"
                description="该场次快照中暂无任务记录"
                class="py-4"
              />
              <div v-else class="space-y-2">
                <div
                  v-for="t in selectedCampaignDetail.snapshot!.tasks"
                  :key="t.id"
                  class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 space-y-1"
                >
                  <div class="flex items-center justify-between gap-2 flex-wrap">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <strong class="text-xs text-[var(--crowdos-text)]">{{ t.title }}</strong>
                      <NTag size="tiny" :type="getTaskStatusMeta(t.status).type" round>
                        {{ getTaskStatusMeta(t.status).label }}
                      </NTag>
                      <NTag v-if="isManualReviewTask(t)" size="tiny" type="info" :bordered="false">
                        人工审图验收
                      </NTag>
                    </div>
                    <span class="text-[11px] crowdos-mono text-amber-600 dark:text-amber-400 font-semibold">
                      奖励池 ¥{{ t.rewardPool }}
                    </span>
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                    {{ t.id }} · 坐标 ({{ t.x.toFixed(1) }}, {{ t.y.toFixed(1) }}) · 提交 {{ t.submissionCount }} 份
                  </div>
                  <div
                    v-if="Object.keys(t.rewardAllocations ?? {}).length > 0"
                    class="flex flex-wrap gap-1 pt-1"
                  >
                    <NTag
                      v-for="(amt, pid) in t.rewardAllocations"
                      :key="pid"
                      size="tiny"
                      type="success"
                      :bordered="false"
                    >
                      {{ pid }} +¥{{ Number(amt).toFixed(2) }}
                    </NTag>
                  </div>
                </div>
              </div>
            </div>

            <!-- Archived Review Logs -->
            <div v-if="selectedCampaignDetail.reviews.length > 0" class="space-y-2">
              <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
                <ShieldCheck class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
                历史人工审核日志 ({{ selectedCampaignDetail.reviews.length }})
              </div>
              <div class="space-y-1.5">
                <div
                  v-for="rev in selectedCampaignDetail.reviews"
                  :key="rev.reviewId"
                  class="p-2.5 rounded-xl border border-[var(--crowdos-border)] text-xs flex flex-wrap items-center justify-between gap-2"
                >
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <NTag
                      size="tiny"
                      :type="rev.decision === 'APPROVE' ? 'success' : 'error'"
                      round
                    >
                      {{ rev.decision === 'APPROVE' ? '通过' : '驳回' }}
                    </NTag>
                    <span class="crowdos-mono">{{ rev.taskId }}</span>
                    <span>· 工人 {{ rev.participantId }}</span>
                    <span v-if="rev.reason" class="text-[var(--crowdos-text-muted)]">· {{ rev.reason }}</span>
                    <NTag v-if="rev.distanceWarning" size="tiny" type="error" :bordered="false">
                      异地预警
                    </NTag>
                    <NTag v-if="rev.credibilityDelta !== 0" size="tiny" type="warning" :bordered="false">
                      信誉 {{ rev.credibilityDelta > 0 ? `+${rev.credibilityDelta}` : rev.credibilityDelta }}
                    </NTag>
                  </div>
                  <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                    {{ formatShortTime(rev.reviewedAt) }}
                  </span>
                </div>
              </div>
            </div>
          </div>
        </NScrollbar>
      </div>

      <template #footer>
        <NSpace justify="end">
          <NButton size="small" type="primary" @click="detailModalOpen = false">关闭</NButton>
        </NSpace>
      </template>
    </NModal>
  </div>
</template>
