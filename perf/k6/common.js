import http from 'k6/http';

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
export const TEST_EMAIL = __ENV.TEST_EMAIL || `perf-${Date.now()}@example.com`;
export const TEST_PASSWORD = __ENV.TEST_PASSWORD || 'StrongPerfPass123!';

export function registerAndLogin() {
  const headers = { 'Content-Type': 'application/json' };
  const regRes = http.post(
    `${BASE_URL}/api/v1/auth/register`,
    JSON.stringify({ fullName: 'Perf User', email: TEST_EMAIL, password: TEST_PASSWORD }),
    { headers }
  );
  if (regRes.status === 201) {
    return regRes.json('token.token');
  }
  const loginRes = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ email: TEST_EMAIL, password: TEST_PASSWORD }),
    { headers }
  );
  if (loginRes.status === 200) {
    return loginRes.json('token');
  }
  throw new Error(`Auth failed: register=${regRes.status}, login=${loginRes.status}`);
}

export function authHeaders(token) {
  return { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' };
}
