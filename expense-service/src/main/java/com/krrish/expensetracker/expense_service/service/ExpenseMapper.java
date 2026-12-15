package com.krrish.expensetracker.expense_service.service;

import com.google.protobuf.Timestamp;
import com.krrish.expensetracker.expense.crud.Balance;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.Income;
import com.krrish.expensetracker.expense.crud.Transaction;
import com.krrish.expensetracker.expense_service.dto.BalanceResponse;
import com.krrish.expensetracker.expense_service.dto.CategoryResponse;
import com.krrish.expensetracker.expense_service.dto.IncomeResponse;
import com.krrish.expensetracker.expense_service.dto.TransactionResponse;
import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.entity.TransactionEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.service.BalanceService.BalanceSnapshot;
import com.krrish.expensetracker.expense_service.service.IncomeService.IncomeSnapshot;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Converts between domain entities/snapshots, Protobuf messages, and HTTP DTOs.
 */
@Component
public class ExpenseMapper {

    public Category toProto(CategoryEntity entity) {
        return Category.newBuilder()
                .setCategoryId(entity.getId().toString())
                .setName(entity.getName())
                .setType(toProtoEntryType(entity.getEntryType()))
                .setOwnerEmail(entity.getOwnerEmail())
                .build();
    }

    public Transaction toProto(TransactionEntity entity) {
        return Transaction.newBuilder()
                .setTransactionId(entity.getId().toString())
                .setAmount(formatAmount(entity.getAmount()))
                .setCategoryId(entity.getCategory().getId().toString())
                .setType(toProtoEntryType(entity.getEntryType()))
                .setDescription(entity.getDescription() != null ? entity.getDescription() : "")
                .setOccurredAt(toTimestamp(entity.getOccurredAt()))
                .setOwnerEmail(entity.getOwnerEmail())
                .build();
    }

    public Income toProto(IncomeSnapshot snapshot) {
        Income.Builder builder = Income.newBuilder()
                .setOwnerEmail(snapshot.ownerEmail())
                .setAmount(formatAmount(snapshot.amount()));
        if (snapshot.updatedAt() != null) {
            builder.setUpdatedAt(toTimestamp(snapshot.updatedAt()));
        }
        return builder.build();
    }

    public Balance toProto(BalanceSnapshot snapshot) {
        return Balance.newBuilder()
                .setTotalIncome(formatAmount(snapshot.totalIncome()))
                .setTotalExpense(formatAmount(snapshot.totalExpense()))
                .setNetBalance(formatAmount(snapshot.netBalance()))
                .build();
    }

    public CategoryResponse toHttp(CategoryEntity entity) {
        return new CategoryResponse(entity.getId(), entity.getName(), entity.getEntryType());
    }

    public TransactionResponse toHttp(TransactionEntity entity) {
        return new TransactionResponse(
                entity.getId(),
                normalizeForDisplay(entity.getAmount()),
                entity.getCategory().getId(),
                entity.getCategory().getName(),
                entity.getEntryType(),
                entity.getDescription(),
                entity.getOccurredAt()
        );
    }

    public IncomeResponse toHttp(IncomeSnapshot snapshot) {
        return new IncomeResponse(
                snapshot.ownerEmail(),
                normalizeForDisplay(snapshot.amount()),
                snapshot.updatedAt()
        );
    }

    public BalanceResponse toHttp(BalanceSnapshot snapshot) {
        return new BalanceResponse(
                normalizeForDisplay(snapshot.totalIncome()),
                normalizeForDisplay(snapshot.totalExpense()),
                normalizeForDisplay(snapshot.netBalance())
        );
    }

    public EntryType toDomainEntryType(
            com.krrish.expensetracker.expense.crud.EntryType protoType,
            boolean required
    ) {
        if (protoType == null || protoType == com.krrish.expensetracker.expense.crud.EntryType.ENTRY_TYPE_UNSPECIFIED) {
            if (required) {
                throw new IllegalArgumentException("EntryType is required");
            }
            return null;
        }
        return switch (protoType) {
            case INCOME -> EntryType.INCOME;
            case EXPENSE -> EntryType.EXPENSE;
            case UNRECOGNIZED -> throw new IllegalArgumentException("Unsupported EntryType value");
            default -> null;
        };
    }

    public com.krrish.expensetracker.expense.crud.EntryType toProtoEntryType(EntryType domainType) {
        return switch (domainType) {
            case INCOME -> com.krrish.expensetracker.expense.crud.EntryType.INCOME;
            case EXPENSE -> com.krrish.expensetracker.expense.crud.EntryType.EXPENSE;
        };
    }

    public Instant toInstant(Timestamp timestamp) {
        if (timestamp == null || (timestamp.getSeconds() == 0 && timestamp.getNanos() == 0)) {
            return null;
        }
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }

    private static Timestamp toTimestamp(Instant instant) {
        return Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    private static String formatAmount(BigDecimal amount) {
        return normalizeForDisplay(amount).toPlainString();
    }

    private static BigDecimal normalizeForDisplay(BigDecimal amount) {
        BigDecimal stripped = amount.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
