import grpc from 'k6/net/grpc';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

// Direct gRPC performance test bypassing api-gateway completely.
// Uses connection reuse per VU against profile-service and expense-service.
const PROFILE_ADDR = __ENV.GRPC_PROFILE_ADDR || 'localhost:9091';
const EXPENSE_ADDR = __ENV.GRPC_EXPENSE_ADDR || 'localhost:9092';
const VUS = Number(__ENV.VUS || 10);
const DURATION = __ENV.DURATION || '30s';
const PASSWORD = __ENV.TEST_PASSWORD || 'StrongGrpcPass123!';

const profileClient = new grpc.Client();
const expenseClient = new grpc.Client();
profileClient.load(['../../grpc-contracts/src/main/proto'], 'profile.proto');
expenseClient.load(['../../grpc-contracts/src/main/proto'], 'expense.proto');

const grpcSuccessRate = new Rate('grpc_requests_success');
const grpcSuccessCount = new Counter('grpc_success_count');
const grpcClientErrorCount = new Counter('grpc_client_errors');
const grpcServerErrorCount = new Counter('grpc_server_errors');
const grpcLatencyMs = new Trend('grpc_success_duration_ms', true);

export const options = {
  vus: VUS,
  duration: DURATION,
  thresholds: {
    grpc_requests_success: ['rate>0.99'],
    grpc_server_errors: ['count==0'],
    grpc_success_duration_ms: ['p(50)<30', 'p(90)<100', 'p(95)<200', 'p(99)<400'],
  },
};

const vuState = {};

function recordGrpc(res, startMs, expectClientError = false) {
  const duration = Date.now() - startMs;
  const ok = res && res.status === grpc.StatusOK;
  const isClientErr = res && [
    grpc.StatusInvalidArgument,
    grpc.StatusNotFound,
    grpc.StatusAlreadyExists,
    grpc.StatusUnauthenticated,
    grpc.StatusPermissionDenied,
  ].includes(res.status);

  if (ok || (expectClientError && isClientErr)) {
    grpcSuccessRate.add(true);
    grpcSuccessCount.add(1);
    grpcLatencyMs.add(duration);
  } else if (isClientErr) {
    grpcSuccessRate.add(false);
    grpcClientErrorCount.add(1);
  } else {
    grpcSuccessRate.add(false);
    grpcServerErrorCount.add(1);
  }
}

export default function () {
  // Connect once per VU to verify HTTP/2 gRPC channel reuse (never reconnect per RPC).
  if (!vuState[__VU]) {
    profileClient.connect(PROFILE_ADDR, { plaintext: true });
    expenseClient.connect(EXPENSE_ADDR, { plaintext: true });

    const email = `grpc-${Date.now()}-${__VU}-${Math.floor(Math.random() * 1e5)}@example.com`;
    const reg = profileClient.invoke('profile.ProfileService/Register', {
      fullName: `gRPC VU ${__VU}`,
      email,
      password: PASSWORD,
    });
    check(reg, { 'gRPC Register OK': (r) => r && r.status === grpc.StatusOK && r.message.token.token });

    const cat = expenseClient.invoke('krrish.expensetracker.ExpenseService/CreateCategory', {
      category: { name: 'gRPC Perf', type: 'EXPENSE', ownerEmail: email },
    });
    check(cat, { 'gRPC CreateCategory OK': (r) => r && r.status === grpc.StatusOK && r.message.category.categoryId });

    expenseClient.invoke('krrish.expensetracker.ExpenseService/SetIncome', {
      ownerEmail: email,
      amount: '5000.00',
    });

    vuState[__VU] = { email, categoryId: cat.message.category.categoryId };
  }

  const state = vuState[__VU];

  // 1. Profile lookup
  let t0 = Date.now();
  const prof = profileClient.invoke('profile.ProfileService/GetProfile', { email: state.email });
  recordGrpc(prof, t0);
  check(prof, { 'GetProfile OK': (r) => r && r.status === grpc.StatusOK && r.message.profile.email === state.email });

  // 2. Balance aggregation (single-pass SQL SUM)
  t0 = Date.now();
  const bal = expenseClient.invoke('krrish.expensetracker.ExpenseService/GetBalance', { ownerEmail: state.email });
  recordGrpc(bal, t0);
  check(bal, { 'GetBalance OK': (r) => r && r.status === grpc.StatusOK && r.message.balance.totalIncome !== undefined });

  // 3. Occasional write RPC
  if (__ITER % 5 === 0) {
    t0 = Date.now();
    const tx = expenseClient.invoke('krrish.expensetracker.ExpenseService/CreateTransaction', {
      transaction: {
        amount: '19.99',
        categoryId: state.categoryId,
        type: 'EXPENSE',
        description: `grpc-tx-${__VU}-${__ITER}`,
        ownerEmail: state.email,
      },
    });
    recordGrpc(tx, t0);
    check(tx, { 'CreateTransaction OK': (r) => r && r.status === grpc.StatusOK && r.message.transaction.transactionId });
  }

  // 4. Periodic invalid-request check (distinguish INVALID_ARGUMENT / NOT_FOUND client errors from server errors)
  if (__ITER % 20 === 0) {
    t0 = Date.now();
    const missing = expenseClient.invoke('krrish.expensetracker.ExpenseService/GetTransaction', {
      transactionId: '00000000-0000-0000-0000-000000000000',
      ownerEmail: state.email,
    });
    recordGrpc(missing, t0, true);
    check(missing, { 'missing tx returns NOT_FOUND': (r) => r && r.status === grpc.StatusNotFound });
  }

  sleep(0.1);
}

export function handleSummary(data) {
  const durSec = Math.max(0.001, (data.state.testRunDurationMs || 1000) / 1000);
  const ok = data.metrics.grpc_success_count?.values.count || 0;
  const ce = data.metrics.grpc_client_errors?.values.count || 0;
  const se = data.metrics.grpc_server_errors?.values.count || 0;
  const lat = data.metrics.grpc_success_duration_ms?.values || {};
  const text = [
    '',
    `=== DIRECT gRPC LOAD SUMMARY (${durSec.toFixed(1)}s) ===`,
    `Profile target:             ${PROFILE_ADDR}`,
    `Expense target:             ${EXPENSE_ADDR}`,
    `Successful RPC throughput:  ${(ok / durSec).toFixed(2)} rpc/s (${ok} ok)`,
    `Unexpected client errors:   ${ce}`,
    `Server errors:              ${se}`,
    `RPC latency ms:             p50=${(lat.med || 0).toFixed(2)}  p90=${(lat['p(90)'] || 0).toFixed(2)}  p95=${(lat['p(95)'] || 0).toFixed(2)}  p99=${(lat['p(99)'] || 0).toFixed(2)}`,
    '',
  ].join('\n');
  return { stdout: text };
}
