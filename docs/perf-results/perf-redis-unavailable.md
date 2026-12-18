## redis-unavailable

Target `http://localhost:8082`, 15 s per step, 16 logical CPUs, started 2026-12-18T04:37:23.265281Z

### Redirects (`GET /{code}`, every request a distinct visitor)

| Concurrency | Requests | Throughput (req/s) | p50 ms | p90 ms | p99 ms | max ms | Status codes | Errors |
|---:|---:|---:|---:|---:|---:|---:|---|---:|
| 16 | 137,618 | 9,174 | 1.14 | 2.93 | 10.43 | 249.3 | 302: 137,618 | 0 |
| 64 | 183,197 | 12,211 | 4.69 | 8.47 | 14.03 | 220.5 | 302: 183,197 | 0 |
| 128 | 186,768 | 12,446 | 9.56 | 17.64 | 25.26 | 399.1 | 302: 186,768 | 0 |

### Link creation (`POST /api/v1/urls`, authenticated, generated codes)

| Concurrency | Requests | Throughput (req/s) | p50 ms | p90 ms | p99 ms | max ms | Status codes | Errors |
|---:|---:|---:|---:|---:|---:|---:|---|---:|
| 8 | 16,397 | 2,342 | 2.77 | 5.24 | 12.54 | 68.7 | 201: 16,397 | 0 |
| 32 | 39,193 | 5,595 | 5.30 | 8.29 | 14.42 | 82.5 | 201: 39,193 | 0 |

### Click accuracy

- Redirects answered with 302 (warm-up and measured steps): 513,167
- Clicks recorded on those links once the queue drained: 513,167
- Lost clicks: 0 (0.0000%)
