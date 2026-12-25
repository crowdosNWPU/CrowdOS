<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NButton,
  NEmpty,
  NInput,
  NModal,
  NSelect,
  NSpace,
  NSwitch,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { RefreshCw, ShieldAlert, UserPlus } from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { UserAccountView } from '@/types/crowdos'
import { useI18n } from '@/utils/i18n'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'open-security'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const users = ref<UserAccountView[]>([])
const loading = ref(false)
const creating = ref(false)

const form = reactive({
  username: '',
  displayName: '',
  password: '',
  role: 'MEMBER'
})

const roleOptions = computed<SelectOption[]>(() => [
  { label: t('双边注册成员 (MEMBER)', 'Bilateral Member (MEMBER)'), value: 'MEMBER' },
  { label: t('质检审核员 (REVIEWER)', 'QC Reviewer (REVIEWER)'), value: 'REVIEWER' },
  { label: t('外业采集员 (WORKER)', 'Field Worker (WORKER)'), value: 'WORKER' },
  { label: t('系统管理员 (ADMIN)', 'Administrator (ADMIN)'), value: 'ADMIN' }
])

const roleTagType: Record<string, 'info' | 'warning' | 'primary' | 'success'> = {
  ADMIN: 'info',
  REVIEWER: 'warning',
  MEMBER: 'primary',
  WORKER: 'success'
}

async function loadUsers(): Promise<void> {
  loading.value = true
  try {
    users.value = await crowdosApi.listUsers()
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('加载账号列表失败', 'Failed to load accounts')
    )
  } finally {
    loading.value = false
  }
}

watch(
  () => props.show,
  (open) => {
    if (open) void loadUsers()
  }
)

async function handleCreate(): Promise<void> {
  if (!form.username.trim() || form.password.length < 6) {
    message.warning(
      t('账号不能为空且密码至少 6 位', 'Username is required and password must be at least 6 chars')
    )
    return
  }
  creating.value = true
  try {
    await crowdosApi.createUser({
      username: form.username.trim(),
      displayName: form.displayName.trim() || form.username.trim(),
      password: form.password,
      role: form.role
    })
    form.username = ''
    form.displayName = ''
    form.password = ''
    message.success(t('新账号已创建', 'New account created'))
    await Promise.all([loadUsers(), store.checkAuth()])
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('创建账号失败', 'Failed to create account')
    )
  } finally {
    creating.value = false
  }
}

async function handleToggleEnabled(user: UserAccountView, enabled: boolean): Promise<void> {
  try {
    await crowdosApi.updateUser(user.userId, { enabled })
    user.enabled = enabled
    message.success(
      t(
        `账号 ${user.username} 已${enabled ? '启用' : '停用'}`,
        `Account ${user.username} ${enabled ? 'enabled' : 'disabled'}`
      )
    )
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('更新状态失败', 'Failed to update status')
    )
  }
}

async function handleChangeRole(user: UserAccountView, nextRole: string): Promise<void> {
  if (!nextRole || nextRole === user.role) return
  try {
    const updated = await crowdosApi.updateUser(user.userId, { role: nextRole })
    user.role = updated.role
    message.success(
      t(
        `账号 ${user.username} 角色已更新为 ${updated.role}`,
        `Account ${user.username} role updated to ${updated.role}`
      )
    )
    await store.checkAuth()
  } catch (err) {
    message.error(
      err instanceof Error ? err.message : t('更新角色失败', 'Failed to update role')
    )
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    :title="
      t(
        '账号与四角色权限管理（ADMIN / REVIEWER / MEMBER / WORKER）',
        'Accounts & 4-Role Management (ADMIN / REVIEWER / MEMBER / WORKER)'
      )
    "
    class="max-w-2xl w-[94vw] rounded-2xl"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-4">
      <!-- Subtle Open-Mode Reminder -->
      <div
        v-if="!store.authStatus.enabled"
        class="p-3 rounded-xl border border-amber-500/25 bg-amber-500/8 flex items-center justify-between gap-3 text-xs"
      >
        <div class="flex items-start gap-2 min-w-0 text-[var(--crowdos-text-muted)]">
          <ShieldAlert
            class="w-4 h-4 text-amber-600 dark:text-amber-400 shrink-0 mt-0.5"
            :stroke-width="2"
          />
          <span>
            {{
              t(
                '当前为开放演示模式：此处创建的账号已持久化保存，前往「安全与权限模式」开启 RBAC 后立即按角色拦截。',
                'Open Demo Mode: accounts created here are persisted and take effect immediately once RBAC is enabled.'
              )
            }}
          </span>
        </div>
        <NButton
          size="tiny"
          type="warning"
          secondary
          class="shrink-0"
          @click="emit('open-security')"
        >
          {{ t('去开启 RBAC', 'RBAC Settings') }}
        </NButton>
      </div>

      <!-- Create Account Form -->
      <div
        class="p-4 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2.5"
      >
        <div class="flex items-center justify-between gap-2">
          <div class="text-xs font-semibold text-[var(--crowdos-text)]">
            {{ t('新建成员账号', 'Create Member Account') }}
          </div>
          <NButton size="tiny" quaternary :loading="loading" @click="loadUsers">
            <template #icon>
              <RefreshCw class="w-3.5 h-3.5" :stroke-width="1.9" />
            </template>
            {{ t('刷新', 'Refresh') }}
          </NButton>
        </div>
        <div class="grid grid-cols-1 sm:grid-cols-4 gap-2">
          <NInput
            v-model:value="form.username"
            size="small"
            :placeholder="t('登录账号/工号 *', 'Username / ID *')"
          />
          <NInput
            v-model:value="form.displayName"
            size="small"
            :placeholder="t('显示姓名', 'Display name')"
          />
          <NInput
            v-model:value="form.password"
            size="small"
            type="password"
            show-password-on="click"
            :placeholder="t('初始密码(>=6位) *', 'Password (>=6) *')"
            @keyup.enter="handleCreate"
          />
          <NSelect v-model:value="form.role" :options="roleOptions" size="small" />
        </div>
        <NSpace justify="end">
          <NButton size="small" type="primary" :loading="creating" @click="handleCreate">
            <template #icon>
              <UserPlus class="w-3.5 h-3.5" :stroke-width="2" />
            </template>
            {{ t('创建账号', 'Create Account') }}
          </NButton>
        </NSpace>
      </div>

      <NEmpty
        v-if="!loading && users.length === 0"
        :description="
          t(
            '当前尚未创建账号（可在上方直接创建首位管理员或成员账号）',
            'No accounts yet (create your first admin or member account above)'
          )
        "
      />

      <div v-else class="space-y-2 max-h-[340px] overflow-auto">
        <div
          v-for="u in users"
          :key="u.userId"
          class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] flex items-center justify-between gap-2 text-xs"
        >
          <div class="min-w-0">
            <div class="flex items-center gap-1.5 flex-wrap">
              <strong class="text-[var(--crowdos-text)]">{{ u.displayName }}</strong>
              <span class="crowdos-mono text-[var(--crowdos-text-muted)]">@{{ u.username }}</span>
              <NTag size="tiny" :type="roleTagType[u.role] || 'default'" :bordered="false">
                {{ u.role }}
              </NTag>
              <NTag v-if="u.boundParticipantId" size="tiny" :bordered="false">
                {{ t('档案', 'Profile') }} {{ u.boundParticipantId }}
              </NTag>
            </div>
          </div>
          <div class="flex items-center gap-2.5 shrink-0">
            <NSelect
              :value="u.role"
              :options="roleOptions"
              size="tiny"
              class="w-[158px]"
              :consistent-menu-width="false"
              @update:value="(r) => handleChangeRole(u, String(r))"
            />
            <label class="inline-flex items-center gap-1.5 shrink-0">
              <span class="text-[11px] text-[var(--crowdos-text-muted)]">
                {{ u.enabled ? t('启用', 'Active') : t('已禁用', 'Disabled') }}
              </span>
              <NSwitch
                :value="u.enabled"
                size="small"
                @update:value="(v) => handleToggleEnabled(u, v)"
              />
            </label>
          </div>
        </div>
      </div>
    </div>
  </NModal>
</template>
