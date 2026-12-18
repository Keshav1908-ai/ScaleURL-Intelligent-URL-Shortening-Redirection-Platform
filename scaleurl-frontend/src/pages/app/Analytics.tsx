import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQueries, useQuery } from '@tanstack/react-query'
import { analyticsApi, linksApi, type Dimension, type Period } from '@/api/endpoints'
import { StatRow, StatTile } from '@/components/charts/StatTile'
import { TrafficChart } from '@/components/charts/TrafficChart'
import { PageHeader } from '@/components/layout/PageHeader'
import { NativeSelect } from '@/components/ui/input'
import { ErrorNotice, Panel, PanelHeader, Segmented, Skeleton, StatusPill } from '@/components/ui/misc'
import { BreakdownGrid } from '@/features/analytics/Breakdowns'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { errorMessage } from '@/lib/errors'
import { formatFull, formatPercent, hostOf } from '@/lib/format'

const PERIODS: { value: Period; label: string; compare: string }[] = [
  { value: '24h', label: '24h', compare: 'vs previous 24 hours' },
  { value: '7d', label: '7 days', compare: 'vs previous 7 days' },
  { value: '30d', label: '30 days', compare: 'vs previous 30 days' },
  { value: '90d', label: '90 days', compare: 'vs previous 90 days' },
  { value: '12m', label: '12 months', compare: 'vs previous 12 months' },
]

const DIMENSIONS: Dimension[] = ['devices', 'browsers', 'operating-systems', 'geography', 'referrers']

export default function Analytics() {
  useDocumentTitle('Analytics')
  const [period, setPeriod] = useState<Period>('30d')
  const [urlId, setUrlId] = useState('')
  const compare = PERIODS.find((p) => p.value === period)!.compare
  const scope = { period, urlId: urlId || undefined }

  const linkOptions = useQuery({ queryKey: ['links', 'options'], queryFn: () => linksApi.list({ sort: 'clickCount', direction: 'desc', size: 100 }), staleTime: 60_000 })
  const overview = useQuery({ queryKey: ['analytics', 'overview', period], queryFn: () => analyticsApi.overview({ period }), enabled: !urlId })
  const traffic = useQuery({ queryKey: ['analytics', 'traffic', period, urlId], queryFn: () => analyticsApi.traffic(scope), refetchInterval: 30_000 })
  const top = useQuery({ queryKey: ['analytics', 'top', period, 10], queryFn: () => analyticsApi.topLinks({ period, limit: 10 }) })
  const breakdowns = useQueries({
    queries: DIMENSIONS.map((d) => ({ queryKey: ['analytics', 'breakdown', d, period, urlId], queryFn: () => analyticsApi.breakdown(d, scope) })),
  })
  const [devices, browsers, os, geo, referrers] = breakdowns.map((q) => q.data?.items)
  const breakdownError = breakdowns.find((q) => q.isError)?.error

  const total = traffic.data?.totalClicks
  const uniquePeak = traffic.data?.points.reduce((m, p) => (p.clicks > m.clicks ? p : m), traffic.data.points[0])

  return (
    <>
      <PageHeader
        title="Analytics"
        description="Where your clicks come from, across all links or one at a time."
        actions={
          <>
            <label htmlFor="link-filter" className="sr-only">
              Link
            </label>
            <NativeSelect id="link-filter" value={urlId} onChange={(e) => setUrlId(e.target.value)} className="h-8 w-56 text-[13px]">
              <option value="">All links</option>
              {linkOptions.data?.items.map((l) => (
                <option key={l.id} value={l.id}>
                  /{l.shortCode}
                  {l.title ? `  ${l.title}` : ''}
                </option>
              ))}
            </NativeSelect>
            <Segmented label="Time period" value={period} onChange={setPeriod} options={PERIODS} />
          </>
        }
      />

      <div className="flex flex-col gap-6">
        {!urlId && (
          <StatRow>
            <StatTile label="Clicks" value={overview.data?.clicks.current} change={overview.data?.clicks.changePercent} comparedTo={compare} hint="No earlier data to compare" loading={overview.isLoading} />
            <StatTile label="Unique visitors" value={overview.data?.uniqueVisitors.current} change={overview.data?.uniqueVisitors.changePercent} comparedTo={compare} hint="No earlier data to compare" loading={overview.isLoading} />
            <StatTile label="Average per day" value={overview.data ? overview.data.averageDailyClicks.toFixed(1) : undefined} hint="Clicks per day in this period" loading={overview.isLoading} />
            <StatTile
              label="Busiest period"
              value={uniquePeak && uniquePeak.clicks > 0 ? formatFull(uniquePeak.clicks) : '–'}
              hint={uniquePeak && uniquePeak.clicks > 0 ? new Date(uniquePeak.bucket).toLocaleString(undefined, traffic.data?.range.granularity === 'hour' ? { hour: 'numeric', day: 'numeric', month: 'short' } : { day: 'numeric', month: 'short', year: 'numeric' }) : 'No clicks yet'}
              loading={traffic.isLoading}
            />
          </StatRow>
        )}

        <Panel>
          <PanelHeader title="Clicks over time" description={total !== undefined ? `${formatFull(total)} clicks in this period` : undefined} />
          <div className="px-3 pb-4 sm:px-4">
            {traffic.isError ? (
              <ErrorNotice message={errorMessage(traffic.error)} onRetry={() => traffic.refetch()} />
            ) : traffic.data ? (
              <TrafficChart points={traffic.data.points} granularity={traffic.data.range.granularity} label="Clicks and unique visitors over time" height={300} />
            ) : (
              <Skeleton className="h-[340px] w-full" />
            )}
          </div>
        </Panel>

        {breakdownError && <ErrorNotice message={errorMessage(breakdownError)} />}
        <BreakdownGrid loading={breakdowns.some((q) => q.isLoading)} countryHint data={{ devices, browsers, operatingSystems: os, countries: geo, referrers }} />

        {!urlId && (
          <Panel className="overflow-hidden">
            <PanelHeader title="Top links" description="Ranked by clicks in this period" />
            {top.isLoading ? (
              <div className="px-5 pb-5"><Skeleton className="h-40 w-full" /></div>
            ) : !top.data?.length ? (
              <p className="px-5 pb-8 pt-2 text-sm text-muted">No clicks in this period yet.</p>
            ) : (
              <div className="overflow-x-auto">
                <table className="w-full min-w-[560px] text-sm">
                  <thead className="border-y border-line text-left text-[13px] text-muted">
                    <tr>
                      <th className="w-10 px-5 py-2 font-medium">#</th>
                      <th className="py-2 font-medium">Link</th>
                      <th className="py-2 font-medium">Status</th>
                      <th className="py-2 text-right font-medium">Clicks</th>
                      <th className="py-2 text-right font-medium">Share</th>
                      <th className="py-2 pr-5 text-right font-medium">All time</th>
                    </tr>
                  </thead>
                  <tbody className="tabular">
                    {top.data.map((l, i) => (
                      <tr key={l.id} className="border-b border-line last:border-0 hover:bg-sunken/50">
                        <td className="px-5 py-2.5 text-muted">{i + 1}</td>
                        <td className="max-w-0 py-2.5 pr-4">
                          <Link to={`/app/links/${l.id}`} className="code-text block truncate text-ink hover:text-primary">/{l.shortCode}</Link>
                          <span className="block truncate text-[13px] text-muted">{l.title || hostOf(l.originalUrl)}</span>
                        </td>
                        <td className="py-2.5"><StatusPill status={l.status} /></td>
                        <td className="py-2.5 text-right font-medium text-ink">{formatFull(l.rangeClicks)}</td>
                        <td className="py-2.5 text-right text-muted">{total ? formatPercent(l.rangeClicks / total, 1) : '–'}</td>
                        <td className="py-2.5 pr-5 text-right text-muted">{formatFull(l.totalClicks)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </Panel>
        )}
      </div>
    </>
  )
}
