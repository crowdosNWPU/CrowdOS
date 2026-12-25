import type {
  ActiveAlgorithmResponse,
  AgentChatRequest,
  AgentChatResponse,
  AgentStatusResponse,
  AiReviewResult,
  AlgorithmListResponse,
  AllTrajectoriesResponse,
  ApiErrorPayload,
  AppApiKeyView,
  ApprovePayoutBatchRequest,
  ArchiveCampaignRequest,
  ArchiveCampaignResponse,
  AttachPayoutReceiptRequest,
  AuditLogQueryParams,
  AuditLogRecord,
  AuthLoginResponse,
  AuthSettingsRequest,
  AuthStatusResponse,
  AutoBundleRequest,
  BatchReviewRequest,
  BatchReviewResponse,
  BatchTaskActionRequest,
  BatchTaskActionResponse,
  BenchmarkRunRequest,
  BenchmarkRunResponse,
  BulkImportRequest,
  BulkImportResponse,
  CampaignDetail,
  CampaignSummary,
  ClaimBundleRequest,
  CloseTaskRequest,
  CreateApiKeyRequest,
  CreateApiKeyResponse,
  CreatePayoutBatchRequest,
  CreateScheduleRequest,
  CreateTaskRequest,
  CreateWithdrawalRequest,
  CreateWorkspaceRequest,
  DatasetExportFormat,
  DatasetImportRequest,
  DatasetImportResponse,
  DatasetSummary,
  DecomposeTaskResponse,
  DeleteParticipantResponse,
  DeleteTaskResponse,
  DemoClearRequest,
  DemoClearResponse,
  DemoSeedResponse,
  DispatchRequest,
  DispatchResponse,
  EvaluateTaskRequest,
  EvaluateTaskResponse,
  ExecutePayoutBatchRequest,
  ExecutePayoutBatchResponse,
  ExperimentAnalysisRequest,
  ExperimentAnalysisResponse,
  ExperimentRunRecord,
  FormTemplate,
  HybridPresetRequest,
  HybridSpawnRequest,
  HybridStepRequest,
  HybridStepResponse,
  IncentiveEvaluateRequest,
  IncentiveEvaluateResponse,
  InterruptTaskRequest,
  InterruptTaskResponse,
  LiveParticipantView,
  LiveTaskView,
  ManualAssignRequest,
  MarkPayoutBatchPaidRequest,
  MediaItemView,
  MediaStorageStatusView,
  MediaUploadRequest,
  NetworkInfoResponse,
  ParameterSweepRequest,
  ParameterSweepResponse,
  ParticipantTrajectoryResponse,
  PayoutBatchRecord,
  PayoutCsvTemplate,
  PayoutGatewayView,
  PolygonDecomposeRequest,
  PolylineDecomposeRequest,
  PrivacyConfigRequest,
  PrivacyConfigResponse,
  PrivacyTradeoffRequest,
  PrivacyTradeoffResponse,
  PurgeTaskResponse,
  RegisterParticipantRequest,
  RejectWithdrawalRequest,
  ResolveAppealRequest,
  ReusableDataCandidate,
  ReuseDataRequest,
  SandboxSessionRequest,
  SandboxSessionResponse,
  SandboxStatusResponse,
  SaveAnnotationsRequest,
  SensorIngestRequest,
  SensorIngestResult,
  SensorSummary,
  ServerEventPayload,
  SettleTaskRequest,
  SlaSweepResponse,
  SpatialHeatmapResponse,
  SseConnectionState,
  SubmissionAckResponse,
  SubmissionReviewRecord,
  SubmissionReviewRequest,
  SubmitAppealRequest,
  SubmitDataRequest,
  SystemHealthResponse,
  SystemSnapshotResponse,
  TaskBundleRecord,
  TaskGroupRecord,
  TaskScheduleRecord,
  TaskSubmission,
  TrajectoryPointRequest,
  TrajectoryReportResponse,
  UpdateParticipantRequest,
  UpdatePayoutProfileRequest,
  UpdateTaskRequest,
  UserAccountView,
  VlmConfigUpdateRequest,
  VlmConfigView,
  WebhookDeliveryRecord,
  WebhookUpsertRequest,
  WebhookView,
  WithdrawalRequestView,
  WorkerAssignmentsResponse,
  WorkerClaimRequest,
  WorkerPayoutProfileView,
  WorkerProfileResponse,
  WorkerRespondRequest,
  WorkerWalletView,
  WorkspaceRecord
} from '@/types/crowdos'

const PASSCODE_STORAGE_KEY = 'crowdos_passcode'
const JWT_TOKEN_STORAGE_KEY = 'crowdos_jwt_token'
const WORKSPACE_STORAGE_KEY = 'crowdos_active_workspace'
const API_KEY_STORAGE_KEY = 'crowdos_api_key'
const DEFAULT_PASSCODE_HEADER = 'X-CrowdOS-Passcode'
const DEFAULT_PASSCODE_QUERY = 'passcode'
const WORKSPACE_HEADER = 'X-CrowdOS-Workspace'
const API_KEY_HEADER = 'X-CrowdOS-Api-Key'

export const SSE_NAMED_EVENTS = [
  'connected',
  'crowdos-event',
  'event',
  'TASK_CREATED',
  'TASK_UPDATED',
  'TASK_DELETED',
  'PARTICIPANT_REGISTERED',
  'PARTICIPANT_UPDATED',
  'PARTICIPANT_DELETED',
  'PARTICIPANT_RECHARGED',
  'AUTH_SETTINGS_UPDATED',
  'ALGORITHM_CHANGED',
  'TASKS_DISPATCHED',
  'SUBMISSION_RECEIVED',
  'MEDIA_UPLOADED',
  'TRAJECTORY_UPDATED',
  'TRO_EVALUATED',
  'REWARDS_SETTLED',
  'SENSOR_INGESTED',
  'PRESET_LOADED',
  'DATASET_IMPORTED',
  'VIRTUAL_WORKERS_SPAWNED',
  'HYBRID_STEP',
  'HYBRID_STEP_EXECUTED',
  'SYSTEM_RESET',
  'BENCHMARK_COMPLETED',
  'PARAMETER_SWEEP_COMPLETED',
  'PRIVACY_CONFIG_UPDATED',
  'INCENTIVE_EVALUATED',
  'TASK_MANUALLY_ASSIGNED',
  'TASK_CLAIMED',
  'ASSIGNMENT_ACCEPTED',
  'ASSIGNMENT_DECLINED',
  'SUBMISSION_REVIEWED',
  'TASK_SETTLED',
  'TASK_CLOSED',
  'CAMPAIGN_ARCHIVED',
  'EXPERIMENT_RECORDED',
  'AI_REVIEW_COMPLETED',
  'TASK_GROUP_CREATED',
  'SCHEDULE_TRIGGERED',
  'DATA_REUSED',
  'BUNDLE_CREATED',
  'BUNDLE_CLAIMED',
  'TASK_INTERRUPTED',
  'TASK_REASSIGNED',
  'WORKSPACE_UPDATED',
  'WORKER_TIER_CHANGED',
  'GOLD_STANDARD_EVALUATED',
  'SUBMISSION_ANNOTATED',
  'SUBMISSION_APPEALED',
  'APPEAL_RESOLVED',
  'PAYOUT_BATCH_CREATED',
  'PAYOUT_BATCH_APPROVED',
  'PAYOUT_BATCH_PAID',
  'PAYOUT_BATCH_RECEIPT_ATTACHED',
  'TASK_RESTORED',
  'TASK_PURGED',
  'PAYOUT_PROFILE_UPDATED',
  'WITHDRAWAL_CREATED',
  'WITHDRAWAL_REJECTED',
  'AUDIT_LOG_RECORDED'
] as const

export class ApiError extends Error {
  public readonly status: number
  public readonly error: string
  public readonly payload?: ApiErrorPayload

  constructor(status: number, message: string, error = 'Error', payload?: ApiErrorPayload) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.error = error
    this.payload = payload
  }
}

let activePasscode = ''
let activeJwtToken = ''
let activeWorkspaceId = ''
let activeApiKey = ''
let passcodeHeaderName = DEFAULT_PASSCODE_HEADER
let passcodeQueryParamName = DEFAULT_PASSCODE_QUERY
let unauthorizedListener: (() => void) | null = null

export function getActiveWorkspaceId(): string {
  if (activeWorkspaceId) return activeWorkspaceId
  try {
    const saved = localStorage.getItem(WORKSPACE_STORAGE_KEY)
    if (saved && saved.trim()) {
      activeWorkspaceId = saved.trim()
      return activeWorkspaceId
    }
  } catch {
    // Ignore storage access errors
  }
  return ''
}

export function setActiveWorkspaceId(workspaceId: string): void {
  activeWorkspaceId = workspaceId.trim()
  try {
    if (activeWorkspaceId) {
      localStorage.setItem(WORKSPACE_STORAGE_KEY, activeWorkspaceId)
    } else {
      localStorage.removeItem(WORKSPACE_STORAGE_KEY)
    }
  } catch {
    // Ignore storage quota errors
  }
}

export function getStoredApiKey(): string {
  if (activeApiKey) return activeApiKey
  try {
    const saved = sessionStorage.getItem(API_KEY_STORAGE_KEY)
    if (saved && saved.trim()) {
      activeApiKey = saved.trim()
      return activeApiKey
    }
  } catch {
    // Ignore restricted sessionStorage environments
  }
  return ''
}

export function setStoredApiKey(apiKey: string): void {
  activeApiKey = apiKey.trim()
  try {
    if (activeApiKey) {
      sessionStorage.setItem(API_KEY_STORAGE_KEY, activeApiKey)
    } else {
      sessionStorage.removeItem(API_KEY_STORAGE_KEY)
    }
  } catch {
    // Ignore storage quota errors
  }
}

export function getStoredJwtToken(): string {
  if (activeJwtToken) return activeJwtToken
  try {
    const saved = localStorage.getItem(JWT_TOKEN_STORAGE_KEY)
    if (saved && saved.trim()) {
      activeJwtToken = saved.trim()
      return activeJwtToken
    }
  } catch {
    // Ignore storage access errors
  }
  return ''
}

export function setStoredJwtToken(token: string): void {
  activeJwtToken = token.trim()
  try {
    if (activeJwtToken) {
      localStorage.setItem(JWT_TOKEN_STORAGE_KEY, activeJwtToken)
    } else {
      localStorage.removeItem(JWT_TOKEN_STORAGE_KEY)
    }
  } catch {
    // Ignore storage quota errors
  }
}

export function setUnauthorizedListener(listener: (() => void) | null): void {
  unauthorizedListener = listener
}

export function configurePasscodeTransport(headerName?: string, queryParamName?: string): void {
  if (headerName && headerName.trim()) {
    passcodeHeaderName = headerName.trim()
  }
  if (queryParamName && queryParamName.trim()) {
    passcodeQueryParamName = queryParamName.trim()
  }
}

export function getStoredPasscode(): string {
  if (activePasscode) {
    return activePasscode
  }
  try {
    const saved = sessionStorage.getItem(PASSCODE_STORAGE_KEY)
    if (saved && saved.trim()) {
      activePasscode = saved.trim()
      return activePasscode
    }
  } catch {
    // Ignore restricted sessionStorage environments
  }
  return ''
}

export function setStoredPasscode(code: string): void {
  activePasscode = code.trim()
  try {
    if (activePasscode) {
      sessionStorage.setItem(PASSCODE_STORAGE_KEY, activePasscode)
    } else {
      sessionStorage.removeItem(PASSCODE_STORAGE_KEY)
    }
  } catch {
    // Ignore storage quota errors
  }
}

export function captureWorkspaceFromUrl(): string {
  if (typeof window === 'undefined') {
    return ''
  }
  try {
    const params = new URLSearchParams(window.location.search)
    const fromUrl = params.get('workspace') ?? params.get('workspaceId')
    if (fromUrl && fromUrl.trim()) {
      const cleaned = fromUrl.trim()
      setActiveWorkspaceId(cleaned)
      return cleaned
    }
  } catch {
    // Ignore URL parse errors
  }
  return getActiveWorkspaceId()
}

export function capturePasscodeFromUrl(): string {
  if (typeof window === 'undefined') {
    return ''
  }
  try {
    const params = new URLSearchParams(window.location.search)
    const fromUrl = params.get(passcodeQueryParamName) ?? params.get(DEFAULT_PASSCODE_QUERY)
    if (fromUrl && fromUrl.trim()) {
      setStoredPasscode(fromUrl.trim())
      params.delete(passcodeQueryParamName)
      params.delete(DEFAULT_PASSCODE_QUERY)
      const qs = params.toString()
      const cleanUrl = window.location.pathname + (qs ? `?${qs}` : '') + (window.location.hash || '')
      window.history.replaceState(null, '', cleanUrl)
      return activePasscode
    }
  } catch {
    // Ignore URL parse errors
  }
  return getStoredPasscode()
}

export function withPasscodeQuery(url: string): string {
  if (!url) return ''
  let out = url
  const token = getStoredJwtToken()
  if (token) {
    const sep = out.includes('?') ? '&' : '?'
    out = `${out}${sep}token=${encodeURIComponent(token)}`
  }
  const code = getStoredPasscode()
  if (code) {
    const sep = out.includes('?') ? '&' : '?'
    out = `${out}${sep}${encodeURIComponent(passcodeQueryParamName)}=${encodeURIComponent(code)}`
  }
  return out
}

export interface ApiRequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  headers?: Record<string, string>
  signal?: AbortSignal
  suppressAuthCallback?: boolean
}

export async function apiRequest<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  const method = options.method ?? 'GET'
  const headers: Record<string, string> = {
    Accept: 'application/json',
    ...options.headers
  }

  const token = getStoredJwtToken()
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const code = getStoredPasscode()
  if (code) {
    headers[passcodeHeaderName] = code
  }

  const workspaceId = getActiveWorkspaceId()
  if (workspaceId && !headers[WORKSPACE_HEADER]) {
    headers[WORKSPACE_HEADER] = workspaceId
  }

  const apiKey = getStoredApiKey()
  if (apiKey && !headers[API_KEY_HEADER]) {
    headers[API_KEY_HEADER] = apiKey
  }

  let body: BodyInit | undefined
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json; charset=UTF-8'
    body = JSON.stringify(options.body)
  }

  const response = await fetch(path, {
    method,
    headers,
    body,
    signal: options.signal
  })

  if (response.status === 401 && !options.suppressAuthCallback && unauthorizedListener) {
    unauthorizedListener()
  }

  const text = await response.text()
  let parsed: unknown = null
  if (text) {
    try {
      parsed = JSON.parse(text)
    } catch {
      parsed = null
    }
  }

  if (!response.ok) {
    const errPayload = (parsed && typeof parsed === 'object' ? parsed : undefined) as
      | ApiErrorPayload
      | undefined
    const msg =
      errPayload?.message ||
      (text && text.length < 300 ? text : `HTTP ${response.status} ${response.statusText}`)
    throw new ApiError(response.status, msg, errPayload?.error || response.statusText, errPayload)
  }

  return parsed as T
}

export const crowdosApi = {
  // System & Auth
  getHealth: () => apiRequest<SystemHealthResponse>('/api/v1/system/health'),
  getSnapshot: () => apiRequest<SystemSnapshotResponse>('/api/v1/system/snapshot'),
  getNetworkInfo: () => apiRequest<NetworkInfoResponse>('/api/v1/system/network-info'),
  getFieldAccessInfo: () => apiRequest<NetworkInfoResponse>('/api/v1/system/network-info'),
  getQrSvgUrl: (targetUrl: string) =>
    withPasscodeQuery(`/api/v1/system/qr.svg?text=${encodeURIComponent(targetUrl)}`),
  getAuthStatus: () =>
    apiRequest<AuthStatusResponse>('/api/v1/auth/status', { suppressAuthCallback: true }),
  getOpenApiSpec: () => apiRequest<Record<string, unknown>>('/api/v1/openapi.json'),

  // Algorithms
  listAlgorithms: () => apiRequest<AlgorithmListResponse>('/api/v1/algorithms'),
  getActiveAlgorithm: () => apiRequest<ActiveAlgorithmResponse>('/api/v1/algorithms/active'),
  setActiveAlgorithm: (algorithm: string) =>
    apiRequest<ActiveAlgorithmResponse>('/api/v1/algorithms/active', {
      method: 'PUT',
      body: { algorithm }
    }),

  // Tasks & M9 Field Ops Closed-Loop
  listTasks: () => apiRequest<LiveTaskView[]>('/api/v1/tasks'),
  listOpenTasks: (participantId?: string) => {
    const qs = participantId ? `?participantId=${encodeURIComponent(participantId)}` : ''
    return apiRequest<LiveTaskView[]>(`/api/v1/tasks/open${qs}`)
  },
  getTask: (taskId: string) => apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}`),
  createTask: (request: CreateTaskRequest) =>
    apiRequest<LiveTaskView>('/api/v1/tasks', {
      method: 'POST',
      body: request
    }),
  deleteTask: (taskId: string, options?: { force?: boolean; reason?: string }) => {
    const query = new URLSearchParams()
    if (options?.force) query.set('force', 'true')
    if (options?.reason && options.reason.trim()) query.set('reason', options.reason.trim())
    const qs = query.toString()
    return apiRequest<DeleteTaskResponse>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}${qs ? `?${qs}` : ''}`,
      { method: 'DELETE' }
    )
  },
  listTaskTrash: () => apiRequest<LiveTaskView[]>('/api/v1/tasks/trash'),
  restoreTask: (taskId: string) =>
    apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}/restore`, {
      method: 'POST'
    }),
  purgeTask: (taskId: string) =>
    apiRequest<PurgeTaskResponse>(`/api/v1/tasks/${encodeURIComponent(taskId)}/purge`, {
      method: 'DELETE'
    }),
  dispatchTasks: (request: DispatchRequest = {}) =>
    apiRequest<DispatchResponse>('/api/v1/tasks/dispatch', {
      method: 'POST',
      body: request
    }),
  dispatch: (request: DispatchRequest = {}) =>
    apiRequest<DispatchResponse>('/api/v1/tasks/dispatch', {
      method: 'POST',
      body: request
    }),
  manualAssign: (taskId: string, request: ManualAssignRequest) =>
    apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}/assign-manual`, {
      method: 'POST',
      body: request
    }),
  claimTask: (taskId: string, request: WorkerClaimRequest) =>
    apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}/claim`, {
      method: 'POST',
      body: request
    }),
  respondToAssignment: (taskId: string, request: WorkerRespondRequest) =>
    apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}/respond`, {
      method: 'POST',
      body: request
    }),
  reviewSubmission: (
    taskId: string,
    submissionId: string,
    request: SubmissionReviewRequest
  ) =>
    apiRequest<SubmissionReviewRecord>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/review`,
      { method: 'POST', body: request }
    ),
  evaluateTask: (taskId: string, request: EvaluateTaskRequest = {}) =>
    apiRequest<EvaluateTaskResponse>(`/api/v1/tasks/${encodeURIComponent(taskId)}/evaluate`, {
      method: 'POST',
      body: request
    }),
  settleTask: (taskId: string, request: SettleTaskRequest = {}) =>
    apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}/settle`, {
      method: 'POST',
      body: request
    }),
  closeTask: (taskId: string, request: CloseTaskRequest = {}) =>
    apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}/close`, {
      method: 'POST',
      body: request
    }),
  submitTaskData: (taskId: string, request: SubmitDataRequest) =>
    apiRequest<SubmissionAckResponse>(`/api/v1/tasks/${encodeURIComponent(taskId)}/submissions`, {
      method: 'POST',
      body: request
    }),

  // Campaigns, Permanent Worker Profiles & Experiment History (M9)
  listCampaigns: () => apiRequest<CampaignSummary[]>('/api/v1/campaigns'),
  getCampaign: (campaignId: string) =>
    apiRequest<CampaignDetail>(`/api/v1/campaigns/${encodeURIComponent(campaignId)}`),
  archiveAndNewCampaign: (request: ArchiveCampaignRequest = {}) =>
    apiRequest<ArchiveCampaignResponse>('/api/v1/campaigns/archive-and-new', {
      method: 'POST',
      body: request
    }),
  listWorkerProfiles: () => apiRequest<WorkerProfileResponse[]>('/api/v1/worker-profiles'),
  listExperimentRuns: (
    params: { campaignId?: string; kind?: string; limit?: number } = {}
  ) => {
    const query = new URLSearchParams()
    if (params.campaignId) query.set('campaignId', params.campaignId)
    if (params.kind) query.set('kind', params.kind)
    if (params.limit !== undefined) query.set('limit', String(params.limit))
    const qs = query.toString()
    return apiRequest<ExperimentRunRecord[]>(`/api/v1/experiments/history${qs ? `?${qs}` : ''}`)
  },

  // Participants & Sensors
  listParticipants: () => apiRequest<LiveParticipantView[]>('/api/v1/participants'),
  getParticipant: (id: string) =>
    apiRequest<LiveParticipantView>(`/api/v1/participants/${encodeURIComponent(id)}`),
  registerParticipant: (request: RegisterParticipantRequest) =>
    apiRequest<LiveParticipantView>('/api/v1/participants', {
      method: 'POST',
      body: request
    }),
  updateParticipant: (id: string, request: UpdateParticipantRequest) =>
    apiRequest<LiveParticipantView>(`/api/v1/participants/${encodeURIComponent(id)}`, {
      method: 'PUT',
      body: request
    }),
  updateParticipantLocation: (id: string, x: number, y: number) =>
    apiRequest<LiveParticipantView>(`/api/v1/participants/${encodeURIComponent(id)}`, {
      method: 'PUT',
      body: { x, y }
    }),
  rechargeParticipant: (id: string, targetBattery = 100) =>
    apiRequest<LiveParticipantView>(`/api/v1/participants/${encodeURIComponent(id)}/recharge`, {
      method: 'POST',
      body: { targetBattery }
    }),
  getWorkerAssignments: (id: string) =>
    apiRequest<WorkerAssignmentsResponse>(
      `/api/v1/participants/${encodeURIComponent(id)}/assignments`
    ),
  ingestSensor: (request: SensorIngestRequest) =>
    apiRequest<SensorIngestResult>('/api/v1/sensors/ingest', {
      method: 'POST',
      body: request
    }),
  getSensorSummary: (deviceId: string, sensorType: string, from?: number, to?: number) => {
    const params = new URLSearchParams({ sensorType })
    if (from !== undefined) params.set('from', String(from))
    if (to !== undefined) params.set('to', String(to))
    return apiRequest<SensorSummary>(
      `/api/v1/sensors/${encodeURIComponent(deviceId)}/summary?${params.toString()}`
    )
  },

  // Hybrid Simulation
  loadPreset: (request: HybridPresetRequest = {}) =>
    apiRequest<SystemSnapshotResponse>('/api/v1/hybrid/preset', {
      method: 'POST',
      body: request
    }),
  spawnWorkers: (request: HybridSpawnRequest = {}) =>
    apiRequest<LiveParticipantView[]>('/api/v1/hybrid/spawn', {
      method: 'POST',
      body: request
    }),
  addSimulatedWorkers: (request: HybridSpawnRequest = {}) =>
    apiRequest<LiveParticipantView[]>('/api/v1/hybrid/spawn', {
      method: 'POST',
      body: request
    }),
  hybridStep: (request: HybridStepRequest = {}) =>
    apiRequest<HybridStepResponse>('/api/v1/hybrid/step', {
      method: 'POST',
      body: request
    }),
  simulateRound: (request: HybridStepRequest = {}) =>
    apiRequest<HybridStepResponse>('/api/v1/hybrid/step', {
      method: 'POST',
      body: request
    }),
  resetSystem: () =>
    apiRequest<SystemSnapshotResponse>('/api/v1/hybrid/reset', {
      method: 'POST'
    }),

  // Research: Datasets, Benchmark, Sweep & Publication Export Helpers
  listDatasets: () => apiRequest<DatasetSummary[]>('/api/v1/datasets'),
  importDataset: (request: DatasetImportRequest) =>
    apiRequest<DatasetImportResponse>('/api/v1/datasets/import', {
      method: 'POST',
      body: request
    }),
  importRealDataset: (request: DatasetImportRequest) =>
    apiRequest<DatasetImportResponse>('/api/v1/datasets/import', {
      method: 'POST',
      body: request
    }),
  runBenchmark: (request: BenchmarkRunRequest = {}) =>
    apiRequest<BenchmarkRunResponse>('/api/v1/benchmark/run', {
      method: 'POST',
      body: request
    }),
  runParameterSweep: (request: ParameterSweepRequest) =>
    apiRequest<ParameterSweepResponse>('/api/v1/experiments/sweep', {
      method: 'POST',
      body: request
    }),
  runSweep: (request: ParameterSweepRequest) =>
    apiRequest<ParameterSweepResponse>('/api/v1/experiments/sweep', {
      method: 'POST',
      body: request
    }),
  exportLatex: (
    result: Pick<BenchmarkRunResponse, 'latex'> | Pick<ParameterSweepResponse, 'latex' | 'latexByMetric'>,
    metric?: string
  ): string => {
    if (metric && 'latexByMetric' in result && result.latexByMetric?.[metric]) {
      return result.latexByMetric[metric]
    }
    return result.latex ?? ''
  },
  exportBibtex: (result: Pick<BenchmarkRunResponse, 'bibtex'> | Pick<ParameterSweepResponse, 'bibtex'>): string =>
    result.bibtex ?? '',
  exportSvg: (
    result:
      | Pick<BenchmarkRunResponse, 'svg'>
      | Pick<ParameterSweepResponse, 'svg' | 'svgByMetric'>
      | Pick<PrivacyTradeoffResponse, 'svg'>
      | Pick<IncentiveEvaluateResponse, 'svg'>,
    metric?: string
  ): string => {
    if (metric && 'svgByMetric' in result && result.svgByMetric?.[metric]) {
      return result.svgByMetric[metric]
    }
    return result.svg ?? ''
  },

  // Privacy & Incentives
  getPrivacyConfig: () => apiRequest<PrivacyConfigResponse>('/api/v1/privacy/config'),
  getGeoDpConfig: () => apiRequest<PrivacyConfigResponse>('/api/v1/privacy/config'),
  updatePrivacyConfig: (request: PrivacyConfigRequest) =>
    apiRequest<PrivacyConfigResponse>('/api/v1/privacy/config', {
      method: 'PUT',
      body: request
    }),
  updateGeoDpConfig: (request: PrivacyConfigRequest) =>
    apiRequest<PrivacyConfigResponse>('/api/v1/privacy/config', {
      method: 'PUT',
      body: request
    }),
  evaluatePrivacyTradeoff: (request: PrivacyTradeoffRequest = {}) =>
    apiRequest<PrivacyTradeoffResponse>('/api/v1/privacy/tradeoff', {
      method: 'POST',
      body: request
    }),
  runPrivacyTradeoff: (request: PrivacyTradeoffRequest = {}) =>
    apiRequest<PrivacyTradeoffResponse>('/api/v1/privacy/tradeoff', {
      method: 'POST',
      body: request
    }),
  evaluateIncentives: (request: IncentiveEvaluateRequest = {}) =>
    apiRequest<IncentiveEvaluateResponse>('/api/v1/incentives/evaluate', {
      method: 'POST',
      body: request
    }),
  runIncentiveAudit: (request: IncentiveEvaluateRequest = {}) =>
    apiRequest<IncentiveEvaluateResponse>('/api/v1/incentives/evaluate', {
      method: 'POST',
      body: request
    }),

  // Field Deployment: Media & Trajectories
  uploadMedia: (request: MediaUploadRequest) =>
    apiRequest<MediaItemView>('/api/v1/media/upload', {
      method: 'POST',
      body: request
    }),
  getMediaUrl: (mediaId: string) =>
    withPasscodeQuery(`/api/v1/media/${encodeURIComponent(mediaId)}`),
  listMedia: (params: { taskId?: string; participantId?: string; limit?: number } = {}) => {
    const query = new URLSearchParams()
    if (params.taskId) query.set('taskId', params.taskId)
    if (params.participantId) query.set('participantId', params.participantId)
    if (params.limit !== undefined) query.set('limit', String(params.limit))
    const qs = query.toString()
    return apiRequest<MediaItemView[]>(`/api/v1/media${qs ? `?${qs}` : ''}`)
  },
  recordTrajectory: (participantId: string, request: TrajectoryPointRequest) =>
    apiRequest<TrajectoryReportResponse>(
      `/api/v1/participants/${encodeURIComponent(participantId)}/trajectory`,
      { method: 'POST', body: request }
    ),
  getParticipantTrajectory: (participantId: string, limit = 200) =>
    apiRequest<ParticipantTrajectoryResponse>(
      `/api/v1/participants/${encodeURIComponent(participantId)}/trajectory?limit=${limit}`
    ),
  getAllTrajectories: (limitPerParticipant = 200) =>
    apiRequest<AllTrajectoriesResponse>(
      `/api/v1/trajectories?limitPerParticipant=${limitPerParticipant}`
    ),
  listTrajectories: (limitPerParticipant = 200) =>
    apiRequest<AllTrajectoriesResponse>(
      `/api/v1/trajectories?limitPerParticipant=${limitPerParticipant}`
    ),

  // AI Agent / CrowdBot & Paper Analysis
  getAgentStatus: () => apiRequest<AgentStatusResponse>('/api/v1/agent/status'),
  agentChat: (request: AgentChatRequest) => {
    const payload = {
      ...request,
      prompt: request.prompt ?? request.message ?? '',
      baseUrl: request.baseUrl ?? request.llmConfig?.baseUrl,
      apiKey: request.apiKey ?? request.llmConfig?.apiKey,
      model: request.model ?? request.llmConfig?.model
    }
    return apiRequest<AgentChatResponse>('/api/v1/agent/chat', {
      method: 'POST',
      body: payload
    })
  },
  chatWithAgent: (request: AgentChatRequest) => {
    const payload = {
      ...request,
      prompt: request.prompt ?? request.message ?? '',
      baseUrl: request.baseUrl ?? request.llmConfig?.baseUrl,
      apiKey: request.apiKey ?? request.llmConfig?.apiKey,
      model: request.model ?? request.llmConfig?.model
    }
    return apiRequest<AgentChatResponse>('/api/v1/agent/chat', {
      method: 'POST',
      body: payload
    })
  },
  resetAgentSession: (sessionId?: string) =>
    apiRequest<AgentStatusResponse>('/api/v1/agent/reset', {
      method: 'POST',
      body: sessionId ? { sessionId } : {}
    }),
  analyzeExperiment: (request: ExperimentAnalysisRequest = {}) =>
    apiRequest<ExperimentAnalysisResponse>('/api/v1/agent/analyze-experiment', {
      method: 'POST',
      body: request
    }),
  generatePaperConclusion: (request: ExperimentAnalysisRequest = {}) =>
    apiRequest<ExperimentAnalysisResponse>('/api/v1/agent/analyze-experiment', {
      method: 'POST',
      body: request
    }),

  // v1.3.0 Form Templates
  listFormTemplates: () => apiRequest<FormTemplate[]>('/api/v1/form-templates'),
  getFormTemplate: (templateId: string) =>
    apiRequest<FormTemplate>(`/api/v1/form-templates/${encodeURIComponent(templateId)}`),
  createFormTemplate: (template: Partial<FormTemplate>) =>
    apiRequest<FormTemplate>('/api/v1/form-templates', {
      method: 'POST',
      body: template
    }),
  updateFormTemplate: (templateId: string, template: Partial<FormTemplate>) =>
    apiRequest<FormTemplate>(`/api/v1/form-templates/${encodeURIComponent(templateId)}`, {
      method: 'PUT',
      body: template
    }),
  cloneFormTemplate: (templateId: string, name?: string) =>
    apiRequest<FormTemplate>(`/api/v1/form-templates/${encodeURIComponent(templateId)}/clone`, {
      method: 'POST',
      body: name ? { name } : {}
    }),
  deleteFormTemplate: (templateId: string) =>
    apiRequest<{ templateId: string; deleted: boolean }>(
      `/api/v1/form-templates/${encodeURIComponent(templateId)}`,
      { method: 'DELETE' }
    ),

  // v1.3.0 Bulk Import & Deliverable Export
  importTasksCsv: (request: BulkImportRequest) =>
    apiRequest<BulkImportResponse>('/api/v1/tasks/import-csv', {
      method: 'POST',
      body: request
    }),
  importTasksGeoJson: (request: BulkImportRequest) =>
    apiRequest<BulkImportResponse>('/api/v1/tasks/import-geojson', {
      method: 'POST',
      body: request
    }),
  getCsvTemplateUrl: () => withPasscodeQuery('/api/v1/tasks/import-template.csv'),
  getGeoJsonTemplateUrl: () => withPasscodeQuery('/api/v1/tasks/import-template.geojson'),
  getDatasetZipUrl: (
    campaignId = 'current',
    onlyApprovedOrOptions:
      | boolean
      | { onlyApproved?: boolean; format?: DatasetExportFormat; workspaceId?: string } = true,
    format?: DatasetExportFormat,
    workspaceId?: string
  ) => {
    const opts =
      typeof onlyApprovedOrOptions === 'object' && onlyApprovedOrOptions !== null
        ? onlyApprovedOrOptions
        : { onlyApproved: onlyApprovedOrOptions, format, workspaceId }
    const query = new URLSearchParams()
    query.set('onlyApproved', (opts.onlyApproved ?? true) ? 'true' : 'false')
    if (opts.format) {
      query.set('format', opts.format)
    }
    if (opts.workspaceId && opts.workspaceId.trim()) {
      query.set('workspaceId', opts.workspaceId.trim())
    }
    return withPasscodeQuery(
      `/api/v1/campaigns/${encodeURIComponent(campaignId)}/export/dataset.zip?${query.toString()}`
    )
  },
  getPayoutCsvUrl: (campaignId = 'current') =>
    withPasscodeQuery(`/api/v1/campaigns/${encodeURIComponent(campaignId)}/export/payout.csv`),

  // v1.3.0 3-Role RBAC Auth
  bootstrapAdmin: (payload: { username: string; password: string; displayName?: string }) =>
    apiRequest<AuthLoginResponse>('/api/v1/auth/bootstrap', {
      method: 'POST',
      body: payload,
      suppressAuthCallback: true
    }),
  loginAccount: (payload: { username: string; password: string }) =>
    apiRequest<AuthLoginResponse>('/api/v1/auth/login', {
      method: 'POST',
      body: payload,
      suppressAuthCallback: true
    }),
  registerWorkerAccount: (payload: {
    username: string
    password: string
    displayName?: string
    inviteCode?: string
    skills?: string[]
    latitude?: number | null
    longitude?: number | null
  }) =>
    apiRequest<AuthLoginResponse>('/api/v1/auth/register-worker', {
      method: 'POST',
      body: payload,
      suppressAuthCallback: true
    }),
  getCurrentUser: () => apiRequest<UserAccountView>('/api/v1/auth/me'),
  listUsers: () => apiRequest<UserAccountView[]>('/api/v1/auth/users'),
  createUser: (payload: {
    username: string
    password: string
    displayName?: string
    role: string
    boundParticipantId?: string
  }) =>
    apiRequest<UserAccountView>('/api/v1/auth/users', {
      method: 'POST',
      body: payload
    }),
  updateUser: (
    userId: string,
    payload: { displayName?: string; role?: string; enabled?: boolean; newPassword?: string }
  ) =>
    apiRequest<UserAccountView>(`/api/v1/auth/users/${encodeURIComponent(userId)}`, {
      method: 'PATCH',
      body: payload
    }),

  // v1.4.0 VLM Visual Pre-Review & Batch Review
  getVlmConfig: () => apiRequest<VlmConfigView>('/api/v1/ai-review/config'),
  updateVlmConfig: (payload: VlmConfigUpdateRequest) =>
    apiRequest<VlmConfigView>('/api/v1/ai-review/config', {
      method: 'PUT',
      body: payload
    }),
  triggerAiPreReview: (taskId: string, submissionId: string) =>
    apiRequest<AiReviewResult>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/ai-review`,
      { method: 'POST' }
    ),
  batchReviewSubmissions: (payload: BatchReviewRequest) =>
    apiRequest<BatchReviewResponse>('/api/v1/reviews/batch', {
      method: 'POST',
      body: payload
    }),

  // v1.4.0 Multi-Channel Webhooks
  listWebhooks: () => apiRequest<WebhookView[]>('/api/v1/webhooks'),
  createWebhook: (payload: WebhookUpsertRequest) =>
    apiRequest<WebhookView>('/api/v1/webhooks', {
      method: 'POST',
      body: payload
    }),
  updateWebhook: (webhookId: string, payload: WebhookUpsertRequest) =>
    apiRequest<WebhookView>(`/api/v1/webhooks/${encodeURIComponent(webhookId)}`, {
      method: 'PUT',
      body: payload
    }),
  deleteWebhook: (webhookId: string) =>
    apiRequest<{ webhookId: string; deleted: boolean }>(
      `/api/v1/webhooks/${encodeURIComponent(webhookId)}`,
      { method: 'DELETE' }
    ),
  testWebhook: (webhookId: string) =>
    apiRequest<WebhookDeliveryRecord>(`/api/v1/webhooks/${encodeURIComponent(webhookId)}/test`, {
      method: 'POST'
    }),
  listWebhookDeliveries: (webhookId?: string, limit = 30) => {
    const params = new URLSearchParams()
    if (webhookId) params.set('webhookId', webhookId)
    params.set('limit', String(limit))
    return apiRequest<WebhookDeliveryRecord[]>(`/api/v1/webhooks/deliveries?${params.toString()}`)
  },

  // v1.5.0 TRAF Spatial Decomposition & Periodic Patrol Schedules
  decomposePolygon: (request: PolygonDecomposeRequest) =>
    apiRequest<DecomposeTaskResponse>('/api/v1/tasks/decompose/polygon', {
      method: 'POST',
      body: request
    }),
  decomposePolyline: (request: PolylineDecomposeRequest) =>
    apiRequest<DecomposeTaskResponse>('/api/v1/tasks/decompose/polyline', {
      method: 'POST',
      body: request
    }),
  listTaskGroups: (campaignId?: string) => {
    const qs = campaignId ? `?campaignId=${encodeURIComponent(campaignId)}` : ''
    return apiRequest<TaskGroupRecord[]>(`/api/v1/task-groups${qs}`)
  },
  getTaskGroup: (groupId: string) =>
    apiRequest<TaskGroupRecord>(`/api/v1/task-groups/${encodeURIComponent(groupId)}`),
  deleteTaskGroup: (groupId: string) =>
    apiRequest<{ groupId: string; deleted: boolean }>(
      `/api/v1/task-groups/${encodeURIComponent(groupId)}`,
      { method: 'DELETE' }
    ),
  listSchedules: (campaignId?: string) => {
    const qs = campaignId ? `?campaignId=${encodeURIComponent(campaignId)}` : ''
    return apiRequest<TaskScheduleRecord[]>(`/api/v1/schedules${qs}`)
  },
  createSchedule: (request: CreateScheduleRequest) =>
    apiRequest<TaskScheduleRecord>('/api/v1/schedules', {
      method: 'POST',
      body: request
    }),
  updateSchedule: (scheduleId: string, request: Partial<CreateScheduleRequest>) =>
    apiRequest<TaskScheduleRecord>(`/api/v1/schedules/${encodeURIComponent(scheduleId)}`, {
      method: 'PATCH',
      body: request
    }),
  deleteSchedule: (scheduleId: string) =>
    apiRequest<{ scheduleId: string; deleted: boolean }>(
      `/api/v1/schedules/${encodeURIComponent(scheduleId)}`,
      { method: 'DELETE' }
    ),
  triggerSchedule: (scheduleId: string) =>
    apiRequest<DecomposeTaskResponse>(
      `/api/v1/schedules/${encodeURIComponent(scheduleId)}/trigger`,
      { method: 'POST' }
    ),

  // v1.5.0 IRM Cross-Task Data Reuse & Opportunistic Task Bundling
  findReusableData: (
    taskId: string,
    params: { maxDistanceMeters?: number; maxAgeMinutes?: number } = {}
  ) => {
    const query = new URLSearchParams()
    if (params.maxDistanceMeters !== undefined) {
      query.set('maxDistanceMeters', String(params.maxDistanceMeters))
    }
    if (params.maxAgeMinutes !== undefined) {
      query.set('maxAgeMinutes', String(params.maxAgeMinutes))
    }
    const qs = query.toString()
    return apiRequest<ReusableDataCandidate[]>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/reusable-data${qs ? `?${qs}` : ''}`
    )
  },
  reuseTaskData: (taskId: string, request: ReuseDataRequest) =>
    apiRequest<SubmissionAckResponse>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/reuse-data`,
      { method: 'POST', body: request }
    ),
  listBundles: (params: { status?: string; campaignId?: string } = {}) => {
    const query = new URLSearchParams()
    if (params.status) query.set('status', params.status)
    if (params.campaignId) query.set('campaignId', params.campaignId)
    const qs = query.toString()
    return apiRequest<TaskBundleRecord[]>(`/api/v1/bundles${qs ? `?${qs}` : ''}`)
  },
  getBundle: (bundleId: string) =>
    apiRequest<TaskBundleRecord>(`/api/v1/bundles/${encodeURIComponent(bundleId)}`),
  autoGenerateBundles: (request: AutoBundleRequest = {}) =>
    apiRequest<TaskBundleRecord[]>('/api/v1/bundles/auto', {
      method: 'POST',
      body: request
    }),
  claimBundle: (bundleId: string, request: ClaimBundleRequest) =>
    apiRequest<TaskBundleRecord>(`/api/v1/bundles/${encodeURIComponent(bundleId)}/claim`, {
      method: 'POST',
      body: request
    }),
  deleteBundle: (bundleId: string) =>
    apiRequest<{ bundleId: string; deleted: boolean }>(
      `/api/v1/bundles/${encodeURIComponent(bundleId)}`,
      { method: 'DELETE' }
    ),

  // v1.5.0 Kernel InterruptManager SLA Watchdog & Reassignment
  interruptTask: (taskId: string, request: InterruptTaskRequest = {}) =>
    apiRequest<InterruptTaskResponse>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/interrupt`,
      { method: 'POST', body: request }
    ),
  runSlaSweep: () =>
    apiRequest<SlaSweepResponse>('/api/v1/tasks/sla-sweep', {
      method: 'POST'
    }),

  // v1.5.0 TRO Spatial IDW Heatmap Interpolation
  getSpatialHeatmap: (
    params: { metric?: string; gridSize?: number; power?: number; campaignId?: string } = {}
  ) => {
    const query = new URLSearchParams()
    if (params.metric) query.set('metric', params.metric)
    if (params.gridSize !== undefined) query.set('gridSize', String(params.gridSize))
    if (params.power !== undefined) query.set('power', String(params.power))
    if (params.campaignId) query.set('campaignId', params.campaignId)
    const qs = query.toString()
    return apiRequest<SpatialHeatmapResponse>(`/api/v1/analytics/heatmap${qs ? `?${qs}` : ''}`)
  },

  // v1.6.0 Multi-Tenant Workspaces, Scoped Developer API Keys & Media Storage Status
  listWorkspaces: () => apiRequest<WorkspaceRecord[]>('/api/v1/workspaces'),
  createWorkspace: (req: CreateWorkspaceRequest) =>
    apiRequest<WorkspaceRecord>('/api/v1/workspaces', {
      method: 'POST',
      body: req
    }),
  updateWorkspace: (workspaceId: string, req: Partial<CreateWorkspaceRequest>) =>
    apiRequest<WorkspaceRecord>(`/api/v1/workspaces/${encodeURIComponent(workspaceId)}`, {
      method: 'PUT',
      body: req
    }),
  deleteWorkspace: (workspaceId: string) =>
    apiRequest<{ workspaceId: string; deleted: boolean }>(
      `/api/v1/workspaces/${encodeURIComponent(workspaceId)}`,
      { method: 'DELETE' }
    ),
  listApiKeys: (workspaceId?: string) => {
    const qs = workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : ''
    return apiRequest<AppApiKeyView[]>(`/api/v1/api-keys${qs}`)
  },
  createApiKey: (req: CreateApiKeyRequest) =>
    apiRequest<CreateApiKeyResponse>('/api/v1/api-keys', {
      method: 'POST',
      body: req
    }),
  toggleApiKey: (keyId: string, enabled: boolean) =>
    apiRequest<AppApiKeyView>(`/api/v1/api-keys/${encodeURIComponent(keyId)}`, {
      method: 'PATCH',
      body: { enabled }
    }),
  deleteApiKey: (keyId: string) =>
    apiRequest<{ keyId: string; deleted: boolean }>(
      `/api/v1/api-keys/${encodeURIComponent(keyId)}`,
      { method: 'DELETE' }
    ),
  getMediaStorageStatus: () =>
    apiRequest<MediaStorageStatusView>('/api/v1/system/media-storage'),

  // v1.8.0 Field-to-Dataset: 2D Annotations, Dual-Review & Appeals, Payout Batches
  saveSubmissionAnnotations: (
    taskId: string,
    submissionId: string,
    payload: SaveAnnotationsRequest
  ) =>
    apiRequest<TaskSubmission>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/annotations`,
      { method: 'PUT', body: payload }
    ),
  submitAppeal: (
    taskId: string,
    submissionId: string,
    payload: SubmitAppealRequest
  ) =>
    apiRequest<TaskSubmission>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/appeal`,
      { method: 'POST', body: payload }
    ),
  resolveAppeal: (
    taskId: string,
    submissionId: string,
    payload: ResolveAppealRequest
  ) =>
    apiRequest<TaskSubmission>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/appeal/resolve`,
      { method: 'POST', body: payload }
    ),
  listPayoutBatches: (workspaceId?: string) => {
    const qs = workspaceId ? `?workspaceId=${encodeURIComponent(workspaceId)}` : ''
    return apiRequest<PayoutBatchRecord[]>(`/api/v1/payout-batches${qs}`)
  },
  createPayoutBatch: (payload: CreatePayoutBatchRequest = {}) =>
    apiRequest<PayoutBatchRecord>('/api/v1/payout-batches', {
      method: 'POST',
      body: payload
    }),
  markPayoutBatchPaid: (batchId: string, payload: MarkPayoutBatchPaidRequest = {}) =>
    apiRequest<PayoutBatchRecord>(
      `/api/v1/payout-batches/${encodeURIComponent(batchId)}/mark-paid`,
      { method: 'POST', body: payload }
    ),
  getPayoutBatchCsvUrl: (batchId: string, template?: PayoutCsvTemplate) => {
    const query = new URLSearchParams()
    if (template) query.set('template', template)
    const ws = getActiveWorkspaceId()
    if (ws) query.set('workspaceId', ws)
    const qs = query.toString()
    return withPasscodeQuery(
      `/api/v1/payout-batches/${encodeURIComponent(batchId)}/export.csv${qs ? `?${qs}` : ''}`
    )
  },

  // v1.8.2 Participant Eviction, Online Task Edit, Batch Task Actions, Runtime RBAC & Demo Scene
  deleteParticipant: (participantId: string, purgeProfile = false) =>
    apiRequest<DeleteParticipantResponse>(
      `/api/v1/participants/${encodeURIComponent(participantId)}?purgeProfile=${purgeProfile ? 'true' : 'false'}`,
      { method: 'DELETE' }
    ),
  updateTask: (taskId: string, payload: UpdateTaskRequest) =>
    apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}`, {
      method: 'PUT',
      body: payload
    }),
  batchTaskAction: (payload: BatchTaskActionRequest) =>
    apiRequest<BatchTaskActionResponse>('/api/v1/tasks/batch', {
      method: 'POST',
      body: payload
    }),
  updateAuthSettings: (payload: AuthSettingsRequest) =>
    apiRequest<AuthStatusResponse>('/api/v1/auth/settings', {
      method: 'PUT',
      body: payload
    }),
  seedDemoScene: () =>
    apiRequest<DemoSeedResponse>('/api/v1/demo/seed', {
      method: 'POST',
      body: {}
    }),
  clearDemoData: (payload: DemoClearRequest = { clearAll: true }) =>
    apiRequest<DemoClearResponse>('/api/v1/demo/clear', {
      method: 'POST',
      body: payload
    }),

  // v1.8.3 Milestone 15: Global Audit Logs & Guest Auto-Sandbox
  listAuditLogs: (params: AuditLogQueryParams = {}) => {
    const query = new URLSearchParams()
    if (params.action && params.action.trim()) query.set('action', params.action.trim())
    if (params.actor && params.actor.trim()) query.set('actor', params.actor.trim())
    if (params.limit !== undefined) query.set('limit', String(params.limit))
    if (params.workspaceId && params.workspaceId.trim()) {
      query.set('workspaceId', params.workspaceId.trim())
    }
    const qs = query.toString()
    return apiRequest<AuditLogRecord[]>(`/api/v1/audit-logs${qs ? `?${qs}` : ''}`)
  },
  getAuditLogsCsvUrl: (params: AuditLogQueryParams = {}) => {
    const query = new URLSearchParams()
    if (params.action && params.action.trim()) query.set('action', params.action.trim())
    if (params.actor && params.actor.trim()) query.set('actor', params.actor.trim())
    if (params.limit !== undefined) query.set('limit', String(params.limit))
    const ws = params.workspaceId?.trim() || getActiveWorkspaceId()
    if (ws) query.set('workspaceId', ws)
    const qs = query.toString()
    return withPasscodeQuery(`/api/v1/audit-logs/export.csv${qs ? `?${qs}` : ''}`)
  },
  getSandboxStatus: () =>
    apiRequest<SandboxStatusResponse>('/api/v1/demo/sandbox-status', {
      suppressAuthCallback: true
    }),
  createSandboxSession: (payload: SandboxSessionRequest = {}) =>
    apiRequest<SandboxSessionResponse>('/api/v1/demo/sandbox-session', {
      method: 'POST',
      body: payload,
      suppressAuthCallback: true
    }),

  // v1.8.3 Milestone 16: Worker Payout Profile, Electronic Wallet, Withdrawals & Payout Gateway SPI
  getPayoutProfile: (participantId: string) =>
    apiRequest<WorkerPayoutProfileView>(
      `/api/v1/participants/${encodeURIComponent(participantId)}/payout-profile`
    ),
  updatePayoutProfile: (participantId: string, payload: UpdatePayoutProfileRequest) =>
    apiRequest<WorkerPayoutProfileView>(
      `/api/v1/participants/${encodeURIComponent(participantId)}/payout-profile`,
      { method: 'PUT', body: payload }
    ),
  getWorkerWallet: (participantId: string) =>
    apiRequest<WorkerWalletView>(
      `/api/v1/participants/${encodeURIComponent(participantId)}/wallet`
    ),
  createWithdrawal: (payload: CreateWithdrawalRequest) =>
    apiRequest<WithdrawalRequestView>('/api/v1/withdrawals', {
      method: 'POST',
      body: payload
    }),
  listWithdrawals: (
    params: { status?: string; participantId?: string; workspaceId?: string } = {}
  ) => {
    const query = new URLSearchParams()
    if (params.status && params.status.trim()) query.set('status', params.status.trim())
    if (params.participantId && params.participantId.trim()) {
      query.set('participantId', params.participantId.trim())
    }
    if (params.workspaceId && params.workspaceId.trim()) {
      query.set('workspaceId', params.workspaceId.trim())
    }
    const qs = query.toString()
    return apiRequest<WithdrawalRequestView[]>(`/api/v1/withdrawals${qs ? `?${qs}` : ''}`)
  },
  rejectWithdrawal: (requestId: string, payload: RejectWithdrawalRequest = {}) =>
    apiRequest<WithdrawalRequestView>(
      `/api/v1/withdrawals/${encodeURIComponent(requestId)}/reject`,
      { method: 'POST', body: payload }
    ),
  listPayoutGateways: () => apiRequest<PayoutGatewayView[]>('/api/v1/payout-gateways'),
  approvePayoutBatch: (batchId: string, payload: ApprovePayoutBatchRequest = {}) =>
    apiRequest<PayoutBatchRecord>(
      `/api/v1/payout-batches/${encodeURIComponent(batchId)}/approve`,
      { method: 'POST', body: payload }
    ),
  executePayoutBatch: (batchId: string, payload: ExecutePayoutBatchRequest = {}) =>
    apiRequest<ExecutePayoutBatchResponse>(
      `/api/v1/payout-batches/${encodeURIComponent(batchId)}/execute`,
      { method: 'POST', body: payload }
    ),
  attachPayoutReceipt: (batchId: string, payload: AttachPayoutReceiptRequest) =>
    apiRequest<PayoutBatchRecord>(
      `/api/v1/payout-batches/${encodeURIComponent(batchId)}/receipt`,
      { method: 'POST', body: payload }
    )
}

export interface SseClientCallbacks {
  onStateChange: (state: SseConnectionState) => void
  onEvent: (eventName: string, payload: ServerEventPayload | Record<string, unknown>) => void
}

export class CrowdOSSseClient {
  private source: EventSource | null = null
  private retryTimer: number | null = null
  private retryDelayMs = 1500
  private manuallyClosed = false
  private unloadBound = false
  private readonly callbacks: SseClientCallbacks
  private readonly handleUnload = (): void => {
    this.manuallyClosed = true
    this.clearRetryTimer()
    this.closeSourceOnly()
  }

  constructor(callbacks: SseClientCallbacks) {
    this.callbacks = callbacks
  }

  public connect(): void {
    this.manuallyClosed = false
    this.clearRetryTimer()
    this.closeSourceOnly()

    if (typeof window !== 'undefined' && !this.unloadBound) {
      window.addEventListener('beforeunload', this.handleUnload)
      window.addEventListener('pagehide', this.handleUnload)
      this.unloadBound = true
    }

    if (typeof EventSource === 'undefined') {
      this.callbacks.onStateChange('disconnected')
      return
    }

    this.callbacks.onStateChange('connecting')
    const url = withPasscodeQuery('/api/v1/events/stream')
    const es = new EventSource(url)
    this.source = es

    es.onopen = () => {
      this.retryDelayMs = 1500
      this.callbacks.onStateChange('connected')
    }

    es.onmessage = (evt: MessageEvent<string>) => {
      this.handleRawMessage('message', evt.data)
    }

    for (const eventName of SSE_NAMED_EVENTS) {
      es.addEventListener(eventName, (evt: Event) => {
        const msg = evt as MessageEvent<string>
        if (eventName === 'connected') {
          this.retryDelayMs = 1500
          this.callbacks.onStateChange('connected')
        }
        this.handleRawMessage(eventName, msg.data)
      })
    }

    es.onerror = () => {
      this.callbacks.onStateChange('disconnected')
      this.closeSourceOnly()
      if (!this.manuallyClosed) {
        this.scheduleReconnect()
      }
    }
  }

  public disconnect(): void {
    this.manuallyClosed = true
    this.clearRetryTimer()
    this.closeSourceOnly()
    this.callbacks.onStateChange('disconnected')
  }

  private handleRawMessage(eventName: string, rawData: string): void {
    if (!rawData) return
    try {
      const parsed = JSON.parse(rawData) as ServerEventPayload | Record<string, unknown>
      this.callbacks.onEvent(eventName, parsed)
    } catch {
      this.callbacks.onEvent(eventName, { summary: rawData, type: eventName, timestamp: Date.now() })
    }
  }

  private closeSourceOnly(): void {
    if (this.source) {
      this.source.close()
      this.source = null
    }
  }

  private clearRetryTimer(): void {
    if (this.retryTimer !== null) {
      window.clearTimeout(this.retryTimer)
      this.retryTimer = null
    }
  }

  private scheduleReconnect(): void {
    this.clearRetryTimer()
    const delay = this.retryDelayMs
    this.retryDelayMs = Math.min(this.retryDelayMs * 1.6, 15000)
    this.retryTimer = window.setTimeout(() => {
      if (!this.manuallyClosed) {
        this.connect()
      }
    }, delay)
  }
}
