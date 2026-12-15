package com.krrish.expensetracker.expense_service.controller;

import com.krrish.expensetracker.expense_service.dto.CategoryResponse;
import com.krrish.expensetracker.expense_service.dto.CreateCategoryRequest;
import com.krrish.expensetracker.expense_service.dto.UpdateCategoryRequest;
import com.krrish.expensetracker.expense_service.service.CategoryService;
import com.krrish.expensetracker.expense_service.service.ExpenseMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for managing user-scoped income and expense categories.
 */
@RestController
@RequestMapping("/api/v1/categories")
@RequiredArgsConstructor
@Tag(name = "Categories", description = "CRUD operations for income and expense categories")
public class CategoryController {

    private final CategoryService categoryService;
    private final ExpenseMapper mapper;

    @PostMapping
    @Operation(summary = "Create a category")
    public ResponseEntity<CategoryResponse> create(
            @Valid @RequestBody CreateCategoryRequest request,
            Authentication authentication
    ) {
        var created = categoryService.createCategory(request.name(), request.type(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toHttp(created));
    }

    @GetMapping
    @Operation(summary = "List all categories for the authenticated user")
    public ResponseEntity<List<CategoryResponse>> list(Authentication authentication) {
        var categories = categoryService.listCategories(authentication.getName()).stream()
                .map(mapper::toHttp)
                .toList();
        return ResponseEntity.ok(categories);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a category by ID")
    public ResponseEntity<CategoryResponse> get(@PathVariable UUID id, Authentication authentication) {
        var category = categoryService.getCategory(id, authentication.getName());
        return ResponseEntity.ok(mapper.toHttp(category));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a category")
    public ResponseEntity<CategoryResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateCategoryRequest request,
            Authentication authentication
    ) {
        var updated = categoryService.updateCategory(id, request.name(), request.type(), authentication.getName());
        return ResponseEntity.ok(mapper.toHttp(updated));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an unused category")
    public ResponseEntity<Void> delete(@PathVariable UUID id, Authentication authentication) {
        categoryService.deleteCategory(id, authentication.getName());
        return ResponseEntity.noContent().build();
    }
}
