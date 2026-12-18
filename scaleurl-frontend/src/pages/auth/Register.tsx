import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Link, useNavigate } from 'react-router-dom'
import { toast } from 'sonner'
import { AuthLayout } from '@/components/layout/AuthLayout'
import { PasswordInput } from '@/components/PasswordInput'
import { PasswordRules } from '@/components/PasswordRules'
import { Button } from '@/components/ui/button'
import { Field, Input } from '@/components/ui/input'
import { useAuth } from '@/features/auth'
import { isApiError } from '@/api/client'
import { errorMessage } from '@/lib/errors'
import { applyServerErrors, emailSchema, passwordSchema } from '@/lib/validation'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

const schema = z
  .object({
    name: z.string().trim().min(1, 'Enter your name').max(100, 'Name can be at most 100 characters'),
    email: emailSchema,
    password: passwordSchema,
    confirm: z.string(),
  })
  .refine((v) => v.password === v.confirm, { path: ['confirm'], message: 'Passwords do not match' })
type Values = z.infer<typeof schema>

export default function Register() {
  useDocumentTitle('Create account')
  const { register: signUp } = useAuth()
  const navigate = useNavigate()
  const [formError, setFormError] = useState<string | null>(null)
  const { register, handleSubmit, formState, watch, setError } = useForm<Values>({ resolver: zodResolver(schema), mode: 'onTouched' })
  const password = watch('password') ?? ''

  const onSubmit = handleSubmit(async (v) => {
    setFormError(null)
    try {
      await signUp(v.name.trim(), v.email.trim(), v.password)
      toast.success('Account created')
      navigate('/app', { replace: true })
    } catch (e) {
      if (isApiError(e) && e.code === 'EMAIL_ALREADY_REGISTERED') {
        setError('email', { message: 'An account with this email already exists. Sign in instead.' })
      } else if (!applyServerErrors(e, setError, ['name', 'email', 'password'])) {
        setFormError(errorMessage(e))
      }
    }
  })

  return (
    <AuthLayout
      title="Create your account"
      description="Keep your links, edit them later, and see every click."
      footer={
        <>
          Already have an account?{' '}
          <Link to="/login" className="font-medium text-primary hover:underline">
            Sign in
          </Link>
        </>
      }
    >
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        {formError && (
          <p role="alert" className="rounded-control border border-bad/30 bg-bad-soft px-3 py-2 text-sm text-bad">
            {formError}
          </p>
        )}
        <Field label="Name" htmlFor="name" error={formState.errors.name?.message}>
          <Input id="name" autoComplete="name" autoFocus aria-invalid={!!formState.errors.name} {...register('name')} />
        </Field>
        <Field label="Email" htmlFor="email" error={formState.errors.email?.message}>
          <Input id="email" type="email" autoComplete="email" aria-invalid={!!formState.errors.email} {...register('email')} />
        </Field>
        <Field label="Password" htmlFor="password" error={formState.errors.password?.type === 'server' ? formState.errors.password.message : undefined}>
          <PasswordInput id="password" autoComplete="new-password" aria-invalid={!!formState.errors.password} {...register('password')} />
        </Field>
        <PasswordRules value={password} />
        <Field label="Confirm password" htmlFor="confirm" error={formState.errors.confirm?.message}>
          <PasswordInput id="confirm" autoComplete="new-password" aria-invalid={!!formState.errors.confirm} {...register('confirm')} />
        </Field>
        <Button type="submit" size="lg" loading={formState.isSubmitting} className="mt-2">
          Create account
        </Button>
      </form>
    </AuthLayout>
  )
}
