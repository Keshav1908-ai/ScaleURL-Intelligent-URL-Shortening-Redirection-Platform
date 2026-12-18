import { isApiError } from '@/api/client'

/** A message safe to show a person, for any thrown value. */
export function errorMessage(error: unknown, fallback = 'Something went wrong. Try again.'): string {
  if (isApiError(error)) {
    if (error.code === 'RATE_LIMIT_EXCEEDED' && error.retryAfterSeconds) {
      return `${error.message} Try again in ${error.retryAfterSeconds}s.`
    }
    return error.message
  }
  if (error instanceof Error && error.message) return error.message
  return fallback
}
