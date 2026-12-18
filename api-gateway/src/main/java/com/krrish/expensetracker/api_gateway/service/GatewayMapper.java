package com.krrish.expensetracker.api_gateway.service;

import com.google.protobuf.Timestamp;
import com.krrish.expensetracker.api_gateway.dto.AuthResponseDto;
import com.krrish.expensetracker.api_gateway.dto.BalanceResponseDto;
import com.krrish.expensetracker.api_gateway.dto.CategoryResponseDto;
import com.krrish.expensetracker.api_gateway.dto.GatewayEntryType;
import com.krrish.expensetracker.api_gateway.dto.IncomeResponseDto;
import com.krrish.expensetracker.api_gateway.dto.ProfileResponseDto;
import com.krrish.expensetracker.api_gateway.dto.TokenResponseDto;
import com.krrish.expensetracker.api_gateway.dto.TransactionRequestDto;
import com.krrish.expensetracker.api_gateway.dto.TransactionResponseDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcResilienceExecutor;
import com.krrish.expensetracker.expense.crud.Balance;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.EntryType;
import com.krrish.expensetracker.expense.crud.Income;
import com.krrish.expensetracker.expense.crud.Transaction;
import com.krrish.expensetracker.profile.Profile;
import com.krrish.expensetracker.profile.RegisterResponse;
import com.krrish.expensetracker.profile.TokenInfo;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.Callable;

/**
 * Shared Protobuf-to-HTTP DTO mapper and boundedElastic wrapper for blocking gRPC calls.
 */
@Component
public class GatewayMapper {

    private final GrpcResilienceExecutor resilience;

    public GatewayMapper() {
        this(null);
    }

    @Autowired
    public GatewayMapper(GrpcResilienceExecutor resilience) {
        this.resilience = resilience;
    }

    public <T> Mono<T> callGrpc(Callable<T> callable) {
        return Mono.fromCallable(callable).subscribeOn(Schedulers.boundedElastic());
    }

    public <T> Mono<T> callProfileGrpc(Callable<T> callable, boolean idempotent) {
        if (resilience == null) {
            return callGrpc(callable);
        }
        return resilience.executeProfile(callable, idempotent);
    }

    public <T> Mono<T> callExpenseGrpc(Callable<T> callable, boolean idempotent) {
        if (resilience == null) {
            return callGrpc(callable);
        }
        return resilience.executeExpense(callable, idempotent);
    }

    public AuthResponseDto toAuthResponse(RegisterResponse response) {
        return new AuthResponseDto(toTokenResponse(response.getToken()), toProfileResponse(response.getProfile()));
    }

    public TokenResponseDto toTokenResponse(TokenInfo tokenInfo) {
        return new TokenResponseDto(
                tokenInfo.getToken(),
                tokenInfo.hasIssuedAt() ? toInstant(tokenInfo.getIssuedAt()) : null,
                tokenInfo.hasExpiredAt() ? toInstant(tokenInfo.getExpiredAt()) : null
        );
    }

    public ProfileResponseDto toProfileResponse(Profile profile) {
        String imageUrl = profile.getProfileImageUrl().isBlank() ? null : profile.getProfileImageUrl();
        return new ProfileResponseDto(
                profile.getProfileId(),
                profile.getFullName(),
                profile.getEmail(),
                imageUrl,
                profile.hasCreatedAt() ? toInstant(profile.getCreatedAt()) : null,
                profile.hasDeletedAt() ? toInstant(profile.getDeletedAt()) : null,
                profile.getIsActive()
        );
    }

    public CategoryResponseDto toCategoryResponse(Category category) {
        return new CategoryResponseDto(
                category.getCategoryId(),
                category.getName(),
                toGatewayEntryType(category.getType())
        );
    }

    public Transaction toProtoTransaction(String transactionId, TransactionRequestDto request, String ownerEmail) {
        Transaction.Builder builder = Transaction.newBuilder()
                .setAmount(request.amount().toPlainString())
                .setCategoryId(request.categoryId().trim())
                .setType(toProtoEntryType(request.type()))
                .setDescription(request.description() != null ? request.description() : "")
                .setOwnerEmail(ownerEmail);
        if (transactionId != null && !transactionId.isBlank()) {
            builder.setTransactionId(transactionId);
        }
        if (request.occurredAt() != null) {
            builder.setOccurredAt(toTimestamp(request.occurredAt()));
        }
        return builder.build();
    }

    public TransactionResponseDto toTransactionResponse(Transaction transaction) {
        String description = transaction.getDescription().isBlank() ? null : transaction.getDescription();
        return new TransactionResponseDto(
                transaction.getTransactionId(),
                new BigDecimal(transaction.getAmount()),
                transaction.getCategoryId(),
                toGatewayEntryType(transaction.getType()),
                description,
                transaction.hasOccurredAt() ? toInstant(transaction.getOccurredAt()) : null
        );
    }

    public IncomeResponseDto toIncomeResponse(Income income) {
        return new IncomeResponseDto(
                income.getOwnerEmail(),
                new BigDecimal(income.getAmount()),
                income.hasUpdatedAt() ? toInstant(income.getUpdatedAt()) : null
        );
    }

    public BalanceResponseDto toBalanceResponse(Balance balance) {
        return new BalanceResponseDto(
                new BigDecimal(balance.getTotalIncome()),
                new BigDecimal(balance.getTotalExpense()),
                new BigDecimal(balance.getNetBalance())
        );
    }

    public EntryType toProtoEntryType(GatewayEntryType type) {
        if (type == null) {
            return EntryType.ENTRY_TYPE_UNSPECIFIED;
        }
        return switch (type) {
            case INCOME -> EntryType.INCOME;
            case EXPENSE -> EntryType.EXPENSE;
        };
    }

    private static GatewayEntryType toGatewayEntryType(EntryType type) {
        return switch (type) {
            case INCOME -> GatewayEntryType.INCOME;
            case EXPENSE -> GatewayEntryType.EXPENSE;
            default -> throw new IllegalStateException("Unexpected EntryType from gRPC service: " + type);
        };
    }

    private static Instant toInstant(Timestamp ts) {
        return Instant.ofEpochSecond(ts.getSeconds(), ts.getNanos());
    }

    private static Timestamp toTimestamp(Instant instant) {
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }
}
