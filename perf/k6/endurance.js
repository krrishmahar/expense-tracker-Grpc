import http from 'k6/http';
import { check, sleep } from 'k6';
import {
  BASE_URL,
  activeUsersGauge,
  authHeaders,
  buildSummary,
  provisionUserPool,
  recordHttpOutcome,
} from './common.js';

// Endurance (soak) test: sustained load checking memory, HikariCP pool stability, and JWKS cache TTL refreshes.
const VUS = Number(__ENV.VUS || 10);
const DURATION = __ENV.DURATION || '10m';

export const options = {
  vus: VUS,
  duration: DURATION,
  thresholds: {
    app_requests_success: ['rate>0.98'],
    server_errors_5xx: ['rate<0.01'],
    unexpected_responses: ['rate<0.02'],
    app_success_duration_ms: ['p(95)<400', 'p(99)<1000'],
  },
};

export function setup() {
  return provisionUserPool(VUS, 'endurance');
}

export default function (users) {
  const user = users[(__VU - 1) % users.length];
  const headers = authHeaders(user.token);
  activeUsersGauge.add(VUS);

  const res = http.get(`${BASE_URL}/api/v1/balance`, { headers, tags: { policy: 'report' } });
  recordHttpOutcome(res);
  check(res, {
    'healthy balance response': (r) => r.status === 200 && r.json('netBalance') !== undefined,
  });
  sleep(0.5);
}

export function handleSummary(data) {
  return buildSummary(data, 'ENDURANCE');
}
