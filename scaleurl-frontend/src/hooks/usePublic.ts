import { useQuery } from '@tanstack/react-query'
import { publicApi } from '@/api/endpoints'

export function useClientConfig() {
  return useQuery({ queryKey: ['public', 'config'], queryFn: publicApi.config, staleTime: 10 * 60_000 })
}

export function usePlatformStats() {
  return useQuery({ queryKey: ['public', 'stats'], queryFn: publicApi.stats, staleTime: 60_000 })
}
