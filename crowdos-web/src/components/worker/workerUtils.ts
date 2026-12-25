import { withPasscodeQuery } from '@/api/client'
import type { OfflineSubmissionDraft } from '@/utils/offlineQueue'
import {
  SKILL_CATALOG,
  formatSkillLabel,
  useI18n,
  type LocaleCode
} from '@/utils/i18n'
import {
  NWPU_CAMPUSES,
  type CampusKey,
  type LiveParticipantView,
  type LiveTaskView,
  type MediaItemView,
  type NodeType,
  type ServerEventPayload,
  type TaskSubmission,
  type WorkerTier
} from '@/types/crowdos'

const { locale: activeLocale } = useI18n()

function resolveLocale(override?: LocaleCode): LocaleCode {
  return override ?? activeLocale.value
}

export interface ExternalNavTarget {
  title: string
  lat: number
  lng: number
  distanceText?: string | null
}

export type WorkerOfflineSubmissionDraft = OfflineSubmissionDraft & {
  sensorReadings?: Record<string, unknown> | null
}

export const WORKER_ID_STORAGE_KEY = 'crowdos_worker_id'
export const WORKER_PROFILE_CACHE_KEY = 'crowdos_worker_profile_cache'
export const WORKER_PASSCODE_LOCAL_KEY = 'crowdos_worker_passcode'

export const GPS_THROTTLE_MS = 3000
export const PHOTO_MAX_DIMENSION = 800
export const PHOTO_TARGET_BYTES = 220 * 1024
export const PHOTO_CEILING_BYTES = 480 * 1024

export type SkillIconKey =
  | 'camera'
  | 'video'
  | 'gps'
  | 'noise'
  | 'air'
  | 'traffic'
  | 'temperature'
  | 'wifi'

export interface SkillCatalogItem {
  key: string
  label: string
  en: string
  bilingual: string
  iconKey: SkillIconKey
}

const SKILL_KEY_TO_ICON: Record<string, SkillIconKey> = {
  photo: 'camera',
  camera: 'video',
  gps: 'gps',
  noise: 'noise',
  air: 'air',
  traffic: 'traffic',
  temperature: 'temperature',
  wifi: 'wifi'
}

export const WORKER_SKILL_CATALOG: SkillCatalogItem[] = SKILL_CATALOG.map((meta) => ({
  key: meta.key,
  label: meta.zh,
  en: meta.en,
  bilingual: meta.bilingual,
  iconKey: SKILL_KEY_TO_ICON[meta.key.toLowerCase()] ?? 'camera'
}))

export const CATEGORY_QUICK_LABELS = ['正常', '安静', '拥堵', '嘈杂', '晴朗', '异常'] as const

export interface CachedWorkerDraft {
  id?: string
  name: string
  nodeType: NodeType
  bidCost: number
  skills: string[]
  x: number
  y: number
}

export interface CompressedPhoto {
  fileName: string
  contentType: string
  dataUrl: string
  dataBase64: string
  width: number
  height: number
  sizeBytes: number
  quality: number
}

export interface MediaPreviewPayload {
  id?: string
  url?: string
  dataUrl?: string
  caption?: string
  taskId?: string | null
  sizeBytes?: number | null
  width?: number | null
  height?: number | null
  createdAt?: number | null
}

export interface GpsAnchor {
  lat: number
  lng: number
  x: number
  y: number
}

export type NaiveTagType = 'default' | 'error' | 'primary' | 'info' | 'success' | 'warning'

export interface BadgeMeta {
  label: string
  type: NaiveTagType
}

export function getSkillDisplay(key: string, locale?: LocaleCode): string {
  return formatSkillLabel(key, resolveLocale(locale))
}

export function getSkillShortDisplay(key: string, locale?: LocaleCode): string {
  return formatSkillLabel(key, resolveLocale(locale))
}

/**
 * Builds a clean, XSS-safe Premise / Meituan-style reward pill pin for Leaflet divIcon markers.
 */
export function buildTaskMapPinHtml(
  rewardPool: number | null | undefined,
  opts: {
    bgColor: string
    ringColor: string
    selected: boolean
    badgeDotColor?: string
  }
): string {
  const safeReward = Number.isFinite(Number(rewardPool)) ? Math.round(Number(rewardPool)) : 0
  const scale = opts.selected ? 'transform:scale(1.16);' : ''
  const shadow = opts.selected
    ? `box-shadow:0 0 0 5px ${opts.ringColor},0 8px 20px rgba(15,23,42,0.32);`
    : 'box-shadow:0 4px 12px rgba(15,23,42,0.24);'
  const border = opts.selected ? 'border:2.5px solid #ffffff;' : 'border:2px solid #ffffff;'
  const dot = opts.badgeDotColor
    ? `<span style="width:6px;height:6px;border-radius:999px;background:${opts.badgeDotColor};display:inline-block;margin-right:4px;flex-shrink:0;"></span>`
    : ''
  return `
    <div style="display:inline-flex;flex-direction:column;align-items:center;${scale}transition:transform 180ms cubic-bezier(0.22,1,0.36,1);">
      <div style="display:inline-flex;align-items:center;justify-content:center;padding:4px 9px;border-radius:999px;background:${opts.bgColor};color:#ffffff;font-weight:700;font-size:12px;line-height:1.1;white-space:nowrap;font-family:'JetBrains Mono',ui-monospace,monospace;${border}${shadow}">
        ${dot}¥${safeReward}
      </div>
      <div style="width:0;height:0;border-left:5px solid transparent;border-right:5px solid transparent;border-top:6px solid ${opts.bgColor};margin-top:-1px;filter:drop-shadow(0 2px 2px rgba(15,23,42,0.22));"></div>
    </div>
  `
}

export function normalizeNodeType(raw?: string | null): NodeType {
  const s = String(raw || 'HUMAN').trim().toUpperCase()
  if (s === 'UAV' || s === 'DRONE') return 'UAV'
  if (s === 'VEHICLE' || s === 'CAR' || s === 'UGV') return 'VEHICLE'
  return 'HUMAN'
}

export function loadCachedWorkerDraft(): CachedWorkerDraft | null {
  try {
    const raw = localStorage.getItem(WORKER_PROFILE_CACHE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw) as Partial<CachedWorkerDraft>
    if (!parsed || typeof parsed !== 'object') return null
    return {
      id: typeof parsed.id === 'string' ? parsed.id : undefined,
      name: typeof parsed.name === 'string' ? parsed.name : '',
      nodeType: normalizeNodeType(parsed.nodeType),
      bidCost:
        typeof parsed.bidCost === 'number' && Number.isFinite(parsed.bidCost) ? parsed.bidCost : 12,
      skills: Array.isArray(parsed.skills)
        ? parsed.skills.filter((s): s is string => typeof s === 'string')
        : ['photo', 'gps', 'noise', 'air'],
      x: typeof parsed.x === 'number' && Number.isFinite(parsed.x) ? parsed.x : 48,
      y: typeof parsed.y === 'number' && Number.isFinite(parsed.y) ? parsed.y : 50
    }
  } catch {
    return null
  }
}

export function saveCachedWorkerDraft(draft: CachedWorkerDraft): void {
  try {
    localStorage.setItem(WORKER_PROFILE_CACHE_KEY, JSON.stringify(draft))
  } catch {
    // Ignore storage quota errors
  }
}

export function loadLocalPasscode(): string {
  try {
    return (localStorage.getItem(WORKER_PASSCODE_LOCAL_KEY) || '').trim()
  } catch {
    return ''
  }
}

export function saveLocalPasscode(code: string): void {
  try {
    const trimmed = code.trim()
    if (trimmed) {
      localStorage.setItem(WORKER_PASSCODE_LOCAL_KEY, trimmed)
    } else {
      localStorage.removeItem(WORKER_PASSCODE_LOCAL_KEY)
    }
  } catch {
    // Ignore storage quota errors
  }
}

export function computeCanvasDistance(ax: number, ay: number, bx: number, by: number): number {
  return Math.hypot(ax - bx, ay - by)
}

export function campusUnitsToApproxMeters(units: number, campus: CampusKey = 'changan'): number {
  const cfg = NWPU_CAMPUSES[campus]
  const campusHeightMeters = (cfg.latMax - cfg.latMin) * 111320
  return (units / 100) * campusHeightMeters
}

export function formatDistanceLabel(units: number, campus: CampusKey = 'changan'): string {
  if (!Number.isFinite(units)) return '—'
  const meters = Math.round(campusUnitsToApproxMeters(units, campus))
  if (meters >= 1000) {
    return `${(meters / 1000).toFixed(2)} km`
  }
  return `${meters} m`
}

export function gpsToCampusCoords(
  lat: number,
  lng: number,
  fallbackPos: { x: number; y: number },
  anchorRef: { current: GpsAnchor | null }
): { x: number; y: number } {
  let wx: number
  let wy: number
  if (lat >= 34.01 && lat <= 34.06 && lng >= 108.73 && lng <= 108.8) {
    wx = ((lng - 108.756) / (108.774 - 108.756)) * 100
    wy = ((lat - 34.025) / (34.039 - 34.025)) * 100
  } else if (lat >= 34.22 && lat <= 34.27 && lng >= 108.88 && lng <= 108.94) {
    wx = ((lng - 108.906) / (108.918 - 108.906)) * 100
    wy = ((lat - 34.238) / (34.248 - 34.238)) * 100
  } else {
    if (!anchorRef.current) {
      anchorRef.current = {
        lat,
        lng,
        x: Math.max(15, Math.min(85, fallbackPos.x || 50)),
        y: Math.max(15, Math.min(85, fallbackPos.y || 50))
      }
    }
    wx = anchorRef.current.x + (lng - anchorRef.current.lng) * 8000
    wy = anchorRef.current.y + (lat - anchorRef.current.lat) * 9500
  }
  return {
    x: Number(Math.max(0, Math.min(100, wx)).toFixed(2)),
    y: Number(Math.max(0, Math.min(100, wy)).toFixed(2))
  }
}

export function campusCoordsToGps(
  x: number,
  y: number,
  campus: CampusKey = 'changan'
): { lat: number; lng: number } {
  const cfg = NWPU_CAMPUSES[campus]
  const cx = Math.max(0, Math.min(100, x))
  const cy = Math.max(0, Math.min(100, y))
  return {
    lat: Number((cfg.latMin + (cy / 100) * (cfg.latMax - cfg.latMin)).toFixed(6)),
    lng: Number((cfg.lngMin + (cx / 100) * (cfg.lngMax - cfg.lngMin)).toFixed(6))
  }
}

export function getVerificationModeBadge(mode?: string | null, locale?: LocaleCode): BadgeMeta {
  const isEn = resolveLocale(locale) === 'en'
  const m = String(mode || 'TRO_CONSENSUS').toUpperCase()
  if (m === 'MANUAL_REVIEW') {
    return { label: isEn ? 'Manual Review' : '人工审核', type: 'primary' }
  }
  if (m === 'AUTO_RULE') {
    return { label: isEn ? 'Auto Rule' : '规则自动', type: 'success' }
  }
  return { label: isEn ? 'Consensus' : '群体真值', type: 'info' }
}

export function getMyLatestSubmissionForTask(
  task: LiveTaskView,
  workerId: string,
  recentSubmissions: TaskSubmission[]
): TaskSubmission | null {
  const merged: TaskSubmission[] = []
  if (Array.isArray(task.submissions)) {
    for (const s of task.submissions) {
      if (s && s.participantId === workerId) {
        merged.push(s)
      }
    }
  }
  for (const s of recentSubmissions) {
    if (s && s.taskId === task.id && s.participantId === workerId) {
      const exists = merged.some(
        (m) =>
          (m.submissionId && s.submissionId && m.submissionId === s.submissionId) ||
          (m.timestamp === s.timestamp && m.mediaId === s.mediaId)
      )
      if (!exists) {
        merged.push(s)
      }
    }
  }
  if (merged.length === 0) return null
  merged.sort((a, b) => (b.timestamp || 0) - (a.timestamp || 0))
  return merged[0]
}

export function getMyAssignmentResponse(task: LiveTaskView, workerId: string): string {
  const resp = task.assignmentResponses?.[workerId]
  return resp ? String(resp).toUpperCase() : ''
}

export function getWorkerTaskStatusBadge(
  task: LiveTaskView,
  workerId: string,
  latestSub: TaskSubmission | null,
  locale?: LocaleCode
): BadgeMeta {
  const isEn = resolveLocale(locale) === 'en'
  const status = String(task.status || '').toUpperCase()
  if (status === 'CLOSED') {
    return { label: isEn ? 'Closed' : '已关闭', type: 'default' }
  }
  if (task.settled || status === 'COMPLETED') {
    return { label: isEn ? 'Settled' : '已结单', type: 'success' }
  }
  const resp = getMyAssignmentResponse(task, workerId)
  if (resp === 'ASSIGNED') {
    return { label: isEn ? 'Pending Accept' : '待确认', type: 'warning' }
  }
  const reviewStatus = latestSub?.reviewStatus ? String(latestSub.reviewStatus).toUpperCase() : ''
  const appealStatus = latestSub?.appealStatus ? String(latestSub.appealStatus).toUpperCase() : ''
  if (reviewStatus === 'REJECTED') {
    if (appealStatus === 'PENDING') {
      return { label: isEn ? 'Appealing' : '申诉中', type: 'warning' }
    }
    return { label: isEn ? 'Rejected' : '已驳回', type: 'error' }
  }
  if (reviewStatus === 'PENDING_SECOND_REVIEW') {
    return { label: isEn ? '2nd Review' : '待二审', type: 'info' }
  }
  if (reviewStatus === 'PENDING_REVIEW') {
    return { label: isEn ? 'In Review' : '待审核', type: 'info' }
  }
  if (reviewStatus === 'APPROVED' || reviewStatus === 'AUTO_ACCEPTED') {
    if (appealStatus === 'UPHELD') {
      return { label: isEn ? 'Appeal Upheld' : '申诉通过', type: 'success' }
    }
    return { label: isEn ? 'Approved' : '已通过', type: 'success' }
  }
  return { label: isEn ? 'Accepted' : '已接单', type: 'primary' }
}

export function safeMediaUrl(rawUrl?: string | null, fallbackId?: string | null): string {
  let u = rawUrl ? String(rawUrl) : ''
  if (!u && fallbackId) {
    u = `/api/v1/media/${encodeURIComponent(String(fallbackId))}`
  }
  if (!u) return ''
  if (u.startsWith('data:image/')) return u
  if (u.startsWith('/api/v1/media/')) return withPasscodeQuery(u)
  return withPasscodeQuery(u)
}

export function formatPhotoSize(photo: {
  sizeBytes?: number | null
  width?: number | null
  height?: number | null
}): string {
  const kb = Math.max(1, Math.round((photo.sizeBytes || 0) / 1024))
  const dim = photo.width && photo.height ? ` · ${photo.width}×${photo.height}` : ''
  return `${kb} KB${dim}`
}

export function formatTimeShort(ts?: number | null): string {
  if (!ts) return '--:--:--'
  const dt = new Date(ts)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(dt.getHours())}:${p(dt.getMinutes())}:${p(dt.getSeconds())}`
}

export function formatDateTimeShort(ts?: number | null): string {
  if (!ts) return '—'
  const dt = new Date(ts)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(dt.getMonth() + 1)}-${p(dt.getDate())} ${p(dt.getHours())}:${p(dt.getMinutes())}:${p(dt.getSeconds())}`
}

export function normalizeHeadingDeg(deg: number): number {
  if (!Number.isFinite(deg)) return 0
  return ((Math.round(deg) % 360) + 360) % 360
}

export function formatCompassBearing(deg: number): string {
  const d = normalizeHeadingDeg(deg)
  if (d === 0) return '正北 0°'
  if (d < 90) return `北偏东 ${d}°`
  if (d === 90) return '正东 90°'
  if (d < 180) return `南偏东 ${180 - d}°`
  if (d === 180) return '正南 180°'
  if (d < 270) return `南偏西 ${d - 180}°`
  if (d === 270) return '正西 270°'
  return `北偏西 ${360 - d}°`
}

export function getTaskGroupTypeBadge(groupType?: string | null, locale?: LocaleCode): BadgeMeta | null {
  const isEn = resolveLocale(locale) === 'en'
  const g = String(groupType || '').trim().toUpperCase()
  if (g === 'POLYGON_AREA') return { label: isEn ? 'Area Grid' : '区域拆单', type: 'info' }
  if (g === 'POLYLINE_ROUTE') return { label: isEn ? 'Route Split' : '沿线巡检', type: 'primary' }
  if (g === 'SCHEDULED') return { label: isEn ? 'Scheduled' : '周期巡检', type: 'warning' }
  return null
}

function formatDurationCompact(ms: number, isEn = false): string {
  const totalSec = Math.max(0, Math.floor(ms / 1000))
  const hours = Math.floor(totalSec / 3600)
  const mins = Math.floor((totalSec % 3600) / 60)
  const secs = totalSec % 60
  if (isEn) {
    if (hours >= 24) {
      const days = Math.floor(hours / 24)
      const remH = hours % 24
      return remH > 0 ? `${days}d ${remH}h` : `${days}d`
    }
    if (hours > 0) return `${hours}h ${mins}m`
    if (mins > 0) return `${mins}m${secs > 0 && mins < 5 ? ` ${secs}s` : ''}`
    return `${secs}s`
  }
  if (hours >= 24) {
    const days = Math.floor(hours / 24)
    const remH = hours % 24
    return remH > 0 ? `${days}天${remH}时` : `${days}天`
  }
  if (hours > 0) return `${hours}时${mins}分`
  if (mins > 0) return `${mins}分${secs > 0 && mins < 5 ? `${secs}秒` : ''}`
  return `${secs}秒`
}

export function formatSlaCountdown(
  expiresAt: number | null | undefined,
  nowMs: number,
  isFinished = false,
  locale?: LocaleCode
): BadgeMeta | null {
  if (expiresAt == null || !Number.isFinite(expiresAt) || expiresAt <= 0) return null
  const isEn = resolveLocale(locale) === 'en'
  if (isFinished) {
    return { label: `SLA ${formatTimeShort(expiresAt)}`, type: 'default' }
  }
  const diffMs = expiresAt - nowMs
  if (diffMs <= 0) {
    return {
      label: isEn
        ? `SLA Overdue ${formatDurationCompact(-diffMs, true)}`
        : `SLA 超时 ${formatDurationCompact(-diffMs, false)}`,
      type: 'error'
    }
  }
  if (diffMs <= 10 * 60_000) {
    return {
      label: isEn
        ? `SLA ${formatDurationCompact(diffMs, true)} left`
        : `SLA 剩 ${formatDurationCompact(diffMs, false)}`,
      type: 'warning'
    }
  }
  return {
    label: isEn
      ? `SLA ${formatDurationCompact(diffMs, true)} left`
      : `SLA 剩 ${formatDurationCompact(diffMs, false)}`,
    type: 'info'
  }
}

function estimateBase64Bytes(base64Str: string): number {
  if (!base64Str) return 0
  let padding = 0
  if (base64Str.endsWith('==')) padding = 2
  else if (base64Str.endsWith('=')) padding = 1
  return Math.max(0, Math.floor((base64Str.length * 3) / 4) - padding)
}

function loadImageElementFromFile(file: File): Promise<HTMLImageElement> {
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
        reject(new Error('无法解析所选图片文件'))
      }
      img.src = objUrl
      return
    }
    const reader = new FileReader()
    reader.onload = () => {
      img.onload = () => resolve(img)
      img.onerror = () => reject(new Error('无法解析所选图片文件'))
      img.src = String(reader.result)
    }
    reader.onerror = () => reject(new Error('读取图片文件失败'))
    reader.readAsDataURL(file)
  })
}

export interface WatermarkOptions {
  enabled?: boolean
  taskId?: string | null
  workerName?: string | null
  lat?: number | null
  lng?: number | null
}

function renderCanvasJpeg(
  img: HTMLImageElement,
  width: number,
  height: number,
  quality: number,
  watermark?: WatermarkOptions
): Omit<CompressedPhoto, 'fileName' | 'contentType'> {
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const ctx = canvas.getContext('2d')
  if (!ctx) {
    throw new Error('浏览器不支持 Canvas 2D 图片压缩')
  }
  ctx.fillStyle = '#ffffff'
  ctx.fillRect(0, 0, width, height)
  ctx.drawImage(img, 0, 0, width, height)

  if (watermark?.enabled) {
    const dt = new Date()
    const pad = (n: number) => String(n).padStart(2, '0')
    const tsText = `${dt.getFullYear()}-${pad(dt.getMonth() + 1)}-${pad(dt.getDate())} ${pad(dt.getHours())}:${pad(dt.getMinutes())}:${pad(dt.getSeconds())}`
    const gpsText =
      typeof watermark.lat === 'number' && typeof watermark.lng === 'number'
        ? `WGS84 ${watermark.lat.toFixed(5)}, ${watermark.lng.toFixed(5)}`
        : 'GPS Pending'
    const line1 = `CrowdOS Field · ${tsText}`
    const line2 = `${gpsText}${watermark.workerName ? ` · ${watermark.workerName}` : ''}${watermark.taskId ? ` · ${watermark.taskId}` : ''}`
    const fontSize = Math.max(11, Math.min(18, Math.round(width / 36)))
    const barHeight = Math.round(fontSize * 3.1)
    ctx.fillStyle = 'rgba(15, 23, 42, 0.68)'
    ctx.fillRect(0, height - barHeight, width, barHeight)
    ctx.fillStyle = '#f8fafc'
    ctx.font = `600 ${fontSize}px system-ui, -apple-system, sans-serif`
    ctx.fillText(line1, 10, height - barHeight + fontSize + 4, width - 20)
    ctx.fillStyle = '#38bdf8'
    ctx.font = `500 ${Math.max(10, fontSize - 2)}px monospace`
    ctx.fillText(line2, 10, height - Math.round(fontSize * 0.65), width - 20)
  }

  const dataUrl = canvas.toDataURL('image/jpeg', quality)
  const prefix = 'data:image/jpeg;base64,'
  const dataBase64 = dataUrl.startsWith(prefix)
    ? dataUrl.slice(prefix.length)
    : dataUrl.replace(/^data:[^;]+;base64,/, '')
  const sizeBytes = estimateBase64Bytes(dataBase64)
  return { dataUrl, dataBase64, sizeBytes, width, height, quality }
}

export async function compressImageFile(
  file: File,
  watermark?: WatermarkOptions
): Promise<CompressedPhoto> {
  if (!file) throw new Error('未选择图片')
  if (file.type && !file.type.startsWith('image/')) {
    throw new Error('请选择图片格式文件（JPG/PNG/WebP）')
  }
  const img = await loadImageElementFromFile(file)
  const origW = img.naturalWidth || img.width || 1
  const origH = img.naturalHeight || img.height || 1
  const maxSide = Math.max(origW, origH)
  const scale = maxSide > PHOTO_MAX_DIMENSION ? PHOTO_MAX_DIMENSION / maxSide : 1
  let w = Math.max(1, Math.round(origW * scale))
  let h = Math.max(1, Math.round(origH * scale))

  const qualityLadder = [0.72, 0.55, 0.42]
  let result = renderCanvasJpeg(img, w, h, qualityLadder[0], watermark)
  for (let i = 1; i < qualityLadder.length && result.sizeBytes > PHOTO_TARGET_BYTES; i++) {
    result = renderCanvasJpeg(img, w, h, qualityLadder[i], watermark)
  }

  let safetyTries = 0
  while (result.sizeBytes > PHOTO_CEILING_BYTES && safetyTries < 4) {
    safetyTries++
    w = Math.max(160, Math.round(w * 0.78))
    h = Math.max(160, Math.round(h * 0.78))
    const q = safetyTries >= 3 ? 0.34 : 0.42
    result = renderCanvasJpeg(img, w, h, q, watermark)
  }

  if (result.sizeBytes > PHOTO_CEILING_BYTES) {
    throw new Error('图片压缩后仍超过 480 KB 安全上限，请重新拍摄或选择较小图片')
  }

  const rawName = (file.name || 'field-photo.jpg').replace(/\.[^.]+$/, '')
  const cleanBase = rawName.replace(/[^a-zA-Z0-9_\-\u4e00-\u9fa5]/g, '_').slice(0, 48) || 'field-photo'
  return {
    fileName: `${cleanBase}.jpg`,
    contentType: 'image/jpeg',
    ...result
  }
}

export async function sampleAmbientNoiseDb(
  onMeter?: (pct: number) => void
): Promise<{ db: number; simulated: boolean }> {
  const simulateDb = () => {
    const simulated = Math.round((48 + Math.random() * 24) * 10) / 10
    if (onMeter) {
      onMeter(Math.min(100, Math.max(15, ((simulated - 30) / 65) * 100)))
    }
    return { db: simulated, simulated: true }
  }

  if (
    typeof navigator === 'undefined' ||
    !navigator.mediaDevices ||
    !navigator.mediaDevices.getUserMedia
  ) {
    return simulateDb()
  }
  const win = window as Window & { webkitAudioContext?: typeof AudioContext }
  const AudioCtx = window.AudioContext || win.webkitAudioContext
  if (!AudioCtx) {
    return simulateDb()
  }

  let stream: MediaStream | null = null
  let audioCtx: AudioContext | null = null
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: true, video: false })
    audioCtx = new AudioCtx()
    const source = audioCtx.createMediaStreamSource(stream)
    const analyser = audioCtx.createAnalyser()
    analyser.fftSize = 1024
    source.connect(analyser)

    const buf = new Float32Array(analyser.fftSize)
    const samples: number[] = []

    await new Promise<void>((resolve) => {
      const start = Date.now()
      const timer = window.setInterval(() => {
        analyser.getFloatTimeDomainData(buf)
        let sumSq = 0
        for (let i = 0; i < buf.length; i++) {
          sumSq += buf[i] * buf[i]
        }
        const rms = Math.sqrt(sumSq / buf.length)
        const rawDb = 20 * Math.log10(Math.max(rms, 1e-5)) + 94
        const clamped = Math.max(30, Math.min(98, rawDb))
        samples.push(clamped)
        if (onMeter) {
          onMeter(Math.min(100, Math.max(8, ((clamped - 30) / 68) * 100)))
        }
        if (Date.now() - start >= 1100) {
          window.clearInterval(timer)
          resolve()
        }
      }, 90)
    })

    const avg = samples.length ? samples.reduce((a, b) => a + b, 0) / samples.length : 55.0
    return { db: Math.round(avg * 10) / 10, simulated: false }
  } catch {
    return simulateDb()
  } finally {
    if (stream) {
      stream.getTracks().forEach((t) => {
        try {
          t.stop()
        } catch {
          // Ignore track stop errors
        }
      })
    }
    if (audioCtx && typeof audioCtx.close === 'function') {
      try {
        await audioCtx.close()
      } catch {
        // Ignore close errors
      }
    }
  }
}

export function extractEventField(data: Record<string, unknown> | undefined, key: string): unknown {
  if (!data || typeof data !== 'object') return undefined
  if (data[key] !== undefined && data[key] !== null) {
    return data[key]
  }
  const nestedReview = data.review
  if (nestedReview && typeof nestedReview === 'object') {
    const val = (nestedReview as Record<string, unknown>)[key]
    if (val !== undefined && val !== null) return val
  }
  const nestedPayload = data.payload
  if (nestedPayload && typeof nestedPayload === 'object') {
    const val = (nestedPayload as Record<string, unknown>)[key]
    if (val !== undefined && val !== null) return val
  }
  return undefined
}

export function isEventRelevantToWorker(
  ev: ServerEventPayload,
  workerId: string | null,
  workerName: string | null,
  myTaskIds: Set<string>
): boolean {
  if (!workerId) return false
  const data = ev.data || {}
  const pidRaw = extractEventField(data, 'participantId')
  const pid = typeof pidRaw === 'string' ? pidRaw : ''
  if (pid && pid === workerId) return true

  const claimedByRaw = extractEventField(data, 'claimedByParticipantId')
  if (typeof claimedByRaw === 'string' && claimedByRaw === workerId) return true

  const pids = extractEventField(data, 'participantIds')
  if (Array.isArray(pids) && pids.includes(workerId)) return true

  const prevAssignees = extractEventField(data, 'previousAssignees')
  if (Array.isArray(prevAssignees) && prevAssignees.includes(workerId)) return true

  const newAssignees = extractEventField(data, 'newAssignees')
  if (Array.isArray(newAssignees) && newAssignees.includes(workerId)) return true

  const rewardAllocs = extractEventField(data, 'rewardAllocations')
  if (
    rewardAllocs &&
    typeof rewardAllocs === 'object' &&
    workerId in (rewardAllocs as Record<string, unknown>)
  ) {
    return true
  }

  const edges = extractEventField(data, 'edges')
  if (Array.isArray(edges)) {
    for (const edge of edges) {
      if (
        edge &&
        typeof edge === 'object' &&
        (edge as Record<string, unknown>).participantId === workerId
      ) {
        return true
      }
    }
  }

  const taskIdRaw = extractEventField(data, 'taskId')
  const taskId = typeof taskIdRaw === 'string' ? taskIdRaw : ''
  const relevantTaskTypes = new Set([
    'SUBMISSION_REVIEWED',
    'TASK_SETTLED',
    'REWARDS_SETTLED',
    'TASK_CLOSED',
    'TASK_MANUALLY_ASSIGNED',
    'TASK_MANUAL_ASSIGNED',
    'TASK_CLAIMED',
    'ASSIGNMENT_ACCEPTED',
    'ASSIGNMENT_DECLINED',
    'TASKS_DISPATCHED',
    'DISPATCH_COMPLETED',
    'BUNDLE_CLAIMED',
    'TASK_INTERRUPTED',
    'TASK_REASSIGNED',
    'DATA_REUSED',
    'WORKER_TIER_CHANGED',
    'GOLD_STANDARD_EVALUATED',
    'SUBMISSION_ANNOTATED',
    'SUBMISSION_APPEALED',
    'APPEAL_RESOLVED'
  ])
  if (taskId && myTaskIds.has(taskId) && relevantTaskTypes.has(ev.type)) {
    return true
  }

  if (ev.type === 'CAMPAIGN_ARCHIVED') return true

  if (ev.summary) {
    if (ev.summary.includes(workerId)) return true
    if (workerName && workerName.length >= 2 && ev.summary.includes(workerName)) return true
  }
  return false
}

export function findMediaForSubmission(
  sub: TaskSubmission,
  workerMedia: MediaItemView[]
): MediaItemView | null {
  if (!sub || workerMedia.length === 0) return null
  if (sub.mediaId) {
    const exact = workerMedia.find((m) => m.id === sub.mediaId)
    if (exact) return exact
  }
  const candidates = workerMedia.filter((m) => m.taskId === sub.taskId)
  if (candidates.length === 0) return null
  let best: MediaItemView | null = null
  let bestDelta = Infinity
  for (const m of candidates) {
    const delta = Math.abs((m.createdAt || 0) - (sub.timestamp || 0))
    if (delta < bestDelta) {
      bestDelta = delta
      best = m
    }
  }
  if (best && (bestDelta <= 60000 || (sub.numericValue == null && !sub.categoryValue))) {
    return best
  }
  return null
}

export function getWorkerDisplayCredibility(
  participant: LiveParticipantView | null,
  persistentCredibility?: number | null
): number {
  if (
    participant &&
    typeof participant.credibility === 'number' &&
    Number.isFinite(participant.credibility)
  ) {
    return Math.round(Math.max(0, Math.min(100, participant.credibility)))
  }
  if (typeof persistentCredibility === 'number' && Number.isFinite(persistentCredibility)) {
    return Math.round(Math.max(0, Math.min(100, persistentCredibility)))
  }
  return 60
}

export function normalizeWorkerTier(tier?: WorkerTier | string | null): WorkerTier {
  const norm = String(tier || 'TRAINEE').trim().toUpperCase()
  if (norm === 'EXPERT') return 'EXPERT'
  if (norm === 'VERIFIED') return 'VERIFIED'
  return 'TRAINEE'
}

export function workerTierRank(tier?: WorkerTier | string | null): number {
  const norm = normalizeWorkerTier(tier)
  if (norm === 'EXPERT') return 2
  if (norm === 'VERIFIED') return 1
  return 0
}

export function meetsWorkerTier(
  workerTier?: WorkerTier | string | null,
  minTier?: WorkerTier | string | null
): boolean {
  return workerTierRank(workerTier) >= workerTierRank(minTier)
}

export function getWorkerTierBadge(tier?: WorkerTier | string | null, locale?: LocaleCode): BadgeMeta {
  const isEn = resolveLocale(locale) === 'en'
  const norm = normalizeWorkerTier(tier)
  if (norm === 'EXPERT') {
    return { label: isEn ? 'Expert' : '专家', type: 'warning' }
  }
  if (norm === 'VERIFIED') {
    return { label: isEn ? 'Verified' : '认证', type: 'success' }
  }
  return { label: isEn ? 'Trainee' : '新手', type: 'default' }
}

export function getMinWorkerTierBadge(
  tier?: WorkerTier | string | null,
  locale?: LocaleCode
): BadgeMeta | null {
  const isEn = resolveLocale(locale) === 'en'
  const norm = normalizeWorkerTier(tier)
  if (norm === 'EXPERT') {
    return { label: isEn ? 'Expert Only' : '仅限专家', type: 'warning' }
  }
  if (norm === 'VERIFIED') {
    return { label: isEn ? 'Verified+' : '认证以上', type: 'info' }
  }
  return null
}

export function getTierProgressMeta(
  tier?: WorkerTier | string | null,
  credibility = 60,
  locale?: LocaleCode
): { pct: number; hint: string } {
  const isEn = resolveLocale(locale) === 'en'
  const norm = normalizeWorkerTier(tier)
  const clamped = Math.max(0, Math.min(100, Math.round(credibility)))
  if (norm === 'EXPERT') {
    return {
      pct: 100,
      hint: isEn ? 'All expert tasks unlocked' : '已解锁全部高阶专家任务'
    }
  }
  if (norm === 'VERIFIED') {
    return {
      pct: Math.max(66, Math.min(96, Math.round(60 + (clamped / 100) * 35))),
      hint: isEn ? 'Keep high accuracy to reach Expert' : '保持高准确度可晋升专家等级'
    }
  }
  return {
    pct: Math.max(24, Math.min(62, Math.round(20 + (clamped / 100) * 40))),
    hint: isEn ? 'Pass QC checks to reach Verified' : '通过质检与高分提交可晋升认证等级'
  }
}
