import { useState } from 'react'
import { Check, Copy } from 'lucide-react'
import { toast } from 'sonner'
import { cn } from '@/lib/cn'
import { Button, type ButtonProps } from './button'

export async function copyText(text: string): Promise<boolean> {
  try {
    await navigator.clipboard.writeText(text)
    return true
  } catch {
    // Fallback for non-secure contexts (plain http on a LAN address).
    const el = document.createElement('textarea')
    el.value = text
    el.style.position = 'fixed'
    el.style.opacity = '0'
    document.body.appendChild(el)
    el.select()
    const ok = document.execCommand('copy')
    el.remove()
    return ok
  }
}

export function CopyButton({ value, label = 'Copy', iconOnly, className, size, variant = 'secondary' }: { value: string; label?: string; iconOnly?: boolean; className?: string; size?: ButtonProps['size']; variant?: ButtonProps['variant'] }) {
  const [copied, setCopied] = useState(false)
  async function onCopy() {
    if (await copyText(value)) {
      setCopied(true)
      toast.success('Copied to clipboard')
      setTimeout(() => setCopied(false), 1600)
    } else {
      toast.error('Copy failed. Select the link and copy it manually.')
    }
  }
  return (
    <Button
      type="button"
      variant={variant}
      size={size ?? (iconOnly ? 'icon-sm' : 'sm')}
      onClick={onCopy}
      aria-label={iconOnly ? `${label} ${value}` : undefined}
      className={cn(copied && 'text-good', className)}
    >
      {copied ? <Check /> : <Copy />}
      {!iconOnly && (copied ? 'Copied' : label)}
    </Button>
  )
}
