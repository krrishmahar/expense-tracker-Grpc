package com.krrish.expensetracker.contracts;

import com.google.protobuf.Descriptors;
import com.google.protobuf.Timestamp;
import com.google.protobuf.util.JsonFormat;
import com.krrish.expensetracker.expense.ExpenseServiceGrpc;
import com.krrish.expensetracker.expense.crud.Balance;
import com.krrish.expensetracker.expense.crud.Category;
import com.krrish.expensetracker.expense.crud.EntryType;
import com.krrish.expensetracker.expense.crud.Income;
import com.krrish.expensetracker.expense.crud.Transaction;
import com.krrish.expensetracker.profile.Profile;
import com.krrish.expensetracker.profile.ProfileServiceGrpc;
import com.krrish.expensetracker.profile.TokenInfo;
import io.grpc.MethodDescriptor;
import io.grpc.ServiceDescriptor;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Contract tests guarding gRPC service names, unary RPC inventory, Protobuf field numbers/types,
 * and WIRE_JSON serialization compatibility across grpc-contracts.
 */
class GrpcContractsTest {

    @Test
    void profileServiceDescriptorMatchesContract() {
        ServiceDescriptor service = ProfileServiceGrpc.getServiceDescriptor();
        assertThat(service.getName()).isEqualTo("profile.ProfileService");

        Map<String, MethodDescriptor<?, ?>> methods = service.getMethods().stream()
                .collect(Collectors.toMap(MethodDescriptor::getBareMethodName, m -> m));

        assertThat(methods.keySet()).containsExactlyInAnyOrder("Register", "Login", "GetProfile");
        methods.values().forEach(m ->
                assertThat(m.getType()).isEqualTo(MethodDescriptor.MethodType.UNARY));
    }

    @Test
    void expenseServiceDescriptorMatchesContract() {
        ServiceDescriptor service = ExpenseServiceGrpc.getServiceDescriptor();
        assertThat(service.getName()).isEqualTo("krrish.expensetracker.ExpenseService");

        Map<String, MethodDescriptor<?, ?>> methods = service.getMethods().stream()
                .collect(Collectors.toMap(MethodDescriptor::getBareMethodName, m -> m));

        assertThat(methods.keySet()).containsExactlyInAnyOrder(
                "CreateCategory", "GetCategory", "ListCategories", "UpdateCategory", "DeleteCategory",
                "CreateTransaction", "GetTransaction", "ListTransactions", "UpdateTransaction", "DeleteTransaction",
                "GetIncome", "SetIncome", "AddIncome",
                "GetBalance"
        );
        methods.values().forEach(m ->
                assertThat(m.getType()).isEqualTo(MethodDescriptor.MethodType.UNARY));
    }

    @Test
    void protoFieldNumbersAndEnumValuesRemainStable() {
        assertFieldNumbers(Profile.getDescriptor(), Map.of(
                "profileId", 1,
                "fullName", 2,
                "email", 3,
                "profileImageUrl", 4,
                "createdAt", 5,
                "deletedAt", 6,
                "isActive", 7
        ));
        assertFieldNumbers(TokenInfo.getDescriptor(), Map.of(
                "token", 1,
                "issuedAt", 2,
                "expiredAt", 3
        ));
        assertFieldNumbers(Category.getDescriptor(), Map.of(
                "categoryId", 1,
                "name", 2,
                "type", 3,
                "ownerEmail", 4
        ));
        assertFieldNumbers(Transaction.getDescriptor(), Map.of(
                "transactionId", 1,
                "amount", 2,
                "categoryId", 3,
                "type", 4,
                "description", 5,
                "occurredAt", 6,
                "ownerEmail", 7
        ));
        assertFieldNumbers(Income.getDescriptor(), Map.of(
                "ownerEmail", 1,
                "amount", 2,
                "updatedAt", 3
        ));
        assertFieldNumbers(Balance.getDescriptor(), Map.of(
                "totalIncome", 1,
                "totalExpense", 2,
                "netBalance", 3
        ));

        assertThat(EntryType.ENTRY_TYPE_UNSPECIFIED.getNumber()).isEqualTo(0);
        assertThat(EntryType.INCOME.getNumber()).isEqualTo(1);
        assertThat(EntryType.EXPENSE.getNumber()).isEqualTo(2);
    }

    @Test
    void messagesRoundTripBinaryAndJsonFormat() throws Exception {
        Instant now = Instant.ofEpochSecond(1_760_000_000L);
        Timestamp ts = Timestamp.newBuilder().setSeconds(now.getEpochSecond()).build();

        Transaction original = Transaction.newBuilder()
                .setTransactionId("tx-123")
                .setAmount("250.50")
                .setCategoryId("cat-1")
                .setType(EntryType.EXPENSE)
                .setDescription("Groceries")
                .setOccurredAt(ts)
                .setOwnerEmail("alice@example.com")
                .build();

        Transaction fromBytes = Transaction.parseFrom(original.toByteArray());
        assertThat(fromBytes).isEqualTo(original);

        String json = JsonFormat.printer().print(original);
        Transaction.Builder fromJson = Transaction.newBuilder();
        JsonFormat.parser().merge(json, fromJson);
        assertThat(fromJson.build()).isEqualTo(original);

        Balance balance = Balance.newBuilder()
                .setTotalIncome("5000.00")
                .setTotalExpense("1250.50")
                .setNetBalance("3749.50")
                .build();
        assertThat(Balance.parseFrom(balance.toByteArray())).isEqualTo(balance);
    }

    @Test
    void protoSchemasAreBundledOnClasspath() {
        List<String> expectedProtos = List.of(
                "profile.proto",
                "expense.proto",
                "crud/category.proto",
                "crud/transaction.proto",
                "crud/income.proto",
                "crud/balance.proto"
        );
        for (String path : expectedProtos) {
            assertThat(getClass().getClassLoader().getResource(path))
                    .as("Proto schema missing on classpath: %s", path)
                    .isNotNull();
        }
    }

    private static void assertFieldNumbers(Descriptors.Descriptor descriptor, Map<String, Integer> expected) {
        Map<String, Integer> actual = descriptor.getFields().stream()
                .collect(Collectors.toMap(Descriptors.FieldDescriptor::getName, Descriptors.FieldDescriptor::getNumber));
        assertThat(actual).as("Field contract for %s", descriptor.getFullName()).isEqualTo(expected);
    }
}
