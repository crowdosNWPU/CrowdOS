<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NCheckbox,
  NCheckboxGroup,
  NEmpty,
  NInput,
  NModal,
  NPopconfirm,
  NScrollbar,
  NSelect,
  NSpace,
  NSwitch,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { Lock, Plus, RefreshCw } from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import type { WebhookDeliveryRecord, WebhookView } from '@/types/crowdos'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', val: boolean): void
}>()

const message = useMessage()
const loading = ref(false)
const saving = ref(false)
const testingId = ref<string | null>(null)
const webhooks = ref<WebhookView[]>([])
const deliveries = ref<WebhookDeliveryRecord[]>([])
const activeTab = ref<'list' | 'deliveries'>('list')

const CHANNEL_OPTIONS: SelectOption[] = [
  { label: '通用 JSON Webhook (支持 HMAC-SHA256 签名)', value: 'GENERIC' },
  { label: '飞书机器人 (Feishu / Lark)', value: 'FEISHU' },
  { label: '钉钉机器人 (DingTalk)', value: 'DINGTALK' },
  { label: '企业微信机器人 (WeCom)', value: 'WECOM' }
]

const EVENT_OPTIONS = [
  { value: 'TASK_DISPATCHED', label: '任务派单' },
  { value: 'SUBMISSION_RECEIVED', label: '收到新提交' },
  { value: 'REVIEW_APPROVED', label: '审核通过' },
  { value: 'REVIEW_REJECTED', label: '审核驳回' },
  { value: 'TASK_SETTLED', label: '任务结单发奖' },
  { value: 'AI_REVIEW_FLAGGED', label: 'AI 预审预警' }
]

const form = reactive({
  name: '',
  url: '',
  channelType: 'GENERIC',
  secret: '',
  events: [
    'TASK_DISPATCHED',
    'SUBMISSION_RECEIVED',
    'REVIEW_APPROVED',
    'REVIEW_REJECTED',
    'TASK_SETTLED',
    'AI_REVIEW_FLAGGED'
  ] as string[]
})

watch(
  () => props.show,
  (open) => {
    if (open) {
      void refreshAll()
    }
  }
)

async function refreshAll(): Promise<void> {
  loading.value = true
  try {
    const [hooks, logs] = await Promise.all([
      crowdosApi.listWebhooks(),
      crowdosApi.listWebhookDeliveries(undefined, 30)
    ])
    webhooks.value = hooks
    deliveries.value = logs
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载 Webhook 列表失败')
  } finally {
    loading.value = false
  }
}

async function handleCreate(): Promise<void> {
  if (!form.url.trim()) {
    message.warning('请输入 Webhook 接收地址（http:// 或 https://）')
    return
  }
  saving.value = true
  try {
    await crowdosApi.createWebhook({
      name: form.name.trim() || `${form.channelType} 通知`,
      url: form.url.trim(),
      channelType: form.channelType,
      secret: form.secret.trim() || undefined,
      events: form.events.length > 0 ? form.events : EVENT_OPTIONS.map((e) => e.value),
      enabled: true
    })
    form.name = ''
    form.url = ''
    form.secret = ''
    await refreshAll()
    message.success('Webhook 订阅已创建')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '创建 Webhook 失败')
  } finally {
    saving.value = false
  }
}

async function handleToggle(hook: WebhookView, nextEnabled: boolean): Promise<void> {
  try {
    await crowdosApi.updateWebhook(hook.id, { enabled: nextEnabled })
    await refreshAll()
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换状态失败')
  }
}

async function handleTest(hook: WebhookView): Promise<void> {
  testingId.value = hook.id
  try {
    const res = await crowdosApi.testWebhook(hook.id)
    await refreshAll()
    if (res.success) {
      message.success(`推送成功：HTTP ${res.httpStatus} (${res.latencyMs} ms)`)
    } else {
      message.error(`推送失败：${res.errorMessage || `HTTP ${res.httpStatus}`}`)
    }
  } catch (err) {
    message.error(err instanceof Error ? err.message : '测试推送失败')
  } finally {
    testingId.value = null
  }
}

async function handleDelete(hook: WebhookView): Promise<void> {
  try {
    await crowdosApi.deleteWebhook(hook.id)
    await refreshAll()
    message.info(`已删除 Webhook「${hook.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除失败')
  }
}

function formatTime(ts?: number | null): string {
  if (!ts) return '—'
  const d = new Date(ts)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`
}
</script>

<template>
  <NModal
    :show="show"
    preset="card"
    title="Webhook 事件推送与机器人集成"
    class="max-w-3xl w-[94vw] rounded-2xl"
    :bordered="false"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-3.5">
      <NAlert type="info" :bordered="false" class="rounded-xl text-xs">
        所有派单、提交、审核通过/驳回、AI 预警和结单发奖事件均会异步非阻塞推送到配置的飞书 / 钉钉 / 企业微信或自定义系统，绝不拖慢业务操作。
      </NAlert>

      <!-- Create Form -->
      <div class="p-3.5 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-2.5">
        <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
          <Plus class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="2" />
          新增 Webhook 订阅
        </div>
        <div class="grid grid-cols-1 sm:grid-cols-3 gap-2">
          <NInput v-model:value="form.name" size="small" placeholder="名称（如：外业质检群机器人）" />
          <NSelect v-model:value="form.channelType" size="small" :options="CHANNEL_OPTIONS" />
          <NInput
            v-model:value="form.secret"
            size="small"
            type="password"
            show-password-on="click"
            placeholder="可选签名密钥 Secret"
          />
        </div>
        <div class="flex gap-2">
          <NInput
            v-model:value="form.url"
            size="small"
            placeholder="Webhook URL（如 https://open.feishu.cn/open-apis/bot/v2/hook/...）"
          />
          <NButton size="small" type="primary" :loading="saving" @click="handleCreate">添加</NButton>
        </div>
        <div class="flex flex-wrap items-center gap-2">
          <span class="text-[11px] text-[var(--crowdos-text-muted)]">订阅事件：</span>
          <NCheckboxGroup v-model:value="form.events">
            <NSpace size="small">
              <NCheckbox
                v-for="ev in EVENT_OPTIONS"
                :key="ev.value"
                :value="ev.value"
                :label="ev.label"
                size="small"
              />
            </NSpace>
          </NCheckboxGroup>
        </div>
      </div>

      <!-- Sub-tabs -->
      <div class="flex items-center justify-between">
        <div class="flex items-center gap-1.5">
          <NButton
            size="tiny"
            :type="activeTab === 'list' ? 'primary' : 'default'"
            :secondary="activeTab !== 'list'"
            @click="activeTab = 'list'"
          >
            已配置订阅 ({{ webhooks.length }})
          </NButton>
          <NButton
            size="tiny"
            :type="activeTab === 'deliveries' ? 'primary' : 'default'"
            :secondary="activeTab !== 'deliveries'"
            @click="activeTab = 'deliveries'"
          >
            最近投递记录 ({{ deliveries.length }})
          </NButton>
        </div>
        <NButton size="tiny" quaternary :loading="loading" @click="refreshAll">
          <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
          刷新
        </NButton>
      </div>

      <NScrollbar style="max-height: 290px">
        <!-- Webhook List -->
        <div v-if="activeTab === 'list'" class="space-y-2 pr-1">
          <NEmpty v-if="webhooks.length === 0" description="暂无 Webhook 订阅" class="py-6" />
          <div
            v-for="hook in webhooks"
            :key="hook.id"
            class="p-3 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] space-y-1.5"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-1.5 flex-wrap min-w-0">
                <strong class="text-xs text-[var(--crowdos-text)]">{{ hook.name }}</strong>
                <NTag size="tiny" type="info" :bordered="false">{{ hook.channelType }}</NTag>
                <NTag v-if="hook.hasSecret" size="tiny" type="success" :bordered="false">
                  <span class="inline-flex items-center gap-1">
                    <Lock class="w-3 h-3" :stroke-width="1.8" />
                    已加签
                  </span>
                </NTag>
                <NTag
                  v-if="hook.lastStatusCode != null"
                  size="tiny"
                  :type="hook.lastStatusCode >= 200 && hook.lastStatusCode < 300 ? 'success' : 'error'"
                  :bordered="false"
                >
                  最近 HTTP {{ hook.lastStatusCode }}
                </NTag>
              </div>
              <div class="flex items-center gap-1.5 shrink-0">
                <NSwitch
                  size="small"
                  :value="hook.enabled"
                  @update:value="(v) => handleToggle(hook, v)"
                />
                <NButton
                  size="tiny"
                  secondary
                  type="primary"
                  :loading="testingId === hook.id"
                  @click="handleTest(hook)"
                >
                  测试
                </NButton>
                <NPopconfirm @positive-click="handleDelete(hook)">
                  <template #trigger>
                    <NButton size="tiny" tertiary type="error">删</NButton>
                  </template>
                  确定删除该 Webhook？
                </NPopconfirm>
              </div>
            </div>
            <div class="text-[11px] crowdos-mono text-[var(--crowdos-text-muted)] break-all">{{ hook.url }}</div>
            <div class="flex flex-wrap gap-1">
              <NTag v-for="ev in hook.events" :key="ev" size="tiny" :bordered="false">{{ ev }}</NTag>
            </div>
            <div v-if="hook.lastError" class="text-[11px] text-rose-500 break-all">
              最近错误：{{ hook.lastError }}
            </div>
          </div>
        </div>

        <!-- Delivery Logs -->
        <div v-else class="space-y-1.5 pr-1">
          <NEmpty v-if="deliveries.length === 0" description="暂无投递记录" class="py-6" />
          <div
            v-for="d in deliveries"
            :key="d.deliveryId"
            class="p-2.5 rounded-xl border border-[var(--crowdos-border)] text-xs flex items-center justify-between gap-2"
          >
            <div class="min-w-0">
              <div class="flex items-center gap-1.5 flex-wrap">
                <NTag size="tiny" :type="d.success ? 'success' : 'error'" :bordered="false">
                  {{ d.success ? `OK ${d.httpStatus}` : `FAIL ${d.httpStatus}` }}
                </NTag>
                <span class="font-semibold crowdos-mono text-[var(--crowdos-text)]">{{ d.eventType }}</span>
                <span class="text-[11px] text-[var(--crowdos-text-muted)]">{{ d.webhookId }} · {{ d.latencyMs }}ms</span>
              </div>
              <div v-if="d.errorMessage" class="text-[11px] text-rose-500 truncate mt-0.5">
                {{ d.errorMessage }}
              </div>
            </div>
            <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono shrink-0">
              {{ formatTime(d.deliveredAt) }}
            </span>
          </div>
        </div>
      </NScrollbar>
    </div>
  </NModal>
</template>
