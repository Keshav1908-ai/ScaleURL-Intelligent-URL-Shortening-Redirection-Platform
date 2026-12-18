import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Link } from 'react-router-dom'
import { MailCheck } from 'lucide-react'
import { authApi } from '@/api/endpoints'
import { AuthLayout } from '@/components/layout/AuthLayout'
import { Button } from '@/components/ui/button'
import { Field, Input } from '@/components/ui/input'
import { errorMessage } from '@/lib/errors'
import { emailSchema } from '@/lib/validation'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

const schema = z.object({ email: emailSchema })

export default function ForgotPassword() {
  useDocumentTitle('Reset password')
  const [sentTo, setSentTo] = useState<string | null>(null)
  const [formError, setFormError] = useState<string | null>(null)
  const { register, handleSubmit, formState } = useForm<{ email: string }>({ resolver: zodResolver(schema) })

  const onSubmit = handleSubmit(async ({ email }) => {
    setFormError(null)
    try {
      await authApi.forgotPassword(email.trim())
      setSentTo(email.trim())
    } catch (e) {
      setFormError(errorMessage(e))
    }
  })

  if (sentTo) {
    return (
      <AuthLayout title="Check your email" footer={<Link to="/login" className="font-medium text-primary hover:underline">Back to sign in</Link>}>
        <div className="flex gap-3 rounded-control border border-line bg-panel p-4 text-sm text-ink-2">
          <MailCheck className="mt-0.5 size-5 shrink-0 text-good" aria-hidden />
          <p>
            If an account exists for <strong className="text-ink">{sentTo}</strong>, a reset link is on its way. It works once and expires in 30 minutes.
          </p>
        </div>
        <p className="mt-4 text-[13px] text-muted">
          Running ScaleURL locally? No email is sent in development. The reset link is written to the backend log instead.
        </p>
      </AuthLayout>
    )
  }

  return (
    <AuthLayout
      title="Reset your password"
      description="Enter the email you signed up with and we will send you a reset link."
      footer={<Link to="/login" className="font-medium text-primary hover:underline">Back to sign in</Link>}
    >
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        {formError && <p role="alert" className="rounded-control border border-bad/30 bg-bad-soft px-3 py-2 text-sm text-bad">{formError}</p>}
        <Field label="Email" htmlFor="email" error={formState.errors.email?.message}>
          <Input id="email" type="email" autoComplete="email" autoFocus aria-invalid={!!formState.errors.email} {...register('email')} />
        </Field>
        <Button type="submit" size="lg" loading={formState.isSubmitting}>
          Send reset link
        </Button>
      </form>
    </AuthLayout>
  )
}
