<script setup lang="ts">
import { computed, reactive, ref } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NCheckbox,
  NCollapse,
  NCollapseItem,
  NEmpty,
  NGi,
  NGrid,
  NInput,
  NInputNumber,
  NProgress,
  NScrollbar,
  NSelect,
  NSpace,
  NStatistic,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import CampusMap from '@/components/CampusMap.vue'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import {
  NODE_TYPE_LABELS,
  type CampusKey,
  type LiveTaskView,
  type TaskType
} from '@/types/crowdos'

const store = useAppStore()
const message = useMessage()

const selectedPreset = ref<string>('CAMPUS_MCS')
const showEdges = ref(true)
const showTrajectories = ref(true)
const busyAction = ref<string | null>(null)
const taskFilter = ref<'ALL' | 'READY' | 'IN_PROGRESS' | 'COMPLETED'>('ALL')
const selectedMapPoint = ref<{ x: number; y: number } | null>(null)

const newTask = reactive({
  title: '',
  x: 50,
  y: 52,
  radius: 25,
  taskType: 'NUMERIC' as TaskType,
  skillsText: 'noise, photo',
  rewardPool: 100,
  minSubmissions: 3
})

const presetOptions: SelectOption[] = [
  { label: '校园噪声监测 (CAMPUS_MCS)', value: 'CAMPUS_MCS' },
  { label: '人-机-物异构协同 (HETERO_COLLAB)', value: 'HETERO_COLLAB' },
  { label: '多技能协同采集 (MULTI_SKILL)', value: 'MULTI_SKILL' },
  { label: '依赖工作流 (DAG_WORKFLOW)', value: 'DAG_WORKFLOW' },
  { label: '抗爽约与造假压测 (ROBUST_STRESS)', value: 'ROBUST_STRESS' },
  { label: '热点聚集任务 (CLUSTERED_HOTSPOTS)', value: 'CLUSTERED_HOTSPOTS' },
  { label: '真实轨迹：北京 GeoLife 样本', value: 'geolife_sample' },
  { label: '真实签到：Foursquare POI 样本', value: 'foursquare_sample' }
]

const campusOptions: SelectOption[] = [
  { label: '长安校区', value: 'changan' },
  { label: '友谊校区', value: 'youyi' }
]

const taskTypeOptions: SelectOption[] = [
  { label: '数值采集 (NUMERIC)', value: 'NUMERIC' },
  { label: '分类采集 (CATEGORICAL)', value: 'CATEGORICAL' }
]

const algorithmOptions = computed<SelectOption[]>(() =>
  store.algorithms.map((a) => ({
    label: a.hasPaperReference ? `${a.name} (${a.venue} ${a.year})` : a.name,
    value: a.name
  }))
)

const filteredTasks = computed<LiveTaskView[]>(() => {
  if (taskFilter.value === 'ALL') return store.tasks
  return store.tasks.filter((t) => t.status === taskFilter.value)
})

function formatTime(ts: number): string {
  const dt = new Date(ts)
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(dt.getHours())}:${pad(dt.getMinutes())}:${pad(dt.getSeconds())}`
}

function taskStatusTag(status: string): { type: 'success' | 'warning' | 'info'; label: string } {
  if (status === 'COMPLETED') return { type: 'success', label: '已完成' }
  if (status === 'IN_PROGRESS') return { type: 'warning', label: '采集中' }
  return { type: 'info', label: '待派单' }
}

function handleMapPick(pos: { x: number; y: number }): void {
  selectedMapPoint.value = { x: pos.x, y: pos.y }
  newTask.x = pos.x
  newTask.y = pos.y
}

async function handleLoadPreset(): Promise<void> {
  busyAction.value = 'preset'
  try {
    await store.loadPreset({
      preset: selectedPreset.value,
      seed: 42,
      clearExisting: true
    })
    message.success(`已加载场景：${selectedPreset.value}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载场景失败')
  } finally {
    busyAction.value = null
  }
}

async function handleAlgorithmChange(algo: string): Promise<void> {
  try {
    await store.selectAlgorithm(algo)
    message.success(`当前调度算法已切换为 ${algo}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换算法失败')
  }
}

async function handleDispatch(): Promise<void> {
  busyAction.value = 'dispatch'
  try {
    const res = await store.dispatchTasks({ algorithm: store.activeAlgorithm })
    message.success(
      `派单完成 (${res.algorithm})：分配 ${res.dispatchedTaskCount} 个任务，连线 ${res.edges.length} 条`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '派单失败')
  } finally {
    busyAction.value = null
  }
}

async function handleStep(): Promise<void> {
  busyAction.value = 'step'
  try {
    const res = await store.hybridStep({
      autoDispatch: true,
      autoEvaluate: true
    })
    message.info(
      `第 ${res.stepNumber} 轮推进：移动 ${res.movedWorkers} 人，新增提交 ${res.newSubmissions} 条，质检 ${res.evaluatedTasks} 项`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '推进模拟失败')
  } finally {
    busyAction.value = null
  }
}

async function handleSpawnWorkers(): Promise<void> {
  busyAction.value = 'spawn'
  try {
    const created = await crowdosApi.spawnWorkers({ count: 5, nodeType: 'MIXED' })
    await store.refreshSnapshot()
    message.success(`已注入 ${created.length} 名混合异构虚拟工人`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '注入虚拟工人失败')
  } finally {
    busyAction.value = null
  }
}

async function handleReset(): Promise<void> {
  busyAction.value = 'reset'
  try {
    await store.resetSystem()
    selectedMapPoint.value = null
    message.warning('已重置当前实景画布状态')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '重置失败')
  } finally {
    busyAction.value = null
  }
}

async function handleCreateTask(): Promise<void> {
  if (!newTask.title.trim()) {
    message.warning('请填写任务名称')
    return
  }
  busyAction.value = 'createTask'
  try {
    const skills = newTask.skillsText
      .split(/[,，]/)
      .map((s) => s.trim())
      .filter(Boolean)
    const created = await crowdosApi.createTask({
      title: newTask.title.trim(),
      x: newTask.x,
      y: newTask.y,
      radius: newTask.radius,
      taskType: newTask.taskType,
      requiredSkills: skills,
      rewardPool: newTask.rewardPool,
      minSubmissions: newTask.minSubmissions
    })
    newTask.title = ''
    await store.refreshSnapshot()
    message.success(`已发布任务：${created.title} (${created.id})`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '创建任务失败')
  } finally {
    busyAction.value = null
  }
}

async function handleEvaluateTask(taskId: string): Promise<void> {
  try {
    const res = await crowdosApi.evaluateTask(taskId, { method: 'truth-discovery' })
    await store.refreshSnapshot()
    const truth =
      res.qualityReport.aggregatedNumericTruth !== null
        ? res.qualityReport.aggregatedNumericTruth.toFixed(2)
        : (res.qualityReport.aggregatedCategoryTruth ?? '完成')
    message.success(`任务 ${taskId} 真值评估完成：聚合结果 ${truth}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '真值评估失败')
  }
}

async function handleDeleteTask(taskId: string): Promise<void> {
  try {
    await crowdosApi.deleteTask(taskId)
    await store.refreshSnapshot()
    message.info(`已删除任务 ${taskId}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除任务失败')
  }
}

async function handleRecharge(participantId: string): Promise<void> {
  try {
    await crowdosApi.rechargeParticipant(participantId, 100)
    await store.refreshSnapshot()
    message.success(`节点 ${participantId} 已充电至 100%`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '充电失败')
  }
}
</script>

<template>
  <div class="space-y-4">
    <!-- Top Live KPI Strip -->
    <NGrid cols="2 s:4" responsive="screen" :x-gap="12" :y-gap="12">
      <NGi>
        <NCard size="small" class="rounded-xl">
          <NStatistic label="待完成 / 总任务" :value="store.activeTaskCount">
            <template #suffix>
              <span class="text-sm text-slate-400">/ {{ store.tasks.length }}</span>
            </template>
          </NStatistic>
        </NCard>
      </NGi>
      <NGi>
        <NCard size="small" class="rounded-xl">
          <NStatistic label="在线参与者（真人 / 虚拟）" :value="store.participants.length">
            <template #suffix>
              <span class="text-xs text-slate-400">
                ({{ store.humanWorkerCount }}人 / {{ store.virtualWorkerCount }}虚)
              </span>
            </template>
          </NStatistic>
        </NCard>
      </NGi>
      <NGi>
        <NCard size="small" class="rounded-xl">
          <NStatistic label="当前调度算法" :value="store.activeAlgorithm" />
        </NCard>
      </NGi>
      <NGi>
        <NCard size="small" class="rounded-xl">
          <NStatistic
            label="持久化引擎 / 局域网入口"
            :value="store.health?.storageType ?? 'JSON'"
          >
            <template #suffix>
              <span class="text-xs text-sky-400 crowdos-mono">
                {{ store.networkInfo?.primaryIp ? `· ${store.networkInfo.primaryIp}` : '' }}
              </span>
            </template>
          </NStatistic>
        </NCard>
      </NGi>
    </NGrid>

    <!-- Quick Operations Control Ribbon -->
    <NCard size="small" class="rounded-xl">
      <div class="flex flex-wrap items-center justify-between gap-2.5">
        <NSpace align="center" :size="8" :wrap="true">
          <NSelect
            v-model:value="selectedPreset"
            :options="presetOptions"
            size="small"
            class="w-60"
            aria-label="选择演示场景"
          />
          <NButton
            size="small"
            secondary
            :loading="busyAction === 'preset'"
            @click="handleLoadPreset"
          >
            加载场景
          </NButton>
          <NButton
            size="small"
            quaternary
            :loading="busyAction === 'spawn'"
            @click="handleSpawnWorkers"
          >
            +5 虚拟工人
          </NButton>
          <NButton
            size="small"
            type="error"
            ghost
            :loading="busyAction === 'reset'"
            @click="handleReset"
          >
            重置
          </NButton>
        </NSpace>

        <NSpace align="center" :size="8" :wrap="true">
          <NSelect
            :value="store.activeAlgorithm"
            :options="algorithmOptions"
            size="small"
            class="w-64"
            placeholder="选择调度算法"
            @update:value="handleAlgorithmChange"
          />
          <NButton
            size="small"
            type="primary"
            :loading="busyAction === 'dispatch'"
            @click="handleDispatch"
          >
            ⚡ 一键派单
          </NButton>
          <NButton
            size="small"
            type="info"
            secondary
            :loading="busyAction === 'step'"
            @click="handleStep"
          >
            ▶ 模拟上报 1 轮
          </NButton>
        </NSpace>
      </div>
    </NCard>

    <NAlert v-if="store.lastError" type="warning" closable>
      后端连接提示：{{ store.lastError }}
    </NAlert>

    <!-- Main Split Workspace: Left Campus Map + Right Operational Tabs -->
    <div class="grid grid-cols-1 lg:grid-cols-12 gap-4 items-start">
      <!-- Left: NWPU Interactive Leaflet Map -->
      <NCard size="small" class="lg:col-span-7 rounded-xl" title="📍 西工大实景地图与调度态势">
        <template #header-extra>
          <NSpace align="center" :size="10">
            <NCheckbox v-model:checked="showEdges">派单线</NCheckbox>
            <NCheckbox v-model:checked="showTrajectories">轨迹线</NCheckbox>
            <NSelect
              :value="store.campus"
              :options="campusOptions"
              size="tiny"
              class="w-28"
              @update:value="(v) => store.setCampus(v as CampusKey)"
            />
          </NSpace>
        </template>

        <CampusMap
          :campus="store.campus"
          :tasks="store.tasks"
          :participants="store.participants"
          :assignments="store.assignments"
          :trajectories="store.trajectories"
          :selected-point="selectedMapPoint"
          :show-edges="showEdges"
          :show-trajectories="showTrajectories"
          height="500px"
          @pick="handleMapPick"
        />

        <div class="mt-2.5 flex flex-wrap items-center gap-3 text-xs text-slate-500 dark:text-slate-400">
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2.5 h-2.5 rounded-full bg-blue-500 inline-block" />待派单任务
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2.5 h-2.5 rounded-full bg-amber-500 inline-block" />采集中
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2.5 h-2.5 rounded-full bg-emerald-500 inline-block" />已完成
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2.5 h-2.5 rounded-full bg-emerald-400 inline-block" />行人
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2.5 h-2.5 rounded-full bg-cyan-500 inline-block" />无人机
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2.5 h-2.5 rounded-full bg-amber-400 inline-block" />车载
          </span>
          <span class="inline-flex items-center gap-1.5">
            <i class="w-2.5 h-2.5 rounded-full bg-rose-500 inline-block" />恶意节点
          </span>
          <span v-if="store.privacyConfig?.enabled" class="inline-flex items-center gap-1.5 text-violet-400">
            <i class="w-2.5 h-2.5 rounded-full bg-violet-400 inline-block" />
            Geo-DP ε={{ store.privacyConfig.epsilon.toFixed(2) }}
          </span>
        </div>
      </NCard>

      <!-- Right: Tasks, Workers, Events Tabs -->
      <NCard size="small" class="lg:col-span-5 rounded-xl">
        <NTabs type="line" animated>
          <!-- TAB 1: Tasks -->
          <NTabPane name="tasks" :tab="`任务队列 (${store.tasks.length})`">
            <NCollapse class="mb-3">
              <NCollapseItem title="➕ 手动发布新任务（点击左侧地图自动填入坐标）" name="create">
                <div class="grid grid-cols-2 gap-2.5 pt-1">
                  <div class="col-span-2">
                    <NInput
                      v-model:value="newTask.title"
                      size="small"
                      placeholder="任务名称，例如：图书馆周边噪音采集"
                    />
                  </div>
                  <NInputNumber v-model:value="newTask.x" size="small" :min="0" :max="100" :step="0.5">
                    <template #prefix>X:</template>
                  </NInputNumber>
                  <NInputNumber v-model:value="newTask.y" size="small" :min="0" :max="100" :step="0.5">
                    <template #prefix>Y:</template>
                  </NInputNumber>
                  <NSelect
                    v-model:value="newTask.taskType"
                    :options="taskTypeOptions"
                    size="small"
                  />
                  <NInputNumber v-model:value="newTask.radius" size="small" :min="5" :max="100">
                    <template #prefix>半径:</template>
                  </NInputNumber>
                  <NInputNumber v-model:value="newTask.rewardPool" size="small" :min="0" :step="10">
                    <template #prefix>奖金¥:</template>
                  </NInputNumber>
                  <NInputNumber v-model:value="newTask.minSubmissions" size="small" :min="1" :max="30">
                    <template #prefix>最少提交:</template>
                  </NInputNumber>
                  <div class="col-span-2">
                    <NInput
                      v-model:value="newTask.skillsText"
                      size="small"
                      placeholder="技能要求（逗号分隔，可留空）"
                    />
                  </div>
                  <div class="col-span-2 flex justify-end">
                    <NButton
                      size="small"
                      type="primary"
                      :loading="busyAction === 'createTask'"
                      @click="handleCreateTask"
                    >
                      发布任务
                    </NButton>
                  </div>
                </div>
              </NCollapseItem>
            </NCollapse>

            <NSpace :size="6" class="mb-2.5">
              <NButton
                v-for="f in [
                  { key: 'ALL', label: '全部' },
                  { key: 'READY', label: '待派单' },
                  { key: 'IN_PROGRESS', label: '采集中' },
                  { key: 'COMPLETED', label: '已完成' }
                ] as const"
                :key="f.key"
                size="tiny"
                :type="taskFilter === f.key ? 'primary' : 'default'"
                :secondary="taskFilter !== f.key"
                @click="taskFilter = f.key"
              >
                {{ f.label }}
              </NButton>
            </NSpace>

            <NScrollbar class="max-h-[430px] pr-1">
              <NEmpty
                v-if="filteredTasks.length === 0"
                description="暂无任务，点击上方「加载场景」或手动发布新任务"
                class="py-8"
              />
              <div v-else class="space-y-2">
                <div
                  v-for="task in filteredTasks"
                  :key="task.id"
                  class="p-3 rounded-lg border border-slate-200 dark:border-slate-700/80 bg-slate-50/60 dark:bg-slate-800/40"
                >
                  <div class="flex items-start justify-between gap-2">
                    <div>
                      <div class="font-semibold text-sm flex items-center gap-1.5 flex-wrap">
                        <span>{{ task.title }}</span>
                        <NTag size="tiny" :type="taskStatusTag(task.status).type" round>
                          {{ taskStatusTag(task.status).label }}
                        </NTag>
                      </div>
                      <div class="text-xs text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5">
                        {{ task.id }} · ({{ task.x.toFixed(1) }}, {{ task.y.toFixed(1) }}) · R={{ task.radius }}
                        · 已派 {{ task.assignedParticipantIds.length }} 人 · 提交
                        {{ task.submissionCount }}/{{ task.minSubmissions }}
                      </div>
                    </div>
                    <NSpace :size="4">
                      <NButton
                        v-if="task.submissionCount > 0 && task.status !== 'COMPLETED'"
                        size="tiny"
                        type="info"
                        secondary
                        @click="handleEvaluateTask(task.id)"
                      >
                        质检
                      </NButton>
                      <NButton
                        size="tiny"
                        type="error"
                        quaternary
                        @click="handleDeleteTask(task.id)"
                      >
                        删除
                      </NButton>
                    </NSpace>
                  </div>

                  <div v-if="task.requiredSkills.length > 0" class="mt-1.5 flex flex-wrap gap-1">
                    <NTag
                      v-for="sk in task.requiredSkills"
                      :key="sk"
                      size="tiny"
                      :bordered="false"
                      type="default"
                    >
                      {{ sk }}
                    </NTag>
                  </div>

                  <div
                    v-if="task.qualityReport"
                    class="mt-2 pt-2 border-t border-slate-200/70 dark:border-slate-700/60 text-xs text-emerald-500 dark:text-emerald-400"
                  >
                    真值结果：
                    <strong class="crowdos-mono">
                      {{
                        task.qualityReport.aggregatedNumericTruth !== null
                          ? task.qualityReport.aggregatedNumericTruth.toFixed(2)
                          : (task.qualityReport.aggregatedCategoryTruth ?? '已收敛')
                      }}
                    </strong>
                    · 置信度 {{ (task.qualityReport.confidence * 100).toFixed(0) }}%
                    <span
                      v-if="task.qualityReport.anomalyParticipantIds.length > 0"
                      class="text-rose-400 ml-1"
                    >
                      · 拦截异常 {{ task.qualityReport.anomalyParticipantIds.length }} 人
                    </span>
                  </div>
                </div>
              </div>
            </NScrollbar>
          </NTabPane>

          <!-- TAB 2: Workers & Leaderboard -->
          <NTabPane name="workers" :tab="`参与者 (${store.participants.length})`">
            <NScrollbar class="max-h-[490px] pr-1">
              <NEmpty
                v-if="store.participants.length === 0"
                description="暂无在线参与者，可加载场景或通过 /worker 加入"
                class="py-8"
              />
              <div v-else class="space-y-2">
                <div
                  v-for="p in store.participants"
                  :key="p.id"
                  class="p-3 rounded-lg border border-slate-200 dark:border-slate-700/80 bg-slate-50/60 dark:bg-slate-800/40"
                >
                  <div class="flex items-center justify-between gap-2">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <span>{{ NODE_TYPE_LABELS[p.nodeType]?.icon ?? '🚶' }}</span>
                      <strong class="text-sm">{{ p.name }}</strong>
                      <NTag size="tiny" :type="p.kind === 'HUMAN' ? 'success' : 'info'" :bordered="false">
                        {{ p.kind === 'HUMAN' ? '真人' : '虚拟' }}
                      </NTag>
                      <NTag v-if="p.malicious" size="tiny" type="error">恶意测试</NTag>
                    </div>
                    <div class="text-xs crowdos-mono text-amber-500 font-semibold">
                      ¥{{ p.totalRewards.toFixed(1) }}
                    </div>
                  </div>
                  <div class="mt-1 text-xs text-slate-500 dark:text-slate-400 crowdos-mono flex flex-wrap gap-2">
                    <span>信誉 {{ p.credibility }}</span>
                    <span>可靠度 {{ (p.reliability * 100).toFixed(0) }}%</span>
                    <span>({{ p.x.toFixed(1) }}, {{ p.y.toFixed(1) }})</span>
                  </div>
                  <div class="mt-1.5 flex items-center gap-2">
                    <NProgress
                      type="line"
                      :percentage="Math.round(p.batteryLevel)"
                      :status="p.batteryLevel < 25 ? 'error' : p.batteryLevel < 55 ? 'warning' : 'success'"
                      :height="6"
                      class="flex-1"
                    />
                    <NButton
                      v-if="p.batteryLevel < 95"
                      size="tiny"
                      secondary
                      @click="handleRecharge(p.id)"
                    >
                      ⚡ 充电
                    </NButton>
                  </div>
                </div>
              </div>
            </NScrollbar>
          </NTabPane>

          <!-- TAB 3: Live Events -->
          <NTabPane name="events" :tab="`实时日志 (${store.recentEvents.length})`">
            <NScrollbar class="max-h-[490px] pr-1">
              <NEmpty v-if="store.recentEvents.length === 0" description="等待服务端实时事件..." class="py-8" />
              <div v-else class="space-y-1.5">
                <div
                  v-for="evt in store.recentEvents"
                  :key="evt.eventId"
                  class="px-2.5 py-2 rounded-lg border border-slate-200/70 dark:border-slate-700/60 text-xs"
                >
                  <div class="flex items-center justify-between gap-2">
                    <NTag size="tiny" type="info" :bordered="false" class="crowdos-mono">
                      {{ evt.type }}
                    </NTag>
                    <span class="text-slate-400 crowdos-mono">{{ formatTime(evt.timestamp) }}</span>
                  </div>
                  <p class="m-0 mt-1 text-slate-600 dark:text-slate-300">{{ evt.summary }}</p>
                </div>
              </div>
            </NScrollbar>
          </NTabPane>
        </NTabs>
      </NCard>
    </div>
  </div>
</template>
