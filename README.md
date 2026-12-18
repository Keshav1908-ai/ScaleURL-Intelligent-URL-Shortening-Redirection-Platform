# ScaleURL — Intelligent URL Shortening & Redirection Platform
ScaleURL is a modern, scalable URL-shortening and redirection platform designed to convert long URLs into compact, shareable links while providing advanced link management, analytics, caching, and performance optimization.

![Dashboard, dark theme](docs/screenshots/dark-dashboard.png)

**Stack**: Java 25 · Spring Boot 3.5 · PostgreSQL · Redis · Flyway · React 19 · TypeScript · Vite · Tailwind CSS 4 · Radix UI · TanStack Query · Recharts

## Quick start (no Docker, no installs beyond JDK and Node)

```bash
# terminal 1: PostgreSQL + Redis (embedded binaries, data kept in .local-infra/)
cd scaleurl-backend
./mvnw test-compile exec:java -Dexec.classpathScope=test -Dexec.mainClass=com.scaleurl.devtools.LocalInfraLauncher

# terminal 2: API on http://localhost:8080
cd scaleurl-backend
./mvnw spring-boot:run

# terminal 3: web app on http://localhost:5173
cd scaleurl-frontend
npm install
npm run dev
```

Already have PostgreSQL and Redis? Skip terminal 1 and set `DB_PASSWORD` (and
anything else) in `scaleurl-backend/.env`. See **[docs/SETUP.md](docs/SETUP.md)**
for installation on each OS, every configuration variable, production builds,
and troubleshooting.

Want populated charts straight away? With everything running:
`cd scaleurl-frontend && npm run simulate`. It sends real redirects through the API.

## Repository layout

```
scaleurl-backend/    Spring Boot API and redirect service, Flyway migrations, tests, load generator
scaleurl-frontend/   React single-page app, unit tests, browser e2e smoke test
scripts/             simulate-traffic.mjs: real sample traffic for a local instance
perf/                k6 scripts (provided, not run here)
docs/                setup, API, architecture, performance, testing, screenshots
```

## Features

**Short links**
- Random, unguessable Base62 codes (length 5–12, default 7, per-user preference).
- Custom aliases with live availability checks; uniqueness enforced by PostgreSQL,
  case-insensitive, and safe under concurrent requests (one winner, everyone else gets 409).
- Optional expiry with presets or an exact date and time; expired links answer `410 Gone` to the second.
- Enable or disable without deleting; edit destination, title and expiry; QR codes with PNG download.
- Destination safety: blocks private, loopback, cloud-metadata and internal addresses
  (including numeric and IPv6 tricks), embedded credentials, self-links and a configurable blocklist.
- Guest shortening from the landing page (stricter limits, always expires).

**Redirects**
- `302` with `no-store` so every click is counted; Redis first, PostgreSQL fallback.
- Version-guarded cache writes, tombstones and negative caching keep Redis consistent with the database.
- Keeps serving when Redis is down (health reports `DEGRADED`, measured at about 12k req/s locally).
- Friendly HTML pages for 404 / 410 / 429 in browsers, JSON for API clients.

**Analytics**
- Clicks recorded asynchronously in batches: the redirect never waits for the database.
- Clicks, estimated unique visitors, trends against the previous period, time series
  in your time zone (hour/day/week), devices, browsers, operating systems, referrers, countries, recent clicks.
- Privacy: IP addresses are never stored; visitors are identified by a keyed HMAC of IP + user agent.
  Country comes only from a trusted CDN header.
- Rapid repeat clicks (refreshes, double-clicks) are de-duplicated for 10 seconds.

**Accounts and security**
- Registration, sign-in with "keep me signed in", password reset, password change, profile, preferences.
- 15-minute JWT access tokens held in memory; rotating refresh tokens in an HttpOnly cookie
  with reuse detection (a replayed token revokes the whole session).
- Active sessions list with per-device sign-out; sign-out syncs across browser tabs.
- Redis-backed sliding-window rate limits per user or IP, with `X-RateLimit-*` and `Retry-After` headers.
- BCrypt passwords, hashed refresh/reset tokens, no secrets in the repository or logs, request ids in every log line.

**Web app**
- Landing page with a working shortener, dashboard, link list (search, filter, sort, pagination,
  bulk delete), create, link detail with analytics, account-wide analytics, settings, help.
- Admin area: platform overview, users (disable, promote), all links, system health
  (database, Redis, cache hit ratio, click pipeline, JVM, HTTP errors, blocked requests), audit log.
- Dark and light themes, responsive down to phone width, keyboard accessible, reduced-motion aware,
  loading skeletons, empty states, toasts. Every number shown comes from the API.

## Results

| | |
|---|---|
| Backend tests | **195 passed, 0 failed** (unit + integration against real PostgreSQL and Redis) |
| Frontend tests | **30 passed**; type-check and production build pass |
| Browser e2e | **13 / 13** checks passed, no page errors |
| Redirect throughput (one laptop, server + DB + Redis + load generator together) | 10.7k req/s at 16 concurrent (p99 4 ms), 13.7k req/s at 64 (p99 13 ms) |
| Click accuracy under load | 601,599 redirects → 601,599 recorded clicks, **0 lost** |

Details and caveats: [docs/TESTING.md](docs/TESTING.md), [docs/PERFORMANCE.md](docs/PERFORMANCE.md).

## Documentation

- [Setup](docs/SETUP.md): install, configure, run, build for production, troubleshoot
- [API reference](docs/API.md): every endpoint, error codes, rate-limit headers
- [Architecture](docs/ARCHITECTURE.md): modules, redirect path, cache consistency, click pipeline, auth, schema
- [Performance](docs/PERFORMANCE.md): measured load-test results and how to reproduce them
- [Testing](docs/TESTING.md): what each suite covers and the latest results

## Known limitations

- **No email delivery.** Password-reset links are written to the backend log in the `dev` profile;
  production needs an SMTP or email-API integration (`PasswordResetNotifier` is the seam).
- **Access tokens outlive revocation by up to 15 minutes.** Sign-out, session revocation and account
  disabling stop refreshes immediately, but an already-issued access token stays valid until it expires.
- **In-flight clicks can be lost on a hard crash.** The click queue is in memory; a graceful shutdown
  drains it, a `kill -9` does not. If the queue fills (sustained overload), clicks are dropped and counted
  rather than slowing redirects. A durable stream (Redis Streams/Kafka) would remove this.
- **Unique visitors are an estimate** (shared IPs collapse into one visitor; one person on two devices counts twice).
- **No GeoIP database.** Countries appear only behind a CDN that sends a country header (e.g. Cloudflare's `CF-IPCountry`).
- **Rate limiting and click de-duplication are off while Redis is down** (fail-open by design).
- **Per-instance metrics.** Cache hit ratio and click-pipeline counters on the admin page describe the instance
  that served the request; with several instances, use Prometheus/Micrometer aggregation.
- **Link search is a case-insensitive `LIKE`** without a trigram index; fine for thousands of links per user, slow for millions.
- **No click-data retention or rollups.** `click_events` grows indefinitely; long ranges scan raw rows.
- **Initial JavaScript is about 230 kB gzipped**; pages are lazy-loaded but the shared UI bundle could be split further.
- **k6 scripts are provided but were not run** (k6 was not installed); the reported numbers come from the Java load generator.
- Not done: link folders/tags, team workspaces, API keys for programmatic access, custom domains, bot filtering in analytics.
