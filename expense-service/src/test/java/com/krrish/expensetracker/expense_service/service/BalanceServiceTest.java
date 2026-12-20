package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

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
    void getBalancePreservesHighPrecisionDecimalMathWithSinglePassAggregation() {
        String email = "alice@example.com";
        when(incomeService.getIncome(email))
                .thenReturn(new IncomeService.IncomeSnapshot(email, new BigDecimal("1000000000000.5000"), Instant.now()));
        when(transactionRepository.sumIncomeAndExpenseByOwner(email))
                .thenReturn(List.<Object[]>of(new Object[]{
                        new BigDecimal("500.2500"),
                        new BigDecimal("999999999999.1234")
                }));

        var balance = balanceService.getBalance("  ALICE@example.com ");
        assertThat(balance.totalIncome()).isEqualByComparingTo("1000000000500.7500");
        assertThat(balance.totalExpense()).isEqualByComparingTo("999999999999.1234");
        assertThat(balance.netBalance()).isEqualByComparingTo("501.6266");
    }
}
