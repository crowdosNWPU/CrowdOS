<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref, watch, type Component } from 'vue'

export interface SegmentedOption {
  value: string
  label: string
  badge?: number | string | null
  icon?: Component
  ariaLabel?: string
}

const props = withDefaults(
  defineProps<{
    modelValue: string
    options: SegmentedOption[]
    size?: 'sm' | 'md'
    block?: boolean
    ariaLabel?: string
  }>(),
  {
    size: 'md',
    block: false,
    ariaLabel: '视图切换'
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
}>()

const containerRef = ref<HTMLElement | null>(null)
const pillLeft = ref(3)
const pillWidth = ref(0)
const pillReady = ref(false)
let resizeObserver: ResizeObserver | null = null

function updateIndicator(): void {
  const container = containerRef.value
  if (!container) return
  const activeBtn = container.querySelector<HTMLButtonElement>('[data-active="true"]')
  if (!activeBtn) return
  pillLeft.value = activeBtn.offsetLeft
  pillWidth.value = activeBtn.offsetWidth
  pillReady.value = true
}

function handleSelect(val: string): void {
  if (val !== props.modelValue) {
    emit('update:modelValue', val)
  }
}

watch(
  () => [props.modelValue, props.options.length],
  () => {
    void nextTick(updateIndicator)
  },
  { flush: 'post' }
)

onMounted(() => {
  void nextTick(updateIndicator)
  if (typeof ResizeObserver !== 'undefined' && containerRef.value) {
    resizeObserver = new ResizeObserver(() => updateIndicator())
    resizeObserver.observe(containerRef.value)
  }
})

onBeforeUnmount(() => {
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
})
</script>

<template>
  <div
    ref="containerRef"
    role="tablist"
    :aria-label="ariaLabel"
    class="relative inline-flex items-center p-[3px] rounded-xl border select-none"
    :class="[
      block ? 'w-full' : 'w-auto',
      'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)]'
    ]"
  >
    <div
      v-if="pillReady && pillWidth > 0"
      aria-hidden="true"
      class="absolute top-[3px] bottom-[3px] left-0 rounded-[9px] bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] shadow-sm pointer-events-none"
      :style="{
        width: `${pillWidth}px`,
        transform: `translateX(${pillLeft}px)`,
        transition: 'transform 280ms var(--crowdos-ease-spring), width 280ms var(--crowdos-ease-spring)'
      }"
    />

    <button
      v-for="opt in options"
      :key="opt.value"
      type="button"
      role="tab"
      :aria-selected="modelValue === opt.value"
      :aria-label="opt.ariaLabel || opt.label"
      :data-active="modelValue === opt.value ? 'true' : 'false'"
      class="relative z-10 inline-flex items-center justify-center gap-1.5 rounded-[9px] border-0 bg-transparent cursor-pointer whitespace-nowrap transition-colors duration-200 focus:outline-none"
      :class="[
        block ? 'flex-1' : '',
        size === 'sm' ? 'px-2.5 py-1 text-xs' : 'px-3.5 py-1.5 text-[13px]',
        modelValue === opt.value
          ? 'text-[var(--crowdos-text)] font-semibold'
          : 'text-[var(--crowdos-text-muted)] font-medium hover:text-[var(--crowdos-text)]'
      ]"
      @click="handleSelect(opt.value)"
    >
      <component :is="opt.icon" v-if="opt.icon" class="w-3.5 h-3.5 shrink-0" :stroke-width="1.85" />
      <span>{{ opt.label }}</span>
      <span
        v-if="opt.badge !== undefined && opt.badge !== null && Number(opt.badge) > 0"
        class="ml-0.5 px-1.5 py-[1px] rounded-full text-[11px] font-semibold crowdos-mono leading-tight"
        :class="
          modelValue === opt.value
            ? 'bg-blue-500/15 text-blue-600 dark:text-blue-400'
            : 'bg-slate-200/80 dark:bg-slate-700/70 text-slate-600 dark:text-slate-300'
        "
      >
        {{ opt.badge }}
      </span>
    </button>
  </div>
</template>
