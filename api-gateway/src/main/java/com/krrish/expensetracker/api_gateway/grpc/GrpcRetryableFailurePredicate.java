package com.krrish.expensetracker.api_gateway.grpc;

import io.grpc.Status;
import io.grpc.StatusRuntimeException;

import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

/**
 * Allows bounded retries only on transient transport/deadline failures for idempotent read RPCs.
 */
public class GrpcRetryableFailurePredicate implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable throwable) {
        if (throwable instanceof TimeoutException) {
            return true;
        }
        if (throwable instanceof StatusRuntimeException sre) {
            Status.Code code = sre.getStatus().getCode();
            return code == Status.Code.UNAVAILABLE || code == Status.Code.DEADLINE_EXCEEDED;
        }
        return false;
    }
}
