import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { adminApi } from '@/api/endpoints'
import { StatRow, StatTile } from '@/components/charts/StatTile'
import { TrafficChart } from '@/components/charts/TrafficChart'
import { PageHeader } from '@/components/layout/PageHeader'
import { ErrorNotice, Panel, PanelHeader, Skeleton, StatusPill } from '@/components/ui/misc'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { errorMessage } from '@/lib/errors'
import { formatFull, hostOf } from '@/lib/format'

export default function AdminOverview() {
  useDocumentTitle('Platform')
  const q = useQuery({ queryKey: ['admin', 'overview'], queryFn: adminApi.overview, refetchInterval: 30_000 })
  const o = q.data

  return (
    <>
      <PageHeader title="Platform" description="Every user and link on this ScaleURL instance. Refreshes every 30 seconds." />
      {q.isError && <ErrorNotice message={errorMessage(q.error)} onRetry={() => q.refetch()} />}
      <div className="flex flex-col gap-6">
        <StatRow>
          <StatTile label="Users" value={o?.totalUsers} hint={o && `${formatFull(o.newUsersToday)} joined today (UTC)`} loading={q.isLoading} />
          <StatTile label="Links" value={o?.totalLinks} hint={o && `${formatFull(o.linksCreatedToday)} created today`} loading={q.isLoading} />
          <StatTile label="Redirects today (UTC)" value={o?.redirectsToday} live hint={o && `${formatFull(o.redirectsLast7Days)} in the last 7 days`} loading={q.isLoading} />
          <StatTile label="Signed-in sessions" value={o?.activeSessions} hint="Unexpired refresh sessions" loading={q.isLoading} />
        </StatRow>

        <Panel>
          <PanelHeader title="Redirects, last 30 days" description={o ? `${formatFull(o.totalRedirects)} redirects recorded all time` : undefined} />
          <div className="px-3 pb-4 sm:px-4">
            {o ? <TrafficChart points={o.redirectSeries} granularity="day" clicksOnly label="Platform redirects per day" /> : <Skeleton className="h-[300px] w-full" />}
          </div>
        </Panel>

        <div className="grid gap-6 lg:grid-cols-[1.4fr_1fr]">
          <Panel className="overflow-hidden">
            <PanelHeader title="Most clicked links" description="Last 30 days, all users" />
            {!o ? (
              <div className="px-5 pb-5"><Skeleton className="h-40 w-full" /></div>
            ) : o.topLinks.length === 0 ? (
              <p className="px-5 pb-8 pt-2 text-sm text-muted">No redirects in the last 30 days.</p>
            ) : (
              <ol>
                {o.topLinks.map((l) => (
                  <li key={l.id} className="flex items-center gap-4 border-t border-line px-5 py-2.5">
                    <div className="min-w-0 flex-1">
                      <p className="code-text truncate text-ink">/{l.shortCode}</p>
                      <p className="truncate text-[13px] text-muted">{hostOf(l.originalUrl)}</p>
                    </div>
                    <StatusPill status={l.status} />
                    <p className="tabular w-16 text-right text-sm font-semibold text-ink">{formatFull(l.rangeClicks)}</p>
                  </li>
                ))}
              </ol>
            )}
          </Panel>

          <Panel className="px-5 py-4">
            <h2 className="text-[15px] font-semibold text-ink">Link states</h2>
            {o ? (
              <dl className="mt-3 divide-y divide-line">
                {[
                  { label: 'Active', value: o.activeLinks, dot: 'bg-good', to: '/admin/links?status=active' },
                  { label: 'Expired', value: o.expiredLinks, dot: 'bg-warn', to: '/admin/links?status=expired' },
                  { label: 'Disabled', value: o.disabledLinks, dot: 'bg-muted', to: '/admin/links?status=disabled' },
                ].map((r) => (
                  <div key={r.label} className="flex items-center justify-between py-2.5">
                    <dt className="flex items-center gap-2 text-sm text-ink-2">
                      <span className={`size-2 rounded-full ${r.dot}`} aria-hidden />
                      {r.label}
                    </dt>
                    <dd>
                      <Link to={r.to} className="tabular text-sm font-semibold text-ink hover:text-primary">
                        {formatFull(r.value)}
                      </Link>
                    </dd>
                  </div>
                ))}
              </dl>
            ) : (
              <Skeleton className="mt-3 h-28 w-full" />
            )}
            <div className="mt-4 flex flex-wrap gap-x-4 gap-y-1 border-t border-line pt-3 text-[13px]">
              <Link to="/admin/users" className="font-medium text-primary hover:underline">Manage users</Link>
              <Link to="/admin/system" className="font-medium text-primary hover:underline">System health</Link>
            </div>
          </Panel>
        </div>
      </div>
    </>
  )
}
