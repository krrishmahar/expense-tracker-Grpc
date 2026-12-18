package com.krrish.expensetracker.api_gateway.controller;

import com.krrish.expensetracker.api_gateway.dto.CategoryRequestDto;
import com.krrish.expensetracker.api_gateway.dto.CategoryResponseDto;
import com.krrish.expensetracker.api_gateway.grpc.GrpcStubResolver;
import com.krrish.expensetracker.api_gateway.service.GatewayMapper;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.CreateCategoryRequest;
import com.krrish.expensetracker.expense.crud.DeleteCategoryRequest;
import com.krrish.expensetracker.expense.crud.GetCategoryRequest;
import com.krrish.expensetracker.expense.crud.ListCategoriesRequest;
import com.krrish.expensetracker.expense.crud.UpdateCategoryRequest;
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
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Reactive REST-to-gRPC facade for user-scoped category CRUD.
 */
@RestController
@RequestMapping("/api/v1/categories")
@RequiredArgsConstructor
@Tag(name = "Categories", description = "Gateway endpoints backed by ExpenseService gRPC")
public class CategoryGatewayController {

    private final GrpcStubResolver grpc;
    private final GatewayMapper mapper;

    @PostMapping
    @Operation(summary = "Create a category")
    public Mono<ResponseEntity<CategoryResponseDto>> create(
            @Valid @RequestBody CategoryRequestDto request,
            Authentication authentication
    ) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().createCategory(CreateCategoryRequest.newBuilder()
                    .setCategory(Category.newBuilder()
                            .setName(request.name())
                            .setType(mapper.toProtoEntryType(request.type()))
                            .setOwnerEmail(authentication.getName()))
                    .build());
            return ResponseEntity.status(HttpStatus.CREATED).body(mapper.toCategoryResponse(grpcResp.getCategory()));
        }, false);
    }

    @GetMapping
    @Operation(summary = "List categories for the authenticated user")
    public Mono<ResponseEntity<List<CategoryResponseDto>>> list(Authentication authentication) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().listCategories(ListCategoriesRequest.newBuilder()
                    .setOwnerEmail(authentication.getName())
                    .build());
            var list = grpcResp.getCategoriesList().stream()
                    .map(mapper::toCategoryResponse)
                    .toList();
            return ResponseEntity.ok(list);
        }, true);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a category by ID")
    public Mono<ResponseEntity<CategoryResponseDto>> get(@PathVariable String id, Authentication authentication) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().getCategory(GetCategoryRequest.newBuilder()
                    .setCategoryId(id)
                    .setOwnerEmail(authentication.getName())
                    .build());
            return ResponseEntity.ok(mapper.toCategoryResponse(grpcResp.getCategory()));
        }, true);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a category")
    public Mono<ResponseEntity<CategoryResponseDto>> update(
            @PathVariable String id,
            @Valid @RequestBody CategoryRequestDto request,
            Authentication authentication
    ) {
        return mapper.callExpenseGrpc(() -> {
            var grpcResp = grpc.expenseStub().updateCategory(UpdateCategoryRequest.newBuilder()
                    .setCategory(Category.newBuilder()
                            .setCategoryId(id)
                            .setName(request.name())
                            .setType(mapper.toProtoEntryType(request.type()))
                            .setOwnerEmail(authentication.getName()))
                    .build());
            return ResponseEntity.ok(mapper.toCategoryResponse(grpcResp.getCategory()));
        }, false);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an unused category")
    public Mono<ResponseEntity<Void>> delete(@PathVariable String id, Authentication authentication) {
        return mapper.callExpenseGrpc(() -> {
            grpc.expenseStub().deleteCategory(DeleteCategoryRequest.newBuilder()
                    .setCategoryId(id)
                    .setOwnerEmail(authentication.getName())
                    .build());
            return ResponseEntity.noContent().<Void>build();
        }, false);
    }
}
