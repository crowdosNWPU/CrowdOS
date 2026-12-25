import { computed, ref } from 'vue'
import { wgs84ToGcj02 } from '@/utils/geo'

export type LocaleCode = 'zh' | 'en'

const LOCALE_STORAGE_KEY = 'crowdos_locale'

function loadInitialLocale(): LocaleCode {
  if (typeof window === 'undefined') return 'zh'
  try {
    const saved = localStorage.getItem(LOCALE_STORAGE_KEY)
    if (saved === 'zh' || saved === 'en') {
      return saved
    }
  } catch {
    // Ignore storage read errors
  }
  return 'zh'
}

const currentLocale = ref<LocaleCode>(loadInitialLocale())

export function setLocale(next: LocaleCode): void {
  currentLocale.value = next
  if (typeof document !== 'undefined') {
    document.documentElement.lang = next === 'en' ? 'en' : 'zh-CN'
  }
  try {
    localStorage.setItem(LOCALE_STORAGE_KEY, next)
  } catch {
    // Ignore storage write errors
  }
}

export function toggleLocale(): void {
  setLocale(currentLocale.value === 'zh' ? 'en' : 'zh')
}

export function useI18n() {
  const isEn = computed(() => currentLocale.value === 'en')

  function t(zh: string, en: string): string {
    return currentLocale.value === 'en' ? en : zh
  }

  return {
    locale: currentLocale,
    isEn,
    t,
    setLocale,
    toggleLocale
  }
}

export interface SkillMeta {
  key: string
  zh: string
  en: string
  bilingual: string
}

export const SKILL_CATALOG: SkillMeta[] = [
  { key: 'photo', zh: '拍照', en: 'Photo', bilingual: '拍照 photo' },
  { key: 'noise', zh: '噪声', en: 'Noise', bilingual: '噪声 noise' },
  { key: 'air', zh: '空气', en: 'Air', bilingual: '空气 air' },
  { key: 'traffic', zh: '交通', en: 'Traffic', bilingual: '交通 traffic' },
  { key: 'temperature', zh: '温度', en: 'Temp', bilingual: '温度 temp' },
  { key: 'gps', zh: '定位', en: 'GPS', bilingual: '定位 gps' },
  { key: 'camera', zh: '摄像', en: 'Camera', bilingual: '摄像 camera' },
  { key: 'wifi', zh: 'Wi-Fi', en: 'Wi-Fi', bilingual: 'Wi-Fi' }
]

const SKILL_MAP = new Map<string, SkillMeta>(
  SKILL_CATALOG.map((item) => [item.key.toLowerCase(), item])
)

export const PRESET_SKILL_KEYS: string[] = SKILL_CATALOG.map((s) => s.key)

export function formatSkillLabel(skill: string, locale: LocaleCode = currentLocale.value): string {
  const raw = (skill || '').trim()
  if (!raw) return ''
  const meta = SKILL_MAP.get(raw.toLowerCase())
  if (!meta) return raw
  return locale === 'en' ? meta.en : meta.bilingual
}

export interface ExternalNavOption {
  id: 'amap' | 'baidu' | 'apple' | 'google'
  labelZh: string
  labelEn: string
  url: string
}

export function buildExternalNavOptions(lat: number, lng: number, name = '采集目标点'): ExternalNavOption[] {
  const safeName = encodeURIComponent(name.trim() || '采集目标点')
  const [gcjLat, gcjLng] = wgs84ToGcj02(lat, lng)
  const wgsLatStr = lat.toFixed(6)
  const wgsLngStr = lng.toFixed(6)
  const gcjLatStr = gcjLat.toFixed(6)
  const gcjLngStr = gcjLng.toFixed(6)

  return [
    {
      id: 'amap',
      labelZh: '高德地图导航',
      labelEn: 'Amap Navigation',
      url: `https://uri.amap.com/navigation?to=${gcjLngStr},${gcjLatStr},${safeName}&mode=walk&coordinate=gaode&callnative=1`
    },
    {
      id: 'baidu',
      labelZh: '百度地图导航',
      labelEn: 'Baidu Maps',
      url: `https://api.map.baidu.com/direction?destination=latlng:${wgsLatStr},${wgsLngStr}|name:${safeName}&mode=walking&coord_type=wgs84&output=html&src=CrowdOS`
    },
    {
      id: 'apple',
      labelZh: 'Apple 地图',
      labelEn: 'Apple Maps',
      url: `https://maps.apple.com/?daddr=${wgsLatStr},${wgsLngStr}&dirflg=w`
    },
    {
      id: 'google',
      labelZh: 'Google Maps',
      labelEn: 'Google Maps',
      url: `https://www.google.com/maps/dir/?api=1&destination=${wgsLatStr},${wgsLngStr}&travelmode=walking`
    }
  ]
}
