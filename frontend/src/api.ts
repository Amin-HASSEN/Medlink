export type Role = 'PATIENT' | 'DOCTOR' | 'ADMIN'

export interface Account {
  id: string
  email: string
  displayName: string
  role: Role
  status: string
  professionalNumber: string | null
}

export interface Session { accessToken: string; account: Account }
export interface Doctor {
  id: string
  name: string
  specialtyId: string
  specialty: string
  clinic: string
  city: string
  bio: string
  listed: boolean
}

export interface Specialty { id: string; name: string }
export interface Slot { id: string; startsAt: string; endsAt: string }
export type AppointmentStatus = 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'COMPLETED' | 'NO_SHOW'
export interface Appointment extends Slot {
  patientId: string
  doctorId: string
  doctorName: string
  slotId: string
  status: AppointmentStatus
  videoAvailable: boolean
}
export interface Notice {
  id: string
  kind: string
  appointmentId: string
  startsAt: string
  createdAt: string
  readAt: string | null
}

export type RecordKind = 'PROFILE' | 'HISTORY' | 'DIAGNOSIS' | 'ALLERGY' | 'PRESCRIPTION'
  | 'CONSULTATION_REPORT' | 'DOCUMENT' | 'HOSPITAL_REFERENCE'
export interface MedicalEntry {
  id: string
  authorId: string
  kind: RecordKind
  title: string
  createdAt: string
  modifiedAt: string
}
export interface MedicalDetail {
  entry: MedicalEntry
  text: string | null
  filename: string | null
  base64: string | null
}
export interface Consent { doctorId: string; expiresAt: string; active: boolean }
export interface Audit {
  id: string
  actorId: string
  actorRole: Role
  patientId: string
  recordId: string | null
  action: string
  occurredAt: string
  purpose: string
  clientIp: string
  correlationId: string
  succeeded: boolean
}

export class ApiError extends Error {
  constructor(public status: number, message: string, public correlation?: string) {
    super(message)
  }
}

let current: Session | null = null
let refreshPending: Promise<Session | null> | null = null
const listeners = new Set<() => void>()
const updates = typeof BroadcastChannel === 'undefined' ? null : new BroadcastChannel('medilink-session')
updates?.addEventListener('message', (event) => {
  if (event.data === 'logout') setSession(null)
})

export function setSession(session: Session | null) {
  current = session
  listeners.forEach((listener) => listener())
}

export const getSession = () => current
export function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

async function sessionLock<T>(action: () => Promise<T>): Promise<T> {
  return navigator.locks ? await navigator.locks.request('medilink-refresh-cookie', action) : action()
}

export function refreshSession(): Promise<Session | null> {
  if (refreshPending) return refreshPending
  refreshPending = sessionLock(async () => {
    const response = await fetch('/api/auth/refresh', { method: 'POST', credentials: 'same-origin' })
    const session = response.ok ? await response.json() as Session : null
    if (session || response.status === 401) setSession(session)
    return session
  }).finally(() => { refreshPending = null })
  return refreshPending
}

export async function logout() {
  await sessionLock(() => api('/api/auth/logout', { method: 'POST' }, false))
  setSession(null)
  updates?.postMessage('logout')
}

export async function api<T>(path: string, init: RequestInit = {}, authenticated = true): Promise<T> {
  const used = authenticated ? current?.accessToken : undefined
  function send(token?: string) {
    const headers = new Headers(init.headers)
    if (init.body) headers.set('Content-Type', 'application/json')
    if (token) headers.set('Authorization', 'Bearer ' + token)
    return fetch(path, { ...init, credentials: 'same-origin', headers })
  }
  let response = await send(used)
  if (response.status === 401 && authenticated) {
    const session = current?.accessToken && current.accessToken !== used ? current : await refreshSession()
    if (session) response = await send(session.accessToken)
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => null) as { detail?: string } | null
    const fallback = response.status === 401 ? 'Veuillez vous reconnecter.'
      : response.status === 403 ? 'Vous ne disposez pas de l’autorisation nécessaire.'
      : response.status === 404 ? 'Cette ressource est introuvable.'
      : 'La requête a échoué. Réessayez dans quelques instants.'
    throw new ApiError(response.status, problem?.detail || fallback, response.headers.get('X-Correlation-ID') || undefined)
  }
  return response.status === 204 || response.status === 202 ? undefined as T : await response.json() as T
}

export const json = (method: string, body: unknown): RequestInit => ({ method, body: JSON.stringify(body) })
