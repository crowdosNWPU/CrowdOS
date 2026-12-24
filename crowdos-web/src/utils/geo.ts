/**
 * Geographic WGS84 calculation utilities and transparent WGS84 <-> GCJ-02 display conversion
 * for domestic Chinese base tiles (e.g. Amap / Gaode).
 *
 * All persisted database coordinates, API payloads, and dataset exports remain strict WGS84 (EPSG:4326).
 */

export type BaseMapId = 'osm' | 'carto-light' | 'carto-dark' | 'amap-road' | 'amap-sat'

export interface BaseMapPreset {
  id: BaseMapId
  label: string
  shortLabel: string
  usesGcj02: boolean
  tileUrl: string
  subdomains?: string
  attribution: string
  maxZoom: number
}

export const BASE_MAP_PRESETS: BaseMapPreset[] = [
  {
    id: 'osm',
    label: 'OpenStreetMap 标准 (WGS84)',
    shortLabel: 'OSM 标准',
    usesGcj02: false,
    tileUrl: 'https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',
    subdomains: 'abc',
    attribution: '&copy; OpenStreetMap contributors',
    maxZoom: 19
  },
  {
    id: 'carto-light',
    label: 'Carto 浅色地图 (WGS84)',
    shortLabel: 'Carto 浅色',
    usesGcj02: false,
    tileUrl: 'https://{s}.basemaps.cartocdn.com/light_all/{z}/{x}/{y}{r}.png',
    subdomains: 'abcd',
    attribution: '&copy; OpenStreetMap &copy; CARTO',
    maxZoom: 19
  },
  {
    id: 'carto-dark',
    label: 'Carto 深色地图 (WGS84)',
    shortLabel: 'Carto 深色',
    usesGcj02: false,
    tileUrl: 'https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png',
    subdomains: 'abcd',
    attribution: '&copy; OpenStreetMap &copy; CARTO',
    maxZoom: 19
  },
  {
    id: 'amap-road',
    label: '高德中文矢量（自动偏移补偿）',
    shortLabel: '高德矢量',
    usesGcj02: true,
    tileUrl: 'https://webrd0{s}.is.autonavi.com/appmaptile?lang=zh_cn&size=1&scale=1&style=8&x={x}&y={y}&z={z}',
    subdomains: '1234',
    attribution: '&copy; 高德地图 (WGS84↔GCJ-02)',
    maxZoom: 18
  },
  {
    id: 'amap-sat',
    label: '高德卫星影像（自动偏移补偿）',
    shortLabel: '高德卫星',
    usesGcj02: true,
    tileUrl: 'https://webst0{s}.is.autonavi.com/appmaptile?style=6&x={x}&y={y}&z={z}',
    subdomains: '1234',
    attribution: '&copy; 高德卫星 (WGS84↔GCJ-02)',
    maxZoom: 18
  }
]

const EARTH_RADIUS_M = 6371000
const PI = Math.PI
const KRASOVSKY_A = 6378245.0
const KRASOVSKY_EE = 0.00669342162296594323

export function isValidLatLng(lat: unknown, lng: unknown): boolean {
  return (
    typeof lat === 'number' &&
    typeof lng === 'number' &&
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    lat >= -90 &&
    lat <= 90 &&
    lng >= -180 &&
    lng <= 180
  )
}

export function haversineMeters(lat1: number, lng1: number, lat2: number, lng2: number): number {
  const dLat = ((lat2 - lat1) * PI) / 180
  const dLng = ((lng2 - lng1) * PI) / 180
  const rLat1 = (lat1 * PI) / 180
  const rLat2 = (lat2 * PI) / 180
  const sinLat = Math.sin(dLat / 2)
  const sinLng = Math.sin(dLng / 2)
  const a = sinLat * sinLat + Math.cos(rLat1) * Math.cos(rLat2) * sinLng * sinLng
  const c = 2 * Math.atan2(Math.sqrt(Math.max(0, Math.min(1, a))), Math.sqrt(Math.max(0, 1 - a)))
  return EARTH_RADIUS_M * c
}

export function formatMeters(meters: number | null | undefined): string {
  if (meters === null || meters === undefined || !Number.isFinite(meters)) return '—'
  if (meters >= 1000) return `${(meters / 1000).toFixed(2)} km`
  return `${Math.round(meters)} m`
}

function outOfChina(lat: number, lng: number): boolean {
  return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
}

function transformLat(x: number, y: number): number {
  let ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
  ret += ((20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0) / 3.0
  ret += ((20.0 * Math.sin(y * PI) + 40.0 * Math.sin((y / 3.0) * PI)) * 2.0) / 3.0
  ret += ((160.0 * Math.sin((y / 12.0) * PI) + 320 * Math.sin((y * PI) / 30.0)) * 2.0) / 3.0
  return ret
}

function transformLng(x: number, y: number): number {
  let ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
  ret += ((20.0 * Math.sin(6.0 * x * PI) + 20.0 * Math.sin(2.0 * x * PI)) * 2.0) / 3.0
  ret += ((20.0 * Math.sin(x * PI) + 40.0 * Math.sin((x / 3.0) * PI)) * 2.0) / 3.0
  ret += ((150.0 * Math.sin((x / 12.0) * PI) + 300.0 * Math.sin((x / 30.0) * PI)) * 2.0) / 3.0
  return ret
}

export function wgs84ToGcj02(lat: number, lng: number): [number, number] {
  if (outOfChina(lat, lng)) return [lat, lng]
  let dLat = transformLat(lng - 105.0, lat - 35.0)
  let dLng = transformLng(lng - 105.0, lat - 35.0)
  const radLat = (lat / 180.0) * PI
  let magic = Math.sin(radLat)
  magic = 1 - KRASOVSKY_EE * magic * magic
  const sqrtMagic = Math.sqrt(magic)
  dLat = (dLat * 180.0) / (((KRASOVSKY_A * (1 - KRASOVSKY_EE)) / (magic * sqrtMagic)) * PI)
  dLng = (dLng * 180.0) / ((KRASOVSKY_A / sqrtMagic) * Math.cos(radLat) * PI)
  return [lat + dLat, lng + dLng]
}

export function gcj02ToWgs84(lat: number, lng: number): [number, number] {
  if (outOfChina(lat, lng)) return [lat, lng]
  const [gLat, gLng] = wgs84ToGcj02(lat, lng)
  return [lat * 2 - gLat, lng * 2 - gLng]
}

export function wgs84ToDisplay(lat: number, lng: number, usesGcj02: boolean): [number, number] {
  return usesGcj02 ? wgs84ToGcj02(lat, lng) : [lat, lng]
}

export function displayToWgs84(lat: number, lng: number, usesGcj02: boolean): [number, number] {
  const [wLat, wLng] = usesGcj02 ? gcj02ToWgs84(lat, lng) : [lat, lng]
  return [Number(wLat.toFixed(6)), Number(wLng.toFixed(6))]
}

/**
 * Parses quick coordinate strings like "34.032, 108.765" or "39.9042 116.4074".
 */
export function parseLatLngText(raw: string): { lat: number; lng: number } | null {
  const parts = raw
    .trim()
    .split(/[\s,，;；]+/)
    .filter(Boolean)
  if (parts.length < 2) return null
  const lat = Number(parts[0])
  const lng = Number(parts[1])
  if (!isValidLatLng(lat, lng)) return null
  return { lat: Number(lat.toFixed(6)), lng: Number(lng.toFixed(6)) }
}

/**
 * Builds external navigation deep-link URLs (Amap, Baidu, Apple Maps, Google Maps)
 * from strict WGS84 coordinates (converting to GCJ-02 for Amap).
 */
export function buildExternalNavLinks(
  lat: number,
  lng: number,
  label = 'CrowdOS 采集点'
): { amap: string; baidu: string; apple: string; google: string } {
  const [gLat, gLng] = wgs84ToGcj02(lat, lng)
  const encLabel = encodeURIComponent(label)
  return {
    amap: `https://uri.amap.com/navigation?to=${gLng.toFixed(6)},${gLat.toFixed(6)},${encLabel}&mode=walk&coordinate=gaode&callnative=1`,
    baidu: `https://api.map.baidu.com/marker?location=${lat.toFixed(6)},${lng.toFixed(6)}&title=${encLabel}&content=${encLabel}&output=html&coord_type=wgs84`,
    apple: `https://maps.apple.com/?daddr=${lat.toFixed(6)},${lng.toFixed(6)}&dirflg=w`,
    google: `https://www.google.com/maps/dir/?api=1&destination=${lat.toFixed(6)},${lng.toFixed(6)}&travelmode=walking`
  }
}
