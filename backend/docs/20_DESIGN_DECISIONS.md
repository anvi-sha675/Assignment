# 20 — Design decisions

Decisions that shaped the backend + console build, each with the alternative that was
rejected and why. Decisions `D1`–`D20` keep the numbering used in
[DESIGN.md](DESIGN.md) so the two can be read together.

---

## 1. Architecture

### A1 — A framework-free core

**Decision.** `loan-core` has no framework. Objects are wired by hand in `CoreContext`.
The Spring Boot parent POM is used only for dependency version management; there is no
container, no component scan and no annotation-driven behaviour in this build.

**Rejected.** A Spring context in the console too, for consistency with the web module.

**Why.** The business rules are the deliverable. Keeping them framework-free means the same
classes can be driven by a console, an HTTP layer, a scheduler or a test with no change, and
the object graph and startup order are readable in one file. It also makes the ArchUnit rule
"no framework persistence anywhere" meaningful rather than aspirational.

### A2 — Plain JDBC, no ORM

**Decision.** Hand-written DAOs over `PreparedStatement`, with an own `RowMapper` and
`TransactionManager`. No JPA, Hibernate, Spring Data, jOOQ or MyBatis. `ArchitectureTest`
fails the build if one is introduced.

**Rejected.** JPA with Spring Data repositories.

**Why.** It is a hard project constraint, and the design leans on things an ORM hides or
fights: guarded updates with a version predicate, `FOR UPDATE SKIP LOCKED`,
`ON DUPLICATE KEY UPDATE` with `useAffectedRows`, stored generated columns, and
`GET_LOCK`. Writing the SQL makes the locking and the transaction boundaries visible,
which is the point.

### A3 — Services are the only entry point

**Decision.** The console never calls a DAO. Every path goes through a service.

**Why.** Authorisation, maker–checker, transaction boundaries and history writes all live
in the service layer. If a front end could reach a DAO, every one of those guarantees would
become optional.

### A4 — Explicit transactions

**Decision.** `TransactionManager.inTransaction` does `setAutoCommit(false)` → work →
`commit()`, with `rollback()` on any exception, plus after-commit and after-rollback hooks.
The boundary is always a service method.

**Rejected.** Declarative transaction management.

**Why.** The requirement is to *demonstrate* explicit transaction control with rollback. An
annotation would hide exactly what has to be shown. The hooks also solve a real problem:
the Application Form PDF is moved into place only after the database agrees the document
row exists, and deleted if it does not.

### A5 — `READ COMMITTED` isolation

**Decision.** Set on the pool.

**Why.** It avoids gap locking on range reads, and a transaction that waits for a row lock
re-reads the committed row once it acquires it — which is the behaviour the guarded updates
rely on. (`D14`)

---

## 2. Correctness

### C1 — `BigDecimal` everywhere, never `double`

**Decision.** All money is `BigDecimal` in Java and `DECIMAL(15,2)` in MySQL. ArchUnit fails
the build on a `double` or `float` field in `model`.

**Why.** Binary floating point cannot represent `0.01`. In a lending system that is not a
rounding curiosity, it is lost rupees in a signed contract.

### C2 — Documented rounding (`D4`)

**Decision.** Intermediates in `MathContext.DECIMAL128` (34 digits, `HALF_EVEN`); EMI and
all money `HALF_UP` to two decimal places; schedule interest `HALF_UP` with the **last**
instalment absorbing the residue so the closing balance is exactly `0.00`.

**Why.** Standard banking practice, and reproducible — the same inputs always produce the
same figure, which is what makes the worked example assertable.

### C3 — FOIR compared at full precision (`D3`)

**Decision.** FOIR is computed and compared at scale 10, stored at four decimals, and
displayed at two — widening to as many as seven when two would hide the outcome.

**Rejected.** Round to two decimals and then compare.

**Why.** `50.0000333%` must fail a 50% cap. Rounding first would pass it, and "we rounded in
the customer's favour" is a genuine audit finding. The widening display exists because a row
reading *50.00% — FAIL* is unexplainable to the person it was refused to.

### C4 — Strict parsing (`D9`, and the tenure rule)

**Decision.** `12.5` as a tenure is **refused**, not truncated. So are `12a`, `-12` and
`abc` as an amount. Mobile numbers must be exactly ten digits starting 6–9.

**Why.** Silently reinterpreting a customer's input is how incorrect contracts get written.
Refusing is noisy at the prompt and correct in the ledger.

### C5 — Rule snapshotting (`D22`)

**Decision.** The complete rule version used to judge an application is copied into
`rule_snapshot`, along with the rate, the EMI and the FOIR, rather than referenced from
`product_config`.

**Rejected.** A foreign key to the `product_config` row.

**Why.** A foreign key would be enough to find the row, but copying is what makes reports,
the Application Form and the audit trail truthful about the past even as the rules evolve —
and it keeps the application readable without a join.

---

## 3. Data model

### M1 — "One active application" as a generated column (`D11`)

**Decision.** A stored generated column `active_key` with a unique index, in addition to the
service-level check.

**Rejected.** A service check alone, or a trigger.

**Why.** A service check has a race window; two concurrent transactions can both pass it.
The unique index closes the window in the database, where no caller can bypass it. Because
`UNIQUE` ignores `NULL`, the key simply disappears when the application leaves an active
status, so no cleanup logic is needed.

### M2 — A locked sequence table, never `MAX(id) + 1`

**Decision.** `sequence_counter`, read `FOR UPDATE` and incremented in the same transaction.

**Why.** `MAX(id)+1` duplicates under concurrency. Auto-increment would be safe but would
not produce the gap-free, human-readable, branch-and-year-scoped numbers the business
format requires.

### M3 — Three columns for Aadhaar (`D8`, `D10`)

**Decision.** `aadhaar_enc` (AES-256-GCM ciphertext), `aadhaar_hash` (HMAC fingerprint,
unique) and `aadhaar_last4` (the only part displayed).

**Rejected.** Deterministic encryption so the ciphertext could be indexed.

**Why.** Deterministic encryption leaks equality and is weaker. GCM is correct but
unsearchable, so a separate fingerprint restores uniqueness without ever decrypting.
Validation (12 digits, first digit 2–9, Verhoeff check digit) happens before encryption, so
typos are caught at capture.

### M4 — `VARCHAR` + `CHECK` instead of MySQL `ENUM`

**Decision.** Enumerated columns are `VARCHAR` with a `CHECK` listing the allowed values.

**Why.** Adding a value is a normal migration rather than a table rebuild, and the allowed
set is visible in the DDL next to everything else.

### M5 — Append-only trails

**Decision.** `application_history`, `audit_log`, `utility_run`, `idempotency_record` and
`product_config` are never updated or deleted by the application.

**Why.** Correcting a mistake by adding a row keeps the record of the mistake. That is what
makes the trail usable as evidence.

---

## 4. Workflow

### W1 — Credit approval does not change the status (`D1`)

**Decision.** Credit approval is a distinct, audited action on the `APPROVED` status: it
sets `credit_approved_by` / `credit_approved_at` and generates the Application Form, without
introducing an eighth status. `APPROVED` is **displayed** as *Credit Approval*.

**Rejected.** A separate `CREDIT_APPROVED` status.

**Why.** It keeps the mandated seven statuses while still giving credit approval its own
queue, its own actor column and its own maker–checker test. Disbursement then requires
`credit_approved_at` to be non-null.

### W2 — An ineligible submission is one history row (`D2`)

**Decision.** `DRAFT` → `REJECTED` in a single `SUBMIT` row with
`rejection_stage = SUBMISSION` and remarks listing **every** failed rule.

**Rejected.** `DRAFT` → `UNDER_REVIEW` → `REJECTED`, two rows.

**Why.** Nobody ever acted on that intermediate state, so recording it would be fiction. One
atomic row is both honest and simpler to read.

### W3 — All rule failures are reported together

**Decision.** The eligibility engine evaluates every rule; it never short-circuits.

**Why.** Telling an applicant one problem at a time wastes a visit. It also makes each
rejection fully explainable from the stored `eligibility_reasons`.

### W4 — The last two transitions are system-only

**Decision.** `CORE_BANKING_PUSH` and `EXIT` are reachable only by the actor
`SYSTEM:CORE_DATA_PUSH`; `assertTransition` refuses every human actor.

**Why.** Booking into core banking is a machine activity with verification and retry. A
human "marking it done" would be exactly the failure mode reconciliation exists to detect.

### W5 — Two-phase core push with a durable claim

**Decision.** Claim a batch and commit; then push each record in its own transaction with an
idempotent insert, a verification read, and exponential backoff on failure.

**Rejected.** A single transaction per cycle.

**Why.** A single transaction would lose the whole batch on one failure and could not
recover from a crash. Committing the claim first makes the work durable; the per-record
transaction stops one bad record blocking the queue; the verification read means `EXIT`
never lies.

### W6 — Idempotency on disbursement (`D7`)

**Decision.** An optional idempotency key, recorded with a request hash. The same key with
the same request returns the original receipt; the same key with a different request is
refused.

**Why.** A retried payment instruction must never pay twice. The request hash prevents a key
being reused for a different payment.

### W7 — "More than 2 days" is calendar days (`D5`)

**Decision.** `daysWaiting = DAYS.between(submitted date, business date)`; overdue when
`> threshold`. Two days is "due today", three is overdue.

**Why.** The literal reading of the brief, and the one that matches its worked 23 October /
26 October example. Working days would need a holiday calendar that is out of scope.

### W8 — The disbursed amount is always the full approved amount (`D19`)

**Decision.** The field is displayed but not editable, and the equality is re-checked
server-side.

**Why.** Specified, and it removes a whole class of reconciliation mismatch.

---

## 5. Security

### S1 — Maker–checker on the person, not the role

**Decision.** `Access` compares the acting user code against `created_by`, `submitted_by`,
`reviewer_code` and `credit_approved_by`.

**Why.** Role-based separation alone is defeated by one person holding two roles, which is
common in a small branch. Comparing people means a user with both `LOAN_OFFICER` and
`REVIEWER` can still only review *other people's* applications.

### S2 — Identical sign-in failure in message and timing

**Decision.** Unknown user, wrong password, locked and disabled all return the same message
in the same time. The real reason goes only to `audit_log`.

**Why.** Anything else is an account-enumeration oracle. The administrator loses nothing,
because the audit log records everything.

### S3 — Authorisation in the service layer, not the menu

**Decision.** Any role may open any menu; the action checks the role and reports
`FORBIDDEN_ROLE`.

**Rejected.** Hiding menu entries by role.

**Why.** Hiding is presentation, not security — and in the full product the same services
sit behind an HTTP API where nothing is hidden. Putting the check in one place means the
console and the API cannot drift apart. The menus also stay predictable, which matters for
a keyboard-driven tool.

### S4 — Two clocks (`D13`)

**Decision.** Business timestamps come from the business date; security timestamps, lockout
expiry and scheduling use the real clock.

**Why.** An administrator must be able to move the business date to demonstrate ageing
without back-dating the security trail.

### S5 — Secrets only from the environment

**Decision.** `DB_PASSWORD`, `KYC_ENC_KEY`, `ADMIN_BOOTSTRAP_PASSWORD` and
`DEMO_USER_PASSWORD` are read only from the environment. No user and no rule set is seeded
in SQL (`D12`, `D16`).

**Why.** It keeps every credential out of the repository, including out of migration files,
and it makes the bootstrap path explicit rather than magical.

---

## 6. Reporting and output

### R1 — Reports are SQL in a file, not Java

**Decision.** `sql/reports.sql`, split on `-- @REPORT` markers with `@TITLE`, `@PARAMS`,
`@SORT` and `@DEFAULT_SORT` metadata, loaded by `ReportDao`.

**Why.** A report is a query. Keeping the queries in one reviewable file means adding one is
a SQL change rather than a code change, and the SQL that produced a number can be shown to
the person reading it.

### R2 — Bound parameters and a sort whitelist

**Decision.** Optional filters use `(? IS NULL OR col = ?)` and bind twice; sort tokens map
to fixed column expressions through the `@SORT` whitelist.

**Why.** One statement serves "filtered" and "all" with no string building anywhere, which
leaves no injection surface even in the most dynamic part of the system.

### R3 — Indian digit grouping everywhere (`D17`)

**Decision.** `1,00,000.00` in the console, CSV, PDFs and reports. CSV carries formatted
**strings** with a UTF-8 BOM; XLSX carries **numbers** with an Indian number format.

**Why.** It is the convention of the domain. The CSV/XLSX split is deliberate: a CSV is read,
a spreadsheet is computed on.

### R4 — Atomic file writes, transactionally coupled

**Decision.** PDFs and CSVs are written to a temporary file and moved atomically. The
Application Form is moved by a post-commit hook and deleted by a post-rollback hook.

**Why.** A crash must never leave a half-written document, and a document row must never
point at a file that does not exist — or the reverse.

---

## 7. Console

### N1 — Validate at the prompt **and** in the service

**Decision.** `ConsoleIO` validates and re-asks per field; the service re-validates
everything.

**Why.** The prompt layer is for usability and cannot be the contract, because the same
services are called by the scheduler and by the REST layer. Duplication here is the correct
trade.

### N2 — `cancel` at every prompt

**Decision.** Typing `cancel` abandons the action with nothing saved.

**Why.** A keyboard-driven operator who notices a mistake halfway through a ten-field form
needs a way out that is not "finish it wrongly" or "kill the process".

### N3 — ANSI colour with a plain fallback

**Decision.** Colour carries state (green, amber, red), and `--no-color` removes it while
the words still carry the same information.

**Why.** Logs, pipes and some terminals render escape sequences as noise. Colour must be an
enhancement, never the only channel.

### N4 — `--no-utilities`

**Decision.** A flag to start an instance without the scheduler.

**Why.** Several operators share one database. One instance should own the background work;
the rest should not poll.

---

## 8. Assumptions

| # | Assumption | Consequence if wrong |
|---|---|---|
| 1 | Disbursement is simulated; `ng_core_banking` stands in for the bank's core system | A real integration would replace `CoreDataPushUtility`, keeping the two-phase pattern |
| 2 | A co-borrower is name plus relation only (`D6`) | Underwriting a second applicant would need its own income, KYC and rules |
| 3 | Branch is chosen by the operator, not derived from their posting | A stricter rule would constrain the branch to `app_user.branch_code` |
| 4 | One currency (INR) | Multi-currency would touch every money column and the formatter |
| 5 | Calendar days for ageing (`D5`) | Working days would need a holiday calendar |
| 6 | The whole requested amount is approved; there is no counter-offer | A reduced sanction would need an approved amount independent of the requested amount, which the schema already allows |
| 7 | Operators are trusted colleagues under maker–checker, not adversaries | A hostile-insider model would need field-level encryption and off-host log shipping |

---

## 9. Decisions deliberately deferred

| # | Not done | Why, and what it would take |
|---|---|---|
| 1 | Key rotation for `KYC_ENC_KEY` | Out of scope. It needs a key-id column and a background re-encryption job |
| 2 | Off-host audit log shipping | The log is append-only by application convention; preventing a DBA from editing it requires shipping it elsewhere |
| 3 | Partial or staged disbursement | Not required. The schema would mostly allow it; the unique key on `disbursement.application_id` would have to go |
| 4 | Document upload | Out of scope. Only generated documents are stored |
| 5 | A non-interactive utility runner for this build | The web module of the full product is already a proper long-running service; duplicating it here would be redundant |

Related: [03_SYSTEM_ARCHITECTURE.md](03_SYSTEM_ARCHITECTURE.md) · [08_BUSINESS_LOGIC.md](08_BUSINESS_LOGIC.md) · [DESIGN.md](DESIGN.md) · [../../docs/PROJECT_COMPARISON.md](../../docs/PROJECT_COMPARISON.md)
