import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { toast } from 'sonner'
import { authApi } from '@/api/endpoints'
import { AuthLayout } from '@/components/layout/AuthLayout'
import { PasswordInput } from '@/components/PasswordInput'
import { PasswordRules } from '@/components/PasswordRules'
import { Button } from '@/components/ui/button'
import { Field } from '@/components/ui/input'
import { errorMessage } from '@/lib/errors'
import { passwordSchema } from '@/lib/validation'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

const schema = z
  .object({ password: passwordSchema, confirm: z.string() })
  .refine((v) => v.password === v.confirm, { path: ['confirm'], message: 'Passwords do not match' })

export default function ResetPassword() {
  useDocumentTitle('Choose a new password')
  const [params] = useSearchParams()
  const token = params.get('token') ?? ''
  const navigate = useNavigate()
  const [formError, setFormError] = useState<string | null>(null)
  const { register, handleSubmit, formState, watch } = useForm<{ password: string; confirm: string }>({ resolver: zodResolver(schema), mode: 'onTouched' })

  const onSubmit = handleSubmit(async ({ password }) => {
    setFormError(null)
    try {
      await authApi.resetPassword(token, password)
      toast.success('Password updated. Sign in with your new password.')
      navigate('/login', { replace: true })
    } catch (e) {
      setFormError(errorMessage(e))
    }
  })

  if (!token) {
    return (
      <AuthLayout title="This reset link is incomplete" description="Open the link from your email again, or request a new one.">
        <Button asChild size="lg" className="w-full">
          <Link to="/forgot-password">Request a new link</Link>
        </Button>
      </AuthLayout>
    )
  }

  return (
    <AuthLayout title="Choose a new password" description="Signing in again will be required on all your devices.">
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        {formError && (
          <div role="alert" className="rounded-control border border-bad/30 bg-bad-soft px-3 py-2 text-sm text-bad">
            {formError}{' '}
            <Link to="/forgot-password" className="font-medium underline">Request a new link</Link>
          </div>
        )}
        <Field label="New password" htmlFor="password">
          <PasswordInput id="password" autoComplete="new-password" autoFocus {...register('password')} />
        </Field>
        <PasswordRules value={watch('password') ?? ''} />
        <Field label="Confirm new password" htmlFor="confirm" error={formState.errors.confirm?.message}>
          <PasswordInput id="confirm" autoComplete="new-password" aria-invalid={!!formState.errors.confirm} {...register('confirm')} />
        </Field>
        <Button type="submit" size="lg" loading={formState.isSubmitting} className="mt-2">
          Update password
        </Button>
      </form>
    </AuthLayout>
  )
}
