/**
 * Offline field-submission draft queue backed by IndexedDB (with localStorage fallback)
 * so /worker field collectors never lose photos or form data in dead zones.
 */

export interface OfflineQueuedPhoto {
  fieldId?: string
  fileName: string
  contentType: string
  dataBase64: string
  width: number
  height: number
  sizeBytes: number
  caption?: string
  fileLastModified?: number | null
}

export interface OfflineSubmissionDraft {
  id: string
  taskId: string
  taskTitle: string
  participantId: string
  participantName: string
  photos: OfflineQueuedPhoto[]
  formAnswers?: Record<string, unknown> | null
  numericValue?: number | null
  categoryValue?: string | null
  payload?: string | null
  latitude?: number | null
  longitude?: number | null
  x?: number | null
  y?: number | null
  clientTakenAt?: number | null
  createdAt: number
  retryCount: number
  lastError?: string | null
}

const DB_NAME = 'crowdos-offline-db'
const DB_VERSION = 1
const STORE_NAME = 'pending_submissions'
const FALLBACK_STORAGE_KEY = 'crowdos_offline_submission_queue_v1'

function hasIndexedDb(): boolean {
  return typeof indexedDB !== 'undefined'
}

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION)
    req.onupgradeneeded = () => {
      const db = req.result
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME, { keyPath: 'id' })
      }
    }
    req.onsuccess = () => resolve(req.result)
    req.onerror = () => reject(req.error || new Error('IndexedDB open failed'))
  })
}

function readFallbackList(): OfflineSubmissionDraft[] {
  try {
    const raw = localStorage.getItem(FALLBACK_STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? (parsed as OfflineSubmissionDraft[]) : []
  } catch {
    return []
  }
}

function writeFallbackList(items: OfflineSubmissionDraft[]): void {
  try {
    localStorage.setItem(FALLBACK_STORAGE_KEY, JSON.stringify(items))
  } catch {
    // Ignore quota overflow
  }
}

export async function enqueueOfflineSubmission(
  draft: Omit<OfflineSubmissionDraft, 'id' | 'createdAt' | 'retryCount'>
): Promise<OfflineSubmissionDraft> {
  const entry: OfflineSubmissionDraft = {
    ...draft,
    id: `offline-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
    createdAt: Date.now(),
    retryCount: 0
  }
  if (!hasIndexedDb()) {
    const list = readFallbackList()
    list.push(entry)
    writeFallbackList(list)
    return entry
  }
  try {
    const db = await openDb()
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite')
      tx.objectStore(STORE_NAME).put(entry)
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
    db.close()
    return entry
  } catch {
    const list = readFallbackList()
    list.push(entry)
    writeFallbackList(list)
    return entry
  }
}

export async function listOfflineSubmissions(): Promise<OfflineSubmissionDraft[]> {
  if (!hasIndexedDb()) {
    return readFallbackList().sort((a, b) => a.createdAt - b.createdAt)
  }
  try {
    const db = await openDb()
    const items = await new Promise<OfflineSubmissionDraft[]>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readonly')
      const req = tx.objectStore(STORE_NAME).getAll()
      req.onsuccess = () => resolve((req.result as OfflineSubmissionDraft[]) || [])
      req.onerror = () => reject(req.error)
    })
    db.close()
    return items.sort((a, b) => a.createdAt - b.createdAt)
  } catch {
    return readFallbackList().sort((a, b) => a.createdAt - b.createdAt)
  }
}

export async function updateOfflineSubmission(draft: OfflineSubmissionDraft): Promise<void> {
  if (!hasIndexedDb()) {
    const list = readFallbackList().map((it) => (it.id === draft.id ? draft : it))
    writeFallbackList(list)
    return
  }
  try {
    const db = await openDb()
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite')
      tx.objectStore(STORE_NAME).put(draft)
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
    db.close()
  } catch {
    const list = readFallbackList().map((it) => (it.id === draft.id ? draft : it))
    writeFallbackList(list)
  }
}

export async function removeOfflineSubmission(id: string): Promise<void> {
  if (!hasIndexedDb()) {
    writeFallbackList(readFallbackList().filter((it) => it.id !== id))
    return
  }
  try {
    const db = await openDb()
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite')
      tx.objectStore(STORE_NAME).delete(id)
      tx.oncomplete = () => resolve()
      tx.onerror = () => reject(tx.error)
    })
    db.close()
  } catch {
    writeFallbackList(readFallbackList().filter((it) => it.id !== id))
  }
}
