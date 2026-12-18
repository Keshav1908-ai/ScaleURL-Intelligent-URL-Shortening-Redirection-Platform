// Mirrors the backend DTOs in com.scaleurl.dto.response. Instants arrive as ISO-8601 strings.

export type Role = 'USER' | 'ADMIN'
export type LinkStatus = 'ACTIVE' | 'EXPIRED' | 'DISABLED'
export type ThemePreference = 'light' | 'dark' | 'system'

export interface ApiEnvelope<T> {
  success: boolean
  data?: T
  message?: string
  timestamp: string
}

export interface FieldError {
  field: string
  message: string
}

export interface ErrorEnvelope {
  success: false
  message: string
  errorCode: string
  timestamp: string
  path?: string
  fieldErrors?: FieldError[]
}

export interface Preferences {
  theme: ThemePreference
  defaultExpiryDays: number | null
  shortCodeLength: number
}

export interface User {
  id: string
  name: string
  email: string
  role: Role
  createdAt: string
  preferences: Preferences
}

export interface AuthResponse {
  accessToken: string
  tokenType: string
  expiresIn: number
  user: User
}

export interface Session {
  id: string
  device: string
  signedInAt: string
  lastActiveAt: string
  expiresAt: string
  rememberMe: boolean
  current: boolean
}

export interface Link {
  id: string
  shortCode: string
  shortUrl: string
  originalUrl: string
  title: string | null
  customAlias: boolean
  status: LinkStatus
  active: boolean
  expiresAt: string | null
  clickCount: number
  lastClickedAt: string | null
  createdAt: string
  updatedAt: string
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  totalItems: number
  totalPages: number
  hasNext: boolean
  hasPrevious: boolean
}

export interface AliasAvailability {
  alias: string
  available: boolean
  reason: string | null
}

export interface BulkDeleteResult {
  requested: number
  deleted: number
}

export interface Notification {
  id: string
  type: 'EXPIRING_SOON' | 'EXPIRED'
  title: string
  message: string
  linkId: string
  occurredAt: string
}

export type Granularity = 'hour' | 'day' | 'week' | 'month'

export interface Range {
  from: string
  to: string
  timeZone: string
  granularity: Granularity
}

export interface Trend {
  current: number
  previous: number
  changePercent: number | null
}

export interface AnalyticsOverview {
  range: Range
  totalLinks: number
  activeLinks: number
  expiredLinks: number
  disabledLinks: number
  totalClicks: number
  clicks: Trend
  uniqueVisitors: Trend
  linksCreated: Trend
  todayClicks: number
  averageDailyClicks: number
}

export interface SeriesPoint {
  /** Local date-time of the bucket start in the requested time zone (no offset). */
  bucket: string
  clicks: number
  uniqueVisitors: number
}

export interface TimeSeries {
  range: Range
  points: SeriesPoint[]
  totalClicks: number
}

export interface BreakdownItem {
  label: string
  clicks: number
  uniqueVisitors: number
  share: number
}

export interface Breakdown {
  range: Range
  dimension: string
  items: BreakdownItem[]
  totalClicks: number
}

export interface TopLink {
  id: string
  shortCode: string
  shortUrl: string
  title: string | null
  originalUrl: string
  status: LinkStatus
  createdAt: string
  totalClicks: number
  rangeClicks: number
}

export interface RecentClick {
  clickedAt: string
  linkId: string
  shortCode: string
  title: string | null
  country: string | null
  deviceType: string | null
  browser: string | null
  operatingSystem: string | null
  referrer: string | null
}

export interface ActivityItem {
  type: 'LINK_CREATED' | 'CLICK'
  occurredAt: string
  linkId: string
  shortCode: string
  title: string | null
  detail: string | null
}

export interface LinkAnalytics {
  link: Link
  range: Range
  clicks: number
  uniqueVisitors: number
  todayClicks: number
  averageDailyClicks: number
  series: SeriesPoint[]
  devices: BreakdownItem[]
  browsers: BreakdownItem[]
  operatingSystems: BreakdownItem[]
  countries: BreakdownItem[]
  referrers: BreakdownItem[]
  recentClicks: RecentClick[]
}

export interface PlatformStats {
  totalLinks: number
  totalRedirects: number
  totalUsers: number
  redirectsLast24h: number
}

export interface ClientConfig {
  shortBaseUrl: string
  aliasMinLength: number
  aliasMaxLength: number
  reservedAliases: string[]
  guestShorteningEnabled: boolean
  guestMaxExpiryDays: number
  urlMaxLength: number
  defaultCodeLength: number
  minCodeLength: number
  maxCodeLength: number
}

// ---- admin ----

export interface AdminOverview {
  totalUsers: number
  newUsersToday: number
  totalLinks: number
  activeLinks: number
  expiredLinks: number
  disabledLinks: number
  linksCreatedToday: number
  totalRedirects: number
  redirectsToday: number
  redirectsLast7Days: number
  activeSessions: number
  redirectSeries: SeriesPoint[]
  topLinks: TopLink[]
}

export interface AdminUser {
  id: string
  name: string
  email: string
  role: Role
  enabled: boolean
  createdAt: string
  linkCount: number
}

export interface AdminUrl {
  link: Link
  ownerId: string | null
  ownerEmail: string | null
}

export interface ComponentHealth {
  status: string
  latencyMs: number | null
  detail: string | null
}

export interface SystemHealth {
  status: string
  checkedAt: string
  database: ComponentHealth
  redis: ComponentHealth
  cache: {
    hits: number
    misses: number
    negativeHits: number
    errors: number
    hitRatio: number | null
    redisAvailable: boolean
  }
  rateLimits: {
    policies: Record<string, { limit: number; windowSeconds: number; blockedToday: number }>
    blockedLast7Days: Record<string, number>
    blockedToday: number
  }
  clickPipeline: { queued: number; recorded: number; dropped: number; deduplicated: number; failed: number }
  jvm: { heapUsedBytes: number; heapMaxBytes: number; availableProcessors: number; liveThreads: number; uptimeSeconds: number }
  http: Record<string, unknown>
}

export interface AuditEntry {
  id: string
  actorId: string | null
  action: string
  targetType: string | null
  targetId: string | null
  details: string | null
  createdAt: string
}
