import type {
  ActiveAlgorithmResponse,
  AgentChatRequest,
  AgentChatResponse,
  AlgorithmListResponse,
  AllTrajectoriesResponse,
  ApiErrorPayload,
  AuthStatusResponse,
  BenchmarkRunRequest,
  BenchmarkRunResponse,
  CreateTaskRequest,
  DatasetImportRequest,
  DatasetImportResponse,
  DatasetSummary,
  DispatchRequest,
  DispatchResponse,
  EvaluateTaskRequest,
  EvaluateTaskResponse,
  ExperimentAnalysisRequest,
  ExperimentAnalysisResponse,
  HybridPresetRequest,
  HybridSpawnRequest,
  HybridStepRequest,
  HybridStepResponse,
  IncentiveEvaluateRequest,
  IncentiveEvaluateResponse,
  LiveParticipantView,
  LiveTaskView,
  MediaItemView,
  MediaUploadRequest,
  NetworkInfoResponse,
  ParameterSweepRequest,
  ParameterSweepResponse,
  ParticipantTrajectoryResponse,
  PrivacyConfigRequest,
  PrivacyConfigResponse,
  PrivacyTradeoffRequest,
  PrivacyTradeoffResponse,
  RegisterParticipantRequest,
  SensorIngestRequest,
  SensorIngestResult,
  SensorSummary,
  ServerEventPayload,
  SseConnectionState,
  SubmissionAckResponse,
  SubmitDataRequest,
  SystemHealthResponse,
  SystemSnapshotResponse,
  TrajectoryPointRequest,
  TrajectoryReportResponse,
  UpdateParticipantRequest,
  WorkerAssignmentsResponse
} from '@/types/crowdos'

const PASSCODE_STORAGE_KEY = 'crowdos_passcode'
const DEFAULT_PASSCODE_HEADER = 'X-CrowdOS-Passcode'
const DEFAULT_PASSCODE_QUERY = 'passcode'

export const SSE_NAMED_EVENTS = [
  'connected',
  'crowdos-event',
  'event',
  'TASK_CREATED',
  'TASK_DELETED',
  'PARTICIPANT_REGISTERED',
  'PARTICIPANT_UPDATED',
  'PARTICIPANT_RECHARGED',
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
  'INCENTIVE_EVALUATED'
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
let passcodeHeaderName = DEFAULT_PASSCODE_HEADER
let passcodeQueryParamName = DEFAULT_PASSCODE_QUERY
let unauthorizedListener: (() => void) | null = null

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
  const code = getStoredPasscode()
  if (!code) return url
  const separator = url.includes('?') ? '&' : '?'
  return `${url}${separator}${encodeURIComponent(passcodeQueryParamName)}=${encodeURIComponent(code)}`
}

export interface ApiRequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE'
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

  const code = getStoredPasscode()
  if (code) {
    headers[passcodeHeaderName] = code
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

  // Tasks
  listTasks: () => apiRequest<LiveTaskView[]>('/api/v1/tasks'),
  getTask: (taskId: string) => apiRequest<LiveTaskView>(`/api/v1/tasks/${encodeURIComponent(taskId)}`),
  createTask: (request: CreateTaskRequest) =>
    apiRequest<LiveTaskView>('/api/v1/tasks', {
      method: 'POST',
      body: request
    }),
  deleteTask: (taskId: string) =>
    apiRequest<{ taskId: string; deleted: boolean }>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}`,
      { method: 'DELETE' }
    ),
  dispatchTasks: (request: DispatchRequest = {}) =>
    apiRequest<DispatchResponse>('/api/v1/tasks/dispatch', {
      method: 'POST',
      body: request
    }),
  evaluateTask: (taskId: string, request: EvaluateTaskRequest = {}) =>
    apiRequest<EvaluateTaskResponse>(`/api/v1/tasks/${encodeURIComponent(taskId)}/evaluate`, {
      method: 'POST',
      body: request
    }),
  submitTaskData: (taskId: string, request: SubmitDataRequest) =>
    apiRequest<SubmissionAckResponse>(`/api/v1/tasks/${encodeURIComponent(taskId)}/submissions`, {
      method: 'POST',
      body: request
    }),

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
  hybridStep: (request: HybridStepRequest = {}) =>
    apiRequest<HybridStepResponse>('/api/v1/hybrid/step', {
      method: 'POST',
      body: request
    }),
  resetSystem: () =>
    apiRequest<SystemSnapshotResponse>('/api/v1/hybrid/reset', {
      method: 'POST'
    }),

  // Research: Datasets, Benchmark, Sweep
  listDatasets: () => apiRequest<DatasetSummary[]>('/api/v1/datasets'),
  importDataset: (request: DatasetImportRequest) =>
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

  // Privacy & Incentives
  getPrivacyConfig: () => apiRequest<PrivacyConfigResponse>('/api/v1/privacy/config'),
  updatePrivacyConfig: (request: PrivacyConfigRequest) =>
    apiRequest<PrivacyConfigResponse>('/api/v1/privacy/config', {
      method: 'PUT',
      body: request
    }),
  evaluatePrivacyTradeoff: (request: PrivacyTradeoffRequest = {}) =>
    apiRequest<PrivacyTradeoffResponse>('/api/v1/privacy/tradeoff', {
      method: 'POST',
      body: request
    }),
  evaluateIncentives: (request: IncentiveEvaluateRequest = {}) =>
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

  // AI Agent & Paper Analysis
  agentChat: (request: AgentChatRequest) =>
    apiRequest<AgentChatResponse>('/api/v1/agent/chat', {
      method: 'POST',
      body: request
    }),
  analyzeExperiment: (request: ExperimentAnalysisRequest = {}) =>
    apiRequest<ExperimentAnalysisResponse>('/api/v1/agent/analyze-experiment', {
      method: 'POST',
      body: request
    })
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
  private readonly callbacks: SseClientCallbacks

  constructor(callbacks: SseClientCallbacks) {
    this.callbacks = callbacks
  }

  public connect(): void {
    this.manuallyClosed = false
    this.clearRetryTimer()
    this.closeSourceOnly()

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
