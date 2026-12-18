import { Link, NavLink, Outlet } from 'react-router-dom'
import { Logo } from '@/components/logo'
import { Button } from '@/components/ui/button'
import { useAuth } from '@/features/auth'
import { ThemeToggle } from './ThemeToggle'

export function PublicLayout() {
  const { status } = useAuth()
  return (
    <div className="flex min-h-dvh flex-col">
      <a href="#main" className="sr-only focus:not-sr-only focus:fixed focus:left-4 focus:top-4 focus:z-50 focus:rounded-md focus:bg-panel focus:px-3 focus:py-2">
        Skip to content
      </a>
      <header className="sticky top-0 z-40 border-b border-line/70 bg-bg/80 backdrop-blur-md">
        <div className="mx-auto flex h-16 max-w-6xl items-center gap-6 px-5 sm:px-8">
          <Link to="/" aria-label="ScaleURL home">
            <Logo />
          </Link>
          <nav className="hidden items-center gap-5 text-sm text-muted sm:flex" aria-label="Main">
            <a href="/#how-it-works" className="hover:text-ink">How it works</a>
            <NavLink to="/help" className={({ isActive }) => (isActive ? 'text-ink' : 'hover:text-ink')}>
              Help
            </NavLink>
          </nav>
          <div className="ml-auto flex items-center gap-2">
            <ThemeToggle />
            {status === 'authenticated' ? (
              <Button asChild size="sm">
                <Link to="/app">Open dashboard</Link>
              </Button>
            ) : (
              <>
                <Button asChild variant="ghost" size="sm">
                  <Link to="/login">Sign in</Link>
                </Button>
                <Button asChild size="sm" className="hidden sm:inline-flex">
                  <Link to="/register">Create account</Link>
                </Button>
              </>
            )}
          </div>
        </div>
      </header>
      <main id="main" className="flex-1">
        <Outlet />
      </main>
      <footer className="border-t border-line">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-4 px-5 py-8 text-[13px] text-muted sm:px-8">
          <span className="flex items-center gap-2">
            <Logo className="text-sm [&_svg]:size-5" />
          </span>
          <nav className="flex gap-5" aria-label="Footer">
            <Link to="/help" className="hover:text-ink">Help</Link>
            <Link to="/help#privacy" className="hover:text-ink">Privacy</Link>
            <Link to="/login" className="hover:text-ink">Sign in</Link>
          </nav>
        </div>
      </footer>
    </div>
  )
}
