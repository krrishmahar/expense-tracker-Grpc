import http from 'k6/http';
import { Counter, Gauge, Rate, Trend } from 'k6/metrics';

export const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
export const GATEWAY_URLS = (__ENV.GATEWAY_URLS || BASE_URL)
  .split(',')
  .map((u) => u.trim().replace(/\/+$/, ''))
  .filter(Boolean);
export const GRPC_PROFILE_ADDR = __ENV.GRPC_PROFILE_ADDR || 'localhost:9091';
export const GRPC_EXPENSE_ADDR = __ENV.GRPC_EXPENSE_ADDR || 'localhost:9092';
export const TEST_PASSWORD = __ENV.TEST_PASSWORD || 'StrongPerfPass123!';
export const THINK_TIME_SEC = Number(__ENV.THINK_TIME_MS || 500) / 1000;

// Custom metrics cleanly separating business success from expected 429 throttling and real errors.
export const appSuccessRate = new Rate('app_requests_success');
export const appSuccessCount = new Counter('app_success_count');
export const rateLimitedRate = new Rate('rate_limited_429');
export const rateLimitedCount = new Counter('rate_limited_count');
export const clientErrorRate = new Rate('client_errors_4xx');
export const clientErrorCount = new Counter('client_error_count');
export const serverErrorRate = new Rate('server_errors_5xx');
export const serverErrorCount = new Counter('server_error_count');
export const unexpectedRate = new Rate('unexpected_responses');
export const unexpectedCount = new Counter('unexpected_count');
export const appSuccessDuration = new Trend('app_success_duration_ms', true);
export const activeUsersGauge = new Gauge('active_users');

/**
 * Picks a gateway URL in round-robin order for multi-instance scalability testing.
 */
export function pickGatewayUrl(index = 0) {
  return GATEWAY_URLS[Math.abs(index) % GATEWAY_URLS.length];
}

/**
 * Records strictly separated status/latency metrics for an HTTP response.
 * HTTP 429 is NEVER counted as an application success (2xx) nor as a 5xx server failure.
 */
export function recordHttpOutcome(res, allow429AsExpected = false) {
  const status = res.status;
  const is2xx = status >= 200 && status < 300;
  const is429 = status === 429;
  const isOther4xx = status >= 400 && status < 500 && !is429;
  const is5xx = status >= 500 && status < 600;
  const isUnexpected = !is2xx && !(allow429AsExpected && is429);

  appSuccessRate.add(is2xx);
  if (is2xx) {
    appSuccessCount.add(1);
    appSuccessDuration.add(res.timings.duration);
  }

  rateLimitedRate.add(is429);
  if (is429) rateLimitedCount.add(1);

  clientErrorRate.add(isOther4xx);
  if (isOther4xx) clientErrorCount.add(1);

  serverErrorRate.add(is5xx);
  if (is5xx) serverErrorCount.add(1);

  unexpectedRate.add(isUnexpected);
  if (isUnexpected) unexpectedCount.add(1);

  return { is2xx, is429, isOther4xx, is5xx };
}

export function authHeaders(token, extraHeaders = {}) {
  return Object.assign(
    {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json',
    },
    extraHeaders
  );
}

/**
 * Registers (or logs in) an isolated user account with a distinct email & optional X-Forwarded-For IP.
 */
export function provisionUser(email, password = TEST_PASSWORD, forwardedIp = null, baseUrl = BASE_URL) {
  const headers = { 'Content-Type': 'application/json' };
  if (forwardedIp) headers['X-Forwarded-For'] = forwardedIp;

  const regRes = http.post(
    `${baseUrl}/api/v1/auth/register`,
    JSON.stringify({ fullName: `Perf ${email.split('@')[0]}`, email, password }),
    { headers, tags: { endpoint: 'auth_register' } }
  );
  if (regRes.status === 201) {
    return { email, token: regRes.json('token.token'), ip: forwardedIp };
  }

  const loginRes = http.post(
    `${baseUrl}/api/v1/auth/login`,
    JSON.stringify({ email, password }),
    { headers, tags: { endpoint: 'auth_login' } }
  );
  if (loginRes.status === 200) {
    return { email, token: loginRes.json('token'), ip: forwardedIp };
  }
  throw new Error(`Provision failed for ${email}: register=${regRes.status}, login=${loginRes.status}`);
}

/**
 * Generates a pool of isolated test users in setup() to avoid single-user rate-limit / DB contention.
 */
export function provisionUserPool(count, prefix, baseUrl = BASE_URL) {
  const runId = `${Date.now()}-${Math.floor(Math.random() * 1e6)}`;
  const users = [];
  for (let i = 0; i < count; i++) {
    const email = `${prefix}-${runId}-${i}@example.com`;
    // Synthetic TEST-NET-3 IP per provisioned user so auth setup stays isolated per user.
    const octet3 = Math.floor(i / 250) % 250;
    const octet4 = (i % 250) + 1;
    const ip = `203.0.${octet3}.${octet4}`;
    users.push(provisionUser(email, TEST_PASSWORD, ip, baseUrl));
  }
  return users;
}

export function syntheticIpForVu(vuId) {
  const octet3 = Math.floor(vuId / 250) % 250;
  const octet4 = (vuId % 250) + 1;
  return `198.51.${octet3}.${octet4}`;
}

function metricVal(data, name, field, fallback = 0) {
  const m = data.metrics && data.metrics[name];
  if (!m || !m.values || m.values[field] === undefined || m.values[field] === null) {
    return fallback;
  }
  return m.values[field];
}

/**
 * Formats a concise human-readable summary clearly distinguishing:
 * Total RPS vs Successful (2xx) RPS vs Rejected (429) RPS vs real 4xx/5xx errors.
 */
export function buildSummary(data, title) {
  const durSec = Math.max(0.001, (data.state.testRunDurationMs || 1000) / 1000);
  const totalReqs = metricVal(data, 'http_reqs', 'count');
  const okCount = metricVal(data, 'app_success_count', 'count');
  const rlCount = metricVal(data, 'rate_limited_count', 'count');
  const err4xx = metricVal(data, 'client_error_count', 'count');
  const err5xx = metricVal(data, 'server_error_count', 'count');
  const unexp = metricVal(data, 'unexpected_count', 'count');

  const lines = [
    '',
    `=== ${title} SUMMARY (${durSec.toFixed(1)}s) ===`,
    `Total HTTP throughput:      ${(totalReqs / durSec).toFixed(2)} req/s (${totalReqs} total)`,
    `Successful (2xx) throughput:${(okCount / durSec).toFixed(2)} req/s (${okCount} ok, ${(metricVal(data, 'app_requests_success', 'rate') * 100).toFixed(2)}%)`,
    `Rate-limited (429) rate:    ${(rlCount / durSec).toFixed(2)} req/s (${rlCount} throttled, ${(metricVal(data, 'rate_limited_429', 'rate') * 100).toFixed(2)}%)`,
    `Client errors (4xx!=429):   ${err4xx} (${(metricVal(data, 'client_errors_4xx', 'rate') * 100).toFixed(2)}%)`,
    `Server errors (5xx):        ${err5xx} (${(metricVal(data, 'server_errors_5xx', 'rate') * 100).toFixed(2)}%)`,
    `Unexpected responses:       ${unexp} (${(metricVal(data, 'unexpected_responses', 'rate') * 100).toFixed(2)}%)`,
    `Success (2xx) latency ms:   p50=${metricVal(data, 'app_success_duration_ms', 'med').toFixed(2)}  p90=${metricVal(data, 'app_success_duration_ms', 'p(90)').toFixed(2)}  p95=${metricVal(data, 'app_success_duration_ms', 'p(95)').toFixed(2)}  p99=${metricVal(data, 'app_success_duration_ms', 'p(99)').toFixed(2)}`,
    `All HTTP latency ms:        p50=${metricVal(data, 'http_req_duration', 'med').toFixed(2)}  p90=${metricVal(data, 'http_req_duration', 'p(90)').toFixed(2)}  p95=${metricVal(data, 'http_req_duration', 'p(95)').toFixed(2)}  p99=${metricVal(data, 'http_req_duration', 'p(99)').toFixed(2)}`,
    `k6 http_req_failed:         ${(metricVal(data, 'http_req_failed', 'rate') * 100).toFixed(2)}%`,
    '',
  ];
  return { stdout: lines.join('\n') };
}
