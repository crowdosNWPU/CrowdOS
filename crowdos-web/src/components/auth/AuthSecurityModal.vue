<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NInput,
  NModal,
  NSwitch,
  NTag,
  useMessage
} from 'naive-ui'
import {
  AlertTriangle,
  Check,
  KeyRound,
  Lock,
  Minus,
  ShieldAlert,
  ShieldCheck,
  UserCog,
  UserPlus,
  Users
} from 'lucide-vue-next'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'open-auth'): void
  (e: 'open-users'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const toggling = ref(false)
const savingInvite = ref(false)
const inviteCodeInput = ref('')
const inviteCodeDirty = ref(false)
const errorText = ref('')

const isRbacEnabled = computed(() => Boolean(store.authStatus.enabled))
const needsBootstrap = computed(() => Boolean(store.authStatus.needsBootstrap))
const isAdminSession = computed(() => store.currentUserRole === 'ADMIN')
const canModifySettings = computed(() => !isRbacEnabled.value || isAdminSession.value)

watch(
  () => props.show,
  (open) => {
    if (open) {
      errorText.value = ''
      inviteCodeDirty.value = false
      void store.checkAuth()
    }
  }
)

interface PermissionRow {
  key: string
  capability: string
  detail: string
  admin: boolean
  reviewer: boolean
  worker: boolean
}

const permissionMatrix = computed<PermissionRow[]>(() => [
  {
    key: 'rbac',
    capability: t('账号与角色管理 · 开关 RBAC', 'Accounts, Roles & RBAC Toggle'),
    detail: t('创建/停用账号、实时启停三角色权限与邀请码', 'Manage accounts, toggle RBAC live & invite codes'),
    admin: true,
    reviewer: false,
    worker: false
  },
  {
    key: 'tasks',
    capability: t('创建 / 编辑 / 批量删除任务', 'Create, Edit & Batch-Delete Tasks'),
    detail: t('全生命周期任务编排、派单与关闭', 'Full task authoring, editing, dispatch & closing'),
    admin: true,
    reviewer: false,
    worker: false
  },
  {
    key: 'evict',
    capability: t('踢出 / 移除外业工人', 'Evict / Remove Field Workers'),
    detail: t('移出异常采集节点并释放其进行中任务', 'Evict workers and release active assignments'),
    admin: true,
    reviewer: false,
    worker: false
  },
  {
    key: 'infra',
    capability: t('工作空间 / API Key / VLM / Webhook', 'Workspaces, API Keys, VLM & Webhooks'),
    detail: t('多租户隔离、开发者密钥与视觉审核集成', 'Multi-tenant isolation, API keys & integrations'),
    admin: true,
    reviewer: false,
    worker: false
  },
  {
    key: 'settlement',
    capability: t('标记结算打款 · 清空 / 归档场次', 'Payout Settlement & Archive / Clear'),
    detail: t('财务结算打款确认、场次归档与演示数据重置', 'Mark payout batches paid, archive & reset campaigns'),
    admin: true,
    reviewer: false,
    worker: false
  },
  {
    key: 'qc',
    capability: t('质检一审 / 二审 · 2D 标注 · 申诉裁决 · 导出', 'Dual QC, 2D Labeling, Appeals & Export'),
    detail: t('图片框选标注、复审通过/驳回、裁决申诉与导出数据集', '2D bbox annotation, review decisions, appeals & datasets'),
    admin: true,
    reviewer: true,
    worker: false
  },
  {
    key: 'worker',
    capability: t('/worker 端接单 / 抢单 / 拍照上报 / 申诉', '/worker Claim, Accept, Capture & Appeals'),
    detail: t('外业手机端任务执行、查看收益与提交驳回申诉', 'Mobile field execution, earnings view & rejection appeals'),
    admin: true,
    reviewer: false,
    worker: true
  }
])

const roleCards = computed(() => [
  {
    role: 'ADMIN',
    tagType: 'info' as const,
    title: t('系统管理员', 'Administrator'),
    summary: t(
      '独享账号与 RBAC 控制、踢出工人、任务增删改、工作空间/API Key、VLM/Webhook、结算打款与清空/归档场次。',
      'Exclusive control over accounts, RBAC toggle, worker eviction, task CRUD, workspaces/API keys, VLM/webhooks, payouts, and campaign lifecycle.'
    )
  },
  {
    role: 'REVIEWER',
    tagType: 'warning' as const,
    title: t('质检审核员', 'QC Reviewer'),
    summary: t(
      '负责质检与 2D 框选标注、一审/二审、驳回申诉裁决与导出数据集；无权踢人、删除任务或修改系统配置。',
      'Handles QC review, 2D bbox annotation, dual-review, appeal resolution, and dataset export; cannot evict workers, delete tasks, or alter system config.'
    )
  },
  {
    role: 'WORKER',
    tagType: 'success' as const,
    title: t('外业采集员', 'Field Worker'),
    summary: t(
      '仅限 /worker 移动端接单、抢单、拍照上报、查看累计收益与发起申诉，无法访问 / 管理控制台。',
      'Restricted to /worker mobile portal for claiming, accepting, photo capture, earnings, and appeals; blocked from / admin console.'
    )
  }
])

async function handleToggleRbac(nextEnabled: boolean): Promise<void> {
  errorText.value = ''
  if (nextEnabled && needsBootstrap.value) {
    message.warning(
      t(
        '请先初始化首位管理员账号后再开启 RBAC 保护',
        'Please initialize the first ADMIN account before enabling RBAC'
      )
    )
    emit('open-auth')
    return
  }
  toggling.value = true
  try {
    const payload = inviteCodeDirty.value
      ? { enabled: nextEnabled, workerInviteCode: inviteCodeInput.value.trim() }
      : { enabled: nextEnabled }
    await store.updateAuthSettings(payload)
    await store.checkAuth()
    if (nextEnabled) {
      message.success(
        t(
          '三角色 RBAC 权限保护已实时开启（无需重启服务）',
          '3-Role RBAC protection is now active (no server restart needed)'
        )
      )
    } else {
      message.success(
        t(
          '已切换至开放演示模式（免登访问已恢复）',
          'Switched to Open Demo Mode (no login required)'
        )
      )
    }
  } catch (err) {
    const msg =
      err instanceof Error
        ? err.message
        : t('更新安全模式失败', 'Failed to update RBAC mode')
    errorText.value = msg
    message.error(msg)
  } finally {
    toggling.value = false
  }
}

async function handleSaveInviteCode(clear = false): Promise<void> {
  errorText.value = ''
  savingInvite.value = true
  try {
    const nextCode = clear ? '' : inviteCodeInput.value.trim()
    await store.updateAuthSettings({
      enabled: store.authStatus.enabled,
      workerInviteCode: nextCode
    })
    inviteCodeInput.value = nextCode
    inviteCodeDirty.value = false
    message.success(
      nextCode
        ? t(`外业工人自注册邀请码已更新为「${nextCode}」`, `Worker invite code updated to "${nextCode}"`)
        : t('已清除邀请码，外业工人可自由注册', 'Invite code cleared; worker self-registration is open')
    )
  } catch (err) {
    const msg =
      err instanceof Error
        ? err.message
        : t('保存邀请码失败', 'Failed to save invite code')
    errorText.value = msg
    message.error(msg)
  } finally {
    savingInvite.value = false
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    :title="t('安全与权限模式 (RBAC 控制中心)', 'Security & RBAC Control Center')"
    class="max-w-3xl w-[95vw] rounded-2xl"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-4">
      <!-- Live Protection Status Banner -->
      <div
        class="p-4 rounded-2xl border flex flex-col sm:flex-row sm:items-center justify-between gap-3 transition-colors"
        :class="
          isRbacEnabled
            ? 'bg-emerald-500/8 border-emerald-500/25'
            : 'bg-amber-500/8 border-amber-500/25'
        "
      >
        <div class="flex items-start gap-3 min-w-0">
          <div
            class="w-10 h-10 rounded-xl flex items-center justify-center shrink-0 mt-0.5"
            :class="
              isRbacEnabled
                ? 'bg-emerald-500/15 text-emerald-600 dark:text-emerald-400'
                : 'bg-amber-500/15 text-amber-600 dark:text-amber-400'
            "
          >
            <ShieldCheck v-if="isRbacEnabled" class="w-5 h-5" :stroke-width="2" />
            <ShieldAlert v-else class="w-5 h-5" :stroke-width="2" />
          </div>
          <div class="min-w-0 space-y-1">
            <div class="flex items-center gap-2 flex-wrap">
              <span class="text-sm font-semibold text-[var(--crowdos-text)]">
                {{
                  isRbacEnabled
                    ? t('三角色 RBAC 保护中', '3-Role RBAC Protection Active')
                    : t('开放演示模式', 'Open Demo Mode')
                }}
              </span>
              <span
                class="px-2 py-0.5 rounded-md text-[11px] font-medium crowdos-mono"
                :class="
                  isRbacEnabled
                    ? 'bg-emerald-500/15 text-emerald-700 dark:text-emerald-300'
                    : 'bg-amber-500/15 text-amber-700 dark:text-amber-300'
                "
              >
                auth.enabled={{ isRbacEnabled ? 'true' : 'false' }}
              </span>
            </div>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0 leading-relaxed">
              {{
                isRbacEnabled
                  ? t(
                      '所有控制台接口与写操作均按 ADMIN / REVIEWER / WORKER 最小权限隔离拦截，未登录请求将被拒绝。',
                      'All console APIs and write operations enforce ADMIN / REVIEWER / WORKER least-privilege boundaries.'
                    )
                  : t(
                      '局域网内零门槛免登体验，适合课程教学与本地演示；随时可在下方一键切换为三角色 RBAC 强制保护。',
                      'Zero-friction local access for demos and classrooms. Toggle RBAC enforcement below at any time without restart.'
                    )
              }}
            </p>
          </div>
        </div>

        <!-- Current Identity Summary -->
        <div class="flex items-center gap-2 shrink-0 self-start sm:self-center">
          <div
            v-if="store.currentUser"
            class="inline-flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl bg-[var(--crowdos-surface)] border border-[var(--crowdos-border)] text-xs"
          >
            <span class="font-medium text-[var(--crowdos-text)] truncate max-w-[110px]">
              {{ store.currentUser.displayName }}
            </span>
            <NTag
              size="tiny"
              :bordered="false"
              :type="
                store.currentUser.role === 'ADMIN'
                  ? 'info'
                  : store.currentUser.role === 'REVIEWER'
                    ? 'warning'
                    : 'success'
              "
            >
              {{ store.currentUser.role }}
            </NTag>
          </div>
          <NButton
            v-else
            size="small"
            secondary
            type="primary"
            @click="emit('open-auth')"
          >
            <template #icon>
              <KeyRound class="w-3.5 h-3.5" :stroke-width="1.9" />
            </template>
            {{
              needsBootstrap
                ? t('初始化管理员', 'Setup Admin')
                : t('登录账号', 'Sign In')
            }}
          </NButton>
        </div>
      </div>

      <NAlert v-if="errorText" type="error" class="rounded-xl text-xs">
        {{ errorText }}
      </NAlert>

      <!-- Lockout-Prevention Bootstrap CTA -->
      <div
        v-if="needsBootstrap"
        class="p-3.5 rounded-2xl border border-blue-500/25 bg-blue-500/8 flex flex-col sm:flex-row sm:items-center justify-between gap-3"
      >
        <div class="flex items-start gap-2.5 text-xs text-[var(--crowdos-text)]">
          <AlertTriangle
            class="w-4 h-4 text-blue-600 dark:text-blue-400 shrink-0 mt-0.5"
            :stroke-width="2"
          />
          <div class="space-y-0.5">
            <div class="font-semibold">
              {{ t('尚未创建管理员账号（防锁定保护）', 'No Admin Account Yet (Lockout Guard)') }}
            </div>
            <div class="text-[var(--crowdos-text-muted)]">
              {{
                t(
                  '系统要求数据库中至少存在 1 个活跃 ADMIN 账号后才允许开启 RBAC，避免控制台被意外锁定。',
                  'At least one active ADMIN account must exist before enabling RBAC so you can never lock yourself out.'
                )
              }}
            </div>
          </div>
        </div>
        <NButton
          size="small"
          type="primary"
          class="shrink-0"
          @click="emit('open-auth')"
        >
          <template #icon>
            <UserPlus class="w-3.5 h-3.5" :stroke-width="1.9" />
          </template>
          {{ t('先初始化首位管理员账号', 'Initialize First Admin Account') }}
        </NButton>
      </div>

      <!-- Subtle Tip if Admin exists, RBAC off, and not logged in yet -->
      <div
        v-else-if="!isRbacEnabled && !store.currentUser"
        class="px-3.5 py-2.5 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] flex flex-col sm:flex-row sm:items-center justify-between gap-2 text-xs text-[var(--crowdos-text-muted)]"
      >
        <span>
          {{
            t(
              '提示：当前尚未登录管理员账号。开启 RBAC 后将弹出登录框，使用已有 ADMIN 账号登录即可继续管理。',
              'Tip: You are not signed in yet. Enabling RBAC will prompt you to sign in with an existing ADMIN account.'
            )
          }}
        </span>
        <NButton size="tiny" quaternary type="primary" @click="emit('open-auth')">
          {{ t('立即登录', 'Sign In Now') }}
        </NButton>
      </div>

      <!-- Runtime Controls Card -->
      <div
        class="p-4 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 space-y-4"
      >
        <!-- Live RBAC Toggle Row -->
        <div class="flex items-center justify-between gap-4">
          <div class="min-w-0 space-y-0.5">
            <div class="flex items-center gap-2">
              <Lock class="w-4 h-4 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.9" />
              <span class="text-sm font-semibold text-[var(--crowdos-text)]">
                {{ t('实时开关三角色 RBAC 认证', 'Live 3-Role RBAC Enforcement') }}
              </span>
            </div>
            <p class="text-xs text-[var(--crowdos-text-muted)] m-0">
              {{
                t(
                  '热切换立即生效并通过 SSE 广播给所有客户端，无需重启 Java 后端。',
                  'Hot-switches immediately and syncs via SSE without restarting the server.'
                )
              }}
            </p>
          </div>
          <div class="flex items-center gap-2.5 shrink-0">
            <span class="text-xs font-medium text-[var(--crowdos-text-muted)]">
              {{ isRbacEnabled ? t('已开启', 'Enabled') : t('已关闭', 'Off') }}
            </span>
            <NSwitch
              :value="isRbacEnabled"
              :loading="toggling"
              :disabled="!canModifySettings || (needsBootstrap && !isRbacEnabled)"
              @update:value="handleToggleRbac"
            />
          </div>
        </div>

        <div class="h-px bg-[var(--crowdos-border)]" />

        <!-- Optional Worker Self-Registration Invite Code -->
        <div class="space-y-2">
          <div class="flex items-center justify-between gap-2 flex-wrap">
            <label class="text-xs font-semibold text-[var(--crowdos-text)]">
              {{ t('外业工人自注册邀请码 (workerInviteCode)', 'Worker Self-Registration Invite Code') }}
            </label>
            <span class="text-[11px] text-[var(--crowdos-text-muted)]">
              {{
                t(
                  '选填：留空则允许工人直接注册；设置后工人注册必须填写匹配口令',
                  'Optional: leave blank for open worker sign-up, or set a shared invite code'
                )
              }}
            </span>
          </div>
          <div class="flex items-center gap-2">
            <NInput
              v-model:value="inviteCodeInput"
              size="small"
              clearable
              :disabled="!canModifySettings"
              :placeholder="t('例如：NWPU-2026（留空表示不限制）', 'e.g. NWPU-2026 (blank = open)')"
              @update:value="() => (inviteCodeDirty = true)"
              @keyup.enter="handleSaveInviteCode(false)"
            />
            <NButton
              size="small"
              type="primary"
              secondary
              :loading="savingInvite"
              :disabled="!canModifySettings"
              @click="handleSaveInviteCode(false)"
            >
              {{ t('保存邀请码', 'Save Code') }}
            </NButton>
            <NButton
              size="small"
              quaternary
              :loading="savingInvite"
              :disabled="!canModifySettings"
              @click="handleSaveInviteCode(true)"
            >
              {{ t('清空', 'Clear') }}
            </NButton>
          </div>
        </div>

        <div
          v-if="isRbacEnabled && !isAdminSession"
          class="text-[11px] text-amber-600 dark:text-amber-400 flex items-center gap-1.5"
        >
          <ShieldAlert class="w-3.5 h-3.5 shrink-0" :stroke-width="2" />
          <span>
            {{
              t(
                '当前登录角色非 ADMIN，仅可查看权限说明，无法修改 RBAC 配置。',
                'Read-only view: only ADMIN accounts can modify RBAC settings while protection is active.'
              )
            }}
          </span>
        </div>
      </div>

      <!-- 3-Role Permission Matrix -->
      <div class="space-y-2.5">
        <div class="flex items-center justify-between gap-2 flex-wrap">
          <div class="flex items-center gap-2">
            <Users class="w-4 h-4 text-[var(--crowdos-accent)]" :stroke-width="1.9" />
            <h3 class="text-xs font-semibold uppercase tracking-wider text-[var(--crowdos-text-muted)] m-0">
              {{ t('三角色权限矩阵（RBAC 开启后强制生效）', '3-Role Permission Matrix (Enforced When RBAC Active)') }}
            </h3>
          </div>
          <NButton
            v-if="isAdminSession"
            size="tiny"
            quaternary
            type="primary"
            @click="emit('open-users')"
          >
            <template #icon>
              <UserCog class="w-3.5 h-3.5" :stroke-width="1.9" />
            </template>
            {{ t('前往账号与角色管理', 'Manage Accounts & Roles') }}
          </NButton>
        </div>

        <!-- Role Highlight Summary Cards -->
        <div class="grid grid-cols-1 sm:grid-cols-3 gap-2.5">
          <div
            v-for="rc in roleCards"
            :key="rc.role"
            class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-1.5"
          >
            <div class="flex items-center justify-between gap-1.5">
              <NTag size="small" :type="rc.tagType" :bordered="false" class="font-semibold">
                {{ rc.role }}
              </NTag>
              <span class="text-[11px] font-medium text-[var(--crowdos-text-muted)]">
                {{ rc.title }}
              </span>
            </div>
            <p class="text-[11.5px] text-[var(--crowdos-text-muted)] m-0 leading-relaxed">
              {{ rc.summary }}
            </p>
          </div>
        </div>

        <!-- Visual Capability Table -->
        <div class="rounded-2xl border border-[var(--crowdos-border)] overflow-hidden">
          <div class="overflow-x-auto">
            <table class="w-full border-collapse text-xs">
              <thead>
                <tr class="bg-[var(--crowdos-surface-muted)] border-b border-[var(--crowdos-border)]">
                  <th class="text-left py-2.5 px-3.5 font-semibold text-[var(--crowdos-text-muted)]">
                    {{ t('功能与权限边界', 'Capability / Boundary') }}
                  </th>
                  <th class="text-center py-2.5 px-2.5 font-semibold text-blue-600 dark:text-blue-400 w-[76px]">
                    ADMIN
                  </th>
                  <th class="text-center py-2.5 px-2.5 font-semibold text-amber-600 dark:text-amber-400 w-[86px]">
                    REVIEWER
                  </th>
                  <th class="text-center py-2.5 px-2.5 font-semibold text-emerald-600 dark:text-emerald-400 w-[78px]">
                    WORKER
                  </th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="row in permissionMatrix"
                  :key="row.key"
                  class="border-b last:border-b-0 border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:bg-[var(--crowdos-surface-muted)]/50 transition-colors"
                >
                  <td class="py-2.5 px-3.5">
                    <div class="font-medium text-[var(--crowdos-text)]">{{ row.capability }}</div>
                    <div class="text-[11px] text-[var(--crowdos-text-muted)] mt-0.5">
                      {{ row.detail }}
                    </div>
                  </td>
                  <td class="py-2.5 px-2.5 text-center">
                    <span
                      class="inline-flex items-center justify-center w-6 h-6 rounded-full"
                      :class="
                        row.admin
                          ? 'bg-emerald-500/12 text-emerald-600 dark:text-emerald-400'
                          : 'text-[var(--crowdos-text-muted)] opacity-45'
                      "
                    >
                      <Check v-if="row.admin" class="w-3.5 h-3.5" :stroke-width="2.4" />
                      <Minus v-else class="w-3.5 h-3.5" :stroke-width="2" />
                    </span>
                  </td>
                  <td class="py-2.5 px-2.5 text-center">
                    <span
                      class="inline-flex items-center justify-center w-6 h-6 rounded-full"
                      :class="
                        row.reviewer
                          ? 'bg-emerald-500/12 text-emerald-600 dark:text-emerald-400'
                          : 'text-[var(--crowdos-text-muted)] opacity-45'
                      "
                    >
                      <Check v-if="row.reviewer" class="w-3.5 h-3.5" :stroke-width="2.4" />
                      <Minus v-else class="w-3.5 h-3.5" :stroke-width="2" />
                    </span>
                  </td>
                  <td class="py-2.5 px-2.5 text-center">
                    <span
                      class="inline-flex items-center justify-center w-6 h-6 rounded-full"
                      :class="
                        row.worker
                          ? 'bg-emerald-500/12 text-emerald-600 dark:text-emerald-400'
                          : 'text-[var(--crowdos-text-muted)] opacity-45'
                      "
                    >
                      <Check v-if="row.worker" class="w-3.5 h-3.5" :stroke-width="2.4" />
                      <Minus v-else class="w-3.5 h-3.5" :stroke-width="2" />
                    </span>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </div>
  </NModal>
</template>
