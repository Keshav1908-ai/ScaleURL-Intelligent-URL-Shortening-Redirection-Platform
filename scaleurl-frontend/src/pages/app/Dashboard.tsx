import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Link2, MousePointerClick, Plus, Sparkles } from 'lucide-react'
import { analyticsApi, type Period } from '@/api/endpoints'
import type { ActivityItem, AnalyticsOverview, TopLink } from '@/api/types'
import { StatRow, StatTile } from '@/components/charts/StatTile'
import { TrafficChart } from '@/components/charts/TrafficChart'
import { Button } from '@/components/ui/button'
import { EmptyState, ErrorNotice, Panel, PanelHeader, Segmented, Skeleton, StatusPill } from '@/components/ui/misc'
import { PageHeader } from '@/components/layout/PageHeader'
import { useAuth } from '@/features/auth'
import { errorMessage } from '@/lib/errors'
import { formatCount, formatFull, formatRelative, hostOf } from '@/lib/format'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

export const PERIODS: { value: Period; label: string; compare: string }[] = [
  { value: '24h', label: '24h', compare: 'vs previous 24 hours' },
  { value: '7d', label: '7 days', compare: 'vs previous 7 days' },
  { value: '30d', label: '30 days', compare: 'vs previous 30 days' },
  { value: '90d', label: '90 days', compare: 'vs previous 90 days' },
]

export default function Dashboard() {
  useDocumentTitle('Overview')
  const { user } = useAuth()
  const [period, setPeriod] = useState<Period>('30d')
  const compare = PERIODS.find((p) => p.value === period)!.compare

  const overview = useQuery({ queryKey: ['analytics', 'overview', period], queryFn: () => analyticsApi.overview({ period }), refetchInterval: 30_000 })
  const traffic = useQuery({ queryKey: ['analytics', 'traffic', period], queryFn: () => analyticsApi.traffic({ period }), refetchInterval: 30_000 })
  const top = useQuery({ queryKey: ['analytics', 'top', period], queryFn: () => analyticsApi.topLinks({ period, limit: 5 }) })
  const activity = useQuery({ queryKey: ['analytics', 'activity'], queryFn: () => analyticsApi.activity(8), refetchInterval: 20_000 })

  const o = overview.data
  const noLinks = o && o.totalLinks === 0

  return (
    <>
      <PageHeader
        title={`Welcome back, ${user?.name.split(' ')[0] ?? ''}`}
        description="How your links have performed, updated every 30 seconds."
        actions={<Segmented label="Time period" value={period} onChange={setPeriod} options={PERIODS} />}
      />

      {overview.isError && <ErrorNotice message={errorMessage(overview.error)} onRetry={() => overview.refetch()} />}

      {noLinks ? (
        <Panel>
          <EmptyState
            icon={<Sparkles />}
            title="Create your first short link"
            action={
              <Button asChild size="lg">
                <Link to="/app/links/new">
                  <Plus />
                  Create link
                </Link>
              </Button>
            }
          >
            Once people start opening it, clicks, visitors and referrers show up here.
          </EmptyState>
        </Panel>
      ) : (
        <div className="flex flex-col gap-6">
          <StatRow>
            <StatTile label="Clicks" value={o?.clicks.current} change={o?.clicks.changePercent} comparedTo={compare} hint={o && `${formatFull(o.clicks.previous)} in the previous period`} loading={overview.isLoading} />
            <StatTile label="Unique visitors" value={o?.uniqueVisitors.current} change={o?.uniqueVisitors.changePercent} comparedTo={compare} hint="Estimated from anonymous hashes" loading={overview.isLoading} />
            <StatTile label="Links created" value={o?.linksCreated.current} change={o?.linksCreated.changePercent} comparedTo={compare} hint={o && `${formatFull(o.totalLinks)} links in total`} loading={overview.isLoading} />
            <StatTile label="Clicks today" value={o?.todayClicks} live hint={o && `${o.averageDailyClicks.toFixed(1)} per day on average`} loading={overview.isLoading} />
          </StatRow>

          <Panel>
            <PanelHeader title="Traffic" description={traffic.data ? `${formatFull(traffic.data.totalClicks)} clicks across all your links` : 'Clicks across all your links'} />
            <div className="px-3 pb-4 sm:px-4">
              {traffic.isLoading ? (
                <Skeleton className="h-[300px] w-full" />
              ) : traffic.isError ? (
                <ErrorNotice message={errorMessage(traffic.error)} onRetry={() => traffic.refetch()} />
              ) : (
                traffic.data && <TrafficChart points={traffic.data.points} granularity={traffic.data.range.granularity} label="Clicks and unique visitors over time" />
              )}
            </div>
          </Panel>

          <div className="grid gap-6 xl:grid-cols-[1.35fr_1fr]">
            <TopLinksPanel links={top.data} loading={top.isLoading} />
            <ActivityPanel items={activity.data} loading={activity.isLoading} />
          </div>

          {o && <LinkHealth o={o} />}
        </div>
      )}
    </>
  )
}

function TopLinksPanel({ links, loading }: { links?: TopLink[]; loading: boolean }) {
  return (
    <Panel>
      <PanelHeader
        title="Top links"
        description="Most clicked in this period"
        actions={
          <Button asChild variant="ghost" size="sm">
            <Link to="/app/links?sort=clickCount">View all</Link>
          </Button>
        }
      />
      {loading ? (
        <div className="flex flex-col gap-3 px-5 pb-5">
          {Array.from({ length: 4 }, (_, i) => (
            <Skeleton key={i} className="h-10 w-full" />
          ))}
        </div>
      ) : !links?.length ? (
        <p className="px-5 pb-8 pt-4 text-sm text-muted">No clicks in this period yet. Share a link and it will appear here.</p>
      ) : (
        <ol className="pb-2">
          {links.map((l) => (
            <li key={l.id}>
              <Link to={`/app/links/${l.id}`} className="flex items-center gap-4 px-5 py-2.5 hover:bg-sunken/70">
                <div className="min-w-0 flex-1">
                  <p className="flex items-center gap-2">
                    <span className="code-text truncate text-ink">/{l.shortCode}</span>
                    {l.status !== 'ACTIVE' && <StatusPill status={l.status} />}
                  </p>
                  <p className="truncate text-[13px] text-muted">{l.title || hostOf(l.originalUrl)}</p>
                </div>
                <div className="text-right">
                  <p className="tabular text-sm font-semibold text-ink">{formatFull(l.rangeClicks)}</p>
                  <p className="tabular text-xs text-muted">{formatCount(l.totalClicks)} all time</p>
                </div>
              </Link>
            </li>
          ))}
        </ol>
      )}
    </Panel>
  )
}

function ActivityPanel({ items, loading }: { items?: ActivityItem[]; loading: boolean }) {
  return (
    <Panel>
      <PanelHeader title="Recent activity" description="New links and the latest clicks" />
      {loading ? (
        <div className="flex flex-col gap-3 px-5 pb-5">
          {Array.from({ length: 5 }, (_, i) => (
            <Skeleton key={i} className="h-8 w-full" />
          ))}
        </div>
      ) : !items?.length ? (
        <p className="px-5 pb-8 pt-4 text-sm text-muted">Nothing yet.</p>
      ) : (
        <ul className="pb-3">
          {items.map((a, i) => (
            <li key={`${a.type}-${a.linkId}-${a.occurredAt}-${i}`} className="flex gap-3 px-5 py-2">
              <span className={a.type === 'CLICK' ? 'mt-0.5 text-signal' : 'mt-0.5 text-primary'} aria-hidden>
                {a.type === 'CLICK' ? <MousePointerClick className="size-4" /> : <Link2 className="size-4" />}
              </span>
              <div className="min-w-0 flex-1 text-[13px]">
                <p className="text-ink-2">
                  {a.type === 'CLICK' ? 'Click on ' : 'Created '}
                  <Link to={`/app/links/${a.linkId}`} className="code-text text-ink hover:text-primary">
                    /{a.shortCode}
                  </Link>
                </p>
                {a.detail && <p className="truncate text-muted">{a.detail}</p>}
              </div>
              <time dateTime={a.occurredAt} className="shrink-0 text-xs text-muted">
                {formatRelative(a.occurredAt)}
              </time>
            </li>
          ))}
        </ul>
      )}
    </Panel>
  )
}

/** Thin segmented bar: one whole (all links) split by state, status colours with labels. */
function LinkHealth({ o }: { o: AnalyticsOverview }) {
  const total = Math.max(1, o.activeLinks + o.expiredLinks + o.disabledLinks)
  const parts = [
    { label: 'Active', value: o.activeLinks, cls: 'bg-good' },
    { label: 'Expired', value: o.expiredLinks, cls: 'bg-warn' },
    { label: 'Disabled', value: o.disabledLinks, cls: 'bg-muted' },
  ]
  return (
    <Panel className="px-5 py-4">
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 className="text-[15px] font-semibold text-ink">Your links</h2>
        <Link to="/app/links" className="text-[13px] font-medium text-primary hover:underline">
          Manage links
        </Link>
      </div>
      <div className="mt-3 flex h-2 gap-[2px] overflow-hidden rounded-full" role="img" aria-label={parts.map((p) => `${p.label} ${p.value}`).join(', ')}>
        {parts.map((p) => (p.value > 0 ? <div key={p.label} className={p.cls} style={{ width: `${(p.value / total) * 100}%` }} /> : null))}
      </div>
      <ul className="mt-3 flex flex-wrap gap-x-6 gap-y-1 text-[13px] text-ink-2">
        {parts.map((p) => (
          <li key={p.label} className="flex items-center gap-1.5">
            <span className={`size-2 rounded-full ${p.cls}`} aria-hidden />
            {p.label}
            <Link to={`/app/links?status=${p.label.toLowerCase()}`} className="tabular font-semibold text-ink hover:text-primary">
              {formatFull(p.value)}
            </Link>
          </li>
        ))}
      </ul>
    </Panel>
  )
}
