<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { NAlert, NButton, NInput, NModal, NTag, useMessage } from 'naive-ui'
import {
  Bell,
  Camera,
  ClipboardCheck,
  CloudUpload,
  Compass,
  KeyRound,
  Monitor,
  Moon,
  Radio,
  Sun,
  Trash2,
  Unlock,
  User,
  Wallet,
  WifiOff
} from 'lucide-vue-next'
import {
  ApiError,
  capturePasscodeFromUrl,
  crowdosApi,
  getStoredPasscode,
  setStoredPasscode
} from '@/api/client'
import { useAppStore } from '@/stores/app'
import {
  NWPU_LANDMARKS,
  type LiveParticipantView,
  type LiveTaskView,
  type MediaItemView,
  type NodeType,
  type ServerEventPayload,
  type SubmissionAckResponse,
  type TaskBundleRecord,
  type TaskSubmission,
  type TrajectoryPoint,
  type WorkerPayoutProfileView,
  type WorkerProfileResponse,
  type WorkerWalletView
} from '@/types/crowdos'
import {
  listOfflineSubmissions,
  removeOfflineSubmission,
  updateOfflineSubmission
} from '@/utils/offlineQueue'
import { useI18n } from '@/utils/i18n'
import WorkerOnboarding from '@/components/worker/WorkerOnboarding.vue'
import AuthModal from '@/components/auth/AuthModal.vue'
import MyTasksTab from '@/components/worker/MyTasksTab.vue'
import OpenHallTab from '@/components/worker/OpenHallTab.vue'
import WorkerWalletPanel from '@/components/worker/WorkerWalletPanel.vue'
import WorkerInboxTab from '@/components/worker/WorkerInboxTab.vue'
import TaskSubmitSheet from '@/components/worker/TaskSubmitSheet.vue'
import {
  GPS_THROTTLE_MS,
  WORKER_ID_STORAGE_KEY,
  campusCoordsToGps,
  extractEventField,
  formatPhotoSize,
  formatTimeShort,
  getMyAssignmentResponse,
  getMyLatestSubmissionForTask,
  getWorkerTierBadge,
  gpsToCampusCoords,
  isEventRelevantToWorker,
  loadCachedWorkerDraft,
  loadLocalPasscode,
  safeMediaUrl,
  saveCachedWorkerDraft,
  saveLocalPasscode,
  type CachedWorkerDraft,
  type GpsAnchor,
  type MediaPreviewPayload,
  type WorkerOfflineSubmissionDraft
} from '@/components/worker/workerUtils'

type WorkerTabKey = 'my-tasks' | 'open-hall' | 'wallet' | 'inbox'

const store = useAppStore()
const router = useRouter()
const message = useMessage()
const { locale, isEn, t, toggleLocale } = useI18n()

// Auth / Passcode Unlock State
const passcodeInput = ref('')
const passcodeError = ref('')
const unlocking = ref(false)
const workerAuthModalOpen = ref(false)

// Worker Identity & Core Data
const workerId = ref<string | null>(null)
const profile = ref<LiveParticipantView | null>(null)
const cachedDraft = ref<CachedWorkerDraft | null>(loadCachedWorkerDraft())
const rejoinBannerText = ref('')
const assignedTasks = ref<LiveTaskView[]>([])
const openTasks = ref<LiveTaskView[]>([])
const bundles = ref<TaskBundleRecord[]>([])
const recentSubmissions = ref<TaskSubmission[]>([])
const workerMedia = ref<MediaItemView[]>([])
const workerWallet = ref<WorkerWalletView | null>(null)
const workerPayoutProfile = ref<WorkerPayoutProfileView | null>(null)
const loadingWallet = ref(false)

// Trajectory & GPS State
const trajectoryPoints = ref<TrajectoryPoint[]>([])
const trajectoryTotalPoints = ref(0)
const gpsTracking = ref(false)
const gpsStatusText = ref('')
const currentLatLng = ref<{ lat: number; lng: number } | null>(null)
const gpsAnchorRef: { current: GpsAnchor | null } = { current: null }
let gpsWatchId: number | null = null
let lastGpsSendAt = 0
let gpsPostInFlight = false
const simWalkTargetIdx = ref(0)

// Busy Flags & Navigation
const submittingProfile = ref(false)
const walking = ref(false)
const recharging = ref(false)
const loadingTasks = ref(false)
const loadingOpenHall = ref(false)
const activeTab = ref<WorkerTabKey>('my-tasks')
const highlightedTaskId = ref<string | null>(null)
const unreadInboxCount = ref(0)
const seenEventIds = new Set<string>()
const inlineNotice = ref<{ type: 'success' | 'error' | 'info' | 'warning'; text: string } | null>(
  null
)

// Submission Sheet & Photo Lightbox State
const submitSheetVisible = ref(false)
const submitSheetTask = ref<LiveTaskView | null>(null)
const submitSheetRejectedReason = ref<string | null>(null)
const lightboxMedia = ref<MediaPreviewPayload | null>(null)
const isOnline = ref<boolean>(typeof navigator === 'undefined' ? true : navigator.onLine !== false)
const offlineDrafts = ref<WorkerOfflineSubmissionDraft[]>([])
const syncingOffline = ref(false)

async function refreshOfflineDrafts(): Promise<void> {
  offlineDrafts.value = (await listOfflineSubmissions()) as WorkerOfflineSubmissionDraft[]
}

async function flushOfflineQueue(silent = false): Promise<void> {
  if (syncingOffline.value || !isOnline.value) return
  const drafts = (await listOfflineSubmissions()) as WorkerOfflineSubmissionDraft[]
  offlineDrafts.value = drafts
  if (drafts.length === 0) return

  syncingOffline.value = true
  let synced = 0
  try {
    for (const draft of drafts) {
      try {
        const uploadedIds: string[] = []
        for (const p of draft.photos) {
          const saved = await crowdosApi.uploadMedia({
            participantId: draft.participantId,
            taskId: draft.taskId,
            fileName: p.fileName,
            contentType: p.contentType,
            dataBase64: p.dataBase64,
            width: p.width,
            height: p.height,
            caption: p.caption || `${draft.participantName} 离线续传`,
            clientTakenAt: p.fileLastModified ?? draft.clientTakenAt ?? null,
            clientGpsLat: draft.latitude ?? null,
            clientGpsLng: draft.longitude ?? null
          })
          uploadedIds.push(saved.id)
        }
        const sensorPayload =
          draft.sensorReadings && Object.keys(draft.sensorReadings).length > 0
            ? draft.sensorReadings
            : null
        await crowdosApi.submitTaskData(draft.taskId, {
          participantId: draft.participantId,
          numericValue: draft.numericValue ?? null,
          categoryValue: draft.categoryValue ?? null,
          payload: draft.payload ?? null,
          mediaId: uploadedIds[0] ?? null,
          mediaIds: uploadedIds.length > 0 ? uploadedIds : null,
          formAnswers: draft.formAnswers ?? null,
          sensorReadings: sensorPayload,
          submittedX: draft.x ?? null,
          submittedY: draft.y ?? null,
          submittedLat: draft.latitude ?? null,
          submittedLng: draft.longitude ?? null,
          clientTakenAt: draft.clientTakenAt ?? null
        })
        await removeOfflineSubmission(draft.id)
        synced += 1
      } catch (err) {
        await updateOfflineSubmission({
          ...draft,
          retryCount: draft.retryCount + 1,
          lastError: err instanceof Error ? err.message : '同步失败'
        })
      }
    }
    await refreshOfflineDrafts()
    if (synced > 0) {
      message.success(`已自动同步 ${synced} 份离线采集草稿`)
      await refreshAllWorkerData(true)
    } else if (!silent) {
      message.warning('离线草稿暂未能同步，请稍后重试')
    }
  } finally {
    syncingOffline.value = false
  }
}

async function handleDeleteOfflineDraft(id: string): Promise<void> {
  await removeOfflineSubmission(id)
  await refreshOfflineDrafts()
}

const handleBrowserOnline = (): void => {
  isOnline.value = true
  message.info('网络已恢复，正在检查离线草稿队列...')
  void flushOfflineQueue(true)
}

const handleBrowserOffline = (): void => {
  isOnline.value = false
  message.warning('网络已断开：可继续拍照填表，提交将自动暂存本机离线草稿箱')
}

const onboardingRef = ref<InstanceType<typeof WorkerOnboarding> | null>(null)

const needsPasscodeScreen = computed(
  () => Boolean(store.authStatus.enabled && !store.authStatus.authenticated)
)

const sseBadgeMeta = computed(() => {
  if (store.sseState === 'connected') {
    return { label: t('实时在线', 'Live'), dotClass: 'bg-emerald-500 sse-pulse' }
  }
  if (store.sseState === 'connecting') {
    return { label: t('连接中', 'Connecting'), dotClass: 'bg-amber-400 sse-pulse' }
  }
  return { label: t('重连中', 'Reconnecting'), dotClass: 'bg-rose-500' }
})

const persistentProfile = computed<WorkerProfileResponse | null>(() => {
  if (!workerId.value && !profile.value) return null
  return (
    store.workerProfiles.find(
      (wp) =>
        (workerId.value && wp.participantId === workerId.value) ||
        (profile.value?.name && wp.displayName === profile.value.name)
    ) ?? null
  )
})

const headerTierBadge = computed(() =>
  profile.value
    ? getWorkerTierBadge(profile.value.workerTier ?? persistentProfile.value?.workerTier, locale.value)
    : null
)

const avatarInitial = computed<string>(() => {
  const name = profile.value?.name?.trim()
  if (!name) return ''
  return name.charAt(0).toUpperCase()
})

const myTaskIds = computed<Set<string>>(() => {
  const set = new Set<string>()
  for (const t of assignedTasks.value) set.add(t.id)
  for (const s of recentSubmissions.value) set.add(s.taskId)
  return set
})

// Merge server assignments with live snapshot tasks assigned to this worker
const mergedAssignedTasks = computed<LiveTaskView[]>(() => {
  const map = new Map<string, LiveTaskView>()
  for (const t of assignedTasks.value) {
    map.set(t.id, t)
  }
  if (workerId.value) {
    for (const t of store.tasks) {
      if (t.assignedParticipantIds?.includes(workerId.value)) {
        map.set(t.id, t)
      }
    }
  }
  return Array.from(map.values()).sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0))
})

const myActionBadgeCount = computed<number>(() => {
  if (!workerId.value) return 0
  let count = 0
  for (const task of mergedAssignedTasks.value) {
    const status = String(task.status || '').toUpperCase()
    if (task.settled || status === 'COMPLETED' || status === 'CLOSED') continue
    const resp = getMyAssignmentResponse(task, workerId.value)
    const latest = getMyLatestSubmissionForTask(task, workerId.value, recentSubmissions.value)
    const rev = latest?.reviewStatus ? String(latest.reviewStatus).toUpperCase() : ''
    if (resp === 'ASSIGNED' || rev === 'REJECTED' || !latest) {
      count += 1
    }
  }
  return count
})

const localApprovedCount = computed<number>(() => {
  if (!workerId.value) return 0
  const ids = new Set<string>()
  let count = 0
  for (const t of mergedAssignedTasks.value) {
    for (const s of t.submissions ?? []) {
      if (s.participantId !== workerId.value) continue
      const key = s.submissionId || `${t.id}-${s.timestamp}`
      if (ids.has(key)) continue
      ids.add(key)
      const rs = String(s.reviewStatus || '').toUpperCase()
      if (rs === 'APPROVED' || rs === 'AUTO_ACCEPTED') count += 1
    }
  }
  for (const s of recentSubmissions.value) {
    const key = s.submissionId || `${s.taskId}-${s.timestamp}`
    if (ids.has(key)) continue
    ids.add(key)
    const rs = String(s.reviewStatus || '').toUpperCase()
    if (rs === 'APPROVED' || rs === 'AUTO_ACCEPTED') count += 1
  }
  return count
})

const localRejectedCount = computed<number>(() => {
  if (!workerId.value) return 0
  const ids = new Set<string>()
  let count = 0
  for (const t of mergedAssignedTasks.value) {
    for (const s of t.submissions ?? []) {
      if (s.participantId !== workerId.value) continue
      const key = s.submissionId || `${t.id}-${s.timestamp}`
      if (ids.has(key)) continue
      ids.add(key)
      if (String(s.reviewStatus || '').toUpperCase() === 'REJECTED') count += 1
    }
  }
  for (const s of recentSubmissions.value) {
    const key = s.submissionId || `${s.taskId}-${s.timestamp}`
    if (ids.has(key)) continue
    ids.add(key)
    if (String(s.reviewStatus || '').toUpperCase() === 'REJECTED') count += 1
  }
  return count
})

const relevantEvents = computed<ServerEventPayload[]>(() =>
  store.recentEvents.filter((ev) =>
    isEventRelevantToWorker(ev, workerId.value, profile.value?.name ?? null, myTaskIds.value)
  )
)

/* ================= Auth & Passcode Sync ================= */
async function initPasscodeTransport(): Promise<boolean> {
  const fromUrlOrSession = capturePasscodeFromUrl()
  if (fromUrlOrSession) {
    saveLocalPasscode(fromUrlOrSession)
  } else {
    const fromLocal = loadLocalPasscode()
    if (fromLocal) {
      setStoredPasscode(fromLocal)
    }
  }

  const ok = await store.checkAuth()
  if (!ok) {
    if (getStoredPasscode()) {
      passcodeError.value = '缓存或链接中的外场口令已失效，请重新输入'
    }
    return false
  }
  return true
}

async function handlePasscodeUnlock(): Promise<void> {
  const code = passcodeInput.value.trim()
  if (!code) {
    passcodeError.value = '请输入现场管理员提供的外场访问口令'
    return
  }
  unlocking.value = true
  passcodeError.value = ''
  try {
    const ok = await store.unlockWithPasscode(code)
    if (!ok) {
      saveLocalPasscode('')
      passcodeError.value = '口令验证未通过，请向现场管理员确认后重试'
    } else {
      saveLocalPasscode(code)
      passcodeInput.value = ''
      message.success('外场口令验证通过，已解锁采集端')
      await initializeWorkerSession()
    }
  } finally {
    unlocking.value = false
  }
}

/* ================= Graceful Admin Eviction Handling ================= */
function handleAdminEviction(): void {
  if (!workerId.value && !profile.value) return
  stopGpsTracking(true)
  workerId.value = null
  profile.value = null
  assignedTasks.value = []
  recentSubmissions.value = []
  workerMedia.value = []
  workerWallet.value = null
  workerPayoutProfile.value = null
  trajectoryPoints.value = []
  trajectoryTotalPoints.value = 0
  currentLatLng.value = null
  gpsAnchorRef.current = null
  submitSheetVisible.value = false
  submitSheetTask.value = null
  submitSheetRejectedReason.value = null
  highlightedTaskId.value = null
  activeTab.value = 'my-tasks'
  rejoinBannerText.value = ''
  if (cachedDraft.value) {
    cachedDraft.value = { ...cachedDraft.value, id: undefined }
    saveCachedWorkerDraft(cachedDraft.value)
  }
  try {
    localStorage.removeItem(WORKER_ID_STORAGE_KEY)
  } catch {
    // Ignore storage removal errors
  }
  const evictionText = t(
    '你的采集终端已被管理员移出当前场次，如需继续采集请重新加入',
    'Your mobile terminal was removed from this campaign by an administrator. Please rejoin to continue.'
  )
  inlineNotice.value = { type: 'warning', text: evictionText }
  message.warning(evictionText, { duration: 6000 })
}

/* ================= Worker Data Refresh ================= */
async function refreshMyTasks(silent = true): Promise<void> {
  if (!workerId.value) return
  loadingTasks.value = true
  try {
    const res = await crowdosApi.getWorkerAssignments(workerId.value)
    profile.value = res.participant
    assignedTasks.value = res.assignedTasks ?? []
    recentSubmissions.value = res.recentSubmissions ?? []
    rejoinBannerText.value = ''
    if (res.participant) {
      const nextDraft: CachedWorkerDraft = {
        id: res.participant.id,
        name: res.participant.name,
        nodeType: res.participant.nodeType,
        bidCost: res.participant.bidCost,
        skills: [...(res.participant.skills ?? [])],
        x: res.participant.x,
        y: res.participant.y
      }
      cachedDraft.value = nextDraft
      saveCachedWorkerDraft(nextDraft)
    }
  } catch (err) {
    if (err instanceof ApiError && err.status === 404) {
      handleAdminEviction()
    } else if (!silent) {
      message.error(err instanceof Error ? err.message : t('拉取我的任务失败', 'Failed to load tasks'))
    }
  } finally {
    loadingTasks.value = false
  }
}

async function refreshOpenHall(silent = true): Promise<void> {
  loadingOpenHall.value = true
  try {
    openTasks.value = (await crowdosApi.listOpenTasks(workerId.value ?? undefined)) ?? []
  } catch (err) {
    if (!silent) {
      message.error(err instanceof Error ? err.message : '刷新公开大厅失败')
    }
  } finally {
    loadingOpenHall.value = false
  }
}

async function handleRefreshOpenHall(): Promise<void> {
  await Promise.all([refreshOpenHall(false), refreshBundles(true)])
}

async function refreshBundles(silent = true): Promise<void> {
  try {
    bundles.value = (await crowdosApi.listBundles()) ?? []
  } catch (err) {
    if (!silent) {
      message.error(err instanceof Error ? err.message : '拉取顺路任务包失败')
    }
  }
}

async function refreshWorkerMedia(): Promise<void> {
  if (!workerId.value) {
    workerMedia.value = []
    return
  }
  try {
    workerMedia.value = (await crowdosApi.listMedia({ participantId: workerId.value, limit: 50 })) ?? []
  } catch {
    // Non-fatal
  }
}

async function refreshTrajectory(): Promise<void> {
  if (!workerId.value) {
    trajectoryPoints.value = []
    trajectoryTotalPoints.value = 0
    return
  }
  try {
    const res = await crowdosApi.getParticipantTrajectory(workerId.value, 200)
    trajectoryPoints.value = res.points ?? []
    trajectoryTotalPoints.value = res.pointCount ?? trajectoryPoints.value.length
  } catch {
    // Non-fatal
  }
}

async function refreshWallet(silent = true): Promise<void> {
  if (!workerId.value || !profile.value) {
    workerWallet.value = null
    workerPayoutProfile.value = null
    return
  }
  loadingWallet.value = true
  try {
    const walletRes = await crowdosApi.getWorkerWallet(workerId.value)
    workerWallet.value = walletRes
    if (walletRes.payoutProfile) {
      workerPayoutProfile.value = walletRes.payoutProfile
    } else {
      try {
        workerPayoutProfile.value = await crowdosApi.getPayoutProfile(workerId.value)
      } catch {
        workerPayoutProfile.value = null
      }
    }
  } catch (err) {
    if (!silent) {
      message.error(
        err instanceof Error ? err.message : t('拉取钱包余额失败', 'Failed to refresh wallet')
      )
    }
  } finally {
    loadingWallet.value = false
  }
}

async function refreshAllWorkerData(silent = true): Promise<void> {
  if (needsPasscodeScreen.value) return
  await Promise.all([
    refreshMyTasks(silent),
    refreshOpenHall(silent),
    refreshBundles(silent),
    refreshWorkerMedia(),
    refreshTrajectory(),
    store.refreshWorkerProfiles()
  ])
  if (workerId.value && profile.value) {
    await refreshWallet(silent)
  } else {
    workerWallet.value = null
    workerPayoutProfile.value = null
  }
}

async function initializeWorkerSession(): Promise<void> {
  const boundPid = store.currentUser?.boundParticipantId?.trim()
  if (boundPid) {
    workerId.value = boundPid
    try {
      localStorage.setItem(WORKER_ID_STORAGE_KEY, boundPid)
    } catch {
      // Ignore storage access errors
    }
  } else {
    try {
      const savedId = localStorage.getItem(WORKER_ID_STORAGE_KEY)
      if (savedId && savedId.trim()) {
        workerId.value = savedId.trim()
      }
    } catch {
      // Ignore storage access errors
    }
  }

  for (const ev of store.recentEvents) {
    seenEventIds.add(ev.eventId)
  }

  await refreshAllWorkerData(true)
}

/* ================= Registration, Profile, Status & Recharge ================= */
async function handleSaveProfile(payload: {
  name: string
  nodeType: NodeType
  bidCost: number
  skills: string[]
  x: number
  y: number
}): Promise<void> {
  if (!payload.name) {
    message.warning('请先输入你的参与者昵称（例如：pxl）')
    return
  }
  submittingProfile.value = true
  try {
    if (workerId.value && profile.value) {
      const updated = await crowdosApi.updateParticipant(workerId.value, {
        name: payload.name,
        nodeType: payload.nodeType,
        bidCost: payload.bidCost,
        skills: payload.skills,
        x: payload.x,
        y: payload.y
      })
      profile.value = updated
      const nextDraft: CachedWorkerDraft = { id: updated.id, ...payload }
      cachedDraft.value = nextDraft
      saveCachedWorkerDraft(nextDraft)
      message.success('个人档案与校园坐标已更新')
    } else {
      const rejoinId =
        rejoinBannerText.value &&
        cachedDraft.value?.id &&
        cachedDraft.value.name === payload.name
          ? cachedDraft.value.id
          : undefined
      const created = await crowdosApi.registerParticipant({
        id: rejoinId,
        name: payload.name,
        kind: 'HUMAN',
        nodeType: payload.nodeType,
        bidCost: payload.bidCost,
        skills: payload.skills,
        x: payload.x,
        y: payload.y
      })
      workerId.value = created.id
      profile.value = created
      rejoinBannerText.value = ''
      inlineNotice.value = null
      gpsAnchorRef.current = null
      const nextDraft: CachedWorkerDraft = { id: created.id, ...payload }
      cachedDraft.value = nextDraft
      saveCachedWorkerDraft(nextDraft)
      try {
        localStorage.setItem(WORKER_ID_STORAGE_KEY, created.id)
      } catch {
        // Ignore storage errors
      }
      message.success(`上线成功：欢迎 ${created.name}（初始信誉 ${created.credibility} 分）`)
    }
    await Promise.all([refreshAllWorkerData(true), store.refreshSnapshot()])
  } catch (err) {
    if (err instanceof ApiError && err.status === 404) {
      handleAdminEviction()
      return
    }
    message.error(err instanceof Error ? err.message : '保存身份失败')
  } finally {
    submittingProfile.value = false
  }
}

async function handleToggleStatus(status: 'AVAILABLE' | 'BUSY'): Promise<void> {
  if (!workerId.value) return
  try {
    profile.value = await crowdosApi.updateParticipant(workerId.value, { status })
    await store.refreshSnapshot()
    message.info(status === 'AVAILABLE' ? '已切换为接单中' : '已暂停接单')
  } catch (err) {
    if (err instanceof ApiError && err.status === 404) {
      handleAdminEviction()
      return
    }
    message.error(err instanceof Error ? err.message : '切换状态失败')
  }
}

async function handleRecharge(): Promise<void> {
  if (!workerId.value) return
  recharging.value = true
  try {
    profile.value = await crowdosApi.rechargeParticipant(workerId.value, 100)
    message.success(`电量已充满 (${Math.round(profile.value.batteryLevel)}%)`)
  } catch (err) {
    if (err instanceof ApiError && err.status === 404) {
      handleAdminEviction()
      return
    }
    message.error(err instanceof Error ? err.message : '充电失败')
  } finally {
    recharging.value = false
  }
}

function handleSwitchAccount(): void {
  stopGpsTracking(true)
  workerId.value = null
  profile.value = null
  assignedTasks.value = []
  recentSubmissions.value = []
  workerMedia.value = []
  workerWallet.value = null
  workerPayoutProfile.value = null
  trajectoryPoints.value = []
  trajectoryTotalPoints.value = 0
  currentLatLng.value = null
  gpsAnchorRef.current = null
  rejoinBannerText.value = ''
  if (cachedDraft.value) {
    cachedDraft.value = { ...cachedDraft.value, id: undefined }
    saveCachedWorkerDraft(cachedDraft.value)
  }
  try {
    localStorage.removeItem(WORKER_ID_STORAGE_KEY)
  } catch {
    // Ignore
  }
  message.info('已切换身份，可注册新采集员上线')
}

/* ================= Real GPS, Continuous Watch & Simulated Walk ================= */
async function postTrajectoryPoint(req: {
  x: number
  y: number
  lat?: number
  lng?: number
  accuracy?: number
  speed?: number
  source: 'GPS' | 'SIMULATED'
}): Promise<number | null> {
  if (!workerId.value) return null
  try {
    const res = await crowdosApi.recordTrajectory(workerId.value, {
      ...req,
      updateLocation: true
    })
    if (res.point) {
      trajectoryPoints.value = [...trajectoryPoints.value, res.point].slice(-200)
      trajectoryTotalPoints.value = res.totalPoints ?? trajectoryPoints.value.length
    }
    if (res.participant) {
      profile.value = res.participant
      onboardingRef.value?.syncExternalCoords(res.participant.x, res.participant.y)
    }
    await store.refreshTrajectories()
    return res.totalPoints
  } catch (err) {
    if (err instanceof ApiError && err.status === 404) {
      handleAdminEviction()
      return null
    }
    throw err
  }
}

function handleLocateGps(): void {
  const applyLandmarkFallback = (reason: string) => {
    const lm = NWPU_LANDMARKS[Math.floor(Math.random() * NWPU_LANDMARKS.length)]
    const nx = Number(Math.max(4, Math.min(96, lm.x + (Math.random() - 0.5) * 5)).toFixed(2))
    const ny = Number(Math.max(4, Math.min(96, lm.y + (Math.random() - 0.5) * 5)).toFixed(2))
    onboardingRef.value?.syncExternalCoords(nx, ny)
    const gps = campusCoordsToGps(nx, ny, store.campus)
    currentLatLng.value = gps
    if (workerId.value && profile.value) {
      void postTrajectoryPoint({ x: nx, y: ny, lat: gps.lat, lng: gps.lng, source: 'SIMULATED' })
    }
    message.warning(`${reason}，已就近定位至西工大${lm.name} (${nx.toFixed(1)}, ${ny.toFixed(1)})`)
  }

  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    applyLandmarkFallback('当前浏览器不支持地理定位')
    return
  }

  gpsStatusText.value = '正在获取真实 GPS 坐标...'
  navigator.geolocation.getCurrentPosition(
    async (pos) => {
      const lat = pos.coords.latitude
      const lng = pos.coords.longitude
      currentLatLng.value = { lat, lng }
      const fallbackPos = {
        x: profile.value?.x ?? cachedDraft.value?.x ?? 50,
        y: profile.value?.y ?? cachedDraft.value?.y ?? 50
      }
      const mapped = gpsToCampusCoords(lat, lng, fallbackPos, gpsAnchorRef)
      onboardingRef.value?.syncExternalCoords(mapped.x, mapped.y)
      gpsStatusText.value = `已获取 GPS (${lat.toFixed(5)}, ${lng.toFixed(5)}) -> 校园坐标 (${mapped.x.toFixed(1)}, ${mapped.y.toFixed(1)})`

      if (workerId.value && profile.value) {
        try {
          await postTrajectoryPoint({
            x: mapped.x,
            y: mapped.y,
            lat,
            lng,
            accuracy: Number.isFinite(pos.coords.accuracy)
              ? Number(pos.coords.accuracy.toFixed(1))
              : undefined,
            speed:
              pos.coords.speed != null && Number.isFinite(pos.coords.speed) && pos.coords.speed >= 0
                ? Number(pos.coords.speed.toFixed(2))
                : undefined,
            source: 'GPS'
          })
          message.success(`真实 GPS 定位已同步 (${mapped.x.toFixed(1)}, ${mapped.y.toFixed(1)})`)
          return
        } catch {
          // Fall through to local confirmation
        }
      }
      message.success(`已定位至校园坐标 (${mapped.x.toFixed(1)}, ${mapped.y.toFixed(1)})`)
    },
    () => {
      gpsStatusText.value = ''
      applyLandmarkFallback('GPS 定位未授权或需 HTTPS 安全环境')
    },
    { enableHighAccuracy: true, timeout: 6000, maximumAge: 30000 }
  )
}

function stopGpsTracking(silent = false): void {
  if (gpsWatchId !== null && typeof navigator !== 'undefined' && navigator.geolocation) {
    try {
      navigator.geolocation.clearWatch(gpsWatchId)
    } catch {
      // Ignore
    }
  }
  gpsWatchId = null
  const wasTracking = gpsTracking.value
  gpsTracking.value = false
  gpsPostInFlight = false
  gpsStatusText.value = ''
  if (wasTracking && !silent) {
    message.info('已停止连续 GPS 轨迹上报')
  }
}

function handleToggleGpsWatch(): void {
  if (gpsTracking.value) {
    stopGpsTracking(false)
    return
  }
  if (!workerId.value) {
    message.warning('请先确认上线，再开启连续 GPS 上报')
    return
  }
  if (typeof navigator === 'undefined' || !navigator.geolocation) {
    message.warning('当前浏览器不支持连续 GPS，可使用「校园漫步」上报轨迹')
    return
  }
  stopGpsTracking(true)
  gpsTracking.value = true
  lastGpsSendAt = 0
  gpsStatusText.value = '连续 GPS 追踪已开启（每 3 秒节流自动上报）...'
  message.success('已开启连续 GPS 轨迹追踪')

  gpsWatchId = navigator.geolocation.watchPosition(
    async (pos) => {
      if (!gpsTracking.value || !workerId.value) return
      const now = Date.now()
      if (gpsPostInFlight || (lastGpsSendAt && now - lastGpsSendAt < GPS_THROTTLE_MS)) return

      const lat = pos.coords.latitude
      const lng = pos.coords.longitude
      currentLatLng.value = { lat, lng }
      const fallbackPos = { x: profile.value?.x ?? 50, y: profile.value?.y ?? 50 }
      const mapped = gpsToCampusCoords(lat, lng, fallbackPos, gpsAnchorRef)

      gpsPostInFlight = true
      lastGpsSendAt = now
      try {
        const total = await postTrajectoryPoint({
          x: mapped.x,
          y: mapped.y,
          lat,
          lng,
          accuracy: Number.isFinite(pos.coords.accuracy)
            ? Number(pos.coords.accuracy.toFixed(1))
            : undefined,
          speed:
            pos.coords.speed != null && Number.isFinite(pos.coords.speed) && pos.coords.speed >= 0
              ? Number(pos.coords.speed.toFixed(2))
              : undefined,
          source: 'GPS'
        })
        if (total === null) return
        gpsStatusText.value = `实时追踪中 · (${mapped.x.toFixed(1)}, ${mapped.y.toFixed(1)}) · 已录 ${total} 点`
      } catch (err) {
        gpsStatusText.value = `轨迹上报异常：${err instanceof Error ? err.message : '网络错误'}`
      } finally {
        gpsPostInFlight = false
      }
    },
    (err) => {
      if (!gpsTracking.value) return
      if (err.code === 1) {
        stopGpsTracking(true)
        message.warning('GPS 权限被拒绝或非 HTTPS 环境，请使用「校园漫步」记录轨迹')
      } else {
        gpsStatusText.value = '卫星信号弱，可移至室外或使用「校园漫步」'
      }
    },
    { enableHighAccuracy: true, maximumAge: 3000, timeout: 10000 }
  )
}

async function handleSimulateWalk(): Promise<void> {
  if (!workerId.value || !profile.value) {
    message.warning('请先确认上线，再进行模拟校园漫步')
    return
  }
  walking.value = true
  try {
    const target = NWPU_LANDMARKS[simWalkTargetIdx.value % NWPU_LANDMARKS.length]
    const curX = profile.value.x
    const curY = profile.value.y
    let dx = target.x - curX
    let dy = target.y - curY
    let dist = Math.hypot(dx, dy)
    if (dist < 6) {
      simWalkTargetIdx.value = (simWalkTargetIdx.value + 1) % NWPU_LANDMARKS.length
      const nextLm = NWPU_LANDMARKS[simWalkTargetIdx.value]
      dx = nextLm.x - curX
      dy = nextLm.y - curY
      dist = Math.max(0.01, Math.hypot(dx, dy))
    }
    const step = Math.min(dist, 4.5 + Math.random() * 2.5)
    const nx = Number(
      Math.max(4, Math.min(96, curX + (dx / dist) * step + (Math.random() - 0.5) * 1.2)).toFixed(2)
    )
    const ny = Number(
      Math.max(4, Math.min(96, curY + (dy / dist) * step + (Math.random() - 0.5) * 1.2)).toFixed(2)
    )
    const gps = campusCoordsToGps(nx, ny, store.campus)
    currentLatLng.value = gps

    const total = await postTrajectoryPoint({
      x: nx,
      y: ny,
      lat: gps.lat,
      lng: gps.lng,
      accuracy: Number((4.5 + Math.random() * 3.5).toFixed(1)),
      speed: Number((1.2 + Math.random() * 0.6).toFixed(2)),
      source: 'SIMULATED'
    })
    if (total === null) return
    const aimName = NWPU_LANDMARKS[simWalkTargetIdx.value % NWPU_LANDMARKS.length].name
    gpsStatusText.value = `模拟漫步朝向${aimName} (${nx.toFixed(1)}, ${ny.toFixed(1)}) · 累计 ${total} 点`
    message.success(`已记录漫步轨迹点 #${total}（朝向${aimName}）`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '模拟漫步上报失败')
  } finally {
    walking.value = false
  }
}

/* ================= Task Submission, Claim & Navigation ================= */
function openSubmitSheet(payload: { task: LiveTaskView; rejectedReason: string | null }): void {
  submitSheetTask.value = payload.task
  submitSheetRejectedReason.value = payload.rejectedReason
  submitSheetVisible.value = true
}

async function handleSubmitted(payload: {
  task: LiveTaskView
  ack: SubmissionAckResponse
  uploadedMedia: MediaItemView | null
}): Promise<void> {
  const { task, ack, uploadedMedia } = payload
  if (uploadedMedia) {
    workerMedia.value = [
      uploadedMedia,
      ...workerMedia.value.filter((m) => m.id !== uploadedMedia.id)
    ]
  }
  const isManual = String(task.verificationMode || '').toUpperCase() === 'MANUAL_REVIEW'
  if (isManual) {
    message.success(`「${task.title}」已提交，进入待人工审核状态`)
  } else if (ack.autoEvaluated) {
    message.success(`「${task.title}」提交成功并已完成自动结算`)
  } else {
    message.success(`「${task.title}」提交成功（当前第 ${ack.taskSubmissionCount} 份）`)
  }
  await Promise.all([refreshAllWorkerData(true), store.refreshSnapshot()])
}

async function handleTaskClaimed(claimed: LiveTaskView): Promise<void> {
  highlightedTaskId.value = claimed.id
  activeTab.value = 'my-tasks'
  await Promise.all([
    refreshMyTasks(true),
    refreshOpenHall(true),
    refreshBundles(true),
    store.refreshSnapshot()
  ])
  window.setTimeout(() => {
    if (highlightedTaskId.value === claimed.id) {
      highlightedTaskId.value = null
    }
  }, 4500)
}

async function handleBundleClaimed(bundle: TaskBundleRecord): Promise<void> {
  const firstStopId = bundle.orderedStops?.[0]?.taskId ?? bundle.taskIds?.[0] ?? null
  highlightedTaskId.value = firstStopId
  activeTab.value = 'my-tasks'
  await Promise.all([
    refreshMyTasks(true),
    refreshOpenHall(true),
    refreshBundles(true),
    store.refreshSnapshot()
  ])
  if (firstStopId) {
    window.setTimeout(() => {
      if (highlightedTaskId.value === firstStopId) {
        highlightedTaskId.value = null
      }
    }, 4500)
  }
}

function handleJumpToTask(taskId: string): void {
  activeTab.value = 'my-tasks'
  highlightedTaskId.value = taskId
  window.setTimeout(() => {
    if (highlightedTaskId.value === taskId) {
      highlightedTaskId.value = null
    }
  }, 4000)
}

function switchTab(next: WorkerTabKey): void {
  activeTab.value = next
  if (next === 'inbox') {
    unreadInboxCount.value = 0
  } else if (next === 'open-hall') {
    void Promise.all([refreshOpenHall(true), refreshBundles(true)])
  } else if (next === 'wallet' && workerId.value && profile.value) {
    void refreshWallet(true)
  } else if (next === 'my-tasks' && workerId.value) {
    void Promise.all([refreshMyTasks(true), refreshBundles(true)])
  }
}

function scrollToOnboarding(): void {
  activeTab.value = 'my-tasks'
  if (typeof window !== 'undefined') {
    window.scrollTo({ top: 0, behavior: 'smooth' })
  }
}

/* ================= Real-Time SSE Event Toast & Sync ================= */
watch(
  () => store.recentEvents,
  (events) => {
    if (!events.length) return
    let shouldRefresh = false
    for (const ev of events.slice(0, 10)) {
      if (!ev.eventId || seenEventIds.has(ev.eventId)) continue
      seenEventIds.add(ev.eventId)

      if (ev.type === 'PARTICIPANT_DELETED') {
        const deletedIdRaw =
          extractEventField(ev.data, 'participantId') ?? extractEventField(ev.data, 'id')
        const deletedId = typeof deletedIdRaw === 'string' ? deletedIdRaw.trim() : ''
        if (workerId.value && deletedId && deletedId === workerId.value) {
          handleAdminEviction()
          shouldRefresh = false
        }
        continue
      }

      if (
        ev.type === 'TASK_CREATED' ||
        ev.type === 'TASK_DELETED' ||
        ev.type === 'TASK_RESTORED' ||
        ev.type === 'TASK_PURGED' ||
        ev.type === 'TASK_CLOSED' ||
        ev.type === 'TASK_GROUP_CREATED' ||
        ev.type === 'SCHEDULE_TRIGGERED'
      ) {
        void refreshOpenHall(true)
      }
      if (
        ev.type === 'PAYOUT_BATCH_PAID' ||
        ev.type === 'PAYOUT_BATCH_RECEIPT_ATTACHED' ||
        ev.type === 'PAYOUT_BATCH_CREATED' ||
        ev.type === 'PAYOUT_BATCH_APPROVED' ||
        ev.type === 'PAYOUT_PROFILE_UPDATED' ||
        ev.type === 'WITHDRAWAL_CREATED' ||
        ev.type === 'WITHDRAWAL_REJECTED'
      ) {
        if (workerId.value && profile.value) {
          const data = ev.data || {}
          const singlePid = extractEventField(data, 'participantId')
          const pids = extractEventField(data, 'participantIds')
          const itemsRaw = extractEventField(data, 'items')
          let targetsThisWorker = false
          let hasExplicitTargets = false
          let workerPaidAmount: number | null = null

          if (typeof singlePid === 'string' && singlePid.trim()) {
            hasExplicitTargets = true
            if (singlePid.trim() === workerId.value) targetsThisWorker = true
          }
          if (Array.isArray(pids) && pids.length > 0) {
            hasExplicitTargets = true
            if (pids.includes(workerId.value)) targetsThisWorker = true
          }
          if (Array.isArray(itemsRaw) && itemsRaw.length > 0) {
            hasExplicitTargets = true
            for (const item of itemsRaw) {
              if (
                item &&
                typeof item === 'object' &&
                (item as Record<string, unknown>).participantId === workerId.value
              ) {
                targetsThisWorker = true
                const rawReward = (item as Record<string, unknown>).totalReward
                if (typeof rawReward === 'number' && Number.isFinite(rawReward)) {
                  workerPaidAmount = rawReward
                }
              }
            }
          }

          if (targetsThisWorker || !hasExplicitTargets) {
            void refreshWallet(true)
            if (ev.type === 'PAYOUT_BATCH_PAID') {
              const paidText =
                workerPaidAmount !== null
                  ? t(
                      `结算批次已打款到账 ¥${workerPaidAmount.toFixed(2)}，可在「我的钱包」查看回执`,
                      `Payout received (¥${workerPaidAmount.toFixed(2)}). Check My Wallet for receipt.`
                    )
                  : t(
                      '结算批次已完成打款，钱包余额与到账回执已实时更新',
                      'Payout batch paid! Your wallet balance and receipt have been updated.'
                    )
              inlineNotice.value = { type: 'success', text: paidText }
              message.success(paidText, { duration: 6000 })
            } else if (ev.type === 'PAYOUT_BATCH_RECEIPT_ATTACHED') {
              message.info(
                t(
                  '管理员已上传打款回执凭证，可在「我的钱包」中查看',
                  'Payment receipt uploaded — view it in My Wallet'
                ),
                { duration: 5000 }
              )
            } else if (ev.type === 'WITHDRAWAL_REJECTED' && targetsThisWorker) {
              const reasonRaw = extractEventField(data, 'reason') ?? extractEventField(data, 'note')
              const reasonStr = typeof reasonRaw === 'string' && reasonRaw ? `：${reasonRaw}` : ''
              message.warning(
                t(
                  `提现申请已退回${reasonStr}，余额已释放`,
                  `Withdrawal request rejected${reasonStr ? `: ${reasonStr}` : ''}`
                ),
                { duration: 5500 }
              )
            }
          }
        }
        continue
      }
      if (
        ev.type === 'BUNDLE_CREATED' ||
        ev.type === 'BUNDLE_CLAIMED' ||
        ev.type === 'TASK_INTERRUPTED' ||
        ev.type === 'TASK_REASSIGNED'
      ) {
        void refreshBundles(true)
        void refreshOpenHall(true)
        if (workerId.value) {
          shouldRefresh = true
        }
      }
      if (ev.type === 'CAMPAIGN_ARCHIVED' || ev.type === 'SYSTEM_RESET') {
        shouldRefresh = true
        if (ev.type === 'CAMPAIGN_ARCHIVED') {
          inlineNotice.value = {
            type: 'info',
            text: '管理员已归档上一场次并开启新场次，你的个人档案、累计信誉与收益已永久保留。'
          }
          message.info('已进入新采集场次，累计信誉与收益已保留')
        }
        continue
      }

      if (!workerId.value) continue
      const relevant = isEventRelevantToWorker(
        ev,
        workerId.value,
        profile.value?.name ?? null,
        myTaskIds.value
      )
      if (!relevant) continue

      shouldRefresh = true
      if (activeTab.value !== 'inbox') {
        unreadInboxCount.value += 1
      }

      const data = ev.data || {}
      if (ev.type === 'SUBMISSION_REVIEWED') {
        const decision = String(extractEventField(data, 'decision') || '').toUpperCase()
        const reviewStatus = String(extractEventField(data, 'reviewStatus') || '').toUpperCase()
        const reasonRaw = extractEventField(data, 'reason')
        const reason = typeof reasonRaw === 'string' ? reasonRaw : ''
        if (decision === 'REJECT') {
          const text = `你的提交被驳回：${reason || '请按要求重新拍摄提交'}`
          inlineNotice.value = { type: 'error', text }
          message.error(text, { duration: 6000 })
        } else if (reviewStatus === 'PENDING_SECOND_REVIEW') {
          const text = '你的提交已通过一审，正在等待管理员二审复核'
          inlineNotice.value = { type: 'info', text }
          message.info(text, { duration: 5000 })
        } else {
          const text = `你的现场提交已审核通过${reason ? `（${reason}）` : ''}`
          inlineNotice.value = { type: 'success', text }
          message.success(text, { duration: 5000 })
        }
      } else if (ev.type === 'APPEAL_RESOLVED') {
        const decision = String(extractEventField(data, 'decision') || '').toUpperCase()
        const appealStatus = String(extractEventField(data, 'appealStatus') || '').toUpperCase()
        const noteRaw =
          extractEventField(data, 'note') ?? extractEventField(data, 'appealResolutionNote')
        const note = typeof noteRaw === 'string' && noteRaw ? `：${noteRaw}` : ''
        if (decision === 'UPHOLD' || appealStatus === 'UPHELD') {
          const text = `你的申诉已裁决支持，提交已改判通过并恢复信誉分${note}`
          inlineNotice.value = { type: 'success', text }
          message.success(text, { duration: 6000 })
        } else {
          const text = `你的申诉未通过，维持原驳回决定${note}`
          inlineNotice.value = { type: 'warning', text }
          message.warning(text, { duration: 6000 })
        }
      } else if (ev.type === 'TASK_MANUALLY_ASSIGNED' || ev.type === 'TASK_MANUAL_ASSIGNED') {
        const text = '管理员向你指派了新任务，请在「我的任务」中确认接单'
        inlineNotice.value = { type: 'info', text }
        message.info(text, { duration: 5000 })
      } else if (ev.type === 'TASKS_DISPATCHED' || ev.type === 'DISPATCH_COMPLETED') {
        const text = '收到新派单，请前往「我的任务」查看并确认接单'
        inlineNotice.value = { type: 'info', text }
        message.info(text, { duration: 4500 })
      } else if (ev.type === 'TASK_INTERRUPTED') {
        const reasonRaw = extractEventField(data, 'reason')
        const reasonText = typeof reasonRaw === 'string' && reasonRaw ? `（${reasonRaw}）` : ''
        const text = `任务已触发中断/SLA 回收${reasonText}，列表已同步更新`
        inlineNotice.value = { type: 'warning', text }
        message.warning(text, { duration: 5000 })
      } else if (ev.type === 'TASK_REASSIGNED') {
        const text = '收到中断重派任务，请前往「我的任务」查看并确认接单'
        inlineNotice.value = { type: 'info', text }
        message.info(text, { duration: 5000 })
      } else if (ev.type === 'TASK_SETTLED' || ev.type === 'REWARDS_SETTLED') {
        const allocs = extractEventField(data, 'rewardAllocations') as
          | Record<string, number>
          | undefined
        const myPay =
          allocs && typeof allocs[workerId.value] === 'number' ? allocs[workerId.value] : null
        const text =
          myPay !== null
            ? `任务已结单，获得奖励 ¥${myPay.toFixed(2)}`
            : '任务已结单并发放奖励，请查看最新收益'
        inlineNotice.value = { type: 'success', text }
        message.success(text, { duration: 5000 })
      } else if (ev.type === 'WORKER_TIER_CHANGED') {
        const newTierRaw =
          extractEventField(data, 'newTier') ?? extractEventField(data, 'workerTier')
        const badge = getWorkerTierBadge(typeof newTierRaw === 'string' ? newTierRaw : undefined)
        const text = `你的采集员等级已更新为「${badge.label}」`
        inlineNotice.value = { type: 'success', text }
        message.success(text, { duration: 5500 })
      } else if (ev.type === 'GOLD_STANDARD_EVALUATED') {
        const passed = Boolean(
          extractEventField(data, 'goldPassed') ?? extractEventField(data, 'passed')
        )
        const scoreRaw = extractEventField(data, 'goldScore') ?? extractEventField(data, 'score')
        const score = typeof scoreRaw === 'number' ? Math.round(scoreRaw) : passed ? 100 : 0
        const text = passed
          ? `质检暗桩题自动评定通过（${score}分），暗桩准确度已更新`
          : `质检暗桩题未通过（${score}分），请认真核对现场数据后再提交`
        inlineNotice.value = { type: passed ? 'success' : 'warning', text }
        if (passed) message.success(text, { duration: 5000 })
        else message.warning(text, { duration: 5500 })
      }
    }

    if (shouldRefresh) {
      void refreshAllWorkerData(true)
    }
  },
  { deep: false }
)

let taskSyncTimer: number | null = null
watch(
  () => store.tasks,
  () => {
    if (needsPasscodeScreen.value) return
    if (taskSyncTimer !== null) {
      window.clearTimeout(taskSyncTimer)
    }
    taskSyncTimer = window.setTimeout(() => {
      taskSyncTimer = null
      void refreshOpenHall(true)
      void refreshBundles(true)
      if (workerId.value) {
        void refreshMyTasks(true)
      }
    }, 350)
  }
)

watch(
  () => store.authStatus.authenticated,
  (authed) => {
    if (authed) {
      const code = getStoredPasscode()
      if (code) {
        saveLocalPasscode(code)
      }
      void initializeWorkerSession()
    }
  }
)

onMounted(async () => {
  window.addEventListener('online', handleBrowserOnline)
  window.addEventListener('offline', handleBrowserOffline)
  await refreshOfflineDrafts()
  const ok = await initPasscodeTransport()
  if (ok) {
    await initializeWorkerSession()
    if (isOnline.value && offlineDrafts.value.length > 0) {
      void flushOfflineQueue(true)
    }
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('online', handleBrowserOnline)
  window.removeEventListener('offline', handleBrowserOffline)
  if (taskSyncTimer !== null) {
    window.clearTimeout(taskSyncTimer)
    taskSyncTimer = null
  }
  stopGpsTracking(true)
})
</script>

<template>
  <div class="max-w-lg mx-auto min-h-screen flex flex-col bg-[var(--crowdos-bg)] text-[var(--crowdos-text)]">
    <!-- Sticky 56px Single-Row Frosted-Glass Native Mobile Top Bar -->
    <header
      class="sticky top-0 z-30 h-14 px-3.5 flex items-center justify-between gap-2 crowdos-glass border-x-0 border-t-0 rounded-none"
    >
      <!-- Left: Crisp Circular Avatar + Nickname / Brand + Tier Pill + Live SSE Dot -->
      <button
        type="button"
        class="min-w-0 flex items-center gap-2.5 text-left bg-transparent border-0 p-0 cursor-pointer"
        @click="scrollToOnboarding"
      >
        <div class="relative shrink-0">
          <div
            class="w-9 h-9 rounded-full bg-gradient-to-br from-blue-600 to-sky-500 text-white flex items-center justify-center text-sm font-bold shadow-sm"
          >
            <span v-if="avatarInitial">{{ avatarInitial }}</span>
            <Radio v-else class="w-4 h-4" :stroke-width="1.9" />
          </div>
          <span
            class="absolute -bottom-0.5 -right-0.5 w-2.5 h-2.5 rounded-full ring-2 ring-[var(--crowdos-surface)]"
            :class="sseBadgeMeta.dotClass"
            :title="sseBadgeMeta.label"
          />
        </div>

        <div class="min-w-0">
          <div class="flex items-center gap-1.5 min-w-0">
            <span class="text-[15px] font-semibold text-[var(--crowdos-text)] truncate leading-tight">
              {{ profile ? profile.name : t('CrowdOS 采集端', 'CrowdOS Field') }}
            </span>
            <NTag
              v-if="headerTierBadge"
              size="tiny"
              round
              :type="headerTierBadge.type"
              :bordered="false"
              class="shrink-0"
            >
              {{ headerTierBadge.label }}
            </NTag>
          </div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate leading-tight mt-0.5">
            <span>{{ sseBadgeMeta.label }}</span>
            <span v-if="store.activeCampaign?.name"> · {{ store.activeCampaign.name }}</span>
          </div>
        </div>
      </button>

      <!-- Right: Auth + Language Toggle + Theme Toggle + PC Console -->
      <div class="flex items-center gap-1.5 shrink-0">
        <button
          type="button"
          class="relative h-9 px-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-xs font-medium text-[var(--crowdos-text)] inline-flex items-center gap-1.5 cursor-pointer hover:border-blue-500/40 transition-colors"
          :title="
            store.currentUser
              ? t(`已绑定：${store.currentUser.displayName}`, `Bound: ${store.currentUser.displayName}`)
              : t('账号登录 / 绑定', 'Sign In / Bind Account')
          "
          :aria-label="
            store.currentUser
              ? t(`已绑定账号 ${store.currentUser.displayName}`, `Bound account ${store.currentUser.displayName}`)
              : t('账号绑定', 'Bind Account')
          "
          @click="workerAuthModalOpen = true"
        >
          <User v-if="store.currentUser" class="w-4 h-4 text-emerald-500 shrink-0" :stroke-width="1.85" />
          <KeyRound v-else class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
          <span class="max-w-[58px] truncate hidden min-[400px]:inline">
            {{ store.currentUser ? store.currentUser.displayName : t('账号', 'Account') }}
          </span>
        </button>

        <button
          type="button"
          class="h-9 px-2 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[11px] font-semibold crowdos-mono text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] hover:border-blue-500/40 inline-flex items-center justify-center gap-0.5 cursor-pointer transition-colors"
          :title="isEn ? '切换为中文' : 'Switch to English'"
          :aria-label="isEn ? '切换为中文' : 'Switch to English'"
          @click="toggleLocale()"
        >
          <span :class="!isEn ? 'text-[var(--crowdos-accent)] font-bold' : 'opacity-65'">中</span>
          <span class="opacity-40">/</span>
          <span :class="isEn ? 'text-[var(--crowdos-accent)] font-bold' : 'opacity-65'">EN</span>
        </button>

        <button
          type="button"
          class="w-9 h-9 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] inline-flex items-center justify-center cursor-pointer transition-colors"
          :title="store.theme === 'dark' ? t('切换浅色模式', 'Light Mode') : t('切换深色模式', 'Dark Mode')"
          :aria-label="store.theme === 'dark' ? t('切换浅色模式', 'Light Mode') : t('切换深色模式', 'Dark Mode')"
          @click="store.toggleTheme()"
        >
          <Sun v-if="store.theme === 'dark'" class="w-4 h-4" :stroke-width="1.85" />
          <Moon v-else class="w-4 h-4" :stroke-width="1.85" />
        </button>

        <button
          type="button"
          class="w-9 h-9 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] inline-flex items-center justify-center cursor-pointer transition-colors"
          :title="t('切换至 PC 控制台', 'Switch to PC Ops Console')"
          :aria-label="t('切换至 PC 控制台', 'Switch to PC Ops Console')"
          @click="router.push('/')"
        >
          <Monitor class="w-4 h-4" :stroke-width="1.85" />
        </button>
      </div>
    </header>

    <AuthModal
      v-model:show="workerAuthModalOpen"
      default-tab="register"
      closable
      @authenticated="initializeWorkerSession"
    />

    <!-- Spacious Mobile Content Body -->
    <main class="flex-1 px-4 pt-4 pb-24 space-y-4">
      <!-- Dedicated Passcode Unlock Screen -->
      <section v-if="needsPasscodeScreen" class="crowdos-surface-card p-6 space-y-5 text-center mt-6">
        <div
          class="w-14 h-14 mx-auto rounded-2xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center"
        >
          <KeyRound class="w-7 h-7" :stroke-width="1.75" />
        </div>
        <div class="space-y-1.5">
          <h1 class="text-lg font-bold text-[var(--crowdos-text)] m-0">
            {{ t('外场实采访问口令验证', 'Field Access Passcode') }}
          </h1>
          <p class="text-xs text-[var(--crowdos-text-muted)] m-0 leading-relaxed">
            {{
              t(
                '请输入现场管理员提供的访问口令，或扫描大屏带口令二维码解锁采集端。',
                'Enter the field passcode provided by the admin or scan the QR code to unlock.'
              )
            }}
          </p>
        </div>

        <NAlert v-if="passcodeError" type="error" class="text-left rounded-2xl text-xs">
          {{ passcodeError }}
        </NAlert>

        <div class="space-y-3 text-left">
          <NInput
            v-model:value="passcodeInput"
            type="password"
            size="large"
            show-password-on="click"
            :placeholder="t('请输入外场访问口令', 'Enter field access passcode')"
            @keyup.enter="handlePasscodeUnlock"
          />
          <NButton
            type="primary"
            size="large"
            class="w-full font-semibold"
            :loading="unlocking"
            @click="handlePasscodeUnlock"
          >
            <template #icon>
              <Unlock class="w-4 h-4" :stroke-width="1.85" />
            </template>
            {{ t('验证并进入采集端', 'Verify & Enter') }}
          </NButton>
        </div>
      </section>

      <!-- Main Authenticated Native Mobile Workspace -->
      <template v-else>
        <!-- Offline PWA Network Status & Pending Draft Sync Queue -->
        <div
          v-if="!isOnline || offlineDrafts.length > 0"
          class="rounded-2xl p-3.5 border space-y-2.5 text-xs shadow-sm"
          :class="
            !isOnline
              ? 'bg-amber-500/10 border-amber-500/40 text-amber-900 dark:text-amber-200'
              : 'bg-blue-500/10 border-blue-500/35 text-blue-900 dark:text-blue-200'
          "
        >
          <div class="flex items-start justify-between gap-2.5">
            <div class="flex items-start gap-2 min-w-0">
              <WifiOff v-if="!isOnline" class="w-4 h-4 shrink-0 mt-0.5 text-amber-500" :stroke-width="1.85" />
              <CloudUpload v-else class="w-4 h-4 shrink-0 mt-0.5 text-blue-500" :stroke-width="1.85" />
              <div class="font-semibold leading-snug">
                {{
                  !isOnline
                    ? t(
                        '离线外业模式：拍照与表单将自动保存至本机 IndexedDB，有网自动续传',
                        'Offline Field Mode: Photos & forms are saved to IndexedDB and auto-sync when online'
                      )
                    : t(
                        `离线草稿箱中有 ${offlineDrafts.length} 份待同步提交`,
                        `${offlineDrafts.length} offline submission(s) waiting to sync`
                      )
                }}
              </div>
            </div>
            <NButton
              v-if="offlineDrafts.length > 0"
              size="tiny"
              type="primary"
              class="shrink-0"
              :disabled="!isOnline"
              :loading="syncingOffline"
              @click="flushOfflineQueue(false)"
            >
              {{ t('立即同步', 'Sync Now') }} ({{ offlineDrafts.length }})
            </NButton>
          </div>

          <div v-if="offlineDrafts.length > 0" class="space-y-1.5">
            <div
              v-for="d in offlineDrafts"
              :key="d.id"
              class="flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]"
            >
              <div class="min-w-0 truncate text-[var(--crowdos-text)]">
                <strong>{{ d.taskTitle }}</strong>
                <span class="ml-1 text-[var(--crowdos-text-muted)]">({{ d.photos.length }} 图)</span>
                <span
                  v-if="d.sensorReadings && Object.keys(d.sensorReadings).length > 0"
                  class="ml-1 text-[var(--crowdos-accent)]"
                >
                  · +{{ Object.keys(d.sensorReadings).length }} 传感
                </span>
                <span v-if="d.lastError" class="ml-1 text-rose-500">· {{ d.lastError }}</span>
              </div>
              <button
                type="button"
                aria-label="删除离线草稿"
                class="w-6 h-6 rounded-lg inline-flex items-center justify-center text-[var(--crowdos-text-muted)] hover:text-rose-500 border-0 bg-transparent cursor-pointer shrink-0"
                @click="handleDeleteOfflineDraft(d.id)"
              >
                <Trash2 class="w-3.5 h-3.5" :stroke-width="1.85" />
              </button>
            </div>
          </div>
        </div>

        <!-- Real-Time Inline Alert Banner -->
        <NAlert
          v-if="inlineNotice"
          :type="inlineNotice.type"
          closable
          class="rounded-2xl shadow-sm text-xs"
          @close="inlineNotice = null"
        >
          {{ inlineNotice.text }}
        </NAlert>

        <!-- Onboarding / Compact Wallet Hero Card (shown before registration OR on My Tasks) -->
        <WorkerOnboarding
          v-if="(!profile && activeTab !== 'wallet') || activeTab === 'my-tasks'"
          ref="onboardingRef"
          :campus="store.campus"
          :profile="profile"
          :persistent-profile="persistentProfile"
          :assigned-tasks="mergedAssignedTasks"
          :approved-count="localApprovedCount"
          :rejected-count="localRejectedCount"
          :trajectory-points="trajectoryPoints"
          :trajectory-total-points="trajectoryTotalPoints"
          :gps-tracking="gpsTracking"
          :gps-status-text="gpsStatusText"
          :current-lat-lng="currentLatLng"
          :walking="walking"
          :recharging="recharging"
          :submitting-profile="submittingProfile"
          :rejoin-banner-text="rejoinBannerText"
          :cached-draft="cachedDraft"
          :privacy-config="store.privacyConfig"
          :has-submissions="recentSubmissions.length > 0"
          @save-profile="handleSaveProfile"
          @toggle-status="handleToggleStatus"
          @switch-account="handleSwitchAccount"
          @recharge="handleRecharge"
          @locate-gps="handleLocateGps"
          @toggle-gps-watch="handleToggleGpsWatch"
          @simulate-walk="handleSimulateWalk"
        />

        <!-- Smooth Cross-Fade Tab Views -->
        <Transition name="crowdos-view" mode="out-in">
          <MyTasksTab
            v-if="activeTab === 'my-tasks'"
            key="my-tasks"
            :worker="profile"
            :tasks="mergedAssignedTasks"
            :bundles="bundles"
            :recent-submissions="recentSubmissions"
            :campus="store.campus"
            :current-lat-lng="currentLatLng"
            :highlighted-task-id="highlightedTaskId"
            :loading="loadingTasks"
            @refresh="refreshAllWorkerData(false)"
            @go-open-hall="switchTab('open-hall')"
            @open-submit="openSubmitSheet"
            @responded="refreshAllWorkerData(true)"
            @preview-media="(m) => (lightboxMedia = m)"
          />

          <OpenHallTab
            v-else-if="activeTab === 'open-hall'"
            key="open-hall"
            :worker="profile"
            :persistent-profile="persistentProfile"
            :tasks="openTasks"
            :bundles="bundles"
            :campus="store.campus"
            :current-lat-lng="currentLatLng"
            :loading="loadingOpenHall"
            @refresh="handleRefreshOpenHall"
            @claimed="handleTaskClaimed"
            @bundle-claimed="handleBundleClaimed"
            @need-login="scrollToOnboarding"
          />

          <WorkerWalletPanel
            v-else-if="activeTab === 'wallet'"
            key="wallet"
            :worker="profile"
            :wallet="workerWallet"
            :payout-profile="workerPayoutProfile"
            :loading="loadingWallet"
            @refresh="refreshWallet(false)"
            @updated="refreshAllWorkerData(true)"
            @need-login="scrollToOnboarding"
            @preview-media="(m) => (lightboxMedia = m)"
          />

          <WorkerInboxTab
            v-else
            key="inbox"
            :worker="profile"
            :events="relevantEvents"
            :assigned-tasks="mergedAssignedTasks"
            :recent-submissions="recentSubmissions"
            :worker-media="workerMedia"
            :loading="loadingTasks"
            @refresh="refreshAllWorkerData(false)"
            @jump-task="handleJumpToTask"
            @preview-media="(m) => (lightboxMedia = m)"
          />
        </Transition>
      </template>
    </main>

    <!-- Fixed Frosted-Glass Native Bottom Tab Bar -->
    <nav
      v-if="!needsPasscodeScreen"
      class="fixed bottom-0 inset-x-0 z-30 border-t border-[var(--crowdos-border)] crowdos-glass border-x-0 border-b-0 rounded-none"
      style="padding-bottom: env(safe-area-inset-bottom, 0px)"
      role="tablist"
      :aria-label="t('采集端底部导航', 'Worker Navigation')"
    >
      <div class="max-w-lg mx-auto h-16 grid grid-cols-4 px-2">
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'my-tasks'"
          class="relative flex flex-col items-center justify-center gap-1 bg-transparent border-0 cursor-pointer transition-colors"
          :class="
            activeTab === 'my-tasks'
              ? 'text-[var(--crowdos-accent)] font-semibold'
              : 'text-[var(--crowdos-text-muted)] font-medium hover:text-[var(--crowdos-text)]'
          "
          @click="switchTab('my-tasks')"
        >
          <span
            class="relative inline-flex items-center justify-center w-11 h-7 rounded-full transition-colors"
            :class="activeTab === 'my-tasks' ? 'bg-[var(--crowdos-accent-soft)]' : ''"
          >
            <ClipboardCheck class="w-[19px] h-[19px]" :stroke-width="1.85" />
            <span
              v-if="myActionBadgeCount > 0"
              class="absolute -top-1 -right-1.5 min-w-[16px] h-4 px-1 rounded-full bg-amber-500 text-white text-[10px] font-bold crowdos-mono flex items-center justify-center leading-none"
            >
              {{ myActionBadgeCount > 99 ? '99+' : myActionBadgeCount }}
            </span>
          </span>
          <span class="text-[11px] leading-none">{{ t('我的任务', 'My Tasks') }}</span>
        </button>

        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'open-hall'"
          class="relative flex flex-col items-center justify-center gap-1 bg-transparent border-0 cursor-pointer transition-colors"
          :class="
            activeTab === 'open-hall'
              ? 'text-[var(--crowdos-accent)] font-semibold'
              : 'text-[var(--crowdos-text-muted)] font-medium hover:text-[var(--crowdos-text)]'
          "
          @click="switchTab('open-hall')"
        >
          <span
            class="relative inline-flex items-center justify-center w-11 h-7 rounded-full transition-colors"
            :class="activeTab === 'open-hall' ? 'bg-[var(--crowdos-accent-soft)]' : ''"
          >
            <Compass class="w-[19px] h-[19px]" :stroke-width="1.85" />
            <span
              v-if="openTasks.length > 0"
              class="absolute -top-1 -right-1.5 min-w-[16px] h-4 px-1 rounded-full bg-blue-600 text-white text-[10px] font-bold crowdos-mono flex items-center justify-center leading-none"
            >
              {{ openTasks.length > 99 ? '99+' : openTasks.length }}
            </span>
          </span>
          <span class="text-[11px] leading-none">{{ t('公开大厅', 'Open Hall') }}</span>
        </button>

        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'wallet'"
          class="relative flex flex-col items-center justify-center gap-1 bg-transparent border-0 cursor-pointer transition-colors"
          :class="
            activeTab === 'wallet'
              ? 'text-[var(--crowdos-accent)] font-semibold'
              : 'text-[var(--crowdos-text-muted)] font-medium hover:text-[var(--crowdos-text)]'
          "
          @click="switchTab('wallet')"
        >
          <span
            class="relative inline-flex items-center justify-center w-11 h-7 rounded-full transition-colors"
            :class="activeTab === 'wallet' ? 'bg-[var(--crowdos-accent-soft)]' : ''"
          >
            <Wallet class="w-[19px] h-[19px]" :stroke-width="1.85" />
            <span
              v-if="(workerWallet?.availableBalanceCny ?? 0) > 0"
              class="absolute top-0.5 right-1.5 w-2 h-2 rounded-full bg-emerald-500 ring-2 ring-[var(--crowdos-surface)]"
            />
          </span>
          <span class="text-[11px] leading-none">{{ t('我的钱包', 'Wallet') }}</span>
        </button>

        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'inbox'"
          class="relative flex flex-col items-center justify-center gap-1 bg-transparent border-0 cursor-pointer transition-colors"
          :class="
            activeTab === 'inbox'
              ? 'text-[var(--crowdos-accent)] font-semibold'
              : 'text-[var(--crowdos-text-muted)] font-medium hover:text-[var(--crowdos-text)]'
          "
          @click="switchTab('inbox')"
        >
          <span
            class="relative inline-flex items-center justify-center w-11 h-7 rounded-full transition-colors"
            :class="activeTab === 'inbox' ? 'bg-[var(--crowdos-accent-soft)]' : ''"
          >
            <Bell class="w-[19px] h-[19px]" :stroke-width="1.85" />
            <span
              v-if="unreadInboxCount > 0"
              class="absolute -top-1 -right-1.5 min-w-[16px] h-4 px-1 rounded-full bg-rose-500 text-white text-[10px] font-bold crowdos-mono flex items-center justify-center leading-none"
            >
              {{ unreadInboxCount > 99 ? '99+' : unreadInboxCount }}
            </span>
          </span>
          <span class="text-[11px] leading-none">{{ t('审核消息', 'Inbox') }}</span>
        </button>
      </div>
    </nav>

    <!-- Photo / Data Submission Sheet -->
    <TaskSubmitSheet
      v-model:show="submitSheetVisible"
      :task="submitSheetTask"
      :worker="profile"
      :campus="store.campus"
      :current-lat-lng="currentLatLng"
      :rejected-reason="submitSheetRejectedReason"
      @submitted="handleSubmitted"
      @offline-queued="refreshOfflineDrafts"
      @request-gps="handleLocateGps"
      @preview-media="(m) => (lightboxMedia = m)"
    />

    <!-- Full-Screen Media Lightbox Preview -->
    <NModal
      :show="Boolean(lightboxMedia)"
      preset="card"
      class="max-w-lg w-[94vw] rounded-2xl"
      @update:show="
        (v) => {
          if (!v) lightboxMedia = null
        }
      "
    >
      <template #header>
        <div class="flex items-center gap-2 min-w-0">
          <Camera class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
          <span class="text-sm font-semibold truncate">
            {{ lightboxMedia?.caption || t('现场照片预览', 'Field Photo Preview') }}
          </span>
        </div>
      </template>

      <div v-if="lightboxMedia" class="space-y-2.5">
        <div
          class="rounded-2xl overflow-hidden bg-slate-950/90 flex items-center justify-center max-h-[65vh]"
        >
          <img
            :src="lightboxMedia.dataUrl || safeMediaUrl(lightboxMedia.url, lightboxMedia.id)"
            :alt="lightboxMedia.caption || '现场照片大图'"
            class="max-h-[65vh] w-auto object-contain"
          />
        </div>
        <div
          class="flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--crowdos-text-muted)] crowdos-mono"
        >
          <span>
            {{ lightboxMedia.taskId ? `任务 ${lightboxMedia.taskId}` : '现场照片' }}
            <span v-if="lightboxMedia.sizeBytes"> · {{ formatPhotoSize(lightboxMedia) }}</span>
          </span>
          <span v-if="lightboxMedia.createdAt">{{ formatTimeShort(lightboxMedia.createdAt) }}</span>
        </div>
      </div>
    </NModal>
  </div>
</template>
