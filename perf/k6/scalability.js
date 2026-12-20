import http from 'k6/http';
import { check, sleep } from 'k6';
import {
  GATEWAY_URLS,
  activeUsersGauge,
  authHeaders,
  buildSummary,
  pickGatewayUrl,
  provisionUserPool,
  recordHttpOutcome,
} from './common.js';

// Scalability test: compares throughput & latency across 1 vs N gateway instances (via GATEWAY_URLS),
// using a pool of isolated users so Redis-backed rate limits stay shared without single-user bottleneck.
const USER_POOL = Math.max(20, Number(__ENV.USER_POOL || 40));

export const options = {
  stages: [
    { duration: '15s', target: 10 },
    { duration: '20s', target: 10 },
    { duration: '15s', target: 25 },
    { duration: '20s', target: 25 },
    { duration: '15s', target: 50 },
    { duration: '20s', target: 50 },
    { duration: '10s', target: 0 },
  ],
  thresholds: {
    app_requests_success: ['rate>0.95'],
    server_errors_5xx: ['rate<0.01'],
    unexpected_responses: ['rate<0.05'],
    app_success_duration_ms: ['p(95)<500'],
  },
};

export function setup() {
  return {
    instances: GATEWAY_URLS.length,
    users: provisionUserPool(USER_POOL, 'scale', GATEWAY_URLS[0]),
  };
}

export default function (data) {
  const user = data.users[(__VU - 1) % data.users.length];
  const baseUrl = pickGatewayUrl(__VU + __ITER);
  activeUsersGauge.add(__VU);

  const res = http.get(`${baseUrl}/api/v1/profiles/me`, {
    headers: authHeaders(user.token),
    tags: { policy: 'read', instance_count: String(data.instances) },
  });
  recordHttpOutcome(res);
  check(res, {
    'profile 200 matches user': (r) => r.status === 200 && r.json('email') === user.email,
  });
  sleep(0.15);
}

export function handleSummary(data) {
  return buildSummary(data, `SCALABILITY (${GATEWAY_URLS.length} gateway instance(s))`);
}
