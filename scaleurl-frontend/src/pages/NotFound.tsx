import { Link } from 'react-router-dom'
import { Button } from '@/components/ui/button'
import { useAuth } from '@/features/auth'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

export default function NotFound() {
  useDocumentTitle('Page not found')
  const { status } = useAuth()
  return (
    <div className="mx-auto flex max-w-6xl flex-col items-start px-5 py-24 sm:px-8">
      <p className="code-text text-muted">404</p>
      <h1 className="mt-2 text-3xl font-semibold tracking-[-0.03em] text-ink">This page does not exist</h1>
      <p className="mt-2 max-w-md text-muted">
        If you followed a short link, it is served by the ScaleURL server rather than this app; check that the address is complete.
      </p>
      <Button asChild className="mt-6">
        <Link to={status === 'authenticated' ? '/app' : '/'}>{status === 'authenticated' ? 'Go to overview' : 'Go to the home page'}</Link>
      </Button>
    </div>
  )
}
