package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.entity.TransactionEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.exception.ResourceNotFoundException;
import com.krrish.expensetracker.expense_service.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionServiceTest {

    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private CategoryService categoryService;

    @InjectMocks
    private TransactionService transactionService;

    @Test
    void createTransactionRejectsMismatchedCategoryType() {
        UUID categoryId = UUID.randomUUID();
        CategoryEntity category = CategoryEntity.builder()
                .id(categoryId)
                .name("Salary")
                .entryType(EntryType.INCOME)
                .ownerEmail("alice@example.com")
                .build();
        when(categoryService.getCategory(categoryId, "alice@example.com")).thenReturn(category);

        assertThatThrownBy(() -> transactionService.createTransaction(
                new BigDecimal("25.00"),
                categoryId,
                EntryType.EXPENSE,
                "Mismatch",
                null,
                "alice@example.com"
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createTransactionDefaultsOccurredAtAndSaves() {
        UUID categoryId = UUID.randomUUID();
        CategoryEntity category = CategoryEntity.builder()
                .id(categoryId)
                .name("Food")
                .entryType(EntryType.EXPENSE)
                .ownerEmail("alice@example.com")
                .build();
        when(categoryService.getCategory(categoryId, "alice@example.com")).thenReturn(category);
        when(transactionRepository.save(any(TransactionEntity.class))).thenAnswer(inv -> {
            TransactionEntity tx = inv.getArgument(0);
            tx.setId(UUID.randomUUID());
            return tx;
        });

        TransactionEntity saved = transactionService.createTransaction(
                new BigDecimal("42.50"),
                categoryId,
                EntryType.EXPENSE,
                "  Lunch  ",
                null,
                "ALICE@example.com"
        );
        assertThat(saved.getOwnerEmail()).isEqualTo("alice@example.com");
        assertThat(saved.getDescription()).isEqualTo("Lunch");
        assertThat(saved.getOccurredAt()).isNotNull();
    }

    @Test
    void getTransactionThrowsWhenNotOwnedOrMissing() {
        UUID txId = UUID.randomUUID();
        when(transactionRepository.findByIdAndOwnerEmailIgnoreCase(txId, "alice@example.com"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> transactionService.getTransaction(txId, "alice@example.com"))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
