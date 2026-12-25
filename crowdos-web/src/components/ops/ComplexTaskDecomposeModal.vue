<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NEmpty,
  NInput,
  NInputNumber,
  NModal,
  NPopconfirm,
  NProgress,
  NScrollbar,
  NSelect,
  NSpace,
  NSwitch,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  BarChart3,
  Clock,
  Map as MapIcon,
  Pentagon,
  Play,
  Plus,
  RefreshCw,
  Route,
  Scissors,
  Sparkles
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { formatMeters, haversineMeters } from '@/utils/geo'
import type {
  DecomposeTaskResponse,
  GeoPointDto,
  TaskGroupRecord,
  TaskScheduleRecord,
  VerificationMode
} from '@/types/crowdos'
import { formatShortTime, getTaskGroupTypeMeta, normalizeCoveragePercent } from './opsContext'

export type DecomposeTabKey = 'polygon' | 'polyline' | 'schedules'

const props = withDefaults(
  defineProps<{
    show: boolean
    initialTab?: DecomposeTabKey
    polygonVertices?: GeoPointDto[]
    polylineWaypoints?: GeoPointDto[]
  }>(),
  {
    initialTab: 'polygon',
    polygonVertices: () => [],
    polylineWaypoints: () => []
  }
)

const emit = defineEmits<{
  (e: 'update:show', val: boolean): void
  (e: 'start-draw', mode: 'polygon' | 'polyline'): void
  (e: 'update:polygonVertices', value: GeoPointDto[]): void
  (e: 'update:polylineWaypoints', value: GeoPointDto[]): void
  (e: 'decomposed', res: DecomposeTaskResponse): void
}>()

const store = useAppStore()
const message = useMessage()

const activeTab = ref<DecomposeTabKey>(props.initialTab)
const localPolygonVertices = ref<GeoPointDto[]>([])
const localPolylineWaypoints = ref<GeoPointDto[]>([])

const submittingPolygon = ref(false)
const submittingPolyline = ref(false)
const polygonResult = ref<DecomposeTaskResponse | null>(null)
const polylineResult = ref<DecomposeTaskResponse | null>(null)

const loadingOverview = ref(false)
const taskGroups = ref<TaskGroupRecord[]>([])
const schedules = ref<TaskScheduleRecord[]>([])
const creatingSchedule = ref(false)
const triggeringScheduleId = ref<string | null>(null)

const DEMO_CAMPUS_RECTANGLE: GeoPointDto[] = [
  { lat: 34.0295, lng: 108.7615 },
  { lat: 34.0295, lng: 108.7690 },
  { lat: 34.0345, lng: 108.7690 },
  { lat: 34.0345, lng: 108.7615 }
]

const DEMO_PATROL_ROUTE: GeoPointDto[] = [
  { lat: 34.0288, lng: 108.7618 },
  { lat: 34.0312, lng: 108.7642 },
  { lat: 34.0332, lng: 108.7668 },
  { lat: 34.0350, lng: 108.7692 }
]

const polygonForm = reactive({
  title: '长安校区网格化环境巡检',
  description: '由 CrowdOS TRAF 空间多边形自动拆单生成，请覆盖对应子网格完成采集',
  gridCols: 3,
  gridRows: 2,
  geofenceMeters: 120,
  rewardPerTask: 25,
  minSubmissions: 1,
  formTemplateId: 'tpl_ai_dataset',
  verificationMode: 'MANUAL_REVIEW' as VerificationMode,
  slaMinutes: 60 as number | null,
  skillsText: 'photo',
  openForClaim: true,
  requireWatermark: false
})

const polylineForm = reactive({
  title: '长安校区主干道沿线巡检',
  description: '沿预设巡检路线分段采集现场照片与环境指标',
  segmentLengthMeters: 150,
  maxSegments: 8,
  geofenceMeters: 100,
  rewardPerTask: 20,
  minSubmissions: 1,
  formTemplateId: 'tpl_ai_dataset',
  verificationMode: 'MANUAL_REVIEW' as VerificationMode,
  slaMinutes: 60 as number | null,
  skillsText: 'photo',
  openForClaim: true,
  requireWatermark: false
})

const scheduleForm = reactive({
  name: '长安校区定时环境巡检计划',
  description: '按周期自动生成新一轮巡检任务',
  intervalMinutes: 60,
  mode: 'SINGLE' as 'SINGLE' | 'POLYGON' | 'POLYLINE',
  enabled: true,
  singleTitle: '图书馆广场周期环境采样',
  singleLat: 34.032,
  singleLng: 108.765,
  singleGeofenceMeters: 150,
  singleRewardPool: 30,
  singleSlaMinutes: 45 as number | null
})

const formTemplateOptions = computed<SelectOption[]>(() => [
  { label: '不绑定表单（自由采集）', value: '' },
  ...store.formTemplates.map((t) => ({
    label: `${t.name}${t.builtin ? ' [内置]' : ''}`,
    value: t.id
  }))
])

const verificationModeOptions: SelectOption[] = [
  { label: '人工审图验收 (MANUAL_REVIEW)', value: 'MANUAL_REVIEW' },
  { label: '群体真值发现 (TRO_CONSENSUS)', value: 'TRO_CONSENSUS' },
  { label: '规则自动通过 (AUTO_RULE)', value: 'AUTO_RULE' }
]

const scheduleModeOptions: SelectOption[] = [
  { label: '单点定时巡检任务', value: 'SINGLE' },
  { label: '定时多边形区域拆单', value: 'POLYGON' },
  { label: '定时路线沿线拆单', value: 'POLYLINE' }
]

const estimatedPolylineLength = computed(() => {
  const pts = localPolylineWaypoints.value
  if (pts.length < 2) return 0
  let total = 0
  for (let i = 1; i < pts.length; i += 1) {
    total += haversineMeters(pts[i - 1].lat, pts[i - 1].lng, pts[i].lat, pts[i].lng)
  }
  return total
})

watch(
  () => props.polygonVertices,
  (next) => {
    localPolygonVertices.value = (next ?? []).map((v) => ({ lat: v.lat, lng: v.lng }))
  },
  { immediate: true, deep: true }
)

watch(
  () => props.polylineWaypoints,
  (next) => {
    localPolylineWaypoints.value = (next ?? []).map((v) => ({ lat: v.lat, lng: v.lng }))
  },
  { immediate: true, deep: true }
)

watch(
  () => props.initialTab,
  (tab) => {
    activeTab.value = tab
  }
)

watch(
  () => props.show,
  (open) => {
    if (open) {
      activeTab.value = props.initialTab
      void refreshGroupsAndSchedules()
    }
  }
)

function parseSkills(raw: string): string[] {
  return raw
    .split(/[,，\s]+/)
    .map((s) => s.trim().replace(/^#/, ''))
    .filter(Boolean)
}

function fillDemoCampusRectangle(): void {
  const copy = DEMO_CAMPUS_RECTANGLE.map((v) => ({ ...v }))
  localPolygonVertices.value = copy
  emit('update:polygonVertices', copy)
  if (!polygonForm.title.trim()) {
    polygonForm.title = '长安校区网格化环境巡检'
  }
  message.success('已填入西北工业大学长安校区示范多边形（4 顶点）')
}

function clearPolygonVertices(): void {
  localPolygonVertices.value = []
  emit('update:polygonVertices', [])
}

function removePolygonVertex(index: number): void {
  const next = localPolygonVertices.value.filter((_, idx) => idx !== index)
  localPolygonVertices.value = next
  emit('update:polygonVertices', next)
}

function fillDemoPatrolRoute(): void {
  const copy = DEMO_PATROL_ROUTE.map((v) => ({ ...v }))
  localPolylineWaypoints.value = copy
  emit('update:polylineWaypoints', copy)
  if (!polylineForm.title.trim()) {
    polylineForm.title = '长安校区主干道沿线巡检'
  }
  message.success('已填入长安校区示范巡检路线（4 个路径点）')
}

function clearPolylineWaypoints(): void {
  localPolylineWaypoints.value = []
  emit('update:polylineWaypoints', [])
}

function removePolylineWaypoint(index: number): void {
  const next = localPolylineWaypoints.value.filter((_, idx) => idx !== index)
  localPolylineWaypoints.value = next
  emit('update:polylineWaypoints', next)
}

function handleStartMapDraw(mode: 'polygon' | 'polyline'): void {
  emit('start-draw', mode)
  emit('update:show', false)
}

async function refreshGroupsAndSchedules(): Promise<void> {
  loadingOverview.value = true
  try {
    const [groupsRes, schedulesRes] = await Promise.all([
      crowdosApi.listTaskGroups(),
      crowdosApi.listSchedules()
    ])
    taskGroups.value = groupsRes ?? []
    schedules.value = schedulesRes ?? []
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载任务组与周期计划失败')
  } finally {
    loadingOverview.value = false
  }
}

async function submitPolygonDecompose(): Promise<void> {
  if (!polygonForm.title.trim()) {
    message.warning('请填写区域拆单任务标题')
    return
  }
  if (localPolygonVertices.value.length < 3) {
    message.warning('多边形至少需要 3 个 WGS84 顶点，可点击「地图选多边形」或「填入示范区」')
    return
  }
  submittingPolygon.value = true
  try {
    const res = await crowdosApi.decomposePolygon({
      title: polygonForm.title.trim(),
      description: polygonForm.description.trim() || undefined,
      vertices: localPolygonVertices.value,
      gridCols: polygonForm.gridCols,
      gridRows: polygonForm.gridRows,
      geofenceMeters: polygonForm.geofenceMeters,
      rewardPerTask: polygonForm.rewardPerTask,
      minSubmissions: polygonForm.minSubmissions,
      verificationMode: polygonForm.verificationMode,
      formTemplateId: polygonForm.formTemplateId || null,
      requiredSkills: parseSkills(polygonForm.skillsText),
      slaMinutes: polygonForm.slaMinutes ?? null,
      openForClaim: polygonForm.openForClaim,
      requireWatermark: polygonForm.requireWatermark
    })
    polygonResult.value = res
    await Promise.all([store.refreshSnapshot(), refreshGroupsAndSchedules()])
    emit('decomposed', res)
    message.success(
      `多边形拆单完成：生成 ${res.createdTasks.length} 个子网格任务（任务组 ${res.group.groupId}）`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '多边形区域拆单失败')
  } finally {
    submittingPolygon.value = false
  }
}

async function submitPolylineDecompose(): Promise<void> {
  if (!polylineForm.title.trim()) {
    message.warning('请填写巡检路线任务标题')
    return
  }
  if (localPolylineWaypoints.value.length < 2) {
    message.warning('巡检路线至少需要 2 个 WGS84 路径点，可点击「地图画巡检路线」或「填入示范路线」')
    return
  }
  submittingPolyline.value = true
  try {
    const res = await crowdosApi.decomposePolyline({
      title: polylineForm.title.trim(),
      description: polylineForm.description.trim() || undefined,
      waypoints: localPolylineWaypoints.value,
      segmentLengthMeters: polylineForm.segmentLengthMeters,
      maxSegments: polylineForm.maxSegments,
      geofenceMeters: polylineForm.geofenceMeters,
      rewardPerTask: polylineForm.rewardPerTask,
      minSubmissions: polylineForm.minSubmissions,
      verificationMode: polylineForm.verificationMode,
      formTemplateId: polylineForm.formTemplateId || null,
      requiredSkills: parseSkills(polylineForm.skillsText),
      slaMinutes: polylineForm.slaMinutes ?? null,
      openForClaim: polylineForm.openForClaim,
      requireWatermark: polylineForm.requireWatermark
    })
    polylineResult.value = res
    await Promise.all([store.refreshSnapshot(), refreshGroupsAndSchedules()])
    emit('decomposed', res)
    message.success(
      `路线沿线拆单完成：生成 ${res.createdTasks.length} 个巡检子任务（任务组 ${res.group.groupId}）`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '巡检路线拆单失败')
  } finally {
    submittingPolyline.value = false
  }
}

async function handleDeleteTaskGroup(group: TaskGroupRecord): Promise<void> {
  try {
    await crowdosApi.deleteTaskGroup(group.groupId)
    await refreshGroupsAndSchedules()
    message.info(`已删除任务组「${group.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除任务组失败')
  }
}

async function handleCreateSchedule(): Promise<void> {
  if (!scheduleForm.name.trim()) {
    message.warning('请填写周期巡检计划名称')
    return
  }
  creatingSchedule.value = true
  try {
    const payload: Parameters<typeof crowdosApi.createSchedule>[0] = {
      name: scheduleForm.name.trim(),
      description: scheduleForm.description.trim() || undefined,
      intervalMinutes: scheduleForm.intervalMinutes,
      enabled: scheduleForm.enabled
    }

    if (scheduleForm.mode === 'POLYGON') {
      const verts =
        localPolygonVertices.value.length >= 3 ? localPolygonVertices.value : DEMO_CAMPUS_RECTANGLE
      payload.polygonRequest = {
        title: polygonForm.title.trim() || scheduleForm.name.trim(),
        description: polygonForm.description.trim() || undefined,
        vertices: verts,
        gridCols: polygonForm.gridCols,
        gridRows: polygonForm.gridRows,
        geofenceMeters: polygonForm.geofenceMeters,
        rewardPerTask: polygonForm.rewardPerTask,
        minSubmissions: polygonForm.minSubmissions,
        verificationMode: polygonForm.verificationMode,
        formTemplateId: polygonForm.formTemplateId || null,
        requiredSkills: parseSkills(polygonForm.skillsText),
        slaMinutes: polygonForm.slaMinutes ?? null,
        openForClaim: polygonForm.openForClaim,
        requireWatermark: polygonForm.requireWatermark
      }
    } else if (scheduleForm.mode === 'POLYLINE') {
      const pts =
        localPolylineWaypoints.value.length >= 2 ? localPolylineWaypoints.value : DEMO_PATROL_ROUTE
      payload.polylineRequest = {
        title: polylineForm.title.trim() || scheduleForm.name.trim(),
        description: polylineForm.description.trim() || undefined,
        waypoints: pts,
        segmentLengthMeters: polylineForm.segmentLengthMeters,
        maxSegments: polylineForm.maxSegments,
        geofenceMeters: polylineForm.geofenceMeters,
        rewardPerTask: polylineForm.rewardPerTask,
        minSubmissions: polylineForm.minSubmissions,
        verificationMode: polylineForm.verificationMode,
        formTemplateId: polylineForm.formTemplateId || null,
        requiredSkills: parseSkills(polylineForm.skillsText),
        slaMinutes: polylineForm.slaMinutes ?? null,
        openForClaim: polylineForm.openForClaim,
        requireWatermark: polylineForm.requireWatermark
      }
    } else {
      payload.taskTemplate = {
        title: scheduleForm.singleTitle.trim() || scheduleForm.name.trim(),
        description: scheduleForm.description.trim() || '周期巡检自动发布任务',
        latitude: scheduleForm.singleLat,
        longitude: scheduleForm.singleLng,
        geofenceMeters: scheduleForm.singleGeofenceMeters,
        coordinateMode: 'GEO',
        rewardPool: scheduleForm.singleRewardPool,
        minSubmissions: 1,
        verificationMode: 'MANUAL_REVIEW',
        openForClaim: true,
        slaMinutes: scheduleForm.singleSlaMinutes ?? null
      }
    }

    await crowdosApi.createSchedule(payload)
    await refreshGroupsAndSchedules()
    message.success(`周期巡检计划「${scheduleForm.name}」已创建`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '创建周期巡检计划失败')
  } finally {
    creatingSchedule.value = false
  }
}

async function handleToggleSchedule(schedule: TaskScheduleRecord, enabled: boolean): Promise<void> {
  try {
    await crowdosApi.updateSchedule(schedule.scheduleId, { enabled })
    await refreshGroupsAndSchedules()
    message.info(`${schedule.name} 已${enabled ? '启用' : '暂停'}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换计划状态失败')
  }
}

async function handleTriggerSchedule(schedule: TaskScheduleRecord): Promise<void> {
  triggeringScheduleId.value = schedule.scheduleId
  try {
    const res = await crowdosApi.triggerSchedule(schedule.scheduleId)
    await Promise.all([store.refreshSnapshot(), refreshGroupsAndSchedules()])
    emit('decomposed', res)
    message.success(
      `已立即触发「${schedule.name}」，生成 ${res.createdTasks.length} 个任务（覆盖率 ${normalizeCoveragePercent(res.group)}%）`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '立即触发计划失败')
  } finally {
    triggeringScheduleId.value = null
  }
}

async function handleDeleteSchedule(schedule: TaskScheduleRecord): Promise<void> {
  try {
    await crowdosApi.deleteSchedule(schedule.scheduleId)
    await refreshGroupsAndSchedules()
    message.info(`已删除周期计划「${schedule.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除周期计划失败')
  }
}

function getScheduleKindLabel(schedule: TaskScheduleRecord): string {
  if (schedule.polygonRequest) return '多边形巡检'
  if (schedule.polylineRequest) return '路线巡检'
  return '单点巡检'
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="TRAF 复杂时空拆单与周期巡检中心"
    class="max-w-4xl w-[95vw] rounded-2xl"
    :segmented="{ content: true }"
    @update:show="(v) => emit('update:show', v)"
  >
    <NTabs v-model:value="activeTab" type="segment" size="small" animated>
      <!-- Tab 1: Polygon Area Auto-Decomposition -->
      <NTabPane name="polygon" tab="多边形区域自动拆单">
        <div class="space-y-3.5 pt-2">
          <div class="flex flex-wrap items-center justify-between gap-2 p-3 rounded-2xl bg-[var(--crowdos-accent-soft)] border border-blue-500/20">
            <div class="text-xs text-[var(--crowdos-text)]">
              当前已选 WGS84 多边形顶点：
              <strong class="crowdos-mono text-[var(--crowdos-accent)]">
                {{ localPolygonVertices.length }}
              </strong>
              个（至少 3 个）
            </div>
            <NSpace :size="6">
              <NButton size="tiny" type="primary" secondary @click="handleStartMapDraw('polygon')">
                <template #icon><Pentagon class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                地图选多边形
              </NButton>
              <NButton size="tiny" type="info" secondary @click="fillDemoCampusRectangle">
                <template #icon><Sparkles class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                填入校园矩形示范区
              </NButton>
              <NButton
                size="tiny"
                quaternary
                :disabled="localPolygonVertices.length === 0"
                @click="clearPolygonVertices"
              >
                清空
              </NButton>
            </NSpace>
          </div>

          <div v-if="localPolygonVertices.length > 0" class="flex flex-wrap gap-1.5">
            <NTag
              v-for="(v, idx) in localPolygonVertices"
              :key="`${idx}-${v.lat}-${v.lng}`"
              size="small"
              type="info"
              round
              closable
              @close="removePolygonVertex(idx)"
            >
              #{{ idx + 1 }} ({{ v.lat.toFixed(5) }}, {{ v.lng.toFixed(5) }})
            </NTag>
          </div>
          <NAlert v-else type="warning" :bordered="false" class="text-xs rounded-xl">
            尚未选择多边形顶点。点击「地图选多边形」直接在实景地图框选，或点「填入校园矩形示范区」立即体验。
          </NAlert>

          <div class="grid grid-cols-1 md:grid-cols-2 gap-2.5">
            <NInput
              v-model:value="polygonForm.title"
              size="small"
              placeholder="区域任务组标题（例如：长安校区网格化环境巡检）"
            />
            <NInput
              v-model:value="polygonForm.description"
              size="small"
              placeholder="子任务采集说明（可选）"
            />
          </div>

          <div class="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">网格列数 (cols)</div>
              <NInputNumber v-model:value="polygonForm.gridCols" size="small" :min="1" :max="10" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">网格行数 (rows)</div>
              <NInputNumber v-model:value="polygonForm.gridRows" size="small" :min="1" :max="10" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">单点围栏（米）</div>
              <NInputNumber v-model:value="polygonForm.geofenceMeters" size="small" :min="15" :max="5000" :step="10" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">单子任务奖励（¥）</div>
              <NInputNumber v-model:value="polygonForm.rewardPerTask" size="small" :min="0" :step="5" class="w-full" />
            </div>
          </div>

          <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">采集表单模板</div>
              <NSelect v-model:value="polygonForm.formTemplateId" size="small" :options="formTemplateOptions" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">验收方式</div>
              <NSelect v-model:value="polygonForm.verificationMode" size="small" :options="verificationModeOptions" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">SLA 超时分钟（可选）</div>
              <NInputNumber
                v-model:value="polygonForm.slaMinutes"
                size="small"
                :min="1"
                :max="10080"
                clearable
                placeholder="不限时"
                class="w-full"
              />
            </div>
          </div>

          <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5 items-center">
            <NInputNumber v-model:value="polygonForm.minSubmissions" size="small" :min="1" :max="20">
              <template #prefix><span class="text-[11px] text-[var(--crowdos-text-muted)]">每点份数</span></template>
            </NInputNumber>
            <NInput
              v-model:value="polygonForm.skillsText"
              size="small"
              placeholder="技能标签，逗号分隔如 photo,noise"
            />
            <div class="flex items-center gap-3 text-xs text-[var(--crowdos-text-muted)]">
              <label class="inline-flex items-center gap-1.5 cursor-pointer">
                <NSwitch v-model:value="polygonForm.openForClaim" size="small" />
                <span>公开抢单</span>
              </label>
              <label class="inline-flex items-center gap-1.5 cursor-pointer">
                <NSwitch v-model:value="polygonForm.requireWatermark" size="small" />
                <span>水印</span>
              </label>
            </div>
          </div>

          <div class="flex flex-wrap items-center justify-between gap-2 pt-2.5 border-t border-[var(--crowdos-border)]">
            <span class="text-[11px] text-[var(--crowdos-text-muted)]">
              预计拆分上限：<strong>{{ polygonForm.gridCols }} × {{ polygonForm.gridRows }} = {{ polygonForm.gridCols * polygonForm.gridRows }}</strong> 个子网格（内核自动裁剪多边形外网格）
            </span>
            <NButton
              type="primary"
              size="small"
              :loading="submittingPolygon"
              :disabled="localPolygonVertices.length < 3"
              @click="submitPolygonDecompose"
            >
              <template #icon><Scissors class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              执行多边形自动拆单
            </NButton>
          </div>

          <NAlert v-if="polygonResult" type="success" class="rounded-xl text-xs">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div>
                <strong>拆单成功：</strong>任务组 <code>{{ polygonResult.group.groupId }}</code>（{{ polygonResult.group.name }}）共生成
                <strong>{{ polygonResult.createdTasks.length }}</strong> 个子任务，当前覆盖率
                <strong>{{ normalizeCoveragePercent(polygonResult.group) }}%</strong>
                （{{ polygonResult.group.completedTasks }}/{{ polygonResult.group.totalTasks }}）。
              </div>
              <NButton size="tiny" secondary type="success" @click="activeTab = 'schedules'">
                查看任务组进度 →
              </NButton>
            </div>
          </NAlert>
        </div>
      </NTabPane>

      <!-- Tab 2: Polyline Route Auto-Decomposition -->
      <NTabPane name="polyline" tab="巡检路线沿线拆单">
        <div class="space-y-3.5 pt-2">
          <div class="flex flex-wrap items-center justify-between gap-2 p-3 rounded-2xl bg-[var(--crowdos-accent-soft)] border border-blue-500/20">
            <div class="text-xs text-[var(--crowdos-text)]">
              当前已选路径点：
              <strong class="crowdos-mono text-[var(--crowdos-accent)]">
                {{ localPolylineWaypoints.length }}
              </strong>
              个
              <span v-if="localPolylineWaypoints.length >= 2" class="text-[var(--crowdos-text-muted)] ml-1">
                · 总长约 <strong class="crowdos-mono">{{ formatMeters(estimatedPolylineLength) }}</strong>
              </span>
            </div>
            <NSpace :size="6">
              <NButton size="tiny" type="primary" secondary @click="handleStartMapDraw('polyline')">
                <template #icon><MapIcon class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                地图画巡检路线
              </NButton>
              <NButton size="tiny" type="info" secondary @click="fillDemoPatrolRoute">
                <template #icon><Sparkles class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                填入示范巡检路线
              </NButton>
              <NButton
                size="tiny"
                quaternary
                :disabled="localPolylineWaypoints.length === 0"
                @click="clearPolylineWaypoints"
              >
                清空
              </NButton>
            </NSpace>
          </div>

          <div v-if="localPolylineWaypoints.length > 0" class="flex flex-wrap gap-1.5">
            <NTag
              v-for="(pt, idx) in localPolylineWaypoints"
              :key="`${idx}-${pt.lat}-${pt.lng}`"
              size="small"
              type="success"
              round
              closable
              @close="removePolylineWaypoint(idx)"
            >
              P{{ idx + 1 }} ({{ pt.lat.toFixed(5) }}, {{ pt.lng.toFixed(5) }})
            </NTag>
          </div>
          <NAlert v-else type="warning" :bordered="false" class="text-xs rounded-xl">
            尚未选择巡检路径点。点击「地图画巡检路线」在地图上连点成线，或点「填入示范巡检路线」。
          </NAlert>

          <div class="grid grid-cols-1 md:grid-cols-2 gap-2.5">
            <NInput
              v-model:value="polylineForm.title"
              size="small"
              placeholder="路线任务标题（例如：长安校区主干道沿线巡检）"
            />
            <NInput
              v-model:value="polylineForm.description"
              size="small"
              placeholder="沿线巡检采集说明（可选）"
            />
          </div>

          <div class="grid grid-cols-2 sm:grid-cols-4 gap-2.5">
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">分段间隔（米）</div>
              <NInputNumber v-model:value="polylineForm.segmentLengthMeters" size="small" :min="20" :max="5000" :step="25" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">最大分段数</div>
              <NInputNumber v-model:value="polylineForm.maxSegments" size="small" :min="1" :max="50" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">单点围栏（米）</div>
              <NInputNumber v-model:value="polylineForm.geofenceMeters" size="small" :min="15" :max="5000" :step="10" class="w-full" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">单子任务奖励（¥）</div>
              <NInputNumber v-model:value="polylineForm.rewardPerTask" size="small" :min="0" :step="5" class="w-full" />
            </div>
          </div>

          <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">采集表单模板</div>
              <NSelect v-model:value="polylineForm.formTemplateId" size="small" :options="formTemplateOptions" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">验收方式</div>
              <NSelect v-model:value="polylineForm.verificationMode" size="small" :options="verificationModeOptions" />
            </div>
            <div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">SLA 超时分钟（可选）</div>
              <NInputNumber
                v-model:value="polylineForm.slaMinutes"
                size="small"
                :min="1"
                :max="10080"
                clearable
                placeholder="不限时"
                class="w-full"
              />
            </div>
          </div>

          <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5 items-center">
            <NInputNumber v-model:value="polylineForm.minSubmissions" size="small" :min="1" :max="20">
              <template #prefix><span class="text-[11px] text-[var(--crowdos-text-muted)]">每点份数</span></template>
            </NInputNumber>
            <NInput
              v-model:value="polylineForm.skillsText"
              size="small"
              placeholder="技能标签，逗号分隔如 photo,traffic"
            />
            <div class="flex items-center gap-3 text-xs text-[var(--crowdos-text-muted)]">
              <label class="inline-flex items-center gap-1.5 cursor-pointer">
                <NSwitch v-model:value="polylineForm.openForClaim" size="small" />
                <span>公开抢单</span>
              </label>
              <label class="inline-flex items-center gap-1.5 cursor-pointer">
                <NSwitch v-model:value="polylineForm.requireWatermark" size="small" />
                <span>水印</span>
              </label>
            </div>
          </div>

          <div class="flex flex-wrap items-center justify-between gap-2 pt-2.5 border-t border-[var(--crowdos-border)]">
            <span class="text-[11px] text-[var(--crowdos-text-muted)]">
              按 <strong>{{ polylineForm.segmentLengthMeters }}m</strong> 等距采样，最多生成 <strong>{{ polylineForm.maxSegments }}</strong> 个巡检点
            </span>
            <NButton
              type="primary"
              size="small"
              :loading="submittingPolyline"
              :disabled="localPolylineWaypoints.length < 2"
              @click="submitPolylineDecompose"
            >
              <template #icon><Route class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              执行巡检路线拆单
            </NButton>
          </div>

          <NAlert v-if="polylineResult" type="success" class="rounded-xl text-xs">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div>
                <strong>沿线拆单成功：</strong>任务组 <code>{{ polylineResult.group.groupId }}</code>（{{ polylineResult.group.name }}）共生成
                <strong>{{ polylineResult.createdTasks.length }}</strong> 个巡检子任务，当前覆盖率
                <strong>{{ normalizeCoveragePercent(polylineResult.group) }}%</strong>。
              </div>
              <NButton size="tiny" secondary type="success" @click="activeTab = 'schedules'">
                查看任务组进度 →
              </NButton>
            </div>
          </NAlert>
        </div>
      </NTabPane>

      <!-- Tab 3: Periodic Schedules & Task Group Coverage -->
      <NTabPane name="schedules" tab="定时周期巡检计划 & 任务组覆盖率">
        <div class="space-y-4 pt-2">
          <!-- Task Groups Coverage List -->
          <div class="space-y-2">
            <div class="flex items-center justify-between">
              <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
                <BarChart3 class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
                任务组覆盖率看板 ({{ taskGroups.length }})
              </div>
              <NButton size="tiny" quaternary :loading="loadingOverview" @click="refreshGroupsAndSchedules">
                <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                刷新
              </NButton>
            </div>

            <NEmpty
              v-if="taskGroups.length === 0"
              description="暂无拆单任务组，前往「多边形拆单」或「路线拆单」创建一个"
              class="py-4"
            />
            <NScrollbar v-else class="max-h-[175px] pr-1">
              <div class="space-y-2">
                <div
                  v-for="group in taskGroups"
                  :key="group.groupId"
                  class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 space-y-1.5"
                >
                  <div class="flex items-center justify-between gap-2 flex-wrap">
                    <div class="flex items-center gap-1.5 min-w-0 flex-wrap">
                      <strong class="text-xs truncate text-[var(--crowdos-text)]">{{ group.name }}</strong>
                      <NTag
                        v-if="getTaskGroupTypeMeta(group.groupType)"
                        size="tiny"
                        :type="getTaskGroupTypeMeta(group.groupType)!.type"
                        :bordered="false"
                        round
                      >
                        {{ getTaskGroupTypeMeta(group.groupType)!.label }}
                      </NTag>
                      <span class="crowdos-mono text-[10px] text-[var(--crowdos-text-muted)]">{{ group.groupId }}</span>
                    </div>
                    <div class="flex items-center gap-2 shrink-0">
                      <span class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]">
                        {{ group.completedTasks }}/{{ group.totalTasks }} 完成 ·
                        <strong class="text-emerald-600 dark:text-emerald-400">
                          {{ normalizeCoveragePercent(group) }}%
                        </strong>
                      </span>
                      <NPopconfirm @positive-click="handleDeleteTaskGroup(group)">
                        <template #trigger>
                          <NButton size="tiny" quaternary type="error">删</NButton>
                        </template>
                        确定删除任务组「{{ group.name }}」记录吗？（已创建的子任务不受影响）
                      </NPopconfirm>
                    </div>
                  </div>
                  <NProgress
                    type="line"
                    :percentage="normalizeCoveragePercent(group)"
                    :status="normalizeCoveragePercent(group) >= 100 ? 'success' : 'default'"
                    :height="6"
                    :show-indicator="false"
                  />
                </div>
              </div>
            </NScrollbar>
          </div>

          <!-- Create Periodic Patrol Schedule -->
          <div class="p-3.5 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2.5">
            <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
              <Plus class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="2" />
              新建周期巡检计划（TRAF Periodic Scheduler）
            </div>

            <div class="grid grid-cols-1 sm:grid-cols-3 gap-2">
              <NInput v-model:value="scheduleForm.name" size="small" placeholder="计划名称（如：每小时校园空气巡检）" />
              <NSelect v-model:value="scheduleForm.mode" size="small" :options="scheduleModeOptions" />
              <NInputNumber v-model:value="scheduleForm.intervalMinutes" size="small" :min="1" :max="10080">
                <template #prefix><span class="text-[11px] text-[var(--crowdos-text-muted)]">间隔</span></template>
                <template #suffix><span class="text-[11px] text-[var(--crowdos-text-muted)]">分钟</span></template>
              </NInputNumber>
            </div>

            <div v-if="scheduleForm.mode === 'SINGLE'" class="grid grid-cols-2 sm:grid-cols-4 gap-2">
              <NInput v-model:value="scheduleForm.singleTitle" size="small" placeholder="单点任务标题" />
              <NInputNumber v-model:value="scheduleForm.singleLat" size="small" :step="0.0005" :precision="6">
                <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">纬</span></template>
              </NInputNumber>
              <NInputNumber v-model:value="scheduleForm.singleLng" size="small" :step="0.0005" :precision="6">
                <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">经</span></template>
              </NInputNumber>
              <NInputNumber v-model:value="scheduleForm.singleRewardPool" size="small" :min="0">
                <template #prefix><span class="text-[10px] text-[var(--crowdos-text-muted)]">¥</span></template>
              </NInputNumber>
            </div>
            <div v-else class="text-[11px] text-[var(--crowdos-text-muted)]">
              将复用「{{ scheduleForm.mode === 'POLYGON' ? '多边形区域拆单' : '巡检路线沿线拆单' }}」页签的几何与参数配置（若未选点将自动使用示范校园几何）。
            </div>

            <div class="flex flex-wrap items-center justify-between gap-2">
              <label class="inline-flex items-center gap-2 text-xs text-[var(--crowdos-text-muted)] cursor-pointer">
                <NSwitch v-model:value="scheduleForm.enabled" size="small" />
                <span>创建后立即启用定时调度</span>
              </label>
              <NButton
                size="small"
                type="primary"
                :loading="creatingSchedule"
                @click="handleCreateSchedule"
              >
                <template #icon><Plus class="w-3.5 h-3.5" :stroke-width="2" /></template>
                创建周期计划
              </NButton>
            </div>
          </div>

          <!-- Existing Schedules List -->
          <div class="space-y-2">
            <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
              <Clock class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
              已配置的周期巡检计划 ({{ schedules.length }})
            </div>
            <NEmpty v-if="schedules.length === 0" description="暂无定时周期巡检计划" class="py-4" />
            <NScrollbar v-else class="max-h-[210px] pr-1">
              <div class="space-y-2">
                <div
                  v-for="sched in schedules"
                  :key="sched.scheduleId"
                  class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-1.5"
                >
                  <div class="flex items-center justify-between gap-2 flex-wrap">
                    <div class="flex items-center gap-1.5 flex-wrap min-w-0">
                      <strong class="text-xs text-[var(--crowdos-text)]">{{ sched.name }}</strong>
                      <NTag size="tiny" type="info" :bordered="false" round>
                        {{ getScheduleKindLabel(sched) }}
                      </NTag>
                      <NTag size="tiny" :type="sched.enabled ? 'success' : 'default'" :bordered="false">
                        每 {{ sched.intervalMinutes }} 分钟
                      </NTag>
                      <span class="crowdos-mono text-[11px] text-[var(--crowdos-text-muted)]">
                        已执行 {{ sched.runCount }} 次
                      </span>
                    </div>
                    <div class="flex items-center gap-1.5 shrink-0">
                      <NSwitch
                        size="small"
                        :value="sched.enabled"
                        @update:value="(v) => handleToggleSchedule(sched, v)"
                      />
                      <NButton
                        size="tiny"
                        type="primary"
                        secondary
                        :loading="triggeringScheduleId === sched.scheduleId"
                        @click="handleTriggerSchedule(sched)"
                      >
                        <template #icon><Play class="w-3 h-3" :stroke-width="2" /></template>
                        立即触发一次
                      </NButton>
                      <NPopconfirm @positive-click="handleDeleteSchedule(sched)">
                        <template #trigger>
                          <NButton size="tiny" tertiary type="error">删</NButton>
                        </template>
                        确定删除周期计划「{{ sched.name }}」吗？
                      </NPopconfirm>
                    </div>
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap gap-x-3">
                    <span>ID: {{ sched.scheduleId }}</span>
                    <span>上次触发: {{ formatShortTime(sched.lastTriggeredAt) }}</span>
                    <span>下次计划: {{ formatShortTime(sched.nextRunAt) }}</span>
                  </div>
                </div>
              </div>
            </NScrollbar>
          </div>
        </div>
      </NTabPane>
    </NTabs>
  </NModal>
</template>
