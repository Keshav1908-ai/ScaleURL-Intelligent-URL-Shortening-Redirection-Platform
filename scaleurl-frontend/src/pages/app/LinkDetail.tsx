import { useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { CalendarClock, CircleCheck, ExternalLink, Pencil, Power, PowerOff, QrCode, Trash2 } from 'lucide-react'
import { analyticsApi, linksApi, type Period } from '@/api/endpoints'
import { isApiError } from '@/api/client'
import type { Link as LinkT, RecentClick } from '@/api/types'
import { StatRow, StatTile } from '@/components/charts/StatTile'
import { TrafficChart } from '@/components/charts/TrafficChart'
import { PageHeader } from '@/components/layout/PageHeader'
import { Button } from '@/components/ui/button'
import { CopyButton } from '@/components/ui/copy-button'
import { ConfirmDialog } from '@/components/ui/dialog'
import { EmptyState, ErrorNotice, Panel, PanelHeader, Segmented, Skeleton, StatusPill } from '@/components/ui/misc'
import { BreakdownGrid, capitalize, deviceIcon } from '@/features/analytics/Breakdowns'
import { EditLinkDialog } from '@/features/links/EditLinkDialog'
import { QrDialog } from '@/features/links/QrDialog'
import { useLinkMutations } from '@/features/links/useLinkMutations'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { errorMessage } from '@/lib/errors'
import { countryName, displayUrl, formatDateTime, formatFull, formatRelative } from '@/lib/format'
import { PERIODS } from './Dashboard'

export default function LinkDetail() {
  const { id = '' } = useParams()
  const location = useLocation()
  const justCreated = (location.state as { created?: boolean } | null)?.created
  const [period, setPeriod] = useState<Period>('30d')

  const link = useQuery({ queryKey: ['link', id], queryFn: () => linksApi.get(id) })
  const analytics = useQuery({
    queryKey: ['analytics', 'link', id, period],
    queryFn: () => analyticsApi.link(id, { period }),
    refetchInterval: 20_000,
    enabled: link.isSuccess,
  })
  useDocumentTitle(link.data ? `/${link.data.shortCode}` : 'Link')

  if (link.isError) {
    const notFound = isApiError(link.error) && link.error.status === 404
    return (
      <Panel>
        <EmptyState
          title={notFound ? 'Link not found' : 'This link could not be loaded'}
          action={
            <Button asChild variant="secondary">
              <Link to="/app/links">Back to links</Link>
            </Button>
          }
        >
          {notFound ? 'It may have been deleted, or it belongs to another account.' : errorMessage(link.error)}
        </EmptyState>
      </Panel>
    )
  }

  const a = analytics.data
  const l = link.data

  return (
    <>
      <PageHeader title={l ? <LinkTitle link={l} /> : <Skeleton className="h-8 w-64" />} back={{ to: '/app/links', label: 'Links' }} actions={l && <HeaderActions link={l} />} />

      {justCreated && l && (
        <div className="mb-6 flex items-center gap-3 rounded-panel border border-good/30 bg-good-soft px-4 py-3 text-sm">
          <CircleCheck className="size-5 shrink-0 text-good" aria-hidden />
          <p className="text-ink-2">
            <span className="font-medium text-ink">Your link is live.</span> Share it and clicks will appear below within a few seconds.
          </p>
          <CopyButton value={l.shortUrl} label="Copy link" className="ml-auto" />
        </div>
      )}

      {l && <LinkFacts link={l} />}

      <div className="mt-8 mb-4 flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-lg font-semibold tracking-[-0.02em] text-ink">Performance</h2>
        <Segmented label="Time period" value={period} onChange={setPeriod} options={PERIODS} />
      </div>

      {analytics.isError && <ErrorNotice message={errorMessage(analytics.error)} onRetry={() => analytics.refetch()} />}

      <div className="flex flex-col gap-6">
        <StatRow>
          <StatTile label="Clicks" value={a?.clicks} loading={!a} hint={l && `${formatFull(l.clickCount)} all time`} />
          <StatTile label="Unique visitors" value={a?.uniqueVisitors} loading={!a} hint="Estimated, no IPs stored" />
          <StatTile label="Clicks today" value={a?.todayClicks} loading={!a} live={l?.status === 'ACTIVE'} hint={l?.lastClickedAt ? `Last click ${formatRelative(l.lastClickedAt)}` : 'No clicks yet'} />
          <StatTile label="Average per day" value={a ? a.averageDailyClicks.toFixed(1) : undefined} loading={!a} hint="Over the selected period" />
        </StatRow>

        <Panel>
          <PanelHeader title="Clicks over time" />
          <div className="px-3 pb-4 sm:px-4">
            {a ? <TrafficChart points={a.series} granularity={a.range.granularity} label={`Clicks over time for /${l?.shortCode}`} /> : <Skeleton className="h-[300px] w-full" />}
          </div>
        </Panel>

        <BreakdownGrid
          loading={!a}
          countryHint
          data={{ devices: a?.devices, browsers: a?.browsers, operatingSystems: a?.operatingSystems, countries: a?.countries, referrers: a?.referrers }}
        />

        <RecentClicks clicks={a?.recentClicks} loading={!a} />
      </div>
    </>
  )
}

function LinkTitle({ link }: { link: LinkT }) {
  return (
    <span className="flex flex-wrap items-center gap-3">
      <span className="code-text text-[0.82em] tracking-[-0.04em]">{displayUrl(link.shortUrl)}</span>
      <StatusPill status={link.status} className="text-[13px]" />
    </span>
  )
}

function HeaderActions({ link }: { link: LinkT }) {
  const navigate = useNavigate()
  const { setActive, remove } = useLinkMutations()
  const [qr, setQr] = useState(false)
  const [edit, setEdit] = useState(false)
  const [del, setDel] = useState(false)
  return (
    <>
      <CopyButton value={link.shortUrl} label="Copy" />
      <Button variant="secondary" size="sm" onClick={() => setQr(true)}>
        <QrCode />
        QR
      </Button>
      <Button variant="secondary" size="sm" onClick={() => setEdit(true)}>
        <Pencil />
        Edit
      </Button>
      <Button variant="secondary" size="sm" loading={setActive.isPending} onClick={() => setActive.mutate({ id: link.id, active: !link.active })}>
        {link.active ? <PowerOff /> : <Power />}
        {link.active ? 'Disable' : 'Enable'}
      </Button>
      <Button variant="danger-ghost" size="sm" onClick={() => setDel(true)}>
        <Trash2 />
        Delete
      </Button>
      <QrDialog open={qr} onOpenChange={setQr} url={link.shortUrl} code={link.shortCode} />
      <EditLinkDialog open={edit} onOpenChange={setEdit} link={link} />
      <ConfirmDialog
        open={del}
        onOpenChange={setDel}
        title={`Delete /${link.shortCode}?`}
        description="The short link stops working immediately and its click history is deleted with it. This cannot be undone."
        confirmLabel="Delete link"
        loading={remove.isPending}
        onConfirm={() => remove.mutate(link, { onSuccess: () => navigate('/app/links', { replace: true }) })}
      />
    </>
  )
}

function LinkFacts({ link }: { link: LinkT }) {
  const facts = [
    {
      label: 'Destination',
      value: (
        <a href={link.originalUrl} target="_blank" rel="noreferrer" className="code-text inline-flex max-w-full items-center gap-1.5 text-ink hover:text-primary">
          <span className="truncate">{link.originalUrl}</span>
          <ExternalLink className="size-3.5 shrink-0 text-muted" aria-hidden />
        </a>
      ),
      wide: true,
    },
    { label: 'Title', value: link.title || <span className="text-muted">None</span> },
    { label: 'Created', value: formatDateTime(link.createdAt) },
    {
      label: 'Expires',
      value: link.expiresAt ? (
        <span className="inline-flex items-center gap-1.5">
          <CalendarClock className="size-3.5 text-muted" aria-hidden />
          {formatDateTime(link.expiresAt)}
          <span className="text-muted">({formatRelative(link.expiresAt)})</span>
        </span>
      ) : (
        'Never'
      ),
    },
    { label: 'Alias', value: link.customAlias ? 'Custom' : 'Generated' },
  ]
  return (
    <Panel>
      <dl className="grid gap-x-8 gap-y-4 px-5 py-4 sm:grid-cols-2 lg:grid-cols-4">
        {facts.map((f) => (
          <div key={f.label} className={f.wide ? 'min-w-0 sm:col-span-2 lg:col-span-4' : 'min-w-0'}>
            <dt className="text-[13px] text-muted">{f.label}</dt>
            <dd className="mt-0.5 truncate text-sm text-ink">{f.value}</dd>
          </div>
        ))}
      </dl>
    </Panel>
  )
}

function RecentClicks({ clicks, loading }: { clicks?: RecentClick[]; loading: boolean }) {
  return (
    <Panel className="overflow-hidden">
      <PanelHeader title="Recent clicks" description="The latest 15 visits, newest first" />
      {loading ? (
        <div className="flex flex-col gap-2 px-5 pb-5">
          {Array.from({ length: 4 }, (_, i) => (
            <Skeleton key={i} className="h-8 w-full" />
          ))}
        </div>
      ) : !clicks?.length ? (
        <p className="px-5 pb-8 pt-2 text-sm text-muted">No clicks yet. Open the short link in another tab to see your first one arrive.</p>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[640px] text-sm">
            <thead className="border-y border-line text-left text-[13px] text-muted">
              <tr>
                <th className="px-5 py-2 font-medium">When</th>
                <th className="py-2 font-medium">Device</th>
                <th className="py-2 font-medium">Browser</th>
                <th className="py-2 font-medium">System</th>
                <th className="py-2 font-medium">Country</th>
                <th className="py-2 pr-5 font-medium">Referrer</th>
              </tr>
            </thead>
            <tbody>
              {clicks.map((c, i) => (
                <tr key={`${c.clickedAt}-${i}`} className="border-b border-line last:border-0">
                  <td className="whitespace-nowrap px-5 py-2 text-ink-2" title={new Date(c.clickedAt).toLocaleString()}>
                    {formatRelative(c.clickedAt)}
                  </td>
                  <td className="py-2 text-ink-2">
                    <span className="inline-flex items-center gap-1.5">
                      {deviceIcon(c.deviceType ?? '')}
                      {capitalize(c.deviceType ?? 'Unknown')}
                    </span>
                  </td>
                  <td className="py-2 text-ink-2">{c.browser ?? 'Unknown'}</td>
                  <td className="py-2 text-ink-2">{c.operatingSystem ?? 'Unknown'}</td>
                  <td className="py-2 text-ink-2">{countryName(c.country)}</td>
                  <td className="max-w-48 truncate py-2 pr-5 text-ink-2">{c.referrer ?? <span className="text-muted">Direct</span>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </Panel>
  )
}
