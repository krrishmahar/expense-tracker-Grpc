import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL, authHeaders, registerAndLogin } from './common.js';

// Endurance (soak) test: sustained load checking memory, connection pool stability, and JWKS cache TTL refreshes.
export const options = {
  vus: 10,
  duration: __ENV.DURATION || '15m',
  thresholds: {
    http_req_duration: ['p(95)<400', 'p(99)<1000'],
    http_req_failed: ['rate<0.02'],
  },
};

export function setup() {
  return { token: registerAndLogin() };
}

export default function (data) {
  const res = http.get(`${BASE_URL}/api/v1/balance`, { headers: authHeaders(data.token) });
  check(res, {
    'healthy response (200/429)': (r) => r.status === 200 || r.status === 429,
  });
  sleep(0.5);
}
