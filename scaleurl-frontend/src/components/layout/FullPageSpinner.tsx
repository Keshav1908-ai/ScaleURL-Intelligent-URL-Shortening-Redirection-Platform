import { LogoMark } from '@/components/logo'

export function FullPageSpinner() {
  return (
    <div className="grid min-h-dvh place-items-center" role="status" aria-label="Loading">
      <LogoMark className="size-9 animate-pulse" />
    </div>
  )
}
