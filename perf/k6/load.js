import http from 'k6/http';
import { check, sleep } from 'k6';
import {
  BASE_URL,
  THINK_TIME_SEC,
  activeUsersGauge,
  authHeaders,
  buildSummary,
  provisionUserPool,
  recordHttpOutcome,
} from './common.js';

// Load test: realistic multi-user read/write/report mix staying within per-user rate limits.
const TARGET_VUS = Number(__ENV.VUS || 15);
const USER_POOL = Math.max(TARGET_VUS, Number(__ENV.USER_POOL || 20));
const DURATION = __ENV.DURATION || '1m';

export const options = {
  stages: [
    { duration: '15s', target: Math.max(1, Math.floor(TARGET_VUS / 2)) },
    { duration: DURATION, target: TARGET_VUS },
    { duration: '10s', target: 0 },
  ],
  thresholds: {
    app_requests_success: ['rate>0.98'],
    rate_limited_429: ['rate<0.02'],
    server_errors_5xx: ['rate<0.005'],
    unexpected_responses: ['rate<0.01'],
    app_success_duration_ms: ['p(50)<60', 'p(90)<150', 'p(95)<250', 'p(99)<500'],
  },
};

export function setup() {
  return provisionUserPool(USER_POOL, 'load').map((u) => {
    const headers = authHeaders(u.token);
    http.put(`${BASE_URL}/api/v1/income`, JSON.stringify({ amount: 10000.0 }), { headers });
    const catRes = http.post(
      `${BASE_URL}/api/v1/categories`,
      JSON.stringify({ name: 'Load Groceries', type: 'EXPENSE' }),
      { headers }
    );
    return { ...u, categoryId: catRes.json('id') };
  });
}

export default function (users) {
  const user = users[(__VU - 1) % users.length];
  const headers = authHeaders(user.token);
  activeUsersGauge.add(TARGET_VUS);

  // Realistic mix: reads (profile, categories, transactions) + report (balance) + occasional write
  const p = http.get(`${BASE_URL}/api/v1/profiles/me`, { headers, tags: { policy: 'read' } });
  recordHttpOutcome(p);
  check(p, { 'profile ok': (r) => r.status === 200 && r.json('email') === user.email });

  const txList = http.get(`${BASE_URL}/api/v1/transactions`, { headers, tags: { policy: 'read' } });
  recordHttpOutcome(txList);
  check(txList, { 'transactions list ok': (r) => r.status === 200 && Array.isArray(r.json()) });

  if (__ITER % 5 === 0) {
    const txRes = http.post(
      `${BASE_URL}/api/v1/transactions`,
      JSON.stringify({
        amount: 12.5,
        categoryId: user.categoryId,
        type: 'EXPENSE',
        description: `Load tx ${__VU}-${__ITER}`,
      }),
      { headers, tags: { policy: 'write' } }
    );
    recordHttpOutcome(txRes);
    check(txRes, { 'tx created 201': (r) => r.status === 201 && Boolean(r.json('id')) });
  }

  const bal = http.get(`${BASE_URL}/api/v1/balance`, { headers, tags: { policy: 'report' } });
  recordHttpOutcome(bal);
  check(bal, { 'balance ok': (r) => r.status === 200 && r.json('totalIncome') !== undefined });

  sleep(THINK_TIME_SEC);
}

export function handleSummary(data) {
  return buildSummary(data, 'LOAD');
}
