<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  NAlert,
  NButton,
  NEmpty,
  NInput,
  NModal,
  NPopconfirm,
  NScrollbar,
  NSelect,
  NSpace,
  NSwitch,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  Cloud,
  Code2,
  Copy,
  FolderKanban,
  HardDrive,
  KeyRound,
  Plus,
  RefreshCw
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { AppApiKeyView, CreateApiKeyResponse, WorkspaceRecord } from '@/types/crowdos'
import { formatShortTime } from './opsContext'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const store = useAppStore()
const message = useMessage()

const activeTab = ref<'workspaces' | 'api-keys'>('workspaces')
const loadingWorkspaces = ref(false)
const creatingWorkspace = ref(false)
const switchingWorkspaceId = ref<string | null>(null)
const deletingWorkspaceId = ref<string | null>(null)

const loadingKeys = ref(false)
const creatingKey = ref(false)
const togglingKeyId = ref<string | null>(null)
const deletingKeyId = ref<string | null>(null)
const apiKeys = ref<AppApiKeyView[]>([])
const filterWorkspaceId = ref<string>('ALL')
const newlyCreatedKey = ref<CreateApiKeyResponse | null>(null)
const snippetLang = ref<'python' | 'curl'>('python')

const wsForm = reactive({
  name: '',
  slug: '',
  description: ''
})

const keyForm = reactive({
  name: '',
  workspaceId: 'ws-default',
  role: 'ADMIN'
})

const roleOptions: SelectOption[] = [
  { label: 'ADMIN（全权管理 · 派单/建空间/审核）', value: 'ADMIN' },
  { label: 'REVIEWER（质检审核员 · 查看/审核）', value: 'REVIEWER' },
  { label: 'WORKER（终端采集 · 领任务/上报）', value: 'WORKER' }
]

const workspaceSelectOptions = computed<SelectOption[]>(() => {
  if (store.workspaces.length === 0) {
    return [{ label: '默认工作空间 (ws-default)', value: 'ws-default' }]
  }
  return store.workspaces.map((ws) => ({
    label: `${ws.name} (${ws.slug || ws.workspaceId})`,
    value: ws.workspaceId
  }))
})

const filterWorkspaceOptions = computed<SelectOption[]>(() => [
  { label: '全部工作空间', value: 'ALL' },
  ...workspaceSelectOptions.value
])

const displayedKeys = computed<AppApiKeyView[]>(() => {
  if (filterWorkspaceId.value === 'ALL') return apiKeys.value
  return apiKeys.value.filter((k) => k.workspaceId === filterWorkspaceId.value)
})

const mediaStatus = computed(() => store.mediaStorageStatus)

const isS3Backend = computed(() => {
  const t = String(mediaStatus.value?.storageType || 'LOCAL').toUpperCase()
  return t.includes('S3') || t.includes('MINIO')
})

const quickstartOrigin = computed(() => {
  if (typeof window !== 'undefined' && window.location?.origin) {
    return window.location.origin
  }
  return 'http://localhost:8080'
})

const quickstartSnippet = computed<string>(() => {
  const keyVal = newlyCreatedKey.value?.plaintextKey || 'crdos_live_YOUR_API_KEY'
  const wsId =
    newlyCreatedKey.value?.apiKey.workspaceId || keyForm.workspaceId || store.activeWorkspaceId || 'ws-default'
  if (snippetLang.value === 'curl') {
    return [
      `# 5-line CrowdOS Open API quickstart (curl)`,
      `curl -s "${quickstartOrigin.value}/api/v1/tasks" \\`,
      `  -H "X-CrowdOS-Api-Key: ${keyVal}" \\`,
      `  -H "X-CrowdOS-Workspace: ${wsId}" \\`,
      `  -H "Accept: application/json"`
    ].join('\n')
  }
  return [
    `# 5-line CrowdOS Python SDK quickstart`,
    `from crowdos_sdk import CrowdOSClient`,
    `client = CrowdOSClient("${quickstartOrigin.value}", api_key="${keyVal}", workspace_id="${wsId}")`,
    `tasks = client.list_tasks()`,
    `print(f"Workspace {client.workspace_id}: {len(tasks)} tasks")`
  ].join('\n')
})

function resolveWorkspaceName(workspaceId: string): string {
  const found = store.workspaces.find((w) => w.workspaceId === workspaceId)
  return found ? found.name : workspaceId
}

function getRoleTagType(role?: string | null): 'error' | 'warning' | 'info' | 'default' {
  const r = String(role || '').toUpperCase()
  if (r === 'ADMIN') return 'error'
  if (r === 'REVIEWER') return 'warning'
  if (r === 'WORKER') return 'info'
  return 'default'
}

function isDefaultWorkspace(ws: WorkspaceRecord): boolean {
  return Boolean(ws.defaultWorkspace || ws.workspaceId === 'ws-default')
}

async function copyText(text: string, successTip: string): Promise<void> {
  try {
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      await navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      document.body.removeChild(ta)
    }
    message.success(successTip)
  } catch {
    message.warning('复制失败，请手动选中文本复制')
  }
}

async function loadWorkspacesAndMedia(): Promise<void> {
  loadingWorkspaces.value = true
  try {
    await Promise.all([store.refreshWorkspaces(), store.refreshMediaStorageStatus()])
  } finally {
    loadingWorkspaces.value = false
  }
}

async function loadApiKeys(): Promise<void> {
  loadingKeys.value = true
  try {
    apiKeys.value = (await crowdosApi.listApiKeys()) ?? []
  } catch (err) {
    message.error(err instanceof Error ? err.message : '加载 API Key 列表失败')
  } finally {
    loadingKeys.value = false
  }
}

async function refreshAll(): Promise<void> {
  await Promise.all([loadWorkspacesAndMedia(), loadApiKeys()])
}

watch(
  () => props.show,
  (open) => {
    if (open) {
      keyForm.workspaceId = store.activeWorkspaceId || 'ws-default'
      void refreshAll()
    } else {
      newlyCreatedKey.value = null
    }
  }
)

async function handleCreateWorkspace(): Promise<void> {
  if (!wsForm.name.trim()) {
    message.warning('请填写工作空间名称')
    return
  }
  creatingWorkspace.value = true
  try {
    const created = await crowdosApi.createWorkspace({
      name: wsForm.name.trim(),
      slug: wsForm.slug.trim() || undefined,
      description: wsForm.description.trim() || undefined
    })
    wsForm.name = ''
    wsForm.slug = ''
    wsForm.description = ''
    await store.refreshWorkspaces()
    message.success(`工作空间「${created.name}」已创建`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '创建工作空间失败')
  } finally {
    creatingWorkspace.value = false
  }
}

async function handleSwitchWorkspace(ws: WorkspaceRecord): Promise<void> {
  switchingWorkspaceId.value = ws.workspaceId
  try {
    await store.switchWorkspace(ws.workspaceId)
    keyForm.workspaceId = ws.workspaceId
    message.success(`已切换至工作空间「${ws.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换工作空间失败')
  } finally {
    switchingWorkspaceId.value = null
  }
}

async function handleDeleteWorkspace(ws: WorkspaceRecord): Promise<void> {
  deletingWorkspaceId.value = ws.workspaceId
  try {
    await crowdosApi.deleteWorkspace(ws.workspaceId)
    if (store.activeWorkspaceId === ws.workspaceId) {
      await store.switchWorkspace('ws-default')
    }
    await store.refreshWorkspaces()
    message.success(`已删除工作空间「${ws.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除工作空间失败')
  } finally {
    deletingWorkspaceId.value = null
  }
}

async function handleCreateApiKey(): Promise<void> {
  if (!keyForm.name.trim()) {
    message.warning('请为新 API Key 输入用途名称')
    return
  }
  creatingKey.value = true
  try {
    const res = await crowdosApi.createApiKey({
      name: keyForm.name.trim(),
      workspaceId: keyForm.workspaceId || store.activeWorkspaceId || 'ws-default',
      role: keyForm.role
    })
    newlyCreatedKey.value = res
    keyForm.name = ''
    await loadApiKeys()
    message.success(`API Key「${res.apiKey.name}」已生成，请立即复制明文密钥`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '生成 API Key 失败')
  } finally {
    creatingKey.value = false
  }
}

async function handleToggleApiKey(key: AppApiKeyView, enabled: boolean): Promise<void> {
  togglingKeyId.value = key.keyId
  try {
    const updated = await crowdosApi.toggleApiKey(key.keyId, enabled)
    apiKeys.value = apiKeys.value.map((item) => (item.keyId === key.keyId ? updated : item))
    message.info(enabled ? `已启用密钥「${key.name}」` : `已停用密钥「${key.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '切换密钥状态失败')
  } finally {
    togglingKeyId.value = null
  }
}

async function handleDeleteApiKey(key: AppApiKeyView): Promise<void> {
  deletingKeyId.value = key.keyId
  try {
    await crowdosApi.deleteApiKey(key.keyId)
    apiKeys.value = apiKeys.value.filter((item) => item.keyId !== key.keyId)
    if (newlyCreatedKey.value?.apiKey.keyId === key.keyId) {
      newlyCreatedKey.value = null
    }
    message.success(`已吊销并删除密钥「${key.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除密钥失败')
  } finally {
    deletingKeyId.value = null
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="多工作空间与开放 API Key 管理"
    class="max-w-3xl w-[94vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <template #header-extra>
      <NButton
        size="tiny"
        quaternary
        :loading="loadingWorkspaces || loadingKeys"
        @click="refreshAll"
      >
        <template #icon><RefreshCw class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
        刷新
      </NButton>
    </template>

    <NTabs v-model:value="activeTab" type="segment" animated size="small">
      <!-- Tab 1: Multi-Tenant Workspaces -->
      <NTabPane name="workspaces" tab="工作空间 (Workspaces)">
        <div class="space-y-3.5 pt-2">
          <!-- Inline Create Workspace Form -->
          <div class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] space-y-2.5">
            <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
              <Plus class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="2" />
              新建隔离工作空间
            </div>
            <div class="grid grid-cols-1 sm:grid-cols-3 gap-2">
              <NInput
                v-model:value="wsForm.name"
                size="small"
                placeholder="空间名称 *，如：校园噪声专项"
              />
              <NInput
                v-model:value="wsForm.slug"
                size="small"
                placeholder="英文标识 slug（选填）"
              />
              <NInput
                v-model:value="wsForm.description"
                size="small"
                placeholder="用途说明（选填）"
              />
            </div>
            <div class="flex items-center justify-between gap-2">
              <span class="text-[11px] text-[var(--crowdos-text-muted)]">
                不同工作空间按 <code class="crowdos-mono">X-CrowdOS-Workspace</code> 自动隔离任务、场次与 API Key
              </span>
              <NButton
                size="small"
                type="primary"
                :loading="creatingWorkspace"
                @click="handleCreateWorkspace"
              >
                创建空间
              </NButton>
            </div>
          </div>

          <!-- Workspace List -->
          <NScrollbar class="max-h-[340px] pr-1">
            <NEmpty v-if="store.workspaces.length === 0" description="暂无工作空间数据" class="py-6" />
            <div v-else class="space-y-2">
              <div
                v-for="ws in store.workspaces"
                :key="ws.workspaceId"
                class="p-3.5 rounded-2xl border transition-colors flex flex-wrap items-center justify-between gap-2.5"
                :class="
                  ws.workspaceId === store.activeWorkspaceId
                    ? 'border-[var(--crowdos-accent)] bg-[var(--crowdos-accent-soft)]'
                    : 'border-[var(--crowdos-border)] bg-[var(--crowdos-surface)]'
                "
              >
                <div class="min-w-0 flex-1 space-y-0.5">
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <strong class="text-sm text-[var(--crowdos-text)]">{{ ws.name }}</strong>
                    <NTag
                      v-if="isDefaultWorkspace(ws)"
                      size="tiny"
                      round
                      type="info"
                      :bordered="false"
                    >
                      默认空间
                    </NTag>
                    <NTag
                      v-if="ws.workspaceId === store.activeWorkspaceId"
                      size="tiny"
                      round
                      type="success"
                    >
                      当前活跃
                    </NTag>
                    <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
                      {{ ws.slug || ws.workspaceId }}
                    </span>
                  </div>
                  <div v-if="ws.description" class="text-xs text-[var(--crowdos-text-muted)]">
                    {{ ws.description }}
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap gap-3">
                    <span>ID: {{ ws.workspaceId }}</span>
                    <span>任务 {{ ws.taskCount ?? 0 }}</span>
                    <span>场次 {{ ws.campaignCount ?? 0 }}</span>
                    <span>创建于 {{ formatShortTime(ws.createdAt) }}</span>
                  </div>
                </div>

                <NSpace :size="6" align="center" class="shrink-0">
                  <NButton
                    v-if="ws.workspaceId !== store.activeWorkspaceId"
                    size="tiny"
                    type="primary"
                    secondary
                    :loading="switchingWorkspaceId === ws.workspaceId"
                    @click="handleSwitchWorkspace(ws)"
                  >
                    切换至此空间
                  </NButton>
                  <NPopconfirm
                    v-if="!isDefaultWorkspace(ws)"
                    @positive-click="handleDeleteWorkspace(ws)"
                  >
                    <template #trigger>
                      <NButton
                        size="tiny"
                        type="error"
                        quaternary
                        :loading="deletingWorkspaceId === ws.workspaceId"
                      >
                        删除
                      </NButton>
                    </template>
                    确定删除工作空间「{{ ws.name }}」吗？该操作不可撤销。
                  </NPopconfirm>
                </NSpace>
              </div>
            </div>
          </NScrollbar>
        </div>
      </NTabPane>

      <!-- Tab 2: Scoped Developer API Keys -->
      <NTabPane name="api-keys" tab="开放 API Key (App API Keys)">
        <div class="space-y-3.5 pt-2">
          <!-- One-Time Plaintext Secret Banner -->
          <NAlert
            v-if="newlyCreatedKey"
            type="warning"
            closable
            class="rounded-xl"
            @close="newlyCreatedKey = null"
          >
            <template #header>
              <span class="inline-flex items-center gap-1.5">
                <KeyRound class="w-4 h-4" :stroke-width="1.8" />
                新密钥「{{ newlyCreatedKey.apiKey.name }}」已生成 — 仅展示一次，请立即复制保存
              </span>
            </template>
            <div class="space-y-2 mt-1">
              <div class="flex items-center gap-2 p-2.5 rounded-xl bg-slate-900 text-emerald-300 crowdos-mono text-xs break-all">
                <span class="flex-1 select-all">{{ newlyCreatedKey.plaintextKey }}</span>
                <NButton
                  size="tiny"
                  type="success"
                  @click="copyText(newlyCreatedKey.plaintextKey, '明文 API Key 已复制到剪贴板')"
                >
                  <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
                  复制密钥
                </NButton>
              </div>
              <div class="text-[11px] text-amber-800 dark:text-amber-200">
                出于安全考虑，服务端仅保存 SHA-256 哈希，关闭此提示或窗口后将无法再次查看明文密钥。
              </div>
            </div>
          </NAlert>

          <!-- Create API Key Inline Form -->
          <div class="p-3.5 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)] space-y-2.5">
            <div class="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--crowdos-text)]">
              <Plus class="w-3.5 h-3.5 text-[var(--crowdos-accent)]" :stroke-width="2" />
              签发开放 API Key
            </div>
            <div class="grid grid-cols-1 sm:grid-cols-3 gap-2">
              <NInput
                v-model:value="keyForm.name"
                size="small"
                placeholder="密钥名称 *，如：Python SDK 自动巡检"
              />
              <NSelect
                v-model:value="keyForm.workspaceId"
                :options="workspaceSelectOptions"
                size="small"
                placeholder="绑定工作空间"
              />
              <NSelect
                v-model:value="keyForm.role"
                :options="roleOptions"
                size="small"
                placeholder="权限角色"
              />
            </div>
            <div class="flex items-center justify-between gap-2">
              <span class="text-[11px] text-[var(--crowdos-text-muted)]">
                请求头携带 <code class="crowdos-mono">X-CrowdOS-Api-Key: crdos_live_...</code> 即可无感调用 REST API
              </span>
              <NButton
                size="small"
                type="primary"
                :loading="creatingKey"
                @click="handleCreateApiKey"
              >
                生成 API Key
              </NButton>
            </div>
          </div>

          <!-- Filter + API Keys List -->
          <div class="flex items-center justify-between gap-2">
            <span class="text-xs font-semibold text-[var(--crowdos-text)]">
              已签发密钥 ({{ displayedKeys.length }})
            </span>
            <NSelect
              v-model:value="filterWorkspaceId"
              :options="filterWorkspaceOptions"
              size="tiny"
              class="w-48"
            />
          </div>

          <NScrollbar class="max-h-[210px] pr-1">
            <NEmpty
              v-if="displayedKeys.length === 0"
              description="暂无开放 API Key，可在上方生成后供 Python SDK / CI 脚本接入"
              class="py-5"
            />
            <div v-else class="space-y-2">
              <div
                v-for="item in displayedKeys"
                :key="item.keyId"
                class="p-3 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] flex flex-wrap items-center justify-between gap-2"
              >
                <div class="min-w-0 flex-1 space-y-0.5">
                  <div class="flex items-center gap-1.5 flex-wrap">
                    <strong class="text-xs text-[var(--crowdos-text)]">{{ item.name }}</strong>
                    <NTag size="tiny" :bordered="false" class="crowdos-mono">
                      {{ item.keyPrefix }}...
                    </NTag>
                    <NTag size="tiny" :type="getRoleTagType(item.role)" round :bordered="false">
                      {{ item.role }}
                    </NTag>
                    <NTag size="tiny" type="info" :bordered="false">
                      <span class="inline-flex items-center gap-1">
                        <FolderKanban class="w-3 h-3" :stroke-width="1.8" />
                        {{ resolveWorkspaceName(item.workspaceId) }}
                      </span>
                    </NTag>
                  </div>
                  <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono flex flex-wrap gap-3">
                    <span>创建：{{ formatShortTime(item.createdAt) }}</span>
                    <span>最近调用：{{ item.lastUsedAt ? formatShortTime(item.lastUsedAt) : '尚未使用' }}</span>
                  </div>
                </div>

                <NSpace :size="8" align="center" class="shrink-0">
                  <div class="inline-flex items-center gap-1.5 text-[11px] text-[var(--crowdos-text-muted)]">
                    <NSwitch
                      :value="item.enabled"
                      size="small"
                      :loading="togglingKeyId === item.keyId"
                      @update:value="(val) => handleToggleApiKey(item, val)"
                    />
                    <span>{{ item.enabled ? '启用' : '停用' }}</span>
                  </div>
                  <NPopconfirm @positive-click="handleDeleteApiKey(item)">
                    <template #trigger>
                      <NButton
                        size="tiny"
                        type="error"
                        quaternary
                        :loading="deletingKeyId === item.keyId"
                      >
                        删除
                      </NButton>
                    </template>
                    确定永久吊销密钥「{{ item.name }}」吗？
                  </NPopconfirm>
                </NSpace>
              </div>
            </div>
          </NScrollbar>

          <!-- 5-line Python / curl Quickstart Snippet -->
          <div class="rounded-2xl border border-[var(--crowdos-border)] bg-slate-950 text-slate-100 p-3 space-y-2">
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-1.5">
                <Code2 class="w-3.5 h-3.5 text-blue-300" :stroke-width="1.85" />
                <span class="text-[11px] font-semibold text-blue-300">5 行代码快速接入</span>
                <NButton
                  size="tiny"
                  :type="snippetLang === 'python' ? 'primary' : 'default'"
                  :quaternary="snippetLang !== 'python'"
                  @click="snippetLang = 'python'"
                >
                  Python SDK
                </NButton>
                <NButton
                  size="tiny"
                  :type="snippetLang === 'curl' ? 'primary' : 'default'"
                  :quaternary="snippetLang !== 'curl'"
                  @click="snippetLang = 'curl'"
                >
                  curl
                </NButton>
              </div>
              <NButton
                size="tiny"
                secondary
                type="info"
                @click="copyText(quickstartSnippet, '快速接入代码已复制')"
              >
                <template #icon><Copy class="w-3 h-3" :stroke-width="1.8" /></template>
                复制代码
              </NButton>
            </div>
            <pre class="m-0 text-[11px] leading-relaxed crowdos-mono overflow-x-auto text-emerald-300 whitespace-pre">{{ quickstartSnippet }}</pre>
          </div>
        </div>
      </NTabPane>
    </NTabs>

    <!-- Bottom Media Storage Backend Status Pill -->
    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-2 text-xs">
        <div class="flex flex-wrap items-center gap-2">
          <NTag
            size="small"
            round
            :type="mediaStatus?.healthy === false ? 'error' : isS3Backend ? 'info' : 'success'"
            :bordered="false"
          >
            <span class="inline-flex items-center gap-1">
              <Cloud v-if="isS3Backend" class="w-3.5 h-3.5" :stroke-width="1.8" />
              <HardDrive v-else class="w-3.5 h-3.5" :stroke-width="1.8" />
              {{ isS3Backend ? '媒体存储：S3 / MinIO 对象存储' : '媒体存储：LOCAL 本地磁盘' }}
              <span v-if="mediaStatus">· {{ mediaStatus.healthy ? '正常' : '异常' }}</span>
            </span>
          </NTag>
          <span
            v-if="isS3Backend && (mediaStatus?.bucket || mediaStatus?.endpoint)"
            class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono"
          >
            {{ mediaStatus.bucket ? `bucket=${mediaStatus.bucket}` : '' }}
            {{ mediaStatus.endpoint ? ` · ${mediaStatus.endpoint}` : '' }}
          </span>
          <span v-else class="text-[11px] text-[var(--crowdos-text-muted)]">
            可通过 <code class="crowdos-mono">crowdos.media.storage-type=S3</code> 无缝切换 S3 / MinIO
          </span>
        </div>
        <NButton size="small" @click="emit('update:show', false)">关闭</NButton>
      </div>
    </template>
  </NModal>
</template>
