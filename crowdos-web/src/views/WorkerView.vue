<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NCard,
  NEmpty,
  NInput,
  NInputNumber,
  NProgress,
  NSelect,
  NSpace,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import CampusMap from '@/components/CampusMap.vue'
import { crowdosApi, withPasscodeQuery } from '@/api/client'
import { useAppStore } from '@/stores/app'
import {
  NODE_TYPE_LABELS,
  NWPU_LANDMARKS,
  type LiveParticipantView,
  type LiveTaskView,
  type NodeType,
  type TaskSubmission
} from '@/types/crowdos'

const WORKER_ID_KEY = 'crowdos_worker_id'

const store = useAppStore()
const message = useMessage()

const workerId = ref<string | null>(null)
const profile = ref<LiveParticipantView | null>(null)
const assignedTasks = ref<LiveTaskView[]>([])
const recentSubmissions = ref<TaskSubmission[]>([])

const submittingProfile = ref(false)
const walking = ref(false)
const submittingTaskId = ref<string | null>(null)
const walkIdx = ref(0)

const form = reactive({
  name: '',
  nodeType: 'HUMAN' as NodeType,
  bidCost: 12,
  skills: ['noise', 'air', 'photo', 'gps'] as string[],
  x: 48,
  y: 50
})

const taskDrafts = reactive<Record<string, { numericValue: number | null; categoryValue: string; mediaId: string }>>({})

const skillCatalog = ['noise', 'air', 'photo', 'traffic', 'temperature', 'wifi', 'camera', 'gps']

const nodeTypeOptions: SelectOption[] = [
  { label: '🚶 行人终端 (HUMAN)', value: 'HUMAN' },
  { label: '🚁 无人机 (UAV)', value: 'UAV' },
  { label: '🚗 车载终端 (VEHICLE)', value: 'VEHICLE' }
]

const selectedPoint = computed(() => ({ x: form.x, y: form.y }))

function ensureTaskDraft(taskId: string): { numericValue: number | null; categoryValue: string; mediaId: string } {
  if (!taskDrafts[taskId]) {
    taskDrafts[taskId] = { numericValue: 55.0, categoryValue: '正常', mediaId: '' }
  }
  return taskDrafts[taskId]
}

function toggleSkill(skill: string): void {
  const idx = form.skills.indexOf(skill)
  if (idx >= 0) {
    form.skills.splice(idx, 1)
  } else {
    form.skills.push(skill)
  }
}

function handleMapPick(pos: { x: number; y: number }): void {
  form.x = pos.x
  form.y = pos.y
}

function handleAutoGeoLocate(): void {
  if (!navigator.geolocation) {
    message.warning('当前浏览器不支持地理定位，请直接点击地图选点')
    return
  }
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      const mapped = store.latLngToCanvas(pos.coords.latitude, pos.coords.longitude)
      form.x = mapped.x
      form.y = mapped.y
      message.success(`已定位到校园坐标 (${mapped.x}, ${mapped.y})`)
    },
    () => {
      message.warning('定位未授权或非 HTTPS 环境，可直接点击校园地图选点')
    },
    { enableHighAccuracy: true, timeout: 6000 }
  )
}

async function refreshWorkerInbox(): Promise<void> {
  if (!workerId.value) return
  try {
    const res = await crowdosApi.getWorkerAssignments(workerId.value)
    profile.value = res.participant
    assignedTasks.value = res.assignedTasks ?? []
    recentSubmissions.value = res.recentSubmissions ?? []
    for (const t of assignedTasks.value) {
      ensureTaskDraft(t.id)
    }
  } catch {
    // Worker may have been cleared by server reset
    profile.value = null
    assignedTasks.value = []
  }
}

async function handleSaveProfile(): Promise<void> {
  if (!form.name.trim()) {
    message.warning('请输入参与者昵称')
    return
  }
  submittingProfile.value = true
  try {
    if (workerId.value && profile.value) {
      const updated = await crowdosApi.updateParticipant(workerId.value, {
        name: form.name.trim(),
        nodeType: form.nodeType,
        bidCost: form.bidCost,
        skills: [...form.skills],
        x: form.x,
        y: form.y
      })
      profile.value = updated
      message.success('个人信息与位置已更新')
    } else {
      const created = await crowdosApi.registerParticipant({
        name: form.name.trim(),
        kind: 'HUMAN',
        nodeType: form.nodeType,
        bidCost: form.bidCost,
        skills: [...form.skills],
        x: form.x,
        y: form.y,
        reliability: 0.9
      })
      workerId.value = created.id
      profile.value = created
      try {
        localStorage.setItem(WORKER_ID_KEY, created.id)
      } catch {
        // Ignore storage restrictions
      }
      message.success(`上线成功！参与者编号：${created.id}`)
    }
    await Promise.all([refreshWorkerInbox(), store.refreshSnapshot()])
  } catch (err) {
    message.error(err instanceof Error ? err.message : '保存身份失败')
  } finally {
    submittingProfile.value = false
  }
}

async function handleToggleStatus(status: 'AVAILABLE' | 'BUSY'): Promise<void> {
  if (!workerId.value) return
  try {
    profile.value = await crowdosApi.updateParticipant(workerId.value, { status })
    await store.refreshSnapshot()
    message.info(status === 'AVAILABLE' ? '已切换为接单中' : '已切换为暂停接单')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换状态失败')
  }
}

async function handleSimulateWalk(): Promise<void> {
  if (!workerId.value) {
    message.warning('请先确认上线')
    return
  }
  walking.value = true
  try {
    const landmark = NWPU_LANDMARKS[walkIdx.value % NWPU_LANDMARKS.length]
    walkIdx.value += 1
    const res = await crowdosApi.recordTrajectory(workerId.value, {
      x: landmark.x,
      y: landmark.y,
      speed: 1.4,
      source: 'SIMULATED',
      updateLocation: true
    })
    form.x = res.participant.x
    form.y = res.participant.y
    profile.value = res.participant
    await store.refreshTrajectories()
    message.success(`已上报轨迹点：${landmark.name}（累计 ${res.totalPoints} 点）`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '上报轨迹失败')
  } finally {
    walking.value = false
  }
}

async function handlePhotoSelected(taskId: string, event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file || !workerId.value) return

  try {
    const dataUrl = await new Promise<string>((resolve, reject) => {
      const reader = new FileReader()
      reader.onload = () => resolve(String(reader.result))
      reader.onerror = () => reject(new Error('读取图片失败'))
      reader.readAsDataURL(file)
    })
    const uploaded = await crowdosApi.uploadMedia({
      participantId: workerId.value,
      taskId,
      fileName: file.name,
      contentType: file.type || 'image/jpeg',
      dataBase64: dataUrl,
      caption: `工人 ${profile.value?.name ?? workerId.value} 现场上传`
    })
    ensureTaskDraft(taskId).mediaId = uploaded.id
    message.success(`现场照片上传成功 (${uploaded.id})`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '图片上传失败（请确保小于 512KB）')
  } finally {
    input.value = ''
  }
}

async function handleSubmitTask(task: LiveTaskView): Promise<void> {
  if (!workerId.value) return
  const draft = ensureTaskDraft(task.id)
  submittingTaskId.value = task.id
  try {
    const ack = await crowdosApi.submitTaskData(task.id, {
      participantId: workerId.value,
      numericValue: task.taskType === 'NUMERIC' ? draft.numericValue : null,
      categoryValue: task.taskType === 'CATEGORICAL' ? draft.categoryValue : null,
      mediaId: draft.mediaId || null,
      autoEvaluate: true
    })
    draft.mediaId = ''
    await Promise.all([refreshWorkerInbox(), store.refreshSnapshot()])
    message.success(
      ack.autoEvaluated
        ? `任务 ${task.title} 提交成功并已触发质检发奖！`
        : `任务 ${task.title} 提交成功（当前第 ${ack.taskSubmissionCount} 份提交）`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '提交任务结果失败')
  } finally {
    submittingTaskId.value = null
  }
}

function handleSwitchAccount(): void {
  workerId.value = null
  profile.value = null
  assignedTasks.value = []
  recentSubmissions.value = []
  try {
    localStorage.removeItem(WORKER_ID_KEY)
  } catch {
    // Ignore
  }
}

watch(
  () => store.tasks,
  () => {
    if (workerId.value) {
      void refreshWorkerInbox()
    }
  }
)

onMounted(async () => {
  try {
    const savedId = localStorage.getItem(WORKER_ID_KEY)
    if (savedId) {
      workerId.value = savedId
      await refreshWorkerInbox()
      if (profile.value) {
        form.name = profile.value.name
        form.nodeType = profile.value.nodeType
        form.bidCost = profile.value.bidCost
        form.skills = [...profile.value.skills]
        form.x = profile.value.x
        form.y = profile.value.y
      }
    }
  } catch {
    // Ignore storage access errors
  }
})
</script>

<template>
  <div class="max-w-2xl mx-auto space-y-4">
    <!-- Worker Identity & Position Card -->
    <NCard size="small" class="rounded-xl" title="📱 工人采集端 · 我的参与者身份">
      <template #header-extra>
        <NTag size="small" round :type="profile ? 'success' : 'warning'">
          {{ profile ? `已上线 · ${profile.id}` : '未上线' }}
        </NTag>
      </template>

      <div v-if="profile" class="mb-3 p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 space-y-2">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <div class="flex items-center gap-2">
            <span>{{ NODE_TYPE_LABELS[profile.nodeType]?.icon ?? '🚶' }}</span>
            <strong class="text-base">{{ profile.name }}</strong>
            <NTag size="tiny" type="info">{{ NODE_TYPE_LABELS[profile.nodeType]?.label }}</NTag>
          </div>
          <NSpace :size="6">
            <NButton
              size="tiny"
              :type="profile.status === 'AVAILABLE' ? 'success' : 'default'"
              @click="handleToggleStatus('AVAILABLE')"
            >
              接单中
            </NButton>
            <NButton
              size="tiny"
              :type="profile.status === 'BUSY' ? 'warning' : 'default'"
              @click="handleToggleStatus('BUSY')"
            >
              暂停接单
            </NButton>
            <NButton size="tiny" quaternary @click="handleSwitchAccount">切换身份</NButton>
          </NSpace>
        </div>

        <div class="grid grid-cols-3 gap-2 text-center text-xs">
          <div class="p-2 rounded bg-white/70 dark:bg-slate-900/50">
            <div class="text-slate-400">信誉分</div>
            <div class="text-sm font-bold crowdos-mono">{{ profile.credibility }} / 100</div>
          </div>
          <div class="p-2 rounded bg-white/70 dark:bg-slate-900/50">
            <div class="text-slate-400">累计奖励</div>
            <div class="text-sm font-bold text-amber-500 crowdos-mono">
              ¥{{ profile.totalRewards.toFixed(2) }}
            </div>
          </div>
          <div class="p-2 rounded bg-white/70 dark:bg-slate-900/50">
            <div class="text-slate-400">电量</div>
            <NProgress
              type="line"
              :percentage="Math.round(profile.batteryLevel)"
              :height="6"
              class="mt-1"
            />
          </div>
        </div>
      </div>

      <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
        <NInput v-model:value="form.name" size="small" placeholder="输入昵称，例如：西工大同学-01" />
        <NSelect v-model:value="form.nodeType" :options="nodeTypeOptions" size="small" />
        <NInputNumber v-model:value="form.bidCost" size="small" :min="0" :step="1">
          <template #prefix>期望报酬¥:</template>
        </NInputNumber>
        <NSpace :size="6" align="center">
          <NButton size="small" secondary @click="handleAutoGeoLocate">📍 自动定位</NButton>
          <NButton
            v-if="profile"
            size="small"
            type="info"
            secondary
            :loading="walking"
            @click="handleSimulateWalk"
          >
            🚶 模拟校园漫步
          </NButton>
        </NSpace>
      </div>

      <div class="mt-2.5 flex flex-wrap gap-1.5">
        <NTag
          v-for="sk in skillCatalog"
          :key="sk"
          size="small"
          checkable
          :checked="form.skills.includes(sk)"
          @update:checked="() => toggleSkill(sk)"
        >
          {{ sk }}
        </NTag>
      </div>

      <div class="mt-3">
        <CampusMap
          :campus="store.campus"
          :tasks="assignedTasks"
          :participants="profile ? [profile] : []"
          :selected-point="selectedPoint"
          height="240px"
          @pick="handleMapPick"
        />
      </div>

      <div class="mt-3 flex items-center justify-between gap-2">
        <span class="text-xs text-slate-500 crowdos-mono">
          当前选点：({{ form.x.toFixed(1) }}, {{ form.y.toFixed(1) }})
        </span>
        <NButton type="primary" size="small" :loading="submittingProfile" @click="handleSaveProfile">
          {{ profile ? '💾 更新位置与信息' : '🚀 确认上线，开始接单' }}
        </NButton>
      </div>
    </NCard>

    <!-- Assigned Tasks Inbox -->
    <NCard size="small" class="rounded-xl" :title="`📥 派给我的采集任务 (${assignedTasks.length})`">
      <template #header-extra>
        <NButton size="tiny" quaternary :disabled="!workerId" @click="refreshWorkerInbox">
          ↻ 刷新
        </NButton>
      </template>

      <NEmpty
        v-if="assignedTasks.length === 0"
        description="暂未收到派单：确认上线后，在「实景采集工作台」点击一键派单即可接单"
        class="py-6"
      />

      <div v-else class="space-y-3">
        <div
          v-for="task in assignedTasks"
          :key="task.id"
          class="p-3 rounded-lg border border-slate-200 dark:border-slate-700/80 space-y-2"
        >
          <div class="flex items-center justify-between gap-2">
            <div>
              <strong class="text-sm">{{ task.title }}</strong>
              <div class="text-xs text-slate-500 crowdos-mono">
                {{ task.id }} · 坐标 ({{ task.x.toFixed(1) }}, {{ task.y.toFixed(1) }}) · 奖励池 ¥{{
                  task.rewardPool
                }}
              </div>
            </div>
            <NTag size="tiny" type="info">{{ task.taskType }}</NTag>
          </div>

          <div class="flex flex-wrap items-center gap-2">
            <NInputNumber
              v-if="task.taskType === 'NUMERIC'"
              v-model:value="ensureTaskDraft(task.id).numericValue"
              size="small"
              class="w-40"
              :step="0.5"
              placeholder="输入采集数值"
            />
            <NInput
              v-else
              v-model:value="ensureTaskDraft(task.id).categoryValue"
              size="small"
              class="w-40"
              placeholder="输入分类标签"
            />

            <label class="inline-flex items-center">
              <input
                type="file"
                accept="image/png,image/jpeg,image/webp"
                class="hidden"
                @change="(e) => handlePhotoSelected(task.id, e)"
              />
              <span
                class="px-2.5 py-1 text-xs rounded-md border border-slate-300 dark:border-slate-600 cursor-pointer hover:border-sky-400"
              >
                📷 {{ ensureTaskDraft(task.id).mediaId ? '已附照片' : '附加照片' }}
              </span>
            </label>

            <NButton
              size="small"
              type="primary"
              :loading="submittingTaskId === task.id"
              @click="handleSubmitTask(task)"
            >
              📤 提交采集结果
            </NButton>
          </div>

          <div v-if="task.mediaAttachments.length > 0" class="flex flex-wrap gap-2 pt-1">
            <img
              v-for="m in task.mediaAttachments"
              :key="m.id"
              :src="withPasscodeQuery(m.url)"
              :alt="m.caption || m.fileName || '现场照片'"
              class="w-16 h-16 object-cover rounded-md border border-slate-200 dark:border-slate-700"
            />
          </div>
        </div>
      </div>
    </NCard>

    <!-- Recent Submissions -->
    <NCard v-if="recentSubmissions.length > 0" size="small" class="rounded-xl" title="🧾 近期提交记录">
      <div class="space-y-1.5 text-xs">
        <div
          v-for="(sub, idx) in recentSubmissions"
          :key="`${sub.taskId}-${sub.timestamp}-${idx}`"
          class="flex items-center justify-between py-1 border-b border-slate-100 dark:border-slate-800"
        >
          <span class="crowdos-mono font-semibold">{{ sub.taskId }}</span>
          <span class="crowdos-mono text-sky-400">
            {{ sub.numericValue ?? sub.categoryValue ?? sub.payload ?? '已附照片' }}
          </span>
          <span class="text-slate-400 crowdos-mono">
            {{ new Date(sub.timestamp).toLocaleTimeString('zh-CN') }}
          </span>
        </div>
      </div>
    </NCard>

    <NAlert v-if="store.privacyConfig?.enabled" type="info">
      🛡 Geo-DP 位置隐私已启用 (ε = {{ store.privacyConfig.epsilon.toFixed(2) }})：调度器基于平面拉普拉斯扰动坐标派单，保护您的真实位置。
    </NAlert>
  </div>
</template>
