<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import {
  NButton,
  NEmpty,
  NInput,
  NModal,
  NScrollbar,
  NSpace,
  NTag,
  useMessage
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { AnnotationBox, TaskSubmission } from '@/types/crowdos'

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
const message = useMessage()

const DEFAULT_LABELS = ['Crack', 'Sign', 'Pothole', 'Object']
const LABEL_PALETTE = [
  '#38bdf8',
  '#f43f5e',
  '#10b981',
  '#f59e0b',
  '#a855f7',
  '#06b6d4',
  '#fb7185',
  '#84cc16',
  '#f97316',
  '#ec4899'
]

const imageRef = ref<HTMLImageElement | null>(null)
const canvasRef = ref<HTMLCanvasElement | null>(null)

const boxes = ref<AnnotationBox[]>([])
const customLabels = ref<string[]>([])
const activeLabel = ref<string>('Crack')
const customLabelInput = ref<string>('')
const hoveredBoxId = ref<string | null>(null)
const saving = ref(false)
const imageLoaded = ref(false)
const imageError = ref(false)
const naturalSize = ref<{ width: number; height: number }>({ width: 0, height: 0 })

// Interactive drag state (normalized [0, 1])
const isDrawing = ref(false)
const dragStart = ref<{ x: number; y: number } | null>(null)
const dragCurrent = ref<{ x: number; y: number } | null>(null)

let resizeObserver: ResizeObserver | null = null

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
  if (clean.length !== 6) return `rgba(56, 189, 248, ${alpha})`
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
  ctx.font = '600 12px system-ui, -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif'
  const paddingX = 6
  const tagH = 20
  const textW = Math.ceil(ctx.measureText(text).width)
  const tagW = textW + paddingX * 2
  const clampedX = Math.max(0, Math.min(bx, Math.max(0, canvasWidth - tagW)))
  const tagY = by >= tagH + 2 ? by - tagH : by + 2

  ctx.fillStyle = color
  traceRoundedRect(ctx, clampedX, tagY, tagW, tagH, 4)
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

  // Draw saved boxes
  boxes.value.forEach((box, idx) => {
    const color = getColorForLabel(box.label)
    const isHovered = hoveredBoxId.value === box.id
    const x = box.x * cssW
    const y = box.y * cssH
    const w = box.width * cssW
    const h = box.height * cssH

    ctx.save()
    ctx.setLineDash([])
    ctx.fillStyle = hexToRgba(color, isHovered ? 0.28 : 0.14)
    ctx.fillRect(x, y, w, h)

    ctx.lineWidth = isHovered ? 3 : 2
    ctx.strokeStyle = color
    ctx.strokeRect(x, y, w, h)

    // Subtle corner handles when hovered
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

  // Draw live dashed preview box while dragging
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
    ctx.fillStyle = hexToRgba(color, 0.2)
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
  nextTick(() => {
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
  drawCanvas()
}

function handleClearAll(): void {
  if (boxes.value.length === 0) return
  boxes.value = []
  hoveredBoxId.value = null
  drawCanvas()
}

function handleRemoveBox(boxId: string): void {
  boxes.value = boxes.value.filter((b) => b.id !== boxId)
  if (hoveredBoxId.value === boxId) {
    hoveredBoxId.value = null
  }
  drawCanvas()
}

function handleKeydown(e: KeyboardEvent): void {
  if (!props.show) return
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
    message.success(`💾 已保存 ${boxes.value.length} 个 2D 标注框`)
    emit('saved', updated)
    emit('update:show', false)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '保存 2D 标注失败')
  } finally {
    saving.value = false
  }
}

watch(
  [() => props.show, () => props.submission?.submissionId, () => props.imageUrl],
  ([visible]) => {
    if (visible) {
      boxes.value = cloneInitialBoxes(props.submission)
      hoveredBoxId.value = null
      isDrawing.value = false
      dragStart.value = null
      dragCurrent.value = null
      imageError.value = false
      imageLoaded.value = false
      const initialLabels =
        Array.isArray(props.suggestedLabels) && props.suggestedLabels.length > 0
          ? props.suggestedLabels
          : DEFAULT_LABELS
      activeLabel.value = initialLabels[0]?.trim() || 'Object'
      window.addEventListener('keydown', handleKeydown)
      nextTick(() => {
        if (imageRef.value?.complete && imageRef.value.naturalWidth > 0) {
          handleImageLoad()
        }
      })
    } else {
      window.removeEventListener('keydown', handleKeydown)
      detachResizeObserver()
    }
  },
  { immediate: true }
)

watch([boxes, hoveredBoxId], () => {
  drawCanvas()
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleKeydown)
  detachResizeObserver()
})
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
          <span class="font-bold text-sm sm:text-base">🎯 2D 目标检测框选标注 (Canvas 2D)</span>
          <NTag size="tiny" type="info" round :bordered="false" class="crowdos-mono">
            {{ props.taskId }}
          </NTag>
          <NTag size="tiny" type="success" round :bordered="false">
            已标 {{ boxes.length }} 框
          </NTag>
          <span
            v-if="naturalSize.width > 0"
            class="text-[11px] text-slate-400 crowdos-mono"
          >
            {{ naturalSize.width }}×{{ naturalSize.height }} px
          </span>
        </div>
        <span class="text-[11px] text-slate-400 hidden sm:inline">
          按住鼠标/触控拖拽拉框 · Ctrl+Z 撤销 · 自动归一化为 YOLO/COCO 坐标
        </span>
      </div>
    </template>

    <div class="space-y-3">
      <!-- Top Annotation Toolbar -->
      <div
        class="p-2.5 rounded-xl bg-slate-50 dark:bg-slate-800/60 border border-slate-200/80 dark:border-slate-700/70 space-y-2"
      >
        <div class="flex flex-wrap items-center justify-between gap-2">
          <!-- Active Label Chips -->
          <div class="flex flex-wrap items-center gap-1.5">
            <span class="text-xs font-medium text-slate-500 dark:text-slate-400">当前类别：</span>
            <button
              v-for="lbl in availableLabels"
              :key="lbl"
              type="button"
              class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full text-xs font-semibold border transition-all"
              :style="
                activeLabel === lbl
                  ? {
                      borderColor: getColorForLabel(lbl),
                      backgroundColor: hexToRgba(getColorForLabel(lbl), 0.2),
                      color: getColorForLabel(lbl)
                    }
                  : undefined
              "
              :class="
                activeLabel === lbl
                  ? 'ring-1 ring-offset-1 ring-offset-transparent shadow-sm'
                  : 'border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 hover:border-sky-400'
              "
              @click="activeLabel = lbl"
            >
              <span
                class="w-2.5 h-2.5 rounded-full shrink-0"
                :style="{ backgroundColor: getColorForLabel(lbl) }"
              />
              <span>{{ lbl }}</span>
            </button>
          </div>

          <!-- Undo / Clear Controls -->
          <NSpace :size="6" align="center">
            <NButton
              size="tiny"
              secondary
              :disabled="boxes.length === 0"
              @click="handleUndo"
            >
              ↩️ 撤销上框
            </NButton>
            <NButton
              size="tiny"
              type="error"
              secondary
              :disabled="boxes.length === 0"
              @click="handleClearAll"
            >
              🗑️ 清空全部
            </NButton>
          </NSpace>
        </div>

        <!-- Custom Label Input Row -->
        <div class="flex flex-wrap items-center gap-2">
          <NInput
            v-model:value="customLabelInput"
            size="tiny"
            class="max-w-xs"
            placeholder="输入自定义类别（如 Crack / Sign / Pothole / 井盖破损）后回车"
            @keyup.enter="addCustomLabel"
          />
          <NButton size="tiny" type="info" secondary @click="addCustomLabel">
            + 添加并选用类别
          </NButton>
          <span class="text-[11px] text-slate-400">
            提示：每种类别自动分配独立高亮色，导出 YOLO / COCO / HuggingFace 数据集时直接写入标签
          </span>
        </div>
      </div>

      <!-- Main Split: Interactive Image + Canvas (Left) & Box List (Right) -->
      <div class="grid grid-cols-1 lg:grid-cols-12 gap-3 items-start">
        <!-- Responsive Canvas Stage -->
        <div
          class="lg:col-span-8 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-950/90 p-2 flex items-center justify-center min-h-[300px] overflow-hidden"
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
              class="block max-h-[56vh] max-w-full w-auto h-auto select-none pointer-events-none rounded-lg"
              @load="handleImageLoad"
              @error="handleImageError"
            />
            <canvas
              ref="canvasRef"
              class="absolute inset-0 w-full h-full cursor-crosshair touch-none rounded-lg"
              @pointerdown="handlePointerDown"
              @pointermove="handlePointerMove"
              @pointerup="(e) => finishDrawing(e, true)"
              @pointercancel="(e) => finishDrawing(e, false)"
            />
          </div>
        </div>

        <!-- Per-Box Delete & Normalized Coords List -->
        <div
          class="lg:col-span-4 rounded-xl border border-slate-200 dark:border-slate-700 bg-slate-50/70 dark:bg-slate-900/50 p-2.5 space-y-2"
        >
          <div class="flex items-center justify-between text-xs font-semibold text-slate-700 dark:text-slate-200">
            <span>📋 标注框列表 ({{ boxes.length }})</span>
            <span class="text-[10px] text-slate-400 crowdos-mono">归一化 [0, 1]</span>
          </div>

          <NScrollbar class="max-h-[48vh] pr-1">
            <NEmpty
              v-if="boxes.length === 0"
              description="在左侧图片上拖拽拉框即可创建 2D 目标检测标注"
              class="py-8"
            />
            <div v-else class="space-y-1.5">
              <div
                v-for="(box, idx) in boxes"
                :key="box.id"
                class="p-2 rounded-lg border transition-all flex items-start justify-between gap-2"
                :class="
                  hoveredBoxId === box.id
                    ? 'border-sky-400 bg-sky-50/70 dark:bg-sky-950/35'
                    : 'border-slate-200/80 dark:border-slate-700/70 bg-white/90 dark:bg-slate-800/60'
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
                    <span class="text-[11px] font-bold crowdos-mono text-slate-400">
                      #{{ idx + 1 }}
                    </span>
                    <strong class="text-xs text-slate-800 dark:text-slate-100 truncate">
                      {{ box.label }}
                    </strong>
                  </div>
                  <div class="text-[10px] text-slate-500 dark:text-slate-400 crowdos-mono break-all">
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
                  ✕
                </NButton>
              </div>
            </div>
          </NScrollbar>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="text-xs text-slate-500 dark:text-slate-400">
          标注人：<strong class="text-slate-700 dark:text-slate-200">{{ reviewerName }}</strong>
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
            @click="handleSave"
          >
            💾 保存标注 ({{ boxes.length }})
          </NButton>
        </NSpace>
      </div>
    </template>
  </NModal>
</template>
