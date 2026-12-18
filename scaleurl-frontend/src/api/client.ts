import type { ApiEnvelope, AuthResponse, ErrorEnvelope, FieldError } from './types'

/**
 * HTTP client for the ScaleURL API.
 *
 * - The access token lives only in memory (never localStorage) so XSS cannot lift a
 *   long-lived credential; the refresh token is an HttpOnly cookie scoped to /api/v1/auth.
 * - A 401 on an authenticated call triggers exactly one refresh, shared by every caller in
 *   this tab (promise) and serialised across tabs (Web Locks), then the request is retried.
 *   Serialising matters: the backend rotates refresh tokens and treats reuse as theft.
 */

const BASE = (import.meta.env.VITE_API_BASE_URL as string | undefined)?.replace(/\/$/, '') ?? ''

export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fieldErrors: FieldError[]
  readonly retryAfterSeconds: number | null

  constructor(status: number, code: string, message: string, fieldErrors: FieldError[] = [], retryAfter: number | null = null) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
    this.retryAfterSeconds = retryAfter
  }

  fieldMessage(field: string): string | undefined {
    return this.fieldErrors.find((f) => f.field === field)?.message
  }
}

export const isApiError = (e: unknown): e is ApiError => e instanceof ApiError

// ---------------------------------------------------------------------------
// token state

type SessionListener = (session: AuthResponse | null) => void

let accessToken: string | null = null
let refreshTimer: ReturnType<typeof setTimeout> | undefined
let inflightRefresh: Promise<AuthResponse | null> | null = null
const listeners = new Set<SessionListener>()
const channel = typeof BroadcastChannel !== 'undefined' ? new BroadcastChannel('scaleurl.auth') : null

export function onSessionChange(listener: SessionListener): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

function emit(session: AuthResponse | null) {
  listeners.forEach((l) => l(session))
}

export function setSession(session: AuthResponse | null, { broadcast = true } = {}) {
  accessToken = session?.accessToken ?? null
  clearTimeout(refreshTimer)
  if (session) {
    // Refresh a minute before expiry so active users never see a 401 round-trip.
    const delay = Math.max(10, session.expiresIn - 60) * 1000
    refreshTimer = setTimeout(() => void refreshSession().catch(() => undefined), delay)
  }
  emit(session)
  if (broadcast && !session) channel?.postMessage({ type: 'signed-out' })
}

channel?.addEventListener('message', (event: MessageEvent<{ type: string }>) => {
  if (event.data?.type === 'signed-out') setSession(null, { broadcast: false })
  if (event.data?.type === 'signed-in') void refreshSession().catch(() => undefined)
})

export function announceSignIn() {
  channel?.postMessage({ type: 'signed-in' })
}

export const hasAccessToken = () => accessToken !== null

// ---------------------------------------------------------------------------
// refresh

async function postRefresh(): Promise<Response> {
  return fetch(`${BASE}/api/v1/auth/refresh`, {
    method: 'POST',
    credentials: 'include',
    headers: { Accept: 'application/json' },
  })
}

async function doRefresh(): Promise<AuthResponse | null> {
  for (let attempt = 0; attempt < 3; attempt++) {
    const res = await postRefresh()
    if (res.ok) {
      const body = (await res.json()) as ApiEnvelope<AuthResponse>
      return body.data ?? null
    }
    if (res.status === 401) {
      const err = (await res.json().catch(() => null)) as ErrorEnvelope | null
      // Another tab rotated the cookie a moment ago; the browser now holds the new one.
      if (err?.errorCode === 'TOKEN_ROTATED') {
        await new Promise((r) => setTimeout(r, 150 * (attempt + 1)))
        continue
      }
      return null
    }
    if (res.status >= 500 || res.status === 429) {
      throw await toApiError(res)
    }
    return null
  }
  return null
}

/** Refreshes the session; resolves to null when there is no valid refresh cookie. */
export function refreshSession(): Promise<AuthResponse | null> {
  if (!inflightRefresh) {
    const run = async () => {
      const locks = (navigator as Navigator & { locks?: LockManager }).locks
      const result = locks ? await locks.request('scaleurl.refresh', () => doRefresh()) : await doRefresh()
      setSession(result, { broadcast: false })
      return result
    }
    inflightRefresh = run().finally(() => {
      inflightRefresh = null
    })
  }
  return inflightRefresh
}

// ---------------------------------------------------------------------------
// requests

export type Query = Record<string, string | number | boolean | null | undefined>

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  body?: unknown
  query?: Query
  signal?: AbortSignal
  /** Send cookies (only the auth endpoints need them). */
  credentials?: boolean
}

function buildUrl(path: string, query?: Query) {
  const url = `${BASE}${path}`
  if (!query) return url
  const params = new URLSearchParams()
  for (const [k, v] of Object.entries(query)) {
    if (v !== undefined && v !== null && v !== '') params.set(k, String(v))
  }
  const qs = params.toString()
  return qs ? `${url}?${qs}` : url
}

async function toApiError(res: Response): Promise<ApiError> {
  const retryAfter = Number(res.headers.get('Retry-After')) || null
  let body: Partial<ErrorEnvelope> | null = null
  try {
    body = (await res.json()) as ErrorEnvelope
  } catch {
    /* non-JSON body (proxy error, HTML) */
  }
  const fallback =
    res.status === 502 || res.status === 504
      ? 'The ScaleURL server is not reachable. Check that the backend is running.'
      : `Request failed with status ${res.status}`
  return new ApiError(res.status, body?.errorCode ?? 'HTTP_' + res.status, body?.message ?? fallback, body?.fieldErrors ?? [], retryAfter)
}

async function send(path: string, opts: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' }
  if (opts.body !== undefined) headers['Content-Type'] = 'application/json'
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`
  try {
    return await fetch(buildUrl(path, opts.query), {
      method: opts.method ?? 'GET',
      headers,
      body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined,
      credentials: opts.credentials ? 'include' : 'same-origin',
      signal: opts.signal,
    })
  } catch (e) {
    if ((e as Error).name === 'AbortError') throw e
    throw new ApiError(0, 'NETWORK_ERROR', 'Could not reach ScaleURL. Check your connection and try again.')
  }
}

export async function request<T>(path: string, opts: RequestOptions = {}): Promise<T> {
  const hadToken = accessToken !== null
  let res = await send(path, opts)
  if (res.status === 401 && hadToken) {
    // A wrong *current password* is also a 401; only token problems warrant a refresh.
    const code = ((await res.clone().json().catch(() => null)) as Partial<ErrorEnvelope> | null)?.errorCode
    if (code !== 'INVALID_CREDENTIALS') {
      const refreshed = await refreshSession().catch(() => null)
      if (refreshed) res = await send(path, opts)
    }
  }
  if (!res.ok) throw await toApiError(res)
  if (res.status === 204) return undefined as T
  const body = (await res.json()) as ApiEnvelope<T>
  return body.data as T
}

/** Like {@link request} but also returns the envelope's message. */
export async function requestWithMessage<T>(path: string, opts: RequestOptions = {}): Promise<{ data: T; message?: string }> {
  const res = await send(path, opts)
  if (!res.ok) throw await toApiError(res)
  const body = (await res.json()) as ApiEnvelope<T>
  return { data: body.data as T, message: body.message }
}
