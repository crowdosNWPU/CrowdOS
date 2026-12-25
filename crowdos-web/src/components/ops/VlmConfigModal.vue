<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NInput,
  NInputNumber,
  NModal,
  NSpace,
  NSwitch,
  NTag,
  useMessage
} from 'naive-ui'
import { Globe, ShieldCheck } from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import type { VlmConfigView } from '@/types/crowdos'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', val: boolean): void
  (e: 'updated', config: VlmConfigView): void
}>()

const message = useMessage()
const loading = ref(false)
const saving = ref(false)
const currentConfig = ref<VlmConfigView | null>(null)

const form = reactive({
  enabled: true,
  autoReviewOnSubmit: true,
  baseUrl: '',
  model: '',
  apiKey: '',
  minPassScore: 70,
  promptTemplate: ''
})

watch(
  () => props.show,
  (open) => {
    if (open) {
      void loadConfig()
    }
  }
)

async function loadConfig(): Promise<void> {
  loading.value = true
  try {
    const cfg = await crowdosApi.getVlmConfig()
    currentConfig.value = cfg
    form.enabled = cfg.enabled
    form.autoReviewOnSubmit = cfg.autoReviewOnSubmit
    form.baseUrl = cfg.baseUrl || ''
    form.model = cfg.model || ''
    form.apiKey = ''
    form.minPassScore = cfg.minPassScore ?? 70
    form.promptTemplate = cfg.promptTemplate || ''
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载 AI 视觉预审配置失败')
  } finally {
    loading.value = false
  }
}

async function handleSave(clearApiKey = false): Promise<void> {
  saving.value = true
  try {
    const updated = await crowdosApi.updateVlmConfig({
      enabled: form.enabled,
      autoReviewOnSubmit: form.autoReviewOnSubmit,
      baseUrl: form.baseUrl.trim(),
      model: form.model.trim(),
      apiKey: clearApiKey ? undefined : form.apiKey.trim() || undefined,
      clearApiKey,
      minPassScore: form.minPassScore,
      promptTemplate: form.promptTemplate.trim()
    })
    currentConfig.value = updated
    form.apiKey = ''
    emit('updated', updated)
    message.success(
      updated.mode === 'REMOTE_VLM'
        ? `已保存远程 VLM 配置（模型：${updated.model}）`
        : '已保存配置（当前运行于内置离线防作弊启发式预审模式）'
    )
    emit('update:show', false)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '保存 VLM 配置失败')
  } finally {
    saving.value = false
  }
}

function fillPreset(preset: 'qwen-local' | 'openai' | 'offline'): void {
  if (preset === 'qwen-local') {
    form.baseUrl = 'http://127.0.0.1:8000/v1'
    form.model = 'Qwen2.5-VL-7B-Instruct'
  } else if (preset === 'openai') {
    form.baseUrl = 'https://api.openai.com/v1'
    form.model = 'gpt-4o-mini'
  } else {
    form.baseUrl = ''
    form.model = ''
    form.apiKey = ''
  }
}
</script>

<template>
  <NModal
    :show="show"
    preset="card"
    title="VLM 多模态视觉自动预审配置"
    class="max-w-xl w-[94vw] rounded-2xl"
    :bordered="false"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-3.5">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex items-center gap-2">
          <span class="text-xs text-[var(--crowdos-text-muted)]">当前模式：</span>
          <NTag
            size="small"
            round
            :type="currentConfig?.mode === 'REMOTE_VLM' ? 'success' : 'info'"
          >
            <span class="inline-flex items-center gap-1">
              <Globe v-if="currentConfig?.mode === 'REMOTE_VLM'" class="w-3.5 h-3.5" :stroke-width="1.8" />
              <ShieldCheck v-else class="w-3.5 h-3.5" :stroke-width="1.8" />
              {{
                currentConfig?.mode === 'REMOTE_VLM'
                  ? `远程多模态 VLM (${currentConfig.model})`
                  : '内置防作弊启发式预审（零配置离线）'
              }}
            </span>
          </NTag>
        </div>
        <div class="flex items-center gap-1">
          <NButton size="tiny" secondary @click="fillPreset('qwen-local')">Qwen2.5-VL 本地</NButton>
          <NButton size="tiny" secondary @click="fillPreset('openai')">GPT-4o-mini</NButton>
          <NButton size="tiny" quaternary @click="fillPreset('offline')">纯离线</NButton>
        </div>
      </div>

      <NAlert type="info" :bordered="false" class="rounded-xl text-xs">
        兼容任意 OpenAI Vision 接口（GPT-4o-mini、本地 vLLM / Ollama 部署的 Qwen2.5-VL 等）。未填写地址或远程超时时，自动无缝降级为内置防作弊 + 画质预审，绝不阻塞采集提交；API Key 仅驻留内存，绝不落盘。
      </NAlert>

      <div class="grid grid-cols-2 gap-3 pt-1">
        <div class="flex items-center justify-between p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
          <div>
            <div class="text-xs font-semibold text-[var(--crowdos-text)]">启用 AI 预审</div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">开启视觉与防作弊评分</div>
          </div>
          <NSwitch v-model:value="form.enabled" />
        </div>
        <div class="flex items-center justify-between p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
          <div>
            <div class="text-xs font-semibold text-[var(--crowdos-text)]">提交即自动预审</div>
            <div class="text-[11px] text-[var(--crowdos-text-muted)]">工人上报后立即打分标注</div>
          </div>
          <NSwitch v-model:value="form.autoReviewOnSubmit" :disabled="!form.enabled" />
        </div>
      </div>

      <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <div>
          <label class="block text-xs font-medium text-[var(--crowdos-text-muted)] mb-1">
            OpenAI 兼容 Vision Base URL
          </label>
          <NInput
            v-model:value="form.baseUrl"
            size="small"
            placeholder="留空则使用内置离线预审，如 http://127.0.0.1:8000/v1"
          />
        </div>
        <div>
          <label class="block text-xs font-medium text-[var(--crowdos-text-muted)] mb-1">
            多模态模型名称 (Model)
          </label>
          <NInput
            v-model:value="form.model"
            size="small"
            placeholder="如 Qwen2.5-VL-7B-Instruct / gpt-4o-mini"
          />
        </div>
      </div>

      <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
        <div>
          <label class="block text-xs font-medium text-[var(--crowdos-text-muted)] mb-1">
            API Key（仅存内存）
            <span v-if="currentConfig?.hasApiKey" class="text-emerald-600 dark:text-emerald-400 ml-1">· 已配置</span>
          </label>
          <div class="flex gap-1.5">
            <NInput
              v-model:value="form.apiKey"
              size="small"
              type="password"
              show-password-on="click"
              :placeholder="currentConfig?.hasApiKey ? '留空保持当前 Key 不变' : '本地免密服务可留空'"
            />
            <NButton
              v-if="currentConfig?.hasApiKey"
              size="small"
              tertiary
              type="warning"
              @click="handleSave(true)"
            >
              清空
            </NButton>
          </div>
        </div>
        <div>
          <label class="block text-xs font-medium text-[var(--crowdos-text-muted)] mb-1">
            推荐通过分数线（0-100）
          </label>
          <NInputNumber
            v-model:value="form.minPassScore"
            size="small"
            :min="0"
            :max="100"
            :step="5"
            class="w-full"
          />
        </div>
      </div>

      <div>
        <label class="block text-xs font-medium text-[var(--crowdos-text-muted)] mb-1">
          系统审核提示词（System Prompt）
        </label>
        <NInput
          v-model:value="form.promptTemplate"
          type="textarea"
          :rows="3"
          size="small"
          placeholder="要求模型以 JSON 输出 status / score / summary / issues"
        />
      </div>
    </div>

    <template #footer>
      <NSpace justify="end">
        <NButton size="small" @click="emit('update:show', false)">取消</NButton>
        <NButton size="small" type="primary" :loading="saving || loading" @click="handleSave(false)">
          保存配置
        </NButton>
      </NSpace>
    </template>
  </NModal>
</template>
