<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCollapse,
  NCollapseItem,
  NDynamicTags,
  NEmpty,
  NInput,
  NInputNumber,
  NPopconfirm,
  NScrollbar,
  NSelect,
  NSpace,
  NSwitch,
  NTag,
  useMessage,
  type InputInst,
  type SelectOption
} from 'naive-ui'
import {
  Award,
  Bot,
  Camera,
  Crosshair,
  Gauge,
  Lock,
  Plus,
  QrCode,
  Recycle,
  RefreshCw,
  ScanEye,
  Send,
  ShieldCheck,
  Stethoscope,
  Tag as TagIcon,
  Upload,
  UserPlus,
  Zap
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { compressImageFile } from '@/components/worker/workerUtils'
import type {
  LiveTaskView,
  TaskType,
  UnassignedDiagnostic,
  VerificationMode,
  WorkerTier
} from '@/types/crowdos'
import {
  countTaskPendingReviews,
  formatSlaBadge,
  getAssignmentResponseMeta,
  getMinWorkerTierBadge,
  getTaskGroupTypeMeta,
  getTaskStatusMeta,
  getVerificationModeMeta,
  isClosedOrCompletedStatus,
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
  createExpandedTrigger?: number
  selectedFormTemplateId?: string | null
}>()

const emit = defineEmits<{
  (e: 'open-manual-assign', task: LiveTaskView): void
  (e: 'open-review', taskId: string): void
  (e: 'open-invite'): void
  (e: 'open-bulk-import'): void
  (e: 'open-form-templates'): void
  (e: 'open-data-reuse', taskId: string): void
  (e: 'select-task', taskId: string): void
  (e: 'task-created', task: LiveTaskView): void
}>()

const store = useAppStore()
const message = useMessage()

const titleInputRef = ref<InputInst | null>(null)
const taskFilter = ref<TaskFilterKey>('ALL')
const expandedCreateNames = ref<string[]>(['create'])
const busyAction = ref<string | null>(null)
const interruptingTaskId = ref<string | null>(null)
const customSkillInput = ref('')
const showDiagnostics = ref(true)
const nowMs = ref<number>(Date.now())
let slaTickTimer: number | null = null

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
})

const PRESET_SKILLS = ['photo', 'noise', 'air', 'traffic', 'temperature', 'gps', 'camera', 'wifi']

const ANNOTATION_LABEL_PRESETS: Array<{ name: string; labels: string[] }> = [
  { name: '路面病害', labels: ['Crack', 'Pothole', 'Sign', 'Manhole'] },
  { name: '校园巡检', labels: ['Trash', 'Obstacle', 'Lamp', 'Bike'] },
  { name: '交通目标', labels: ['Vehicle', 'Person', 'Sign', 'Cone'] }
]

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
    message.success('已上传拍摄示范样张')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '样张上传失败')
  } finally {
    uploadingRefPhoto.value = false
  }
}

function clearRefPhoto(): void {
  form.referenceMediaId = ''
  form.referenceImageUrl = ''
}

const formTemplateOptions = computed<SelectOption[]>(() => [
  { label: '不绑定表单（自由采集）', value: '' },
  ...store.formTemplates.map((t) => ({
    label: `${t.name}${t.builtin ? ' [内置]' : ''}`,
    value: t.id
  }))
])

const collectionKindOptions: Array<{
  value: CollectionKind
  label: string
  hint: string
  icon: typeof Camera
}> = [
  { value: 'PHOTO', label: '拍照取证', hint: '现场拍图 + 说明', icon: Camera },
  { value: 'NUMERIC', label: '数值测量', hint: '分贝/温度读数', icon: Gauge },
  { value: 'CATEGORICAL', label: '分类选项', hint: '状态等级标注', icon: TagIcon }
]

const verificationModeOptions: SelectOption[] = [
  { label: '人工审核（拍照/实景推荐）', value: 'MANUAL_REVIEW' },
  { label: '群体真值发现 TRO（多人数值/分类）', value: 'TRO_CONSENSUS' },
  { label: '规则自动通过', value: 'AUTO_RULE' }
]

const workerTierOptions: SelectOption[] = [
  { label: '新手可接 (TRAINEE)', value: 'TRAINEE' },
  { label: '认证工人 (VERIFIED)', value: 'VERIFIED' },
  { label: '专家工人 (EXPERT)', value: 'EXPERT' }
]

const quickTemplates: Array<{
  label: string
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
  () => props.selectedMapPoint,
  (pt) => {
    if (pt) {
      form.x = pt.x
      form.y = pt.y
      if (typeof pt.lat === 'number' && typeof pt.lng === 'number') {
        form.latitude = Number(pt.lat.toFixed(6))
        form.longitude = Number(pt.lng.toFixed(6))
      }
    }
  }
)

watch(
  () => props.selectedFormTemplateId,
  (tplId) => {
    if (tplId) {
      form.formTemplateId = tplId
      const matched = store.formTemplates.find((t) => t.id === tplId)
      if (matched) {
        form.geofenceMeters = matched.defaultGeofenceMeters || 150
      }
    }
  }
)

watch(
  () => props.createExpandedTrigger,
  () => {
    if (!expandedCreateNames.value.includes('create')) {
      expandedCreateNames.value = ['create']
    }
    void nextTick(() => {
      titleInputRef.value?.focus()
    })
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
  if (!expandedCreateNames.value.includes('create')) {
    expandedCreateNames.value = ['create']
  }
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
  for (const t of store.tasks) {
    if (isPendingTaskStatus(t.status)) pending += 1
    else if (t.status === 'IN_PROGRESS') inProgress += 1
    else if (isClosedOrCompletedStatus(t.status)) done += 1
    if (countTaskPendingReviews(t) > 0) pendingReview += 1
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
  return store.tasks.filter((t) => {
    if (taskFilter.value === 'ALL') return true
    if (taskFilter.value === 'PENDING') return isPendingTaskStatus(t.status)
    if (taskFilter.value === 'IN_PROGRESS') return t.status === 'IN_PROGRESS'
    if (taskFilter.value === 'PENDING_REVIEW') return countTaskPendingReviews(t) > 0
    return isClosedOrCompletedStatus(t.status)
  })
})

function findTaskById(taskId: string): LiveTaskView | undefined {
  return store.tasks.find((t) => t.id === taskId)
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
    message.warning('请先填写实景任务标题')
    return
  }
  if (form.goldStandard) {
    if (form.collectionKind === 'NUMERIC' && form.goldExpectedNumeric === null) {
      message.warning('已开启暗桩题：请填写标准参考数值（goldExpectedNumeric）')
      return
    }
    if (form.collectionKind === 'CATEGORICAL' && !form.goldExpectedCategory.trim()) {
      message.warning('已开启暗桩题：请填写标准参考分类（goldExpectedCategory）')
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
      latitude: form.latitude,
      longitude: form.longitude,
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
    message.success(`任务「${created.title}」发布成功`)
    emit('task-created', created)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '发布任务失败')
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
        `自动派单成功：共派出 ${res.dispatchedTaskCount} 个任务，匹配 ${res.totalAssignedWorkers} 人次`
      )
    } else if (res.dispatchedTaskCount > 0 && diagCount > 0) {
      message.warning(
        `已派出 ${res.dispatchedTaskCount} 个任务，另有 ${diagCount} 个任务未匹配到工人，请查看下方派单诊断`
      )
    } else if (diagCount > 0) {
      message.warning(`当前有 ${diagCount} 个任务未能自动派出，请查看下方诊断原因或手动指派`)
    } else {
      message.info('当前没有待派单的任务')
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '自动派单失败')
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
    message.warning('未在当前任务列表中找到该任务，请刷新后再试')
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
        `任务「${task.title}」已中断并重派给 ${res.newAssignees.length} 位采集员（累计重派 ${res.reassignCount} 次）`
      )
    } else if (res.requeued) {
      message.warning(`任务「${task.title}」已中断并重新放回待派队列（当前暂无其他可立即指派的空闲工人）`)
    } else {
      message.info(`任务「${task.title}」已执行中断处理`)
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '中断重派失败')
  } finally {
    interruptingTaskId.value = null
  }
}

async function handleCloseTask(task: LiveTaskView): Promise<void> {
  try {
    await crowdosApi.closeTask(task.id, { reason: '管理员手动关闭' })
    await store.refreshSnapshot()
    message.info(`已关闭任务「${task.title}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '关闭任务失败')
  }
}

async function handleDeleteTask(task: LiveTaskView): Promise<void> {
  try {
    await crowdosApi.deleteTask(task.id)
    await store.refreshSnapshot()
    message.info(`已删除任务「${task.title}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除任务失败')
  }
}
</script>

<template>
  <div class="space-y-3.5">
    <!-- Top Quick Dispatch Bar -->
    <div
      class="flex flex-wrap items-center justify-between gap-2 p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]"
    >
      <div class="text-xs text-[var(--crowdos-text-muted)]">
        待派 <strong class="crowdos-mono text-[var(--crowdos-accent)]">{{ taskCounts.pending }}</strong>
        <span class="mx-1.5 opacity-40">·</span>
        在线真人 <strong class="crowdos-mono text-emerald-600 dark:text-emerald-400">{{ store.humanWorkerCount }}</strong>
      </div>
      <NSpace :size="6" align="center">
        <NButton size="small" secondary @click="emit('open-invite')">
          <template #icon><QrCode class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          扫码邀人
        </NButton>
        <NButton
          size="small"
          type="primary"
          :loading="busyAction === 'dispatch'"
          @click="handleAutoDispatch"
        >
          <template #icon><Zap class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
          一键自动派单
        </NButton>
      </NSpace>
    </div>

    <!-- Unassigned Diagnostics Alert Card -->
    <div
      v-if="showDiagnostics && store.lastDispatchDiagnostics.length > 0"
      class="rounded-2xl border border-amber-500/45 bg-amber-500/10 p-3.5 space-y-2.5"
    >
      <div class="flex items-start justify-between gap-2">
        <div class="flex items-start gap-2">
          <Stethoscope class="w-4 h-4 text-amber-600 dark:text-amber-400 mt-0.5 shrink-0" :stroke-width="1.85" />
          <div>
            <div class="text-xs font-semibold text-amber-900 dark:text-amber-200">
              派单诊断：{{ store.lastDispatchDiagnostics.length }} 个任务暂未自动派出
            </div>
            <div class="text-[11px] text-amber-700/90 dark:text-amber-300/80 mt-0.5">
              已逐人核对技能、距离与可靠度，可直接手动指定真人或让 CrowdBot 协助排查
            </div>
          </div>
        </div>
        <NButton size="tiny" quaternary @click="showDiagnostics = false">收起</NButton>
      </div>

      <div class="space-y-2">
        <div
          v-for="diag in store.lastDispatchDiagnostics"
          :key="diag.taskId"
          class="p-2.5 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-2"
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
              <span v-if="cand.eligible" class="text-emerald-600 dark:text-emerald-400">满足约束</span>
              <span v-else class="text-rose-600 dark:text-rose-400">
                {{ (cand.reasons ?? []).join(' · ') || '不满足派单条件' }}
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
              仍手动指派给指定真人
            </NButton>
            <NButton
              size="tiny"
              type="info"
              secondary
              @click="handleAskCrowdBotForDiagnostic(diag)"
            >
              <template #icon><Bot class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              问问 CrowdBot 怎么解决
            </NButton>
          </div>
        </div>
      </div>
    </div>

    <!-- Collapsible Task Quick-Create Form (Default Expanded) -->
    <NCollapse
      v-model:expanded-names="expandedCreateNames"
      class="rounded-2xl border border-[var(--crowdos-border)] px-3.5 py-2.5 bg-[var(--crowdos-surface-muted)]/45"
    >
      <NCollapseItem name="create">
        <template #header>
          <div class="flex items-center gap-2 text-xs font-semibold text-[var(--crowdos-text)]">
            <Plus class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="2" />
            <span>发布实景采集任务</span>
            <NTag size="tiny" type="info" :bordered="false" round>地图选点联动</NTag>
          </div>
        </template>

        <div class="space-y-3 pt-1">
          <!-- One-click Quick Templates -->
          <div class="flex flex-wrap items-center gap-1.5">
            <span class="text-[11px] text-[var(--crowdos-text-muted)]">快速模板：</span>
            <button
              v-for="tpl in quickTemplates"
              :key="tpl.label"
              type="button"
              class="px-2.5 py-0.5 text-[11px] rounded-full border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:border-blue-500/50 hover:text-[var(--crowdos-accent)] transition-colors cursor-pointer"
              @click="applyTemplate(tpl)"
            >
              {{ tpl.label }}
            </button>
          </div>

          <NInput
            ref="titleInputRef"
            v-model:value="form.title"
            size="small"
            placeholder="任务标题，例如：图书馆南广场现场环境拍照取证"
          />

          <NInput
            v-model:value="form.description"
            size="small"
            placeholder="采集说明（可选）：拍摄角度、注意事项或现场要求"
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

          <!-- WGS84 Coordinates & Real Meter Geofence -->
          <div class="grid grid-cols-3 gap-2">
            <NInputNumber v-model:value="form.latitude" size="small" :show-button="false" :min="-90" :max="90" :step="0.0005" :precision="4">
              <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">纬</span></template>
            </NInputNumber>
            <NInputNumber v-model:value="form.longitude" size="small" :show-button="false" :min="-180" :max="180" :step="0.0005" :precision="4">
              <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">经</span></template>
            </NInputNumber>
            <NInputNumber v-model:value="form.geofenceMeters" size="small" :show-button="false" :min="10" :max="50000" :step="10">
              <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">围栏</span></template>
              <template #suffix><span class="text-[10px] text-[var(--crowdos-text-muted)]">m</span></template>
            </NInputNumber>
          </div>

          <!-- Form Template Selector -->
          <div class="space-y-1">
            <div class="flex items-center justify-between text-[11px] text-[var(--crowdos-text-muted)] font-medium">
              <span>采集表单模板</span>
              <span class="inline-flex items-center gap-2.5">
                <a class="text-[var(--crowdos-accent)] hover:underline cursor-pointer" @click="emit('open-form-templates')">
                  管理表单
                </a>
                <a class="inline-flex items-center gap-1 text-emerald-600 dark:text-emerald-400 hover:underline cursor-pointer" @click="emit('open-bulk-import')">
                  <Upload class="w-3 h-3" :stroke-width="1.8" />
                  批量导点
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
              <div class="text-[11px] text-[var(--crowdos-text-muted)] font-medium">验收方式</div>
              <NSelect
                :value="form.verificationMode"
                :options="verificationModeOptions"
                size="small"
                @update:value="(v) => handleVerificationModeChange(v as VerificationMode)"
              />
            </div>
            <div class="space-y-1">
              <div class="text-[11px] text-[var(--crowdos-text-muted)] font-medium">工人准入等级</div>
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
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">奖励池 (¥)</div>
              <NInputNumber v-model:value="form.rewardPool" size="small" :show-button="false" :min="0" :step="10" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">期望份数</div>
              <NInputNumber v-model:value="form.minSubmissions" size="small" :show-button="false" :min="1" :max="30" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">SLA 超时分钟</div>
              <NInputNumber
                v-model:value="form.slaMinutes"
                size="small"
                :show-button="false"
                :min="1"
                :max="10080"
                clearable
                placeholder="不限时"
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
                <span>黄金标准暗桩题 (Gold Standard)</span>
              </label>
              <NTag v-if="form.goldStandard" size="tiny" type="warning" round :bordered="false">
                自动判分
              </NTag>
            </div>

            <div v-if="form.goldStandard" class="space-y-2 pt-1">
              <div v-if="form.collectionKind === 'NUMERIC'" class="grid grid-cols-2 gap-2">
                <div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">标准参考数值 *</div>
                  <NInputNumber
                    v-model:value="form.goldExpectedNumeric"
                    size="small"
                    :step="0.5"
                    placeholder="例如：55.0"
                    class="w-full"
                  />
                </div>
                <div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">允许容差</div>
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
                  标准参考分类答案{{ form.collectionKind === 'CATEGORICAL' ? ' *' : '（可选）' }}
                </div>
                <NInput
                  v-model:value="form.goldExpectedCategory"
                  size="small"
                  placeholder="例如：正常 / 拥挤 / 晴朗"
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
                <span>启用双级复核 (一审 + 二审)</span>
              </label>
              <NTag v-if="form.requireSecondReview" size="tiny" type="info" round :bordered="false">
                二审终审生效
              </NTag>
            </div>

            <div class="space-y-1.5 pt-1.5 border-t border-[var(--crowdos-border)]">
              <div class="flex flex-wrap items-center justify-between gap-1 text-[11px] text-[var(--crowdos-text-muted)]">
                <span class="inline-flex items-center gap-1 font-medium">
                  <Crosshair class="w-3 h-3" :stroke-width="1.8" />
                  2D 标注类别（可选）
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
                    清空
                  </span>
                </div>
              </div>
              <NDynamicTags v-model:value="form.annotationLabels" size="small" />
            </div>
          </div>

          <!-- Skill Chips -->
          <div class="space-y-1.5">
            <div class="flex items-center justify-between text-[11px] text-[var(--crowdos-text-muted)]">
              <span>技能要求（可留空）</span>
              <span v-if="form.skills.length > 0" class="cursor-pointer text-[var(--crowdos-accent)]" @click="form.skills = []">
                清空
              </span>
            </div>
            <div class="flex flex-wrap gap-1.5">
              <NTag
                v-for="sk in PRESET_SKILLS"
                :key="sk"
                size="small"
                checkable
                :checked="form.skills.includes(sk)"
                @update:checked="() => toggleSkill(sk)"
              >
                #{{ sk }}
              </NTag>
              <NTag
                v-for="extra in form.skills.filter((s) => !PRESET_SKILLS.includes(s))"
                :key="extra"
                size="small"
                type="info"
                closable
                @close="toggleSkill(extra)"
              >
                #{{ extra }}
              </NTag>
            </div>
            <div class="flex items-center gap-1.5">
              <NInput
                v-model:value="customSkillInput"
                size="tiny"
                placeholder="输入自定义技能回车添加"
                @keyup.enter="addCustomSkill"
              />
              <NButton size="tiny" secondary @click="addCustomSkill">添加</NButton>
            </div>
          </div>

          <!-- Reference Sample Photo & Field Watermark Options -->
          <div class="p-2.5 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-2">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <span class="inline-flex items-center gap-1.5 text-[11px] font-medium text-[var(--crowdos-text-muted)]">
                <Camera class="w-3.5 h-3.5" :stroke-width="1.8" />
                拍摄示范样张（可选）
              </span>
              <div class="flex items-center gap-1.5">
                <label class="px-2 py-0.5 rounded-md bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] text-[11px] font-medium cursor-pointer hover:opacity-85">
                  {{ uploadingRefPhoto ? '上传中...' : form.referenceMediaId ? '更换样张' : '+ 上传样张' }}
                  <input
                    type="file"
                    accept="image/*"
                    class="hidden"
                    :disabled="uploadingRefPhoto"
                    @change="handleRefPhotoSelected"
                  />
                </label>
                <NButton v-if="form.referenceMediaId" size="tiny" quaternary type="error" @click="clearRefPhoto">
                  清除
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
                已绑定样张，工人接单拍照时可直接对照角度
              </span>
            </div>
            <label class="inline-flex items-center gap-2 cursor-pointer text-[11px] text-[var(--crowdos-text-muted)]">
              <NSwitch v-model:value="form.requireWatermark" size="small" />
              <span>要求照片叠加现场防伪水印（时间 + WGS84 坐标 + 工号）</span>
            </label>
          </div>

          <!-- Open for Claim Toggle & Submit -->
          <div class="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-[var(--crowdos-border)]">
            <label class="inline-flex items-center gap-2 cursor-pointer text-xs text-[var(--crowdos-text)]">
              <NSwitch v-model:value="form.openForClaim" size="small" />
              <span>允许公开大厅抢单</span>
            </label>
            <NButton
              size="small"
              type="primary"
              :loading="busyAction === 'createTask'"
              @click="handleCreateTask"
            >
              <template #icon><Send class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
              发布实景任务
            </NButton>
          </div>
        </div>
      </NCollapseItem>
    </NCollapse>

    <!-- Task Filter Strip -->
    <div class="flex flex-wrap items-center gap-1.5">
      <button
        v-for="item in [
          { key: 'ALL', label: `全部 (${taskCounts.all})` },
          { key: 'PENDING', label: `待派单 (${taskCounts.pending})` },
          { key: 'IN_PROGRESS', label: `采集中 (${taskCounts.inProgress})` },
          { key: 'PENDING_REVIEW', label: `待审核 (${taskCounts.pendingReview})` },
          { key: 'DONE', label: `已结束 (${taskCounts.done})` }
        ] as const"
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

    <!-- Task List -->
    <NScrollbar class="max-h-[460px] pr-1">
      <NEmpty
        v-if="filteredTasks.length === 0"
        description="当前筛选下暂无实景任务，使用上方表单发布第一个任务"
        class="py-8"
      />
      <div v-else class="space-y-2.5">
        <div
          v-for="task in filteredTasks"
          :key="task.id"
          class="p-3.5 rounded-2xl border transition-all cursor-pointer"
          :class="
            props.selectedTaskId === task.id
              ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)] shadow-sm'
              : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:border-blue-500/35'
          "
          @click="emit('select-task', task.id)"
        >
          <div class="space-y-1.5">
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
                人工审图验收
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
                双审
              </NTag>
              <NTag
                v-if="task.annotationLabels && task.annotationLabels.length > 0"
                size="tiny"
                type="default"
                :bordered="false"
                round
              >
                {{ task.annotationLabels.length }} 类标注
              </NTag>
              <NTag v-if="task.goldStandard" size="tiny" type="warning" round>
                暗桩题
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
                公开可抢
              </NTag>
              <NTag
                v-if="countTaskPendingReviews(task) > 0"
                size="tiny"
                type="error"
                round
                class="cursor-pointer"
                @click.stop="emit('open-review', task.id)"
              >
                待审 {{ countTaskPendingReviews(task) }} 份
              </NTag>
              <NTag v-if="task.settled" size="tiny" type="success" :bordered="false">
                已结单发奖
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
                任务包 {{ task.bundleId.slice(-6) }}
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
                重派 {{ task.reassignCount }} 次
              </NTag>
              <NTag v-if="task.reusedFromSubmissionId" size="tiny" type="success" :bordered="false" round>
                已复用结果
              </NTag>
            </div>

            <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap gap-x-2.5 gap-y-0.5">
              <span>{{ task.id }}</span>
              <span class="text-amber-600 dark:text-amber-400 font-semibold">¥{{ task.rewardPool }}</span>
              <span>提交 {{ task.submissionCount }}/{{ task.minSubmissions }}</span>
              <span v-if="(task.approvedSubmissionCount ?? 0) > 0" class="text-emerald-600 dark:text-emerald-400">
                通过 {{ task.approvedSubmissionCount }}
              </span>
              <span v-if="(task.rejectedSubmissionCount ?? 0) > 0" class="text-rose-500">
                驳回 {{ task.rejectedSubmissionCount }}
              </span>
            </div>
          </div>

          <!-- Skills -->
          <div v-if="task.requiredSkills.length > 0" class="mt-2 flex flex-wrap gap-1">
            <NTag
              v-for="sk in task.requiredSkills"
              :key="sk"
              size="tiny"
              :bordered="false"
              type="default"
            >
              #{{ sk }}
            </NTag>
          </div>

          <!-- Assignee Acceptance Status Badges -->
          <div v-if="getAssigneePills(task).length > 0" class="mt-2 flex flex-wrap items-center gap-1.5">
            <span class="text-[11px] text-[var(--crowdos-text-muted)]">指派动态：</span>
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

          <!-- Calm Action Bar -->
          <div class="mt-3 pt-2.5 border-t border-[var(--crowdos-border)] flex flex-wrap items-center justify-between gap-1.5">
            <NSpace :size="6">
              <NButton
                v-if="!isClosedOrCompletedStatus(task.status)"
                size="tiny"
                type="primary"
                secondary
                @click.stop="emit('open-manual-assign', task)"
              >
                <template #icon><UserPlus class="w-3 h-3" :stroke-width="1.8" /></template>
                手动指派
              </NButton>
              <NButton
                v-if="!isClosedOrCompletedStatus(task.status)"
                size="tiny"
                secondary
                :loading="interruptingTaskId === task.id"
                @click.stop="handleInterruptTask(task)"
              >
                <template #icon><RefreshCw class="w-3 h-3" :stroke-width="1.8" /></template>
                中断重派
              </NButton>
              <NButton
                v-if="!isClosedOrCompletedStatus(task.status)"
                size="tiny"
                secondary
                @click.stop="emit('open-data-reuse', task.id)"
              >
                <template #icon><Recycle class="w-3 h-3" :stroke-width="1.8" /></template>
                查复用
              </NButton>
              <NButton
                v-if="task.submissionCount > 0 || (task.submissions && task.submissions.length > 0)"
                size="tiny"
                :type="countTaskPendingReviews(task) > 0 ? 'warning' : 'info'"
                secondary
                @click.stop="emit('open-review', task.id)"
              >
                <template #icon><ScanEye class="w-3 h-3" :stroke-width="1.8" /></template>
                {{ isManualReviewTask(task) ? '审图与结单' : '查看提交' }} ({{ task.submissionCount }})
              </NButton>
            </NSpace>

            <NSpace :size="4">
              <NPopconfirm
                v-if="!isClosedOrCompletedStatus(task.status)"
                @positive-click="handleCloseTask(task)"
              >
                <template #trigger>
                  <NButton size="tiny" quaternary @click.stop>
                    <template #icon><Lock class="w-3 h-3" :stroke-width="1.8" /></template>
                    关闭
                  </NButton>
                </template>
                确定手动关闭任务「{{ task.title }}」吗？（不发放奖励）
              </NPopconfirm>
              <NPopconfirm @positive-click="handleDeleteTask(task)">
                <template #trigger>
                  <NButton size="tiny" type="error" quaternary @click.stop>删除</NButton>
                </template>
                确定永久删除任务「{{ task.title }}」吗？
              </NPopconfirm>
            </NSpace>
          </div>
        </div>
      </div>
    </NScrollbar>
  </div>
</template>
