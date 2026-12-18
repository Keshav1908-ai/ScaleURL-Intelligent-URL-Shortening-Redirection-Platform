import { useMemo, useState } from 'react'
import { useForm } from 'react-hook-form'
import { zodResolver } from '@hookform/resolvers/zod'
import { z } from 'zod'
import { CircleCheck, CircleX, LoaderCircle } from 'lucide-react'
import { isApiError } from '@/api/client'
import type { Link } from '@/api/types'
import { Button } from '@/components/ui/button'
import { Field, Input } from '@/components/ui/input'
import { Segmented } from '@/components/ui/misc'
import { useAliasCheck } from '@/hooks/useAliasCheck'
import { useClientConfig } from '@/hooks/usePublic'
import { cn } from '@/lib/cn'
import { errorMessage } from '@/lib/errors'
import { addDays, displayUrl, formatDateTime, isoToLocalInput, localInputToIso, normalizeUrlInput } from '@/lib/format'
import { applyServerErrors } from '@/lib/validation'

export interface LinkFormValues {
  originalUrl: string
  customAlias: string
  title: string
  expiresAt: string | null
}

type ExpiryMode = 'never' | '1' | '7' | '30' | 'custom'

const schema = z.object({
  originalUrl: z
    .string()
    .trim()
    .min(1, 'Enter the destination URL')
    .max(2048, 'URLs can be at most 2,048 characters')
    .refine((v) => {
      try {
        const u = new URL(normalizeUrlInput(v))
        return (u.protocol === 'http:' || u.protocol === 'https:') && u.hostname.includes('.')
      } catch {
        return false
      }
    }, 'Enter a full web address, like https://example.com/page'),
  customAlias: z.string().trim(),
  title: z.string().trim().max(200, 'Titles can be at most 200 characters'),
})
type FormShape = z.infer<typeof schema>

/**
 * Create or edit a link. The alias is fixed after creation (changing it would break every
 * copy already shared), so edit mode shows it read-only.
 */
export function LinkForm({
  link,
  defaultExpiryDays,
  submitLabel,
  onSubmit,
  onCancel,
}: {
  link?: Link
  defaultExpiryDays?: number | null
  submitLabel: string
  onSubmit: (values: LinkFormValues) => Promise<void>
  onCancel?: () => void
}) {
  const editing = !!link
  const { data: config } = useClientConfig()
  const [formError, setFormError] = useState<string | null>(null)

  const initialMode: ExpiryMode = editing ? (link.expiresAt ? 'custom' : 'never') : defaultExpiryDays ? 'custom' : 'never'
  const [expiryMode, setExpiryMode] = useState<ExpiryMode>(initialMode)
  const [customExpiry, setCustomExpiry] = useState(() =>
    editing ? isoToLocalInput(link.expiresAt) : defaultExpiryDays ? isoToLocalInput(addDays(defaultExpiryDays).toISOString()) : '',
  )
  const [expiryError, setExpiryError] = useState<string | null>(null)

  const { register, handleSubmit, formState, watch, setError } = useForm<FormShape>({
    resolver: zodResolver(schema),
    defaultValues: { originalUrl: link?.originalUrl ?? '', customAlias: '', title: link?.title ?? '' },
    mode: 'onTouched',
  })
  const alias = watch('customAlias') ?? ''
  const aliasCheck = useAliasCheck(editing ? '' : alias, config)

  const expiresAt = useMemo(() => {
    if (expiryMode === 'never') return null
    if (expiryMode === 'custom') {
      // Unchanged in edit mode: send the stored instant back verbatim (the input drops seconds).
      if (link?.expiresAt && customExpiry === isoToLocalInput(link.expiresAt)) return link.expiresAt
      return localInputToIso(customExpiry)
    }
    return addDays(Number(expiryMode)).toISOString()
  }, [expiryMode, customExpiry, link?.expiresAt])
  const expiryUnchanged = !!link && expiresAt === link.expiresAt

  const submit = handleSubmit(async (v) => {
    setFormError(null)
    setExpiryError(null)
    if (expiryMode === 'custom') {
      if (!expiresAt) return setExpiryError('Pick a date and time, or choose "Never".')
      if (!expiryUnchanged && new Date(expiresAt).getTime() <= Date.now() + 60_000) return setExpiryError('The expiry must be at least a minute from now.')
    }
    if (!editing && v.customAlias && (aliasCheck.state === 'invalid' || aliasCheck.state === 'taken')) {
      setError('customAlias', { message: aliasCheck.message ?? 'That alias is not available.' })
      return
    }
    try {
      await onSubmit({ originalUrl: normalizeUrlInput(v.originalUrl), customAlias: v.customAlias, title: v.title, expiresAt })
    } catch (e) {
      if (isApiError(e)) {
        if (e.code === 'ALIAS_UNAVAILABLE' || e.code === 'INVALID_ALIAS') return setError('customAlias', { message: e.message })
        if (e.code === 'INVALID_URL') return setError('originalUrl', { message: e.message })
        if (e.code === 'INVALID_EXPIRATION') return setExpiryError(e.message)
        if (applyServerErrors(e, setError, ['originalUrl', 'customAlias', 'title'])) return
      }
      setFormError(errorMessage(e))
    }
  })

  const base = config ? displayUrl(config.shortBaseUrl) : ''

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-5">
      {formError && (
        <p role="alert" className="rounded-control border border-bad/30 bg-bad-soft px-3 py-2 text-sm text-bad">
          {formError}
        </p>
      )}

      <Field label="Destination URL" htmlFor="originalUrl" error={formState.errors.originalUrl?.message} hint="Where visitors end up. Only http and https addresses on the public internet are accepted.">
        <Input id="originalUrl" inputMode="url" autoComplete="url" spellCheck={false} autoFocus={!editing} placeholder="https://example.com/a/long/path?utm_source=newsletter" className="code-text" aria-invalid={!!formState.errors.originalUrl} {...register('originalUrl')} />
      </Field>

      {editing ? (
        <Field label="Short link" htmlFor="short" hint="Short links cannot be renamed, so copies already shared keep working.">
          <Input id="short" value={displayUrl(link.shortUrl)} readOnly className="code-text text-muted" />
        </Field>
      ) : (
        <Field
          label={
            <>
              Custom alias <span className="font-normal text-muted">(optional)</span>
            </>
          }
          htmlFor="customAlias"
          error={formState.errors.customAlias?.message ?? (aliasCheck.state === 'taken' || aliasCheck.state === 'invalid' ? (aliasCheck.message ?? undefined) : undefined)}
          hint={`Leave empty for a random ${config?.defaultCodeLength ?? 7}-character code. ${config?.aliasMinLength ?? 3}–${config?.aliasMaxLength ?? 50} letters, numbers, hyphens or underscores.`}
        >
          <div className={cn('flex items-center rounded-control border border-line-strong bg-sunken pl-3 focus-within:border-primary focus-within:ring-3 focus-within:ring-primary/25', (formState.errors.customAlias || aliasCheck.state === 'taken' || aliasCheck.state === 'invalid') && 'border-bad')}>
            <span className="code-text shrink-0 text-muted">{base}/</span>
            <input id="customAlias" spellCheck={false} autoComplete="off" placeholder="spring-sale" maxLength={config?.aliasMaxLength ?? 50} className="code-text h-9 min-w-0 flex-1 bg-transparent pr-2 text-ink placeholder:text-muted/70 focus:outline-none" {...register('customAlias')} />
            <span className="flex shrink-0 items-center pr-3 text-[13px]" aria-live="polite">
              {aliasCheck.state === 'checking' && <LoaderCircle className="size-4 animate-spin text-muted" aria-label="Checking availability" />}
              {aliasCheck.state === 'available' && (
                <span className="flex items-center gap-1 text-good">
                  <CircleCheck className="size-4" aria-hidden /> Available
                </span>
              )}
              {(aliasCheck.state === 'taken' || aliasCheck.state === 'invalid') && <CircleX className="size-4 text-bad" aria-hidden />}
            </span>
          </div>
        </Field>
      )}

      <Field
        label={
          <>
            Title <span className="font-normal text-muted">(optional)</span>
          </>
        }
        htmlFor="title"
        error={formState.errors.title?.message}
        hint="A name only you see, to find the link later."
      >
        <Input id="title" placeholder="Spring newsletter, hero button" maxLength={200} {...register('title')} />
      </Field>

      <fieldset className="flex flex-col gap-2">
        <legend className="mb-1.5 text-[13px] font-medium text-ink-2">Expires</legend>
        <Segmented
          label="Expiry"
          value={expiryMode}
          onChange={(m) => {
            setExpiryMode(m)
            setExpiryError(null)
            if (m === 'custom' && !customExpiry) setCustomExpiry(isoToLocalInput(addDays(14).toISOString()))
          }}
          options={[
            { value: 'never', label: 'Never' },
            { value: '1', label: '1 day' },
            { value: '7', label: '7 days' },
            { value: '30', label: '30 days' },
            { value: 'custom', label: 'Pick a date' },
          ]}
          className="flex-wrap self-start"
        />
        {expiryMode === 'custom' && (
          <Input type="datetime-local" aria-label="Expiry date and time" value={customExpiry} min={isoToLocalInput(new Date().toISOString())} onChange={(e) => setCustomExpiry(e.target.value)} className="max-w-64" aria-invalid={!!expiryError} />
        )}
        {expiryError ? (
          <p role="alert" className="text-[13px] text-bad">{expiryError}</p>
        ) : (
          <p className="text-[13px] text-muted">
            {expiresAt ? `Stops redirecting ${formatDateTime(expiresAt)} and answers 410 Gone after that.` : 'Keeps redirecting until you disable or delete it.'}
          </p>
        )}
      </fieldset>

      <div className="flex justify-end gap-2 border-t border-line pt-5">
        {onCancel && (
          <Button type="button" variant="secondary" onClick={onCancel}>
            Cancel
          </Button>
        )}
        <Button type="submit" loading={formState.isSubmitting}>
          {submitLabel}
        </Button>
      </div>
    </form>
  )
}
