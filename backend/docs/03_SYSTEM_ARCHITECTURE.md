# 03 — System architecture

Scope: the backend + console build. Rendered diagram: [`assets/architecture.svg`](assets/architecture.svg).

## 1. Shape of the system

One process. The console is the presentation layer, `loan-core` is everything else, and
MySQL is the only external dependency.

```mermaid
flowchart TD
    subgraph proc["One JVM process (sanchay-los-console.jar)"]
        direction TB
        subgraph console["loan-console — presentation"]
            CA["ConsoleApplication<br/>bootstrap, sign-in, flags"]
            MC["MenuController<br/>11 menus, 1 action per choice"]
            IO["ConsoleIO<br/>prompts, validation, re-ask, masking"]
            TP["TablePrinter<br/>box tables, alignment"]
            AC["AdminConsole<br/>users + audit log screens"]
        end
        subgraph core["loan-core — framework-free domain"]
            CTX["CoreContext<br/>composition root"]
            SVC["service<br/>workflow, rules, reports, access"]
            ELI["service.eligibility<br/>EligibilityEngine + 6 rules"]
            SCH["utility.scheduler<br/>ScheduledExecutorService"]
            UTL["utility<br/>formatter, CSV, PDF, crypto, masking"]
            DAO["dao<br/>PreparedStatement + TransactionManager"]
            MOD["model<br/>entities, enums, records, exceptions"]
        end
    end
    DB[("MySQL 8 — los<br/>Flyway-managed")]
    VDB[("MySQL 8 — los_verify<br/>isolated, reset per run")]

    CA --> MC --> IO
    MC --> TP
    MC --> AC
    MC --> SVC
    AC --> SVC
    SVC --> ELI
    SVC --> UTL
    SVC --> DAO
    SCH --> SVC
    SCH --> DAO
    DAO --> DB
    SVC -. "Verification runner only" .-> VDB
    CTX -. builds .-> SVC
    CTX -. builds .-> DAO
    CTX -. builds .-> SCH
```

## 2. Layers and the dependency rule

```
console  ──▶ service ──▶ dao ──▶ MySQL
               │           │
               ├──▶ eligibility
               ├──▶ utility (helpers)
               └──▶ model ◀── everything (leaf)
```

Dependencies point **inwards only**. The rules below are not conventions — they are
asserted by `ArchitectureTest` (ArchUnit) and the build fails if one is broken:

| Rule | Why |
|---|---|
| `dao` must not import `service`, `utility` or any front end | Keeps persistence replaceable and prevents circular reasoning in transactions |
| `model` imports nothing from the project | Makes the domain types safe to use anywhere, including tests |
| Helper classes in `utility` must not use services or DAOs | They are pure functions on values |
| `service` must not import `utility.scheduler` or any front end | Services do not know they are being scheduled or who called them |
| No JPA, Hibernate, Spring Data, jOOQ or MyBatis anywhere | Project constraint: plain JDBC only |
| Only `BusinessClock` may call `LocalDate.now()`, `LocalDateTime.now()`, `Instant.now()` and friends | Makes the business date the single source of "now" |
| No `double` or `float` fields in `model` | Money correctness |

## 3. Composition root

`CoreContext` is the only place where objects are wired together. There is no dependency
injection container in this build.

On construction it:

1. reads `los.yml` through `LosPropertiesLoader`, resolving `${ENV_VAR:default}`
   placeholders from the environment, into an immutable `LosProperties`;
2. builds the HikariCP `DataSource` (pool size `DB_POOL_SIZE`, default 12, isolation
   `READ COMMITTED`);
3. runs Flyway migrations (`db/migration/V1`, `V2`, plus `db/demo/V3` in the demo profile);
4. seeds product-rules version 1 from `los.products.*` if `product_config` is empty;
5. creates the bootstrap `ADMIN` from `ADMIN_BOOTSTRAP_PASSWORD` when no users exist, or
   the eight demo users from `DEMO_USER_PASSWORD` in the demo profile;
6. instantiates every DAO, then every service, then `UtilitySchedulerManager`;
7. registers a shutdown hook that stops the scheduler and closes the pool.

`ConsoleApplication` owns the `CoreContext` for the life of the process. Because the
object graph is built explicitly, the startup order and every collaborator of every
service is visible in one file.

## 4. Runtime flow of one action

```mermaid
sequenceDiagram
    actor U as Operator
    participant IO as ConsoleIO
    participant MC as MenuController
    participant S as ApplicationService
    participant A as Access
    participant TM as TransactionManager
    participant D as DAOs
    participant DB as MySQL

    U->>IO: menu choice, then field prompts
    IO->>IO: validate each value, re-ask on error, 'cancel' aborts
    IO-->>MC: a validated input record
    MC->>S: submit(applicationId, requestContext)
    S->>A: requireAny(LOAN_OFFICER)
    S->>TM: inTransaction
    TM->>DB: setAutoCommit(false)
    S->>D: SELECT ... FOR UPDATE
    S->>S: re-validate, evaluate rules, compute EMI and FOIR
    S->>D: guarded UPDATE + INSERT application_history
    TM->>DB: COMMIT (or ROLLBACK on any exception)
    S-->>MC: result object
    MC->>IO: render table / message
    IO-->>U: outcome
```

Three points matter:

* **The console never talks to a DAO.** Every path goes through a service, so role checks,
  maker–checker checks, transactions and history writes cannot be bypassed by a front end.
* **Input is validated twice.** `ConsoleIO` validates for usability (re-ask immediately);
  the service re-validates for correctness, because it is also called by the scheduler and,
  in the full product, by the REST layer.
* **The transaction boundary is the service method**, never the DAO and never the menu.

## 5. Session handling in the console

`ConsoleSession` holds the authenticated `RequestContext` (user code, roles, branch), the
authentication instant and the account version observed at sign-in.

Before each main-menu action the controller calls `revocationReason()`, which ends the
session when:

* the session is older than `LOS_SESSION_MAX_HOURS` (default 8);
* the account has been disabled, its roles changed, or its password reset by an
  administrator (detected through the account `version`);
* the operator has been idle longer than `LOS_SESSION_IDLE_MINUTES` (default 15) —
  enforced by `ConsoleIO.idleLimit`, which raises `SessionExpired` from the prompt itself.

`S` signs out and signs in again as another user in the same process; `0` exits. Both
paths write a `LOGOUT` audit row.

## 6. Scheduling

`UtilitySchedulerManager` owns a single `ScheduledThreadPoolExecutor`:

| Utility | Scheduling |
|---|---|
| Overdue Review | initial delay to the next `OVERDUE_RUN_TIME` in IST, then `scheduleAtFixedRate` every 24 h |
| CoreDataPush | `scheduleWithFixedDelay` with `CORE_PUSH_INTERVAL_SECONDS` (default 15 s) between the end of one cycle and the start of the next |

Saving a new schedule cancels and re-submits the task immediately. Starting the console
with `--no-utilities` leaves the scheduler idle in that instance, which is how several
consoles can share one database without competing for the background work.

## 7. Concurrency model

| Mechanism | Where |
|---|---|
| `SELECT … FOR UPDATE` | every row that is about to change state |
| Optimistic `version` column | `customer`, `loan_application`, `app_user`; the guarded `UPDATE` carries `AND status = ? AND version = ?` and zero affected rows means a concurrent change |
| `FOR UPDATE SKIP LOCKED` | CoreDataPush claim phase, so several instances share the queue without blocking |
| `ReentrantLock.tryLock()` + MySQL `GET_LOCK` | Overdue Review, so a second concurrent run is recorded as `SKIPPED` rather than duplicating alerts |
| Unique keys | the final backstop: `active_key`, `disbursement.application_id`, `reference`, `idempotency_key`, `(application_id, alert_type)`, `ng_core_banking.application_id` |
| Locked sequence rows | gap-free numbering, never `MAX(id) + 1` |

Isolation is `READ COMMITTED`, chosen so a transaction that waits for a lock re-reads the
committed row afterwards and avoids gap locking.

## 8. Error propagation

Domain failures are typed exceptions carrying a stable `code()`:
`ValidationException`, `BusinessRuleException`, `AuthorizationException`,
`AuthenticationException`, `NotFoundException`, `DuplicateResourceException`,
`ConcurrencyException`, `InvalidStateTransitionException`, `DataAccessException`,
`FaultInjectedException`. The console catches `LosException` at the menu boundary and
prints `[CODE] message`, so the menu loop never dies and nothing half-done is left behind.
See [13_ERROR_HANDLING_AND_LOGGING.md](13_ERROR_HANDLING_AND_LOGGING.md).

## 9. File system use

| Path (configurable) | Contents |
|---|---|
| `LOS_DOCUMENTS_DIR` — `./data/documents` | Application Form PDFs, one per application, recorded in `application_document` with a SHA-256 digest |
| `LOS_EXPORTS_DIR` — `./data/exports` | Report CSVs, receipt PDFs, the pending-reviews CSV |
| `LOS_LOG_DIR` — `./data/logs` | `console.log` (Logback file appender) |

Generated files are always written to a temporary file in the target directory and then
moved atomically, so a crash can never leave a half-written PDF or CSV behind. For the
Application Form the move happens in a post-commit hook, and a post-rollback hook deletes
the temporary file.

## 10. Why this architecture

| Decision | Rationale |
|---|---|
| Framework-free core | The business rules are the deliverable; keeping them free of any framework means they can be driven by a console, an HTTP layer, a test or a scheduler without change. |
| Hand-written transactions | The requirement is explicit transaction control with visible rollback. A declarative annotation would hide exactly what has to be demonstrated. |
| Composition root instead of a container | The whole object graph is readable in one file, and startup order (migrations before seeding before scheduling) is explicit. |
| Services as the only entry point | Guarantees that authorisation, maker–checker, transactions and audit cannot be skipped by any caller. |
| Database constraints duplicating service rules | A service protects the normal path; the constraint protects against races, bugs and direct SQL. |

Related: [04_MODULE_DESIGN.md](04_MODULE_DESIGN.md) · [05_DATABASE_DESIGN.md](05_DATABASE_DESIGN.md) · [20_DESIGN_DECISIONS.md](20_DESIGN_DECISIONS.md)
