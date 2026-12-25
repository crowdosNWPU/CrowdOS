<script setup lang="ts">
import { computed, provide, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  NButton,
  NSelect,
  NTooltip,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  CheckSquare,
  FlaskConical,
  KeyRound,
  LogIn,
  LogOut,
  Map as MapIcon,
  Moon,
  Package,
  PanelLeftClose,
  PanelLeftOpen,
  Plus,
  QrCode,
  Smartphone,
  Sun,
  UserCheck,
  Users
} from 'lucide-vue-next'
import AuthModal from '@/components/auth/AuthModal.vue'
import UserManagementModal from '@/components/auth/UserManagementModal.vue'
import InviteWorkerModal from '@/components/ops/InviteWorkerModal.vue'
import WorkspaceAndApiKeysModal from '@/components/ops/WorkspaceAndApiKeysModal.vue'
import {
  OPEN_INVITE_MODAL_KEY,
  countTaskPendingAppeals,
  countTaskPendingReviews
} from '@/components/ops/opsContext'
import { useAppStore, type OpsSectionKey } from '@/stores/app'

const route = useRoute()
const router = useRouter()
const store = useAppStore()
const message = useMessage()

const inviteModalOpen = ref(false)
const userMgmtOpen = ref(false)
const workspaceModalOpen = ref(false)

const workspaceOptions = computed<SelectOption[]>(() => {
  if (store.workspaces.length === 0) {
    return [{ label: '默认空间', value: 'ws-default' }]
  }
  return store.workspaces.map((ws) => ({
    label: ws.name,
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

const isOpsRoute = computed<boolean>(() => route.path === '/' || route.path === '/ops')
const isResearchRoute = computed<boolean>(() => route.path === '/research')

const totalPendingReviews = computed<number>(() =>
  store.tasks.reduce((sum, t) => sum + countTaskPendingReviews(t), 0)
)

const totalPendingAppeals = computed<number>(() =>
  store.tasks.reduce((sum, t) => sum + countTaskPendingAppeals(t), 0)
)

const reviewAttentionCount = computed<number>(
  () => totalPendingReviews.value + totalPendingAppeals.value
)

const opsNavItems = computed(() => [
  {
    key: 'tasks' as OpsSectionKey,
    label: '地图调度台',
    tabAlias: '任务发布与派单',
    icon: MapIcon,
    badge: 0
  },
  {
    key: 'review' as OpsSectionKey,
    label: '质检与标注台',
    tabAlias: '人工审核与结单',
    icon: CheckSquare,
    badge: reviewAttentionCount.value
  },
  {
    key: 'workers' as OpsSectionKey,
    label: '采集员与榜单',
    tabAlias: '真人档案与榜单',
    icon: Users,
    badge: 0,
    count: store.humanWorkerCount
  },
  {
    key: 'archive' as OpsSectionKey,
    label: '数据集与归档',
    tabAlias: '场次历史归档',
    icon: Package,
    badge: 0
  }
])

const currentPageTitle = computed<string>(() => {
  if (isResearchRoute.value) return '科研实验平台'
  const matched = opsNavItems.value.find((i) => i.key === store.activeOpsSection)
  return matched ? matched.label : '地图调度台'
})

const sseStatusMeta = computed(() => {
  if (store.sseState === 'connected') {
    return {
      text: `${store.humanWorkerCount} 真人在线 · 实时同步`,
      shortText: '实时同步',
      pillClass:
        'bg-emerald-500/10 text-emerald-700 dark:text-emerald-400 border-emerald-500/20',
      dotClass: 'bg-emerald-500 sse-pulse'
    }
  }
  if (store.sseState === 'connecting') {
    return {
      text: '实时通道连接中',
      shortText: '连接中',
      pillClass: 'bg-amber-500/10 text-amber-700 dark:text-amber-400 border-amber-500/20',
      dotClass: 'bg-amber-500 sse-pulse'
    }
  }
  return {
    text: '连接已断开 · 重连中',
    shortText: '重连中',
    pillClass: 'bg-rose-500/10 text-rose-700 dark:text-rose-400 border-rose-500/20',
    dotClass: 'bg-rose-500'
  }
})

function selectOpsSection(section: OpsSectionKey): void {
  store.setActiveOpsSection(section)
  if (!isOpsRoute.value) {
    void router.push('/')
  }
}

function go(path: string): void {
  if (route.path !== path) {
    void router.push(path)
  }
}

function handleQuickCreate(): void {
  if (!isOpsRoute.value) {
    void router.push('/')
  }
  store.requestOpenCreateTask()
}

function openCrowdBot(): void {
  store.crowdBotOpen = true
}
</script>

<template>
  <div class="min-h-screen flex bg-[var(--crowdos-bg)] text-[var(--crowdos-text)]">
    <!-- Left Collapsible Sidebar Rail (Fulcrum / Linear / KoboToolbox Pattern) -->
    <aside
      class="crowdos-sidebar-rail hidden md:flex flex-col justify-between shrink-0 border-r border-[var(--crowdos-border)] bg-[var(--crowdos-sidebar)] select-none sticky top-0 h-screen z-30"
      :class="store.sidebarCollapsed ? 'w-[72px] p-3' : 'w-[244px] p-3.5'"
    >
      <div class="space-y-6 min-w-0">
        <!-- Brand & Collapse Toggle -->
        <div class="flex items-center justify-between gap-2 px-1 pt-0.5">
          <div
            class="flex items-center gap-2.5 min-w-0 cursor-pointer"
            @click="selectOpsSection('tasks')"
          >
            <div
              class="w-9 h-9 rounded-xl flex items-center justify-center shrink-0 shadow-sm"
              style="background: linear-gradient(135deg, #2563eb, #0284c7)"
            >
              <svg
                viewBox="0 0 24 24"
                class="w-5 h-5"
                fill="none"
                stroke="#ffffff"
                stroke-width="1.9"
                stroke-linecap="round"
                stroke-linejoin="round"
                aria-hidden="true"
              >
                <circle cx="12" cy="5.2" r="2.1" fill="#ffffff" />
                <circle cx="6.2" cy="17.8" r="2.1" fill="#93c5fd" />
                <circle cx="17.8" cy="17.8" r="2.1" fill="#fde68a" />
                <path d="M12 7.5L7.3 15.8M12 7.5L16.7 15.8M8.6 17.8H15.4" />
              </svg>
            </div>
            <div v-if="!store.sidebarCollapsed" class="min-w-0 leading-tight">
              <div class="flex items-center gap-1.5">
                <span class="font-semibold text-[15px] tracking-tight text-[var(--crowdos-text)]">
                  CrowdOS
                </span>
                <span
                  class="px-1.5 py-0.5 rounded-md text-[11px] font-medium crowdos-mono bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
                >
                  {{ store.versionTag }}
                </span>
              </div>
              <p class="text-[11px] text-[var(--crowdos-text-muted)] truncate m-0 mt-0.5">
                {{ store.activeCampaign?.name || 'Field-to-Dataset OS' }}
              </p>
            </div>
          </div>

          <button
            v-if="!store.sidebarCollapsed"
            type="button"
            title="收起侧边栏"
            aria-label="收起侧边栏"
            class="w-7 h-7 rounded-lg flex items-center justify-center text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] hover:bg-[var(--crowdos-surface-muted)] border-0 bg-transparent cursor-pointer transition-colors shrink-0"
            @click="store.toggleSidebar"
          >
            <PanelLeftClose class="w-4 h-4" :stroke-width="1.8" />
          </button>
        </div>

        <!-- Expand Trigger when Collapsed -->
        <div v-if="store.sidebarCollapsed" class="flex justify-center">
          <button
            type="button"
            title="展开侧边栏"
            aria-label="展开侧边栏"
            class="w-9 h-9 rounded-xl flex items-center justify-center text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] hover:bg-[var(--crowdos-surface-muted)] border-0 bg-transparent cursor-pointer transition-colors"
            @click="store.toggleSidebar"
          >
            <PanelLeftOpen class="w-4 h-4" :stroke-width="1.8" />
          </button>
        </div>

        <!-- Navigation Group 1: Field Ops -->
        <nav class="space-y-1" aria-label="实景采集运营导航">
          <div
            v-if="!store.sidebarCollapsed"
            class="px-3 pb-1.5 text-[11px] font-semibold tracking-wider uppercase text-[var(--crowdos-text-muted)]"
          >
            实景采集运营
          </div>

          <NTooltip
            v-for="item in opsNavItems"
            :key="item.key"
            placement="right"
            :disabled="!store.sidebarCollapsed"
          >
            <template #trigger>
              <button
                type="button"
                role="tab"
                :aria-selected="isOpsRoute && store.activeOpsSection === item.key"
                :aria-label="item.tabAlias"
                class="w-full flex items-center gap-3 rounded-xl border-0 cursor-pointer transition-all duration-200 text-[13.5px] focus:outline-none"
                :class="[
                  store.sidebarCollapsed ? 'justify-center p-2.5' : 'px-3 py-2.5 text-left',
                  isOpsRoute && store.activeOpsSection === item.key
                    ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] font-semibold'
                    : 'bg-transparent text-[var(--crowdos-text-muted)] font-medium hover:bg-[var(--crowdos-surface-muted)] hover:text-[var(--crowdos-text)]'
                ]"
                @click="selectOpsSection(item.key)"
              >
                <component :is="item.icon" class="w-[18px] h-[18px] shrink-0" :stroke-width="1.8" />
                <span v-if="!store.sidebarCollapsed" class="flex-1 truncate">{{ item.label }}</span>
                <span
                  v-if="!store.sidebarCollapsed && item.badge > 0"
                  class="px-2 py-0.5 rounded-full text-[11px] font-semibold crowdos-mono bg-rose-500/12 text-rose-600 dark:text-rose-400"
                >
                  {{ item.badge }}
                </span>
                <span
                  v-else-if="!store.sidebarCollapsed && typeof item.count === 'number'"
                  class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)]"
                >
                  {{ item.count }}
                </span>
              </button>
            </template>
            {{ item.label }}
          </NTooltip>
        </nav>

        <!-- Navigation Group 2: Mobile & Research -->
        <nav class="space-y-1" aria-label="多端与科研导航">
          <div
            v-if="!store.sidebarCollapsed"
            class="px-3 pb-1.5 text-[11px] font-semibold tracking-wider uppercase text-[var(--crowdos-text-muted)]"
          >
            多端与科研
          </div>

          <NTooltip placement="right" :disabled="!store.sidebarCollapsed">
            <template #trigger>
              <button
                type="button"
                class="w-full flex items-center gap-3 rounded-xl border-0 bg-transparent cursor-pointer transition-all duration-200 text-[13.5px] font-medium text-[var(--crowdos-text-muted)] hover:bg-[var(--crowdos-surface-muted)] hover:text-[var(--crowdos-text)]"
                :class="store.sidebarCollapsed ? 'justify-center p-2.5' : 'px-3 py-2.5 text-left'"
                @click="go('/worker')"
              >
                <Smartphone class="w-[18px] h-[18px] shrink-0" :stroke-width="1.8" />
                <span v-if="!store.sidebarCollapsed" class="flex-1 truncate">手机工人端</span>
              </button>
            </template>
            手机工人端 (/worker)
          </NTooltip>

          <NTooltip
            v-if="store.researchEnabled"
            placement="right"
            :disabled="!store.sidebarCollapsed"
          >
            <template #trigger>
              <button
                type="button"
                class="w-full flex items-center gap-3 rounded-xl border-0 cursor-pointer transition-all duration-200 text-[13.5px]"
                :class="[
                  store.sidebarCollapsed ? 'justify-center p-2.5' : 'px-3 py-2.5 text-left',
                  isResearchRoute
                    ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] font-semibold'
                    : 'bg-transparent text-[var(--crowdos-text-muted)] font-medium hover:bg-[var(--crowdos-surface-muted)] hover:text-[var(--crowdos-text)]'
                ]"
                @click="go('/research')"
              >
                <FlaskConical class="w-[18px] h-[18px] shrink-0" :stroke-width="1.8" />
                <span v-if="!store.sidebarCollapsed" class="flex-1 truncate">科研实验平台</span>
              </button>
            </template>
            科研实验平台 (/research)
          </NTooltip>
        </nav>
      </div>

      <!-- Docked Ask CrowdBot Trigger at Sidebar Bottom (Never Overlaps Right Forms) -->
      <div class="pt-3 border-t border-[var(--crowdos-border)]">
        <NTooltip placement="right" :disabled="!store.sidebarCollapsed">
          <template #trigger>
            <button
              type="button"
              aria-label="打开 CrowdBot 智能导游"
              class="w-full flex items-center gap-2.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] hover:border-blue-500/40 hover:bg-[var(--crowdos-surface)] cursor-pointer transition-all duration-200 text-left focus:outline-none"
              :class="store.sidebarCollapsed ? 'justify-center p-2' : 'p-2.5'"
              @click="openCrowdBot"
            >
              <div class="relative w-9 h-9 rounded-xl bg-blue-500/10 flex items-center justify-center shrink-0">
                <img
                  src="/assets/crowdbot-avatar.png"
                  alt="CrowdBot"
                  class="w-8 h-8 object-contain"
                />
                <span
                  class="absolute -top-0.5 -right-0.5 w-2.5 h-2.5 rounded-full bg-emerald-500 sse-pulse ring-2 ring-[var(--crowdos-sidebar)]"
                />
              </div>
              <div v-if="!store.sidebarCollapsed" class="min-w-0 flex-1 leading-tight">
                <div class="text-xs font-semibold text-[var(--crowdos-text)] truncate">
                  Ask CrowdBot
                </div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate mt-0.5">
                  大白话派单 · 截图问答
                </div>
              </div>
            </button>
          </template>
          打开 CrowdBot 智能导游
        </NTooltip>
      </div>
    </aside>

    <!-- Main Right Column: Clean 56px Topbar + Spacious Content -->
    <div class="flex-1 flex flex-col min-w-0">
      <header
        class="sticky top-0 z-20 h-14 px-4 sm:px-6 border-b border-[var(--crowdos-border)] bg-[var(--crowdos-surface)]/92 backdrop-blur-md flex items-center justify-between gap-3 shrink-0"
      >
        <!-- Left: Brand (mobile only) + Active Page Title + Workspace Switcher -->
        <div class="flex items-center gap-3 min-w-0">
          <div
            class="flex md:hidden items-center gap-2 cursor-pointer shrink-0"
            @click="selectOpsSection('tasks')"
          >
            <div
              class="w-7 h-7 rounded-lg flex items-center justify-center"
              style="background: linear-gradient(135deg, #2563eb, #0284c7)"
            >
              <span class="text-xs font-bold text-white">C</span>
            </div>
            <span class="font-semibold text-sm">CrowdOS</span>
          </div>

          <h1 class="hidden md:block text-[15px] font-semibold tracking-tight m-0 truncate">
            {{ currentPageTitle }}
          </h1>

          <span class="hidden lg:inline-block h-4 w-px bg-[var(--crowdos-border-strong)]" />

          <!-- Multi-Workspace Switcher & Scoped API Keys -->
          <div class="hidden sm:flex items-center gap-1.5">
            <NSelect
              :value="store.activeWorkspaceId"
              :options="workspaceOptions"
              :consistent-menu-width="false"
              size="small"
              class="w-[132px] lg:w-[152px]"
              aria-label="切换工作空间"
              @update:value="handleWorkspaceChange"
            />
            <NTooltip trigger="hover">
              <template #trigger>
                <NButton
                  size="small"
                  quaternary
                  aria-label="工作空间 / API Keys"
                  @click="workspaceModalOpen = true"
                >
                  <template #icon>
                    <KeyRound class="w-4 h-4" :stroke-width="1.8" />
                  </template>
                  <span class="hidden xl:inline text-xs">工作空间 / API Keys</span>
                </NButton>
              </template>
              管理多租户工作空间与 Open API Keys
            </NTooltip>
          </div>
        </div>

        <!-- Right: Quiet SSE Status + QR Invite + Primary Create CTA + Theme -->
        <div class="flex items-center gap-2 shrink-0">
          <NTooltip trigger="hover">
            <template #trigger>
              <div
                class="hidden xl:inline-flex items-center gap-2 px-3 py-1 rounded-full text-xs font-medium border cursor-default"
                :class="sseStatusMeta.pillClass"
              >
                <span class="w-1.5 h-1.5 rounded-full" :class="sseStatusMeta.dotClass" />
                <span class="crowdos-mono">{{ sseStatusMeta.text }}</span>
              </div>
            </template>
            <div class="text-xs space-y-0.5">
              <div>服务状态：{{ store.health?.status ?? '检测中' }}（{{ store.versionTag }}）</div>
              <div>当前工作空间：{{ store.activeWorkspaceId }}</div>
              <div>持久化存储：{{ store.health?.storageType ?? 'H2' }}</div>
              <div>在线真人 / 任务：{{ store.humanWorkerCount }} 人 / {{ store.tasks.length }} 项</div>
              <div>活跃场次：{{ store.activeCampaign?.name ?? '默认场次' }}</div>
            </div>
          </NTooltip>

          <!-- Compact CrowdBot trigger on small screens where sidebar is hidden -->
          <NButton
            size="small"
            quaternary
            class="md:hidden"
            aria-label="打开 CrowdBot"
            @click="openCrowdBot"
          >
            CrowdBot
          </NButton>

          <NButton size="small" secondary @click="openInviteModal">
            <template #icon>
              <QrCode class="w-4 h-4" :stroke-width="1.8" />
            </template>
            <span class="hidden sm:inline">扫码邀人</span>
          </NButton>

          <NButton
            v-if="isOpsRoute"
            size="small"
            type="primary"
            @click="handleQuickCreate"
          >
            <template #icon>
              <Plus class="w-4 h-4" :stroke-width="2.1" />
            </template>
            <span>发布任务</span>
          </NButton>

          <!-- Optional RBAC Account Controls -->
          <NButton
            v-if="store.currentUserRole === 'ADMIN' && store.authStatus.enabled"
            size="small"
            quaternary
            title="账号管理"
            @click="userMgmtOpen = true"
          >
            <template #icon>
              <UserCheck class="w-4 h-4" :stroke-width="1.8" />
            </template>
          </NButton>

          <NButton
            v-if="store.currentUser"
            size="small"
            quaternary
            @click="store.authModalVisible = true"
          >
            <span class="text-xs font-medium">{{ store.currentUser.displayName }}</span>
          </NButton>
          <NButton
            v-else-if="store.authStatus.enabled"
            size="small"
            type="warning"
            secondary
            @click="store.authModalVisible = true"
          >
            <template #icon>
              <LogIn class="w-4 h-4" :stroke-width="1.8" />
            </template>
            登录
          </NButton>

          <NButton
            v-if="store.authStatus.enabled && store.authStatus.authenticated"
            size="small"
            quaternary
            title="退出登录"
            @click="store.logoutAccount()"
          >
            <template #icon>
              <LogOut class="w-4 h-4" :stroke-width="1.8" />
            </template>
          </NButton>

          <!-- Silky Light / Dark Toggle -->
          <NTooltip trigger="hover">
            <template #trigger>
              <NButton
                size="small"
                quaternary
                circle
                :aria-label="store.theme === 'dark' ? '切换至清爽浅色模式' : '切换至深邃炭黑模式'"
                @click="store.toggleTheme"
              >
                <template #icon>
                  <Sun v-if="store.theme === 'dark'" class="w-4 h-4" :stroke-width="1.85" />
                  <Moon v-else class="w-4 h-4" :stroke-width="1.85" />
                </template>
              </NButton>
            </template>
            {{ store.theme === 'dark' ? '切换至清爽浅色模式' : '切换至深邃炭黑模式' }}
          </NTooltip>
        </div>
      </header>

      <!-- Mobile Quick Section Strip (< md only) -->
      <div
        v-if="isOpsRoute"
        class="flex md:hidden items-center gap-1.5 px-4 py-2 border-b border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] overflow-x-auto"
      >
        <button
          v-for="item in opsNavItems"
          :key="item.key"
          type="button"
          class="px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap border-0 cursor-pointer transition-colors"
          :class="
            store.activeOpsSection === item.key
              ? 'bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] font-semibold'
              : 'bg-transparent text-[var(--crowdos-text-muted)]'
          "
          @click="selectOpsSection(item.key)"
        >
          {{ item.label }}
        </button>
        <button
          v-if="store.researchEnabled"
          type="button"
          class="px-3 py-1.5 rounded-lg text-xs font-medium whitespace-nowrap border-0 bg-transparent text-[var(--crowdos-text-muted)] cursor-pointer"
          @click="go('/research')"
        >
          科研台
        </button>
      </div>

      <!-- Main Spacious Workspace Viewport -->
      <main class="flex-1 min-w-0 px-4 sm:px-6 py-5">
        <div class="max-w-[1560px] mx-auto">
          <slot />
        </div>
      </main>
    </div>

    <!-- Shared Global Modals -->
    <InviteWorkerModal v-model:show="inviteModalOpen" />
    <AuthModal v-model:show="store.authModalVisible" />
    <UserManagementModal v-model:show="userMgmtOpen" />
    <WorkspaceAndApiKeysModal v-model:show="workspaceModalOpen" />
  </div>
</template>
