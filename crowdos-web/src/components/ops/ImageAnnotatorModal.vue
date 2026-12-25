<script setup lang="ts">
import { computed, ref } from 'vue'
import { NButton, NModal, NSpace, NTag } from 'naive-ui'
import { Crosshair, Save } from 'lucide-vue-next'
import { useAppStore } from '@/stores/app'
import type { TaskSubmission } from '@/types/crowdos'
import ImageAnnotatorCanvas from './ImageAnnotatorCanvas.vue'

const props = defineProps<{
  show: boolean
  taskId: string
  submission: TaskSubmission | null
  imageUrl: string | null
  suggestedLabels?: string[]
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'saved', submission: TaskSubmission): void
}>()

const store = useAppStore()
const canvasCompRef = ref<InstanceType<typeof ImageAnnotatorCanvas> | null>(null)

const reviewerName = computed<string>(
  () => store.currentUser?.displayName || store.currentUser?.username || '管理员'
)

const boxCount = computed<number>(() => canvasCompRef.value?.boxCount ?? 0)
const saving = computed<boolean>(() => Boolean(canvasCompRef.value?.saving))
const naturalSize = computed(() => canvasCompRef.value?.naturalSize ?? { width: 0, height: 0 })

function handleSaved(updated: TaskSubmission): void {
  emit('saved', updated)
  emit('update:show', false)
}

function triggerSave(): void {
  void canvasCompRef.value?.save()
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    class="max-w-5xl w-[96vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <template #header>
      <div class="flex items-center justify-between gap-2 flex-wrap pr-4">
        <div class="flex items-center gap-2 flex-wrap">
          <Crosshair class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
          <span class="font-semibold text-sm sm:text-base text-[var(--crowdos-text)]">
            2D 目标检测框选标注 (Canvas 2D)
          </span>
          <NTag size="tiny" type="info" round :bordered="false" class="crowdos-mono">
            {{ props.taskId }}
          </NTag>
          <NTag size="tiny" type="success" round :bordered="false">
            已标 {{ boxCount }} 框
          </NTag>
          <span
            v-if="naturalSize.width > 0"
            class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono"
          >
            {{ naturalSize.width }}×{{ naturalSize.height }} px
          </span>
        </div>
        <span class="text-[11px] text-[var(--crowdos-text-muted)] hidden sm:inline">
          按住鼠标/触控拖拽拉框 · Ctrl+Z 撤销 · 自动归一化为 YOLO/COCO 坐标
        </span>
      </div>
    </template>

    <ImageAnnotatorCanvas
      ref="canvasCompRef"
      :task-id="props.taskId"
      :submission="props.submission"
      :image-url="props.imageUrl"
      :suggested-labels="props.suggestedLabels"
      :compact="false"
      :enable-keyboard="props.show"
      @saved="handleSaved"
    />

    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="text-xs text-[var(--crowdos-text-muted)]">
          标注人：<strong class="text-[var(--crowdos-text)]">{{ reviewerName }}</strong>
          <span v-if="props.submission?.submissionId" class="ml-2 crowdos-mono text-[11px]">
            提交 {{ props.submission.submissionId }}
          </span>
        </div>
        <NSpace :size="8">
          <NButton size="small" secondary @click="emit('update:show', false)">取消</NButton>
          <NButton
            size="small"
            type="primary"
            :loading="saving"
            :disabled="!props.submission?.submissionId"
            @click="triggerSave"
          >
            <template #icon><Save class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            保存标注 ({{ boxCount }})
          </NButton>
        </NSpace>
      </div>
    </template>
  </NModal>
</template>
