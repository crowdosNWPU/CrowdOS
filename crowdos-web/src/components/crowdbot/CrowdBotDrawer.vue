<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import {
  NButton,
  NCollapseTransition,
  NDrawer,
  NDrawerContent,
  NInput,
  NSpace,
  NTag,
  NTooltip,
  useMessage
} from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { AgentStatusResponse, AgentToolStep, WorkspaceMode } from '@/types/crowdos'
import { renderMarkdownLite } from './markdownLite'

interface ChatMessageItem {
  id: string
  role: 'user' | 'assistant'
  content: string
  images?: string[]
  timestamp: number
  toolSteps?: AgentToolStep[]
  recommendedAlgorithm?: string | null
  memoHit?: boolean
  usedLlm?: boolean
  mode?: string
  toolsExpanded?: boolean
}

interface QuickChipItem {
  label: string
  prompt: string
}

const CUSTOM_LLM_STORAGE_KEY = 'crowdos_crowdbot_custom_llm'

const props = defineProps<{
  show: boolean
  workspaceMode: WorkspaceMode
  activeRoute: string
  selectedTaskId?: string | null
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const store = useAppStore()
const message = useMessage()

const sessionId = ref<string>(`crowdbot-${Date.now().toString(36)}`)
const agentStatus = ref<AgentStatusResponse | null>(null)
const messages = ref<ChatMessageItem[]>([])
const draftText = ref('')
const pendingImages = ref<string[]>([])
const capturingScreen = ref(false)
const fileInputRef = ref<HTMLInputElement | null>(null)
const sending = ref(false)
const resetting = ref(false)
const settingsOpen = ref(false)
const threadScrollRef = ref<HTMLDivElement | null>(null)

const MAX_PENDING_IMAGES = 3
const DEFAULT_SCREENSHOT_PROMPT = '请帮我看看这张 CrowdOS 网站截图，各个区域和按钮分别都是干嘛的？'

const customLlm = reactive({
  baseUrl: '',
  model: '',
  apiKey: ''
})

function loadSavedCustomLlm(): void {
  try {
    const raw = sessionStorage.getItem(CUSTOM_LLM_STORAGE_KEY)
    if (!raw) return
    const parsed = JSON.parse(raw) as Partial<typeof customLlm>
    customLlm.baseUrl = parsed.baseUrl ?? ''
    customLlm.model = parsed.model ?? ''
    customLlm.apiKey = parsed.apiKey ?? ''
  } catch {
    // Ignore storage errors
  }
}

function saveCustomLlm(): void {
  try {
    if (customLlm.baseUrl || customLlm.model || customLlm.apiKey) {
      sessionStorage.setItem(CUSTOM_LLM_STORAGE_KEY, JSON.stringify({ ...customLlm }))
    } else {
      sessionStorage.removeItem(CUSTOM_LLM_STORAGE_KEY)
    }
  } catch {
    // Ignore storage errors
  }
}

function clearCustomLlm(): void {
  customLlm.baseUrl = ''
  customLlm.model = ''
  customLlm.apiKey = ''
  saveCustomLlm()
  message.info('已清空自定义端点配置，恢复服务端默认模式')
}

const hasCustomEndpoint = computed<boolean>(() => Boolean(customLlm.baseUrl.trim()))

const timeGreeting = computed<string>(() => {
  const hour = new Date().getHours()
  if (hour >= 5 && hour < 12) return '上午好，我是 CrowdBot'
  if (hour >= 12 && hour < 14) return '中午好，我是 CrowdBot'
  if (hour >= 14 && hour < 18) return '下午好，我是 CrowdBot'
  return '晚上好，我是 CrowdBot'
})

const workspaceSubtitle = computed<string>(() => {
  if (props.workspaceMode === 'RESEARCH') {
    return '西工大 CrowdOS 科研实验智能导游 · 算法横评与论文导出助手'
  }
  if (props.workspaceMode === 'WORKER') {
    return '西工大 CrowdOS 真人采集随行助手 · 接单拍照一问即答'
  }
  return '西工大 CrowdOS 实景采集智能导游 · 派单诊断与审图好帮手'
})

const backendBadge = computed<{ label: string; type: 'success' | 'info' | 'default'; detail: string }>(() => {
  if (hasCustomEndpoint.value) {
    return {
      label: `自定义端点 · ${customLlm.model.trim() || 'OpenAI/SLM'}`,
      type: 'success',
      detail: `当前将请求发送至自定义端点 ${customLlm.baseUrl.trim()}`
    }
  }
  if (agentStatus.value?.ragProxyConfigured) {
    return {
      label: 'crowdos-slm RAG 已直连',
      type: 'success',
      detail: `服务端已直连本地混合 RAG 代理${agentStatus.value.configuredModel ? ` (${agentStatus.value.configuredModel})` : ''}`
    }
  }
  if (agentStatus.value?.serverLlmConfigured) {
    return {
      label: `服务端 LLM 已就绪${agentStatus.value.configuredModel ? ` · ${agentStatus.value.configuredModel}` : ''}`,
      type: 'success',
      detail: '服务端已配置外部大模型，支持工具调用与多轮问答'
    }
  }
  const tools = agentStatus.value?.totalTools ?? 12
  return {
    label: `CrowdOS 内置 ${tools} 工具模式`,
    type: 'info',
    detail: `无需外部 API Key，内置实时状态诊断与 ${tools} 项平台工具随时可用`
  }
})

const welcomeHeroPill = computed<{ label: string; prompt: string }>(() => {
  if (props.workspaceMode === 'RESEARCH') {
    return {
      label: '✨ 3 分钟上手 15 算法横评与 LaTeX 论文导出',
      prompt: '我是第一次使用 CrowdOS 科研实验平台，请分步骤告诉我如何跑 15 算法多种子横评并导出 LaTeX 表格和 BibTeX？'
    }
  }
  return {
    label: '✨ 新手 3 步完成一次实景拍照采集闭环',
    prompt: '我是第一次使用 CrowdOS 实景采集工作台，请给我一份 3 步新手实操指南（从发任务、扫码邀人到人工审图发奖）。'
  }
})

const welcomeSuggestedPrompts = computed<string[]>(() => {
  if (props.workspaceMode === 'RESEARCH') {
    return [
      '15 个调度算法里，哪几个有已核验顶刊顶会论文支撑？各自适合什么场景？',
      '怎么运行 6 维参数扫描并导出高清 SVG 对比曲线？',
      'Geo-DP 位置隐私参数 ε 怎么选？对出行距离有何影响？',
      'Stackelberg 激励机制审计里的 IR 和 IC 分别代表什么？'
    ]
  }
  return [
    '为什么刚刚自动派单没派出去？帮我诊断一下当前画布状态',
    '「人工审核」和「群体真值发现 TRO」有什么区别？拍照任务选哪个？',
    '怎么把任务直接手动指派给某位已经扫码上线的真人？',
    '点「归档当前场次」后，之前拍的照片和真人累计信誉还在吗？'
  ]
})

const bottomQuickChips = computed<QuickChipItem[]>(() => {
  if (props.workspaceMode === 'RESEARCH') {
    return [
      { label: '📊 算法推荐', prompt: '请根据当前画布场景为我推荐最合适的调度算法，并说明理由。' },
      { label: '🔬 跑横评指南', prompt: '请告诉我如何配置多种子基准横评并一键生成 AI 论文讨论段落？' },
      { label: '🛡️ Geo-DP 解释', prompt: '请用通俗易懂的中文解释平面拉普拉斯 Geo-DP 位置隐私机制及 ε 参数建议。' }
    ]
  }
  return [
    { label: '🚀 大白话下发任务', prompt: '帮我发一个长安校区图书馆门口拍积水照片的任务，奖励50元，顺便告诉我现在有几个可用工人并直接下发' },
    { label: '👥 查可用工人', prompt: '现在有多少在线可用工人可以接拍照任务？' },
    { label: '🩺 诊断派单', prompt: '请帮我诊断当前为什么有任务未派单或派单失败，并给出最快解决办法。' },
    { label: '🧭 新手3步指南', prompt: '请给我一份简洁的实景采集新手 3 步操作指南。' }
  ]
})

async function fetchAgentStatus(): Promise<void> {
  try {
    agentStatus.value = await crowdosApi.getAgentStatus()
  } catch {
    // Keep graceful fallback badge
  }
}

async function scrollToBottom(): Promise<void> {
  await nextTick()
  if (threadScrollRef.value) {
    threadScrollRef.value.scrollTop = threadScrollRef.value.scrollHeight
  }
}

async function compressImageBlobToDataUrl(blob: Blob, maxSide = 1280, quality = 0.85): Promise<string> {
  return await new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onerror = () => reject(new Error('读取图片失败'))
    reader.onload = () => {
      const src = typeof reader.result === 'string' ? reader.result : ''
      if (!src) {
        reject(new Error('图片内容为空'))
        return
      }
      const img = new Image()
      img.onerror = () => reject(new Error('解析图片失败'))
      img.onload = () => {
        const scale = Math.min(1, maxSide / Math.max(img.width || 1, img.height || 1))
        const w = Math.max(1, Math.round(img.width * scale))
        const h = Math.max(1, Math.round(img.height * scale))
        const canvas = document.createElement('canvas')
        canvas.width = w
        canvas.height = h
        const ctx = canvas.getContext('2d')
        if (!ctx) {
          resolve(src)
          return
        }
        ctx.drawImage(img, 0, 0, w, h)
        resolve(canvas.toDataURL('image/jpeg', quality))
      }
      img.src = src
    }
    reader.readAsDataURL(blob)
  })
}

async function attachImageBlobs(blobs: Blob[]): Promise<void> {
  if (!blobs.length) return
  for (const blob of blobs) {
    if (pendingImages.value.length >= MAX_PENDING_IMAGES) {
      message.warning(`单次最多附带 ${MAX_PENDING_IMAGES} 张截图`)
      break
    }
    try {
      const dataUrl = await compressImageBlobToDataUrl(blob)
      pendingImages.value.push(dataUrl)
    } catch {
      message.error('图片读取或压缩失败，请重试')
    }
  }
}

function triggerFilePick(): void {
  fileInputRef.value?.click()
}

async function handleFileSelected(evt: Event): Promise<void> {
  const input = evt.target as HTMLInputElement | null
  const files = input?.files ? Array.from(input.files) : []
  if (input) input.value = ''
  const imgs = files.filter((f) => /^image\/(png|jpeg|jpg|webp)$/i.test(f.type))
  if (imgs.length === 0) {
    if (files.length > 0) message.warning('请选择 PNG / JPG / WebP 格式的截图')
    return
  }
  await attachImageBlobs(imgs)
  message.success(`已添加 ${imgs.length} 张截图，可直接发送提问`)
}

async function handleComposerPaste(evt: ClipboardEvent): Promise<void> {
  const items = evt.clipboardData?.items ? Array.from(evt.clipboardData.items) : []
  const imgBlobs: Blob[] = []
  for (const item of items) {
    if (item.kind === 'file' && item.type.startsWith('image/')) {
      const file = item.getAsFile()
      if (file) imgBlobs.push(file)
    }
  }
  if (imgBlobs.length > 0) {
    evt.preventDefault()
    await attachImageBlobs(imgBlobs)
    message.success(`已从剪贴板粘贴 ${imgBlobs.length} 张截图`)
  }
}

async function handleCaptureCurrentTab(): Promise<void> {
  if (capturingScreen.value || sending.value) return
  if (pendingImages.value.length >= MAX_PENDING_IMAGES) {
    message.warning(`单次最多附带 ${MAX_PENDING_IMAGES} 张截图`)
    return
  }
  if (!navigator.mediaDevices || typeof navigator.mediaDevices.getDisplayMedia !== 'function') {
    message.info('当前浏览器不支持一键截屏，请按 Win+Shift+S（或 Mac Cmd+Shift+4）截图后直接在输入框 Ctrl+V 粘贴！')
    return
  }
  capturingScreen.value = true
  let stream: MediaStream | null = null
  try {
    const constraints: DisplayMediaStreamOptions & { preferCurrentTab?: boolean } = {
      video: true,
      audio: false,
      preferCurrentTab: true
    }
    stream = await navigator.mediaDevices.getDisplayMedia(constraints)
    const video = document.createElement('video')
    video.srcObject = stream
    video.muted = true
    await video.play()
    await new Promise((r) => setTimeout(r, 150))

    const vw = video.videoWidth || 1280
    const vh = video.videoHeight || 720
    const scale = Math.min(1, 1280 / Math.max(vw, vh))
    const canvas = document.createElement('canvas')
    canvas.width = Math.max(1, Math.round(vw * scale))
    canvas.height = Math.max(1, Math.round(vh * scale))
    const ctx = canvas.getContext('2d')
    if (ctx) {
      ctx.drawImage(video, 0, 0, canvas.width, canvas.height)
      const dataUrl = canvas.toDataURL('image/jpeg', 0.85)
      pendingImages.value.push(dataUrl)
      if (!draftText.value.trim()) {
        draftText.value = DEFAULT_SCREENSHOT_PROMPT
      }
      message.success('已截取当前画面，点击发送即可让 CrowdBot 逐区域讲解！')
    }
  } catch {
    message.info('未获取截屏权限——也可直接按 Win+Shift+S（或 Cmd+Shift+4）截图后在输入框 Ctrl+V 粘贴！')
  } finally {
    if (stream) {
      for (const track of stream.getTracks()) track.stop()
    }
    capturingScreen.value = false
  }
}

function removePendingImage(idx: number): void {
  pendingImages.value.splice(idx, 1)
}

async function sendPrompt(rawPrompt?: string): Promise<void> {
  const imagesToSend = rawPrompt ? [] : [...pendingImages.value]
  const rawText = (rawPrompt ?? draftText.value).trim()
  const text = rawText || (imagesToSend.length > 0 ? DEFAULT_SCREENSHOT_PROMPT : '')
  if ((!text && imagesToSend.length === 0) || sending.value) return

  if (!rawPrompt) {
    draftText.value = ''
    pendingImages.value = []
  }

  messages.value.push({
    id: `u-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
    role: 'user',
    content: text,
    images: imagesToSend.length > 0 ? imagesToSend : undefined,
    timestamp: Date.now()
  })
  await scrollToBottom()

  sending.value = true
  try {
    const res = await crowdosApi.agentChat({
      prompt: text,
      message: text,
      images: imagesToSend.length > 0 ? imagesToSend : undefined,
      workspaceMode: props.workspaceMode,
      activeRoute: props.activeRoute,
      selectedTaskId: props.selectedTaskId ?? undefined,
      sessionId: sessionId.value,
      language: 'zh',
      baseUrl: customLlm.baseUrl.trim() || undefined,
      model: customLlm.model.trim() || undefined,
      apiKey: customLlm.apiKey.trim() || undefined
    })

    messages.value.push({
      id: `a-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`,
      role: 'assistant',
      content: res.reply || '已收到你的问题，请稍后重试。',
      timestamp: Date.now(),
      toolSteps: res.toolSteps ?? [],
      recommendedAlgorithm: res.recommendedAlgorithm,
      memoHit: res.memoHit,
      usedLlm: res.usedLlm,
      mode: res.mode,
      toolsExpanded: false
    })

    if (res.stateChanged) {
      await store.refreshSnapshot()
    }
  } catch (err) {
    const errMsg = err instanceof Error ? err.message : '与 CrowdBot 通信失败'
    messages.value.push({
      id: `err-${Date.now()}`,
      role: 'assistant',
      content: `抱歉，刚才请求遇到了一个小插曲：**${errMsg}**\n\n请确认 CrowdOS 后端服务运行正常后重试。`,
      timestamp: Date.now()
    })
  } finally {
    sending.value = false
    await scrollToBottom()
  }
}

async function handleResetSession(): Promise<void> {
  resetting.value = true
  try {
    agentStatus.value = await crowdosApi.resetAgentSession(sessionId.value)
  } catch {
    // Non-fatal
  } finally {
    sessionId.value = `crowdbot-${Date.now().toString(36)}`
    messages.value = []
    resetting.value = false
    message.success('已开启新对话主题')
  }
}

function handleComposerKeydown(evt: KeyboardEvent): void {
  if (evt.key === 'Enter' && !evt.shiftKey && !evt.isComposing) {
    evt.preventDefault()
    void sendPrompt()
  }
}

watch(
  () => props.show,
  async (open) => {
    if (open) {
      void fetchAgentStatus()
      const queuedPrompt = store.consumeCrowdBotDraftPrompt()
      if (queuedPrompt) {
        await nextTick()
        void sendPrompt(queuedPrompt)
      } else {
        await scrollToBottom()
      }
    }
  }
)

watch(
  () => store.crowdBotDraftPrompt,
  async (draft) => {
    if (draft && props.show) {
      const promptToSend = store.consumeCrowdBotDraftPrompt()
      if (promptToSend) {
        await nextTick()
        void sendPrompt(promptToSend)
      }
    }
  }
)

onMounted(async () => {
  loadSavedCustomLlm()
  void fetchAgentStatus()
  if (props.show && store.crowdBotDraftPrompt) {
    const queued = store.consumeCrowdBotDraftPrompt()
    if (queued) {
      await nextTick()
      void sendPrompt(queued)
    }
  }
})
</script>

<template>
  <NDrawer
    :show="props.show"
    placement="right"
    :width="430"
    :style="{ maxWidth: '96vw' }"
    :mask-closable="true"
    @update:show="(v) => emit('update:show', v)"
  >
    <NDrawerContent
      :native-scrollbar="false"
      body-content-style="padding: 0; height: 100%; display: flex; flex-direction: column;"
    >
      <div class="h-full flex flex-col bg-slate-50 dark:bg-[#0d1526] text-slate-900 dark:text-slate-100">
        <!-- Drawer Header (Alibaba Xiaozhaojun-inspired crisp gradient card header) -->
        <div class="shrink-0 px-4 pt-3.5 pb-3 border-b border-slate-200/80 dark:border-slate-800 bg-gradient-to-r from-sky-50 via-white to-cyan-50/80 dark:from-[#10203a] dark:via-[#111c32] dark:to-[#0f2538]">
          <div class="flex items-start justify-between gap-2">
            <div class="flex items-center gap-3 min-w-0">
              <div class="relative shrink-0">
                <div class="w-12 h-12 rounded-2xl bg-gradient-to-br from-sky-400/20 to-cyan-400/25 border border-sky-300/60 dark:border-sky-500/40 flex items-center justify-center shadow-sm overflow-hidden">
                  <img
                    src="/assets/crowdbot-avatar.png"
                    alt="CrowdBot"
                    class="w-11 h-11 object-contain"
                  />
                </div>
                <span class="absolute -bottom-0.5 -right-0.5 w-3 h-3 rounded-full bg-emerald-400 ring-2 ring-white dark:ring-[#111c32]" />
              </div>
              <div class="min-w-0">
                <div class="font-bold text-[15px] tracking-tight text-slate-900 dark:text-white truncate">
                  {{ timeGreeting }}
                </div>
                <div class="text-[11px] text-slate-500 dark:text-slate-400 truncate mt-0.5">
                  {{ workspaceSubtitle }}
                </div>
              </div>
            </div>

            <NSpace :size="4" align="center" class="shrink-0">
              <NTooltip trigger="hover">
                <template #trigger>
                  <NButton
                    size="tiny"
                    quaternary
                    circle
                    :loading="resetting"
                    aria-label="开启新对话"
                    @click="handleResetSession"
                  >
                    <span class="text-sm">✨</span>
                  </NButton>
                </template>
                开启新对话（清空上下文记忆）
              </NTooltip>
              <NTooltip trigger="hover">
                <template #trigger>
                  <NButton
                    size="tiny"
                    :quaternary="!settingsOpen"
                    :secondary="settingsOpen"
                    circle
                    aria-label="自定义 LLM 或 SLM 接口设置"
                    @click="settingsOpen = !settingsOpen"
                  >
                    <span class="text-sm">⚙️</span>
                  </NButton>
                </template>
                可选：自定义 OpenAI / crowdos-slm 接口
              </NTooltip>
              <NTooltip trigger="hover">
                <template #trigger>
                  <NButton
                    size="tiny"
                    quaternary
                    circle
                    aria-label="收起 CrowdBot 抽屉"
                    @click="emit('update:show', false)"
                  >
                    <span class="text-base font-bold leading-none">»</span>
                  </NButton>
                </template>
                收起导游抽屉
              </NTooltip>
            </NSpace>
          </div>

          <!-- Status Pill Row -->
          <div class="mt-2.5 flex items-center justify-between gap-2 flex-wrap">
            <NTooltip trigger="hover">
              <template #trigger>
                <NTag size="tiny" round :type="backendBadge.type" :bordered="false" class="cursor-default">
                  <span class="inline-flex items-center gap-1">
                    <span
                      class="w-1.5 h-1.5 rounded-full inline-block"
                      :class="backendBadge.type === 'success' ? 'bg-emerald-400' : 'bg-sky-400'"
                    />
                    <span>{{ backendBadge.label }}</span>
                  </span>
                </NTag>
              </template>
              {{ backendBadge.detail }}
            </NTooltip>

            <NTag size="tiny" round :bordered="false" type="default">
              {{ props.workspaceMode === 'RESEARCH' ? '🔬 科研场景感知' : '📍 实景采集感知' }}
            </NTag>
          </div>

          <!-- Collapsible Optional Custom Endpoint Settings -->
          <NCollapseTransition :show="settingsOpen">
            <div class="mt-2.5 p-2.5 rounded-xl bg-white/85 dark:bg-slate-900/75 border border-slate-200 dark:border-slate-700/80 space-y-2 text-xs">
              <div class="flex items-center justify-between">
                <span class="font-semibold text-slate-700 dark:text-slate-200">
                  🔌 自定义 OpenAI / crowdos-slm 代理（可选）
                </span>
                <button
                  v-if="hasCustomEndpoint"
                  type="button"
                  class="text-[11px] text-rose-500 hover:underline"
                  @click="clearCustomLlm"
                >
                  恢复默认
                </button>
              </div>
              <NInput
                v-model:value="customLlm.baseUrl"
                size="tiny"
                placeholder="Base URL，例如 http://127.0.0.1:8000/v1"
                @blur="saveCustomLlm"
              />
              <div class="grid grid-cols-2 gap-1.5">
                <NInput
                  v-model:value="customLlm.model"
                  size="tiny"
                  placeholder="Model（如 crowdos-slm）"
                  @blur="saveCustomLlm"
                />
                <NInput
                  v-model:value="customLlm.apiKey"
                  size="tiny"
                  type="password"
                  show-password-on="click"
                  placeholder="API Key（本地可留空）"
                  @blur="saveCustomLlm"
                />
              </div>
            </div>
          </NCollapseTransition>
        </div>

        <!-- Scrollable Conversation Thread -->
        <div
          ref="threadScrollRef"
          class="flex-1 overflow-y-auto px-4 py-3.5 space-y-3.5"
        >
          <!-- Context-Aware Welcome Card -->
          <div class="rounded-2xl p-3.5 bg-white dark:bg-slate-900/70 border border-slate-200/85 dark:border-slate-700/70 shadow-sm space-y-3">
            <div class="text-xs text-slate-600 dark:text-slate-300 leading-relaxed">
              嗨！我会结合你当前所在的
              <strong class="text-sky-600 dark:text-sky-400">
                {{ props.workspaceMode === 'RESEARCH' ? '科研实验平台' : '实景采集工作台' }}
              </strong>
              实时状态，为你解答操作疑问、排查派单阻塞或推荐合适算法。
            </div>

            <!-- Glowing Gradient-Bordered Primary Quick Action Pill -->
            <button
              type="button"
              class="crowdbot-glow-pill w-full text-left px-3.5 py-2.5 rounded-xl text-xs font-semibold text-sky-700 dark:text-sky-200 transition-transform active:scale-[0.99] flex items-center justify-between gap-2"
              :disabled="sending"
              @click="sendPrompt(welcomeHeroPill.prompt)"
            >
              <span>{{ welcomeHeroPill.label }}</span>
              <span class="text-sky-500 text-sm">→</span>
            </button>

            <!-- Context-Aware Suggested Prompt List -->
            <div class="space-y-1.5">
              <div class="text-[11px] font-medium text-slate-400">猜你想问</div>
              <button
                v-for="q in welcomeSuggestedPrompts"
                :key="q"
                type="button"
                class="w-full text-left px-3 py-2 rounded-xl text-xs text-slate-700 dark:text-slate-200 bg-slate-50/90 dark:bg-slate-800/60 hover:bg-sky-50 dark:hover:bg-sky-950/50 border border-slate-200/70 dark:border-slate-700/60 hover:border-sky-400/70 transition-all flex items-center justify-between gap-2"
                :disabled="sending"
                @click="sendPrompt(q)"
              >
                <span class="leading-snug">{{ q }}</span>
                <span class="text-slate-400 shrink-0">›</span>
              </button>
            </div>
          </div>

          <!-- Chat Messages -->
          <div
            v-for="msg in messages"
            :key="msg.id"
            class="flex gap-2"
            :class="msg.role === 'user' ? 'justify-end' : 'justify-start'"
          >
            <!-- Bot mini avatar -->
            <img
              v-if="msg.role === 'assistant'"
              src="/assets/crowdbot-avatar.png"
              alt="CrowdBot"
              class="w-7 h-7 rounded-full shrink-0 mt-0.5 bg-sky-500/10 p-0.5 border border-sky-400/30 object-contain"
            />

            <div
              class="max-w-[84%] rounded-2xl px-3.5 py-2.5 text-xs shadow-sm"
              :class="
                msg.role === 'user'
                  ? 'bg-gradient-to-br from-sky-500 to-blue-600 text-white rounded-tr-sm'
                  : 'bg-white dark:bg-slate-800/85 border border-slate-200/80 dark:border-slate-700/75 text-slate-700 dark:text-slate-200 rounded-tl-sm'
              "
            >
              <!-- User text + attached screenshots -->
              <div v-if="msg.role === 'user'" class="space-y-2">
                <div v-if="msg.images && msg.images.length > 0" class="flex flex-wrap gap-1.5">
                  <img
                    v-for="(imgSrc, imgIdx) in msg.images"
                    :key="`${msg.id}-img-${imgIdx}`"
                    :src="imgSrc"
                    alt="已发送的界面截图"
                    class="max-h-36 max-w-full rounded-xl border border-white/30 object-cover shadow-sm"
                  />
                </div>
                <div class="whitespace-pre-wrap leading-relaxed break-words">
                  {{ msg.content }}
                </div>
              </div>

              <!-- Bot markdown-lite content + meta pills + collapsible tools -->
              <div v-else class="space-y-2">
                <!-- eslint-disable-next-line vue/no-v-html -->
                <div class="crowdbot-md break-words" v-html="renderMarkdownLite(msg.content)" />

                <div
                  v-if="msg.recommendedAlgorithm || msg.memoHit || (msg.toolSteps && msg.toolSteps.length > 0)"
                  class="pt-1.5 border-t border-slate-100 dark:border-slate-700/60 flex flex-wrap items-center gap-1.5"
                >
                  <NTag
                    v-if="msg.recommendedAlgorithm"
                    size="tiny"
                    type="info"
                    round
                    :bordered="false"
                  >
                    🎯 推荐算法：{{ msg.recommendedAlgorithm }}
                  </NTag>
                  <NTag
                    v-if="msg.memoHit"
                    size="tiny"
                    type="success"
                    round
                    :bordered="false"
                  >
                    ⚡ 经验复用
                  </NTag>
                  <button
                    v-if="msg.toolSteps && msg.toolSteps.length > 0"
                    type="button"
                    class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[11px] bg-slate-100 dark:bg-slate-700/70 text-slate-600 dark:text-slate-300 hover:text-sky-500 transition-colors"
                    @click="msg.toolsExpanded = !msg.toolsExpanded"
                  >
                    <span>🔧 已调用 {{ msg.toolSteps.length }} 项实时工具</span>
                    <span>{{ msg.toolsExpanded ? '▴' : '▾' }}</span>
                  </button>
                </div>

                <!-- Expanded Tool Steps -->
                <div
                  v-if="msg.toolsExpanded && msg.toolSteps && msg.toolSteps.length > 0"
                  class="space-y-1 p-2 rounded-xl bg-slate-50 dark:bg-slate-900/70 border border-slate-200/70 dark:border-slate-700/60 text-[11px]"
                >
                  <div
                    v-for="step in msg.toolSteps"
                    :key="`${msg.id}-step-${step.stepIndex}`"
                    class="flex items-start justify-between gap-2"
                  >
                    <div class="min-w-0">
                      <span :class="step.success ? 'text-emerald-500' : 'text-rose-500'">
                        {{ step.success ? '✓' : '✗' }}
                      </span>
                      <code class="crowdos-mono font-semibold ml-1">{{ step.toolName }}</code>
                      <div v-if="step.summary" class="text-slate-500 dark:text-slate-400 break-words">
                        {{ step.summary }}
                      </div>
                    </div>
                    <span class="text-slate-400 crowdos-mono shrink-0">{{ step.durationMs }}ms</span>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <!-- Animated Colorful Glowing Orb Thinking Indicator -->
          <div v-if="sending" class="flex items-center gap-2.5">
            <img
              src="/assets/crowdbot-avatar.png"
              alt="CrowdBot"
              class="w-7 h-7 rounded-full shrink-0 bg-sky-500/10 p-0.5 border border-sky-400/30 object-contain"
            />
            <div class="px-3.5 py-2.5 rounded-2xl rounded-tl-sm bg-white dark:bg-slate-800/85 border border-slate-200/80 dark:border-slate-700/75 flex items-center gap-2.5 shadow-sm">
              <span class="crowdbot-thinking-orb shrink-0" aria-hidden="true" />
              <span class="text-xs font-medium bg-gradient-to-r from-sky-500 via-cyan-500 to-indigo-500 bg-clip-text text-transparent">
                正在努力思考中...
              </span>
            </div>
          </div>
        </div>

        <!-- Bottom Quick-Chip Strip + Rounded Composer -->
        <div class="shrink-0 px-3.5 pt-2.5 pb-3 border-t border-slate-200/80 dark:border-slate-800 bg-white/95 dark:bg-[#0f192d]/95 space-y-2">
          <!-- 3 Compact Quick-Chips -->
          <div class="flex items-center gap-1.5 overflow-x-auto pb-0.5">
            <button
              v-for="chip in bottomQuickChips"
              :key="chip.label"
              type="button"
              :disabled="sending"
              class="shrink-0 px-2.5 py-1 rounded-full text-[11px] font-medium border border-slate-200 dark:border-slate-700 bg-slate-50 dark:bg-slate-800/80 text-slate-700 dark:text-slate-200 hover:border-sky-400 hover:text-sky-600 dark:hover:text-sky-300 transition-colors"
              @click="sendPrompt(chip.prompt)"
            >
              {{ chip.label }}
            </button>
          </div>

          <!-- Pending Screenshot Preview Strip -->
          <div v-if="pendingImages.length > 0" class="flex items-center gap-2 overflow-x-auto pb-0.5">
            <div
              v-for="(imgSrc, idx) in pendingImages"
              :key="`pending-img-${idx}`"
              class="relative shrink-0 group"
            >
              <img
                :src="imgSrc"
                alt="待发送截图预览"
                class="h-14 w-20 object-cover rounded-xl border border-sky-400/70 shadow-sm"
              />
              <button
                type="button"
                class="absolute -top-1.5 -right-1.5 w-4 h-4 rounded-full bg-rose-500 text-white text-[10px] leading-none flex items-center justify-center shadow"
                aria-label="移除该截图"
                @click="removePendingImage(idx)"
              >
                ×
              </button>
            </div>
            <span class="text-[11px] text-slate-400 shrink-0">
              已附 {{ pendingImages.length }}/{{ MAX_PENDING_IMAGES }} 张截图
            </span>
          </div>

          <!-- Hidden File Picker for Screenshots -->
          <input
            ref="fileInputRef"
            type="file"
            accept="image/png,image/jpeg,image/webp"
            multiple
            class="hidden"
            @change="handleFileSelected"
          />

          <!-- Input Composer Box (Supports Ctrl+V Paste, Upload & Capture) -->
          <div class="flex items-end gap-1.5 p-1.5 pl-2.5 rounded-2xl border border-slate-300/90 dark:border-slate-700 bg-slate-50/90 dark:bg-slate-900/80 focus-within:border-sky-500 focus-within:ring-2 focus-within:ring-sky-500/20 transition-all">
            <div class="flex items-center gap-0.5 pb-1 shrink-0">
              <NTooltip trigger="hover">
                <template #trigger>
                  <button
                    type="button"
                    class="w-7 h-7 rounded-lg flex items-center justify-center text-slate-500 hover:text-sky-500 hover:bg-sky-500/10 transition-colors text-sm disabled:opacity-40"
                    :disabled="sending || pendingImages.length >= MAX_PENDING_IMAGES"
                    aria-label="上传界面截图"
                    @click="triggerFilePick"
                  >
                    🖼️
                  </button>
                </template>
                上传 CrowdOS 截图（也支持直接 Ctrl+V 粘贴）
              </NTooltip>
              <NTooltip trigger="hover">
                <template #trigger>
                  <button
                    type="button"
                    class="w-7 h-7 rounded-lg flex items-center justify-center text-slate-500 hover:text-sky-500 hover:bg-sky-500/10 transition-colors text-sm disabled:opacity-40"
                    :disabled="sending || capturingScreen || pendingImages.length >= MAX_PENDING_IMAGES"
                    aria-label="一键截取当前界面提问"
                    @click="handleCaptureCurrentTab"
                  >
                    📸
                  </button>
                </template>
                一键截取当前页面并提问
              </NTooltip>
            </div>

            <textarea
              v-model="draftText"
              rows="2"
              class="flex-1 resize-none bg-transparent border-0 outline-none text-xs leading-5 py-1.5 max-h-28 text-slate-900 dark:text-slate-100 placeholder:text-slate-400"
              placeholder="输入问题，或直接 Ctrl+V 粘贴页面截图提问（Enter 发送）"
              :disabled="sending"
              @keydown="handleComposerKeydown"
              @paste="handleComposerPaste"
            />
            <button
              type="button"
              class="w-8 h-8 rounded-full shrink-0 flex items-center justify-center text-white bg-gradient-to-br from-sky-500 to-blue-600 hover:from-sky-400 hover:to-blue-500 disabled:opacity-40 disabled:cursor-not-allowed shadow-sm transition-all"
              :disabled="sending || (!draftText.trim() && pendingImages.length === 0)"
              aria-label="发送消息给 CrowdBot"
              @click="sendPrompt()"
            >
              <svg viewBox="0 0 20 20" class="w-4 h-4 fill-current" aria-hidden="true">
                <path d="M2.94 3.22a.75.75 0 0 1 .82-.15l13.5 6.25a.75.75 0 0 1 0 1.36l-13.5 6.25a.75.75 0 0 1-1.03-.93L4.4 10.75H9.5a.75.75 0 0 0 0-1.5H4.4L2.73 4.0a.75.75 0 0 1 .21-.78Z" />
              </svg>
            </button>
          </div>
        </div>
      </div>
    </NDrawerContent>
  </NDrawer>
</template>

<style scoped>
.crowdbot-glow-pill {
  background:
    linear-gradient(135deg, rgba(14, 165, 233, 0.12), rgba(56, 189, 248, 0.16), rgba(99, 102, 241, 0.14));
  border: 1px solid rgba(56, 189, 248, 0.45);
  box-shadow: 0 0 18px rgba(14, 165, 233, 0.14);
}

.crowdbot-glow-pill:hover {
  border-color: rgba(14, 165, 233, 0.8);
  box-shadow: 0 0 22px rgba(14, 165, 233, 0.25);
}

@keyframes crowdBotOrbSpin {
  0% {
    transform: rotate(0deg) scale(1);
    filter: hue-rotate(0deg);
  }
  50% {
    transform: rotate(180deg) scale(1.12);
    filter: hue-rotate(45deg);
  }
  100% {
    transform: rotate(360deg) scale(1);
    filter: hue-rotate(0deg);
  }
}

.crowdbot-thinking-orb {
  width: 18px;
  height: 18px;
  border-radius: 9999px;
  background: conic-gradient(from 0deg, #38bdf8, #818cf8, #ec4899, #22d3ee, #38bdf8);
  box-shadow: 0 0 10px rgba(56, 189, 248, 0.65);
  animation: crowdBotOrbSpin 1.6s linear infinite;
}
</style>
