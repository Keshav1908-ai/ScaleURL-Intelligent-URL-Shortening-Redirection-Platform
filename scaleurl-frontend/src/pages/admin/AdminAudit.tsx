import { useState } from 'react'
import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { ScrollText } from 'lucide-react'
import { adminApi } from '@/api/endpoints'
import { PageHeader } from '@/components/layout/PageHeader'
import { EmptyState, ErrorNotice, Panel, Skeleton } from '@/components/ui/misc'
import { Pagination } from '@/components/ui/pagination'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { errorMessage } from '@/lib/errors'
import { formatDateTime } from '@/lib/format'

const SIZE = 25

/** "ADMIN_URL_DISABLED" → "Admin URL disabled" */
const humanize = (action: string) => {
  const words = action.toLowerCase().split('_')
  return words.map((w, i) => (w === 'url' ? 'URL' : i === 0 ? w[0].toUpperCase() + w.slice(1) : w)).join(' ')
}

export default function AdminAudit() {
  useDocumentTitle('Audit log')
  const [page, setPage] = useState(0)
  const q = useQuery({ queryKey: ['admin', 'audit', page], queryFn: () => adminApi.auditLog({ page, size: SIZE }), placeholderData: keepPreviousData })

  return (
    <>
      <PageHeader title="Audit log" description="Security-relevant events: sign-ins, password changes, token reuse, and administrator actions." />
      {q.isError && <ErrorNotice message={errorMessage(q.error)} onRetry={() => q.refetch()} />}
      <Panel className="overflow-hidden">
        {q.isLoading ? (
          <div className="flex flex-col gap-3 p-5">{Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-8 w-full" />)}</div>
        ) : q.data?.items.length === 0 ? (
          <EmptyState icon={<ScrollText />} title="No events recorded yet" />
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[720px] text-sm">
              <thead className="border-b border-line text-left text-[13px] text-muted">
                <tr>
                  <th className="px-5 py-2.5 font-medium">When</th>
                  <th className="py-2.5 font-medium">Event</th>
                  <th className="py-2.5 font-medium">Target</th>
                  <th className="py-2.5 pr-5 font-medium">Details</th>
                </tr>
              </thead>
              <tbody>
                {q.data?.items.map((e) => (
                  <tr key={e.id} className="border-b border-line align-top last:border-0">
                    <td className="whitespace-nowrap px-5 py-2.5 text-[13px] text-muted">{formatDateTime(e.createdAt)}</td>
                    <td className="py-2.5 font-medium text-ink">{humanize(e.action)}</td>
                    <td className="py-2.5 text-[13px] text-ink-2">
                      {e.targetType ? (
                        <>
                          {e.targetType.toLowerCase()} <span className="code-text text-[11px] text-muted">{e.targetId?.slice(0, 8)}</span>
                        </>
                      ) : (
                        <span className="text-muted">–</span>
                      )}
                    </td>
                    <td className="max-w-md break-words py-2.5 pr-5 text-[13px] text-muted">{e.details ?? '–'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {q.data && <Pagination page={q.data.page} totalPages={q.data.totalPages} totalItems={q.data.totalItems} size={SIZE} onPage={setPage} noun="events" />}
          </div>
        )}
      </Panel>
    </>
  )
}
