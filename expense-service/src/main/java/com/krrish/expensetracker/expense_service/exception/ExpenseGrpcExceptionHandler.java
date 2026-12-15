package com.krrish.expensetracker.expense_service.exception;

import io.grpc.Status;
import io.grpc.StatusException;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;
import org.springframework.stereotype.Component;

@Component
public class ExpenseGrpcExceptionHandler implements GrpcExceptionHandler {

    @Override
    public StatusException handleException(Throwable exception) {
        if (exception instanceof ResourceNotFoundException) {
            return Status.NOT_FOUND
                    .withDescription(exception.getMessage())
                    .asException();
        }
        if (exception instanceof DuplicateResourceException) {
            return Status.ALREADY_EXISTS
                    .withDescription(exception.getMessage())
                    .asException();
        }

        if (exception instanceof ForbiddenOperationException) {
            return Status.PERMISSION_DENIED
                    .withDescription(exception.getMessage())
                    .asException();
        }

        if (exception instanceof IllegalArgumentException) {
            return Status.INVALID_ARGUMENT
                    .withDescription(exception.getMessage())
                    .asException();
        }

        if (exception instanceof ResourceInUseException) {
            return Status.FAILED_PRECONDITION
                    .withDescription(exception.getMessage())
                    .asException();
        }
        return null;
    }
}
