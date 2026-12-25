export type ThemeMode = 'dark' | 'light'
export type CampusKey = 'changan' | 'youyi'
export type WorkspaceMode = 'FIELD_OPS' | 'RESEARCH' | 'WORKER'

export type NodeType = 'HUMAN' | 'UAV' | 'VEHICLE'
export type ParticipantKind = 'HUMAN' | 'VIRTUAL'
export type ParticipantStatus = 'AVAILABLE' | 'BUSY' | 'OFFLINE'
export type TaskType = 'NUMERIC' | 'CATEGORICAL' | 'PHOTO'
export type CoordinateMode = 'GEO' | 'SIM_GRID'
export type UserRole = 'ADMIN' | 'REVIEWER' | 'MEMBER' | 'WORKER'
export type FormFieldType =
  | 'PHOTO'
  | 'SINGLE_SELECT'
  | 'MULTI_SELECT'
  | 'NUMBER'
  | 'TEXT'
  | 'LOCATION_CHECK'
export type TaskStatus = 'READY' | 'IN_PROGRESS' | 'COMPLETED' | 'CLOSED' | string
export type TaskGroupType = 'SINGLE' | 'POLYGON_AREA' | 'POLYLINE_ROUTE' | 'SCHEDULED'
export type TaskBundleStatus = 'OPEN' | 'CLAIMED' | 'COMPLETED'
export type WorkerTier = 'TRAINEE' | 'VERIFIED' | 'EXPERT'
export type VisibleWhenOperator =
  | 'EQUALS'
  | 'NOT_EQUALS'
  | 'IN'
  | 'CONTAINS'
  | 'GT'
  | 'LT'
  | 'NON_EMPTY'
export type VerificationMode = 'MANUAL_REVIEW' | 'TRO_CONSENSUS' | 'AUTO_RULE'
export type SubmissionReviewStatus =
  | 'PENDING_REVIEW'
  | 'PENDING_SECOND_REVIEW'
  | 'APPROVED'
  | 'REJECTED'
  | 'AUTO_ACCEPTED'
export type AppealStatus = 'NONE' | 'PENDING' | 'UPHELD' | 'DENIED'
export type DatasetExportFormat = 'STANDARD' | 'YOLO' | 'COCO' | 'HUGGINGFACE' | 'GEOPACKAGE'
export type PayoutBatchStatus =
  | 'LOCKED'
  | 'APPROVED_FOR_PAYOUT'
  | 'PROCESSING'
  | 'PAID'
  | 'FAILED'
export type PayoutMethod = 'ALIPAY' | 'WECHAT_QR' | 'BANK_CAMPUS' | 'CUSTOM'
export type PayoutCsvTemplate = 'STANDARD' | 'CAMPUS_HR' | 'ALIPAY_BATCH'
export type WithdrawalStatus = 'PENDING' | 'BATCHED' | 'PAID' | 'REJECTED'
export type AssignmentResponseStatus = 'ASSIGNED' | 'ACCEPTED' | 'DECLINED'
export type CampaignStatus = 'ACTIVE' | 'ARCHIVED'
export type ReviewDecision = 'APPROVE' | 'REJECT'
export type WorkerResponseAction = 'ACCEPT' | 'DECLINE'
export type ExperimentRunKind =
  | 'BENCHMARK'
  | 'SWEEP'
  | 'PRIVACY_TRADEOFF'
  | 'INCENTIVE_AUDIT'
  | 'ANALYSIS'
  | string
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
  campaignId?: string | null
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
  sha256?: string | null
  exifTakenAt?: number | null
  exifLat?: number | null
  exifLng?: number | null
  exifDevice?: string | null
  exifSource?: string | null
  duplicateOfMediaId?: string | null
  duplicateOfTaskId?: string | null
}

export interface VisibleWhenRule {
  fieldId: string
  operator: VisibleWhenOperator | string
  value?: string | null
  values?: string[]
}

export interface FormFieldSpec {
  id: string
  label: string
  type: FormFieldType | string
  required: boolean
  placeholder?: string | null
  options?: string[]
  minValue?: number | null
  maxValue?: number | null
  unit?: string | null
  minPhotos?: number | null
  maxPhotos?: number | null
  cameraOnly?: boolean | null
  visibleWhen?: VisibleWhenRule | null
}

export interface FormTemplate {
  id: string
  name: string
  category: string
  description?: string | null
  builtin: boolean
  defaultGeofenceMeters: number
  defaultVerificationMode: VerificationMode | string
  fields: FormFieldSpec[]
  createdAt?: number
  updatedAt?: number
}

export interface UserAccountView {
  userId: string
  username: string
  displayName: string
  role: UserRole | string
  boundParticipantId?: string | null
  enabled: boolean
  createdAt: number
  lastLoginAt?: number | null
}

export interface AuthLoginResponse {
  token: string
  expiresAt: number
  user: UserAccountView
}

export interface BulkImportRequest {
  content: string
  defaultFormTemplateId?: string | null
  defaultGeofenceMeters?: number | null
  defaultRewardPool?: number | null
  defaultMinSubmissions?: number | null
  defaultVerificationMode?: VerificationMode | string
  openForClaim?: boolean
  dryRun?: boolean
}

export interface BulkImportRowPreview {
  rowIndex: number
  title: string
  description?: string | null
  latitude?: number | null
  longitude?: number | null
  geofenceMeters: number
  rewardPool: number
  minSubmissions: number
  formTemplateId?: string | null
  verificationMode: string
  requiredSkills: string[]
  valid: boolean
  error?: string | null
}

export interface BulkImportResponse {
  format: 'CSV' | 'GEOJSON' | string
  dryRun: boolean
  totalRows: number
  validRows: number
  errorRows: number
  createdCount: number
  previewRows: BulkImportRowPreview[]
  createdTasks: LiveTaskView[]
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
  verificationMode?: VerificationMode | string
  autoSettleOnMinSubmissions?: boolean
  openForClaim?: boolean
  settled?: boolean
  settledAt?: number | null
  lastTruthPreview?: EvaluateTaskResponse | null
  assignmentResponses?: Record<string, AssignmentResponseStatus | string>
  campaignId?: string | null
  pendingReviewCount?: number
  approvedSubmissionCount?: number
  rejectedSubmissionCount?: number
  submissions?: TaskSubmission[]
  latitude?: number | null
  longitude?: number | null
  geofenceMeters?: number | null
  coordinateMode?: CoordinateMode | string
  formTemplateId?: string | null
  formSchema?: FormTemplate | null
  referenceMediaId?: string | null
  referenceImageUrl?: string | null
  requireWatermark?: boolean
  parentTaskId?: string | null
  groupId?: string | null
  groupType?: TaskGroupType | string | null
  bundleId?: string | null
  slaMinutes?: number | null
  expiresAt?: number | null
  maxReassignCount?: number | null
  reassignCount?: number
  interruptedAt?: number | null
  interruptReason?: string | null
  reusedFromSubmissionId?: string | null
  workspaceId?: string | null
  goldStandard?: boolean
  goldExpectedNumeric?: number | null
  goldNumericTolerance?: number | null
  goldExpectedCategory?: string | null
  minWorkerTier?: WorkerTier | string | null
  requireSecondReview?: boolean
  annotationLabels?: string[]
  creatorUserId?: string | null
  creatorDisplayName?: string | null
  deletedAt?: number | null
  deletedBy?: string | null
  deleteReason?: string | null
}

export interface CreateTaskRequest {
  title: string
  description?: string
  x?: number
  y?: number
  radius?: number
  latitude?: number | null
  longitude?: number | null
  geofenceMeters?: number | null
  coordinateMode?: CoordinateMode | string
  formTemplateId?: string | null
  formSchema?: FormTemplate | null
  referenceMediaId?: string | null
  referenceImageUrl?: string | null
  requireWatermark?: boolean | null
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
  verificationMode?: VerificationMode
  autoSettleOnMinSubmissions?: boolean | null
  openForClaim?: boolean | null
  parentTaskId?: string | null
  groupId?: string | null
  groupType?: TaskGroupType | string | null
  bundleId?: string | null
  slaMinutes?: number | null
  expiresAt?: number | null
  maxReassignCount?: number | null
  workspaceId?: string | null
  goldStandard?: boolean | null
  goldExpectedNumeric?: number | null
  goldNumericTolerance?: number | null
  goldExpectedCategory?: string | null
  minWorkerTier?: WorkerTier | string | null
  requireSecondReview?: boolean | null
  annotationLabels?: string[]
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
  latitude?: number | null
  longitude?: number | null
  locationAccuracyMeters?: number | null
  userId?: string | null
  workerTier?: WorkerTier | string | null
  goldAttempts?: number
  goldPassed?: number
  goldAccuracy?: number
}

export interface RegisterParticipantRequest {
  id?: string
  name: string
  x?: number
  y?: number
  latitude?: number | null
  longitude?: number | null
  locationAccuracyMeters?: number | null
  userId?: string | null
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
  latitude?: number | null
  longitude?: number | null
  locationAccuracyMeters?: number | null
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
  researchEnabled?: boolean
  authEnabled?: boolean
}

export interface SystemSnapshotResponse {
  health: SystemHealthResponse
  tasks: LiveTaskView[]
  participants: LiveParticipantView[]
  assignments: AssignmentEdge[]
  leaderboard: LeaderboardEntry[]
  recentEvents: ServerEventPayload[]
  activeCampaign?: CampaignSummary | null
}

export interface DispatchRequest {
  taskIds?: string[]
  algorithm?: string
  privacyEpsilon?: number
}

export interface CandidateCheckDetail {
  participantId: string
  participantName: string
  eligible: boolean
  reasons: string[]
}

export interface UnassignedDiagnostic {
  taskId: string
  taskTitle: string
  reasonCode: string
  summary: string
  candidateDetails: CandidateCheckDetail[]
}

export interface ManualAssignRequest {
  participantIds: string[]
  force?: boolean
  note?: string
}

export interface WorkerClaimRequest {
  participantId: string
}

export interface WorkerRespondRequest {
  participantId: string
  action: WorkerResponseAction
  reason?: string
}

export interface SubmissionReviewRequest {
  decision: ReviewDecision
  reason?: string
  credibilityDelta?: number | null
  reviewer?: string
}

export interface SubmissionReviewRecord {
  reviewId: string
  campaignId?: string | null
  taskId: string
  submissionId: string
  participantId: string
  decision: ReviewDecision | string
  reason?: string | null
  credibilityDelta: number
  distanceToTask?: number | null
  distanceWarning: boolean
  reviewer?: string | null
  reviewedAt: number
}

export interface SettleTaskRequest {
  distributeRewards?: boolean
  note?: string
}

export interface CloseTaskRequest {
  reason?: string
}

export interface CampaignSummary {
  campaignId: string
  name: string
  description?: string | null
  status: CampaignStatus | string
  createdAt: number
  archivedAt?: number | null
  taskCount: number
  completedTaskCount: number
  submissionCount: number
  totalRewardPaid: number
  workspaceId?: string | null
}

export interface CampaignDetail extends CampaignSummary {
  snapshotJson?: string | null
  snapshot?: SystemSnapshotResponse | null
  mediaItems: MediaItemView[]
  reviews: SubmissionReviewRecord[]
  experimentRuns: ExperimentRunRecord[]
}

export interface ArchiveCampaignRequest {
  name?: string
  description?: string
  keepHumanWorkers?: boolean
}

export interface ArchiveCampaignResponse {
  archivedCampaign: CampaignSummary
  activeCampaign: CampaignSummary
  snapshot: SystemSnapshotResponse
}

export interface WorkerProfileResponse {
  participantId: string
  displayName: string
  nodeType: NodeType | string
  skills: string[]
  cumulativeCredibility: number
  cumulativeReliability: number
  cumulativeReward: number
  totalCompletedTasks: number
  totalApprovedSubmissions: number
  totalRejectedSubmissions: number
  firstSeenAt: number
  lastSeenAt: number
  workerTier?: WorkerTier | string | null
  goldAttempts?: number
  goldPassed?: number
  goldAccuracy?: number
}

export interface ExperimentRunRecord {
  runId: string
  campaignId?: string | null
  kind: ExperimentRunKind
  title: string
  summaryJson?: string | null
  summary: Record<string, unknown>
  createdAt: number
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
  unassignedDiagnostics?: UnassignedDiagnostic[]
}

export interface EvaluateTaskRequest {
  method?: string
  previewOnly?: boolean
}

export interface EvaluateTaskResponse {
  taskId: string
  method: string
  qualityReport: QualityReport
  rewardAllocations: Record<string, number>
  leaderboardUpdated: boolean
  previewOnly?: boolean
}

export interface TaskSubmission {
  submissionId?: string | null
  taskId: string
  participantId: string
  numericValue?: number | null
  categoryValue?: string | null
  payload?: string | null
  mediaId?: string | null
  timestamp: number
  reviewStatus?: SubmissionReviewStatus | string | null
  reviewReason?: string | null
  reviewedAt?: number | null
  reviewedBy?: string | null
  distanceToTask?: number | null
  distanceWarning?: boolean | null
  submittedX?: number | null
  submittedY?: number | null
  submittedLat?: number | null
  submittedLng?: number | null
  distanceMeters?: number | null
  gpsAccuracyMeters?: number | null
  formAnswers?: Record<string, unknown> | null
  mediaIds?: string[] | null
  antiCheatFlags?: string[] | null
  duplicateMediaId?: string | null
  duplicateTaskId?: string | null
  stalePhotoWarning?: boolean | null
  exifSource?: string | null
  exifDevice?: string | null
  exifTakenAt?: number | null
  aiReviewStatus?: 'RECOMMEND_APPROVE' | 'NEEDS_HUMAN_REVIEW' | 'RECOMMEND_REJECT' | string | null
  aiReviewScore?: number | null
  aiReviewSummary?: string | null
  aiReviewIssues?: string[] | null
  sensorReadings?: Record<string, unknown> | null
  reusedFromSubmissionId?: string | null
  goldEvaluated?: boolean | null
  goldPassed?: boolean | null
  goldScore?: number | null
  annotations?: AnnotationBox[] | null
  appealStatus?: AppealStatus | string | null
  appealReason?: string | null
  appealedAt?: number | null
  appealResolutionNote?: string | null
  appealResolvedAt?: number | null
  appealResolvedBy?: string | null
  firstReviewedBy?: string | null
  firstReviewedAt?: number | null
  payoutBatchId?: string | null
}

export interface VlmConfigView {
  enabled: boolean
  autoReviewOnSubmit: boolean
  baseUrl: string
  model: string
  hasApiKey: boolean
  minPassScore: number
  promptTemplate: string
  mode: 'REMOTE_VLM' | 'HEURISTIC_FALLBACK' | string
  updatedAt: number
}

export interface VlmConfigUpdateRequest {
  enabled?: boolean
  autoReviewOnSubmit?: boolean
  baseUrl?: string
  model?: string
  apiKey?: string
  clearApiKey?: boolean
  minPassScore?: number
  promptTemplate?: string
}

export interface AiReviewResult {
  taskId: string
  submissionId: string
  aiReviewStatus: 'RECOMMEND_APPROVE' | 'NEEDS_HUMAN_REVIEW' | 'RECOMMEND_REJECT' | string
  aiReviewScore: number
  aiReviewSummary: string
  issues: string[]
  modelUsed: string
  usedRemoteVlm: boolean
  latencyMs: number
  reviewedAt: number
}

export interface BatchReviewItem {
  taskId: string
  submissionId: string
}

export interface BatchReviewRequest {
  decision: ReviewDecision | string
  reason?: string
  credibilityDelta?: number
  reviewer?: string
  items: BatchReviewItem[]
}

export interface BatchReviewResponse {
  requested: number
  succeeded: number
  failed: number
  records: SubmissionReviewRecord[]
  errors: string[]
}

export interface WebhookView {
  id: string
  name: string
  url: string
  channelType: 'GENERIC' | 'FEISHU' | 'DINGTALK' | 'WECOM' | string
  hasSecret: boolean
  events: string[]
  enabled: boolean
  createdAt: number
  updatedAt: number
  lastTriggeredAt?: number | null
  lastStatusCode?: number | null
  lastError?: string | null
}

export interface WebhookUpsertRequest {
  name?: string
  url?: string
  channelType?: string
  secret?: string
  clearSecret?: boolean
  events?: string[]
  enabled?: boolean
}

export interface WebhookDeliveryRecord {
  deliveryId: string
  webhookId: string
  eventType: string
  httpStatus: number
  success: boolean
  latencyMs: number
  responseSnippet?: string | null
  errorMessage?: string | null
  deliveredAt: number
}

export interface SubmitDataRequest {
  participantId: string
  numericValue?: number | null
  categoryValue?: string | null
  payload?: string | null
  autoEvaluate?: boolean
  evaluationMethod?: string
  mediaId?: string | null
  mediaIds?: string[] | null
  formAnswers?: Record<string, unknown> | null
  submittedX?: number | null
  submittedY?: number | null
  submittedLat?: number | null
  submittedLng?: number | null
  gpsAccuracyMeters?: number | null
  clientTakenAt?: number | null
  sensorReadings?: Record<string, unknown> | null
  reusedFromSubmissionId?: string | null
  goldEvaluated?: boolean | null
  goldPassed?: boolean | null
  goldScore?: number | null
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
  latexByMetric?: Record<string, string>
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

export interface AgentLlmConfig {
  baseUrl?: string
  apiKey?: string
  model?: string
}

export interface AgentChatRequest {
  prompt?: string
  message?: string
  resetMemo?: boolean
  baseUrl?: string
  apiKey?: string
  model?: string
  llmConfig?: AgentLlmConfig
  language?: string
  maxSteps?: number
  workspaceMode?: WorkspaceMode
  activeRoute?: string
  selectedTaskId?: string | null
  sessionId?: string
  images?: string[]
}

export interface AgentStatusResponse {
  serverLlmConfigured: boolean
  ragProxyConfigured: boolean
  configuredModel?: string | null
  configuredBaseUrl?: string | null
  defaultMode: string
  memoEntryCount: number
  totalTools: number
  multimodalSupported?: boolean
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
  needsBootstrap?: boolean
  authMode?: string
  registrationOpen?: boolean
  allowMemberSelfPublish?: boolean
  lockAuthSettings?: boolean
  autoSandbox?: boolean
  user?: UserAccountView | null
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
  clientTakenAt?: number | null
  clientGpsLat?: number | null
  clientGpsLng?: number | null
  clientDevice?: string | null
  clientExifSource?: string | null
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

// =============================================================================
// v1.5.0 IEEE TMC Paper OS Contracts: TRAF Decomposition & Schedules,
// IRM Data Reuse & Task Bundling, Kernel InterruptManager SLA, IDW Heatmap
// =============================================================================

export interface GeoPointDto {
  lat: number
  lng: number
}

export interface PolygonDecomposeRequest {
  title: string
  description?: string
  vertices: GeoPointDto[]
  gridCols?: number | null
  gridRows?: number | null
  geofenceMeters?: number | null
  rewardPerTask?: number | null
  minSubmissions?: number | null
  verificationMode?: VerificationMode | string
  formTemplateId?: string | null
  requiredSkills?: string[]
  slaMinutes?: number | null
  openForClaim?: boolean | null
  requireWatermark?: boolean | null
}

export interface PolylineDecomposeRequest {
  title: string
  description?: string
  waypoints: GeoPointDto[]
  segmentLengthMeters?: number | null
  maxSegments?: number | null
  geofenceMeters?: number | null
  rewardPerTask?: number | null
  minSubmissions?: number | null
  verificationMode?: VerificationMode | string
  formTemplateId?: string | null
  requiredSkills?: string[]
  slaMinutes?: number | null
  openForClaim?: boolean | null
  requireWatermark?: boolean | null
}

export interface TaskGroupRecord {
  groupId: string
  campaignId?: string | null
  name: string
  description?: string | null
  groupType: TaskGroupType | string
  geometryJson?: string | null
  childTaskIds: string[]
  totalTasks: number
  completedTasks: number
  coverageRate: number
  createdAt: number
}

export interface DecomposeTaskResponse {
  group: TaskGroupRecord
  createdTasks: LiveTaskView[]
}

export interface TaskScheduleRecord {
  scheduleId: string
  campaignId?: string | null
  name: string
  description?: string | null
  intervalMinutes: number
  enabled: boolean
  taskTemplate?: CreateTaskRequest | null
  polygonRequest?: PolygonDecomposeRequest | null
  polylineRequest?: PolylineDecomposeRequest | null
  lastTriggeredAt?: number | null
  nextRunAt?: number | null
  runCount: number
  createdAt: number
}

export interface CreateScheduleRequest {
  name: string
  description?: string
  intervalMinutes?: number | null
  enabled?: boolean | null
  taskTemplate?: CreateTaskRequest | null
  polygonRequest?: PolygonDecomposeRequest | null
  polylineRequest?: PolylineDecomposeRequest | null
}

export interface ReusableDataCandidate {
  sourceTaskId: string
  sourceTaskTitle: string
  sourceSubmissionId: string
  participantId: string
  distanceMeters: number
  ageMinutes: number
  reviewStatus?: string | null
  numericValue?: number | null
  categoryValue?: string | null
  payload?: string | null
  mediaId?: string | null
  formAnswers?: Record<string, unknown> | null
  sensorReadings?: Record<string, unknown> | null
  aiReviewScore?: number | null
}

export interface ReuseDataRequest {
  sourceTaskId: string
  sourceSubmissionId: string
  note?: string
}

export interface BundleStopView {
  order: number
  taskId: string
  title: string
  latitude?: number | null
  longitude?: number | null
  rewardPool: number
  distanceFromPrevMeters: number
  status: TaskStatus
}

export interface TaskBundleRecord {
  bundleId: string
  campaignId?: string | null
  name: string
  taskIds: string[]
  orderedStops: BundleStopView[]
  totalReward: number
  estimatedRouteMeters: number
  status: TaskBundleStatus | string
  claimedByParticipantId?: string | null
  createdAt: number
  claimedAt?: number | null
}

export interface AutoBundleRequest {
  maxBundleSize?: number | null
  maxDistanceMeters?: number | null
  namePrefix?: string | null
}

export interface ClaimBundleRequest {
  participantId: string
}

export interface InterruptTaskRequest {
  reason?: string
  requeue?: boolean | null
  autoRedispatch?: boolean | null
  excludeParticipantId?: string | null
}

export interface InterruptTaskResponse {
  taskId: string
  interrupted: boolean
  requeued: boolean
  redispatched: boolean
  reassignCount: number
  previousAssignees: string[]
  newAssignees: string[]
  reason?: string | null
}

export interface SlaSweepResponse {
  checkedTasks: number
  interruptedCount: number
  redispatchedCount: number
  events: InterruptTaskResponse[]
}

export interface SpatialHeatmapCell {
  row: number
  col: number
  lat: number
  lng: number
  value: number
  weightSum: number
  sampleCount: number
}

export interface SpatialHeatmapResponse {
  metric: string
  sampleCount: number
  gridSize: number
  minLat: number
  maxLat: number
  minLng: number
  maxLng: number
  minValue: number
  maxValue: number
  meanValue: number
  power: number
  cells: SpatialHeatmapCell[]
  samples: Record<string, unknown>[]
}

// =============================================================================
// v1.6.0 Open Ecosystem & Quality-Gated Platform Contracts:
// Workspaces, Scoped Developer API Keys, Gold Standards & S3/Local Media Status
// =============================================================================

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

export interface CreateWorkspaceRequest {
  name: string
  slug?: string
  description?: string
}

export interface AppApiKeyView {
  keyId: string
  workspaceId: string
  name: string
  keyPrefix: string
  role: UserRole | string
  scopes: string[]
  enabled: boolean
  createdAt: number
  lastUsedAt?: number | null
  expiresAt?: number | null
}

export interface CreateApiKeyRequest {
  workspaceId?: string
  name: string
  role?: UserRole | string
  scopes?: string[]
  expiresInDays?: number | null
}

export interface CreateApiKeyResponse {
  apiKey: AppApiKeyView
  plaintextKey: string
}

export interface MediaStorageStatusView {
  storageType: 'LOCAL' | 'S3' | string
  endpoint?: string | null
  bucket?: string | null
  region?: string | null
  keyPrefix?: string | null
  healthy: boolean
}

// =============================================================================
// v1.8.0 Field-to-Dataset Contracts:
// 2D Bounding Box Annotations, Dual-Review & Worker Appeals,
// Multi-Format Dataset Export (YOLO/COCO/HF/GeoPackage), Payout Batches
// =============================================================================

export interface AnnotationBox {
  id: string
  label: string
  x: number
  y: number
  width: number
  height: number
  confidence?: number | null
  annotatedBy?: string | null
  annotatedAt?: number | null
}

export interface SaveAnnotationsRequest {
  annotations: AnnotationBox[]
  reviewer?: string
}

export interface SubmitAppealRequest {
  participantId: string
  reason: string
}

export interface ResolveAppealRequest {
  decision: 'UPHOLD' | 'DENY' | string
  note?: string
  reviewer?: string
  restoreCredibility?: boolean | null
}

export interface PayoutBatchItem {
  participantId: string
  displayName: string
  workerTier?: WorkerTier | string | null
  approvedCount: number
  taskIds: string[]
  submissionIds: string[]
  totalReward: number
  payoutMethod?: PayoutMethod | string | null
  accountName?: string | null
  accountMasked?: string | null
  bankOrSchoolUnit?: string | null
  qrMediaId?: string | null
  qrMediaUrl?: string | null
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
  gatewayId?: string | null
  idempotencyKey?: string | null
  approvedBy?: string | null
  approvedAt?: number | null
  receiptMediaId?: string | null
  receiptMediaUrl?: string | null
  gatewayTxId?: string | null
  failureReason?: string | null
  withdrawalRequestIds?: string[]
}

export interface CreatePayoutBatchRequest {
  workspaceId?: string
  title?: string
  notes?: string
  createdBy?: string
  withdrawalRequestIds?: string[]
  gatewayId?: string | null
}

export interface MarkPayoutBatchPaidRequest {
  paidBy?: string
  notes?: string
}

// =============================================================================
// v1.8.2 Contracts: Participant Eviction, Online Task Edit, Batch Task Actions,
// Runtime RBAC Toggle & Built-in Demo Scene Lifecycle
// =============================================================================

export interface DeleteParticipantResponse {
  deleted: boolean
  participantId: string
  purgedProfile: boolean
  releasedTaskIds: string[]
  removedEdgeCount: number
}

export interface UpdateTaskRequest {
  title?: string
  description?: string
  rewardPool?: number
  geofenceMeters?: number
  minSubmissions?: number
  slaMinutes?: number | null
  openForClaim?: boolean
  requireWatermark?: boolean
  requireSecondReview?: boolean
  verificationMode?: VerificationMode
  minWorkerTier?: WorkerTier
  requiredSkills?: string[]
  annotationLabels?: string[]
  latitude?: number
  longitude?: number
}

export type BatchTaskActionType = 'DELETE' | 'CLOSE' | 'DISPATCH'

export interface BatchTaskActionRequest {
  action: BatchTaskActionType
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

export interface AuthSettingsRequest {
  enabled?: boolean
  workerInviteCode?: string | null
  allowMemberSelfPublish?: boolean
}

export interface DemoSeedResponse {
  workerCount: number
  taskCount: number
  submissionCount: number
  message: string
  snapshot: SystemSnapshotResponse
}

export interface DemoClearRequest {
  clearVirtualOnly?: boolean
  clearAll?: boolean
}

export interface DemoClearResponse {
  removedParticipants: number
  removedTasks: number
  message: string
  snapshot: SystemSnapshotResponse
}

// =============================================================================
// v1.8.3 Milestone 15 Contracts: Bilateral MEMBER RBAC, Recycle Bin,
// Global Audit Logs & Guest Auto-Sandbox
// =============================================================================

export interface DeleteTaskResponse {
  taskId: string
  deleted: boolean
  softDeleted?: boolean
  deletedAt?: number | null
  deletedBy?: string | null
  deleteReason?: string | null
}

export interface PurgeTaskResponse {
  taskId: string
  purged: boolean
}

export interface AuditLogRecord {
  auditId: string
  workspaceId: string
  actorUserId?: string | null
  actorUsername?: string | null
  actorRole?: string | null
  action: string
  targetType?: string | null
  targetId?: string | null
  summary: string
  clientIp?: string | null
  createdAt: number
}

export interface AuditLogQueryParams {
  action?: string
  actor?: string
  limit?: number
  workspaceId?: string
}

export interface SandboxStatusResponse {
  autoSandbox: boolean
  lockAuthSettings: boolean
  sandboxTtlHours: number
  activeSandboxCount?: number
  currentWorkspaceId?: string | null
  isGuestWorkspace?: boolean
  expiresAt?: number | null
}

export interface SandboxSessionRequest {
  seedDemo?: boolean
  resetExisting?: boolean
  existingWorkspaceId?: string | null
}

export interface SandboxSessionResponse {
  workspaceId: string
  name?: string | null
  createdAt: number
  expiresAt: number
  ttlHours: number
  seeded?: boolean
  autoSandbox?: boolean
  lockAuthSettings?: boolean
  invitePath?: string | null
  message?: string | null
}

// =============================================================================
// v1.8.3 Milestone 16 Contracts: Worker Payout Profiles & QR Codes,
// Electronic Wallet & Withdrawals, Pluggable Payout Gateway SPI & Receipts
// =============================================================================

export interface WorkerPayoutProfileView {
  participantId: string
  workspaceId?: string | null
  payoutMethod: PayoutMethod | string
  accountName?: string | null
  accountMasked?: string | null
  hasAccountNumber?: boolean
  bankOrSchoolUnit?: string | null
  qrMediaId?: string | null
  qrMediaUrl?: string | null
  configured?: boolean
  updatedAt?: number | null
}

export interface UpdatePayoutProfileRequest {
  payoutMethod: PayoutMethod | string
  accountName?: string | null
  accountNumber?: string | null
  bankOrSchoolUnit?: string | null
  qrMediaId?: string | null
}

export interface WalletLedgerItem {
  entryId?: string | null
  type?: string | null
  submissionId?: string | null
  taskId?: string | null
  taskTitle?: string | null
  amountCny: number
  status: string
  payoutBatchId?: string | null
  gatewayId?: string | null
  receiptMediaId?: string | null
  receiptMediaUrl?: string | null
  gatewayTxId?: string | null
  timestamp: number
  note?: string | null
}

export interface WithdrawalRequestView {
  requestId: string
  workspaceId?: string | null
  participantId: string
  participantName?: string | null
  amountCny: number
  status: WithdrawalStatus | string
  payoutBatchId?: string | null
  note?: string | null
  createdAt: number
  processedAt?: number | null
  processedBy?: string | null
  payoutMethod?: PayoutMethod | string | null
  accountMasked?: string | null
  qrMediaId?: string | null
  qrMediaUrl?: string | null
  receiptMediaId?: string | null
  receiptMediaUrl?: string | null
}

export interface WorkerWalletView {
  participantId: string
  displayName?: string | null
  workspaceId?: string | null
  frozenPendingReviewCny: number
  availableBalanceCny: number
  batchedPendingPayoutCny?: number
  pendingWithdrawalCny?: number
  paidTotalCny: number
  totalEarnedCny?: number
  payoutProfile?: WorkerPayoutProfileView | null
  ledger: WalletLedgerItem[]
  withdrawals: WithdrawalRequestView[]
}

export interface CreateWithdrawalRequest {
  participantId: string
  amountCny?: number | null
  note?: string | null
}

export interface RejectWithdrawalRequest {
  reason?: string | null
  note?: string | null
  processedBy?: string | null
}

export interface PayoutGatewayCapabilities {
  singleLimitCny: number
  dailyLimitCny: number
  requiresRbac: boolean
  requiresDualApproval: boolean
  supportsAsyncQuery?: boolean
  supportedMethods?: string[]
}

export interface PayoutGatewayView {
  gatewayId: string
  displayName: string
  liveMoney: boolean
  configured: boolean
  description?: string | null
  capabilities: PayoutGatewayCapabilities
}

export interface ApprovePayoutBatchRequest {
  approvedBy?: string | null
  confirmationCode?: string | null
  note?: string | null
}

export interface ExecutePayoutBatchRequest {
  gatewayId?: string | null
  idempotencyKey?: string | null
  confirmationCode?: string | null
  executedBy?: string | null
  note?: string | null
}

export interface ExecutePayoutBatchResponse extends PayoutBatchRecord {
  idempotentReplay?: boolean
  dispatchMessage?: string | null
  batch?: PayoutBatchRecord | null
  statusTransitions?: string[]
}

export interface AttachPayoutReceiptRequest {
  receiptMediaId: string
  note?: string | null
  uploadedBy?: string | null
}
