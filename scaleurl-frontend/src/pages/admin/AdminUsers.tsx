import { useState } from 'react'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Search } from 'lucide-react'
import { toast } from 'sonner'
import { adminApi } from '@/api/endpoints'
import type { AdminUser } from '@/api/types'
import { PageHeader } from '@/components/layout/PageHeader'
import { ConfirmDialog } from '@/components/ui/dialog'
import { Input, NativeSelect } from '@/components/ui/input'
import { Badge, EmptyState, ErrorNotice, Panel, Skeleton, Switch } from '@/components/ui/misc'
import { Pagination } from '@/components/ui/pagination'
import { useAuth } from '@/features/auth'
import { useDebounced } from '@/hooks/useDebounced'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { cn } from '@/lib/cn'
import { errorMessage } from '@/lib/errors'
import { formatDate, formatFull } from '@/lib/format'

const SIZE = 20

export default function AdminUsers() {
  useDocumentTitle('Users')
  const { user: me } = useAuth()
  const qc = useQueryClient()
  const [search, setSearch] = useState('')
  const q = useDebounced(search.trim(), 300)
  const [page, setPage] = useState(0)
  const [pending, setPending] = useState<{ user: AdminUser; patch: { enabled?: boolean; role?: 'USER' | 'ADMIN' } } | null>(null)

  const users = useQuery({ queryKey: ['admin', 'users', q, page], queryFn: () => adminApi.users({ q: q || undefined, page, size: SIZE }), placeholderData: keepPreviousData })

  const update = useMutation({
    mutationFn: ({ id, patch }: { id: string; patch: { enabled?: boolean; role?: 'USER' | 'ADMIN' } }) => adminApi.updateUser(id, patch),
    onSuccess: (u) => {
      void qc.invalidateQueries({ queryKey: ['admin', 'users'] })
      toast.success(`${u.name} updated`, { description: `${u.enabled ? 'Enabled' : 'Disabled'}, ${u.role === 'ADMIN' ? 'administrator' : 'user'}` })
      setPending(null)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const describe = (p: NonNullable<typeof pending>) =>
    p.patch.enabled === false
      ? { title: `Disable ${p.user.name}?`, body: 'They are signed out everywhere and cannot sign in. Their links keep redirecting.', label: 'Disable account' }
      : p.patch.enabled === true
        ? { title: `Enable ${p.user.name}?`, body: 'They can sign in again.', label: 'Enable account' }
        : p.patch.role === 'ADMIN'
          ? { title: `Make ${p.user.name} an administrator?`, body: 'Administrators can see and change every user and link.', label: 'Make administrator' }
          : { title: `Remove administrator access from ${p.user.name}?`, body: 'They keep their own links and account.', label: 'Remove access' }

  return (
    <>
      <PageHeader title="Users" description={users.data ? `${formatFull(users.data.totalItems)} accounts` : 'Every account on this instance'} />
      <div className="relative mb-4 max-w-sm">
        <Search className="pointer-events-none absolute left-3 top-1/2 size-4 -translate-y-1/2 text-muted" aria-hidden />
        <Input type="search" value={search} onChange={(e) => { setSearch(e.target.value); setPage(0) }} placeholder="Search name or email" aria-label="Search users" className="pl-9" />
      </div>
      {users.isError && <ErrorNotice message={errorMessage(users.error)} onRetry={() => users.refetch()} />}
      <Panel className="overflow-hidden">
        {users.isLoading ? (
          <div className="flex flex-col gap-3 p-5">{Array.from({ length: 6 }, (_, i) => <Skeleton key={i} className="h-10 w-full" />)}</div>
        ) : users.data?.items.length === 0 ? (
          <EmptyState icon={<Search />} title="No users match">Try a different name or email.</EmptyState>
        ) : (
          <div className={cn('overflow-x-auto', users.isPlaceholderData && 'opacity-60')}>
            <table className="w-full min-w-[720px] text-sm">
              <thead className="border-b border-line text-left text-[13px] text-muted">
                <tr>
                  <th className="px-5 py-2.5 font-medium">User</th>
                  <th className="py-2.5 font-medium">Role</th>
                  <th className="py-2.5 text-right font-medium">Links</th>
                  <th className="py-2.5 pl-8 font-medium">Joined</th>
                  <th className="py-2.5 pr-5 text-right font-medium">Can sign in</th>
                </tr>
              </thead>
              <tbody>
                {users.data?.items.map((u) => {
                  const self = u.id === me?.id
                  return (
                    <tr key={u.id} className="border-b border-line last:border-0">
                      <td className="px-5 py-3">
                        <p className="flex items-center gap-2 font-medium text-ink">
                          {u.name}
                          {self && <Badge>You</Badge>}
                        </p>
                        <p className="text-[13px] text-muted">{u.email}</p>
                      </td>
                      <td className="py-3">
                        <label className="sr-only" htmlFor={`role-${u.id}`}>Role for {u.name}</label>
                        <NativeSelect
                          id={`role-${u.id}`}
                          value={u.role}
                          disabled={self}
                          onChange={(e) => setPending({ user: u, patch: { role: e.target.value as 'USER' | 'ADMIN' } })}
                          className="h-8 w-36 text-[13px]"
                        >
                          <option value="USER">User</option>
                          <option value="ADMIN">Administrator</option>
                        </NativeSelect>
                      </td>
                      <td className="tabular py-3 text-right text-ink">{formatFull(u.linkCount)}</td>
                      <td className="py-3 pl-8 text-[13px] text-muted">{formatDate(u.createdAt)}</td>
                      <td className="py-3 pr-5 text-right">
                        <Switch checked={u.enabled} disabled={self} onCheckedChange={(c) => setPending({ user: u, patch: { enabled: c } })} aria-label={`${u.enabled ? 'Disable' : 'Enable'} ${u.name}`} />
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
            {users.data && <Pagination page={users.data.page} totalPages={users.data.totalPages} totalItems={users.data.totalItems} size={SIZE} onPage={setPage} noun="users" />}
          </div>
        )}
      </Panel>
      {pending && (
        <ConfirmDialog
          open
          onOpenChange={(o) => !o && setPending(null)}
          title={describe(pending).title}
          description={describe(pending).body}
          confirmLabel={describe(pending).label}
          destructive={pending.patch.enabled === false || pending.patch.role === 'USER'}
          loading={update.isPending}
          onConfirm={() => update.mutate({ id: pending.user.id, patch: pending.patch })}
        />
      )}
    </>
  )
}
