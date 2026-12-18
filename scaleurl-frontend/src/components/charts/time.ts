import type { Granularity } from '@/api/types'

/** Buckets are local date-times without an offset; `new Date()` reads them in the browser zone. */
export const parseBucket = (bucket: string) => new Date(bucket)

export function tickLabel(bucket: string, granularity: Granularity): string {
  const d = parseBucket(bucket)
  switch (granularity) {
    case 'hour':
      return d.toLocaleTimeString(undefined, { hour: 'numeric' })
    case 'month':
      return d.toLocaleDateString(undefined, { month: 'short', year: '2-digit' })
    default:
      return d.toLocaleDateString(undefined, { day: 'numeric', month: 'short' })
  }
}

export function bucketLabel(bucket: string, granularity: Granularity): string {
  const d = parseBucket(bucket)
  switch (granularity) {
    case 'hour':
      return d.toLocaleString(undefined, { weekday: 'short', day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })
    case 'week':
      return `Week of ${d.toLocaleDateString(undefined, { day: 'numeric', month: 'short', year: 'numeric' })}`
    case 'month':
      return d.toLocaleDateString(undefined, { month: 'long', year: 'numeric' })
    default:
      return d.toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })
  }
}

/**
 * Rounds an axis maximum up to a value whose quarters are clean numbers (the chart draws
 * five ticks): 108 -> 120, 450 -> 500, 7 -> 8. Minimum 4.
 */
export function niceMax(max: number): number {
  if (max <= 4) return 4
  const pow = 10 ** Math.floor(Math.log10(max))
  for (const step of [1, 1.2, 1.6, 2, 2.4, 3, 4, 5, 6, 8, 10]) {
    const candidate = step * pow
    if (candidate >= max && Number.isInteger(candidate / 4)) return candidate
  }
  return Math.ceil(max / 4) * 4
}

/** Clean y-axis ticks: full numbers under 10,000, compact above. */
export function axisNumber(n: number): string {
  if (Math.abs(n) < 10_000) return n.toLocaleString()
  return new Intl.NumberFormat(undefined, { notation: 'compact', maximumFractionDigits: 1 }).format(n)
}
