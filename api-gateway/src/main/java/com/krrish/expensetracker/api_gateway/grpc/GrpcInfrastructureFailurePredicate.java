package com.krrish.expensetracker.api_gateway.grpc;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import java.io.IOException;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

/**
 * Classifies downstream failures so client 4xx gRPC errors never trip gateway circuit breakers.
 */
public class GrpcInfrastructureFailurePredicate implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable throwable) {
        if (throwable instanceof TimeoutException || throwable instanceof IOException) {
            return true;
        }
        if (throwable instanceof StatusRuntimeException sre) {
            Status.Code code = sre.getStatus().getCode();
            return code == Status.Code.UNAVAILABLE
                    || code == Status.Code.DEADLINE_EXCEEDED
                    || code == Status.Code.INTERNAL
                    || code == Status.Code.UNKNOWN
                    || code == Status.Code.RESOURCE_EXHAUSTED;
        }
        return false;
    }
}
