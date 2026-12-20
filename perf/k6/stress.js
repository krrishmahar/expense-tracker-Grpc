import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL, authHeaders, registerAndLogin } from './common.js';

// Stress test: ramp well past steady capacity to observe 429 (rate limit), 503 (circuit breaker/bulkhead), and recovery.
const rateLimited = new Counter('status_429');
const serviceUnavailable = new Counter('status_503');

export const options = {
  stages: [
    { duration: '30s', target: 25 },
    { duration: '30s', target: 75 },
    { duration: '30s', target: 150 },
    { duration: '30s', target: 0 },
  ],
  thresholds: {
    http_req_duration: ['p(95)<1500'],
  },
};

export function setup() {
  return { token: registerAndLogin() };
}

export default function (data) {
  const res = http.get(`${BASE_URL}/api/v1/balance`, { headers: authHeaders(data.token) });
  if (res.status === 429) rateLimited.add(1);
  if (res.status === 503) serviceUnavailable.add(1);
  check(res, {
    'graceful status (200/429/503/504)': (r) => [200, 429, 503, 504].includes(r.status),
  });
}
