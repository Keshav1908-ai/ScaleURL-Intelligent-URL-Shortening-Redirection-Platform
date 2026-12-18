# Testing

All results below come from runs on 2026-12-18 on the development machine
(Windows 11, JDK 22 compiling for 21, Node 24). Commands are run from the
folder named in each section.

| Suite | Command | Result |
|---|---|---|
| Backend unit + integration | `scaleurl-backend: ./mvnw test` | **195 tests, 0 failures, 0 errors, 0 skipped** |
| Frontend unit | `scaleurl-frontend: npm test` | **30 tests in 3 files, all passed** |
| Frontend type-check + build | `scaleurl-frontend: npm run build` | Passes (one chunk-size warning, see Limitations in the README) |
| Browser end-to-end | `scaleurl-frontend: npm run e2e` | **13 / 13 checks passed, no page errors** |
| Load test | see [PERFORMANCE.md](PERFORMANCE.md) | 0 errors; 0 lost clicks out of 601,599 (Redis up) and 513,167 (Redis down) |

## Backend

Integration tests start a **real PostgreSQL 14** (zonky embedded-postgres) and a
**real Redis** (embedded-redis) once per JVM, run Flyway, and drive the
application over HTTP with `MockMvc` or a real port. Nothing about PostgreSQL
or Redis is mocked, so constraint, SQL and Lua behaviour is what is tested. No
Docker or installed services are needed.

| Class | Tests | What it proves |
|---|---:|---|
| `UrlValidatorTest` | 47 | Normalisation and percent-encoding, IDN → punycode, schemes, malformed URLs, credentials (`paypal.com@evil.example`), loopback/private/link-local/metadata/CGNAT addresses incl. decimal, hex and IPv6 forms, `.local` and single-label hosts, links to ScaleURL itself, blocklist incl. subdomains, length, CR/LF injection |
| `UserAgentAndReferrerParserTest` | 22 | Device, browser and OS for common user agents; missing user agent → Unknown; referrer reduced to host; missing, invalid or own-domain referrers → Direct |
| `AliasServiceTest` | 21 | Alias length, characters, reserved words, normalisation |
| `Base62EncoderTest` | 14 | Round trips and known values, invalid input, random codes have the requested length and alphabet, no repeats in a large sample, roughly uniform character distribution |
| `RedirectServiceTest` | 10 | Cache hit skips the database; miss falls back and populates; negative entries and tombstones; disabled and expired → 410 (and eviction); a link expiring this exact instant is expired; mixed-case alias fallback; malformed codes rejected without lookups |
| `UrlServiceTest` | 8 | Taken alias → conflict, alias stored normalised, generated-code collisions retried, reserved codes skipped, exhausted retries fail cleanly, invalid destination rejected before insert, guest defaults, preferred code length |
| `ExpirationPolicyTest` | 7 | Default and maximum expiry for users and guests, past or imminent expiry rejected, editing other fields of an already-expired link, status precedence |
| `JwtServiceTest` | 5 | Claims round trip, expiry reported as expired, tampered tokens and tokens signed with another key rejected, refuses to start with a short or missing secret outside dev |
| `RateLimitMathTest` | 3 | Sliding-window estimate and `Retry-After` arithmetic |
| `AuthIntegrationIT` | 13 | Register/login cookies, case-insensitive duplicates, identical errors for wrong password vs unknown email, refresh rotation **and reuse detection**, concurrent refresh grace window, logout, single-use reset tokens, password change, session revocation, profile/preferences |
| `RedirectAndCacheIT` | 14 | Write-through cache, hits skip the database, immediate invalidation on update, **stale reader cannot overwrite a newer entry**, tombstones, negative caching replaced on create, expiry cleanup keeps analytics, mixed-case aliases, HTML error pages, async click recording |
| `UrlApiIT` | 11 | Generated and custom links, duplicate alias → 409 across users and case, invalid destinations/aliases → 400, alias check, guest expiry limits, search/filter/sort/pagination, users cannot see or change others' links, update, delete and bulk delete, standard error envelope for malformed JSON and unknown ids |
| `AnalyticsIT` | 6 | Overview and breakdowns match recorded clicks, gap-filled series sums to total, per-link bundle, empty accounts return zeros, range validation, custom ranges exclude outside clicks |
| `ConcurrencyIT` | 6 | 50 users racing for one alias → exactly one 201 and 49 × 409; same user double-submit; 200 parallel generated links all unique; 500 concurrent redirects counted exactly once each; concurrent updates and reads leave cache equal to database; parallel registrations with one email create one account |
| `AdminIT` | 4 | Regular users get 403, admin overview and system health, managing users and links, public totals are real counts |
| `RateLimitAndDedupeIT` | 3 | Auth endpoints limited per IP with 429, headers and `Retry-After`; guests get stricter creation limits than users; rapid repeat clicks by one visitor count once |
| `RedisUnavailableIT` | 1 | With Redis stopped: create, redirect, and analytics still work and health is `DEGRADED` |

The load generator (`perf/LoadTest.java`) and local launcher (`devtools/`) live
under `src/test` but are not tests; Surefire excludes them.

## Frontend unit (vitest + jsdom)

| File | Tests | Covers |
|---|---:|---|
| `src/api/client.test.ts` | 8 | Envelope unwrapping; error envelope → `ApiError` with field errors and `Retry-After`; refresh once on expired token and retry; one shared refresh for concurrent 401s; no refresh for a wrong current password; original 401 when the refresh cookie is gone; unreachable server; `TOKEN_ROTATED` retry |
| `src/lib/format.test.ts` | 12 | URL input normalisation, number and change formatting, display URLs, and 7 cases proving the client password rules agree with the backend regex |
| `src/components/charts/time.test.ts` | 10 | Axis maxima always divisible into 4 integer ticks (8 cases), compact axis numbers |
| **Total** | **30** | |

## Browser end-to-end

[`e2e/smoke.mjs`](../scaleurl-frontend/e2e/smoke.mjs) drives the real UI in an
installed Chrome (or Edge: `BROWSER=msedge`) through `playwright-core`, against
a running backend and frontend. It registers a fresh account each run.

```
ok - new account sees the empty-state invitation
ok - alias availability check reports Available
ok - link detail shows the created banner
ok - same alias in different case is reported as taken
ok - redirect answers 302 to the destination (302)
ok - the click appears in the link analytics with its referrer
ok - edited title is shown
ok - disabled link answers 410 with an explanatory page (410)
ok - re-enabled link redirects again
ok - bulk delete empties the table
ok - deleted link answers 404 (404)
ok - reload restores the session from the refresh cookie
ok - after sign-out, /app redirects to sign-in
page errors: none
```

## Visual review

Every page was screenshotted with real data in dark and light themes at desktop
and mobile widths, and problems found that way were fixed (chart axis maxima,
percentage scale, table column widths, mobile overflow, header crowding). A
selection is in [`screenshots/`](screenshots/).

## Not covered

- No automated accessibility audit (axe) was run; keyboard focus and contrast
  were checked by hand.
- No cross-browser run beyond Chromium-based browsers.
- The k6 scripts in `perf/` were not executed (k6 is not installed here).
