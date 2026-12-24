<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { NAlert, NButton, NInput, NModal, NTabPane, NTabs, NTag, useMessage } from 'naive-ui'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'

const props = defineProps<{
  show: boolean
  closable?: boolean
  defaultTab?: 'login' | 'register' | 'passcode'
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'authenticated'): void
}>()

const store = useAppStore()
const message = useMessage()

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
  if (!bootstrapForm.username.trim() || bootstrapForm.password.length < 6) {
    errorText.value = '管理员账号至少 2 位，密码至少 6 位'
    return
  }
  if (bootstrapForm.password !== bootstrapForm.confirmPassword) {
    errorText.value = '两次输入的密码不一致'
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const res = await crowdosApi.bootstrapAdmin({
      username: bootstrapForm.username.trim(),
      displayName: bootstrapForm.displayName.trim() || '系统管理员',
      password: bootstrapForm.password
    })
    await store.applyJwtLogin(res.token)
    message.success(`管理员 ${res.user.displayName} 初始化成功并已登录`)
    emit('authenticated')
    emit('update:show', false)
  } catch (err) {
    errorText.value = err instanceof Error ? err.message : '初始化失败'
  } finally {
    submitting.value = false
  }
}

async function handleLogin(): Promise<void> {
  if (!loginForm.username.trim() || !loginForm.password) {
    errorText.value = '请输入账号和密码'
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
    message.success(`欢迎回来，${res.user.displayName}（${res.user.role}）`)
    emit('authenticated')
    emit('update:show', false)
  } catch (err) {
    errorText.value = err instanceof Error ? err.message : '登录失败，请检查账号密码'
  } finally {
    submitting.value = false
  }
}

async function handleRegisterWorker(): Promise<void> {
  if (!registerForm.username.trim() || registerForm.password.length < 6) {
    errorText.value = '请填写手机号/工号及至少 6 位密码'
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
    message.success(`外业账号注册成功！已绑定持久档案 ${res.user.boundParticipantId ?? ''}`)
    emit('authenticated')
    emit('update:show', false)
  } catch (err) {
    errorText.value = err instanceof Error ? err.message : '注册失败'
  } finally {
    submitting.value = false
  }
}

async function handlePasscodeUnlock(): Promise<void> {
  if (!passcodeInput.value.trim()) {
    errorText.value = '请输入外场口令'
    return
  }
  submitting.value = true
  errorText.value = ''
  try {
    const ok = await store.unlockWithPasscode(passcodeInput.value.trim())
    if (!ok) {
      errorText.value = '外场口令不正确'
    } else {
      passcodeInput.value = ''
      message.success('外场口令验证通过')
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
    :title="needsBootstrap ? '🚀 首次启动 · 初始化系统管理员' : '🔐 CrowdOS 账号登录与身份认证'"
    class="max-w-md w-[94vw] rounded-2xl"
    :closable="closable ?? !store.authStatus.enabled"
    :mask-closable="closable ?? !store.authStatus.enabled"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-3">
      <NAlert v-if="errorText" type="error" class="rounded-xl text-xs">
        {{ errorText }}
      </NAlert>

      <!-- First-boot admin bootstrap -->
      <div v-if="needsBootstrap" class="space-y-2.5">
        <NAlert type="info" class="rounded-xl text-xs">
          当前数据库尚未创建管理员账号。请设置首位 <strong>ADMIN</strong> 管理员账号（密码采用 PBKDF2 加盐哈希安全入库）。
        </NAlert>
        <NInput v-model:value="bootstrapForm.username" placeholder="管理员账号（如 admin）" />
        <NInput v-model:value="bootstrapForm.displayName" placeholder="显示名称（如 系统管理员）" />
        <NInput v-model:value="bootstrapForm.password" type="password" show-password-on="click" placeholder="设置登录密码（至少 6 位）" />
        <NInput
          v-model:value="bootstrapForm.confirmPassword"
          type="password"
          show-password-on="click"
          placeholder="再次确认密码"
          @keyup.enter="handleBootstrap"
        />
        <NButton type="primary" block :loading="submitting" @click="handleBootstrap">
          初始化管理员并进入工作台
        </NButton>
      </div>

      <!-- Standard login / worker register / legacy passcode -->
      <NTabs v-else v-model:value="activeTab" type="segment" size="small">
        <NTabPane name="login" tab="账号登录">
          <div class="space-y-2.5 pt-2">
            <div class="flex items-center gap-1.5 text-[11px] text-slate-500">
              <span>支持三角色：</span>
              <NTag size="tiny" type="info" :bordered="false">ADMIN</NTag>
              <NTag size="tiny" type="warning" :bordered="false">REVIEWER</NTag>
              <NTag size="tiny" type="success" :bordered="false">WORKER</NTag>
            </div>
            <NInput v-model:value="loginForm.username" placeholder="手机号 / 工号 / 管理员账号" />
            <NInput
              v-model:value="loginForm.password"
              type="password"
              show-password-on="click"
              placeholder="登录密码"
              @keyup.enter="handleLogin"
            />
            <NButton type="primary" block :loading="submitting" @click="handleLogin">
              立即登录
            </NButton>
          </div>
        </NTabPane>

        <NTabPane name="register" tab="工人注册">
          <div class="space-y-2.5 pt-2">
            <p class="text-[11px] text-slate-500 m-0">
              绑定唯一手机号或工号后，换手机/清缓存重新登录可 100% 找回历史任务、信誉分与累计奖励。
            </p>
            <NInput v-model:value="registerForm.username" placeholder="手机号 / 学号 / 工号（登录账号）" />
            <NInput v-model:value="registerForm.displayName" placeholder="显示昵称（如 张三）" />
            <NInput
              v-model:value="registerForm.password"
              type="password"
              show-password-on="click"
              placeholder="设置密码（至少 6 位）"
            />
            <NInput
              v-model:value="registerForm.inviteCode"
              placeholder="邀请码（若管理员未设置可留空）"
              @keyup.enter="handleRegisterWorker"
            />
            <NButton type="success" block :loading="submitting" @click="handleRegisterWorker">
              注册外业工人账号并绑定档案
            </NButton>
          </div>
        </NTabPane>

        <NTabPane name="passcode" tab="外场口令">
          <div class="space-y-2.5 pt-2">
            <NInput
              v-model:value="passcodeInput"
              type="password"
              show-password-on="click"
              placeholder="输入旧版外场访问口令 (X-CrowdOS-Passcode)"
              @keyup.enter="handlePasscodeUnlock"
            />
            <NButton type="info" block :loading="submitting" @click="handlePasscodeUnlock">
              口令解锁
            </NButton>
          </div>
        </NTabPane>
      </NTabs>
    </div>
  </NModal>
</template>
