# gRPC Contracts Reference

The [`grpc-contracts`](../grpc-contracts) module defines all Protocol Buffer (`proto3`) service interfaces and data transfer messages for the Expense Tracker platform.

---

## Module & Build Configuration

Configured in [`grpc-contracts/pom.xml`](../grpc-contracts/pom.xml):

- **Parent:** `com.krrish.expensetracker:expense-tracker-parent:1.0.0-SNAPSHOT`
- **Dependencies:**
  - `io.grpc:grpc-protobuf` (managed via `spring-grpc-dependencies:0.11.0` -> gRPC `1.74.0`)
  - `io.grpc:grpc-stub`
  - `com.google.protobuf:protobuf-java-util` (managed via `spring-grpc-dependencies:0.11.0` -> Protobuf `4.31.1`)
  - `com.google.j2objc:j2objc-annotations:3.1`
- **Code Generation (`org.xolstice.maven.plugins:protobuf-maven-plugin:0.6.1`):**
  - `os-maven-plugin:1.7.0` (root extension) detects `${os.detected.classifier}`.
  - `protocArtifact`: `com.google.protobuf:protoc:${protobuf.version}:exe:${os.detected.classifier}` (`4.31.1`)
  - `pluginId`: `grpc-java`
  - `pluginArtifact`: `io.grpc:protoc-gen-grpc-java:${grpc.version}:exe:${os.detected.classifier}` (`1.74.0`)
  - Goals executed: `compile` (Protobuf messages) and `compile-custom` (gRPC service stubs).
- **Compiler Target:** `maven.compiler.source` and `maven.compiler.target` are aligned to `${java.version}` (`21`).

### Proto File Layout

```text
grpc-contracts/src/main/proto/
├── profile.proto
├── expense.proto
└── crud/
    ├── balance.proto
    ├── category.proto
    ├── income.proto
    └── transaction.proto
```

---

## 1. Profile Service (`profile.proto`)

Source: [`grpc-contracts/src/main/proto/profile.proto`](../grpc-contracts/src/main/proto/profile.proto)

- **Proto Package:** `profile`
- **Java Options:**
  - `java_multiple_files = true`
  - `java_package = "com.krrish.expensetracker.profile"`
  - `java_outer_classname = "ProfileServiceProto"`
  - `objc_class_prefix = "PFS"`

### `service ProfileService`

| RPC | Request | Response | Call Type | Description |
| :--- | :--- | :--- | :--- | :--- |
| `Register` | `RegisterRequest` | `RegisterResponse` | Unary | Registers a new user profile and returns auth token + profile. |
| `Login` | `LoginRequest` | `LoginResponse` | Unary | Authenticates a user and returns auth token info. |
| `GetProfile` | `ProfileRequest` | `ProfileResponse` | Unary | Retrieves a user profile by email. |

### Messages

- **`TokenInfo`** (shared auth payload):
  - `string token = 1`
  - `google.protobuf.Timestamp issuedAt = 2`
  - `google.protobuf.Timestamp expiredAt = 3`
- **`Profile`** (mirrors planned `ProfileEntity`):
  - `string profileId = 1`
  - `string fullName = 2`
  - `string email = 3`
  - `string profileImageUrl = 4`
  - `google.protobuf.Timestamp createdAt = 5`
  - `google.protobuf.Timestamp deletedAt = 6`
  - `bool isActive = 7`
- **`RegisterRequest`**: `string fullName = 1`, `string email = 2`, `string password = 3`
- **`RegisterResponse`**: `TokenInfo token = 1`, `Profile profile = 2`
- **`LoginRequest`**: `string email = 1`, `string password = 2`
- **`LoginResponse`**: `TokenInfo tokenInfo = 1`
- **`ProfileRequest`**: `string email = 1`
- **`ProfileResponse`**: `Profile profile = 1`

---

## 2. Expense Service (`expense.proto` & `crud/*.proto`)

Source: [`grpc-contracts/src/main/proto/expense.proto`](../grpc-contracts/src/main/proto/expense.proto)

- **Proto Package:** `krrish.expensetracker`
- **Java Options (`expense.proto`):**
  - `java_multiple_files = true`
  - `java_package = "com.krrish.expensetracker.expense"`
  - `java_outer_classname = "ExpenseServiceProto"`
  - `objc_class_prefix = "EXS"`
- **Java Options (`crud/*.proto`):**
  - `java_multiple_files = true`
  - `java_package = "com.krrish.expensetracker.expense.crud"`
- **Imports:** `crud/transaction.proto`, `crud/category.proto`, `crud/income.proto`, `crud/balance.proto`

### `service ExpenseService` (14 Unary RPCs)

#### Category RPCs ([`crud/category.proto`](../grpc-contracts/src/main/proto/crud/category.proto))

| RPC | Request | Response |
| :--- | :--- | :--- |
| `CreateCategory` | `CreateCategoryRequest` | `CreateCategoryResponse` |
| `GetCategory` | `GetCategoryRequest` | `GetCategoryResponse` |
| `ListCategories` | `ListCategoriesRequest` | `ListCategoriesResponse` |
| `UpdateCategory` | `UpdateCategoryRequest` | `UpdateCategoryResponse` |
| `DeleteCategory` | `DeleteCategoryRequest` | `DeleteCategoryResponse` |

**Types & Messages:**
- `enum EntryType`: `ENTRY_TYPE_UNSPECIFIED = 0`, `INCOME = 1`, `EXPENSE = 2`
- `message Category`: `string categoryId = 1`, `string name = 2`, `EntryType type = 3`, `string ownerEmail = 4`
- `CreateCategoryRequest` / `CreateCategoryResponse`: `{ Category category = 1; }`
- `GetCategoryRequest`: `{ string categoryId = 1; string ownerEmail = 2; }`
- `GetCategoryResponse`: `{ Category category = 1; }`
- `ListCategoriesRequest`: `{ string ownerEmail = 1; }`
- `ListCategoriesResponse`: `{ repeated Category categories = 1; }`
- `UpdateCategoryRequest` / `UpdateCategoryResponse`: `{ Category category = 1; }`
- `DeleteCategoryRequest`: `{ string categoryId = 1; string ownerEmail = 2; }`
- `DeleteCategoryResponse`: `{ bool success = 1; }`

#### Transaction RPCs ([`crud/transaction.proto`](../grpc-contracts/src/main/proto/crud/transaction.proto))

| RPC | Request | Response |
| :--- | :--- | :--- |
| `CreateTransaction` | `CreateTransactionRequest` | `CreateTransactionResponse` |
| `GetTransaction` | `GetTransactionRequest` | `GetTransactionResponse` |
| `ListTransactions` | `ListTransactionsRequest` | `ListTransactionsResponse` |
| `UpdateTransaction` | `UpdateTransactionRequest` | `UpdateTransactionResponse` |
| `DeleteTransaction` | `DeleteTransactionRequest` | `DeleteTransactionResponse` |

**Messages:**
- `message Transaction`:
  - `string transactionId = 1`
  - `string amount = 2` (decimal string for exact high-precision values)
  - `string categoryId = 3`
  - `EntryType type = 4` (imported from `crud/category.proto`)
  - `string description = 5`
  - `google.protobuf.Timestamp occurredAt = 6`
  - `string ownerEmail = 7`
- `CreateTransactionRequest` / `CreateTransactionResponse`: `{ Transaction transaction = 1; }`
- `GetTransactionRequest`: `{ string transactionId = 1; string ownerEmail = 2; }`
- `GetTransactionResponse`: `{ Transaction transaction = 1; }`
- `ListTransactionsRequest`:
  - `string ownerEmail = 1`
  - `string categoryId = 2` (optional filter, matches `?categoryId=`)
  - `EntryType type = 3` (optional filter, matches `?type=`)
- `ListTransactionsResponse`: `{ repeated Transaction transactions = 1; }`
- `UpdateTransactionRequest` / `UpdateTransactionResponse`: `{ Transaction transaction = 1; }`
- `DeleteTransactionRequest`: `{ string transactionId = 1; string ownerEmail = 2; }`
- `DeleteTransactionResponse`: `{ bool success = 1; }`

#### Income RPCs ([`crud/income.proto`](../grpc-contracts/src/main/proto/crud/income.proto))

| RPC | Request | Response |
| :--- | :--- | :--- |
| `GetIncome` | `GetIncomeRequest` | `GetIncomeResponse` |
| `SetIncome` | `SetIncomeRequest` | `SetIncomeResponse` |
| `AddIncome` | `AddIncomeRequest` | `AddIncomeResponse` |

**Messages:**
- `message Income`: `string ownerEmail = 1`, `string amount = 2`, `google.protobuf.Timestamp updatedAt = 3`
- `GetIncomeRequest`: `{ string ownerEmail = 1; }`
- `GetIncomeResponse`: `{ Income income = 1; }`
- `SetIncomeRequest`: `{ string ownerEmail = 1; string amount = 2; }`
- `SetIncomeResponse`: `{ Income income = 1; }`
- `AddIncomeRequest`: `{ string ownerEmail = 1; string amount = 2; }`
- `AddIncomeResponse`: `{ Income income = 1; }`

#### Balance RPC ([`crud/balance.proto`](../grpc-contracts/src/main/proto/crud/balance.proto))

| RPC | Request | Response |
| :--- | :--- | :--- |
| `GetBalance` | `GetBalanceRequest` | `GetBalanceResponse` |

**Messages:**
- `message Balance`: `string totalIncome = 1`, `string totalExpense = 2`, `string netBalance = 3`
- `GetBalanceRequest`: `{ string ownerEmail = 1; }`
- `GetBalanceResponse`: `{ Balance balance = 1; }`
