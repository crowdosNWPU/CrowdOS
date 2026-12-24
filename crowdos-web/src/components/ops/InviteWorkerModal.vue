<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NInput,
  NModal,
  NSelect,
  NSpace,
  NSwitch,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { crowdosApi, getStoredPasscode, withPasscodeQuery } from '@/api/client'
import { useAppStore } from '@/stores/app'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const store = useAppStore()
const message = useMessage()

const selectedWorkerUrl = ref<string>('')
const includePasscodeInQr = ref(true)
const qrLoadFailed = ref(false)
const refreshingNet = ref(false)

const lanOptions = computed<SelectOption[]>(() => {
  const addrs = store.networkInfo?.lanAddresses ?? []
  const opts: SelectOption[] = addrs.map((item) => ({
    label: `${item.recommended ? '⭐ 推荐 · ' : ''}${item.ip} (${item.displayName || item.interfaceName})`,
    value: item.workerUrl
  }))
  if (opts.length === 0 && store.networkInfo?.recommendedWorkerUrl) {
    opts.push({
      label: `局域网入口 (${store.networkInfo.primaryIp || 'LAN'})`,
      value: store.networkInfo.recommendedWorkerUrl
    })
  }
  const fallbackOrigin =
    typeof window !== 'undefined' ? `${window.location.origin}/worker` : 'http://localhost:8080/worker'
  if (!opts.some((o) => o.value === fallbackOrigin)) {
    opts.push({
      label: `当前浏览地址 (${fallbackOrigin})`,
      value: fallbackOrigin
    })
  }
  return opts
})

const effectiveJoinUrl = computed<string>(() => {
  const base =
    selectedWorkerUrl.value ||
    store.networkInfo?.recommendedWorkerUrl ||
    (typeof window !== 'undefined' ? `${window.location.origin}/worker` : 'http://localhost:8080/worker')
  if (store.authStatus.enabled && includePasscodeInQr.value && getStoredPasscode()) {
    return withPasscodeQuery(base)
  }
  return base
})

const qrSvgSrc = computed<string>(() => crowdosApi.getQrSvgUrl(effectiveJoinUrl.value))

const storedPasscode = computed<string>(() => getStoredPasscode())

watch(
  () => props.show,
  async (open) => {
    if (open) {
      qrLoadFailed.value = false
      if (!store.networkInfo) {
        await handleRefreshNetwork()
      }
      if (!selectedWorkerUrl.value) {
        selectedWorkerUrl.value =
          store.networkInfo?.recommendedWorkerUrl ||
          (lanOptions.value[0]?.value as string) ||
          ''
      }
    }
  }
)

watch(effectiveJoinUrl, () => {
  qrLoadFailed.value = false
})

async function handleRefreshNetwork(): Promise<void> {
  refreshingNet.value = true
  try {
    await store.refreshNetworkInfo()
    if (store.networkInfo?.recommendedWorkerUrl) {
      selectedWorkerUrl.value = store.networkInfo.recommendedWorkerUrl
    }
    qrLoadFailed.value = false
  } finally {
    refreshingNet.value = false
  }
}

async function copyText(text: string, label: string): Promise<void> {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    message.success(`已复制${label}`)
  } catch {
    const ta = document.createElement('textarea')
    ta.value = text
    ta.style.position = 'fixed'
    ta.style.opacity = '0'
    document.body.appendChild(ta)
    ta.select()
    document.execCommand('copy')
    document.body.removeChild(ta)
    message.success(`已复制${label}`)
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="📷 扫码邀请真人采集员加入"
    class="max-w-lg w-[94vw]"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-4">
      <div class="text-xs text-slate-500 dark:text-slate-400 leading-relaxed">
        请确保手机与当前电脑处于同一 Wi-Fi 或校园局域网，使用微信、相机或手机浏览器扫描下方二维码即可免安装打开 <strong>📱 工人采集端</strong> 并上线接单。
      </div>

      <!-- Offline QR Code Card -->
      <div class="flex flex-col items-center justify-center py-4 px-4 rounded-2xl border border-slate-200 dark:border-slate-700/80 bg-gradient-to-b from-sky-50/80 to-white dark:from-slate-800/70 dark:to-slate-900/70">
        <div class="p-3 rounded-2xl bg-white shadow-md border border-slate-100">
          <img
            v-if="!qrLoadFailed"
            :src="qrSvgSrc"
            alt="手机工人端加入二维码"
            class="w-52 h-52 block select-none"
            @error="qrLoadFailed = true"
          />
          <div
            v-else
            class="w-52 h-52 flex flex-col items-center justify-center text-center px-3 text-xs text-slate-500 gap-2"
          >
            <span>离线二维码生成暂不可用</span>
            <NButton size="tiny" secondary @click="qrLoadFailed = false">重试加载</NButton>
          </div>
        </div>
        <div class="mt-3 flex items-center gap-2 flex-wrap justify-center">
          <NTag size="small" round type="info" :bordered="false">
            局域网地址 {{ store.networkInfo?.primaryIp || '本机' }}:{{ store.networkInfo?.port ?? 8080 }}
          </NTag>
          <NTag
            v-if="store.networkInfo?.httpsEnabled"
            size="small"
            round
            type="success"
            :bordered="false"
          >
            🔒 HTTPS 已启用（支持真机 GPS）
          </NTag>
        </div>
      </div>

      <!-- Interface selector -->
      <div class="space-y-2">
        <div class="flex items-center justify-between text-xs text-slate-500 dark:text-slate-400">
          <span>选择局域网网卡入口</span>
          <NButton size="tiny" quaternary :loading="refreshingNet" @click="handleRefreshNetwork">
            ↻ 刷新网卡
          </NButton>
        </div>
        <NSelect
          v-model:value="selectedWorkerUrl"
          :options="lanOptions"
          size="small"
          placeholder="选择手机访问地址"
        />
      </div>

      <!-- Copyable URL -->
      <div class="space-y-1.5">
        <div class="text-xs text-slate-500 dark:text-slate-400">手机端直达链接</div>
        <div class="flex items-center gap-2">
          <NInput :value="effectiveJoinUrl" readonly size="small" class="crowdos-mono" />
          <NButton
            size="small"
            type="primary"
            @click="copyText(effectiveJoinUrl, '手机端加入链接')"
          >
            📋 复制
          </NButton>
        </div>
      </div>

      <!-- Optional Passcode Helper -->
      <NAlert
        v-if="store.authStatus.enabled"
        type="info"
        :bordered="false"
        class="rounded-xl"
      >
        <div class="space-y-2 text-xs">
          <div class="flex items-center justify-between gap-2">
            <span>外场口令保护已开启，是否在扫码链接中自动附带口令？</span>
            <NSwitch v-model:value="includePasscodeInQr" size="small" />
          </div>
          <div v-if="storedPasscode" class="flex items-center justify-between gap-2 pt-1 border-t border-sky-500/20">
            <span>当前会话口令：<code class="crowdos-mono font-semibold">{{ storedPasscode }}</code></span>
            <NButton size="tiny" secondary @click="copyText(storedPasscode, '外场访问口令')">
              复制口令
            </NButton>
          </div>
        </div>
      </NAlert>
    </div>

    <template #footer>
      <NSpace justify="space-between" align="center">
        <NButton
          size="small"
          secondary
          tag="a"
          :href="effectiveJoinUrl"
          target="_blank"
          rel="noopener"
        >
          📱 新标签页预览工人端
        </NButton>
        <NButton size="small" type="primary" @click="emit('update:show', false)">
          完成
        </NButton>
      </NSpace>
    </template>
  </NModal>
</template>
