package com.krrish.expensetracker.expense_service.repository;

import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.entity.TransactionEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
public class ExpenseRepositoryIT {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:18-alpine");

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private TransactionRepository transactionRepository;

    @Test
    public void savesTransactionsAndPreservesBigDecimalPrecision() {
        String owner = "janedoe@example.com";
        CategoryEntity category = categoryRepository.saveAndFlush(
                CategoryEntity.builder()
                        .name("Salary")
                        .entryType(EntryType.INCOME)
                        .ownerEmail(owner)
                        .build()
        );

        TransactionEntity income = transactionRepository.save(
                TransactionEntity.builder()
                        .ownerEmail(owner)
                        .category(category)
                        .amount(new BigDecimal("12345.67"))
                        .entryType(EntryType.INCOME)
                        .description("Monthly salary")
                        .occurredAt(Instant.now())
                        .build()
        );

        transactionRepository.save(
                TransactionEntity.builder()
                        .ownerEmail(owner)
                        .category(category)
                        .amount(new BigDecimal("100.25"))
                        .entryType(EntryType.EXPENSE)
                        .description("Adjustment")
                        .occurredAt(Instant.now())
                        .build()
        );

        transactionRepository.flush();

        // 1. Verify PostgreSQL preserves decimal precision.
        TransactionEntity retrieved =
                transactionRepository.findById(income.getId())
                        .orElseThrow();

        assertThat(retrieved.getAmount())
                .isEqualByComparingTo("12345.67");

        // 2. Verify filtering query.
        // Adapt arguments to your actual findFiltered signature.
        var filtered = transactionRepository.findFiltered(
                owner,
                category.getId(),
                EntryType.INCOME
        );

        assertThat(filtered)
                .isNotEmpty();

        // 3. Verify aggregation query.
        BigDecimal total =
                transactionRepository.sumAmountByOwnerAndType(
                        owner,
                        EntryType.INCOME
                );

        assertThat(total)
                .isEqualByComparingTo("12345.67");
    }
}
