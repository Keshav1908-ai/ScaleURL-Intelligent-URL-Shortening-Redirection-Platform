import { lazy, Suspense } from 'react'
import { createBrowserRouter, Navigate, RouterProvider, useLocation } from 'react-router-dom'
import { RequireAuth } from '@/components/layout/AppShell'
import { FullPageSpinner } from '@/components/layout/FullPageSpinner'
import { PublicLayout } from '@/components/layout/PublicLayout'
import { useAuth } from '@/features/auth'
import Landing from '@/pages/Landing'
import NotFound from '@/pages/NotFound'

const Login = lazy(() => import('@/pages/auth/Login'))
const Register = lazy(() => import('@/pages/auth/Register'))
const ForgotPassword = lazy(() => import('@/pages/auth/ForgotPassword'))
const ResetPassword = lazy(() => import('@/pages/auth/ResetPassword'))
const Help = lazy(() => import('@/pages/Help'))
const Dashboard = lazy(() => import('@/pages/app/Dashboard'))
const Links = lazy(() => import('@/pages/app/Links'))
const CreateLink = lazy(() => import('@/pages/app/CreateLink'))
const LinkDetail = lazy(() => import('@/pages/app/LinkDetail'))
const Analytics = lazy(() => import('@/pages/app/Analytics'))
const Settings = lazy(() => import('@/pages/app/Settings'))
const AdminOverview = lazy(() => import('@/pages/admin/AdminOverview'))
const AdminUsers = lazy(() => import('@/pages/admin/AdminUsers'))
const AdminLinks = lazy(() => import('@/pages/admin/AdminLinks'))
const AdminSystem = lazy(() => import('@/pages/admin/AdminSystem'))
const AdminAudit = lazy(() => import('@/pages/admin/AdminAudit'))

const page = (el: React.ReactNode) => <Suspense fallback={<PageFallback />}>{el}</Suspense>

function PageFallback() {
  return <div className="min-h-[50vh]" aria-busy="true" />
}

/** Auth pages bounce signed-in users to where they were going. */
function GuestOnly({ children }: { children: React.ReactNode }) {
  const { status } = useAuth()
  const location = useLocation()
  if (status === 'loading') return <FullPageSpinner />
  if (status === 'authenticated') {
    const from = (location.state as { from?: string } | null)?.from
    return <Navigate to={from && from.startsWith('/') ? from : '/app'} replace />
  }
  return <>{children}</>
}

const router = createBrowserRouter([
  {
    element: <PublicLayout />,
    children: [
      { path: '/', element: <Landing /> },
      { path: '/help', element: page(<Help />) },
    ],
  },
  { path: '/login', element: <GuestOnly>{page(<Login />)}</GuestOnly> },
  { path: '/register', element: <GuestOnly>{page(<Register />)}</GuestOnly> },
  { path: '/forgot-password', element: page(<ForgotPassword />) },
  { path: '/reset-password', element: page(<ResetPassword />) },
  {
    path: '/app',
    element: <RequireAuth />,
    children: [
      { index: true, element: page(<Dashboard />) },
      { path: 'links', element: page(<Links />) },
      { path: 'links/new', element: page(<CreateLink />) },
      { path: 'links/:id', element: page(<LinkDetail />) },
      { path: 'analytics', element: page(<Analytics />) },
      { path: 'settings', element: page(<Settings />) },
      { path: 'help', element: page(<Help inApp />) },
    ],
  },
  {
    path: '/admin',
    element: <RequireAuth admin />,
    children: [
      { index: true, element: page(<AdminOverview />) },
      { path: 'users', element: page(<AdminUsers />) },
      { path: 'links', element: page(<AdminLinks />) },
      { path: 'system', element: page(<AdminSystem />) },
      { path: 'audit', element: page(<AdminAudit />) },
    ],
  },
  { path: '/dashboard', element: <Navigate to="/app" replace /> },
  { element: <PublicLayout />, children: [{ path: '*', element: <NotFound /> }] },
])

export default function App() {
  return <RouterProvider router={router} />
}
