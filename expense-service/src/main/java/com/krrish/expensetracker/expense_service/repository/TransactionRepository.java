package com.krrish.expensetracker.expense_service.repository;

import com.krrish.expensetracker.expense_service.entity.TransactionEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<TransactionEntity, UUID> {

    @Query("""
        SELECT t
        FROM TransactionEntity t
        JOIN FETCH t.category
        WHERE t.id = :id
          AND LOWER(t.ownerEmail) = LOWER(:ownerEmail)
    """)
    Optional<TransactionEntity> findByIdAndOwnerEmailIgnoreCase(
            @Param("id") UUID id,
            @Param("ownerEmail") String ownerEmail
    );

    // Get all transactions belonging to a user.
    @Query("""
        SELECT t
        FROM TransactionEntity t
        JOIN FETCH t.category
        WHERE LOWER(t.ownerEmail) = LOWER(:ownerEmail)
        ORDER BY t.occurredAt DESC
    """)
    List<TransactionEntity> findAllByOwnerEmailIgnoreCaseOrderByOccurredAtDesc(
            @Param("ownerEmail") String ownerEmail
    );

    @Query("""
        SELECT t
        FROM TransactionEntity t
        JOIN FETCH t.category
        WHERE LOWER(t.ownerEmail) = LOWER(:ownerEmail)
          AND (:categoryId IS NULL OR t.category.id = :categoryId)
          AND (:type IS NULL OR t.entryType = :type)
        ORDER BY t.occurredAt DESC
    """)
    List<TransactionEntity> findFiltered(
            @Param("ownerEmail") String ownerEmail,
            @Param("categoryId") UUID categoryId,
            @Param("type") EntryType type);

    // Calculate total income    BigDecimal sumAmountByOwnerAndType( or expense for a user.
    @Query("""
        SELECT COALESCE(SUM(t.amount), 0)
        FROM TransactionEntity t
        WHERE LOWER(t.ownerEmail) = LOWER(:ownerEmail)
            AND t.entryType = :type
    """)
    BigDecimal sumAmountByOwnerAndType(
            @Param("ownerEmail") String ownerEmail,
            @Param("type") EntryType type);

    // Check whether a category is referenced by a user's transactions.
    boolean existsByCategory_IdAndOwnerEmailIgnoreCase(
            UUID categoryId,
            String ownerEmail
    );

    boolean existsByCategory_Id(UUID id);
}
