import { useSyncExternalStore } from 'react'
import type { ThemePreference } from '@/api/types'

const KEY = 'scaleurl.theme'
const media = typeof window !== 'undefined' ? window.matchMedia('(prefers-color-scheme: dark)') : null
const listeners = new Set<() => void>()

function read(): ThemePreference {
  try {
    const v = localStorage.getItem(KEY)
    return v === 'light' || v === 'dark' || v === 'system' ? v : 'dark'
  } catch {
    return 'dark'
  }
}

let current: ThemePreference = read()

function apply() {
  const dark = current === 'dark' || (current === 'system' && !!media?.matches)
  document.documentElement.classList.toggle('dark', dark)
}

media?.addEventListener('change', () => {
  if (current === 'system') {
    apply()
    listeners.forEach((l) => l())
  }
})

export function setTheme(theme: ThemePreference) {
  current = theme
  try {
    localStorage.setItem(KEY, theme)
  } catch {
    /* private mode */
  }
  apply()
  listeners.forEach((l) => l())
}

export const getTheme = () => current
export const resolvedTheme = (): 'light' | 'dark' =>
  current === 'dark' || (current === 'system' && !!media?.matches) ? 'dark' : 'light'

function subscribe(l: () => void) {
  listeners.add(l)
  return () => listeners.delete(l)
}

export function useTheme() {
  const theme = useSyncExternalStore(subscribe, getTheme)
  const resolved = useSyncExternalStore(subscribe, resolvedTheme)
  return { theme, resolved, setTheme }
}
