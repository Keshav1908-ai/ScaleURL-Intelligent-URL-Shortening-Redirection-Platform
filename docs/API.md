# ScaleURL REST API

Base path: `/api/v1`. All bodies are JSON. Timestamps are ISO-8601 instants in UTC (`2026-12-18T09:30:00Z`).

## Conventions

### Success envelope

```json
{ "success": true, "data": { "...": "..." }, "message": "optional", "timestamp": "2026-12-18T09:30:00Z" }
```

### Error envelope

```json
{
  "success": false,
  "message": "Alias \"spring-sale\" is already taken",
  "errorCode": "ALIAS_UNAVAILABLE",
  "timestamp": "2026-12-18T09:30:00Z",
  "path": "/api/v1/urls",
  "fieldErrors": [{ "field": "customAlias", "message": "..." }]
}
```

`fieldErrors` appears only for validation failures. Messages are written for end users and never contain stack traces, SQL, or secrets.

| errorCode | HTTP | Meaning |
|---|---|---|
| `VALIDATION_FAILED` | 400 | One or more fields are invalid (see `fieldErrors`) |
| `INVALID_REQUEST` | 400 | Malformed JSON, wrong parameter type, unknown enum value |
| `INVALID_URL` | 400 | Destination is not an allowed public http(s) URL |
| `INVALID_ALIAS` | 400 | Alias has the wrong length/characters or is reserved |
| `INVALID_EXPIRATION` | 400 | Expiry is in the past, too soon, or beyond the maximum |
| `INVALID_TOKEN` | 400 | Password-reset token is unknown, used, or expired |
| `UNAUTHORIZED` | 401 | Missing or invalid access token |
| `INVALID_CREDENTIALS` | 401 | Wrong email/password, or wrong current password |
| `TOKEN_EXPIRED` | 401 | Access token expired; call `/auth/refresh` |
| `SESSION_EXPIRED` | 401 | Refresh token missing, expired, or revoked; sign in again |
| `TOKEN_ROTATED` | 401 | Refresh token was rotated moments ago by a parallel request; retry once |
| `FORBIDDEN` | 403 | Authenticated but not allowed (e.g. non-admin on `/admin`) |
| `ACCOUNT_DISABLED` | 403 | The account was disabled by an administrator |
| `GUEST_SHORTENING_DISABLED` | 403 | Anonymous link creation is turned off |
| `RESOURCE_NOT_FOUND` / `LINK_NOT_FOUND` | 404 | Not found, or owned by someone else (ownership is never revealed) |
| `METHOD_NOT_ALLOWED` | 405 | Wrong HTTP method |
| `ALIAS_UNAVAILABLE` | 409 | Alias already exists (case-insensitive) |
| `EMAIL_ALREADY_REGISTERED` | 409 | Email belongs to another account |
| `CONCURRENT_MODIFICATION` | 409 | The link changed while you were editing it; reload and retry |
| `DATA_CONFLICT` | 409 | Another uniqueness conflict |
| `LINK_EXPIRED` / `LINK_DISABLED` | 410 | Returned by the redirect endpoint |
| `UNSUPPORTED_MEDIA_TYPE` | 415 | Body is not `application/json` |
| `RATE_LIMIT_EXCEEDED` | 429 | See rate-limit headers and `Retry-After` |
| `SERVICE_UNAVAILABLE` | 503 | PostgreSQL unreachable |
| `SHORT_CODE_SPACE_EXHAUSTED` | 503 | Could not find a free random code after 8 attempts |
| `INTERNAL_ERROR` | 500 | Unexpected failure (details are logged with the request id, not returned) |

### Authentication

- `POST /auth/login` and `/auth/register` return an **access token** (JWT, 15 minutes) in the body and set the **refresh token** as an `HttpOnly; SameSite=Strict` cookie named `scaleurl_rt`, scoped to `/api/v1/auth`.
- Send the access token as `Authorization: Bearer <token>`.
- When it expires, `POST /auth/refresh` (cookie only, no body) returns a new access token and **rotates** the refresh cookie. Presenting an already-rotated refresh token after the 10-second grace window is treated as theft: the whole session is revoked and an audit entry is written.

### Rate limits

Every rate-limited response carries:

```
X-RateLimit-Limit: 120
X-RateLimit-Remaining: 117
X-RateLimit-Reset: 41          (seconds until the window frees up)
Retry-After: 41                (only on 429)
```

Limits apply per user when a valid token is sent, otherwise per client IP (hashed in Redis keys). Defaults:

| Policy | Applies to | Default |
|---|---|---|
| `auth` | register, login, forgot/reset password | 10 / minute |
| `create-guest` | `POST /urls` without a token | 10 / 10 minutes |
| `create-user` | `POST /urls` with a token | 120 / minute |
| `check-alias` | `GET /urls/check-alias` | 120 / minute |
| `redirect` | `GET /{code}` | 600 / minute |
| `api` | every other `/api/**` call | 600 / minute |

If Redis is unavailable, limits are not enforced (fail-open) so the service stays up.

### Pagination

List endpoints accept `page` (0-based) and `size`, and return:

```json
{ "items": [], "page": 0, "size": 10, "totalItems": 42, "totalPages": 5, "hasNext": true, "hasPrevious": false }
```

---

## Redirect

### `GET /{code}`

Not under `/api/v1`. Resolves a short code (Redis first, PostgreSQL on a miss) and answers:

| Status | When |
|---|---|
| `302 Found` + `Location` | Active link. `Cache-Control: private, no-store` so every click reaches the server and is counted. |
| `404 Not Found` | Unknown code |
| `410 Gone` | Link expired (`LINK_EXPIRED`) or disabled (`LINK_DISABLED`) |
| `429 Too Many Requests` | Redirect rate limit hit |

Browsers (requests whose `Accept` includes `text/html`) get a small HTML page for 404/410/429; API clients get the JSON error envelope. Codes match case-sensitively first; aliases also match case-insensitively. The click is recorded asynchronously after the response is sent.

`GET /` redirects to the frontend (`FRONTEND_URL`).

---

## Auth — `/api/v1/auth`

| Method & path | Auth | Body | Returns |
|---|---|---|---|
| `POST /register` | none | `{ name, email, password }` | `201` `AuthResponse` + refresh cookie |
| `POST /login` | none | `{ email, password, rememberMe }` | `200` `AuthResponse` + refresh cookie |
| `POST /refresh` | refresh cookie | — | `200` `AuthResponse` + rotated cookie |
| `POST /logout` | refresh cookie | — | `200`; revokes the session and clears the cookie |
| `GET /me` | bearer | — | `UserResponse` |
| `POST /forgot-password` | none | `{ email }` | `200` always (does not reveal whether the email exists) |
| `POST /reset-password` | none | `{ token, password }` | `200`; signs out every session of that user |

Passwords: 8–72 characters with at least one upper-case letter, one lower-case letter and one digit. `rememberMe: true` makes the refresh cookie persistent (30 days); otherwise it is a browser-session cookie backed by a 1-day server-side session.

```json
// AuthResponse
{ "accessToken": "eyJ…", "tokenType": "Bearer", "expiresIn": 900,
  "user": { "id": "…", "name": "Ada", "email": "ada@example.com", "role": "USER", "createdAt": "…",
            "preferences": { "theme": "dark", "defaultExpiryDays": null, "shortCodeLength": 7 } } }
```

---

## Links — `/api/v1/urls`

| Method & path | Auth | Notes |
|---|---|---|
| `POST /` | optional | Create. Without a token, creates a guest link (always expires, max 30 days by default). |
| `GET /` | bearer | List your links. Query: `q`, `status` (`all`\|`active`\|`expired`\|`disabled`), `sort` (`createdAt`\|`clickCount`\|`lastClickedAt`\|`expiresAt`\|`title`), `direction` (`asc`\|`desc`), `page`, `size` (≤ 100). `q` matches code, title and destination. |
| `GET /check-alias?alias=` | optional | `{ alias, available, reason }` |
| `GET /{id}` | bearer, owner | One link |
| `PUT /{id}` | bearer, owner | `{ originalUrl, title, expiresAt }` (the code cannot change) |
| `PATCH /{id}/status` | bearer, owner | `{ active: true\|false }` |
| `DELETE /{id}` | bearer, owner | Deletes the link and its click history |
| `POST /bulk-delete` | bearer | `{ ids: [uuid…] }` (1–100); returns `{ requested, deleted }`. IDs you do not own are ignored. |

Create body:

```json
{ "originalUrl": "https://example.com/very/long/path",
  "customAlias": "spring-sale",        // optional, 3–50 of [A-Za-z0-9_-], stored lower-case
  "title": "Spring newsletter",        // optional, ignored for guests
  "expiresAt": "2027-01-31T23:59:00Z"  // optional; null = never (signed-in users only)
}
```

Destination rules: `http`/`https` only; no credentials in the URL; no private, loopback, link-local or CGNAT addresses (including numeric tricks like `http://2130706433`); no single-label hosts or internal TLDs; not ScaleURL's own domain; not in `BLOCKED_HOSTS`. Maximum 2,048 characters after normalisation.

```json
// UrlResponse
{ "id": "…", "shortCode": "spring-sale", "shortUrl": "https://sclurl.io/spring-sale",
  "originalUrl": "https://example.com/very/long/path", "title": "Spring newsletter",
  "customAlias": true, "status": "ACTIVE", "active": true, "expiresAt": null,
  "clickCount": 1284, "lastClickedAt": "…", "createdAt": "…", "updatedAt": "…" }
```

`status` is derived: `DISABLED` if `active` is false, else `EXPIRED` if `expiresAt` has passed, else `ACTIVE`.

Example:

```bash
curl -s -X POST http://localhost:8080/api/v1/urls \
  -H 'Content-Type: application/json' \
  -d '{"originalUrl":"https://example.com/docs/getting-started"}'
```

---

## Analytics — `/api/v1/analytics` (bearer)

Every range endpoint accepts either `period` (`24h`, `7d`, `30d` (default), `90d`, `12m`) or explicit `from`/`to` instants, plus `tz` (an IANA zone such as `Asia/Kolkata`; buckets and "today" are computed in it). Ranges are capped at 400 days.

| Path | Extra query | Returns |
|---|---|---|
| `GET /overview` | — | Totals, link counts by status, and trends (current vs previous equal-length period) for clicks, unique visitors and links created |
| `GET /traffic` | `urlId`, `granularity` (`hour`\|`day`\|`week`\|`month`) | Gap-filled time series `{ bucket, clicks, uniqueVisitors }` |
| `GET /devices` · `/browsers` · `/operating-systems` · `/referrers` · `/geography` | `urlId` | Top 10 `{ label, clicks, uniqueVisitors, share }` (`share` is a percentage 0–100) |
| `GET /top-links` | `limit` (≤ 50) | Links ranked by clicks in range |
| `GET /activity` | `limit` (≤ 50) | Recent link creations and clicks |
| `GET /urls/{id}` | `granularity` | Everything for one link: totals, series, all breakdowns, the 15 most recent clicks |

Granularity defaults to hour for ≤ 2 days, day for ≤ 120 days, week beyond. Unknown referrers are labelled `Direct`; missing device/browser/OS/country are `Unknown`.

---

## Account — `/api/v1/account` (bearer)

| Method & path | Body / notes |
|---|---|
| `PUT /profile` | `{ name, email, currentPassword }` — `currentPassword` required only when the email changes |
| `PUT /preferences` | `{ theme: light\|dark\|system, defaultExpiryDays: 1–3650 or null, shortCodeLength: 5–12 }` |
| `POST /password` | `{ currentPassword, newPassword }` — signs out every other session |
| `GET /sessions` | Active sessions: device, sign-in time, last activity, `current` flag |
| `DELETE /sessions/{id}` | Revoke one session (its access token stays valid until it expires, at most 15 minutes) |
| `GET /notifications` | Derived on request: links expiring within 3 days and links that expired in the last 7 days |

---

## Public — `/api/v1/public` (no auth)

| Path | Returns |
|---|---|
| `GET /stats` | `{ totalLinks, totalRedirects, totalUsers, redirectsLast24h }` (cached for 60 s) |
| `GET /config` | Short-link base URL, alias rules and reserved words, guest limits, code lengths, max URL length |

---

## Admin — `/api/v1/admin` (role `ADMIN`)

| Method & path | Notes |
|---|---|
| `GET /overview` | Platform totals, today's counts (UTC), 30-day redirect series, top links |
| `GET /users?q=&page=&size=` | Users with link counts |
| `PATCH /users/{id}` | `{ enabled?, role? }`. Disabling revokes all of that user's sessions. Admins cannot change their own role or disable themselves. |
| `GET /urls?q=&status=&sort=&direction=&page=&size=` | All links with owner email (guests have none) |
| `PATCH /urls/{id}/status` | `{ active }` |
| `DELETE /urls/{id}` | Delete any link |
| `GET /system-health` | PostgreSQL and Redis status and latency, cache hit ratio, click pipeline counters, rate-limit blocks, JVM and HTTP stats |
| `GET /audit-log?page=&size=` | Security events: sign-ins, failed sign-ins, refresh-token reuse, password changes, admin actions |

---

## Operations

| Path | Auth | Notes |
|---|---|---|
| `GET /actuator/health` | none | `UP`, or `DEGRADED` (still HTTP 200) when only Redis is down; `DOWN` (503) when PostgreSQL is down |
| `GET /actuator/health/liveness`, `/readiness` | none | Kubernetes-style probes |
| `GET /actuator/info` | none | Build info |
| `GET /actuator/metrics/**` | admin | Micrometer metrics, including `scaleurl.cache.*`, `scaleurl.clicks.*`, `scaleurl.redirects` |

Every response carries an `X-Request-Id` header (generated, or echoed from the request), which also appears in every log line for that request.
