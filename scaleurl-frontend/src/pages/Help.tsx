import { useAuth } from '@/features/auth'
import { useClientConfig } from '@/hooks/usePublic'
import { useDocumentTitle } from '@/hooks/useDocumentTitle'
import { displayUrl } from '@/lib/format'

/** Help content, rendered inside the app shell for signed-in users and on the public site otherwise. */
export default function Help({ inApp = false }: { inApp?: boolean }) {
  useDocumentTitle('Help')
  const { data: config } = useClientConfig()
  const { status } = useAuth()
  const base = config ? displayUrl(config.shortBaseUrl) : 'your-domain'

  const sections = [
    {
      id: 'shortening',
      title: 'Shortening a link',
      body: (
        <>
          <p>
            Paste any <code className="code-text">http</code> or <code className="code-text">https</code> address. If you leave out the scheme, ScaleURL adds <code className="code-text">https://</code>. Addresses on private networks (like <code className="code-text">localhost</code> or <code className="code-text">192.168.x.x</code>) are refused, so short links cannot be used to reach machines behind a firewall.
          </p>
          <p>
            Without an alias you get a random code such as <code className="code-text">{base}/aZ3kP9x</code>. Signed-in users can choose the code length in Settings, from {config?.minCodeLength ?? 5} to {config?.maxCodeLength ?? 12} characters.
          </p>
        </>
      ),
    },
    {
      id: 'aliases',
      title: 'Custom aliases',
      body: (
        <>
          <p>
            An alias replaces the random code: <code className="code-text">{base}/spring-sale</code>. It can be {config?.aliasMinLength ?? 3} to {config?.aliasMaxLength ?? 50} characters of letters, numbers, hyphens and underscores. Aliases are not case-sensitive and are stored in lower case.
          </p>
          <p>Some words are reserved because the app uses them, such as {(config?.reservedAliases ?? ['api', 'admin', 'login']).slice(0, 6).join(', ')}. Once created, an alias cannot be renamed: every copy you have shared would stop working.</p>
        </>
      ),
    },
    {
      id: 'expiry',
      title: 'Expiry, disabling and deleting',
      body: (
        <>
          <p>
            An expired or disabled link answers <strong>410 Gone</strong> and shows visitors a short explanation instead of redirecting. Disabling is reversible; you can re-enable a link at any time and its history is kept.
          </p>
          <p>
            Guest links (created without signing in) always expire, after at most {config?.guestMaxExpiryDays ?? 30} days. Deleting a link removes it and its click history permanently.
          </p>
        </>
      ),
    },
    {
      id: 'analytics',
      title: 'How clicks are counted',
      body: (
        <>
          <p>
            Every redirect is recorded with its time, device type, browser, operating system, referring domain and, when the server runs behind a CDN that provides it, the visitor's country. Recording happens after the visitor has been redirected, so it never slows them down; clicks appear in your charts within a few seconds.
          </p>
          <p>
            Repeated clicks from the same visitor within a few seconds count once, which filters out double-clicks and link-preview bots that fetch twice. Charts use your browser's time zone.
          </p>
        </>
      ),
    },
    {
      id: 'privacy',
      title: 'Privacy',
      body: (
        <>
          <p>
            ScaleURL never stores a visitor's IP address. To estimate unique visitors it stores a one-way hash of the IP address and browser signature, combined with a secret salt, which cannot be turned back into the IP. For referrers only the domain is kept, never the full page address.
          </p>
          <p>Unique visitor counts are therefore estimates: two people on the same network with the same browser count as one.</p>
        </>
      ),
    },
    {
      id: 'limits',
      title: 'Rate limits',
      body: (
        <p>
          To keep the service fast for everyone, requests are limited per account (or per network for guests). If you go over a limit you get a <strong>429 Too Many Requests</strong> response that says how many seconds to wait. API responses include <code className="code-text">X-RateLimit-Limit</code>, <code className="code-text">X-RateLimit-Remaining</code> and <code className="code-text">X-RateLimit-Reset</code> headers.
        </p>
      ),
    },
    {
      id: 'sessions',
      title: 'Signing in and sessions',
      body: (
        <p>
          "Keep me signed in" keeps you signed in for 30 days on that browser; otherwise the session ends when you close the browser. You can see and sign out other sessions in Settings. Changing your password signs out every other session.
        </p>
      ),
    },
  ]

  return (
    <div className={inApp ? '' : 'mx-auto max-w-6xl px-5 py-16 sm:px-8'}>
      <div className="grid gap-12 lg:grid-cols-[200px_minmax(0,68ch)]">
        <nav aria-label="Help topics" className="lg:sticky lg:top-24 lg:self-start">
          <h1 className="text-[26px] font-semibold tracking-[-0.03em] text-ink">Help</h1>
          <ul className="mt-4 flex flex-wrap gap-x-4 gap-y-1.5 text-sm lg:flex-col">
            {sections.map((s) => (
              <li key={s.id}>
                <a href={`#${s.id}`} className="text-muted hover:text-ink">
                  {s.title}
                </a>
              </li>
            ))}
          </ul>
        </nav>
        <div className="flex flex-col gap-10">
          {sections.map((s) => (
            <section key={s.id} id={s.id} className="scroll-mt-24">
              <h2 className="text-lg font-semibold tracking-[-0.02em] text-ink">{s.title}</h2>
              <div className="mt-2 flex flex-col gap-3 text-[15px] leading-relaxed text-ink-2">{s.body}</div>
            </section>
          ))}
          {status !== 'authenticated' && (
            <p className="border-t border-line pt-6 text-sm text-muted">
              Building on ScaleURL? The REST API is documented in <code className="code-text">docs/API.md</code> in the project repository.
            </p>
          )}
        </div>
      </div>
    </div>
  )
}
