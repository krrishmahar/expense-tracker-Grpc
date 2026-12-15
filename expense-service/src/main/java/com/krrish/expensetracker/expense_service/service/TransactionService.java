package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.entity.TransactionEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.exception.ResourceNotFoundException;
import com.krrish.expensetracker.expense_service.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Business logic for creating, filtering, updating, and deleting transactions.
 */
@Service
@RequiredArgsConstructor
public class TransactionService {

    private static final int MAX_DESCRIPTION_LENGTH = 500;

    private final TransactionRepository transactionRepository;
    private final CategoryService categoryService;

    @Transactional
    public TransactionEntity createTransaction(
            BigDecimal amount,
            UUID categoryId,
            EntryType type,
            String description,
            Instant occurredAt,
            String ownerEmail
    ) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        BigDecimal validAmount = ValidationUtils.validateDecimalAmount(amount, "amount", false);
        CategoryEntity category = resolveAndValidateCategory(categoryId, type, cleanEmail);
        String cleanDescription = normalizeDescription(description);

        TransactionEntity entity = new TransactionEntity();
        entity.setAmount(validAmount);
        entity.setCategory(category);
        entity.setEntryType(type);
        entity.setDescription(cleanDescription);
        entity.setOccurredAt(occurredAt != null ? occurredAt : Instant.now());
        entity.setOwnerEmail(cleanEmail);

        return transactionRepository.save(entity);
    }

    @Transactional(readOnly = true)
    public TransactionEntity getTransaction(UUID id, String ownerEmail) {
        if (id == null) {
            throw new IllegalArgumentException("transactionId is required");
        }
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        return transactionRepository.findByIdAndOwnerEmailIgnoreCase(id, cleanEmail)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found"));
    }

    @Transactional(readOnly = true)
    public List<TransactionEntity> listTransactions(
            String ownerEmail,
            UUID categoryId,
            EntryType type
    ) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        return transactionRepository.findFiltered(cleanEmail, categoryId, type);
    }

    @Transactional
    public TransactionEntity updateTransaction(
            UUID id,
            BigDecimal amount,
            UUID categoryId,
            EntryType type,
            String description,
            Instant occurredAt,
            String ownerEmail
    ) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        TransactionEntity existing = getTransaction(id, cleanEmail);
        BigDecimal validAmount = ValidationUtils.validateDecimalAmount(amount, "amount", false);
        CategoryEntity category = resolveAndValidateCategory(categoryId, type, cleanEmail);

        existing.setAmount(validAmount);
        existing.setCategory(category);
        existing.setEntryType(type);
        existing.setDescription(normalizeDescription(description));
        if (occurredAt != null) {
            existing.setOccurredAt(occurredAt);
        }

        return transactionRepository.save(existing);
    }

    @Transactional
    public void deleteTransaction(UUID id, String ownerEmail) {
        TransactionEntity existing = getTransaction(id, ownerEmail);
        transactionRepository.delete(existing);
    }

    private CategoryEntity resolveAndValidateCategory(UUID categoryId, EntryType type, String cleanEmail) {
        if (categoryId == null) {
            throw new IllegalArgumentException("categoryId is required");
        }
        if (type == null) {
            throw new IllegalArgumentException("Transaction type is required");
        }
        CategoryEntity category = categoryService.getCategory(categoryId, cleanEmail);
        if (category.getEntryType() != type) {
            throw new IllegalArgumentException(
                    "Transaction type (" + type + ") must match category type (" + category.getEntryType() + ")"
            );
        }
        return category;
    }

    private static String normalizeDescription(String description) {
        if (description == null || description.isBlank()) {
            return null;
        }
        String trimmed = description.trim();
        if (trimmed.length() > MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("description cannot exceed " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return trimmed;
    }
}
