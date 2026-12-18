import { DropdownMenu as Menu } from 'radix-ui'
import type { ComponentProps, ReactNode } from 'react'
import { cn } from '@/lib/cn'

export const MenuRoot = Menu.Root
export const MenuTrigger = Menu.Trigger

export function MenuContent({ className, align = 'end', ...props }: ComponentProps<typeof Menu.Content>) {
  return (
    <Menu.Portal>
      <Menu.Content
        align={align}
        sideOffset={6}
        className={cn(
          'z-50 min-w-44 rounded-[10px] border border-line-strong bg-panel p-1 shadow-xl shadow-black/25 data-[state=open]:animate-[menu-in_120ms_ease-out]',
          className,
        )}
        {...props}
      />
    </Menu.Portal>
  )
}

export function MenuItem({ className, icon, children, tone, ...props }: ComponentProps<typeof Menu.Item> & { icon?: ReactNode; tone?: 'danger' }) {
  return (
    <Menu.Item
      className={cn(
        'flex cursor-pointer select-none items-center gap-2.5 rounded-md px-2.5 py-1.5 text-sm text-ink-2 outline-none data-[highlighted]:bg-sunken data-[highlighted]:text-ink data-[disabled]:pointer-events-none data-[disabled]:opacity-50 [&_svg]:size-4 [&_svg]:text-muted',
        tone === 'danger' && 'text-bad data-[highlighted]:bg-bad-soft data-[highlighted]:text-bad [&_svg]:text-bad',
        className,
      )}
      {...props}
    >
      {icon}
      {children}
    </Menu.Item>
  )
}

export function MenuSeparator() {
  return <Menu.Separator className="-mx-1 my-1 h-px bg-line" />
}

export function MenuLabel({ children }: { children: ReactNode }) {
  return <Menu.Label className="px-2.5 py-1.5 text-xs text-muted">{children}</Menu.Label>
}
