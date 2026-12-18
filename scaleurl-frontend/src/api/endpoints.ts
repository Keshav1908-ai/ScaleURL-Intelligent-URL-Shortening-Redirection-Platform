import { request, requestWithMessage, type Query } from './client'
import type {
  ActivityItem,
  AdminOverview,
  AdminUrl,
  AdminUser,
  AliasAvailability,
  AnalyticsOverview,
  AuditEntry,
  AuthResponse,
  Breakdown,
  BulkDeleteResult,
  ClientConfig,
  Link,
  LinkAnalytics,
  Notification,
  Page,
  PlatformStats,
  Preferences,
  Session,
  SystemHealth,
  TimeSeries,
  TopLink,
  User,
} from './types'

const V1 = '/api/v1'

// ---- auth ----
export const authApi = {
  register: (body: { name: string; email: string; password: string }) =>
    request<AuthResponse>(`${V1}/auth/register`, { method: 'POST', body, credentials: true }),
  login: (body: { email: string; password: string; rememberMe: boolean }) =>
    request<AuthResponse>(`${V1}/auth/login`, { method: 'POST', body, credentials: true }),
  logout: () => request<void>(`${V1}/auth/logout`, { method: 'POST', credentials: true }),
  me: () => request<User>(`${V1}/auth/me`),
  forgotPassword: (email: string) =>
    requestWithMessage<void>(`${V1}/auth/forgot-password`, { method: 'POST', body: { email } }),
  resetPassword: (token: string, password: string) =>
    request<void>(`${V1}/auth/reset-password`, { method: 'POST', body: { token, password } }),
}

// ---- links ----
export interface LinkListParams {
  q?: string
  status?: 'all' | 'active' | 'expired' | 'disabled'
  sort?: 'createdAt' | 'clickCount' | 'expiresAt' | 'title' | 'lastClickedAt'
  direction?: 'asc' | 'desc'
  page?: number
  size?: number
}

export interface CreateLinkBody {
  originalUrl: string
  customAlias?: string | null
  title?: string | null
  expiresAt?: string | null
}

export const linksApi = {
  create: (body: CreateLinkBody) => request<Link>(`${V1}/urls`, { method: 'POST', body }),
  list: (params: LinkListParams) => request<Page<Link>>(`${V1}/urls`, { query: params as Query }),
  get: (id: string) => request<Link>(`${V1}/urls/${id}`),
  update: (id: string, body: { originalUrl: string; title?: string | null; expiresAt?: string | null }) =>
    request<Link>(`${V1}/urls/${id}`, { method: 'PUT', body }),
  setActive: (id: string, active: boolean) =>
    request<Link>(`${V1}/urls/${id}/status`, { method: 'PATCH', body: { active } }),
  remove: (id: string) => request<void>(`${V1}/urls/${id}`, { method: 'DELETE' }),
  bulkDelete: (ids: string[]) => request<BulkDeleteResult>(`${V1}/urls/bulk-delete`, { method: 'POST', body: { ids } }),
  checkAlias: (alias: string, signal?: AbortSignal) =>
    request<AliasAvailability>(`${V1}/urls/check-alias`, { query: { alias }, signal }),
}

// ---- analytics ----
export type Period = '24h' | '7d' | '30d' | '90d' | '12m'

export interface RangeParams {
  period?: Period
  from?: string
  to?: string
  tz?: string
  granularity?: 'hour' | 'day' | 'week' | 'month'
}

export const browserTimeZone = (() => {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC'
  } catch {
    return 'UTC'
  }
})()

const withTz = (p: RangeParams & Query): Query => ({ tz: browserTimeZone, ...p })

export type Dimension = 'devices' | 'browsers' | 'operating-systems' | 'referrers' | 'geography'

export const analyticsApi = {
  overview: (p: RangeParams) => request<AnalyticsOverview>(`${V1}/analytics/overview`, { query: withTz(p as Query) }),
  link: (id: string, p: RangeParams) => request<LinkAnalytics>(`${V1}/analytics/urls/${id}`, { query: withTz(p as Query) }),
  traffic: (p: RangeParams & { urlId?: string }) => request<TimeSeries>(`${V1}/analytics/traffic`, { query: withTz(p as Query) }),
  breakdown: (dimension: Dimension, p: RangeParams & { urlId?: string }) =>
    request<Breakdown>(`${V1}/analytics/${dimension}`, { query: withTz(p as Query) }),
  topLinks: (p: RangeParams & { limit?: number }) => request<TopLink[]>(`${V1}/analytics/top-links`, { query: withTz(p as Query) }),
  activity: (limit = 10) => request<ActivityItem[]>(`${V1}/analytics/activity`, { query: { limit } }),
}

// ---- account ----
export const accountApi = {
  updateProfile: (body: { name: string; email: string; currentPassword?: string }) =>
    request<User>(`${V1}/account/profile`, { method: 'PUT', body }),
  updatePreferences: (body: Preferences) => request<Preferences>(`${V1}/account/preferences`, { method: 'PUT', body }),
  changePassword: (body: { currentPassword: string; newPassword: string }) =>
    request<void>(`${V1}/account/password`, { method: 'POST', body }),
  sessions: () => request<Session[]>(`${V1}/account/sessions`),
  revokeSession: (id: string) => request<void>(`${V1}/account/sessions/${id}`, { method: 'DELETE' }),
  notifications: () => request<Notification[]>(`${V1}/account/notifications`),
}

// ---- public ----
export const publicApi = {
  stats: () => request<PlatformStats>(`${V1}/public/stats`),
  config: () => request<ClientConfig>(`${V1}/public/config`),
}

// ---- admin ----
export const adminApi = {
  overview: () => request<AdminOverview>(`${V1}/admin/overview`),
  users: (p: { q?: string; page?: number; size?: number }) => request<Page<AdminUser>>(`${V1}/admin/users`, { query: p }),
  updateUser: (id: string, body: { enabled?: boolean; role?: 'USER' | 'ADMIN' }) =>
    request<AdminUser>(`${V1}/admin/users/${id}`, { method: 'PATCH', body }),
  urls: (p: LinkListParams) => request<Page<AdminUrl>>(`${V1}/admin/urls`, { query: p as Query }),
  setUrlActive: (id: string, active: boolean) =>
    request<AdminUrl>(`${V1}/admin/urls/${id}/status`, { method: 'PATCH', body: { active } }),
  deleteUrl: (id: string) => request<void>(`${V1}/admin/urls/${id}`, { method: 'DELETE' }),
  systemHealth: () => request<SystemHealth>(`${V1}/admin/system-health`),
  auditLog: (p: { page?: number; size?: number }) => request<Page<AuditEntry>>(`${V1}/admin/audit-log`, { query: p }),
}
