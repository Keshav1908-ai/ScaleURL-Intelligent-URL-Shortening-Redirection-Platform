import { useState } from 'react'
import type { BreakdownItem } from '@/api/types'
import { cn } from '@/lib/cn'
import { formatFull } from '@/lib/format'

/** The API sends share as a percentage (0–100). */
const pct = (share: number) => `${share >= 10 ? Math.round(share) : share.toFixed(1)}%`
import { Tip } from '@/components/ui/misc'

/**
 * Ranked horizontal bars in one colour (the categories are nominal, so no ramp).
 * Past `limit` rows the tail folds into "Other". Value at the bar tip; share and
 * unique visitors in the tooltip.
 */
export function BreakdownBars({
  items,
  limit = 6,
  labelFor = (l) => l,
  iconFor,
  emptyText = 'No clicks in this period yet',
}: {
  items: BreakdownItem[]
  limit?: number
  labelFor?: (label: string) => string
  iconFor?: (label: string) => React.ReactNode
  emptyText?: string
}) {
  const [expanded, setExpanded] = useState(false)
  if (items.length === 0) return <p className="py-8 text-center text-sm text-muted">{emptyText}</p>

  let rows = items
  if (!expanded && items.length > limit) {
    const head = items.slice(0, limit - 1)
    const tail = items.slice(limit - 1)
    rows = [
      ...head,
      {
        label: '__other__',
        clicks: tail.reduce((s, i) => s + i.clicks, 0),
        uniqueVisitors: tail.reduce((s, i) => s + i.uniqueVisitors, 0),
        share: tail.reduce((s, i) => s + i.share, 0),
      },
    ]
  }
  const max = Math.max(...rows.map((r) => r.clicks), 1)

  return (
    <div>
      <ul className="flex flex-col gap-2.5">
        {rows.map((r) => {
          const other = r.label === '__other__'
          const name = other ? `Other (${items.length - limit + 1})` : labelFor(r.label)
          return (
            <li key={r.label}>
              <Tip
                content={
                  <span className="tabular">
                    {name}: {formatFull(r.clicks)} clicks ({pct(r.share)} of total), {formatFull(r.uniqueVisitors)} unique visitors
                  </span>
                }
              >
                <div className="group cursor-default" tabIndex={0} aria-label={`${name}: ${formatFull(r.clicks)} clicks, ${pct(r.share)}`}>
                  <div className="mb-1 flex items-baseline justify-between gap-3 text-[13px]">
                    <span className={cn('flex min-w-0 items-center gap-2 truncate text-ink-2', other && 'text-muted')}>
                      {!other && iconFor?.(r.label)}
                      <span className="truncate">{name}</span>
                    </span>
                    <span className="tabular shrink-0 font-medium text-ink">{formatFull(r.clicks)}</span>
                  </div>
                  <div className="h-1.5 w-full">
                    <div
                      className={cn('h-full rounded-r-[4px] transition-[width] duration-300 group-hover:opacity-80', other ? 'bg-line-strong' : 'bg-[var(--chart-1)]')}
                      style={{ width: `${Math.max(1.5, (r.clicks / max) * 100)}%` }}
                    />
                  </div>
                </div>
              </Tip>
            </li>
          )
        })}
      </ul>
      {items.length > limit && (
        <button onClick={() => setExpanded((v) => !v)} className="mt-3 cursor-pointer text-[13px] font-medium text-primary hover:underline">
          {expanded ? 'Show fewer' : `Show all ${items.length}`}
        </button>
      )}
    </div>
  )
}
