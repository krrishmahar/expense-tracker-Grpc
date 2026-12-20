package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

/**
 * Aggregates base income plus income/expense transactions into a user's net balance
 * using a single conditional SUM query over {@code transactions}.
 */
@Service
@RequiredArgsConstructor
public class BalanceService {

    private final IncomeService incomeService;
    private final TransactionRepository transactionRepository;

    /**
     * Computes balance as:
     * totalIncome = baseIncome (IncomeEntity) + sum of INCOME transactions,
     * totalExpense = sum of EXPENSE transactions,
     * netBalance = totalIncome - totalExpense.
     */
    @Transactional(readOnly = true)
    public BalanceSnapshot getBalance(String ownerEmail) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        BigDecimal baseIncome = incomeService.getIncome(cleanEmail).amount();
        List<Object[]> rows = transactionRepository.sumIncomeAndExpenseByOwner(cleanEmail);
        BigDecimal incomeTransactions = BigDecimal.ZERO;
        BigDecimal totalExpense = BigDecimal.ZERO;
        if (rows != null && !rows.isEmpty() && rows.get(0) != null) {
            Object[] totals = rows.get(0);
            if (totals[0] instanceof BigDecimal inc) {
                incomeTransactions = inc;
            }
            if (totals[1] instanceof BigDecimal exp) {
                totalExpense = exp;
            }
        }

        BigDecimal totalIncome = baseIncome.add(incomeTransactions);
        BigDecimal netBalance = totalIncome.subtract(totalExpense);
        return new BalanceSnapshot(totalIncome, totalExpense, netBalance);
    }

    public record BalanceSnapshot(BigDecimal totalIncome, BigDecimal totalExpense, BigDecimal netBalance) {
    }
}
