<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, provide, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  NButton,
  NLayout,
  NLayoutContent,
  NLayoutHeader,
  NSelect,
  NSpace,
  NTag,
  NTooltip,
  useMessage,
  type SelectOption
} from 'naive-ui'
import AuthModal from '@/components/auth/AuthModal.vue'
import UserManagementModal from '@/components/auth/UserManagementModal.vue'
import InviteWorkerModal from '@/components/ops/InviteWorkerModal.vue'
import WorkspaceAndApiKeysModal from '@/components/ops/WorkspaceAndApiKeysModal.vue'
import { OPEN_INVITE_MODAL_KEY } from '@/components/ops/opsContext'
import { useAppStore } from '@/stores/app'

const route = useRoute()
const router = useRouter()
const store = useAppStore()
const message = useMessage()

const inviteModalOpen = ref(false)
const userMgmtOpen = ref(false)
const workspaceModalOpen = ref(false)

const workspaceOptions = computed<SelectOption[]>(() => {
  if (store.workspaces.length === 0) {
    return [{ label: '🗂️ 默认空间', value: 'ws-default' }]
  }
  return store.workspaces.map((ws) => ({
    label: `🗂️ ${ws.name}`,
    value: ws.workspaceId
  }))
})

async function handleWorkspaceChange(workspaceId: string): Promise<void> {
  if (!workspaceId || workspaceId === store.activeWorkspaceId) return
  try {
    await store.switchWorkspace(workspaceId)
    const matched = store.workspaces.find((w) => w.workspaceId === workspaceId)
    message.success(`已切换工作空间：${matched?.name ?? workspaceId}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换工作空间失败')
  }
}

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

const visibleWorkspaces = computed<WorkspaceTab[]>(() =>
  primaryWorkspaces.filter((tab) => tab.key !== 'research' || store.researchEnabled)
)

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
      class="sticky top-0 z-30 px-3 sm:px-4 py-2 backdrop-blur-md bg-white/95 dark:bg-slate-900/95 border-slate-200 dark:border-slate-800"
    >
      <div class="max-w-[1680px] mx-auto flex flex-wrap lg:flex-nowrap items-center justify-between gap-2">
        <!-- Brand & Version -->
        <div class="flex items-center gap-2 cursor-pointer select-none shrink-0" @click="go('/')">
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
                    class="hidden 2xl:inline-flex max-w-[150px] truncate cursor-default"
                  >
                    📦 {{ store.activeCampaign.name }}
                  </NTag>
                </template>
                当前活跃场次：{{ store.activeCampaign.name }}（{{ store.activeCampaign.campaignId }}）
              </NTooltip>
            </div>
            <p class="hidden 2xl:block text-[11px] text-slate-500 dark:text-slate-400 m-0">
              开源物理世界众包采集与核查平台 · NWPU CrowdOS
            </p>
          </div>
        </div>

        <!-- Isolated Primary Workspaces + Quick Mobile Entry & QR Invite -->
        <nav class="flex items-center gap-1.5 flex-wrap lg:flex-nowrap shrink-0" aria-label="CrowdOS 工作区切换">
          <!-- Distinct Segmented Switcher for First-Class Workspaces -->
          <div class="inline-flex items-center p-0.5 rounded-xl bg-slate-100/95 dark:bg-slate-800/90 border border-slate-200/80 dark:border-slate-700/80 gap-0.5 shrink-0">
            <NButton
              v-for="item in visibleWorkspaces"
              :key="item.key"
              size="small"
              :type="isActiveWorkspace(item) ? 'primary' : 'default'"
              :quaternary="!isActiveWorkspace(item)"
              class="rounded-lg"
              @click="go(item.path)"
            >
              <span class="hidden xl:inline font-medium">{{ item.label }}</span>
              <span class="xl:hidden font-medium">{{ item.shortLabel }}</span>
            </NButton>
          </div>

          <span class="hidden sm:inline-block h-4 w-px bg-slate-200 dark:bg-slate-700" />

          <NButton
            size="small"
            :type="isWorkerRoute ? 'primary' : 'default'"
            :secondary="!isWorkerRoute"
            class="shrink-0"
            @click="go('/worker')"
          >
            <span class="hidden sm:inline">📱 手机工人端</span>
            <span class="sm:hidden">📱 工人端</span>
          </NButton>

          <NButton
            size="small"
            type="info"
            secondary
            class="shrink-0"
            @click="openInviteModal"
          >
            <span class="hidden 2xl:inline">📷 扫码邀请真人</span>
            <span class="hidden sm:inline 2xl:hidden">📷 扫码邀人</span>
            <span class="sm:hidden">📷 扫码</span>
          </NButton>
        </nav>

        <!-- Multi-Workspace Switcher, API Keys, Live Status Pills & Theme Toggle -->
        <NSpace align="center" :size="6" :wrap="false" class="shrink-0">
          <NSelect
            :value="store.activeWorkspaceId"
            :options="workspaceOptions"
            :consistent-menu-width="false"
            size="small"
            class="w-[124px] 2xl:w-[144px] shrink-0"
            aria-label="切换工作空间"
            @update:value="handleWorkspaceChange"
          />

          <NButton
            size="small"
            secondary
            class="shrink-0"
            @click="workspaceModalOpen = true"
          >
            🔑 工作空间 / API Keys
          </NButton>

          <NTag
            size="small"
            round
            type="default"
            :bordered="false"
            class="hidden 2xl:inline-flex crowdos-mono"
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
                class="cursor-default shrink-0"
              >
                <span class="inline-flex items-center gap-1.5">
                  <span class="w-2 h-2 rounded-full inline-block" :class="sseStatusMeta.dotClass" />
                  <span class="hidden 2xl:inline">{{ sseStatusMeta.text }}</span>
                  <span class="2xl:hidden">SSE</span>
                </span>
              </NTag>
            </template>
            <div class="text-xs space-y-0.5">
              <div>服务状态：{{ store.health?.status ?? '检测中' }}</div>
              <div>当前工作空间：{{ store.activeWorkspaceId }}</div>
              <div>持久化存储：{{ store.health?.storageType ?? 'H2' }}</div>
              <div>在线真人 / 总任务：{{ store.humanWorkerCount }} 人 / {{ store.tasks.length }} 项</div>
              <div>活跃场次：{{ store.activeCampaign?.name ?? '默认场次' }}</div>
              <div>实时订阅数：{{ store.health?.sseSubscribers ?? 0 }}</div>
            </div>
          </NTooltip>

          <NButton
            v-if="store.currentUserRole === 'ADMIN' && store.authStatus.enabled"
            size="small"
            quaternary
            @click="userMgmtOpen = true"
          >
            👥 账号
          </NButton>

          <NTag
            v-if="store.currentUser"
            size="small"
            round
            type="success"
            class="cursor-pointer"
            @click="store.authModalVisible = true"
          >
            👤 {{ store.currentUser.displayName }} ({{ store.currentUser.role }})
          </NTag>
          <NButton
            v-else-if="store.authStatus.enabled"
            size="small"
            type="warning"
            secondary
            @click="store.authModalVisible = true"
          >
            🔐 登录
          </NButton>

          <NButton
            v-if="store.authStatus.enabled && store.authStatus.authenticated"
            size="small"
            quaternary
            @click="store.logoutAccount()"
          >
            退出
          </NButton>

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

    <!-- v1.3.0 Unified 3-Role RBAC Auth / Bootstrap / Legacy Passcode Modal -->
    <AuthModal v-model:show="store.authModalVisible" />

    <!-- Admin User Management Modal -->
    <UserManagementModal v-model:show="userMgmtOpen" />

    <!-- v1.6.0 Multi-Workspace & Scoped API Key Manager Modal -->
    <WorkspaceAndApiKeysModal v-model:show="workspaceModalOpen" />
  </NLayout>
</template>
