<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NEmpty,
  NInput,
  NInputNumber,
  NModal,
  NPopconfirm,
  NScrollbar,
  NSelect,
  NSpace,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  Recycle,
  RefreshCw,
  Search,
  User,
  Zap
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { formatMeters } from '@/utils/geo'
import type { ReusableDataCandidate, TaskBundleRecord } from '@/types/crowdos'
import {
  getReviewStatusMeta,
  getTaskStatusMeta,
  isClosedOrCompletedStatus,
  resolveWorkerDisplayName
} from './opsContext'

export type BundlesReuseTabKey = 'bundles' | 'reuse'

const props = withDefaults(
  defineProps<{
    show: boolean
    initialTab?: BundlesReuseTabKey
    initialTaskId?: string | null
  }>(),
  {
    initialTab: 'bundles',
    initialTaskId: null
  }
)

const emit = defineEmits<{
  (e: 'update:show', val: boolean): void
  (e: 'bundles-changed', bundles: TaskBundleRecord[]): void
  (e: 'data-reused', taskId: string): void
}>()

const store = useAppStore()
const message = useMessage()

const activeTab = ref<BundlesReuseTabKey>(props.initialTab)

// Bundling state
const loadingBundles = ref(false)
const autoBundling = ref(false)
const bundles = ref<TaskBundleRecord[]>([])
const maxBundleSize = ref<number>(4)
const maxDistanceMeters = ref<number>(600)
const namePrefix = ref<string>('顺路巡检包')

// Data reuse state
const selectedTaskId = ref<string | null>(props.initialTaskId)
const reuseMaxDistanceMeters = ref<number>(300)
const reuseMaxAgeMinutes = ref<number>(120)
const reuseNote = ref<string>('管理员确认复用邻近新鲜已通过采集结果')
const loadingCandidates = ref(false)
const reusingSubmissionId = ref<string | null>(null)
const candidates = ref<ReusableDataCandidate[]>([])
const hasQueriedReuse = ref(false)

const taskOptions = computed<SelectOption[]>(() => {
  const active = store.tasks.filter((t) => !isClosedOrCompletedStatus(t.status))
  const completed = store.tasks.filter((t) => isClosedOrCompletedStatus(t.status))
  return [
    ...active.map((t) => ({
      label: `[${getTaskStatusMeta(t.status).label}] ${t.title} (${t.id})`,
      value: t.id
    })),
    ...completed.map((t) => ({
      label: `[${getTaskStatusMeta(t.status).label}] ${t.title} (${t.id})`,
      value: t.id
    }))
  ]
})

const selectedTask = computed(() => store.tasks.find((t) => t.id === selectedTaskId.value) ?? null)

function getBundleStatusMeta(status?: string | null): {
  label: string
  type: 'info' | 'warning' | 'success' | 'default'
} {
  if (status === 'COMPLETED') return { label: '已完成', type: 'success' }
  if (status === 'CLAIMED') return { label: '已认领', type: 'warning' }
  return { label: '待认领', type: 'info' }
}

function getWorkerName(participantId: string): string {
  return resolveWorkerDisplayName(participantId, store.participants, store.workerProfiles)
}

async function refreshBundles(): Promise<void> {
  loadingBundles.value = true
  try {
    const res = await crowdosApi.listBundles()
    bundles.value = res ?? []
    emit('bundles-changed', bundles.value)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载顺路任务包失败')
  } finally {
    loadingBundles.value = false
  }
}

async function handleAutoBundle(): Promise<void> {
  autoBundling.value = true
  try {
    const created = await crowdosApi.autoGenerateBundles({
      maxBundleSize: maxBundleSize.value,
      maxDistanceMeters: maxDistanceMeters.value,
      namePrefix: namePrefix.value.trim() || undefined
    })
    await Promise.all([refreshBundles(), store.refreshSnapshot()])
    if (created.length > 0) {
      message.success(`自动打包成功：生成 ${created.length} 个顺路任务包，已在地图绘制路线`)
    } else {
      message.info('当前没有满足距离约束的可打包待派任务（建议调大间距或先拆单/发布多个任务）')
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '自动打包顺路任务失败')
  } finally {
    autoBundling.value = false
  }
}

async function handleDeleteBundle(bundle: TaskBundleRecord): Promise<void> {
  try {
    await crowdosApi.deleteBundle(bundle.bundleId)
    await Promise.all([refreshBundles(), store.refreshSnapshot()])
    message.info(`已解散顺路任务包「${bundle.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除任务包失败')
  }
}

async function queryReusableData(): Promise<void> {
  if (!selectedTaskId.value) {
    candidates.value = []
    hasQueriedReuse.value = false
    return
  }
  loadingCandidates.value = true
  try {
    const res = await crowdosApi.findReusableData(selectedTaskId.value, {
      maxDistanceMeters: reuseMaxDistanceMeters.value,
      maxAgeMinutes: reuseMaxAgeMinutes.value
    })
    candidates.value = res ?? []
    hasQueriedReuse.value = true
  } catch (err) {
    message.error(err instanceof Error ? err.message : '查询可复用数据失败')
    candidates.value = []
  } finally {
    loadingCandidates.value = false
  }
}

async function handleReuseCandidate(cand: ReusableDataCandidate): Promise<void> {
  if (!selectedTaskId.value) return
  reusingSubmissionId.value = cand.sourceSubmissionId
  try {
    await crowdosApi.reuseTaskData(selectedTaskId.value, {
      sourceTaskId: cand.sourceTaskId,
      sourceSubmissionId: cand.sourceSubmissionId,
      note: reuseNote.value.trim() || undefined
    })
    await store.refreshSnapshot()
    emit('data-reused', selectedTaskId.value)
    message.success(`已复用「${cand.sourceTaskTitle}」的采集结果，避免重复外业派单`)
    await queryReusableData()
  } catch (err) {
    message.error(err instanceof Error ? err.message : '复用采集结果失败')
  } finally {
    reusingSubmissionId.value = null
  }
}

function summarizeRecord(obj?: Record<string, unknown> | null): string {
  if (!obj) return ''
  const entries = Object.entries(obj).slice(0, 4)
  if (entries.length === 0) return ''
  return entries.map(([k, v]) => `${k}: ${typeof v === 'object' ? JSON.stringify(v) : String(v)}`).join(' · ')
}

watch(
  () => props.initialTab,
  (tab) => {
    activeTab.value = tab
  }
)

watch(
  () => props.initialTaskId,
  (tid) => {
    if (tid) {
      selectedTaskId.value = tid
    }
  }
)

watch(
  () => props.show,
  (open) => {
    if (!open) return
    activeTab.value = props.initialTab
    void refreshBundles()
    if (props.initialTaskId) {
      selectedTaskId.value = props.initialTaskId
    } else if (!selectedTaskId.value && store.tasks.length > 0) {
      const firstActive = store.tasks.find((t) => !isClosedOrCompletedStatus(t.status)) ?? store.tasks[0]
      selectedTaskId.value = firstActive.id
    }
    if (activeTab.value === 'reuse' && selectedTaskId.value) {
      void queryReusableData()
    }
  }
)

watch(
  () => [activeTab.value, selectedTaskId.value] as const,
  ([tab, tid]) => {
    if (props.show && tab === 'reuse' && tid) {
      void queryReusableData()
    }
  }
)
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="IRM 顺路任务打包与跨任务数据复用"
    class="max-w-4xl w-[95vw] rounded-2xl"
    :segmented="{ content: true }"
    @update:show="(v) => emit('update:show', v)"
  >
    <NTabs v-model:value="activeTab" type="segment" size="small" animated>
      <!-- Tab 1: Opportunistic Task Bundling -->
      <NTabPane name="bundles" tab="顺路任务包（Task Bundling）">
        <div class="space-y-3.5 pt-2">
          <NAlert type="info" :bordered="false" class="text-xs rounded-xl">
            基于 IRM 空间近邻聚类与最近邻路线排序，将彼此临近的待派任务合并为顺路任务包，减少外业往返距离并支持手机端工人一键打包认领。
          </NAlert>

          <div class="p-3.5 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-3">
            <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
              <div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">每包最多任务数</div>
                <NInputNumber v-model:value="maxBundleSize" size="small" :min="2" :max="15" class="w-full" />
              </div>
              <div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">顺路最大间距（米）</div>
                <NInputNumber
                  v-model:value="maxDistanceMeters"
                  size="small"
                  :min="50"
                  :max="10000"
                  :step="50"
                  class="w-full"
                />
              </div>
              <div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">任务包名称前缀</div>
                <NInput v-model:value="namePrefix" size="small" placeholder="顺路巡检包" />
              </div>
            </div>
            <div class="flex flex-wrap items-center justify-between gap-2">
              <NButton size="tiny" quaternary :loading="loadingBundles" @click="refreshBundles">
                <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                刷新任务包列表 ({{ bundles.length }})
              </NButton>
              <NButton
                size="small"
                type="primary"
                :loading="autoBundling"
                @click="handleAutoBundle"
              >
                <template #icon><Zap class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                自动打包顺路任务
              </NButton>
            </div>
          </div>

          <NEmpty
            v-if="bundles.length === 0"
            description="暂无顺路任务包，点击上方「自动打包顺路任务」按空间邻近度生成"
            class="py-6"
          />
          <NScrollbar v-else class="max-h-[340px] pr-1">
            <div class="space-y-2.5">
              <div
                v-for="bundle in bundles"
                :key="bundle.bundleId"
                class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-2"
              >
                <div class="flex items-start justify-between gap-2 flex-wrap">
                  <div class="min-w-0">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <strong class="text-sm text-[var(--crowdos-text)]">{{ bundle.name }}</strong>
                      <NTag size="tiny" :type="getBundleStatusMeta(bundle.status).type" round>
                        {{ getBundleStatusMeta(bundle.status).label }}
                      </NTag>
                      <NTag v-if="bundle.claimedByParticipantId" size="tiny" type="success" :bordered="false" round>
                        <span class="inline-flex items-center gap-1">
                          <User class="w-3 h-3" :stroke-width="1.8" />
                          {{ getWorkerName(bundle.claimedByParticipantId) }}
                        </span>
                      </NTag>
                    </div>
                    <div class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)] mt-1 flex flex-wrap gap-x-3 gap-y-0.5">
                      <span>{{ bundle.bundleId }}</span>
                      <span>有序站点: <strong>{{ bundle.orderedStops.length }}</strong> 站</span>
                      <span>预计步行: <strong class="text-[var(--crowdos-accent)]">{{ formatMeters(bundle.estimatedRouteMeters) }}</strong></span>
                      <span>总奖励: <strong class="text-amber-600 dark:text-amber-400">¥{{ bundle.totalReward.toFixed(1) }}</strong></span>
                    </div>
                  </div>
                  <NPopconfirm @positive-click="handleDeleteBundle(bundle)">
                    <template #trigger>
                      <NButton size="tiny" tertiary type="error">删除</NButton>
                    </template>
                    确定解散并删除任务包「{{ bundle.name }}」吗？（包含的任务本身不会被删除）
                  </NPopconfirm>
                </div>

                <div class="flex flex-wrap items-center gap-1.5 pt-2 border-t border-[var(--crowdos-border)]">
                  <template v-for="(stop, idx) in bundle.orderedStops" :key="stop.taskId">
                    <span v-if="idx > 0" class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">
                      —{{ formatMeters(stop.distanceFromPrevMeters) }}→
                    </span>
                    <NTag size="tiny" :type="getTaskStatusMeta(stop.status).type" :bordered="false">
                      #{{ stop.order }} {{ stop.title }} (¥{{ stop.rewardPool }})
                    </NTag>
                  </template>
                </div>
              </div>
            </div>
          </NScrollbar>
        </div>
      </NTabPane>

      <!-- Tab 2: Cross-Task Data Reuse -->
      <NTabPane name="reuse" tab="跨任务数据复用（Data Reuse）">
        <div class="space-y-3.5 pt-2">
          <NAlert type="info" :bordered="false" class="text-xs rounded-xl">
            IRM 跨任务数据复用机制会检索目标任务邻近时空窗口内已通过审核的采集提交，一键复用即可零外业成本满足新任务需求。
          </NAlert>

          <div class="p-3.5 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2.5">
            <div class="grid grid-cols-1 md:grid-cols-12 gap-2.5 items-end">
              <div class="md:col-span-6">
                <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">选择待复用的目标任务</div>
                <NSelect
                  v-model:value="selectedTaskId"
                  size="small"
                  filterable
                  placeholder="请选择一个采集任务"
                  :options="taskOptions"
                />
              </div>
              <div class="md:col-span-3">
                <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">最大空间距离（米）</div>
                <NInputNumber
                  v-model:value="reuseMaxDistanceMeters"
                  size="small"
                  :min="10"
                  :max="5000"
                  :step="50"
                  class="w-full"
                />
              </div>
              <div class="md:col-span-3">
                <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">最大新鲜度（分钟）</div>
                <NInputNumber
                  v-model:value="reuseMaxAgeMinutes"
                  size="small"
                  :min="5"
                  :max="10080"
                  :step="15"
                  class="w-full"
                />
              </div>
            </div>

            <div class="flex flex-wrap items-center justify-between gap-2">
              <NInput
                v-model:value="reuseNote"
                size="tiny"
                class="flex-1 min-w-[220px]"
                placeholder="复用备注（写入复用提交审计记录）"
              />
              <NButton
                size="small"
                type="primary"
                secondary
                :loading="loadingCandidates"
                :disabled="!selectedTaskId"
                @click="queryReusableData"
              >
                <template #icon><Search class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                检索可复用结果
              </NButton>
            </div>
          </div>

          <div v-if="selectedTask" class="text-[11px] text-[var(--crowdos-text-muted)] flex flex-wrap items-center gap-2 px-0.5">
            <span>目标任务：<strong class="text-[var(--crowdos-text)]">{{ selectedTask.title }}</strong></span>
            <NTag size="tiny" :type="getTaskStatusMeta(selectedTask.status).type" round>
              {{ getTaskStatusMeta(selectedTask.status).label }}
            </NTag>
            <span class="crowdos-mono">
              已提交 {{ selectedTask.submissionCount }}/{{ selectedTask.minSubmissions }}
            </span>
          </div>

          <NEmpty
            v-if="!selectedTaskId"
            description="请先从上方下拉框选择一个任务"
            class="py-6"
          />
          <NEmpty
            v-else-if="hasQueriedReuse && !loadingCandidates && candidates.length === 0"
            description="当前时空窗口内暂无可复用的新鲜已审核提交（可尝试调大距离或时间窗口）"
            class="py-6"
          />
          <NScrollbar v-else class="max-h-[320px] pr-1">
            <div class="space-y-2.5">
              <div
                v-for="cand in candidates"
                :key="cand.sourceSubmissionId"
                class="p-3.5 rounded-2xl border border-emerald-500/30 bg-[var(--crowdos-surface)] flex flex-col sm:flex-row gap-3 items-start justify-between"
              >
                <div class="flex items-start gap-3 min-w-0 flex-1">
                  <img
                    v-if="cand.mediaId"
                    :src="crowdosApi.getMediaUrl(cand.mediaId)"
                    alt="可复用实景照片"
                    class="w-20 h-16 rounded-xl object-cover border border-[var(--crowdos-border)] shrink-0"
                  />
                  <div class="min-w-0 space-y-1">
                    <div class="flex items-center gap-1.5 flex-wrap">
                      <strong class="text-xs text-[var(--crowdos-text)]">
                        来源：{{ cand.sourceTaskTitle }}
                      </strong>
                      <NTag
                        size="tiny"
                        :type="getReviewStatusMeta(cand.reviewStatus).type"
                        :bordered="false"
                        round
                      >
                        {{ getReviewStatusMeta(cand.reviewStatus).label }}
                      </NTag>
                      <NTag
                        v-if="typeof cand.aiReviewScore === 'number'"
                        size="tiny"
                        type="info"
                        :bordered="false"
                      >
                        AI {{ cand.aiReviewScore }}分
                      </NTag>
                    </div>

                    <div class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)] flex flex-wrap gap-x-3 gap-y-0.5">
                      <span>距离 <strong class="text-emerald-600 dark:text-emerald-400">{{ formatMeters(cand.distanceMeters) }}</strong></span>
                      <span>新鲜度 <strong class="text-[var(--crowdos-accent)]">{{ Math.round(cand.ageMinutes) }} 分钟前</strong></span>
                      <span>采集员: {{ getWorkerName(cand.participantId) }}</span>
                    </div>

                    <div class="text-xs text-[var(--crowdos-text)] flex flex-wrap gap-2">
                      <span v-if="cand.numericValue != null" class="px-1.5 py-0.5 rounded bg-blue-500/10 crowdos-mono">
                        数值: {{ cand.numericValue }}
                      </span>
                      <span v-if="cand.categoryValue" class="px-1.5 py-0.5 rounded bg-amber-500/10">
                        分类: {{ cand.categoryValue }}
                      </span>
                      <span v-if="cand.payload" class="text-[var(--crowdos-text-muted)] break-all">
                        {{ cand.payload }}
                      </span>
                    </div>

                    <div
                      v-if="summarizeRecord(cand.formAnswers) || summarizeRecord(cand.sensorReadings)"
                      class="text-[11px] text-[var(--crowdos-text-muted)] break-all"
                    >
                      <span v-if="summarizeRecord(cand.formAnswers)">
                        表单: {{ summarizeRecord(cand.formAnswers) }}
                      </span>
                      <span v-if="summarizeRecord(cand.sensorReadings)" class="ml-2">
                        传感器: {{ summarizeRecord(cand.sensorReadings) }}
                      </span>
                    </div>
                  </div>
                </div>

                <NSpace align="center" class="shrink-0">
                  <NButton
                    size="small"
                    type="success"
                    :loading="reusingSubmissionId === cand.sourceSubmissionId"
                    @click="handleReuseCandidate(cand)"
                  >
                    <template #icon><Recycle class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                    一键复用此结果
                  </NButton>
                </NSpace>
              </div>
            </div>
          </NScrollbar>
        </div>
      </NTabPane>
    </NTabs>
  </NModal>
</template>
