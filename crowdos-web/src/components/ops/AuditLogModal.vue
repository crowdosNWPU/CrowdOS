<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NEmpty,
  NInput,
  NModal,
  NSelect,
  NSpace,
  NSpin,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { Download, RefreshCw, ScrollText, Search, ShieldAlert } from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { AuditLogRecord } from '@/types/crowdos'
import { formatAuditActionLabel, useI18n } from '@/utils/i18n'
import { formatFullDateTime } from './opsContext'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const loading = ref(false)
const logs = ref<AuditLogRecord[]>([])
const actionFilter = ref<string | null>(null)
const actorFilter = ref<string>('')
const limit = ref<number>(100)
const errorText = ref('')

const actionOptions = computed<SelectOption[]>(() => [
  { label: t('全部动作', 'All Actions'), value: '' },
  { label: `${formatAuditActionLabel('TASK_CREATE')} (TASK_CREATE)`, value: 'TASK_CREATE' },
  { label: `${formatAuditActionLabel('TASK_EDIT')} (TASK_EDIT)`, value: 'TASK_EDIT' },
  { label: `${formatAuditActionLabel('TASK_DELETE')} (TASK_DELETE)`, value: 'TASK_DELETE' },
  { label: `${formatAuditActionLabel('TASK_RESTORE')} (TASK_RESTORE)`, value: 'TASK_RESTORE' },
  { label: `${formatAuditActionLabel('TASK_PURGE')} (TASK_PURGE)`, value: 'TASK_PURGE' },
  { label: `${formatAuditActionLabel('PARTICIPANT_EVICT')} (PARTICIPANT_EVICT)`, value: 'PARTICIPANT_EVICT' },
  { label: `${formatAuditActionLabel('AUTH_SETTINGS_UPDATE')} (AUTH_SETTINGS_UPDATE)`, value: 'AUTH_SETTINGS_UPDATE' },
  { label: `${formatAuditActionLabel('ROLE_CHANGE')} (ROLE_CHANGE)`, value: 'ROLE_CHANGE' },
  { label: `${formatAuditActionLabel('PAYOUT_BATCH_CREATE')} (PAYOUT_BATCH_CREATE)`, value: 'PAYOUT_BATCH_CREATE' },
  { label: `${formatAuditActionLabel('PAYOUT_BATCH_APPROVE')} (PAYOUT_BATCH_APPROVE)`, value: 'PAYOUT_BATCH_APPROVE' },
  { label: `${formatAuditActionLabel('PAYOUT_BATCH_PAID')} (PAYOUT_BATCH_PAID)`, value: 'PAYOUT_BATCH_PAID' },
  { label: `${formatAuditActionLabel('PAYOUT_BATCH_RECEIPT')} (PAYOUT_BATCH_RECEIPT)`, value: 'PAYOUT_BATCH_RECEIPT' },
  { label: `${formatAuditActionLabel('WITHDRAWAL_REJECT')} (WITHDRAWAL_REJECT)`, value: 'WITHDRAWAL_REJECT' }
])

const limitOptions = computed<SelectOption[]>(() => [
  { label: t('最近 50 条', 'Last 50'), value: 50 },
  { label: t('最近 100 条', 'Last 100'), value: 100 },
  { label: t('最近 200 条', 'Last 200'), value: 200 },
  { label: t('最近 500 条', 'Last 500'), value: 500 }
])

const csvExportHref = computed<string>(() =>
  crowdosApi.getAuditLogsCsvUrl({
    action: actionFilter.value || undefined,
    actor: actorFilter.value.trim() || undefined,
    limit: limit.value,
    workspaceId: store.activeWorkspaceId || undefined
  })
)

function actionTagType(action?: string | null): 'info' | 'success' | 'warning' | 'error' | 'default' {
  const norm = String(action || '').toUpperCase()
  if (norm.includes('DELETE') || norm.includes('PURGE') || norm.includes('EVICT') || norm.includes('REJECT')) {
    return 'error'
  }
  if (norm.includes('PAID') || norm.includes('RESTORE') || norm.includes('CREATE') || norm.includes('APPROVE')) {
    return 'success'
  }
  if (norm.includes('AUTH') || norm.includes('ROLE') || norm.includes('EDIT') || norm.includes('UPDATE')) {
    return 'warning'
  }
  return 'info'
}

function roleTagType(role?: string | null): 'info' | 'warning' | 'success' | 'default' {
  const norm = String(role || '').toUpperCase()
  if (norm === 'ADMIN') return 'info'
  if (norm === 'REVIEWER') return 'warning'
  if (norm === 'MEMBER') return 'success'
  return 'default'
}

async function loadLogs(): Promise<void> {
  if (!store.isAdmin) {
    logs.value = []
    return
  }
  loading.value = true
  errorText.value = ''
  try {
    logs.value =
      (await crowdosApi.listAuditLogs({
        action: actionFilter.value || undefined,
        actor: actorFilter.value.trim() || undefined,
        limit: limit.value,
        workspaceId: store.activeWorkspaceId || undefined
      })) ?? []
  } catch (err) {
    const msg = err instanceof Error ? err.message : t('加载审计日志失败', 'Failed to load audit logs')
    errorText.value = msg
    message.error(msg)
  } finally {
    loading.value = false
  }
}

watch(
  () => props.show,
  (open) => {
    if (open) {
      void loadLogs()
    }
  }
)
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    class="max-w-5xl w-[96vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <template #header>
      <div class="flex items-center justify-between gap-3 flex-wrap">
        <div class="flex items-center gap-2.5 min-w-0">
          <div class="w-8 h-8 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0">
            <ScrollText class="w-4 h-4" :stroke-width="1.9" />
          </div>
          <div class="min-w-0">
            <div class="text-sm font-semibold text-[var(--crowdos-text)] truncate">
              {{ t('全局操作审计日志 (Audit Logs)', 'Global Operation Audit Logs') }}
            </div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate">
              {{ t('记录任务增删改恢复、权限变更、踢人与结算关键轨迹（不含任何明文凭证）', 'Immutable trail of task, RBAC, eviction, and payout actions (zero secrets stored)') }}
            </div>
          </div>
        </div>
        <NTag size="small" type="info" :bordered="false" class="crowdos-mono">
          {{ store.activeWorkspaceId }}
        </NTag>
      </div>
    </template>

    <div class="space-y-3.5">
      <NAlert v-if="!store.isAdmin" type="warning" class="rounded-xl text-xs">
        <template #icon>
          <ShieldAlert class="w-4 h-4" :stroke-width="1.9" />
        </template>
        {{ t('操作审计日志为管理员只读资产，请使用 ADMIN 账号查看或导出 CSV。', 'Audit logs are ADMIN-only read-only records. Sign in as ADMIN to view or export CSV.') }}
      </NAlert>

      <template v-else>
        <!-- Filter & Export Toolbar -->
        <div class="flex flex-wrap items-center justify-between gap-2 p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
          <div class="flex flex-wrap items-center gap-2 flex-1 min-w-[240px]">
            <NSelect
              v-model:value="actionFilter"
              :options="actionOptions"
              size="small"
              clearable
              filterable
              class="w-56"
              :placeholder="t('按动作类型筛选', 'Filter by action')"
              @update:value="loadLogs"
            />
            <NInput
              v-model:value="actorFilter"
              size="small"
              clearable
              class="w-44"
              :placeholder="t('按操作人账号筛选', 'Filter by actor')"
              @keyup.enter="loadLogs"
              @clear="loadLogs"
            >
              <template #prefix>
                <Search class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)]" :stroke-width="1.8" />
              </template>
            </NInput>
            <NSelect
              v-model:value="limit"
              :options="limitOptions"
              size="small"
              class="w-32"
              @update:value="loadLogs"
            />
          </div>

          <NSpace :size="8" align="center">
            <NButton size="small" secondary :loading="loading" @click="loadLogs">
              <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
              {{ t('查询刷新', 'Refresh') }}
            </NButton>
            <NButton
              size="small"
              type="primary"
              tag="a"
              :href="csvExportHref"
              download
            >
              <template #icon><Download class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
              {{ t('导出 CSV (UTF-8 BOM)', 'Export CSV') }}
            </NButton>
          </NSpace>
        </div>

        <NAlert v-if="errorText" type="error" class="rounded-xl text-xs">
          {{ errorText }}
        </NAlert>

        <NSpin :show="loading">
          <NEmpty
            v-if="!loading && logs.length === 0"
            :description="t('当前筛选条件下暂无审计记录', 'No audit logs match the current filters')"
            class="py-10"
          />

          <div
            v-else
            class="rounded-2xl border border-[var(--crowdos-border)] overflow-hidden"
          >
            <div class="max-h-[54vh] overflow-auto">
              <table class="w-full border-collapse text-xs">
                <thead class="sticky top-0 z-10 bg-[var(--crowdos-surface-muted)] border-b border-[var(--crowdos-border)]">
                  <tr>
                    <th class="text-left py-2.5 px-3 font-semibold text-[var(--crowdos-text-muted)] whitespace-nowrap">
                      {{ t('时间', 'Timestamp') }}
                    </th>
                    <th class="text-left py-2.5 px-3 font-semibold text-[var(--crowdos-text-muted)] whitespace-nowrap">
                      {{ t('操作人', 'Actor') }}
                    </th>
                    <th class="text-left py-2.5 px-3 font-semibold text-[var(--crowdos-text-muted)] whitespace-nowrap">
                      {{ t('动作类型', 'Action') }}
                    </th>
                    <th class="text-left py-2.5 px-3 font-semibold text-[var(--crowdos-text-muted)] whitespace-nowrap">
                      {{ t('作用目标', 'Target') }}
                    </th>
                    <th class="text-left py-2.5 px-3 font-semibold text-[var(--crowdos-text-muted)]">
                      {{ t('操作摘要', 'Summary') }}
                    </th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="row in logs"
                    :key="row.auditId"
                    class="border-b last:border-b-0 border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:bg-[var(--crowdos-surface-muted)]/55 transition-colors"
                  >
                    <td class="py-2.5 px-3 crowdos-mono text-[11px] text-[var(--crowdos-text-muted)] whitespace-nowrap align-top">
                      {{ formatFullDateTime(row.createdAt) }}
                    </td>
                    <td class="py-2.5 px-3 whitespace-nowrap align-top">
                      <div class="flex items-center gap-1.5">
                        <span class="font-medium text-[var(--crowdos-text)]">
                          {{ row.actorUsername || row.actorUserId || t('系统/访客', 'System') }}
                        </span>
                        <NTag
                          v-if="row.actorRole"
                          size="tiny"
                          :type="roleTagType(row.actorRole)"
                          :bordered="false"
                        >
                          {{ row.actorRole }}
                        </NTag>
                      </div>
                      <div
                        v-if="row.clientIp"
                        class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5"
                      >
                        IP {{ row.clientIp }}
                      </div>
                    </td>
                    <td class="py-2.5 px-3 whitespace-nowrap align-top">
                      <NTag size="tiny" :type="actionTagType(row.action)" round :bordered="false">
                        {{ formatAuditActionLabel(row.action) }}
                      </NTag>
                      <div class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
                        {{ row.action }}
                      </div>
                    </td>
                    <td class="py-2.5 px-3 whitespace-nowrap align-top">
                      <div class="text-[11px] font-medium text-[var(--crowdos-text)]">
                        {{ row.targetType || '—' }}
                      </div>
                      <div
                        v-if="row.targetId"
                        class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono truncate max-w-[160px]"
                        :title="row.targetId"
                      >
                        {{ row.targetId }}
                      </div>
                    </td>
                    <td class="py-2.5 px-3 text-[var(--crowdos-text)] leading-relaxed align-top">
                      {{ row.summary }}
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </NSpin>
      </template>
    </div>

    <template #footer>
      <div class="flex items-center justify-between gap-2 text-xs text-[var(--crowdos-text-muted)]">
        <span>
          {{ t(`共显示 ${logs.length} 条审计记录`, `Showing ${logs.length} audit entries`) }}
        </span>
        <NButton size="small" secondary @click="emit('update:show', false)">
          {{ t('关闭', 'Close') }}
        </NButton>
      </div>
    </template>
  </NModal>
</template>
