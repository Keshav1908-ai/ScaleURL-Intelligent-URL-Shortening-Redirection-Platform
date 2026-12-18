import { z } from 'zod'
import type { FieldValues, Path, UseFormSetError } from 'react-hook-form'
import { isApiError } from '@/api/client'

// Mirrors com.scaleurl.dto.request.ValidationPatterns so errors show before the round-trip.
export const PASSWORD_RULES = [
  { test: (v: string) => v.length >= 8 && v.length <= 72, label: '8 to 72 characters' },
  { test: (v: string) => /[a-z]/.test(v), label: 'A lower-case letter' },
  { test: (v: string) => /[A-Z]/.test(v), label: 'An upper-case letter' },
  { test: (v: string) => /\d/.test(v), label: 'A number' },
]

export const passwordSchema = z
  .string()
  .min(1, 'Enter a password')
  .refine((v) => PASSWORD_RULES.every((r) => r.test(v)), 'Use 8–72 characters with an upper-case letter, a lower-case letter and a number')

export const emailSchema = z
  .string()
  .trim()
  .min(1, 'Enter your email address')
  .max(254, 'Email is too long')
  .regex(/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/, 'Enter a valid email address')

/** Copies server-side field errors onto the form; returns true if any were applied. */
export function applyServerErrors<T extends FieldValues>(error: unknown, setError: UseFormSetError<T>, fields: readonly string[]): boolean {
  if (!isApiError(error) || error.fieldErrors.length === 0) return false
  let applied = false
  for (const fe of error.fieldErrors) {
    if (fields.includes(fe.field)) {
      setError(fe.field as Path<T>, { type: 'server', message: fe.message })
      applied = true
    }
  }
  return applied
}
