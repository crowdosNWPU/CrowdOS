<script setup lang="ts">
import { computed, reactive, ref, watch, type Component } from 'vue'
import {
  NAlert,
  NButton,
  NEmpty,
  NInput,
  NInputNumber,
  NModal,
  NTag,
  useMessage
} from 'naive-ui'
import {
  AlertTriangle,
  ArrowUpRight,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Clock,
  CreditCard,
  Eye,
  FileCheck2,
  Landmark,
  QrCode,
  Receipt,
  RefreshCw,
  ShieldCheck,
  SlidersHorizontal,
  Smartphone,
  Trash2,
  Upload,
  Wallet
} from 'lucide-vue-next'
import { ApiError, crowdosApi } from '@/api/client'
import { useI18n } from '@/utils/i18n'
import type {
  LiveParticipantView,
  PayoutMethod,
  WalletLedgerItem,
  WithdrawalRequestView,
  WorkerPayoutProfileView,
  WorkerWalletView
} from '@/types/crowdos'
import {
  formatDateTimeShort,
  safeMediaUrl,
  type MediaPreviewPayload,
  type NaiveTagType
} from './workerUtils'

const props = defineProps<{
  worker: LiveParticipantView | null
  wallet: WorkerWalletView | null
  payoutProfile: WorkerPayoutProfileView | null
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'updated'): void
  (e: 'need-login'): void
  (e: 'preview-media', payload: MediaPreviewPayload): void
}>()

const message = useMessage()
const { isEn, t } = useI18n()

const QR_MAX_BYTES = 512 * 1024
const QR_MAX_DIMENSION = 960

const effectiveProfile = computed<WorkerPayoutProfileView | null>(
  () => props.payoutProfile ?? props.wallet?.payoutProfile ?? null
)

const isProfileConfigured = computed<boolean>(() => {
  const p = effectiveProfile.value
  if (!p) return false
  if (typeof p.configured === 'boolean') return p.configured
  return Boolean(
    p.accountName?.trim() ||
      p.accountMasked?.trim() ||
      p.hasAccountNumber ||
      p.qrMediaId?.trim() ||
      p.qrMediaUrl?.trim()
  )
})

const availableBalance = computed<number>(() => {
  const v = Number(props.wallet?.availableBalanceCny ?? 0)
  return Number.isFinite(v) ? Math.max(0, v) : 0
})

const frozenPending = computed<number>(() => {
  const v = Number(props.wallet?.frozenPendingReviewCny ?? 0)
  return Number.isFinite(v) ? Math.max(0, v) : 0
})

const batchedPending = computed<number>(() => {
  const v = Number(props.wallet?.batchedPendingPayoutCny ?? 0)
  return Number.isFinite(v) ? Math.max(0, v) : 0
})

const paidTotal = computed<number>(() => {
  const v = Number(props.wallet?.paidTotalCny ?? 0)
  return Number.isFinite(v) ? Math.max(0, v) : 0
})

interface MethodOption {
  value: PayoutMethod
  labelZh: string
  labelEn: string
  icon: Component
}

const PAYOUT_METHODS: MethodOption[] = [
  { value: 'ALIPAY', labelZh: '支付宝', labelEn: 'Alipay', icon: Smartphone },
  { value: 'WECHAT_QR', labelZh: '微信收款码', labelEn: 'WeChat QR', icon: QrCode },
  { value: 'BANK_CAMPUS', labelZh: '校内 / 银行卡', labelEn: 'Campus / Bank', icon: Landmark },
  { value: 'CUSTOM', labelZh: '其他方式', labelEn: 'Custom', icon: SlidersHorizontal }
]

function normalizePayoutMethod(raw?: string | null): PayoutMethod {
  const upper = String(raw || 'ALIPAY').trim().toUpperCase()
  if (upper === 'WECHAT_QR') return 'WECHAT_QR'
  if (upper === 'BANK_CAMPUS') return 'BANK_CAMPUS'
  if (upper === 'CUSTOM') return 'CUSTOM'
  return 'ALIPAY'
}

function getMethodLabel(raw?: string | null): string {
  const norm = normalizePayoutMethod(raw)
  const found = PAYOUT_METHODS.find((m) => m.value === norm)
  if (!found) return String(raw || 'ALIPAY')
  return isEn.value ? found.labelEn : found.labelZh
}

// Payout profile editor state
const editingProfile = ref<boolean>(!isProfileConfigured.value)
const profileDirty = ref<boolean>(false)
const savingProfile = ref(false)
const uploadingQr = ref(false)
const qrFileInputRef = ref<HTMLInputElement | null>(null)
const qrLocalPreviewDataUrl = ref<string>('')
const qrUploadedSizeBytes = ref<number | null>(null)

const profileForm = reactive({
  payoutMethod: 'ALIPAY' as PayoutMethod,
  accountName: '',
  accountNumber: '',
  bankOrSchoolUnit: '',
  qrMediaId: '' as string,
  qrMediaUrl: '' as string
})

function syncProfileFormFromProps(): void {
  const p = effectiveProfile.value
  profileDirty.value = false
  if (!p) {
    profileForm.payoutMethod = 'ALIPAY'
    profileForm.accountName = props.worker?.name || ''
    profileForm.accountNumber = ''
    profileForm.bankOrSchoolUnit = ''
    profileForm.qrMediaId = ''
    profileForm.qrMediaUrl = ''
    qrLocalPreviewDataUrl.value = ''
    qrUploadedSizeBytes.value = null
    return
  }
  profileForm.payoutMethod = normalizePayoutMethod(p.payoutMethod)
  profileForm.accountName = p.accountName || ''
  profileForm.accountNumber = ''
  profileForm.bankOrSchoolUnit = p.bankOrSchoolUnit || ''
  profileForm.qrMediaId = p.qrMediaId || ''
  profileForm.qrMediaUrl = p.qrMediaUrl || ''
  qrLocalPreviewDataUrl.value = ''
  qrUploadedSizeBytes.value = null
}

function toggleEditProfile(): void {
  if (!editingProfile.value) {
    syncProfileFormFromProps()
    editingProfile.value = true
  } else {
    editingProfile.value = false
    profileDirty.value = false
  }
}

watch(
  () => props.worker?.id,
  () => {
    syncProfileFormFromProps()
    editingProfile.value = !isProfileConfigured.value
  },
  { immediate: true }
)

watch(
  () => effectiveProfile.value,
  (nextProfile) => {
    if (!profileDirty.value || !editingProfile.value) {
      syncProfileFormFromProps()
    }
    if (!nextProfile || !isProfileConfigured.value) {
      editingProfile.value = true
    }
  }
)

const displayedQrSrc = computed<string>(() => {
  if (qrLocalPreviewDataUrl.value) return qrLocalPreviewDataUrl.value
  return safeMediaUrl(profileForm.qrMediaUrl, profileForm.qrMediaId)
})

const savedQrSrc = computed<string>(() =>
  safeMediaUrl(effectiveProfile.value?.qrMediaUrl, effectiveProfile.value?.qrMediaId)
)

function estimateBase64Bytes(base64Str: string): number {
  if (!base64Str) return 0
  let padding = 0
  if (base64Str.endsWith('==')) padding = 2
  else if (base64Str.endsWith('=')) padding = 1
  return Math.max(0, Math.floor((base64Str.length * 3) / 4) - padding)
}

function loadImageFromFile(file: File): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const img = new Image()
    if (
      typeof window !== 'undefined' &&
      window.URL &&
      typeof window.URL.createObjectURL === 'function'
    ) {
      const objUrl = window.URL.createObjectURL(file)
      img.onload = () => {
        window.URL.revokeObjectURL(objUrl)
        resolve(img)
      }
      img.onerror = () => {
        window.URL.revokeObjectURL(objUrl)
        reject(new Error(t('无法解析所选收款码图片', 'Could not decode selected QR image')))
      }
      img.src = objUrl
      return
    }
    const reader = new FileReader()
    reader.onload = () => {
      img.onload = () => resolve(img)
      img.onerror = () =>
        reject(new Error(t('无法解析所选收款码图片', 'Could not decode selected QR image')))
      img.src = String(reader.result)
    }
    reader.onerror = () =>
      reject(new Error(t('读取图片文件失败', 'Failed to read image file')))
    reader.readAsDataURL(file)
  })
}

async function compressQrImage(file: File): Promise<{
  fileName: string
  contentType: string
  dataUrl: string
  dataBase64: string
  width: number
  height: number
  sizeBytes: number
}> {
  if (file.type && !file.type.startsWith('image/')) {
    throw new Error(t('请选择 PNG 或 JPG 格式的收款码图片', 'Please select a PNG or JPG image'))
  }
  const img = await loadImageFromFile(file)
  const origW = img.naturalWidth || img.width || 1
  const origH = img.naturalHeight || img.height || 1
  const maxSide = Math.max(origW, origH)
  const scale = maxSide > QR_MAX_DIMENSION ? QR_MAX_DIMENSION / maxSide : 1
  let w = Math.max(1, Math.round(origW * scale))
  let h = Math.max(1, Math.round(origH * scale))

  const drawToCanvas = (
    targetW: number,
    targetH: number,
    mime: 'image/png' | 'image/jpeg',
    quality?: number
  ) => {
    const canvas = document.createElement('canvas')
    canvas.width = targetW
    canvas.height = targetH
    const ctx = canvas.getContext('2d')
    if (!ctx) {
      throw new Error(t('浏览器不支持 Canvas 图片处理', 'Canvas 2D context unavailable'))
    }
    ctx.fillStyle = '#ffffff'
    ctx.fillRect(0, 0, targetW, targetH)
    ctx.drawImage(img, 0, 0, targetW, targetH)
    const dataUrl =
      mime === 'image/png'
        ? canvas.toDataURL('image/png')
        : canvas.toDataURL('image/jpeg', quality ?? 0.85)
    const dataBase64 = dataUrl.replace(/^data:[^;]+;base64,/, '')
    return {
      contentType: mime,
      dataUrl,
      dataBase64,
      width: targetW,
      height: targetH,
      sizeBytes: estimateBase64Bytes(dataBase64)
    }
  }

  const rawName = (file.name || 'payout-qr').replace(/\.[^.]+$/, '')
  const cleanBase =
    rawName.replace(/[^a-zA-Z0-9_\-\u4e00-\u9fa5]/g, '_').slice(0, 48) || 'payout-qr'

  // Prefer lossless PNG when within 512 KB so QR modules remain razor sharp
  if (file.type === 'image/png' || file.size <= 384 * 1024) {
    const pngRes = drawToCanvas(w, h, 'image/png')
    if (pngRes.sizeBytes <= QR_MAX_BYTES) {
      return { fileName: `${cleanBase}.png`, ...pngRes }
    }
  }

  // Otherwise compress via high-contrast JPEG ladder <= 512 KB
  const qualityLadder = [0.88, 0.78, 0.65, 0.52]
  let jpegRes = drawToCanvas(w, h, 'image/jpeg', qualityLadder[0])
  for (let i = 1; i < qualityLadder.length && jpegRes.sizeBytes > QR_MAX_BYTES; i++) {
    jpegRes = drawToCanvas(w, h, 'image/jpeg', qualityLadder[i])
  }
  let tries = 0
  while (jpegRes.sizeBytes > QR_MAX_BYTES && tries < 4) {
    tries += 1
    w = Math.max(240, Math.round(w * 0.78))
    h = Math.max(240, Math.round(h * 0.78))
    jpegRes = drawToCanvas(w, h, 'image/jpeg', 0.55)
  }

  if (jpegRes.sizeBytes > QR_MAX_BYTES) {
    throw new Error(
      t('收款码图片压缩后仍超过 512 KB，请裁剪后重试', 'QR image still exceeds 512 KB after compression')
    )
  }

  return { fileName: `${cleanBase}.jpg`, ...jpegRes }
}

function triggerQrPicker(): void {
  qrFileInputRef.value?.click()
}

async function handleQrFileChange(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || !props.worker) return

  uploadingQr.value = true
  try {
    const compressed = await compressQrImage(file)
    const uploaded = await crowdosApi.uploadMedia({
      participantId: props.worker.id,
      fileName: compressed.fileName,
      contentType: compressed.contentType,
      dataBase64: compressed.dataBase64,
      width: compressed.width,
      height: compressed.height,
      caption: `${props.worker.name} 收款码`
    })
    profileForm.qrMediaId = uploaded.id
    profileForm.qrMediaUrl = uploaded.url
    qrLocalPreviewDataUrl.value = compressed.dataUrl
    qrUploadedSizeBytes.value = compressed.sizeBytes
    profileDirty.value = true
    message.success(
      t(
        `收款码已压缩上传 (${Math.max(1, Math.round(compressed.sizeBytes / 1024))} KB)，请点击保存生效`,
        `QR uploaded (${Math.max(1, Math.round(compressed.sizeBytes / 1024))} KB). Tap Save to apply.`
      )
    )
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('收款码上传失败，请重试', 'Failed to upload QR image')
    )
  } finally {
    uploadingQr.value = false
  }
}

function clearQrCode(): void {
  profileForm.qrMediaId = ''
  profileForm.qrMediaUrl = ''
  qrLocalPreviewDataUrl.value = ''
  qrUploadedSizeBytes.value = null
  profileDirty.value = true
}

function previewQrImage(url: string, mediaId?: string | null): void {
  if (!url) return
  emit('preview-media', {
    id: mediaId || undefined,
    url: url.startsWith('data:image/') ? undefined : url,
    dataUrl: url.startsWith('data:image/') ? url : undefined,
    caption: t('我的收款二维码', 'My Payout QR Code')
  })
}

async function handleSavePayoutProfile(): Promise<void> {
  if (!props.worker) {
    emit('need-login')
    return
  }
  const holder = profileForm.accountName.trim()
  const rawAccount = profileForm.accountNumber.trim()
  const hasExistingAccount = Boolean(
    effectiveProfile.value?.accountMasked || effectiveProfile.value?.hasAccountNumber
  )
  if (!holder) {
    message.warning(t('请填写收款人姓名', 'Please enter the account holder name'))
    return
  }
  if (!rawAccount && !hasExistingAccount && !profileForm.qrMediaId) {
    message.warning(
      t('请填写收款账号或上传收款二维码', 'Please enter an account number or upload a QR code')
    )
    return
  }

  savingProfile.value = true
  try {
    await crowdosApi.updatePayoutProfile(props.worker.id, {
      payoutMethod: profileForm.payoutMethod,
      accountName: holder,
      accountNumber: rawAccount || undefined,
      bankOrSchoolUnit: profileForm.bankOrSchoolUnit.trim() || undefined,
      qrMediaId: profileForm.qrMediaId || undefined
    })
    profileForm.accountNumber = ''
    profileDirty.value = false
    editingProfile.value = false
    message.success(
      t('收款方式已加密保存（AES-256-GCM）', 'Payout profile saved securely (AES-256-GCM)')
    )
    emit('updated')
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('保存收款方式失败', 'Failed to save payout profile')
    )
  } finally {
    savingProfile.value = false
  }
}

// Withdrawal form state
const withdrawAmount = ref<number | null>(null)
const withdrawNote = ref('')
const submittingWithdrawal = ref(false)

function fillMaxWithdrawal(): void {
  if (availableBalance.value > 0) {
    withdrawAmount.value = Number(availableBalance.value.toFixed(2))
  }
}

async function handleSubmitWithdrawal(): Promise<void> {
  if (!props.worker) {
    emit('need-login')
    return
  }
  const amt =
    withdrawAmount.value !== null && Number.isFinite(withdrawAmount.value)
      ? Number(withdrawAmount.value)
      : availableBalance.value
  if (!Number.isFinite(amt) || amt <= 0) {
    message.warning(t('请输入大于 0 的提现金额', 'Please enter a withdrawal amount greater than 0'))
    return
  }
  if (availableBalance.value > 0 && amt > availableBalance.value + 0.0001) {
    message.warning(
      t(
        `提现金额不能超过当前可提现余额 ¥${availableBalance.value.toFixed(2)}`,
        `Amount cannot exceed available balance ¥${availableBalance.value.toFixed(2)}`
      )
    )
    return
  }

  submittingWithdrawal.value = true
  try {
    await crowdosApi.createWithdrawal({
      participantId: props.worker.id,
      amountCny: Number(amt.toFixed(2)),
      note: withdrawNote.value.trim() || undefined
    })
    withdrawAmount.value = null
    withdrawNote.value = ''
    message.success(
      t(
        `提现申请已提交（¥${amt.toFixed(2)}），等待管理员打包打款`,
        `Withdrawal request submitted (¥${amt.toFixed(2)})`
      )
    )
    emit('updated')
  } catch (err) {
    if (err instanceof ApiError) {
      message.error(err.message || t('提交提现申请失败', 'Failed to submit withdrawal'))
    } else {
      message.error(
        err instanceof Error ? err.message : t('提交提现申请失败', 'Failed to submit withdrawal')
      )
    }
  } finally {
    submittingWithdrawal.value = false
  }
}

// Withdrawal & Ledger lists
const sortedWithdrawals = computed<WithdrawalRequestView[]>(() =>
  [...(props.wallet?.withdrawals ?? [])].sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0))
)

const ledgerFilter = ref<'all' | 'paid' | 'pending'>('all')

const sortedLedger = computed<WalletLedgerItem[]>(() => {
  const list = [...(props.wallet?.ledger ?? [])].sort(
    (a, b) => (b.timestamp || 0) - (a.timestamp || 0)
  )
  if (ledgerFilter.value === 'paid') {
    return list.filter((item) => String(item.status || '').toUpperCase() === 'PAID')
  }
  if (ledgerFilter.value === 'pending') {
    return list.filter((item) => String(item.status || '').toUpperCase() !== 'PAID')
  }
  return list
})

function getWithdrawalStatusMeta(status?: string | null): { label: string; type: NaiveTagType } {
  const s = String(status || '').toUpperCase()
  if (s === 'PAID') return { label: t('已到账', 'Paid'), type: 'success' }
  if (s === 'BATCHED') return { label: t('已入批次', 'Batched'), type: 'info' }
  if (s === 'REJECTED') return { label: t('已驳回', 'Rejected'), type: 'error' }
  return { label: t('待处理', 'Pending'), type: 'warning' }
}

function getLedgerStatusMeta(status?: string | null): { label: string; type: NaiveTagType } {
  const s = String(status || '').toUpperCase()
  if (s === 'PAID') return { label: t('已到账', 'Paid'), type: 'success' }
  if (s === 'AVAILABLE' || s === 'SETTLED' || s === 'APPROVED') {
    return { label: t('可提现', 'Available'), type: 'primary' }
  }
  if (s === 'BATCHED' || s === 'APPROVED_FOR_PAYOUT' || s === 'PROCESSING' || s === 'LOCKED') {
    return { label: t('打款中', 'Batched'), type: 'info' }
  }
  if (s === 'FROZEN' || s === 'PENDING_REVIEW' || s === 'PENDING_SECOND_REVIEW') {
    return { label: t('审核冻结', 'In Review'), type: 'warning' }
  }
  if (s === 'REJECTED' || s === 'FAILED') {
    return { label: t('已驳回', 'Rejected'), type: 'error' }
  }
  return { label: s || t('待结算', 'Pending'), type: 'default' }
}

function resolveReceiptSrc(url?: string | null, mediaId?: string | null): string {
  return safeMediaUrl(url, mediaId)
}

// Receipt viewer modal
interface ReceiptModalPayload {
  imageUrl: string
  title: string
  amountCny: number
  payoutBatchId?: string | null
  gatewayTxId?: string | null
  timestamp?: number | null
  note?: string | null
}

const receiptModal = ref<ReceiptModalPayload | null>(null)

function openReceiptModal(payload: ReceiptModalPayload): void {
  if (!payload.imageUrl) return
  receiptModal.value = payload
}
</script>

<template>
  <div class="space-y-4">
    <!-- Unregistered Empty State -->
    <div v-if="!worker" class="crowdos-surface-card p-7">
      <NEmpty
        :description="
          t(
            '请先完成采集员身份上线，即可管理收款码、发起提现与查看打款回执',
            'Go online as a field worker first to manage payout profile, withdrawals, and receipts.'
          )
        "
      >
        <template #extra>
          <NButton type="primary" size="medium" @click="emit('need-login')">
            {{ t('前往上线注册', 'Go Online First') }}
          </NButton>
        </template>
      </NEmpty>
    </div>

    <template v-else>
      <!-- ================================================================ -->
      <!-- 1. PREMISE-STYLE MOBILE WALLET HERO CARD                         -->
      <!-- ================================================================ -->
      <section class="crowdos-surface-card p-4 space-y-4" aria-label="我的钱包">
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-2 min-w-0">
            <span
              class="w-8 h-8 rounded-xl bg-emerald-500/12 text-emerald-600 dark:text-emerald-400 inline-flex items-center justify-center shrink-0"
            >
              <Wallet class="w-4 h-4" :stroke-width="1.9" />
            </span>
            <div class="min-w-0">
              <h2 class="text-sm font-bold text-[var(--crowdos-text)] m-0 leading-tight">
                {{ t('我的钱包', 'My Wallet') }}
              </h2>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate">
                {{ worker.name }} · {{ t('合规实名结算账户', 'Verified Payout Account') }}
              </div>
            </div>
          </div>

          <NButton size="small" secondary :loading="loading" @click="emit('refresh')">
            <template #icon>
              <RefreshCw class="w-3.5 h-3.5" :stroke-width="1.85" />
            </template>
            {{ t('刷新', 'Refresh') }}
          </NButton>
        </div>

        <!-- Primary Balance Hero + 3 Live Metrics Grid -->
        <div
          class="rounded-2xl p-4 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-4"
        >
          <div class="flex items-end justify-between gap-3">
            <div>
              <div class="text-[11px] font-medium text-[var(--crowdos-text-muted)]">
                {{ t('待结算可提现 (CNY)', 'Available to Withdraw (CNY)') }}
              </div>
              <div
                class="text-[30px] leading-none font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-1.5"
              >
                ¥{{ availableBalance.toFixed(2) }}
              </div>
            </div>

            <span
              v-if="batchedPending > 0"
              class="inline-flex items-center gap-1 px-2.5 py-1 rounded-full text-[11px] font-semibold bg-blue-500/12 text-blue-600 dark:text-blue-400 crowdos-mono shrink-0"
            >
              <Clock class="w-3 h-3" :stroke-width="1.85" />
              {{ t('批次打款中', 'Batched') }} ¥{{ batchedPending.toFixed(2) }}
            </span>
          </div>

          <!-- 3 Required Live Metrics -->
          <div class="grid grid-cols-3 gap-2 pt-3 border-t border-[var(--crowdos-border)] text-center">
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)]">
                {{ t('可提现余额', 'Available') }}
              </div>
              <div class="text-sm font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 mt-0.5">
                ¥{{ availableBalance.toFixed(2) }}
              </div>
            </div>
            <div class="border-x border-[var(--crowdos-border)]">
              <div class="text-[11px] text-[var(--crowdos-text-muted)]">
                {{ t('审核中冻结', 'In Review') }}
              </div>
              <div class="text-sm font-bold crowdos-mono text-amber-600 dark:text-amber-400 mt-0.5">
                ¥{{ frozenPending.toFixed(2) }}
              </div>
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)]">
                {{ t('累计已到账', 'Total Paid') }}
              </div>
              <div class="text-sm font-bold crowdos-mono text-[var(--crowdos-text)] mt-0.5">
                ¥{{ paidTotal.toFixed(2) }}
              </div>
            </div>
          </div>
        </div>
      </section>

      <!-- ================================================================ -->
      <!-- 2. PAYOUT PROFILE & QR CODE UPLOAD SECTION                       -->
      <!-- ================================================================ -->
      <section class="crowdos-surface-card p-4 space-y-3.5" aria-label="收款方式与收款码">
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-2 min-w-0">
            <CreditCard class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
            <h3 class="text-sm font-semibold text-[var(--crowdos-text)] m-0 truncate">
              {{ t('收款方式与收款码', 'Payout Profile & QR') }}
            </h3>
            <NTag
              size="tiny"
              round
              :type="isProfileConfigured ? 'success' : 'warning'"
              :bordered="false"
            >
              {{ isProfileConfigured ? t('已配置', 'Ready') : t('待填写', 'Setup') }}
            </NTag>
          </div>

          <button
            v-if="isProfileConfigured"
            type="button"
            class="h-7 px-2.5 rounded-lg border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[11px] font-medium text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] inline-flex items-center gap-1 cursor-pointer transition-colors"
            @click="toggleEditProfile"
          >
            <span>{{ editingProfile ? t('收起', 'Close') : t('修改', 'Edit') }}</span>
            <ChevronUp v-if="editingProfile" class="w-3 h-3" :stroke-width="1.85" />
            <ChevronDown v-else class="w-3 h-3" :stroke-width="1.85" />
          </button>
        </div>

        <!-- Compact Read-Only Summary when Configured & Collapsed -->
        <div
          v-if="isProfileConfigured && !editingProfile && effectiveProfile"
          class="rounded-2xl p-3.5 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] flex items-center justify-between gap-3"
        >
          <div class="min-w-0 space-y-1">
            <div class="flex items-center gap-1.5 flex-wrap">
              <NTag size="tiny" round type="info" :bordered="false">
                {{ getMethodLabel(effectiveProfile.payoutMethod) }}
              </NTag>
              <strong v-if="effectiveProfile.accountName" class="text-xs text-[var(--crowdos-text)]">
                {{ effectiveProfile.accountName }}
              </strong>
            </div>
            <div
              v-if="effectiveProfile.accountMasked"
              class="inline-flex items-center gap-1 text-xs crowdos-mono text-[var(--crowdos-text)]"
            >
              <ShieldCheck class="w-3.5 h-3.5 text-emerald-500 shrink-0" :stroke-width="1.85" />
              <span>{{ effectiveProfile.accountMasked }}</span>
            </div>
            <div
              v-if="effectiveProfile.bankOrSchoolUnit"
              class="text-[11px] text-[var(--crowdos-text-muted)] truncate"
            >
              {{ effectiveProfile.bankOrSchoolUnit }}
            </div>
          </div>

          <button
            v-if="savedQrSrc"
            type="button"
            class="shrink-0 w-14 h-14 rounded-xl overflow-hidden border border-[var(--crowdos-border)] bg-white p-0.5 cursor-pointer"
            :title="t('点击放大查看收款码', 'Tap to enlarge QR code')"
            @click="previewQrImage(savedQrSrc, effectiveProfile.qrMediaId)"
          >
            <img
              :src="savedQrSrc"
              :alt="t('收款二维码', 'Payout QR Code')"
              class="w-full h-full object-contain rounded-lg"
            />
          </button>
        </div>

        <!-- Editable Payout Profile Form -->
        <div v-else class="space-y-3.5">
          <!-- Method Selector -->
          <div class="space-y-1.5">
            <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
              {{ t('收款方式', 'Payout Method') }}
            </label>
            <div class="grid grid-cols-2 gap-2">
              <button
                v-for="m in PAYOUT_METHODS"
                :key="m.value"
                type="button"
                class="px-3 py-2 rounded-xl border text-xs font-medium inline-flex items-center gap-2 cursor-pointer transition-all text-left"
                :class="
                  profileForm.payoutMethod === m.value
                    ? 'bg-[var(--crowdos-accent-soft)] border-blue-500/45 text-[var(--crowdos-accent)] font-semibold'
                    : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)]'
                "
                @click="
                  () => {
                    profileForm.payoutMethod = m.value
                    profileDirty = true
                  }
                "
              >
                <component :is="m.icon" class="w-4 h-4 shrink-0" :stroke-width="1.85" />
                <span class="truncate">{{ isEn ? m.labelEn : m.labelZh }}</span>
              </button>
            </div>
          </div>

          <!-- Account Holder Name -->
          <div class="space-y-1.5">
            <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
              {{ t('收款人姓名', 'Account Holder Name') }} <span class="text-rose-500">*</span>
            </label>
            <NInput
              v-model:value="profileForm.accountName"
              size="medium"
              maxlength="40"
              :placeholder="t('请输入真实收款人姓名', 'Enter account holder name')"
              @update:value="profileDirty = true"
            />
          </div>

          <!-- Account Number (Masked indicator + update input) -->
          <div class="space-y-1.5">
            <div class="flex items-center justify-between gap-2">
              <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
                {{ t('收款账号 / 卡号', 'Account Number') }}
              </label>
              <span
                v-if="effectiveProfile?.accountMasked"
                class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full bg-emerald-500/10 text-emerald-700 dark:text-emerald-300 text-[11px] crowdos-mono"
              >
                <ShieldCheck class="w-3 h-3" :stroke-width="1.85" />
                {{ effectiveProfile.accountMasked }}
              </span>
            </div>
            <NInput
              v-model:value="profileForm.accountNumber"
              size="medium"
              maxlength="64"
              :placeholder="
                effectiveProfile?.accountMasked
                  ? t('留空保持当前加密账号不变，输入新账号可覆盖', 'Leave blank to keep current, or enter new to update')
                  : t('支付宝手机号 / 邮箱 / 学号或银行卡号', 'Alipay ID, campus ID, or bank card number')
              "
              @update:value="profileDirty = true"
            />
            <div class="text-[11px] text-[var(--crowdos-text-muted)] flex items-center gap-1">
              <ShieldCheck class="w-3 h-3 text-emerald-500 shrink-0" :stroke-width="1.85" />
              <span>
                {{
                  t(
                    '服务端 AES-256-GCM 静态加密存储，页面仅展示脱敏掩码',
                    'Encrypted at rest with AES-256-GCM; only masked values are shown'
                  )
                }}
              </span>
            </div>
          </div>

          <!-- Bank Branch / School Unit -->
          <div class="space-y-1.5">
            <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
              {{ t('学院 / 单位或开户行', 'School / Unit or Bank Branch') }}
            </label>
            <NInput
              v-model:value="profileForm.bankOrSchoolUnit"
              size="medium"
              maxlength="80"
              :placeholder="
                t('例如：西北工业大学计算机学院 / 中国银行长安支行', 'e.g. School of CS, NWPU / Bank branch')
              "
              @update:value="profileDirty = true"
            />
          </div>

          <!-- WeChat / Alipay QR Code Upload -->
          <div class="space-y-2">
            <div class="flex items-center justify-between gap-2">
              <label class="block text-xs font-semibold text-[var(--crowdos-text)]">
                {{ t('微信 / 支付宝收款码', 'WeChat / Alipay QR Code') }}
              </label>
              <span class="text-[11px] text-[var(--crowdos-text-muted)]">
                {{ t('客户端压缩 ≤ 512 KB', 'Client-compressed ≤ 512 KB') }}
              </span>
            </div>

            <input
              ref="qrFileInputRef"
              type="file"
              accept="image/*"
              class="hidden"
              @change="handleQrFileChange"
            />

            <div
              class="rounded-2xl p-3 bg-[var(--crowdos-surface-muted)] border border-dashed border-[var(--crowdos-border-strong)] flex items-center justify-between gap-3"
            >
              <div class="flex items-center gap-3 min-w-0">
                <button
                  v-if="displayedQrSrc"
                  type="button"
                  class="w-16 h-16 rounded-xl overflow-hidden border border-[var(--crowdos-border)] bg-white p-0.5 shrink-0 cursor-pointer"
                  :title="t('放大预览收款码', 'Preview QR code')"
                  @click="previewQrImage(displayedQrSrc, profileForm.qrMediaId)"
                >
                  <img
                    :src="displayedQrSrc"
                    :alt="t('收款码预览', 'QR Code Preview')"
                    class="w-full h-full object-contain rounded-lg"
                  />
                </button>
                <div
                  v-else
                  class="w-12 h-12 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text-muted)] flex items-center justify-center shrink-0"
                >
                  <QrCode class="w-5 h-5" :stroke-width="1.8" />
                </div>

                <div class="min-w-0">
                  <div class="text-xs font-medium text-[var(--crowdos-text)] truncate">
                    {{
                      displayedQrSrc
                        ? t('已上传收款二维码', 'QR Code Uploaded')
                        : t('上传个人微信或支付宝收款码', 'Upload WeChat or Alipay QR')
                    }}
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] mt-0.5">
                    <template v-if="qrUploadedSizeBytes">
                      {{ Math.max(1, Math.round(qrUploadedSizeBytes / 1024)) }} KB ·
                      {{ t('点击缩略图可放大', 'Tap thumbnail to zoom') }}
                    </template>
                    <template v-else>
                      {{ t('方便管理员扫码核销，零手续费直达', 'Enables direct scan-to-pay verification') }}
                    </template>
                  </div>
                </div>
              </div>

              <div class="flex items-center gap-1.5 shrink-0">
                <NButton
                  size="small"
                  secondary
                  type="primary"
                  :loading="uploadingQr"
                  @click="triggerQrPicker"
                >
                  <template #icon>
                    <Upload class="w-3.5 h-3.5" :stroke-width="1.85" />
                  </template>
                  {{ displayedQrSrc ? t('更换', 'Replace') : t('上传', 'Upload') }}
                </NButton>
                <button
                  v-if="displayedQrSrc"
                  type="button"
                  :aria-label="t('移除收款码', 'Remove QR code')"
                  class="w-7 h-7 rounded-lg inline-flex items-center justify-center border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:text-rose-500 cursor-pointer"
                  @click="clearQrCode"
                >
                  <Trash2 class="w-3.5 h-3.5" :stroke-width="1.85" />
                </button>
              </div>
            </div>
          </div>

          <NButton
            type="primary"
            size="large"
            class="w-full font-semibold"
            :loading="savingProfile"
            @click="handleSavePayoutProfile"
          >
            <template #icon>
              <CheckCircle2 class="w-4 h-4" :stroke-width="1.85" />
            </template>
            {{ t('保存收款信息', 'Save Payout Profile') }}
          </NButton>
        </div>
      </section>

      <!-- ================================================================ -->
      <!-- 3. REQUEST WITHDRAWAL / SETTLEMENT & HISTORY                     -->
      <!-- ================================================================ -->
      <section class="crowdos-surface-card p-4 space-y-3.5" aria-label="提现与结算申请">
        <div class="flex items-center justify-between gap-2">
          <div class="flex items-center gap-2">
            <ArrowUpRight class="w-4 h-4 text-emerald-500" :stroke-width="2" />
            <h3 class="text-sm font-semibold text-[var(--crowdos-text)] m-0">
              {{ t('发起提现 / 结算申请', 'Request Withdrawal / Settlement') }}
            </h3>
          </div>
          <NButton
            v-if="availableBalance > 0"
            size="tiny"
            secondary
            type="primary"
            @click="fillMaxWithdrawal"
          >
            {{ t('全部提现', 'Max') }} ¥{{ availableBalance.toFixed(2) }}
          </NButton>
        </div>

        <NAlert
          v-if="!isProfileConfigured"
          type="warning"
          :show-icon="false"
          class="rounded-2xl text-xs"
        >
          <div class="flex items-start gap-2">
            <AlertTriangle class="w-4 h-4 shrink-0 text-amber-500 mt-0.5" :stroke-width="1.85" />
            <span>
              {{
                t(
                  '建议先在上方保存收款方式或收款码，便于管理员快速核销打款。',
                  'Tip: Save your payout method or QR code above so admins can settle quickly.'
                )
              }}
            </span>
          </div>
        </NAlert>

        <div class="space-y-2.5">
          <div class="grid grid-cols-1 gap-2.5">
            <NInputNumber
              v-model:value="withdrawAmount"
              size="large"
              class="w-full"
              :min="0.01"
              :precision="2"
              :step="1"
              :placeholder="
                availableBalance > 0
                  ? t(
                      `输入提现金额，最多可提 ¥${availableBalance.toFixed(2)}`,
                      `Enter amount (up to ¥${availableBalance.toFixed(2)})`
                    )
                  : t('输入提现金额 (CNY)', 'Enter withdrawal amount (CNY)')
              "
            >
              <template #prefix>
                <span class="crowdos-mono font-semibold text-[var(--crowdos-text-muted)]">¥</span>
              </template>
            </NInputNumber>

            <NInput
              v-model:value="withdrawNote"
              size="medium"
              maxlength="120"
              :placeholder="
                t('备注（可选，例如：本周劳务结算申请）', 'Optional note (e.g. Weekly payout request)')
              "
            />
          </div>

          <NButton
            type="primary"
            size="large"
            class="w-full font-semibold"
            :loading="submittingWithdrawal"
            :disabled="availableBalance <= 0 && (withdrawAmount === null || withdrawAmount <= 0)"
            @click="handleSubmitWithdrawal"
          >
            <template #icon>
              <ArrowUpRight class="w-4 h-4" :stroke-width="1.9" />
            </template>
            {{ t('提交提现申请', 'Submit Withdrawal Request') }}
          </NButton>
        </div>

        <!-- Withdrawal History -->
        <div class="pt-2 border-t border-[var(--crowdos-border)] space-y-2.5">
          <div class="flex items-center justify-between gap-2">
            <span class="text-xs font-semibold text-[var(--crowdos-text)]">
              {{ t('提现记录', 'Withdrawal History') }}
            </span>
            <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
              {{ sortedWithdrawals.length }} {{ t('笔', 'records') }}
            </span>
          </div>

          <div
            v-if="sortedWithdrawals.length === 0"
            class="rounded-2xl p-4 bg-[var(--crowdos-surface-muted)] text-center text-xs text-[var(--crowdos-text-muted)]"
          >
            {{ t('暂无提现申请记录', 'No withdrawal requests yet') }}
          </div>

          <div v-else class="space-y-2">
            <div
              v-for="w in sortedWithdrawals"
              :key="w.requestId"
              class="rounded-2xl p-3 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2"
            >
              <div class="flex items-start justify-between gap-2">
                <div class="min-w-0 space-y-0.5">
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <span class="text-base font-bold crowdos-mono text-[var(--crowdos-text)]">
                      ¥{{ Number(w.amountCny || 0).toFixed(2) }}
                    </span>
                    <NTag
                      size="tiny"
                      round
                      :type="getWithdrawalStatusMeta(w.status).type"
                      :bordered="false"
                    >
                      {{ getWithdrawalStatusMeta(w.status).label }}
                    </NTag>
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono truncate">
                    {{ w.requestId }} · {{ formatDateTimeShort(w.createdAt) }}
                  </div>
                </div>

                <button
                  v-if="resolveReceiptSrc(w.receiptMediaUrl, w.receiptMediaId)"
                  type="button"
                  class="shrink-0 w-10 h-10 rounded-xl overflow-hidden border border-emerald-500/40 bg-white p-0 cursor-pointer"
                  :title="t('查看打款回执', 'View Payment Receipt')"
                  @click="
                    openReceiptModal({
                      imageUrl: resolveReceiptSrc(w.receiptMediaUrl, w.receiptMediaId),
                      title: `${t('提现打款回执', 'Withdrawal Receipt')} · ${w.requestId}`,
                      amountCny: Number(w.amountCny || 0),
                      payoutBatchId: w.payoutBatchId,
                      timestamp: w.processedAt || w.createdAt,
                      note: w.note
                    })
                  "
                >
                  <img
                    :src="resolveReceiptSrc(w.receiptMediaUrl, w.receiptMediaId)"
                    :alt="t('打款回执缩略图', 'Payment Receipt Thumbnail')"
                    class="w-full h-full object-cover"
                  />
                </button>
              </div>

              <div v-if="w.note" class="text-xs text-[var(--crowdos-text-muted)] break-words">
                {{ w.note }}
              </div>

              <div class="flex items-center justify-between gap-2 flex-wrap">
                <div class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">
                  <span v-if="w.payoutBatchId">{{ t('批次', 'Batch') }} {{ w.payoutBatchId }}</span>
                  <span v-if="w.processedAt">
                    {{ w.payoutBatchId ? ' · ' : '' }}{{ t('处理于', 'Processed') }}
                    {{ formatDateTimeShort(w.processedAt) }}
                  </span>
                </div>

                <NButton
                  v-if="resolveReceiptSrc(w.receiptMediaUrl, w.receiptMediaId)"
                  size="tiny"
                  secondary
                  type="success"
                  @click="
                    openReceiptModal({
                      imageUrl: resolveReceiptSrc(w.receiptMediaUrl, w.receiptMediaId),
                      title: `${t('提现打款回执', 'Withdrawal Receipt')} · ${w.requestId}`,
                      amountCny: Number(w.amountCny || 0),
                      payoutBatchId: w.payoutBatchId,
                      timestamp: w.processedAt || w.createdAt,
                      note: w.note
                    })
                  "
                >
                  <template #icon>
                    <Eye class="w-3 h-3" :stroke-width="1.85" />
                  </template>
                  {{ t('查看打款回执', 'View Payment Receipt') }}
                </NButton>
              </div>
            </div>
          </div>
        </div>
      </section>

      <!-- ================================================================ -->
      <!-- 4. EARNINGS & RECEIPT LEDGER LIST                                -->
      <!-- ================================================================ -->
      <section class="crowdos-surface-card p-4 space-y-3.5" aria-label="收益与打款凭证流水">
        <div class="flex items-center justify-between gap-2 flex-wrap">
          <div class="flex items-center gap-2">
            <Receipt class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
            <h3 class="text-sm font-semibold text-[var(--crowdos-text)] m-0">
              {{ t('收益与回执流水', 'Earnings & Receipt Ledger') }}
            </h3>
          </div>

          <div class="flex items-center gap-1">
            <button
              v-for="tab in [
                { key: 'all', label: t('全部', 'All') },
                { key: 'paid', label: t('已到账', 'Paid') },
                { key: 'pending', label: t('待结算', 'Pending') }
              ] as const"
              :key="tab.key"
              type="button"
              class="px-2.5 py-1 rounded-full text-[11px] font-medium border cursor-pointer transition-colors"
              :class="
                ledgerFilter === tab.key
                  ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] border-blue-500/35 font-semibold'
                  : 'bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)] border-[var(--crowdos-border)]'
              "
              @click="ledgerFilter = tab.key"
            >
              {{ tab.label }}
            </button>
          </div>
        </div>

        <NEmpty
          v-if="sortedLedger.length === 0"
          :description="
            t(
              '暂无收益明细，完成采集任务并审核通过后将自动入账',
              'No earnings records yet. Approved task submissions will appear here.'
            )
          "
          class="py-5"
        />

        <div v-else class="space-y-2.5">
          <div
            v-for="(item, idx) in sortedLedger"
            :key="item.entryId || item.submissionId || `${item.taskId || 'ledger'}-${item.timestamp}-${idx}`"
            class="rounded-2xl p-3.5 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2"
          >
            <div class="flex items-start justify-between gap-3">
              <div class="min-w-0 flex-1 space-y-1">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-[13px] font-semibold text-[var(--crowdos-text)] truncate max-w-[200px]">
                    {{ item.taskTitle || item.taskId || t('任务结算奖励', 'Task Reward') }}
                  </strong>
                  <NTag
                    size="tiny"
                    round
                    :type="getLedgerStatusMeta(item.status).type"
                    :bordered="false"
                  >
                    {{ getLedgerStatusMeta(item.status).label }}
                  </NTag>
                </div>

                <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap items-center gap-x-2 gap-y-0.5">
                  <span>{{ formatDateTimeShort(item.timestamp) }}</span>
                  <span v-if="item.payoutBatchId">· {{ item.payoutBatchId }}</span>
                  <span v-if="item.gatewayTxId" class="text-[var(--crowdos-accent)]">
                    · TX {{ item.gatewayTxId }}
                  </span>
                </div>

                <div v-if="item.note" class="text-xs text-[var(--crowdos-text-muted)] break-words">
                  {{ item.note }}
                </div>
              </div>

              <div class="shrink-0 text-right">
                <div class="text-base font-bold crowdos-mono text-emerald-600 dark:text-emerald-400">
                  +¥{{ Number(item.amountCny || 0).toFixed(2) }}
                </div>
              </div>
            </div>

            <!-- Clickable Payment Receipt Strip when receiptMediaUrl is present -->
            <div
              v-if="resolveReceiptSrc(item.receiptMediaUrl, item.receiptMediaId)"
              class="pt-2 border-t border-[var(--crowdos-border)] flex items-center justify-between gap-2.5"
            >
              <button
                type="button"
                class="inline-flex items-center gap-2 bg-transparent border-0 p-0 cursor-pointer text-left min-w-0"
                @click="
                  openReceiptModal({
                    imageUrl: resolveReceiptSrc(item.receiptMediaUrl, item.receiptMediaId),
                    title: item.taskTitle || item.taskId || t('打款回执凭证', 'Payment Receipt'),
                    amountCny: Number(item.amountCny || 0),
                    payoutBatchId: item.payoutBatchId,
                    gatewayTxId: item.gatewayTxId,
                    timestamp: item.timestamp,
                    note: item.note
                  })
                "
              >
                <img
                  :src="resolveReceiptSrc(item.receiptMediaUrl, item.receiptMediaId)"
                  :alt="t('付款回执凭证', 'Payment Receipt')"
                  class="w-10 h-10 rounded-xl object-cover border border-emerald-500/40 shrink-0"
                />
                <div class="min-w-0">
                  <div class="text-xs font-semibold text-emerald-700 dark:text-emerald-300 flex items-center gap-1">
                    <FileCheck2 class="w-3.5 h-3.5 shrink-0" :stroke-width="1.85" />
                    <span class="truncate">{{ t('已附打款回执凭证', 'Payment Receipt Attached') }}</span>
                  </div>
                  <div class="text-[10px] text-[var(--crowdos-text-muted)]">
                    {{ t('点击放大核对转账凭证', 'Tap to inspect transfer proof') }}
                  </div>
                </div>
              </button>

              <NButton
                size="tiny"
                secondary
                type="success"
                class="shrink-0"
                @click="
                  openReceiptModal({
                    imageUrl: resolveReceiptSrc(item.receiptMediaUrl, item.receiptMediaId),
                    title: item.taskTitle || item.taskId || t('打款回执凭证', 'Payment Receipt'),
                    amountCny: Number(item.amountCny || 0),
                    payoutBatchId: item.payoutBatchId,
                    gatewayTxId: item.gatewayTxId,
                    timestamp: item.timestamp,
                    note: item.note
                  })
                "
              >
                <template #icon>
                  <Eye class="w-3 h-3" :stroke-width="1.85" />
                </template>
                {{ t('查看打款回执', 'View Payment Receipt') }}
              </NButton>
            </div>
          </div>
        </div>
      </section>
    </template>

    <!-- Dedicated Payment Receipt Viewer Modal -->
    <NModal
      :show="Boolean(receiptModal)"
      preset="card"
      class="max-w-lg w-[94vw] rounded-2xl"
      @update:show="
        (v) => {
          if (!v) receiptModal = null
        }
      "
    >
      <template #header>
        <div class="flex items-center gap-2 min-w-0">
          <FileCheck2 class="w-4 h-4 text-emerald-500 shrink-0" :stroke-width="1.85" />
          <span class="text-sm font-semibold truncate">
            {{ t('打款回执凭证', 'Payment Receipt') }}
          </span>
        </div>
      </template>

      <div v-if="receiptModal" class="space-y-3">
        <div
          v-if="receiptModal.imageUrl"
          class="rounded-2xl overflow-hidden bg-slate-950/90 flex items-center justify-center max-h-[58vh]"
        >
          <img
            :src="receiptModal.imageUrl"
            :alt="t('打款回执大图', 'Payment Receipt Image')"
            class="max-h-[58vh] w-auto object-contain"
          />
        </div>

        <div
          class="rounded-2xl p-3 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-1.5 text-xs"
        >
          <div class="flex items-center justify-between gap-2">
            <span class="font-semibold text-[var(--crowdos-text)] truncate">
              {{ receiptModal.title }}
            </span>
            <span class="crowdos-mono font-bold text-emerald-600 dark:text-emerald-400 shrink-0">
              ¥{{ receiptModal.amountCny.toFixed(2) }}
            </span>
          </div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap gap-x-3 gap-y-0.5">
            <span v-if="receiptModal.payoutBatchId">
              {{ t('结算批次', 'Batch') }}: {{ receiptModal.payoutBatchId }}
            </span>
            <span v-if="receiptModal.gatewayTxId">
              {{ t('流水号', 'TX') }}: {{ receiptModal.gatewayTxId }}
            </span>
            <span v-if="receiptModal.timestamp">
              {{ formatDateTimeShort(receiptModal.timestamp) }}
            </span>
          </div>
          <div v-if="receiptModal.note" class="text-[11px] text-[var(--crowdos-text-muted)]">
            {{ receiptModal.note }}
          </div>
        </div>
      </div>
    </NModal>
  </div>
</template>
