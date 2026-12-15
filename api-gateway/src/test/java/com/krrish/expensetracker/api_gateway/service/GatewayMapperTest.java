package com.krrish.expensetracker.api_gateway.service;

import com.krrish.expensetracker.api_gateway.dto.GatewayEntryType;
import com.krrish.expensetracker.api_gateway.dto.TransactionRequestDto;
import com.krrish.expensetracker.expense.crud.Balance;
import com.krrish.expensetracker.expense.crud.EntryType;
import com.krrish.expensetracker.expense.crud.Transaction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayMapperTest {

    private final GatewayMapper mapper = new GatewayMapper();

    @Test
    void mapsProtoEntryTypeAndMonetaryStringsLosslessly() {
        assertThat(mapper.toProtoEntryType(null)).isEqualTo(EntryType.ENTRY_TYPE_UNSPECIFIED);
        assertThat(mapper.toProtoEntryType(GatewayEntryType.EXPENSE)).isEqualTo(EntryType.EXPENSE);

        String catId = UUID.randomUUID().toString();
        TransactionRequestDto req = new TransactionRequestDto(
                new BigDecimal("999999999999.1234"),
                catId,
                GatewayEntryType.EXPENSE,
                "Cluster",
                null
        );
        Transaction protoTx = mapper.toProtoTransaction(null, req, "alice@example.com");
        assertThat(protoTx.getAmount()).isEqualTo("999999999999.1234");
        assertThat(protoTx.getOwnerEmail()).isEqualTo("alice@example.com");

        var httpTx = mapper.toTransactionResponse(protoTx.toBuilder().setTransactionId(UUID.randomUUID().toString()).build());
        assertThat(httpTx.amount()).isEqualByComparingTo("999999999999.1234");

        var balance = mapper.toBalanceResponse(Balance.newBuilder()
                .setTotalIncome("1000000000500.75")
                .setTotalExpense("999999999999.1234")
                .setNetBalance("501.6266")
                .build());
        assertThat(balance.netBalance()).isEqualByComparingTo("501.6266");
    }
}
