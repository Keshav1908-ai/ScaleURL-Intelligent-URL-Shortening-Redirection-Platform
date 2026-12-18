import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Search, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import { adminApi, type LinkListParams } from '@/api/endpoints'
import type { AdminUrl } from '@/api/types'
import { PageHeader } from '@/components/layout/PageHeader'
import { Button } from '@/components/ui/button'
import { ConfirmDialog } from '@/components/ui/dialog'
import { Input, NativeSelect } from '@/components/ui/input'
import { EmptyState, ErrorNotice, Panel, Segmented, Skeleton, StatusPill, Switch } from '@/components/ui/misc'
import { Pagination } from '@/components/ui/pagination'
import { useDebounced } from '@/hooks/useDebounced'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { cn } from '@/lib/cn'
import { errorMessage } from '@/lib/errors'
import { displayUrl, formatDate, formatFull } from '@/lib/format'

const SIZE = 20
type Status = NonNullable<LinkListParams['status']>

export default function AdminLinks() {
  useDocumentTitle('All links')
  const qc = useQueryClient()
  const [params, setParams] = useSearchParams()
  const status = (params.get('status') as Status) || 'all'
  const [search, setSearch] = useState('')
  const q = useDebounced(search.trim(), 300)
  const [sort, setSort] = useState<NonNullable<LinkListParams['sort']>>('createdAt')
  const [page, setPage] = useState(0)
  const [toDelete, setToDelete] = useState<AdminUrl | null>(null)

  const links = useQuery({
    queryKey: ['admin', 'urls', q, status, sort, page],
    queryFn: () => adminApi.urls({ q: q || undefined, status, sort, direction: 'desc', page, size: SIZE }),
    placeholderData: keepPreviousData,
  })

  const toggle = useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) => adminApi.setUrlActive(id, active),
    onSuccess: (r) => {
      void qc.invalidateQueries({ queryKey: ['admin'] })
      toast.success(`/${r.link.shortCode} ${r.link.active ? 'enabled' : 'disabled'}`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })
  const remove = useMutation({
    mutationFn: (r: AdminUrl) => adminApi.deleteUrl(r.link.id).then(() => r),
    onSuccess: (r) => {
      void qc.invalidateQueries({ queryKey: ['admin'] })
      toast.success(`/${r.link.shortCode} deleted`)
      setToDelete(null)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <>
      <PageHeader title="All links" description={links.data ? `${formatFull(links.data.totalItems)} links across every account and guest` : 'Links across every account and guest'} />
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <div className="relative min-w-60 flex-1 sm:max-w-sm">
          <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted" aria-hidden />
          <Input type="search" value={search} onChange={(e) => { setSearch(e.target.value); setPage(0) }} placeholder="Search code, title or destination" aria-label="Search links" className="pl-9" />
        </div>
        <Segmented
          label="Status"
          value={status}
          onChange={(v) => { setParams(v === 'all' ? {} : { status: v }, { replace: true }); setPage(0) }}
          options={[
            { value: 'all', label: 'All' },
            { value: 'active', label: 'Active' },
            { value: 'expired', label: 'Expired' },
            { value: 'disabled', label: 'Disabled' },
          ]}
        />
        <div className="ml-auto flex items-center gap-1.5">
          <label htmlFor="admin-sort" className="text-[13px] text-muted">Sort by</label>
          <NativeSelect id="admin-sort" value={sort} onChange={(e) => { setSort(e.target.value as typeof sort); setPage(0) }} className="h-8 w-36 text-[13px]">
            <option value="createdAt">Newest</option>
            <option value="clickCount">Most clicked</option>
            <option value="lastClickedAt">Recently clicked</option>
          </NativeSelect>
        </div>
      </div>
      {links.isError && <ErrorNotice message={errorMessage(links.error)} onRetry={() => links.refetch()} />}
      <Panel className="overflow-hidden">
        {links.isLoading ? (
          <div className="flex flex-col gap-3 p-5">{Array.from({ length: 6 }, (_, i) => <Skeleton key={i} className="h-10 w-full" />)}</div>
        ) : links.data?.items.length === 0 ? (
          <EmptyState icon={<Search />} title="No links match">Try a different search or status.</EmptyState>
        ) : (
          <div className={cn('overflow-x-auto', links.isPlaceholderData && 'opacity-60')}>
            <table className="w-full min-w-[820px] text-sm">
              <thead className="border-b border-line text-left text-[13px] text-muted">
                <tr>
                  <th className="px-5 py-2.5 font-medium">Link</th>
                  <th className="py-2.5 font-medium">Owner</th>
                  <th className="py-2.5 font-medium">Status</th>
                  <th className="py-2.5 text-right font-medium">Clicks</th>
                  <th className="py-2.5 pl-6 font-medium">Created</th>
                  <th className="py-2.5 font-medium">Enabled</th>
                  <th className="py-2.5 pr-5" />
                </tr>
              </thead>
              <tbody>
                {links.data?.items.map((r) => (
                  <tr key={r.link.id} className="border-b border-line last:border-0">
                    <td className="max-w-0 px-5 py-3">
                      <a href={r.link.shortUrl} target="_blank" rel="noreferrer" className="code-text block truncate text-ink hover:text-primary">/{r.link.shortCode}</a>
                      <p className="code-text truncate text-[12px] text-muted" title={r.link.originalUrl}>{displayUrl(r.link.originalUrl)}</p>
                    </td>
                    <td className="max-w-44 truncate py-3 text-[13px] text-ink-2">{r.ownerEmail ?? <span className="text-muted">Guest</span>}</td>
                    <td className="py-3"><StatusPill status={r.link.status} /></td>
                    <td className="tabular py-3 text-right text-ink">{formatFull(r.link.clickCount)}</td>
                    <td className="py-3 pl-6 text-[13px] text-muted">{formatDate(r.link.createdAt)}</td>
                    <td className="py-3">
                      <Switch checked={r.link.active} disabled={toggle.isPending && toggle.variables?.id === r.link.id} onCheckedChange={(c) => toggle.mutate({ id: r.link.id, active: c })} aria-label={`${r.link.active ? 'Disable' : 'Enable'} /${r.link.shortCode}`} />
                    </td>
                    <td className="py-3 pr-5 text-right">
                      <Button variant="danger-ghost" size="icon-sm" onClick={() => setToDelete(r)} aria-label={`Delete /${r.link.shortCode}`}>
                        <Trash2 />
                      </Button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            {links.data && <Pagination page={links.data.page} totalPages={links.data.totalPages} totalItems={links.data.totalItems} size={SIZE} onPage={setPage} />}
          </div>
        )}
      </Panel>
      <ConfirmDialog
        open={!!toDelete}
        onOpenChange={(o) => !o && setToDelete(null)}
        title={`Delete /${toDelete?.link.shortCode}?`}
        description={<>This removes the link and its click history for {toDelete?.ownerEmail ?? 'the guest who created it'}. The action is recorded in the audit log.</>}
        confirmLabel="Delete link"
        loading={remove.isPending}
        onConfirm={() => toDelete && remove.mutate(toDelete)}
      />
    </>
  )
}
