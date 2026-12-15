package com.krrish.expensetracker.expense_service.repository;

import com.krrish.expensetracker.expense_service.entity.IncomeEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IncomeRepository extends JpaRepository<IncomeEntity, UUID> {
    Optional<IncomeEntity> findByOwnerEmailIgnoreCase(String ownerEmail);
}
