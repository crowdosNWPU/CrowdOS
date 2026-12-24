<script setup lang="ts">
import { computed, ref } from 'vue'
import { NButton, NCard, NEmpty, NTag, useMessage } from 'naive-ui'
import { crowdosApi } from '@/api/client'
import type { CampusKey, LiveParticipantView, LiveTaskView } from '@/types/crowdos'
import {
  computeCanvasDistance,
  formatDistanceLabel,
  getSkillShortDisplay,
  getVerificationModeBadge
} from './workerUtils'

const props = defineProps<{
  worker: LiveParticipantView | null
  tasks: LiveTaskView[]
  campus: CampusKey
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'claimed', task: LiveTaskView): void
  (e: 'need-login'): void
}>()

const message = useMessage()
const claimingTaskId = ref<string | null>(null)
const sortMode = ref<'nearest' | 'reward' | 'matched'>('nearest')

interface OpenTaskCardModel {
  task: LiveTaskView
  distanceUnits: number | null
  inRadius: boolean
  matchedSkills: string[]
  missingSkills: string[]
  allSkillsMatched: boolean
  verificationBadge: ReturnType<typeof getVerificationModeBadge>
}

const openTaskRows = computed<OpenTaskCardModel[]>(() => {
  const workerSkills = new Set((props.worker?.skills ?? []).map((s) => s.trim().toLowerCase()))

  const rows = props.tasks.map((task) => {
    const reqSkills = task.requiredSkills ?? []
    const matchedSkills: string[] = []
    const missingSkills: string[] = []
    for (const sk of reqSkills) {
      if (workerSkills.has(sk.trim().toLowerCase())) {
        matchedSkills.push(sk)
      } else {
        missingSkills.push(sk)
      }
    }
    const distanceUnits = props.worker
      ? computeCanvasDistance(props.worker.x, props.worker.y, task.x, task.y)
      : null
    const inRadius = distanceUnits !== null ? distanceUnits <= (task.radius || 0) : false

    return {
      task,
      distanceUnits,
      inRadius,
      matchedSkills,
      missingSkills,
      allSkillsMatched: missingSkills.length === 0,
      verificationBadge: getVerificationModeBadge(task.verificationMode)
    }
  })

  if (sortMode.value === 'reward') {
    return [...rows].sort((a, b) => (b.task.rewardPool || 0) - (a.task.rewardPool || 0))
  }
  if (sortMode.value === 'matched') {
    return [...rows].sort((a, b) => {
      if (a.allSkillsMatched !== b.allSkillsMatched) return a.allSkillsMatched ? -1 : 1
      return (a.distanceUnits ?? 999) - (b.distanceUnits ?? 999)
    })
  }
  return [...rows].sort((a, b) => (a.distanceUnits ?? 999) - (b.distanceUnits ?? 999))
})

async function handleClaim(task: LiveTaskView): Promise<void> {
  if (!props.worker) {
    message.warning('请先在上方完成注册上线，即可一键抢单！')
    emit('need-login')
    return
  }
  claimingTaskId.value = task.id
  try {
    const claimed = await crowdosApi.claimTask(task.id, { participantId: props.worker.id })
    message.success(`⚡ 抢单成功！「${claimed.title || task.title}」已移入「我的任务」`)
    emit('claimed', claimed)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '抢单失败，请稍后重试')
  } finally {
    claimingTaskId.value = null
  }
}
</script>

<template>
  <div class="space-y-3">
    <!-- Sort & Refresh Toolbar -->
    <div class="flex flex-wrap items-center justify-between gap-2">
      <div class="flex items-center gap-1.5">
        <NButton
          size="tiny"
          :type="sortMode === 'nearest' ? 'primary' : 'default'"
          :secondary="sortMode !== 'nearest'"
          @click="sortMode = 'nearest'"
        >
          📍 距离最近
        </NButton>
        <NButton
          size="tiny"
          :type="sortMode === 'matched' ? 'primary' : 'default'"
          :secondary="sortMode !== 'matched'"
          @click="sortMode = 'matched'"
        >
          ✨ 技能优先
        </NButton>
        <NButton
          size="tiny"
          :type="sortMode === 'reward' ? 'primary' : 'default'"
          :secondary="sortMode !== 'reward'"
          @click="sortMode = 'reward'"
        >
          💰 奖励最高
        </NButton>
      </div>
      <NButton size="tiny" quaternary :loading="loading" @click="emit('refresh')">
        ↻ 刷新大厅
      </NButton>
    </div>

    <!-- Empty Hall -->
    <NCard v-if="openTaskRows.length === 0" size="small" class="rounded-2xl">
      <NEmpty
        description="公开大厅暂无可抢任务：管理员发布允许抢单的实景任务后将立刻出现在这里"
        class="py-6"
      />
    </NCard>

    <!-- Open Claimable Task Cards -->
    <div v-else class="space-y-3">
      <NCard
        v-for="row in openTaskRows"
        :key="row.task.id"
        size="small"
        class="rounded-2xl shadow-sm border-slate-200/90 dark:border-slate-700/80"
      >
        <div class="space-y-2.5">
          <!-- Header -->
          <div class="flex items-start justify-between gap-2">
            <div class="min-w-0">
              <div class="flex items-center gap-1.5 flex-wrap">
                <strong class="text-sm sm:text-base text-slate-900 dark:text-slate-100 break-words">
                  {{ row.task.title }}
                </strong>
                <NTag size="tiny" round :type="row.verificationBadge.type" :bordered="false">
                  {{ row.verificationBadge.label }}
                </NTag>
              </div>
              <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono mt-0.5">
                {{ row.task.id }}
                <span v-if="row.task.description"> · {{ row.task.description }}</span>
              </div>
            </div>

            <div class="shrink-0 text-right">
              <div class="text-base font-bold crowdos-mono text-amber-500">
                ¥{{ row.task.rewardPool }}
              </div>
              <div class="text-[10px] text-slate-400">任务奖励池</div>
            </div>
          </div>

          <!-- Location & Distance -->
          <div class="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs">
            <span class="crowdos-mono text-slate-600 dark:text-slate-300">
              📍 ({{ row.task.x.toFixed(1) }}, {{ row.task.y.toFixed(1) }}) · 半径 {{ row.task.radius }}
            </span>
            <span
              v-if="row.distanceUnits !== null"
              class="crowdos-mono font-medium"
              :class="row.inRadius ? 'text-emerald-600 dark:text-emerald-400' : 'text-amber-600 dark:text-amber-400'"
            >
              距你 {{ formatDistanceLabel(row.distanceUnits, campus) }}
              {{ row.inRadius ? '· 在范围内' : '' }}
            </span>
          </div>

          <!-- Required Skills: Matched vs Missing Highlighting -->
          <div class="space-y-1">
            <div v-if="!row.task.requiredSkills?.length" class="text-[11px] text-emerald-600 dark:text-emerald-400">
              ✨ 不限技能要求，所有采集员均可直接抢单
            </div>
            <div v-else class="flex flex-wrap items-center gap-1.5">
              <NTag
                v-for="sk in row.matchedSkills"
                :key="`m-${sk}`"
                size="tiny"
                round
                type="success"
              >
                ✓ {{ getSkillShortDisplay(sk) }}
              </NTag>
              <NTag
                v-for="sk in row.missingSkills"
                :key="`x-${sk}`"
                size="tiny"
                round
                :type="worker ? 'warning' : 'default'"
              >
                {{ worker ? '缺' : '#' }} {{ getSkillShortDisplay(sk) }}
              </NTag>
            </div>
            <div
              v-if="worker && row.missingSkills.length > 0"
              class="text-[11px] text-amber-600 dark:text-amber-400"
            >
              提示：你的档案暂未勾选以上黄色技能（可在上方「✏️ 资料」中随时补充）
            </div>
          </div>

          <!-- Footer + 1-Tap Claim Button -->
          <div class="flex items-center justify-between gap-2 pt-1 border-t border-slate-100 dark:border-slate-800">
            <div class="text-[11px] text-slate-500 dark:text-slate-400 crowdos-mono">
              已接 {{ row.task.assignedParticipantIds?.length ?? 0 }} 人 · 提交
              {{ row.task.submissionCount }}/{{ row.task.minSubmissions }}
            </div>
            <NButton
              type="primary"
              size="small"
              :loading="claimingTaskId === row.task.id"
              @click="handleClaim(row.task)"
            >
              ⚡ 立即抢单
            </NButton>
          </div>
        </div>
      </NCard>
    </div>
  </div>
</template>
