<script setup lang="ts">
import { computed, h, reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NCheckbox,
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
  NSpin,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type DropdownOption,
  type SelectOption
} from 'naive-ui'
import {
  ArrowRight,
  Check,
  CheckCircle2,
  Copy,
  CreditCard,
  Download,
  FileSpreadsheet,
  FileText,
  Image as ImageIcon,
  Lock,
  Play,
  QrCode,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Upload,
  Users,
  Wallet,
  XCircle
} from 'lucide-vue-next'
import { crowdosApi, withPasscodeQuery } from '@/api/client'
import { compressImageFile } from '@/components/worker/workerUtils'
import { useAppStore } from '@/stores/app'
import type {
  PayoutBatchItem,
  PayoutBatchRecord,
  PayoutCsvTemplate,
  WithdrawalRequestView
} from '@/types/crowdos'
import {
  formatPayoutMethodLabel,
  formatPayoutTemplateLabel,
  formatWithdrawalStatusLabel,
  useI18n
} from '@/utils/i18n'
import { formatFullDateTime, formatShortTime, getPayoutBatchStatusMeta } from './opsContext'

export type PayoutCenterTabKey = 'withdrawals' | 'batches' | 'gateways'

const props = defineProps<{
  show: boolean
  initialTab?: PayoutCenterTabKey
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const activeTab = ref<PayoutCenterTabKey>(props.initialTab ?? 'batches')
const loading = ref(false)
const creatingBatch = ref(false)
const approvingBatchId = ref<string | null>(null)
const executingBatchId = ref<string | null>(null)
const payingBatchId = ref<string | null>(null)
const uploadingReceiptBatchId = ref<string | null>(null)

// Withdrawals state
const withdrawalFilter = ref<string>('PENDING')
const selectedWithdrawalIds = ref<string[]>([])
const rejectModalOpen = ref(false)
const rejectingTarget = ref<WithdrawalRequestView | null>(null)
const rejectReason = ref('')
const rejectingBusy = ref(false)

// Create batch inline form
const batchForm = reactive({
  title: '',
  notes: '',
  gatewayId: 'MANUAL_OFFLINE'
})

// Per-batch selected gateway & optional confirmation code
const batchGatewayMap = reactive<Record<string, string>>({})
const approvalModalOpen = ref(false)
const approvalTargetBatch = ref<PayoutBatchRecord | null>(null)
const approvalConfirmCode = ref('')
const approvalNote = ref('')

// Lightbox for Worker QR Code or Batch Payment Receipt
const previewModalOpen = ref(false)
const previewPayload = ref<{
  title: string
  subtitle: string
  imageUrl: string
  badges: Array<{ label: string; type: 'info' | 'success' | 'warning' | 'default' }>
} | null>(null)
const loadingPreview = ref(false)

const canManagePayouts = computed(() => store.isAdmin)

const currentOperatorName = computed<string>(
  () => store.currentUser?.displayName || store.currentUser?.username || 'ADMIN'
)

const gatewayOptions = computed<SelectOption[]>(() => {
  if (store.payoutGateways.length === 0) {
    return [
      { label: t('线下扫码 / 财务表手工核销 (MANUAL_OFFLINE)', 'Manual Offline / QR (MANUAL_OFFLINE)'), value: 'MANUAL_OFFLINE' },
      { label: t('官方模拟沙箱网关 (MOCK_SANDBOX)', 'Mock Sandbox Gateway (MOCK_SANDBOX)'), value: 'MOCK_SANDBOX' },
      { label: t('支付宝开放平台沙箱 (ALIPAY_SANDBOX)', 'Alipay Sandbox (ALIPAY_SANDBOX)'), value: 'ALIPAY_SANDBOX' }
    ]
  }
  return store.payoutGateways.map((gw) => ({
    label: `${gw.displayName} (${gw.gatewayId})${!gw.configured ? ` · ${t('未配置', 'Not Configured')}` : ''}`,
    value: gw.gatewayId
  }))
})

const withdrawalFilterOptions = computed<SelectOption[]>(() => [
  { label: t('仅待处理 (PENDING)', 'Pending Only'), value: 'PENDING' },
  { label: t('全部状态', 'All Statuses'), value: 'ALL' },
  { label: t('已入批 (BATCHED)', 'Batched'), value: 'BATCHED' },
  { label: t('已到账 (PAID)', 'Paid'), value: 'PAID' },
  { label: t('已驳回 (REJECTED)', 'Rejected'), value: 'REJECTED' }
])

const filteredWithdrawals = computed<WithdrawalRequestView[]>(() => {
  if (withdrawalFilter.value === 'ALL') return store.withdrawals
  return store.withdrawals.filter(
    (w) => String(w.status || '').toUpperCase() === withdrawalFilter.value
  )
})

const pendingWithdrawals = computed<WithdrawalRequestView[]>(() =>
  store.withdrawals.filter((w) => String(w.status || '').toUpperCase() === 'PENDING')
)

const allPendingSelected = computed<boolean>(() => {
  if (pendingWithdrawals.value.length === 0) return false
  return pendingWithdrawals.value.every((w) => selectedWithdrawalIds.value.includes(w.requestId))
})

const selectedWithdrawalTotal = computed<number>(() => {
  const idSet = new Set(selectedWithdrawalIds.value)
  return store.withdrawals
    .filter((w) => idSet.has(w.requestId))
    .reduce((sum, w) => sum + (Number(w.amountCny) || 0), 0)
})

const payoutSummary = computed(() => {
  let activeCount = 0
  let paidCount = 0
  let activeAmount = 0
  let paidAmount = 0
  for (const b of store.payoutBatches) {
    const amt = Number(b.totalAmount) || 0
    if (String(b.status || '').toUpperCase() === 'PAID') {
      paidCount += 1
      paidAmount += amt
    } else {
      activeCount += 1
      activeAmount += amt
    }
  }
  return { activeCount, paidCount, activeAmount, paidAmount }
})

const STATUS_STEPS = ['LOCKED', 'APPROVED_FOR_PAYOUT', 'PROCESSING', 'PAID'] as const

function statusStepIndex(status?: string | null): number {
  const norm = String(status || '').toUpperCase()
  const idx = STATUS_STEPS.indexOf(norm as (typeof STATUS_STEPS)[number])
  return idx >= 0 ? idx : 0
}

function getBatchSelectedGateway(batch: PayoutBatchRecord): string {
  if (!batchGatewayMap[batch.batchId]) {
    batchGatewayMap[batch.batchId] = batch.gatewayId || 'MOCK_SANDBOX'
  }
  return batchGatewayMap[batch.batchId]
}

function buildCsvTemplateOptions(): DropdownOption[] {
  const templates: PayoutCsvTemplate[] = ['STANDARD', 'CAMPUS_HR', 'ALIPAY_BATCH']
  return templates.map((tpl) => ({
    key: tpl,
    label: formatPayoutTemplateLabel(tpl),
    icon: () => h(FileSpreadsheet, { class: 'w-3.5 h-3.5', strokeWidth: 1.8 })
  }))
}

function handleCsvTemplateSelect(batch: PayoutBatchRecord, key: string | number): void {
  const tpl = String(key) as PayoutCsvTemplate
  const url = crowdosApi.getPayoutBatchCsvUrl(batch.batchId, tpl)
  const link = document.createElement('a')
  link.href = url
  link.download = `crowdos-payout-${batch.batchId}-${tpl.toLowerCase()}.csv`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
}

function withdrawalStatusTagType(status?: string | null): 'warning' | 'info' | 'success' | 'error' {
  const norm = String(status || '').toUpperCase()
  if (norm === 'PAID') return 'success'
  if (norm === 'BATCHED') return 'info'
  if (norm === 'REJECTED') return 'error'
  return 'warning'
}

function toggleWithdrawalSelection(requestId: string): void {
  const idx = selectedWithdrawalIds.value.indexOf(requestId)
  if (idx >= 0) {
    selectedWithdrawalIds.value.splice(idx, 1)
  } else {
    selectedWithdrawalIds.value.push(requestId)
  }
}

function toggleSelectAllPending(): void {
  if (allPendingSelected.value) {
    selectedWithdrawalIds.value = []
  } else {
    selectedWithdrawalIds.value = pendingWithdrawals.value.map((w) => w.requestId)
  }
}

async function refreshAll(): Promise<void> {
  loading.value = true
  try {
    await Promise.all([
      store.refreshWithdrawals(),
      store.refreshPayoutBatches(),
      store.refreshPayoutGateways()
    ])
  } finally {
    loading.value = false
  }
}

async function handleFreezeSelectedWithdrawals(): Promise<void> {
  if (selectedWithdrawalIds.value.length === 0) {
    message.warning(t('请先勾选至少 1 条待处理提现申请', 'Select at least 1 pending withdrawal'))
    return
  }
  creatingBatch.value = true
  try {
    const created = await crowdosApi.createPayoutBatch({
      workspaceId: store.activeWorkspaceId || undefined,
      title:
        batchForm.title.trim() ||
        t(
          `提现核销批次 (${selectedWithdrawalIds.value.length} 笔)`,
          `Withdrawal Batch (${selectedWithdrawalIds.value.length} reqs)`
        ),
      notes: batchForm.notes.trim() || undefined,
      gatewayId: batchForm.gatewayId || 'MANUAL_OFFLINE',
      withdrawalRequestIds: [...selectedWithdrawalIds.value],
      createdBy: currentOperatorName.value
    })
    selectedWithdrawalIds.value = []
    batchForm.title = ''
    batchForm.notes = ''
    await Promise.all([
      store.refreshWithdrawals(),
      store.refreshPayoutBatches(),
      store.refreshSnapshot()
    ])
    activeTab.value = 'batches'
    message.success(
      t(
        `已冻结结算批次「${created.title}」（¥${Number(created.totalAmount || 0).toFixed(2)}）`,
        `Frozen payout batch "${created.title}" (¥${Number(created.totalAmount || 0).toFixed(2)})`
      )
    )
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('冻结提现批次失败', 'Failed to freeze withdrawal batch')
    )
  } finally {
    creatingBatch.value = false
  }
}

async function handleCreatePayoutBatch(): Promise<void> {
  creatingBatch.value = true
  try {
    const created = await crowdosApi.createPayoutBatch({
      workspaceId: store.activeWorkspaceId || undefined,
      title: batchForm.title.trim() || undefined,
      notes: batchForm.notes.trim() || undefined,
      gatewayId: batchForm.gatewayId || 'MANUAL_OFFLINE',
      createdBy: currentOperatorName.value
    })
    batchForm.title = ''
    batchForm.notes = ''
    await Promise.all([
      store.refreshWithdrawals(),
      store.refreshPayoutBatches(),
      store.refreshSnapshot()
    ])
    message.success(
      t(
        `已冻结新结算批次「${created.title}」：${created.submissionCount} 份提交，共 ¥${Number(created.totalAmount || 0).toFixed(2)}`,
        `Frozen batch "${created.title}": ${created.submissionCount} submissions, ¥${Number(created.totalAmount || 0).toFixed(2)}`
      )
    )
  } catch (err) {
    message.error(
      err instanceof Error
        ? err.message
        : t('冻结结算批次失败（可能暂无未结算已通过提交）', 'Failed to freeze batch (no unpaid approved submissions)')
    )
  } finally {
    creatingBatch.value = false
  }
}

function openRejectModal(req: WithdrawalRequestView): void {
  rejectingTarget.value = req
  rejectReason.value = ''
  rejectModalOpen.value = true
}

async function handleConfirmReject(): Promise<void> {
  if (!rejectingTarget.value) return
  rejectingBusy.value = true
  try {
    const reason = rejectReason.value.trim() || t('管理员驳回提现申请', 'Rejected by admin')
    await crowdosApi.rejectWithdrawal(rejectingTarget.value.requestId, {
      reason,
      note: reason,
      processedBy: currentOperatorName.value
    })
    selectedWithdrawalIds.value = selectedWithdrawalIds.value.filter(
      (id) => id !== rejectingTarget.value?.requestId
    )
    rejectModalOpen.value = false
    await store.refreshWithdrawals()
    message.info(t('已驳回该提现申请，余额已退回工人钱包', 'Withdrawal rejected; balance returned to worker'))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('驳回提现失败', 'Failed to reject withdrawal'))
  } finally {
    rejectingBusy.value = false
  }
}

function openApprovalModal(batch: PayoutBatchRecord): void {
  approvalTargetBatch.value = batch
  approvalConfirmCode.value = ''
  approvalNote.value = ''
  approvalModalOpen.value = true
}

async function handleConfirmApprove(): Promise<void> {
  const batch = approvalTargetBatch.value
  if (!batch) return
  approvingBatchId.value = batch.batchId
  try {
    await crowdosApi.approvePayoutBatch(batch.batchId, {
      approvedBy: currentOperatorName.value,
      confirmationCode: approvalConfirmCode.value.trim() || undefined,
      note: approvalNote.value.trim() || undefined
    })
    approvalModalOpen.value = false
    await store.refreshPayoutBatches()
    message.success(
      t(`批次「${batch.title}」已通过复核审批`, `Batch "${batch.title}" approved for payout`)
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('审批批次失败', 'Failed to approve batch'))
  } finally {
    approvingBatchId.value = null
  }
}

async function handleExecuteGateway(batch: PayoutBatchRecord): Promise<void> {
  const gatewayId = getBatchSelectedGateway(batch)
  executingBatchId.value = batch.batchId
  try {
    const res = await crowdosApi.executePayoutBatch(batch.batchId, {
      gatewayId,
      idempotencyKey: batch.idempotencyKey || undefined,
      executedBy: currentOperatorName.value
    })
    await Promise.all([
      store.refreshPayoutBatches(),
      store.refreshWithdrawals(),
      store.refreshSnapshot()
    ])
    const resolvedBatch = res.batch ?? res
    if (res.idempotentReplay) {
      message.info(
        t(
          `幂等命中：单号 ${resolvedBatch.idempotencyKey ?? batch.batchId} 已执行过，未重复打款`,
          `Idempotent replay: ${resolvedBatch.idempotencyKey ?? batch.batchId} already processed`
        )
      )
    } else {
      message.success(
        t(
          `网关 ${gatewayId} 执行完成：状态 ${resolvedBatch.status}${resolvedBatch.gatewayTxId ? ` · 流水 ${resolvedBatch.gatewayTxId}` : ''}`,
          `Gateway ${gatewayId} executed: status ${resolvedBatch.status}${resolvedBatch.gatewayTxId ? ` · tx ${resolvedBatch.gatewayTxId}` : ''}`
        )
      )
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('网关打款执行失败', 'Gateway payout failed'))
  } finally {
    executingBatchId.value = null
  }
}

async function handleMarkBatchPaid(batch: PayoutBatchRecord): Promise<void> {
  payingBatchId.value = batch.batchId
  try {
    await crowdosApi.markPayoutBatchPaid(batch.batchId, {
      paidBy: currentOperatorName.value
    })
    await Promise.all([
      store.refreshPayoutBatches(),
      store.refreshWithdrawals(),
      store.refreshSnapshot()
    ])
    message.success(t(`批次「${batch.title}」已标记为已打款 (PAID)`, `Batch "${batch.title}" marked PAID`))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('标记已打款失败', 'Failed to mark paid'))
  } finally {
    payingBatchId.value = null
  }
}

async function handleReceiptFileSelected(batch: PayoutBatchRecord, event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  uploadingReceiptBatchId.value = batch.batchId
  try {
    const compressed = await compressImageFile(file)
    const uploaded = await crowdosApi.uploadMedia({
      participantId: 'ADMIN',
      taskId: batch.batchId,
      fileName: compressed.fileName,
      contentType: compressed.contentType,
      dataBase64: compressed.dataBase64,
      width: compressed.width,
      height: compressed.height,
      caption: `Payout receipt for ${batch.batchId}`
    })
    await crowdosApi.attachPayoutReceipt(batch.batchId, {
      receiptMediaId: uploaded.id,
      uploadedBy: currentOperatorName.value
    })
    await store.refreshPayoutBatches()
    message.success(t('打款凭证截图已上传并绑定至结算批次', 'Payment receipt uploaded and attached'))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('上传打款凭证失败', 'Failed to upload receipt'))
  } finally {
    uploadingReceiptBatchId.value = null
  }
}

async function openWorkerQrLightbox(
  participantId: string,
  displayName: string,
  existingMediaId?: string | null,
  existingMediaUrl?: string | null,
  payoutMethod?: string | null,
  accountMasked?: string | null
): Promise<void> {
  loadingPreview.value = true
  try {
    let mediaUrl = existingMediaId
      ? crowdosApi.getMediaUrl(existingMediaId)
      : existingMediaUrl
        ? withPasscodeQuery(existingMediaUrl)
        : ''
    let method = payoutMethod || ''
    let masked = accountMasked || ''
    let accountName = ''
    let unit = ''

    if (!mediaUrl) {
      try {
        const profile = await crowdosApi.getPayoutProfile(participantId)
        mediaUrl = profile.qrMediaId
          ? crowdosApi.getMediaUrl(profile.qrMediaId)
          : profile.qrMediaUrl
            ? withPasscodeQuery(profile.qrMediaUrl)
            : ''
        method = profile.payoutMethod || method
        masked = profile.accountMasked || masked
        accountName = profile.accountName || ''
        unit = profile.bankOrSchoolUnit || ''
      } catch {
        // Profile might not exist
      }
    }

    if (!mediaUrl) {
      message.warning(
        t(
          `${displayName} 尚未上传收款码图片${masked ? `（已登记脱敏账号：${masked}）` : ''}`,
          `${displayName} has not uploaded a QR code yet${masked ? ` (masked: ${masked})` : ''}`
        )
      )
      return
    }

    previewPayload.value = {
      title: t(`${displayName} 的收款码`, `${displayName}'s Payment QR`),
      subtitle: [accountName, unit, masked].filter(Boolean).join(' · ') || participantId,
      imageUrl: mediaUrl,
      badges: [
        { label: formatPayoutMethodLabel(method), type: 'info' },
        ...(masked ? [{ label: masked, type: 'success' as const }] : [])
      ]
    }
    previewModalOpen.value = true
  } finally {
    loadingPreview.value = false
  }
}

function openBatchReceiptLightbox(batch: PayoutBatchRecord): void {
  const url = batch.receiptMediaId
    ? crowdosApi.getMediaUrl(batch.receiptMediaId)
    : batch.receiptMediaUrl
      ? withPasscodeQuery(batch.receiptMediaUrl)
      : ''
  if (!url) return
  previewPayload.value = {
    title: t(`打款回执凭证 · ${batch.title}`, `Payment Receipt · ${batch.title}`),
    subtitle: `${batch.batchId} · ¥${Number(batch.totalAmount || 0).toFixed(2)}`,
    imageUrl: url,
    badges: [
      { label: getPayoutBatchStatusMeta(batch.status).label, type: 'success' },
      ...(batch.gatewayTxId ? [{ label: `TX ${batch.gatewayTxId}`, type: 'info' as const }] : [])
    ]
  }
  previewModalOpen.value = true
}

function openItemQr(item: PayoutBatchItem): void {
  void openWorkerQrLightbox(
    item.participantId,
    item.displayName || item.participantId,
    item.qrMediaId,
    item.qrMediaUrl,
    item.payoutMethod,
    item.accountMasked
  )
}

async function copyText(text: string, label: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text)
    message.success(t(`已复制${label}`, `Copied ${label}`))
  } catch {
    message.info(text)
  }
}

watch(
  () => props.initialTab,
  (tab) => {
    if (tab) activeTab.value = tab
  }
)

watch(
  () => props.show,
  (open) => {
    if (open) {
      if (props.initialTab) activeTab.value = props.initialTab
      void refreshAll()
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
          <div class="w-8 h-8 rounded-xl bg-emerald-500/12 text-emerald-600 dark:text-emerald-400 flex items-center justify-center shrink-0">
            <Wallet class="w-4 h-4" :stroke-width="1.9" />
          </div>
          <div class="min-w-0">
            <div class="text-sm font-semibold text-[var(--crowdos-text)] truncate">
              {{ t('结算与支付中心 (Payout Center)', 'Payout & Disbursement Center') }}
            </div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate">
              {{ t('工人提现审批 · 3 套财务 CSV 模板 · 扫码回执核销 · 可插拔支付网关 SPI', 'Withdrawals · 3 Financial CSV Templates · QR & Receipts · Pluggable SPI Gateways') }}
            </div>
          </div>
        </div>
        <NSpace :size="8" align="center">
          <NTag size="small" type="info" :bordered="false" class="crowdos-mono">
            {{ store.activeWorkspaceId }}
          </NTag>
          <NButton size="small" secondary :loading="loading" @click="refreshAll">
            <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
            {{ t('刷新', 'Refresh') }}
          </NButton>
        </NSpace>
      </div>
    </template>

    <div class="space-y-4">
      <NAlert v-if="!canManagePayouts" type="warning" class="rounded-xl text-xs">
        <template #icon>
          <ShieldAlert class="w-4 h-4" :stroke-width="1.9" />
        </template>
        {{ t('结算批次冻结、审批、执行网关打款与财务导出需要 ADMIN 管理员权限。', 'Freezing, approving, executing payouts, and financial exports require ADMIN privileges.') }}
      </NAlert>

      <NTabs v-model:value="activeTab" type="line" animated size="small">
        <!-- TAB 1: Pending Withdrawals -->
        <NTabPane name="withdrawals">
          <template #tab>
            <span class="inline-flex items-center gap-1.5">
              <span>{{ t('提现申请处理', 'Withdrawal Requests') }}</span>
              <NTag
                v-if="store.pendingWithdrawalCount > 0"
                size="tiny"
                round
                type="warning"
                :bordered="false"
                class="crowdos-mono"
              >
                {{ store.pendingWithdrawalCount }}
              </NTag>
            </span>
          </template>

          <div class="space-y-3.5 pt-2">
            <!-- Toolbar -->
            <div class="flex flex-wrap items-center justify-between gap-2 p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
              <div class="flex flex-wrap items-center gap-2.5">
                <NSelect
                  v-model:value="withdrawalFilter"
                  :options="withdrawalFilterOptions"
                  size="small"
                  class="w-44"
                />
                <NButton
                  v-if="pendingWithdrawals.length > 0 && canManagePayouts"
                  size="tiny"
                  quaternary
                  @click="toggleSelectAllPending"
                >
                  {{ allPendingSelected ? t('取消全选待处理', 'Deselect Pending') : t('全选待处理', 'Select All Pending') }}
                </NButton>
                <span v-if="selectedWithdrawalIds.length > 0" class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
                  {{ t(`已选 ${selectedWithdrawalIds.length} 笔`, `${selectedWithdrawalIds.length} selected`) }} ·
                  <strong class="text-amber-600 dark:text-amber-400">¥{{ selectedWithdrawalTotal.toFixed(2) }}</strong>
                </span>
              </div>

              <NButton
                size="small"
                type="primary"
                :disabled="!canManagePayouts || selectedWithdrawalIds.length === 0"
                :loading="creatingBatch"
                @click="handleFreezeSelectedWithdrawals"
              >
                <template #icon><Lock class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                {{ t('冻结选中提现为结算批次', 'Freeze Selected into Batch') }}
              </NButton>
            </div>

            <NSpin :show="loading">
              <NEmpty
                v-if="filteredWithdrawals.length === 0"
                :description="t('当前状态下暂无工人提现申请', 'No withdrawal requests in this status')"
                class="py-10"
              />

              <div v-else class="space-y-2 max-h-[46vh] overflow-y-auto pr-1">
                <div
                  v-for="req in filteredWithdrawals"
                  :key="req.requestId"
                  class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] flex items-start justify-between gap-3 flex-wrap"
                >
                  <div class="flex items-start gap-2.5 min-w-0 flex-1">
                    <div
                      v-if="String(req.status).toUpperCase() === 'PENDING' && canManagePayouts"
                      class="pt-0.5 shrink-0"
                    >
                      <NCheckbox
                        :checked="selectedWithdrawalIds.includes(req.requestId)"
                        @update:checked="() => toggleWithdrawalSelection(req.requestId)"
                      />
                    </div>
                    <div class="min-w-0 space-y-1">
                      <div class="flex items-center gap-1.5 flex-wrap">
                        <strong class="text-sm text-[var(--crowdos-text)]">
                          {{ req.participantName || req.participantId }}
                        </strong>
                        <span class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">
                          ({{ req.participantId }})
                        </span>
                        <NTag size="tiny" round :type="withdrawalStatusTagType(req.status)" :bordered="false">
                          {{ formatWithdrawalStatusLabel(req.status) }}
                        </NTag>
                        <strong class="text-sm crowdos-mono text-amber-600 dark:text-amber-400">
                          ¥{{ Number(req.amountCny || 0).toFixed(2) }}
                        </strong>
                      </div>

                      <div class="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                        <span>{{ req.requestId }}</span>
                        <span>{{ formatPayoutMethodLabel(req.payoutMethod) }}</span>
                        <span v-if="req.accountMasked" class="text-[var(--crowdos-text)]">
                          {{ req.accountMasked }}
                        </span>
                        <span>{{ formatFullDateTime(req.createdAt) }}</span>
                        <span v-if="req.payoutBatchId" class="text-blue-600 dark:text-blue-400">
                          {{ t('批次', 'Batch') }} {{ req.payoutBatchId }}
                        </span>
                      </div>

                      <div v-if="req.note" class="text-xs text-[var(--crowdos-text-muted)]">
                        {{ t('备注：', 'Note: ') }}{{ req.note }}
                      </div>
                    </div>
                  </div>

                  <NSpace :size="6" align="center" class="shrink-0">
                    <NButton
                      size="tiny"
                      secondary
                      :loading="loadingPreview"
                      @click="
                        openWorkerQrLightbox(
                          req.participantId,
                          req.participantName || req.participantId,
                          req.qrMediaId,
                          req.qrMediaUrl,
                          req.payoutMethod,
                          req.accountMasked
                        )
                      "
                    >
                      <template #icon><QrCode class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                      {{ t('查看收款码', 'View QR') }}
                    </NButton>
                    <NButton
                      v-if="String(req.status).toUpperCase() === 'PENDING' && canManagePayouts"
                      size="tiny"
                      type="error"
                      quaternary
                      @click="openRejectModal(req)"
                    >
                      <template #icon><XCircle class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                      {{ t('驳回', 'Reject') }}
                    </NButton>
                  </NSpace>
                </div>
              </div>
            </NSpin>
          </div>
        </NTabPane>

        <!-- TAB 2: Frozen Payout Batches, QR / Receipts & SPI Execution -->
        <NTabPane name="batches">
          <template #tab>
            <span class="inline-flex items-center gap-1.5">
              <span>{{ t('冻结结算批次与打款', 'Payout Batches & Execution') }}</span>
              <NTag
                v-if="store.payoutBatches.length > 0"
                size="tiny"
                round
                type="success"
                :bordered="false"
                class="crowdos-mono"
              >
                {{ store.payoutBatches.length }}
              </NTag>
            </span>
          </template>

          <div class="space-y-4 pt-2">
            <!-- 4 KPI Cards -->
            <div class="grid grid-cols-2 sm:grid-cols-4 gap-2.5 text-center">
              <div class="p-3 rounded-xl bg-amber-500/10 border border-amber-500/25">
                <div class="text-[11px] text-amber-700 dark:text-amber-300">{{ t('待完成批次', 'Active Batches') }}</div>
                <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-300 mt-0.5">
                  {{ payoutSummary.activeCount }}
                </div>
              </div>
              <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
                <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('待打款金额', 'Pending Amount') }}</div>
                <div class="text-base font-bold crowdos-mono text-amber-600 dark:text-amber-400 mt-0.5">
                  ¥{{ payoutSummary.activeAmount.toFixed(2) }}
                </div>
              </div>
              <div class="p-3 rounded-xl bg-emerald-500/10 border border-emerald-500/25">
                <div class="text-[11px] text-emerald-700 dark:text-emerald-300">{{ t('已打款批次', 'Paid Batches') }}</div>
                <div class="text-base font-bold crowdos-mono text-emerald-600 dark:text-emerald-300 mt-0.5">
                  {{ payoutSummary.paidCount }}
                </div>
              </div>
              <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
                <div class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('累计已发放', 'Total Disbursed') }}</div>
                <div class="text-base font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-0.5">
                  ¥{{ payoutSummary.paidAmount.toFixed(2) }}
                </div>
              </div>
            </div>

            <!-- Freeze New Payout Batch Form -->
            <NCard size="small" class="rounded-2xl border border-emerald-500/25 bg-emerald-500/5">
              <div class="space-y-2.5">
                <div class="flex items-center justify-between gap-2 flex-wrap">
                  <strong class="inline-flex items-center gap-1.5 text-xs sm:text-sm text-[var(--crowdos-text)]">
                    <Lock class="w-4 h-4 text-emerald-600 dark:text-emerald-400" :stroke-width="1.85" />
                    {{ t('冻结当前未结算奖励为不可变财务批次', 'Freeze Unpaid Approved Rewards into Batch') }}
                  </strong>
                </div>
                <div class="grid grid-cols-1 sm:grid-cols-3 gap-2">
                  <NInput
                    v-model:value="batchForm.title"
                    size="small"
                    :disabled="!canManagePayouts"
                    :placeholder="t('批次名称（可选，如：第 1 期劳务结算）', 'Batch title (optional)')"
                  />
                  <NInput
                    v-model:value="batchForm.notes"
                    size="small"
                    :disabled="!canManagePayouts"
                    :placeholder="t('财务备注 / 报销单号（可选）', 'Finance note / voucher (optional)')"
                  />
                  <NSelect
                    v-model:value="batchForm.gatewayId"
                    :options="gatewayOptions"
                    size="small"
                    :disabled="!canManagePayouts"
                  />
                </div>
                <div class="flex flex-wrap items-center justify-between gap-2">
                  <span class="text-[11px] text-[var(--crowdos-text-muted)]">
                    {{ t('自动锁定本空间全部未归批的已通过提交，并生成全局唯一幂等单号防重复打款。', 'Atomically locks unpaid approved submissions with a unique idempotency key.') }}
                  </span>
                  <NButton
                    size="small"
                    type="primary"
                    :disabled="!canManagePayouts"
                    :loading="creatingBatch"
                    @click="handleCreatePayoutBatch"
                  >
                    <template #icon><Lock class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                    {{ t('冻结新结算批次', 'Freeze New Batch') }}
                  </NButton>
                </div>
              </div>
            </NCard>

            <!-- Batches List -->
            <NScrollbar class="max-h-[42vh] pr-1">
              <NEmpty
                v-if="store.payoutBatches.length === 0"
                :description="t('暂无结算批次，审核通过提交或受理工人提现后可在此冻结批次', 'No payout batches yet')"
                class="py-8"
              />

              <div v-else class="space-y-3">
                <div
                  v-for="batch in store.payoutBatches"
                  :key="batch.batchId"
                  class="p-4 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-3"
                >
                  <!-- Header & Status Progression -->
                  <div class="flex items-start justify-between gap-3 flex-wrap">
                    <div class="min-w-0 flex-1 space-y-1.5">
                      <div class="flex items-center gap-1.5 flex-wrap">
                        <strong class="text-sm text-[var(--crowdos-text)]">{{ batch.title }}</strong>
                        <NTag size="tiny" round :type="getPayoutBatchStatusMeta(batch.status).type">
                          {{ getPayoutBatchStatusMeta(batch.status).label }}
                        </NTag>
                        <NTag v-if="batch.gatewayId" size="tiny" type="info" :bordered="false" class="crowdos-mono">
                          {{ batch.gatewayId }}
                        </NTag>
                        <span class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">
                          {{ batch.batchId }}
                        </span>
                      </div>

                      <!-- Status State Machine Pill Strip: LOCKED -> APPROVED_FOR_PAYOUT -> PROCESSING -> PAID -->
                      <div class="flex items-center gap-1 flex-wrap text-[10.5px] crowdos-mono">
                        <template v-for="(step, idx) in STATUS_STEPS" :key="step">
                          <span
                            class="px-2 py-0.5 rounded-md border transition-colors"
                            :class="
                              String(batch.status).toUpperCase() === 'FAILED'
                                ? idx === 0
                                  ? 'border-rose-500/40 bg-rose-500/10 text-rose-600 dark:text-rose-400'
                                  : 'border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] opacity-55'
                                : idx <= statusStepIndex(batch.status)
                                  ? 'border-emerald-500/35 bg-emerald-500/12 text-emerald-700 dark:text-emerald-300 font-semibold'
                                  : 'border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] opacity-60'
                            "
                          >
                            {{ step }}
                          </span>
                          <ArrowRight
                            v-if="idx < STATUS_STEPS.length - 1"
                            class="w-3 h-3 text-[var(--crowdos-text-muted)] opacity-50"
                            :stroke-width="1.8"
                          />
                        </template>
                      </div>

                      <!-- Metrics & Idempotency Metadata -->
                      <div class="text-xs text-[var(--crowdos-text-muted)] flex flex-wrap gap-x-3 gap-y-1 crowdos-mono">
                        <span class="inline-flex items-center gap-1">
                          <Users class="w-3 h-3" :stroke-width="1.8" />
                          {{ batch.workerCount }} {{ t('人', 'workers') }}
                        </span>
                        <span class="inline-flex items-center gap-1">
                          <FileText class="w-3 h-3" :stroke-width="1.8" />
                          {{ batch.submissionCount }} {{ t('份提交', 'subs') }}
                        </span>
                        <strong class="text-amber-600 dark:text-amber-400">
                          ¥{{ Number(batch.totalAmount || 0).toFixed(2) }}
                        </strong>
                        <span>{{ formatShortTime(batch.createdAt) }}</span>
                        <span v-if="batch.approvedBy" class="text-blue-600 dark:text-blue-400">
                          {{ t('审批人', 'Approved') }}: {{ batch.approvedBy }}
                        </span>
                        <span v-if="batch.gatewayTxId" class="text-emerald-600 dark:text-emerald-400">
                          TX: {{ batch.gatewayTxId }}
                        </span>
                      </div>

                      <!-- Idempotency Key Pill -->
                      <div v-if="batch.idempotencyKey" class="flex items-center gap-1.5 text-[11px]">
                        <span class="text-[var(--crowdos-text-muted)]">{{ t('幂等单号:', 'Idempotency Key:') }}</span>
                        <code class="px-1.5 py-0.5 rounded bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text)] crowdos-mono">
                          {{ batch.idempotencyKey }}
                        </code>
                        <button
                          type="button"
                          class="border-0 bg-transparent p-0.5 text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-accent)] cursor-pointer"
                          :title="t('复制幂等单号', 'Copy idempotency key')"
                          @click="copyText(batch.idempotencyKey!, t('幂等单号', 'idempotency key'))"
                        >
                          <Copy class="w-3 h-3" :stroke-width="1.85" />
                        </button>
                      </div>

                      <NAlert v-if="batch.failureReason" type="error" class="rounded-xl text-xs py-1">
                        {{ t('打款失败原因：', 'Failure reason: ') }}{{ batch.failureReason }}
                      </NAlert>
                    </div>

                    <!-- Primary Action Bar -->
                    <div v-if="canManagePayouts" class="flex flex-col items-end gap-2 shrink-0">
                      <NSpace :size="6" align="center" wrap>
                        <!-- 3-Template Financial CSV Export Dropdown -->
                        <NDropdown
                          trigger="click"
                          placement="bottom-end"
                          :options="buildCsvTemplateOptions()"
                          @select="(k) => handleCsvTemplateSelect(batch, k)"
                        >
                          <NButton size="tiny" type="info" secondary>
                            <template #icon><Download class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                            {{ t('导出财务 CSV', 'Export CSV') }}
                          </NButton>
                        </NDropdown>

                        <!-- Upload or View Receipt -->
                        <label
                          class="inline-flex items-center gap-1 px-2 py-1 rounded-lg border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] hover:border-blue-500/45 text-[11px] font-medium text-[var(--crowdos-text)] cursor-pointer transition-colors"
                        >
                          <Upload class="w-3 h-3 text-[var(--crowdos-accent)]" :stroke-width="1.9" />
                          <span>
                            {{
                              uploadingReceiptBatchId === batch.batchId
                                ? t('上传中...', 'Uploading...')
                                : batch.receiptMediaId || batch.receiptMediaUrl
                                  ? t('更换回执', 'Replace Receipt')
                                  : t('上传回执图', 'Upload Receipt')
                            }}
                          </span>
                          <input
                            type="file"
                            accept="image/*"
                            class="hidden"
                            :disabled="uploadingReceiptBatchId === batch.batchId"
                            @change="(e) => handleReceiptFileSelected(batch, e)"
                          />
                        </label>

                        <NButton
                          v-if="batch.receiptMediaId || batch.receiptMediaUrl"
                          size="tiny"
                          type="success"
                          secondary
                          @click="openBatchReceiptLightbox(batch)"
                        >
                          <template #icon><ImageIcon class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                          {{ t('查看凭证', 'Receipt') }}
                        </NButton>
                      </NSpace>

                      <!-- Dual-Approval + SPI Execute + Offline Mark-Paid Controls -->
                      <div class="flex flex-wrap items-center justify-end gap-1.5">
                        <NButton
                          v-if="String(batch.status).toUpperCase() === 'LOCKED'"
                          size="tiny"
                          type="warning"
                          secondary
                          :loading="approvingBatchId === batch.batchId"
                          @click="openApprovalModal(batch)"
                        >
                          <template #icon><ShieldCheck class="w-3.5 h-3.5" :stroke-width="1.9" /></template>
                          {{ t('双人复核审批', 'Approve Batch') }}
                        </NButton>

                        <NSelect
                          v-if="String(batch.status).toUpperCase() !== 'PAID'"
                          :value="getBatchSelectedGateway(batch)"
                          :options="gatewayOptions"
                          size="tiny"
                          class="w-44"
                          @update:value="(v) => (batchGatewayMap[batch.batchId] = String(v))"
                        />

                        <NButton
                          size="tiny"
                          type="primary"
                          :loading="executingBatchId === batch.batchId"
                          @click="handleExecuteGateway(batch)"
                        >
                          <template #icon><Play class="w-3 h-3" :stroke-width="2" /></template>
                          {{
                            String(batch.status).toUpperCase() === 'PAID'
                              ? t('验证幂等重放', 'Verify Idempotency')
                              : t('网关执行打款', 'Execute Gateway')
                          }}
                        </NButton>

                        <NPopconfirm
                          v-if="
                            String(batch.status).toUpperCase() === 'LOCKED' ||
                            String(batch.status).toUpperCase() === 'APPROVED_FOR_PAYOUT'
                          "
                          @positive-click="handleMarkBatchPaid(batch)"
                        >
                          <template #trigger>
                            <NButton
                              size="tiny"
                              type="success"
                              secondary
                              :loading="payingBatchId === batch.batchId"
                            >
                              <template #icon><Check class="w-3.5 h-3.5" :stroke-width="2" /></template>
                              {{ t('标记已发', 'Mark Paid') }}
                            </NButton>
                          </template>
                          {{
                            t(
                              `确认已线下完成向 ${batch.workerCount} 位采集员打款（¥${Number(batch.totalAmount || 0).toFixed(2)}）吗？`,
                              `Confirm manual offline payment of ¥${Number(batch.totalAmount || 0).toFixed(2)} to ${batch.workerCount} worker(s)?`
                            )
                          }}
                        </NPopconfirm>
                      </div>
                    </div>
                  </div>

                  <!-- Per-Worker Masked Payout Account + Quick QR Code Button -->
                  <NCollapse v-if="batch.items && batch.items.length > 0">
                    <NCollapseItem
                      :title="t(`采集员收款明细与扫码核销 (${batch.items.length} 人)`, `Worker Disbursement Breakdown (${batch.items.length})`)"
                      :name="batch.batchId"
                    >
                      <div class="space-y-1.5">
                        <div
                          v-for="item in batch.items"
                          :key="item.participantId"
                          class="flex items-center justify-between gap-2 flex-wrap text-xs px-3 py-2 rounded-xl bg-[var(--crowdos-surface-muted)]"
                        >
                          <div class="flex items-center gap-2 min-w-0 flex-wrap">
                            <strong class="text-[var(--crowdos-text)]">
                              {{ item.displayName || item.participantId }}
                            </strong>
                            <span class="text-[10.5px] crowdos-mono text-[var(--crowdos-text-muted)]">
                              ({{ item.participantId }})
                            </span>
                            <NTag size="tiny" :bordered="false" type="default">
                              {{ item.approvedCount }} {{ t('份通过', 'approved') }}
                            </NTag>
                            <NTag v-if="item.payoutMethod" size="tiny" :bordered="false" type="info">
                              {{ formatPayoutMethodLabel(item.payoutMethod) }}
                            </NTag>
                            <span
                              v-if="item.accountMasked"
                              class="text-[11px] crowdos-mono text-[var(--crowdos-text)]"
                            >
                              {{ item.accountMasked }}
                            </span>
                            <span
                              v-if="item.bankOrSchoolUnit"
                              class="text-[11px] text-[var(--crowdos-text-muted)]"
                            >
                              · {{ item.bankOrSchoolUnit }}
                            </span>
                          </div>

                          <div class="flex items-center gap-2 shrink-0">
                            <strong class="crowdos-mono text-amber-600 dark:text-amber-400">
                              ¥{{ Number(item.totalReward || 0).toFixed(2) }}
                            </strong>
                            <NButton
                              size="tiny"
                              secondary
                              :loading="loadingPreview"
                              @click="openItemQr(item)"
                            >
                              <template #icon><QrCode class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                              {{ t('查看收款码', 'View QR') }}
                            </NButton>
                          </div>
                        </div>
                      </div>
                    </NCollapseItem>
                  </NCollapse>
                </div>
              </div>
            </NScrollbar>
          </div>
        </NTabPane>

        <!-- TAB 3: Pluggable Payout Gateway SPI & Risk Guards -->
        <NTabPane name="gateways" :tab="t('支付网关 SPI 与风控', 'SPI Gateways & Risk Guard')">
          <div class="space-y-3.5 pt-2">
            <NAlert type="info" class="rounded-xl text-xs">
              {{
                t(
                  '合规架构说明：CrowdOS 采用零资金池直付模式，真实支付密钥严禁入库或写入代码库，仅由环境变量注入；真实打款通道强制受「RBAC 开启 + 双人复核审批 + 单笔/单日限额 + 全局幂等锁」四重风控护栏保护。',
                  'Compliance architecture: zero fund-pooling; live merchant keys are env-var only and guarded by RBAC enforcement, dual approval, single/daily limits, and strict idempotency.'
                )
              }}
            </NAlert>

            <NEmpty
              v-if="store.payoutGateways.length === 0"
              :description="t('暂未发现已注册的支付网关 SPI', 'No payout gateways discovered')"
              class="py-8"
            />

            <div v-else class="grid grid-cols-1 md:grid-cols-3 gap-3">
              <div
                v-for="gw in store.payoutGateways"
                :key="gw.gatewayId"
                class="p-4 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-2.5"
              >
                <div class="flex items-start justify-between gap-2">
                  <div class="flex items-center gap-2 min-w-0">
                    <div class="w-8 h-8 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0">
                      <CreditCard class="w-4 h-4" :stroke-width="1.85" />
                    </div>
                    <div class="min-w-0">
                      <div class="text-xs font-semibold text-[var(--crowdos-text)] truncate">
                        {{ gw.displayName }}
                      </div>
                      <div class="text-[10.5px] crowdos-mono text-[var(--crowdos-text-muted)]">
                        {{ gw.gatewayId }}
                      </div>
                    </div>
                  </div>
                  <NTag
                    size="tiny"
                    round
                    :type="gw.configured ? 'success' : 'warning'"
                    :bordered="false"
                  >
                    {{ gw.configured ? t('已就绪', 'Ready') : t('待配置', 'Unconfigured') }}
                  </NTag>
                </div>

                <p v-if="gw.description" class="m-0 text-[11.5px] text-[var(--crowdos-text-muted)] leading-relaxed">
                  {{ gw.description }}
                </p>

                <div class="flex flex-wrap gap-1.5 pt-1">
                  <NTag
                    size="tiny"
                    :type="gw.liveMoney ? 'error' : 'info'"
                    :bordered="false"
                  >
                    {{ gw.liveMoney ? t('真实资金通道 LIVE', 'LIVE MONEY') : t('零风险离线 / 沙箱', 'SAFE / SANDBOX') }}
                  </NTag>
                  <NTag v-if="gw.capabilities?.requiresRbac" size="tiny" type="warning" :bordered="false">
                    {{ t('要求 RBAC', 'RBAC Req') }}
                  </NTag>
                  <NTag v-if="gw.capabilities?.requiresDualApproval" size="tiny" type="info" :bordered="false">
                    {{ t('双人审批', 'Dual Approval') }}
                  </NTag>
                </div>

                <div
                  v-if="gw.capabilities"
                  class="pt-2 border-t border-[var(--crowdos-border)] text-[11px] crowdos-mono text-[var(--crowdos-text-muted)] flex items-center justify-between"
                >
                  <span>{{ t('单笔上限', 'Single') }}: ¥{{ gw.capabilities.singleLimitCny }}</span>
                  <span>{{ t('单日上限', 'Daily') }}: ¥{{ gw.capabilities.dailyLimitCny }}</span>
                </div>
              </div>
            </div>
          </div>
        </NTabPane>
      </NTabs>
    </div>

    <template #footer>
      <div class="flex items-center justify-end">
        <NButton size="small" secondary @click="emit('update:show', false)">
          {{ t('关闭', 'Close') }}
        </NButton>
      </div>
    </template>
  </NModal>

  <!-- Dual-Approval Confirmation Sub-Modal -->
  <NModal
    v-model:show="approvalModalOpen"
    preset="card"
    :title="t('结算批次双人复核审批', 'Dual-Approval Batch Confirmation')"
    class="max-w-md w-[92vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
  >
    <div v-if="approvalTargetBatch" class="space-y-3 text-xs">
      <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)] space-y-1">
        <div class="font-semibold text-[var(--crowdos-text)]">{{ approvalTargetBatch.title }}</div>
        <div class="crowdos-mono text-[var(--crowdos-text-muted)]">
          {{ approvalTargetBatch.batchId }} · {{ approvalTargetBatch.workerCount }} {{ t('人', 'workers') }} ·
          <strong class="text-amber-600 dark:text-amber-400">
            ¥{{ Number(approvalTargetBatch.totalAmount || 0).toFixed(2) }}
          </strong>
        </div>
      </div>

      <div class="space-y-1">
        <label class="text-[11px] font-medium text-[var(--crowdos-text-muted)]">
          {{ t('单管理员二次确认口令（仅当审批人与创建人为同一账号时需要）', 'Single-admin confirmation code (only if approver == creator)') }}
        </label>
        <NInput
          v-model:value="approvalConfirmCode"
          size="small"
          :placeholder="t('可选：如 CONFIRM-PAYOUT 或留空', 'Optional: e.g. CONFIRM-PAYOUT')"
        />
      </div>

      <div class="space-y-1">
        <label class="text-[11px] font-medium text-[var(--crowdos-text-muted)]">
          {{ t('审批备注（可选）', 'Approval note (optional)') }}
        </label>
        <NInput
          v-model:value="approvalNote"
          size="small"
          :placeholder="t('例如：核对财务明细无误，准予发放', 'e.g. Verified disbursement items')"
        />
      </div>
    </div>

    <template #footer>
      <div class="flex justify-end gap-2">
        <NButton size="small" quaternary @click="approvalModalOpen = false">
          {{ t('取消', 'Cancel') }}
        </NButton>
        <NButton
          size="small"
          type="primary"
          :loading="Boolean(approvingBatchId)"
          @click="handleConfirmApprove"
        >
          <template #icon><CheckCircle2 class="w-3.5 h-3.5" :stroke-width="1.9" /></template>
          {{ t('确认审批通过', 'Confirm Approval') }}
        </NButton>
      </div>
    </template>
  </NModal>

  <!-- Reject Withdrawal Reason Sub-Modal -->
  <NModal
    v-model:show="rejectModalOpen"
    preset="card"
    :title="t('驳回提现申请', 'Reject Withdrawal Request')"
    class="max-w-md w-[92vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
  >
    <div v-if="rejectingTarget" class="space-y-3 text-xs">
      <div class="text-[var(--crowdos-text-muted)]">
        {{
          t(
            `驳回后 ¥${Number(rejectingTarget.amountCny || 0).toFixed(2)} 将退回采集员「${rejectingTarget.participantName || rejectingTarget.participantId}」的钱包待结算余额。`,
            `Rejecting will return ¥${Number(rejectingTarget.amountCny || 0).toFixed(2)} to ${rejectingTarget.participantName || rejectingTarget.participantId}'s available balance.`
          )
        }}
      </div>
      <NInput
        v-model:value="rejectReason"
        type="textarea"
        :autosize="{ minRows: 2, maxRows: 4 }"
        size="small"
        :placeholder="t('请填写驳回说明（例如：收款码模糊，请重新上传后再次申请）', 'Enter rejection reason (e.g. blurry QR code, please re-upload)')"
      />
    </div>
    <template #footer>
      <div class="flex justify-end gap-2">
        <NButton size="small" quaternary @click="rejectModalOpen = false">
          {{ t('取消', 'Cancel') }}
        </NButton>
        <NButton size="small" type="error" :loading="rejectingBusy" @click="handleConfirmReject">
          {{ t('确认驳回', 'Confirm Reject') }}
        </NButton>
      </div>
    </template>
  </NModal>

  <!-- QR Code / Receipt Lightbox Sub-Modal -->
  <NModal
    v-model:show="previewModalOpen"
    preset="card"
    :title="previewPayload?.title || t('凭证预览', 'Preview')"
    class="max-w-md w-[92vw] rounded-2xl"
  >
    <div v-if="previewPayload" class="space-y-3 text-center">
      <div class="text-xs text-[var(--crowdos-text-muted)] crowdos-mono">
        {{ previewPayload.subtitle }}
      </div>
      <div class="flex items-center justify-center gap-1.5 flex-wrap">
        <NTag
          v-for="(b, idx) in previewPayload.badges"
          :key="idx"
          size="tiny"
          :type="b.type"
          :bordered="false"
        >
          {{ b.label }}
        </NTag>
      </div>
      <div class="rounded-2xl overflow-hidden border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] p-2 flex items-center justify-center">
        <img
          :src="previewPayload.imageUrl"
          :alt="previewPayload.title"
          class="max-h-[55vh] max-w-full rounded-xl object-contain"
        />
      </div>
    </div>
  </NModal>
</template>
