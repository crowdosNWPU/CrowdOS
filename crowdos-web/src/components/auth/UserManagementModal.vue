<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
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
import { crowdosApi } from '@/api/client'
import type { UserAccountView } from '@/types/crowdos'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const message = useMessage()
const users = ref<UserAccountView[]>([])
const loading = ref(false)
const creating = ref(false)

const form = reactive({
  username: '',
  displayName: '',
  password: '',
  role: 'REVIEWER'
})

const roleOptions: SelectOption[] = [
  { label: '质检审核员 (REVIEWER)', value: 'REVIEWER' },
  { label: '外业采集员 (WORKER)', value: 'WORKER' },
  { label: '系统管理员 (ADMIN)', value: 'ADMIN' }
]

const roleTagType: Record<string, 'info' | 'warning' | 'success'> = {
  ADMIN: 'info',
  REVIEWER: 'warning',
  WORKER: 'success'
}

async function loadUsers(): Promise<void> {
  loading.value = true
  try {
    users.value = await crowdosApi.listUsers()
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载账号列表失败')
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
    message.warning('账号不能为空且密码至少 6 位')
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
    message.success('新账号已创建')
    await loadUsers()
  } catch (err) {
    message.error(err instanceof Error ? err.message : '创建账号失败')
  } finally {
    creating.value = false
  }
}

async function handleToggleEnabled(user: UserAccountView, enabled: boolean): Promise<void> {
  try {
    await crowdosApi.updateUser(user.userId, { enabled })
    user.enabled = enabled
    message.success(`账号 ${user.username} 已${enabled ? '启用' : '停用'}`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '更新状态失败')
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="账号与三角色权限管理（ADMIN / REVIEWER / WORKER）"
    class="max-w-2xl w-[94vw] rounded-2xl"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-4">
      <div class="p-4 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2.5">
        <div class="text-xs font-semibold">新建成员账号</div>
        <div class="grid grid-cols-1 sm:grid-cols-4 gap-2">
          <NInput v-model:value="form.username" size="small" placeholder="登录账号/工号 *" />
          <NInput v-model:value="form.displayName" size="small" placeholder="显示姓名" />
          <NInput v-model:value="form.password" size="small" type="password" placeholder="初始密码(>=6位) *" />
          <NSelect v-model:value="form.role" :options="roleOptions" size="small" />
        </div>
        <NSpace justify="end">
          <NButton size="small" type="primary" :loading="creating" @click="handleCreate">
            + 创建账号
          </NButton>
        </NSpace>
      </div>

      <NEmpty v-if="!loading && users.length === 0" description="当前未初始化账号（本地免登演示模式）" />

      <div v-else class="space-y-2 max-h-[320px] overflow-auto">
        <div
          v-for="u in users"
          :key="u.userId"
          class="p-3 rounded-xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] flex items-center justify-between gap-2 text-xs"
        >
          <div class="min-w-0">
            <div class="flex items-center gap-1.5 flex-wrap">
              <strong>{{ u.displayName }}</strong>
              <span class="crowdos-mono text-slate-500">@{{ u.username }}</span>
              <NTag size="tiny" :type="roleTagType[u.role] || 'default'" :bordered="false">
                {{ u.role }}
              </NTag>
              <NTag v-if="u.boundParticipantId" size="tiny" :bordered="false">
                档案 {{ u.boundParticipantId }}
              </NTag>
            </div>
          </div>
          <label class="inline-flex items-center gap-1.5 shrink-0">
            <span class="text-[11px] text-slate-500">{{ u.enabled ? '启用' : '已禁用' }}</span>
            <NSwitch
              :value="u.enabled"
              size="small"
              @update:value="(v) => handleToggleEnabled(u, v)"
            />
          </label>
        </div>
      </div>
    </div>
  </NModal>
</template>
