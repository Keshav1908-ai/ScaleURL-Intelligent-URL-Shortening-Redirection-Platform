# Architecture

ScaleURL is a **modular monolith**: a Spring Boot 3.5 service (Java 25) that owns
PostgreSQL and uses Redis as an accelerator, plus a React single-page app that
talks to it only through the REST API.

```
                         ┌──────────────────────────── scaleurl-backend (one JVM) ──────────────────────────┐
 Browser ── GET /{code} ─┤ RateLimitInterceptor → RedirectController → RedirectService ──► CacheService ──┐   │
                         │                                             │                    (Redis first)  │   │
                         │                                             ├─► UrlRepository (PostgreSQL miss) │   │
                         │                                             └─► ClickTrackingService.track() ◄──┘   │
                         │                                                  bounded queue → N writer threads   │
                         │                                                  → JDBC batch insert + counters     │
 React SPA ─ /api/v1/** ─┤ RequestIdFilter → JwtAuthenticationFilter → RateLimitInterceptor → controllers     │
                         │ → services (Url, Alias, Auth/Token, Analytics, Account, Admin, Audit, PublicStats)  │
                         └──────────────┬──────────────────────────────────────┬──────────────────────────────┘
                                        │ source of truth                      │ cache, counters, limits
                                   PostgreSQL 14+                           Redis 6+
```

## Backend packages

| Package | Responsibility |
|---|---|
| `controller` | HTTP only: binds and validates DTOs, delegates, wraps responses in `ApiResponse` |
| `service` | Business rules and transactions. Notable: `RedirectService`, `CacheService`, `ClickTrackingService` (+ `ClickEventBatchWriter`), `AliasService`, `ShortCodeGenerator`, `TokenService`, `RateLimitService`, `RedisAvailability`, `AnalyticsService` |
| `security` | JWT filter and service, refresh-token cookies, `@RateLimited` interceptor, JSON 401/403 handlers |
| `repository` / `entity` | Spring Data JPA for CRUD; hand-written SQL (`JdbcTemplate`) for analytics aggregation and the click batch writer |
| `config` | Typed `AppProperties` (validated at startup), security chain, CORS, Redis scripts, health indicator, admin bootstrap, request-id MDC |
| `scheduler` | Expired-link cache eviction and optional purge; refresh/reset-token cleanup |
| `exception` | `ErrorCode` enum (code → HTTP status) and the single `GlobalExceptionHandler` |
| `util` | Base62, URL validation/normalisation, user-agent and referrer parsing, hashing, HTML error pages |

Configuration comes only from environment variables (or an optional
`scaleurl-backend/.env`), resolved into immutable records; nothing secret is in
the repository.

## Data model (Flyway `V1__init_schema.sql`)

| Table | Purpose | Key constraints / indexes |
|---|---|---|
| `users` | Accounts | `UNIQUE(email)`, `CHECK(email = lower(email))`, role check |
| `user_preferences` | Theme, default expiry, code length | range checks |
| `urls` | Links | `UNIQUE(short_code)`, `UNIQUE(custom_alias)`, `CHECK(custom_alias = short_code)`, format and length checks, `click_count >= 0`, `version` for optimistic locking; indexes `(user_id, created_at DESC)`, `(user_id, click_count DESC)`, `(created_at)`, partial `(expires_at) WHERE expires_at IS NOT NULL` |
| `click_events` | One row per recorded click | `(url_id, clicked_at DESC)`, `(clicked_at)`; FK `ON DELETE CASCADE` |
| `refresh_tokens` | Sessions | `UNIQUE(token_hash)`, `(family_id)`, partial `(user_id) WHERE revoked_at IS NULL` |
| `password_reset_tokens` | Single-use reset tokens | `UNIQUE(token_hash)` |
| `audit_logs` | Security events | `(created_at DESC)` |
| `system_settings` | Generated install-time values (visitor-hash salt) | — |

Every timestamp column is `timestamptz` and the JVM and JDBC session run in UTC.
Refresh and reset tokens are stored only as SHA-256 hashes; passwords as BCrypt.

## Short codes and aliases

- **Generated codes** are random Base62 strings from a CSPRNG (default length 7,
  configurable 5–12 per user). Random rather than an encoded sequence so links
  cannot be enumerated.
- **Uniqueness is enforced by PostgreSQL**, never by a check-then-insert. The
  insert is `INSERT … ON CONFLICT (short_code) DO NOTHING`; zero rows affected
  means collision, and the generator retries (up to 8 times, then
  `SHORT_CODE_SPACE_EXHAUSTED`).
- **Custom aliases** are normalised to lower case and stored in the same
  `short_code` column (and mirrored into `custom_alias`), so an alias can never
  collide with a generated code or another alias, including under concurrency.
  Two simultaneous requests for the same alias produce exactly one `201` and
  one `409 ALIAS_UNAVAILABLE`; `ConcurrencyIT` checks this with 50 concurrent requests for one alias.
- Reserved words (`api`, `admin`, `login`, `actuator`, …) are rejected.
- Redirect lookup tries the exact code first, then its lower-case form, so
  `/Spring-Sale` reaches `spring-sale` while generated mixed-case codes stay
  case-sensitive.

## Redirect path

1. `RateLimitInterceptor` applies the `redirect` policy (per IP).
2. `RedirectService` asks `CacheService` for `scaleurl:link:{code}`.
   - **hit** → id, destination, active flag, expiry, version.
   - **tombstone / negative entry** → 404 without touching PostgreSQL.
   - **miss** → one indexed query on `short_code`; the result (or a short
     negative entry) is written back.
3. Expiry and the active flag are checked on every request against the clock,
   so expiry is exact to the second even for cached entries (cache TTL is also
   capped at the link's remaining lifetime).
4. `302 Found` with `Cache-Control: private, no-store` (a 301 would let
   browsers skip the server and lose clicks).
5. `ClickTrackingService.track()` offers a small record to a bounded in-memory
   queue: non-blocking, O(1). Nothing else happens on the request thread.

### Cache consistency

Entries are Redis hashes carrying the row's optimistic-lock `version`. All
writes go through a Lua script that replaces an entry only if it holds an
older version. That closes the classic race (slow reader loads v1, an update
commits v2 and refreshes the cache, the slow reader then writes v1 back).

- Create: entry written after commit (`AfterCommit`).
- Update / enable / disable: entry refreshed after commit.
- Delete: short-lived tombstone, so in-flight readers cannot resurrect it.
- Unknown code: negative entry for a few seconds (stops a flood of random
  codes from reaching PostgreSQL).

### When Redis fails

`RedisAvailability` is a small circuit breaker: the first Redis error marks it
unavailable for a back-off window, during which every Redis call is skipped
instead of each request waiting for a timeout. Consequences while it is open:

| Feature | Behaviour without Redis |
|---|---|
| Redirects | Served from PostgreSQL (measured: about 12k req/s, see [PERFORMANCE.md](PERFORMANCE.md)) |
| Cache invalidations | Remembered and replayed when Redis returns |
| Rate limiting | Not enforced (fail-open, logged) |
| Click de-duplication | Skipped; every click is recorded |
| Health | `DEGRADED` with HTTP 200, so the instance stays in rotation |

## Click pipeline and analytics

`CLICK_WRITER_THREADS` (default 4) platform threads drain the queue in batches
of up to `CLICK_BATCH_SIZE` (default 1,000). For each batch they:

1. **De-duplicate** rapid repeats: `SET NX` on
   `scaleurl:click:{urlId}:{visitorHash}` with a 10-second window (a refresh
   or double-click counts once).
2. **Derive fields**: visitor hash = HMAC-SHA256(secret, IP + user agent);
   device, browser and OS from the user agent; referrer host (own domain and
   empty become "Direct"); country only from a trusted CDN header
   (`CF-IPCountry` by default).
3. **Write** with one JDBC batch insert into `click_events` and one
   `click_count = click_count + n` per link, in sorted id order so parallel
   writers cannot deadlock.

The IP address is never written to PostgreSQL or logs. Rate-limit keys use a hash of
the IP and expire within two windows.

Graceful shutdown stops intake and drains the queue. A full queue drops events
and counts them (`scaleurl.clicks.dropped`) instead of slowing redirects.

Analytics queries aggregate `click_events` in SQL with `date_trunc … AT TIME ZONE`
in the caller's time zone, gap-fill with `generate_series`, and compare against
the previous equal-length period for trends. Unique visitors are
`COUNT(DISTINCT visitor_hash)`, which is an estimate (shared IPs collapse, one
person on two devices counts twice).

## Authentication

- **Access token**: HS256 JWT, 15 minutes, kept only in memory by the SPA.
  Claims: user id, role, session id.
- **Refresh token**: 256-bit random value in an `HttpOnly; SameSite=Strict;
  Secure` (prod) cookie scoped to `/api/v1/auth`. The database stores only its
  hash, grouped into a *family* per sign-in.
- **Rotation**: each refresh revokes the presented token and issues a new one
  in the same family. Reuse of a revoked token within 10 seconds returns
  `TOKEN_ROTATED` (two tabs refreshing at once); after that it is treated as
  theft: the whole family is revoked and audited.
- Disabling a user, changing or resetting a password, and signing out revoke
  refresh tokens immediately. Access tokens are stateless and remain valid until
  they expire (at most 15 minutes).
- The SPA refreshes 60 seconds before expiry, de-duplicates concurrent refreshes
  (in-tab promise plus a cross-tab Web Lock), and syncs sign-in and sign-out
  across tabs with a `BroadcastChannel`.

## Rate limiting

A sliding-window counter in one Lua script per request. Each `(policy, subject)`
has a counter for the current fixed window and the previous one; the estimate is
`current + previous × (1 − elapsed / window)`, which smooths the burst a plain
fixed window allows at its boundary while costing two small keys instead of a
log of every request. The script increments only when the request is allowed
and returns remaining and reset time. The subject is the user id when a valid
token is present, otherwise a SHA-256 prefix of the client IP (the raw IP is not
used as a key). Behind a proxy set `FORWARD_HEADERS_STRATEGY=native` so the real
client IP is used. Blocks are counted per day for the admin dashboard.

## Frontend

```
scaleurl-frontend/src
├── api/          fetch client (auth, refresh, error mapping), endpoints, DTO types
├── features/     auth provider; link creation/edit/QR/actions; analytics breakdowns
├── components/   ui primitives (Radix-based), charts (Recharts), layout shells
├── pages/        public, auth, app (/app/*), admin (/admin/*), all lazy-loaded
├── hooks/  lib/  formatting, validation (mirrors backend rules), theme, query client
```

- **TanStack Query** owns server state; mutations invalidate the affected
  queries (links list, link detail, overview), so every number on screen comes
  from the API.
- **Forms**: react-hook-form + zod schemas that mirror the backend's rules;
  server `fieldErrors` are mapped back onto the fields.
- **Theme**: CSS variables for light and dark, set before first paint by an
  inline script, and synced to the account preference.
- In development Vite proxies `/api` to the backend. In production, serve
  `dist/` from any static host and either proxy `/api` to the backend or build
  with `VITE_API_BASE_URL` and list the site in `CORS_ALLOWED_ORIGINS`.

## Scaling out

The service is stateless apart from the in-memory click queue, so several
instances can run behind a load balancer sharing PostgreSQL and Redis
(`JWT_SECRET` and `ANALYTICS_HASH_SECRET` must match across instances). Next
steps, in the order they would matter: a PostgreSQL read replica for analytics
queries; moving the click queue to a durable stream (Redis Streams or Kafka) so
a crash cannot lose in-flight clicks; and partitioning `click_events` by month
with a rollup table for long ranges.
