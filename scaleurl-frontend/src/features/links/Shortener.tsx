import { useState, type FormEvent } from 'react'
import { AnimatePresence, motion, useReducedMotion } from 'motion/react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { AtSign, ExternalLink, LoaderCircle, QrCode, X } from 'lucide-react'
import { Link as RouterLink } from 'react-router-dom'
import { linksApi } from '@/api/endpoints'
import { isApiError } from '@/api/client'
import type { Link } from '@/api/types'
import { Button } from '@/components/ui/button'
import { CopyButton } from '@/components/ui/copy-button'
import { useAliasCheck } from '@/hooks/useAliasCheck'
import { useClientConfig } from '@/hooks/usePublic'
import { cn } from '@/lib/cn'
import { errorMessage } from '@/lib/errors'
import { displayUrl, formatDate, normalizeUrlInput } from '@/lib/format'
import { QrDialog } from './QrDialog'
import { useAuth } from '../auth'

/**
 * The landing-page shortener. One field, an optional alias, and the result shown as the
 * long URL collapsing into its short code.
 */
export function Shortener() {
  const { status } = useAuth()
  const signedIn = status === 'authenticated'
  const { data: config } = useClientConfig()
  const qc = useQueryClient()
  const reduce = useReducedMotion()

  const [url, setUrl] = useState('')
  const [alias, setAlias] = useState('')
  const [showAlias, setShowAlias] = useState(false)
  const [fieldError, setFieldError] = useState<string | null>(null)
  const [result, setResult] = useState<{ link: Link; from: string } | null>(null)
  const [qrOpen, setQrOpen] = useState(false)
  const aliasCheck = useAliasCheck(showAlias ? alias : '', config)

  const create = useMutation({
    mutationFn: linksApi.create,
    onSuccess: (link, vars) => {
      setResult({ link, from: vars.originalUrl })
      setUrl('')
      setAlias('')
      setShowAlias(false)
      if (signedIn) void qc.invalidateQueries({ queryKey: ['links'] })
      void qc.invalidateQueries({ queryKey: ['public', 'stats'] })
    },
    onError: (e) => {
      if (isApiError(e) && (e.code === 'ALIAS_UNAVAILABLE' || e.code === 'INVALID_ALIAS')) setShowAlias(true)
      setFieldError(errorMessage(e))
    },
  })

  function submit(e: FormEvent) {
    e.preventDefault()
    setFieldError(null)
    const normalized = normalizeUrlInput(url)
    if (!normalized) {
      setFieldError('Paste a link to shorten.')
      return
    }
    if (showAlias && (aliasCheck.state === 'invalid' || aliasCheck.state === 'taken')) {
      setFieldError(aliasCheck.message)
      return
    }
    create.mutate({ originalUrl: normalized, customAlias: showAlias && alias.trim() ? alias.trim() : null })
  }

  const base = config ? displayUrl(config.shortBaseUrl) : ''

  return (
    <div>
      <form onSubmit={submit} noValidate aria-label="Shorten a link">
        <div
          className={cn(
            'flex flex-col gap-2 rounded-[14px] border border-line-strong bg-panel p-2 shadow-[0_1px_0_0_var(--line)_inset,0_24px_60px_-30px_rgba(10,14,40,0.55)] transition-colors focus-within:border-primary sm:flex-row sm:items-center',
            fieldError && 'border-bad focus-within:border-bad',
          )}
        >
          <label htmlFor="hero-url" className="sr-only">
            Long URL
          </label>
          <input
            id="hero-url"
            value={url}
            onChange={(e) => {
              setUrl(e.target.value)
              setFieldError(null)
            }}
            placeholder="Paste a long link, like example.com/blog/2026/spring-launch"
            autoComplete="url"
            inputMode="url"
            spellCheck={false}
            aria-invalid={!!fieldError}
            aria-describedby={fieldError ? 'hero-error' : undefined}
            className="code-text h-12 min-w-0 flex-1 bg-transparent px-3 text-ink placeholder:font-sans placeholder:text-[15px] placeholder:tracking-normal placeholder:text-muted focus:outline-none"
          />
          <div className="flex items-center gap-2">
            <Button
              type="button"
              variant="ghost"
              size="lg"
              aria-pressed={showAlias}
              onClick={() => setShowAlias((v) => !v)}
              className={cn('px-3', showAlias && 'bg-sunken text-ink')}
            >
              <AtSign />
              Alias
            </Button>
            <Button type="submit" size="lg" loading={create.isPending} className="flex-1 sm:flex-none">
              Shorten link
            </Button>
          </div>
        </div>

        <AnimatePresence initial={false}>
          {showAlias && (
            <motion.div
              initial={reduce ? false : { height: 0, opacity: 0 }}
              animate={{ height: 'auto', opacity: 1 }}
              exit={reduce ? undefined : { height: 0, opacity: 0 }}
              transition={{ duration: 0.18, ease: 'easeOut' }}
              className="overflow-hidden"
            >
              <div className="mt-2 flex items-center gap-0 rounded-[10px] border border-line bg-panel pl-3 focus-within:border-primary">
                <span className="code-text shrink-0 text-muted">{base}/</span>
                <label htmlFor="hero-alias" className="sr-only">
                  Custom alias
                </label>
                <input
                  id="hero-alias"
                  value={alias}
                  onChange={(e) => setAlias(e.target.value)}
                  placeholder="your-alias"
                  maxLength={config?.aliasMaxLength ?? 50}
                  spellCheck={false}
                  autoComplete="off"
                  className="code-text h-10 min-w-0 flex-1 bg-transparent pr-3 text-ink placeholder:text-muted/70 focus:outline-none"
                />
                <AliasStatus state={aliasCheck.state} />
              </div>
              {aliasCheck.message && <p className="mt-1.5 text-[13px] text-bad">{aliasCheck.message}</p>}
            </motion.div>
          )}
        </AnimatePresence>

        {fieldError && (
          <p id="hero-error" role="alert" className="mt-2 text-sm text-bad">
            {fieldError}
          </p>
        )}
      </form>

      <AnimatePresence mode="wait">
        {result && (
          <motion.div
            key={result.link.id}
            initial={reduce ? false : { opacity: 0, y: 6 }}
            animate={{ opacity: 1, y: 0 }}
            exit={reduce ? undefined : { opacity: 0 }}
            transition={{ duration: 0.2 }}
            className="relative mt-4 rounded-[14px] border border-line bg-panel p-4 sm:p-5"
          >
            <div className="flex items-start justify-between gap-3">
              <CollapsingUrl from={result.from} />
              <Button variant="ghost" size="icon-sm" aria-label="Dismiss result" onClick={() => setResult(null)}>
                <X />
              </Button>
            </div>
            <ShortCodeReveal shortUrl={result.link.shortUrl} code={result.link.shortCode} />
            <div className="mt-4 flex flex-wrap items-center gap-2">
              <CopyButton value={result.link.shortUrl} label="Copy link" variant="primary" />
              <Button variant="secondary" size="sm" onClick={() => setQrOpen(true)}>
                <QrCode />
                QR code
              </Button>
              <Button variant="ghost" size="sm" asChild>
                <a href={result.link.shortUrl} target="_blank" rel="noreferrer">
                  <ExternalLink />
                  Open
                </a>
              </Button>
              <p className="ml-auto text-[13px] text-muted">
                {signedIn ? (
                  <>
                    Saved to <RouterLink to={`/app/links/${result.link.id}`} className="text-primary hover:underline">your links</RouterLink>
                    {result.link.expiresAt && <>, expires {formatDate(result.link.expiresAt)}</>}
                  </>
                ) : (
                  <>
                    Guest link, expires {formatDate(result.link.expiresAt)}.{' '}
                    <RouterLink to="/register" className="text-primary hover:underline">
                      Create an account
                    </RouterLink>{' '}
                    to keep links and see clicks.
                  </>
                )}
              </p>
            </div>
            <QrDialog open={qrOpen} onOpenChange={setQrOpen} url={result.link.shortUrl} code={result.link.shortCode} />
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  )
}

function AliasStatus({ state }: { state: ReturnType<typeof useAliasCheck>['state'] }) {
  if (state === 'idle') return null
  return (
    <span className="flex shrink-0 items-center gap-1.5 pr-3 text-[13px]" aria-live="polite">
      {state === 'checking' && (
        <>
          <LoaderCircle className="size-3.5 animate-spin text-muted" /> <span className="text-muted">Checking</span>
        </>
      )}
      {state === 'available' && <span className="text-good">Available</span>}
      {state === 'taken' && <span className="text-bad">Taken</span>}
      {state === 'invalid' && <span className="text-bad">Not allowed</span>}
      {state === 'error' && <span className="text-muted">Could not check</span>}
    </span>
  )
}

/** The original URL, squeezed and fading out to the left. */
function CollapsingUrl({ from }: { from: string }) {
  const reduce = useReducedMotion()
  return (
    <div className="min-w-0 flex-1" title={from}>
      <motion.p
        initial={reduce ? false : { scaleX: 1, opacity: 1 }}
        animate={reduce ? undefined : { scaleX: 0.92, opacity: 0.55 }}
        transition={{ duration: 0.5, ease: [0.65, 0, 0.35, 1] }}
        style={{ transformOrigin: 'left center' }}
        className="code-text truncate text-muted line-through decoration-line-strong"
      >
        {from}
      </motion.p>
    </div>
  )
}

/** The short URL, with the code arriving one character at a time. */
function ShortCodeReveal({ shortUrl, code }: { shortUrl: string; code: string }) {
  const reduce = useReducedMotion()
  const prefix = displayUrl(shortUrl).slice(0, -code.length)
  return (
    <a
      href={shortUrl}
      target="_blank"
      rel="noreferrer"
      className="mt-2 block break-all font-[family-name:var(--font-code)] text-[clamp(1.35rem,4vw,2.1rem)] leading-tight tracking-[-0.03em] text-ink hover:text-primary"
      aria-label={`Short link ${shortUrl}`}
    >
      <span className="text-muted">{prefix}</span>
      {code.split('').map((ch, i) => (
        <motion.span
          key={i}
          initial={reduce ? false : { opacity: 0, y: '0.35em', filter: 'blur(4px)' }}
          animate={{ opacity: 1, y: 0, filter: 'blur(0px)' }}
          transition={{ delay: 0.28 + i * 0.045, duration: 0.28, ease: 'easeOut' }}
          className="inline-block text-ink"
        >
          {ch}
        </motion.span>
      ))}
    </a>
  )
}
