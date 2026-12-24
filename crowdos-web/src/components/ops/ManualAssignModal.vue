<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NCheckbox,
  NEmpty,
  NInput,
  NModal,
  NScrollbar,
  NSpace,
  NSwitch,
  NTag,
  useMessage
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { NODE_TYPE_LABELS, type LiveParticipantView, type LiveTaskView } from '@/types/crowdos'

const props = defineProps<{
  show: boolean
  task: LiveTaskView | null
  preselectedWorkerId?: string | null
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'assigned', task: LiveTaskView): void
}>()

const store = useAppStore()
const message = useMessage()

const selectedIds = ref<string[]>([])
const includeNonHuman = ref(false)
const forceAssign = ref(true)
const note = ref('')
const submitting = ref(false)

const candidateWorkers = computed<LiveParticipantView[]>(() => {
  const list = store.participants.filter((p) => (includeNonHuman.value ? true : p.kind === 'HUMAN'))
  return [...list].sort((a, b) => {
    // Online available humans first, then by distance to task
    const aAvail = a.status === 'AVAILABLE' ? 0 : 1
    const bAvail = b.status === 'AVAILABLE' ? 0 : 1
    if (aAvail !== bAvail) return aAvail - bAvail
    if (props.task) {
      const da = Math.hypot(a.x - props.task.x, a.y - props.task.y)
      const db = Math.hypot(b.x - props.task.x, b.y - props.task.y)
      return da - db
    }
    return b.credibility - a.credibility
  })
})

watch(
  () => [props.show, props.task?.id, props.preselectedWorkerId] as const,
  ([open, , preWorker]) => {
    if (open) {
      selectedIds.value = preWorker ? [preWorker] : []
      note.value = ''
      forceAssign.value = true
      includeNonHuman.value =
        store.humanWorkerCount === 0 && store.participants.length > 0
    }
  }
)

function distanceToTask(worker: LiveParticipantView): number {
  if (!props.task) return 0
  return Math.hypot(worker.x - props.task.x, worker.y - props.task.y)
}

function missingSkillsFor(worker: LiveParticipantView): string[] {
  if (!props.task || !props.task.requiredSkills?.length) return []
  const owned = new Set(worker.skills.map((s) => s.toLowerCase()))
  return props.task.requiredSkills.filter((req) => !owned.has(req.toLowerCase()))
}

function toggleSelect(workerId: string): void {
  const idx = selectedIds.value.indexOf(workerId)
  if (idx >= 0) {
    selectedIds.value.splice(idx, 1)
  } else {
    selectedIds.value.push(workerId)
  }
}

async function handleConfirmAssign(): Promise<void> {
  if (!props.task) return
  if (selectedIds.value.length === 0) {
    message.warning('请至少选择 1 位在线采集员')
    return
  }
  submitting.value = true
  try {
    const updated = await crowdosApi.manualAssign(props.task.id, {
      participantIds: [...selectedIds.value],
      force: forceAssign.value,
      note: note.value.trim() || undefined
    })
    await store.refreshSnapshot()
    message.success(`已将任务「${updated.title}」手动指派给 ${selectedIds.value.length} 位采集员`)
    emit('assigned', updated)
    emit('update:show', false)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '手动指派失败')
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="👤 手动指派给指定真人"
    class="max-w-xl w-[94vw]"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <div v-if="props.task" class="space-y-3.5">
      <!-- Task Brief -->
      <div class="p-3 rounded-xl border border-sky-200/80 dark:border-sky-800/60 bg-sky-50/70 dark:bg-sky-950/30">
        <div class="flex items-start justify-between gap-2">
          <div>
            <div class="font-semibold text-sm text-slate-900 dark:text-slate-100">
              {{ props.task.title }}
            </div>
            <div class="text-xs text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5">
              {{ props.task.id }} · 坐标 ({{ props.task.x.toFixed(1) }}, {{ props.task.y.toFixed(1) }}) · 半径 R={{ props.task.radius }} · 奖励池 ¥{{ props.task.rewardPool }}
            </div>
          </div>
          <NTag size="small" type="info" round :bordered="false">
            已指派 {{ props.task.assignedParticipantIds.length }} 人
          </NTag>
        </div>
        <div v-if="props.task.requiredSkills.length > 0" class="mt-2 flex flex-wrap items-center gap-1">
          <span class="text-[11px] text-slate-500">技能标签：</span>
          <NTag
            v-for="sk in props.task.requiredSkills"
            :key="sk"
            size="tiny"
            :bordered="false"
            type="info"
          >
            #{{ sk }}
          </NTag>
        </div>
      </div>

      <!-- Filter & Force Controls -->
      <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
        <span class="font-medium text-slate-700 dark:text-slate-200">
          勾选接收任务的真人（已选 {{ selectedIds.length }} 人）
        </span>
        <NSpace align="center" :size="12">
          <label class="inline-flex items-center gap-1.5 cursor-pointer text-slate-500 dark:text-slate-400">
            <NSwitch v-model:value="includeNonHuman" size="small" />
            <span>含其他在线节点</span>
          </label>
        </NSpace>
      </div>

      <!-- Worker Selection List -->
      <NScrollbar class="max-h-72 pr-1">
        <NEmpty
          v-if="candidateWorkers.length === 0"
          description="当前暂无在线真人，请先点击顶部「📷 扫码邀请真人」让成员手机上线"
          class="py-6"
        />
        <div v-else class="space-y-2">
          <div
            v-for="worker in candidateWorkers"
            :key="worker.id"
            class="p-2.5 rounded-xl border transition-colors cursor-pointer"
            :class="
              selectedIds.includes(worker.id)
                ? 'border-sky-500 bg-sky-50/70 dark:bg-sky-950/35'
                : 'border-slate-200 dark:border-slate-700/80 hover:border-sky-400/70 bg-white/70 dark:bg-slate-800/40'
            "
            @click="toggleSelect(worker.id)"
          >
            <div class="flex items-start justify-between gap-2">
              <div class="flex items-start gap-2.5">
                <NCheckbox
                  :checked="selectedIds.includes(worker.id)"
                  class="mt-0.5"
                  @click.stop
                  @update:checked="() => toggleSelect(worker.id)"
                />
                <div>
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <span>{{ NODE_TYPE_LABELS[worker.nodeType]?.icon ?? '🚶' }}</span>
                    <strong class="text-sm">{{ worker.name }}</strong>
                    <NTag
                      size="tiny"
                      :type="worker.kind === 'HUMAN' ? 'success' : 'default'"
                      :bordered="false"
                    >
                      {{ worker.kind === 'HUMAN' ? '真人' : '模拟' }}
                    </NTag>
                    <NTag
                      size="tiny"
                      :type="
                        worker.status === 'AVAILABLE'
                          ? 'success'
                          : worker.status === 'BUSY'
                            ? 'warning'
                            : 'default'
                      "
                      round
                    >
                      {{
                        worker.status === 'AVAILABLE'
                          ? '接单中'
                          : worker.status === 'BUSY'
                            ? '忙碌'
                            : '离线'
                      }}
                    </NTag>
                    <NTag
                      v-if="props.task.assignedParticipantIds.includes(worker.id)"
                      size="tiny"
                      type="info"
                      :bordered="false"
                    >
                      已在名单中
                    </NTag>
                  </div>

                  <div class="mt-1 text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono flex flex-wrap gap-2.5">
                    <span>距任务点 {{ distanceToTask(worker).toFixed(1) }}</span>
                    <span>信誉 {{ worker.credibility }}</span>
                    <span>当前手头 {{ worker.assignedTaskIds.length }} 单</span>
                  </div>

                  <div
                    v-if="missingSkillsFor(worker).length > 0 || distanceToTask(worker) > props.task.radius"
                    class="mt-1 flex flex-wrap gap-1.5"
                  >
                    <NTag
                      v-if="missingSkillsFor(worker).length > 0"
                      size="tiny"
                      type="warning"
                      :bordered="false"
                    >
                      缺少技能：{{ missingSkillsFor(worker).map((s) => `#${s}`).join(', ') }}
                    </NTag>
                    <NTag
                      v-if="distanceToTask(worker) > props.task.radius"
                      size="tiny"
                      type="warning"
                      :bordered="false"
                    >
                      当前超出覆盖半径 R={{ props.task.radius }}
                    </NTag>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </NScrollbar>

      <!-- Force toggle & Optional Note -->
      <div class="space-y-2.5 pt-2 border-t border-slate-200 dark:border-slate-700/70">
        <div class="flex items-center justify-between gap-2 text-xs">
          <div>
            <div class="font-medium text-slate-700 dark:text-slate-200">
              强制指派（推荐）
            </div>
            <div class="text-[11px] text-slate-500 dark:text-slate-400">
              允许忽略技能标签、覆盖半径或可靠度阈值，直接下发到该工人手机端待确认列表
            </div>
          </div>
          <NSwitch v-model:value="forceAssign" size="small" />
        </div>

        <NInput
          v-model:value="note"
          size="small"
          placeholder="可选：给采集员的补充提示（如：请到图书馆正门台阶处拍摄）"
        />

        <NAlert v-if="!forceAssign" type="warning" :bordered="false" class="text-xs">
          已关闭强制指派：若选中工人缺少技能或超出范围，后端将拦截此次指派。
        </NAlert>
      </div>
    </div>

    <template #footer>
      <NSpace justify="end">
        <NButton size="small" @click="emit('update:show', false)">取消</NButton>
        <NButton
          size="small"
          type="primary"
          :disabled="selectedIds.length === 0"
          :loading="submitting"
          @click="handleConfirmAssign"
        >
          ✅ 确认指派 ({{ selectedIds.length }})
        </NButton>
      </NSpace>
    </template>
  </NModal>
</template>
