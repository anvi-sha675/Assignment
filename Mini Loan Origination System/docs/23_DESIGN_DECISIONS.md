# 23 — Design decisions

Decisions that shaped the web build, each with the alternative that was rejected and why.
`D1`–`D20` keep the numbering used in [DESIGN.md](DESIGN.md) so the two can be read
together.

---

## 1. Architecture

### A1 — Spring Boot for HTTP, DI and security only

**Decision.** `loan-core` is framework-free and built by hand in `CoreContext`. `CoreBeans`
in `loan-web` publishes those *same instances* as Spring beans. No Spring persistence, no
Spring transaction management, no component scanning in the domain.

**Rejected.** A conventional Spring application with `@Service`, `@Repository` and
`@Transactional` throughout.

**Why.** It makes "the console and the API share one brain" literally true: both call the
identical objects. The domain can be unit-tested without a context, and the "no persistence
framework" rule stays enforceable by ArchUnit rather than by convention.

### A2 — Plain JDBC, no ORM

**Decision.** Hand-written DAOs over `PreparedStatement`, with an own `RowMapper` and
`TransactionManager`. `ArchitectureTest` fails the build if any persistence framework is
introduced.

**Why.** It is a hard project constraint, and the design leans on things an ORM hides or
fights: guarded updates with a version predicate, `FOR UPDATE SKIP LOCKED`,
`ON DUPLICATE KEY UPDATE` with `useAffectedRows`, stored generated columns, `GET_LOCK`.
Writing the SQL makes the locking and the transaction boundaries visible, which is the point.

### A3 — One jar serving the API and the SPA

**Decision.** The built front end is packaged as `classpath:/static`; `SpaForwardFilter`
forwards unknown non-API paths to `index.html`.

**Rejected.** A separate static host or CDN for the SPA.

**Why.** No CORS to configure, no second deployment unit, no proxy rewriting for client
routes, one artefact to version — and the UI and the API it was built against can never be
out of step.

### A4 — Thin controllers

**Decision.** A controller validates, resolves the current user, calls **one** domain
service, and maps the result. Any logic in a controller is a design error.

**Why.** It is the only way the console and the API can be guaranteed to behave the same. A
rule implemented in a controller would not exist for the console.

### A5 — Explicit transactions, never `@Transactional`

**Decision.** `TransactionManager.inTransaction` at the service layer, with after-commit and
after-rollback hooks.

**Why.** The requirement is to *demonstrate* explicit transaction control with rollback, and
an annotation hides exactly what has to be shown. The hooks also solve a real problem: the
Application Form PDF is moved into place only after the database agrees the document row
exists, and deleted if it does not.

### A6 — `READ COMMITTED`

**Decision.** Set on the pool. (`D14`)

**Why.** It avoids gap locking on range reads, and a transaction that waits for a row lock
re-reads the committed row once it acquires it — the behaviour the guarded updates rely on.

---

## 2. Correctness

### C1 — `BigDecimal` in Java, `DECIMAL(15,2)` in MySQL, **strings** in JSON

**Decision.** Money is never a JSON number. `JacksonConfig` serialises `BigDecimal` as a
string; the browser formats it and does the little arithmetic it needs with `BigInt` on
minor units; a JS `Number` is used **only** for chart geometry, where the value drives
pixels and not a decision. (`D18`)

**Rejected.** JSON numbers, with care taken in the browser.

**Why.** A JSON number becomes an IEEE-754 double in JavaScript. "We will be careful" is not
a control; making the wrong thing impossible is. ArchUnit also fails the build on a `double`
or `float` field in the model.

### C2 — Documented rounding (`D4`)

**Decision.** Intermediates in `MathContext.DECIMAL128` (34 digits, `HALF_EVEN`); EMI and
money `HALF_UP` to two decimals; schedule interest `HALF_UP` with the **last** instalment
absorbing the residue so the closing balance is exactly `0.00`.

**Why.** Standard banking practice, and reproducible — which is what makes the worked
example assertable in a test.

### C3 — FOIR compared at full precision (`D3`)

**Decision.** Computed and compared at scale 10, stored at four decimals, displayed at two —
widening to as many as seven when two would hide the outcome.

**Rejected.** Round to two decimals, then compare.

**Why.** `50.0000333%` must fail a 50% cap; rounding first would pass it, and rounding in
the customer's favour is a genuine audit finding. The widening display exists because a row
reading *50.00% — FAIL* is unexplainable to the applicant it was refused to.

### C4 — Strict parsing (`D9`)

**Decision.** A JSON tenure of `12.5` is a **400**, not a truncated 12. So are `12a`, `-12`
and a non-numeric amount. Mobile numbers must be exactly ten digits starting 6–9.

**Why.** Silently reinterpreting a customer's input is how incorrect contracts get written.
Refusing is noisy at the form and correct in the ledger.

### C5 — One formatter, two languages, one test suite

**Decision.** `IndianCurrencyFormatter` (Java) and `format.ts` (TypeScript) are tested
against the **same** cases.

**Why.** Two implementations of a format will drift unless something stops them. A shared
set of cases is that something.

### C6 — Rule snapshotting (`D22`)

**Decision.** The complete rule version used to judge an application is **copied** into
`rule_snapshot` rather than referenced.

**Rejected.** A foreign key to the `product_config` row.

**Why.** A key would be enough to find the row, but copying is what lets the Assessment tab,
the Application Form and every report stay truthful about the past as rules evolve — without
a join.

---

## 3. Data model

### M1 — "One active application" as a generated column (`D11`)

**Decision.** A stored generated `active_key` with a unique index, in addition to the service
check.

**Rejected.** A service check alone, or a trigger.

**Why.** A service check has a race window; two concurrent requests can both pass it. The
unique index closes it in the database, where no caller can bypass it. Because `UNIQUE`
ignores `NULL`, the key disappears when the application leaves an active status, so there is
no cleanup logic.

### M2 — A locked sequence table, never `MAX(id) + 1`

**Decision.** `sequence_counter`, read `FOR UPDATE` and incremented in the same transaction.

**Why.** `MAX(id)+1` duplicates under concurrency. Auto-increment would be safe but could
not produce the gap-free, branch-and-year-scoped numbers the business format requires.

### M3 — Three columns for Aadhaar (`D8`, `D10`)

**Decision.** `aadhaar_enc` (AES-256-GCM), `aadhaar_hash` (HMAC fingerprint, unique),
`aadhaar_last4` (the only part displayed).

**Rejected.** Deterministic encryption so the ciphertext could be indexed.

**Why.** Deterministic encryption leaks equality and is weaker. GCM is correct but
unsearchable, so a separate fingerprint restores uniqueness without ever decrypting.
Validation (12 digits, first digit 2–9, Verhoeff) happens before encryption, so typos are
caught at capture.

### M4 — `VARCHAR` + `CHECK` instead of MySQL `ENUM`

**Why.** Adding a value is a normal migration rather than a table rebuild, and the allowed
set is visible in the DDL next to everything else.

### M5 — Append-only trails

**Decision.** `application_history`, `audit_log`, `utility_run`, `idempotency_record` and
`product_config` are never updated or deleted by the application.

**Why.** Correcting a mistake by adding a row keeps the record of the mistake, which is what
makes the trail usable as evidence.

---

## 4. Workflow

### W1 — Credit approval does not change the status (`D1`)

**Decision.** Credit approval is a distinct, audited action on the `APPROVED` status: it sets
`credit_approved_by` / `credit_approved_at` and generates the Application Form without
introducing an eighth status. `APPROVED` is **displayed** as *Credit Approval*; the label is
defined once in the domain, by `ApplicationStatus.label()`, and the API sends it as
`statusLabel` on application views.

**Rejected.** A separate `CREDIT_APPROVED` status.

**Why.** It keeps the mandated seven statuses while giving credit approval its own queue, its
own actor column and its own maker–checker test. Disbursement then requires
`credit_approved_at` to be non-null.

### W2 — An ineligible submission is one history row (`D2`)

**Decision.** `DRAFT` → `REJECTED` in a single `SUBMIT` row with
`rejection_stage = SUBMISSION` and remarks listing **every** failed rule.

**Rejected.** `DRAFT` → `UNDER_REVIEW` → `REJECTED`.

**Why.** Nobody acted on that intermediate state, so recording it would be fiction.

### W3 — All rule failures reported together

**Decision.** The engine never short-circuits, and `POST /submit` returns every `RuleCheck`
with its expected and actual value.

**Why.** Telling an applicant one problem at a time wastes a visit. It also makes each
rejection fully explainable from `eligibility_reasons`, months later.

### W4 — A live calculator that persists nothing

**Decision.** `POST /calculator/preview` runs the **same** `EligibilityEngine` and writes
nothing, so the wizard can recalculate as the user types.

**Rejected.** Reimplementing the rules in TypeScript for instant feedback.

**Why.** Two implementations of the rules would drift, and the one the customer saw would be
the wrong one. One engine, one answer.

### W5 — The last two transitions are system-only

**Decision.** `CORE_BANKING_PUSH` and `EXIT` are reachable only by the actor
`SYSTEM:CORE_DATA_PUSH`.

**Why.** Booking into core banking is a machine activity with verification and retry. A human
"marking it done" is exactly the failure mode reconciliation exists to detect.

### W6 — Two-phase core push with a durable claim

**Decision.** Claim a batch and commit; then push each record in its own transaction with an
idempotent insert, a verification read, and exponential backoff.

**Rejected.** One transaction per cycle.

**Why.** One transaction loses the whole batch on a single failure and cannot recover from a
crash. Committing the claim first makes the work durable; the per-record transaction stops
one bad record blocking the queue; the verification read means `EXIT` never lies.

### W7 — Idempotency on disbursement (`D7`)

**Decision.** An `Idempotency-Key` header, recorded with a request hash. The same key with
the same request returns the original receipt; with a different request it is refused. The
SPA generates a UUID per attempt.

**Why.** A double-click, a flaky connection or a browser retry must never pay twice. The
request hash prevents a key being reused for a different payment.

### W8 — "More than 2 days" is calendar days (`D5`)

**Decision.** `DAYS.between(submitted date, business date) > threshold`. Two days is "due
today", three is overdue.

**Why.** The literal reading of the brief and the one that matches its worked 23 / 26 October
example. Working days would need a holiday calendar, which is out of scope.

### W9 — The disbursed amount is always the full approved amount (`D19`)

**Decision.** The field is read-only in the UI and the equality is re-checked server-side.

**Why.** Specified, and it removes a whole class of reconciliation mismatch.

---

## 5. Security

### S1 — Session cookie, not a JWT

**Decision.** A server-side session with an `HttpOnly`, `SameSite=Strict` cookie; no token in
local storage.

**Rejected.** JWTs with a refresh token.

**Why.** **Instant revocation** decides it: disabling a user or changing their roles must stop
them at their next click, which a self-contained token cannot do without a blocklist that
re-introduces the server-side state a JWT was meant to avoid. The cookie is also unreadable
by JavaScript, so an XSS cannot exfiltrate the credential.

### S2 — Authorisation three times over

**Decision.** URL rules, `@PreAuthorize`, and the service layer, all expressing the same
matrix.

**Why.** The URL rule rejects before the body is parsed; the annotation documents the method;
the service is authoritative because it is also the console's and the scheduler's path — and
it is the **only** layer that can evaluate maker–checker, because only it has loaded the
application. The UI's filtered navigation is usability, not security.

### S3 — Maker–checker on the person, not the role

**Decision.** `Access` compares the acting user code against `created_by`, `submitted_by`,
`reviewer_code` and `credit_approved_by`.

**Why.** Role-based separation alone is defeated by one person holding two roles, which is
common in a small branch.

### S4 — Identical sign-in failure in message and timing

**Decision.** Unknown user, wrong password, locked and disabled all return the same 401. The
real reason goes only to `audit_log`.

**Why.** Anything else is an account-enumeration oracle, and the administrator loses nothing.

### S5 — A CSP with no `unsafe-inline`, achieved in the build

**Decision.** Fonts are self-hosted via `@fontsource`, there is no stock UI kit, and Vite is
configured with `assetsInlineLimit: 0`.

**Rejected.** A CDN for fonts and icons, with `unsafe-inline` to make it work.

**Why.** A strict CSP is only possible if nothing needs an exception. That is a build-time
decision, not something to patch in afterwards — and a bundled asset also removes a
third-party origin from the runtime entirely.

### S6 — Two clocks (`D13`)

**Decision.** Business timestamps come from the business date; security timestamps, lockout
expiry and scheduling use the real clock. Only `BusinessClock` may read either, enforced by
ArchUnit.

**Why.** An administrator must be able to move the business date to demonstrate ageing
without back-dating the security trail.

### S7 — Secrets only from the environment (`D12`, `D16`)

**Decision.** No user and no rule set is seeded in SQL; the bootstrap admin and the demo users
come from environment variables.

**Why.** It keeps every credential out of the repository, including out of migration files,
and makes the bootstrap path explicit rather than magical.

---

## 6. API

### P1 — RFC 7807 for every error, including framework errors

**Decision.** `spring.mvc.problemdetails.enabled: false`, so everything flows through
`GlobalExceptionHandler`.

**Why.** One shape, always. A client that handles the error contract handles **all** errors,
not just the ones the domain raised.

### P2 — A stable `code` on every problem

**Decision.** Alongside the HTTP status, every problem carries an application code.

**Why.** HTTP statuses are too coarse to branch on. The code is the contract: tests assert on
it, the SPA switches on it, and the console prints it — so a failure reproduced in the
browser and in the console is provably the same failure.

### P3 — `details` for structured extras

**Decision.** A duplicate-mobile conflict carries the existing customer's code, name and id.

**Why.** It lets the UI render a **card with a link to that customer** instead of a red
message. The error becomes a route forward rather than a dead end.

### P4 — 422 for a business rule, 409 for a state conflict

**Decision.** `BusinessRuleException` → 422, except `CREDIT_ALREADY_APPROVED` → 409;
`InvalidStateTransitionException`, duplicates and concurrency → 409.

**Why.** 422 means "understood, but a domain rule refuses"; 409 means "the current state of
the resource conflicts". Credit approval having already happened is a state conflict.

### P5 — `/auth/me` returns 204 when nobody is signed in

**Decision.** 204 rather than 401 for the anonymous case.

**Why.** The public landing page calls it. A 401 put an error in every visitor's browser
console for a condition that is entirely normal.

### P6 — `allowedActions` in the detail response

**Decision.** The server tells the UI which actions this user may take, including
maker–checker.

**Rejected.** Letting the UI work it out from the roles.

**Why.** Maker–checker depends on who created, reviewed and approved *this* application — the
UI cannot know that without duplicating the rule. Sending the answer keeps one implementation.

---

## 7. Front end

### F1 — No client-side state library

**Decision.** TanStack Query for server state; component state and the **URL** for the rest.

**Why.** Almost all state in this application *is* server state. A store would mostly be a
cache with a second source of truth.

### F2 — Filters in the URL

**Decision.** List and report filters, pagination and sorting live in the query string.

**Why.** A filtered report becomes a shareable link, the back button works, and a bug report
can carry the exact view the user was looking at.

### F3 — CSS Modules over tokens, no UI kit

**Decision.** One token file, co-located `*.module.css`, components written here.

**Why.** A stock kit would inject inline styles (fighting the CSP), bring a design language
that is not this one, and hide the markup that accessibility depends on.

### F4 — Idle warning at 13 of 15 minutes

**Decision.** The SPA warns before the server expires the session.

**Why.** Losing a half-filled wizard to a silent timeout is a data-loss bug in everything but
name.

### F5 — A public landing page at `/`

**Decision.** A signed-out visitor at `/` gets the landing page; the same path is the
dashboard once signed in. (`R66`)

**Rejected.** Redirecting `/` to `/login`.

**Why.** `/` is the front door. A visitor deserves an explanation of what the system is, and
a signed-in user deserves their dashboard at the shortest URL.

### F6 — `/signup` exists and explains that it does not exist

**Decision.** A route that states accounts are administrator-created. (`R67`)

**Why.** People look for sign-up. A page that answers them is better than a 404, and better
than a sign-up form that cannot work.

---

## 8. Reporting and output

### R1 — Reports are SQL in a file, not Java

**Decision.** `backend/sql/reports.sql`, split on `-- @REPORT` markers with `@TITLE`,
`@PARAMS`, `@SORT` and `@DEFAULT_SORT`.

**Why.** A report is a query. Adding one is a SQL change, and the Reports page lists it
automatically.

### R2 — Return the SQL with the rows

**Decision.** The report response includes the parameterised query and the bound parameters;
the UI shows them in a **View SQL** drawer.

**Why.** An analyst who can see the query can trust the number, or challenge it. It costs
nothing to be transparent about a statement that has no secrets in it.

### R3 — Bound parameters and a sort whitelist

**Decision.** `(? IS NULL OR col = ?)` for optional filters; sort tokens mapped to fixed
column expressions.

**Why.** One statement serves "filtered" and "all" with no string building anywhere, which
leaves no injection surface even in the most dynamic part of the system.

### R4 — CSV as text, XLSX as numbers (`D17`)

**Decision.** CSV carries Indian-formatted strings with a UTF-8 BOM; XLSX carries numbers
with an Indian number format.

**Why.** A CSV is read; a spreadsheet is computed on. Each format gets what it is for.

### R5 — Atomic, transactionally coupled file writes

**Decision.** Temp file then atomic move; the Application Form is moved by a post-commit hook
and deleted by a post-rollback hook.

**Why.** A crash must never leave a half-written document, and a document row must never
point at a file that does not exist — or the reverse.

---

## 9. Assumptions

| # | Assumption | Consequence if wrong |
|---|---|---|
| 1 | Disbursement is simulated; `ng_core_banking` stands in for the core system | A real integration replaces `CoreDataPushUtility`, keeping the two-phase pattern |
| 2 | A co-borrower is name plus relation only (`D6`) | Underwriting a second applicant needs its own income, KYC and rules |
| 3 | Branch is chosen by the operator, not derived from their posting | A stricter rule would constrain it to `app_user.branch_code` |
| 4 | One currency (INR) | Multi-currency touches every money column and both formatters |
| 5 | Calendar days for ageing (`D5`) | Working days need a holiday calendar |
| 6 | The whole requested amount is approved; no counter-offer | A reduced sanction needs an approved amount independent of the requested amount, which the schema already allows |
| 7 | One application instance, or sticky sessions | Scaling out needs a shared session store |
| 8 | Operators are trusted colleagues under maker–checker, not adversaries | A hostile-insider model needs field-level encryption and off-host log shipping |

---

## 10. Deliberately deferred

| # | Not done | Why, and what it would take |
|---|---|---|
| 1 | Dark theme | Optional in the brief. The tokens are in one file, so it is a palette and a media query |
| 2 | A shared session store | Single instance for now. Spring Session with Redis or JDBC would be a dependency and a configuration block |
| 3 | Key rotation for `KYC_ENC_KEY` | Needs a key-id column and a background re-encryption job |
| 4 | Off-host audit log shipping | The log is append-only by convention; preventing a DBA from editing it requires shipping it elsewhere |
| 5 | Partial or staged disbursement | The unique key on `disbursement.application_id` would have to go |
| 6 | Document upload | Out of scope; `multipart` is disabled so the surface does not exist |
| 7 | WebSocket or SSE live updates | Polling the two signals that need it (the utilities heartbeat and the core-push count) is enough at this scale |
| 8 | Measured accessibility (axe, Lighthouse) | Contrast was chosen by computed ratio; the tools were not run. Stated in [SELF_AUDIT.md](SELF_AUDIT.md) |

---

## 11. The decisions log from the design document

`D1`–`D20` as recorded in [DESIGN.md](DESIGN.md) §13, cross-referenced here:

| # | Topic | Covered above |
|---|---|---|
| D1 | The CREDIT APPROVAL stage | W1 |
| D2 | Ineligible at submission | W2 |
| D3 | FOIR precision | C3 |
| D4 | Rounding | C2 |
| D5 | "More than 2 days" | W8 |
| D6 | Co-borrower | Assumption 2 |
| D7 | Disbursement reference and idempotency | W7 |
| D8 | PII masking | M3 |
| D9 | Mobile format and strict parsing | C4 |
| D10 | Aadhaar validation | M3 |
| D11 | One active application | M1 |
| D12 | Rule seeding | S7 |
| D13 | Clocks | S6 |
| D14 | Isolation level | A6 |
| D15 | Affected rows | [06_DATABASE_DESIGN.md](06_DATABASE_DESIGN.md) §2.8 |
| D16 | Demo users | S7 |
| D17 | Excel export | R4 |
| D18 | Charts | C1 |
| D19 | Disbursed amount | W9 |
| D20 | Customer update keeps blank KYC | [14_SECURITY_DESIGN.md](14_SECURITY_DESIGN.md) §6.2 |

Related: [03_SYSTEM_ARCHITECTURE.md](03_SYSTEM_ARCHITECTURE.md) · [DESIGN.md](DESIGN.md) · [SELF_AUDIT.md](SELF_AUDIT.md) · [`../../docs/PROJECT_COMPARISON.md`](../../docs/PROJECT_COMPARISON.md)
