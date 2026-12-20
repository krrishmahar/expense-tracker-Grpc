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

// Baseline test: 1-5 VUs establishing healthy application latency and throughput.
const VUS = Number(__ENV.VUS || 3);
const DURATION = __ENV.DURATION || '30s';

export const options = {
  vus: VUS,
  duration: DURATION,
  thresholds: {
    app_requests_success: ['rate>0.99'],
    rate_limited_429: ['rate==0'],
    server_errors_5xx: ['rate==0'],
    unexpected_responses: ['rate==0'],
    app_success_duration_ms: ['p(50)<50', 'p(90)<150', 'p(95)<250', 'p(99)<500'],
  },
};

export function setup() {
  const users = provisionUserPool(VUS, 'baseline');
  // Seed a category and base income per isolated user.
  return users.map((u) => {
    const h = authHeaders(u.token);
    http.put(`${BASE_URL}/api/v1/income`, JSON.stringify({ amount: 5000.0 }), { headers: h });
    const catRes = http.post(
      `${BASE_URL}/api/v1/categories`,
      JSON.stringify({ name: 'Baseline Food', type: 'EXPENSE' }),
      { headers: h }
    );
    return { ...u, categoryId: catRes.json('id') };
  });
}

export default function (users) {
  const user = users[(__VU - 1) % users.length];
  const headers = authHeaders(user.token);
  activeUsersGauge.add(VUS);

  const profileRes = http.get(`${BASE_URL}/api/v1/profiles/me`, { headers, tags: { policy: 'read' } });
  recordHttpOutcome(profileRes);
  check(profileRes, {
    'profile 200 with email': (r) => r.status === 200 && r.json('email') === user.email,
  });

  const catRes = http.get(`${BASE_URL}/api/v1/categories`, { headers, tags: { policy: 'read' } });
  recordHttpOutcome(catRes);
  check(catRes, {
    'categories 200 array': (r) => r.status === 200 && Array.isArray(r.json()),
  });

  const balRes = http.get(`${BASE_URL}/api/v1/balance`, { headers, tags: { policy: 'report' } });
  recordHttpOutcome(balRes);
  check(balRes, {
    'balance 200 numeric': (r) => r.status === 200 && r.json('netBalance') !== undefined,
  });

  sleep(1);
}

export function handleSummary(data) {
  return buildSummary(data, 'BASELINE');
}
