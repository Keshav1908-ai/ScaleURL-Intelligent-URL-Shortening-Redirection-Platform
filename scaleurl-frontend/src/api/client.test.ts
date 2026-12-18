import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, refreshSession, request, setSession } from './client'
import type { AuthResponse } from './types'

const user = { id: 'u1', name: 'Ada', email: 'ada@example.com', role: 'USER', createdAt: '', preferences: { theme: 'dark', defaultExpiryDays: null, shortCodeLength: 7 } } as const

const session = (token: string): AuthResponse => ({ accessToken: token, tokenType: 'Bearer', expiresIn: 900, user: { ...user } })

const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } })

let fetchMock: ReturnType<typeof vi.fn>

beforeEach(() => {
  fetchMock = vi.fn()
  vi.stubGlobal('fetch', fetchMock)
  setSession(session('old-token'), { broadcast: false })
})

afterEach(() => {
  setSession(null, { broadcast: false })
  vi.unstubAllGlobals()
})

const authHeader = (call: unknown[]) => ((call[1] as RequestInit).headers as Record<string, string>).Authorization

describe('request', () => {
  it('unwraps the data field of the success envelope', async () => {
    fetchMock.mockResolvedValueOnce(json(200, { success: true, data: { hello: 'world' } }))
    await expect(request('/api/v1/x')).resolves.toEqual({ hello: 'world' })
    expect(authHeader(fetchMock.mock.calls[0])).toBe('Bearer old-token')
  })

  it('turns the error envelope into an ApiError with field errors and Retry-After', async () => {
    fetchMock.mockResolvedValueOnce(
      json(429, { success: false, message: 'Too many requests', errorCode: 'RATE_LIMIT_EXCEEDED', fieldErrors: [{ field: 'alias', message: 'bad' }] }, { 'Retry-After': '17' }),
    )
    const err = (await request('/api/v1/x').catch((e) => e)) as ApiError
    expect(err).toBeInstanceOf(ApiError)
    expect(err.status).toBe(429)
    expect(err.code).toBe('RATE_LIMIT_EXCEEDED')
    expect(err.retryAfterSeconds).toBe(17)
    expect(err.fieldMessage('alias')).toBe('bad')
  })

  it('refreshes once on an expired access token and retries with the new token', async () => {
    fetchMock
      .mockResolvedValueOnce(json(401, { success: false, message: 'expired', errorCode: 'TOKEN_EXPIRED' }))
      .mockResolvedValueOnce(json(200, { success: true, data: session('new-token') }))
      .mockResolvedValueOnce(json(200, { success: true, data: 42 }))
    await expect(request('/api/v1/x')).resolves.toBe(42)
    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/auth/refresh')
    expect(authHeader(fetchMock.mock.calls[2])).toBe('Bearer new-token')
  })

  it('shares one refresh between concurrent 401s', async () => {
    let refreshes = 0
    fetchMock.mockImplementation(async (url: string, init: RequestInit) => {
      if (url.endsWith('/auth/refresh')) {
        refreshes++
        await new Promise((r) => setTimeout(r, 10))
        return json(200, { success: true, data: session('new-token') })
      }
      const auth = (init.headers as Record<string, string>).Authorization
      return auth === 'Bearer new-token' ? json(200, { success: true, data: 'ok' }) : json(401, { success: false, message: 'expired', errorCode: 'TOKEN_EXPIRED' })
    })
    const results = await Promise.all([request('/a'), request('/b'), request('/c'), request('/d')])
    expect(results).toEqual(['ok', 'ok', 'ok', 'ok'])
    expect(refreshes).toBe(1)
  })

  it('does not refresh when the 401 is a wrong current password', async () => {
    fetchMock.mockResolvedValueOnce(json(401, { success: false, message: 'Your current password is incorrect', errorCode: 'INVALID_CREDENTIALS' }))
    const err = (await request('/api/v1/account/password', { method: 'POST', body: {} }).catch((e) => e)) as ApiError
    expect(err.code).toBe('INVALID_CREDENTIALS')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('surfaces the original 401 when the refresh cookie is gone', async () => {
    fetchMock
      .mockResolvedValueOnce(json(401, { success: false, message: 'expired', errorCode: 'TOKEN_EXPIRED' }))
      .mockResolvedValueOnce(json(401, { success: false, message: 'Session expired', errorCode: 'SESSION_EXPIRED' }))
    const err = (await request('/api/v1/x').catch((e) => e)) as ApiError
    expect(err.status).toBe(401)
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('reports an unreachable server as a network error', async () => {
    fetchMock.mockRejectedValueOnce(new TypeError('Failed to fetch'))
    const err = (await request('/api/v1/x').catch((e) => e)) as ApiError
    expect(err.code).toBe('NETWORK_ERROR')
  })
})

describe('refreshSession', () => {
  it('retries when another tab rotated the refresh token a moment earlier', async () => {
    fetchMock
      .mockResolvedValueOnce(json(401, { success: false, message: 'rotated', errorCode: 'TOKEN_ROTATED' }))
      .mockResolvedValueOnce(json(200, { success: true, data: session('fresh') }))
    const s = await refreshSession()
    expect(s?.accessToken).toBe('fresh')
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })
})
