import { Link } from 'react-router-dom'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/misc'
import { useAuth } from '@/features/auth'
import { Shortener } from '@/features/links/Shortener'
import { useClientConfig, usePlatformStats } from '@/hooks/usePublic'
import { formatCount } from '@/lib/format'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'

const steps = [
  {
    title: 'You shorten a link',
    body: 'The destination is checked, the code is reserved in PostgreSQL so no two links can share it, and the mapping is written to the cache.',
  },
  {
    title: 'Someone opens it',
    body: 'The code is looked up in Redis and answered with a 302 redirect, usually without a database query.',
  },
  {
    title: 'The click is recorded',
    body: 'Device, browser, referring site and an anonymous visitor hash are queued and saved in batches, after the visitor is already on their way.',
  },
  {
    title: 'You see where it came from',
    body: 'Your dashboard shows clicks and unique visitors over time, broken down by device, browser, country and referrer.',
  },
]

const features = [
  {
    title: 'Aliases you choose',
    body: 'Use /spring-sale instead of a random code. Availability is checked as you type, and if two people claim the same alias at once, exactly one gets it.',
  },
  {
    title: 'Links that end on time',
    body: 'Give a link an expiry date and it stops redirecting at that moment, answering with 410 Gone. You can disable and re-enable links whenever you like.',
  },
  {
    title: 'Counting without tracking',
    body: 'Unique visitors are estimated from a salted one-way hash. IP addresses are never written to the database, and only the referring domain is kept.',
  },
  {
    title: 'One table for every link',
    body: 'Search by code, title or destination, filter by status, sort by clicks, and delete in bulk. Every link has its own analytics page.',
  },
  {
    title: 'Fair limits',
    body: 'Rate limits apply per account and per network, so one busy client cannot slow everyone else down. Responses carry headers showing what is left.',
  },
  {
    title: 'Keeps working when the cache does not',
    body: 'If Redis goes away, redirects fall back to PostgreSQL and keep resolving. The database is always the source of truth.',
  },
]

export default function Landing() {
  useDocumentTitle(null)
  const { status } = useAuth()
  const { data: config } = useClientConfig()

  return (
    <>
      <section className="relative overflow-hidden">
        <HeroBackdrop />
        <div className="relative mx-auto max-w-6xl px-5 pt-16 pb-20 sm:px-8 sm:pt-24 sm:pb-28">
          <div className="max-w-3xl">
            <h1 className="text-[clamp(2.5rem,6.4vw,4.4rem)] font-semibold leading-[1.02] tracking-[-0.045em] text-ink">
              Short links that report back.
            </h1>
            <p className="mt-5 max-w-xl text-[17px] leading-relaxed text-ink-2">
              Paste a long URL and get a short one you can share anywhere. Pick your own alias, set when it expires, and see
              who clicked, from where, on what.
            </p>
          </div>
          <div className="mt-10 max-w-3xl">
            <Shortener />
            <p className="mt-3 text-[13px] text-muted">
              {config?.guestShorteningEnabled === false
                ? 'Sign in to create links.'
                : status === 'authenticated'
                  ? 'Links you create here are saved to your account.'
                  : `No account needed. Guest links last up to ${config?.guestMaxExpiryDays ?? 30} days.`}
            </p>
          </div>
          <LiveStats />
        </div>
      </section>

      <section id="how-it-works" className="border-t border-line bg-panel/40">
        <div className="mx-auto max-w-6xl px-5 py-20 sm:px-8">
          <h2 className="max-w-xl text-3xl font-semibold tracking-[-0.03em] text-ink">What happens after you share a link</h2>
          <ol className="mt-12 grid gap-10 md:grid-cols-4 md:gap-6">
            {steps.map((s, i) => (
              <li key={s.title} className="relative">
                <div className="flex items-center gap-3">
                  <span className="grid size-7 shrink-0 place-items-center rounded-full border border-line-strong bg-bg text-[13px] font-semibold text-ink tabular">
                    {i + 1}
                  </span>
                  {i < steps.length - 1 && <span className="hidden h-px flex-1 bg-line-strong md:block" aria-hidden />}
                </div>
                <h3 className="mt-4 text-[15px] font-semibold text-ink">{s.title}</h3>
                <p className="mt-1.5 text-sm leading-relaxed text-muted">{s.body}</p>
              </li>
            ))}
          </ol>
        </div>
      </section>

      <section className="border-t border-line">
        <div className="mx-auto grid max-w-6xl gap-x-16 px-5 py-20 sm:px-8 lg:grid-cols-[minmax(0,18rem)_1fr]">
          <h2 className="text-3xl font-semibold tracking-[-0.03em] text-ink">Built for links that matter</h2>
          <dl className="mt-10 grid gap-x-10 sm:grid-cols-2 lg:mt-0">
            {features.map((f) => (
              <div key={f.title} className="border-t border-line py-6">
                <dt className="text-[15px] font-semibold text-ink">{f.title}</dt>
                <dd className="mt-1.5 text-sm leading-relaxed text-muted">{f.body}</dd>
              </div>
            ))}
          </dl>
        </div>
      </section>

      {status !== 'authenticated' && (
        <section className="border-t border-line">
          <div className="mx-auto flex max-w-6xl flex-col items-start justify-between gap-6 px-5 py-16 sm:px-8 md:flex-row md:items-center">
            <div>
              <h2 className="text-2xl font-semibold tracking-[-0.02em] text-ink">Keep your links and their history</h2>
              <p className="mt-1.5 text-muted">An account gives you permanent links, editing, and analytics for every click.</p>
            </div>
            <div className="flex gap-2">
              <Button asChild variant="secondary" size="lg">
                <Link to="/login">Sign in</Link>
              </Button>
              <Button asChild size="lg">
                <Link to="/register">Create free account</Link>
              </Button>
            </div>
          </div>
        </section>
      )}
    </>
  )
}

function LiveStats() {
  const { data, isLoading, isError } = usePlatformStats()
  if (isError) return null
  const items = [
    { label: 'clicks in the last 24 hours', value: data?.redirectsLast24h, live: true },
    { label: 'links shortened', value: data?.totalLinks },
    { label: 'clicks recorded', value: data?.totalRedirects },
  ]
  return (
    <dl className="mt-14 flex max-w-3xl flex-wrap gap-x-10 gap-y-4 border-t border-line pt-6">
      {items.map((it) => (
        <div key={it.label} className="flex items-baseline gap-2">
          {it.live && <span className="live-dot relative -top-0.5 mr-1" aria-hidden />}
          <dd className="order-first text-lg font-semibold text-ink">
            {isLoading ? <Skeleton className="inline-block h-5 w-12 align-middle" /> : formatCount(it.value)}
          </dd>
          <dt className="text-sm text-muted">{it.label}</dt>
        </div>
      ))}
    </dl>
  )
}

/** A faint field of route lines: abstract, static, and drawn in the theme's line colour. */
function HeroBackdrop() {
  return (
    <svg aria-hidden className="pointer-events-none absolute inset-0 hidden h-full w-full md:block [mask-image:radial-gradient(ellipse_70%_60%_at_75%_30%,black,transparent)]" preserveAspectRatio="none" viewBox="0 0 1200 700">
      <defs>
        <linearGradient id="route" x1="0" x2="1">
          <stop offset="0" stopColor="var(--primary)" stopOpacity="0" />
          <stop offset="0.6" stopColor="var(--primary)" stopOpacity="0.55" />
          <stop offset="1" stopColor="var(--signal)" stopOpacity="0.9" />
        </linearGradient>
      </defs>
      {Array.from({ length: 9 }, (_, i) => {
        const y = 90 + i * 62
        return <path key={i} d={`M 380 ${y} C 700 ${y}, 760 300, 1100 300`} fill="none" stroke="var(--line)" strokeWidth="1" />
      })}
      <path d="M 380 214 C 700 214, 760 300, 1100 300" fill="none" stroke="url(#route)" strokeWidth="1.5" />
      <circle cx="1100" cy="300" r="4" fill="var(--signal)" />
    </svg>
  )
}
