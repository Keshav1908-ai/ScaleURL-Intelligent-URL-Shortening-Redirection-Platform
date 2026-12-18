# Local setup

ScaleURL runs on a plain machine with no Docker. You need:

| Tool | Version | Notes |
|---|---|---|
| JDK | 25 or newer | Maven comes with the project (`mvnw`) |
| Node.js | 20.19+ or 22.12+ | npm included |
| PostgreSQL | 14 or newer | **or** the bundled launcher (option A) |
| Redis | 6 or newer (Memurai on Windows) | **or** the bundled launcher; the app also runs without it, degraded |

## 1. Start PostgreSQL and Redis

### Option A: bundled launcher (no installs)

The backend's test dependencies include embedded PostgreSQL 14 and Redis
binaries. One command starts both on their usual ports, creates the `scaleurl`
role and database, and keeps data in `scaleurl-backend/.local-infra/` between
runs:

```bash
cd scaleurl-backend
./mvnw test-compile exec:java -Dexec.classpathScope=test \
  -Dexec.mainClass=com.scaleurl.devtools.LocalInfraLauncher
```

Leave it running (Ctrl+C stops both). Use `PG_PORT` / `REDIS_PORT` to change
ports. On Windows use `mvnw.cmd` from cmd/PowerShell, or `./mvnw` from Git Bash.
This is for development only: it listens on 127.0.0.1 and uses trust
authentication.

### Option B: installed services

**macOS** (Homebrew)

```bash
brew install postgresql@16 redis
brew services start postgresql@16
brew services start redis
```

**Ubuntu / Debian**

```bash
sudo apt install postgresql redis-server
sudo systemctl enable --now postgresql redis-server
```

**Windows**

- PostgreSQL: the EDB installer from postgresql.org (remember the `postgres` password).
- Redis: [Memurai](https://www.memurai.com/) (Redis-compatible Windows service),
  or `sudo apt install redis-server` inside WSL.

Then create the database (any OS):

```sql
-- psql -U postgres
CREATE ROLE scaleurl LOGIN PASSWORD 'choose-a-password';
CREATE DATABASE scaleurl OWNER scaleurl;
```

Flyway creates every table on the first start.

## 2. Configure the backend

All settings are environment variables. For local work, copy the example
file; the app reads `scaleurl-backend/.env` automatically if it exists (real
environment variables win):

```bash
cd scaleurl-backend
cp .env.example .env
```

With option A nothing needs changing. With option B set at least
`DB_PASSWORD`. Every variable is documented in
[`.env.example`](../scaleurl-backend/.env.example). The important ones:

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | `jdbc:postgresql://localhost:5432/scaleurl`, `scaleurl`, empty | PostgreSQL |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD` | `localhost`, `6379`, empty | Redis |
| `JWT_SECRET` | empty | **Required in production** (≥ 32 bytes). Empty in dev = random key per start, so sign-ins do not survive a restart |
| `ANALYTICS_HASH_SECRET` | generated per database | Key for visitor hashes |
| `PUBLIC_BASE_URL` | `http://localhost:8080` | Origin printed in short links (redirects are served by the backend) |
| `FRONTEND_URL` / `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Where `/` redirects; who may call the API |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME` | empty | Creates or promotes an admin account at startup |

**Profiles**: `dev` is the default (readable logs, temporary JWT key allowed,
password-reset links logged). The profile cannot be set in `.env`; use a
real environment variable `SPRING_PROFILES_ACTIVE=prod` or
`--spring.profiles.active=prod`.

## 3. Run the backend

```bash
cd scaleurl-backend
# optional: an admin account for the /admin pages
export ADMIN_EMAIL=admin@example.com ADMIN_PASSWORD='Choose-A-Strong-1'
./mvnw spring-boot:run
```

Check it: `curl http://localhost:8080/actuator/health` → `{"status":"UP",…}`
(`DEGRADED` means Redis is not reachable; everything still works).

## 4. Run the frontend

```bash
cd scaleurl-frontend
npm install
npm run dev          # http://localhost:5173
```

Vite proxies `/api` to `http://localhost:8080`. To point it elsewhere, create
`scaleurl-frontend/.env.local` with `VITE_BACKEND_URL=http://localhost:9090`.

Open http://localhost:5173, create an account, shorten a link, open the short
link in another tab, and the click appears on the dashboard within about a second.

### Sample traffic (optional)

To see populated charts without clicking by hand, generate **real** redirects
through the running backend (they go through the same pipeline as a browser):

```bash
cd scaleurl-frontend
npm run simulate -- --clicks 400
```

It signs in as (or registers) `demo@scaleurl.local` / `DemoPass2026`, creates
a few links, and requests them with varied browsers, referrers and countries.
Override with `--email`, `--password`, `--base`, `--links`. Because all
requests come from one IP and a handful of user agents, many count as repeat
visitors.

## 5. Tests

```bash
cd scaleurl-backend && ./mvnw test           # unit + integration (embedded PG and Redis, no setup)
cd scaleurl-frontend && npm test             # vitest
cd scaleurl-frontend && npm run build        # type-check + production bundle
cd scaleurl-frontend && npm run e2e          # browser smoke test, see TESTING.md
```

## 6. Production build

```bash
# backend
cd scaleurl-backend
./mvnw -DskipTests package
SPRING_PROFILES_ACTIVE=prod \
JWT_SECRET="$(openssl rand -base64 48)" \
ANALYTICS_HASH_SECRET="$(openssl rand -base64 32)" \
PUBLIC_BASE_URL=https://sho.rt FRONTEND_URL=https://app.example.com \
CORS_ALLOWED_ORIGINS=https://app.example.com \
DB_URL=jdbc:postgresql://db:5432/scaleurl DB_PASSWORD=… REDIS_HOST=redis \
FORWARD_HEADERS_STRATEGY=native \
java -jar target/scaleurl-backend-1.0.0.jar

# frontend
cd scaleurl-frontend
npm ci && npm run build      # static files in dist/
```

Serve `dist/` from any static host with a fallback to `index.html`, and either
reverse-proxy `/api` to the backend (simplest; cookies stay first-party) or
build with `VITE_API_BASE_URL=https://api.example.com` and list the site in
`CORS_ALLOWED_ORIGINS`. The refresh cookie is `SameSite=Strict`, so the app and the API
must share a registrable domain (`app.example.com` + `api.example.com` works;
two unrelated domains do not). In production keep `COOKIE_SECURE=true` (the default)
and serve everything over HTTPS. Generate the secrets once and keep them
stable across restarts and instances.

## Troubleshooting

| Symptom | Cause and fix |
|---|---|
| `npx` / `npm exec` fails with "is not recognized" or a truncated path on Windows | npm's `.cmd` shims break when the folder path contains `&`. The project's npm scripts call `node node_modules/...` directly, so use `npm run <script>`, or clone into a path without `&`. |
| Backend exits with `JWT_SECRET must be configured` | You are on the `prod` profile; set `JWT_SECRET` (≥ 32 bytes). |
| `Connection to localhost:5432 refused` | PostgreSQL is not running, or `DB_URL` points at the wrong port. |
| Health shows `DEGRADED` | Redis is unreachable. Redirects and the API keep working; rate limits are not enforced until it returns. |
| Signed out after restarting the backend in dev | No `JWT_SECRET` set, so the key changes per start. Set one in `.env`. |
| 429 Too Many Requests while testing | Rate limits are on by default; raise `RATE_LIMIT_*` or set `RATE_LIMIT_ENABLED=false` locally. |
| Password-reset email never arrives | No mail provider ships with v1. In `dev` the reset link is written to the backend log. |
| Port 8080 or 5173 already in use | `PORT=8081 ./mvnw spring-boot:run` (then `VITE_BACKEND_URL=http://localhost:8081`), or `npm run dev -- --port 5174`. |
