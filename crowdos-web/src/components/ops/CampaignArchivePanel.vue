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
  return `校园实景采集场次 ${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())} ${pad(now.getHours())}:${pad(now.getMinutes())}`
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
</script>

<template>
  <div class="space-y-3">
    <!-- Active Campaign Banner + Archive CTA -->
    <div class="p-3.5 rounded-xl border border-sky-200 dark:border-sky-800/60 bg-gradient-to-br from-sky-50/90 via-white to-cyan-50/70 dark:from-sky-950/40 dark:via-slate-900/60 dark:to-cyan-950/30 space-y-2.5">
      <div class="flex items-start justify-between gap-2 flex-wrap">
        <div>
          <div class="flex items-center gap-1.5">
            <NTag size="tiny" type="success" round>进行中场次</NTag>
            <strong class="text-sm text-slate-900 dark:text-slate-100">
              {{ store.activeCampaign?.name || '默认实景采集场次' }}
            </strong>
          </div>
          <div class="text-[11px] text-slate-500 dark:text-slate-400 mt-1">
            当前场次包含 {{ store.tasks.length }} 个任务 · {{ store.humanWorkerCount }} 位在线真人。点击下方按钮将本场全部任务、原图和审核记录安全封存后开启新场次。
          </div>
        </div>
      </div>

      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex flex-wrap items-center gap-1.5">
          <NButton size="small" type="primary" @click="openArchiveModal">
            📦 归档当前场次，开启新场次
          </NButton>
          <NButton
            size="small"
            type="info"
            secondary
            tag="a"
            :href="crowdosApi.getDatasetZipUrl('current', true)"
            download
          >
            ⬇ 当前数据集 ZIP
          </NButton>
          <NButton
            size="small"
            type="success"
            secondary
            tag="a"
            :href="crowdosApi.getPayoutCsvUrl('current')"
            download
          >
            💰 劳务 CSV
          </NButton>
        </div>
        <NButton size="tiny" quaternary @click="store.refreshCampaigns()">↻ 刷新归档列表</NButton>
      </div>
    </div>

    <!-- Campaign History List -->
    <NScrollbar class="max-h-[450px] pr-1">
      <NEmpty
        v-if="archivedCampaigns.length === 0"
        description="暂无历史场次归档记录。完成本轮实景采集后，点击上方「归档当前场次」即可永久留档。"
        class="py-8"
      />

      <div v-else class="space-y-2.5">
        <div
          v-for="camp in archivedCampaigns"
          :key="camp.campaignId"
          class="p-3 rounded-xl border border-slate-200 dark:border-slate-700/80 bg-white/80 dark:bg-slate-800/40 hover:border-sky-400/70 transition-colors cursor-pointer"
          @click="handleInspectCampaign(camp)"
        >
          <div class="flex items-start justify-between gap-2">
            <div>
              <div class="flex items-center gap-1.5 flex-wrap">
                <strong class="text-sm text-slate-900 dark:text-slate-100">{{ camp.name }}</strong>
                <NTag
                  size="tiny"
                  round
                  :type="camp.status === 'ACTIVE' ? 'success' : 'info'"
                  :bordered="false"
                >
                  {{ camp.status === 'ACTIVE' ? '当前活跃' : '已归档' }}
                </NTag>
              </div>
              <div v-if="camp.description" class="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                {{ camp.description }}
              </div>
              <div class="text-[11px] text-slate-400 crowdos-mono mt-1 flex flex-wrap items-center gap-2">
                <span>
                  创建 {{ formatShortTime(camp.createdAt) }}
                  <span v-if="camp.archivedAt"> · 归档 {{ formatShortTime(camp.archivedAt) }}</span>
                </span>
                <a
                  :href="crowdosApi.getDatasetZipUrl(camp.campaignId, true)"
                  download
                  class="text-sky-500 hover:underline"
                  @click.stop
                >
                  ⬇ dataset.zip
                </a>
                <a
                  :href="crowdosApi.getPayoutCsvUrl(camp.campaignId)"
                  download
                  class="text-emerald-500 hover:underline"
                  @click.stop
                >
                  💰 payout.csv
                </a>
              </div>
            </div>

            <NButton size="tiny" secondary type="info" @click.stop="handleInspectCampaign(camp)">
              🔍 回看详情
            </NButton>
          </div>

          <div class="mt-2 pt-2 border-t border-slate-200/70 dark:border-slate-700/60 flex flex-wrap gap-3 text-[11px] crowdos-mono text-slate-600 dark:text-slate-300">
            <span>任务 {{ camp.completedTaskCount }}/{{ camp.taskCount }}</span>
            <span>提交 {{ camp.submissionCount }} 份</span>
            <span class="text-amber-600 dark:text-amber-400 font-semibold">
              已发奖励 ¥{{ camp.totalRewardPaid.toFixed(2) }}
            </span>
          </div>
        </div>
      </div>
    </NScrollbar>

    <!-- Archive & Start New Campaign Modal -->
    <NModal
      v-model:show="archiveModalOpen"
      preset="card"
      title="📦 归档当前场次，开启新场次"
      class="max-w-lg w-[94vw]"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div class="space-y-3.5">
        <NAlert type="info" :bordered="false" class="text-xs rounded-xl">
          不同于破坏性清空，归档会将当前场次的全部任务、现场照片、审核记录与派发奖励完整封存到 H2 数据库与磁盘目录，随时可回看复盘。
        </NAlert>

        <div class="space-y-1.5">
          <div class="text-xs font-medium text-slate-700 dark:text-slate-200">归档场次名称</div>
          <NInput
            v-model:value="archiveForm.name"
            placeholder="例如：西工大实景联调第1场"
          />
        </div>

        <div class="space-y-1.5">
          <div class="text-xs font-medium text-slate-700 dark:text-slate-200">
            场次备注 / 采集目标（可选）
          </div>
          <NInput
            v-model:value="archiveForm.description"
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 4 }"
            placeholder="记录本场实景采集的校区、参与小组或任务主题"
          />
        </div>

        <div class="p-3 rounded-xl bg-emerald-50/70 dark:bg-emerald-950/25 border border-emerald-200/80 dark:border-emerald-800/50">
          <NCheckbox v-model:checked="archiveForm.keepHumanWorkers">
            <span class="font-medium text-xs text-emerald-900 dark:text-emerald-200">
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
            📦 确认归档并开启新场次
          </NButton>
        </NSpace>
      </template>
    </NModal>

    <!-- Historical Campaign Detail Inspector Modal -->
    <NModal
      v-model:show="detailModalOpen"
      preset="card"
      :title="`🗂️ 场次历史回看 · ${selectedCampaignDetail?.name || ''}`"
      class="max-w-3xl w-[95vw]"
      :segmented="{ content: true, footer: 'soft' }"
    >
      <div v-if="loadingDetail" class="py-12 flex justify-center">
        <NSpin description="正在从 H2 归档库读取历史任务、原图与审核记录..." />
      </div>

      <div v-else-if="selectedCampaignDetail" class="space-y-4">
        <!-- Overview Header -->
        <div class="grid grid-cols-2 sm:grid-cols-4 gap-2 text-center">
          <div class="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60">
            <div class="text-[11px] text-slate-400">历史任务</div>
            <div class="text-base font-bold crowdos-mono">
              {{ selectedCampaignDetail.snapshot?.tasks?.length ?? selectedCampaignDetail.taskCount }}
            </div>
          </div>
          <div class="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60">
            <div class="text-[11px] text-slate-400">现场原图</div>
            <div class="text-base font-bold crowdos-mono text-sky-500">
              {{ selectedCampaignDetail.mediaItems.length }}
            </div>
          </div>
          <div class="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60">
            <div class="text-[11px] text-slate-400">审核记录</div>
            <div class="text-base font-bold crowdos-mono text-emerald-500">
              {{ selectedCampaignDetail.reviews.length }}
            </div>
          </div>
          <div class="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60">
            <div class="text-[11px] text-slate-400">已发奖励</div>
            <div class="text-base font-bold crowdos-mono text-amber-500">
              ¥{{ selectedCampaignDetail.totalRewardPaid.toFixed(2) }}
            </div>
          </div>
        </div>

        <div class="text-xs text-slate-500 dark:text-slate-400 crowdos-mono">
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
              <div class="text-xs font-semibold text-slate-700 dark:text-slate-200">
                🖼️ 本场次历史现场原图 ({{ selectedCampaignDetail.mediaItems.length }})
              </div>
              <div class="grid grid-cols-3 sm:grid-cols-5 gap-2">
                <div
                  v-for="media in selectedCampaignDetail.mediaItems"
                  :key="media.id"
                  class="relative group rounded-lg overflow-hidden border border-slate-200 dark:border-slate-700 aspect-square bg-slate-900 cursor-pointer"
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
                  <div class="absolute inset-x-0 bottom-0 bg-slate-950/70 text-[10px] text-white px-1 py-0.5 truncate">
                    {{ media.taskId || media.id }}
                  </div>
                </div>
              </div>
            </div>

            <!-- Archived Tasks & Rewards -->
            <div class="space-y-2">
              <div class="text-xs font-semibold text-slate-700 dark:text-slate-200">
                📋 历史任务与发奖明细 ({{ selectedCampaignDetail.snapshot?.tasks?.length ?? 0 }})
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
                  class="p-2.5 rounded-xl border border-slate-200 dark:border-slate-700/80 bg-slate-50/70 dark:bg-slate-800/40 space-y-1"
                >
                  <div class="flex items-center justify-between gap-2 flex-wrap">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <strong class="text-xs">{{ t.title }}</strong>
                      <NTag size="tiny" :type="getTaskStatusMeta(t.status).type" round>
                        {{ getTaskStatusMeta(t.status).label }}
                      </NTag>
                      <NTag v-if="isManualReviewTask(t)" size="tiny" type="info" :bordered="false">
                        人工审图验收
                      </NTag>
                    </div>
                    <span class="text-[11px] crowdos-mono text-amber-500 font-semibold">
                      奖励池 ¥{{ t.rewardPool }}
                    </span>
                  </div>
                  <div class="text-[11px] text-slate-500 crowdos-mono">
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
              <div class="text-xs font-semibold text-slate-700 dark:text-slate-200">
                🔍 历史人工审核日志 ({{ selectedCampaignDetail.reviews.length }})
              </div>
              <div class="space-y-1.5">
                <div
                  v-for="rev in selectedCampaignDetail.reviews"
                  :key="rev.reviewId"
                  class="p-2 rounded-lg border border-slate-200/80 dark:border-slate-700/70 text-xs flex flex-wrap items-center justify-between gap-2"
                >
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <NTag
                      size="tiny"
                      :type="rev.decision === 'APPROVE' ? 'success' : 'error'"
                      round
                    >
                      {{ rev.decision === 'APPROVE' ? '✅ 通过' : '❌ 驳回' }}
                    </NTag>
                    <span class="crowdos-mono">{{ rev.taskId }}</span>
                    <span>· 工人 {{ rev.participantId }}</span>
                    <span v-if="rev.reason" class="text-slate-500">· {{ rev.reason }}</span>
                    <NTag v-if="rev.distanceWarning" size="tiny" type="error" :bordered="false">
                      ⚠️ 异地预警
                    </NTag>
                    <NTag v-if="rev.credibilityDelta !== 0" size="tiny" type="warning" :bordered="false">
                      信誉 {{ rev.credibilityDelta > 0 ? `+${rev.credibilityDelta}` : rev.credibilityDelta }}
                    </NTag>
                  </div>
                  <span class="text-[11px] text-slate-400 crowdos-mono">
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
