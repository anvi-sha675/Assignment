# Sanchay LOS: Design Document

Mini Loan Origination System for Personal and Education loans. Java 21, plain JDBC on MySQL 8, a React web console and a menu-driven console application over the same core.

| | |
|---|---|
| Version | 1.0.0 |
| Modules | `loan-core`, `loan-console`, `loan-web`, `loan-frontend` |
| Persistence | `java.sql` only (HikariCP pool, `PreparedStatement`, own `TransactionManager`) |
| Database | MySQL 8.0.16+ / 8.4, InnoDB, utf8mb4, CHECK constraints, Flyway |
| Time zone | Asia/Kolkata for all business logic |

## 1. Problem and scope

A lender needs to take a loan application from capture to the core banking system with an auditable trail:

**capture → eligibility assessment → review → credit approval → simulated disbursement → core banking push → exit**

In scope: customers with KYC, DRAFT applications, rule-based eligibility with EMI and FOIR, reviewer and credit-officer decisions (with maker-checker), the Application Form PDF, simulated disbursement with receipts, two background utilities (Overdue Review, CoreDataPush), six SQL reports, configurable product rules, a business date, full audit history, and a security audit log.

Out of scope: real payment rails, document upload, bureau integration, collections.

## 2. Architecture

```mermaid
flowchart LR
    subgraph Clients
        B[Browser SPA<br/>React 18 + TS]
        C[Console app<br/>ConsoleApplication]
    end
    subgraph loan-web [loan-web: Spring Boot for HTTP, DI, security only]
        F[Security filter chain<br/>session, CSRF, CSP, RBAC]
        R[REST controllers /api/v1<br/>DTO records, ProblemDetail]
    end
    subgraph loan-core [loan-core: framework-free]
        CTX[CoreContext<br/>composition root]
        S[service<br/>rules, workflow, reports]
        U[utility.scheduler<br/>ScheduledExecutorService]
        D[dao<br/>PreparedStatement + TransactionManager]
        M[model<br/>entities, enums, records, exceptions]
    end
    DB[(MySQL 8<br/>los)]
    V[(los_verify<br/>isolated schema)]
    B -- HTTPS JSON --> F --> R --> S
    C --> S
    R -.-> CTX
    C -.-> CTX
    S --> D --> DB
    U --> S
    U --> D
    S -. Verification Center .-> V
```

`CoreContext` builds the HikariCP pool, runs Flyway, and wires every DAO, service and utility by hand. The console uses it directly; the web module exposes the same instances as Spring beans. There is exactly one implementation of every business rule.

### 2.1 Package responsibilities

| Package | Responsibility |
|---|---|
| `model` | `Customer`, `LoanApplication` (encapsulated classes), records (`Disbursement`, `ApplicationHistory`, `ProductRules`, `RuleCheck`, ...), enums (`ApplicationStatus` with the transition table, `Product`, `Role`, ...), domain exceptions. No dependency on anything else. |
| `model.input` | Command records (`CustomerInput`, `ApplicationInput`, `CalculatorInput`). |
| `dao` | `TransactionManager`, `Jdbc` helper, own `RowMapper`, one DAO per table, `ReportDao` (loads `sql/reports.sql`), `DashboardDao`. Never depends on services. |
| `service` | `BusinessClock` (the only clock), `CustomerService`, `ApplicationService`, `ReviewService`, `CreditApprovalService`, `DisbursementService`, `ApplicationFormService`, `ReportService`, `ReconciliationService`, `ProductConfigService`, `SystemSettingsService`, `UserService`, `AuditService`, `DashboardService`, `EmiCalculator`, `FoirCalculator`, `Access` (roles, maker-checker), `FaultInjector`. |
| `service.eligibility` | `EligibilityEngine` and one class per rule (`AmountRangeRule`, `TenureRangeRule`, `MinimumIncomeRule`, `AgeRule`, `FoirRule`, `CoBorrowerRule`). |
| `utility` | Helpers with no service/DAO dependency: `IndianCurrencyFormatter`, `CsvWriter`, `PdfWriter`, `KycCrypto` (AES-GCM), `PiiMasker`, `ReferenceGenerator`, `Verhoeff`. |
| `utility.scheduler` | `UtilitySchedulerManager`, `OverdueReviewUtility`, `CoreDataPushUtility`. |
| `verification` | `VerificationRunner`: the demonstration scenarios on an isolated schema. |
| `console` | `ConsoleApplication`, `MenuController`, `ConsoleIO`, `TablePrinter`. |
| `web` | Controllers, DTO records, `GlobalExceptionHandler`, security (`SecurityConfig`, `LoginRateLimiter`, `CurrentUser`, `PasswordChangeRequiredFilter`). |

Layering is enforced by ArchUnit (`ArchitectureTest`): DAO never imports service/utility/web; model is a leaf; helpers do not use services; services do not use the scheduler or front ends; no JPA/Hibernate/Spring JDBC/jOOQ/MyBatis anywhere; only `BusinessClock` may call `LocalDate.now()` and friends; no `double`/`float` fields in the model.

## 3. State machine

```mermaid
stateDiagram-v2
    [*] --> DRAFT: create
    DRAFT --> UNDER_REVIEW: submit (eligible)
    DRAFT --> REJECTED: submit (ineligible, all failed rules recorded)
    UNDER_REVIEW --> APPROVED: reviewer approves
    UNDER_REVIEW --> REJECTED: reviewer rejects (reason)
    APPROVED --> APPROVED: credit approval submitted (Application Form)
    APPROVED --> REJECTED: credit officer rejects (reason)
    APPROVED --> DISBURSED: disburse (credit approved only)
    DISBURSED --> CORE_BANKING_PUSH: SYSTEM CoreDataPush claim
    CORE_BANKING_PUSH --> EXIT: SYSTEM push committed
    REJECTED --> [*]
    EXIT --> [*]
```

`ApplicationStatus` holds the table as `EnumMap<Status, EnumSet<Status>>`. `assertTransition(target, actor)` throws `InvalidStateTransitionException` (HTTP 409) for anything not in the table and for any human actor attempting `CORE_BANKING_PUSH` or `EXIT` (only `SYSTEM:CORE_DATA_PUSH` may). Every status change is a guarded update:

```sql
UPDATE loan_application SET status = ?, version = version + 1, ...
 WHERE application_id = ? AND status = ? AND version = ?
```

0 affected rows means a concurrent modification: the transaction rolls back and the API returns 409. Rows are also locked with `SELECT ... FOR UPDATE` when loaded inside the transaction.

UI labels: `APPROVED` is shown as **Credit Approval** (the stage it represents).

## 4. Key flows (sequence diagrams)

### 4.1 Submit

```mermaid
sequenceDiagram
    actor LO as Loan officer
    participant API as ApplicationController
    participant S as ApplicationService
    participant PC as ProductConfigService
    participant E as EligibilityEngine
    participant DB as MySQL
    LO->>API: POST /applications/{id}/submit
    API->>S: submit(id, ctx)
    S->>DB: BEGIN, SELECT ... FOR UPDATE
    S->>S: re-validate inputs, status must be DRAFT
    S->>PC: current(product) (fresh, 5 s cache)
    S->>E: evaluate all rules (EMI, FOIR at full precision)
    S->>DB: guarded UPDATE: assessment, snapshot JSON, status UNDER_REVIEW or REJECTED
    S->>DB: INSERT application_history (SUBMIT, remarks list every failed rule)
    S->>DB: COMMIT
    API-->>LO: 200 {application, eligible, checks, violations}
```

### 4.2 Review and credit approval

```mermaid
sequenceDiagram
    actor RV as Reviewer
    actor CO as Credit officer
    participant R as ReviewService
    participant C as CreditApprovalService
    participant F as ApplicationFormService
    participant FS as File system
    participant DB as MySQL
    RV->>R: approve / reject(reason >= 10 chars)
    R->>DB: BEGIN, FOR UPDATE, maker-checker, guarded UPDATE, history, COMMIT
    CO->>C: submit credit approval
    C->>DB: BEGIN, FOR UPDATE, not maker, not reviewer
    C->>DB: mark credit_approved_by/at, history CREDIT_APPROVE
    C->>F: render Application Form PDF
    C->>FS: write temp file
    C->>DB: INSERT application_document
    C->>DB: COMMIT
    C->>FS: after commit: atomic move temp to final (after rollback: delete temp)
```

### 4.3 Disburse

```mermaid
sequenceDiagram
    actor DO as Disbursement officer
    participant D as DisbursementService
    participant DB as MySQL
    DO->>D: POST /disburse (Idempotency-Key, confirmLast4)
    D->>DB: BEGIN, idempotency_record FOR UPDATE (replay if present)
    D->>DB: loan_application FOR UPDATE, re-check idempotency
    D->>D: no disbursement yet, status APPROVED, credit approved, form exists, independent officer, amount = approved
    D->>DB: INSERT disbursement (UNIQUE application_id, reference, idempotency_key)
    D->>DB: guarded UPDATE APPROVED to DISBURSED, history DISBURSE, INSERT idempotency_record
    D->>DB: COMMIT
    D-->>DO: 201 receipt (a retry with the same key gets 200 and the same receipt)
```

### 4.4 Core push (two phase, crash safe)

```mermaid
sequenceDiagram
    participant U as CoreDataPushUtility
    participant DB as MySQL
    loop every N seconds (scheduleWithFixedDelay)
        U->>DB: Tx1 BEGIN, SELECT DISBURSED ... FOR UPDATE SKIP LOCKED LIMIT 100
        U->>DB: DISBURSED to CORE_BANKING_PUSH + history CORE_PUSH_CLAIM, COMMIT
        U->>DB: list CORE_BANKING_PUSH rows whose backoff elapsed (includes earlier crashes)
        loop each application
            U->>DB: Tx2 BEGIN, lock row SKIP LOCKED
            U->>DB: INSERT ng_core_banking ... ON DUPLICATE KEY UPDATE core_id = core_id
            U->>DB: verify the core row matches the disbursement
            U->>DB: CORE_BANKING_PUSH to EXIT + history, COMMIT
            Note over U,DB: on failure: ROLLBACK, attempts+1, last error, backoff, retried next cycle
        end
    end
```

## 5. Transaction boundaries

| Operation | One transaction contains | Locks |
|---|---|---|
| Create customer | duplicate checks, sequence `CUSTOMER` (FOR UPDATE), insert | sequence row |
| Create draft | active-application check, sequence `PL/BR001/2026` (FOR UPDATE), insert, history CREATE | sequence row; `UNIQUE(active_key)` backstop |
| Edit draft | lock, version check, guarded update (`status='DRAFT'`), history EDIT | application row |
| Submit | lock, rules snapshot, assessment, guarded update, history SUBMIT | application row |
| Review decision | lock, maker-checker, guarded update, history | application row |
| Credit approval | lock, mark approved, PDF to temp, document row, history; file moved after commit | application row |
| Credit rejection | lock, guarded update to REJECTED, history | application row |
| Disbursement | idempotency record, lock, insert disbursement, guarded update, history, idempotency insert | idempotency + application rows |
| Core push claim (Tx1) | claim up to 100 DISBURSED rows, history | `FOR UPDATE SKIP LOCKED` |
| Core push (Tx2, per row) | idempotent core insert, verify, guarded update to EXIT, history | application row `SKIP LOCKED` |
| Overdue alerts | all `INSERT ... ON DUPLICATE KEY UPDATE` alert rows of one run | `GET_LOCK('overdue_utility', 0)` |
| Product rules change | lock product rows, insert version, audit row | product rows |
| Business date / schedule | parameter upsert, audit row | parameter row |

`TransactionManager.inTransaction` does `setAutoCommit(false)` → work → `commit()`, and `rollback()` on any exception, then runs after-commit or after-rollback hooks. Isolation is READ COMMITTED (set on the pool) so that a waiting request re-reads committed rows after acquiring a lock.

**Controlled failure demo:** the demo-only `FaultInjector` makes the next disbursement, submission or core push throw right after its first insert. Tests and the Verification Center prove that the status is unchanged, no disbursement row and no history row exist, and the retry succeeds.

## 6. Concurrency strategy

* **Row locks + optimistic version** on every state change (`FOR UPDATE` and `WHERE status = ? AND version = ?`).
* **Database uniqueness as the final guard:** `UNIQUE(active_key)` (one active application per customer and product), `UNIQUE(disbursement.application_id)`, `UNIQUE(reference)`, `UNIQUE(idempotency_key)`, `UNIQUE(system_alerts.application_id, alert_type)`, `UNIQUE(ng_core_banking.application_id)`. `SQLIntegrityConstraintViolationException` (1062) is mapped to friendly domain errors by key name.
* **Idempotency keys** on disbursement: the same key returns the original receipt; the same key with a different request is rejected (`IDEMPOTENCY_KEY_REUSED`).
* **Utilities:** in-JVM `ReentrantLock.tryLock()` plus MySQL `GET_LOCK` for the Overdue Review (a second run is recorded as SKIPPED); `FOR UPDATE SKIP LOCKED` for the core push so multiple instances share work without collisions.
* Tested: two threads disbursing the same application (exactly one succeeds), three concurrent requests with one idempotency key (one disbursement, three identical references), four concurrent overdue runs (one alert).

## 7. Calculations

* EMI = P × r × (1+r)^n / ((1+r)^n − 1), r = annual rate / 12 / 100. Intermediates in `MathContext.DECIMAL128` (34 digits, HALF_EVEN); EMI rounded HALF_UP to 2 dp. r = 0 gives P/n.
* FOIR = (obligations + rounded EMI) / income × 100 at scale 10, compared with the limit at that precision. 50.0000333% fails a 50% limit. Stored as `DECIMAL(9,4)`, displayed at 2 dp; when 2 dp would hide the outcome the message shows up to 7 dp (`50.0000333%`).
* Worked example: ₹1,00,000 at 12% for 12 months → EMI ₹8,884.88. Income ₹30,000: obligations ₹5,000 → 46.28% PASS; ₹7,000 → 52.95% FAIL; ₹6,115.12 → 50.00% PASS; ₹6,115.13 → 50.0000333% FAIL; ₹6,118.12 → 50.01% FAIL.
* Money is `BigDecimal` everywhere in Java, `DECIMAL(15,2)` in MySQL, and JSON strings in the API; the browser formats strings and never does arithmetic on money (`sumDecimals` uses BigInt).

## 8. Utilities

| | Overdue Review | CoreDataPush |
|---|---|---|
| Schedule | daily at `OVERDUE_RUN_TIME` IST: initial delay to the next occurrence, then `scheduleAtFixedRate` 24 h | `scheduleWithFixedDelay`, `CORE_PUSH_INTERVAL_SECONDS` (15 s) |
| Run Now | same method, trigger MANUAL | same method, trigger MANUAL |
| Logic | UNDER_REVIEW apps; days = `ChronoUnit.DAYS.between(submitted date, business date)`; overdue when > 2; one REVIEW_OVERDUE alert each; CSV of all pending reviews (BOM, RFC 4180, temp + atomic move); never changes status | two-phase push (section 4.4); backoff 15 s × 2^attempts (max 300 s) |
| Logging | `utility_run` row for every run, SKIPPED when locked | `utility_run` for every cycle that processed ≥ 1 record and every manual run |
| Rerun safety | alert UNIQUE key, only new alerts counted | core UNIQUE key, recovered rows counted separately |

Re-scheduling happens immediately when an administrator saves a new schedule. Shutdown calls `shutdown()` then `awaitTermination(30 s)`.

## 9. Security model

* Session login (cookie `LOS_SESSION`, HttpOnly, SameSite=Strict, Secure in prod), BCrypt cost 12, password policy (10+ chars, upper, lower, digit, symbol, not containing the user code), forced change on first sign-in, lockout after 5 failures for 15 minutes, login rate limiting per IP (token bucket), session timeout 15 minutes with a UI warning at 13, session id rotated at login.
* CSRF cookie-to-header (`XSRF-TOKEN` / `X-XSRF-TOKEN`), CSP without inline scripts, HSTS (on HTTPS), `X-Content-Type-Options`, `Referrer-Policy`, `frame-ancestors 'none'`, Permissions-Policy.
* Validation in three layers: Zod (UI), Bean Validation on DTO records, service rules.
* PII: mobile, PAN and Aadhaar masked in lists, CSV, PDFs and core banking. Aadhaar is AES-256-GCM encrypted (key from `KYC_ENC_KEY`) with an HMAC fingerprint for uniqueness; revealing full KYC is limited to credit officers and auditors and audited. Request bodies are never logged.
* Downloads only by ID or whitelisted file name (`pending_reviews_yyyyMMdd.csv`); no path traversal.

### 9.1 RBAC matrix

| Capability | Loan officer | Reviewer | Credit officer | Disbursement officer | Auditor | Admin |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| View customers, applications, reports, core banking | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Create / edit customers, drafts; submit | ✓ | | | | | |
| Approve / reject UNDER_REVIEW | | ✓ | | | | |
| Credit approval / credit rejection | | | ✓ | | | |
| Disburse | | | | ✓ | | |
| Reveal full KYC | | | ✓ | | ✓ | |
| Acknowledge alerts | | ✓ | | | | ✓ |
| Product rules, business date, schedule, users, Run Now, fault injection, Verification Center | | | | | | ✓ |
| Read audit log, users, rule history | | | | | ✓ | ✓ |

Maker-checker on top of roles: the creator or submitter cannot review; the reviewer (and the maker) cannot give credit approval; the disbursement officer must not have created, reviewed or credit-approved the loan. Enforced in services (`Access`), by URL rules and `@PreAuthorize` in the web layer, and reflected in the UI (`allowedActions`).

## 10. Configuration and business date

* Product rules live in `product_config` (one row per product per version with `effective_from`, `changed_by`, `changed_at`, `change_reason`). Version 1 is seeded from `los.yml` defaults. Admins edit through Admin → Product Rules (diff view, reason, audited). Submission reads the current version (5-second cache, invalidated on change) and snapshots it into `rule_snapshot`.
* `BusinessClock` is the only source of "now": `today()` = `BUSINESS_DATE` override or today in Asia/Kolkata; `now()` = business date + current IST wall-clock time. Security events and scheduling use the real clock (`systemNow()`).

## 11. Error handling

Domain exceptions map to RFC 7807 `application/problem+json` with `type`, `title`, `status`, `detail`, `code`, `errors[]` (field), `details` and `traceId`:

| Exception | HTTP |
|---|---|
| `ValidationException`, bean validation, unreadable JSON (e.g. tenure 12.5) | 400 |
| `AuthenticationException` | 401 |
| `AuthorizationException`, CSRF failure, Spring `AccessDeniedException` | 403 |
| `NotFoundException` | 404 |
| `InvalidStateTransitionException`, `DuplicateResourceException`, `ConcurrencyException` | 409 |
| `BusinessRuleException` | 422 (409 for `CREDIT_ALREADY_APPROVED`) |
| `DataAccessException`, unexpected | 500 with trace id, no SQL leaked |

## 12. Deployment topology

```mermaid
flowchart LR
    U[Users] -->|HTTPS 443| N[reverse proxy<br/>TLS, optional]
    N --> A[web jar on Java 21<br/>sanchay-los.jar: API + SPA]
    U -->|8080 locally| A
    A --> M[(MySQL 8<br/>los, los_verify)]
    A --> V[(data/ folder<br/>documents, CSV exports)]
    C[console jar<br/>sanchay-los-console.jar] --> M
```

Locally the web jar runs straight against MySQL 8 (utf8mb4; the JDBC URL pins `serverTimezone=Asia/Kolkata`): `java -jar sanchay-los.jar`, or `run-backend.ps1`, which loads `.env` and checks Java and MySQL first. No containers are involved. Profiles: `dev`, `demo` (seed data, demo users, fault injection, Verification Center, Swagger), `prod` (none of those, secure cookies, ECS JSON logs, `KYC_ENC_KEY` mandatory). Actuator exposes health (DB + utilities liveness), info and metrics (`los.corepush.pending`, `los.corepush.missing`, `los.utility.runs`).

## 13. Decisions and assumptions log

| # | Topic | Decision | Why |
|---|---|---|---|
| D1 | CREDIT APPROVAL stage | Stored as status `APPROVED`; credit approval is a separate action that sets `credit_approved_by/at` and generates the form without changing status. Disbursement requires it. | Keeps the PDF's seven statuses while making credit approval a distinct, audited step. |
| D2 | Ineligible at submission | Recorded as one `SUBMIT` history row with `old=DRAFT, new=REJECTED`, `rejection_stage=SUBMISSION`, and remarks listing every failed rule. | The PDF writes DRAFT → UNDER_REVIEW → REJECTED; a single atomic row avoids a transient state nobody acted on. |
| D3 | FOIR precision | Compared at scale 10, stored at 4 dp, shown at 2 dp (more when 2 dp would mislead). | 50.0000333% must fail; rounding first would wrongly pass it. |
| D4 | Rounding | Intermediates DECIMAL128 HALF_EVEN; EMI and money HALF_UP to 2 dp; schedule interest HALF_UP with the last instalment absorbing residue. | Standard banking practice; reproducible. |
| D5 | "More than 2 days" | Calendar days between the submission date and the business date; overdue when > 2 (2 = due today, 3 = overdue). | Literal reading of the brief and the 23 Oct / 26 Oct example. |
| D6 | Co-borrower | Captured as name + relation only, to demonstrate the EDUCATION rule. Allowed for PERSONAL. | The brief only needs the rule. |
| D7 | Disbursement reference | `DSB-yyyyMMdd-BRANCH-XXXXXX` (base32, SecureRandom), generated server-side; manual references accepted only in the demo profile to show duplicate rejection. | Unique, readable, branch-traceable. |
| D8 | PII masking | Mobile 98XXXXXX10, PAN XXXXXX234F, Aadhaar XXXX XXXX 1234; Aadhaar encrypted with AES-256-GCM plus HMAC fingerprint; seeded demo customers carry only the last 4 digits. | Least exposure; uniqueness without decryption. |
| D9 | Mobile format | Exactly 10 digits starting with 6-9 (Indian mobile numbering). | Safer than any 10 digits. |
| D10 | Aadhaar | 12 digits, first digit 2-9, Verhoeff check digit. KYC status VERIFIED when PAN and Aadhaar pass format checks. | Catches typos at capture. |
| D11 | One active application | Active = DRAFT, UNDER_REVIEW, APPROVED. Enforced in the service and by a STORED generated `active_key` with UNIQUE. | As specified; works for DISBURSED/CBP/EXIT and REJECTED. |
| D12 | Rule seeding | Product rules v1 are seeded from `los.yml` by `ProductConfigService` at start (not in V2 SQL); effective from 2000-01-01 so past business dates still find rules. | "Seed from application config"; one source for defaults. |
| D13 | Clocks | Business date for business timestamps; real clock for security audit, lockouts and scheduling. | Security evidence must reflect real time. |
| D14 | Isolation level | READ COMMITTED. | Avoids gap locks; waiting transactions see committed rows after acquiring a lock. |
| D15 | Affected rows | `useAffectedRows=true` so `ON DUPLICATE KEY UPDATE id = id` reports 0 for existing rows. | Counts only newly created alerts / core rows without `INSERT IGNORE` hiding other errors. |
| D16 | Demo users | Demo profile seeds one user per role with `DEMO_USER_PASSWORD` and no forced change; the bootstrap ADMIN (other profiles) must change its password. | Smooth demo; secure default elsewhere. |
| D17 | Excel export | XLSX cells hold numbers with an Indian `[>=10000000]##,##,##,##0.00` format; CSV holds Indian-formatted strings. | Excel needs numbers; CSV is for reading. |
| D18 | Charts | Chart geometry converts amounts to JS numbers for drawing only; every displayed amount is the exact string. | No decisions made in the browser. |
| D19 | Disbursed amount | Always the full approved amount; the field is read-only and validated server-side. | As specified. |
| D20 | Customer update | Blank PAN/Aadhaar on edit keeps the stored values; full values are never sent back to the browser. | Avoids round-tripping KYC. |
