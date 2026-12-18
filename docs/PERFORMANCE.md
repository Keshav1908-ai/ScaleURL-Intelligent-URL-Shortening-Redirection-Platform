# Performance

Everything on this page was **measured**, on one laptop, on 2026-12-18. These
are numbers for this machine and this setup, not capacity claims for a
production deployment. The raw reports are in [`perf-results/`](perf-results/).

## Setup

| | |
|---|---|
| Machine | Intel Core i5-12500H (12 cores / 16 threads), 16 GB RAM, Windows 11 |
| Server | Packaged jar, `prod` profile, Java 22 (bytecode 21), `-Xmx1g`, virtual threads, Tomcat defaults |
| PostgreSQL | 14 (embedded binaries via the local launcher), same machine, default settings, separate `scaleurl_perf` database |
| Redis | `redis-server` bundled with embedded-redis 1.4.3, same machine, no persistence |
| Load generator | [`LoadTest.java`](../scaleurl-backend/src/test/java/com/scaleurl/perf/LoadTest.java): closed loop, one virtual thread per concurrent user, Java `HttpClient`, **same machine as the server** |
| Rate limits | Raised by environment variables for the run (otherwise every step measures 429s) |
| Click pipeline | Defaults: queue 100,000, batch 1,000, 4 writer threads |

Each step runs for 15 seconds after a 5-second warm-up. The generator creates
200 links first, then:

- **Redirects**: `GET /{code}` spread over the 200 links. Every request carries a
  unique `User-Agent`, so every redirect is a distinct visitor and *must* be
  recorded. De-duplication cannot hide lost clicks.
- **Create**: authenticated `POST /api/v1/urls` with generated codes.
- **Accuracy**: once the redirect steps end, it polls the 200 links until their
  click counts stop changing, then compares the total with the number of 302s it
  received.

## Results: Redis available

| Scenario | Concurrency | Requests | req/s | p50 ms | p90 ms | p99 ms | max ms | Errors |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Redirect | 16 | 161,129 | 10,741 | 1.38 | 2.02 | 4.01 | 23.0 | 0 |
| Redirect | 64 | 206,277 | 13,749 | 4.30 | 6.60 | 12.77 | 40.6 | 0 |
| Redirect | 128 | 187,024 | 12,461 | 9.82 | 13.28 | 24.22 | 45.5 | 0 |
| Create | 8 | 15,647 | 2,235 | 3.16 | 4.62 | 10.27 | 32.6 | 0 |
| Create | 32 | 31,230 | 4,456 | 6.36 | 10.46 | 23.67 | 45.2 | 0 |

**Click accuracy: 601,599 redirects answered, 601,599 clicks recorded, 0 lost.**

## Results: Redis unavailable

The same build pointed at a Redis port with nothing listening. Health reported
`DEGRADED`, every redirect went to PostgreSQL, and rate limiting and click
de-duplication were skipped (fail-open).

| Scenario | Concurrency | Requests | req/s | p50 ms | p90 ms | p99 ms | max ms | Errors |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Redirect | 16 | 137,618 | 9,174 | 1.14 | 2.93 | 10.43 | 249.3 | 0 |
| Redirect | 64 | 183,197 | 12,211 | 4.69 | 8.47 | 14.03 | 220.5 | 0 |
| Redirect | 128 | 186,768 | 12,446 | 9.56 | 17.64 | 25.26 | 399.1 | 0 |
| Create | 8 | 16,397 | 2,342 | 2.77 | 5.24 | 12.54 | 68.7 | 0 |
| Create | 32 | 39,193 | 5,595 | 5.30 | 8.29 | 14.42 | 82.5 | 0 |

**Click accuracy: 513,167 / 513,167, 0 lost.** No request failed while Redis was down.

## How to read these numbers

- **The service stayed correct under load.** No errors, and every 302 became a
  stored click, in both runs.
- **Redis matters less here than it would in production.** With 200 hot links,
  PostgreSQL serves every lookup from its own buffer cache over a loopback
  socket, so the gap between the two runs is small (about 10% at low
  concurrency, mostly in p90/p99 and max latency). Against a remote database
  with a large working set, the gap would be much larger. That is the case the
  cache exists for.
- **Create is faster without Redis** because the Redis run also performs a rate
  limit check and a cache write per request, and both runs share the CPU with
  the load generator.
- **The bottleneck is the machine, not a lock.** Server, database, Redis and
  load generator compete for the same 16 threads; throughput peaks around
  c = 64 and flattens at 128 while latency grows linearly, which is CPU
  saturation. The click writers' batch inserts are part of the same CPU budget.
- **What was fixed because of this test.** The first run used one click-writer
  thread and a 50,000-event queue. It reached slightly higher redirect throughput
  (about 16.5k req/s at c = 64) but **dropped about 380,000 clicks** because the
  writer could not keep up and the queue overflowed. Parallel writers (sorted
  counter updates so they cannot deadlock), a larger queue and batch, and a
  reusable per-thread HMAC brought losses to zero at a cost of some peak
  redirect throughput. That is the right trade for an analytics product.

## Reproducing

```bash
# 1. Infrastructure (or use installed PostgreSQL/Redis)
cd scaleurl-backend
./mvnw test-compile exec:java -Dexec.classpathScope=test \
  -Dexec.mainClass=com.scaleurl.devtools.LocalInfraLauncher

# 2. Server under test (another terminal)
./mvnw -q -DskipTests package
SPRING_PROFILES_ACTIVE=prod PORT=8081 DB_URL=jdbc:postgresql://localhost:5432/scaleurl_perf \
JWT_SECRET="$(openssl rand -base64 48)" COOKIE_SECURE=false \
RATE_LIMIT_REDIRECT=100000000 RATE_LIMIT_CREATE_USER=100000000 \
RATE_LIMIT_API=100000000 RATE_LIMIT_AUTH=1000 \
java -Xmx1g -jar target/scaleurl-backend-*.jar
# Redis-unavailable variant: add REDIS_PORT=6390 (any port with nothing listening)

# 3. Load (another terminal)
./mvnw test-compile exec:java -Dexec.classpathScope=test \
  -Dexec.mainClass=com.scaleurl.perf.LoadTest \
  -Dexec.args="http://localhost:8081 15 16,64,128 redis-available"
# report: target/perf-redis-available.md
```

Create the `scaleurl_perf` database first (`CREATE DATABASE scaleurl_perf OWNER scaleurl;`),
or leave `DB_URL` unset to use the development database.

## k6 scripts (not run here)

[`perf/k6-redirect.js`](../perf/k6-redirect.js) and
[`perf/k6-create.js`](../perf/k6-create.js) model the same scenarios with
thresholds for teams that use k6. **k6 was not installed on the machine used
for this project, so these scripts have not been run and no k6 results are
claimed.** Run with, for example,
`k6 run -e BASE=http://localhost:8081 -e CODES=abc1234,def5678 perf/k6-redirect.js`
(`k6-create.js` also needs `-e EMAIL=… -e PASSWORD=…` for an existing account).
