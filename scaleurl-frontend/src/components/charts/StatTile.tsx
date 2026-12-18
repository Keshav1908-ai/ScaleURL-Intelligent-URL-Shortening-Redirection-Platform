import type { ReactNode } from 'react'
import { ArrowDownRight, ArrowUpRight } from 'lucide-react'
import { Skeleton } from '@/components/ui/misc'
import { cn } from '@/lib/cn'
import { formatChange, formatCount } from '@/lib/format'

/** label, value, optional delta vs a named period. Up is good for every metric shown here. */
export function StatTile({
  label,
  value,
  change,
  comparedTo,
  hint,
  loading,
  className,
  live,
}: {
  label: string
  value: number | string | null | undefined
  change?: number | null
  comparedTo?: string
  hint?: ReactNode
  loading?: boolean
  className?: string
  live?: boolean
}) {
  const delta = formatChange(change)
  const up = (change ?? 0) > 0
  const flat = change === 0
  return (
    <div className={cn('flex min-w-0 flex-col gap-1 px-5 py-4', className)}>
      <p className="flex items-center gap-2 text-[13px] text-muted">
        {live && <span className="live-dot" aria-hidden />}
        {label}
      </p>
      {loading ? (
        <Skeleton className="mt-1 h-8 w-24" />
      ) : (
        <p className="text-[28px] font-semibold leading-tight tracking-[-0.03em] text-ink">{typeof value === 'number' ? formatCount(value) : (value ?? '–')}</p>
      )}
      <div className="min-h-5 text-[13px]">
        {loading ? null : delta ? (
          <span className="flex items-center gap-1 text-muted">
            <span className={cn('inline-flex items-center font-medium', flat ? 'text-muted' : up ? 'text-good' : 'text-bad')}>
              {!flat && (up ? <ArrowUpRight className="size-3.5" aria-hidden /> : <ArrowDownRight className="size-3.5" aria-hidden />)}
              {delta}
            </span>
            {comparedTo}
          </span>
        ) : (
          <span className="text-muted">{hint}</span>
        )}
      </div>
    </div>
  )
}

/** A row of tiles sharing one panel, separated by hairlines instead of separate cards. */
export function StatRow({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <div className={cn('grid grid-cols-2 divide-line rounded-panel border border-line bg-panel lg:grid-cols-4 [&>*]:border-line max-lg:[&>*:nth-child(odd)]:border-r max-lg:[&>*:nth-child(-n+2)]:border-b lg:divide-x', className)}>
      {children}
    </div>
  )
}
