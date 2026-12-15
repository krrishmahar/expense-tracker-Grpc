package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BalanceServiceTest {

    @Mock
    private IncomeService incomeService;
    @Mock
    private TransactionRepository transactionRepository;

    @InjectMocks
    private BalanceService balanceService;

    @Test
    void getBalancePreservesHighPrecisionDecimalMath() {
        String email = "alice@example.com";
        when(incomeService.getIncome(email))
                .thenReturn(new IncomeService.IncomeSnapshot(email, new BigDecimal("1000000000000.5000"), Instant.now()));
        when(transactionRepository.sumAmountByOwnerAndType(email, EntryType.INCOME))
                .thenReturn(new BigDecimal("500.2500"));
        when(transactionRepository.sumAmountByOwnerAndType(email, EntryType.EXPENSE))
                .thenReturn(new BigDecimal("999999999999.1234"));

        var balance = balanceService.getBalance("  ALICE@example.com ");
        assertThat(balance.totalIncome()).isEqualByComparingTo("1000000000500.7500");
        assertThat(balance.totalExpense()).isEqualByComparingTo("999999999999.1234");
        assertThat(balance.netBalance()).isEqualByComparingTo("501.6266");
    }
}
