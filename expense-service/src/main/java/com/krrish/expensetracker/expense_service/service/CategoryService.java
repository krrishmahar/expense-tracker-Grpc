package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.exception.DuplicateResourceException;
import com.krrish.expensetracker.expense_service.exception.ResourceInUseException;
import com.krrish.expensetracker.expense_service.exception.ResourceNotFoundException;
import com.krrish.expensetracker.expense_service.repository.CategoryRepository;
import com.krrish.expensetracker.expense_service.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final TransactionRepository transactionRepository;

    //CREATE
    @Transactional
    public CategoryEntity createCategory(
            String name,
            EntryType type,
            String ownerEmail
    ) {
        validateCategory(name, type);
        String cleanEmail = requireOwnerEmail(ownerEmail);
        String normalizedName = name.trim();
        if (categoryRepository.existsByOwnerEmailIgnoreCaseAndNameIgnoreCaseAndEntryType(
                cleanEmail, normalizedName, type
        )) {
            throw new DuplicateResourceException(
                    "Category already exists"
            );
        }
        CategoryEntity category = CategoryEntity.builder()
                .name(normalizedName)
                .entryType(type)
                .ownerEmail(cleanEmail)
                .build();

        return categoryRepository.save(category);
    }

    // GET ONE
    @Transactional(readOnly = true)
    public CategoryEntity getCategory(
            UUID id,
            String ownerEmail) {
        if (id == null) {
            throw new IllegalArgumentException("categoryId is required");
        }
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        return categoryRepository
                .findByIdAndOwnerEmailIgnoreCase(id, cleanEmail)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Category not found"
                        )
                );
    }

    // GET ALL
    @Transactional(readOnly = true)
    public List<CategoryEntity> listCategories(String ownerEmail) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        return categoryRepository.findAllByOwnerEmailIgnoreCaseOrderByNameAsc(cleanEmail);
    }

    // UPDATE
    @Transactional
    public CategoryEntity updateCategory(
            UUID id,
            String name,
            EntryType type,
            String ownerEmail
    ) {
        validateCategory(name, type);
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        CategoryEntity existingCategory = getCategory(id, cleanEmail);
        String normalizedName = name.trim();

        //check for duplicates, excluding this category
        if (categoryRepository.existsByOwnerEmailIgnoreCaseAndNameIgnoreCaseAndEntryTypeAndIdNot(
                cleanEmail,
                normalizedName,
                type,
                id
        )) {
            throw new DuplicateResourceException(
                    "Another category with this name and type already exists"
            );
        }

        // Prevent changing the type of category already in use
        if (existingCategory.getEntryType() != type && transactionRepository.existsByCategory_Id(id)) {
            throw new ResourceInUseException(
                    "Cannot change category type while transactions reference it"
            );
        }

        existingCategory.setName(normalizedName);
        existingCategory.setEntryType(type);
        return categoryRepository.save(existingCategory);
    }

    // DELETE
    @Transactional
    public void deleteCategory(
            UUID id,
            String ownerEmail
    ) {
        CategoryEntity category = getCategory(id, ownerEmail);

        if (transactionRepository.existsByCategory_Id(id)) {
            throw new ResourceInUseException(
                    "Cannot delete a category that has transactions"
            );
        }
        categoryRepository.delete(category);
    }

    // COMMON VALIDATION
    private void validateCategory(
            String name,
            EntryType type) {

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException(
                    "Category name cannot be empty"
            );
        }

        if (name.trim().length() > 100) {
            throw new IllegalArgumentException(
                    "Category name cannot exceed 100 characters"
            );
        }

        if (type == null) {
            throw new IllegalArgumentException(
                    "Category type is required"
            );
        }
    }

    private static String requireOwnerEmail(String ownerEmail) {
        return ValidationUtils.normalizeOwnerEmail(ownerEmail);
    }
}
