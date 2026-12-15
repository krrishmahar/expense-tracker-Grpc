package com.krrish.expensetracker.expense_service.grpc;

import com.krrish.expensetracker.expense.ExpenseServiceGrpc;
import com.krrish.expensetracker.expense.crud.AddIncomeRequest;
import com.krrish.expensetracker.expense.crud.AddIncomeResponse;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.CreateCategoryRequest;
import com.krrish.expensetracker.expense.crud.CreateCategoryResponse;
import com.krrish.expensetracker.expense.crud.CreateTransactionRequest;
import com.krrish.expensetracker.expense.crud.CreateTransactionResponse;
import com.krrish.expensetracker.expense.crud.DeleteCategoryRequest;
import com.krrish.expensetracker.expense.crud.DeleteCategoryResponse;
import com.krrish.expensetracker.expense.crud.DeleteTransactionRequest;
import com.krrish.expensetracker.expense.crud.DeleteTransactionResponse;
import com.krrish.expensetracker.expense.crud.GetBalanceRequest;
import com.krrish.expensetracker.expense.crud.GetBalanceResponse;
import com.krrish.expensetracker.expense.crud.GetCategoryRequest;
import com.krrish.expensetracker.expense.crud.GetCategoryResponse;
import com.krrish.expensetracker.expense.crud.GetIncomeRequest;
import com.krrish.expensetracker.expense.crud.GetIncomeResponse;
import com.krrish.expensetracker.expense.crud.GetTransactionRequest;
import com.krrish.expensetracker.expense.crud.GetTransactionResponse;
import com.krrish.expensetracker.expense.crud.ListCategoriesRequest;
import com.krrish.expensetracker.expense.crud.ListCategoriesResponse;
import com.krrish.expensetracker.expense.crud.ListTransactionsRequest;
import com.krrish.expensetracker.expense.crud.ListTransactionsResponse;
import com.krrish.expensetracker.expense.crud.SetIncomeRequest;
import com.krrish.expensetracker.expense.crud.SetIncomeResponse;
import com.krrish.expensetracker.expense.crud.Transaction;
import com.krrish.expensetracker.expense.crud.UpdateCategoryRequest;
import com.krrish.expensetracker.expense.crud.UpdateCategoryResponse;
import com.krrish.expensetracker.expense.crud.UpdateTransactionRequest;
import com.krrish.expensetracker.expense.crud.UpdateTransactionResponse;
import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.entity.TransactionEntity;
import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.service.BalanceService;
import com.krrish.expensetracker.expense_service.service.CategoryService;
import com.krrish.expensetracker.expense_service.service.ExpenseMapper;
import com.krrish.expensetracker.expense_service.service.IncomeService;
import com.krrish.expensetracker.expense_service.service.TransactionService;
import com.krrish.expensetracker.expense_service.service.ValidationUtils;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import org.springframework.grpc.server.service.GrpcService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * gRPC server implementation of all 14 unary RPCs in {@link ExpenseServiceGrpc.ExpenseServiceImplBase}.
 */
@GrpcService
@RequiredArgsConstructor
public class ExpenseGrpcService extends ExpenseServiceGrpc.ExpenseServiceImplBase {

    private final CategoryService categoryService;
    private final TransactionService transactionService;
    private final IncomeService incomeService;
    private final BalanceService balanceService;
    private final ExpenseMapper mapper;

    @Override
    public void createCategory(CreateCategoryRequest request, StreamObserver<CreateCategoryResponse> responseObserver) {
        Category payload = request.getCategory();
        CategoryEntity created = categoryService.createCategory(
                payload.getName(),
                mapper.toDomainEntryType(payload.getType(), true),
                payload.getOwnerEmail()
        );
        responseObserver.onNext(CreateCategoryResponse.newBuilder()
                .setCategory(mapper.toProto(created))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void getCategory(GetCategoryRequest request, StreamObserver<GetCategoryResponse> responseObserver) {
        UUID categoryId = ValidationUtils.parseUuid(request.getCategoryId(), "categoryId");
        CategoryEntity category = categoryService.getCategory(categoryId, request.getOwnerEmail());
        responseObserver.onNext(GetCategoryResponse.newBuilder()
                .setCategory(mapper.toProto(category))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void listCategories(ListCategoriesRequest request, StreamObserver<ListCategoriesResponse> responseObserver) {
        List<CategoryEntity> categories = categoryService.listCategories(request.getOwnerEmail());
        ListCategoriesResponse.Builder response = ListCategoriesResponse.newBuilder();
        categories.stream().map(mapper::toProto).forEach(response::addCategories);
        responseObserver.onNext(response.build());
        responseObserver.onCompleted();
    }

    @Override
    public void updateCategory(UpdateCategoryRequest request, StreamObserver<UpdateCategoryResponse> responseObserver) {
        Category payload = request.getCategory();
        UUID categoryId = ValidationUtils.parseUuid(payload.getCategoryId(), "categoryId");
        CategoryEntity updated = categoryService.updateCategory(
                categoryId,
                payload.getName(),
                mapper.toDomainEntryType(payload.getType(), true),
                payload.getOwnerEmail()
        );
        responseObserver.onNext(UpdateCategoryResponse.newBuilder()
                .setCategory(mapper.toProto(updated))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void deleteCategory(DeleteCategoryRequest request, StreamObserver<DeleteCategoryResponse> responseObserver) {
        UUID categoryId = ValidationUtils.parseUuid(request.getCategoryId(), "categoryId");
        categoryService.deleteCategory(categoryId, request.getOwnerEmail());
        responseObserver.onNext(DeleteCategoryResponse.newBuilder()
                .setSuccess(true)
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void createTransaction(
            CreateTransactionRequest request,
            StreamObserver<CreateTransactionResponse> responseObserver
    ) {
        Transaction payload = request.getTransaction();
        BigDecimal amount = ValidationUtils.parseDecimalAmount(payload.getAmount(), "amount", false);
        UUID categoryId = ValidationUtils.parseUuid(payload.getCategoryId(), "categoryId");
        EntryType type = mapper.toDomainEntryType(payload.getType(), true);
        Instant occurredAt = payload.hasOccurredAt() ? mapper.toInstant(payload.getOccurredAt()) : null;

        TransactionEntity created = transactionService.createTransaction(
                amount,
                categoryId,
                type,
                payload.getDescription(),
                occurredAt,
                payload.getOwnerEmail()
        );
        responseObserver.onNext(CreateTransactionResponse.newBuilder()
                .setTransaction(mapper.toProto(created))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void getTransaction(GetTransactionRequest request, StreamObserver<GetTransactionResponse> responseObserver) {
        UUID transactionId = ValidationUtils.parseUuid(request.getTransactionId(), "transactionId");
        TransactionEntity transaction = transactionService.getTransaction(transactionId, request.getOwnerEmail());
        responseObserver.onNext(GetTransactionResponse.newBuilder()
                .setTransaction(mapper.toProto(transaction))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void listTransactions(
            ListTransactionsRequest request,
            StreamObserver<ListTransactionsResponse> responseObserver
    ) {
        UUID categoryId = request.getCategoryId().isBlank()
                ? null
                : ValidationUtils.parseUuid(request.getCategoryId(), "categoryId");
        EntryType typeFilter = mapper.toDomainEntryType(request.getType(), false);

        List<TransactionEntity> transactions = transactionService.listTransactions(
                request.getOwnerEmail(),
                categoryId,
                typeFilter
        );
        ListTransactionsResponse.Builder response = ListTransactionsResponse.newBuilder();
        transactions.stream().map(mapper::toProto).forEach(response::addTransactions);
        responseObserver.onNext(response.build());
        responseObserver.onCompleted();
    }

    @Override
    public void updateTransaction(
            UpdateTransactionRequest request,
            StreamObserver<UpdateTransactionResponse> responseObserver
    ) {
        Transaction payload = request.getTransaction();
        UUID transactionId = ValidationUtils.parseUuid(payload.getTransactionId(), "transactionId");
        BigDecimal amount = ValidationUtils.parseDecimalAmount(payload.getAmount(), "amount", false);
        UUID categoryId = ValidationUtils.parseUuid(payload.getCategoryId(), "categoryId");
        EntryType type = mapper.toDomainEntryType(payload.getType(), true);
        Instant occurredAt = payload.hasOccurredAt() ? mapper.toInstant(payload.getOccurredAt()) : null;

        TransactionEntity updated = transactionService.updateTransaction(
                transactionId,
                amount,
                categoryId,
                type,
                payload.getDescription(),
                occurredAt,
                payload.getOwnerEmail()
        );
        responseObserver.onNext(UpdateTransactionResponse.newBuilder()
                .setTransaction(mapper.toProto(updated))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void deleteTransaction(
            DeleteTransactionRequest request,
            StreamObserver<DeleteTransactionResponse> responseObserver
    ) {
        UUID transactionId = ValidationUtils.parseUuid(request.getTransactionId(), "transactionId");
        transactionService.deleteTransaction(transactionId, request.getOwnerEmail());
        responseObserver.onNext(DeleteTransactionResponse.newBuilder()
                .setSuccess(true)
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void getIncome(GetIncomeRequest request, StreamObserver<GetIncomeResponse> responseObserver) {
        var income = incomeService.getIncome(request.getOwnerEmail());
        responseObserver.onNext(GetIncomeResponse.newBuilder()
                .setIncome(mapper.toProto(income))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void setIncome(SetIncomeRequest request, StreamObserver<SetIncomeResponse> responseObserver) {
        BigDecimal amount = ValidationUtils.parseDecimalAmount(request.getAmount(), "amount", true);
        var income = incomeService.setIncome(request.getOwnerEmail(), amount);
        responseObserver.onNext(SetIncomeResponse.newBuilder()
                .setIncome(mapper.toProto(income))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void addIncome(AddIncomeRequest request, StreamObserver<AddIncomeResponse> responseObserver) {
        BigDecimal delta = ValidationUtils.parseDecimalAmount(request.getAmount(), "amount", false);
        var income = incomeService.addIncome(request.getOwnerEmail(), delta);
        responseObserver.onNext(AddIncomeResponse.newBuilder()
                .setIncome(mapper.toProto(income))
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void getBalance(GetBalanceRequest request, StreamObserver<GetBalanceResponse> responseObserver) {
        var balance = balanceService.getBalance(request.getOwnerEmail());
        responseObserver.onNext(GetBalanceResponse.newBuilder()
                .setBalance(mapper.toProto(balance))
                .build());
        responseObserver.onCompleted();
    }
}
