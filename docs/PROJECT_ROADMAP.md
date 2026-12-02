# Project roadmap

Where the product stands, what is deliberately not built, and what the sensible next steps
are. Written as a plan, not a promise: nothing here is scheduled or committed.

| | |
|---|---|
| Current version | **1.0.0** — feature-complete against the brief |
| Last full verification | 29 November 2026 (web build), 27 November 2026 (console build) |
| Status | 225 automated tests and 14 / 14 verification scenarios passing; coverage gate met |

---

## 1. Where 1.0.0 stands

### 1.1 Done and verified

| Area | State |
|---|---|
| The full lending workflow, capture to `EXIT` | ✓ both builds |
| Seven-status state machine with system-only transitions | ✓ |
| Six eligibility rules, all evaluated, all failures reported | ✓ |
| EMI and FOIR at documented precision, with worked examples asserted | ✓ |
| Maker–checker across four distinct people | ✓ |
| Explicit transactions with a demonstrated rollback | ✓ |
| Versioned, audited, snapshotted product rules | ✓ |
| Configurable business date, separate from the security clock | ✓ |
| Two background utilities, with reconciliation | ✓ |
| Six SQL reports with CSV, Excel and print export | ✓ |
| KYC encryption, masking, audited reveal | ✓ |
| Full audit trail: `application_history` + `audit_log` | ✓ |
| Console front end, eleven menus | ✓ |
| React SPA, twenty screens | ✓ web build |
| REST API, 63 operations, with OpenAPI | ✓ web build |
| Session security, CSRF, strict CSP, rate limiting | ✓ web build |
| 14 verification scenarios on an isolated schema | ✓ |
| Documentation: design, ER, data dictionary, API, test cases, traceability, self-audit | ✓ |
| CI: build, tests, Playwright, dependency scan, persistence check | ✓ |

### 1.2 Known gaps in 1.0.0

Stated honestly rather than implied as done. The authoritative list is
[SELF_AUDIT.md](../Mini%20Loan%20Origination%20System/docs/SELF_AUDIT.md).

| # | Gap | Impact |
|---|---|---|
| G1 | **Dark theme not built** | Cosmetic; it was optional in the brief |
| G2 | Accessibility not *measured* — axe and Lighthouse were not run | Contrast was chosen by computed ratio and the UI is keyboard-navigable, but there is no measured score |
| G3 | OWASP dependency check configured in CI but not executed locally | Needs an NVD API key |
| G4 | In-memory session storage | Scaling out needs sticky sessions or a shared store |
| G5 | `loan-core` duplicated between the two folders | The two must be kept behaviourally identical by hand |
| G6 | No key rotation for `KYC_ENC_KEY` | A key change makes existing ciphertext unreadable |
| G7 | The audit log is append-only by convention, not by infrastructure | A database superuser could still alter it |
| G8 | Browser-console output not asserted page by page | The one known 401 was fixed; there is no gate |
| G9 | The console cannot run the utilities unattended cleanly | It is interactive; the web module is the proper service |
| G10 | Seeded demo customers carry only the last four Aadhaar digits | A reveal reports "not on file" for them — documented, not a defect |

---

## 2. Next — closing the gaps

Small, well-understood work that finishes 1.0.0 rather than extending it.

| # | Item | Addresses | Notes |
|---|---|---|---|
| N1 | Run axe and Lighthouse; fix what they find; add axe to CI | G2 | The likely findings are landmark labelling and focus-visible details, not colour |
| N2 | Obtain an NVD API key and run the dependency check locally and in CI without `continue-on-error` | G3 | Then treat a CVSS-9 finding as a build failure |
| N3 | Assert a clean browser console in the Playwright run | G8 | Fail the test on any `console.error` |
| N4 | **De-duplicate `loan-core`** | G5 | Options: make `backend/` a build profile of the one source tree, or publish `loan-core` as an artefact the extract depends on. Until then, the `diff -rw` check in [PROJECT_COMPARISON.md](PROJECT_COMPARISON.md) §8 belongs in CI |
| N5 | Shared session store (Spring Session with JDBC, reusing MySQL) | G4 | JDBC avoids adding Redis for one feature |
| N6 | Dark theme | G1 | The tokens are already in one file; it is a palette plus a media query and a user preference |
| N7 | A CI badge in the READMEs | — | The repository now has a remote |

**Suggested order:** N4 first, because every later change otherwise has to be made twice;
then N1–N3, which are cheap and close real gaps; then N5 and N6.

---

## 3. Later — product extensions

Ordered by value against effort. Each notes what it would touch, because the architecture
makes some of these much cheaper than others.

### 3.1 Cheap, because the architecture anticipated them

| # | Item | What it touches |
|---|---|---|
| L1 | **More products** (gold loan, two-wheeler, business) | A `Product` enum constant plus a `los.yml` defaults block. Versioning, snapshotting and the UI follow automatically |
| L2 | **More eligibility rules** (credit-score band, employment type, location) | One class in `service.eligibility`, one line in `Rules.all()`, one unit test. Both front ends pick it up |
| L3 | **More reports** | A block in `sql/reports.sql` with its markers. No Java change; the Reports page lists it |
| L4 | **More document types** (sanction letter, repayment schedule PDF) | A `doc_type` value in the `CHECK`, a renderer in `PdfWriter` |
| L5 | **A reduced sanction** (approve less than requested) | `approved_amount` is already independent of `requested_amount` in the schema; it needs a UI field and a rule about re-checking FOIR at the approved amount |

### 3.2 Moderate

| # | Item | What it touches |
|---|---|---|
| L6 | **Document upload** with virus scanning | Re-enables `multipart`, which is currently disabled; needs storage, size and type limits, a scan step, and a document-ownership model |
| L7 | **Notifications** (email or SMS on a decision) | An outbox table written in the same transaction as the decision, plus a sender utility. The outbox pattern keeps the guarantee that nothing is sent for a rolled-back decision |
| L8 | **Staged or partial disbursement** | The unique key on `disbursement.application_id` would have to go, along with the "paid exactly once" invariant. Reconciliation becomes a sum rather than an equality |
| L9 | **A customer self-service portal** | A separate authentication realm, a separate role model, and a deliberate decision about what a customer may see. It must not reuse the operator session model |
| L10 | **Key rotation for `KYC_ENC_KEY`** | A key-id column on `customer`, decrypt-with-old / encrypt-with-new, a background re-encryption job, and a two-key window |
| L11 | **Off-host audit shipping** | A log appender or a CDC stream to an append-only store, which is the only way to defend the trail against a privileged database user |

### 3.3 Larger

| # | Item | What it touches |
|---|---|---|
| L12 | **A real core-banking integration** | Replaces `CoreDataPushUtility`'s insert with an API call, keeping the two-phase claim, the idempotent send, the verification read and the backoff. The current design is deliberately shaped for this |
| L13 | **Credit-bureau integration** | A new rule and a new stage, with caching, consent capture and a decision snapshot |
| L14 | **Collections and servicing** | A new bounded context after `EXIT`: schedules, receipts, delinquency. It should be a separate module rather than more statuses on `loan_application` |
| L15 | **Multi-currency** | Every money column, both formatters, every report. Expensive and probably unnecessary for this market |
| L16 | **Multi-tenancy** | A tenant column on every table plus row-level filtering, or a schema per tenant. A decision to take before the data grows, not after |

### 3.4 Operational maturity

| # | Item | Why |
|---|---|---|
| L17 | `audit_log` archival (partition or move by `occurred_at`) | It is the fastest-growing table |
| L18 | Database read replica for reports | Isolates heavy aggregates from transactional work |
| L19 | Distributed tracing (OpenTelemetry) | The trace id already exists; this would propagate it |
| L20 | A blue/green or rolling deployment story | Flyway is forward-only, so a migration must be compatible with the previous version for a rolling release |
| L21 | A tested disaster-recovery runbook | §9 of the deployment guide describes backup and restore; it should be rehearsed |

---

## 4. Explicitly not planned

Saying no is part of a roadmap.

| # | Not planned | Why |
|---|---|---|
| X1 | Adopting an ORM | A hard project constraint, and the design depends on SQL an ORM hides. `ArchitectureTest` enforces this |
| X2 | Replacing the session with a JWT | Instant revocation is a requirement a self-contained token cannot meet without re-introducing server-side state |
| X3 | A client-side state-management library | Nearly all state is server state; a store would be a cache with a second source of truth |
| X4 | A stock component kit | It would fight the strict CSP and bring a design language that is not this one |
| X5 | A microservice split | The domain is one bounded context. Splitting it would add network failure modes and distributed transactions to solve a problem that does not exist here |
| X6 | Containers as a requirement | The product runs as a plain Java process. Containers remain *possible* for anyone who wants them |
| X7 | Dropping the console | It is a deliverable, and it is also the cheapest proof that `loan-core` is genuinely framework-free |
| X8 | Removing the duplicated `loan-core` by deleting the console build | The console build is a deliverable in its own right. N4 is about sharing the source, not dropping a build |

---

## 5. Non-negotiables for any future change

Whatever is added, these must continue to hold. They are what the test suite and the
architecture rules exist to protect:

| # | Invariant |
|---|---|
| 1 | One implementation of every business rule, in `loan-core`. A front end never contains a rule |
| 2 | Money is `BigDecimal` / `DECIMAL(15,2)` / a JSON string. Never a float, never a JS number for a decision |
| 3 | FOIR is compared at full precision |
| 4 | Every rule a service enforces is also enforced by the database |
| 5 | Transactions are explicit, at the service boundary, with a visible rollback |
| 6 | Every state change writes a history row in the same transaction |
| 7 | Security events use the real clock; business events use the business date |
| 8 | Maker–checker is on the person, not the role |
| 9 | Authorisation lives in the service layer; the UI merely reflects it |
| 10 | Secrets come only from the environment |
| 11 | No persistence framework. No exceptions |
| 12 | Coverage stays at or above 85% on `service` and `dao`; ArchUnit stays green |

A change that cannot keep all twelve is a change to the architecture, and belongs in a
design document before it belongs in code.

Related: [OVERALL_ARCHITECTURE.md](OVERALL_ARCHITECTURE.md) · [PROJECT_COMPARISON.md](PROJECT_COMPARISON.md) · [TECHNOLOGY_STACK.md](TECHNOLOGY_STACK.md) · [SELF_AUDIT.md](../Mini%20Loan%20Origination%20System/docs/SELF_AUDIT.md)
