<script setup lang="ts">
import { ref, watch } from 'vue'
import { NButton, NModal, NSpace, NTag } from 'naive-ui'
import { ExternalLink, ZoomIn, ZoomOut } from 'lucide-vue-next'
import type { PhotoPreviewPayload } from './opsContext'

const props = defineProps<{
  show: boolean
  photo: PhotoPreviewPayload | null
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const zoomed = ref(false)

watch(
  () => props.show,
  (open) => {
    if (!open) zoomed.value = false
  }
)
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    :title="props.photo?.title || '现场原图预览'"
    class="max-w-4xl w-[94vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <div v-if="props.photo" class="space-y-3">
      <div
        v-if="props.photo.subtitle || (props.photo.metaTags && props.photo.metaTags.length > 0)"
        class="flex flex-wrap items-center justify-between gap-2"
      >
        <span v-if="props.photo.subtitle" class="text-xs text-[var(--crowdos-text-muted)]">
          {{ props.photo.subtitle }}
        </span>
        <NSpace v-if="props.photo.metaTags && props.photo.metaTags.length > 0" :size="6">
          <NTag
            v-for="(tag, idx) in props.photo.metaTags"
            :key="idx"
            size="small"
            round
            :type="tag.type ?? 'default'"
            :bordered="false"
          >
            {{ tag.label }}
          </NTag>
        </NSpace>
      </div>

      <div
        class="rounded-2xl overflow-auto border border-[var(--crowdos-border)] bg-slate-950/95 flex items-center justify-center p-2.5"
        :class="zoomed ? 'max-h-[75vh]' : 'max-h-[68vh]'"
      >
        <img
          :src="props.photo.imageUrl"
          :alt="props.photo.title"
          class="rounded-xl transition-all duration-200 cursor-zoom-in select-none"
          :class="zoomed ? 'max-w-none cursor-zoom-out' : 'max-h-[64vh] max-w-full object-contain'"
          @click="zoomed = !zoomed"
        />
      </div>
    </div>

    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-2">
        <span class="text-xs text-[var(--crowdos-text-muted)]">提示：点击图片可切换「适合窗口 / 原始像素」缩放</span>
        <NSpace :size="8">
          <NButton size="small" secondary @click="zoomed = !zoomed">
            <template #icon>
              <ZoomOut v-if="zoomed" class="w-3.5 h-3.5" :stroke-width="1.8" />
              <ZoomIn v-else class="w-3.5 h-3.5" :stroke-width="1.8" />
            </template>
            {{ zoomed ? '适合窗口' : '查看 100% 原图' }}
          </NButton>
          <NButton
            v-if="props.photo?.imageUrl"
            size="small"
            type="info"
            secondary
            tag="a"
            :href="props.photo.imageUrl"
            target="_blank"
            rel="noopener"
          >
            <template #icon><ExternalLink class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            新窗口打开原图
          </NButton>
          <NButton size="small" type="primary" @click="emit('update:show', false)">
            关闭
          </NButton>
        </NSpace>
      </div>
    </template>
  </NModal>
</template>
