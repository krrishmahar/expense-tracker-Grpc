package com.krrish.expensetracker.expense_service.grpc;

import com.krrish.expensetracker.expense.ExpenseServiceGrpc;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.CreateCategoryRequest;
import com.krrish.expensetracker.expense.crud.CreateTransactionRequest;
import com.krrish.expensetracker.expense.crud.DeleteCategoryRequest;
import com.krrish.expensetracker.expense.crud.EntryType;
import com.krrish.expensetracker.expense.crud.GetBalanceRequest;
import com.krrish.expensetracker.expense.crud.ListTransactionsRequest;
import com.krrish.expensetracker.expense.crud.SetIncomeRequest;
import com.krrish.expensetracker.expense.crud.Transaction;
import com.krrish.expensetracker.expense_service.entity.CategoryEntity;
import com.krrish.expensetracker.expense_service.entity.TransactionEntity;
import com.krrish.expensetracker.expense_service.exception.ExpenseGrpcExceptionHandler;
import com.krrish.expensetracker.expense_service.exception.ResourceInUseException;
import com.krrish.expensetracker.expense_service.service.BalanceService;
import com.krrish.expensetracker.expense_service.service.CategoryService;
import com.krrish.expensetracker.expense_service.service.ExpenseMapper;
import com.krrish.expensetracker.expense_service.service.IncomeService;
import com.krrish.expensetracker.expense_service.service.TransactionService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.grpc.server.exception.GrpcExceptionHandlerInterceptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExpenseGrpcServiceTest {

    @Mock
    private CategoryService categoryService;
    @Mock
    private TransactionService transactionService;
    @Mock
    private IncomeService incomeService;
    @Mock
    private BalanceService balanceService;

    private Server server;
    private ManagedChannel channel;
    private ExpenseServiceGrpc.ExpenseServiceBlockingStub stub;

    @BeforeEach
    void setUp() throws Exception {
        ExpenseGrpcService grpcService = new ExpenseGrpcService(
                categoryService,
                transactionService,
                incomeService,
                balanceService,
                new ExpenseMapper()
        );
        String serverName = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(serverName)
                .directExecutor()
                .addService(grpcService)
                .intercept(new GrpcExceptionHandlerInterceptor(new ExpenseGrpcExceptionHandler()))
                .build()
                .start();
        channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        stub = ExpenseServiceGrpc.newBlockingStub(channel);
    }

    @AfterEach
    void tearDown() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void categoryTransactionIncomeAndBalanceOverGrpc() {
        UUID catId = UUID.randomUUID();
        UUID txId = UUID.randomUUID();
        String email = "alice@example.com";

        CategoryEntity category = CategoryEntity.builder()
                .id(catId)
                .name("Utilities")
                .entryType(com.krrish.expensetracker.expense_service.enums.EntryType.EXPENSE)
                .ownerEmail(email)
                .build();
        when(categoryService.createCategory("Utilities", com.krrish.expensetracker.expense_service.enums.EntryType.EXPENSE, email))
                .thenReturn(category);

        var catResp = stub.createCategory(CreateCategoryRequest.newBuilder()
                .setCategory(Category.newBuilder().setName("Utilities").setType(EntryType.EXPENSE).setOwnerEmail(email))
                .build());
        assertThat(catResp.getCategory().getCategoryId()).isEqualTo(catId.toString());

        TransactionEntity txEntity = new TransactionEntity(
                txId,
                new BigDecimal("123456789012.3400"),
                category,
                com.krrish.expensetracker.expense_service.enums.EntryType.EXPENSE,
                "Power",
                Instant.now(),
                email
        );
        when(transactionService.createTransaction(
                eq(new BigDecimal("123456789012.3400")),
                eq(catId),
                eq(com.krrish.expensetracker.expense_service.enums.EntryType.EXPENSE),
                eq("Power"),
                isNull(),
                eq(email)
        )).thenReturn(txEntity);

        var txResp = stub.createTransaction(CreateTransactionRequest.newBuilder()
                .setTransaction(Transaction.newBuilder()
                        .setAmount("123456789012.3400")
                        .setCategoryId(catId.toString())
                        .setType(EntryType.EXPENSE)
                        .setDescription("Power")
                        .setOwnerEmail(email))
                .build());
        assertThat(txResp.getTransaction().getAmount()).isEqualTo("123456789012.34");

        when(transactionService.listTransactions(email, null, null)).thenReturn(List.of(txEntity));
        var listResp = stub.listTransactions(ListTransactionsRequest.newBuilder().setOwnerEmail(email).build());
        assertThat(listResp.getTransactionsCount()).isEqualTo(1);

        when(incomeService.setIncome(email, new BigDecimal("500000000000.00")))
                .thenReturn(new IncomeService.IncomeSnapshot(email, new BigDecimal("500000000000.00"), Instant.now()));
        var incomeResp = stub.setIncome(SetIncomeRequest.newBuilder().setOwnerEmail(email).setAmount("500000000000.00").build());
        assertThat(incomeResp.getIncome().getAmount()).isEqualTo("500000000000");

        when(balanceService.getBalance(email))
                .thenReturn(new BalanceService.BalanceSnapshot(
                        new BigDecimal("500000000000"),
                        new BigDecimal("123456789012.34"),
                        new BigDecimal("376543210987.66")
                ));
        var balanceResp = stub.getBalance(GetBalanceRequest.newBuilder().setOwnerEmail(email).build());
        assertThat(balanceResp.getBalance().getNetBalance()).isEqualTo("376543210987.66");
    }

    @Test
    void deleteInUseCategoryMapsToFailedPrecondition() {
        UUID catId = UUID.randomUUID();
        doThrow(new ResourceInUseException("In use")).when(categoryService).deleteCategory(any(), any());

        assertThatThrownBy(() -> stub.deleteCategory(
                DeleteCategoryRequest.newBuilder().setCategoryId(catId.toString()).setOwnerEmail("a@b.com").build()))
                .isInstanceOf(StatusRuntimeException.class)
                .extracting(ex -> ((StatusRuntimeException) ex).getStatus().getCode())
                .isEqualTo(Status.Code.FAILED_PRECONDITION);
    }
}
