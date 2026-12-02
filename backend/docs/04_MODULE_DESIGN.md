# 04 — Module design

Maven layout, package responsibilities and the class-by-class design of the
backend + console build.

## 1. Maven modules

```
backend/                       sanchay-los (parent, pom)
├── pom.xml                    Spring Boot 3.4.1 parent (dependency management only)
├── mvnw, mvnw.cmd, .mvn/      Maven wrapper
├── loan-core/                 jar — the domain
├── loan-console/              jar — sanchay-los-console.jar (executable)
├── sql/                       schema.sql, reports.sql
└── scripts/windows/           LosEnv.ps1, run-console.ps1
```

| Module | Artifact | Depends on |
|---|---|---|
| `loan-core` | `loan-core-1.0.0.jar` | HikariCP, MySQL Connector/J, Flyway, Logback/SLF4J, OpenPDF, Apache POI, Jackson (for the snapshot JSON), Spring Security Crypto (BCrypt only) |
| `loan-console` | `sanchay-los-console.jar` | `loan-core` |

The Spring Boot parent is used **only** for dependency version management. No Spring
container, no Spring context and no component scanning exists in this build.

Build plugins: `maven-compiler-plugin` (release 21), `maven-surefire-plugin`,
`jacoco-maven-plugin` (85% line gate on `service` and `dao`), and the shade/boot
packaging that produces the executable console jar.

## 2. Package responsibilities (`loan-core`)

| Package | Contents | Depends on |
|---|---|---|
| `com.sanchay.los.model` | Entities `Customer` and `LoanApplication` (encapsulated classes with validation in setters); records `Disbursement`, `ApplicationHistory`, `ProductRules`, `RuleCheck`, `RuleViolation`, `EligibilityResult`, `PageResult`, `RunResult`, `ReconciliationReport`, `CoreBankingRecord`, `SystemAlert`, `UtilityRun`, `AuditEvent`, `AppUser`, `Branch`, `ApplicationDocument`, `RequestContext`; enums `ApplicationStatus`, `Product`, `Role`, `KycStatus`, `RejectionStage`, `HistoryAction`, `AlertType`, `UtilityName`, `TriggerType` | nothing |
| `com.sanchay.los.model.exception` | `LosException` base plus eleven typed subclasses, each with a stable `code()` and optional `fieldErrors()` / `details()` | `model` |
| `com.sanchay.los.model.input` | Command records `CustomerInput`, `ApplicationInput`, `CalculatorInput` | `model` |
| `com.sanchay.los.config` | `LosProperties` (immutable settings), `LosPropertiesLoader` (YAML + `${ENV:default}`), `CoreContext` (composition root) | all |
| `com.sanchay.los.dao` | `TransactionManager`, `Jdbc` (parameter binding and result extraction), `RowMapper`, one DAO per table, plus `ReportDao` and `DashboardDao` | `model` |
| `com.sanchay.los.service` | Workflow and rule services, `Access`, `BusinessClock`, `EmiCalculator`, `FoirCalculator`, `JsonSupport`, `FaultInjector` | `dao`, `model`, `utility` |
| `com.sanchay.los.service.eligibility` | `EligibilityEngine`, `EligibilityRule` interface, `EligibilityContext`, `Rules` (six rule classes) | `model`, `service` helpers |
| `com.sanchay.los.utility` | `IndianCurrencyFormatter`, `CsvWriter`, `PdfWriter`, `KycCrypto`, `PiiMasker`, `ReferenceGenerator`, `Verhoeff` | `model` only |
| `com.sanchay.los.utility.scheduler` | `UtilitySchedulerManager`, `OverdueReviewUtility`, `CoreDataPushUtility` | `service`, `dao` |
| `com.sanchay.los.verification` | `VerificationRunner` — the fourteen demonstration scenarios on `los_verify` | all |

## 3. The domain model

### 3.1 `ApplicationStatus` — the state machine as data

The transition table is an `EnumMap<ApplicationStatus, EnumSet<ApplicationStatus>>` built
once in a static initialiser and wrapped unmodifiable:

| From | Allowed targets |
|---|---|
| `DRAFT` | `UNDER_REVIEW`, `REJECTED` |
| `UNDER_REVIEW` | `APPROVED`, `REJECTED` |
| `APPROVED` | `DISBURSED`, `REJECTED` |
| `DISBURSED` | `CORE_BANKING_PUSH` |
| `CORE_BANKING_PUSH` | `EXIT` |
| `REJECTED`, `EXIT` | none (terminal) |

`assertTransition(target, actor)` throws `InvalidStateTransitionException` when the pair is
not in the table, and also when a human actor attempts `CORE_BANKING_PUSH` or `EXIT` —
only the constant actor `SYSTEM:CORE_DATA_PUSH` may move those. Helper predicates
`isActive()`, `isTerminal()` and `isDisbursedOrLater()` keep that knowledge in one place.
`label()` carries the display name, which is why `APPROVED` is shown as
**Credit Approval** in every front end.

### 3.2 Entities versus records

`Customer` and `LoanApplication` are mutable, encapsulated classes: private fields,
getters, and setters that reject invalid values. They carry a `version` for optimistic
locking and are the only mutable domain types. Everything else is a `record` — immutable
value objects and results, which is what makes them safe to pass to the console, the
report layer and the PDF writer without defensive copying.

## 4. The DAO layer

### 4.1 `TransactionManager`

```java
tx.inTransaction(conn -> {
    // every DAO call in this block shares the connection
    return result;
});
```

* `setAutoCommit(false)` → run the body → `commit()`; any exception triggers `rollback()`
  and is rethrown.
* Supports **after-commit** and **after-rollback** hooks, used to move a generated PDF into
  place only once the database agrees it exists, and to delete the temporary file otherwise.
* Nested calls join the outer transaction rather than opening a second one.
* `SQLIntegrityConstraintViolationException` (error 1062) is translated by **constraint
  name** into a typed domain exception, so `uk_customer_mobile` becomes
  `DUPLICATE_MOBILE` with a message naming the existing customer, not a raw SQL error.

### 4.2 DAO conventions

* One class per table, named after the table. No DAO joins across aggregate boundaries
  except where a report or a queue needs it.
* Every statement is a `PreparedStatement` with bound parameters. There is no string
  concatenation into SQL anywhere; `ORDER BY` comes from a whitelist map, never from input.
* Status changes are **guarded updates**:

  ```sql
  UPDATE loan_application
     SET status = ?, version = version + 1, ...
   WHERE application_id = ? AND status = ? AND version = ?
  ```

  Zero affected rows means someone else changed the row first — the DAO reports it and the
  service converts it to `ConcurrencyException`.
* `SequenceDao` increments a locked counter row (`SELECT … FOR UPDATE` then `UPDATE`), which
  is why numbering is gap-free and safe under concurrency.
* `ReportDao` loads `sql/reports.sql` once, splits it on `-- @REPORT` markers and reads the
  `@TITLE`, `@PARAMS`, `@SORT` and `@DEFAULT_SORT` metadata lines, so adding a report means
  editing SQL, not Java.

### 4.3 DAO inventory

| DAO | Table(s) |
|---|---|
| `BranchDao` | `branch` |
| `SystemParameterDao` | `system_parameter` |
| `SequenceDao` | `sequence_counter` |
| `ProductConfigDao` | `product_config` |
| `UserDao` | `app_user`, `app_user_role` |
| `AuditDao` | `audit_log` |
| `CustomerDao` | `customer` |
| `LoanApplicationDao` | `loan_application` |
| `DisbursementDao` | `disbursement` |
| `IdempotencyDao` | `idempotency_record` |
| `HistoryDao` | `application_history` |
| `DocumentDao` | `application_document` |
| `AlertDao` | `system_alerts` |
| `UtilityRunDao` | `utility_run` |
| `CoreBankingDao` | `ng_core_banking` |
| `ReportDao` | reads `sql/reports.sql` |
| `DashboardDao` | aggregate queries for the dashboard |

## 5. The service layer

| Service | Responsibility | Key invariants it owns |
|---|---|---|
| `BusinessClock` | The only source of "now": `today()`, `now()` (business date + IST wall clock) and `systemNow()` (real clock, for security and scheduling) | business date override |
| `CustomerService` | Create, search, view, update, reveal KYC | mobile / PAN / Aadhaar format and uniqueness, Verhoeff check digit, KYC status derivation, encryption on write, masking on read |
| `ApplicationService` | Create draft, edit draft, submit, list, view, schedule | one active application per customer per product; editable only in `DRAFT`; submission is atomic and snapshots the rules |
| `EligibilityEngine` | Run every rule and collect **all** results | no short-circuit; a rule that cannot apply returns empty rather than failing |
| `ReviewService` | Reviewer approve / reject | reason length ≥ 10; `approved_amount = requested_amount`; maker cannot review |
| `CreditApprovalService` | Credit approval and credit rejection, Application Form generation | neither maker nor reviewer may credit-approve; the PDF and its document row are part of the same transaction |
| `DisbursementService` | Disburse, receipt, receipt PDF | one disbursement per application; full approved amount; credit approval and form required; independent officer; idempotency |
| `ApplicationFormService` | Renders the Application Form PDF | content is derived from the stored snapshot, not from current rules |
| `ReportService` | Runs the six reports, computes totals, exports CSV / XLSX | bound parameters; whitelisted sort; every export audited |
| `ReconciliationService` | Compares LOS against `ng_core_banking` | reports missing, duplicate and amount-mismatched rows |
| `ProductConfigService` | Current rules (5-second cache, invalidated on change) and new versions | a change always creates a new version with a reason; never mutates history |
| `SystemSettingsService` | Business date, utility schedule, threshold | every change audited |
| `UserService` | Authentication, lockout, password policy, user administration, session revocation | identical failure message and timing; atomic failed-attempt counting |
| `AuditService` | Writes `audit_log` | records the real user, real time and business date |
| `DashboardService` | Pipeline counts, attention list, recent activity | read-only |
| `Access` | Role checks and the three maker–checker checks | four distinct people across the lifecycle |
| `FaultInjector` | Demo-only controlled failure at a named point | disabled outside the demo profile |

### 5.1 The eligibility engine

```java
public interface EligibilityRule {
    String code();
    Optional<RuleCheck> evaluate(EligibilityContext c);
}
```

`Rules.all()` returns the six rules in a fixed order: `AMOUNT_RANGE`, `TENURE_RANGE`,
`MIN_INCOME`, `AGE_RANGE`, `FOIR_LIMIT`, `CO_BORROWER`. The engine evaluates **all** of
them and returns an `EligibilityResult` holding every `RuleCheck` (code, label, pass/fail,
expected, actual, message). `Optional.empty()` means "not applicable" — for example
`AgeRule` when the date of birth is unknown — which is different from a failure.

Adding a rule means adding one class and one line in `Rules.all()`. Nothing else changes,
and the rule's own message explains both the expectation and the actual value.

### 5.2 Calculators

Both are stateless final classes with private constructors, so they can be unit-tested in
isolation and cannot accumulate state. See [08_BUSINESS_LOGIC.md](08_BUSINESS_LOGIC.md)
for the formulas, precision and worked examples.

## 6. Utility helpers

| Class | Purpose |
|---|---|
| `IndianCurrencyFormatter` | Lakh/crore digit grouping for display, CSV, PDF and the console, plus percentage formatting |
| `CsvWriter` | RFC 4180 output with a UTF-8 BOM, written to a temp file then atomically moved |
| `PdfWriter` | OpenPDF wrapper producing the Application Form and the disbursement receipt |
| `KycCrypto` | AES-256-GCM encryption of Aadhaar plus an HMAC fingerprint for uniqueness without decryption |
| `PiiMasker` | `98XXXXXX10`, `XXXXXX234F`, `XXXX XXXX 1234`, masked email |
| `ReferenceGenerator` | `DSB-yyyyMMdd-BRANCH-XXXXXX` disbursement references (6 base32 characters from `SecureRandom`), and the reference format check |
| `Verhoeff` | Aadhaar check-digit validation |

None of these touch a service or a DAO, which is enforced by ArchUnit.

## 7. The scheduler package

| Class | Responsibility |
|---|---|
| `UtilitySchedulerManager` | Owns the `ScheduledThreadPoolExecutor`, computes initial delays, exposes `runOverdueNow` / `runCorePushNow`, reports status and next-run time, re-schedules on configuration change, and shuts down gracefully |
| `OverdueReviewUtility` | Finds `UNDER_REVIEW` applications, computes days waiting against the business date, raises one alert per application, writes the pending-reviews CSV, records the run. Also exposes the static `daysWaiting` / `isOverdue` helpers the console queue reuses |
| `CoreDataPushUtility` | Two-phase claim and commit into `ng_core_banking`, verification of the written row, exponential backoff, recovery of rows left behind by an earlier crash |

## 8. The console module

| Class | Responsibility |
|---|---|
| `ConsoleApplication` | `main`, flag parsing (`--no-color`, `--no-utilities`), `CoreContext` lifecycle, sign-in loop, forced password change, top-level error reporting |
| `ConsoleSession` | Authenticated context, authentication instant, account version observed at sign-in |
| `MenuController` | The main loop and one private method per menu; wraps every action in `attempt(...)` so a domain error prints `[CODE] message` and returns to the menu |
| `ConsoleIO` | All input and output: typed prompts (`readAmount`, `readDate`, `readChoice`, `readOptional`, `readPassword`), re-ask on invalid input, `cancel` support, idle limit, ANSI colour helpers with a plain fallback |
| `TablePrinter` | Box-drawn tables with per-column alignment, numeric right-alignment, footer rows for totals |
| `AdminConsole` | The administration screens (list / create / edit users, reset password, audit log), kept out of `MenuController` to keep each file readable |

### 8.1 Menu to service mapping

| Menu | Service(s) called |
|---|---|
| `1` Customers | `CustomerService` |
| `2` Applications | `ApplicationService`, `EmiCalculator`, `CreditApprovalService` (form bytes) |
| `3` Review | `ApplicationService` (queue), `ReviewService`, `OverdueReviewUtility` (ageing helpers) |
| `4` Credit Approval | `CreditApprovalService` |
| `5` Disbursement | `DisbursementService` |
| `6` Reports | `ReportService` |
| `7` Utilities | `UtilitySchedulerManager`, `AlertDao`, `ReconciliationService`, `CoreBankingDao`, `SystemSettingsService` |
| `8` Settings | `SystemSettingsService`, `ProductConfigService` |
| `9` Demo | `FaultInjector`, `VerificationRunner` |
| `D` Dashboard | `DashboardService` |
| `A` Administration | `UserService`, `AuditService` |
| `P` / `S` / `0` | `UserService`, `AuditService` |

## 9. Extension points

| To add… | Change |
|---|---|
| A new eligibility rule | One class in `service.eligibility`, one line in `Rules.all()`, one unit test |
| A new product | A `Product` enum constant and a `los.yml` defaults block; `product_config` versioning follows automatically |
| A new report | A block in `sql/reports.sql` with its `@REPORT` / `@PARAMS` / `@SORT` markers. No Java change |
| A new status | A constant plus its row in the `ApplicationStatus` transition table, the `chk_app_status` CHECK, and the services that drive the new edge |
| A new document type | A `doc_type` value in `chk_document_type` and a renderer in `PdfWriter` |
| A new background utility | A class in `utility.scheduler`, a `UtilityName` constant, the `chk_run_utility` CHECK, and registration in `UtilitySchedulerManager` |

Related: [03_SYSTEM_ARCHITECTURE.md](03_SYSTEM_ARCHITECTURE.md) · [08_BUSINESS_LOGIC.md](08_BUSINESS_LOGIC.md) · [10_CLI_USER_GUIDE.md](10_CLI_USER_GUIDE.md)
