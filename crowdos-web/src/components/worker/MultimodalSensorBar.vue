<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { NButton, NInput, NSlider, NTag, useMessage } from 'naive-ui'
import {
  AlertTriangle,
  Camera,
  ChevronDown,
  ChevronUp,
  Compass,
  Mic,
  Navigation,
  QrCode,
  Radio,
  Square,
  Trash2,
  Video,
  Volume2
} from 'lucide-vue-next'
import { formatCompassBearing, normalizeHeadingDeg, sampleAmbientNoiseDb } from './workerUtils'

interface DetectedBarcodeLike {
  rawValue?: string
  format?: string
}

interface BarcodeDetectorLike {
  detect: (source: ImageBitmapSource) => Promise<DetectedBarcodeLike[]>
}

interface BarcodeDetectorConstructorLike {
  new (options?: { formats?: string[] }): BarcodeDetectorLike
  getSupportedFormats?: () => Promise<string[]>
}

type WindowWithSensors = Window & {
  BarcodeDetector?: BarcodeDetectorConstructorLike
}

type DeviceOrientationEventWithPermission = typeof DeviceOrientationEvent & {
  requestPermission?: () => Promise<'granted' | 'denied'>
}

type DeviceOrientationWithCompass = DeviceOrientationEvent & {
  webkitCompassHeading?: number
}

const MAX_AUDIO_RECORD_SEC = 15

defineProps<{
  disabled?: boolean
}>()

const emit = defineEmits<{
  (e: 'update:readings', readings: Record<string, unknown>): void
  (e: 'noise-sampled', db: number): void
}>()

const message = useMessage()
const expanded = ref(false)

/* ---------- 1. Barcode / QR Scanning ---------- */
const barcodeValue = ref('')
const barcodeScanning = ref(false)
const barcodeStatusText = ref('')
const liveCameraActive = ref(false)
const barcodeVideoRef = ref<HTMLVideoElement | null>(null)
let barcodeStream: MediaStream | null = null
let barcodeScanTimer: number | null = null

const hasNativeBarcodeDetector = computed<boolean>(
  () =>
    typeof window !== 'undefined' &&
    typeof (window as WindowWithSensors).BarcodeDetector === 'function'
)

const canLiveCameraScan = computed<boolean>(
  () =>
    hasNativeBarcodeDetector.value &&
    typeof navigator !== 'undefined' &&
    Boolean(navigator.mediaDevices?.getUserMedia)
)

function createBarcodeDetector(): BarcodeDetectorLike | null {
  const Ctor = (window as WindowWithSensors).BarcodeDetector
  if (!Ctor) return null
  try {
    return new Ctor({
      formats: ['qr_code', 'code_128', 'ean_13', 'ean_8', 'code_39', 'upc_a', 'upc_e', 'data_matrix']
    })
  } catch {
    try {
      return new Ctor()
    } catch {
      return null
    }
  }
}

function stopLiveBarcodeScan(): void {
  if (barcodeScanTimer !== null) {
    window.clearInterval(barcodeScanTimer)
    barcodeScanTimer = null
  }
  if (barcodeStream) {
    barcodeStream.getTracks().forEach((t) => {
      try {
        t.stop()
      } catch {
        // Ignore stop errors
      }
    })
    barcodeStream = null
  }
  if (barcodeVideoRef.value) {
    barcodeVideoRef.value.srcObject = null
  }
  liveCameraActive.value = false
}

async function startLiveBarcodeScan(): Promise<void> {
  if (liveCameraActive.value) {
    stopLiveBarcodeScan()
    return
  }
  const detector = createBarcodeDetector()
  if (!detector) {
    barcodeStatusText.value = '当前浏览器不支持原生 BarcodeDetector，请直接使用下方手动输入。'
    message.warning('当前浏览器不支持原生扫码 API，请手动输入资产编号')
    return
  }
  if (typeof navigator === 'undefined' || !navigator.mediaDevices?.getUserMedia) {
    barcodeStatusText.value = '摄像头不可用（需 HTTPS 安全环境），可拍图识码或手动录入编号。'
    return
  }
  barcodeStatusText.value = '正在打开后置摄像头扫码...'
  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: { ideal: 'environment' } },
      audio: false
    })
    barcodeStream = stream
    liveCameraActive.value = true
    window.setTimeout(async () => {
      const video = barcodeVideoRef.value
      if (!video || !barcodeStream) return
      video.srcObject = barcodeStream
      try {
        await video.play()
      } catch {
        // Ignore autoplay warning
      }
      barcodeStatusText.value = '请将资产二维码或条形码对准取景框...'
      barcodeScanTimer = window.setInterval(async () => {
        if (!liveCameraActive.value || !barcodeVideoRef.value || barcodeVideoRef.value.readyState < 2) {
          return
        }
        try {
          const hits = await detector.detect(barcodeVideoRef.value)
          const raw = hits.find((h) => h.rawValue && h.rawValue.trim())?.rawValue?.trim()
          if (raw) {
            barcodeValue.value = raw
            barcodeStatusText.value = `已识别条码：${raw}`
            message.success(`扫码成功：${raw}`)
            stopLiveBarcodeScan()
          }
        } catch {
          // Ignore single frame decode failures
        }
      }, 320)
    }, 60)
  } catch {
    stopLiveBarcodeScan()
    barcodeStatusText.value = '未获取到摄像头权限，可改用拍图识码或手动输入资产编号。'
    message.warning('无法打开摄像头，请改用手动输入资产编号')
  }
}

async function decodeImageElement(file: File): Promise<ImageBitmapSource> {
  if (typeof createImageBitmap === 'function') {
    return await createImageBitmap(file)
  }
  return await new Promise<HTMLImageElement>((resolve, reject) => {
    const img = new Image()
    const objUrl = URL.createObjectURL(file)
    img.onload = () => {
      URL.revokeObjectURL(objUrl)
      resolve(img)
    }
    img.onerror = () => {
      URL.revokeObjectURL(objUrl)
      reject(new Error('无法读取所选条码图片'))
    }
    img.src = objUrl
  })
}

async function handleBarcodeFileScan(event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return

  const detector = createBarcodeDetector()
  if (!detector) {
    barcodeStatusText.value = '当前浏览器暂不支持原生 BarcodeDetector 图像识码，请在下方手动输入资产编码。'
    message.warning('当前浏览器不支持原生识码，请手动录入条码')
    return
  }

  barcodeScanning.value = true
  barcodeStatusText.value = '正在解析图片中的二维码 / 条码...'
  try {
    const src = await decodeImageElement(file)
    const results = await detector.detect(src)
    if ('close' in src && typeof src.close === 'function') {
      src.close()
    }
    const found = results.find((r) => r.rawValue && r.rawValue.trim())?.rawValue?.trim()
    if (found) {
      barcodeValue.value = found
      barcodeStatusText.value = `已从图片识别：${found}`
      message.success(`已识别条码：${found}`)
    } else {
      barcodeStatusText.value = '未在图片中检测到清晰条码/二维码，请重新对焦拍摄或手动输入。'
      message.info('未识别到清晰条码，可手动输入')
    }
  } catch (err) {
    barcodeStatusText.value = err instanceof Error ? err.message : '条码识别失败，请手动输入'
    message.warning('条码识别失败，请手动输入编号')
  } finally {
    barcodeScanning.value = false
  }
}

/* ---------- 2. Field Audio Memo (MediaRecorder) ---------- */
const isRecordingAudio = ref(false)
const audioElapsedSec = ref(0)
const audioDurationSec = ref<number | null>(null)
const audioMimeType = ref<string | null>(null)
const audioPreviewUrl = ref<string | null>(null)
const audioErrorText = ref('')

let mediaRecorder: MediaRecorder | null = null
let audioStream: MediaStream | null = null
let audioChunks: BlobPart[] = []
let audioRecordStartAt = 0
let audioTickTimer: number | null = null
let audioStopTimeout: number | null = null

function pickSupportedAudioMime(): string {
  if (typeof MediaRecorder === 'undefined' || typeof MediaRecorder.isTypeSupported !== 'function') {
    return ''
  }
  const candidates = [
    'audio/webm;codecs=opus',
    'audio/webm',
    'audio/mp4',
    'audio/ogg;codecs=opus',
    'audio/ogg'
  ]
  for (const mime of candidates) {
    if (MediaRecorder.isTypeSupported(mime)) return mime
  }
  return ''
}

function clearAudioTimersAndStream(): void {
  if (audioTickTimer !== null) {
    window.clearInterval(audioTickTimer)
    audioTickTimer = null
  }
  if (audioStopTimeout !== null) {
    window.clearTimeout(audioStopTimeout)
    audioStopTimeout = null
  }
  if (audioStream) {
    audioStream.getTracks().forEach((t) => {
      try {
        t.stop()
      } catch {
        // Ignore stop errors
      }
    })
    audioStream = null
  }
}

function revokeAudioPreview(): void {
  if (audioPreviewUrl.value) {
    try {
      URL.revokeObjectURL(audioPreviewUrl.value)
    } catch {
      // Ignore revoke errors
    }
    audioPreviewUrl.value = null
  }
}

function clearAudioRecording(): void {
  stopAudioRecording(true)
  revokeAudioPreview()
  audioDurationSec.value = null
  audioMimeType.value = null
  audioElapsedSec.value = 0
  audioErrorText.value = ''
}

function stopAudioRecording(discard = false): void {
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    if (discard) {
      mediaRecorder.onstop = null
      mediaRecorder.ondataavailable = null
    }
    try {
      mediaRecorder.stop()
    } catch {
      // Ignore stop errors
    }
  }
  mediaRecorder = null
  isRecordingAudio.value = false
  clearAudioTimersAndStream()
}

async function toggleAudioRecording(): Promise<void> {
  if (isRecordingAudio.value) {
    stopAudioRecording(false)
    return
  }
  audioErrorText.value = ''
  if (
    typeof navigator === 'undefined' ||
    !navigator.mediaDevices?.getUserMedia ||
    typeof MediaRecorder === 'undefined'
  ) {
    audioErrorText.value = '当前浏览器或非 HTTPS 环境不支持 MediaRecorder 录音，请使用文字备注代替。'
    message.warning('当前环境不支持麦克风录音')
    return
  }

  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true, video: false })
    audioStream = stream
    audioChunks = []
    revokeAudioPreview()
    audioDurationSec.value = null
    audioMimeType.value = null

    const preferredMime = pickSupportedAudioMime()
    const recorder = preferredMime
      ? new MediaRecorder(stream, { mimeType: preferredMime })
      : new MediaRecorder(stream)
    mediaRecorder = recorder
    audioRecordStartAt = Date.now()
    audioElapsedSec.value = 0
    isRecordingAudio.value = true

    recorder.ondataavailable = (ev: BlobEvent) => {
      if (ev.data && ev.data.size > 0) {
        audioChunks.push(ev.data)
      }
    }

    recorder.onstop = () => {
      const elapsed = Math.max(0.1, Number(((Date.now() - audioRecordStartAt) / 1000).toFixed(1)))
      const finalMime = recorder.mimeType || preferredMime || 'audio/webm'
      if (audioChunks.length > 0) {
        const blob = new Blob(audioChunks, { type: finalMime })
        revokeAudioPreview()
        audioPreviewUrl.value = URL.createObjectURL(blob)
        audioDurationSec.value = Math.min(MAX_AUDIO_RECORD_SEC, elapsed)
        audioMimeType.value = finalMime
        message.success(`现场录音已保存（${audioDurationSec.value.toFixed(1)}s）`)
      }
      isRecordingAudio.value = false
      clearAudioTimersAndStream()
    }

    recorder.start(250)
    audioTickTimer = window.setInterval(() => {
      audioElapsedSec.value = Math.min(
        MAX_AUDIO_RECORD_SEC,
        Number(((Date.now() - audioRecordStartAt) / 1000).toFixed(1))
      )
    }, 100)
    audioStopTimeout = window.setTimeout(() => {
      if (isRecordingAudio.value) {
        message.info(`已达 ${MAX_AUDIO_RECORD_SEC} 秒录音上限，自动完成录制`)
        stopAudioRecording(false)
      }
    }, MAX_AUDIO_RECORD_SEC * 1000)
  } catch {
    clearAudioTimersAndStream()
    isRecordingAudio.value = false
    audioErrorText.value = '麦克风权限被拒绝或设备无麦克风，请检查浏览器权限设置。'
    message.warning('无法访问麦克风，请检查权限或使用文字说明')
  }
}

/* ---------- 3. Compass Heading (DeviceOrientationEvent + Manual Fallback) ---------- */
const compassHeadingDeg = ref<number | null>(null)
const compassListening = ref(false)
const compassStatusText = ref('')
let compassEventBound: 'deviceorientationabsolute' | 'deviceorientation' | null = null

const compassBearingLabel = computed<string>(() =>
  compassHeadingDeg.value !== null ? formatCompassBearing(compassHeadingDeg.value) : '未采集朝向'
)

const handleOrientationEvent = (ev: Event): void => {
  const oe = ev as DeviceOrientationWithCompass
  let rawHeading: number | null = null
  if (typeof oe.webkitCompassHeading === 'number' && Number.isFinite(oe.webkitCompassHeading)) {
    rawHeading = oe.webkitCompassHeading
  } else if (typeof oe.alpha === 'number' && Number.isFinite(oe.alpha)) {
    rawHeading = (360 - oe.alpha) % 360
  }
  if (rawHeading !== null) {
    compassHeadingDeg.value = normalizeHeadingDeg(rawHeading)
    compassStatusText.value = `实时罗盘：${formatCompassBearing(compassHeadingDeg.value)}`
  }
}

function stopCompassListener(): void {
  if (compassEventBound && typeof window !== 'undefined') {
    window.removeEventListener(compassEventBound, handleOrientationEvent)
  }
  compassEventBound = null
  compassListening.value = false
}

async function toggleCompassSensor(): Promise<void> {
  if (compassListening.value) {
    stopCompassListener()
    if (compassHeadingDeg.value !== null) {
      compassStatusText.value = `已锁定朝向：${formatCompassBearing(compassHeadingDeg.value)}`
      message.success(`已锁定拍摄朝向：${formatCompassBearing(compassHeadingDeg.value)}`)
    }
    return
  }

  if (typeof window === 'undefined' || typeof DeviceOrientationEvent === 'undefined') {
    compassStatusText.value = '当前设备不支持电子罗盘传感器，请拖动下方滑块手动设置拍摄朝向。'
    if (compassHeadingDeg.value === null) compassHeadingDeg.value = 0
    return
  }

  const OrientationCtor = DeviceOrientationEvent as DeviceOrientationEventWithPermission
  if (typeof OrientationCtor.requestPermission === 'function') {
    try {
      const perm = await OrientationCtor.requestPermission()
      if (perm !== 'granted') {
        compassStatusText.value = 'iOS 方向传感器权限未授权，请拖动下方滑块手动设定朝向角。'
        message.warning('未授予罗盘权限，可拖动滑块手动设置朝向')
        return
      }
    } catch {
      compassStatusText.value = '请求罗盘权限失败（需 HTTPS 环境），请使用下方滑块手动调节。'
      return
    }
  }

  const eventName =
    'ondeviceorientationabsolute' in window ? 'deviceorientationabsolute' : 'deviceorientation'
  compassEventBound = eventName
  compassListening.value = true
  compassStatusText.value = '正在读取电子罗盘（如设备无传感器请拖动下方滑块）...'
  window.addEventListener(eventName, handleOrientationEvent)
}

function setManualCompass(deg: number): void {
  stopCompassListener()
  compassHeadingDeg.value = normalizeHeadingDeg(deg)
  compassStatusText.value = `手动设定：${formatCompassBearing(compassHeadingDeg.value)}`
}

function clearCompass(): void {
  stopCompassListener()
  compassHeadingDeg.value = null
  compassStatusText.value = ''
}

/* ---------- 4. Ambient Noise dB Sampling ---------- */
const ambientNoiseDb = ref<number | null>(null)
const ambientNoiseSimulated = ref(false)
const samplingNoise = ref(false)
const noiseMeterPct = ref(0)

async function handleSampleNoise(): Promise<void> {
  samplingNoise.value = true
  noiseMeterPct.value = 12
  try {
    const res = await sampleAmbientNoiseDb((pct) => {
      noiseMeterPct.value = pct
    })
    ambientNoiseDb.value = Number(res.db.toFixed(1))
    ambientNoiseSimulated.value = res.simulated
    emit('noise-sampled', ambientNoiseDb.value)
    if (res.simulated) {
      message.warning(`麦克风不可用，已生成模拟环境噪声 ${ambientNoiseDb.value} dB`)
    } else {
      message.success(`已采集环境噪声 ${ambientNoiseDb.value} dB`)
    }
  } finally {
    samplingNoise.value = false
  }
}

function clearNoise(): void {
  ambientNoiseDb.value = null
  ambientNoiseSimulated.value = false
  noiseMeterPct.value = 0
}

/* ---------- Aggregated sensorReadings Map ---------- */
const sensorReadings = computed<Record<string, unknown>>(() => {
  const map: Record<string, unknown> = {}
  const trimmedCode = barcodeValue.value.trim()
  if (trimmedCode) {
    map.barcode = trimmedCode
  }
  if (audioDurationSec.value !== null && audioDurationSec.value > 0) {
    map.audioDurationSec = audioDurationSec.value
    if (audioMimeType.value) {
      map.audioMimeType = audioMimeType.value
    }
  }
  if (compassHeadingDeg.value !== null) {
    map.compassHeadingDeg = compassHeadingDeg.value
  }
  if (ambientNoiseDb.value !== null) {
    map.ambientNoiseDb = ambientNoiseDb.value
  }
  return map
})

const attachedModalityCount = computed<number>(() => {
  let count = 0
  if (barcodeValue.value.trim()) count += 1
  if (audioDurationSec.value !== null) count += 1
  if (compassHeadingDeg.value !== null) count += 1
  if (ambientNoiseDb.value !== null) count += 1
  return count
})

watch(
  sensorReadings,
  (val) => {
    emit('update:readings', val)
  },
  { deep: true }
)

function getSensorReadings(): Record<string, unknown> {
  return { ...sensorReadings.value }
}

function reset(): void {
  stopLiveBarcodeScan()
  clearAudioRecording()
  stopCompassListener()
  barcodeValue.value = ''
  barcodeStatusText.value = ''
  compassHeadingDeg.value = null
  compassStatusText.value = ''
  ambientNoiseDb.value = null
  ambientNoiseSimulated.value = false
  noiseMeterPct.value = 0
  expanded.value = false
}

onBeforeUnmount(() => {
  stopLiveBarcodeScan()
  stopAudioRecording(true)
  revokeAudioPreview()
  stopCompassListener()
})

defineExpose({ getSensorReadings, reset })
</script>

<template>
  <div class="rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] overflow-hidden">
    <!-- Collapsible Header Bar -->
    <button
      type="button"
      class="w-full px-3.5 py-3 flex items-center justify-between gap-2 text-left bg-transparent border-0 cursor-pointer hover:bg-blue-500/[0.04] transition-colors"
      @click="expanded = !expanded"
    >
      <div class="min-w-0 flex items-center gap-2 flex-wrap">
        <span
          class="w-7 h-7 rounded-lg bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] inline-flex items-center justify-center shrink-0"
        >
          <Radio class="w-4 h-4" :stroke-width="1.8" />
        </span>
        <span class="text-xs font-semibold text-[var(--crowdos-text)]">
          多模态传感（扫码 / 录音 / 罗盘 / 噪声）
        </span>
        <NTag v-if="attachedModalityCount > 0" size="tiny" round type="success" :bordered="false">
          已采集 {{ attachedModalityCount }} 项
        </NTag>
      </div>
      <span
        class="inline-flex items-center gap-0.5 text-xs text-[var(--crowdos-accent)] shrink-0 font-medium"
      >
        <span>{{ expanded ? '收起' : '展开' }}</span>
        <ChevronUp v-if="expanded" class="w-3.5 h-3.5" :stroke-width="1.85" />
        <ChevronDown v-else class="w-3.5 h-3.5" :stroke-width="1.85" />
      </span>
    </button>

    <!-- Collapsed Summary Pills when sensors already collected -->
    <div v-if="!expanded && attachedModalityCount > 0" class="px-3.5 pb-3 flex flex-wrap gap-1.5">
      <span
        v-if="barcodeValue.trim()"
        class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text)] crowdos-mono"
      >
        <QrCode class="w-3 h-3 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
        {{ barcodeValue.trim() }}
      </span>
      <span
        v-if="audioDurationSec !== null"
        class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text)] crowdos-mono"
      >
        <Mic class="w-3 h-3 text-amber-500" :stroke-width="1.8" />
        录音 {{ audioDurationSec.toFixed(1) }}s
      </span>
      <span
        v-if="compassHeadingDeg !== null"
        class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text)]"
      >
        <Compass class="w-3 h-3 text-blue-500" :stroke-width="1.8" />
        {{ compassBearingLabel }}
      </span>
      <span
        v-if="ambientNoiseDb !== null"
        class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] font-medium bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[var(--crowdos-text)] crowdos-mono"
      >
        <Volume2 class="w-3 h-3 text-emerald-500" :stroke-width="1.8" />
        {{ ambientNoiseDb }} dB
      </span>
    </div>

    <!-- Expanded 4-Modality Sensor Panel -->
    <div v-if="expanded" class="px-3.5 pb-3.5 pt-2 space-y-2.5 border-t border-[var(--crowdos-border)]">
      <!-- 1. Asset QR / Barcode Scanner -->
      <div
        class="rounded-xl p-3 bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-2"
      >
        <div class="flex items-center justify-between gap-2">
          <span class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
            <QrCode class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="1.8" />
            资产二维码 / 条码扫描
          </span>
          <NTag v-if="barcodeValue.trim()" size="tiny" round type="success" :bordered="false">
            已录入
          </NTag>
        </div>

        <div class="flex flex-wrap gap-1.5">
          <NButton
            v-if="canLiveCameraScan"
            size="tiny"
            :type="liveCameraActive ? 'error' : 'primary'"
            :secondary="!liveCameraActive"
            :disabled="disabled"
            @click="startLiveBarcodeScan"
          >
            <template #icon>
              <Square v-if="liveCameraActive" class="w-3 h-3" :stroke-width="1.85" />
              <Video v-else class="w-3 h-3" :stroke-width="1.85" />
            </template>
            {{ liveCameraActive ? '停止镜头' : '镜头扫码' }}
          </NButton>
          <label
            class="inline-flex items-center gap-1 px-2.5 py-1 rounded-lg text-xs font-medium border border-[var(--crowdos-border)] bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] cursor-pointer hover:opacity-90"
            :class="{ 'opacity-50 pointer-events-none': disabled || barcodeScanning }"
          >
            <Camera class="w-3.5 h-3.5" :stroke-width="1.8" />
            <span>{{ barcodeScanning ? '识码中...' : '拍图识码' }}</span>
            <input
              type="file"
              accept="image/*"
              capture="environment"
              class="hidden"
              :disabled="disabled || barcodeScanning"
              @change="handleBarcodeFileScan"
            />
          </label>
          <NButton
            v-if="barcodeValue.trim()"
            size="tiny"
            quaternary
            type="error"
            :disabled="disabled"
            @click="
              () => {
                barcodeValue = ''
                barcodeStatusText = ''
              }
            "
          >
            清空
          </NButton>
        </div>

        <div v-if="liveCameraActive" class="rounded-xl overflow-hidden bg-slate-950 relative">
          <video ref="barcodeVideoRef" playsinline muted class="w-full max-h-40 object-cover" />
          <div class="absolute inset-0 pointer-events-none flex items-center justify-center">
            <div class="w-40 h-20 border-2 border-emerald-400/90 rounded-lg shadow-sm" />
          </div>
        </div>

        <NInput
          v-model:value="barcodeValue"
          size="small"
          clearable
          :disabled="disabled"
          placeholder="扫码自动填入，或手动输入资产二维码/条码编号"
          maxlength="128"
        />

        <div v-if="barcodeStatusText" class="text-[11px] text-[var(--crowdos-text-muted)]">
          {{ barcodeStatusText }}
        </div>
      </div>

      <!-- 2. Field Audio Memo (MediaRecorder) -->
      <div
        class="rounded-xl p-3 bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-2"
      >
        <div class="flex items-center justify-between gap-2">
          <span class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
            <Mic class="w-3.5 h-3.5 text-amber-500" :stroke-width="1.8" />
            现场录音备忘（最长 {{ MAX_AUDIO_RECORD_SEC }}s）
          </span>
          <NTag v-if="isRecordingAudio" size="tiny" round type="error">
            录制中 {{ audioElapsedSec.toFixed(1) }}s / {{ MAX_AUDIO_RECORD_SEC }}s
          </NTag>
          <NTag v-else-if="audioDurationSec !== null" size="tiny" round type="success" :bordered="false">
            已录 {{ audioDurationSec.toFixed(1) }}s
          </NTag>
        </div>

        <div class="flex flex-wrap items-center gap-1.5">
          <NButton
            size="tiny"
            :type="isRecordingAudio ? 'error' : 'warning'"
            :secondary="!isRecordingAudio"
            :disabled="disabled"
            @click="toggleAudioRecording"
          >
            <template #icon>
              <Square v-if="isRecordingAudio" class="w-3 h-3" :stroke-width="1.85" />
              <Mic v-else class="w-3 h-3" :stroke-width="1.85" />
            </template>
            {{ isRecordingAudio ? '停止录音' : audioPreviewUrl ? '重新录音' : '开始录音' }}
          </NButton>
          <NButton
            v-if="audioPreviewUrl || audioDurationSec !== null"
            size="tiny"
            quaternary
            type="error"
            :disabled="disabled"
            @click="clearAudioRecording"
          >
            <template #icon>
              <Trash2 class="w-3 h-3" :stroke-width="1.85" />
            </template>
            删除录音
          </NButton>
          <span v-if="audioMimeType" class="text-[10px] text-[var(--crowdos-text-muted)] crowdos-mono truncate">
            {{ audioMimeType }}
          </span>
        </div>

        <audio v-if="audioPreviewUrl" :src="audioPreviewUrl" controls class="w-full h-9 rounded-lg" />

        <div
          v-if="audioErrorText"
          class="flex items-start gap-1.5 text-[11px] text-amber-600 dark:text-amber-300"
        >
          <AlertTriangle class="w-3.5 h-3.5 shrink-0 mt-0.5" :stroke-width="1.8" />
          <span>{{ audioErrorText }}</span>
        </div>
      </div>

      <!-- 3. Compass Camera Heading -->
      <div
        class="rounded-xl p-3 bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-2"
      >
        <div class="flex items-center justify-between gap-2">
          <span class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
            <Compass class="w-3.5 h-3.5 text-blue-500" :stroke-width="1.8" />
            指南针拍摄朝向角
          </span>
          <div class="flex items-center gap-1.5">
            <span
              v-if="compassHeadingDeg !== null"
              class="inline-flex items-center justify-center w-5 h-5 rounded-full bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] transition-transform"
              :style="{ transform: `rotate(${compassHeadingDeg}deg)` }"
              aria-hidden="true"
            >
              <Navigation class="w-3 h-3" :stroke-width="2" />
            </span>
            <NTag
              size="tiny"
              round
              :type="compassHeadingDeg !== null ? 'primary' : 'default'"
              :bordered="false"
            >
              {{ compassBearingLabel }}
            </NTag>
          </div>
        </div>

        <div class="flex flex-wrap items-center gap-1.5">
          <NButton
            size="tiny"
            :type="compassListening ? 'success' : 'info'"
            :secondary="!compassListening"
            :disabled="disabled"
            @click="toggleCompassSensor"
          >
            <template #icon>
              <Compass class="w-3 h-3" :stroke-width="1.85" />
            </template>
            {{ compassListening ? '锁定当前朝向' : '开启实时罗盘' }}
          </NButton>
          <NButton size="tiny" quaternary :disabled="disabled" @click="setManualCompass(0)">北 0°</NButton>
          <NButton size="tiny" quaternary :disabled="disabled" @click="setManualCompass(90)">东 90°</NButton>
          <NButton size="tiny" quaternary :disabled="disabled" @click="setManualCompass(180)">南 180°</NButton>
          <NButton size="tiny" quaternary :disabled="disabled" @click="setManualCompass(270)">西 270°</NButton>
          <NButton
            v-if="compassHeadingDeg !== null"
            size="tiny"
            quaternary
            type="error"
            :disabled="disabled"
            @click="clearCompass"
          >
            清除
          </NButton>
        </div>

        <div class="flex items-center gap-2.5 pt-0.5">
          <span class="text-[11px] text-[var(--crowdos-text-muted)] shrink-0">手动 0–359°</span>
          <NSlider
            :value="compassHeadingDeg ?? 0"
            :min="0"
            :max="359"
            :step="1"
            :disabled="disabled"
            class="flex-1"
            @update:value="(v: number) => setManualCompass(v)"
          />
          <span class="text-[11px] crowdos-mono text-[var(--crowdos-text)] w-9 text-right shrink-0">
            {{ compassHeadingDeg !== null ? `${compassHeadingDeg}°` : '--°' }}
          </span>
        </div>

        <div v-if="compassStatusText" class="text-[11px] text-[var(--crowdos-text-muted)]">
          {{ compassStatusText }}
        </div>
      </div>

      <!-- 4. Ambient Noise dB Sampling -->
      <div
        class="rounded-xl p-3 bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] space-y-2"
      >
        <div class="flex items-center justify-between gap-2">
          <span class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
            <Volume2 class="w-3.5 h-3.5 text-emerald-500" :stroke-width="1.8" />
            环境噪声分贝采样
          </span>
          <NTag v-if="ambientNoiseDb !== null" size="tiny" round type="success" :bordered="false">
            {{ ambientNoiseDb }} dB{{ ambientNoiseSimulated ? ' (模拟)' : '' }}
          </NTag>
        </div>

        <div class="flex flex-wrap items-center gap-1.5">
          <NButton
            size="tiny"
            type="info"
            secondary
            :loading="samplingNoise"
            :disabled="disabled"
            @click="handleSampleNoise"
          >
            <template #icon>
              <Volume2 class="w-3 h-3" :stroke-width="1.85" />
            </template>
            {{ ambientNoiseDb !== null ? '重新采样噪声' : '一键测环境噪声' }}
          </NButton>
          <NButton
            v-if="ambientNoiseDb !== null"
            size="tiny"
            quaternary
            type="error"
            :disabled="disabled"
            @click="clearNoise"
          >
            清除
          </NButton>
          <span class="text-[11px] text-[var(--crowdos-text-muted)]">
            自动附入本次提交的传感读数
          </span>
        </div>

        <div
          v-if="samplingNoise || noiseMeterPct > 0"
          class="h-2 rounded-full bg-[var(--crowdos-surface-muted)] overflow-hidden"
        >
          <div
            class="h-full bg-gradient-to-r from-emerald-500 via-blue-500 to-amber-500 transition-all duration-100"
            :style="{ width: `${Math.round(noiseMeterPct)}%` }"
          />
        </div>
      </div>
    </div>
  </div>
</template>
