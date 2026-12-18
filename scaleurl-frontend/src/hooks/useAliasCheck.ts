import { useQuery } from '@tanstack/react-query'
import { linksApi } from '@/api/endpoints'
import type { ClientConfig } from '@/api/types'
import { useDebounced } from './useDebounced'

export const ALIAS_PATTERN = /^[A-Za-z0-9_-]+$/

/** Client-side alias checks first (instant), then a debounced server availability check. */
export function useAliasCheck(alias: string, config: ClientConfig | undefined) {
  const trimmed = alias.trim()
  const debounced = useDebounced(trimmed, 350)
  let localError: string | null = null
  if (trimmed) {
    const min = config?.aliasMinLength ?? 3
    const max = config?.aliasMaxLength ?? 50
    if (!ALIAS_PATTERN.test(trimmed)) localError = 'Use letters, numbers, hyphens and underscores only.'
    else if (trimmed.length < min) localError = `Aliases need at least ${min} characters.`
    else if (trimmed.length > max) localError = `Aliases can be at most ${max} characters.`
    else if (config?.reservedAliases.includes(trimmed.toLowerCase())) localError = `"${trimmed}" is reserved by ScaleURL.`
  }
  const enabled = !!debounced && !localError && debounced === trimmed
  const query = useQuery({
    queryKey: ['alias-check', debounced.toLowerCase()],
    queryFn: ({ signal }) => linksApi.checkAlias(debounced, signal),
    enabled,
    staleTime: 5_000,
  })
  const state: 'idle' | 'invalid' | 'checking' | 'available' | 'taken' | 'error' = !trimmed
    ? 'idle'
    : localError
      ? 'invalid'
      : !enabled || query.isFetching
        ? 'checking'
        : query.isError
          ? 'error'
          : query.data?.available
            ? 'available'
            : 'taken'
  return { state, message: localError ?? (state === 'taken' ? (query.data?.reason ?? 'That alias is taken.') : null) }
}
