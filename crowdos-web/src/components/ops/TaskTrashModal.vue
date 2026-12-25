<script setup lang="ts">
import { ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NEmpty,
  NModal,
  NPopconfirm,
  NSpace,
  NSpin,
  NTag,
  NTooltip,
  useMessage
} from 'naive-ui'
import { RefreshCw, RotateCcw, ShieldAlert, Trash2, User } from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { LiveTaskView } from '@/types/crowdos'
import { useI18n } from '@/utils/i18n'
import { formatFullDateTime, getTaskStatusMeta } from './opsContext'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'restored', task: LiveTaskView): void
  (e: 'purged', taskId: string): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const loading = ref(false)
const restoringId = ref<string | null>(null)
const purgingId = ref<string | null>(null)
const errorText = ref('')

async function loadTrash(): Promise<void> {
  loading.value = true
  errorText.value = ''
  try {
    await store.refreshTrashedTasks()
  } catch (err) {
    errorText.value =
      err instanceof Error ? err.message : t('加载回收站失败', 'Failed to load recycle bin')
  } finally {
    loading.value = false
  }
}

async function handleRestore(task: LiveTaskView): Promise<void> {
  restoringId.value = task.id
  try {
    const restored = await crowdosApi.restoreTask(task.id)
    await Promise.all([store.refreshSnapshot(), store.refreshTrashedTasks()])
    message.success(
      t(`已从回收站恢复任务「${restored.title}」`, `Restored task "${restored.title}"`)
    )
    emit('restored', restored)
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('恢复任务失败', 'Failed to restore task'))
  } finally {
    restoringId.value = null
  }
}

async function handlePurge(task: LiveTaskView): Promise<void> {
  purgingId.value = task.id
  try {
    await crowdosApi.purgeTask(task.id)
    await store.refreshTrashedTasks()
    message.success(
      t(`已永久清空任务「${task.title}」`, `Permanently purged task "${task.title}"`)
    )
    emit('purged', task.id)
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('彻底清空失败', 'Failed to purge task'))
  } finally {
    purgingId.value = null
  }
}

watch(
  () => props.show,
  (open) => {
    if (open) {
      void loadTrash()
    }
  }
)
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    class="max-w-3xl w-[95vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <template #header>
      <div class="flex items-center justify-between gap-2 flex-wrap">
        <div class="flex items-center gap-2.5 min-w-0">
          <div class="w-8 h-8 rounded-xl bg-rose-500/12 text-rose-600 dark:text-rose-400 flex items-center justify-center shrink-0">
            <Trash2 class="w-4 h-4" :stroke-width="1.9" />
          </div>
          <div class="min-w-0">
            <div class="flex items-center gap-2">
              <span class="text-sm font-semibold text-[var(--crowdos-text)]">
                {{ t('任务回收站 (Recycle Bin)', 'Task Recycle Bin') }}
              </span>
              <NTag size="tiny" round type="warning" :bordered="false" class="crowdos-mono">
                {{ store.trashedTasks.length }}
              </NTag>
            </div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate">
              {{ t('误删任务可在此一键恢复至原状态；仅管理员允许彻底物理清空', 'Restore soft-deleted tasks in one click; permanent purge is ADMIN-only') }}
            </div>
          </div>
        </div>

        <NButton size="small" secondary :loading="loading" @click="loadTrash">
          <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
          {{ t('刷新', 'Refresh') }}
        </NButton>
      </div>
    </template>

    <div class="space-y-3.5">
      <NAlert v-if="errorText" type="error" class="rounded-xl text-xs">
        {{ errorText }}
      </NAlert>

      <div
        v-if="!store.isAdmin"
        class="px-3.5 py-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] flex items-center gap-2 text-xs text-[var(--crowdos-text-muted)]"
      >
        <ShieldAlert class="w-4 h-4 text-amber-500 shrink-0" :stroke-width="1.9" />
        <span>
          {{
            t(
              '当前仅展示由您发布且被软删除的任务；彻底物理清空需系统管理员 (ADMIN) 权限。',
              'Showing soft-deleted tasks owned by you; permanent purge requires ADMIN privileges.'
            )
          }}
        </span>
      </div>

      <NSpin :show="loading">
        <NEmpty
          v-if="!loading && store.trashedTasks.length === 0"
          :description="t('回收站为空，暂无已软删除的任务', 'Recycle bin is empty')"
          class="py-10"
        />

        <div v-else class="space-y-2.5 max-h-[56vh] overflow-y-auto pr-1">
          <div
            v-for="task in store.trashedTasks"
            :key="task.id"
            class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-2"
          >
            <div class="flex items-start justify-between gap-3 flex-wrap">
              <div class="min-w-0 flex-1 space-y-1">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-sm text-[var(--crowdos-text)]">{{ task.title }}</strong>
                  <NTag size="tiny" :type="getTaskStatusMeta(task.status).type" round :bordered="false">
                    {{ getTaskStatusMeta(task.status).label }}
                  </NTag>
                  <span class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">
                    {{ task.id }}
                  </span>
                </div>

                <div class="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                  <span class="text-amber-600 dark:text-amber-400 font-semibold">
                    ¥{{ task.rewardPool }}
                  </span>
                  <span>
                    {{ t('已有提交', 'Submissions') }}: {{ task.submissionCount }}/{{ task.minSubmissions }}
                  </span>
                  <span v-if="task.creatorDisplayName" class="inline-flex items-center gap-1">
                    <User class="w-3 h-3" :stroke-width="1.8" />
                    {{ t(`由 ${task.creatorDisplayName} 发布`, `By ${task.creatorDisplayName}`) }}
                  </span>
                </div>

                <div class="p-2 rounded-xl bg-[var(--crowdos-surface-muted)]/75 text-[11px] text-[var(--crowdos-text-muted)] flex flex-wrap gap-x-3 gap-y-0.5">
                  <span>
                    {{ t('删除时间：', 'Deleted at: ') }}
                    <strong class="crowdos-mono text-[var(--crowdos-text)]">
                      {{ formatFullDateTime(task.deletedAt) }}
                    </strong>
                  </span>
                  <span v-if="task.deletedBy">
                    {{ t('操作人：', 'By: ') }}
                    <strong class="text-[var(--crowdos-text)]">{{ task.deletedBy }}</strong>
                  </span>
                  <span v-if="task.deleteReason">
                    {{ t('原因：', 'Reason: ') }}
                    <span class="text-[var(--crowdos-text)]">{{ task.deleteReason }}</span>
                  </span>
                </div>
              </div>

              <NSpace :size="6" align="center" class="shrink-0">
                <NButton
                  size="small"
                  type="primary"
                  secondary
                  :loading="restoringId === task.id"
                  @click="handleRestore(task)"
                >
                  <template #icon><RotateCcw class="w-3.5 h-3.5" :stroke-width="1.9" /></template>
                  {{ t('一键恢复', 'Restore') }}
                </NButton>

                <NPopconfirm
                  v-if="store.isAdmin"
                  @positive-click="handlePurge(task)"
                >
                  <template #trigger>
                    <NButton
                      size="small"
                      type="error"
                      quaternary
                      :loading="purgingId === task.id"
                    >
                      <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                      {{ t('彻底清空', 'Purge') }}
                    </NButton>
                  </template>
                  {{
                    t(
                      `确认永久物理清空任务「${task.title}」吗？清空后将无法恢复！`,
                      `Permanently purge "${task.title}"? This action cannot be undone!`
                    )
                  }}
                </NPopconfirm>

                <NTooltip v-else trigger="hover">
                  <template #trigger>
                    <NButton size="small" type="error" quaternary disabled>
                      <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                      {{ t('彻底清空', 'Purge') }}
                    </NButton>
                  </template>
                  {{ t('仅 ADMIN 管理员允许彻底清空回收站任务', 'Permanent purge is restricted to ADMIN') }}
                </NTooltip>
              </NSpace>
            </div>
          </div>
        </div>
      </NSpin>
    </div>

    <template #footer>
      <div class="flex items-center justify-end">
        <NButton size="small" secondary @click="emit('update:show', false)">
          {{ t('关闭', 'Close') }}
        </NButton>
      </div>
    </template>
  </NModal>
</template>
