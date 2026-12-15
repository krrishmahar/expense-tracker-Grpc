package com.krrish.expensetracker.expense_service.service;

import com.krrish.expensetracker.expense_service.entity.IncomeEntity;
import com.krrish.expensetracker.expense_service.repository.IncomeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Business logic for reading, replacing, and incrementing a user's base income.
 */
@Service
@RequiredArgsConstructor
public class IncomeService {

    private final IncomeRepository incomeRepository;

    @Transactional(readOnly = true)
    public IncomeSnapshot getIncome(String ownerEmail) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        return incomeRepository.findByOwnerEmailIgnoreCase(cleanEmail)
                .map(entity -> new IncomeSnapshot(entity.getOwnerEmail(), entity.getAmount(), entity.getUpdatedAt()))
                .orElseGet(() -> new IncomeSnapshot(cleanEmail, BigDecimal.ZERO, null));
    }

    @Transactional
    public IncomeSnapshot setIncome(String ownerEmail, BigDecimal amount) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        BigDecimal validAmount = ValidationUtils.validateDecimalAmount(amount, "amount", true);

        IncomeEntity entity = incomeRepository.findByOwnerEmailIgnoreCase(cleanEmail)
                .orElseGet(() -> {
                    IncomeEntity created = new IncomeEntity();
                    created.setOwnerEmail(cleanEmail);
                    return created;
                });
        entity.setAmount(validAmount);

        IncomeEntity saved = incomeRepository.save(entity);
        return new IncomeSnapshot(saved.getOwnerEmail(), saved.getAmount(), saved.getUpdatedAt());
    }

    @Transactional
    public IncomeSnapshot addIncome(String ownerEmail, BigDecimal delta) {
        String cleanEmail = ValidationUtils.normalizeOwnerEmail(ownerEmail);
        BigDecimal validDelta = ValidationUtils.validateDecimalAmount(delta, "amount", false);

        IncomeEntity entity = incomeRepository.findByOwnerEmailIgnoreCase(cleanEmail)
                .orElseGet(() -> {
                    IncomeEntity created = new IncomeEntity();
                    created.setOwnerEmail(cleanEmail);
                    created.setAmount(BigDecimal.ZERO);
                    return created;
                });

        BigDecimal updatedTotal = ValidationUtils.validateDecimalAmount(
                entity.getAmount().add(validDelta),
                "amount",
                false
        );
        entity.setAmount(updatedTotal);

        IncomeEntity saved = incomeRepository.save(entity);
        return new IncomeSnapshot(saved.getOwnerEmail(), saved.getAmount(), saved.getUpdatedAt());
    }

    public record IncomeSnapshot(String ownerEmail, BigDecimal amount, Instant updatedAt) {
    }
}
