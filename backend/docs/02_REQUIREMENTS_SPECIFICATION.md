# 02 — Requirements specification

Scope: the **backend + console** build. Requirement identifiers (`R01`…`R44`) are the
same ones used across the whole product, so they can be read alongside the web build's
documentation and the traceability matrix. Requirements that only exist in the web
build are marked *web only* and are not implemented here.

Legend: **M** mandatory · **S** should have · **C** could have.

---

## 1. Functional requirements

### 1.1 Customer and KYC

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R01 | M | Capture a customer with name, date of birth, mobile, optional email, address, city, state, PIN code. Search by customer code, partial name or mobile prefix. | `CustomerService`, `CustomerDao.search`, console menu `1` |
| R02 | M | Mobile is exactly 10 digits starting 6–9 and globally unique. | `CustomerService.MOBILE`, `chk_customer_mobile`, `uk_customer_mobile` |
| R03 | M | Hold the address and KYC identifiers needed by core banking. | `customer` columns, `KycCrypto`, `PiiMasker` |
| R04 | M | PAN format `ABCDE1234F`, unique when present. Aadhaar twelve digits, first digit 2–9, valid Verhoeff check digit, unique. | `CustomerService`, `Verhoeff`, `chk_customer_pan`, `uk_customer_aadhaar` |
| R05 | M | KYC status is `VERIFIED` when both PAN and Aadhaar pass their format checks, otherwise `PENDING`. | `CustomerService`, `KycStatus` |
| R06 | M | Aadhaar is encrypted at rest; only the last four digits are stored in clear. A full reveal is restricted to credit officers and auditors and is audited. | `KycCrypto` (AES-256-GCM), `CustomerService.revealKyc`, `AuditService.KYC_REVEAL` |
| R07 | M | Mobile, PAN, Aadhaar and email are masked in every list, detail view, CSV, PDF and core-banking record. | `PiiMasker` |
| R08 | S | Editing a customer with blank PAN or Aadhaar keeps the stored values; full values are never echoed back. | `CustomerService.update` |

### 1.2 Application capture

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R09 | M | Create a `DRAFT` application with product, branch, requested amount, tenure in whole months, monthly income, existing monthly obligations, and an optional co-borrower (name **and** relation together). | `ApplicationService.createDraft`, `chk_app_coborrower` |
| R10 | M | Application numbers are gap-free and human-readable: `PL/BR001/2026/000123`. | `SequenceDao`, `ApplicationService.nextApplicationNumber` |
| R11 | M | An application may be edited only while it is `DRAFT`. | `ApplicationService.updateDraft` (guarded `WHERE status='DRAFT'`) |
| R12 | M | One active application per customer per product, where active means `DRAFT`, `UNDER_REVIEW` or `APPROVED`. | service check + `active_key` stored generated column with `UNIQUE` |
| R13 | M | Show application details with the full history timeline and the rules it was judged by. | `HistoryDao`, console `2` → `4` |
| R14 | S | Print the amortisation schedule for an application. | `EmiCalculator.schedule`, console `2` → `6` |

### 1.3 Eligibility and submission

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R15 | M | On submission, calculate EMI and FOIR and evaluate **all** rules in a single transaction. | `ApplicationService.submit`, `EligibilityEngine` |
| R16 | M | Eligible → `UNDER_REVIEW`. Ineligible → `REJECTED` with `rejection_stage = SUBMISSION` and **every** failed rule recorded, not just the first. | `submit`, `eligibility_reasons` JSON |
| R17 | M | EMI uses the standard annuity formula with `BigDecimal` arithmetic and documented rounding. | `EmiCalculator` |
| R18 | M | FOIR must be at or below the product maximum, compared at full precision. | `FoirCalculator`, `Rules.FoirRule` |
| R19 | M | Rules: amount range, tenure range, minimum income, applicant age on the business date, FOIR cap, co-borrower permission. | `service.eligibility.Rules` |
| R20 | M | Store the inputs **and** the rule set used at submission, so a later rule change cannot rewrite history. | `rule_snapshot`, `annual_interest_rate`, `proposed_emi`, `foir_percentage` |

### 1.4 Review, credit approval, disbursement

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R21 | M | A reviewer approves or rejects an `UNDER_REVIEW` application. Rejection requires a reason of at least 10 characters. | `ReviewService` |
| R22 | M | Approval retains the requested amount and tenure (`approved_amount = requested_amount`). | `ReviewService` |
| R23 | M | A separate credit-approval step generates the Application Form PDF and records `credit_approved_by` / `credit_approved_at`. Credit rejection is also possible. | `CreditApprovalService`, `ApplicationFormService` |
| R24 | M | Disbursement happens once, for the full approved amount, with a globally unique reference, inside one transaction, and only after credit approval. | `DisbursementService`, `uk_disbursement_application`, `uk_disbursement_reference` |
| R25 | M | A duplicate reference, a repeated disbursement, or a disbursement of a non-`APPROVED` application must be refused with a clear message. | explicit checks plus constraint-name mapping |
| R26 | M | Produce a confirmation receipt, viewable and saveable as a PDF. | `DisbursementService.receipt`, `PdfWriter` |
| R27 | S | A retried disbursement carrying the same idempotency key returns the original receipt instead of paying twice. | `IdempotencyDao`, `uk_disbursement_idempotency` |

### 1.5 Maker–checker and access control

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R28 | M | Six roles: loan officer, reviewer, credit officer, disbursement officer, auditor, administrator. | `Role`, `app_user_role` |
| R29 | M | The creator or submitter cannot review. The reviewer and the maker cannot give credit approval. The disbursing officer must not have created, reviewed or credit-approved the loan. | `Access.requireNotMaker`, `requireNotReviewerOrMaker`, `requireIndependentDisburser` |
| R30 | M | Every action re-checks the signed-in user's roles in the service layer, so opening a menu is never the same as being allowed to act. | `Access.requireAny` |

### 1.6 Transactions, history and audit

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R31 | M | Explicit transactions with rollback, written by hand — no framework transaction management. | `TransactionManager` |
| R32 | M | Every state change writes an `application_history` row naming the real acting user. | `HistoryDao.insert` in every service |
| R33 | M | A security audit log records sign-in, sign-out, lockouts, password changes, configuration changes, KYC reveals, exports, downloads and manual utility runs, with IP and user agent where available. | `AuditService`, `audit_log` |
| R34 | M | Demonstrate a controlled transaction failure with a full rollback: no status change, no disbursement row, no history row, and a successful retry. | `FaultInjector`, console `9` → `1` |

### 1.7 Background utilities

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R35 | M | Utilities run on a `ScheduledExecutorService`, not a framework scheduler. | `UtilitySchedulerManager` |
| R36 | M | Overdue Review runs daily at a configurable IST time, and re-schedules immediately when the time is changed. | `UtilitySchedulerManager`, `OVERDUE_RUN_TIME` |
| R37 | M | "Run now" executes exactly the same code path, recorded with `trigger_type = MANUAL`. | both call `OverdueReviewUtility.run` |
| R38 | M | A review is overdue when it has waited **more than** the threshold in calendar days (default 2). One alert per application per type. Status is never changed by the utility. | `OverdueReviewUtility`, `uk_alert_app_type` |
| R39 | M | Export a CSV of all pending reviews (UTF-8 BOM, RFC 4180, written to a temp file then atomically moved). | `CsvWriter.writeAtomically` |
| R40 | M | Log every run in `utility_run`; a run blocked by a concurrent run is recorded as `SKIPPED`. | `UtilityRunDao`, `ReentrantLock` + MySQL `GET_LOCK` |
| R41 | M | CoreDataPush moves `DISBURSED` applications into `ng_core_banking` and then to `EXIT`, in two phases, with no missed and no duplicated records on re-run, and exponential backoff on failure. | `CoreDataPushUtility` |
| R42 | M | Reconcile LOS against the core table and report missing, duplicate and amount-mismatched records. | `ReconciliationService`, console `7` → `5` |

### 1.8 Configuration and the business date

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R43 | M | Product rules are configurable, versioned and audited; version 1 is seeded from application configuration. | `product_config`, `ProductConfigService`, `los.yml` |
| R44 | M | A configurable business date drives all business logic; security events and scheduling use the real clock. | `BusinessClock`, `SystemSettingsService` |

### 1.9 Reports

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R45 | M | Six reports defined once as SQL in a single file, with bound parameters only and a whitelist of sort columns. | `sql/reports.sql`, `ReportDao`, `ReportService` |
| R46 | M | The reports must demonstrate joins, aggregation, `GROUP BY`/`HAVING` and `NOT EXISTS`. | R2a/R2b, R3a/R3b, R5, R6 |
| R47 | M | Filters, totals and CSV export with Indian digit grouping and a UTF-8 BOM. | `ReportService.export`, `IndianCurrencyFormatter`, `CsvWriter` |
| R48 | S | Every export is audited. | `AuditService.REPORT_EXPORT` |

### 1.10 Console application

| ID | Priority | Requirement | Implemented by |
|---|:-:|---|---|
| R49 | M | Menu-driven console with sign-in, menus `1`–`9`, `D`, `A`, `P`, `S`, `0`. | `MenuController` |
| R50 | M | Every prompt validates its input and re-asks until the value is valid; `cancel` backs out of any prompt without saving. | `ConsoleIO` |
| R51 | M | Passwords are never echoed. | `ConsoleIO.readPassword` |
| R52 | M | Tabular output with box drawing and Indian digit grouping; ANSI colour with a `--no-color` plain-text fallback. | `TablePrinter`, `ConsoleIO`, `IndianCurrencyFormatter` |
| R53 | S | Multiple console instances can run against one database, one per user. | stateless services, row-level locking |

*Web-only requirements (REST API, SPA screens, CSRF, security headers, Playwright) are
documented in the [web build's requirements specification](../../Mini%20Loan%20Origination%20System/docs/02_REQUIREMENTS_SPECIFICATION.md).*

---

## 2. Non-functional requirements

| ID | Area | Requirement |
|---|---|---|
| N01 | Correctness | All monetary values are `BigDecimal` / `DECIMAL(15,2)`. No binary floating point is used for money, ever. ArchUnit enforces the absence of `double`/`float` fields in the model. |
| N02 | Correctness | FOIR is compared at scale 10 and stored at four decimal places. Rounding in the customer's favour is treated as a defect. |
| N03 | Integrity | Every service-level rule has a database-level backstop (`CHECK`, `UNIQUE`, generated column, foreign key). |
| N04 | Concurrency | Row locks (`SELECT … FOR UPDATE`) plus an optimistic `version` column on every state change; `FOR UPDATE SKIP LOCKED` for queue claiming. Isolation level `READ COMMITTED`. |
| N05 | Idempotency | Repeated disbursement requests, repeated utility runs and repeated core pushes never duplicate data. |
| N06 | Security | BCrypt cost 12; password policy of 10+ characters with upper case, lower case, a digit and a symbol, not containing the user code; forced change at first sign-in; lockout after five failures for fifteen minutes; identical message and timing for unknown user, wrong password, locked and disabled accounts. |
| N07 | Security | Secrets are read only from the environment. No credential is ever committed. |
| N08 | Privacy | KYC values never appear in logs. Request and prompt contents are not logged. |
| N09 | Architecture | Strict layering, enforced by ArchUnit: DAO never imports service, utility or front-end packages; `model` is a leaf; only `BusinessClock` reads the system clock. |
| N10 | Portability | Business logic is pinned to Asia/Kolkata regardless of the host time zone; the JDBC URL pins the session time zone. |
| N11 | Testability | Unit tests for arithmetic and rules, integration tests against a real MySQL 8, ArchUnit for layering, JaCoCo gate at 85% lines on `service` and `dao`. |
| N12 | Operability | Graceful shutdown of the scheduler (`shutdown()` then `awaitTermination(30 s)`); every utility run is recorded with its outcome. |
| N13 | Usability | Indian digit grouping everywhere; amounts accepted as `100000` or `1,00,000`; a list ID may be typed instead of a full application number. |
| N14 | Maintainability | No TODOs, stubs or placeholder text in the shipped source. |

---

## 3. Constraints and assumptions

| # | Constraint |
|---|---|
| C1 | Java 17 or newer is required; the build targets 21 and will not run on 17 or older JREs. |
| C2 | MySQL 8.0.16+ is required, because `CHECK` constraints are only enforced from that version. |
| C3 | No ORM or framework persistence layer may be introduced; this is verified by `ArchitectureTest`. |
| C4 | Disbursement is simulated. `ng_core_banking` stands in for the bank's core system. |
| C5 | A co-borrower is captured as name plus relation only; no second applicant is underwritten. |
| C6 | Demo seed customers store only the last four Aadhaar digits, so a reveal for them reports "not on file". |
| C7 | Utility *scheduling* uses the real IST clock; the business date drives the logic *inside* each run. |

---

## 4. Acceptance criteria

The build is accepted when:

1. A fresh database starts, Flyway creates every table, and the first administrator can
   sign in and create users.
2. One loan can be carried end to end by four different users and reaches `EXIT`, with a
   complete history and a clean reconciliation.
3. Each eligibility rule can be made to fail in isolation, and the rejection names only
   that rule.
4. Maker–checker violations, role violations, duplicate mobile / PAN / Aadhaar, duplicate
   reference, repeat disbursement and invalid transitions are all refused with their own
   error code.
5. A controlled transaction failure leaves no trace and the retry succeeds.
6. All automated tests pass and the coverage gate is met.
7. The fourteen verification scenarios pass on the isolated schema.

See [14_TEST_STRATEGY.md](14_TEST_STRATEGY.md) and [15_TEST_RESULTS.md](15_TEST_RESULTS.md).
