package com.krrish.expensetracker.expense_service.repository;

import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CategoryRepository extends JpaRepository<CategoryEntity, UUID> {

    // Get all categories belonging to a user, sorted alphabetically.
    List<CategoryEntity> findAllByOwnerEmailIgnoreCaseOrderByNameAsc(
            String ownerEmail
    );

    // Find one category, but only if it belongs to the requesting user.
    Optional<CategoryEntity> findByIdAndOwnerEmailIgnoreCase(
            UUID id,
            String ownerEmail
    );

    // Check whether a category with the same name and type already exists.
    boolean existsByOwnerEmailIgnoreCaseAndNameIgnoreCaseAndEntryType(
            String ownerEmail,
            String name,
            EntryType entryType
    );

    // Used during updates: exclude the category currently being updated.
    boolean existsByOwnerEmailIgnoreCaseAndNameIgnoreCaseAndEntryTypeAndIdNot(
            String ownerEmail,
            String name,
            EntryType entryType,
            UUID id
    );
}
