## redis-available

Target `http://localhost:8081`, 15 s per step, 16 logical CPUs, started 2026-12-18T04:35:20.989902Z

### Redirects (`GET /{code}`, every request a distinct visitor)

| Concurrency | Requests | Throughput (req/s) | p50 ms | p90 ms | p99 ms | max ms | Status codes | Errors |
|---:|---:|---:|---:|---:|---:|---:|---|---:|
| 16 | 161,129 | 10,741 | 1.38 | 2.02 | 4.01 | 23.0 | 302: 161,129 | 0 |
| 64 | 206,277 | 13,749 | 4.30 | 6.60 | 12.77 | 40.6 | 302: 206,277 | 0 |
| 128 | 187,024 | 12,461 | 9.82 | 13.28 | 24.22 | 45.5 | 302: 187,024 | 0 |

### Link creation (`POST /api/v1/urls`, authenticated, generated codes)

| Concurrency | Requests | Throughput (req/s) | p50 ms | p90 ms | p99 ms | max ms | Status codes | Errors |
|---:|---:|---:|---:|---:|---:|---:|---|---:|
| 8 | 15,647 | 2,235 | 3.16 | 4.62 | 10.27 | 32.6 | 201: 15,647 | 0 |
| 32 | 31,230 | 4,456 | 6.36 | 10.46 | 23.67 | 45.2 | 201: 31,230 | 0 |

### Click accuracy

- Redirects answered with 302 (warm-up and measured steps): 601,599
- Clicks recorded on those links once the queue drained: 601,599
- Lost clicks: 0 (0.0000%)
