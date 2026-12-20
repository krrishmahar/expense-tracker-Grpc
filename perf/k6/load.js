import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL, authHeaders, registerAndLogin } from './common.js';

// Load test: steady expected traffic validating P95/P99 latency and low error rates.
export const options = {
  stages: [
    { duration: '30s', target: 10 },
    { duration: '1m', target: 10 },
    { duration: '15s', target: 0 },
  ],
  thresholds: {
    http_req_duration: ['p(95)<300', 'p(99)<750'],
    http_req_failed: ['rate<0.01'],
  },
};

export function setup() {
  return { token: registerAndLogin() };
}

export default function (data) {
  const res = http.get(`${BASE_URL}/api/v1/balance`, { headers: authHeaders(data.token) });
  check(res, {
    'status is 200 or 429': (r) => r.status === 200 || r.status === 429,
  });
  sleep(0.2);
}
