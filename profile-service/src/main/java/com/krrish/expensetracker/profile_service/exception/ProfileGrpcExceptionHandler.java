package com.krrish.expensetracker.profile_service.exception;

import io.grpc.Status;
import io.grpc.StatusException;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;
import org.springframework.stereotype.Component;

/**
 * Translates profile-service domain exceptions into standard gRPC status codes.
 */
@Component
public class ProfileGrpcExceptionHandler implements GrpcExceptionHandler {

    @Override
    public StatusException handleException(Throwable exception) {
        if (exception instanceof IllegalArgumentException) {
            return Status.INVALID_ARGUMENT.withDescription(exception.getMessage()).asException();
        }
        if (exception instanceof ProfileAlreadyExistsException) {
            return Status.ALREADY_EXISTS.withDescription(exception.getMessage()).asException();
        }
        if (exception instanceof InvalidCredentialsException) {
            return Status.UNAUTHENTICATED.withDescription(exception.getMessage()).asException();
        }
        if (exception instanceof ProfileNotFoundException) {
            return Status.NOT_FOUND.withDescription(exception.getMessage()).asException();
        }
        return null;
    }
}
