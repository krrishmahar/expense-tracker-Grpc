package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.enums.EntryType;
import com.krrish.expensetracker.expense_service.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Aggregates base income plus income/expense transactions into a user's net balance.
 */
@Service
@RequiredArgsConstructor
public class BalanceService {

    private final IncomeService incomeService;
    private final TransactionRepository transactionRepository;

    /**
     * Computes balance as:
     * totalIncome = baseIncome (IncomeEntity) + sum of INCOME transactions,
     * totalExpense = sum of  String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
     *         BigDecimal baseIncome = incomeService.getIncome(cleanEmail).amount();
     *         BigDecimal incomeTransactions = transactionEXPENSE transactions,
     * netBalance = totalIncome - totalExpense.
     */
    @Transactional(readOnly = true)
    public BalanceSnapshot getBalance(String ownerEmail) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        BigDecimal baseIncome = incomeService.getIncome(cleanEmail).amount();
        BigDecimal incomeTransactions = transactionRepository.sumAmountByOwnerAndType(cleanEmail, EntryType.INCOME);
        BigDecimal totalExpense = transactionRepository.sumAmountByOwnerAndType(cleanEmail, EntryType.EXPENSE);

        BigDecimal totalIncome = baseIncome.add(incomeTransactions);
        BigDecimal netBalance = totalIncome.subtract(totalExpense);
        return new BalanceSnapshot(totalIncome, totalExpense, netBalance);
    }

    public record BalanceSnapshot(BigDecimal totalIncome, BigDecimal totalExpense, BigDecimal netBalance) {
    }
}
