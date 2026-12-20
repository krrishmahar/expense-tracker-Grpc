import http from 'k6/http';
import { check } from 'k6';
import {
  BASE_URL,
  activeUsersGauge,
  authHeaders,
  buildSummary,
  provisionUserPool,
  recordHttpOutcome,
} from './common.js';

// Stress test: progressively ramp isolated authenticated users beyond normal capacity
// to observe throughput plateau, tail latency growth, 429 protection, and graceful degradation.
http.setResponseCallback(http.expectedStatuses({ min: 200, max: 299 }, 429));

const MAX_VUS = Number(__ENV.MAX_VUS || 80);
const USER_POOL = Math.max(20, Number(__ENV.USER_POOL || 40));

export const options = {
  stages: [
    { duration: '20s', target: Math.floor(MAX_VUS * 0.25) },
    { duration: '20s', target: Math.floor(MAX_VUS * 0.6) },
    { duration: '20s', target: MAX_VUS },
    { duration: '15s', target: 0 },
  ],
  thresholds: {
    server_errors_5xx: ['rate<0.05'],
    unexpected_responses: ['rate<0.05'],
    app_success_duration_ms: ['p(95)<1500'],
  },
};

export function setup() {
  return provisionUserPool(USER_POOL, 'stress');
}

export default function (users) {
  const user = users[(__VU - 1) % users.length];
  const headers = authHeaders(user.token);
  activeUsersGauge.add(__VU);

  const res = http.get(`${BASE_URL}/api/v1/balance`, { headers, tags: { policy: 'report' } });
  recordHttpOutcome(res, true);
  check(res, {
    'graceful status (200 or 429)': (r) => r.status === 200 || r.status === 429,
    '200 contains netBalance': (r) => r.status !== 200 || r.json('netBalance') !== undefined,
    '429 includes Retry-After': (r) => r.status !== 429 || Number(r.headers['Retry-After']) >= 1,
  });
}

export function handleSummary(data) {
  return buildSummary(data, 'STRESS');
}
