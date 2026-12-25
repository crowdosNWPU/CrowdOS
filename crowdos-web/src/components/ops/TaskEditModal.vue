<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NDynamicTags,
  NInput,
  NInputNumber,
  NModal,
  NSelect,
  NSpace,
  NSwitch,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { Crosshair, MapPin, Pencil, Save, ShieldCheck } from 'lucide-vue-next'
import { useAppStore } from '@/stores/app'
import type {
  LiveTaskView,
  UpdateTaskRequest,
  VerificationMode,
  WorkerTier
} from '@/types/crowdos'
import {
  PRESET_SKILL_KEYS,
  SKILL_CATALOG,
  formatSkillLabel,
  useI18n
} from '@/utils/i18n'
import { normalizeVerificationMode, normalizeWorkerTier } from './opsContext'

const props = defineProps<{
  show: boolean
  task: LiveTaskView | null
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'updated', task: LiveTaskView): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const saving = ref(false)
const customSkillInput = ref('')

const ANNOTATION_LABEL_PRESETS = computed(() => [
  { name: t('路面病害', 'Road Defects'), labels: ['Crack', 'Pothole', 'Sign', 'Manhole'] },
  { name: t('校园巡检', 'Campus Patrol'), labels: ['Trash', 'Obstacle', 'Lamp', 'Bike'] },
  { name: t('交通目标', 'Traffic'), labels: ['Vehicle', 'Person', 'Sign', 'Cone'] }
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

const form = reactive({
  title: '',
  description: '',
  latitude: 34.032,
  longitude: 108.765,
  geofenceMeters: 150,
  rewardPool: 30,
  minSubmissions: 1,
  slaMinutes: null as number | null,
  verificationMode: 'MANUAL_REVIEW' as VerificationMode,
  minWorkerTier: 'TRAINEE' as WorkerTier,
  openForClaim: true,
  requireWatermark: false,
  requireSecondReview: false,
  requiredSkills: [] as string[],
  annotationLabels: [] as string[]
})

const isEditBlocked = computed<boolean>(() => {
  if (!props.task) return true
  return Boolean(props.task.settled || props.task.status === 'COMPLETED')
})

function syncFromTask(task: LiveTaskView | null): void {
  if (!task) return
  form.title = task.title ?? ''
  form.description = task.description ?? ''
  form.latitude =
    typeof task.latitude === 'number' && Number.isFinite(task.latitude)
      ? Number(task.latitude.toFixed(6))
      : 34.032
  form.longitude =
    typeof task.longitude === 'number' && Number.isFinite(task.longitude)
      ? Number(task.longitude.toFixed(6))
      : 108.765
  form.geofenceMeters =
    typeof task.geofenceMeters === 'number' && task.geofenceMeters > 0
      ? Math.round(task.geofenceMeters)
      : 150
  form.rewardPool = typeof task.rewardPool === 'number' ? task.rewardPool : 30
  form.minSubmissions = typeof task.minSubmissions === 'number' && task.minSubmissions > 0 ? task.minSubmissions : 1
  form.slaMinutes =
    typeof task.slaMinutes === 'number' && task.slaMinutes > 0 ? task.slaMinutes : null
  form.verificationMode = normalizeVerificationMode(task.verificationMode)
  form.minWorkerTier = normalizeWorkerTier(task.minWorkerTier)
  form.openForClaim = Boolean(task.openForClaim)
  form.requireWatermark = Boolean(task.requireWatermark)
  form.requireSecondReview = Boolean(task.requireSecondReview)
  form.requiredSkills = Array.isArray(task.requiredSkills) ? [...task.requiredSkills] : []
  form.annotationLabels = Array.isArray(task.annotationLabels) ? [...task.annotationLabels] : []
  customSkillInput.value = ''
}

watch(
  () => [props.show, props.task] as const,
  ([visible, task]) => {
    if (visible && task) {
      syncFromTask(task)
    }
  },
  { immediate: true }
)

function toggleSkill(skill: string): void {
  const idx = form.requiredSkills.indexOf(skill)
  if (idx >= 0) {
    form.requiredSkills.splice(idx, 1)
  } else {
    form.requiredSkills.push(skill)
  }
}

function addCustomSkill(): void {
  const cleaned = customSkillInput.value.trim().replace(/^#/, '')
  if (!cleaned) return
  if (!form.requiredSkills.includes(cleaned)) {
    form.requiredSkills.push(cleaned)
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

async function handleSave(): Promise<void> {
  if (!props.task) return
  if (isEditBlocked.value) {
    message.warning(t('已结算或已完成的任务不可编辑', 'Settled or completed tasks cannot be edited'))
    return
  }
  const cleanTitle = form.title.trim()
  if (!cleanTitle) {
    message.warning(t('请填写任务标题', 'Please enter a task title'))
    return
  }

  saving.value = true
  try {
    const payload: UpdateTaskRequest = {
      title: cleanTitle,
      description: form.description.trim(),
      latitude: Number(form.latitude.toFixed(6)),
      longitude: Number(form.longitude.toFixed(6)),
      geofenceMeters: form.geofenceMeters,
      rewardPool: form.rewardPool,
      minSubmissions: form.minSubmissions,
      slaMinutes: form.slaMinutes ?? null,
      verificationMode: form.verificationMode,
      minWorkerTier: form.minWorkerTier,
      openForClaim: form.openForClaim,
      requireWatermark: form.requireWatermark,
      requireSecondReview: form.requireSecondReview,
      requiredSkills: [...form.requiredSkills],
      annotationLabels: form.annotationLabels
        .map((s) => s.trim())
        .filter((s) => s.length > 0)
    }
    const updated = await store.updateTask(props.task.id, payload)
    message.success(t(`任务「${updated.title}」已更新`, `Task "${updated.title}" updated`))
    emit('updated', updated)
    emit('update:show', false)
  } catch (err) {
    message.error(err instanceof Error ? err.message : t('更新任务失败', 'Failed to update task'))
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <NModal
    :show="show"
    preset="card"
    :bordered="false"
    class="max-w-2xl w-[94vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(val) => emit('update:show', val)"
  >
    <template #header>
      <div class="flex items-center gap-2 min-w-0">
        <div class="w-8 h-8 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] flex items-center justify-center shrink-0">
          <Pencil class="w-4 h-4" :stroke-width="1.9" />
        </div>
        <div class="min-w-0">
          <div class="text-sm font-semibold text-[var(--crowdos-text)] truncate">
            {{ t('在线编辑实景任务', 'Edit Field Task') }}
          </div>
          <div v-if="task" class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)] truncate">
            {{ task.id }} · {{ task.status }}
          </div>
        </div>
      </div>
    </template>

    <div v-if="task" class="space-y-4 max-h-[68vh] overflow-y-auto pr-1">
      <NAlert v-if="isEditBlocked" type="warning" class="rounded-xl text-xs">
        {{ t('该任务已结算或已完成，系统已锁定字段编辑以保护对账与审计一致性。', 'This task is already settled or completed and locked from editing to preserve audit integrity.') }}
      </NAlert>

      <!-- Title & Description -->
      <div class="space-y-2.5">
        <div class="space-y-1">
          <label class="text-xs font-medium text-[var(--crowdos-text-muted)]">
            {{ t('任务标题', 'Task Title') }} *
          </label>
          <NInput
            v-model:value="form.title"
            size="small"
            :disabled="isEditBlocked"
            :placeholder="t('请输入任务标题', 'Enter task title')"
          />
        </div>
        <div class="space-y-1">
          <label class="text-xs font-medium text-[var(--crowdos-text-muted)]">
            {{ t('采集说明与现场要求', 'Description & Field Instructions') }}
          </label>
          <NInput
            v-model:value="form.description"
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 4 }"
            size="small"
            :disabled="isEditBlocked"
            :placeholder="t('描述拍摄角度、注意事项或采集规范', 'Describe angles, notes, or field requirements')"
          />
        </div>
      </div>

      <!-- WGS84 Coordinates & Geofence -->
      <div class="p-3 rounded-xl bg-[var(--crowdos-surface-muted)]/60 border border-[var(--crowdos-border)] space-y-2">
        <div class="flex items-center gap-1.5 text-xs font-medium text-[var(--crowdos-text)]">
          <MapPin class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
          <span>{{ t('目标坐标与电子围栏 (WGS84)', 'Target Coordinates & Geofence (WGS84)') }}</span>
        </div>
        <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
          <div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('纬度 Latitude', 'Latitude') }}</div>
            <NInputNumber
              v-model:value="form.latitude"
              size="small"
              :show-button="false"
              :min="-90"
              :max="90"
              :step="0.0001"
              :precision="6"
              :disabled="isEditBlocked"
              class="w-full"
            />
          </div>
          <div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('经度 Longitude', 'Longitude') }}</div>
            <NInputNumber
              v-model:value="form.longitude"
              size="small"
              :show-button="false"
              :min="-180"
              :max="180"
              :step="0.0001"
              :precision="6"
              :disabled="isEditBlocked"
              class="w-full"
            />
          </div>
          <div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('围栏半径 (m)', 'Geofence (m)') }}</div>
            <NInputNumber
              v-model:value="form.geofenceMeters"
              size="small"
              :show-button="false"
              :min="10"
              :max="50000"
              :step="10"
              :disabled="isEditBlocked"
              class="w-full"
            />
          </div>
        </div>
      </div>

      <!-- Reward, Min Submissions & SLA -->
      <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
        <div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('奖励池 (¥)', 'Reward Pool (¥)') }}</div>
          <NInputNumber
            v-model:value="form.rewardPool"
            size="small"
            :show-button="false"
            :min="0"
            :step="10"
            :disabled="isEditBlocked"
            class="w-full"
          />
        </div>
        <div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('期望份数', 'Min Submissions') }}</div>
          <NInputNumber
            v-model:value="form.minSubmissions"
            size="small"
            :show-button="false"
            :min="1"
            :max="30"
            :disabled="isEditBlocked"
            class="w-full"
          />
        </div>
        <div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-0.5">{{ t('SLA 超时分钟', 'SLA Timeout (min)') }}</div>
          <NInputNumber
            v-model:value="form.slaMinutes"
            size="small"
            :show-button="false"
            :min="1"
            :max="10080"
            clearable
            :disabled="isEditBlocked"
            :placeholder="t('不限时', 'No limit')"
            class="w-full"
          />
        </div>
      </div>

      <!-- Verification Mode & Worker Tier -->
      <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
        <div class="space-y-1">
          <div class="text-[11px] text-[var(--crowdos-text-muted)] font-medium">{{ t('验收方式', 'Verification Mode') }}</div>
          <NSelect
            v-model:value="form.verificationMode"
            :options="verificationModeOptions"
            size="small"
            :disabled="isEditBlocked"
          />
        </div>
        <div class="space-y-1">
          <div class="text-[11px] text-[var(--crowdos-text-muted)] font-medium">{{ t('工人准入等级', 'Min Worker Tier') }}</div>
          <NSelect
            v-model:value="form.minWorkerTier"
            :options="workerTierOptions"
            size="small"
            :disabled="isEditBlocked"
          />
        </div>
      </div>

      <!-- Switches: Open for Claim, Watermark, Dual-Stage Review -->
      <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
        <label class="p-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] flex items-center justify-between gap-2 cursor-pointer text-xs">
          <span class="text-[var(--crowdos-text)]">{{ t('公开大厅抢单', 'Open Hall Claim') }}</span>
          <NSwitch v-model:value="form.openForClaim" size="small" :disabled="isEditBlocked" />
        </label>
        <label class="p-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] flex items-center justify-between gap-2 cursor-pointer text-xs">
          <span class="text-[var(--crowdos-text)]">{{ t('防伪水印', 'Field Watermark') }}</span>
          <NSwitch v-model:value="form.requireWatermark" size="small" :disabled="isEditBlocked" />
        </label>
        <label class="p-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] flex items-center justify-between gap-2 cursor-pointer text-xs">
          <span class="inline-flex items-center gap-1 text-[var(--crowdos-text)]">
            <ShieldCheck class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
            {{ t('双级复核', 'Dual Review') }}
          </span>
          <NSwitch v-model:value="form.requireSecondReview" size="small" :disabled="isEditBlocked" />
        </label>
      </div>

      <!-- Bilingual Skill Chips -->
      <div class="space-y-1.5">
        <div class="flex items-center justify-between text-xs text-[var(--crowdos-text-muted)]">
          <span>{{ t('技能要求（可留空）', 'Required Skills (Optional)') }}</span>
          <span
            v-if="form.requiredSkills.length > 0 && !isEditBlocked"
            class="cursor-pointer text-[var(--crowdos-accent)] hover:underline"
            @click="form.requiredSkills = []"
          >
            {{ t('清空', 'Clear') }}
          </span>
        </div>
        <div class="flex flex-wrap gap-1.5">
          <NTag
            v-for="item in SKILL_CATALOG"
            :key="item.key"
            size="small"
            checkable
            :disabled="isEditBlocked"
            :checked="form.requiredSkills.includes(item.key)"
            @update:checked="() => !isEditBlocked && toggleSkill(item.key)"
          >
            {{ formatSkillLabel(item.key) }}
          </NTag>
          <NTag
            v-for="extra in form.requiredSkills.filter((s) => !PRESET_SKILL_KEYS.includes(s.toLowerCase()))"
            :key="extra"
            size="small"
            type="info"
            :closable="!isEditBlocked"
            @close="toggleSkill(extra)"
          >
            {{ formatSkillLabel(extra) }}
          </NTag>
        </div>
        <div class="flex items-center gap-1.5">
          <NInput
            v-model:value="customSkillInput"
            size="tiny"
            :disabled="isEditBlocked"
            :placeholder="t('输入自定义技能回车添加', 'Custom skill + Enter')"
            @keyup.enter="addCustomSkill"
          />
          <NButton size="tiny" secondary :disabled="isEditBlocked" @click="addCustomSkill">
            {{ t('添加', 'Add') }}
          </NButton>
        </div>
      </div>

      <!-- 2D Annotation Labels -->
      <div class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-2">
        <div class="flex flex-wrap items-center justify-between gap-1 text-xs text-[var(--crowdos-text-muted)]">
          <span class="inline-flex items-center gap-1.5 font-medium text-[var(--crowdos-text)]">
            <Crosshair class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
            {{ t('2D 标注类别（可选）', '2D Annotation Classes (Optional)') }}
          </span>
          <div v-if="!isEditBlocked" class="flex flex-wrap items-center gap-1">
            <button
              v-for="preset in ANNOTATION_LABEL_PRESETS"
              :key="preset.name"
              type="button"
              class="px-2 py-0.5 text-[10px] rounded-md border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] hover:border-blue-500/50 hover:text-[var(--crowdos-accent)] transition-colors cursor-pointer"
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
        <NDynamicTags v-model:value="form.annotationLabels" size="small" :disabled="isEditBlocked" />
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-end gap-2">
        <NSpace :size="8">
          <NButton size="small" quaternary @click="emit('update:show', false)">
            {{ t('取消', 'Cancel') }}
          </NButton>
          <NButton
            size="small"
            type="primary"
            :loading="saving"
            :disabled="isEditBlocked"
            @click="handleSave"
          >
            <template #icon><Save class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
            {{ t('保存修改', 'Save Changes') }}
          </NButton>
        </NSpace>
      </div>
    </template>
  </NModal>
</template>
