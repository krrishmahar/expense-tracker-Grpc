import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL, authHeaders, registerAndLogin } from './common.js';

// Scalability test: stepped VU plateaus to measure throughput scaling vs. tail latency degradation.
export const options = {
  stages: [
    { duration: '20s', target: 5 },
    { duration: '30s', target: 5 },
    { duration: '20s', target: 20 },
    { duration: '30s', target: 20 },
    { duration: '20s', target: 50 },
    { duration: '30s', target: 50 },
    { duration: '20s', target: 100 },
    { duration: '30s', target: 100 },
    { duration: '15s', target: 0 },
  ],
  thresholds: {
    http_req_duration: ['p(95)<1000'],
  },
};

export function setup() {
  return { token: registerAndLogin() };
}

export default function (data) {
  const res = http.get(`${BASE_URL}/api/v1/profiles/me`, { headers: authHeaders(data.token) });
  check(res, {
    'status is 200/429/503': (r) => [200, 429, 503].includes(r.status),
  });
  sleep(0.1);
}
