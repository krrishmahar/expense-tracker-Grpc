import http from 'k6/http';
import { check, sleep } from 'k6';
import {
  BASE_URL,
  activeUsersGauge,
  authHeaders,
  buildSummary,
  provisionUserPool,
  recordHttpOutcome,
  syntheticIpForVu,
} from './common.js';

// Spike test: sudden traffic burst followed by return to baseline.
// Verifies system stability, 429 protection during burst, and full recovery to 2xx afterward.
http.setResponseCallback(http.expectedStatuses({ min: 200, max: 299 }, 429));

const SPIKE_VUS = Number(__ENV.SPIKE_VUS || 60);
const USER_POOL = Math.max(10, Number(__ENV.USER_POOL || 20));

export const options = {
  stages: [
    { duration: '10s', target: 5 },
    { duration: '5s', target: SPIKE_VUS },
    { duration: '15s', target: SPIKE_VUS },
    { duration: '5s', target: 5 },
    { duration: '15s', target: 5 },
    { duration: '5s', target: 0 },
  ],
  thresholds: {
    server_errors_5xx: ['rate<0.02'],
    unexpected_responses: ['rate<0.02'],
    app_success_duration_ms: ['p(95)<1000'],
  },
};

export function setup() {
  return provisionUserPool(USER_POOL, 'spike');
}

export default function (users) {
  const user = users[(__VU - 1) % users.length];
  const headers = authHeaders(user.token, { 'X-Forwarded-For': syntheticIpForVu(__VU) });
  activeUsersGauge.add(__VU);

  const res = http.get(`${BASE_URL}/api/v1/balance`, { headers, tags: { policy: 'report' } });
  recordHttpOutcome(res, true);
  check(res, {
    'no 5xx under spike': (r) => r.status < 500,
    '429 includes Retry-After': (r) => r.status !== 429 || Number(r.headers['Retry-After']) >= 1,
  });
  sleep(0.1);
}

export function handleSummary(data) {
  return buildSummary(data, 'SPIKE');
}
