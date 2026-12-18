import { useMutation, useQueryClient } from '@tanstack/react-query'
import { toast } from 'sonner'
import { linksApi } from '@/api/endpoints'
import type { Link } from '@/api/types'
import { errorMessage } from '@/lib/errors'

/** Everything that changes a link invalidates the list, the link itself and analytics. */
export function useLinkMutations() {
  const qc = useQueryClient()
  const refresh = (link?: Link) => {
    void qc.invalidateQueries({ queryKey: ['links'] })
    void qc.invalidateQueries({ queryKey: ['analytics'] })
    void qc.invalidateQueries({ queryKey: ['notifications'] })
    if (link) qc.setQueryData(['link', link.id], link)
  }

  const setActive = useMutation({
    mutationFn: ({ id, active }: { id: string; active: boolean }) => linksApi.setActive(id, active),
    onSuccess: (link) => {
      refresh(link)
      toast.success(link.active ? `/${link.shortCode} enabled` : `/${link.shortCode} disabled`, {
        description: link.active ? 'It redirects again.' : 'Visitors now see a "link disabled" page.',
      })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const remove = useMutation({
    mutationFn: (link: Link) => linksApi.remove(link.id).then(() => link),
    onSuccess: (link) => {
      qc.removeQueries({ queryKey: ['link', link.id] })
      qc.removeQueries({ queryKey: ['analytics', 'link', link.id] })
      refresh()
      toast.success(`/${link.shortCode} deleted`)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const bulkDelete = useMutation({
    mutationFn: (ids: string[]) => linksApi.bulkDelete(ids),
    onSuccess: (r) => {
      refresh()
      toast.success(r.deleted === 1 ? '1 link deleted' : `${r.deleted} links deleted`, {
        description: r.deleted < r.requested ? `${r.requested - r.deleted} were already gone.` : undefined,
      })
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return { setActive, remove, bulkDelete, refresh }
}
