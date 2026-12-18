import { toast } from 'sonner'
import { linksApi } from '@/api/endpoints'
import type { Link } from '@/api/types'
import { Dialog } from '@/components/ui/dialog'
import { LinkForm } from './LinkForm'
import { useLinkMutations } from './useLinkMutations'

export function EditLinkDialog({ open, onOpenChange, link }: { open: boolean; onOpenChange: (o: boolean) => void; link: Link }) {
  const { refresh } = useLinkMutations()
  return (
    <Dialog open={open} onOpenChange={onOpenChange} title={`Edit /${link.shortCode}`} description="Changes apply to the next click." className="max-w-xl">
      {open && (
        <LinkForm
          link={link}
          submitLabel="Save changes"
          onCancel={() => onOpenChange(false)}
          onSubmit={async (v) => {
            const updated = await linksApi.update(link.id, { originalUrl: v.originalUrl, title: v.title || null, expiresAt: v.expiresAt })
            refresh(updated)
            toast.success('Changes saved')
            onOpenChange(false)
          }}
        />
      )}
    </Dialog>
  )
}
