import http from 'k6/http';
import { check, sleep } from 'k6';
import {
  BASE_URL,
  authHeaders,
  buildSummary,
  provisionUserPool,
  recordHttpOutcome,
} from './common.js';

// Rate-limit verification test: tests below, at, and above configured limits,
// verifies HTTP 429 + Retry-After header, and confirms recovery after replenishment.
// Mark 429 as an expected outcome ONLY in this rate-limit control test.
http.setResponseCallback(http.expectedStatuses({ min: 200, max: 299 }, 429));

export const options = {
  vus: 1,
  iterations: 1,
  thresholds: {
    server_errors_5xx: ['rate==0'],
    unexpected_responses: ['rate==0'],
    rate_limited_count: ['count>0'],
    app_success_count: ['count>0'],
  },
};

export function setup() {
  return provisionUserPool(2, 'ratelimit');
}

export default function (users) {
  const user = users[0];
  const headers = authHeaders(user.token);
  const reportBurst = Number(__ENV.REPORT_BURST || 30);

  // 1. Below limit: 5 sequential reads succeed with X-RateLimit-Policy: read
  for (let i = 0; i < 5; i++) {
    const res = http.get(`${BASE_URL}/api/v1/categories`, { headers, tags: { phase: 'below_limit' } });
    recordHttpOutcome(res, true);
    check(res, {
      'below-limit read returns 200': (r) => r.status === 200,
      'policy header is read': (r) => r.headers['X-Ratelimit-Policy'] === 'read',
    });
  }

  // 2. Above limit on report policy (/api/v1/balance): fire burst + overflow to trigger 429
  let saw429 = false;
  let retryAfterSec = 1;
  const totalBurst = reportBurst + 20;
  for (let i = 0; i < totalBurst; i++) {
    const res = http.get(`${BASE_URL}/api/v1/balance`, { headers, tags: { phase: 'above_limit' } });
    recordHttpOutcome(res, true);
    if (res.status === 429) {
      saw429 = true;
      retryAfterSec = Math.max(retryAfterSec, Number(res.headers['Retry-After'] || 1));
      check(res, {
        '429 includes Retry-After >= 1': (r) => Number(r.headers['Retry-After']) >= 1,
        '429 includes policy=report': (r) => r.headers['X-Ratelimit-Policy'] === 'report',
        '429 body mentions rate limit': (r) => String(r.json('message') || '').toLowerCase().includes('rate limit'),
      });
    }
  }
  check(saw429, { 'report burst triggered HTTP 429': (v) => v === true });

  // 3. Recovery check: wait for Retry-After replenishment window and confirm 200 resumes
  sleep(retryAfterSec + 0.5);
  const recovery = http.get(`${BASE_URL}/api/v1/balance`, { headers, tags: { phase: 'recovery' } });
  recordHttpOutcome(recovery, true);
  check(recovery, {
    'recovers to 200 after Retry-After': (r) => r.status === 200 && r.json('netBalance') !== undefined,
  });

  // 4. Isolation check: second distinct user is NOT throttled by first user's exhausted bucket
  const otherUserRes = http.get(`${BASE_URL}/api/v1/balance`, {
    headers: authHeaders(users[1].token),
    tags: { phase: 'isolation' },
  });
  recordHttpOutcome(otherUserRes, true);
  check(otherUserRes, {
    'other user bucket remains unthrottled (200)': (r) => r.status === 200,
  });
}

export function handleSummary(data) {
  return buildSummary(data, 'RATE-LIMIT');
}
