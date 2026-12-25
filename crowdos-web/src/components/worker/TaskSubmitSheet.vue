<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NInput,
  NInputNumber,
  NModal,
  NSwitch,
  NTag,
  useMessage
} from 'naive-ui'
import {
  AlertTriangle,
  Camera,
  CheckCircle2,
  Eye,
  Image as ImageIcon,
  Info,
  LocateFixed,
  Mic,
  Send,
  ShieldCheck,
  X
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import DynamicFormRenderer from '@/components/worker/DynamicFormRenderer.vue'
import MultimodalSensorBar from '@/components/worker/MultimodalSensorBar.vue'
import { formatMeters, haversineMeters, isValidLatLng } from '@/utils/geo'
import { useI18n } from '@/utils/i18n'
import {
  enqueueOfflineSubmission,
  type OfflineQueuedPhoto,
  type OfflineSubmissionDraft
} from '@/utils/offlineQueue'
import type {
  CampusKey,
  FormTemplate,
  LiveParticipantView,
  LiveTaskView,
  MediaItemView,
  SubmissionAckResponse
} from '@/types/crowdos'
import {
  CATEGORY_QUICK_LABELS,
  campusCoordsToGps,
  compressImageFile,
  computeCanvasDistance,
  formatDistanceLabel,
  formatPhotoSize,
  getVerificationModeBadge,
  safeMediaUrl,
  sampleAmbientNoiseDb,
  type CompressedPhoto,
  type MediaPreviewPayload,
  type WatermarkOptions,
  type WorkerOfflineSubmissionDraft
} from './workerUtils'

const props = defineProps<{
  show: boolean
  task: LiveTaskView | null
  worker: LiveParticipantView | null
  campus: CampusKey
  currentLatLng: { lat: number; lng: number } | null
  rejectedReason?: string | null
}>()

const emit = defineEmits<{
  (e: 'update:show', val: boolean): void
  (
    e: 'submitted',
    payload: {
      task: LiveTaskView
      ack: SubmissionAckResponse
      uploadedMedia: MediaItemView | null
    }
  ): void
  (e: 'offline-queued', payload: { task: LiveTaskView; draftId: string }): void
  (e: 'request-gps'): void
  (e: 'preview-media', payload: MediaPreviewPayload): void
}>()

const message = useMessage()
const store = useAppStore()
const { locale, t } = useI18n()
const dynamicFormRef = ref<InstanceType<typeof DynamicFormRenderer> | null>(null)
const sensorBarRef = ref<InstanceType<typeof MultimodalSensorBar> | null>(null)
const dynamicDirtyTick = ref(0)

const pendingPhoto = ref<CompressedPhoto | null>(null)
const compressing = ref(false)
const photoCaption = ref('')
const numericValue = ref<number | null>(null)
const categoryValue = ref('')
const textNote = ref('')
const submitting = ref(false)
const submitStageText = ref('')
const samplingMic = ref(false)
const micLevel = ref(0)
const watermarkEnabled = ref(false)
const multimodalReadings = ref<Record<string, unknown>>({})
const legacyNoiseDb = ref<number | null>(null)

watch(
  () => [props.show, props.task?.id] as const,
  ([isOpen]) => {
    if (!isOpen) {
      sensorBarRef.value?.reset()
      multimodalReadings.value = {}
      legacyNoiseDb.value = null
      return
    }
    pendingPhoto.value = null
    photoCaption.value = ''
    numericValue.value = null
    categoryValue.value = ''
    textNote.value = ''
    micLevel.value = 0
    submitStageText.value = ''
    watermarkEnabled.value = Boolean(props.task?.requireWatermark)
    multimodalReadings.value = {}
    legacyNoiseDb.value = null
    sensorBarRef.value?.reset()
  }
)

const effectiveSensorReadings = computed<Record<string, unknown> | null>(() => {
  const merged: Record<string, unknown> = { ...multimodalReadings.value }
  if (legacyNoiseDb.value !== null && merged.ambientNoiseDb === undefined) {
    merged.ambientNoiseDb = legacyNoiseDb.value
  }
  return Object.keys(merged).length > 0 ? merged : null
})

const sensorReadingsCount = computed<number>(() =>
  effectiveSensorReadings.value ? Object.keys(effectiveSensorReadings.value).length : 0
)

const referencePhotoSrc = computed<string>(() => {
  if (!props.task) return ''
  if (props.task.referenceImageUrl || props.task.referenceMediaId) {
    return safeMediaUrl(props.task.referenceImageUrl, props.task.referenceMediaId)
  }
  return ''
})

const activeWatermarkOptions = computed<WatermarkOptions>(() => ({
  enabled: watermarkEnabled.value,
  taskId: props.task?.id ?? null,
  workerName: props.worker?.name ?? null,
  lat: props.currentLatLng?.lat ?? props.worker?.latitude ?? null,
  lng: props.currentLatLng?.lng ?? props.worker?.longitude ?? null
}))

const isManualReview = computed(
  () => String(props.task?.verificationMode || '').toUpperCase() === 'MANUAL_REVIEW'
)

const isCategorical = computed(
  () => String(props.task?.taskType || 'NUMERIC').toUpperCase() === 'CATEGORICAL'
)

const verificationBadge = computed(() =>
  getVerificationModeBadge(props.task?.verificationMode, locale.value)
)

const activeFormTemplate = computed<FormTemplate | null>(() => {
  if (!props.task) return null
  if (props.task.formSchema && props.task.formSchema.fields?.length) {
    return props.task.formSchema
  }
  if (props.task.formTemplateId) {
    return store.formTemplates.find((t) => t.id === props.task?.formTemplateId) ?? null
  }
  return null
})

const realDistanceMeters = computed<number | null>(() => {
  if (!props.task || !isValidLatLng(props.task.latitude, props.task.longitude)) return null
  const lat = props.currentLatLng?.lat ?? props.worker?.latitude
  const lng = props.currentLatLng?.lng ?? props.worker?.longitude
  if (!isValidLatLng(lat, lng)) return null
  return haversineMeters(
    props.task.latitude as number,
    props.task.longitude as number,
    lat as number,
    lng as number
  )
})

const distanceUnits = computed<number | null>(() => {
  if (!props.task || !props.worker) return null
  return computeCanvasDistance(props.worker.x, props.worker.y, props.task.x, props.task.y)
})

const isOutOfRadius = computed<boolean>(() => {
  if (realDistanceMeters.value !== null && props.task) {
    return realDistanceMeters.value > (props.task.geofenceMeters || 150)
  }
  if (distanceUnits.value === null || !props.task) return false
  return distanceUnits.value > (props.task.radius || 0)
})

const canSubmit = computed<boolean>(() => {
  void dynamicDirtyTick.value
  if (!props.task || !props.worker || compressing.value) return false
  if (activeFormTemplate.value) return true
  if (pendingPhoto.value) return true
  if (effectiveSensorReadings.value) return true
  if (isCategorical.value) {
    return categoryValue.value.trim().length > 0 || textNote.value.trim().length > 0
  }
  return numericValue.value !== null || textNote.value.trim().length > 0
})

async function handleFileChange(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return

  compressing.value = true
  try {
    const compressed = await compressImageFile(file, activeWatermarkOptions.value)
    pendingPhoto.value = compressed
    message.success(
      `照片已压缩${watermarkEnabled.value ? '并叠加现场水印' : ''}：${formatPhotoSize(compressed)}`
    )
  } catch (err) {
    message.error(err instanceof Error ? err.message : '照片处理失败，请重试')
  } finally {
    compressing.value = false
  }
}

function clearPhoto(): void {
  pendingPhoto.value = null
}

function previewPendingPhoto(): void {
  if (!pendingPhoto.value) return
  emit('preview-media', {
    dataUrl: pendingPhoto.value.dataUrl,
    caption: photoCaption.value.trim() || pendingPhoto.value.fileName,
    taskId: props.task?.id,
    sizeBytes: pendingPhoto.value.sizeBytes,
    width: pendingPhoto.value.width,
    height: pendingPhoto.value.height
  })
}

async function handleMicSample(): Promise<void> {
  samplingMic.value = true
  micLevel.value = 12
  try {
    const res = await sampleAmbientNoiseDb((pct) => {
      micLevel.value = pct
    })
    const sampled = Number(res.db.toFixed(1))
    numericValue.value = sampled
    legacyNoiseDb.value = sampled
    if (res.simulated) {
      message.warning(`麦克风不可用，已生成模拟环境音量 ${res.db.toFixed(1)} dB`)
    } else {
      message.success(`麦克风实测环境音量 ${res.db.toFixed(1)} dB`)
    }
  } finally {
    samplingMic.value = false
  }
}

function handleMultimodalNoiseSampled(db: number): void {
  if (!activeFormTemplate.value && !isCategorical.value && numericValue.value === null) {
    numericValue.value = db
  }
}

async function handleSubmit(): Promise<void> {
  if (!props.task || !props.worker) return

  if (activeFormTemplate.value && dynamicFormRef.value) {
    const validationErr = dynamicFormRef.value.validate()
    if (validationErr) {
      message.warning(validationErr)
      return
    }
  } else if (!canSubmit.value) {
    message.warning('请拍摄现场照片，或填写观测数值/分类/文字说明')
    return
  }

  submitting.value = true
  const gpsFallback = isValidLatLng(props.worker.latitude, props.worker.longitude)
    ? { lat: props.worker.latitude as number, lng: props.worker.longitude as number }
    : campusCoordsToGps(props.worker.x, props.worker.y, props.campus)
  const submittedLat = props.currentLatLng?.lat ?? gpsFallback.lat
  const submittedLng = props.currentLatLng?.lng ?? gpsFallback.lng
  const noteTrimmed = textNote.value.trim()
  const captionTrimmed = photoCaption.value.trim()
  const capturedFormPhotos =
    activeFormTemplate.value && dynamicFormRef.value ? dynamicFormRef.value.getAllPhotos() : []
  const capturedFormAnswers =
    activeFormTemplate.value && dynamicFormRef.value ? dynamicFormRef.value.getFormAnswers() : null
  const freshSensorMap: Record<string, unknown> = {
    ...(sensorBarRef.value?.getSensorReadings() ?? multimodalReadings.value)
  }
  if (legacyNoiseDb.value !== null && freshSensorMap.ambientNoiseDb === undefined) {
    freshSensorMap.ambientNoiseDb = legacyNoiseDb.value
  }
  const capturedSensorReadings: Record<string, unknown> | null =
    Object.keys(freshSensorMap).length > 0 ? freshSensorMap : null

  const saveToOfflineQueue = async (reasonMsg?: string): Promise<void> => {
    const queuedPhotos: OfflineQueuedPhoto[] =
      capturedFormPhotos.length > 0
        ? capturedFormPhotos.map((p) => ({
            fieldId: p.fieldId,
            fileName: p.fileName,
            contentType: p.contentType,
            dataBase64: p.dataBase64,
            width: p.width,
            height: p.height,
            sizeBytes: p.sizeBytes,
            caption: `${props.worker!.name} · ${p.fieldId}`,
            fileLastModified: p.fileLastModified ?? null
          }))
        : pendingPhoto.value
          ? [
              {
                fileName: pendingPhoto.value.fileName,
                contentType: pendingPhoto.value.contentType,
                dataBase64: pendingPhoto.value.dataBase64,
                width: pendingPhoto.value.width,
                height: pendingPhoto.value.height,
                sizeBytes: pendingPhoto.value.sizeBytes,
                caption: captionTrimmed || `${props.worker!.name} 现场实拍`,
                fileLastModified: Date.now()
              }
            ]
          : []

    const offlinePayload: Omit<WorkerOfflineSubmissionDraft, 'id' | 'createdAt' | 'retryCount'> = {
      taskId: props.task!.id,
      taskTitle: props.task!.title,
      participantId: props.worker!.id,
      participantName: props.worker!.name,
      photos: queuedPhotos,
      formAnswers: capturedFormAnswers,
      sensorReadings: capturedSensorReadings,
      numericValue:
        !activeFormTemplate.value && !isCategorical.value && numericValue.value !== null
          ? numericValue.value
          : null,
      categoryValue:
        !activeFormTemplate.value && isCategorical.value && categoryValue.value.trim()
          ? categoryValue.value.trim()
          : null,
      payload: noteTrimmed || captionTrimmed || null,
      latitude: submittedLat,
      longitude: submittedLng,
      x: Number(props.worker!.x.toFixed(2)),
      y: Number(props.worker!.y.toFixed(2)),
      clientTakenAt: queuedPhotos[0]?.fileLastModified ?? Date.now(),
      lastError: reasonMsg ?? null
    }
    const draft = await enqueueOfflineSubmission(
      offlinePayload as Omit<OfflineSubmissionDraft, 'id' | 'createdAt' | 'retryCount'>
    )
    message.warning('当前离线或弱网，已自动存入本机离线草稿箱，恢复网络后将自动同步')
    emit('offline-queued', { task: props.task!, draftId: draft.id })
    emit('update:show', false)
  }

  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    try {
      await saveToOfflineQueue('设备处于离线状态')
    } finally {
      submitting.value = false
      submitStageText.value = ''
    }
    return
  }

  try {
    let uploadedMedia: MediaItemView | null = null
    const uploadedMediaIds: string[] = []
    let clientTakenAt: number | null = null
    const formAnswers: Record<string, unknown> | null = capturedFormAnswers

    if (activeFormTemplate.value && dynamicFormRef.value) {
      for (let i = 0; i < capturedFormPhotos.length; i++) {
        const photo = capturedFormPhotos[i]
        submitStageText.value = `正在上传第 ${i + 1}/${capturedFormPhotos.length} 张现场照片...`
        if (photo.fileLastModified && !clientTakenAt) {
          clientTakenAt = photo.fileLastModified
        }
        const saved = await crowdosApi.uploadMedia({
          participantId: props.worker.id,
          taskId: props.task.id,
          fileName: photo.fileName,
          contentType: photo.contentType,
          dataBase64: photo.dataBase64,
          width: photo.width,
          height: photo.height,
          caption: `${props.worker.name} · ${photo.fieldId}`,
          clientTakenAt: photo.fileLastModified ?? null,
          clientGpsLat: submittedLat,
          clientGpsLng: submittedLng
        })
        uploadedMediaIds.push(saved.id)
        if (!uploadedMedia) uploadedMedia = saved
      }
    } else if (pendingPhoto.value) {
      submitStageText.value = '正在上传压缩照片...'
      uploadedMedia = await crowdosApi.uploadMedia({
        participantId: props.worker.id,
        taskId: props.task.id,
        fileName: pendingPhoto.value.fileName,
        contentType: pendingPhoto.value.contentType,
        dataBase64: pendingPhoto.value.dataBase64,
        width: pendingPhoto.value.width,
        height: pendingPhoto.value.height,
        caption: captionTrimmed || `${props.worker.name} 现场实拍`,
        clientGpsLat: submittedLat,
        clientGpsLng: submittedLng
      })
      uploadedMediaIds.push(uploadedMedia.id)
    }

    submitStageText.value = '正在提交采集数据...'

    const payloadNote = noteTrimmed || (uploadedMedia && captionTrimmed ? captionTrimmed : undefined)

    const shouldAutoEval = isManualReview.value
      ? false
      : props.task.autoSettleOnMinSubmissions ?? true

    const ack = await crowdosApi.submitTaskData(props.task.id, {
      participantId: props.worker.id,
      numericValue:
        !activeFormTemplate.value && !isCategorical.value && numericValue.value !== null
          ? numericValue.value
          : null,
      categoryValue:
        !activeFormTemplate.value && isCategorical.value && categoryValue.value.trim()
          ? categoryValue.value.trim()
          : null,
      payload: payloadNote ?? null,
      mediaId: uploadedMedia?.id ?? null,
      mediaIds: uploadedMediaIds.length > 0 ? uploadedMediaIds : null,
      formAnswers,
      sensorReadings: capturedSensorReadings,
      autoEvaluate: shouldAutoEval,
      evaluationMethod: isCategorical.value ? 'majority' : 'truth-discovery',
      submittedX: Number(props.worker.x.toFixed(2)),
      submittedY: Number(props.worker.y.toFixed(2)),
      submittedLat,
      submittedLng,
      clientTakenAt
    })

    if (uploadedMedia && !ack.media) {
      ack.media = uploadedMedia
    }

    emit('submitted', { task: props.task, ack, uploadedMedia })
    emit('update:show', false)
  } catch (err) {
    const isNetworkErr =
      err instanceof TypeError ||
      (typeof navigator !== 'undefined' && navigator.onLine === false) ||
      (err instanceof Error && /failed to fetch|networkerror|load failed/i.test(err.message))
    if (isNetworkErr) {
      await saveToOfflineQueue(err instanceof Error ? err.message : '网络中断')
    } else {
      message.error(err instanceof Error ? err.message : '提交采集数据失败')
    }
  } finally {
    submitting.value = false
    submitStageText.value = ''
  }
}
</script>

<template>
  <NModal
    :show="show"
    preset="card"
    class="max-w-lg w-[95vw] rounded-2xl"
    :bordered="false"
    :mask-closable="!submitting"
    @update:show="(v) => emit('update:show', v)"
  >
    <template #header>
      <div class="flex items-center gap-2.5 flex-wrap">
        <span
          class="w-8 h-8 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] inline-flex items-center justify-center shrink-0"
        >
          <Camera class="w-4 h-4" :stroke-width="1.85" />
        </span>
        <span class="text-[15px] font-bold text-[var(--crowdos-text)]">
          {{ t('提交采集结果', 'Submit Field Data') }}
        </span>
        <NTag v-if="task" size="tiny" round :type="verificationBadge.type" :bordered="false">
          {{ verificationBadge.label }}
        </NTag>
      </div>
    </template>

    <div v-if="task && worker" class="space-y-4">
      <!-- Task Summary Strip -->
      <div
        class="rounded-2xl p-3.5 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] flex items-start justify-between gap-3"
      >
        <div class="min-w-0">
          <div class="font-semibold text-sm text-[var(--crowdos-text)] leading-snug">
            {{ task.title }}
          </div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-1 flex flex-wrap gap-x-3 gap-y-0.5">
            <span v-if="task.latitude != null && task.longitude != null">
              WGS84 ({{ task.latitude.toFixed(5) }}, {{ task.longitude.toFixed(5) }})
            </span>
            <span v-else>任务点 ({{ task.x.toFixed(1) }}, {{ task.y.toFixed(1) }})</span>
            <span v-if="task.geofenceMeters">电子围栏 {{ formatMeters(task.geofenceMeters) }}</span>
            <span v-else>范围半径 {{ task.radius }}</span>
          </div>
        </div>
        <div class="text-lg font-bold crowdos-mono text-emerald-600 dark:text-emerald-400 shrink-0">
          ¥{{ task.rewardPool }}
        </div>
      </div>

      <!-- Re-Submission Reminder if previously rejected -->
      <NAlert v-if="rejectedReason" type="error" class="rounded-2xl text-xs">
        <strong>上次提交被驳回：</strong>{{ rejectedReason }}。请按要求重新拍摄或补正后提交。
      </NAlert>

      <!-- Live GPS Attachment & Distance Check -->
      <div
        class="rounded-2xl p-3 border text-xs flex items-center justify-between gap-2.5"
        :class="
          isOutOfRadius
            ? 'bg-amber-500/10 border-amber-500/35 text-amber-800 dark:text-amber-200'
            : 'bg-emerald-500/10 border-emerald-500/30 text-emerald-800 dark:text-emerald-200'
        "
      >
        <div class="flex items-start gap-2 min-w-0">
          <AlertTriangle v-if="isOutOfRadius" class="w-4 h-4 shrink-0 mt-0.5 text-amber-500" :stroke-width="1.85" />
          <CheckCircle2 v-else class="w-4 h-4 shrink-0 mt-0.5 text-emerald-500" :stroke-width="1.85" />
          <div class="min-w-0 space-y-0.5">
            <div class="font-semibold">
              {{ isOutOfRadius ? '当前坐标超出电子围栏' : '定位已就绪，将随提交自动核验' }}
            </div>
            <div class="crowdos-mono text-[11px] opacity-90">
              <template v-if="realDistanceMeters !== null">
                实测距任务点 {{ formatMeters(realDistanceMeters) }}
              </template>
              <template v-else>
                我的位置 ({{ worker.x.toFixed(1) }}, {{ worker.y.toFixed(1) }})
                <span v-if="distanceUnits !== null">
                  · 距任务 {{ formatDistanceLabel(distanceUnits, campus) }}
                </span>
              </template>
            </div>
          </div>
        </div>
        <NButton size="tiny" secondary class="shrink-0" @click="emit('request-gps')">
          <template #icon>
            <LocateFixed class="w-3.5 h-3.5" :stroke-width="1.85" />
          </template>
          刷新定位
        </NButton>
      </div>

      <!-- Reference Sample Photo Card -->
      <div
        v-if="referencePhotoSrc"
        class="rounded-2xl p-3 border border-blue-500/25 bg-blue-500/[0.05] flex items-center gap-3"
      >
        <img
          :src="referencePhotoSrc"
          alt="拍摄示范样张"
          class="w-16 h-14 rounded-xl object-cover border border-[var(--crowdos-border)] cursor-pointer shrink-0"
          @click="
            emit('preview-media', {
              url: referencePhotoSrc,
              caption: `标准拍摄示范样张 · ${task.title}`,
              taskId: task.id
            })
          "
        />
        <div class="min-w-0 flex-1 space-y-0.5">
          <div class="inline-flex items-center gap-1 text-xs font-semibold text-[var(--crowdos-accent)]">
            <Eye class="w-3.5 h-3.5" :stroke-width="1.85" />
            <span>标准拍摄示范样张（点击放大）</span>
          </div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] leading-snug">
            参考样张构图与拍摄角度，可大幅提高一次性通过率。
          </div>
        </div>
      </div>

      <!-- Optional Field Watermark Toggle -->
      <div
        class="flex items-center justify-between gap-2 px-3.5 py-2.5 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] text-xs"
      >
        <span class="inline-flex items-center gap-1.5 text-[var(--crowdos-text)] font-medium">
          <ShieldCheck class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.8" />
          <span>现场防伪水印（时间 + WGS84 + 工号）</span>
          <NTag v-if="task.requireWatermark" size="tiny" type="warning" round :bordered="false">
            要求
          </NTag>
        </span>
        <NSwitch v-model:value="watermarkEnabled" size="small" />
      </div>

      <!-- Dynamic Form Schema Capture -->
      <DynamicFormRenderer
        v-if="activeFormTemplate"
        ref="dynamicFormRef"
        :template="activeFormTemplate"
        :watermark="activeWatermarkOptions"
        @change="dynamicDirtyTick++"
      />

      <!-- Free-Form Capture when no template is attached -->
      <template v-else>
        <!-- Spacious Dashed Camera Upload Zone -->
        <div
          class="rounded-2xl p-4 border-2 border-dashed border-blue-500/35 bg-blue-500/[0.04] space-y-3"
        >
          <div class="flex items-center justify-between gap-2">
            <span class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
              <Camera class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.85" />
              现场拍照 / 上传图片
            </span>
            <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
              自动压缩 ≤480KB
            </span>
          </div>

          <div class="grid grid-cols-2 gap-2.5">
            <label
              class="flex items-center justify-center gap-1.5 py-3 px-3 rounded-xl bg-blue-600 hover:bg-blue-700 text-white text-xs font-semibold cursor-pointer active:scale-[0.98] transition-all shadow-sm"
            >
              <Camera class="w-4 h-4" :stroke-width="1.85" />
              <span>{{ t('立即拍照', 'Take Photo') }}</span>
              <input
                type="file"
                accept="image/*"
                capture="environment"
                class="hidden"
                :disabled="compressing || submitting"
                @change="handleFileChange"
              />
            </label>
            <label
              class="flex items-center justify-center gap-1.5 py-3 px-3 rounded-xl border border-[var(--crowdos-border-strong)] bg-[var(--crowdos-surface)] hover:border-blue-500/50 text-[var(--crowdos-text)] text-xs font-medium cursor-pointer active:scale-[0.98] transition-all"
            >
              <ImageIcon class="w-4 h-4 text-[var(--crowdos-text-muted)]" :stroke-width="1.8" />
              <span>{{ t('相册选图', 'Photo Library') }}</span>
              <input
                type="file"
                accept="image/*"
                class="hidden"
                :disabled="compressing || submitting"
                @change="handleFileChange"
              />
            </label>
          </div>

          <div v-if="compressing" class="text-xs text-[var(--crowdos-accent)] text-center py-1 font-medium">
            正在压缩现场图片...
          </div>

          <div
            v-if="pendingPhoto"
            class="flex items-center gap-3 p-2.5 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)]"
          >
            <img
              :src="pendingPhoto.dataUrl"
              alt="压缩照片预览"
              class="w-16 h-16 rounded-xl object-cover border border-[var(--crowdos-border)] cursor-pointer shrink-0"
              @click="previewPendingPhoto"
            />
            <div class="min-w-0 flex-1 space-y-1">
              <div class="flex items-center gap-1.5 flex-wrap">
                <NTag size="tiny" type="success" round :bordered="false">
                  已压缩 {{ formatPhotoSize(pendingPhoto) }}
                </NTag>
              </div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate">
                {{ pendingPhoto.fileName }}
              </div>
              <NInput
                v-model:value="photoCaption"
                size="tiny"
                placeholder="照片说明（选填，例如：南门入口实景）"
                maxlength="120"
              />
            </div>
            <button
              type="button"
              aria-label="移除照片"
              class="w-7 h-7 rounded-lg inline-flex items-center justify-center text-[var(--crowdos-text-muted)] hover:text-rose-500 hover:bg-rose-500/10 border-0 bg-transparent cursor-pointer shrink-0 transition-colors"
              @click="clearPhoto"
            >
              <X class="w-4 h-4" :stroke-width="2" />
            </button>
          </div>
        </div>

        <!-- Optional Measurement / Category / Note -->
        <div class="space-y-3">
          <div class="text-xs font-medium text-[var(--crowdos-text-muted)]">
            {{
              pendingPhoto
                ? '补充测量数据或备注（已附照片，以下选填）'
                : isCategorical
                  ? '选择或输入分类观测值（已拍照可留空）'
                  : '输入观测数值或麦克风采样（已拍照可留空）'
            }}
          </div>

          <template v-if="isCategorical">
            <div class="flex flex-wrap gap-1.5">
              <button
                v-for="lbl in CATEGORY_QUICK_LABELS"
                :key="lbl"
                type="button"
                class="px-3 py-1.5 rounded-xl text-xs font-medium border cursor-pointer transition-colors"
                :class="
                  categoryValue === lbl
                    ? 'bg-blue-600 text-white border-blue-600'
                    : 'bg-[var(--crowdos-surface-muted)] border-[var(--crowdos-border)] text-[var(--crowdos-text)]'
                "
                @click="categoryValue = lbl"
              >
                {{ lbl }}
              </button>
            </div>
            <NInput
              v-model:value="categoryValue"
              size="medium"
              placeholder="分类标签（可选，例如：正常 / 拥堵）"
            />
          </template>

          <template v-else>
            <div class="flex items-center gap-2">
              <NInputNumber
                v-model:value="numericValue"
                size="medium"
                class="flex-1"
                :step="0.5"
                placeholder="观测数值（可选，例如噪音 56.5）"
              />
              <NButton
                size="medium"
                secondary
                type="info"
                :loading="samplingMic"
                @click="handleMicSample"
              >
                <template #icon>
                  <Mic class="w-4 h-4" :stroke-width="1.85" />
                </template>
                测音量
              </NButton>
            </div>
            <div
              v-if="samplingMic || micLevel > 0"
              class="h-2 rounded-full bg-[var(--crowdos-surface-muted)] overflow-hidden"
            >
              <div
                class="h-full bg-gradient-to-r from-emerald-500 via-blue-500 to-amber-500 transition-all duration-100"
                :style="{ width: `${Math.round(micLevel)}%` }"
              />
            </div>
          </template>

          <NInput
            v-model:value="textNote"
            type="textarea"
            :autosize="{ minRows: 2, maxRows: 3 }"
            size="medium"
            placeholder="现场文字备注（选填，例如：天气晴朗，人流较少）"
            maxlength="300"
          />
        </div>
      </template>

      <!-- Multimodal Terminal Sensing Suite -->
      <MultimodalSensorBar
        ref="sensorBarRef"
        :disabled="submitting"
        @update:readings="(r) => (multimodalReadings = r)"
        @noise-sampled="handleMultimodalNoiseSampled"
      />

      <!-- Verification Mode Explanation -->
      <div class="flex items-start gap-2 text-[11px] text-[var(--crowdos-text-muted)] leading-relaxed">
        <Info class="w-3.5 h-3.5 shrink-0 mt-0.5 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
        <span>
          <template v-if="isManualReview">
            本任务为<strong>人工审核</strong>模式：提交后进入待审核状态，核验通过并结单后发放奖励。
          </template>
          <template v-else-if="String(task.verificationMode).toUpperCase() === 'AUTO_RULE'">
            本任务为<strong>规则自动验收</strong>模式：满足任务约束后自动通过。
          </template>
          <template v-else>
            本任务为<strong>群体真值</strong>模式：集齐多人提交后由平台聚合真值并结算奖励。
          </template>
        </span>
      </div>
    </div>

    <template #footer>
      <div class="flex items-center justify-between gap-2">
        <span class="text-xs text-[var(--crowdos-text-muted)] truncate">
          {{
            submitStageText ||
            (sensorReadingsCount > 0
              ? `已附 ${sensorReadingsCount} 项传感读数${pendingPhoto ? ' + 现场照片' : ''}`
              : pendingPhoto
                ? '已附照片，可直接提交'
                : '支持照片 / 数值 / 传感 / 备注提交')
          }}
        </span>
        <div class="flex items-center gap-2 shrink-0">
          <NButton size="medium" :disabled="submitting" @click="emit('update:show', false)">
            {{ t('取消', 'Cancel') }}
          </NButton>
          <NButton
            type="primary"
            size="medium"
            class="font-semibold"
            :disabled="!canSubmit"
            :loading="submitting"
            @click="handleSubmit"
          >
            <template #icon>
              <Send class="w-4 h-4" :stroke-width="1.85" />
            </template>
            {{ t('确认提交', 'Submit') }}
          </NButton>
        </div>
      </div>
    </template>
  </NModal>
</template>
