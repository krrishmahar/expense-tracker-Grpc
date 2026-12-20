package com.krrish.expensetracker.profile_service.grpc;

import io.grpc.ForwardingServerCall;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.grpc.server.GlobalServerInterceptor;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Records low-cardinality Micrometer latency and status metrics ({@code grpc.server.requests})
 * for every unary gRPC RPC exposed by profile-service.
 */
@Component
@GlobalServerInterceptor
@RequiredArgsConstructor
public class GrpcServerMetricsInterceptor implements ServerInterceptor {

    private static final String METRIC_NAME = "grpc.server.requests";

    private final MeterRegistry meterRegistry;

    @Override
    public <ReqT, RespT> ServerCall.Listener<ReqT> interceptCall(
            ServerCall<ReqT, RespT> call,
            Metadata headers,
            ServerCallHandler<ReqT, RespT> next
    ) {
        long startNanos = System.nanoTime();
        String service = call.getMethodDescriptor().getServiceName();
        String method = call.getMethodDescriptor().getBareMethodName();

        ServerCall<ReqT, RespT> monitoredCall = new ForwardingServerCall.SimpleForwardingServerCall<>(call) {
            @Override
            public void close(Status status, Metadata trailers) {
                Timer.builder(METRIC_NAME)
                        .description("gRPC server RPC duration and outcome")
                        .tag("service", service != null ? service : "unknown")
                        .tag("method", method != null ? method : "unknown")
                        .tag("code", status.getCode().name())
                        .register(meterRegistry)
                        .record(System.nanoTime() - startNanos, TimeUnit.NANOSECONDS);
                super.close(status, trailers);
            }
        };
        return next.startCall(monitoredCall, headers);
    }
}
