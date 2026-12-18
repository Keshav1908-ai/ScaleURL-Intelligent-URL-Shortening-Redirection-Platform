#!/usr/bin/env node
/**
 * Generates real traffic against a running ScaleURL backend so the dashboard has data to show.
 *
 * Nothing is faked: the script signs in (or registers) a user through the public API, creates
 * links with POST /api/v1/urls, and then follows them with GET /{code}, exactly like a browser
 * would. Every click goes through the redirect endpoint, the async click pipeline, and the
 * database. Varying User-Agent, Referer and (in the dev profile, which trusts it) CF-IPCountry
 * produces realistic breakdowns.
 *
 * Usage:
 *   node scripts/simulate-traffic.mjs [--base http://localhost:8080] [--email demo@scaleurl.local]
 *        [--password DemoPass2026] [--clicks 400] [--links 6]
 *
 * Requires Node 18+ (built-in fetch). Clicks are throttled to stay below the redirect rate limit.
 */

const args = Object.fromEntries(
  process.argv.slice(2).reduce((acc, cur, i, all) => {
    if (cur.startsWith('--')) acc.push([cur.slice(2), all[i + 1]])
    return acc
  }, []),
)
const BASE = (args.base ?? 'http://localhost:8080').replace(/\/$/, '')
const EMAIL = args.email ?? 'demo@scaleurl.local'
const PASSWORD = args.password ?? 'DemoPass2026'
const CLICKS = Number(args.clicks ?? 400)
const LINKS = Number(args.links ?? 6)

const destinations = [
  { url: 'https://developer.mozilla.org/en-US/docs/Web/HTTP/Status/302', title: 'MDN: 302 Found', alias: 'mdn-302' },
  { url: 'https://www.postgresql.org/docs/current/indexes-types.html', title: 'Postgres index types', alias: 'pg-indexes' },
  { url: 'https://redis.io/docs/latest/develop/data-types/hashes/', title: 'Redis hashes', alias: null },
  { url: 'https://spring.io/projects/spring-boot', title: 'Spring Boot project page', alias: 'spring-boot' },
  { url: 'https://react.dev/learn/thinking-in-react', title: 'Thinking in React', alias: null },
  { url: 'https://en.wikipedia.org/wiki/Base62', title: 'Base62 on Wikipedia', alias: 'base62' },
  { url: 'https://www.rfc-editor.org/rfc/rfc9110.html#name-410-gone', title: 'RFC 9110: 410 Gone', alias: null },
  { url: 'https://example.com/spring/newsletter?utm_source=email&utm_campaign=launch', title: 'Spring newsletter', alias: null },
]

const agents = [
  // [weight, user agent]
  [30, 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'],
  [18, 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1'],
  [16, 'Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36'],
  [12, 'Mozilla/5.0 (Macintosh; Intel Mac OS X 14_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15'],
  [8, 'Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0'],
  [6, 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0'],
  [5, 'Mozilla/5.0 (iPad; CPU OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1'],
  [3, 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36'],
  [2, 'Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)'],
]
const referrers = [
  [30, null],
  [20, 'https://www.google.com/'],
  [14, 'https://t.co/abc123'],
  [12, 'https://www.linkedin.com/feed/'],
  [8, 'https://news.ycombinator.com/item?id=1'],
  [7, 'https://www.reddit.com/r/programming/'],
  [5, 'https://mail.google.com/mail/u/0/'],
  [4, 'https://github.com/scaleurl'],
]
const countries = [
  [26, 'IN'], [22, 'US'], [10, 'GB'], [9, 'DE'], [7, 'CA'], [6, 'SG'], [5, 'BR'], [5, 'JP'], [4, 'AU'], [3, 'FR'], [3, 'NL'],
]

const pick = (weighted) => {
  const total = weighted.reduce((s, [w]) => s + w, 0)
  let r = Math.random() * total
  for (const [w, v] of weighted) if ((r -= w) <= 0) return v
  return weighted[weighted.length - 1][1]
}
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))

async function api(path, { method = 'GET', body, token } = {}) {
  const res = await fetch(BASE + path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  })
  const json = await res.json().catch(() => ({}))
  return { status: res.status, json }
}

async function signIn() {
  let r = await api('/api/v1/auth/login', { method: 'POST', body: { email: EMAIL, password: PASSWORD, rememberMe: false } })
  if (r.status === 401) {
    r = await api('/api/v1/auth/register', { method: 'POST', body: { name: 'Demo User', email: EMAIL, password: PASSWORD } })
    if (r.status !== 201) throw new Error(`Register failed: ${r.status} ${JSON.stringify(r.json)}`)
    console.log(`Registered ${EMAIL}`)
  } else if (r.status !== 200) {
    throw new Error(`Login failed: ${r.status} ${JSON.stringify(r.json)}`)
  }
  return r.json.data.accessToken
}

async function ensureLinks(token) {
  const existing = await api('/api/v1/urls?size=100', { token })
  const links = existing.json.data?.items ?? []
  for (const d of destinations.slice(0, LINKS)) {
    if (links.some((l) => l.originalUrl === d.url)) continue
    const r = await api('/api/v1/urls', { method: 'POST', token, body: { originalUrl: d.url, title: d.title, customAlias: d.alias } })
    if (r.status === 201) {
      links.push(r.json.data)
      console.log(`Created ${r.json.data.shortUrl}  ->  ${d.url}`)
    } else {
      console.warn(`Could not create ${d.url}: ${r.json.message ?? r.status}`)
    }
  }
  return links.filter((l) => l.status === 'ACTIVE')
}

async function main() {
  console.log(`ScaleURL traffic simulator -> ${BASE}`)
  const token = await signIn()
  const links = await ensureLinks(token)
  if (!links.length) throw new Error('No active links to click')

  // Skewed popularity so "top links" means something.
  const weightedLinks = links.map((l, i) => [Math.max(1, 40 / (i + 1)), l])
  const counts = new Map()
  let ok = 0
  let limited = 0
  const started = Date.now()
  for (let i = 0; i < CLICKS; i++) {
    const link = pick(weightedLinks)
    const headers = { 'User-Agent': pick(agents), 'CF-IPCountry': pick(countries), Accept: 'text/html' }
    const ref = pick(referrers)
    if (ref) headers.Referer = ref
    const res = await fetch(`${BASE}/${link.shortCode}`, { redirect: 'manual', headers })
    if (res.status === 302) {
      ok++
      counts.set(link.shortCode, (counts.get(link.shortCode) ?? 0) + 1)
    } else if (res.status === 429) {
      limited++
      await sleep(Number(res.headers.get('Retry-After') ?? 1) * 1000)
    }
    await sleep(110) // ~9 req/s keeps well under the 600/min redirect limit
  }
  console.log(`\n${ok} redirects in ${((Date.now() - started) / 1000).toFixed(1)}s (${limited} rate-limited)`)
  for (const [code, n] of [...counts].sort((a, b) => b[1] - a[1])) console.log(`  /${code.padEnd(14)} ${n}`)
  console.log('\nNote: repeat clicks from the same browser signature within the dedupe window count once,')
  console.log('so recorded clicks can be lower than redirects sent.')
}

main().catch((e) => {
  console.error(e.message)
  process.exit(1)
})
