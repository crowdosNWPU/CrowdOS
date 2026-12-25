<script setup lang="ts">
import { reactive, ref } from 'vue'
import {
  NButton,
  NCard,
  NDrawer,
  NDrawerContent,
  NEmpty,
  NInput,
  NInputNumber,
  NPopconfirm,
  NSelect,
  NSpace,
  NSwitch,
  NTag,
  useMessage,
  type SelectOption
} from 'naive-ui'
import { GitBranch, Plus } from 'lucide-vue-next'
import { crowdosApi } from '@/api/client'
import { useAppStore } from '@/stores/app'
import type { FormFieldSpec, FormTemplate, VisibleWhenOperator } from '@/types/crowdos'

const props = defineProps<{
  show: boolean
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
  (e: 'select-template', templateId: string): void
}>()

const store = useAppStore()
const message = useMessage()

const editing = ref(false)
const editingId = ref<string | null>(null)
const saving = ref(false)

const draft = reactive<{
  name: string
  category: string
  description: string
  defaultGeofenceMeters: number
  defaultVerificationMode: string
  fields: FormFieldSpec[]
}>({
  name: '',
  category: 'CUSTOM',
  description: '',
  defaultGeofenceMeters: 150,
  defaultVerificationMode: 'MANUAL_REVIEW',
  fields: []
})

const fieldTypeOptions: SelectOption[] = [
  { label: '拍照上传 (PHOTO)', value: 'PHOTO' },
  { label: '单选标签 (SINGLE_SELECT)', value: 'SINGLE_SELECT' },
  { label: '多选标签 (MULTI_SELECT)', value: 'MULTI_SELECT' },
  { label: '数值输入 (NUMBER)', value: 'NUMBER' },
  { label: '文字说明 (TEXT)', value: 'TEXT' }
]

const categoryOptions: SelectOption[] = [
  { label: 'AI 实景数据采集', value: 'AI_DATASET' },
  { label: '设施巡检', value: 'FACILITY_INSPECTION' },
  { label: '点位/门店核查', value: 'POI_AUDIT' },
  { label: '自定义场景', value: 'CUSTOM' }
]

const visibleWhenOperatorOptions: SelectOption[] = [
  { label: '等于 (EQUALS)', value: 'EQUALS' },
  { label: '不等于 (NOT_EQUALS)', value: 'NOT_EQUALS' },
  { label: '属于列表 (IN)', value: 'IN' },
  { label: '包含 (CONTAINS)', value: 'CONTAINS' },
  { label: '大于 (GT)', value: 'GT' },
  { label: '小于 (LT)', value: 'LT' },
  { label: '非空即显示 (NON_EMPTY)', value: 'NON_EMPTY' }
]

const fieldTypeBadge: Record<string, string> = {
  PHOTO: '拍照',
  SINGLE_SELECT: '单选',
  MULTI_SELECT: '多选',
  NUMBER: '数值',
  TEXT: '文本',
  LOCATION_CHECK: '定位'
}

function startNew(): void {
  editingId.value = null
  draft.name = ''
  draft.category = 'CUSTOM'
  draft.description = ''
  draft.defaultGeofenceMeters = 150
  draft.defaultVerificationMode = 'MANUAL_REVIEW'
  draft.fields = [
    {
      id: 'site_photo',
      label: '现场实拍照',
      type: 'PHOTO',
      required: true,
      minPhotos: 1,
      maxPhotos: 2,
      cameraOnly: true
    },
    {
      id: 'status',
      label: '现场状态',
      type: 'SINGLE_SELECT',
      required: true,
      options: ['正常', '异常']
    },
    {
      id: 'note',
      label: '备注说明',
      type: 'TEXT',
      required: false,
      placeholder: '选填现场补充说明...'
    }
  ]
  editing.value = true
}

function startEdit(tpl: FormTemplate): void {
  editingId.value = tpl.id
  draft.name = tpl.name
  draft.category = tpl.category
  draft.description = tpl.description ?? ''
  draft.defaultGeofenceMeters = tpl.defaultGeofenceMeters || 150
  draft.defaultVerificationMode = String(tpl.defaultVerificationMode || 'MANUAL_REVIEW')
  draft.fields = tpl.fields.map((f) => ({
    ...f,
    options: f.options ? [...f.options] : [],
    visibleWhen: f.visibleWhen
      ? {
          fieldId: f.visibleWhen.fieldId,
          operator: f.visibleWhen.operator || 'EQUALS',
          value: f.visibleWhen.value ?? '',
          values: f.visibleWhen.values ? [...f.visibleWhen.values] : []
        }
      : null
  }))
  editing.value = true
}

function addField(): void {
  let idx = draft.fields.length + 1
  while (draft.fields.some((f) => f.id === `field_${idx}`)) {
    idx += 1
  }
  draft.fields.push({
    id: `field_${idx}`,
    label: `自定义字段 ${idx}`,
    type: 'TEXT',
    required: false,
    placeholder: '',
    options: ['选项一', '选项二'],
    minPhotos: 1,
    maxPhotos: 2,
    cameraOnly: true,
    visibleWhen: null
  })
}

function removeField(idx: number): void {
  const removed = draft.fields[idx]
  draft.fields.splice(idx, 1)
  if (removed?.id) {
    for (const f of draft.fields) {
      if (f.visibleWhen?.fieldId === removed.id) {
        f.visibleWhen = null
      }
    }
  }
}

function getDependencyOptions(currentIdx: number): SelectOption[] {
  const current = draft.fields[currentIdx]
  const preceding: SelectOption[] = []
  const following: SelectOption[] = []
  draft.fields.forEach((f, i) => {
    if (i === currentIdx || (current && f.id === current.id)) return
    const opt: SelectOption = {
      label: `${f.label || f.id} (${f.id})`,
      value: f.id
    }
    if (i < currentIdx) preceding.push(opt)
    else following.push(opt)
  })
  return [...preceding, ...following]
}

function getDependencyField(fieldId?: string | null): FormFieldSpec | undefined {
  if (!fieldId) return undefined
  return draft.fields.find((f) => f.id === fieldId)
}

function getDependencyValueOptions(fieldId?: string | null): SelectOption[] {
  const dep = getDependencyField(fieldId)
  if (!dep?.options || dep.options.length === 0) return []
  return dep.options.map((opt) => ({ label: opt, value: opt }))
}

function enableVisibleWhen(field: FormFieldSpec, idx: number): void {
  const candidates = getDependencyOptions(idx)
  const firstId = candidates.length > 0 ? String(candidates[0].value) : ''
  const dep = getDependencyField(firstId)
  field.visibleWhen = {
    fieldId: firstId,
    operator: 'EQUALS',
    value: dep?.options?.[0] ?? '',
    values: []
  }
}

function clearVisibleWhen(field: FormFieldSpec): void {
  field.visibleWhen = null
}

function handleVisibleWhenOperatorChange(
  field: FormFieldSpec,
  op: VisibleWhenOperator | string
): void {
  if (!field.visibleWhen) return
  field.visibleWhen.operator = op
  if (op === 'NON_EMPTY') {
    field.visibleWhen.value = ''
    field.visibleWhen.values = []
  } else if (op === 'IN') {
    const existing = field.visibleWhen.values ?? []
    if (existing.length === 0 && field.visibleWhen.value) {
      field.visibleWhen.values = field.visibleWhen.value
        .split(/[,，\n]+/)
        .map((s) => s.trim())
        .filter(Boolean)
    }
  }
}

function visibleWhenInToText(field: FormFieldSpec): string {
  const rule = field.visibleWhen
  if (!rule) return ''
  if (Array.isArray(rule.values) && rule.values.length > 0) {
    return rule.values.join('，')
  }
  return rule.value ?? ''
}

function updateVisibleWhenInText(field: FormFieldSpec, raw: string): void {
  if (!field.visibleWhen) return
  const parts = raw
    .split(/[,，\n]+/)
    .map((s) => s.trim())
    .filter(Boolean)
  field.visibleWhen.values = parts
  field.visibleWhen.value = raw
}

function updateVisibleWhenInValues(field: FormFieldSpec, vals: string[]): void {
  if (!field.visibleWhen) return
  field.visibleWhen.values = [...vals]
  field.visibleWhen.value = vals.join(',')
}

function optionsToText(options?: string[]): string {
  return (options ?? []).join('，')
}

function updateFieldOptions(field: FormFieldSpec, raw: string): void {
  field.options = raw
    .split(/[,，\n]+/)
    .map((s) => s.trim())
    .filter(Boolean)
}

async function handleClone(tpl: FormTemplate): Promise<void> {
  try {
    const cloned = await crowdosApi.cloneFormTemplate(tpl.id)
    await store.refreshFormTemplates()
    message.success(`已克隆模板「${cloned.name}」，可自由定制字段`)
    startEdit(cloned)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '克隆模板失败')
  }
}

async function handleDelete(tpl: FormTemplate): Promise<void> {
  try {
    await crowdosApi.deleteFormTemplate(tpl.id)
    await store.refreshFormTemplates()
    message.success(`已删除模板「${tpl.name}」`)
  } catch (err) {
    message.error(err instanceof Error ? err.message : '删除模板失败')
  }
}

async function handleSave(): Promise<void> {
  if (!draft.name.trim()) {
    message.warning('请填写模板名称')
    return
  }
  if (draft.fields.length === 0) {
    message.warning('模板至少需要包含 1 个采集字段')
    return
  }
  saving.value = true
  try {
    const normalizedFields: FormFieldSpec[] = draft.fields.map((f) => {
      const rule = f.visibleWhen
      if (!rule || !rule.fieldId || !rule.fieldId.trim()) {
        return { ...f, visibleWhen: null }
      }
      const op = String(rule.operator || 'EQUALS').toUpperCase()
      if (op === 'NON_EMPTY') {
        return {
          ...f,
          visibleWhen: {
            fieldId: rule.fieldId.trim(),
            operator: 'NON_EMPTY',
            value: null,
            values: []
          }
        }
      }
      if (op === 'IN') {
        const vals =
          Array.isArray(rule.values) && rule.values.length > 0
            ? rule.values.map((v) => v.trim()).filter(Boolean)
            : String(rule.value ?? '')
                .split(/[,，\n]+/)
                .map((v) => v.trim())
                .filter(Boolean)
        return {
          ...f,
          visibleWhen: {
            fieldId: rule.fieldId.trim(),
            operator: 'IN',
            value: vals.join(','),
            values: vals
          }
        }
      }
      return {
        ...f,
        visibleWhen: {
          fieldId: rule.fieldId.trim(),
          operator: op,
          value: rule.value ?? '',
          values: []
        }
      }
    })
    const payload: Partial<FormTemplate> = {
      name: draft.name.trim(),
      category: draft.category,
      description: draft.description.trim(),
      defaultGeofenceMeters: draft.defaultGeofenceMeters,
      defaultVerificationMode: draft.defaultVerificationMode,
      fields: normalizedFields
    }
    if (editingId.value) {
      await crowdosApi.updateFormTemplate(editingId.value, payload)
      message.success('采集表单模板已更新')
    } else {
      await crowdosApi.createFormTemplate(payload)
      message.success('自定义采集表单模板已创建')
    }
    await store.refreshFormTemplates()
    editing.value = false
  } catch (err) {
    message.error(err instanceof Error ? err.message : '保存模板失败')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <NDrawer
    :show="props.show"
    :width="560"
    placement="right"
    @update:show="(v) => emit('update:show', v)"
  >
    <NDrawerContent :title="editing ? '编辑采集表单模板' : '采集表单模板库'" closable>
      <div v-if="!editing" class="space-y-3.5">
        <div class="flex items-center justify-between gap-2">
          <span class="text-xs text-[var(--crowdos-text-muted)]">
            内置 3 套高频行业模板（AI 实景数据 / 设施巡检 / 点位核查），可一键克隆或新建自定义字段
          </span>
          <NButton size="small" type="primary" @click="startNew">
            <template #icon><Plus class="w-3.5 h-3.5" :stroke-width="2" /></template>
            新建模板
          </NButton>
        </div>

        <NEmpty v-if="store.formTemplates.length === 0" description="暂无采集模板" />

        <div v-else class="space-y-3">
          <NCard
            v-for="tpl in store.formTemplates"
            :key="tpl.id"
            size="small"
            class="rounded-2xl border border-[var(--crowdos-border)]"
          >
            <div class="flex items-start justify-between gap-2">
              <div class="min-w-0">
                <div class="flex items-center gap-1.5 flex-wrap">
                  <strong class="text-sm text-[var(--crowdos-text)]">{{ tpl.name }}</strong>
                  <NTag size="tiny" round :type="tpl.builtin ? 'info' : 'success'" :bordered="false">
                    {{ tpl.builtin ? '内置标准模板' : '自定义' }}
                  </NTag>
                  <NTag size="tiny" round :bordered="false">
                    围栏 {{ Math.round(tpl.defaultGeofenceMeters) }}m
                  </NTag>
                </div>
                <p v-if="tpl.description" class="text-xs text-[var(--crowdos-text-muted)] mt-1 mb-2.5">
                  {{ tpl.description }}
                </p>
              </div>
            </div>

            <div class="flex flex-wrap gap-1.5 mb-3">
              <NTag
                v-for="f in tpl.fields"
                :key="f.id"
                size="tiny"
                :type="f.required ? 'warning' : 'default'"
                :bordered="false"
              >
                {{ fieldTypeBadge[f.type] || f.type }} · {{ f.label }}{{ f.required ? '*' : ''
                }}{{ f.type === 'PHOTO' && f.cameraOnly ? ' [实拍]' : ''
                }}{{ f.visibleWhen?.fieldId ? ' [条件显示]' : '' }}
              </NTag>
            </div>

            <NSpace :size="6" justify="end">
              <NButton
                size="tiny"
                type="primary"
                secondary
                @click="
                  () => {
                    emit('select-template', tpl.id)
                    emit('update:show', false)
                  }
                "
              >
                选用此模板
              </NButton>
              <NButton size="tiny" secondary @click="handleClone(tpl)">克隆定制</NButton>
              <NButton v-if="!tpl.builtin" size="tiny" secondary @click="startEdit(tpl)">编辑</NButton>
              <NPopconfirm v-if="!tpl.builtin" @positive-click="handleDelete(tpl)">
                <template #trigger>
                  <NButton size="tiny" type="error" quaternary>删除</NButton>
                </template>
                确定删除自定义模板「{{ tpl.name }}」？
              </NPopconfirm>
            </NSpace>
          </NCard>
        </div>
      </div>

      <!-- Visual Form Schema Builder -->
      <div v-else class="space-y-3.5">
        <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
          <div>
            <div class="text-xs text-[var(--crowdos-text-muted)] mb-1">模板名称 *</div>
            <NInput v-model:value="draft.name" size="small" placeholder="例如：街景招牌采集规范" />
          </div>
          <div>
            <div class="text-xs text-[var(--crowdos-text-muted)] mb-1">行业分类</div>
            <NSelect v-model:value="draft.category" :options="categoryOptions" size="small" />
          </div>
        </div>

        <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
          <div>
            <div class="text-xs text-[var(--crowdos-text-muted)] mb-1">默认电子围栏（米）</div>
            <NInputNumber
              v-model:value="draft.defaultGeofenceMeters"
              :min="10"
              :max="50000"
              :step="10"
              size="small"
              class="w-full"
            />
          </div>
          <div>
            <div class="text-xs text-[var(--crowdos-text-muted)] mb-1">模板说明</div>
            <NInput v-model:value="draft.description" size="small" placeholder="简述采集要求与质检重点" />
          </div>
        </div>

        <div class="flex items-center justify-between pt-2.5 border-t border-[var(--crowdos-border)]">
          <span class="text-xs font-semibold text-[var(--crowdos-text)]">采集字段编排（{{ draft.fields.length }} 项）</span>
          <NButton size="tiny" type="info" secondary @click="addField">
            <template #icon><Plus class="w-3.5 h-3.5" :stroke-width="2" /></template>
            添加字段
          </NButton>
        </div>

        <div class="space-y-2.5">
          <div
            v-for="(field, idx) in draft.fields"
            :key="idx"
            class="p-3 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface-muted)]/60 space-y-2"
          >
            <div class="flex items-center justify-between gap-2">
              <div class="flex items-center gap-2 flex-1 min-w-0">
                <NInput v-model:value="field.label" size="tiny" placeholder="字段显示名称" class="flex-1" />
                <NSelect v-model:value="field.type" :options="fieldTypeOptions" size="tiny" class="w-40" />
              </div>
              <NButton size="tiny" type="error" quaternary @click="removeField(idx)">移除</NButton>
            </div>

            <div class="flex flex-wrap items-center gap-3 text-xs text-[var(--crowdos-text)]">
              <label class="inline-flex items-center gap-1.5">
                <NSwitch v-model:value="field.required" size="small" />
                <span>必填项</span>
              </label>
              <template v-if="field.type === 'PHOTO'">
                <label class="inline-flex items-center gap-1.5">
                  <NSwitch
                    :value="Boolean(field.cameraOnly)"
                    size="small"
                    @update:value="(v) => (field.cameraOnly = v)"
                  />
                  <span>强制实时拍照（防相册旧图）</span>
                </label>
                <div class="inline-flex items-center gap-1">
                  <span>最多</span>
                  <NInputNumber
                    :value="field.maxPhotos ?? 2"
                    :min="1"
                    :max="6"
                    size="tiny"
                    class="w-16"
                    @update:value="(v) => (field.maxPhotos = v ?? 2)"
                  />
                  <span>张</span>
                </div>
              </template>
              <template v-else-if="field.type === 'NUMBER'">
                <NInput
                  :value="field.unit ?? ''"
                  size="tiny"
                  class="w-24"
                  placeholder="单位 如 dB"
                  @update:value="(v) => (field.unit = v)"
                />
              </template>
            </div>

            <div v-if="field.type === 'SINGLE_SELECT' || field.type === 'MULTI_SELECT'">
              <NInput
                :value="optionsToText(field.options)"
                size="tiny"
                placeholder="选项列表，用逗号分隔，例如：正常，轻度异常，严重隐患"
                @update:value="(v) => updateFieldOptions(field, v)"
              />
            </div>
            <div v-else-if="field.type === 'TEXT'">
              <NInput
                :value="field.placeholder ?? ''"
                size="tiny"
                placeholder="输入框提示文案"
                @update:value="(v) => (field.placeholder = v)"
              />
            </div>

            <!-- Conditional Skip Logic (visibleWhen) Editor -->
            <div class="pt-2 border-t border-[var(--crowdos-border)]">
              <div v-if="!field.visibleWhen" class="flex items-center justify-between gap-2">
                <span class="text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">ID: {{ field.id }}</span>
                <NButton
                  size="tiny"
                  quaternary
                  type="info"
                  :disabled="draft.fields.length < 2"
                  @click="enableVisibleWhen(field, idx)"
                >
                  <template #icon><GitBranch class="w-3.5 h-3.5" :stroke-width="1.8" /></template>
                  添加条件显示 (visibleWhen)
                </NButton>
              </div>

              <div
                v-else
                class="p-2.5 rounded-xl bg-[var(--crowdos-accent-soft)] border border-blue-500/25 space-y-2"
              >
                <div class="flex items-center justify-between gap-2">
                  <span class="inline-flex items-center gap-1.5 text-[11px] font-semibold text-[var(--crowdos-accent)]">
                    <GitBranch class="w-3.5 h-3.5" :stroke-width="1.8" />
                    条件显示 (visibleWhen)
                    <span class="font-normal text-[var(--crowdos-text-muted)] crowdos-mono">({{ field.id }})</span>
                  </span>
                  <NButton size="tiny" quaternary type="error" @click="clearVisibleWhen(field)">
                    清除条件
                  </NButton>
                </div>

                <div class="grid grid-cols-1 sm:grid-cols-2 gap-1.5">
                  <NSelect
                    :value="field.visibleWhen.fieldId || null"
                    :options="getDependencyOptions(idx)"
                    size="tiny"
                    placeholder="选择依赖字段"
                    @update:value="
                      (v) => {
                        if (field.visibleWhen) field.visibleWhen.fieldId = String(v ?? '')
                      }
                    "
                  />
                  <NSelect
                    :value="field.visibleWhen.operator || 'EQUALS'"
                    :options="visibleWhenOperatorOptions"
                    size="tiny"
                    @update:value="(v) => handleVisibleWhenOperatorChange(field, v as VisibleWhenOperator)"
                  />
                </div>

                <div v-if="String(field.visibleWhen.operator || '').toUpperCase() !== 'NON_EMPTY'">
                  <template v-if="String(field.visibleWhen.operator || '').toUpperCase() === 'IN'">
                    <NSelect
                      v-if="getDependencyValueOptions(field.visibleWhen.fieldId).length > 0"
                      :value="field.visibleWhen.values ?? []"
                      :options="getDependencyValueOptions(field.visibleWhen.fieldId)"
                      multiple
                      filterable
                      tag
                      size="tiny"
                      placeholder="选择或输入多个触发值"
                      @update:value="(vals) => updateVisibleWhenInValues(field, vals as string[])"
                    />
                    <NInput
                      v-else
                      :value="visibleWhenInToText(field)"
                      size="tiny"
                      placeholder="多个目标值用逗号分隔，例如：异常，严重隐患"
                      @update:value="(v) => updateVisibleWhenInText(field, v)"
                    />
                  </template>

                  <template
                    v-else-if="
                      (String(field.visibleWhen.operator || '').toUpperCase() === 'EQUALS' ||
                        String(field.visibleWhen.operator || '').toUpperCase() === 'NOT_EQUALS') &&
                      getDependencyValueOptions(field.visibleWhen.fieldId).length > 0
                    "
                  >
                    <NSelect
                      :value="field.visibleWhen.value ?? null"
                      :options="getDependencyValueOptions(field.visibleWhen.fieldId)"
                      filterable
                      tag
                      size="tiny"
                      placeholder="选择或输入目标值"
                      @update:value="
                        (v) => {
                          if (field.visibleWhen) field.visibleWhen.value = v == null ? '' : String(v)
                        }
                      "
                    />
                  </template>

                  <template v-else>
                    <NInput
                      :value="field.visibleWhen.value ?? ''"
                      size="tiny"
                      :placeholder="
                        String(field.visibleWhen.operator || '').toUpperCase() === 'GT' ||
                        String(field.visibleWhen.operator || '').toUpperCase() === 'LT'
                          ? '输入数值阈值，例如：65'
                          : '输入目标匹配值，例如：异常'
                      "
                      @update:value="
                        (v) => {
                          if (field.visibleWhen) field.visibleWhen.value = v
                        }
                      "
                    />
                  </template>
                </div>
              </div>
            </div>
          </div>
        </div>

        <NSpace justify="end" class="pt-3 border-t border-[var(--crowdos-border)]">
          <NButton size="small" secondary @click="editing = false">返回列表</NButton>
          <NButton size="small" type="primary" :loading="saving" @click="handleSave">
            保存模板
          </NButton>
        </NSpace>
      </div>
    </NDrawerContent>
  </NDrawer>
</template>
