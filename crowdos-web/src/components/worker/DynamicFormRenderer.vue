<script setup lang="ts">
import { reactive, ref, watch } from 'vue'
import { NButton, NInput, NInputNumber, NTag, useMessage } from 'naive-ui'
import type { FormFieldSpec, FormTemplate } from '@/types/crowdos'
import {
  compressImageFile,
  formatPhotoSize,
  type CompressedPhoto,
  type WatermarkOptions
} from './workerUtils'

export interface CapturedFieldPhoto extends CompressedPhoto {
  fieldId: string
  fileLastModified?: number
}

const props = defineProps<{
  template: FormTemplate
  watermark?: WatermarkOptions
}>()

const emit = defineEmits<{
  (e: 'change'): void
}>()

const message = useMessage()
const answers = reactive<Record<string, unknown>>({})
const photosByField = reactive<Record<string, CapturedFieldPhoto[]>>({})
const compressingField = ref<string | null>(null)

function resetFromTemplate(tpl: FormTemplate): void {
  for (const key of Object.keys(answers)) delete answers[key]
  for (const key of Object.keys(photosByField)) delete photosByField[key]
  for (const field of tpl.fields) {
    if (field.type === 'MULTI_SELECT') {
      answers[field.id] = []
    } else if (field.type === 'PHOTO') {
      photosByField[field.id] = []
    } else {
      answers[field.id] = null
    }
  }
}

watch(
  () => props.template,
  (tpl) => {
    if (tpl) resetFromTemplate(tpl)
  },
  { immediate: true }
)

function toggleMultiOption(fieldId: string, option: string): void {
  const current = Array.isArray(answers[fieldId]) ? [...(answers[fieldId] as string[])] : []
  const idx = current.indexOf(option)
  if (idx >= 0) current.splice(idx, 1)
  else current.push(option)
  answers[fieldId] = current
  emit('change')
}

async function handlePhotoSelected(field: FormFieldSpec, event: Event): Promise<void> {
  const input = event.target as HTMLInputElement
  const files = input.files ? Array.from(input.files) : []
  input.value = ''
  if (files.length === 0) return

  const maxP = field.maxPhotos ?? 2
  const bucket = photosByField[field.id] ?? []
  const remaining = Math.max(0, maxP - bucket.length)
  if (remaining === 0) {
    message.warning(`「${field.label}」最多上传 ${maxP} 张照片`)
    return
  }

  compressingField.value = field.id
  try {
    for (const file of files.slice(0, remaining)) {
      const compressed = await compressImageFile(file, props.watermark)
      bucket.push({
        ...compressed,
        fieldId: field.id,
        fileLastModified: file.lastModified || undefined
      })
    }
    photosByField[field.id] = [...bucket]
    emit('change')
  } catch (err) {
    message.error(err instanceof Error ? err.message : '照片压缩失败')
  } finally {
    compressingField.value = null
  }
}

function removePhoto(fieldId: string, idx: number): void {
  const bucket = photosByField[fieldId]
  if (!bucket) return
  bucket.splice(idx, 1)
  emit('change')
}

function validate(): string | null {
  for (const field of props.template.fields) {
    if (field.type === 'PHOTO') {
      const list = photosByField[field.id] ?? []
      const minRequired = field.minPhotos ?? (field.required ? 1 : 0)
      if (list.length < minRequired) {
        return `请至少为「${field.label}」拍摄/上传 ${minRequired} 张照片`
      }
    } else if (field.required) {
      const val = answers[field.id]
      if (field.type === 'MULTI_SELECT') {
        if (!Array.isArray(val) || val.length === 0) {
          return `请至少为「${field.label}」选择 1 个选项`
        }
      } else if (val === null || val === undefined || String(val).trim() === '') {
        return `请填写必填项「${field.label}」`
      }
    }
  }
  return null
}

function getAllPhotos(): CapturedFieldPhoto[] {
  const all: CapturedFieldPhoto[] = []
  for (const field of props.template.fields) {
    if (field.type === 'PHOTO') {
      all.push(...(photosByField[field.id] ?? []))
    }
  }
  return all
}

function getFormAnswers(): Record<string, unknown> {
  const out: Record<string, unknown> = {}
  for (const field of props.template.fields) {
    if (field.type === 'PHOTO') continue
    const val = answers[field.id]
    if (val !== null && val !== undefined && !(Array.isArray(val) && val.length === 0) && String(val).trim() !== '') {
      out[field.id] = val
    }
  }
  return out
}

defineExpose({ validate, getAllPhotos, getFormAnswers })
</script>

<template>
  <div class="space-y-3">
    <div class="flex items-center justify-between gap-2 text-xs">
      <NTag size="small" type="info" round :bordered="false">
        📋 采集规范：{{ template.name }}
      </NTag>
      <span class="text-[11px] text-slate-400">带 * 为必填项</span>
    </div>

    <div
      v-for="field in template.fields"
      :key="field.id"
      class="rounded-xl p-2.5 border border-slate-200/80 dark:border-slate-700/80 bg-white/80 dark:bg-slate-900/50 space-y-2"
    >
      <div class="flex items-center justify-between gap-2">
        <span class="text-xs font-semibold text-slate-800 dark:text-slate-100">
          {{ field.label }}
          <span v-if="field.required" class="text-rose-500 ml-0.5">*</span>
        </span>
        <NTag v-if="field.type === 'PHOTO' && field.cameraOnly" size="tiny" type="warning" :bordered="false">
          强制现场实拍
        </NTag>
      </div>

      <!-- PHOTO -->
      <template v-if="field.type === 'PHOTO'">
        <div class="flex flex-wrap gap-2">
          <div
            v-for="(photo, pIdx) in photosByField[field.id] ?? []"
            :key="pIdx"
            class="relative w-20 h-20 rounded-lg overflow-hidden border border-slate-300 dark:border-slate-600"
          >
            <img :src="photo.dataUrl" :alt="photo.fileName" class="w-full h-full object-cover" />
            <button
              type="button"
              class="absolute top-0.5 right-0.5 w-5 h-5 rounded-full bg-slate-900/80 text-white text-[10px] leading-none"
              @click="removePhoto(field.id, pIdx)"
            >
              ✕
            </button>
            <div class="absolute bottom-0 inset-x-0 bg-slate-900/70 text-[9px] text-white text-center truncate px-1">
              {{ formatPhotoSize(photo) }}
            </div>
          </div>

          <label
            v-if="(photosByField[field.id]?.length ?? 0) < (field.maxPhotos ?? 2)"
            class="w-20 h-20 rounded-lg border-2 border-dashed border-sky-400/70 hover:border-sky-500 flex flex-col items-center justify-center cursor-pointer text-sky-600 dark:text-sky-300 bg-sky-500/5"
          >
            <input
              type="file"
              accept="image/*"
              :capture="field.cameraOnly ? 'environment' : undefined"
              class="hidden"
              @change="(e) => handlePhotoSelected(field, e)"
            />
            <span class="text-lg leading-none">{{ compressingField === field.id ? '⏳' : '📷' }}</span>
            <span class="text-[10px] mt-1">{{ field.cameraOnly ? '拍照' : '添加' }}</span>
          </label>
        </div>
      </template>

      <!-- SINGLE_SELECT -->
      <template v-else-if="field.type === 'SINGLE_SELECT'">
        <div class="flex flex-wrap gap-1.5">
          <NButton
            v-for="opt in field.options ?? []"
            :key="opt"
            size="tiny"
            :type="answers[field.id] === opt ? 'primary' : 'default'"
            :secondary="answers[field.id] !== opt"
            @click="
              () => {
                answers[field.id] = opt
                emit('change')
              }
            "
          >
            {{ opt }}
          </NButton>
        </div>
      </template>

      <!-- MULTI_SELECT -->
      <template v-else-if="field.type === 'MULTI_SELECT'">
        <div class="flex flex-wrap gap-1.5">
          <NButton
            v-for="opt in field.options ?? []"
            :key="opt"
            size="tiny"
            :type="Array.isArray(answers[field.id]) && (answers[field.id] as string[]).includes(opt) ? 'info' : 'default'"
            :secondary="!(Array.isArray(answers[field.id]) && (answers[field.id] as string[]).includes(opt))"
            @click="toggleMultiOption(field.id, opt)"
          >
            {{ opt }}
          </NButton>
        </div>
      </template>

      <!-- NUMBER -->
      <template v-else-if="field.type === 'NUMBER'">
        <div class="flex items-center gap-2">
          <NInputNumber
            :value="(answers[field.id] as number | null) ?? null"
            :min="field.minValue ?? undefined"
            :max="field.maxValue ?? undefined"
            size="small"
            class="flex-1"
            :placeholder="field.placeholder || '输入现场观测数值'"
            @update:value="
              (v) => {
                answers[field.id] = v
                emit('change')
              }
            "
          />
          <span v-if="field.unit" class="text-xs text-slate-500">{{ field.unit }}</span>
        </div>
      </template>

      <!-- TEXT -->
      <template v-else>
        <NInput
          :value="(answers[field.id] as string) ?? ''"
          type="textarea"
          :rows="2"
          size="small"
          :placeholder="field.placeholder || '填写现场文字说明...'"
          @update:value="
            (v) => {
              answers[field.id] = v
              emit('change')
            }
          "
        />
      </template>
    </div>
  </div>
</template>
