export type ThemeMode = 'dark' | 'light'
export type CampusKey = 'changan' | 'youyi'
export type WorkspaceMode = 'FIELD_OPS' | 'RESEARCH' | 'WORKER'

export type NodeType = 'HUMAN' | 'UAV' | 'VEHICLE'
export type ParticipantKind = 'HUMAN' | 'VIRTUAL'
export type ParticipantStatus = 'AVAILABLE' | 'BUSY' | 'OFFLINE'
export type TaskType = 'NUMERIC' | 'CATEGORICAL'
export type TaskStatus = 'READY' | 'IN_PROGRESS' | 'COMPLETED' | string
export type SseConnectionState = 'connecting' | 'connected' | 'disconnected'

export interface CampusConfig {
  key: CampusKey
  label: string
  center: [number, number]
  latMin: number
  latMax: number
  lngMin: number
  lngMax: number
  zoom: number
}

export interface CampusLandmark {
  name: string
  en: string
  x: number
  y: number
}

export const NWPU_CAMPUSES: Record<CampusKey, CampusConfig> = {
  changan: {
    key: 'changan',
    label: '西北工业大学 · 长安校区',
    center: [34.032, 108.765],
    latMin: 34.025,
    latMax: 34.039,
    lngMin: 108.756,
    lngMax: 108.774,
    zoom: 16
  },
  youyi: {
    key: 'youyi',
    label: '西北工业大学 · 友谊校区',
    center: [34.243, 108.912],
    latMin: 34.238,
    latMax: 34.248,
    lngMin: 108.906,
    lngMax: 108.918,
    zoom: 16
  }
}

export const NWPU_LANDMARKS: CampusLandmark[] = [
  { name: '图书馆', en: 'Library', x: 50, y: 52 },
  { name: '启真楼', en: 'Qizhen Hall', x: 32, y: 34 },
  { name: '翱翔体育馆', en: 'Aoxiang Gym', x: 74, y: 28 },
  { name: '南山艺堂', en: 'Nanshan Theater', x: 24, y: 72 },
  { name: '云天苑', en: 'Yuntian Yard', x: 78, y: 76 }
]

export const NODE_TYPE_LABELS: Record<NodeType, { label: string; icon: string; color: string }> = {
  HUMAN: { label: '行人终端', icon: '🚶', color: '#34d399' },
  UAV: { label: '无人机 UAV', icon: '🚁', color: '#06b6d4' },
  VEHICLE: { label: '车载节点', icon: '🚗', color: '#f59e0b' }
}

export interface AlgorithmEntry {
  name: string
  builtIn: boolean
  active: boolean
  hasPaperReference: boolean
  paperTitle: string
  authors: string
  venue: string
  year: number
  category: string
  summary: string
  supportedConstraints: string[]
}

export interface AlgorithmListResponse {
  version: string
  activeAlgorithm: string
  totalCount: number
  paperAlgorithmCount: number
  algorithms: AlgorithmEntry[]
}

export interface ActiveAlgorithmResponse {
  activeAlgorithm: string
  metadata?: {
    name?: string
    paperTitle?: string
    authors?: string
    venue?: string
    year?: number
    category?: string
    summary?: string
  }
}

export interface QualityReport {
  taskId: string
  method: string
  aggregatedNumericTruth: number | null
  aggregatedCategoryTruth: string | null
  confidence: number
  submissionCount: number
  anomalyParticipantIds: string[]
  participantQualityScores: Record<string, number>
  notes?: string
}

export interface MediaItemView {
  id: string
  taskId?: string | null
  participantId?: string | null
  fileName?: string | null
  contentType: string
  sizeBytes: number
  width?: number | null
  height?: number | null
  caption?: string | null
  createdAt: number
  url: string
}

export interface LiveTaskView {
  id: string
  title: string
  description?: string | null
  x: number
  y: number
  radius: number
  taskType: TaskType
  status: TaskStatus
  requiredSkills: string[]
  minReliability?: number | null
  maxBudget?: number | null
  rewardPool: number
  dependencyTaskIds: string[]
  minSubmissions: number
  assignedParticipantIds: string[]
  submissionCount: number
  qualityReport?: QualityReport | null
  rewardAllocations: Record<string, number>
  trueValue?: number | null
  createdAt: number
  allowedNodeTypes: string[]
  minBatteryLevel?: number | null
  minSpeed?: number | null
  minSensingRadius?: number | null
  minPayloadCapacity?: number | null
  requiredRange?: number | null
  mediaAttachments: MediaItemView[]
}

export interface CreateTaskRequest {
  title: string
  description?: string
  x: number
  y: number
  radius: number
  taskType?: TaskType
  requiredSkills?: string[]
  minReliability?: number | null
  maxBudget?: number | null
  rewardPool?: number | null
  dependencyTaskIds?: string[]
  minSubmissions?: number | null
  trueValue?: number | null
  allowedNodeTypes?: string[]
  minBatteryLevel?: number | null
  minSpeed?: number | null
  minSensingRadius?: number | null
  minPayloadCapacity?: number | null
  requiredRange?: number | null
}

export interface LiveParticipantView {
  id: string
  name: string
  x: number
  y: number
  status: ParticipantStatus
  kind: ParticipantKind
  skills: string[]
  reliability: number
  bidCost: number
  malicious: boolean
  credibility: number
  trusted: boolean
  totalRewards: number
  assignedTaskIds: string[]
  lastActiveAt: number
  nodeType: NodeType
  batteryLevel: number
  maxRange: number
  speed: number
  sensingRadius: number
  energyPerDistance: number
  payloadCapacity: number
  perturbedX?: number | null
  perturbedY?: number | null
  perturbationDistance?: number | null
}

export interface RegisterParticipantRequest {
  id?: string
  name: string
  x: number
  y: number
  skills?: string[]
  reliability?: number
  bidCost?: number
  kind?: ParticipantKind
  malicious?: boolean
  nodeType?: NodeType
  batteryLevel?: number
  maxRange?: number
  speed?: number
  sensingRadius?: number
  energyPerDistance?: number
  payloadCapacity?: number
}

export interface UpdateParticipantRequest {
  name?: string
  x?: number
  y?: number
  status?: ParticipantStatus
  skills?: string[]
  reliability?: number
  bidCost?: number
  nodeType?: NodeType
  batteryLevel?: number
}

export interface AssignmentEdge {
  taskId: string
  participantId: string
  distance: number
  payment?: number | null
}

export interface LeaderboardEntry {
  participantId: string
  name: string
  kind: string
  credibility: number
  trusted: boolean
  totalRewards: number
  completedSubmissions: number
}

export interface ServerEventPayload {
  eventId: string
  type: string
  timestamp: number
  summary: string
  data: Record<string, unknown>
}

export interface SystemHealthResponse {
  status: string
  version: string
  activeAlgorithm: string
  registeredAlgorithmCount: number
  totalTasks: number
  activeTasks: number
  completedTasks: number
  totalParticipants: number
  onlineParticipants: number
  humanParticipants: number
  virtualParticipants: number
  storageType: string
  storageDir: string
  sseSubscribers: number
  uptimeMillis: number
  nodeTypeCounts: Record<string, number>
}

export interface SystemSnapshotResponse {
  health: SystemHealthResponse
  tasks: LiveTaskView[]
  participants: LiveParticipantView[]
  assignments: AssignmentEdge[]
  leaderboard: LeaderboardEntry[]
  recentEvents: ServerEventPayload[]
}

export interface DispatchRequest {
  taskIds?: string[]
  algorithm?: string
  privacyEpsilon?: number
}

export interface IncentiveMechanismSummary {
  mechanismName: string
  winnerCount: number
  totalPayment: number
  totalValue: number
  budgetUtilization: number
  budgetFeasible: boolean
  platformUtility: number
  totalWorkerUtility: number
  avgWorkerUtility: number
  irSatisfactionRate: number
  maxTruthfulnessRegret: number
  avgTruthfulnessRegret: number
  truthfulnessPassRate: number
  incentiveCompatible: boolean
}

export interface DispatchResponse {
  algorithm: string
  dispatchedTaskCount: number
  totalAssignedWorkers: number
  totalTravelDistance: number
  totalEstimatedCost: number
  edges: AssignmentEdge[]
  auctionPayments: Record<string, number>
  meanPerturbationDistance?: number | null
  travelOverheadRatio?: number | null
  incentiveSummary?: IncentiveMechanismSummary | null
}

export interface EvaluateTaskRequest {
  method?: string
}

export interface EvaluateTaskResponse {
  taskId: string
  method: string
  qualityReport: QualityReport
  rewardAllocations: Record<string, number>
  leaderboardUpdated: boolean
}

export interface TaskSubmission {
  taskId: string
  participantId: string
  numericValue?: number | null
  categoryValue?: string | null
  payload?: string | null
  timestamp: number
}

export interface SubmitDataRequest {
  participantId: string
  numericValue?: number | null
  categoryValue?: string | null
  payload?: string | null
  autoEvaluate?: boolean
  evaluationMethod?: string
  mediaId?: string | null
}

export interface SubmissionAckResponse {
  submission: TaskSubmission
  taskSubmissionCount: number
  autoEvaluated: boolean
  evaluation?: EvaluateTaskResponse | null
  media?: MediaItemView | null
}

export interface WorkerAssignmentsResponse {
  participant: LiveParticipantView
  assignedTasks: LiveTaskView[]
  recentSubmissions: TaskSubmission[]
}

export interface HybridPresetRequest {
  preset?: string
  seed?: number
  tasks?: number
  participants?: number
  clearExisting?: boolean
}

export interface HybridSpawnRequest {
  count?: number
  seed?: number
  maliciousRatio?: number
  minReliability?: number
  maxReliability?: number
  nodeType?: string
}

export interface HybridStepRequest {
  seed?: number
  autoDispatch?: boolean
  autoEvaluate?: boolean
  evaluationMethod?: string
}

export interface HybridStepResponse {
  stepNumber: number
  movedWorkers: number
  newSubmissions: number
  dropouts: number
  evaluatedTasks: number
  snapshot: SystemSnapshotResponse
}

export interface DatasetSummary {
  id: string
  name: string
  format: string
  description: string
  participantCount: number
  taskCount: number
  timeSlots: number
}

export interface DatasetImportRequest {
  sampleId?: string
  format?: string
  rawContent?: string
  scenarioName?: string
  maxTasks?: number
  maxParticipants?: number
  timeSlots?: number
  taskRadius?: number
  seed?: number
  loadToCanvas?: boolean
  clearExisting?: boolean
}

export interface DatasetImportResponse {
  datasetId: string
  format: string
  scenario: Record<string, unknown>
  loadedToCanvas: boolean
  snapshot?: SystemSnapshotResponse | null
}

export interface SimulationResult {
  algorithmName: string
  assignmentRate: number
  completionRate: number
  totalTravelDistance: number
  totalCost: number
  workloadGini: number
  truthMae?: number | null
  runtimeMillis: number
}

export interface BenchmarkRunRequest {
  algorithms?: string[]
  preset?: string
  dataset?: string
  useCurrentCanvas?: boolean
  seed?: number
  seedCount?: number
  timeSlots?: number
  enableReliability?: boolean
  enableNoise?: boolean
  metric?: string
}

export interface BenchmarkRunResponse {
  scenarioName: string
  seed: number
  seeds: number[]
  results: SimulationResult[]
  aggregatedResults: Record<string, unknown>[]
  markdown: string
  csv: string
  latex: string
  bibtex: string
  svg: string
}

export interface ParameterSweepRequest {
  parameter: string
  values: number[]
  algorithms?: string[]
  preset?: string
  dataset?: string
  useCurrentCanvas?: boolean
  seed?: number
  seedsPerPoint?: number
  timeSlots?: number
  enableReliability?: boolean
  enableNoise?: boolean
  metric?: string
}

export interface ParameterSweepResponse {
  report: Record<string, unknown>
  metric: string
  markdown: string
  csv: string
  latex: string
  bibtex: string
  svg: string
  svgByMetric: Record<string, string>
}

export interface ParticipantPrivacyOverlay {
  participantId: string
  trueX: number
  trueY: number
  perturbedX: number
  perturbedY: number
  perturbationDistance: number
}

export interface PrivacyConfigRequest {
  enabled?: boolean
  epsilon?: number
  seed?: number
}

export interface PrivacyConfigResponse {
  enabled: boolean
  epsilon: number
  seed: number
  expectedPerturbationDistance: number
  meanPerturbationDistance: number
  maxPerturbationDistance: number
  overlays: ParticipantPrivacyOverlay[]
}

export interface PrivacyTradeoffPoint {
  epsilon: number
  theoreticalMeanPerturbation: number
  meanPerturbationDistance: number
  completionRate: number
  totalTravelDistance: number
  travelOverheadRatio: number
}

export interface PrivacyTradeoffRequest {
  epsilons?: number[]
  algorithm?: string
  preset?: string
  seed?: number
  seedsPerPoint?: number
}

export interface PrivacyTradeoffResponse {
  algorithm: string
  preset: string
  seed: number
  seedsPerPoint: number
  points: PrivacyTradeoffPoint[]
  svg: string
}

export interface IncentiveEvaluateRequest {
  budgetLimit?: number
  taskId?: string
  useCurrentParticipants?: boolean
  seed?: number
  participantCount?: number
}

export interface IncentiveEvaluateResponse {
  budgetLimit: number
  bidderCount: number
  source: string
  mechanisms: IncentiveMechanismSummary[]
  svg: string
}

export interface AgentToolStep {
  stepIndex: number
  toolName: string
  arguments: Record<string, unknown>
  success: boolean
  summary: string
  durationMs: number
}

export interface AgentChatRequest {
  prompt: string
  resetMemo?: boolean
  baseUrl?: string
  apiKey?: string
  model?: string
  language?: string
  maxSteps?: number
}

export interface AgentChatResponse {
  reply: string
  recommendedAlgorithm?: string | null
  memoHit: boolean
  memoHits: number
  toolUsed?: string | null
  actionResult?: unknown
  toolSteps: AgentToolStep[]
  stateChanged: boolean
  usedLlm: boolean
  mode: string
}

export interface CitedPaperInfo {
  algorithmName: string
  citeKey: string
  paperTitle: string
  authors: string
  venue: string
  year: number
}

export interface ExperimentAnalysisRequest {
  sourceType?: string
  language?: string
  focusMetric?: string
  title?: string
  payload?: Record<string, unknown>
  baseUrl?: string
  apiKey?: string
  model?: string
}

export interface ExperimentAnalysisResponse {
  sourceType: string
  language: string
  title: string
  executiveSummary: string
  keyFindings: string[]
  latexDiscussionSnippet: string
  markdownReport: string
  citedPapers: CitedPaperInfo[]
  usedLlm: boolean
  groundedMetrics: Record<string, unknown>
}

export interface LanAddressInfo {
  interfaceName: string
  displayName: string
  ip: string
  recommended: boolean
  workerUrl: string
  consoleUrl: string
}

export interface NetworkInfoResponse {
  scheme: string
  port: number
  httpsEnabled: boolean
  authEnabled: boolean
  primaryIp: string
  lanAddresses: LanAddressInfo[]
  recommendedWorkerUrl: string
  recommendedConsoleUrl: string
  localhostWorkerUrl: string
}

export interface AuthStatusResponse {
  enabled: boolean
  authenticated: boolean
  headerName: string
  queryParamName: string
}

export interface TrajectoryPoint {
  participantId: string
  x: number
  y: number
  lat?: number | null
  lng?: number | null
  accuracy?: number | null
  speed?: number | null
  source: string
  timestamp: number
}

export interface TrajectoryPointRequest {
  x?: number
  y?: number
  lat?: number
  lng?: number
  accuracy?: number
  speed?: number
  timestamp?: number
  source?: string
  updateLocation?: boolean
}

export interface TrajectoryReportResponse {
  participantId: string
  point: TrajectoryPoint
  totalPoints: number
  participant: LiveParticipantView
}

export interface ParticipantTrajectoryResponse {
  participantId: string
  participantName: string
  nodeType: string
  kind: string
  pointCount: number
  points: TrajectoryPoint[]
}

export interface AllTrajectoriesResponse {
  totalParticipantsWithTrajectories: number
  totalPoints: number
  trajectories: ParticipantTrajectoryResponse[]
}

export interface MediaUploadRequest {
  participantId?: string
  taskId?: string
  fileName?: string
  contentType: string
  dataBase64: string
  width?: number
  height?: number
  caption?: string
}

export interface SensorIngestRequest {
  deviceId: string
  sensorType: string
  value: number
  timestamp?: number
  taskId?: string
}

export interface SensorIngestResult {
  status: string
  accepted: boolean
  message?: string
  data?: Record<string, unknown>
}

export interface SensorSummary {
  deviceId: string
  sensorType: string
  count: number
  min: number
  max: number
  avg: number
  latest: number
  windowStart?: number
  windowEnd?: number
}

export interface ApiErrorPayload {
  status: number
  error: string
  message: string
  path?: string
  timestamp?: number
}
