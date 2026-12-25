import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  CrowdOSSseClient,
  capturePasscodeFromUrl,
  captureWorkspaceFromUrl,
  configurePasscodeTransport,
  crowdosApi,
  getActiveWorkspaceId,
  getStoredJwtToken,
  getStoredPasscode,
  setActiveWorkspaceId,
  setStoredJwtToken,
  setStoredPasscode,
  setUnauthorizedListener
} from '@/api/client'
import type { BaseMapId } from '@/utils/geo'
import {
  NWPU_CAMPUSES,
  type AlgorithmEntry,
  type ArchiveCampaignRequest,
  type ArchiveCampaignResponse,
  type AssignmentEdge,
  type AuthSettingsRequest,
  type AuthStatusResponse,
  type BatchTaskActionRequest,
  type BatchTaskActionResponse,
  type CampaignSummary,
  type CampusConfig,
  type CampusKey,
  type DeleteParticipantResponse,
  type DemoClearRequest,
  type DemoClearResponse,
  type DemoSeedResponse,
  type DispatchRequest,
  type DispatchResponse,
  type ExperimentRunRecord,
  type FormTemplate,
  type HybridPresetRequest,
  type HybridStepRequest,
  type HybridStepResponse,
  type LeaderboardEntry,
  type LiveParticipantView,
  type LiveTaskView,
  type MediaStorageStatusView,
  type NetworkInfoResponse,
  type ParticipantTrajectoryResponse,
  type PayoutBatchRecord,
  type PayoutGatewayView,
  type PrivacyConfigResponse,
  type SandboxSessionResponse,
  type SandboxStatusResponse,
  type ServerEventPayload,
  type SseConnectionState,
  type SystemHealthResponse,
  type ThemeMode,
  type UnassignedDiagnostic,
  type UpdateTaskRequest,
  type UserAccountView,
  type WithdrawalRequestView,
  type WorkerProfileResponse,
  type WorkspaceRecord
} from '@/types/crowdos'

const THEME_STORAGE_KEY = 'crowdos_theme'
const BASEMAP_STORAGE_KEY = 'crowdos_basemap'
const SIDEBAR_STORAGE_KEY = 'crowdos_sidebar_collapsed'

export type OpsSectionKey = 'tasks' | 'review' | 'workers' | 'archive'

export const useAppStore = defineStore('crowdos-app', () => {
  const theme = ref<ThemeMode>(loadInitialTheme())
  const campus = ref<CampusKey>('changan')
  const baseMap = ref<BaseMapId>(loadInitialBaseMap())
  const sidebarCollapsed = ref<boolean>(loadSidebarCollapsed())
  const activeOpsSection = ref<OpsSectionKey>('tasks')
  const createTaskDrawerTrigger = ref<number>(0)

  const sseState = ref<SseConnectionState>('connecting')
  const loading = ref(false)
  const initialized = ref(false)
  const lastError = ref<string | null>(null)

  const authStatus = ref<AuthStatusResponse>({
    enabled: false,
    authenticated: true,
    headerName: 'X-CrowdOS-Passcode',
    queryParamName: 'passcode'
  })
  const authModalVisible = ref(false)

  const health = ref<SystemHealthResponse | null>(null)
  const tasks = ref<LiveTaskView[]>([])
  const participants = ref<LiveParticipantView[]>([])
  const assignments = ref<AssignmentEdge[]>([])
  const leaderboard = ref<LeaderboardEntry[]>([])
  const recentEvents = ref<ServerEventPayload[]>([])
  const algorithms = ref<AlgorithmEntry[]>([])
  const activeAlgorithm = ref<string>('DefaultAlgo')
  const privacyConfig = ref<PrivacyConfigResponse | null>(null)
  const trajectories = ref<ParticipantTrajectoryResponse[]>([])
  const networkInfo = ref<NetworkInfoResponse | null>(null)

  // Stage 9B shared state: Campaigns, Permanent Worker Profiles, Experiment History, Diagnostics & CrowdBot
  const campaigns = ref<CampaignSummary[]>([])
  const activeCampaign = ref<CampaignSummary | null>(null)
  const workerProfiles = ref<WorkerProfileResponse[]>([])
  const experimentRuns = ref<ExperimentRunRecord[]>([])
  const formTemplates = ref<FormTemplate[]>([])
  const lastDispatchDiagnostics = ref<UnassignedDiagnostic[]>([])
  const crowdBotOpen = ref<boolean>(false)
  const crowdBotDraftPrompt = ref<string>('')

  // v1.8.0 Multi-Workspace, Media Storage Status & Payout Batches state
  const workspaces = ref<WorkspaceRecord[]>([])
  const activeWorkspaceId = ref<string>(getActiveWorkspaceId() || 'ws-default')
  const mediaStorageStatus = ref<MediaStorageStatusView | null>(null)
  const payoutBatches = ref<PayoutBatchRecord[]>([])

  // v1.8.3 Governance (M15) & Payout Center (M16) state
  const sandboxStatus = ref<SandboxStatusResponse | null>(null)
  const trashedTasks = ref<LiveTaskView[]>([])
  const withdrawals = ref<WithdrawalRequestView[]>([])
  const payoutGateways = ref<PayoutGatewayView[]>([])

  let sseClient: CrowdOSSseClient | null = null
  let refreshTimer: number | null = null
  let pendingWorkspaceRefresh = false
  let pendingProfileRefresh = false
  let pendingPayoutBatchRefresh = false
  let pendingTrashRefresh = false

  const campusConfig = computed<CampusConfig>(() => NWPU_CAMPUSES[campus.value])

  const versionTag = computed<string>(() => {
    const raw = health.value?.version?.trim()
    return raw ? `v${raw.replace(/^v/i, '')}` : 'v1.8.3'
  })

  const activeTaskCount = computed<number>(
    () => tasks.value.filter((t) => t.status !== 'COMPLETED').length
  )

  const humanWorkerCount = computed<number>(
    () => participants.value.filter((p) => p.kind === 'HUMAN').length
  )

  const virtualWorkerCount = computed<number>(
    () => participants.value.filter((p) => p.kind !== 'HUMAN').length
  )

  const researchEnabled = computed<boolean>(() => health.value?.researchEnabled !== false)

  const currentUser = computed<UserAccountView | null>(() => authStatus.value.user ?? null)

  const currentUserRole = computed<string>(() => {
    if (!authStatus.value.enabled) return 'ADMIN'
    return authStatus.value.user?.role ?? ''
  })

  const isAdmin = computed<boolean>(() => {
    if (!authStatus.value.enabled) return true
    return currentUserRole.value === 'ADMIN'
  })

  const canPublishTask = computed<boolean>(() => {
    if (!authStatus.value.enabled) return true
    if (currentUserRole.value === 'ADMIN') return true
    if (currentUserRole.value === 'MEMBER') {
      return authStatus.value.allowMemberSelfPublish !== false
    }
    return false
  })

  function canManageTask(task: Pick<LiveTaskView, 'creatorUserId'> | null | undefined): boolean {
    if (!authStatus.value.enabled) return true
    if (currentUserRole.value === 'ADMIN') return true
    if (currentUserRole.value === 'MEMBER') {
      const uid = currentUser.value?.userId
      return Boolean(uid && task?.creatorUserId && uid === task.creatorUserId)
    }
    return false
  }

  const isAutoSandbox = computed<boolean>(() =>
    Boolean(sandboxStatus.value?.autoSandbox || authStatus.value.autoSandbox)
  )

  const isAuthSettingsLocked = computed<boolean>(() =>
    Boolean(sandboxStatus.value?.lockAuthSettings || authStatus.value.lockAuthSettings)
  )

  const isGuestSandboxWorkspace = computed<boolean>(() =>
    activeWorkspaceId.value.startsWith('ws-guest-')
  )

  const trashedTaskCount = computed<number>(() => trashedTasks.value.length)

  const pendingWithdrawalCount = computed<number>(
    () => withdrawals.value.filter((w) => String(w.status || '').toUpperCase() === 'PENDING').length
  )

  function loadInitialBaseMap(): BaseMapId {
    if (typeof window === 'undefined') return 'osm'
    try {
      const saved = localStorage.getItem(BASEMAP_STORAGE_KEY) as BaseMapId | null
      if (saved && ['osm', 'carto-light', 'carto-dark', 'amap-road', 'amap-sat'].includes(saved)) {
        return saved
      }
    } catch {
      // Ignore storage access errors
    }
    return 'osm'
  }

  function setBaseMap(next: BaseMapId): void {
    baseMap.value = next
    try {
      localStorage.setItem(BASEMAP_STORAGE_KEY, next)
    } catch {
      // Ignore storage write errors
    }
  }

  function loadSidebarCollapsed(): boolean {
    if (typeof window === 'undefined') return false
    try {
      return localStorage.getItem(SIDEBAR_STORAGE_KEY) === '1'
    } catch {
      return false
    }
  }

  function setSidebarCollapsed(collapsed: boolean): void {
    sidebarCollapsed.value = collapsed
    try {
      localStorage.setItem(SIDEBAR_STORAGE_KEY, collapsed ? '1' : '0')
    } catch {
      // Ignore storage write errors
    }
  }

  function toggleSidebar(): void {
    setSidebarCollapsed(!sidebarCollapsed.value)
  }

  function setActiveOpsSection(section: OpsSectionKey): void {
    activeOpsSection.value = section
  }

  function requestOpenCreateTask(): void {
    activeOpsSection.value = 'tasks'
    createTaskDrawerTrigger.value += 1
  }

  function loadInitialTheme(): ThemeMode {
    if (typeof window === 'undefined') return 'light'
    try {
      const saved = localStorage.getItem(THEME_STORAGE_KEY)
      if (saved === 'light' || saved === 'dark') {
        return saved
      }
    } catch {
      // Ignore storage access errors
    }
    return 'light'
  }

  function applyThemeDom(mode: ThemeMode): void {
    if (typeof document === 'undefined') return
    const root = document.documentElement
    root.classList.toggle('dark', mode === 'dark')
    root.setAttribute('data-theme', mode)
  }

  function setTheme(mode: ThemeMode): void {
    theme.value = mode
    applyThemeDom(mode)
    try {
      localStorage.setItem(THEME_STORAGE_KEY, mode)
    } catch {
      // Ignore storage write errors
    }
  }

  function toggleTheme(): void {
    setTheme(theme.value === 'dark' ? 'light' : 'dark')
  }

  function setCampus(next: CampusKey): void {
    campus.value = next
  }

  function canvasToLatLng(x: number, y: number, targetCampus?: CampusKey): [number, number] {
    const cfg = NWPU_CAMPUSES[targetCampus ?? campus.value]
    const clampedX = Math.max(0, Math.min(100, x))
    const clampedY = Math.max(0, Math.min(100, y))
    const lat = cfg.latMin + (clampedY / 100) * (cfg.latMax - cfg.latMin)
    const lng = cfg.lngMin + (clampedX / 100) * (cfg.lngMax - cfg.lngMin)
    return [lat, lng]
  }

  function latLngToCanvas(lat: number, lng: number, targetCampus?: CampusKey): { x: number; y: number } {
    const cfg = NWPU_CAMPUSES[targetCampus ?? campus.value]
    const rawX = ((lng - cfg.lngMin) / (cfg.lngMax - cfg.lngMin)) * 100
    const rawY = ((lat - cfg.latMin) / (cfg.latMax - cfg.latMin)) * 100
    return {
      x: Number(Math.max(0, Math.min(100, rawX)).toFixed(2)),
      y: Number(Math.max(0, Math.min(100, rawY)).toFixed(2))
    }
  }

  function applySnapshot(snap: {
    health?: SystemHealthResponse | null
    tasks?: LiveTaskView[]
    participants?: LiveParticipantView[]
    assignments?: AssignmentEdge[]
    leaderboard?: LeaderboardEntry[]
    recentEvents?: ServerEventPayload[]
    activeCampaign?: CampaignSummary | null
  }): void {
    if (snap.health) {
      health.value = snap.health
      if (snap.health.activeAlgorithm) {
        activeAlgorithm.value = snap.health.activeAlgorithm
      }
    }
    if (Array.isArray(snap.tasks)) {
      tasks.value = snap.tasks
    }
    if (Array.isArray(snap.participants)) {
      participants.value = snap.participants
    }
    if (Array.isArray(snap.assignments)) {
      assignments.value = snap.assignments
    }
    if (Array.isArray(snap.leaderboard)) {
      leaderboard.value = snap.leaderboard
    }
    if (Array.isArray(snap.recentEvents)) {
      recentEvents.value = snap.recentEvents.slice(0, 80)
    }
    if (snap.activeCampaign !== undefined) {
      activeCampaign.value = snap.activeCampaign
    }
  }

  async function checkAuth(): Promise<boolean> {
    try {
      const status = await crowdosApi.getAuthStatus()
      authStatus.value = status
      configurePasscodeTransport(status.headerName, status.queryParamName)
      if (status.enabled && !status.authenticated) {
        authModalVisible.value = true
        return false
      }
      authModalVisible.value = false
      return true
    } catch {
      return true
    }
  }

  async function unlockWithPasscode(passcode: string): Promise<boolean> {
    setStoredPasscode(passcode)
    const ok = await checkAuth()
    if (ok) {
      await bootstrap(true)
    }
    return ok
  }

  async function applyJwtLogin(token: string): Promise<boolean> {
    setStoredJwtToken(token)
    const ok = await checkAuth()
    if (ok) {
      await bootstrap(true)
    }
    return ok
  }

  async function logoutAccount(): Promise<void> {
    setStoredJwtToken('')
    setStoredPasscode('')
    disconnectSse()
    initialized.value = false
    await checkAuth()
  }

  async function refreshFormTemplates(): Promise<void> {
    try {
      formTemplates.value = (await crowdosApi.listFormTemplates()) ?? []
    } catch {
      // Non-fatal
    }
  }

  async function refreshSnapshot(): Promise<void> {
    try {
      const snap = await crowdosApi.getSnapshot()
      applySnapshot(snap)
      lastError.value = null
    } catch (err) {
      lastError.value = err instanceof Error ? err.message : String(err)
    }
  }

  async function refreshAlgorithms(): Promise<void> {
    try {
      const res = await crowdosApi.listAlgorithms()
      algorithms.value = res.algorithms ?? []
      if (res.activeAlgorithm) {
        activeAlgorithm.value = res.activeAlgorithm
      }
    } catch {
      // Non-fatal during startup or auth lock
    }
  }

  async function refreshPrivacy(): Promise<void> {
    try {
      privacyConfig.value = await crowdosApi.getPrivacyConfig()
    } catch {
      // Non-fatal
    }
  }

  async function refreshTrajectories(): Promise<void> {
    try {
      const res = await crowdosApi.getAllTrajectories(120)
      trajectories.value = res.trajectories ?? []
    } catch {
      // Non-fatal
    }
  }

  async function refreshNetworkInfo(): Promise<void> {
    try {
      networkInfo.value = await crowdosApi.getNetworkInfo()
    } catch {
      // Non-fatal
    }
  }

  async function refreshCampaigns(): Promise<void> {
    try {
      const list = await crowdosApi.listCampaigns()
      campaigns.value = list ?? []
      const currentActive = campaigns.value.find((c) => c.status === 'ACTIVE') ?? null
      if (currentActive) {
        activeCampaign.value = currentActive
      }
    } catch {
      // Non-fatal
    }
  }

  async function refreshWorkerProfiles(): Promise<void> {
    try {
      workerProfiles.value = (await crowdosApi.listWorkerProfiles()) ?? []
    } catch {
      // Non-fatal
    }
  }

  async function refreshExperimentRuns(): Promise<void> {
    try {
      experimentRuns.value = (await crowdosApi.listExperimentRuns({ limit: 100 })) ?? []
    } catch {
      // Non-fatal
    }
  }

  async function refreshWorkspaces(): Promise<void> {
    try {
      const list = (await crowdosApi.listWorkspaces()) ?? []
      workspaces.value = list
      if (list.length > 0 && !list.some((w) => w.workspaceId === activeWorkspaceId.value)) {
        const fallback = list.find((w) => w.defaultWorkspace) ?? list[0]
        activeWorkspaceId.value = fallback.workspaceId
        if (getActiveWorkspaceId()) {
          setActiveWorkspaceId(fallback.workspaceId)
        }
      }
    } catch {
      // Non-fatal
    }
  }

  async function switchWorkspace(workspaceId: string): Promise<void> {
    const target = workspaceId.trim() || 'ws-default'
    activeWorkspaceId.value = target
    setActiveWorkspaceId(target)
    lastDispatchDiagnostics.value = []
    await Promise.all([
      refreshSnapshot(),
      refreshCampaigns(),
      refreshTrajectories(),
      refreshWorkerProfiles(),
      refreshFormTemplates(),
      refreshPayoutBatches(target),
      refreshTrashedTasks(),
      refreshWithdrawals(target)
    ])
  }

  async function refreshSandboxStatus(): Promise<SandboxStatusResponse | null> {
    try {
      const status = await crowdosApi.getSandboxStatus()
      sandboxStatus.value = status
      return status
    } catch {
      return null
    }
  }

  async function ensureAutoSandboxSession(hadUrlWorkspace: boolean): Promise<void> {
    const status = await refreshSandboxStatus()
    if (!status?.autoSandbox) {
      return
    }
    const existing = getActiveWorkspaceId()
    const hasGuestOrExplicitWs =
      hadUrlWorkspace || (Boolean(existing) && existing !== 'ws-default')
    if (hasGuestOrExplicitWs && existing) {
      activeWorkspaceId.value = existing
      return
    }
    try {
      const created = await crowdosApi.createSandboxSession({ seedDemo: true })
      if (created.workspaceId) {
        setActiveWorkspaceId(created.workspaceId)
        activeWorkspaceId.value = created.workspaceId
        sandboxStatus.value = {
          ...status,
          currentWorkspaceId: created.workspaceId,
          isGuestWorkspace: true,
          expiresAt: created.expiresAt
        }
      }
    } catch {
      // Non-fatal fallback to default workspace
    }
  }

  async function resetGuestSandbox(seedDemo = true): Promise<SandboxSessionResponse> {
    const created = await crowdosApi.createSandboxSession({
      seedDemo,
      resetExisting: true,
      existingWorkspaceId: activeWorkspaceId.value || undefined
    })
    if (created.workspaceId) {
      setActiveWorkspaceId(created.workspaceId)
      activeWorkspaceId.value = created.workspaceId
      if (sandboxStatus.value) {
        sandboxStatus.value = {
          ...sandboxStatus.value,
          currentWorkspaceId: created.workspaceId,
          isGuestWorkspace: true,
          expiresAt: created.expiresAt
        }
      }
      if (typeof window !== 'undefined') {
        try {
          const url = new URL(window.location.href)
          if (url.searchParams.has('workspace')) {
            url.searchParams.set('workspace', created.workspaceId)
            window.history.replaceState(null, '', url.toString())
          }
        } catch {
          // Ignore history errors
        }
      }
    }
    await Promise.all([
      refreshSnapshot(),
      refreshWorkspaces(),
      refreshCampaigns(),
      refreshTrajectories(),
      refreshWorkerProfiles(),
      refreshTrashedTasks(),
      refreshPayoutBatches(created.workspaceId),
      refreshWithdrawals(created.workspaceId)
    ])
    return created
  }

  async function refreshTrashedTasks(): Promise<void> {
    try {
      trashedTasks.value = (await crowdosApi.listTaskTrash()) ?? []
    } catch {
      // Non-fatal (e.g., restricted role or startup)
    }
  }

  async function refreshWithdrawals(workspaceId?: string): Promise<void> {
    try {
      const ws = workspaceId ?? (activeWorkspaceId.value || undefined)
      withdrawals.value = (await crowdosApi.listWithdrawals({ workspaceId: ws })) ?? []
    } catch {
      // Non-fatal
    }
  }

  async function refreshPayoutGateways(): Promise<void> {
    try {
      payoutGateways.value = (await crowdosApi.listPayoutGateways()) ?? []
    } catch {
      // Non-fatal
    }
  }

  async function refreshMediaStorageStatus(): Promise<void> {
    try {
      mediaStorageStatus.value = await crowdosApi.getMediaStorageStatus()
    } catch {
      // Non-fatal
    }
  }

  async function refreshPayoutBatches(workspaceId?: string): Promise<void> {
    try {
      const ws = workspaceId ?? (activeWorkspaceId.value || undefined)
      payoutBatches.value = (await crowdosApi.listPayoutBatches(ws)) ?? []
    } catch {
      // Non-fatal (e.g., restricted role or startup)
    }
  }

  function openCrowdBotWithPrompt(prompt: string): void {
    crowdBotDraftPrompt.value = prompt
    crowdBotOpen.value = true
  }

  function closeCrowdBot(): void {
    crowdBotOpen.value = false
  }

  function consumeCrowdBotDraftPrompt(): string {
    const draft = crowdBotDraftPrompt.value
    crowdBotDraftPrompt.value = ''
    return draft
  }

  function scheduleDebouncedRefresh(options?: {
    workspaces?: boolean
    profiles?: boolean
    payoutBatches?: boolean
    trash?: boolean
  }): void {
    if (options?.workspaces) pendingWorkspaceRefresh = true
    if (options?.profiles) pendingProfileRefresh = true
    if (options?.payoutBatches) pendingPayoutBatchRefresh = true
    if (options?.trash) pendingTrashRefresh = true
    if (typeof window === 'undefined') return
    if (refreshTimer !== null) {
      window.clearTimeout(refreshTimer)
    }
    refreshTimer = window.setTimeout(() => {
      refreshTimer = null
      const shouldRefreshWorkspaces = pendingWorkspaceRefresh
      const shouldRefreshProfiles = pendingProfileRefresh
      const shouldRefreshPayoutBatches = pendingPayoutBatchRefresh
      const shouldRefreshTrash = pendingTrashRefresh
      pendingWorkspaceRefresh = false
      pendingProfileRefresh = false
      pendingPayoutBatchRefresh = false
      pendingTrashRefresh = false
      void refreshSnapshot()
      void refreshTrajectories()
      if (shouldRefreshWorkspaces) {
        void refreshWorkspaces()
      }
      if (shouldRefreshProfiles) {
        void refreshWorkerProfiles()
      }
      if (shouldRefreshPayoutBatches) {
        void refreshPayoutBatches()
        void refreshWithdrawals()
      }
      if (shouldRefreshTrash) {
        void refreshTrashedTasks()
      }
    }, 280)
  }

  function connectSse(): void {
    if (!sseClient) {
      sseClient = new CrowdOSSseClient({
        onStateChange: (nextState) => {
          sseState.value = nextState
        },
        onEvent: (eventName, payload) => {
          if (eventName !== 'connected' && payload && typeof payload === 'object') {
            const p = payload as Partial<ServerEventPayload>
            const resolvedType = String(p.type ?? eventName)
            if (p.eventId || p.summary) {
              const entry: ServerEventPayload = {
                eventId: p.eventId ?? `evt-${Date.now()}`,
                type: resolvedType,
                timestamp: p.timestamp ?? Date.now(),
                summary: p.summary ?? eventName,
                data: (p.data as Record<string, unknown>) ?? {}
              }
              if (!recentEvents.value.some((e) => e.eventId === entry.eventId)) {
                recentEvents.value = [entry, ...recentEvents.value].slice(0, 80)
              }
            }
            const isWorkspaceEvt =
              eventName === 'WORKSPACE_UPDATED' || resolvedType === 'WORKSPACE_UPDATED'
            const isTierOrGoldEvt =
              eventName === 'WORKER_TIER_CHANGED' ||
              resolvedType === 'WORKER_TIER_CHANGED' ||
              eventName === 'GOLD_STANDARD_EVALUATED' ||
              resolvedType === 'GOLD_STANDARD_EVALUATED' ||
              eventName === 'APPEAL_RESOLVED' ||
              resolvedType === 'APPEAL_RESOLVED' ||
              eventName === 'PARTICIPANT_DELETED' ||
              resolvedType === 'PARTICIPANT_DELETED'
            const isAuthSettingsEvt =
              eventName === 'AUTH_SETTINGS_UPDATED' || resolvedType === 'AUTH_SETTINGS_UPDATED'
            if (isAuthSettingsEvt) {
              void checkAuth()
            }
            const isPayoutBatchEvt =
              eventName === 'PAYOUT_BATCH_CREATED' ||
              resolvedType === 'PAYOUT_BATCH_CREATED' ||
              eventName === 'PAYOUT_BATCH_APPROVED' ||
              resolvedType === 'PAYOUT_BATCH_APPROVED' ||
              eventName === 'PAYOUT_BATCH_PAID' ||
              resolvedType === 'PAYOUT_BATCH_PAID' ||
              eventName === 'PAYOUT_BATCH_RECEIPT_ATTACHED' ||
              resolvedType === 'PAYOUT_BATCH_RECEIPT_ATTACHED' ||
              eventName === 'WITHDRAWAL_CREATED' ||
              resolvedType === 'WITHDRAWAL_CREATED' ||
              eventName === 'WITHDRAWAL_REJECTED' ||
              resolvedType === 'WITHDRAWAL_REJECTED'
            const isTrashEvt =
              eventName === 'TASK_DELETED' ||
              resolvedType === 'TASK_DELETED' ||
              eventName === 'TASK_RESTORED' ||
              resolvedType === 'TASK_RESTORED' ||
              eventName === 'TASK_PURGED' ||
              resolvedType === 'TASK_PURGED'
            const isFieldAnnotationOrAppealEvt =
              eventName === 'SUBMISSION_ANNOTATED' ||
              resolvedType === 'SUBMISSION_ANNOTATED' ||
              eventName === 'SUBMISSION_APPEALED' ||
              resolvedType === 'SUBMISSION_APPEALED'
            scheduleDebouncedRefresh({
              workspaces: isWorkspaceEvt,
              profiles: isTierOrGoldEvt,
              payoutBatches: isPayoutBatchEvt,
              trash: isTrashEvt
            })
            if (isFieldAnnotationOrAppealEvt) {
              // Snapshot refresh already scheduled above; keeps annotations & appeals live
            }
          }
        }
      })
    }
    sseClient.connect()
  }

  function disconnectSse(): void {
    if (refreshTimer !== null) {
      window.clearTimeout(refreshTimer)
      refreshTimer = null
    }
    sseClient?.disconnect()
  }

  async function bootstrap(force = false): Promise<void> {
    if (initialized.value && !force) return
    applyThemeDom(theme.value)
    capturePasscodeFromUrl()

    let hadUrlWorkspace = false
    if (typeof window !== 'undefined') {
      try {
        const params = new URLSearchParams(window.location.search)
        hadUrlWorkspace = Boolean(
          (params.get('workspace') ?? params.get('workspaceId') ?? '').trim()
        )
      } catch {
        hadUrlWorkspace = false
      }
    }
    const resolvedWs = captureWorkspaceFromUrl()
    if (resolvedWs) {
      activeWorkspaceId.value = resolvedWs
    }

    setUnauthorizedListener(() => {
      authStatus.value = { ...authStatus.value, enabled: true, authenticated: false }
      authModalVisible.value = true
    })

    loading.value = true
    try {
      await ensureAutoSandboxSession(hadUrlWorkspace)
      const authed = await checkAuth()
      if (!authed) {
        return
      }
      await Promise.all([
        refreshSnapshot(),
        refreshAlgorithms(),
        refreshPrivacy(),
        refreshTrajectories(),
        refreshNetworkInfo(),
        refreshCampaigns(),
        refreshWorkerProfiles(),
        refreshExperimentRuns(),
        refreshFormTemplates(),
        refreshWorkspaces(),
        refreshMediaStorageStatus(),
        refreshPayoutBatches(),
        refreshTrashedTasks(),
        refreshWithdrawals(),
        refreshPayoutGateways()
      ])
      initialized.value = true
      connectSse()
    } finally {
      loading.value = false
    }
  }

  async function selectAlgorithm(algorithm: string): Promise<void> {
    const res = await crowdosApi.setActiveAlgorithm(algorithm)
    activeAlgorithm.value = res.activeAlgorithm
    algorithms.value = algorithms.value.map((entry) => ({
      ...entry,
      active: entry.name === res.activeAlgorithm
    }))
    await refreshSnapshot()
  }

  async function loadPreset(req: HybridPresetRequest): Promise<void> {
    const snap = await crowdosApi.loadPreset(req)
    applySnapshot(snap)
    await Promise.all([refreshPrivacy(), refreshTrajectories()])
  }

  async function dispatchTasks(req: DispatchRequest = {}): Promise<DispatchResponse> {
    const res = await crowdosApi.dispatchTasks(req)
    lastDispatchDiagnostics.value = res.unassignedDiagnostics ?? []
    await refreshSnapshot()
    return res
  }

  async function archiveAndStartNewCampaign(
    req: ArchiveCampaignRequest = {}
  ): Promise<ArchiveCampaignResponse> {
    const res = await crowdosApi.archiveAndNewCampaign(req)
    if (res.snapshot) {
      applySnapshot(res.snapshot)
    }
    if (res.activeCampaign) {
      activeCampaign.value = res.activeCampaign
    }
    lastDispatchDiagnostics.value = []
    trajectories.value = []
    await Promise.all([refreshCampaigns(), refreshWorkerProfiles(), refreshPrivacy()])
    return res
  }

  async function hybridStep(req: HybridStepRequest = {}): Promise<HybridStepResponse> {
    const res = await crowdosApi.hybridStep(req)
    if (res.snapshot) {
      applySnapshot(res.snapshot)
    }
    await refreshTrajectories()
    return res
  }

  async function resetSystem(): Promise<void> {
    const snap = await crowdosApi.resetSystem()
    applySnapshot(snap)
    trajectories.value = []
    await refreshPrivacy()
  }

  async function deleteParticipant(
    participantId: string,
    purgeProfile = false
  ): Promise<DeleteParticipantResponse> {
    const res = await crowdosApi.deleteParticipant(participantId, purgeProfile)
    await Promise.all([refreshSnapshot(), refreshTrajectories(), refreshWorkerProfiles()])
    return res
  }

  async function updateTask(taskId: string, payload: UpdateTaskRequest): Promise<LiveTaskView> {
    const updated = await crowdosApi.updateTask(taskId, payload)
    await refreshSnapshot()
    return updated
  }

  async function batchTaskAction(payload: BatchTaskActionRequest): Promise<BatchTaskActionResponse> {
    const res = await crowdosApi.batchTaskAction(payload)
    await refreshSnapshot()
    return res
  }

  async function updateAuthSettings(payload: AuthSettingsRequest): Promise<AuthStatusResponse> {
    const status = await crowdosApi.updateAuthSettings(payload)
    authStatus.value = status
    return status
  }

  async function seedDemoScene(): Promise<DemoSeedResponse> {
    const res = await crowdosApi.seedDemoScene()
    if (res.snapshot) {
      applySnapshot(res.snapshot)
    }
    await Promise.all([refreshTrajectories(), refreshWorkerProfiles()])
    return res
  }

  async function clearDemoData(payload: DemoClearRequest = { clearAll: true }): Promise<DemoClearResponse> {
    const res = await crowdosApi.clearDemoData(payload)
    if (res.snapshot) {
      applySnapshot(res.snapshot)
    }
    lastDispatchDiagnostics.value = []
    await Promise.all([refreshTrajectories(), refreshWorkerProfiles()])
    return res
  }

  // Ensure initial theme class is applied immediately
  applyThemeDom(theme.value)

  return {
    theme,
    campus,
    baseMap,
    sidebarCollapsed,
    activeOpsSection,
    createTaskDrawerTrigger,
    campusConfig,
    versionTag,
    sseState,
    loading,
    initialized,
    lastError,
    authStatus,
    authModalVisible,
    currentUser,
    currentUserRole,
    isAdmin,
    canPublishTask,
    canManageTask,
    isAutoSandbox,
    isAuthSettingsLocked,
    isGuestSandboxWorkspace,
    sandboxStatus,
    trashedTasks,
    trashedTaskCount,
    withdrawals,
    pendingWithdrawalCount,
    payoutGateways,
    researchEnabled,
    hasStoredPasscode: computed(() => Boolean(getStoredPasscode())),
    hasStoredJwt: computed(() => Boolean(getStoredJwtToken())),
    health,
    tasks,
    participants,
    assignments,
    leaderboard,
    recentEvents,
    algorithms,
    activeAlgorithm,
    privacyConfig,
    trajectories,
    networkInfo,
    campaigns,
    activeCampaign,
    workerProfiles,
    experimentRuns,
    formTemplates,
    workspaces,
    activeWorkspaceId,
    mediaStorageStatus,
    payoutBatches,
    lastDispatchDiagnostics,
    crowdBotOpen,
    crowdBotDraftPrompt,
    activeTaskCount,
    humanWorkerCount,
    virtualWorkerCount,
    setTheme,
    toggleTheme,
    setSidebarCollapsed,
    toggleSidebar,
    setActiveOpsSection,
    requestOpenCreateTask,
    setCampus,
    setBaseMap,
    canvasToLatLng,
    latLngToCanvas,
    checkAuth,
    unlockWithPasscode,
    applyJwtLogin,
    logoutAccount,
    bootstrap,
    connectSse,
    disconnectSse,
    refreshSnapshot,
    refreshAlgorithms,
    refreshPrivacy,
    refreshTrajectories,
    refreshNetworkInfo,
    refreshCampaigns,
    refreshWorkerProfiles,
    refreshExperimentRuns,
    refreshFormTemplates,
    refreshWorkspaces,
    switchWorkspace,
    refreshMediaStorageStatus,
    refreshPayoutBatches,
    refreshSandboxStatus,
    resetGuestSandbox,
    refreshTrashedTasks,
    refreshWithdrawals,
    refreshPayoutGateways,
    openCrowdBotWithPrompt,
    closeCrowdBot,
    consumeCrowdBotDraftPrompt,
    selectAlgorithm,
    loadPreset,
    dispatchTasks,
    archiveAndStartNewCampaign,
    hybridStep,
    resetSystem,
    deleteParticipant,
    updateTask,
    batchTaskAction,
    updateAuthSettings,
    seedDemoScene,
    clearDemoData
  }
})
