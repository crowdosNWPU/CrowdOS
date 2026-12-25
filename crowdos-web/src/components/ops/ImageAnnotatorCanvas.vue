<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { NButton, NEmpty, NInput, NScrollbar, NSpace, useMessage } from 'naive-ui'
import {
  Crosshair,
  Expand,
  Layers,
  Maximize2,
  Plus,
  Save,
  Trash2,
  Undo2,
  X
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { AnnotationBox, TaskSubmission } from '@/types/crowdos'

const props = withDefaults(
  defineProps<{
    taskId: string
    submission: TaskSubmission | null
    imageUrl: string | null
    suggestedLabels?: string[]
    compact?: boolean
    enableKeyboard?: boolean
    showFullscreenTrigger?: boolean
  }>(),
  {
    suggestedLabels: () => [],
    compact: false,
    enableKeyboard: true,
    showFullscreenTrigger: false
  }
)

const emit = defineEmits<{
  (e: 'saved', submission: TaskSubmission): void
  (e: 'open-lightbox'): void
  (e: 'open-fullscreen'): void
}>()

const store = useAppStore()
const message = useMessage()

const DEFAULT_LABELS = ['Crack', 'Sign', 'Pothole', 'Object']
const LABEL_PALETTE = [
  '#2563eb',
  '#e11d48',
  '#059669',
  '#d97706',
  '#7c3aed',
  '#0891b2',
  '#db2777',
  '#65a30d',
  '#ea580c',
  '#4f46e5'
]

const imageRef = ref<HTMLImageElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)

const boxes = ref<AnnotationBox[]>([])
const customLabels = ref<string[]>([])
const activeLabel = ref<string>('Crack')
const customLabelInput = ref<string>('')
const hoveredBoxId = ref<string | null>(null)
const saving = ref(false)
const dirty = ref(false)
const imageLoaded = ref(false)
const imageError = ref(false)
const naturalSize = ref<{ width: number; height: number }>({ width: 0, height: 0 })

// Interactive drag state (normalized [0, 1])
const isDrawing = ref(false)
const dragStart = ref<{ x: number; y: number } | null>(null)
const dragCurrent = ref<{ x: number; y: number } | null>(null)

let resizeObserver: ResizeObserver | null = null
let activeSubIdLoaded: string | null = null

const reviewerName = computed<string>(
  () => store.currentUser?.displayName || store.currentUser?.username || '管理员'
)

const availableLabels = computed<string[]>(() => {
  const seen = new Set<string>()
  const result: string[] = []
  const pushUnique = (raw?: string | null) => {
    const trimmed = (raw ?? '').trim()
    if (!trimmed || seen.has(trimmed)) return
    seen.add(trimmed)
    result.push(trimmed)
  }

  if (Array.isArray(props.suggestedLabels) && props.suggestedLabels.length > 0) {
    for (const lbl of props.suggestedLabels) pushUnique(lbl)
  } else {
    for (const lbl of DEFAULT_LABELS) pushUnique(lbl)
  }
  for (const lbl of customLabels.value) pushUnique(lbl)
  for (const box of boxes.value) pushUnique(box.label)

  if (result.length === 0) {
    result.push('Object')
  }
  return result
})

function hashString(text: string): number {
  let hash = 0
  for (let i = 0; i < text.length; i++) {
    hash = (hash * 31 + text.charCodeAt(i)) | 0
  }
  return Math.abs(hash)
}

function getColorForLabel(label: string): string {
  const trimmed = label.trim() || 'Object'
  const idx = availableLabels.value.indexOf(trimmed)
  if (idx >= 0) {
    return LABEL_PALETTE[idx % LABEL_PALETTE.length]
  }
  return LABEL_PALETTE[hashString(trimmed) % LABEL_PALETTE.length]
}

function hexToRgba(hex: string, alpha: number): string {
  const clean = hex.replace('#', '')
  if (clean.length !== 6) return `rgba(37, 99, 235, ${alpha})`
  const r = parseInt(clean.slice(0, 2), 16)
  const g = parseInt(clean.slice(2, 4), 16)
  const b = parseInt(clean.slice(4, 6), 16)
  return `rgba(${r}, ${g}, ${b}, ${alpha})`
}

function clamp01(v: number): number {
  if (!Number.isFinite(v)) return 0
  return Math.max(0, Math.min(1, v))
}

function round4(v: number): number {
  return Math.round(clamp01(v) * 10000) / 10000
}

function formatYoloCoords(box: AnnotationBox): string {
  const cx = clamp01(box.x + box.width / 2)
  const cy = clamp01(box.y + box.height / 2)
  const w = clamp01(box.width)
  const h = clamp01(box.height)
  return `cx=${cx.toFixed(3)}, cy=${cy.toFixed(3)}, w=${w.toFixed(3)}, h=${h.toFixed(3)}`
}

function cloneInitialBoxes(sub: TaskSubmission | null): AnnotationBox[] {
  if (!sub || !Array.isArray(sub.annotations)) return []
  return sub.annotations
    .filter((b): b is AnnotationBox => Boolean(b && typeof b === 'object'))
    .map((b, idx) => ({
      id: b.id || `box-init-${idx}-${Date.now()}`,
      label: String(b.label || 'Object').trim() || 'Object',
      x: round4(Number(b.x ?? 0)),
      y: round4(Number(b.y ?? 0)),
      width: round4(Number(b.width ?? 0)),
      height: round4(Number(b.height ?? 0)),
      confidence: b.confidence ?? 1.0,
      annotatedBy: b.annotatedBy ?? null,
      annotatedAt: b.annotatedAt ?? null
    }))
    .filter((b) => b.width > 0 && b.height > 0)
}

function syncCanvasResolution(): void {
  const img = imageRef.value
  const canvas = canvasRef.value
  if (!img || !canvas) return
  const rect = img.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) return
  const dpr = Math.max(1, Math.min(window.devicePixelRatio || 1, 3))
  const targetW = Math.round(rect.width * dpr)
  const targetH = Math.round(rect.height * dpr)
  if (canvas.width !== targetW || canvas.height !== targetH) {
    canvas.width = targetW
    canvas.height = targetH
  }
  drawCanvas()
}

function isDarkHex(hex: string): boolean {
  const clean = hex.replace('#', '')
  if (clean.length !== 6) return true
  const r = parseInt(clean.slice(0, 2), 16)
  const g = parseInt(clean.slice(2, 4), 16)
  const b = parseInt(clean.slice(4, 6), 16)
  const luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255
  return luminance < 0.58
}

function traceRoundedRect(
  ctx: CanvasRenderingContext2D,
  x: number,
  y: number,
  w: number,
  h: number,
  r: number
): void {
  const radius = Math.max(0, Math.min(r, w / 2, h / 2))
  ctx.beginPath()
  ctx.moveTo(x + radius, y)
  ctx.lineTo(x + w - radius, y)
  ctx.quadraticCurveTo(x + w, y, x + w, y + radius)
  ctx.lineTo(x + w, y + h - radius)
  ctx.quadraticCurveTo(x + w, y + h, x + w - radius, y + h)
  ctx.lineTo(x + radius, y + h)
  ctx.quadraticCurveTo(x, y + h, x, y + h - radius)
  ctx.lineTo(x, y + radius)
  ctx.quadraticCurveTo(x, y, x + radius, y)
  ctx.closePath()
}

function drawLabelTag(
  ctx: CanvasRenderingContext2D,
  text: string,
  bx: number,
  by: number,
  canvasWidth: number,
  color: string
): void {
  ctx.font = '600 11.5px Inter, system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif'
  const paddingX = 6
  const tagH = 20
  const textW = Math.ceil(ctx.measureText(text).width)
  const tagW = textW + paddingX * 2
  const clampedX = Math.max(0, Math.min(bx, Math.max(0, canvasWidth - tagW)))
  const tagY = by >= tagH + 2 ? by - tagH : by + 2

  ctx.fillStyle = color
  traceRoundedRect(ctx, clampedX, tagY, tagW, tagH, 5)
  ctx.fill()

  ctx.fillStyle = isDarkHex(color) ? '#ffffff' : '#0f172a'
  ctx.textBaseline = 'middle'
  ctx.fillText(text, clampedX + paddingX, tagY + tagH / 2 + 0.5)
}

function drawCanvas(): void {
  const canvas = canvasRef.value
  const img = imageRef.value
  if (!canvas || !img) return
  const rect = img.getBoundingClientRect()
  const cssW = rect.width
  const cssH = rect.height
  if (cssW <= 0 || cssH <= 0) return

  const ctx = canvas.getContext('2d')
  if (!ctx) return
  const dpr = canvas.width / cssW
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  ctx.clearRect(0, 0, cssW, cssH)

  boxes.value.forEach((box, idx) => {
    const color = getColorForLabel(box.label)
    const isHovered = hoveredBoxId.value === box.id
    const x = box.x * cssW
    const y = box.y * cssH
    const w = box.width * cssW
    const h = box.height * cssH

    ctx.save()
    ctx.setLineDash([])
    ctx.fillStyle = hexToRgba(color, isHovered ? 0.26 : 0.12)
    ctx.fillRect(x, y, w, h)

    ctx.lineWidth = isHovered ? 2.5 : 2
    ctx.strokeStyle = color
    ctx.strokeRect(x, y, w, h)

    if (isHovered) {
      const hs = 6
      ctx.fillStyle = color
      ctx.fillRect(x - hs / 2, y - hs / 2, hs, hs)
      ctx.fillRect(x + w - hs / 2, y - hs / 2, hs, hs)
      ctx.fillRect(x - hs / 2, y + h - hs / 2, hs, hs)
      ctx.fillRect(x + w - hs / 2, y + h - hs / 2, hs, hs)
    }

    drawLabelTag(ctx, `#${idx + 1} ${box.label}`, x, y, cssW, color)
    ctx.restore()
  })

  if (isDrawing.value && dragStart.value && dragCurrent.value) {
    const x1 = Math.min(dragStart.value.x, dragCurrent.value.x)
    const y1 = Math.min(dragStart.value.y, dragCurrent.value.y)
    const wNorm = Math.abs(dragCurrent.value.x - dragStart.value.x)
    const hNorm = Math.abs(dragCurrent.value.y - dragStart.value.y)

    const x = x1 * cssW
    const y = y1 * cssH
    const w = wNorm * cssW
    const h = hNorm * cssH
    const color = getColorForLabel(activeLabel.value)

    ctx.save()
    ctx.fillStyle = hexToRgba(color, 0.18)
    ctx.fillRect(x, y, w, h)
    ctx.strokeStyle = color
    ctx.lineWidth = 2
    ctx.setLineDash([6, 4])
    ctx.strokeRect(x, y, w, h)
    ctx.setLineDash([])

    if (w > 6 && h > 6) {
      const previewText = `${activeLabel.value} (${(wNorm * 100).toFixed(0)}%×${(hNorm * 100).toFixed(0)}%)`
      drawLabelTag(ctx, previewText, x, y, cssW, color)
    }
    ctx.restore()
  }
}

function getNormalizedPointerPos(e: PointerEvent): { x: number; y: number } | null {
  const canvas = canvasRef.value
  if (!canvas) return null
  const rect = canvas.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) return null
  return {
    x: clamp01((e.clientX - rect.left) / rect.width),
    y: clamp01((e.clientY - rect.top) / rect.height)
  }
}

function handlePointerDown(e: PointerEvent): void {
  if (!imageLoaded.value) return
  if (e.pointerType === 'mouse' && e.button !== 0) return
  const pos = getNormalizedPointerPos(e)
  if (!pos) return
  const canvas = canvasRef.value
  try {
    canvas?.setPointerCapture(e.pointerId)
  } catch {
    // Ignore pointer capture errors on synthetic events
  }
  isDrawing.value = true
  dragStart.value = pos
  dragCurrent.value = pos
  drawCanvas()
}

function handlePointerMove(e: PointerEvent): void {
  if (!isDrawing.value) return
  const pos = getNormalizedPointerPos(e)
  if (!pos) return
  dragCurrent.value = pos
  drawCanvas()
}

function finishDrawing(e: PointerEvent, commit: boolean): void {
  if (!isDrawing.value) return
  const canvas = canvasRef.value
  try {
    if (canvas?.hasPointerCapture(e.pointerId)) {
      canvas.releasePointerCapture(e.pointerId)
    }
  } catch {
    // Ignore pointer capture errors
  }

  const start = dragStart.value
  const end = getNormalizedPointerPos(e) ?? dragCurrent.value
  isDrawing.value = false
  dragStart.value = null
  dragCurrent.value = null

  if (commit && start && end) {
    const x = round4(Math.min(start.x, end.x))
    const y = round4(Math.min(start.y, end.y))
    const width = round4(Math.abs(end.x - start.x))
    const height = round4(Math.abs(end.y - start.y))
    const rect = canvas?.getBoundingClientRect()
    const pxW = rect ? width * rect.width : 100
    const pxH = rect ? height * rect.height : 100

    if (width >= 0.008 && height >= 0.008 && pxW >= 6 && pxH >= 6) {
      const label = activeLabel.value.trim() || 'Object'
      boxes.value = [
        ...boxes.value,
        {
          id: `box-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
          label,
          x,
          y,
          width,
          height,
          confidence: 1.0,
          annotatedBy: reviewerName.value,
          annotatedAt: Date.now()
        }
      ]
      dirty.value = true
    }
  }

  drawCanvas()
}

function handleImageLoad(): void {
  imageLoaded.value = true
  imageError.value = false
  const img = imageRef.value
  if (img) {
    naturalSize.value = {
      width: img.naturalWidth || img.width || 0,
      height: img.naturalHeight || img.height || 0
    }
  }
  void nextTick(() => {
    attachResizeObserver()
    syncCanvasResolution()
  })
}

function handleImageError(): void {
  imageLoaded.value = false
  imageError.value = true
}

function attachResizeObserver(): void {
  detachResizeObserver()
  const img = imageRef.value
  if (!img || typeof ResizeObserver === 'undefined') return
  resizeObserver = new ResizeObserver(() => {
    syncCanvasResolution()
  })
  resizeObserver.observe(img)
}

function detachResizeObserver(): void {
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
}

function addCustomLabel(): void {
  const trimmed = customLabelInput.value.trim()
  if (!trimmed) return
  if (!availableLabels.value.includes(trimmed)) {
    customLabels.value = [...customLabels.value, trimmed]
  }
  activeLabel.value = trimmed
  customLabelInput.value = ''
}

function handleUndo(): void {
  if (boxes.value.length === 0) return
  boxes.value = boxes.value.slice(0, -1)
  dirty.value = true
  drawCanvas()
}

function handleClearAll(): void {
  if (boxes.value.length === 0) return
  boxes.value = []
  hoveredBoxId.value = null
  dirty.value = true
  drawCanvas()
}

function handleRemoveBox(boxId: string): void {
  boxes.value = boxes.value.filter((b) => b.id !== boxId)
  if (hoveredBoxId.value === boxId) {
    hoveredBoxId.value = null
  }
  dirty.value = true
  drawCanvas()
}

function handleKeydown(e: KeyboardEvent): void {
  if (!props.enableKeyboard) return
  const target = e.target as HTMLElement | null
  if (
    target &&
    (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.isContentEditable)
  ) {
    return
  }
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') {
    e.preventDefault()
    handleUndo()
  }
}

async function handleSave(): Promise<void> {
  if (!props.submission?.submissionId) {
    message.warning('当前提交缺少 submissionId，无法保存标注')
    return
  }
  saving.value = true
  try {
    const updated = await crowdosApi.saveSubmissionAnnotations(
      props.taskId,
      props.submission.submissionId,
      {
        annotations: boxes.value.map((b) => ({
          id: b.id,
          label: b.label.trim() || 'Object',
          x: round4(b.x),
          y: round4(b.y),
          width: round4(b.width),
          height: round4(b.height),
          confidence: b.confidence ?? 1.0,
          annotatedBy: b.annotatedBy || reviewerName.value,
          annotatedAt: b.annotatedAt || Date.now()
        })),
        reviewer: reviewerName.value
      }
    )
    dirty.value = false
    message.success(`已保存 ${boxes.value.length} 个 2D 标注框`)
    emit('saved', updated)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '保存 2D 标注失败')
  } finally {
    saving.value = false
  }
}

function loadFromSubmission(forceResetImage: boolean): void {
  boxes.value = cloneInitialBoxes(props.submission)
  dirty.value = false
  hoveredBoxId.value = null
  isDrawing.value = false
  dragStart.value = null
  dragCurrent.value = null
  const initialLabels =
    Array.isArray(props.suggestedLabels) && props.suggestedLabels.length > 0
      ? props.suggestedLabels
      : DEFAULT_LABELS
  if (!availableLabels.value.includes(activeLabel.value)) {
    activeLabel.value = initialLabels[0]?.trim() || 'Object'
  }
  if (forceResetImage) {
    imageError.value = false
    imageLoaded.value = false
    naturalSize.value = { width: 0, height: 0 }
    void nextTick(() => {
      if (imageRef.value?.complete && imageRef.value.naturalWidth > 0) {
        handleImageLoad()
      }
    })
  } else {
    void nextTick(drawCanvas)
  }
}

watch(
  [() => props.submission?.submissionId, () => props.imageUrl],
  ([subId]) => {
    const changedSub = subId !== activeSubIdLoaded
    activeSubIdLoaded = subId ?? null
    loadFromSubmission(changedSub || !imageLoaded.value)
  },
  { immediate: true }
)

watch(
  () => props.submission?.annotations,
  () => {
    if (!dirty.value) {
      boxes.value = cloneInitialBoxes(props.submission)
      void nextTick(drawCanvas)
    }
  },
  { deep: true }
)

watch(
  () => props.enableKeyboard,
  (enabled) => {
    if (typeof window === 'undefined') return
    window.removeEventListener('keydown', handleKeydown)
    if (enabled) {
      window.addEventListener('keydown', handleKeydown)
    }
  },
  { immediate: true }
)

watch([boxes, hoveredBoxId], () => {
  drawCanvas()
})

onBeforeUnmount(() => {
  if (typeof window !== 'undefined') {
    window.removeEventListener('keydown', handleKeydown)
  }
  detachResizeObserver()
})

defineExpose({
  save: handleSave,
  boxCount: computed(() => boxes.value.length),
  saving,
  dirty,
  naturalSize
})
</script>

<template>
  <div class="space-y-3">
    <!-- Top Label Palette & Annotation Controls -->
    <div
      class="p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2.5"
    >
      <div class="flex flex-wrap items-center justify-between gap-2">
        <!-- Active Label Chips -->
        <div class="flex flex-wrap items-center gap-1.5">
          <span class="inline-flex items-center gap-1 text-xs font-medium text-[var(--crowdos-text-muted)] mr-0.5">
            <Crosshair class="w-3.5 h-3.5" :stroke-width="1.8" />
            类别
          </span>
          <button
            v-for="lbl in availableLabels"
            :key="lbl"
            type="button"
            class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-semibold border transition-all cursor-pointer"
            :style="
              activeLabel === lbl
                ? {
                    borderColor: getColorForLabel(lbl),
                    backgroundColor: hexToRgba(getColorForLabel(lbl), 0.16),
                    color: getColorForLabel(lbl)
                  }
                : undefined
            "
            :class="
              activeLabel === lbl
                ? 'shadow-sm'
                : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] hover:border-blue-500/40'
            "
            @click="activeLabel = lbl"
          >
            <span
              class="w-2 h-2 rounded-full shrink-0"
              :style="{ backgroundColor: getColorForLabel(lbl) }"
            />
            <span>{{ lbl }}</span>
          </button>
        </div>

        <!-- Undo / Clear / Zoom / Save Controls -->
        <NSpace :size="6" align="center">
          <NButton
            size="tiny"
            secondary
            :disabled="boxes.length === 0"
            title="撤销上一个标注框 (Ctrl+Z)"
            @click="handleUndo"
          >
            <template #icon><Undo2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            <span v-if="!compact">撤销</span>
          </NButton>
          <NButton
            size="tiny"
            type="error"
            secondary
            :disabled="boxes.length === 0"
            title="清空全部标注框"
            @click="handleClearAll"
          >
            <template #icon><Trash2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            <span v-if="!compact">清空</span>
          </NButton>
          <NButton
            v-if="compact"
            size="tiny"
            secondary
            title="原图大图预览"
            @click="emit('open-lightbox')"
          >
            <template #icon><Maximize2 class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          </NButton>
          <NButton
            v-if="compact && showFullscreenTrigger"
            size="tiny"
            secondary
            title="大窗 2D 标注模式"
            @click="emit('open-fullscreen')"
          >
            <template #icon><Expand class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          </NButton>
          <NButton
            v-if="compact"
            size="tiny"
            :type="dirty ? 'primary' : 'default'"
            :secondary="!dirty"
            :loading="saving"
            :disabled="!props.submission?.submissionId"
            @click="handleSave"
          >
            <template #icon><Save class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            保存标注 ({{ boxes.length }})
          </NButton>
        </NSpace>
      </div>

      <!-- Custom Label Input Row -->
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex items-center gap-1.5 flex-1 min-w-[200px]">
          <NInput
            v-model:value="customLabelInput"
            size="tiny"
            class="max-w-[240px]"
            placeholder="自定义类别（如 Crack / Sign）回车添加"
            @keyup.enter="addCustomLabel"
          />
          <NButton size="tiny" secondary @click="addCustomLabel">
            <template #icon><Plus class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            添加类别
          </NButton>
        </div>
        <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
          <template v-if="naturalSize.width > 0">
            {{ naturalSize.width }}×{{ naturalSize.height }} px ·
          </template>
          拖拽拉框 · Ctrl+Z 撤销
        </span>
      </div>
    </div>

    <!-- Compact Mode (Inline in 3-Panel Studio Center Stage) -->
    <template v-if="compact">
      <div
        class="rounded-2xl border border-[var(--crowdos-border)] bg-slate-950/95 p-2.5 flex items-center justify-center min-h-[340px] overflow-hidden relative"
      >
        <NEmpty
          v-if="!props.imageUrl || imageError"
          :description="imageError ? '现场照片加载失败，请检查网络或鉴权状态' : '当前提交暂无可标注照片'"
          class="py-12"
        />
        <div v-else class="relative inline-block max-w-full leading-none select-none">
          <img
            ref="imageRef"
            :src="props.imageUrl"
            alt="待标注现场实景照片"
            draggable="false"
            class="block max-h-[50vh] max-w-full w-auto h-auto select-none pointer-events-none rounded-xl"
            @load="handleImageLoad"
            @error="handleImageError"
          />
          <canvas
            ref="canvasRef"
            class="absolute inset-0 w-full h-full cursor-crosshair touch-none rounded-xl"
            @pointerdown="handlePointerDown"
            @pointermove="handlePointerMove"
            @pointerup="(e) => finishDrawing(e, true)"
            @pointercancel="(e) => finishDrawing(e, false)"
          />
        </div>
      </div>

      <!-- Compact Horizontal Box Chip Strip -->
      <div
        v-if="boxes.length > 0"
        class="flex flex-wrap items-center gap-1.5 px-1"
      >
        <span class="inline-flex items-center gap-1 text-[11px] text-[var(--crowdos-text-muted)] mr-1">
          <Layers class="w-3.5 h-3.5" :stroke-width="1.8" />
          已标 {{ boxes.length }} 框
        </span>
        <div
          v-for="(box, idx) in boxes"
          :key="box.id"
          class="inline-flex items-center gap-1.5 pl-2 pr-1 py-0.5 rounded-full text-[11px] border transition-colors"
          :class="
            hoveredBoxId === box.id
              ? 'border-blue-500/60 bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-text)]'
              : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text)]'
          "
          :title="formatYoloCoords(box)"
          @mouseenter="hoveredBoxId = box.id"
          @mouseleave="hoveredBoxId = null"
        >
          <span
            class="w-2 h-2 rounded-full shrink-0"
            :style="{ backgroundColor: getColorForLabel(box.label) }"
          />
          <span class="crowdos-mono text-[10px] text-[var(--crowdos-text-muted)]">#{{ idx + 1 }}</span>
          <span class="font-medium">{{ box.label }}</span>
          <button
            type="button"
            class="w-4 h-4 rounded-full inline-flex items-center justify-center border-0 bg-transparent text-[var(--crowdos-text-muted)] hover:text-rose-500 cursor-pointer"
            title="删除该标注框"
            @click="handleRemoveBox(box.id)"
          >
            <X class="w-3 h-3" :stroke-width="2" />
          </button>
        </div>
      </div>
    </template>

    <!-- Full Mode (Inside Dedicated 2D Annotator Modal) -->
    <div v-else class="grid grid-cols-1 lg:grid-cols-12 gap-4 items-start">
      <div
        class="lg:col-span-8 rounded-2xl border border-[var(--crowdos-border)] bg-slate-950/95 p-3 flex items-center justify-center min-h-[340px] overflow-hidden"
      >
        <NEmpty
          v-if="!props.imageUrl || imageError"
          :description="imageError ? '现场照片加载失败，请检查网络或鉴权状态' : '当前提交暂无可标注照片'"
          class="py-12"
        />
        <div v-else class="relative inline-block max-w-full leading-none select-none">
          <img
            ref="imageRef"
            :src="props.imageUrl"
            alt="待标注现场实景照片"
            draggable="false"
            class="block max-h-[56vh] max-w-full w-auto h-auto select-none pointer-events-none rounded-xl"
            @load="handleImageLoad"
            @error="handleImageError"
          />
          <canvas
            ref="canvasRef"
            class="absolute inset-0 w-full h-full cursor-crosshair touch-none rounded-xl"
            @pointerdown="handlePointerDown"
            @pointermove="handlePointerMove"
            @pointerup="(e) => finishDrawing(e, true)"
            @pointercancel="(e) => finishDrawing(e, false)"
          />
        </div>
      </div>

      <div
        class="lg:col-span-4 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] p-3.5 space-y-2.5"
      >
        <div class="flex items-center justify-between text-xs font-semibold text-[var(--crowdos-text)]">
          <span class="inline-flex items-center gap-1.5">
            <Layers class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
            标注框列表 ({{ boxes.length }})
          </span>
          <span class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono">归一化 [0, 1]</span>
        </div>

        <NScrollbar class="max-h-[48vh] pr-1">
          <NEmpty
            v-if="boxes.length === 0"
            description="在左侧图片上拖拽拉框即可创建 2D 目标检测标注"
            class="py-8"
          />
          <div v-else class="space-y-2">
            <div
              v-for="(box, idx) in boxes"
              :key="box.id"
              class="p-2.5 rounded-xl border transition-all flex items-start justify-between gap-2"
              :class="
                hoveredBoxId === box.id
                  ? 'border-blue-500/60 bg-[var(--crowdos-accent-soft)]'
                  : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)]'
              "
              @mouseenter="hoveredBoxId = box.id"
              @mouseleave="hoveredBoxId = null"
            >
              <div class="min-w-0 flex-1 space-y-0.5">
                <div class="flex items-center gap-1.5">
                  <span
                    class="w-2.5 h-2.5 rounded-full shrink-0"
                    :style="{ backgroundColor: getColorForLabel(box.label) }"
                  />
                  <span class="text-[11px] font-bold crowdos-mono text-[var(--crowdos-text-muted)]">
                    #{{ idx + 1 }}
                  </span>
                  <strong class="text-xs text-[var(--crowdos-text)] truncate">
                    {{ box.label }}
                  </strong>
                </div>
                <div class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono break-all">
                  {{ formatYoloCoords(box) }}
                </div>
              </div>
              <NButton
                size="tiny"
                quaternary
                type="error"
                title="删除该标注框"
                @click="handleRemoveBox(box.id)"
              >
                <template #icon><X class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
              </NButton>
            </div>
          </div>
        </NScrollbar>
      </div>
    </div>
  </div>
</template>
