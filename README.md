# Banking & Fraud Detection System

A console-based Java banking and real-time fraud monitoring application implementing polymorphic account management, a Strategy-pattern fraud rule engine, dual persistence (CSV File I/O and JDBC), custom exception handling, and an automated verification suite.

- **Application Codebase**: 54 Java files across 7 packages (`com`, `com.model`, `com.fraud`, `com.repository`, `com.service`, `com.exception`, `com.util`)
- **Automated Test Suite**: 5 Java test files in `test/` (16 automated tests)
- **Database Schema**: `sql/schema.sql`

---

## 1. Setup Instructions

### Prerequisites
- **Java Development Kit (JDK)**: JDK 17 or higher (verified on JDK 26.0.1).
- **Terminal**: macOS / Linux `bash`/`zsh` (or Windows Git Bash / WSL).
- **Optional (JDBC Mode only)**: A SQL database such as MySQL 8+ and the corresponding JDBC driver JAR placed in `./lib/` (for example, `mysql-connector-j-*.jar`).

### Storage Modes
1. **File Persistence Mode (Default — Zero External Dependencies)**:
   - Uses `./data/*.csv` (`users.csv`, `accounts.csv`, `transactions.csv`, `alerts.csv`).
   - Automatically bootstraps missing files and seeds the default administrator (`admin` / `admin123`).
2. **JDBC Persistence Mode (Optional SQL Backend)**:
   - Schema is defined in [`sql/schema.sql`](sql/schema.sql) and initialized automatically on startup via `DatabaseConnection.initializeSchema()`.
   - Configure connection settings using any of:
     - Optional properties file: copy [`config/db.properties.example`](config/db.properties.example) to `config/db.properties`
     - Environment variables: `BANK_DB_URL`, `BANK_DB_USER`, `BANK_DB_PASSWORD`, `BANK_DB_DRIVER`
     - JVM system properties: `-Dbank.db.url=...`, `-Dbank.db.user=...`, `-Dbank.db.password=...`, `-Dbank.db.driver=...`

---

## 2. Execution Guidance

### Quick Start (File Mode)
```bash
chmod +x run.sh test.sh
./run.sh
```

### CLI Flags & Options
```bash
# Run with default CSV persistence in ./data
./run.sh

# Run with a custom CSV data directory
./run.sh --data=/tmp/my-bank-data

# Run with diagnostic debug logging enabled
./run.sh --debug

# Run in JDBC SQL persistence mode (requires driver JAR in ./lib/ and reachable DB)
./run.sh --jdbc
# or: BANK_STORAGE=jdbc ./run.sh

# Run the automated test suite
./run.sh --test
# or directly:
./test.sh
```

### Manual Compilation & Execution
```bash
# Compile application
mkdir -p out
javac -d out $(find com -name "*.java")
java -cp out com.Main

# Compile and run tests
mkdir -p out/test
javac -d out/test $(find com test -name "*.java")
java -cp out/test TestSuite
```

### Default Credentials & Interactive Flows
- **Administrator Login** (Menu Option `3`): `admin` / `admin123`
- **Customer Registration & Login** (Menu Options `1` and `2`): Register any username (minimum 3 characters, no spaces/commas) and password (minimum 4 non-whitespace characters).

---

## 3. Architecture & Data Flow

### Layered Architecture
The system follows a clean four-layer architecture separating presentation, domain services/fraud analysis, persistence repositories, and domain models:

```mermaid
flowchart TD
    CLI["Presentation Layer: com.Main (CLI Menus & Input Validation)"]
    Facade["Facade: com.service.Bank"]
    Auth["AuthenticationService"]
    Banking["BankingServiceImpl"]
    FraudMon["FraudMonitoringServiceImpl"]
    Engine["com.fraud.FraudDetectionEngine (5 FraudRule Strategies)"]
    Repos["Repository Interfaces (User / Account / Transaction / FraudAlert)"]
    FileRepo["File*Repository (CSV in ./data/*.csv)"]
    JdbcRepo["Jdbc*Repository (SQL via DatabaseConnection)"]

    CLI --> Facade
    Facade --> Auth
    Facade --> Banking
    Facade --> FraudMon
    Banking --> Engine
    Auth --> Repos
    Banking --> Repos
    FraudMon --> Repos
    Repos --> FileRepo
    Repos --> JdbcRepo
```

### End-to-End Transaction & Fraud Evaluation Data Flow
Every state-changing customer operation flows through validation, account polymorphism, persistence, and real-time fraud evaluation:

```mermaid
sequenceDiagram
    participant U as Customer (Main CLI)
    participant B as Bank / BankingServiceImpl
    participant A as Account (Savings / Checking)
    participant R as Repositories (File / JDBC)
    participant F as FraudDetectionEngine

    U->>B: deposit / withdraw / transfer(amount)
    B->>B: ValidationUtil checks finite positive amount & ownership
    B->>A: deposit() or polymorphic withdraw()
    A-->>B: Enforces ACTIVE status, min balance ($500) or overdraft ($1000)
    B->>R: Query prior transaction history + persist updated Account & Transaction
    B->>F: analyze(transaction, account, priorHistory)
    F->>F: Evaluate all 5 FraudRule strategies, select highest RiskLevel
    alt Suspicious transaction flagged
        F-->>B: FraudAlert (PENDING)
        B->>R: Save FraudAlert
        opt RiskLevel == CRITICAL
            B->>A: Set status = FROZEN
            B->>R: Persist frozen Account
        end
    end
```

---

## 4. Major Modules

| Package | Files | Responsibilities |
| :--- | :---: | :--- |
| `com` | 1 | `Main.java`: Interactive Customer and Admin CLI portals, CLI flag parsing (`--jdbc`, `--data=`, `--debug`, `--test`), and validated input prompts. |
| `com.model` | 11 | Domain models and enums: `User` (abstract), `Customer`, `Admin`, `Account` (abstract), `SavingsAccount` ($500 min balance, 3.5% interest), `CheckingAccount` ($1,000 overdraft), `Transaction`, `FraudAlert`, `AccountStatus` (`ACTIVE`, `FROZEN`, `CLOSED`), `AlertStatus` (`PENDING`, `RESOLVED`, `DISMISSED`), `TransactionType` (`DEPOSIT`, `WITHDRAWAL`, `TRANSFER_OUT`, `TRANSFER_IN`, `INTEREST`). |
| `com.fraud` | 9 | Strategy pattern fraud engine: `FraudRule`, `FraudRuleResult`, `RiskLevel` (`LOW`, `MEDIUM`, `HIGH`, `CRITICAL`), `FraudDetectionEngine`, and 5 concrete rules (`LargeTransactionRule`, `SpikeTransactionRule`, `RapidTransactionRule`, `HighFrequencyRule`, `ConsecutiveWithdrawalRule`). |
| `com.service` | 8 | Business logic & facade: `Bank` facade, `AuthenticationService`, `BankingService` / `BankingServiceImpl` (accounts, transfers with rollback protection, interest crediting, account closure, stream-filtered history), `FraudMonitoringService` / `FraudMonitoringServiceImpl` (alert triage, freeze/unfreeze, `EnumMap` risk analytics), `FraudChecker` / `FraudDetector`. |
| `com.repository` | 15 | Persistence abstraction (`PersistenceMode`): 4 repository interfaces, `CsvStorageUtil`, 4 UTF-8 `File*Repository` CSV implementations, `DatabaseConnection`, and 4 `Jdbc*Repository` SQL implementations. |
| `com.exception` | 6 | Checked exception hierarchy: `BankException`, `InsufficientFundsException`, `AccountFrozenException`, `AuthenticationException`, `InvalidTransactionException`, `ResourceNotFoundException`. |
| `com.util` | 4 | Cross-cutting utilities: `ValidationUtil` (NaN/Infinity, credential, and blank-input guards), `DateTimeUtil`, `IdGenerator`, and `AppLogger`. |
| `test` | 5 | Standalone zero-dependency automated test suite (`TestSuite`, `TestAssertions`, `DomainAndValidationTest`, `FraudEngineTest`, `BankEndToEndTest`). |

---

## 5. Java Features & Engineering Practices Applied

- **Object-Oriented Design**: Abstract base classes (`User`, `Account`) with polymorphic `withdraw()`, `getAccountType()`, and `getRole()` implementations; interface segregation across repositories, services, and fraud rules.
- **Design Patterns**: Strategy (`FraudRule`), Composite Engine (`FraudDetectionEngine`), Repository (`*Repository`), and Facade (`Bank`).
- **Collections, Generics & Streams**: Synchronized in-memory `List`/`ArrayList` caches, `EnumMap<RiskLevel, Long>` for fraud analytics aggregation, and Java Streams with `Comparator` sorting for filtered transaction history and portfolio totals.
- **Persistence & Resource Management**: UTF-8 `BufferedReader` / `PrintWriter` and JDBC `Connection` / `PreparedStatement` / `ResultSet` managed with `try-with-resources`, plus per-line CSV fault isolation.
- **Date/Time API**: `java.time.LocalDateTime`, `LocalDate`, `Duration`, and `DateTimeFormatter` for velocity windows, daily limits, and audit formatting.

---

## 6. Test Evidence

Automated verification is implemented in [`test/TestSuite.java`](test/TestSuite.java) using isolated temporary directories so repository data in `./data/` is never mutated during test runs.

### Executed Command
```bash
./run.sh --test
```

### Verified Test Coverage (16 / 16 Passing)
- **Domain & Validation Tests (`DomainAndValidationTest` — 5 tests)**:
  - Rejects `NaN`, `Infinity`, zero, and negative amounts; rejects malformed usernames/passwords/names.
  - Verifies `SavingsAccount` $500 minimum balance enforcement and 3.5% interest calculation.
  - Verifies `CheckingAccount` $1,000 overdraft boundary.
  - Verifies both `AccountStatus.FROZEN` and `AccountStatus.CLOSED` block deposits and withdrawals.
- **Fraud Rule & Engine Tests (`FraudEngineTest` — 5 tests)**:
  - `LargeTransactionRule`: flags amounts >= `$50,000` as `HIGH`.
  - `SpikeTransactionRule`: flags >5x historical average as `MEDIUM` without self-skewing baseline.
  - `RapidTransactionRule`: flags 4th transaction within 60 seconds as `CRITICAL` even when history already includes the current transaction.
  - `HighFrequencyRule`: flags 11th transaction on the same day as `MEDIUM`.
  - `ConsecutiveWithdrawalRule`: flags 3rd consecutive heavy withdrawal as `HIGH` and resets streak on deposit.
- **End-to-End Integration & Persistence Tests (`BankEndToEndTest` — 6 tests)**:
  - Customer registration, login, duplicate username rejection, account creation, and transfers.
  - Failed transfer to frozen/closed destination accounts leaves source balance intact.
  - Velocity burst auto-freezes account, persists across simulated restart, Admin resolves alert & unfreezes, and subsequent alerts increment `alertId` monotonically (`#1` preserved, `#2` appended).
  - `DatabaseConnection` property override resolution and clear `IllegalStateException` when JDBC mode is requested without a driver JAR.
  - Annual savings interest batch crediting, stream-filtered transaction history, `EnumMap` risk summary, and zero-balance account closure.
  - Corrupted CSV line resilience: malformed lines emit a warning and are skipped without losing valid records.

### Observed Output Summary
```text
Test Summary: 16 passed, 0 failed, 16 total
```

---

## 7. Known Limitations

1. **Prototype Credential Storage**: Passwords are stored directly in `users.csv` / `users` table for academic demonstration rather than salted cryptographic hashes (e.g., BCrypt/PBKDF2).
2. **External JDBC Driver Requirement**: File CSV mode works out of the box with zero dependencies, whereas `--jdbc` mode requires supplying a SQL database (e.g., MySQL) and placing its JDBC driver JAR in `./lib/`.
3. **Single-Process CLI Interface**: The system runs as a single-user local terminal session (`Scanner` on `System.in`) without a web/REST API or multi-client concurrency server.
4. **Static Fraud Thresholds**: Fraud rule limits (`$50,000` large amount, `5x` spike multiplier, `3` rapid txns / `60s`, `10/day` frequency) are defined as code defaults rather than persisted admin-tunable rule configurations.
