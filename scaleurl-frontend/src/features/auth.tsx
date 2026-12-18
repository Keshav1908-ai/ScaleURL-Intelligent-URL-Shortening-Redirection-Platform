import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { announceSignIn, onSessionChange, refreshSession, setSession } from '@/api/client'
import { accountApi, authApi } from '@/api/endpoints'
import type { AuthResponse, User } from '@/api/types'
import { queryClient } from '@/lib/queryClient'
import { getTheme, setTheme } from '@/lib/theme'

// Set while a refresh cookie probably exists, so first-time visitors skip a refresh call
// that can only fail. Holds no credential.
const HINT = 'scaleurl.session-hint'
const hint = {
  get: () => {
    try {
      return localStorage.getItem(HINT) === '1'
    } catch {
      return true
    }
  },
  set: (on: boolean) => {
    try {
      if (on) localStorage.setItem(HINT, '1')
      else localStorage.removeItem(HINT)
    } catch {
      /* private mode */
    }
  },
}

type Status = 'loading' | 'authenticated' | 'anonymous'

interface AuthContextValue {
  status: Status
  user: User | null
  login: (email: string, password: string, rememberMe: boolean) => Promise<User>
  register: (name: string, email: string, password: string) => Promise<User>
  logout: () => Promise<void>
  /** Replace the cached user after a profile or preference change. */
  updateUser: (user: User) => void
}

const AuthContext = createContext<AuthContextValue | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<Status>('loading')
  const [user, setUser] = useState<User | null>(null)

  useEffect(() => {
    const off = onSessionChange((session) => {
      hint.set(!!session)
      if (session) {
        setUser(session.user)
        setStatus('authenticated')
      } else {
        setUser(null)
        setStatus('anonymous')
        queryClient.removeQueries({ predicate: (q) => q.queryKey[0] !== 'public' })
      }
    })
    // Restore the session from the refresh cookie on first load.
    if (hint.get()) refreshSession().catch(() => setStatus('anonymous'))
    else setStatus('anonymous')
    return () => {
      off()
    }
  }, [])

  const begin = useCallback((session: AuthResponse) => {
    setSession(session)
    announceSignIn()
    return session.user
  }, [])

  // Signing in adopts the theme saved to the account.
  const login = useCallback(
    async (email: string, password: string, rememberMe: boolean) => {
      const user = begin(await authApi.login({ email, password, rememberMe }))
      if (user.preferences?.theme) setTheme(user.preferences.theme)
      return user
    },
    [begin],
  )

  // A new account starts with the theme the visitor already chose on this device.
  const register = useCallback(
    async (name: string, email: string, password: string) => {
      const user = begin(await authApi.register({ name, email, password }))
      const theme = getTheme()
      if (user.preferences && user.preferences.theme !== theme) {
        try {
          const preferences = await accountApi.updatePreferences({ ...user.preferences, theme })
          const updated = { ...user, preferences }
          setUser(updated)
          return updated
        } catch {
          /* non-critical: the account keeps its default theme */
        }
      }
      return user
    },
    [begin],
  )

  const logout = useCallback(async () => {
    try {
      await authApi.logout()
    } finally {
      setSession(null)
      queryClient.clear()
    }
  }, [])

  const value = useMemo<AuthContextValue>(
    () => ({ status, user, login, register, logout, updateUser: setUser }),
    [status, user, login, register, logout],
  )

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used inside <AuthProvider>')
  return ctx
}
