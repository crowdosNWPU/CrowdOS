<script setup lang="ts">
import { computed, h, provide, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  NButton,
  NDropdown,
  NPopconfirm,
  NSelect,
  NTooltip,
  useMessage,
  type DropdownDividerOption,
  type DropdownOption,
  type DropdownRenderOption,
  type SelectOption
} from 'naive-ui'
import {
  CheckSquare,
  ChevronDown,
  FlaskConical,
  Globe,
  KeyRound,
  Link2,
  LogIn,
  LogOut,
  Map as MapIcon,
  Moon,
  Package,
  PanelLeftClose,
  PanelLeftOpen,
  Plus,
  QrCode,
  RotateCcw,
  ScrollText,
  Shield,
  ShieldCheck,
  Smartphone,
  Sparkles,
  Sun,
  UserCheck,
  UserCog,
  Users,
  Wallet
} from 'lucide-vue-next'
import AuthModal from '@/components/auth/AuthModal.vue'
import AuthSecurityModal from '@/components/auth/AuthSecurityModal.vue'
import UserManagementModal from '@/components/auth/UserManagementModal.vue'
import AuditLogModal from '@/components/ops/AuditLogModal.vue'
import InviteWorkerModal from '@/components/ops/InviteWorkerModal.vue'
import PayoutCenterModal from '@/components/ops/PayoutCenterModal.vue'
import WorkspaceAndApiKeysModal from '@/components/ops/WorkspaceAndApiKeysModal.vue'
import {
  OPEN_INVITE_MODAL_KEY,
  countTaskPendingAppeals,
  countTaskPendingReviews
} from '@/components/ops/opsContext'
import { useAppStore, type OpsSectionKey } from '@/stores/app'
import { useI18n } from '@/utils/i18n'

const route = useRoute()
const router = useRouter()
const store = useAppStore()
const message = useMessage()
const { locale, t, toggleLocale } = useI18n()

const inviteModalOpen = ref(false)
const userMgmtOpen = ref(false)
const authSecurityOpen = ref(false)
const workspaceModalOpen = ref(false)
const auditLogOpen = ref(false)
const payoutCenterOpen = ref(false)
const resettingSandbox = ref(false)
const reopenSecurityAfterAuth = ref(false)

const workspaceOptions = computed<SelectOption[]>(() => {
  if (store.workspaces.length === 0) {
    return [{ label: t('默认空间', 'Default Space'), value: 'ws-default' }]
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
    message.success(
      t(
        `已切换工作空间：${matched?.name ?? workspaceId}`,
        `Switched workspace: ${matched?.name ?? workspaceId}`
      )
    )
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('切换工作空间失败', 'Failed to switch workspace')
    )
  }
}

function openInviteModal(): void {
  inviteModalOpen.value = true
}

provide(OPEN_INVITE_MODAL_KEY, openInviteModal)

const isOpsRoute = computed<boolean>(() => route.path === '/' || route.path === '/ops')
const isResearchRoute = computed<boolean>(() => route.path === '/research')

const totalPendingReviews = computed<number>(() =>
  store.tasks.reduce((sum, task) => sum + countTaskPendingReviews(task), 0)
)

const totalPendingAppeals = computed<number>(() =>
  store.tasks.reduce((sum, task) => sum + countTaskPendingAppeals(task), 0)
)

const reviewAttentionCount = computed<number>(
  () => totalPendingReviews.value + totalPendingAppeals.value
)

const opsNavItems = computed(() => [
  {
    key: 'tasks' as OpsSectionKey,
    label: t('地图调度台', 'Dispatch Map'),
    tabAlias: '任务发布与派单',
    icon: MapIcon,
    badge: 0
  },
  {
    key: 'review' as OpsSectionKey,
    label: t('质检与标注台', 'QC & Labeling'),
    tabAlias: '人工审核与结单',
    icon: CheckSquare,
    badge: reviewAttentionCount.value
  },
  {
    key: 'workers' as OpsSectionKey,
    label: t('采集员与榜单', 'Workers & Board'),
    tabAlias: '真人档案与榜单',
    icon: Users,
    badge: 0,
    count: store.humanWorkerCount
  },
  {
    key: 'archive' as OpsSectionKey,
    label: t('数据集与归档', 'Datasets & Archive'),
    tabAlias: '场次历史归档',
    icon: Package,
    badge: 0
  }
])

const currentPageTitle = computed<string>(() => {
  if (isResearchRoute.value) return t('科研实验平台', 'Research Lab')
  const matched = opsNavItems.value.find((i) => i.key === store.activeOpsSection)
  return matched ? matched.label : t('地图调度台', 'Dispatch Map')
})

const sseStatusMeta = computed(() => {
  if (store.sseState === 'connected') {
    return {
      text: t(
        `${store.humanWorkerCount} 真人在线 · 实时同步`,
        `${store.humanWorkerCount} Live · Synced`
      ),
      shortText: t('实时同步', 'Synced'),
      pillClass:
        'bg-emerald-500/10 text-emerald-700 dark:text-emerald-400 border-emerald-500/20',
      dotClass: 'bg-emerald-500 sse-pulse'
    }
  }
  if (store.sseState === 'connecting') {
    return {
      text: t('实时通道连接中', 'Syncing stream...'),
      shortText: t('连接中', 'Connecting'),
      pillClass: 'bg-amber-500/10 text-amber-700 dark:text-amber-400 border-amber-500/20',
      dotClass: 'bg-amber-500 sse-pulse'
    }
  }
  return {
    text: t('连接已断开 · 重连中', 'Disconnected · Retrying'),
    shortText: t('重连中', 'Retrying'),
    pillClass: 'bg-rose-500/10 text-rose-700 dark:text-rose-400 border-rose-500/20',
    dotClass: 'bg-rose-500'
  }
})

// Unified Account & Security Dropdown Logic
const hasLogoutSession = computed<boolean>(() =>
  Boolean(
    store.currentUser ||
      store.hasStoredJwt ||
      store.hasStoredPasscode ||
      (store.authStatus.enabled && store.authStatus.authenticated)
  )
)

const isLockedOutGuest = computed<boolean>(
  () => !store.currentUser && store.authStatus.enabled && !store.authStatus.authenticated
)

const currentRoleBadgeClass = computed<string>(() => {
  const role = store.currentUser?.role
  if (role === 'ADMIN') {
    return 'bg-blue-500/12 text-blue-700 dark:text-blue-300'
  }
  if (role === 'REVIEWER') {
    return 'bg-amber-500/15 text-amber-700 dark:text-amber-300'
  }
  if (role === 'MEMBER') {
    return 'bg-violet-500/15 text-violet-700 dark:text-violet-300'
  }
  return 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-300'
})

async function handleCopySandboxInviteLink(): Promise<void> {
  if (typeof window === 'undefined') return
  const ws = store.activeWorkspaceId || 'ws-default'
  const url = `${window.location.origin}${window.location.pathname}?workspace=${encodeURIComponent(ws)}`
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(url)
      message.success(
        t(
          `已复制沙盒协作邀请链接（?workspace=${ws}）`,
          `Copied sandbox invite link (?workspace=${ws})`
        )
      )
    } else {
      message.info(url)
    }
  } catch {
    message.info(url)
  }
}

async function handleResetSandbox(): Promise<void> {
  resettingSandbox.value = true
  try {
    const res = await store.resetGuestSandbox(true)
    message.success(
      t(
        `已重置独立体验沙盒：${res.workspaceId}`,
        `Sandbox reset cleanly: ${res.workspaceId}`
      )
    )
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('重置沙盒失败', 'Failed to reset sandbox')
    )
  } finally {
    resettingSandbox.value = false
  }
}

type AccountMenuOption = DropdownOption | DropdownDividerOption | DropdownRenderOption

const accountDropdownOptions = computed<AccountMenuOption[]>(() => {
  const options: AccountMenuOption[] = [
    {
      key: 'account-header',
      type: 'render',
      render: () =>
        h(
          'div',
          {
            class: 'px-3 py-2 min-w-[216px] select-none'
          },
          [
            h('div', { class: 'flex items-center justify-between gap-2' }, [
              h(
                'span',
                { class: 'text-xs font-semibold text-[var(--crowdos-text)] truncate' },
                store.currentUser
                  ? store.currentUser.displayName
                  : store.authStatus.enabled
                    ? t('口令已解锁会话', 'Passcode Session')
                    : t('开放演示模式', 'Open Demo Mode')
              ),
              h(
                'span',
                {
                  class: [
                    'inline-flex items-center gap-1 px-1.5 py-0.5 rounded-md text-[10px] font-semibold',
                    store.authStatus.enabled
                      ? 'bg-emerald-500/12 text-emerald-700 dark:text-emerald-400'
                      : 'bg-amber-500/12 text-amber-700 dark:text-amber-400'
                  ]
                },
                [
                  h('span', {
                    class: [
                      'w-1.5 h-1.5 rounded-full',
                      store.authStatus.enabled ? 'bg-emerald-500' : 'bg-amber-500'
                    ]
                  }),
                  store.authStatus.enabled
                    ? t('RBAC 已保护', 'RBAC Active')
                    : t('未开启拦截', 'Open Mode')
                ]
              )
            ]),
            h(
              'div',
              { class: 'text-[11px] text-[var(--crowdos-text-muted)] mt-0.5 crowdos-mono truncate' },
              store.currentUser
                ? `@${store.currentUser.username} · ${store.currentUser.role}`
                : t('未登录账号 · 点击下方登录或配置权限', 'Not signed in · Sign in or configure RBAC')
            )
          ]
        )
    },
    {
      key: 'd-top',
      type: 'divider'
    },
    {
      key: 'security',
      label: t('安全与权限模式 (RBAC)', 'Security & RBAC Mode'),
      icon: () =>
        h(store.authStatus.enabled ? ShieldCheck : Shield, {
          class: store.authStatus.enabled
            ? 'w-4 h-4 text-emerald-600 dark:text-emerald-400'
            : 'w-4 h-4 text-amber-600 dark:text-amber-400',
          strokeWidth: 1.85
        })
    }
  ]

  if (store.isAdmin) {
    options.push(
      {
        key: 'payout-center',
        label:
          store.pendingWithdrawalCount > 0
            ? t(
                `结算与支付中心 (${store.pendingWithdrawalCount} 待提现)`,
                `Payout Center (${store.pendingWithdrawalCount} pending)`
              )
            : t('结算与支付中心', 'Payout Center'),
        icon: () => h(Wallet, { class: 'w-4 h-4 text-emerald-600 dark:text-emerald-400', strokeWidth: 1.85 })
      },
      {
        key: 'audit-logs',
        label: t('全局操作审计日志', 'Global Audit Logs'),
        icon: () => h(ScrollText, { class: 'w-4 h-4 text-blue-600 dark:text-blue-400', strokeWidth: 1.85 })
      },
      {
        key: 'users',
        label: t('账号与角色管理', 'Accounts & Roles'),
        icon: () => h(UserCog, { class: 'w-4 h-4', strokeWidth: 1.85 })
      }
    )
  }

  options.push({
    key: 'auth',
    label: store.currentUser
      ? t('切换账号 / 登录', 'Switch Account / Sign In')
      : t('登录 / 创建管理员', 'Sign In / Create Admin'),
    icon: () => h(LogIn, { class: 'w-4 h-4', strokeWidth: 1.85 })
  })

  if (hasLogoutSession.value) {
    options.push(
      {
        key: 'd-logout',
        type: 'divider'
      },
      {
        key: 'logout',
        label: t('退出登录', 'Sign Out'),
        icon: () => h(LogOut, { class: 'w-4 h-4 text-rose-500', strokeWidth: 1.85 }),
        props: {
          class: 'text-rose-600 dark:text-rose-400'
        }
      }
    )
  }

  return options
})

async function handleLogout(): Promise<void> {
  await store.logoutAccount()
  if (!store.authStatus.enabled) {
    await store.bootstrap(true)
  }
  message.success(t('已退出当前账号', 'Signed out successfully'))
}

function handleAccountMenuSelect(key: string | number): void {
  if (key === 'security') {
    authSecurityOpen.value = true
  } else if (key === 'payout-center') {
    payoutCenterOpen.value = true
  } else if (key === 'audit-logs') {
    auditLogOpen.value = true
  } else if (key === 'users') {
    userMgmtOpen.value = true
  } else if (key === 'auth') {
    reopenSecurityAfterAuth.value = false
    store.authModalVisible = true
  } else if (key === 'logout') {
    void handleLogout()
  }
}

function handleOpenAuthFromSecurity(): void {
  authSecurityOpen.value = false
  reopenSecurityAfterAuth.value = true
  store.authModalVisible = true
}

function handleOpenUsersFromSecurity(): void {
  authSecurityOpen.value = false
  userMgmtOpen.value = true
}

function handleOpenSecurityFromUsers(): void {
  userMgmtOpen.value = false
  authSecurityOpen.value = true
}

function handleAuthModalAuthenticated(): void {
  if (reopenSecurityAfterAuth.value) {
    reopenSecurityAfterAuth.value = false
    authSecurityOpen.value = true
  }
}

function handleAuthModalShowChange(visible: boolean): void {
  store.authModalVisible = visible
  if (!visible) {
    reopenSecurityAfterAuth.value = false
  }
}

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
            :title="t('收起侧边栏', 'Collapse sidebar')"
            :aria-label="t('收起侧边栏', 'Collapse sidebar')"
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
            :title="t('展开侧边栏', 'Expand sidebar')"
            :aria-label="t('展开侧边栏', 'Expand sidebar')"
            class="w-9 h-9 rounded-xl flex items-center justify-center text-[var(--crowdos-text-muted)] hover:text-[var(--crowdos-text)] hover:bg-[var(--crowdos-surface-muted)] border-0 bg-transparent cursor-pointer transition-colors"
            @click="store.toggleSidebar"
          >
            <PanelLeftOpen class="w-4 h-4" :stroke-width="1.8" />
          </button>
        </div>

        <!-- Navigation Group 1: Field Ops -->
        <nav class="space-y-1" :aria-label="t('实景采集运营导航', 'Field Operations Navigation')">
          <div
            v-if="!store.sidebarCollapsed"
            class="px-3 pb-1.5 text-[11px] font-semibold tracking-wider uppercase text-[var(--crowdos-text-muted)]"
          >
            {{ t('实景采集运营', 'Field Operations') }}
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
        <nav class="space-y-1" :aria-label="t('多端与科研导航', 'Mobile & Research Navigation')">
          <div
            v-if="!store.sidebarCollapsed"
            class="px-3 pb-1.5 text-[11px] font-semibold tracking-wider uppercase text-[var(--crowdos-text-muted)]"
          >
            {{ t('多端与科研', 'Mobile & Research') }}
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
                <span v-if="!store.sidebarCollapsed" class="flex-1 truncate">
                  {{ t('手机工人端', 'Mobile Worker') }}
                </span>
              </button>
            </template>
            {{ t('手机工人端 (/worker)', 'Mobile Worker (/worker)') }}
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
                <span v-if="!store.sidebarCollapsed" class="flex-1 truncate">
                  {{ t('科研实验平台', 'Research Lab') }}
                </span>
              </button>
            </template>
            {{ t('科研实验平台 (/research)', 'Research Lab (/research)') }}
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
                  {{ t('大白话派单 · 截图问答', 'AI Dispatch · Visual Q&A') }}
                </div>
              </div>
            </button>
          </template>
          {{ t('打开 CrowdBot 智能导游', 'Open CrowdBot Copilot') }}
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
              :aria-label="t('切换工作空间', 'Switch workspace')"
              @update:value="handleWorkspaceChange"
            />
            <NTooltip trigger="hover">
              <template #trigger>
                <NButton
                  size="small"
                  quaternary
                  :aria-label="t('工作空间 / API Keys', 'Workspaces / API Keys')"
                  @click="workspaceModalOpen = true"
                >
                  <template #icon>
                    <KeyRound class="w-4 h-4" :stroke-width="1.8" />
                  </template>
                  <span class="hidden xl:inline text-xs">
                    {{ t('工作空间 / API Keys', 'Workspaces / API Keys') }}
                  </span>
                </NButton>
              </template>
              {{ t('管理多租户工作空间与 Open API Keys', 'Manage workspaces & Open API Keys') }}
            </NTooltip>
          </div>
        </div>

        <!-- Right: Quiet SSE Status + QR Invite + Primary Create CTA + Unified Account Menu + Locale + Theme -->
        <div class="flex items-center gap-1.5 sm:gap-2 shrink-0">
          <NTooltip trigger="hover">
            <template #trigger>
              <div
                class="hidden xl:inline-flex items-center gap-2 px-2.5 2xl:px-3 py-1 rounded-full text-xs font-medium border cursor-default"
                :class="sseStatusMeta.pillClass"
              >
                <span class="w-1.5 h-1.5 rounded-full" :class="sseStatusMeta.dotClass" />
                <span class="hidden 2xl:inline crowdos-mono">{{ sseStatusMeta.text }}</span>
              </div>
            </template>
            <div class="text-xs space-y-0.5">
              <div>
                {{ t('服务状态：', 'Server:') }} {{ store.health?.status ?? t('检测中', 'Checking') }} ({{
                  store.versionTag
                }})
              </div>
              <div>{{ t('当前工作空间：', 'Workspace:') }} {{ store.activeWorkspaceId }}</div>
              <div>{{ t('持久化存储：', 'Storage:') }} {{ store.health?.storageType ?? 'H2' }}</div>
              <div>
                {{ t('在线真人 / 任务：', 'Workers / Tasks:') }} {{ store.humanWorkerCount }} /
                {{ store.tasks.length }}
              </div>
              <div>
                {{ t('活跃场次：', 'Active Campaign:') }}
                {{ store.activeCampaign?.name ?? t('默认场次', 'Default Campaign') }}
              </div>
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
            <span class="hidden sm:inline">{{ t('扫码邀人', 'Invite QR') }}</span>
          </NButton>

          <NButton
            v-if="isOpsRoute && store.canPublishTask"
            size="small"
            type="primary"
            @click="handleQuickCreate"
          >
            <template #icon>
              <Plus class="w-4 h-4" :stroke-width="2.1" />
            </template>
            <span>{{ t('发布任务', 'New Task') }}</span>
          </NButton>

          <!-- Unified Account & RBAC Security Menu -->
          <NButton
            v-if="isLockedOutGuest"
            size="small"
            type="warning"
            secondary
            @click="store.authModalVisible = true"
          >
            <template #icon>
              <LogIn class="w-4 h-4" :stroke-width="1.85" />
            </template>
            {{ t('登录', 'Sign In') }}
          </NButton>

          <NDropdown
            v-else
            trigger="click"
            placement="bottom-end"
            :options="accountDropdownOptions"
            @select="handleAccountMenuSelect"
          >
            <!-- Logged-in Account Chip -->
            <button
              v-if="store.currentUser"
              type="button"
              :title="
                store.authStatus.enabled
                  ? t('三角色 RBAC 保护已开启 · 点击管理账号与权限', 'RBAC active · Click for account & security')
                  : t('开放演示模式 · 点击开启 RBAC 或管理账号', 'Open demo mode · Click to enable RBAC or manage accounts')
              "
              class="inline-flex items-center gap-2 h-8 pl-2 pr-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/75 hover:bg-[var(--crowdos-surface-muted)] hover:border-[var(--crowdos-border-strong)] cursor-pointer transition-all duration-150 focus:outline-none"
            >
              <span
                class="relative w-5 h-5 rounded-lg flex items-center justify-center shrink-0"
                :class="
                  store.currentUser.role === 'ADMIN'
                    ? 'bg-blue-500/15 text-blue-600 dark:text-blue-400'
                    : store.currentUser.role === 'REVIEWER'
                      ? 'bg-amber-500/15 text-amber-600 dark:text-amber-400'
                      : store.currentUser.role === 'MEMBER'
                        ? 'bg-violet-500/15 text-violet-600 dark:text-violet-400'
                        : 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400'
                "
              >
                <ShieldCheck
                  v-if="store.currentUser.role === 'ADMIN'"
                  class="w-3.5 h-3.5"
                  :stroke-width="2"
                />
                <UserCheck v-else class="w-3.5 h-3.5" :stroke-width="2" />
                <span
                  class="absolute -top-0.5 -right-0.5 w-2 h-2 rounded-full ring-2 ring-[var(--crowdos-surface)]"
                  :class="store.authStatus.enabled ? 'bg-emerald-500' : 'bg-amber-500'"
                />
              </span>
              <span class="text-xs font-medium text-[var(--crowdos-text)] max-w-[92px] truncate">
                {{ store.currentUser.displayName }}
              </span>
              <span
                class="hidden lg:inline-flex px-1.5 py-0.5 rounded-md text-[10px] font-semibold tracking-wide crowdos-mono"
                :class="currentRoleBadgeClass"
              >
                {{ store.currentUser.role }}
              </span>
              <ChevronDown
                class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)] shrink-0"
                :stroke-width="1.9"
              />
            </button>

            <!-- Open Demo Mode (Not Signed In) or Passcode Session Pill -->
            <button
              v-else
              type="button"
              :title="
                store.authStatus.enabled
                  ? t('已通过外场口令解锁 · 点击管理权限与账号', 'Unlocked via passcode · Click for security menu')
                  : t('开放演示模式 · 点击登录管理员或开启 RBAC', 'Open demo mode · Sign in or configure RBAC')
              "
              class="inline-flex items-center gap-1.5 h-8 px-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/70 hover:bg-[var(--crowdos-surface-muted)] hover:border-[var(--crowdos-border-strong)] cursor-pointer transition-all duration-150 focus:outline-none text-xs font-medium text-[var(--crowdos-text)]"
            >
              <span
                class="w-2 h-2 rounded-full shrink-0"
                :class="store.authStatus.enabled ? 'bg-emerald-500' : 'bg-amber-500'"
              />
              <ShieldCheck
                v-if="store.authStatus.enabled"
                class="w-3.5 h-3.5 text-emerald-600 dark:text-emerald-400 shrink-0"
                :stroke-width="1.9"
              />
              <Shield
                v-else
                class="w-3.5 h-3.5 text-amber-600 dark:text-amber-400 shrink-0"
                :stroke-width="1.9"
              />
              <span class="hidden md:inline whitespace-nowrap">
                {{
                  store.authStatus.enabled
                    ? t('RBAC · 口令会话', 'RBAC · Passcode')
                    : t('开放模式 · 登录/权限', 'Open Mode · Auth')
                }}
              </span>
              <ChevronDown
                class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)] shrink-0"
                :stroke-width="1.9"
              />
            </button>
          </NDropdown>

          <!-- Compact 中 / EN Language Switcher -->
          <NTooltip trigger="hover">
            <template #trigger>
              <button
                type="button"
                :aria-label="t('切换语言为英文', 'Switch language to Chinese')"
                class="inline-flex items-center gap-1.5 h-8 px-2.5 rounded-xl border border-[var(--crowdos-border)] bg-transparent hover:bg-[var(--crowdos-surface-muted)] cursor-pointer transition-colors focus:outline-none"
                @click="toggleLocale"
              >
                <Globe class="w-3.5 h-3.5 text-[var(--crowdos-text-muted)]" :stroke-width="1.85" />
                <span class="text-[11.5px] font-semibold tracking-tight leading-none">
                  <span
                    :class="
                      locale === 'zh'
                        ? 'text-[var(--crowdos-accent)]'
                        : 'text-[var(--crowdos-text-muted)]'
                    "
                  >
                    中
                  </span>
                  <span class="mx-0.5 text-[var(--crowdos-text-muted)] opacity-45">/</span>
                  <span
                    :class="
                      locale === 'en'
                        ? 'text-[var(--crowdos-accent)]'
                        : 'text-[var(--crowdos-text-muted)]'
                    "
                  >
                    EN
                  </span>
                </span>
              </button>
            </template>
            {{ locale === 'zh' ? 'Switch to English (EN)' : '切换至简体中文 (中)' }}
          </NTooltip>

          <!-- Silky Light / Dark Toggle -->
          <NTooltip trigger="hover">
            <template #trigger>
              <NButton
                size="small"
                quaternary
                circle
                :aria-label="
                  store.theme === 'dark'
                    ? t('切换至清爽浅色模式', 'Switch to Light Mode')
                    : t('切换至深邃炭黑模式', 'Switch to Dark Mode')
                "
                @click="store.toggleTheme"
              >
                <template #icon>
                  <Sun v-if="store.theme === 'dark'" class="w-4 h-4" :stroke-width="1.85" />
                  <Moon v-else class="w-4 h-4" :stroke-width="1.85" />
                </template>
              </NButton>
            </template>
            {{
              store.theme === 'dark'
                ? t('切换至清爽浅色模式', 'Switch to Light Mode')
                : t('切换至深邃炭黑模式', 'Switch to Dark Mode')
            }}
          </NTooltip>
        </div>
      </header>

      <!-- Clean Airy Guest Auto-Sandbox Status Banner -->
      <div
        v-if="store.isAutoSandbox"
        class="px-4 sm:px-6 py-2 border-b border-sky-500/20 bg-sky-500/8 flex flex-wrap items-center justify-between gap-2 text-xs"
      >
        <div class="flex items-center gap-2 min-w-0 flex-wrap">
          <span class="inline-flex items-center gap-1.5 px-2 py-0.5 rounded-full bg-sky-500/15 text-sky-700 dark:text-sky-300 font-semibold shrink-0">
            <Sparkles class="w-3.5 h-3.5" :stroke-width="1.9" />
            {{ t('独立体验沙盒', 'Guest Auto-Sandbox') }}
          </span>
          <span class="text-[var(--crowdos-text-muted)] truncate">
            {{
              t(
                '访客独立沙盒模式 · 你的操作仅当前隔离空间可见，不会干扰他人',
                'Isolated guest workspace — your changes stay private to this sandbox'
              )
            }}
          </span>
          <code class="px-1.5 py-0.5 rounded-md bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-[11px] crowdos-mono text-[var(--crowdos-text)]">
            {{ store.activeWorkspaceId }}
          </code>
        </div>
        <div class="flex items-center gap-1.5 shrink-0">
          <NButton size="tiny" secondary type="info" @click="handleCopySandboxInviteLink">
            <template #icon><Link2 class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
            {{ t('复制协作邀请链接', 'Copy Invite Link') }}
          </NButton>
          <NPopconfirm @positive-click="handleResetSandbox">
            <template #trigger>
              <NButton size="tiny" quaternary :loading="resettingSandbox">
                <template #icon><RotateCcw class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
                {{ t('重置我的沙盒', 'Reset Sandbox') }}
              </NButton>
            </template>
            {{
              t(
                '确定创建一个全新隔离沙盒并重新载入示例数据吗？',
                'Create a fresh isolated guest sandbox with sample data?'
              )
            }}
          </NPopconfirm>
        </div>
      </div>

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
          {{ t('科研台', 'Research') }}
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
    <AuthModal
      :show="store.authModalVisible"
      @update:show="handleAuthModalShowChange"
      @authenticated="handleAuthModalAuthenticated"
    />
    <AuthSecurityModal
      v-model:show="authSecurityOpen"
      @open-auth="handleOpenAuthFromSecurity"
      @open-users="handleOpenUsersFromSecurity"
    />
    <UserManagementModal
      v-model:show="userMgmtOpen"
      @open-security="handleOpenSecurityFromUsers"
    />
    <WorkspaceAndApiKeysModal v-model:show="workspaceModalOpen" />
    <AuditLogModal v-model:show="auditLogOpen" />
    <PayoutCenterModal v-model:show="payoutCenterOpen" />
  </div>
</template>
