import type { ReactNode } from 'react'
import { useQuery } from '@tanstack/react-query'
import { CircleAlert, CircleCheck, CircleX, RefreshCw } from 'lucide-react'
import { adminApi } from '@/api/endpoints'
import type { ComponentHealth } from '@/api/types'
import { PageHeader } from '@/components/layout/PageHeader'
import { Button } from '@/components/ui/button'
import { ErrorNotice, Panel, PanelHeader, Skeleton } from '@/components/ui/misc'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { cn } from '@/lib/cn'
import { errorMessage } from '@/lib/errors'
import { formatBytes, formatDuration, formatFull, formatPercent, formatRelative } from '@/lib/format'

const policyNames: Record<string, string> = {
  auth: 'Sign-in and registration',
  'create-guest': 'Link creation, guests',
  'create-user': 'Link creation, signed in',
  'check-alias': 'Alias availability checks',
  redirect: 'Redirects',
  api: 'Other API calls',
}

function StatusLine({ status }: { status: string }) {
  const s = status.toUpperCase()
  const ok = s === 'UP'
  const degraded = s === 'DEGRADED'
  return (
    <span className={cn('inline-flex items-center gap-1.5 text-sm font-medium', ok ? 'text-good' : degraded ? 'text-warn' : 'text-bad')}>
      {ok ? <CircleCheck className="size-4" aria-hidden /> : degraded ? <CircleAlert className="size-4" aria-hidden /> : <CircleX className="size-4" aria-hidden />}
      {ok ? 'Healthy' : degraded ? 'Degraded' : 'Down'}
    </span>
  )
}

function Component({ name, health, note }: { name: string; health: ComponentHealth; note: string }) {
  return (
    <Panel className="px-5 py-4">
      <div className="flex items-center justify-between gap-3">
        <h2 className="text-[15px] font-semibold text-ink">{name}</h2>
        <StatusLine status={health.status} />
      </div>
      <p className="mt-1 text-[13px] text-muted">{health.detail ?? note}</p>
      {health.latencyMs !== null && <p className="mt-3 text-sm text-ink-2"><span className="tabular font-semibold text-ink">{health.latencyMs} ms</span> round trip</p>}
    </Panel>
  )
}

function Metric({ label, value, hint }: { label: string; value: ReactNode; hint?: ReactNode }) {
  return (
    <div className="py-2.5">
      <dt className="text-[13px] text-muted">{label}</dt>
      <dd className="tabular text-lg font-semibold text-ink">{value}</dd>
      {hint && <dd className="text-xs text-muted">{hint}</dd>}
    </div>
  )
}

/** Blocked requests per UTC day, as a row of small labelled columns (one series, one colour). */
function BlockedWeek({ days }: { days: Record<string, number> }) {
  const entries = Object.entries(days).sort(([a], [b]) => a.localeCompare(b))
  if (!entries.length) return null
  const total = entries.reduce((s, [, n]) => s + n, 0)
  const max = Math.max(1, ...entries.map(([, n]) => n))
  const label = (iso: string) => new Date(`${iso}T00:00:00Z`).toLocaleDateString(undefined, { weekday: 'short', timeZone: 'UTC' })
  return (
    <div className="border-t border-line px-5 py-4">
      <p className="text-[13px] text-muted">{total === 0 ? 'No requests blocked in the last 7 days.' : `${formatFull(total)} blocked in the last 7 days (UTC)`}</p>
      {total > 0 && (
        <ul className="mt-3 flex h-20 items-end gap-3" aria-label="Blocked requests per day">
          {entries.map(([day, n]) => (
            <li key={day} className="flex flex-1 flex-col items-center gap-1" title={`${day}: ${formatFull(n)} blocked`}>
              <span className="tabular text-[11px] text-ink-2">{n > 0 ? formatFull(n) : ''}</span>
              <span className="w-full max-w-6 rounded-t-[4px] bg-[var(--chart-1)]" style={{ height: `${Math.max(n > 0 ? 6 : 1, (n / max) * 48)}px`, opacity: n > 0 ? 1 : 0.25 }} />
              <span className="text-[11px] text-muted">{label(day)}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  )
}

export default function AdminSystem() {
  useDocumentTitle('System health')
  const q = useQuery({ queryKey: ['admin', 'health'], queryFn: adminApi.systemHealth, refetchInterval: 10_000 })
  const h = q.data

  return (
    <>
      <PageHeader
        title="System health"
        description={h ? `Checked ${formatRelative(h.checkedAt)}, refreshes every 10 seconds. Counters are for this server process since it started.` : 'Live status of the database, cache and request pipeline.'}
        actions={
          <Button variant="secondary" size="sm" onClick={() => q.refetch()} loading={q.isFetching}>
            <RefreshCw />
            Check now
          </Button>
        }
      />
      {q.isError && <ErrorNotice message={errorMessage(q.error)} onRetry={() => q.refetch()} />}
      {!h ? (
        <div className="grid gap-6 md:grid-cols-2">{Array.from({ length: 4 }, (_, i) => <Skeleton key={i} className="h-36 w-full" />)}</div>
      ) : (
        <div className="flex flex-col gap-6">
          <div className="grid gap-6 md:grid-cols-2">
            <Component name="PostgreSQL" health={h.database} note="Source of truth for links, users and clicks." />
            <Component name="Redis" health={h.redis} note="Cache and rate limits. When it is down, redirects fall back to PostgreSQL and rate limits are skipped." />
          </div>

          <div className="grid gap-6 lg:grid-cols-2">
            <Panel>
              <PanelHeader title="Redirect cache" description={h.cache.redisAvailable ? 'Serving from Redis' : 'Redis unavailable, reading from PostgreSQL'} />
              <dl className="grid grid-cols-2 gap-x-6 px-5 pb-4 sm:grid-cols-3">
                <Metric label="Hit ratio" value={h.cache.hitRatio !== null ? formatPercent(h.cache.hitRatio, 1) : '–'} hint="Hits over hits plus misses" />
                <Metric label="Hits" value={formatFull(h.cache.hits)} />
                <Metric label="Misses" value={formatFull(h.cache.misses)} />
                <Metric label="Unknown codes served from cache" value={formatFull(h.cache.negativeHits)} />
                <Metric label="Cache errors" value={formatFull(h.cache.errors)} />
              </dl>
            </Panel>
            <Panel>
              <PanelHeader title="Click recording" description="Clicks are queued in memory and written to PostgreSQL in batches." />
              <dl className="grid grid-cols-2 gap-x-6 px-5 pb-4 sm:grid-cols-3">
                <Metric label="Waiting in queue" value={formatFull(h.clickPipeline.queued)} />
                <Metric label="Recorded" value={formatFull(h.clickPipeline.recorded)} />
                <Metric label="Repeat clicks skipped" value={formatFull(h.clickPipeline.deduplicated)} hint="Same visitor within seconds" />
                <Metric label="Dropped, queue full" value={formatFull(h.clickPipeline.dropped)} />
                <Metric label="Failed writes" value={formatFull(h.clickPipeline.failed)} />
              </dl>
            </Panel>
          </div>

          <Panel className="overflow-hidden">
            <PanelHeader title="Rate limits" description={`${formatFull(h.rateLimits.blockedToday)} requests blocked today (UTC)`} />
            <div className="overflow-x-auto">
              <table className="w-full min-w-[560px] text-sm">
                <thead className="border-y border-line text-left text-[13px] text-muted">
                  <tr>
                    <th className="px-5 py-2 font-medium">Applies to</th>
                    <th className="py-2 text-right font-medium">Allowed</th>
                    <th className="py-2 pr-5 text-right font-medium">Blocked today</th>
                  </tr>
                </thead>
                <tbody className="tabular">
                  {Object.entries(h.rateLimits.policies).map(([name, p]) => (
                    <tr key={name} className="border-b border-line last:border-0">
                      <td className="px-5 py-2.5 text-ink-2">{policyNames[name] ?? name}</td>
                      <td className="py-2.5 text-right text-ink">
                        {formatFull(p.limit)} per {p.windowSeconds >= 60 ? `${p.windowSeconds / 60} min` : `${p.windowSeconds} s`}
                      </td>
                      <td className={cn('py-2.5 pr-5 text-right', p.blockedToday > 0 ? 'font-semibold text-warn' : 'text-muted')}>{formatFull(p.blockedToday)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <BlockedWeek days={h.rateLimits.blockedLast7Days} />
          </Panel>

          <Panel>
            <PanelHeader title="Application server" />
            <dl className="grid grid-cols-2 gap-x-6 px-5 pb-4 sm:grid-cols-4">
              <Metric label="Uptime" value={formatDuration(h.jvm.uptimeSeconds)} />
              <Metric label="Memory in use" value={formatBytes(h.jvm.heapUsedBytes)} hint={`of ${formatBytes(h.jvm.heapMaxBytes)} maximum`} />
              <Metric label="Threads" value={formatFull(h.jvm.liveThreads)} />
              <Metric label="CPU cores" value={formatFull(h.jvm.availableProcessors)} />
              {typeof h.http.totalRequests === 'number' && <Metric label="HTTP requests served" value={formatFull(h.http.totalRequests)} />}
              {typeof h.http.serverErrors === 'number' && <Metric label="Server errors (5xx)" value={formatFull(h.http.serverErrors)} />}
            </dl>
          </Panel>
        </div>
      )}
    </>
  )
}
