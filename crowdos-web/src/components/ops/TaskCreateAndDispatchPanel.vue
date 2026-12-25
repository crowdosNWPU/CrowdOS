<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCheckbox,
  NDrawer,
  NDrawerContent,
  NDynamicTags,
  NEmpty,
  NInput,
  NInputNumber,
  NPopconfirm,
  NSelect,
  NSpace,
  NSwitch,
  NTag,
  NTooltip,
  useMessage,
  type InputInst,
  type SelectOption
} from 'naive-ui'
import {
  Award,
  Bot,
  Camera,
  CheckSquare,
  Crosshair,
  Gauge,
  ListChecks,
  Lock,
  MapPin,
  Pencil,
  Plus,
  QrCode,
  Recycle,
  RefreshCw,
  ScanEye,
  Send,
  ShieldCheck,
  Sparkles,
  Stethoscope,
  Tag as TagIcon,
  Trash2,
  Upload,
  User,
  UserPlus,
  Zap
} from 'lucide-vue-next'
import { ApiError, crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { compressImageFile } from '@/components/worker/workerUtils'
import type {
  BatchTaskActionType,
  LiveTaskView,
  TaskType,
  UnassignedDiagnostic,
  VerificationMode,
  WorkerTier
} from '@/types/crowdos'
import {
  PRESET_SKILL_KEYS,
  SKILL_CATALOG,
  formatSkillLabel,
  useI18n
} from '@/utils/i18n'
import {
  countTaskPendingReviews,
  formatSlaBadge,
  getAssignmentResponseMeta,
  getMinWorkerTierBadge,
  getTaskGroupTypeMeta,
  getTaskStatusMeta,
  getVerificationModeMeta,
  isClosedOrCompletedStatus,
  isEditableTask,
  isManualReviewTask,
  isPendingTaskStatus,
  resolveWorkerDisplayName,
  translateReasonCode
} from './opsContext'

type CollectionKind = 'PHOTO' | 'NUMERIC' | 'CATEGORICAL'
type TaskFilterKey = 'ALL' | 'PENDING' | 'IN_PROGRESS' | 'PENDING_REVIEW' | 'DONE'

const props = defineProps<{
  selectedMapPoint: { x: number; y: number; lat?: number; lng?: number } | null
  selectedTaskId?: string | null
  createDrawerOpen?: boolean
  createExpandedTrigger?: number
  selectedFormTemplateId?: string | null
}>()

const emit = defineEmits<{
  (e: 'update:createDrawerOpen', value: boolean): void
  (e: 'open-manual-assign', task: LiveTaskView): void
  (e: 'open-edit-task', task: LiveTaskView): void
  (e: 'open-review', taskId: string): void
  (e: 'open-invite'): void
  (e: 'open-bulk-import'): void
  (e: 'open-form-templates'): void
  (e: 'open-data-reuse', taskId: string): void
  (e: 'select-task', taskId: string): void
  (e: 'task-created', task: LiveTaskView): void
  (e: 'demo-seeded'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const titleInputRef = ref<InputInst | null>(null)
const taskFilter = ref<TaskFilterKey>('ALL')
const localDrawerOpen = ref(Boolean(props.createDrawerOpen))
const busyAction = ref<string | null>(null)
const interruptingTaskId = ref<string | null>(null)
const customSkillInput = ref('')
const showDiagnostics = ref(true)
const nowMs = ref<number>(Date.now())
const mapCoordSynced = ref(false)
const mapCoordPulse = ref(false)
const seedingDemo = ref(false)
const clearingDemo = ref(false)

// Batch management state
const batchMode = ref(false)
const selectedBatchIds = ref<string[]>([])
const batchBusy = ref<BatchTaskActionType | null>(null)

let slaTickTimer: number | null = null
let coordPulseTimer: number | null = null

onMounted(() => {
  slaTickTimer = window.setInterval(() => {
    nowMs.value = Date.now()
  }, 30000)
})

onBeforeUnmount(() => {
  if (slaTickTimer !== null) {
    window.clearInterval(slaTickTimer)
    slaTickTimer = null
  }
  if (coordPulseTimer !== null) {
    window.clearTimeout(coordPulseTimer)
    coordPulseTimer = null
  }
})

const ANNOTATION_LABEL_PRESETS = computed(() => [
  { name: t('路面病害', 'Road Defects'), labels: ['Crack', 'Pothole', 'Sign', 'Manhole'] },
  { name: t('校园巡检', 'Campus Patrol'), labels: ['Trash', 'Obstacle', 'Lamp', 'Bike'] },
  { name: t('交通目标', 'Traffic'), labels: ['Vehicle', 'Person', 'Sign', 'Cone'] }
])

const form = reactive({
  title: '',
  description: '',
  x: 50,
  y: 52,
  radius: 25,
  latitude: 34.032,
  longitude: 108.765,
  geofenceMeters: 150,
  formTemplateId: 'tpl_ai_dataset',
  collectionKind: 'PHOTO' as CollectionKind,
  verificationMode: 'MANUAL_REVIEW' as VerificationMode,
  rewardPool: 30,
  minSubmissions: 1,
  slaMinutes: null as number | null,
  skills: ['photo'] as string[],
  openForClaim: true,
  requireWatermark: false,
  referenceMediaId: '' as string,
  referenceImageUrl: '' as string,
  minWorkerTier: 'TRAINEE' as WorkerTier,
  goldStandard: false,
  goldExpectedNumeric: null as number | null,
  goldNumericTolerance: 0.05 as number | null,
  goldExpectedCategory: '',
  requireSecondReview: false,
  annotationLabels: [] as string[]
})
const uploadingRefPhoto = ref(false)

function setDrawerOpen(next: boolean): void {
  localDrawerOpen.value = next
  emit('update:createDrawerOpen', next)
  if (next) {
    void nextTick(() => {
      titleInputRef.value?.focus()
    })
  }
}

async function handleRefPhotoSelected(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  uploadingRefPhoto.value = true
  try {
    const compressed = await compressImageFile(file)
    const saved = await crowdosApi.uploadMedia({
      participantId: 'ADMIN',
      taskId: 'REF_SAMPLE',
      fileName: compressed.fileName,
      contentType: compressed.contentType,
      dataBase64: compressed.dataBase64,
      width: compressed.width,
      height: compressed.height,
      caption: '任务标准拍摄示范样张'
    })
    form.referenceMediaId = saved.id
    form.referenceImageUrl = crowdosApi.getMediaUrl(saved.id)
    message.success(t('已上传拍摄示范样张', 'Reference sample uploaded'))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('样张上传失败', 'Sample upload failed'))
  } finally {
    uploadingRefPhoto.value = false
  }
}

function clearRefPhoto(): void {
  form.referenceMediaId = ''
  form.referenceImageUrl = ''
}

const formTemplateOptions = computed<SelectOption[]>(() => [
  { label: t('不绑定表单（自由采集）', 'No form (Free capture)'), value: '' },
  ...store.formTemplates.map((tpl) => ({
    label: `${tpl.name}${tpl.builtin ? t(' [内置]', ' [Built-in]') : ''}`,
    value: tpl.id
  }))
])

const collectionKindOptions = computed<
  Array<{
    value: CollectionKind
    label: string
    hint: string
    icon: typeof Camera
  }>
>(() => [
  { value: 'PHOTO', label: t('拍照取证', 'Photo Capture'), hint: t('现场拍图 + 说明', 'Field photo + notes'), icon: Camera },
  { value: 'NUMERIC', label: t('数值测量', 'Numeric'), hint: t('分贝/温度读数', 'dB / Temp reading'), icon: Gauge },
  { value: 'CATEGORICAL', label: t('分类选项', 'Category'), hint: t('状态等级标注', 'Status labeling'), icon: TagIcon }
])

const verificationModeOptions = computed<SelectOption[]>(() => [
  { label: t('人工审核（拍照/实景推荐）', 'Manual Review (Photo / Field)'), value: 'MANUAL_REVIEW' },
  { label: t('群体真值发现 TRO（多人数值/分类）', 'TRO Consensus (Multi-worker)'), value: 'TRO_CONSENSUS' },
  { label: t('规则自动通过', 'Auto Rule Approval'), value: 'AUTO_RULE' }
])

const workerTierOptions = computed<SelectOption[]>(() => [
  { label: t('新手可接 (TRAINEE)', 'Trainee (TRAINEE)'), value: 'TRAINEE' },
  { label: t('认证工人 (VERIFIED)', 'Verified (VERIFIED)'), value: 'VERIFIED' },
  { label: t('专家工人 (EXPERT)', 'Expert (EXPERT)'), value: 'EXPERT' }
])

const quickTemplates: Array<{
  label: string
  labelEn: string
  title: string
  description: string
  collectionKind: CollectionKind
  verificationMode: VerificationMode
  skills: string[]
  minSubmissions: number
  rewardPool: number
}> = [
  {
    label: '实景拍照巡检',
    labelEn: 'Photo Patrol',
    title: '图书馆正门现场环境拍照取证',
    description: '请到达目标位置后拍摄清晰实景照片并简述现场情况',
    collectionKind: 'PHOTO',
    verificationMode: 'MANUAL_REVIEW',
    skills: ['photo'],
    minSubmissions: 1,
    rewardPool: 60
  },
  {
    label: '校园分贝测量',
    labelEn: 'Noise dB',
    title: '启真楼周边环境噪声数值采样',
    description: '请使用手机分贝计测量 10 秒均值并上报 dB 数值',
    collectionKind: 'NUMERIC',
    verificationMode: 'TRO_CONSENSUS',
    skills: ['noise'],
    minSubmissions: 3,
    rewardPool: 120
  },
  {
    label: '校门人流状态',
    labelEn: 'Crowd Density',
    title: '云天苑路口通行状况标注',
    description: '请现场查看路口人流密度并填写「顺畅 / 适中 / 拥挤」',
    collectionKind: 'CATEGORICAL',
    verificationMode: 'MANUAL_REVIEW',
    skills: ['traffic', 'photo'],
    minSubmissions: 2,
    rewardPool: 80
  }
]

watch(
  () => props.createDrawerOpen,
  (val) => {
    if (typeof val === 'boolean' && val !== localDrawerOpen.value) {
      localDrawerOpen.value = val
      if (val) {
        void nextTick(() => {
          titleInputRef.value?.focus()
        })
      }
    }
  }
)

watch(
  () => props.selectedMapPoint,
  (pt) => {
    if (!pt) return
    form.x = pt.x
    form.y = pt.y
    if (typeof pt.lat === 'number' && typeof pt.lng === 'number') {
      const lat = Number(pt.lat.toFixed(6))
      const lng = Number(pt.lng.toFixed(6))
      form.latitude = lat
      form.longitude = lng
      mapCoordSynced.value = true
      mapCoordPulse.value = true
      if (coordPulseTimer !== null) window.clearTimeout(coordPulseTimer)
      coordPulseTimer = window.setTimeout(() => {
        mapCoordPulse.value = false
        coordPulseTimer = null
      }, 2800)
      if (localDrawerOpen.value) {
        message.success(
          t(
            `已联动地图坐标 (${lat.toFixed(6)}, ${lng.toFixed(6)})`,
            `Synced map coords (${lat.toFixed(6)}, ${lng.toFixed(6)})`
          ),
          { duration: 2200 }
        )
      }
    }
  }
)

watch(
  () => props.selectedFormTemplateId,
  (tplId) => {
    if (tplId) {
      form.formTemplateId = tplId
      const matched = store.formTemplates.find((tpl) => tpl.id === tplId)
      if (matched) {
        form.geofenceMeters = matched.defaultGeofenceMeters || 150
      }
    }
  }
)

watch(
  () => props.createExpandedTrigger,
  (val, prev) => {
    if (val && val !== prev) {
      setDrawerOpen(true)
    }
  }
)

watch(
  () => store.lastDispatchDiagnostics,
  (diags) => {
    if (diags.length > 0) {
      showDiagnostics.value = true
    }
  }
)

watch(
  () => store.tasks.map((tk) => tk.id),
  (liveIds) => {
    const validSet = new Set(liveIds)
    selectedBatchIds.value = selectedBatchIds.value.filter((id) => validSet.has(id))
    if (liveIds.length === 0) {
      batchMode.value = false
    }
  }
)

function selectCollectionKind(kind: CollectionKind): void {
  form.collectionKind = kind
  if (kind === 'PHOTO') {
    form.verificationMode = 'MANUAL_REVIEW'
    form.minSubmissions = 1
    if (!form.skills.includes('photo')) {
      form.skills = ['photo', ...form.skills.filter((s) => s !== 'photo')]
    }
  } else if (kind === 'NUMERIC') {
    if (form.minSubmissions < 2 && form.verificationMode === 'TRO_CONSENSUS') {
      form.minSubmissions = 3
    }
  }
}

function handleVerificationModeChange(mode: VerificationMode): void {
  form.verificationMode = mode
  if (mode === 'MANUAL_REVIEW') {
    if (form.minSubmissions > 2) form.minSubmissions = 1
  } else if (mode === 'TRO_CONSENSUS') {
    if (form.minSubmissions < 2) form.minSubmissions = 3
  }
}

function applyTemplate(tpl: (typeof quickTemplates)[number]): void {
  form.title = tpl.title
  form.description = tpl.description
  form.collectionKind = tpl.collectionKind
  form.verificationMode = tpl.verificationMode
  form.skills = [...tpl.skills]
  form.minSubmissions = tpl.minSubmissions
  form.rewardPool = tpl.rewardPool
}

function toggleSkill(skill: string): void {
  const idx = form.skills.indexOf(skill)
  if (idx >= 0) {
    form.skills.splice(idx, 1)
  } else {
    form.skills.push(skill)
  }
}

function addCustomSkill(): void {
  const cleaned = customSkillInput.value.trim().replace(/^#/, '')
  if (!cleaned) return
  if (!form.skills.includes(cleaned)) {
    form.skills.push(cleaned)
  }
  customSkillInput.value = ''
}

function applyAnnotationLabelPreset(labels: string[]): void {
  const merged = new Set(form.annotationLabels)
  for (const lbl of labels) {
    if (lbl.trim()) merged.add(lbl.trim())
  }
  form.annotationLabels = Array.from(merged)
}

const taskCounts = computed(() => {
  let pending = 0
  let inProgress = 0
  let pendingReview = 0
  let done = 0
  for (const tk of store.tasks) {
    if (isPendingTaskStatus(tk.status)) pending += 1
    else if (tk.status === 'IN_PROGRESS') inProgress += 1
    else if (isClosedOrCompletedStatus(tk.status)) done += 1
    if (countTaskPendingReviews(tk) > 0) pendingReview += 1
  }
  return {
    all: store.tasks.length,
    pending,
    inProgress,
    pendingReview,
    done
  }
})

const filteredTasks = computed<LiveTaskView[]>(() => {
  return store.tasks.filter((tk) => {
    if (taskFilter.value === 'ALL') return true
    if (taskFilter.value === 'PENDING') return isPendingTaskStatus(tk.status)
    if (taskFilter.value === 'IN_PROGRESS') return tk.status === 'IN_PROGRESS'
    if (taskFilter.value === 'PENDING_REVIEW') return countTaskPendingReviews(tk) > 0
    return isClosedOrCompletedStatus(tk.status)
  })
})

const filterItems = computed(() => [
  { key: 'ALL' as TaskFilterKey, label: `${t('全部', 'All')} (${taskCounts.value.all})` },
  { key: 'PENDING' as TaskFilterKey, label: `${t('待派单', 'Pending')} (${taskCounts.value.pending})` },
  { key: 'IN_PROGRESS' as TaskFilterKey, label: `${t('采集中', 'Active')} (${taskCounts.value.inProgress})` },
  { key: 'PENDING_REVIEW' as TaskFilterKey, label: `${t('待审核', 'Review')} (${taskCounts.value.pendingReview})` },
  { key: 'DONE' as TaskFilterKey, label: `${t('已结束', 'Done')} (${taskCounts.value.done})` }
])

const allFilteredSelected = computed<boolean>(() => {
  if (filteredTasks.value.length === 0) return false
  return filteredTasks.value.every((tk) => selectedBatchIds.value.includes(tk.id))
})

function toggleBatchMode(): void {
  batchMode.value = !batchMode.value
  if (!batchMode.value) {
    selectedBatchIds.value = []
  }
}

function toggleBatchSelect(taskId: string): void {
  const idx = selectedBatchIds.value.indexOf(taskId)
  if (idx >= 0) {
    selectedBatchIds.value.splice(idx, 1)
  } else {
    selectedBatchIds.value.push(taskId)
  }
}

function toggleSelectAllFiltered(): void {
  if (allFilteredSelected.value) {
    const filteredSet = new Set(filteredTasks.value.map((tk) => tk.id))
    selectedBatchIds.value = selectedBatchIds.value.filter((id) => !filteredSet.has(id))
  } else {
    const merged = new Set(selectedBatchIds.value)
    for (const tk of filteredTasks.value) merged.add(tk.id)
    selectedBatchIds.value = Array.from(merged)
  }
}

function handleCardClick(task: LiveTaskView): void {
  if (batchMode.value) {
    toggleBatchSelect(task.id)
  } else {
    emit('select-task', task.id)
  }
}

async function handleBatchAction(action: BatchTaskActionType): Promise<void> {
  if (selectedBatchIds.value.length === 0) {
    message.warning(t('请先勾选至少 1 个任务', 'Select at least 1 task first'))
    return
  }
  batchBusy.value = action
  try {
    const res = await store.batchTaskAction({
      action,
      taskIds: [...selectedBatchIds.value],
      algorithm: action === 'DISPATCH' ? store.activeAlgorithm : undefined,
      closeReason: action === 'CLOSE' ? '管理员批量关闭' : undefined
    })
    const actionLabel =
      action === 'DISPATCH'
        ? t('批量派单', 'Batch dispatch')
        : action === 'CLOSE'
          ? t('批量关闭', 'Batch close')
          : t('批量删除', 'Batch delete')
    if (res.failedTaskIds.length > 0) {
      message.warning(
        t(
          `${actionLabel}完成：成功 ${res.succeededCount} 项，跳过/失败 ${res.failedTaskIds.length} 项`,
          `${actionLabel}: ${res.succeededCount} succeeded, ${res.failedTaskIds.length} failed`
        )
      )
    } else {
      message.success(
        t(
          `${actionLabel}成功：已处理 ${res.succeededCount} 项任务`,
          `${actionLabel} succeeded: ${res.succeededCount} task(s)`
        )
      )
    }
    if (action === 'DELETE' || action === 'CLOSE') {
      selectedBatchIds.value = []
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('批量操作失败', 'Batch action failed'))
  } finally {
    batchBusy.value = null
  }
}

async function handleSeedDemoScene(): Promise<void> {
  seedingDemo.value = true
  try {
    const res = await store.seedDemoScene()
    message.success(
      t(
        `示例场景已载入：${res.workerCount} 位真人、${res.taskCount} 个任务、${res.submissionCount} 份带标注提交`,
        `Demo scene loaded: ${res.workerCount} workers, ${res.taskCount} tasks, ${res.submissionCount} submissions`
      )
    )
    emit('demo-seeded')
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('载入示例场景失败', 'Failed to seed demo scene'))
  } finally {
    seedingDemo.value = false
  }
}

async function handleClearDemoData(): Promise<void> {
  clearingDemo.value = true
  try {
    const res = await store.clearDemoData({ clearAll: true })
    selectedBatchIds.value = []
    batchMode.value = false
    message.success(
      t(
        `已清空演示/测试数据：移除 ${res.removedTasks} 个任务、${res.removedParticipants} 个节点`,
        `Cleared demo data: ${res.removedTasks} tasks, ${res.removedParticipants} workers removed`
      )
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('清空数据失败', 'Failed to clear demo data'))
  } finally {
    clearingDemo.value = false
  }
}

function findTaskById(taskId: string): LiveTaskView | undefined {
  return store.tasks.find((tk) => tk.id === taskId)
}

function getWorkerName(participantId: string): string {
  return resolveWorkerDisplayName(participantId, store.participants, store.workerProfiles)
}

function getAssigneePills(task: LiveTaskView): Array<{
  participantId: string
  name: string
  status: string
  meta: { label: string; type: 'warning' | 'success' | 'error' }
}> {
  const responseMap = task.assignmentResponses ?? {}
  const seen = new Set<string>()
  const result: Array<{
    participantId: string
    name: string
    status: string
    meta: { label: string; type: 'warning' | 'success' | 'error' }
  }> = []

  for (const pid of task.assignedParticipantIds) {
    seen.add(pid)
    const st = responseMap[pid] ?? 'ASSIGNED'
    result.push({
      participantId: pid,
      name: getWorkerName(pid),
      status: st,
      meta: getAssignmentResponseMeta(st)
    })
  }
  for (const [pid, st] of Object.entries(responseMap)) {
    if (!seen.has(pid) && st === 'DECLINED') {
      result.push({
        participantId: pid,
        name: getWorkerName(pid),
        status: st,
        meta: getAssignmentResponseMeta(st)
      })
    }
  }
  return result
}

async function handleCreateTask(): Promise<void> {
  if (!form.title.trim()) {
    message.warning(t('请先填写实景任务标题', 'Please enter a task title first'))
    return
  }
  if (form.goldStandard) {
    if (form.collectionKind === 'NUMERIC' && form.goldExpectedNumeric === null) {
      message.warning(t('已开启暗桩题：请填写标准参考数值', 'Gold standard enabled: please enter expected numeric value'))
      return
    }
    if (form.collectionKind === 'CATEGORICAL' && !form.goldExpectedCategory.trim()) {
      message.warning(t('已开启暗桩题：请填写标准参考分类', 'Gold standard enabled: please enter expected category'))
      return
    }
  }
  busyAction.value = 'createTask'
  try {
    const taskType: TaskType = form.collectionKind === 'NUMERIC' ? 'NUMERIC' : 'CATEGORICAL'
    const autoSettle = form.verificationMode === 'AUTO_RULE'
    const created = await crowdosApi.createTask({
      title: form.title.trim(),
      description:
        form.description.trim() ||
        (form.collectionKind === 'PHOTO' ? '请到指定位置拍摄现场实景照片并提交' : undefined),
      latitude: Number(form.latitude.toFixed(6)),
      longitude: Number(form.longitude.toFixed(6)),
      geofenceMeters: form.geofenceMeters,
      coordinateMode: 'GEO',
      formTemplateId: form.formTemplateId || null,
      taskType: form.collectionKind === 'PHOTO' ? 'PHOTO' : taskType,
      requiredSkills: [...form.skills],
      rewardPool: form.rewardPool,
      minSubmissions: form.minSubmissions,
      slaMinutes: form.slaMinutes ?? null,
      verificationMode: form.verificationMode,
      autoSettleOnMinSubmissions: autoSettle,
      openForClaim: form.openForClaim,
      referenceMediaId: form.referenceMediaId || null,
      referenceImageUrl: form.referenceImageUrl || null,
      requireWatermark: form.requireWatermark,
      minWorkerTier: form.minWorkerTier,
      goldStandard: form.goldStandard,
      goldExpectedNumeric:
        form.goldStandard && form.collectionKind === 'NUMERIC' ? form.goldExpectedNumeric : null,
      goldNumericTolerance:
        form.goldStandard && form.collectionKind === 'NUMERIC'
          ? (form.goldNumericTolerance ?? 0.05)
          : null,
      goldExpectedCategory:
        form.goldStandard && form.collectionKind !== 'NUMERIC'
          ? (form.goldExpectedCategory.trim() || null)
          : null,
      requireSecondReview: form.requireSecondReview,
      annotationLabels: form.annotationLabels
        .map((s) => s.trim())
        .filter((s) => s.length > 0)
    })
    form.title = ''
    form.description = ''
    form.referenceMediaId = ''
    form.referenceImageUrl = ''
    form.minWorkerTier = 'TRAINEE'
    form.goldStandard = false
    form.goldExpectedNumeric = null
    form.goldNumericTolerance = 0.05
    form.goldExpectedCategory = ''
    form.requireSecondReview = false
    form.annotationLabels = []
    await store.refreshSnapshot()
    message.success(t(`任务「${created.title}」发布成功`, `Task "${created.title}" published`))
    emit('task-created', created)
    setDrawerOpen(false)
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('发布任务失败', 'Failed to publish task'))
  } finally {
    busyAction.value = null
  }
}

async function handleAutoDispatch(): Promise<void> {
  busyAction.value = 'dispatch'
  try {
    const res = await store.dispatchTasks({ algorithm: store.activeAlgorithm })
    const diagCount = res.unassignedDiagnostics?.length ?? 0
    if (res.dispatchedTaskCount > 0 && diagCount === 0) {
      message.success(
        t(
          `自动派单成功：共派出 ${res.dispatchedTaskCount} 个任务，匹配 ${res.totalAssignedWorkers} 人次`,
          `Auto-dispatch succeeded: ${res.dispatchedTaskCount} tasks, ${res.totalAssignedWorkers} assignments`
        )
      )
    } else if (res.dispatchedTaskCount > 0 && diagCount > 0) {
      message.warning(
        t(
          `已派出 ${res.dispatchedTaskCount} 个任务，另有 ${diagCount} 个任务未匹配到工人，请查看下方派单诊断`,
          `Dispatched ${res.dispatchedTaskCount} tasks; ${diagCount} unassigned — see diagnostics below`
        )
      )
    } else if (diagCount > 0) {
      message.warning(
        t(
          `当前有 ${diagCount} 个任务未能自动派出，请查看下方诊断原因或手动指派`,
          `${diagCount} task(s) unassigned — check diagnostics or assign manually`
        )
      )
    } else {
      message.info(t('当前没有待派单的任务', 'No pending tasks to dispatch'))
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('自动派单失败', 'Auto-dispatch failed'))
  } finally {
    busyAction.value = null
  }
}

function handleAskCrowdBotForDiagnostic(diag: UnassignedDiagnostic): void {
  const candidateLines = (diag.candidateDetails ?? [])
    .slice(0, 6)
    .map(
      (c) =>
        `- ${c.participantName || c.participantId}：${
          c.eligible ? '条件满足' : (c.reasons ?? []).join('；') || '未满足约束'
        }`
    )
    .join('\n')
  const prompt = [
    `我的实景任务「${diag.taskTitle}」(${diag.taskId}) 在自动派单时未能成功派出。`,
    `诊断原因码：${diag.reasonCode}（${translateReasonCode(diag.reasonCode)}）`,
    diag.summary ? `系统摘要：${diag.summary}` : '',
    candidateLines ? `候选工人检查明细：\n${candidateLines}` : '',
    `请用简洁的中文告诉我具体原因和最快的一步解决建议（比如要不要手动指派、调整技能/半径或扫码邀请真人）。`
  ]
    .filter(Boolean)
    .join('\n')
  store.openCrowdBotWithPrompt(prompt)
}

function handleManualAssignFromDiagnostic(diag: UnassignedDiagnostic): void {
  const found = findTaskById(diag.taskId)
  if (!found) {
    message.warning(t('未在当前任务列表中找到该任务，请刷新后再试', 'Task not found in current list'))
    return
  }
  emit('open-manual-assign', found)
}

async function handleInterruptTask(task: LiveTaskView): Promise<void> {
  interruptingTaskId.value = task.id
  try {
    const res = await crowdosApi.interruptTask(task.id, {
      reason: '管理员手动中断重派',
      requeue: true,
      autoRedispatch: true
    })
    await store.refreshSnapshot()
    if (res.redispatched && res.newAssignees.length > 0) {
      message.success(
        t(
          `任务「${task.title}」已中断并重派给 ${res.newAssignees.length} 位采集员（累计重派 ${res.reassignCount} 次）`,
          `Task "${task.title}" reassigned to ${res.newAssignees.length} worker(s)`
        )
      )
    } else if (res.requeued) {
      message.warning(
        t(
          `任务「${task.title}」已中断并重新放回待派队列（当前暂无其他可立即指派的空闲工人）`,
          `Task "${task.title}" interrupted and requeued`
        )
      )
    } else {
      message.info(t(`任务「${task.title}」已执行中断处理`, `Task "${task.title}" interrupted`))
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('中断重派失败', 'Interrupt & reassign failed'))
  } finally {
    interruptingTaskId.value = null
  }
}

async function handleCloseTask(task: LiveTaskView): Promise<void> {
  try {
    await crowdosApi.closeTask(task.id, { reason: '管理员手动关闭' })
    await store.refreshSnapshot()
    message.info(t(`已关闭任务「${task.title}」`, `Closed task "${task.title}"`))
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('关闭任务失败', 'Failed to close task'))
  }
}

async function handleDeleteTask(task: LiveTaskView, force = false): Promise<void> {
  try {
    await crowdosApi.deleteTask(task.id, { force })
    await Promise.all([store.refreshSnapshot(), store.refreshTrashedTasks()])
    message.info(
      t(
        `任务「${task.title}」已移入回收站，可随时恢复`,
        `Task "${task.title}" moved to Recycle Bin`
      )
    )
  } catch (err) {
    if (err instanceof ApiError && err.status === 409 && store.isAdmin && !force) {
      message.warning(
        t(
          '该任务已有提交记录（防销毁保护 409）。请先关闭归档，或使用管理员强制软删进回收站。',
          'Task has submissions (409 guard). Close it or use ADMIN force soft-delete.'
        )
      )
      return
    }
    message.error(err instanceof Error ? err.message : t('删除任务失败', 'Failed to delete task'))
  }
}
</script>

<template>
  <div class="flex flex-col flex-1 min-h-0 gap-3">
    <!-- Top Quick Dispatch & Batch Mode Bar -->
    <div
      class="shrink-0 flex flex-wrap items-center justify-between gap-2 px-3 py-2.5 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]"
    >
      <div class="text-xs text-[var(--crowdos-text-muted)]">
        {{ t('待派', 'Pending') }}
        <strong class="crowdos-mono text-[var(--crowdos-accent)]">{{ taskCounts.pending }}</strong>
        <span class="mx-1.5 opacity-40">·</span>
        {{ t('在线真人', 'Humans') }}
        <strong class="crowdos-mono text-emerald-600 dark:text-emerald-400">{{ store.humanWorkerCount }}</strong>
      </div>
      <NSpace :size="6" align="center">
        <NButton
          v-if="store.tasks.length > 0"
          size="tiny"
          :type="batchMode ? 'primary' : 'default'"
          secondary
          @click="toggleBatchMode"
        >
          <template #icon><ListChecks class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
          {{ batchMode ? t('退出批量', 'Exit Batch') : t('批量管理', 'Batch') }}
        </NButton>
        <NButton size="tiny" secondary @click="emit('open-invite')">
          <template #icon><QrCode class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          {{ t('扫码邀人', 'Invite') }}
        </NButton>
        <NButton
          size="tiny"
          type="primary"
          :loading="busyAction === 'dispatch'"
          @click="handleAutoDispatch"
        >
          <template #icon><Zap class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
          {{ t('一键自动派单', 'Auto Dispatch') }}
        </NButton>
      </NSpace>
    </div>

    <!-- Unassigned Diagnostics Alert Card -->
    <div
      v-if="showDiagnostics && store.lastDispatchDiagnostics.length > 0"
      class="shrink-0 max-h-44 overflow-y-auto rounded-2xl border border-amber-500/45 bg-amber-500/10 p-3 space-y-2"
    >
      <div class="flex items-start justify-between gap-2">
        <div class="flex items-start gap-2">
          <Stethoscope class="w-4 h-4 text-amber-600 dark:text-amber-400 mt-0.5 shrink-0" :stroke-width="1.85" />
          <div>
            <div class="text-xs font-semibold text-amber-900 dark:text-amber-200">
              {{ t(`派单诊断：${store.lastDispatchDiagnostics.length} 个任务暂未自动派出`, `Dispatch Diagnostics: ${store.lastDispatchDiagnostics.length} unassigned`) }}
            </div>
            <div class="text-[11px] text-amber-700/90 dark:text-amber-300/80 mt-0.5">
              {{ t('已逐人核对技能、距离与可靠度，可直接手动指定真人或让 CrowdBot 协助排查', 'Checked skills, distance & reliability. Assign manually or ask CrowdBot.') }}
            </div>
          </div>
        </div>
        <NButton size="tiny" quaternary @click="showDiagnostics = false">{{ t('收起', 'Hide') }}</NButton>
      </div>

      <div class="space-y-2">
        <div
          v-for="diag in store.lastDispatchDiagnostics"
          :key="diag.taskId"
          class="p-2.5 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-1.5"
        >
          <div>
            <div class="text-xs font-semibold text-[var(--crowdos-text)] flex items-center gap-1.5 flex-wrap">
              <span>{{ diag.taskTitle }}</span>
              <span class="crowdos-mono text-[11px] text-[var(--crowdos-text-muted)]">({{ diag.taskId }})</span>
              <NTag size="tiny" type="error" round :bordered="false">
                {{ translateReasonCode(diag.reasonCode) }}
              </NTag>
            </div>
            <p class="m-0 mt-1 text-xs text-[var(--crowdos-text-muted)]">
              {{ diag.summary }}
            </p>
          </div>

          <div
            v-if="diag.candidateDetails && diag.candidateDetails.length > 0"
            class="space-y-1 pl-2.5 border-l-2 border-amber-400/70"
          >
            <div
              v-for="cand in diag.candidateDetails"
              :key="cand.participantId"
              class="text-[11px] text-[var(--crowdos-text-muted)] flex flex-wrap items-center gap-1.5"
            >
              <strong class="text-[var(--crowdos-text)]">{{ cand.participantName || cand.participantId }}</strong>
              <span v-if="cand.eligible" class="text-emerald-600 dark:text-emerald-400">{{ t('满足约束', 'Eligible') }}</span>
              <span v-else class="text-rose-600 dark:text-rose-400">
                {{ (cand.reasons ?? []).join(' · ') || t('不满足派单条件', 'Not eligible') }}
              </span>
            </div>
          </div>

          <div class="flex flex-wrap items-center gap-2 pt-0.5">
            <NButton
              size="tiny"
              type="primary"
              @click="handleManualAssignFromDiagnostic(diag)"
            >
              <template #icon><UserPlus class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              {{ t('仍手动指派给指定真人', 'Manual Assign') }}
            </NButton>
            <NButton
              size="tiny"
              type="info"
              secondary
              @click="handleAskCrowdBotForDiagnostic(diag)"
            >
              <template #icon><Bot class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              {{ t('问问 CrowdBot 怎么解决', 'Ask CrowdBot') }}
            </NButton>
          </div>
        </div>
      </div>
    </div>

    <!-- Task Filter Strip -->
    <div class="shrink-0 flex flex-wrap items-center justify-between gap-1.5">
      <div class="flex flex-wrap items-center gap-1.5">
        <button
          v-for="item in filterItems"
          :key="item.key"
          type="button"
          class="px-2.5 py-1 rounded-lg text-xs border transition-colors cursor-pointer"
          :class="
            taskFilter === item.key
              ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] font-semibold'
              : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)]'
          "
          @click="taskFilter = item.key"
        >
          {{ item.label }}
        </button>
      </div>

      <NPopconfirm
        v-if="!batchMode && store.tasks.length > 0 && store.isAdmin"
        @positive-click="handleClearDemoData"
      >
        <template #trigger>
          <NButton size="tiny" quaternary type="error" :loading="clearingDemo">
            <template #icon><Trash2 class="w-3 h-3" :stroke-width="1.8" /></template>
            {{ t('清空演示/测试数据', 'Clear Demo') }}
          </NButton>
        </template>
        {{ t('确定清空当前活跃任务与演示/测试节点吗？（已归档历史场次不受影响）', 'Clear all active tasks and demo/test workers? Archived campaigns are preserved.') }}
      </NPopconfirm>
    </div>

    <!-- Pure Scrollable Task List (Fills remaining height cleanly inside xl:h-[670px]) -->
    <div class="flex-1 min-h-0 overflow-y-auto pr-1">
      <!-- Empty State: Zero Tasks -> Quick Create + Built-in 1-Click Demo Mode -->
      <div
        v-if="store.tasks.length === 0"
        class="h-full min-h-[300px] flex flex-col items-center justify-center text-center px-5 py-8 rounded-2xl border border-dashed border-[var(--crowdos-border-strong)] bg-[var(--crowdos-surface-muted)]/35 gap-4"
      >
        <div class="w-12 h-12 rounded-2xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center">
          <MapPin class="w-6 h-6" :stroke-width="1.8" />
        </div>
        <div class="space-y-1 max-w-xs">
          <div class="text-sm font-semibold text-[var(--crowdos-text)]">
            {{ t('当前暂无实景采集任务', 'No Field Tasks Yet') }}
          </div>
          <p class="m-0 text-xs text-[var(--crowdos-text-muted)] leading-relaxed">
            {{ t('点击左侧地图选点后发布第一个实景任务，或一键载入西工大长安校区完整示例场景体验全流程。', 'Pick a spot on the map to publish your first task, or load the built-in campus demo scene in one click.') }}
          </p>
        </div>

        <div class="flex flex-wrap items-center justify-center gap-2">
          <NButton size="small" type="primary" @click="setDrawerOpen(true)">
            <template #icon><Plus class="w-4 h-4" :stroke-width="2" /></template>
            {{ t('发布首个任务', 'Publish First Task') }}
          </NButton>
          <NButton
            size="small"
            type="info"
            secondary
            :loading="seedingDemo"
            @click="handleSeedDemoScene"
          >
            <template #icon><Sparkles class="w-4 h-4" :stroke-width="1.85" /></template>
            {{ t('载入示例场景', 'Load Demo Scene') }}
          </NButton>
        </div>

        <NPopconfirm v-if="store.participants.length > 0" @positive-click="handleClearDemoData">
          <template #trigger>
            <NButton size="tiny" quaternary type="error" :loading="clearingDemo">
              <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              {{ t('清空演示/测试数据', 'Clear Demo / Test Data') }}
            </NButton>
          </template>
          {{ t('确定清空当前场次的演示与测试数据吗？', 'Clear all active demo/test data?') }}
        </NPopconfirm>
      </div>

      <!-- Filtered Empty State -->
      <div v-else-if="filteredTasks.length === 0" class="py-10 flex flex-col items-center gap-3">
        <NEmpty :description="t('当前筛选条件下暂无任务', 'No tasks match this filter')" />
        <NButton size="tiny" secondary @click="taskFilter = 'ALL'">
          {{ t('查看全部任务', 'Show All Tasks') }}
        </NButton>
      </div>

      <!-- Task Cards -->
      <div v-else class="space-y-2.5 pb-1">
        <div
          v-for="task in filteredTasks"
          :key="task.id"
          class="p-3.5 rounded-2xl border transition-all cursor-pointer"
          :class="[
            batchMode && selectedBatchIds.includes(task.id)
              ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)] ring-1 ring-blue-500/30'
              : props.selectedTaskId === task.id
                ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)] shadow-sm'
                : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:border-blue-500/35'
          ]"
          @click="handleCardClick(task)"
        >
          <div class="flex items-start gap-2.5">
            <div v-if="batchMode" class="pt-0.5 shrink-0" @click.stop>
              <NCheckbox
                :checked="selectedBatchIds.includes(task.id)"
                @update:checked="() => toggleBatchSelect(task.id)"
              />
            </div>

            <div class="flex-1 min-w-0 space-y-1.5">
              <div class="flex items-center gap-1.5 flex-wrap">
                <span class="font-semibold text-[13.5px] text-[var(--crowdos-text)]">
                  {{ task.title }}
                </span>
                <NTag size="tiny" :type="getTaskStatusMeta(task.status).type" round>
                  {{ getTaskStatusMeta(task.status).label }}
                </NTag>
                <NTag
                  v-if="isManualReviewTask(task)"
                  size="tiny"
                  type="info"
                  :bordered="false"
                  round
                >
                  {{ t('人工审图验收', 'Manual Review') }}
                </NTag>
                <NTag
                  v-else
                  size="tiny"
                  :type="getVerificationModeMeta(task.verificationMode).type"
                  :bordered="false"
                  round
                >
                  {{ getVerificationModeMeta(task.verificationMode).shortLabel }}
                </NTag>
                <NTag v-if="task.requireSecondReview" size="tiny" type="info" :bordered="false" round>
                  {{ t('双审', 'Dual') }}
                </NTag>
                <NTag
                  v-if="task.annotationLabels && task.annotationLabels.length > 0"
                  size="tiny"
                  type="default"
                  :bordered="false"
                  round
                >
                  {{ task.annotationLabels.length }} {{ t('类标注', 'labels') }}
                </NTag>
                <NTag v-if="task.goldStandard" size="tiny" type="warning" round>
                  {{ t('暗桩题', 'Gold') }}
                </NTag>
                <NTag
                  v-if="getMinWorkerTierBadge(task.minWorkerTier)"
                  size="tiny"
                  :type="getMinWorkerTierBadge(task.minWorkerTier)!.type"
                  :bordered="false"
                  round
                >
                  {{ getMinWorkerTierBadge(task.minWorkerTier)!.label }}
                </NTag>
                <NTag
                  v-if="task.openForClaim && !isClosedOrCompletedStatus(task.status)"
                  size="tiny"
                  type="success"
                  :bordered="false"
                >
                  {{ t('公开可抢', 'Open') }}
                </NTag>
                <NTag
                  v-if="countTaskPendingReviews(task) > 0"
                  size="tiny"
                  type="error"
                  round
                  class="cursor-pointer"
                  @click.stop="emit('open-review', task.id)"
                >
                  {{ t(`待审 ${countTaskPendingReviews(task)} 份`, `${countTaskPendingReviews(task)} pending`) }}
                </NTag>
                <NTag v-if="task.settled" size="tiny" type="success" :bordered="false">
                  {{ t('已结单发奖', 'Settled') }}
                </NTag>
                <NTag
                  v-if="getTaskGroupTypeMeta(task.groupType)"
                  size="tiny"
                  :type="getTaskGroupTypeMeta(task.groupType)!.type"
                  :bordered="false"
                  round
                >
                  {{ getTaskGroupTypeMeta(task.groupType)!.label }}
                </NTag>
                <NTag v-if="task.bundleId" size="tiny" type="info" :bordered="false" round>
                  {{ t('任务包', 'Bundle') }} {{ task.bundleId.slice(-6) }}
                </NTag>
                <NTag
                  v-if="formatSlaBadge(task, nowMs)"
                  size="tiny"
                  :type="formatSlaBadge(task, nowMs)!.type"
                  :bordered="formatSlaBadge(task, nowMs)!.expired"
                  round
                >
                  {{ formatSlaBadge(task, nowMs)!.label }}
                </NTag>
                <NTag v-if="(task.reassignCount ?? 0) > 0" size="tiny" type="warning" :bordered="false" round>
                  {{ t(`重派 ${task.reassignCount} 次`, `Reassigned ${task.reassignCount}x`) }}
                </NTag>
                <NTag v-if="task.reusedFromSubmissionId" size="tiny" type="success" :bordered="false" round>
                  {{ t('已复用结果', 'Reused') }}
                </NTag>
              </div>

              <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap items-center gap-x-2.5 gap-y-0.5">
                <span>{{ task.id }}</span>
                <span class="text-amber-600 dark:text-amber-400 font-semibold">¥{{ task.rewardPool }}</span>
                <span>{{ t('提交', 'Sub') }} {{ task.submissionCount }}/{{ task.minSubmissions }}</span>
                <span v-if="(task.approvedSubmissionCount ?? 0) > 0" class="text-emerald-600 dark:text-emerald-400">
                  {{ t('通过', 'OK') }} {{ task.approvedSubmissionCount }}
                </span>
                <span v-if="(task.rejectedSubmissionCount ?? 0) > 0" class="text-rose-500">
                  {{ t('驳回', 'Rej') }} {{ task.rejectedSubmissionCount }}
                </span>
                <span
                  v-if="task.creatorDisplayName"
                  class="inline-flex items-center gap-1 px-1.5 py-0.5 rounded-md bg-[var(--crowdos-surface-muted)] text-[10.5px] font-sans text-[var(--crowdos-text-muted)]"
                >
                  <User class="w-3 h-3 shrink-0" :stroke-width="1.8" />
                  {{ t(`由 ${task.creatorDisplayName} 发布`, `By ${task.creatorDisplayName}`) }}
                </span>
              </div>

              <!-- Bilingual Skill Chips -->
              <div v-if="task.requiredSkills.length > 0" class="pt-0.5 flex flex-wrap gap-1">
                <NTag
                  v-for="sk in task.requiredSkills"
                  :key="sk"
                  size="tiny"
                  :bordered="false"
                  type="default"
                >
                  {{ formatSkillLabel(sk) }}
                </NTag>
              </div>

              <!-- Assignee Acceptance Status Badges -->
              <div v-if="getAssigneePills(task).length > 0" class="pt-0.5 flex flex-wrap items-center gap-1.5">
                <span class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('指派动态：', 'Assignees:') }}</span>
                <NTag
                  v-for="ap in getAssigneePills(task)"
                  :key="ap.participantId"
                  size="tiny"
                  :type="ap.meta.type"
                  round
                  :bordered="false"
                >
                  {{ ap.name }} · {{ ap.meta.label }}
                </NTag>
              </div>

              <!-- Calm Action Bar (Gated by Ownership: ADMIN or Creator) -->
              <div class="pt-2.5 mt-1.5 border-t border-[var(--crowdos-border)] flex flex-wrap items-center justify-between gap-1.5">
                <NSpace :size="6">
                  <template v-if="isEditableTask(task)">
                    <NButton
                      v-if="store.canManageTask(task)"
                      size="tiny"
                      secondary
                      @click.stop="emit('open-edit-task', task)"
                    >
                      <template #icon><Pencil class="w-3 h-3" :stroke-width="1.8" /></template>
                      {{ t('编辑', 'Edit') }}
                    </NButton>
                    <NTooltip v-else trigger="hover">
                      <template #trigger>
                        <NButton size="tiny" secondary disabled @click.stop>
                          <template #icon><Pencil class="w-3 h-3" :stroke-width="1.8" /></template>
                          {{ t('编辑', 'Edit') }}
                        </NButton>
                      </template>
                      {{ t('仅管理员或该任务发布者本人可编辑', 'Only ADMIN or task creator can edit') }}
                    </NTooltip>
                  </template>
                  <NButton
                    v-if="!isClosedOrCompletedStatus(task.status) && store.canManageTask(task)"
                    size="tiny"
                    type="primary"
                    secondary
                    @click.stop="emit('open-manual-assign', task)"
                  >
                    <template #icon><UserPlus class="w-3 h-3" :stroke-width="1.8" /></template>
                    {{ t('手动指派', 'Assign') }}
                  </NButton>
                  <NButton
                    v-if="!isClosedOrCompletedStatus(task.status) && store.canManageTask(task)"
                    size="tiny"
                    secondary
                    :loading="interruptingTaskId === task.id"
                    @click.stop="handleInterruptTask(task)"
                  >
                    <template #icon><RefreshCw class="w-3 h-3" :stroke-width="1.8" /></template>
                    {{ t('中断重派', 'Reassign') }}
                  </NButton>
                  <NButton
                    v-if="!isClosedOrCompletedStatus(task.status) && store.canManageTask(task)"
                    size="tiny"
                    secondary
                    @click.stop="emit('open-data-reuse', task.id)"
                  >
                    <template #icon><Recycle class="w-3 h-3" :stroke-width="1.8" /></template>
                    {{ t('查复用', 'Reuse') }}
                  </NButton>
                  <NButton
                    v-if="task.submissionCount > 0 || (task.submissions && task.submissions.length > 0)"
                    size="tiny"
                    :type="countTaskPendingReviews(task) > 0 ? 'warning' : 'info'"
                    secondary
                    @click.stop="emit('open-review', task.id)"
                  >
                    <template #icon><ScanEye class="w-3 h-3" :stroke-width="1.8" /></template>
                    {{ isManualReviewTask(task) ? t('审图与结单', 'Review') : t('查看提交', 'Inspect') }} ({{ task.submissionCount }})
                  </NButton>
                </NSpace>

                <NSpace :size="4">
                  <NPopconfirm
                    v-if="!isClosedOrCompletedStatus(task.status) && store.canManageTask(task)"
                    @positive-click="handleCloseTask(task)"
                  >
                    <template #trigger>
                      <NButton size="tiny" quaternary @click.stop>
                        <template #icon><Lock class="w-3 h-3" :stroke-width="1.8" /></template>
                        {{ t('关闭', 'Close') }}
                      </NButton>
                    </template>
                    {{ t(`确定手动关闭任务「${task.title}」吗？（不发放奖励）`, `Close task "${task.title}" without rewards?`) }}
                  </NPopconfirm>

                  <NPopconfirm
                    v-if="store.canManageTask(task)"
                    @positive-click="
                      handleDeleteTask(
                        task,
                        store.isAdmin && (task.submissionCount > 0 || isClosedOrCompletedStatus(task.status))
                      )
                    "
                  >
                    <template #trigger>
                      <NButton size="tiny" type="error" quaternary @click.stop>
                        {{ t('删除', 'Delete') }}
                      </NButton>
                    </template>
                    {{
                      task.submissionCount > 0 && store.isAdmin
                        ? t(
                            `该任务已有 ${task.submissionCount} 份提交，确认管理员强制软删除并移入回收站吗？（可随时恢复）`,
                            `Task has ${task.submissionCount} submission(s). Force soft-delete to Recycle Bin? (Restorable)`
                          )
                        : t(
                            `确定将任务「${task.title}」移入回收站吗？（可在回收站一键恢复）`,
                            `Move task "${task.title}" to Recycle Bin? (Restorable)`
                          )
                    }}
                  </NPopconfirm>

                  <NTooltip v-else trigger="hover">
                    <template #trigger>
                      <NButton size="tiny" type="error" quaternary disabled @click.stop>
                        {{ t('删除', 'Delete') }}
                      </NButton>
                    </template>
                    {{ t('仅管理员或该任务发布者本人可删除', 'Only ADMIN or task creator can delete') }}
                  </NTooltip>
                </NSpace>
              </div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- Compact Floating Batch Management Action Bar -->
    <Transition name="crowdos-sheet-up">
      <div
        v-if="batchMode"
        class="shrink-0 p-2.5 rounded-2xl border border-blue-500/35 bg-[var(--crowdos-surface-muted)] shadow-md space-y-2"
      >
        <div class="flex items-center justify-between gap-2 text-xs">
          <div class="flex items-center gap-2">
            <CheckSquare class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.9" />
            <span class="font-medium text-[var(--crowdos-text)]">
              {{ t(`已选 ${selectedBatchIds.length} 项`, `${selectedBatchIds.length} selected`) }}
            </span>
          </div>
          <NSpace :size="4">
            <NButton size="tiny" quaternary @click="toggleSelectAllFiltered">
              {{ allFilteredSelected ? t('取消全选', 'Deselect All') : t('全选', 'Select All') }}
            </NButton>
            <NButton size="tiny" quaternary @click="toggleBatchMode">
              {{ t('完成', 'Done') }}
            </NButton>
          </NSpace>
        </div>

        <div class="flex flex-wrap items-center gap-1.5">
          <NButton
            size="tiny"
            type="primary"
            :disabled="selectedBatchIds.length === 0"
            :loading="batchBusy === 'DISPATCH'"
            @click="handleBatchAction('DISPATCH')"
          >
            <template #icon><Zap class="w-3 h-3" :stroke-width="1.85" /></template>
            {{ t('批量派单', 'Batch Dispatch') }}
          </NButton>

          <NPopconfirm @positive-click="handleBatchAction('CLOSE')">
            <template #trigger>
              <NButton
                size="tiny"
                secondary
                :disabled="selectedBatchIds.length === 0"
                :loading="batchBusy === 'CLOSE'"
              >
                <template #icon><Lock class="w-3 h-3" :stroke-width="1.8" /></template>
                {{ t('批量关闭', 'Batch Close') }}
              </NButton>
            </template>
            {{ t(`确定批量关闭选中的 ${selectedBatchIds.length} 项任务吗？`, `Close ${selectedBatchIds.length} selected task(s)?`) }}
          </NPopconfirm>

          <NPopconfirm @positive-click="handleBatchAction('DELETE')">
            <template #trigger>
              <NButton
                size="tiny"
                type="error"
                secondary
                :disabled="selectedBatchIds.length === 0"
                :loading="batchBusy === 'DELETE'"
              >
                <template #icon><Trash2 class="w-3 h-3" :stroke-width="1.8" /></template>
                {{ t('批量删除', 'Batch Delete') }}
              </NButton>
            </template>
            {{ t(`确定永久删除选中的 ${selectedBatchIds.length} 项任务吗？不可恢复。`, `Permanently delete ${selectedBatchIds.length} selected task(s)?`) }}
          </NPopconfirm>
        </div>
      </div>
    </Transition>

    <!-- Non-Blocking Right Slide-Over Task Creation Drawer (Option A) -->
    <NDrawer
      :show="localDrawerOpen"
      :width="460"
      placement="right"
      :show-mask="false"
      :mask-closable="false"
      :trap-focus="false"
      :block-scroll="false"
      :close-on-esc="true"
      style="max-width: 96vw; box-shadow: -14px 0 42px -12px rgba(15, 23, 42, 0.24); border-left: 1px solid var(--crowdos-border-strong);"
      @update:show="setDrawerOpen"
    >
      <NDrawerContent closable :native-scrollbar="false">
        <template #header>
          <div class="flex items-center gap-2 flex-wrap">
            <Plus class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="2.1" />
            <span class="text-sm font-semibold text-[var(--crowdos-text)]">
              {{ t('发布实景采集任务', 'Publish Field Sensing Task') }}
            </span>
            <NTag
              size="tiny"
              :type="mapCoordSynced ? 'success' : 'info'"
              :bordered="false"
              round
            >
              {{ mapCoordSynced ? t('已联动地图坐标', 'Map Coords Synced') : t('点击左侧地图选点', 'Click Map to Pick') }}
            </NTag>
          </div>
        </template>

        <div class="space-y-3.5 py-0.5">
          <!-- One-click Quick Templates -->
          <div class="flex flex-wrap items-center gap-1.5">
            <span class="text-[11px] text-[var(--crowdos-text-muted)]">{{ t('快速模板：', 'Templates:') }}</span>
            <button
              v-for="tpl in quickTemplates"
              :key="tpl.label"
              type="button"
              class="px-2.5 py-0.5 text-[11px] rounded-full border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:border-blue-500/50 hover:text-[var(--crowdos-accent)] transition-colors cursor-pointer"
              @click="applyTemplate(tpl)"
            >
              {{ t(tpl.label, tpl.labelEn) }}
            </button>
          </div>

          <NInput
            ref="titleInputRef"
            v-model:value="form.title"
            size="small"
            :placeholder="t('任务标题，例如：图书馆南广场现场环境拍照取证', 'Task title, e.g. Library south plaza photo check')"
          />

          <NInput
            v-model:value="form.description"
            size="small"
            :placeholder="t('采集说明（可选）：拍摄角度、注意事项或现场要求', 'Instructions (optional): angle, guidelines, notes')"
          />

          <!-- Collection Type Selector -->
          <div class="grid grid-cols-3 gap-2">
            <button
              v-for="opt in collectionKindOptions"
              :key="opt.value"
              type="button"
              class="p-2.5 rounded-xl border text-left transition-all cursor-pointer"
              :class="
                form.collectionKind === opt.value
                  ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)]'
                  : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:border-blue-500/40'
              "
              @click="selectCollectionKind(opt.value)"
            >
              <div class="flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
                <component :is="opt.icon" class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
                <span class="truncate">{{ opt.label }}</span>
              </div>
              <div class="text-[10px] text-[var(--crowdos-text-muted)] mt-0.5 truncate">{{ opt.hint }}</div>
            </button>
          </div>

          <!-- WGS84 Coordinates & Real Meter Geofence (precision=6 fixes Naive UI strikethrough) -->
          <div
            class="p-2.5 rounded-xl border transition-all space-y-2"
            :class="
              mapCoordPulse
                ? 'border-emerald-500/60 bg-emerald-500/10 ring-2 ring-emerald-500/20'
                : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/55'
            "
          >
            <div class="flex items-center justify-between gap-2 text-[11px]">
              <span class="inline-flex items-center gap-1 font-medium text-[var(--crowdos-text)]">
                <MapPin class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
                {{ t('目标 WGS84 坐标与围栏', 'Target WGS84 & Geofence') }}
              </span>
              <span
                class="text-[10px] font-medium"
                :class="mapCoordSynced ? 'text-emerald-600 dark:text-emerald-400' : 'text-[var(--crowdos-text-muted)]'"
              >
                {{ mapCoordSynced ? t('已联动地图坐标', 'Synced with map') : t('可直接点击左侧地图更新', 'Click map on left to sync') }}
              </span>
            </div>
            <div class="grid grid-cols-3 gap-2">
              <NInputNumber
                v-model:value="form.latitude"
                size="small"
                :show-button="false"
                :min="-90"
                :max="90"
                :step="0.0001"
                :precision="6"
              >
                <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">{{ t('纬', 'Lat') }}</span></template>
              </NInputNumber>
              <NInputNumber
                v-model:value="form.longitude"
                size="small"
                :show-button="false"
                :min="-180"
                :max="180"
                :step="0.0001"
                :precision="6"
              >
                <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">{{ t('经', 'Lng') }}</span></template>
              </NInputNumber>
              <NInputNumber
                v-model:value="form.geofenceMeters"
                size="small"
                :show-button="false"
                :min="10"
                :max="50000"
                :step="10"
              >
                <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">{{ t('围栏', 'Rad') }}</span></template>
                <template #suffix><span class="text-[10px] text-[var(--crowdos-text-muted)]">m</span></template>
              </NInputNumber>
            </div>
          </div>

          <!-- Form Template Selector -->
          <div class="space-y-1">
            <div class="flex items-center justify-between text-[11px] text-[var(--crowdos-text-muted)] font-medium">
              <span>{{ t('采集表单模板', 'Collection Form Template') }}</span>
              <span class="inline-flex items-center gap-2.5">
                <a class="text-[var(--crowdos-accent)] hover:underline cursor-pointer" @click="emit('open-form-templates')">
                  {{ t('管理表单', 'Manage') }}
                </a>
                <a class="inline-flex items-center gap-1 text-emerald-600 dark:text-emerald-400 hover:underline cursor-pointer" @click="emit('open-bulk-import')">
                  <Upload class="w-3 h-3" :stroke-width="1.8" />
                  {{ t('批量导点', 'Bulk Import') }}
                </a>
              </span>
            </div>
            <NSelect
              v-model:value="form.formTemplateId"
              :options="formTemplateOptions"
              size="small"
            />
          </div>

          <!-- Verification Mode & Worker Tier Gate -->
          <div class="grid grid-cols-1 sm:grid-cols-2 gap-2">
            <div class="space-y-1">
              <div class="text-[11px] text-[var(--crowdos-text-muted)] font-medium">{{ t('验收方式', 'Verification') }}</div>
              <NSelect
                :value="form.verificationMode"
                :options="verificationModeOptions"
                size="small"
                @update:value="(v) => handleVerificationModeChange(v as VerificationMode)"
              />
            </div>
            <div class="space-y-1">
              <div class="text-[11px] text-[var(--crowdos-text-muted)] font-medium">{{ t('工人准入等级', 'Min Tier') }}</div>
              <NSelect
                v-model:value="form.minWorkerTier"
                :options="workerTierOptions"
                size="small"
              />
            </div>
          </div>

          <!-- Reward, Min Submissions & SLA -->
          <div class="grid grid-cols-3 gap-2">
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('奖励池 (¥)', 'Reward (¥)') }}</div>
              <NInputNumber v-model:value="form.rewardPool" size="small" :show-button="false" :min="0" :step="10" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('期望份数', 'Target Qty') }}</div>
              <NInputNumber v-model:value="form.minSubmissions" size="small" :show-button="false" :min="1" :max="30" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('SLA 超时分钟', 'SLA (min)') }}</div>
              <NInputNumber
                v-model:value="form.slaMinutes"
                size="small"
                :show-button="false"
                :min="1"
                :max="10080"
                clearable
                :placeholder="t('不限时', 'No limit')"
                class="w-full"
              />
            </div>
          </div>

          <!-- Gold Standard Toggle & Answer Panel -->
          <div
            class="p-2.5 rounded-xl border transition-colors space-y-2"
            :class="
              form.goldStandard
                ? 'border-amber-500/45 bg-amber-500/10'
                : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)]'
            "
          >
            <div class="flex items-center justify-between gap-2">
              <label class="inline-flex items-center gap-2 cursor-pointer text-xs font-medium text-[var(--crowdos-text)]">
                <NSwitch v-model:value="form.goldStandard" size="small" />
                <Award class="w-3.5 h-3.5 text-amber-500 shrink-0" :stroke-width="1.8" />
                <span>{{ t('黄金标准暗桩题 (Gold Standard)', 'Gold Standard QA Task') }}</span>
              </label>
              <NTag v-if="form.goldStandard" size="tiny" type="warning" round :bordered="false">
                {{ t('自动判分', 'Auto-graded') }}
              </NTag>
            </div>

            <div v-if="form.goldStandard" class="space-y-2 pt-1">
              <div v-if="form.collectionKind === 'NUMERIC'" class="grid grid-cols-2 gap-2">
                <div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('标准参考数值 *', 'Expected Value *') }}</div>
                  <NInputNumber
                    v-model:value="form.goldExpectedNumeric"
                    size="small"
                    :step="0.5"
                    placeholder="55.0"
                    class="w-full"
                  />
                </div>
                <div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('允许容差', 'Tolerance') }}</div>
                  <NInputNumber
                    v-model:value="form.goldNumericTolerance"
                    size="small"
                    :min="0"
                    :step="0.01"
                    placeholder="0.05"
                    class="w-full"
                  />
                </div>
              </div>
              <div v-else class="space-y-1">
                <div class="text-[11px] text-[var(--crowdos-text-muted)]">
                  {{ t('标准参考分类答案', 'Expected Category') }}{{ form.collectionKind === 'CATEGORICAL' ? ' *' : t('（可选）', ' (optional)') }}
                </div>
                <NInput
                  v-model:value="form.goldExpectedCategory"
                  size="small"
                  :placeholder="t('例如：正常 / 拥挤 / 晴朗', 'e.g. Normal / Crowded / Clear')"
                />
              </div>
            </div>
          </div>

          <!-- Dual-Stage Review & 2D Annotation Labels -->
          <div
            class="p-2.5 rounded-xl border transition-colors space-y-2"
            :class="
              form.requireSecondReview
                ? 'border-blue-500/40 bg-[var(--crowdos-accent-soft)]'
                : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)]'
            "
          >
            <div class="flex items-center justify-between gap-2 flex-wrap">
              <label class="inline-flex items-center gap-2 cursor-pointer text-xs font-medium text-[var(--crowdos-text)]">
                <NSwitch v-model:value="form.requireSecondReview" size="small" />
                <ShieldCheck class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
                <span>{{ t('启用双级复核 (一审 + 二审)', 'Require Dual-Stage Review') }}</span>
              </label>
              <NTag v-if="form.requireSecondReview" size="tiny" type="info" round :bordered="false">
                {{ t('二审终审生效', '2-stage QA') }}
              </NTag>
            </div>

            <div class="space-y-1.5 pt-1.5 border-t border-[var(--crowdos-border)]">
              <div class="flex flex-wrap items-center justify-between gap-1 text-[11px] text-[var(--crowdos-text-muted)]">
                <span class="inline-flex items-center gap-1 font-medium">
                  <Crosshair class="w-3 h-3" :stroke-width="1.8" />
                  {{ t('2D 标注类别（可选）', '2D Annotation Classes (Optional)') }}
                </span>
                <div class="flex flex-wrap items-center gap-1">
                  <button
                    v-for="preset in ANNOTATION_LABEL_PRESETS"
                    :key="preset.name"
                    type="button"
                    class="px-1.5 py-0.5 text-[10px] rounded-md border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] hover:border-blue-500/50 hover:text-[var(--crowdos-accent)] transition-colors cursor-pointer"
                    @click="applyAnnotationLabelPreset(preset.labels)"
                  >
                    + {{ preset.name }}
                  </button>
                  <span
                    v-if="form.annotationLabels.length > 0"
                    class="cursor-pointer text-[var(--crowdos-accent)] ml-1"
                    @click="form.annotationLabels = []"
                  >
                    {{ t('清空', 'Clear') }}
                  </span>
                </div>
              </div>
              <NDynamicTags v-model:value="form.annotationLabels" size="small" />
            </div>
          </div>

          <!-- Bilingual Skill Chips -->
          <div class="space-y-1.5">
            <div class="flex items-center justify-between text-[11px] text-[var(--crowdos-text-muted)]">
              <span>{{ t('技能要求（可留空）', 'Required Skills (Optional)') }}</span>
              <span v-if="form.skills.length > 0" class="cursor-pointer text-[var(--crowdos-accent)]" @click="form.skills = []">
                {{ t('清空', 'Clear') }}
              </span>
            </div>
            <div class="flex flex-wrap gap-1.5">
              <NTag
                v-for="item in SKILL_CATALOG"
                :key="item.key"
                size="small"
                checkable
                :checked="form.skills.includes(item.key)"
                @update:checked="() => toggleSkill(item.key)"
              >
                {{ formatSkillLabel(item.key) }}
              </NTag>
              <NTag
                v-for="extra in form.skills.filter((s) => !PRESET_SKILL_KEYS.includes(s.toLowerCase()))"
                :key="extra"
                size="small"
                type="info"
                closable
                @close="toggleSkill(extra)"
              >
                {{ formatSkillLabel(extra) }}
              </NTag>
            </div>
            <div class="flex items-center gap-1.5">
              <NInput
                v-model:value="customSkillInput"
                size="tiny"
                :placeholder="t('输入自定义技能回车添加', 'Custom skill + Enter')"
                @keyup.enter="addCustomSkill"
              />
              <NButton size="tiny" secondary @click="addCustomSkill">{{ t('添加', 'Add') }}</NButton>
            </div>
          </div>

          <!-- Reference Sample Photo & Field Watermark Options -->
          <div class="p-2.5 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-2">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <span class="inline-flex items-center gap-1.5 text-[11px] font-medium text-[var(--crowdos-text-muted)]">
                <Camera class="w-3.5 h-3.5" :stroke-width="1.8" />
                {{ t('拍摄示范样张（可选）', 'Reference Photo (Optional)') }}
              </span>
              <div class="flex items-center gap-1.5">
                <label class="px-2 py-0.5 rounded-md bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] text-[11px] font-medium cursor-pointer hover:opacity-85">
                  {{
                    uploadingRefPhoto
                      ? t('上传中...', 'Uploading...')
                      : form.referenceMediaId
                        ? t('更换样张', 'Replace')
                        : t('+ 上传样张', '+ Upload')
                  }}
                  <input
                    type="file"
                    accept="image/*"
                    class="hidden"
                    :disabled="uploadingRefPhoto"
                    @change="handleRefPhotoSelected"
                  />
                </label>
                <NButton v-if="form.referenceMediaId" size="tiny" quaternary type="error" @click="clearRefPhoto">
                  {{ t('清除', 'Clear') }}
                </NButton>
              </div>
            </div>
            <div v-if="form.referenceImageUrl" class="flex items-center gap-2">
              <img
                :src="form.referenceImageUrl"
                alt="示范样张"
                class="w-14 h-11 rounded-lg object-cover border border-[var(--crowdos-border)]"
              />
              <span class="text-[11px] text-emerald-600 dark:text-emerald-400">
                {{ t('已绑定样张，工人接单拍照时可直接对照角度', 'Attached — workers can compare framing on site') }}
              </span>
            </div>
            <label class="inline-flex items-center gap-2 cursor-pointer text-[11px] text-[var(--crowdos-text-muted)]">
              <NSwitch v-model:value="form.requireWatermark" size="small" />
              <span>{{ t('要求照片叠加现场防伪水印（时间 + WGS84 坐标 + 工号）', 'Require anti-spoof field watermark (time + WGS84 + ID)') }}</span>
            </label>
          </div>
        </div>

        <template #footer>
          <div class="w-full flex flex-wrap items-center justify-between gap-2">
            <label class="inline-flex items-center gap-2 cursor-pointer text-xs text-[var(--crowdos-text)]">
              <NSwitch v-model:value="form.openForClaim" size="small" />
              <span>{{ t('允许公开大厅抢单', 'Open for Claim') }}</span>
            </label>
            <NSpace :size="8">
              <NButton size="small" quaternary @click="setDrawerOpen(false)">
                {{ t('取消', 'Cancel') }}
              </NButton>
              <NButton
                size="small"
                type="primary"
                :loading="busyAction === 'createTask'"
                @click="handleCreateTask"
              >
                <template #icon><Send class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                {{ t('发布实景任务', 'Publish Field Task') }}
              </NButton>
            </NSpace>
          </div>
        </template>
      </NDrawerContent>
    </NDrawer>
  </div>
</template>
