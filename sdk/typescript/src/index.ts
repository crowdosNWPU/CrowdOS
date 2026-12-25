/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

export const API_KEY_HEADER = 'X-CrowdOS-Api-Key'
export const WORKSPACE_HEADER = 'X-CrowdOS-Workspace'
export const DEFAULT_WORKSPACE_ID = 'ws-default'
export const SDK_VERSION = '1.8.2'

export type WorkerTier = 'TRAINEE' | 'VERIFIED' | 'EXPERT'
export type DatasetExportFormat = 'STANDARD' | 'YOLO' | 'COCO' | 'HUGGINGFACE' | 'GEOPACKAGE'
export type AppealStatus = 'NONE' | 'PENDING' | 'UPHELD' | 'DENIED'
export type PayoutBatchStatus = 'LOCKED' | 'PAID'
export type BatchTaskActionType = 'DELETE' | 'CLOSE' | 'DISPATCH'

export type FetchLike = (input: string | URL | Request, init?: RequestInit) => Promise<Response>

export interface CrowdOSClientOptions {
  /** Base URL of the CrowdOS server, e.g. `http://127.0.0.1:8080`. */
  baseUrl: string
  /** Optional scoped Developer API Key sent via `X-CrowdOS-Api-Key`. */
  apiKey?: string | null
  /** Default workspace identifier sent via `X-CrowdOS-Workspace` (defaults to `ws-default`). */
  workspaceId?: string | null
  /** Request timeout in milliseconds (defaults to `15000`). */
  timeoutMs?: number
  /** Optional custom Fetch API implementation (defaults to `globalThis.fetch`). */
  fetch?: FetchLike
}

export interface GeoPoint {
  lat: number
  lng: number
}

export interface WorkspaceRecord {
  workspaceId: string
  name: string
  slug: string
  description?: string | null
  defaultWorkspace: boolean
  createdAt: number
  updatedAt: number
  taskCount: number
  campaignCount: number
}

export interface CreateWorkspacePayload {
  name: string
  slug: string
  description?: string
}

export interface MediaStorageStatus {
  storageType: 'LOCAL' | 'S3' | string
  endpoint?: string | null
  bucket?: string | null
  region?: string | null
  keyPrefix?: string | null
  healthy: boolean
}

export interface SystemHealth {
  status: string
  version: string
  activeAlgorithm?: string
  totalTasks?: number
  activeTasks?: number
  completedTasks?: number
  totalParticipants?: number
  onlineParticipants?: number
  storageType?: string
  [key: string]: unknown
}

export interface LiveTask {
  id: string
  title: string
  description?: string | null
  x: number
  y: number
  taskType: string
  status: string
  workspaceId?: string
  latitude?: number | null
  longitude?: number | null
  rewardPool?: number
  requiredSkills?: string[]
  minWorkerTier?: WorkerTier | string
  goldStandard?: boolean
  goldExpectedNumeric?: number | null
  goldNumericTolerance?: number | null
  goldExpectedCategory?: string | null
  formTemplateId?: string | null
  requireSecondReview?: boolean
  annotationLabels?: string[]
  assignedParticipantIds?: string[]
  submissionCount?: number
  [key: string]: unknown
}

export interface LiveParticipant {
  id: string
  name: string
  x: number
  y: number
  status?: string
  kind?: string
  skills?: string[]
  workerTier?: WorkerTier | string
  goldAttempts?: number
  goldPassed?: number
  goldAccuracy?: number
  credibility?: number
  totalRewards?: number
  [key: string]: unknown
}

export interface SystemSnapshot {
  health: SystemHealth
  tasks: LiveTask[]
  participants: LiveParticipant[]
  assignments?: Record<string, unknown>[]
  leaderboard?: Record<string, unknown>[]
  recentEvents?: Record<string, unknown>[]
  [key: string]: unknown
}

export interface CreateTaskPayload {
  /** Task title sent as `title` to CrowdOS (`name` is accepted as an alias). */
  title?: string
  /** Friendly alias for `title`. */
  name?: string
  x: number
  y: number
  taskType?: string
  description?: string
  radius?: number
  latitude?: number
  longitude?: number
  geofenceMeters?: number
  coordinateMode?: string
  /** Friendly alias for `rewardPool`. */
  reward?: number
  rewardPool?: number
  maxBudget?: number
  minReliability?: number
  minSubmissions?: number
  trueValue?: number
  /** Friendly alias for `requiredSkills`. */
  requiredAbilities?: string[]
  requiredSkills?: string[]
  minWorkerTier?: WorkerTier | string
  goldStandard?: boolean
  goldExpectedNumeric?: number
  goldNumericTolerance?: number
  goldExpectedCategory?: string
  formTemplateId?: string
  workspaceId?: string
  verificationMode?: string
  autoSettleOnMinSubmissions?: boolean
  openForClaim?: boolean
  slaMinutes?: number
  requireWatermark?: boolean
  requireSecondReview?: boolean
  annotationLabels?: string[]
  allowedNodeTypes?: string[]
  dependencyTaskIds?: string[]
  [key: string]: unknown
}

export interface DispatchPayload {
  algorithm?: string
  taskIds?: string[]
  privacyEpsilon?: number
}

export interface DispatchResponse {
  algorithm: string
  dispatchedTaskCount: number
  totalAssignedWorkers: number
  totalTravelDistance?: number
  totalEstimatedCost?: number
  edges?: Record<string, unknown>[]
  unassignedDiagnostics?: Record<string, unknown>[]
  [key: string]: unknown
}

export interface RegisterParticipantPayload {
  id?: string
  name: string
  x?: number
  y?: number
  /** Friendly alias for `skills`. */
  abilities?: string[]
  skills?: string[]
  reliability?: number
  bidCost?: number
  kind?: string
  malicious?: boolean
  nodeType?: string
  batteryLevel?: number
  maxRange?: number
  speed?: number
  sensingRadius?: number
  energyPerDistance?: number
  payloadCapacity?: number
  latitude?: number
  longitude?: number
  locationAccuracyMeters?: number
  userId?: string
  [key: string]: unknown
}

export interface SubmitDataPayload {
  participantId: string
  /** Shorthand reading: number maps to `numericValue`, string maps to `categoryValue` & `payload`. */
  value?: number | string
  numericValue?: number
  categoryValue?: string
  payload?: string
  autoEvaluate?: boolean
  evaluationMethod?: string
  mediaId?: string
  mediaIds?: string[]
  submittedX?: number
  submittedY?: number
  submittedLat?: number
  submittedLng?: number
  gpsAccuracyMeters?: number
  clientTakenAt?: number
  formAnswers?: Record<string, unknown>
  sensorReadings?: Record<string, unknown>
  reusedFromSubmissionId?: string
  [key: string]: unknown
}

export interface SubmissionAck {
  submission: Record<string, unknown>
  taskSubmissionCount: number
  autoEvaluated: boolean
  evaluation?: Record<string, unknown> | null
  media?: Record<string, unknown> | null
  [key: string]: unknown
}

export interface DecomposePolygonPayload {
  /** Group title sent as `title` (`name` is accepted as an alias). */
  title?: string
  name?: string
  description?: string
  /** Polygon vertices (`polygon` is accepted as an alias for `vertices`). */
  vertices?: Array<GeoPoint | [number, number]>
  polygon?: Array<GeoPoint | [number, number]>
  gridRows?: number
  gridCols?: number
  geofenceMeters?: number
  rewardPerTask?: number
  reward?: number
  minSubmissions?: number
  verificationMode?: string
  formTemplateId?: string
  requiredAbilities?: string[]
  requiredSkills?: string[]
  slaMinutes?: number
  openForClaim?: boolean
  requireWatermark?: boolean
  [key: string]: unknown
}

export interface DecomposeTaskResponse {
  group: Record<string, unknown>
  createdTasks: LiveTask[]
  [key: string]: unknown
}

export interface AnnotationBox {
  id?: string
  label: string
  x: number
  y: number
  width: number
  height: number
  confidence?: number | null
  annotatedBy?: string | null
  annotatedAt?: number | null
}

export interface SaveAnnotationsPayload {
  annotations: AnnotationBox[]
  reviewer?: string
}

export interface SubmitAppealPayload {
  participantId: string
  reason: string
}

export interface ResolveAppealPayload {
  decision: 'UPHOLD' | 'DENY' | string
  note?: string
  reviewer?: string
  restoreCredibility?: boolean
}

export interface TaskSubmissionRecord {
  submissionId?: string | null
  taskId: string
  participantId: string
  numericValue?: number | null
  categoryValue?: string | null
  payload?: string | null
  mediaId?: string | null
  timestamp?: number
  reviewStatus?: string | null
  reviewReason?: string | null
  reviewedAt?: number | null
  reviewedBy?: string | null
  firstReviewedBy?: string | null
  firstReviewedAt?: number | null
  annotations?: AnnotationBox[] | null
  appealStatus?: AppealStatus | string | null
  appealReason?: string | null
  appealedAt?: number | null
  appealResolutionNote?: string | null
  appealResolvedAt?: number | null
  appealResolvedBy?: string | null
  payoutBatchId?: string | null
  [key: string]: unknown
}

export interface PayoutBatchItem {
  participantId: string
  displayName: string
  workerTier?: WorkerTier | string | null
  approvedCount: number
  taskIds: string[]
  submissionIds: string[]
  totalReward: number
}

export interface PayoutBatchRecord {
  batchId: string
  workspaceId: string
  campaignId?: string | null
  title: string
  notes?: string | null
  status: PayoutBatchStatus | string
  createdBy?: string | null
  createdAt: number
  paidAt?: number | null
  paidBy?: string | null
  workerCount: number
  submissionCount: number
  totalAmount: number
  items: PayoutBatchItem[]
  [key: string]: unknown
}

export interface CreatePayoutBatchPayload {
  title?: string
  notes?: string
  workspaceId?: string
  createdBy?: string
}

export interface MarkPayoutBatchPaidPayload {
  paidBy?: string
  notes?: string
}

export interface DownloadDatasetOptions {
  campaignId?: string
  format?: DatasetExportFormat
  onlyApproved?: boolean
  workspaceId?: string
}

export interface DownloadPayoutOptions {
  campaignId?: string
}

export interface DeleteParticipantResponse {
  deleted: boolean
  participantId: string
  purgedProfile: boolean
  releasedTaskIds: string[]
  removedEdgeCount: number
}

export interface UpdateTaskPayload {
  title?: string
  description?: string
  rewardPool?: number
  reward?: number
  geofenceMeters?: number
  minSubmissions?: number
  slaMinutes?: number | null
  openForClaim?: boolean
  requireWatermark?: boolean
  requireSecondReview?: boolean
  verificationMode?: string
  minWorkerTier?: WorkerTier | string
  requiredSkills?: string[]
  requiredAbilities?: string[]
  annotationLabels?: string[]
  latitude?: number
  longitude?: number
  [key: string]: unknown
}

export interface BatchTaskActionPayload {
  action: BatchTaskActionType | string
  taskIds: string[]
  algorithm?: string
  closeReason?: string
}

export interface BatchTaskActionResponse {
  action: string
  requestedCount: number
  succeededCount: number
  failedTaskIds: string[]
  message: string
}

export interface AuthSettingsPayload {
  enabled: boolean
  workerInviteCode?: string | null
}

export interface AuthStatusResponse {
  enabled: boolean
  authenticated: boolean
  headerName: string
  queryParamName: string
  needsBootstrap?: boolean
  authMode?: string
  registrationOpen?: boolean
  user?: Record<string, unknown> | null
}

export interface DemoSeedResponse {
  workerCount: number
  taskCount: number
  submissionCount: number
  message: string
  snapshot: SystemSnapshot
}

export interface DemoClearPayload {
  clearVirtualOnly?: boolean
  clearAll?: boolean
}

export interface DemoClearResponse {
  removedParticipants: number
  removedTasks: number
  message: string
  snapshot: SystemSnapshot
}

export class CrowdOSApiError extends Error {
  public readonly statusCode: number
  public readonly status: number
  public readonly body: unknown

  constructor(statusCode: number, message: string, body?: unknown) {
    super(`CrowdOS HTTP ${statusCode}: ${message}`)
    this.name = 'CrowdOSApiError'
    this.statusCode = statusCode
    this.status = statusCode
    this.body = body
  }
}

function normalizeGeoPoints(
  points: Array<GeoPoint | [number, number]>
): GeoPoint[] {
  return points.map((pt) => {
    if (Array.isArray(pt)) {
      if (pt.length < 2) {
        throw new Error('Polygon coordinate tuple must contain [lat, lng]')
      }
      return { lat: Number(pt[0]), lng: Number(pt[1]) }
    }
    return { lat: Number(pt.lat), lng: Number(pt.lng) }
  })
}

function stripUndefined(obj: Record<string, unknown>): Record<string, unknown> {
  const out: Record<string, unknown> = {}
  for (const [key, value] of Object.entries(obj)) {
    if (value !== undefined) {
      out[key] = value
    }
  }
  return out
}

export class CrowdOSClient {
  public readonly baseUrl: string
  public readonly apiKey: string | null
  public readonly workspaceId: string | null
  public readonly timeoutMs: number
  private readonly fetchImpl: FetchLike

  constructor(options: CrowdOSClientOptions) {
    const cleanedUrl = (options.baseUrl ?? '').trim().replace(/\/+$/, '')
    if (!cleanedUrl) {
      throw new Error('baseUrl must not be empty')
    }
    this.baseUrl = cleanedUrl
    const rawKey = options.apiKey?.trim()
    this.apiKey = rawKey ? rawKey : null
    const rawWs =
      options.workspaceId === undefined ? DEFAULT_WORKSPACE_ID : options.workspaceId?.trim()
    this.workspaceId = rawWs ? rawWs : null
    this.timeoutMs = options.timeoutMs ?? 15_000
    const fn = options.fetch ?? globalThis.fetch
    if (typeof fn !== 'function') {
      throw new Error('No Fetch API implementation available; pass options.fetch or run on Node >= 18')
    }
    this.fetchImpl = fn.bind(globalThis)
  }

  private buildUrl(path: string, query?: Record<string, string | boolean | number | undefined>): string {
    const normalizedPath = path.startsWith('/') ? path : `/${path}`
    const url = `${this.baseUrl}${normalizedPath}`
    if (!query) {
      return url
    }
    const params = new URLSearchParams()
    for (const [k, v] of Object.entries(query)) {
      if (v !== undefined) {
        params.set(k, String(v))
      }
    }
    const qs = params.toString()
    return qs ? `${url}?${qs}` : url
  }

  private buildHeaders(
    accept: string,
    hasJsonBody: boolean,
    workspaceOverride?: string | null
  ): Record<string, string> {
    const headers: Record<string, string> = {
      Accept: accept
    }
    if (hasJsonBody) {
      headers['Content-Type'] = 'application/json; charset=utf-8'
    }
    if (this.apiKey) {
      headers[API_KEY_HEADER] = this.apiKey
    }
    const effectiveWs =
      workspaceOverride !== undefined ? workspaceOverride : this.workspaceId
    if (effectiveWs) {
      headers[WORKSPACE_HEADER] = effectiveWs
    }
    return headers
  }

  private async requestResponse(
    method: string,
    path: string,
    opts: {
      body?: unknown
      query?: Record<string, string | boolean | number | undefined>
      accept?: string
      workspaceId?: string | null
    } = {}
  ): Promise<Response> {
    const url = this.buildUrl(path, opts.query)
    const hasBody = opts.body !== undefined
    const headers = this.buildHeaders(
      opts.accept ?? 'application/json',
      hasBody,
      opts.workspaceId
    )
    const controller = new AbortController()
    const timer =
      this.timeoutMs > 0
        ? setTimeout(() => controller.abort(), this.timeoutMs)
        : null

    let response: Response
    try {
      response = await this.fetchImpl(url, {
        method,
        headers,
        body: hasBody ? JSON.stringify(opts.body) : undefined,
        signal: controller.signal
      })
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err)
      throw new CrowdOSApiError(0, `Network error contacting ${url}: ${msg}`, err)
    } finally {
      if (timer !== null) {
        clearTimeout(timer)
      }
    }

    if (!response.ok) {
      const rawText = await response.text().catch(() => '')
      let parsedBody: unknown = rawText || null
      let message = response.statusText || `HTTP ${response.status}`
      if (rawText) {
        try {
          const json = JSON.parse(rawText) as Record<string, unknown>
          parsedBody = json
          if (typeof json.message === 'string' && json.message) {
            message = json.message
          } else if (typeof json.error === 'string' && json.error) {
            message = json.error
          }
        } catch {
          message = rawText.length <= 300 ? rawText : message
        }
      }
      throw new CrowdOSApiError(response.status, message, parsedBody)
    }

    return response
  }

  private async requestJson<T>(
    method: string,
    path: string,
    opts: {
      body?: unknown
      query?: Record<string, string | boolean | number | undefined>
      workspaceId?: string | null
    } = {}
  ): Promise<T> {
    const response = await this.requestResponse(method, path, {
      ...opts,
      accept: 'application/json'
    })
    const text = await response.text()
    if (!text.trim()) {
      return undefined as T
    }
    try {
      return JSON.parse(text) as T
    } catch (err) {
      throw new CrowdOSApiError(
        500,
        `Invalid JSON response from ${path}: ${err instanceof Error ? err.message : String(err)}`,
        text
      )
    }
  }

  // ------------------------------------------------------------------
  // System & Storage Endpoints
  // ------------------------------------------------------------------

  public health(): Promise<SystemHealth> {
    return this.requestJson<SystemHealth>('GET', '/api/v1/system/health')
  }

  public getSnapshot(workspaceId?: string): Promise<SystemSnapshot> {
    return this.requestJson<SystemSnapshot>('GET', '/api/v1/system/snapshot', {
      query: workspaceId !== undefined ? { workspaceId } : undefined,
      workspaceId
    })
  }

  public getMediaStorageStatus(): Promise<MediaStorageStatus> {
    return this.requestJson<MediaStorageStatus>('GET', '/api/v1/system/media-storage')
  }

  // ------------------------------------------------------------------
  // Multi-Tenant Workspace Endpoints (v1.8.0)
  // ------------------------------------------------------------------

  public listWorkspaces(): Promise<WorkspaceRecord[]> {
    return this.requestJson<WorkspaceRecord[]>('GET', '/api/v1/workspaces')
  }

  public createWorkspace(payload: CreateWorkspacePayload): Promise<WorkspaceRecord> {
    return this.requestJson<WorkspaceRecord>('POST', '/api/v1/workspaces', {
      body: {
        name: payload.name,
        slug: payload.slug,
        description: payload.description ?? ''
      }
    })
  }

  // ------------------------------------------------------------------
  // Task Lifecycle & Spatial Decomposition Endpoints
  // ------------------------------------------------------------------

  public createTask(payload: CreateTaskPayload): Promise<LiveTask> {
    const title = payload.title ?? payload.name
    if (!title || !title.trim()) {
      throw new Error('createTask requires either title or name')
    }
    const {
      name: _ignoredName,
      reward,
      rewardPool,
      requiredAbilities,
      requiredSkills,
      workspaceId,
      taskType,
      ...rest
    } = payload

    const effectiveWs = workspaceId ?? this.workspaceId ?? undefined
    const body = stripUndefined({
      ...rest,
      title,
      taskType: taskType ?? 'NUMERIC',
      rewardPool: rewardPool ?? reward,
      requiredSkills: requiredSkills ?? requiredAbilities,
      workspaceId: effectiveWs
    })

    return this.requestJson<LiveTask>('POST', '/api/v1/tasks', {
      body,
      workspaceId: effectiveWs
    })
  }

  public listTasks(workspaceId?: string): Promise<LiveTask[]> {
    return this.requestJson<LiveTask[]>('GET', '/api/v1/tasks', {
      query: workspaceId !== undefined ? { workspaceId } : undefined,
      workspaceId
    })
  }

  public getTask(taskId: string): Promise<LiveTask> {
    return this.requestJson<LiveTask>('GET', `/api/v1/tasks/${encodeURIComponent(taskId)}`)
  }

  public dispatch(
    algorithmOrPayload: string | DispatchPayload = 'DefaultAlgo'
  ): Promise<DispatchResponse> {
    const body: DispatchPayload =
      typeof algorithmOrPayload === 'string'
        ? { algorithm: algorithmOrPayload }
        : { algorithm: 'DefaultAlgo', ...algorithmOrPayload }
    return this.requestJson<DispatchResponse>('POST', '/api/v1/tasks/dispatch', {
      body: stripUndefined(body as Record<string, unknown>)
    })
  }

  public decomposePolygon(payload: DecomposePolygonPayload): Promise<DecomposeTaskResponse> {
    const title = payload.title ?? payload.name
    if (!title || !title.trim()) {
      throw new Error('decomposePolygon requires either title or name')
    }
    const rawVertices = payload.vertices ?? payload.polygon
    if (!rawVertices || rawVertices.length < 3) {
      throw new Error('decomposePolygon requires at least 3 polygon vertices')
    }
    const {
      name: _ignoredName,
      polygon: _ignoredPolygon,
      vertices: _ignoredVertices,
      reward,
      rewardPerTask,
      requiredAbilities,
      requiredSkills,
      gridRows,
      gridCols,
      ...rest
    } = payload

    const body = stripUndefined({
      ...rest,
      title,
      vertices: normalizeGeoPoints(rawVertices),
      gridRows: gridRows ?? 2,
      gridCols: gridCols ?? 2,
      rewardPerTask: rewardPerTask ?? reward,
      requiredSkills: requiredSkills ?? requiredAbilities
    })

    return this.requestJson<DecomposeTaskResponse>('POST', '/api/v1/tasks/decompose/polygon', {
      body
    })
  }

  // ------------------------------------------------------------------
  // Participant & Submission Endpoints
  // ------------------------------------------------------------------

  public registerParticipant(payload: RegisterParticipantPayload): Promise<LiveParticipant> {
    const { abilities, skills, x, y, ...rest } = payload
    const body = stripUndefined({
      ...rest,
      x: x ?? 50.0,
      y: y ?? 50.0,
      skills: skills ?? abilities
    })
    return this.requestJson<LiveParticipant>('POST', '/api/v1/participants', { body })
  }

  public submitData(taskId: string, payload: SubmitDataPayload): Promise<SubmissionAck> {
    const { value, ...rest } = payload
    const body: Record<string, unknown> = { ...rest }
    if (value !== undefined) {
      if (typeof value === 'number' && body.numericValue === undefined) {
        body.numericValue = value
      } else if (typeof value === 'string') {
        if (body.categoryValue === undefined) {
          body.categoryValue = value
        }
        if (body.payload === undefined) {
          body.payload = value
        }
      }
    }
    return this.requestJson<SubmissionAck>(
      'POST',
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions`,
      { body: stripUndefined(body) }
    )
  }

  // ------------------------------------------------------------------
  // Field-to-Dataset QA: 2D Annotations & Worker Appeals (v1.8.0)
  // ------------------------------------------------------------------

  public saveAnnotations(
    taskId: string,
    submissionId: string,
    payload: SaveAnnotationsPayload
  ): Promise<TaskSubmissionRecord>
  public saveAnnotations(
    taskId: string,
    submissionId: string,
    annotations: AnnotationBox[],
    reviewer?: string
  ): Promise<TaskSubmissionRecord>
  public saveAnnotations(
    taskId: string,
    submissionId: string,
    annotationsOrPayload: AnnotationBox[] | SaveAnnotationsPayload,
    reviewer?: string
  ): Promise<TaskSubmissionRecord> {
    const body = Array.isArray(annotationsOrPayload)
      ? stripUndefined({ annotations: annotationsOrPayload, reviewer })
      : stripUndefined({
          annotations: annotationsOrPayload.annotations,
          reviewer: annotationsOrPayload.reviewer ?? reviewer
        })
    return this.requestJson<TaskSubmissionRecord>(
      'PUT',
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/annotations`,
      { body }
    )
  }

  public submitAppeal(
    taskId: string,
    submissionId: string,
    payload: SubmitAppealPayload
  ): Promise<TaskSubmissionRecord>
  public submitAppeal(
    taskId: string,
    submissionId: string,
    participantId: string,
    reason: string
  ): Promise<TaskSubmissionRecord>
  public submitAppeal(
    taskId: string,
    submissionId: string,
    payloadOrParticipantId: SubmitAppealPayload | string,
    reason?: string
  ): Promise<TaskSubmissionRecord> {
    const body: SubmitAppealPayload =
      typeof payloadOrParticipantId === 'string'
        ? { participantId: payloadOrParticipantId, reason: reason ?? '' }
        : {
            participantId: payloadOrParticipantId.participantId,
            reason: payloadOrParticipantId.reason
          }
    return this.requestJson<TaskSubmissionRecord>(
      'POST',
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/appeal`,
      { body }
    )
  }

  public resolveAppeal(
    taskId: string,
    submissionId: string,
    payload: ResolveAppealPayload
  ): Promise<TaskSubmissionRecord> {
    const body = stripUndefined({
      decision: String(payload.decision).trim().toUpperCase(),
      note: payload.note ?? '',
      reviewer: payload.reviewer,
      restoreCredibility: payload.restoreCredibility ?? true
    })
    return this.requestJson<TaskSubmissionRecord>(
      'POST',
      `/api/v1/tasks/${encodeURIComponent(taskId)}/submissions/${encodeURIComponent(submissionId)}/appeal/resolve`,
      { body }
    )
  }

  // ------------------------------------------------------------------
  // Auditable Worker Payout Batches (v1.8.0)
  // ------------------------------------------------------------------

  public listPayoutBatches(workspaceId?: string): Promise<PayoutBatchRecord[]> {
    const cleanedWs = workspaceId?.trim() || undefined
    return this.requestJson<PayoutBatchRecord[]>('GET', '/api/v1/payout-batches', {
      query: cleanedWs !== undefined ? { workspaceId: cleanedWs } : undefined,
      workspaceId: cleanedWs
    })
  }

  public createPayoutBatch(
    payload: CreatePayoutBatchPayload = {}
  ): Promise<PayoutBatchRecord> {
    const effectiveWs = payload.workspaceId?.trim() || this.workspaceId || undefined
    const body = stripUndefined({
      title: payload.title,
      notes: payload.notes ?? '',
      workspaceId: effectiveWs,
      createdBy: payload.createdBy
    })
    return this.requestJson<PayoutBatchRecord>('POST', '/api/v1/payout-batches', {
      body,
      workspaceId: effectiveWs
    })
  }

  public markPayoutBatchPaid(
    batchId: string,
    payload: MarkPayoutBatchPaidPayload = {}
  ): Promise<PayoutBatchRecord> {
    const body = stripUndefined({
      paidBy: payload.paidBy,
      notes: payload.notes ?? ''
    })
    return this.requestJson<PayoutBatchRecord>(
      'POST',
      `/api/v1/payout-batches/${encodeURIComponent(batchId)}/mark-paid`,
      { body }
    )
  }

  public async downloadPayoutBatchCsv(batchId: string): Promise<string> {
    const response = await this.requestResponse(
      'GET',
      `/api/v1/payout-batches/${encodeURIComponent(batchId)}/export.csv`,
      {
        accept: 'text/csv, text/plain, */*'
      }
    )
    const text = await response.text()
    return text.startsWith('\uFEFF') ? text.slice(1) : text
  }

  // ------------------------------------------------------------------
  // Deliverable Export Endpoints
  // ------------------------------------------------------------------

  public async downloadDatasetZip(
    options: DownloadDatasetOptions = {}
  ): Promise<Uint8Array> {
    const campaignId = options.campaignId ?? 'current'
    const format = options.format ?? 'STANDARD'
    const onlyApproved = options.onlyApproved ?? false
    const workspaceId = options.workspaceId?.trim() || undefined
    const response = await this.requestResponse(
      'GET',
      `/api/v1/campaigns/${encodeURIComponent(campaignId)}/export/dataset.zip`,
      {
        query: {
          format,
          onlyApproved,
          workspaceId
        },
        workspaceId,
        accept: 'application/zip, application/octet-stream, */*'
      }
    )
    const buffer = await response.arrayBuffer()
    return new Uint8Array(buffer)
  }

  public async downloadPayoutCsv(
    options: DownloadPayoutOptions = {}
  ): Promise<string> {
    const campaignId = options.campaignId ?? 'current'
    const response = await this.requestResponse(
      'GET',
      `/api/v1/campaigns/${encodeURIComponent(campaignId)}/export/payout.csv`,
      {
        accept: 'text/csv, text/plain, */*'
      }
    )
    const text = await response.text()
    return text.startsWith('\uFEFF') ? text.slice(1) : text
  }

  // ------------------------------------------------------------------
  // v1.8.2 Participant Eviction, Online Task Edit, Batch Actions,
  // Runtime RBAC Toggle & Built-in Demo Scene Lifecycle
  // ------------------------------------------------------------------

  public deleteParticipant(
    participantId: string,
    purgeProfile = false
  ): Promise<DeleteParticipantResponse> {
    return this.requestJson<DeleteParticipantResponse>(
      'DELETE',
      `/api/v1/participants/${encodeURIComponent(participantId)}`,
      {
        query: { purgeProfile: Boolean(purgeProfile) }
      }
    )
  }

  public updateTask(taskId: string, payload: UpdateTaskPayload): Promise<LiveTask> {
    const { reward, rewardPool, requiredAbilities, requiredSkills, ...rest } = payload
    const body = stripUndefined({
      ...rest,
      rewardPool: rewardPool ?? reward,
      requiredSkills: requiredSkills ?? requiredAbilities
    })
    return this.requestJson<LiveTask>(
      'PUT',
      `/api/v1/tasks/${encodeURIComponent(taskId)}`,
      { body }
    )
  }

  public batchTaskAction(payload: BatchTaskActionPayload): Promise<BatchTaskActionResponse> {
    const body = stripUndefined({
      action: String(payload.action).trim().toUpperCase(),
      taskIds: payload.taskIds,
      algorithm: payload.algorithm,
      closeReason: payload.closeReason
    })
    return this.requestJson<BatchTaskActionResponse>('POST', '/api/v1/tasks/batch', { body })
  }

  public updateAuthSettings(payload: AuthSettingsPayload): Promise<AuthStatusResponse> {
    const body = stripUndefined({
      enabled: Boolean(payload.enabled),
      workerInviteCode: payload.workerInviteCode
    })
    return this.requestJson<AuthStatusResponse>('PUT', '/api/v1/auth/settings', { body })
  }

  public seedDemoScene(): Promise<DemoSeedResponse> {
    return this.requestJson<DemoSeedResponse>('POST', '/api/v1/demo/seed', { body: {} })
  }

  public clearDemoData(
    payload: DemoClearPayload = { clearAll: true }
  ): Promise<DemoClearResponse> {
    const body = stripUndefined({
      clearVirtualOnly: payload.clearVirtualOnly,
      clearAll: payload.clearAll
    })
    return this.requestJson<DemoClearResponse>('POST', '/api/v1/demo/clear', { body })
  }
}

export default CrowdOSClient
