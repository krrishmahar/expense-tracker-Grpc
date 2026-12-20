import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL } from './common.js';

// Spike test: sudden burst against /api/v1/auth/login to verify Redis Token Bucket 429 protection and recovery.
const throttled = new Counter('auth_429');

export const options = {
  stages: [
    { duration: '10s', target: 5 },
    { duration: '5s', target: 100 },
    { duration: '20s', target: 100 },
    { duration: '10s', target: 5 },
    { duration: '15s', target: 0 },
  ],
  thresholds: {
    auth_429: ['count>0'],
    http_req_duration: ['p(95)<1000'],
  },
};

export default function () {
  const res = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ email: 'spike@example.com', password: 'WrongPassword123!' }),
    { headers: { 'Content-Type': 'application/json' } }
  );
  if (res.status === 429) throttled.add(1);
  check(res, {
    '429 includes Retry-After': (r) => r.status !== 429 || r.headers['Retry-After'] !== undefined,
    'no 5xx errors under spike': (r) => r.status < 500,
  });
}
