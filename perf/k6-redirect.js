// k6 load test for the redirect path. Provided for teams that use k6; the numbers in
// docs/PERFORMANCE.md were measured with the Java harness (LoadTest.java), not this script.
//
//   k6 run -e BASE=http://localhost:8080 -e CODES=mdn-302,pg-indexes perf/k6-redirect.js
//
// Raise RATE_LIMIT_REDIRECT on the target first, or most requests will measure 429s.
import http from 'k6/http'
import { check } from 'k6'

const BASE = __ENV.BASE || 'http://localhost:8080'
const CODES = (__ENV.CODES || '').split(',').filter(Boolean)

export const options = {
  scenarios: {
    redirects: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '15s', target: 16 },
        { duration: '30s', target: 64 },
        { duration: '30s', target: 128 },
        { duration: '10s', target: 0 },
      ],
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{expected_response:true}': ['p(99)<50'],
  },
}

export function setup() {
  if (!CODES.length) throw new Error('Pass short codes with -e CODES=code1,code2')
}

export default function () {
  const code = CODES[Math.floor(Math.random() * CODES.length)]
  const res = http.get(`${BASE}/${code}`, {
    redirects: 0,
    // A distinct User-Agent per iteration makes every request a new visitor, so each one is recorded.
    headers: { 'User-Agent': `k6 visitor ${__VU}-${__ITER}` },
  })
  check(res, { 'is 302': (r) => r.status === 302 })
}
