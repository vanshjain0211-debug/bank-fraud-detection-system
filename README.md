# Banking & Fraud Detection System

A console-based Java banking and real-time fraud monitoring application implementing polymorphic account management, a lambda-based Strategy-pattern fraud rule engine, dual persistence (CSV File I/O and JDBC), custom exception handling, and an automated verification suite.

- **Application Codebase**: 48 Java files across 7 packages (`com`, `com.model`, `com.fraud`, `com.repository`, `com.service`, `com.exception`, `com.util`)
- **Automated Test Suite**: 5 Java test files in `test/` (23 automated tests: 22 File/domain/CLI tests + 1 conditional MySQL JDBC migration & persistence test)
- **Database Schema**: `sql/schema.sql`

---

## 1. Setup Instructions

### Prerequisites
- **Java Development Kit (JDK)**: JDK 17 or higher (verified on JDK 26.0.1).
- **Terminal**: macOS / Linux `bash`/`zsh` (or Windows PowerShell / Git Bash).
- **Optional (JDBC Mode only)**: MySQL 8+ and the JDBC driver JAR placed in `./lib/` (for example, `mysql-connector-j-8.4.0.jar`).

### Storage Modes
1. **File Persistence Mode (Default — Zero External Dependencies)**:
   - Uses `./data/*.csv` (`users.csv`, `accounts.csv`, `transactions.csv`, `alerts.csv`).
   - Automatically bootstraps missing files and seeds the default administrator (`admin` / `admin123`).
   - `users.csv` supports optional trailing customer profile columns (`declaredMonthlyIncome`, `expectedMonthlyTurnover`); older 5-column rows default both to `0.00`.
   - `alerts.csv` and `users.csv` percent-escape commas, newlines, and `%` via `CsvStorageUtil` so multi-rule alert reasons separated by `; ` round-trip cleanly.
2. **JDBC Persistence Mode (Optional SQL Backend)**:
   - Schema is defined in [`sql/schema.sql`](sql/schema.sql) and initialized automatically on startup via `DatabaseConnection.initializeSchema()`.
   - **Automatic Safe Migration**: On startup, `DatabaseConnection.initializeSchema()` inspects `information_schema.COLUMNS` and safely runs `ALTER TABLE` migrations on existing databases:
     - Adds `users.declared_monthly_income DOUBLE NOT NULL DEFAULT 0.0` and `users.expected_monthly_turnover DOUBLE NOT NULL DEFAULT 0.0` if missing (also guarding MySQL error `1060`).
     - Widens `fraud_alerts.reason` to `TEXT NOT NULL` (`MODIFY COLUMN`) if narrower than 1,000 characters, accommodating long combined multi-rule reasons.
   - Configure connection settings using any of:
     - Optional properties file: copy [`config/db.properties.example`](config/db.properties.example) to `config/db.properties` (git-ignored)
     - Environment variables: `BANK_DB_URL`, `BANK_DB_USER`, `BANK_DB_PASSWORD`, `BANK_DB_DRIVER`
     - JVM system properties: `-Dbank.db.url=...`, `-Dbank.db.user=...`, `-Dbank.db.password=...`, `-Dbank.db.driver=...`

---

## 2. Execution Guidance

### Quick Start (Bash / macOS / Linux / Git Bash)
```bash
chmod +x run.sh test.sh
./run.sh
```

### CLI Flags & Options (Bash)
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

#### Bash (macOS / Linux / Git Bash)
```bash
# Clean compile and run application
rm -rf out && mkdir -p out
javac -encoding UTF-8 -d out $(find com -name "*.java")
java -cp "out:lib/*" com.Main

# Clean compile and run tests
rm -rf out/test && mkdir -p out/test
javac -encoding UTF-8 -d out/test $(find com test -name "*.java")
java -cp "out/test:lib/*" TestSuite
```

#### Windows PowerShell
```powershell
# Clean compile and run application
if (Test-Path out) { Remove-Item -Recurse -Force out }
New-Item -ItemType Directory -Force -Path out | Out-Null
$appFiles = Get-ChildItem -Recurse -Path com -Filter *.java | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d out $appFiles
java -cp "out;lib/*" com.Main

# Clean compile and run tests
New-Item -ItemType Directory -Force -Path out\test | Out-Null
$testFiles = Get-ChildItem -Recurse -Path com, test -Filter *.java | ForEach-Object { $_.FullName }
javac -encoding UTF-8 -d out\test $testFiles
java -cp "out\test;lib/*" TestSuite
```

### Default Credentials & Interactive Flows
- **Administrator Login** (Menu Option `3`): `admin` / `admin123`
- **Customer Registration & Login** (Menu Options `1` and `2`): Register any username (minimum 3 characters, no spaces/commas), password (minimum 4 non-whitespace characters), and optional `Declared Monthly Income` and `Expected Monthly Turnover` (`0` or blank allowed; finite and non-negative).
- **Customer Dashboard Option `10` (Financial Profile)**: View or update `Declared Monthly Income` and `Expected Monthly Turnover`.
- **Admin Portal Alert Views**: Menu options `1. View All Alerts` and `2. View Pending Alerts` display **`CRITICAL` alerts only** (via stream filter lambda), while lower-level alerts (`MEDIUM`, `HIGH`) remain persisted and appear in `8. Fraud Risk Analytics`.

---

## 3. Fraud Detection Engine & The 6 Lambda Rules

`FraudRule` defines a nested `@FunctionalInterface Evaluator` and `FraudRule.of(name, evaluator)`. All 6 rules are constructed as lambdas inside [`com/fraud/FraudRules.java`](com/fraud/FraudRules.java) using Java Streams (`filter`, `count`, `mapToDouble`, `anyMatch`, `distinct`) and method references.

> **Note on Thresholds**: All thresholds below are named `public static final` constants in `FraudRules` and represent **configurable project defaults** for simulation, not RBI-mandated regulatory limits.
>
> **Evaluation Semantics**:
> - *Customer-initiated* transactions = `DEPOSIT`, `WITHDRAWAL`, `TRANSFER_OUT`.
> - History passed to rules excludes the current transaction; time windows are measured back from the current transaction's timestamp without assuming sorted history.
> - `INTEREST` transactions are ignored by every rule, and `TRANSFER_IN` legs are not evaluated on their own.
> - When multiple rules trigger on a transaction, `FraudDetectionEngine.analyze()` emits **one** `FraudAlert` with the **highest** `RiskLevel` (first rule wins on ties) and combines all reasons as `"[Rule Name] reason; [Rule Name] reason"`.
> - Only `CRITICAL` alerts auto-freeze the account (`AccountStatus.FROZEN`).

| # | Rule Name | Applies To | Default Thresholds & Logic | Risk Level |
| :--- | :--- | :--- | :--- | :--- |
| 1 | **Spike Transaction** | Non-`INTEREST` txns | Requires `>= 3` prior non-`INTEREST` txns and `amount >= 10,000`. Flags `amount > 5x` prior average (`MEDIUM`) or `> 10x` (`HIGH`). Capped at `HIGH`. | `MEDIUM` / `HIGH` |
| 2 | **Rapid Transaction Velocity** | Customer-initiated (`DEPOSIT`, `WITHDRAWAL`, `TRANSFER_OUT`) | Count in last `60` seconds (including current): `>= 4` (`HIGH`) or `>= 6` (`CRITICAL`). Else if same-calendar-day customer-initiated count `>= 15` (`MEDIUM`). | `MEDIUM` / `HIGH` / `CRITICAL` |
| 3 | **Money Mule / Rapid Fund Pass-Through** | `TRANSFER_OUT`, `WITHDRAWAL` | Inflow = `TRANSFER_IN` sum in prior `60` minutes (`>= 10,000` required). Outflow = prior (`TRANSFER_OUT` + `WITHDRAWAL`) in window + current amount. Outflow `>= 80%` of inflow triggers `HIGH`; if `TRANSFER_IN` credits came from `>= 3` distinct `relatedAccount` sources, triggers `CRITICAL`. | `HIGH` / `CRITICAL` |
| 4 | **Structuring / Smurfing** | `DEPOSIT` in `[45,000, 50,000)` | Counts `DEPOSIT`s in last `24` hours (including current) in `[45,000, 50,000)`. `>= 3` triggers `HIGH`. Exact `50,000` deposits are excluded. | `HIGH` |
| 5 | **Customer Profile vs Turnover Mismatch** | Customer-initiated (`DEPOSIT` for turnover; all 3 for income) | Uses `Function<String, Customer>` lookup. For `DEPOSIT`: 30-day credits (`DEPOSIT` + `TRANSFER_IN`, including current) `> 3x` `expectedMonthlyTurnover` (`MEDIUM`) or `> 5x` (`HIGH`). For any customer-initiated txn: `amount > 3x` `declaredMonthlyIncome` (`MEDIUM`). Each check skips silently when its profile field is `0` or missing. | `MEDIUM` / `HIGH` |
| 6 | **First-Time Payee High-Value Transfer** | `TRANSFER_OUT` with no prior `TRANSFER_OUT` to same `relatedAccount` (case-insensitive) | `amount >= 50,000` (`MEDIUM`); `amount >= 200,000` OR (`amount >= 25,000` AND `amount >= 80%` of `balanceBefore = balanceAfter + amount`) (`HIGH`). | `MEDIUM` / `HIGH` |

---

## 4. Architecture & Data Flow

### Layered Architecture
```mermaid
flowchart TD
    CLI["Presentation Layer: com.Main (Customer & Admin CLI, CRITICAL-only Alert Views)"]
    Facade["Facade: com.service.Bank"]
    Auth["AuthenticationService (Registration, Login, Financial Profile)"]
    Banking["BankingServiceImpl"]
    FraudMon["FraudMonitoringServiceImpl"]
    Engine["com.fraud.FraudDetectionEngine (6 Lambda FraudRule Strategies)"]
    Repos["Repository Interfaces (User / Account / Transaction / FraudAlert)"]
    FileRepo["File*Repository (CSV in ./data/*.csv)"]
    JdbcRepo["Jdbc*Repository (SQL via DatabaseConnection)"]

    CLI --> Facade
    Facade --> Auth
    Facade --> Banking
    Facade --> FraudMon
    Banking --> Engine
    Engine -->|Customer profile lookup lambda| Repos
    Auth --> Repos
    Banking --> Repos
    FraudMon --> Repos
    Repos --> FileRepo
    Repos --> JdbcRepo
```

### End-to-End Transaction & Fraud Evaluation Data Flow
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
    B->>R: Load priorHistory BEFORE saving current Transaction
    B->>R: Persist updated Account & Transaction
    B->>F: analyze(transaction, account, priorHistory)
    F->>F: Stream all 6 lambda rules, combine reasons, pick highest RiskLevel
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

## 5. Major Modules

| Package | Files | Responsibilities |
| :--- | :---: | :--- |
| `com` | 1 | `Main.java`: Customer & Admin CLI portals, `--jdbc`/`--data=`/`--debug` flags, optional financial profile prompts & option `10`, and CRITICAL-only admin alert views. |
| `com.model` | 11 | Domain models and enums: `User`, `Customer` (with `declaredMonthlyIncome`, `expectedMonthlyTurnover`), `Admin`, `Account`, `SavingsAccount` ($500 min balance, 3.5% interest), `CheckingAccount` ($1,000 overdraft), `Transaction`, `FraudAlert`, `AccountStatus`, `AlertStatus`, `TransactionType`. |
| `com.fraud` | 5 | Lambda strategy engine: `FraudRule` (`Evaluator` + `of`), `FraudRules` (all 6 rules + `all()`), `FraudDetectionEngine` (stream-based multi-rule aggregation), `FraudRuleResult`, `RiskLevel`. |
| `com.service` | 6 | `Bank` facade, `AuthenticationService`, `BankingService` / `BankingServiceImpl`, `FraudMonitoringService` / `FraudMonitoringServiceImpl`. |
| `com.repository` | 15 | Persistence abstraction (`PersistenceMode`): 4 repository interfaces, `CsvStorageUtil`, 4 UTF-8 `File*Repository` implementations, `DatabaseConnection` (with schema auto-migration), and 4 `Jdbc*Repository` implementations. |
| `com.exception` | 6 | Checked exception hierarchy: `BankException`, `InsufficientFundsException`, `AccountFrozenException`, `AuthenticationException`, `InvalidTransactionException`, `ResourceNotFoundException`. |
| `com.util` | 4 | `ValidationUtil`, `DateTimeUtil`, `IdGenerator`, and `AppLogger`. |
| `test` | 5 | Zero-dependency test suite (`TestSuite`, `TestAssertions`, `DomainAndValidationTest`, `FraudEngineTest`, `BankEndToEndTest`). |

---

## 6. Test Evidence

Automated verification in [`test/TestSuite.java`](test/TestSuite.java) operates strictly on temporary directories and copies of `data/`, leaving `./data/*.csv` untouched. When MySQL is reachable and configured (`config/db.properties`, `BANK_DB_*`, or `-Dbank.db.*`), the suite also verifies JDBC schema migration and restart persistence against a separate `bank_db_test` database (never touching `bank_db`); if MySQL is unreachable or unconfigured, that test is explicitly skipped rather than faked.

### Verified Test Coverage (23 Tests)
- **Domain & Validation Tests (`DomainAndValidationTest` — 6 tests)**:
  - Rejects `NaN`, `Infinity`, zero, and negative amounts; rejects malformed credentials/names.
  - Verifies `SavingsAccount` $500 minimum balance, 3.5% interest, cent rounding, `CheckingAccount` $1,000 overdraft, and `FROZEN`/`CLOSED` locks.
  - Verifies `Customer` profile defaults, legacy 5-column `users.csv` loading, and `CsvStorageUtil` round-trip escaping of `; `, `,`, `%`, and `\n`.
- **Fraud Rule & Engine Tests (`FraudEngineTest` — 8 tests)**:
  - Verifies `FraudDetectionEngine` registers exactly the 6 expected lambda rules.
  - Tests clean, suspicious, exact boundary, insufficient history, missing optional data, `INTEREST` exclusion, and unsorted history for each of the 6 rules.
  - Verifies multi-rule combination into one `FraudAlert` with highest `RiskLevel`, `"[Rule Name] reason; ..."` formatting, and first-rule-wins tie handling.
- **End-to-End Integration, CLI & Persistence Tests (`BankEndToEndTest` — 9 tests: 8 FILE/CLI + 1 conditional JDBC)**:
  - Banking regression: registration with/without profile, authentication, savings/checking accounts, deposits, withdrawals, two-way transfers with `relatedAccount` tracking, rollback on frozen/closed destinations, interest, filtered history, closure, and corrupted CSV skipping.
  - Risk handling & Admin view: `MEDIUM` and `HIGH` do not freeze; `CRITICAL` auto-freezes; Admin Portal options `1` and `2` display only `CRITICAL` alerts while option `8` risk summary retains all levels.
  - Legacy `data/` copy loading without mutating `./data/*.csv`.
  - Restart persistence of profiles, balances, transactions, combined alert reasons, alert IDs, and frozen statuses.
  - Real CLI smoke tests via `Main.main` for Structuring, First-Time Payee, Velocity 4 (`HIGH`) vs 6 (`CRITICAL`), Money Mule (3 distinct sources -> `CRITICAL`), and Customer option `10` profile updates.
  - Conditional `bank_db_test` JDBC migration (`ALTER TABLE users ADD COLUMN ...`, `ALTER TABLE fraud_alerts MODIFY COLUMN reason TEXT NOT NULL`) and restart persistence.

---

## 7. Known Limitations

1. **Prototype Credential Storage**: Passwords are stored directly in `users.csv` / `users` table for academic demonstration rather than salted cryptographic hashes.
2. **External JDBC Driver & MySQL Configuration**: File CSV mode works with zero dependencies, whereas `--jdbc` mode requires a reachable MySQL database, the driver JAR in `./lib/`, and credentials via `config/db.properties`, `BANK_DB_*`, or `-Dbank.db.*`.
3. **Single-Process CLI Interface**: The system runs as a single-user local terminal session (`Scanner` on `System.in`) without a web/REST API.
4. **Static Fraud Thresholds**: Fraud rule constants in `FraudRules` are configurable code defaults rather than runtime admin-editable database settings.
