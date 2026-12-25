<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  NAlert,
  NButton,
  NInput,
  NInputNumber,
  NModal,
  NScrollbar,
  NSelect,
  NSpace,
  NTabPane,
  NTabs,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import {
  Download,
  FolderOpen,
  Search,
  Send,
  Sparkles
} from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import RealWorldMap from '@/components/RealWorldMap.vue'
import { useAppStore } from '@/stores/app'
import type { BulkImportResponse } from '@/types/crowdos'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'imported', count: number): void
}>()

const store = useAppStore()
const message = useMessage()

const formatTab = ref<'CSV' | 'GEOJSON'>('CSV')
const rawContent = ref('')
const defaultTemplateId = ref<string>('tpl_ai_dataset')
const defaultGeofenceMeters = ref<number>(150)
const defaultRewardPool = ref<number>(20)
const defaultMinSubmissions = ref<number>(1)

const previewing = ref(false)
const committing = ref(false)
const previewResult = ref<BulkImportResponse | null>(null)

const templateOptions = computed<SelectOption[]>(() => [
  { label: '不绑定表单模板（自由采集）', value: '' },
  ...store.formTemplates.map((t) => ({
    label: `${t.name}${t.builtin ? ' [内置]' : ''}`,
    value: t.id
  }))
])

const previewMapPoints = computed(() =>
  (previewResult.value?.previewRows ?? [])
    .filter((r) => r.latitude != null && r.longitude != null)
    .map((r) => ({
      lat: r.latitude as number,
      lng: r.longitude as number,
      title: `${r.title}${r.valid ? '' : ' [错误]'}`,
      valid: r.valid
    }))
)

function handleFileUpload(event: Event): void {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file) return
  const reader = new FileReader()
  reader.onload = () => {
    rawContent.value = String(reader.result || '')
    if (file.name.toLowerCase().endsWith('.geojson') || file.name.toLowerCase().endsWith('.json')) {
      formatTab.value = 'GEOJSON'
    } else {
      formatTab.value = 'CSV'
    }
    previewResult.value = null
    void runDryRun()
  }
  reader.readAsText(file, 'utf-8')
}

async function fillSampleContent(): Promise<void> {
  const url =
    formatTab.value === 'CSV' ? crowdosApi.getCsvTemplateUrl() : crowdosApi.getGeoJsonTemplateUrl()
  try {
    const res = await fetch(url)
    rawContent.value = await res.text()
    previewResult.value = null
    await runDryRun()
  } catch {
    message.error('加载示范模板失败')
  }
}

async function runDryRun(): Promise<void> {
  if (!rawContent.value.trim()) {
    message.warning('请先上传文件或粘贴点位内容')
    return
  }
  previewing.value = true
  try {
    const req = {
      content: rawContent.value,
      defaultFormTemplateId: defaultTemplateId.value || null,
      defaultGeofenceMeters: defaultGeofenceMeters.value,
      defaultRewardPool: defaultRewardPool.value,
      defaultMinSubmissions: defaultMinSubmissions.value,
      defaultVerificationMode: 'MANUAL_REVIEW',
      openForClaim: true,
      dryRun: true
    }
    previewResult.value =
      formatTab.value === 'CSV'
        ? await crowdosApi.importTasksCsv(req)
        : await crowdosApi.importTasksGeoJson(req)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '格式解析失败')
    previewResult.value = null
  } finally {
    previewing.value = false
  }
}

async function commitImport(): Promise<void> {
  if (!rawContent.value.trim()) return
  committing.value = true
  try {
    const req = {
      content: rawContent.value,
      defaultFormTemplateId: defaultTemplateId.value || null,
      defaultGeofenceMeters: defaultGeofenceMeters.value,
      defaultRewardPool: defaultRewardPool.value,
      defaultMinSubmissions: defaultMinSubmissions.value,
      defaultVerificationMode: 'MANUAL_REVIEW',
      openForClaim: true,
      dryRun: false
    }
    const res =
      formatTab.value === 'CSV'
        ? await crowdosApi.importTasksCsv(req)
        : await crowdosApi.importTasksGeoJson(req)
    await store.refreshSnapshot()
    message.success(`成功批量发布 ${res.createdCount} 个实景采集任务`)
    emit('imported', res.createdCount)
    emit('update:show', false)
    rawContent.value = ''
    previewResult.value = null
  } catch (err) {
    message.error(err instanceof Error ? err.message : '批量导入失败')
  } finally {
    committing.value = false
  }
}
</script>

<template>
  <NModal
    :show="props.show"
    preset="card"
    title="批量导入全球采集点位（CSV / GeoJSON）"
    class="max-w-4xl w-[95vw] rounded-2xl"
    :segmented="{ content: true, footer: 'soft' }"
    @update:show="(v) => emit('update:show', v)"
  >
    <div class="space-y-3.5">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <NTabs v-model:value="formatTab" type="segment" size="small" class="w-60">
          <NTabPane name="CSV" tab="CSV 表格" />
          <NTabPane name="GEOJSON" tab="GeoJSON" />
        </NTabs>

        <NSpace :size="6">
          <label class="cursor-pointer">
            <input
              type="file"
              accept=".csv,.geojson,.json,.txt"
              class="hidden"
              @change="handleFileUpload"
            />
            <NButton size="small" type="info" secondary tag="span">
              <template #icon><FolderOpen class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
              选择本地文件
            </NButton>
          </label>
          <NButton size="small" secondary @click="fillSampleContent">
            <template #icon><Sparkles class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            载入示范点位
          </NButton>
          <NButton
            size="small"
            quaternary
            tag="a"
            :href="formatTab === 'CSV' ? crowdosApi.getCsvTemplateUrl() : crowdosApi.getGeoJsonTemplateUrl()"
            download
          >
            <template #icon><Download class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            下载示范模板
          </NButton>
        </NSpace>
      </div>

      <!-- Default Overrides -->
      <div class="grid grid-cols-2 sm:grid-cols-4 gap-2.5 p-3 rounded-2xl bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)]">
        <div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">默认表单模板</div>
          <NSelect v-model:value="defaultTemplateId" :options="templateOptions" size="tiny" />
        </div>
        <div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">默认围栏（米）</div>
          <NInputNumber v-model:value="defaultGeofenceMeters" :min="10" :max="50000" size="tiny" class="w-full" />
        </div>
        <div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">默认奖励（元）</div>
          <NInputNumber v-model:value="defaultRewardPool" :min="0" :max="100000" size="tiny" class="w-full" />
        </div>
        <div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] mb-1">每点需采份数</div>
          <NInputNumber v-model:value="defaultMinSubmissions" :min="1" :max="50" size="tiny" class="w-full" />
        </div>
      </div>

      <NInput
        v-model:value="rawContent"
        type="textarea"
        :rows="5"
        class="crowdos-mono text-xs"
        :placeholder="
          formatTab === 'CSV'
            ? '支持中英文表头：title/名称, latitude/纬度, longitude/经度, geofenceMeters/围栏米数, rewardPool/奖励, templateId/模板, description/说明'
            : '粘贴标准 RFC 7946 FeatureCollection GeoJSON（Point coordinates 为 [经度, 纬度]）'
        "
      />

      <!-- Dry-run Preview Summary + Mini Map + Row Audit -->
      <div v-if="previewResult" class="space-y-3">
        <NAlert
          :type="previewResult.errorRows > 0 ? 'warning' : 'success'"
          class="rounded-xl text-xs"
        >
          解析完成：共 <strong>{{ previewResult.totalRows }}</strong> 行 · 合法
          <strong class="text-emerald-600">{{ previewResult.validRows }}</strong> 行 · 异常
          <strong class="text-rose-500">{{ previewResult.errorRows }}</strong> 行（异常行将在发布时自动跳过）。
        </NAlert>

        <div class="grid grid-cols-1 md:grid-cols-2 gap-3.5">
          <RealWorldMap
            :base-map="store.baseMap"
            :tasks="[]"
            :participants="[]"
            :preview-points="previewMapPoints"
            height="220px"
            :interactive-pick="false"
            compact
            @update:base-map="store.setBaseMap"
          />

          <NScrollbar class="max-h-[220px] rounded-2xl border border-[var(--crowdos-border)] p-2.5">
            <div class="space-y-2">
              <div
                v-for="row in previewResult.previewRows"
                :key="row.rowIndex"
                class="p-2.5 rounded-xl text-xs border"
                :class="
                  row.valid
                    ? 'border-emerald-500/30 bg-emerald-500/5'
                    : 'border-rose-500/40 bg-rose-500/10'
                "
              >
                <div class="flex items-center justify-between gap-2">
                  <strong class="truncate text-[var(--crowdos-text)]">#{{ row.rowIndex }} {{ row.title }}</strong>
                  <NTag size="tiny" :type="row.valid ? 'success' : 'error'" :bordered="false">
                    {{ row.valid ? '通过' : '错误' }}
                  </NTag>
                </div>
                <div class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono mt-0.5">
                  {{
                    row.valid
                      ? `WGS84 (${row.latitude?.toFixed(5)}, ${row.longitude?.toFixed(5)}) · 围栏 ${Math.round(row.geofenceMeters)}m · ¥${row.rewardPool}`
                      : row.error
                  }}
                </div>
              </div>
            </div>
          </NScrollbar>
        </div>
      </div>
    </div>

    <template #footer>
      <div class="flex flex-wrap items-center justify-between gap-2">
        <span class="text-xs text-[var(--crowdos-text-muted)]">所有导入坐标按 WGS84 国际标准入库，单次最多支持 500 个点位</span>
        <NSpace :size="8">
          <NButton size="small" secondary :loading="previewing" @click="runDryRun">
            <template #icon><Search class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
            预检并落图预览
          </NButton>
          <NButton
            size="small"
            type="primary"
            :loading="committing"
            :disabled="!previewResult || previewResult.validRows === 0"
            @click="commitImport"
          >
            <template #icon><Send class="w-3.5 h-3.5" :stroke-width="1.85" /></template>
            确认批量发布（{{ previewResult?.validRows ?? 0 }} 个任务）
          </NButton>
        </NSpace>
      </div>
    </template>
  </NModal>
</template>
