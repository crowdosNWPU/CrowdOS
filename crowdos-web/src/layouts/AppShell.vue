<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  NAlert,
  NButton,
  NInput,
  NLayout,
  NLayoutContent,
  NLayoutHeader,
  NModal,
  NSpace,
  NTag,
  NTooltip
} from 'naive-ui'
import InviteWorkerModal from '@/components/ops/InviteWorkerModal.vue'
import { OPEN_INVITE_MODAL_KEY } from '@/components/ops/opsContext'
import { useAppStore } from '@/stores/app'

const route = useRoute()
const router = useRouter()
const store = useAppStore()

const passcodeInput = ref('')
const passcodeError = ref('')
const unlocking = ref(false)
const inviteModalOpen = ref(false)

function openInviteModal(): void {
  inviteModalOpen.value = true
}

provide(OPEN_INVITE_MODAL_KEY, openInviteModal)

interface WorkspaceTab {
  key: string
  path: string
  label: string
  shortLabel: string
  matchPaths: string[]
}

const primaryWorkspaces: WorkspaceTab[] = [
  {
    key: 'ops',
    path: '/',
    label: '📍 实景采集工作台',
    shortLabel: '📍 实采台',
    matchPaths: ['/', '/ops']
  },
  {
    key: 'research',
    path: '/research',
    label: '🔬 科研实验平台',
    shortLabel: '🔬 科研台',
    matchPaths: ['/research']
  }
]

const isWorkerRoute = computed<boolean>(
  () => route.path === '/worker' || route.path === '/worker.html'
)

const sseStatusMeta = computed(() => {
  if (store.sseState === 'connected') {
    return { type: 'success' as const, text: 'SSE 实时已连', dotClass: 'bg-emerald-400 sse-pulse' }
  }
  if (store.sseState === 'connecting') {
    return { type: 'warning' as const, text: 'SSE 连接中', dotClass: 'bg-amber-400 sse-pulse' }
  }
  return { type: 'error' as const, text: '重连中', dotClass: 'bg-rose-400' }
})

function isActiveWorkspace(item: WorkspaceTab): boolean {
  return item.matchPaths.includes(route.path)
}

function go(path: string): void {
  if (route.path !== path) {
    void router.push(path)
  }
}

async function handleUnlock(): Promise<void> {
  if (!passcodeInput.value.trim()) {
    passcodeError.value = '请输入外场访问口令'
    return
  }
  unlocking.value = true
  passcodeError.value = ''
  try {
    const ok = await store.unlockWithPasscode(passcodeInput.value.trim())
    if (!ok) {
      passcodeError.value = '口令验证未通过，请核对后重试'
    } else {
      passcodeInput.value = ''
    }
  } finally {
    unlocking.value = false
  }
}

onMounted(() => {
  void store.bootstrap()
})

onBeforeUnmount(() => {
  store.disconnectSse()
})
</script>

<template>
  <NLayout class="min-h-screen bg-transparent">
    <NLayoutHeader
      bordered
      class="sticky top-0 z-30 px-3 sm:px-5 py-2.5 backdrop-blur-md bg-white/95 dark:bg-slate-900/95 border-slate-200 dark:border-slate-800"
    >
      <div class="max-w-[1680px] mx-auto flex flex-wrap items-center justify-between gap-2.5">
        <!-- Brand & Version -->
        <div class="flex items-center gap-2.5 cursor-pointer select-none" @click="go('/')">
          <svg
            viewBox="0 0 36 36"
            class="w-8 h-8 shrink-0"
            fill="none"
            aria-hidden="true"
          >
            <rect x="2" y="2" width="32" height="32" rx="9" fill="url(#crowdosShellGrad)" />
            <circle
              cx="18"
              cy="18"
              r="9"
              stroke="#ffffff"
              stroke-opacity="0.35"
              stroke-width="1.5"
              stroke-dasharray="3 2"
            />
            <circle cx="18" cy="11" r="2.6" fill="#ffffff" />
            <circle cx="11.5" cy="22.5" r="2.4" fill="#38bdf8" />
            <circle cx="24.5" cy="22.5" r="2.4" fill="#fbbf24" />
            <path
              d="M18 13.6L12.9 20.5M18 13.6L23.1 20.5M14 22.5H22"
              stroke="#ffffff"
              stroke-width="1.5"
              stroke-linecap="round"
            />
            <defs>
              <linearGradient
                id="crowdosShellGrad"
                x1="2"
                y1="2"
                x2="34"
                y2="34"
                gradientUnits="userSpaceOnUse"
              >
                <stop stop-color="#2563eb" />
                <stop offset="1" stop-color="#0ea5e9" />
              </linearGradient>
            </defs>
          </svg>
          <div class="leading-tight">
            <div class="flex items-center gap-1.5">
              <span class="font-bold text-base tracking-tight text-slate-900 dark:text-slate-100">
                CrowdOS
              </span>
              <NTag size="small" type="info" round :bordered="false" class="crowdos-mono font-semibold">
                {{ store.versionTag }}
              </NTag>
              <NTooltip v-if="store.activeCampaign" trigger="hover">
                <template #trigger>
                  <NTag
                    size="small"
                    round
                    type="default"
                    :bordered="false"
                    class="hidden md:inline-flex max-w-[170px] truncate cursor-default"
                  >
                    📦 {{ store.activeCampaign.name }}
                  </NTag>
                </template>
                当前活跃场次：{{ store.activeCampaign.name }}（{{ store.activeCampaign.campaignId }}）
              </NTooltip>
            </div>
            <p class="hidden md:block text-[11px] text-slate-500 dark:text-slate-400 m-0">
              西北工业大学 · 群智感知实景采集与科研平台
            </p>
          </div>
        </div>

        <!-- Isolated Primary Workspaces + Quick Mobile Entry & QR Invite -->
        <nav class="flex items-center gap-2 flex-wrap" aria-label="CrowdOS 工作区切换">
          <!-- Distinct Segmented Switcher for First-Class Workspaces -->
          <div class="inline-flex items-center p-0.5 rounded-xl bg-slate-100/95 dark:bg-slate-800/90 border border-slate-200/80 dark:border-slate-700/80 gap-1">
            <NButton
              v-for="item in primaryWorkspaces"
              :key="item.key"
              size="small"
              :type="isActiveWorkspace(item) ? 'primary' : 'default'"
              :quaternary="!isActiveWorkspace(item)"
              class="rounded-lg"
              @click="go(item.path)"
            >
              <span class="hidden sm:inline font-medium">{{ item.label }}</span>
              <span class="sm:hidden font-medium">{{ item.shortLabel }}</span>
            </NButton>
          </div>

          <span class="hidden sm:inline-block h-4 w-px bg-slate-200 dark:bg-slate-700" />

          <NButton
            size="small"
            :type="isWorkerRoute ? 'primary' : 'default'"
            :secondary="!isWorkerRoute"
            @click="go('/worker')"
          >
            <span class="hidden sm:inline">📱 手机工人端</span>
            <span class="sm:hidden">📱 工人端</span>
          </NButton>

          <NButton
            size="small"
            type="info"
            secondary
            @click="openInviteModal"
          >
            <span class="hidden sm:inline">📷 扫码邀请真人</span>
            <span class="sm:hidden">📷 扫码</span>
          </NButton>
        </nav>

        <!-- Live Status Pills & Theme Toggle -->
        <NSpace align="center" :size="6" :wrap="true">
          <NTag
            size="small"
            round
            type="default"
            :bordered="false"
            class="hidden lg:inline-flex crowdos-mono"
          >
            任务 {{ store.activeTaskCount }}/{{ store.tasks.length }} · 真人 {{ store.humanWorkerCount }}
          </NTag>

          <NTooltip trigger="hover">
            <template #trigger>
              <NTag
                size="small"
                round
                :type="sseStatusMeta.type"
                :bordered="false"
                class="cursor-default"
              >
                <span class="inline-flex items-center gap-1.5">
                  <span class="w-2 h-2 rounded-full inline-block" :class="sseStatusMeta.dotClass" />
                  <span>{{ sseStatusMeta.text }}</span>
                </span>
              </NTag>
            </template>
            <div class="text-xs space-y-0.5">
              <div>服务状态：{{ store.health?.status ?? '检测中' }}</div>
              <div>持久化存储：{{ store.health?.storageType ?? 'H2' }}</div>
              <div>在线真人 / 总任务：{{ store.humanWorkerCount }} 人 / {{ store.tasks.length }} 项</div>
              <div>活跃场次：{{ store.activeCampaign?.name ?? '默认场次' }}</div>
              <div>实时订阅数：{{ store.health?.sseSubscribers ?? 0 }}</div>
            </div>
          </NTooltip>

          <NTag
            v-if="store.authStatus.enabled"
            size="small"
            round
            :type="store.authStatus.authenticated ? 'success' : 'warning'"
            class="cursor-pointer"
            @click="store.authModalVisible = true"
          >
            {{ store.authStatus.authenticated ? '🔓 已解锁' : '🔐 口令' }}
          </NTag>

          <NButton
            size="small"
            quaternary
            circle
            :title="store.theme === 'dark' ? '切换至浅色模式' : '切换至深色模式'"
            @click="store.toggleTheme"
          >
            <span>{{ store.theme === 'dark' ? '☀️' : '🌙' }}</span>
          </NButton>
        </NSpace>
      </div>
    </NLayoutHeader>

    <NLayoutContent class="bg-transparent">
      <div class="max-w-[1680px] mx-auto px-3 sm:px-5 py-4">
        <slot />
      </div>
    </NLayoutContent>

    <!-- Offline QR Invite Modal -->
    <InviteWorkerModal v-model:show="inviteModalOpen" />

    <!-- Optional Field Passcode Unlock Modal -->
    <NModal
      v-model:show="store.authModalVisible"
      preset="card"
      title="🔐 外场访问口令验证"
      class="max-w-md w-[92vw]"
      :mask-closable="store.authStatus.authenticated"
    >
      <p class="text-sm text-slate-600 dark:text-slate-300 mb-3">
        当前服务端已启用外场实采访问保护，请输入管理员提供的口令解锁 <code>/api/v1/**</code> 接口。
      </p>
      <NAlert v-if="passcodeError" type="error" class="mb-3">
        {{ passcodeError }}
      </NAlert>
      <NInput
        v-model:value="passcodeInput"
        type="password"
        show-password-on="click"
        placeholder="请输入访问口令"
        @keyup.enter="handleUnlock"
      />
      <template #footer>
        <NSpace justify="end">
          <NButton
            v-if="store.authStatus.authenticated"
            size="small"
            @click="store.authModalVisible = false"
          >
            取消
          </NButton>
          <NButton type="primary" size="small" :loading="unlocking" @click="handleUnlock">
            🔓 验证并解锁
          </NButton>
        </NSpace>
      </template>
    </NModal>
  </NLayout>
</template>
