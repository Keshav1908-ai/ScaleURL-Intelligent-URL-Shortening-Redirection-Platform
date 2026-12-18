import { useEffect, useState, type ReactNode } from 'react'
import { Link, NavLink, Navigate, Outlet, useLocation, useNavigate } from 'react-router-dom'
import { useQuery } from '@tanstack/react-query'
import { Dialog as DialogPrimitive, Popover } from 'radix-ui'
import {
  Activity,
  BarChart3,
  Bell,
  CircleHelp,
  Gauge,
  LayoutDashboard,
  Link2,
  LogOut,
  Menu,
  Plus,
  ScrollText,
  Settings,
  Shield,
  Users,
  X,
} from 'lucide-react'
import { accountApi } from '@/api/endpoints'
import { Logo } from '@/components/logo'
import { Button } from '@/components/ui/button'
import { MenuContent, MenuItem, MenuLabel, MenuRoot, MenuSeparator, MenuTrigger } from '@/components/ui/menu'
import { useAuth } from '@/features/auth'
import { cn } from '@/lib/cn'
import { formatRelative } from '@/lib/format'
import { ThemeToggle } from './ThemeToggle'
import { FullPageSpinner } from './FullPageSpinner'

interface NavItem {
  to: string
  label: string
  icon: ReactNode
  end?: boolean
}

const mainNav: NavItem[] = [
  { to: '/app', label: 'Overview', icon: <LayoutDashboard />, end: true },
  { to: '/app/links', label: 'Links', icon: <Link2 /> },
  { to: '/app/analytics', label: 'Analytics', icon: <BarChart3 /> },
  { to: '/app/settings', label: 'Settings', icon: <Settings /> },
  { to: '/app/help', label: 'Help', icon: <CircleHelp /> },
]

const adminNav: NavItem[] = [
  { to: '/admin', label: 'Platform', icon: <Gauge />, end: true },
  { to: '/admin/users', label: 'Users', icon: <Users /> },
  { to: '/admin/links', label: 'All links', icon: <Shield /> },
  { to: '/admin/system', label: 'System health', icon: <Activity /> },
  { to: '/admin/audit', label: 'Audit log', icon: <ScrollText /> },
]

export function RequireAuth({ admin = false }: { admin?: boolean }) {
  const { status, user } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <FullPageSpinner />
  if (status === 'anonymous') return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
  if (admin && user?.role !== 'ADMIN') return <Navigate to="/app" replace />
  return <AppShell />
}

function AppShell() {
  const [mobileOpen, setMobileOpen] = useState(false)
  const location = useLocation()
  useEffect(() => setMobileOpen(false), [location.pathname])

  return (
    <div className="min-h-dvh lg:grid lg:grid-cols-[236px_1fr]">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-md focus:bg-panel focus:px-3 focus:py-2">
        Skip to content
      </a>
      <aside className="sticky top-0 hidden h-dvh border-r border-line bg-panel/50 lg:block">
        <Sidebar />
      </aside>

      <DialogPrimitive.Root open={mobileOpen} onOpenChange={setMobileOpen}>
        <DialogPrimitive.Portal>
          <DialogPrimitive.Overlay className="fixed inset-0 z-50 bg-black/50 lg:hidden" />
          <DialogPrimitive.Content className="fixed inset-y-0 left-0 z-50 w-[260px] border-r border-line bg-panel shadow-2xl focus:outline-none lg:hidden">
            <DialogPrimitive.Title className="sr-only">Navigation</DialogPrimitive.Title>
            <DialogPrimitive.Description className="sr-only">Main navigation</DialogPrimitive.Description>
            <DialogPrimitive.Close className="absolute right-3 top-4 grid size-8 cursor-pointer place-items-center rounded-md text-muted hover:bg-sunken" aria-label="Close navigation">
              <X className="size-4" />
            </DialogPrimitive.Close>
            <Sidebar />
          </DialogPrimitive.Content>
        </DialogPrimitive.Portal>
      </DialogPrimitive.Root>

      <div className="min-w-0">
        <header className="sticky top-0 z-30 flex h-14 items-center gap-2 border-b border-line bg-bg/85 px-4 backdrop-blur-md sm:px-6">
          <Button variant="ghost" size="icon-sm" className="lg:hidden" aria-label="Open navigation" onClick={() => setMobileOpen(true)}>
            <Menu />
          </Button>
          <Link to="/app" className="lg:hidden" aria-label="ScaleURL overview">
            <Logo className="text-[15px] [&_svg]:size-6" />
          </Link>
          <div className="ml-auto flex items-center gap-1">
            <Button asChild size="sm" className="mr-1 hidden sm:inline-flex">
              <Link to="/app/links/new">
                <Plus />
                New link
              </Link>
            </Button>
            <Notifications />
            <ThemeToggle />
            <UserMenu />
          </div>
        </header>
        <main id="main" className="mx-auto w-full max-w-[1240px] px-4 py-6 sm:px-6 sm:py-8 lg:px-10">
          <Outlet />
        </main>
      </div>
    </div>
  )
}

function Sidebar() {
  const { user } = useAuth()
  return (
    <div className="flex h-full flex-col px-3 py-4">
      <Link to="/" className="mb-6 px-2.5" aria-label="ScaleURL home">
        <Logo />
      </Link>
      <nav aria-label="App" className="flex flex-col gap-0.5">
        {mainNav.map((item) => (
          <SideLink key={item.to} item={item} />
        ))}
      </nav>
      {user?.role === 'ADMIN' && (
        <nav aria-label="Administration" className="mt-6 flex flex-col gap-0.5">
          <p className="mb-1 px-2.5 text-xs font-medium text-muted">Administration</p>
          {adminNav.map((item) => (
            <SideLink key={item.to} item={item} />
          ))}
        </nav>
      )}
      <div className="mt-auto">
        <Button asChild variant="secondary" className="w-full justify-start sm:hidden">
          <Link to="/app/links/new">
            <Plus />
            New link
          </Link>
        </Button>
      </div>
    </div>
  )
}

function SideLink({ item }: { item: NavItem }) {
  return (
    <NavLink
      to={item.to}
      end={item.end}
      className={({ isActive }) =>
        cn(
          'group relative flex items-center gap-2.5 rounded-md px-2.5 py-1.5 text-sm text-muted transition-colors hover:bg-sunken hover:text-ink [&_svg]:size-4',
          isActive && 'bg-sunken font-medium text-ink before:absolute before:-left-3 before:top-1.5 before:bottom-1.5 before:w-[3px] before:rounded-r before:bg-primary',
        )
      }
    >
      {item.icon}
      {item.label}
    </NavLink>
  )
}

function Notifications() {
  const { data, isLoading } = useQuery({ queryKey: ['notifications'], queryFn: accountApi.notifications, refetchInterval: 60_000 })
  const [seen, setSeen] = useState<string[]>(() => {
    try {
      return JSON.parse(localStorage.getItem('scaleurl.seen-notifications') ?? '[]') as string[]
    } catch {
      return []
    }
  })
  const unread = (data ?? []).filter((n) => !seen.includes(n.id)).length

  function markSeen() {
    const ids = (data ?? []).map((n) => n.id)
    setSeen(ids)
    localStorage.setItem('scaleurl.seen-notifications', JSON.stringify(ids))
  }

  return (
    <Popover.Root onOpenChange={(o) => !o && markSeen()}>
      <Popover.Trigger asChild>
        <Button variant="ghost" size="icon-sm" aria-label={unread ? `Notifications, ${unread} unread` : 'Notifications'} className="relative">
          <Bell />
          {unread > 0 && <span className="absolute right-1.5 top-1.5 size-2 rounded-full bg-primary ring-2 ring-bg" aria-hidden />}
        </Button>
      </Popover.Trigger>
      <Popover.Portal>
        <Popover.Content align="end" sideOffset={8} className="z-50 w-[340px] rounded-[10px] border border-line-strong bg-panel shadow-xl shadow-black/25 data-[state=open]:animate-[menu-in_120ms_ease-out]">
          <div className="border-b border-line px-4 py-3">
            <p className="text-sm font-semibold text-ink">Notifications</p>
            <p className="text-xs text-muted">Links expiring in the next 3 days or that expired this week</p>
          </div>
          <ul className="max-h-[360px] overflow-y-auto py-1">
            {isLoading && <li className="px-4 py-6 text-center text-sm text-muted">Loading</li>}
            {!isLoading && (data?.length ?? 0) === 0 && <li className="px-4 py-8 text-center text-sm text-muted">Nothing needs your attention.</li>}
            {data?.map((n) => (
              <li key={n.id}>
                <Popover.Close asChild>
                  <Link to={`/app/links/${n.linkId}`} className="flex gap-3 px-4 py-2.5 hover:bg-sunken">
                    <span className={cn('mt-1.5 size-2 shrink-0 rounded-full', n.type === 'EXPIRED' ? 'bg-warn' : 'bg-primary')} aria-hidden />
                    <span className="min-w-0">
                      <span className="block text-sm font-medium text-ink">{n.title}</span>
                      <span className="block text-[13px] text-muted">{n.message}</span>
                      <span className="mt-0.5 block text-xs text-muted/80">{formatRelative(n.occurredAt)}</span>
                    </span>
                  </Link>
                </Popover.Close>
              </li>
            ))}
          </ul>
        </Popover.Content>
      </Popover.Portal>
    </Popover.Root>
  )
}

function UserMenu() {
  const { user, logout } = useAuth()
  const navigate = useNavigate()
  if (!user) return null
  const initials = user.name
    .split(/\s+/)
    .map((p) => p[0])
    .slice(0, 2)
    .join('')
    .toUpperCase()
  return (
    <MenuRoot>
      <MenuTrigger asChild>
        <button className="ml-1 grid size-8 cursor-pointer place-items-center rounded-full bg-primary-soft text-xs font-semibold text-primary ring-1 ring-line-strong hover:ring-primary" aria-label="Account menu">
          {initials || '?'}
        </button>
      </MenuTrigger>
      <MenuContent className="min-w-56">
        <MenuLabel>
          <span className="block text-sm font-medium text-ink">{user.name}</span>
          <span className="block truncate">{user.email}</span>
        </MenuLabel>
        <MenuSeparator />
        <MenuItem icon={<Settings />} onSelect={() => navigate('/app/settings')}>
          Settings
        </MenuItem>
        <MenuItem icon={<CircleHelp />} onSelect={() => navigate('/app/help')}>
          Help
        </MenuItem>
        <MenuSeparator />
        <MenuItem
          icon={<LogOut />}
          onSelect={async () => {
            await logout().catch(() => undefined)
            navigate('/', { replace: true })
          }}
        >
          Sign out
        </MenuItem>
      </MenuContent>
    </MenuRoot>
  )
}
