<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { NButton, NModal, NTag, useMessage } from 'naive-ui'
import {
  Check,
  Compass,
  Copy,
  ExternalLink,
  Globe,
  MapPin,
  Navigation
} from 'lucide-vue-next'
import { buildExternalNavOptions, useI18n, type ExternalNavOption } from '@/utils/i18n'
import type { ExternalNavTarget } from './workerUtils'

const props = defineProps<{
  show: boolean
  target: ExternalNavTarget | null
}>()

const emit = defineEmits<{
  (e: 'update:show', value: boolean): void
}>()

const message = useMessage()
const { isEn, t } = useI18n()
const copied = ref(false)
let copyResetTimer: number | null = null

watch(
  () => [props.show, props.target?.lat, props.target?.lng],
  () => {
    copied.value = false
    if (copyResetTimer !== null) {
      window.clearTimeout(copyResetTimer)
      copyResetTimer = null
    }
  }
)

const navOptions = computed<ExternalNavOption[]>(() => {
  if (!props.target) return []
  return buildExternalNavOptions(props.target.lat, props.target.lng, props.target.title)
})

const wgsCoordText = computed<string>(() => {
  if (!props.target) return ''
  return `${props.target.lat.toFixed(6)}, ${props.target.lng.toFixed(6)}`
})

function getProviderMeta(id: ExternalNavOption['id']): {
  badge?: string
  subtitle: string
  accentClass: string
} {
  if (id === 'amap') {
    return {
      badge: 'GCJ-02',
      subtitle: t('自动偏移转换 · 推荐国内步行导航', 'Auto GCJ-02 · Best for China walking'),
      accentClass: 'bg-blue-500/12 text-blue-600 dark:text-blue-400'
    }
  }
  if (id === 'baidu') {
    return {
      badge: 'WGS84',
      subtitle: t('百度步行路线规划', 'Baidu walking directions'),
      accentClass: 'bg-sky-500/12 text-sky-600 dark:text-sky-400'
    }
  }
  if (id === 'apple') {
    return {
      subtitle: t('iOS / macOS 系统原生步行导航', 'Native iOS / macOS walking'),
      accentClass: 'bg-slate-500/12 text-slate-700 dark:text-slate-300'
    }
  }
  return {
    subtitle: t('全球通用 WGS84 步行导航', 'Global WGS84 walking directions'),
    accentClass: 'bg-emerald-500/12 text-emerald-600 dark:text-emerald-400'
  }
}

async function copyWgs84Coords(): Promise<void> {
  if (!wgsCoordText.value) return
  let ok = false
  try {
    if (typeof navigator !== 'undefined' && navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(wgsCoordText.value)
      ok = true
    }
  } catch {
    ok = false
  }
  if (!ok && typeof document !== 'undefined') {
    try {
      const textarea = document.createElement('textarea')
      textarea.value = wgsCoordText.value
      textarea.setAttribute('readonly', 'true')
      textarea.style.position = 'fixed'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.select()
      ok = document.execCommand('copy')
      document.body.removeChild(textarea)
    } catch {
      ok = false
    }
  }

  if (ok) {
    copied.value = true
    message.success(
      t(`已复制 WGS84 坐标：${wgsCoordText.value}`, `Copied WGS84: ${wgsCoordText.value}`)
    )
    if (copyResetTimer !== null) window.clearTimeout(copyResetTimer)
    copyResetTimer = window.setTimeout(() => {
      copied.value = false
      copyResetTimer = null
    }, 2000)
  } else {
    message.warning(
      t(`请手动复制坐标：${wgsCoordText.value}`, `Copy manually: ${wgsCoordText.value}`)
    )
  }
}
</script>

<template>
  <NModal
    :show="show"
    preset="card"
    class="max-w-md w-[94vw] rounded-2xl"
    :bordered="false"
    @update:show="(v) => emit('update:show', v)"
  >
    <template #header>
      <div class="flex items-center gap-2 min-w-0">
        <span
          class="w-8 h-8 rounded-xl bg-[var(--crowdos-accent-soft)] text-[var(--crowdos-accent)] inline-flex items-center justify-center shrink-0"
        >
          <Navigation class="w-4 h-4" :stroke-width="1.9" />
        </span>
        <div class="min-w-0">
          <div class="text-[15px] font-bold text-[var(--crowdos-text)] leading-tight">
            {{ t('选择外部导航应用', 'Turn-by-Turn Navigation') }}
          </div>
          <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate">
            {{ t('一键唤起步行导航前往采集点位', 'Launch walking directions to target point') }}
          </div>
        </div>
      </div>
    </template>

    <div v-if="target" class="space-y-3.5">
      <!-- Destination Summary Card -->
      <div
        class="rounded-2xl p-3 bg-[var(--crowdos-surface-muted)] border border-[var(--crowdos-border)] space-y-1.5"
      >
        <div class="flex items-start justify-between gap-2">
          <div class="text-sm font-semibold text-[var(--crowdos-text)] leading-snug break-words">
            {{ target.title }}
          </div>
          <NTag v-if="target.distanceText" size="tiny" round type="info" :bordered="false" class="shrink-0">
            {{ target.distanceText }}
          </NTag>
        </div>
        <div class="flex items-center gap-1.5 text-[11px] text-[var(--crowdos-text-muted)] crowdos-mono">
          <MapPin class="w-3.5 h-3.5 text-[var(--crowdos-accent)] shrink-0" :stroke-width="1.85" />
          <span>WGS84: {{ wgsCoordText }}</span>
        </div>
      </div>

      <!-- 1-Tap Map Provider Action Rows -->
      <div class="space-y-2">
        <a
          v-for="opt in navOptions"
          :key="opt.id"
          :href="opt.url"
          target="_blank"
          rel="noopener noreferrer"
          class="flex items-center justify-between gap-3 px-3.5 py-3 rounded-2xl border border-[var(--crowdos-border)] bg-[var(--crowdos-surface)] hover:border-blue-500/45 active:scale-[0.99] transition-all no-underline text-inherit"
          @click="emit('update:show', false)"
        >
          <div class="flex items-center gap-3 min-w-0">
            <span
              class="w-9 h-9 rounded-xl inline-flex items-center justify-center shrink-0"
              :class="getProviderMeta(opt.id).accentClass"
            >
              <Navigation v-if="opt.id === 'amap'" class="w-4 h-4" :stroke-width="1.9" />
              <Compass v-else-if="opt.id === 'baidu'" class="w-4 h-4" :stroke-width="1.9" />
              <MapPin v-else-if="opt.id === 'apple'" class="w-4 h-4" :stroke-width="1.9" />
              <Globe v-else class="w-4 h-4" :stroke-width="1.9" />
            </span>
            <div class="min-w-0">
              <div class="flex items-center gap-1.5 flex-wrap">
                <span class="text-sm font-semibold text-[var(--crowdos-text)]">
                  {{ isEn ? opt.labelEn : opt.labelZh }}
                </span>
                <span
                  v-if="getProviderMeta(opt.id).badge"
                  class="px-1.5 py-0.5 rounded-md text-[10px] font-semibold crowdos-mono bg-[var(--crowdos-surface-muted)] text-[var(--crowdos-text-muted)]"
                >
                  {{ getProviderMeta(opt.id).badge }}
                </span>
              </div>
              <div class="text-[11px] text-[var(--crowdos-text-muted)] truncate mt-0.5">
                {{ getProviderMeta(opt.id).subtitle }}
              </div>
            </div>
          </div>

          <ExternalLink class="w-4 h-4 text-[var(--crowdos-text-muted)] shrink-0" :stroke-width="1.85" />
        </a>
      </div>

      <!-- 1-Tap Copy WGS84 Coordinates Fallback -->
      <div class="pt-1 border-t border-[var(--crowdos-border)] flex items-center gap-2">
        <NButton
          size="medium"
          secondary
          :type="copied ? 'success' : 'primary'"
          class="flex-1 font-medium"
          @click="copyWgs84Coords"
        >
          <template #icon>
            <Check v-if="copied" class="w-4 h-4" :stroke-width="2" />
            <Copy v-else class="w-4 h-4" :stroke-width="1.85" />
          </template>
          {{
            copied
              ? t('已复制 WGS84 坐标', 'WGS84 Coordinates Copied')
              : t('复制 WGS84 坐标', 'Copy WGS84 Coordinates')
          }}
        </NButton>
        <NButton size="medium" quaternary @click="emit('update:show', false)">
          {{ t('取消', 'Cancel') }}
        </NButton>
      </div>
    </div>
  </NModal>
</template>
