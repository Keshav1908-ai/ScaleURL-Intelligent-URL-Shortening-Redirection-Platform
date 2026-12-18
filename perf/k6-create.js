// k6 load test for authenticated link creation. Not run as part of docs/PERFORMANCE.md.
//
//   k6 run -e BASE=http://localhost:8080 -e EMAIL=perf@example.com -e PASSWORD=PerfPass2026 perf/k6-create.js
//
// The account must exist. Raise RATE_LIMIT_CREATE_USER on the target first.
import http from 'k6/http'
import { check } from 'k6'

const BASE = __ENV.BASE || 'http://localhost:8080'

export const options = {
  vus: 32,
  duration: '30s',
  thresholds: { http_req_failed: ['rate<0.01'], http_req_duration: ['p(99)<100'] },
}

export function setup() {
  const res = http.post(`${BASE}/api/v1/auth/login`, JSON.stringify({ email: __ENV.EMAIL, password: __ENV.PASSWORD, rememberMe: false }), {
    headers: { 'Content-Type': 'application/json' },
  })
  if (res.status !== 200) throw new Error(`login failed: ${res.status} ${res.body}`)
  return { token: res.json('data.accessToken') }
}

export default function ({ token }) {
  const res = http.post(`${BASE}/api/v1/urls`, JSON.stringify({ originalUrl: `https://example.com/k6/${__VU}/${__ITER}` }), {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
  })
  check(res, { 'is 201': (r) => r.status === 201 })
}
