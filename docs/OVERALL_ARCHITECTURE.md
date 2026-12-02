# Overall architecture

One product, one domain, two front ends, two packagings. This document is the view across
the whole repository; each build's own architecture documents go deeper.

| | |
|---|---|
| Product | Sanchay LOS — Mini Loan Origination System |
| Version | 1.0.0 |
| Core principle | **One implementation of every business rule.** Everything else is a way of reaching it |
| Repository | Two deliverables — see [PROJECT_COMPARISON.md](PROJECT_COMPARISON.md) |

---

## 1. The system

```mermaid
flowchart TD
    subgraph clients["What a user touches"]
        WEB["Browser<br/>React 18 + TypeScript"]
        CON["Terminal<br/>menu-driven console"]
    end
    subgraph server["Server — Java 21"]
        API["loan-web<br/>Spring Boot: HTTP, DI, security only<br/>REST /api/v1, CSRF, CSP, rate limiting"]
        CORE["loan-core<br/>framework-free domain:<br/>state machine, eligibility engine,<br/>services, DAOs, utilities"]
    end
    DB[("MySQL 8<br/>Flyway-managed schema")]
    FS[("data/<br/>documents, exports")]

    WEB -->|"fetch, session cookie, CSRF token"| API
    API --> CORE
    CON -->|"direct Java calls"| CORE
    CORE -->|"JDBC, bound parameters only"| DB
    CORE --> FS
```

Read it from the bottom up: MySQL holds the state, `loan-core` holds the rules, and the two
front ends are different ways of invoking the same rules. Neither front end contains a
business rule, and `loan-core` does not know which one is calling.

---

## 2. Layering

```
browser ──▶ loan-web ──▶ service ──▶ dao ──▶ MySQL
console ─────────────────┘            │
                          ├──▶ eligibility
                          ├──▶ utility (pure helpers)
                          └──▶ model ◀── everything (leaf)
```

Dependencies point **inwards only**. These are not conventions — `ArchitectureTest`
(ArchUnit) asserts each one and the build fails if it is broken:

| Rule | Why it matters |
|---|---|
| `dao` imports no `service`, `utility` or front-end package | Keeps persistence replaceable; prevents circular reasoning inside transactions |
| `model` imports nothing from the project | Safe to use anywhere, including DTO mapping and tests |
| `utility` helpers use no service or DAO | They are pure functions on values |
| `service` imports no scheduler, web or console package | A service does not know who called it or that it is scheduled |
| No JPA, Hibernate, Spring Data, jOOQ or MyBatis **anywhere** | Project constraint: plain JDBC |
| Only `BusinessClock` reads the clock | The business date is the single source of "now" |
| No `double` or `float` in `model` | Money correctness |

The last two are unusual as *architecture* rules, and deliberately so: both encode a
correctness property that a code review would otherwise have to catch every time.

---

## 3. Modules

| Module | Artefact | Role | Depends on |
|---|---|---|---|
| `loan-core` | `loan-core-1.0.0.jar` | The whole domain: model, DAOs, services, eligibility engine, scheduled utilities, verification runner, Flyway migrations | HikariCP, Connector/J, Flyway, SLF4J, OpenPDF, POI, Jackson, Spring Security Crypto (BCrypt only) |
| `loan-console` | `sanchay-los-console.jar` | The menu-driven console | `loan-core` |
| `loan-frontend` | the built SPA, packaged as a resource jar | The browser application | npm, via `frontend-maven-plugin` |
| `loan-web` | `sanchay-los.jar` (executable) | REST API, security, observability, and serving the SPA | `loan-core`, `loan-frontend`, Spring Boot 3.4.1 |

Default Maven profile builds `loan-core` and `loan-console`; `-Pweb` adds `../frontend` and
`loan-web`. That split is why the console deliverable can be built and shipped on a machine
where Node has never been installed.

---

## 4. The composition root, and what Spring does

`CoreContext` builds the entire domain **by hand** — no container:

```
1. Read los.yml, resolving ${ENV_VAR:default} from the environment
2. Open the HikariCP pool (READ COMMITTED)
3. Run Flyway migrations (V1 schema, V2 reference data, V3 demo data)
4. Seed product rules v1 from los.products.* if product_config is empty
5. Create the bootstrap ADMIN, or the demo users, if no users exist
6. Instantiate every DAO, then every service, then UtilitySchedulerManager
7. Register a shutdown hook (stop the scheduler, close the pool)
```

In the web build, `CoreBeans` then publishes those **same instances** as Spring beans. So
Spring owns the HTTP layer and injects domain services into controllers while owning none of
them.

Three consequences, and they are the reason for the design:

* The console and the API call the *identical* objects, so they cannot disagree.
* The domain can be unit-tested with no Spring context at all.
* Startup order — migrations before seeding before scheduling — is explicit and readable in
  one file.

---

## 5. One request, end to end

```mermaid
sequenceDiagram
    actor U as User
    participant F as Front end (SPA or console)
    participant W as loan-web filters + controller
    participant S as Domain service
    participant A as Access
    participant TM as TransactionManager
    participant DB as MySQL

    U->>F: an action
    F->>F: validate input (Zod, or ConsoleIO prompts)
    alt browser
        F->>W: POST /api/v1/... (cookie + X-XSRF-TOKEN)
        W->>W: trace id, CSRF, authentication, URL role rule, session validation
        W->>S: service call with a RequestContext
    else console
        F->>S: direct call with a RequestContext
    end
    S->>A: role check, then maker-checker
    S->>TM: inTransaction
    TM->>DB: BEGIN
    S->>DB: SELECT ... FOR UPDATE
    S->>S: re-validate, apply the rules
    S->>DB: guarded UPDATE (status + version) and INSERT history
    TM->>DB: COMMIT  (ROLLBACK on any exception)
    S-->>F: result, or a typed exception with a stable code
    F-->>U: updated screen, or [CODE] message
```

Five invariants hold on every path:

| Invariant | Enforced by |
|---|---|
| The transaction boundary is a **service method** | `TransactionManager`, never a controller or a menu |
| Authorisation and maker–checker cannot be skipped | `Access`, below both front ends |
| Every state change writes a history row **in the same transaction** | `HistoryDao` |
| A stale write is refused, not applied | Guarded `UPDATE … AND status = ? AND version = ?` |
| Input is validated at least twice | Front end for usability, service for correctness |

---

## 6. The domain in one page

### 6.1 The state machine

```
DRAFT ──▶ UNDER_REVIEW ──▶ APPROVED ──▶ DISBURSED ──▶ CORE_BANKING_PUSH ──▶ EXIT
  │             │              │                      (system only)      (system only)
  └─────────────┴──────────────┴──▶ REJECTED   (stage + reason recorded)
```

Held as an `EnumMap<Status, EnumSet<Status>>`. Anything not in the table raises
`InvalidStateTransitionException` (HTTP 409), and the last two transitions are refused for
every human actor — only `SYSTEM:CORE_DATA_PUSH` may make them.

### 6.2 The rules

Six rules, all evaluated on every submission, never short-circuited: `AMOUNT_RANGE`,
`TENURE_RANGE`, `MIN_INCOME`, `AGE_RANGE`, `FOIR_LIMIT`, `CO_BORROWER`. Plus one enforced
outside the engine: **one active application per customer per product**, which is a stored
generated column with a unique index.

### 6.3 The arithmetic

`EMI = P·r·(1+r)ⁿ / ((1+r)ⁿ − 1)`, intermediates in `DECIMAL128`, result `HALF_UP` to two
decimals. `FOIR = (obligations + EMI) / income × 100`, compared at **scale 10** so
`50.0000333%` fails a 50% cap.

### 6.4 Maker–checker

Four different **people** before money moves: creator, reviewer, credit officer, disbursement
officer. Checked against the stored actor columns, so holding two roles is no loophole.

Full detail: [`…/docs/13_BUSINESS_LOGIC.md`](../Mini%20Loan%20Origination%20System/docs/13_BUSINESS_LOGIC.md).

---

## 7. Data architecture

| Aspect | Decision |
|---|---|
| Hub | `loan_application` — every operational table hangs off it |
| Money | `DECIMAL(15,2)`; FOIR `DECIMAL(9,4)`; rate `DECIMAL(6,3)` |
| Time | `DATETIME(3)`, session pinned to Asia/Kolkata by the JDBC URL |
| Append-only | `application_history`, `audit_log`, `utility_run`, `idempotency_record`, `product_config` |
| Business rules in the schema | `CHECK` constraints, unique keys, and `active_key` as a stored generated column |
| Concurrency | Row locks + an optimistic `version`; `FOR UPDATE SKIP LOCKED` for queue claiming; `GET_LOCK` for the daily utility |
| Numbering | Locked sequence rows, never `MAX(id)+1` |
| Snapshotting | The rule version is **copied** into the application, not referenced |
| Isolation | `READ COMMITTED` |
| Migrations | Flyway, forward-only; `sql/schema.sql` kept byte-identical and checked by a test |

The design principle running through all of it: **every rule a service enforces is also
enforced by the database**, so a race, a bug or a direct `INSERT` cannot produce invalid
data.

---

## 8. Background processing

Two utilities on a single `ScheduledExecutorService`, identical whether the console or the
web application starts them:

| Utility | Schedule | What it does |
|---|---|---|
| **Overdue Review** | daily at `OVERDUE_RUN_TIME` (IST) | Finds reviews waiting more than the threshold in calendar days, raises one alert each, writes a CSV of all pending reviews, never changes a status |
| **CoreDataPush** | fixed delay, `CORE_PUSH_INTERVAL_SECONDS` | Two-phase: claim `DISBURSED` rows `FOR UPDATE SKIP LOCKED` and commit, then per row insert idempotently into `ng_core_banking`, verify, and move to `EXIT`, with exponential backoff on failure |

The two-phase push is the most load-bearing piece of design in the system: the claim is
committed before the push is attempted, so a crash loses nothing; the insert is idempotent,
so a re-run cannot duplicate; and the written row is read back before the status advances, so
`EXIT` never lies. Reconciliation then reports anything missing, duplicated or mismatched.

"Run now" calls the same method with `trigger_type = MANUAL`, so a demonstration exercises
production code rather than a parallel path.

---

## 9. Cross-cutting concerns

| Concern | How it is handled | Where |
|---|---|---|
| Time | `BusinessClock` only: business date for business logic, real clock for security and scheduling | `service` |
| Transactions | Hand-written, at the service boundary, with commit and rollback hooks | `dao` |
| Authorisation | `Access` in the service layer; the web build adds URL rules and `@PreAuthorize` | `service`, `web.security` |
| Errors | Typed exceptions with stable codes; rendered as RFC 7807 by the API and as `[CODE] message` by the console | `model.exception`, `web` |
| Audit | `application_history` (business) and `audit_log` (security), both append-only, written in the same transaction | `service` |
| Money formatting | `IndianCurrencyFormatter` (Java) and `format.ts` (TypeScript), tested against the same cases | `utility`, `lib` |
| PII | AES-256-GCM at rest, HMAC fingerprint for uniqueness, masked everywhere, audited reveal | `utility`, `service` |
| Configuration | `los.yml` with `${ENV:default}`, plus `system_parameter` and `product_config` at runtime | `config` |
| Files | Temp file then atomic move; coupled to the transaction by post-commit and post-rollback hooks | `utility`, `service` |

---

## 10. Quality gates

| Gate | Enforced by | Effect |
|---|---|---|
| Layering, no ORM, clock discipline, no floating-point money | ArchUnit, 7 rules | Build fails |
| 85% line coverage on `service` and `dao` | JaCoCo | Build fails |
| `sql/schema.sql` identical to `V1__schema.sql` | `ReportDefinitionsTest` | Build fails |
| Type safety in the SPA | `tsc -b` inside `npm run build` | Build fails |
| Lint | ESLint `--max-warnings 0`, `no-console: error` | Build fails |
| Business scenarios | 14 verification scenarios on an isolated schema | Visible pass/fail |
| Security over HTTP | MockMvc: role matrix, CSRF, headers, traversal, strict parsing | Build fails |
| Dependency vulnerabilities | OWASP dependency check in CI, above CVSS 9 | Reported |
| End to end | Playwright against the real jar, plus a restart-and-compare persistence check | CI fails |

---

## 11. Deployment shapes

| Build | Shape |
|---|---|
| Console | A jar each operator runs in a terminal against the shared MySQL. Exactly one instance runs the utilities; the rest use `--no-utilities` |
| Web | One executable jar serving the API and the UI on one port, optionally behind a TLS-terminating reverse proxy. Stateless apart from the HTTP session, so several instances can serve one database with sticky sessions (or a shared session store) and exactly one running the utilities |

In both cases the state that matters is **MySQL + `data/` + `KYC_ENC_KEY`**, which is also
exactly what a backup must contain.

Details: [`backend/docs/18_DEPLOYMENT_GUIDE.md`](../backend/docs/18_DEPLOYMENT_GUIDE.md) and
[`…/docs/21_DEPLOYMENT_GUIDE.md`](../Mini%20Loan%20Origination%20System/docs/21_DEPLOYMENT_GUIDE.md).

---

## 12. Why this architecture

| Decision | Rationale |
|---|---|
| A framework-free core | The business rules are the deliverable. Keeping them free of any framework lets a console, an HTTP layer, a scheduler and a test all drive them unchanged |
| Hand-written transactions | The requirement is explicit transaction control with visible rollback; an annotation hides what has to be demonstrated |
| Services as the only entry point | Authorisation, maker–checker, transactions and audit cannot be skipped by any caller |
| Database constraints duplicating service rules | A service protects the normal path; a constraint protects against races, bugs and direct SQL |
| One jar for API and SPA | No CORS, no second deployment unit, and the UI can never be out of step with the API it was built against |
| Money as `BigDecimal` and as JSON strings | Makes the wrong thing impossible rather than merely discouraged |
| Two clocks | An administrator can demonstrate ageing without falsifying the security trail |
| Rules copied into each application | A rule change must not be able to rewrite how a past decision reads |

---

## 13. Known structural debt

| # | Item | Note |
|---|---|---|
| 1 | `loan-core` and `loan-console` are duplicated between the two folders | And they **have** begun to diverge: one `loan-core` method, one test-support class and four `loan-console` files differ, with the console in `backend/` ahead of the web copy. Measured in [PROJECT_COMPARISON.md](PROJECT_COMPARISON.md) §1.1; de-duplicating is the first item on the roadmap |
| 2 | In-memory session storage | Scaling out needs sticky sessions or a shared store |
| 3 | No key rotation for `KYC_ENC_KEY` | Would need a key-id column and a re-encryption job |
| 4 | The audit log is append-only by convention, not by infrastructure | Off-host shipping would be needed against a hostile DBA |
| 5 | The console cannot run the utilities unattended cleanly | It is interactive; the web module is the proper long-running service |

Tracked in [PROJECT_ROADMAP.md](PROJECT_ROADMAP.md) and, for the web build's gaps,
[SELF_AUDIT.md](../Mini%20Loan%20Origination%20System/docs/SELF_AUDIT.md).

Related: [PROJECT_COMPARISON.md](PROJECT_COMPARISON.md) · [TECHNOLOGY_STACK.md](TECHNOLOGY_STACK.md) · [PROJECT_ROADMAP.md](PROJECT_ROADMAP.md)
