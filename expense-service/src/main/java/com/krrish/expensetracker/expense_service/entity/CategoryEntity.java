package com.krrish.expensetracker.expense_service.entity;

import com.krrish.expensetracker.expense_service.enums.EntryType;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(
        name = "categories",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_category_owner_name_type",
                        columnNames = {"owner_email", "name", "type"}
                )
        },
        indexes = {
                @Index(
                        name = "idx_category_owner_email",
                        columnList = "owner_email"
                )
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CategoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "category_id", nullable = false, updatable = false)
    private UUID id;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "type",nullable = false)
    private EntryType entryType;

    @Column(name = "owner_email",nullable = false)
    private String ownerEmail;
}
