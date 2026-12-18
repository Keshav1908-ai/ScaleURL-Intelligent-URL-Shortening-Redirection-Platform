import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { Tabs } from 'radix-ui'
import { Laptop, LogOut, Monitor, Moon, Sun } from 'lucide-react'
import { toast } from 'sonner'
import { accountApi } from '@/api/endpoints'
import { isApiError } from '@/api/client'
import type { Preferences, Session, ThemePreference } from '@/api/types'
import { PageHeader } from '@/components/layout/PageHeader'
import { PasswordInput } from '@/components/PasswordInput'
import { PasswordRules } from '@/components/PasswordRules'
import { Button } from '@/components/ui/button'
import { ConfirmDialog } from '@/components/ui/dialog'
import { Field, Input, NativeSelect } from '@/components/ui/input'
import { Badge, ErrorNotice, Panel, Skeleton } from '@/components/ui/misc'
import { useAuth } from '@/features/auth'
import { useClientConfig } from '@/hooks/usePublic'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { cn } from '@/lib/cn'
import { errorMessage } from '@/lib/errors'
import { formatDate, formatDateTime, formatRelative } from '@/lib/format'
import { setTheme } from '@/lib/theme'
import { applyServerErrors, emailSchema, passwordSchema } from '@/lib/validation'

const TABS = [
  { value: 'profile', label: 'Profile' },
  { value: 'security', label: 'Password and sessions' },
  { value: 'preferences', label: 'Preferences' },
]

export default function Settings() {
  useDocumentTitle('Settings')
  const [params, setParams] = useSearchParams()
  const tab = TABS.some((t) => t.value === params.get('tab')) ? params.get('tab')! : 'profile'

  return (
    <>
      <PageHeader title="Settings" description="Your account, sign-in security and defaults for new links." />
      <Tabs.Root value={tab} onValueChange={(v) => setParams(v === 'profile' ? {} : { tab: v }, { replace: true })}>
        <Tabs.List className="mb-6 flex gap-1 border-b border-line" aria-label="Settings sections">
          {TABS.map((t) => (
            <Tabs.Trigger
              key={t.value}
              value={t.value}
              className="-mb-px cursor-pointer border-b-2 border-transparent px-3 pb-2.5 pt-1 text-sm text-muted hover:text-ink data-[state=active]:border-primary data-[state=active]:font-medium data-[state=active]:text-ink"
            >
              {t.label}
            </Tabs.Trigger>
          ))}
        </Tabs.List>
        <div className="max-w-2xl">
          <Tabs.Content value="profile">
            <ProfileSection />
          </Tabs.Content>
          <Tabs.Content value="security" className="flex flex-col gap-6">
            <PasswordSection />
            <SessionsSection />
          </Tabs.Content>
          <Tabs.Content value="preferences">
            <PreferencesSection />
          </Tabs.Content>
        </div>
      </Tabs.Root>
    </>
  )
}

function Section({ title, description, children }: { title: string; description?: string; children: React.ReactNode }) {
  return (
    <Panel className="p-5 sm:p-6">
      <h2 className="text-[15px] font-semibold text-ink">{title}</h2>
      {description && <p className="mt-0.5 text-[13px] text-muted">{description}</p>}
      <div className="mt-5">{children}</div>
    </Panel>
  )
}

// ---------------------------------------------------------------------------

const profileSchema = z.object({
  name: z.string().trim().min(1, 'Enter your name').max(100, 'Name can be at most 100 characters'),
  email: emailSchema,
  currentPassword: z.string(),
})

function ProfileSection() {
  const { user, updateUser } = useAuth()
  const { register, handleSubmit, formState, watch, setError, reset } = useForm<z.infer<typeof profileSchema>>({
    resolver: zodResolver(profileSchema),
    defaultValues: { name: user?.name ?? '', email: user?.email ?? '', currentPassword: '' },
  })
  const emailChanged = (watch('email') ?? '').trim().toLowerCase() !== user?.email.toLowerCase()

  const onSubmit = handleSubmit(async (v) => {
    if (emailChanged && !v.currentPassword) {
      setError('currentPassword', { message: 'Enter your current password to change your email' })
      return
    }
    try {
      const updated = await accountApi.updateProfile({ name: v.name.trim(), email: v.email.trim(), currentPassword: emailChanged ? v.currentPassword : undefined })
      updateUser(updated)
      reset({ name: updated.name, email: updated.email, currentPassword: '' })
      toast.success('Profile saved')
    } catch (e) {
      if (isApiError(e) && e.code === 'EMAIL_ALREADY_REGISTERED') return setError('email', { message: e.message })
      if (isApiError(e) && e.code === 'INVALID_CREDENTIALS') return setError('currentPassword', { message: 'That password is not correct' })
      if (!applyServerErrors(e, setError, ['name', 'email', 'currentPassword'])) toast.error(errorMessage(e))
    }
  })

  return (
    <Section title="Profile" description={user ? `Member since ${formatDate(user.createdAt)}` : undefined}>
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        <Field label="Name" htmlFor="name" error={formState.errors.name?.message}>
          <Input id="name" autoComplete="name" aria-invalid={!!formState.errors.name} {...register('name')} />
        </Field>
        <Field label="Email" htmlFor="email" error={formState.errors.email?.message}>
          <Input id="email" type="email" autoComplete="email" aria-invalid={!!formState.errors.email} {...register('email')} />
        </Field>
        {emailChanged && (
          <Field label="Current password" htmlFor="currentPassword" error={formState.errors.currentPassword?.message} hint="Required to change the email you sign in with.">
            <PasswordInput id="currentPassword" autoComplete="current-password" aria-invalid={!!formState.errors.currentPassword} {...register('currentPassword')} />
          </Field>
        )}
        <div className="flex justify-end">
          <Button type="submit" loading={formState.isSubmitting} disabled={!formState.isDirty}>
            Save profile
          </Button>
        </div>
      </form>
    </Section>
  )
}

// ---------------------------------------------------------------------------

const passwordFormSchema = z
  .object({ currentPassword: z.string().min(1, 'Enter your current password'), newPassword: passwordSchema, confirm: z.string() })
  .refine((v) => v.newPassword === v.confirm, { path: ['confirm'], message: 'Passwords do not match' })
  .refine((v) => v.newPassword !== v.currentPassword, { path: ['newPassword'], message: 'Choose a password you have not used here' })

function PasswordSection() {
  const qc = useQueryClient()
  const { register, handleSubmit, formState, watch, setError, reset } = useForm<z.infer<typeof passwordFormSchema>>({ resolver: zodResolver(passwordFormSchema), mode: 'onTouched' })
  const onSubmit = handleSubmit(async (v) => {
    try {
      await accountApi.changePassword({ currentPassword: v.currentPassword, newPassword: v.newPassword })
      reset({ currentPassword: '', newPassword: '', confirm: '' })
      void qc.invalidateQueries({ queryKey: ['sessions'] })
      toast.success('Password changed', { description: 'Your other sessions were signed out.' })
    } catch (e) {
      if (isApiError(e) && e.code === 'INVALID_CREDENTIALS') return setError('currentPassword', { message: 'That password is not correct' })
      if (!applyServerErrors(e, setError, ['currentPassword', 'newPassword'])) toast.error(errorMessage(e))
    }
  })
  return (
    <Section title="Change password" description="Changing it signs you out everywhere except this browser.">
      <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
        <Field label="Current password" htmlFor="cur" error={formState.errors.currentPassword?.message}>
          <PasswordInput id="cur" autoComplete="current-password" aria-invalid={!!formState.errors.currentPassword} {...register('currentPassword')} />
        </Field>
        <Field label="New password" htmlFor="new" error={formState.errors.newPassword?.type === 'server' || formState.errors.newPassword?.message?.startsWith('Choose') ? formState.errors.newPassword?.message : undefined}>
          <PasswordInput id="new" autoComplete="new-password" aria-invalid={!!formState.errors.newPassword} {...register('newPassword')} />
        </Field>
        <PasswordRules value={watch('newPassword') ?? ''} />
        <Field label="Confirm new password" htmlFor="confirm" error={formState.errors.confirm?.message}>
          <PasswordInput id="confirm" autoComplete="new-password" aria-invalid={!!formState.errors.confirm} {...register('confirm')} />
        </Field>
        <div className="flex justify-end">
          <Button type="submit" loading={formState.isSubmitting}>
            Change password
          </Button>
        </div>
      </form>
    </Section>
  )
}

function SessionsSection() {
  const qc = useQueryClient()
  const sessions = useQuery({ queryKey: ['sessions'], queryFn: accountApi.sessions })
  const [target, setTarget] = useState<Session | null>(null)
  const revoke = useMutation({
    mutationFn: (s: Session) => accountApi.revokeSession(s.id),
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['sessions'] })
      toast.success('Session signed out')
      setTarget(null)
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  return (
    <Section title="Where you are signed in" description="Each browser keeps its own session. Signing one out takes effect within 15 minutes, when its access token expires.">
      {sessions.isLoading ? (
        <div className="flex flex-col gap-2">
          <Skeleton className="h-14 w-full" />
          <Skeleton className="h-14 w-full" />
        </div>
      ) : sessions.isError ? (
        <ErrorNotice message={errorMessage(sessions.error)} onRetry={() => sessions.refetch()} />
      ) : (
        <ul className="-mx-5 divide-y divide-line border-y border-line sm:-mx-6">
          {sessions.data?.map((s) => (
            <li key={s.id} className="flex items-center gap-4 px-5 py-3 sm:px-6">
              <Laptop className="size-5 shrink-0 text-muted" aria-hidden />
              <div className="min-w-0 flex-1">
                <p className="flex flex-wrap items-center gap-2 text-sm font-medium text-ink">
                  {s.device}
                  {s.current && <Badge tone="good">This browser</Badge>}
                  {s.rememberMe && <Badge>Remembered</Badge>}
                </p>
                <p className="text-[13px] text-muted">
                  Signed in {formatDateTime(s.signedInAt)}, active {formatRelative(s.lastActiveAt)}
                </p>
              </div>
              {!s.current && (
                <Button variant="ghost" size="sm" onClick={() => setTarget(s)}>
                  <LogOut />
                  Sign out
                </Button>
              )}
            </li>
          ))}
        </ul>
      )}
      <ConfirmDialog
        open={!!target}
        onOpenChange={(o) => !o && setTarget(null)}
        title="Sign out this session?"
        description={target ? `${target.device} will need to sign in again.` : ''}
        confirmLabel="Sign out session"
        loading={revoke.isPending}
        onConfirm={() => target && revoke.mutate(target)}
      />
    </Section>
  )
}

// ---------------------------------------------------------------------------

function PreferencesSection() {
  const { user, updateUser } = useAuth()
  const { data: config } = useClientConfig()
  const prefs = user?.preferences
  const [theme, setThemeState] = useState<ThemePreference>(prefs?.theme ?? 'dark')
  const [expiry, setExpiry] = useState<string>(prefs?.defaultExpiryDays ? String(prefs.defaultExpiryDays) : '')
  const [length, setLength] = useState<number>(prefs?.shortCodeLength ?? config?.defaultCodeLength ?? 7)

  const save = useMutation({
    mutationFn: (p: Preferences) => accountApi.updatePreferences(p),
    onSuccess: (p) => {
      if (user) updateUser({ ...user, preferences: p })
      setTheme(p.theme)
      toast.success('Preferences saved')
    },
    onError: (e) => toast.error(errorMessage(e)),
  })

  const min = config?.minCodeLength ?? 5
  const max = config?.maxCodeLength ?? 12
  const themes: { value: ThemePreference; label: string; icon: React.ReactNode }[] = [
    { value: 'light', label: 'Light', icon: <Sun className="size-4" /> },
    { value: 'dark', label: 'Dark', icon: <Moon className="size-4" /> },
    { value: 'system', label: 'Match system', icon: <Monitor className="size-4" /> },
  ]

  return (
    <Section title="Preferences" description="Saved to your account, so they follow you to other browsers.">
      <form
        className="flex flex-col gap-6"
        onSubmit={(e) => {
          e.preventDefault()
          save.mutate({ theme, defaultExpiryDays: expiry ? Number(expiry) : null, shortCodeLength: length })
        }}
      >
        <fieldset>
          <legend className="mb-2 text-[13px] font-medium text-ink-2">Theme</legend>
          <div className="grid grid-cols-3 gap-2" role="radiogroup">
            {themes.map((t) => (
              <button
                key={t.value}
                type="button"
                role="radio"
                aria-checked={theme === t.value}
                onClick={() => {
                  setThemeState(t.value)
                  setTheme(t.value)
                }}
                className={cn(
                  'flex cursor-pointer items-center justify-center gap-2 rounded-control border border-line-strong px-3 py-2.5 text-sm text-ink-2 hover:bg-sunken',
                  theme === t.value && 'border-primary bg-primary-soft text-ink',
                )}
              >
                {t.icon}
                {t.label}
              </button>
            ))}
          </div>
        </fieldset>

        <Field label="Default expiry for new links" htmlFor="expiry" hint="Pre-selected on the new link form. You can still change it per link.">
          <NativeSelect id="expiry" value={expiry} onChange={(e) => setExpiry(e.target.value)} className="max-w-64">
            <option value="">Never expire</option>
            <option value="1">1 day</option>
            <option value="7">7 days</option>
            <option value="30">30 days</option>
            <option value="90">90 days</option>
            <option value="365">1 year</option>
          </NativeSelect>
        </Field>

        <Field label="Generated code length" htmlFor="len" hint={`Applies to random codes, not aliases. Longer codes are harder to guess. Example: ${'aZ3kP9xQ2mW7'.slice(0, length)}`}>
          <div className="flex items-center gap-4">
            <input id="len" type="range" min={min} max={max} value={length} onChange={(e) => setLength(Number(e.target.value))} className="w-56 accent-[var(--primary)]" />
            <span className="tabular w-24 text-sm text-ink">{length} characters</span>
          </div>
        </Field>

        <div className="flex justify-end border-t border-line pt-5">
          <Button type="submit" loading={save.isPending}>
            Save preferences
          </Button>
        </div>
      </form>
    </Section>
  )
}
