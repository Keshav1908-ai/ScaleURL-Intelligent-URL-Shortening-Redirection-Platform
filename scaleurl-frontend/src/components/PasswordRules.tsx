import { Check, Circle } from 'lucide-react'
import { cn } from '@/lib/cn'
import { PASSWORD_RULES } from '@/lib/validation'

export function PasswordRules({ value }: { value: string }) {
  return (
    <ul className="grid grid-cols-2 gap-x-3 gap-y-1 text-[13px]" aria-label="Password requirements">
      {PASSWORD_RULES.map((r) => {
        const ok = r.test(value)
        return (
          <li key={r.label} className={cn('flex items-center gap-1.5', ok ? 'text-good' : 'text-muted')}>
            {ok ? <Check className="size-3.5" aria-hidden /> : <Circle className="size-2.5 mx-0.5" aria-hidden />}
            {r.label}
            <span className="sr-only">{ok ? '(met)' : '(not met)'}</span>
          </li>
        )
      })}
    </ul>
  )
}
