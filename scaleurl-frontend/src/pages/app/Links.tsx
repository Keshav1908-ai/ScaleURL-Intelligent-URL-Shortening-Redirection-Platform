import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ArrowDown, ArrowUp, Link2, Plus, Search, Trash2, X } from 'lucide-react'
import { linksApi, type LinkListParams } from '@/api/endpoints'
import type { Link as LinkT } from '@/api/types'
import { PageHeader } from '@/components/layout/PageHeader'
import { Button } from '@/components/ui/button'
import { CopyButton } from '@/components/ui/copy-button'
import { ConfirmDialog } from '@/components/ui/dialog'
import { Input, NativeSelect } from '@/components/ui/input'
import { Checkbox, EmptyState, ErrorNotice, Panel, Segmented, Skeleton, StatusPill, Tip } from '@/components/ui/misc'
import { Pagination } from '@/components/ui/pagination'
import { LinkActionsMenu } from '@/features/links/LinkActionsMenu'
import { useLinkMutations } from '@/features/links/useLinkMutations'
import { useDebounced } from '@/hooks/useDebounced'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { cn } from '@/lib/cn'
import { errorMessage } from '@/lib/errors'
import { displayUrl, formatDate, formatFull, formatRelative } from '@/lib/format'

type Status = NonNullable<LinkListParams['status']>
type Sort = NonNullable<LinkListParams['sort']>

const SORTS: { value: Sort; label: string }[] = [
  { value: 'createdAt', label: 'Date created' },
  { value: 'clickCount', label: 'Clicks' },
  { value: 'lastClickedAt', label: 'Last clicked' },
  { value: 'expiresAt', label: 'Expiry date' },
  { value: 'title', label: 'Title' },
]

const PAGE_SIZE = 15

export default function Links() {
  useDocumentTitle('Links')
  const [params, setParams] = useSearchParams()
  const status = (params.get('status') as Status) || 'all'
  const sort = (params.get('sort') as Sort) || 'createdAt'
  const direction = (params.get('direction') as 'asc' | 'desc') || 'desc'
  const page = Math.max(0, Number(params.get('page') ?? 0) || 0)
  const [search, setSearch] = useState(params.get('q') ?? '')
  const q = useDebounced(search.trim(), 300)

  const update = (patch: Record<string, string | null>) => {
    const next = new URLSearchParams(params)
    for (const [k, v] of Object.entries(patch)) {
      if (v === null || v === '') next.delete(k)
      else next.set(k, v)
    }
    if (!('page' in patch)) next.delete('page')
    setParams(next, { replace: true })
  }

  useEffect(() => {
    if ((params.get('q') ?? '') !== q) update({ q: q || null })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [q])

  const query = useQuery({
    queryKey: ['links', { q, status, sort, direction, page }],
    queryFn: () => linksApi.list({ q: q || undefined, status, sort, direction, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  })

  const [selected, setSelected] = useState<Set<string>>(new Set())
  const [confirmBulk, setConfirmBulk] = useState(false)
  const { bulkDelete } = useLinkMutations()
  const items = query.data?.items ?? []
  useEffect(() => setSelected(new Set()), [q, status, sort, direction, page])

  const allSelected = items.length > 0 && items.every((l) => selected.has(l.id))
  const someSelected = items.some((l) => selected.has(l.id))
  const toggleAll = () => setSelected(allSelected ? new Set() : new Set(items.map((l) => l.id)))
  const toggle = (id: string) =>
    setSelected((s) => {
      const n = new Set(s)
      if (n.has(id)) n.delete(id)
      else n.add(id)
      return n
    })

  const filtered = q || status !== 'all'
  const empty = query.isSuccess && query.data.totalItems === 0

  return (
    <>
      <PageHeader
        title="Links"
        description={query.data ? `${formatFull(query.data.totalItems)} ${filtered ? 'matching' : 'in total'}` : 'Every link you have created'}
        actions={
          <Button asChild>
            <Link to="/app/links/new">
              <Plus />
              New link
            </Link>
          </Button>
        }
      />

      <div className="mb-4 flex flex-wrap items-center gap-3">
        <div className="relative min-w-60 flex-1 sm:max-w-sm">
          <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted" aria-hidden />
          <Input value={search} onChange={(e) => setSearch(e.target.value)} placeholder="Search code, title or destination" aria-label="Search links" className="pl-9 pr-8" type="search" />
          {search && (
            <button onClick={() => setSearch('')} aria-label="Clear search" className="absolute right-2 top-1/2 grid size-6 -translate-y-1/2 cursor-pointer place-items-center rounded text-muted hover:text-ink">
              <X className="size-3.5" />
            </button>
          )}
        </div>
        <Segmented
          label="Status"
          value={status}
          onChange={(v) => update({ status: v === 'all' ? null : v })}
          options={[
            { value: 'all', label: 'All' },
            { value: 'active', label: 'Active' },
            { value: 'expired', label: 'Expired' },
            { value: 'disabled', label: 'Disabled' },
          ]}
        />
        <div className="ml-auto flex items-center gap-1.5">
          <label htmlFor="sort" className="text-[13px] text-muted">
            Sort by
          </label>
          <NativeSelect id="sort" value={sort} onChange={(e) => update({ sort: e.target.value === 'createdAt' ? null : e.target.value })} className="h-8 w-40 text-[13px]">
            {SORTS.map((s) => (
              <option key={s.value} value={s.value}>
                {s.label}
              </option>
            ))}
          </NativeSelect>
          <Button variant="secondary" size="icon-sm" onClick={() => update({ direction: direction === 'desc' ? 'asc' : null })} aria-label={direction === 'desc' ? 'Sorted descending, switch to ascending' : 'Sorted ascending, switch to descending'}>
            {direction === 'desc' ? <ArrowDown /> : <ArrowUp />}
          </Button>
        </div>
      </div>

      {query.isError && <ErrorNotice message={errorMessage(query.error)} onRetry={() => query.refetch()} />}

      <Panel className="overflow-hidden">
        {someSelected && (
          <div className="flex items-center justify-between gap-3 border-b border-line bg-primary-soft/60 px-4 py-2 text-sm">
            <span className="text-ink">
              {selected.size} selected
            </span>
            <div className="flex gap-2">
              <Button variant="ghost" size="sm" onClick={() => setSelected(new Set())}>
                Clear
              </Button>
              <Button variant="danger" size="sm" onClick={() => setConfirmBulk(true)}>
                <Trash2 />
                Delete selected
              </Button>
            </div>
          </div>
        )}

        {query.isLoading ? (
          <div className="flex flex-col gap-px">
            {Array.from({ length: 6 }, (_, i) => (
              <div key={i} className="flex items-center gap-4 px-4 py-4">
                <Skeleton className="size-4" />
                <div className="flex-1">
                  <Skeleton className="h-4 w-40" />
                  <Skeleton className="mt-2 h-3 w-72 max-w-full" />
                </div>
                <Skeleton className="h-4 w-16" />
              </div>
            ))}
          </div>
        ) : empty ? (
          filtered ? (
            <EmptyState icon={<Search />} title="No links match" action={<Button variant="secondary" onClick={() => { setSearch(''); update({ status: null, q: null }) }}>Clear filters</Button>}>
              Try a different search or status.
            </EmptyState>
          ) : (
            <EmptyState icon={<Link2 />} title="No links yet" action={<Button asChild><Link to="/app/links/new"><Plus />Create your first link</Link></Button>}>
              Links you create show up here with their clicks and status.
            </EmptyState>
          )
        ) : (
          <div className={cn('transition-opacity', query.isPlaceholderData && 'opacity-60')}>
            <table className="w-full text-sm">
              <caption className="sr-only">Your links</caption>
              <thead className="hidden border-b border-line text-left text-[13px] text-muted md:table-header-group">
                <tr>
                  <th className="w-10 py-2.5 pl-4">
                    <Checkbox checked={allSelected ? true : someSelected ? 'indeterminate' : false} onCheckedChange={toggleAll} aria-label="Select all links on this page" />
                  </th>
                  <th className="w-[56%] py-2.5 pl-2 font-medium">Link</th>
                  <th className="py-2.5 font-medium">Status</th>
                  <th className="py-2.5 text-right font-medium">Clicks</th>
                  <th className="hidden py-2.5 pl-6 font-medium xl:table-cell">Created</th>
                  <th className="py-2.5 pr-4" />
                </tr>
              </thead>
              <tbody>
                {items.map((l) => (
                  <LinkRow key={l.id} link={l} selected={selected.has(l.id)} onToggle={() => toggle(l.id)} />
                ))}
              </tbody>
            </table>
            {query.data && (
              <Pagination page={query.data.page} totalPages={query.data.totalPages} totalItems={query.data.totalItems} size={PAGE_SIZE} onPage={(p) => update({ page: p ? String(p) : null })} />
            )}
          </div>
        )}
      </Panel>

      <ConfirmDialog
        open={confirmBulk}
        onOpenChange={setConfirmBulk}
        title={selected.size === 1 ? 'Delete 1 link?' : `Delete ${selected.size} links?`}
        description="These short links stop working immediately and their click history is deleted. This cannot be undone."
        confirmLabel={selected.size === 1 ? 'Delete link' : `Delete ${selected.size} links`}
        loading={bulkDelete.isPending}
        onConfirm={() =>
          bulkDelete.mutate([...selected], {
            onSuccess: () => {
              setSelected(new Set())
              setConfirmBulk(false)
            },
          })
        }
      />
    </>
  )
}

function LinkRow({ link, selected, onToggle }: { link: LinkT; selected: boolean; onToggle: () => void }) {
  return (
    <tr className={cn('group border-b border-line last:border-0 hover:bg-sunken/50 max-md:grid max-md:grid-cols-[auto_1fr_auto] max-md:gap-x-3 max-md:px-4 max-md:py-3', selected && 'bg-primary-soft/40')}>
      <td className="w-10 py-3 pl-4 align-top max-md:p-0 max-md:pt-1">
        <Checkbox checked={selected} onCheckedChange={onToggle} aria-label={`Select /${link.shortCode}`} />
      </td>
      <td className="max-w-0 py-3 pl-2 pr-4 max-md:min-w-0 max-md:max-w-none max-md:p-0">
        <div className="flex items-center gap-2">
          <Link to={`/app/links/${link.id}`} className="code-text truncate font-medium text-ink hover:text-primary">
            /{link.shortCode}
          </Link>
          <span className="opacity-0 transition-opacity group-hover:opacity-100 focus-within:opacity-100 max-md:hidden">
            <CopyButton value={link.shortUrl} iconOnly variant="ghost" size="icon-sm" className="size-7" />
          </span>
        </div>
        {link.title && <p className="truncate text-[13px] text-ink-2">{link.title}</p>}
        <p className="code-text truncate text-[12px] text-muted" title={link.originalUrl}>
          {displayUrl(link.originalUrl)}
        </p>
        <div className="mt-1.5 flex flex-wrap items-center gap-2 text-[13px] text-muted md:hidden">
          <StatusPill status={link.status} />
          <span className="tabular">{formatFull(link.clickCount)} clicks</span>
          <span>{formatDate(link.createdAt)}</span>
        </div>
      </td>
      <td className="py-3 align-middle max-md:hidden">
        <StatusPill status={link.status} />
        {link.expiresAt && link.status === 'ACTIVE' && <p className="mt-1 text-xs text-muted">Expires {formatRelative(link.expiresAt)}</p>}
      </td>
      <td className="py-3 text-right align-middle max-md:hidden">
        <p className="tabular font-medium text-ink">{formatFull(link.clickCount)}</p>
        {link.lastClickedAt && (
          <Tip content={`Last clicked ${new Date(link.lastClickedAt).toLocaleString()}`}>
            <p className="text-xs text-muted">{formatRelative(link.lastClickedAt)}</p>
          </Tip>
        )}
      </td>
      <td className="hidden py-3 pl-6 align-middle text-[13px] text-muted xl:table-cell">{formatDate(link.createdAt)}</td>
      <td className="py-3 pr-3 text-right align-middle max-md:p-0">
        <LinkActionsMenu link={link} />
      </td>
    </tr>
  )
}
