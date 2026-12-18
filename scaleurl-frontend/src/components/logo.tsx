import { cn } from '@/lib/cn'

export function LogoMark({ className }: { className?: string }) {
  return (
    <svg viewBox="0 0 32 32" className={cn('size-7', className)} aria-hidden>
      <rect width="32" height="32" rx="8" fill="var(--primary)" />
      <path d="M9 20.5c0-2 1.6-3.5 3.6-3.5H17m6-5.5c0 2-1.6 3.5-3.6 3.5H15" stroke="#fff" strokeWidth="2.6" strokeLinecap="round" fill="none" />
      <circle cx="23" cy="20.5" r="2.2" fill="#22D3EE" />
    </svg>
  )
}

export function Logo({ className }: { className?: string }) {
  return (
    <span className={cn('inline-flex items-center gap-2 text-[17px] font-semibold tracking-[-0.02em] text-ink', className)}>
      <LogoMark />
      ScaleURL
    </span>
  )
}
