import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { BarChart3, Copy, ExternalLink, MoreHorizontal, Pencil, Power, PowerOff, QrCode, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import type { Link } from '@/api/types'
import { Button } from '@/components/ui/button'
import { copyText } from '@/components/ui/copy-button'
import { ConfirmDialog } from '@/components/ui/dialog'
import { MenuContent, MenuItem, MenuRoot, MenuSeparator, MenuTrigger } from '@/components/ui/menu'
import { EditLinkDialog } from './EditLinkDialog'
import { QrDialog } from './QrDialog'
import { useLinkMutations } from './useLinkMutations'

export function LinkActionsMenu({ link, showAnalytics = true }: { link: Link; showAnalytics?: boolean }) {
  const navigate = useNavigate()
  const { setActive, remove } = useLinkMutations()
  const [qr, setQr] = useState(false)
  const [edit, setEdit] = useState(false)
  const [confirmDelete, setConfirmDelete] = useState(false)

  return (
    <>
      <MenuRoot>
        <MenuTrigger asChild>
          <Button variant="ghost" size="icon-sm" aria-label={`Actions for /${link.shortCode}`}>
            <MoreHorizontal />
          </Button>
        </MenuTrigger>
        <MenuContent>
          <MenuItem icon={<Copy />} onSelect={async () => ((await copyText(link.shortUrl)) ? toast.success('Copied to clipboard') : toast.error('Copy failed'))}>
            Copy short link
          </MenuItem>
          <MenuItem icon={<QrCode />} onSelect={() => setQr(true)}>
            QR code
          </MenuItem>
          <MenuItem icon={<ExternalLink />} onSelect={() => window.open(link.shortUrl, '_blank', 'noopener,noreferrer')}>
            Open short link
          </MenuItem>
          {showAnalytics && (
            <MenuItem icon={<BarChart3 />} onSelect={() => navigate(`/app/links/${link.id}`)}>
              View analytics
            </MenuItem>
          )}
          <MenuSeparator />
          <MenuItem icon={<Pencil />} onSelect={() => setEdit(true)}>
            Edit
          </MenuItem>
          <MenuItem icon={link.active ? <PowerOff /> : <Power />} onSelect={() => setActive.mutate({ id: link.id, active: !link.active })}>
            {link.active ? 'Disable' : 'Enable'}
          </MenuItem>
          <MenuItem icon={<Trash2 />} tone="danger" onSelect={() => setConfirmDelete(true)}>
            Delete
          </MenuItem>
        </MenuContent>
      </MenuRoot>
      <QrDialog open={qr} onOpenChange={setQr} url={link.shortUrl} code={link.shortCode} />
      <EditLinkDialog open={edit} onOpenChange={setEdit} link={link} />
      <ConfirmDialog
        open={confirmDelete}
        onOpenChange={setConfirmDelete}
        title={`Delete /${link.shortCode}?`}
        description={
          <>
            The short link stops working immediately and its click history is deleted with it. This cannot be undone.
            {link.clickCount > 0 && <> It has been clicked {link.clickCount.toLocaleString()} times.</>}
          </>
        }
        confirmLabel="Delete link"
        loading={remove.isPending}
        onConfirm={() => remove.mutate(link, { onSuccess: () => setConfirmDelete(false) })}
      />
    </>
  )
}
