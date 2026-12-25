<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { NAlert, NButton, NInput, NModal, NTabPane, NTabs, NTag, useMessage } from 'naive-ui'
import { ShieldAlert } from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import { useI18n } from '@/utils/i18n'

const props = withDefaults(
  defineProps<{
    show: boolean
    closable?: boolean
    defaultTab?: 'login' | 'register' | 'passcode'
  }>(),
  {
    closable: undefined,
    defaultTab: 'login'
  }
)

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'authenticated'): void
}>()

const store = useAppStore()
const message = useMessage()
const { t } = useI18n()

const activeTab = ref<'login' | 'register' | 'passcode'>(props.defaultTab ?? 'login')
const submitting = ref(false)
const errorText = ref('')

const bootstrapForm = reactive({
  username: 'admin',
  displayName: '系统管理员',
  password: '',
  confirmPassword: ''
})

const loginForm = reactive({
  username: '',
  password: ''
})

const registerForm = reactive({
  username: '',
  displayName: '',
  password: '',
  inviteCode: ''
})

const passcodeInput = ref('')

const needsBootstrap = computed(() => Boolean(store.authStatus.needsBootstrap))

const isModalClosable = computed(() => {
  if (props.closable !== undefined) return props.closable
  return !store.authStatus.enabled || store.authStatus.authenticated
})

watch(
  () => props.show,
  (open) => {
    if (open) {
      errorText.value = ''
      if (props.defaultTab) activeTab.value = props.defaultTab
    }
  }
)

async function handleBootstrap(): Promise<void> {
  if (bootstrapForm.username.trim().length < 2 || bootstrapForm.password.length < 6) {
    errorText.value = t(
      '管理员账号至少 2 位，密码至少 6 位',
      'Admin username must be at least 2 chars and password at least 6 chars'
    )
    return
  }
  if (bootstrapForm.password !== bootstrapForm.confirmPassword) {
    errorText.value = t('两次输入的密码不一致', 'Passwords do not match')
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const res = await crowdosApi.bootstrapAdmin({
      username: bootstrapForm.username.trim(),
      displayName: bootstrapForm.displayName.trim() || t('系统管理员', 'System Admin'),
      password: bootstrapForm.password
    })
    await store.applyJwtLogin(res.token)
    message.success(
      t(
        `管理员 ${res.user.displayName} 初始化成功并已登录`,
        `Admin ${res.user.displayName} initialized and signed in`
      )
    )
    emit('authenticated')
    emit('update:show', false)
  } catch (err) {
    errorText.value = err instanceof Error ? err.message : t('初始化失败', 'Bootstrap failed')
  } finally {
    submitting.value = false
  }
}

async function handleLogin(): Promise<void> {
  if (!loginForm.username.trim() || !loginForm.password) {
    errorText.value = t('请输入账号和密码', 'Please enter username and password')
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const res = await crowdosApi.loginAccount({
      username: loginForm.username.trim(),
      password: loginForm.password
    })
    await store.applyJwtLogin(res.token)
    message.success(
      t(
        `欢迎回来，${res.user.displayName}（${res.user.role}）`,
        `Welcome back, ${res.user.displayName} (${res.user.role})`
      )
    )
    emit('authenticated')
    emit('update:show', false)
  } catch (err) {
    errorText.value =
      err instanceof Error
        ? err.message
        : t('登录失败，请检查账号密码', 'Sign-in failed; check username and password')
  } finally {
    submitting.value = false
  }
}

async function handleRegisterWorker(): Promise<void> {
  if (!registerForm.username.trim() || registerForm.password.length < 6) {
    errorText.value = t(
      '请填写手机号/工号及至少 6 位密码',
      'Enter a phone/ID and a password of at least 6 characters'
    )
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const res = await crowdosApi.registerWorkerAccount({
      username: registerForm.username.trim(),
      displayName: registerForm.displayName.trim() || registerForm.username.trim(),
      password: registerForm.password,
      inviteCode: registerForm.inviteCode.trim() || undefined
    })
    await store.applyJwtLogin(res.token)
    message.success(
      t(
        `外业账号注册成功！已绑定持久档案 ${res.user.boundParticipantId ?? ''}`,
        `Worker account created! Bound profile ${res.user.boundParticipantId ?? ''}`
      )
    )
    emit('authenticated')
    emit('update:show', false)
  } catch (err) {
    errorText.value = err instanceof Error ? err.message : t('注册失败', 'Registration failed')
  } finally {
    submitting.value = false
  }
}

async function handlePasscodeUnlock(): Promise<void> {
  if (!passcodeInput.value.trim()) {
    errorText.value = t('请输入外场口令', 'Please enter the field passcode')
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const ok = await store.unlockWithPasscode(passcodeInput.value.trim())
    if (!ok) {
      errorText.value = t('外场口令不正确', 'Invalid field passcode')
    } else {
      passcodeInput.value = ''
      message.success(t('外场口令验证通过', 'Field passcode verified'))
      emit('authenticated')
      emit('update:show', false)
    }
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    :title="
      needsBootstrap
        ? t('首次启动 · 初始化系统管理员', 'First Setup · Initialize System Admin')
        : t('CrowdOS 账号登录与身份认证', 'CrowdOS Sign In & Authentication')
    "
    class="max-w-md w-[94vw] rounded-2xl"
    :closable="isModalClosable"
    :mask-closable="isModalClosable"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-3">
      <!-- Helpful Open-Mode Notice -->
      <div
        v-if="!store.authStatus.enabled"
        class="p-3 rounded-xl border border-amber-500/25 bg-amber-500/8 flex items-start gap-2.5 text-xs text-[var(--crowdos-text)]"
      >
        <ShieldAlert
          class="w-4 h-4 text-amber-600 dark:text-amber-400 shrink-0 mt-0.5"
          :stroke-width="2"
        />
        <div class="leading-relaxed">
          <span class="font-semibold">{{ t('当前为开放演示模式：', 'Currently in Open Demo Mode: ') }}</span>
          <span class="text-[var(--crowdos-text-muted)]">
            {{
              t(
                '以 ADMIN 管理员登录后，可直接点击顶部栏「安全与权限模式」实时开启三角色 RBAC 拦截，无需重启服务端。',
                'After signing in as ADMIN, open "Security & RBAC Mode" in the topbar to enforce 3-role RBAC live without restarting.'
              )
            }}
          </span>
        </div>
      </div>

      <NAlert v-if="errorText" type="error" class="rounded-xl text-xs">
        {{ errorText }}
      </NAlert>

      <!-- First-boot admin bootstrap -->
      <div v-if="needsBootstrap" class="space-y-2.5">
        <NAlert type="info" class="rounded-xl text-xs">
          {{
            t(
              '当前数据库尚未创建管理员账号。请设置首位 ADMIN 管理员账号（密码采用 PBKDF2 加盐哈希安全入库）。',
              'No admin account exists yet. Create the first ADMIN account (password stored with salted PBKDF2 hash).'
            )
          }}
        </NAlert>
        <NInput
          v-model:value="bootstrapForm.username"
          :placeholder="t('管理员账号（如 admin）', 'Admin username (e.g. admin)')"
        />
        <NInput
          v-model:value="bootstrapForm.displayName"
          :placeholder="t('显示名称（如 系统管理员）', 'Display name (e.g. System Admin)')"
        />
        <NInput
          v-model:value="bootstrapForm.password"
          type="password"
          show-password-on="click"
          :placeholder="t('设置登录密码（至少 6 位）', 'Set password (at least 6 chars)')"
        />
        <NInput
          v-model:value="bootstrapForm.confirmPassword"
          type="password"
          show-password-on="click"
          :placeholder="t('再次确认密码', 'Confirm password')"
          @keyup.enter="handleBootstrap"
        />
        <NButton type="primary" block :loading="submitting" @click="handleBootstrap">
          {{ t('初始化管理员并进入工作台', 'Initialize Admin & Enter Console') }}
        </NButton>
      </div>

      <!-- Standard login / worker register / legacy passcode -->
      <NTabs v-else v-model:value="activeTab" type="segment" size="small">
        <NTabPane name="login" :tab="t('账号登录', 'Sign In')">
          <div class="space-y-2.5 pt-2">
            <div class="flex items-center gap-1.5 text-[11px] text-[var(--crowdos-text-muted)]">
              <span>{{ t('支持三角色：', 'Supported roles:') }}</span>
              <NTag size="tiny" type="info" :bordered="false">ADMIN</NTag>
              <NTag size="tiny" type="warning" :bordered="false">REVIEWER</NTag>
              <NTag size="tiny" type="success" :bordered="false">WORKER</NTag>
            </div>
            <NInput
              v-model:value="loginForm.username"
              :placeholder="t('手机号 / 工号 / 管理员账号', 'Phone / Worker ID / Admin username')"
            />
            <NInput
              v-model:value="loginForm.password"
              type="password"
              show-password-on="click"
              :placeholder="t('登录密码', 'Password')"
              @keyup.enter="handleLogin"
            />
            <NButton type="primary" block :loading="submitting" @click="handleLogin">
              {{ t('立即登录', 'Sign In') }}
            </NButton>
          </div>
        </NTabPane>

        <NTabPane name="register" :tab="t('工人注册', 'Worker Sign Up')">
          <div class="space-y-2.5 pt-2">
            <p class="text-[11px] text-[var(--crowdos-text-muted)] m-0 leading-relaxed">
              {{
                t(
                  '绑定唯一手机号或工号后，换手机/清缓存重新登录可 100% 找回历史任务、信誉分与累计奖励。',
                  'Bind your phone or worker ID to preserve task history, reputation, and rewards across devices.'
                )
              }}
            </p>
            <NInput
              v-model:value="registerForm.username"
              :placeholder="t('手机号 / 学号 / 工号（登录账号）', 'Phone / Student ID / Worker ID')"
            />
            <NInput
              v-model:value="registerForm.displayName"
              :placeholder="t('显示昵称（如 张三）', 'Display name (e.g. Alex)')"
            />
            <NInput
              v-model:value="registerForm.password"
              type="password"
              show-password-on="click"
              :placeholder="t('设置密码（至少 6 位）', 'Password (at least 6 chars)')"
            />
            <NInput
              v-model:value="registerForm.inviteCode"
              :placeholder="t('邀请码（若管理员未设置可留空）', 'Invite code (optional)')"
              @keyup.enter="handleRegisterWorker"
            />
            <NButton type="success" block :loading="submitting" @click="handleRegisterWorker">
              {{ t('注册外业工人账号并绑定档案', 'Register Worker & Bind Profile') }}
            </NButton>
          </div>
        </NTabPane>

        <NTabPane name="passcode" :tab="t('外场口令', 'Passcode')">
          <div class="space-y-2.5 pt-2">
            <NInput
              v-model:value="passcodeInput"
              type="password"
              show-password-on="click"
              :placeholder="t('输入旧版外场访问口令 (X-CrowdOS-Passcode)', 'Enter legacy field passcode (X-CrowdOS-Passcode)')"
              @keyup.enter="handlePasscodeUnlock"
            />
            <NButton type="info" block :loading="submitting" @click="handlePasscodeUnlock">
              {{ t('口令解锁', 'Unlock with Passcode') }}
            </NButton>
          </div>
        </NTabPane>
      </NTabs>
    </div>
  </NModal>
</template>
