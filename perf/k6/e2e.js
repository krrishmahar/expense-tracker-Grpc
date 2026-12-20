import http from 'k6/http';
import { check, sleep } from 'k6';
import {
  BASE_URL,
  authHeaders,
  buildSummary,
  provisionUserPool,
  recordHttpOutcome,
} from './common.js';

// End-to-end user workflow test through the full stack:
// Authenticate -> Profile -> Categories -> Set Income -> Create Expense -> List Transactions ->
// Balance -> Update Transaction -> Verify Updated Balance -> Delete Transaction.
const VUS = Number(__ENV.VUS || 5);
const ITERATIONS = Number(__ENV.ITERATIONS || 10);

export const options = {
  vus: VUS,
  iterations: VUS * ITERATIONS,
  thresholds: {
    app_requests_success: ['rate==1'],
    rate_limited_429: ['rate==0'],
    server_errors_5xx: ['rate==0'],
    unexpected_responses: ['rate==0'],
    app_success_duration_ms: ['p(95)<400'],
  },
};

export function setup() {
  return provisionUserPool(VUS, 'e2e');
}

export default function (users) {
  const user = users[(__VU - 1) % users.length];
  const headers = authHeaders(user.token);

  // 1. Profile
  const prof = http.get(`${BASE_URL}/api/v1/profiles/me`, { headers });
  recordHttpOutcome(prof);
  check(prof, { 'E2E profile 200': (r) => r.status === 200 && r.json('email') === user.email });

  // 2. Ensure category exists per VU iteration
  const catName = `E2E-${__VU}-${__ITER}`;
  const catCreate = http.post(
    `${BASE_URL}/api/v1/categories`,
    JSON.stringify({ name: catName, type: 'EXPENSE' }),
    { headers }
  );
  recordHttpOutcome(catCreate);
  check(catCreate, { 'E2E category created': (r) => r.status === 201 && Boolean(r.json('id')) });
  const catId = catCreate.json('id');

  const catList = http.get(`${BASE_URL}/api/v1/categories`, { headers });
  recordHttpOutcome(catList);
  check(catList, { 'E2E category listed': (r) => r.status === 200 && Array.isArray(r.json()) });

  // 3. Set income to 1000.00
  const inc = http.put(`${BASE_URL}/api/v1/income`, JSON.stringify({ amount: 1000.0 }), { headers });
  recordHttpOutcome(inc);
  check(inc, { 'E2E income set': (r) => r.status === 200 && Number(r.json('amount')) === 1000 });

  // 4. Create expense transaction (250.50)
  const txCreate = http.post(
    `${BASE_URL}/api/v1/transactions`,
    JSON.stringify({ amount: 250.5, categoryId: catId, type: 'EXPENSE', description: 'E2E initial' }),
    { headers }
  );
  recordHttpOutcome(txCreate);
  check(txCreate, { 'E2E tx created': (r) => r.status === 201 && Boolean(r.json('id')) });
  const txId = txCreate.json('id');

  // 5. List transactions
  const txList = http.get(`${BASE_URL}/api/v1/transactions`, { headers });
  recordHttpOutcome(txList);
  check(txList, { 'E2E tx list contains created': (r) => r.status === 200 && r.body.includes(txId) });

  // 6. Verify balance = 749.50
  const bal1 = http.get(`${BASE_URL}/api/v1/balance`, { headers });
  recordHttpOutcome(bal1);
  check(bal1, { 'E2E balance 749.50': (r) => r.status === 200 && Number(r.json('netBalance')) === 749.5 });

  // 7. Update transaction (300.00) & verify balance = 700.00
  const txUpdate = http.put(
    `${BASE_URL}/api/v1/transactions/${txId}`,
    JSON.stringify({ amount: 300.0, categoryId: catId, type: 'EXPENSE', description: 'E2E updated' }),
    { headers }
  );
  recordHttpOutcome(txUpdate);
  check(txUpdate, { 'E2E tx updated': (r) => r.status === 200 && Number(r.json('amount')) === 300 });

  const bal2 = http.get(`${BASE_URL}/api/v1/balance`, { headers });
  recordHttpOutcome(bal2);
  check(bal2, { 'E2E updated balance 700.00': (r) => r.status === 200 && Number(r.json('netBalance')) === 700 });

  // 8. Clean up transaction and category
  const delTx = http.del(`${BASE_URL}/api/v1/transactions/${txId}`, null, { headers });
  recordHttpOutcome(delTx);
  check(delTx, { 'E2E tx deleted 204': (r) => r.status === 204 });

  const delCat = http.del(`${BASE_URL}/api/v1/categories/${catId}`, null, { headers });
  recordHttpOutcome(delCat);
  check(delCat, { 'E2E category deleted 204': (r) => r.status === 204 });

  sleep(0.2);
}

export function handleSummary(data) {
  return buildSummary(data, 'E2E WORKFLOW');
}
