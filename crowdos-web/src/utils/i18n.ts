import { computed, ref } from 'vue'
import { wgs84ToGcj02 } from '@/utils/geo'

export type LocaleCode = 'zh' | 'en'

const LOCALE_STORAGE_KEY = 'crowdos_locale'

function loadInitialLocale(): LocaleCode {
  if (typeof window === 'undefined') return 'zh'
  try {
    const saved = localStorage.getItem(LOCALE_STORAGE_KEY)
    if (saved === 'zh' || saved === 'en') {
      return saved
    }
  } catch {
    // Ignore storage read errors
  }
  return 'zh'
}

const currentLocale = ref<LocaleCode>(loadInitialLocale())

export function setLocale(next: LocaleCode): void {
  currentLocale.value = next
  if (typeof document !== 'undefined') {
    document.documentElement.lang = next === 'en' ? 'en' : 'zh-CN'
  }
  try {
    localStorage.setItem(LOCALE_STORAGE_KEY, next)
  } catch {
    // Ignore storage write errors
  }
}

export function toggleLocale(): void {
  setLocale(currentLocale.value === 'zh' ? 'en' : 'zh')
}

export function useI18n() {
  const isEn = computed(() => currentLocale.value === 'en')

  function t(zh: string, en: string): string {
    return currentLocale.value === 'en' ? en : zh
  }

  return {
    locale: currentLocale,
    isEn,
    t,
    setLocale,
    toggleLocale
  }
}

export interface SkillMeta {
  key: string
  zh: string
  en: string
  bilingual: string
}

export const SKILL_CATALOG: SkillMeta[] = [
  { key: 'photo', zh: '拍照', en: 'Photo', bilingual: '拍照 photo' },
  { key: 'noise', zh: '噪声', en: 'Noise', bilingual: '噪声 noise' },
  { key: 'air', zh: '空气', en: 'Air', bilingual: '空气 air' },
  { key: 'traffic', zh: '交通', en: 'Traffic', bilingual: '交通 traffic' },
  { key: 'temperature', zh: '温度', en: 'Temp', bilingual: '温度 temp' },
  { key: 'gps', zh: '定位', en: 'GPS', bilingual: '定位 gps' },
  { key: 'camera', zh: '摄像', en: 'Camera', bilingual: '摄像 camera' },
  { key: 'wifi', zh: 'Wi-Fi', en: 'Wi-Fi', bilingual: 'Wi-Fi' }
]

const SKILL_MAP = new Map<string, SkillMeta>(
  SKILL_CATALOG.map((item) => [item.key.toLowerCase(), item])
)

export const PRESET_SKILL_KEYS: string[] = SKILL_CATALOG.map((s) => s.key)

export function formatSkillLabel(skill: string, locale: LocaleCode = currentLocale.value): string {
  const raw = (skill || '').trim()
  if (!raw) return ''
  const meta = SKILL_MAP.get(raw.toLowerCase())
  if (!meta) return raw
  return locale === 'en' ? meta.en : meta.bilingual
}

export interface ExternalNavOption {
  id: 'amap' | 'baidu' | 'apple' | 'google'
  labelZh: string
  labelEn: string
  url: string
}

export function buildExternalNavOptions(lat: number, lng: number, name = '采集目标点'): ExternalNavOption[] {
  const safeName = encodeURIComponent(name.trim() || '采集目标点')
  const [gcjLat, gcjLng] = wgs84ToGcj02(lat, lng)
  const wgsLatStr = lat.toFixed(6)
  const wgsLngStr = lng.toFixed(6)
  const gcjLatStr = gcjLat.toFixed(6)
  const gcjLngStr = gcjLng.toFixed(6)

  return [
    {
      id: 'amap',
      labelZh: '高德地图导航',
      labelEn: 'Amap Navigation',
      url: `https://uri.amap.com/navigation?to=${gcjLngStr},${gcjLatStr},${safeName}&mode=walk&coordinate=gaode&callnative=1`
    },
    {
      id: 'baidu',
      labelZh: '百度地图导航',
      labelEn: 'Baidu Maps',
      url: `https://api.map.baidu.com/direction?destination=latlng:${wgsLatStr},${wgsLngStr}|name:${safeName}&mode=walking&coord_type=wgs84&output=html&src=CrowdOS`
    },
    {
      id: 'apple',
      labelZh: 'Apple 地图',
      labelEn: 'Apple Maps',
      url: `https://maps.apple.com/?daddr=${wgsLatStr},${wgsLngStr}&dirflg=w`
    },
    {
      id: 'google',
      labelZh: 'Google Maps',
      labelEn: 'Google Maps',
      url: `https://www.google.com/maps/dir/?api=1&destination=${wgsLatStr},${wgsLngStr}&travelmode=walking`
    }
  ]
}

// =============================================================================
// v1.8.3 M15 + M16 Bilingual Labels (Roles, Audit Actions, Payouts & Sandbox)
// =============================================================================

const ROLE_LABELS: Record<string, { zh: string; en: string }> = {
  ADMIN: { zh: '系统管理员', en: 'Administrator' },
  REVIEWER: { zh: '质检审核员', en: 'QC Reviewer' },
  MEMBER: { zh: '双边注册成员', en: 'Bilateral Member' },
  WORKER: { zh: '外业采集员', en: 'Field Worker' }
}

export function formatRoleLabel(role?: string | null, locale: LocaleCode = currentLocale.value): string {
  const key = String(role || '').trim().toUpperCase()
  const entry = ROLE_LABELS[key]
  if (!entry) return key || '—'
  return locale === 'en' ? entry.en : entry.zh
}

const AUDIT_ACTION_LABELS: Record<string, { zh: string; en: string }> = {
  TASK_CREATE: { zh: '发布任务', en: 'Task Created' },
  TASK_EDIT: { zh: '编辑任务', en: 'Task Edited' },
  TASK_UPDATE: { zh: '更新任务', en: 'Task Updated' },
  TASK_DELETE: { zh: '软删任务进回收站', en: 'Task Soft-Deleted' },
  TASK_RESTORE: { zh: '恢复回收站任务', en: 'Task Restored' },
  TASK_PURGE: { zh: '彻底清空任务', en: 'Task Purged' },
  TASK_CLOSE: { zh: '关闭任务', en: 'Task Closed' },
  PARTICIPANT_EVICT: { zh: '移除采集员', en: 'Worker Evicted' },
  AUTH_SETTINGS_UPDATE: { zh: '变更权限配置', en: 'RBAC Config Updated' },
  ROLE_CHANGE: { zh: '变更账号角色', en: 'Role Changed' },
  USER_CREATE: { zh: '新建账号', en: 'User Created' },
  PAYOUT_BATCH_CREATE: { zh: '冻结结算批次', en: 'Payout Batch Locked' },
  PAYOUT_BATCH_APPROVE: { zh: '审批结算批次', en: 'Payout Batch Approved' },
  PAYOUT_BATCH_EXECUTE: { zh: '执行网关打款', en: 'Payout Executed' },
  PAYOUT_BATCH_PAID: { zh: '结算批次已打款', en: 'Payout Batch Paid' },
  PAYOUT_BATCH_RECEIPT: { zh: '上传付款凭证', en: 'Receipt Attached' },
  WITHDRAWAL_CREATE: { zh: '发起提现申请', en: 'Withdrawal Requested' },
  WITHDRAWAL_REJECT: { zh: '驳回提现申请', en: 'Withdrawal Rejected' },
  SANDBOX_CREATE: { zh: '创建访客沙盒', en: 'Sandbox Created' }
}

export function formatAuditActionLabel(
  action?: string | null,
  locale: LocaleCode = currentLocale.value
): string {
  const key = String(action || '').trim().toUpperCase()
  const entry = AUDIT_ACTION_LABELS[key]
  if (!entry) return key || '—'
  return locale === 'en' ? entry.en : entry.zh
}

const PAYOUT_METHOD_LABELS: Record<string, { zh: string; en: string }> = {
  ALIPAY: { zh: '支付宝账号', en: 'Alipay Account' },
  WECHAT_QR: { zh: '微信收款码', en: 'WeChat QR' },
  BANK_CAMPUS: { zh: '高校银行卡 / 学号', en: 'Campus Bank / ID' },
  CUSTOM: { zh: '自定义收款方式', en: 'Custom Payout' }
}

export function formatPayoutMethodLabel(
  method?: string | null,
  locale: LocaleCode = currentLocale.value
): string {
  const key = String(method || '').trim().toUpperCase()
  const entry = PAYOUT_METHOD_LABELS[key]
  if (!entry) return key || (locale === 'en' ? 'Not set' : '未登记')
  return locale === 'en' ? entry.en : entry.zh
}

const WITHDRAWAL_STATUS_LABELS: Record<string, { zh: string; en: string }> = {
  PENDING: { zh: '待处理', en: 'Pending' },
  BATCHED: { zh: '已入批待发', en: 'Batched' },
  PAID: { zh: '已到账', en: 'Paid' },
  REJECTED: { zh: '已驳回', en: 'Rejected' }
}

export function formatWithdrawalStatusLabel(
  status?: string | null,
  locale: LocaleCode = currentLocale.value
): string {
  const key = String(status || '').trim().toUpperCase()
  const entry = WITHDRAWAL_STATUS_LABELS[key]
  if (!entry) return key || '—'
  return locale === 'en' ? entry.en : entry.zh
}

const PAYOUT_TEMPLATE_LABELS: Record<string, { zh: string; en: string }> = {
  STANDARD: { zh: '标准财务对账表 (STANDARD)', en: 'Standard Reconciliation CSV' },
  CAMPUS_HR: { zh: '高校劳务发放表 (CAMPUS_HR)', en: 'Campus HR Disbursement CSV' },
  ALIPAY_BATCH: { zh: '支付宝批量付款模板 (ALIPAY_BATCH)', en: 'Alipay Batch Transfer CSV' }
}

export function formatPayoutTemplateLabel(
  template?: string | null,
  locale: LocaleCode = currentLocale.value
): string {
  const key = String(template || '').trim().toUpperCase()
  const entry = PAYOUT_TEMPLATE_LABELS[key]
  if (!entry) return key || 'STANDARD'
  return locale === 'en' ? entry.en : entry.zh
}
