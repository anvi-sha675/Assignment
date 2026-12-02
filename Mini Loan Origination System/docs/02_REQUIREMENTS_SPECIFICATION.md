# 02 — Requirements specification

Scope: the full **web build** (`loan-core` + `loan-web` + `loan-frontend`), which also
contains the console. Requirement identifiers `R01`–`R44` are the ones used in
[TRACEABILITY.md](TRACEABILITY.md), where each is mapped to the code, the screen or
endpoint, and the test cases in [TEST_CASES.md](TEST_CASES.md) that prove it.

Legend: **M** mandatory · **S** should have · **C** could have.

---

## 1. Functional requirements

### 1.1 Customers and KYC

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R01 | M | Capture customers; search by code, partial name or mobile prefix | `CustomerService`, `CustomerDao.search`; Customers page; `GET/POST /customers` |
| R02 | M | Mobile exactly 10 digits starting 6–9, globally unique | `CustomerService.MOBILE`, `uk_customer_mobile`, `chk_customer_mobile`; Zod in the drawer |
| R03 | M | Hold the address and KYC identifiers core banking needs | `customer` columns, `KycCrypto`, `PiiMasker`; Customer 360 |
| R04 | M | PAN format and uniqueness; Aadhaar 12 digits, first digit 2–9, Verhoeff check digit, unique | `CustomerService`, `Verhoeff`, `chk_customer_pan`, `uk_customer_aadhaar` |
| R05 | M | Aadhaar encrypted at rest; only the last four digits displayed; a full reveal restricted and audited | `KycCrypto` (AES-256-GCM), `POST /customers/{id}/kyc-reveal`, `AuditService.KYC_REVEAL` |
| R06 | M | PII masked in lists, detail views, CSV, PDFs and the core-banking record | `PiiMasker`, `format.ts` |
| R07 | S | A blank PAN or Aadhaar on edit keeps the stored value; full values are never sent to the browser | `CustomerService.update` |

### 1.2 Applications

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R08 | M | Create a `DRAFT` with product, branch, amount, whole-month tenure, income, obligations and an optional co-borrower | `ApplicationService.createDraft`; the wizard; `POST /applications` |
| R09 | M | Gap-free, readable application numbers (`PL/BR001/2026/000123`) | `SequenceDao`, `ApplicationService.nextApplicationNumber` |
| R10 | M | Editable only while `DRAFT` | guarded `UPDATE`; `PUT /applications/{id}` |
| R11 | M | One active application per customer per product | service check + `active_key` generated column with `UNIQUE` |
| R12 | M | Show details and the full history | `GET /applications/{id}`, `/history`; detail page tabs |
| R13 | S | Show the amortisation schedule | `EmiCalculator.schedule`; `GET /applications/{id}/schedule`; Schedule tab |
| R14 | S | A live calculator in the wizard that recalculates eligibility, EMI and FOIR as the user types | `POST /calculator/preview`; `NewApplication.tsx` |

### 1.3 Eligibility and submission

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R15 | M | On submission, calculate EMI and FOIR and evaluate **all** rules in one transaction | `ApplicationService.submit`, `EligibilityEngine` |
| R16 | M | Eligible → `UNDER_REVIEW`; ineligible → `REJECTED` with `rejection_stage = SUBMISSION` and **every** failed rule recorded | `submit`, `eligibility_reasons`; the rejection panel |
| R17 | M | EMI by the standard annuity formula, `BigDecimal`, documented rounding | `EmiCalculator` |
| R18 | M | FOIR at or below the product cap, compared at full precision | `FoirCalculator`, `FoirRule`; the FOIR gauge |
| R19 | M | Rules: amount, tenure, minimum income, age on the business date, FOIR, co-borrower permission | `service.eligibility.Rules` |
| R20 | M | Store the inputs **and** the rule set used at submission | `rule_snapshot`, `annual_interest_rate`, `proposed_emi`, `foir_percentage` |

### 1.4 Review, credit approval, disbursement

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R21 | M | Reviewer approve or reject; a rejection needs a reason of at least 10 characters | `ReviewService`; `POST /applications/{id}/review` |
| R22 | M | Approval retains amount and tenure | `approved_amount = requested_amount` |
| R23 | M | A credit-approval stage that generates the Application Form, plus credit rejection | `CreditApprovalService`, `ApplicationFormService`; `POST /credit-approval` |
| R24 | M | Simulated disbursement once, full approved amount, globally unique reference, one transaction | `DisbursementService`, `uk_disbursement_*`; `POST /disburse` |
| R25 | M | Refuse a duplicate reference, a repeated disbursement and a non-`APPROVED` disbursement, with clear errors | explicit checks + constraint mapping → 409 problem+json |
| R26 | M | A confirmation receipt, printable and as a PDF | `GET /receipt`, `/receipt.pdf`; the receipt print view |
| R27 | S | An `Idempotency-Key` header makes a retried disbursement return the original receipt | `IdempotencyDao`, `uk_disbursement_idempotency` |

### 1.5 Workflow and transactions

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R28 | M | A state machine as data (`EnumMap`/`EnumSet`); illegal transitions give 409; `CORE_BANKING_PUSH` and `EXIT` are system-only | `ApplicationStatus` |
| R29 | M | Explicit transactions with rollback, hand-written | `TransactionManager` |
| R30 | M | A history row for every state change, naming the real actor | `HistoryDao` |
| R31 | M | A controlled transaction failure demonstrated end to end | `FaultInjector`; `POST /admin/fault-injection`; Admin screen |
| R32 | M | Guarded updates with a version predicate; 409 on a concurrent change | every status-changing DAO method |

### 1.6 Background utilities

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R33 | M | Utilities on a `ScheduledExecutorService` | `UtilitySchedulerManager` |
| R34 | M | Overdue Review daily at a configurable IST time, re-scheduled on change | `OVERDUE_RUN_TIME`; `PUT /admin/schedule` |
| R35 | M | "Run now" uses the identical code path, recorded as `MANUAL` | `POST /utilities/overdue/run`, `/core-push/run` |
| R36 | M | Overdue when waiting **more than** the threshold in calendar days; one alert per application; status never changed | `OverdueReviewUtility`, `uk_alert_app_type` |
| R37 | M | A CSV of pending reviews (UTF-8 BOM, RFC 4180, temp file then atomic move) | `CsvWriter.writeAtomically`; `GET /utilities/exports` |
| R38 | M | Every run logged in `utility_run`; a blocked run recorded as `SKIPPED` | `UtilityRunDao`, `ReentrantLock` + `GET_LOCK` |
| R39 | M | CoreDataPush to `ng_core_banking` then `EXIT`, two-phase, no missed and no duplicate records on re-run, exponential backoff | `CoreDataPushUtility` |
| R40 | M | Reconciliation reporting missing, duplicate and amount-mismatched records | `ReconciliationService`; `GET /core-banking/reconciliation` |

### 1.7 Configuration, reports, documentation

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R41 | M | Product rules configurable, versioned and audited; version 1 seeded from application config | `product_config`, `ProductConfigService`; Admin → Product rules with a diff view |
| R42 | M | A configurable business date driving business logic; security events on the real clock | `BusinessClock`; top-bar badge; `PUT/DELETE /admin/business-date` |
| R43 | M | Six reports from one SQL file, bound parameters, whitelisted sort, joins, aggregation, `HAVING`, `NOT EXISTS` | `sql/reports.sql`, `ReportDao`, `ReportService`; Reports page |
| R44 | M | Filters, totals, charts, CSV / XLSX / print export, a View SQL drawer, and audited exports | `ReportService.export`; Reports page |

### 1.8 REST API

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R45 | M | All operations under `/api/v1`, JSON, with an OpenAPI document | `web.controller`; [10_OPENAPI_SPECIFICATION.yaml](10_OPENAPI_SPECIFICATION.yaml) |
| R46 | M | Errors as RFC 7807 `application/problem+json` with `type`, `title`, `status`, `detail`, `code`, `errors[]`, `details` and `traceId` | `GlobalExceptionHandler` |
| R47 | M | Money as JSON **strings**, never numbers | `JacksonConfig` |
| R48 | M | Swagger UI available outside the production profile, disabled in it | `springdoc` config |
| R49 | S | Actuator health (database and utilities), info and metrics | `ObservabilityConfig` |
| R50 | S | A trace id on every response and in every log line | `TraceIdFilter` |

### 1.9 Security (web)

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R51 | M | Session authentication; only sign-in, CSRF, config and health are public | `SecurityConfig` |
| R52 | M | `HttpOnly`, `SameSite=Strict` session cookie, `Secure` in production, session id rotated at sign-in | `application.yml`, `SecurityConfig` |
| R53 | M | CSRF cookie-to-header (`XSRF-TOKEN` → `X-XSRF-TOKEN`) on every state-changing call | `SecurityConfig.SpaCsrfTokenRequestHandler` |
| R54 | M | A strict CSP without inline scripts, plus HSTS, nosniff, `Referrer-Policy`, `frame-ancestors 'none'` and `Permissions-Policy` | `SecurityConfig` |
| R55 | M | Per-IP sign-in rate limiting | `LoginRateLimiter` |
| R56 | M | Sessions re-validated on **every** request; disabling a user, changing roles or resetting a password ends their sessions at once | `SessionValidationFilter` |
| R57 | M | Idle timeout 15 minutes with a UI warning at 13; absolute limit 8 hours | `auth.tsx`, `SessionValidationFilter` |
| R58 | M | Authorisation enforced three times: URL rules, `@PreAuthorize`, service layer | `SecurityConfig`, controllers, `Access` |
| R59 | M | Path-traversal-safe downloads: by id, or a whitelisted file name | `UtilityController.download` |
| R60 | M | No account enumeration; identical message and timing | `UserService`, `AuthController` |

### 1.10 User interface

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R61 | M | A sign-in page, dashboard, customers and Customer 360, a four-step wizard, application detail with a tracker and seven tabs, three queues, receipt, core banking, reports, utilities, administration, audit log, Verification Center | `src/pages/` |
| R62 | M | Role-aware navigation; a forbidden route renders a "forbidden" page rather than a blank screen | `App.tsx` `RequireAuth`, `Layout.tsx` `NAV` |
| R63 | M | Self-hosted fonts and no stock UI kit, so the CSP can stay strict; CSS Modules over design tokens | `styles/tokens.css`, `*.module.css` |
| R64 | M | Indian digit grouping everywhere; the browser formats strings and never computes on money | `format.ts` |
| R65 | S | Skeletons, empty states, error states, pagination, sorting, URL-synced filters, inline server field errors, toasts with `aria-live`, a Ctrl/⌘+K command palette, keyboard shortcuts, print stylesheets | `components/`, `pages/` |
| R66 | S | A public landing page at `/` for a signed-out visitor, which becomes the console once signed in | `Landing.tsx`, `App.tsx` |
| R67 | M | **No public sign-up** — accounts are created by an administrator | `SignUp.tsx` explains this; there is no registration endpoint |
| R68 | C | Dark theme | **not built** — optional in the brief |

### 1.11 Verification and documentation

| ID | Pri | Requirement | Where |
|---|:-:|---|---|
| R69 | M | Fourteen verification scenarios on an isolated schema, runnable from the UI, writing HTML evidence | `VerificationRunner`; `/verification` |
| R70 | M | A design document, ER diagram, test-case document, traceability matrix, OpenAPI document and a presentation | this folder |
| R71 | M | A console application over the same core | `loan-console`; [`../../backend/docs/10_CLI_USER_GUIDE.md`](../../backend/docs/10_CLI_USER_GUIDE.md) |

---

## 2. Non-functional requirements

| ID | Area | Requirement |
|---|---|---|
| N01 | Correctness | Money is `BigDecimal` / `DECIMAL(15,2)` / JSON strings. No binary floating point for money anywhere, enforced by ArchUnit for the model and by `format.ts` (string and `BigInt` arithmetic) in the browser |
| N02 | Correctness | FOIR compared at scale 10, stored at four decimals. `50.0000333%` fails a 50% cap |
| N03 | Correctness | Strict parsing: a JSON tenure of `12.5` is a 400, never truncated |
| N04 | Integrity | Every service rule has a database backstop (`CHECK`, `UNIQUE`, generated column, foreign key) |
| N05 | Concurrency | Row locks plus an optimistic `version` on every state change; `FOR UPDATE SKIP LOCKED` for queue claiming; `READ COMMITTED` |
| N06 | Idempotency | Repeated disbursement requests, utility runs and core pushes never duplicate data |
| N07 | Security | BCrypt cost 12; a 10+ character policy with mixed case, a digit and a symbol, not containing the user code; forced first change; lockout 5 / 15 minutes |
| N08 | Security | Secrets only from the environment; `KYC_ENC_KEY` mandatory in production |
| N09 | Privacy | KYC never in logs; request bodies never logged |
| N10 | Architecture | Strict layering enforced by ArchUnit; only `BusinessClock` reads the clock; no persistence framework |
| N11 | Portability | Business logic pinned to Asia/Kolkata; the JDBC URL pins the session time zone; Jackson pins the JSON time zone |
| N12 | Performance | Indexed queues and reports; paginated lists; HTTP compression; immutable, year-cached static assets |
| N13 | Testability | Unit, integration on real MySQL, MockMvc security, ArchUnit, Vitest, Playwright; JaCoCo gate at 85% lines on `service` and `dao` |
| N14 | Operability | Graceful shutdown of the executors and the HTTP server; Actuator health, info and metrics; structured ECS JSON logs in production |
| N15 | Accessibility | WCAG AA contrast by computed ratio; `aria-live` toasts; keyboard navigation; labelled controls |
| N16 | Maintainability | No TODOs, stubs or placeholder text; ESLint `no-console: error`; `npm run lint` with `--max-warnings 0` |

---

## 3. Constraints and assumptions

| # | Constraint |
|---|---|
| C1 | Java 17 or newer is required; the build targets 21 |
| C2 | MySQL 8.0.16+ is required — `CHECK` constraints are only enforced from that version |
| C3 | No ORM or framework persistence may be introduced; `ArchitectureTest` enforces it |
| C4 | Spring Boot is used for HTTP, DI and security only; no Spring persistence or transaction management |
| C5 | Node 22 LTS is needed only for front-end development; the packaged jar needs neither Node nor a separate web server |
| C6 | Disbursement is simulated; `ng_core_banking` stands in for the core system |
| C7 | A co-borrower is name plus relation only |
| C8 | Utility *scheduling* uses the real IST clock; the business date drives the logic inside each run |
| C9 | The Playwright run mutates demo data and overwrites the screenshots in `docs/evidence/` |

---

## 4. Acceptance criteria

1. One jar starts, Flyway creates the schema, and the first administrator can sign in at
   `http://localhost:8080` and create users.
2. A loan is carried end to end in the browser by five roles and reaches `EXIT`, with a
   complete history and a clean reconciliation.
3. Each eligibility rule can be made to fail in isolation and the rejection panel names only
   that rule.
4. Maker–checker, role, duplicate, idempotency and invalid-transition failures each return
   their own code as `application/problem+json`.
5. A controlled transaction failure leaves no trace and the retry succeeds.
6. Every automated suite passes and the coverage gate is met.
7. The fourteen verification scenarios pass from the browser on the isolated schema.
8. Data survives a restart of the application.

See [16_TEST_STRATEGY.md](16_TEST_STRATEGY.md), [17_TEST_RESULTS.md](17_TEST_RESULTS.md)
and [TRACEABILITY.md](TRACEABILITY.md).
