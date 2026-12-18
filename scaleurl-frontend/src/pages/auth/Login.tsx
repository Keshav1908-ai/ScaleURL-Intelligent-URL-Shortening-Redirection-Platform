import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { toast } from 'sonner'
import { AuthLayout } from '@/components/layout/AuthLayout'
import { PasswordInput } from '@/components/PasswordInput'
import { Button } from '@/components/ui/button'
import { Field, Input } from '@/components/ui/input'
import { Checkbox } from '@/components/ui/misc'
import { useAuth } from '@/features/auth'
import { errorMessage } from '@/lib/errors'
import { emailSchema } from '@/lib/validation'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

const schema = z.object({ email: emailSchema, password: z.string().min(1, 'Enter your password') })
type Values = z.infer<typeof schema>

export default function Login() {
  useDocumentTitle('Sign in')
  const { login } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const from = (location.state as { from?: string } | null)?.from ?? '/app'
  const [rememberMe, setRememberMe] = useState(true)
  const [formError, setFormError] = useState<string | null>(null)
  const { register, handleSubmit, formState } = useForm<Values>({ resolver: zodResolver(schema) })

  const onSubmit = handleSubmit(async (v) => {
    setFormError(null)
    try {
      const user = await login(v.email, v.password, rememberMe)
      toast.success(`Signed in as ${user.name}`)
      navigate(from.startsWith('/') ? from : '/app', { replace: true })
    } catch (e) {
      setFormError(errorMessage(e))
    }
  })

  return (
    <AuthLayout
      title="Sign in to ScaleURL"
      description="Manage your links and see how they perform."
      footer={
        <>
          New here?{' '}
          <Link to="/register" className="font-medium text-primary hover:underline">
            Create an account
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
        <Field label="Email" htmlFor="email" error={formState.errors.email?.message}>
          <Input id="email" type="email" autoComplete="email" autoFocus aria-invalid={!!formState.errors.email} {...register('email')} />
        </Field>
        <Field
          label="Password"
          htmlFor="password"
          error={formState.errors.password?.message}
          aside={
            <Link to="/forgot-password" className="text-[13px] text-primary hover:underline">
              Forgot password?
            </Link>
          }
        >
          <PasswordInput id="password" autoComplete="current-password" aria-invalid={!!formState.errors.password} {...register('password')} />
        </Field>
        <label className="flex cursor-pointer items-center gap-2 text-sm text-ink-2">
          <Checkbox checked={rememberMe} onCheckedChange={(c) => setRememberMe(c === true)} />
          Keep me signed in for 30 days
        </label>
        <Button type="submit" size="lg" loading={formState.isSubmitting} className="mt-2">
          Sign in
        </Button>
      </form>
    </AuthLayout>
  )
}
