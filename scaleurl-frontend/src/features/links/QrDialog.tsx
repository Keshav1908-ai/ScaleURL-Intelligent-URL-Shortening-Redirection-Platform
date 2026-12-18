import { useRef } from 'react'
import { QRCodeCanvas } from 'qrcode.react'
import { Download } from 'lucide-react'
import { Button } from '@/components/ui/button'
import { CopyButton } from '@/components/ui/copy-button'
import { Dialog } from '@/components/ui/dialog'
import { displayUrl } from '@/lib/format'

/** QR code for a short link, generated in the browser (no third-party service). */
export function QrDialog({ open, onOpenChange, url, code }: { open: boolean; onOpenChange: (o: boolean) => void; url: string; code: string }) {
  const ref = useRef<HTMLCanvasElement>(null)

  function download() {
    const canvas = ref.current
    if (!canvas) return
    const a = document.createElement('a')
    a.href = canvas.toDataURL('image/png')
    a.download = `scaleurl-${code}.png`
    a.click()
  }

  return (
    <Dialog
      open={open}
      onOpenChange={onOpenChange}
      title="QR code"
      description="Scanning it opens the short link, so scans count as clicks."
      className="max-w-sm"
      footer={
        <>
          <CopyButton value={url} label="Copy link" />
          <Button size="sm" onClick={download}>
            <Download />
            Download PNG
          </Button>
        </>
      }
    >
      <div className="flex flex-col items-center gap-3">
        <div className="rounded-xl bg-white p-4">
          <QRCodeCanvas ref={ref} value={url} size={512} marginSize={1} level="M" style={{ width: 220, height: 220 }} />
        </div>
        <p className="code-text text-ink-2">{displayUrl(url)}</p>
      </div>
    </Dialog>
  )
}
