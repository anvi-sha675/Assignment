# 05 — Backend architecture

The server side: `loan-core` (the framework-free domain) and `loan-web` (HTTP, security,
observability). The console front end over the same core is documented in
[`../../backend/docs/04_MODULE_DESIGN.md`](../../backend/docs/04_MODULE_DESIGN.md).

---

## 1. Maven layout

```
backend/                         sanchay-los (parent, Spring Boot 3.4.1 parent for dependency management)
├── loan-core/                   the domain — no framework
├── loan-console/                sanchay-los-console.jar
└── loan-web/                    sanchay-los.jar (executable: API + SPA)
    profile -Pweb also builds ../frontend as loan-frontend
```

| Module | Built by | Depends on |
|---|---|---|
| `loan-core` | default profile | HikariCP, Connector/J, Flyway, SLF4J/Logback, OpenPDF, Apache POI, Jackson, Spring Security Crypto (BCrypt only) |
| `loan-console` | default profile | `loan-core` |
| `loan-frontend` | `-Pweb` | npm, via `frontend-maven-plugin` |
| `loan-web` | `-Pweb` | `loan-core`, `loan-frontend`, `spring-boot-starter-web`, `-security`, `-validation`, `-actuator`, springdoc |

Build plugins: compiler (`release 21`), surefire, JaCoCo (85% line gate on `service` and
`dao`), `frontend-maven-plugin`, OWASP `dependency-check-maven`, Spring Boot repackaging.

## 2. `loan-core` package responsibilities

| Package | Contents |
|---|---|
| `model` | `Customer` and `LoanApplication` (encapsulated classes with validating setters and a `version`); records for everything else (`Disbursement`, `ApplicationHistory`, `ProductRules`, `RuleCheck`, `EligibilityResult`, `PageResult`, `ReconciliationReport`, `CoreBankingRecord`, `SystemAlert`, `UtilityRun`, `AuditEvent`, `AppUser`, `Branch`, `RequestContext`); enums `ApplicationStatus`, `Product`, `Role`, `KycStatus`, `RejectionStage`, `HistoryAction`, `AlertType`, `UtilityName`, `TriggerType` |
| `model.exception` | `LosException` plus eleven typed subclasses, each with a stable `code()` |
| `model.input` | Command records `CustomerInput`, `ApplicationInput`, `CalculatorInput` |
| `config` | `LosProperties`, `LosPropertiesLoader` (YAML + `${ENV:default}`), `CoreContext` (composition root) |
| `dao` | `TransactionManager`, `Jdbc`, `RowMapper`, one DAO per table, `ReportDao`, `DashboardDao` |
| `service` | `BusinessClock`, `CustomerService`, `ApplicationService`, `ReviewService`, `CreditApprovalService`, `DisbursementService`, `ApplicationFormService`, `ReportService`, `ReconciliationService`, `ProductConfigService`, `SystemSettingsService`, `UserService`, `AuditService`, `DashboardService`, `EmiCalculator`, `FoirCalculator`, `Access`, `FaultInjector`, `JsonSupport` |
| `service.eligibility` | `EligibilityEngine`, `EligibilityRule`, `EligibilityContext`, `Rules` (six rule classes) |
| `utility` | `IndianCurrencyFormatter`, `CsvWriter`, `PdfWriter`, `KycCrypto`, `PiiMasker`, `ReferenceGenerator`, `Verhoeff` |
| `utility.scheduler` | `UtilitySchedulerManager`, `OverdueReviewUtility`, `CoreDataPushUtility` |
| `verification` | `VerificationRunner` — the fourteen scenarios on `los_verify` |

The dependency rules and the ArchUnit assertions that enforce them are in
[03_SYSTEM_ARCHITECTURE.md](03_SYSTEM_ARCHITECTURE.md) §3.

## 3. `loan-web` package responsibilities

| Package | Contents |
|---|---|
| `web` | `LosWebApplication` (the entry point), `GlobalExceptionHandler`, `SpaForwardFilter` |
| `web.config` | `CoreBeans` (exposes the `CoreContext` graph as beans), `JacksonConfig` (money as strings, IST), `ObservabilityConfig` (health indicators and custom metrics) |
| `web.controller` | `AuthController`, `CustomerController`, `ApplicationController`, `MetaController`, `ReportController`, `UtilityController`, `AdminController`, `VerificationController` |
| `web.dto` | `Requests` (request records with Bean Validation), `Views` (response records) |
| `web.security` | `SecurityConfig`, `CurrentUser`, `LosPrincipal`, `LoginRateLimiter`, `SessionValidationFilter`, `PasswordChangeRequiredFilter`, `TraceIdFilter` |

There is **no service layer in `loan-web`**. A controller validates, resolves the current
user into a `RequestContext`, calls one domain service, and maps the result to a view
record. Any controller that starts to contain logic is a design error.

## 4. Bridging Spring and the composition root

```mermaid
flowchart TD
    subgraph spring["Spring container — loan-web only"]
        CTL["@RestController<br/>8 controllers, /api/v1"]
        SEC["Security filter chain<br/>@PreAuthorize"]
        BEANS["CoreBeans<br/>@Bean per service"]
    end
    subgraph plain["loan-core — no framework"]
        CTX["CoreContext<br/>composition root"]
        SVC["Services<br/>(the single instances)"]
        DAO["DAOs + TransactionManager"]
        SCH["UtilitySchedulerManager"]
    end
    CON["loan-console<br/>ConsoleApplication"]
    DB[("MySQL 8")]

    CTX -->|"1. los.yml, pool, Flyway,<br/>rule seeding, user bootstrap"| SVC
    CTX --> DAO
    CTX --> SCH
    BEANS -->|"exposes the SAME instances"| SVC
    CTL --> BEANS
    SEC --> CTL
    CON -->|"holds its own CoreContext,<br/>calls the same classes directly"| SVC
    SVC --> DAO --> DB
    SCH --> SVC

    style spring fill:#eef3f9,stroke:#1E4C7C
    style plain fill:#fdf6e3,stroke:#C9A227
    style CTX fill:#C9A227,color:#000
    style SVC fill:#1E4C7C,color:#fff
```

The arrow from `CoreBeans` is the whole trick: Spring does not *construct* any domain
object, it only publishes what `CoreContext` already built. So the browser and the terminal
reach byte-identical service instances, and the domain can be tested with no Spring context
at all.

`CoreContext` builds the entire domain by hand — pool, Flyway, rule seeding, user
bootstrap, every DAO, every service, the scheduler, and a shutdown hook. `CoreBeans` then
publishes those same instances:

```java
@Bean CoreContext coreContext(LosProperties props) { return new CoreContext(props); }
@Bean ApplicationService applicationService(CoreContext core) { return core.applicationService(); }
// ...one accessor per service
```

Spring owns the HTTP layer and injects domain services into controllers while owning none of
them. The consequences are the point of the design: the console and the API call the
*identical* objects; the domain can be tested with no Spring context; and the "no persistence
framework" rule stays enforceable.

Configuration comes from `los.yml` (imported into Spring with `spring.config.import`) plus
`application.yml` for Spring-specific settings, so both front ends read one source for the
core settings.

## 5. Controller conventions

| Convention | Detail |
|---|---|
| Base path | `/api/v1` |
| Request bodies | `record`s in `Requests`, annotated with Bean Validation |
| Response bodies | `record`s in `Views`, or a domain record where it is already a good shape |
| Status codes | `200`, `201` on create, `204` where there is no body |
| Current user | Injected through `CurrentUser`, which converts the `LosPrincipal` into a domain `RequestContext` |
| Authorisation | `@PreAuthorize` on the method, plus URL rules in `SecurityConfig`, plus the service's own `Access` checks |
| Pagination | `page` and `size` query parameters; `Views.PageView<T>` carries content, page, size, total elements and total pages |
| Errors | Never caught in the controller; `GlobalExceptionHandler` renders them |
| Documentation | springdoc generates `/v3/api-docs` and Swagger UI outside production |

Example, in full:

```java
@PostMapping("/{id}/review")
@PreAuthorize("hasRole('REVIEWER')")
public Views.ApplicationDetail review(@PathVariable long id,
                                     @Valid @RequestBody Requests.Decision body,
                                     HttpServletRequest request) {
    return detail(reviews.decide(id, body.decision(), body.reason(), currentUser.context(request)));
}
```

One line of real work. The decision, the maker–checker check, the transaction and the
history row all live in `ReviewService`.

## 6. Serialization

`JacksonConfig` settles three things that would otherwise cause subtle bugs:

| Setting | Why |
|---|---|
| `BigDecimal` serialized as a **string** | A JSON number becomes a double in JavaScript. `"100000.00"` cannot silently lose precision |
| Time zone pinned to Asia/Kolkata (`spring.jackson.time-zone`) | A `LocalDateTime` means the same thing to the server, the browser and the database |
| ISO-8601 dates and date-times, never timestamps | Readable in the API, in logs and in the OpenAPI document |

`spring.mvc.problemdetails.enabled: false` is deliberate: it keeps framework errors flowing
through `GlobalExceptionHandler` so the error shape never varies.

## 7. Transactions

Unchanged from the console build, because it is `loan-core`'s `TransactionManager`:

```java
tx.inTransaction(conn -> { /* every DAO call shares this connection */ });
```

* `setAutoCommit(false)` → body → `commit()`, `rollback()` on any exception.
* After-commit and after-rollback hooks — the Application Form PDF is moved into place only
  after the database agrees the document row exists, and deleted if it does not.
* Nested calls join the outer transaction.
* MySQL error 1062 is translated by **constraint name** into a typed domain error, so
  `uk_customer_mobile` becomes `DUPLICATE_MOBILE` with a message naming the existing
  customer.
* Isolation `READ COMMITTED`, set on the pool.

Spring's `@Transactional` is **not** used anywhere. The boundary is always a domain service
method, which is the only place that knows what one business operation is.

Transaction boundaries per operation are tabulated in
[06_DATABASE_DESIGN.md](06_DATABASE_DESIGN.md) §2.8.

## 8. Security components

| Component | Responsibility |
|---|---|
| `SecurityConfig` | The filter chain: CSRF cookie-to-header, session management with id rotation, URL role rules, security headers, and 401/403 rendered as `problem+json` |
| `TraceIdFilter` | A trace id per request, into the MDC, the response header and every error payload |
| `SessionValidationFilter` | Re-checks on **every** request that the account is active, with unchanged roles and password generation, and enforces the absolute session limit |
| `PasswordChangeRequiredFilter` | Blocks everything but change-password and sign-out while `mustChangePassword` is set |
| `LoginRateLimiter` | Per-IP token bucket in front of sign-in |
| `CurrentUser` / `LosPrincipal` | The bridge from the Spring principal to the domain `RequestContext` |

Details, including the exact header values and URL rules, are in
[14_SECURITY_DESIGN.md](14_SECURITY_DESIGN.md) and
[11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md).

## 9. Serving the SPA

The front-end bundle is on the classpath at `/static`. `SpaForwardFilter` forwards any
unknown non-API, non-actuator path to `index.html`, so a client-side route survives a page
refresh or a pasted link while `/api/**` and `/actuator/**` keep their real 404s.

| Setting | Value | Why |
|---|---|---|
| `spring.web.resources.cache.cachecontrol.max-age` | `365d` | Vite's filenames are content-hashed, so the bundle is immutable |
| `index.html` | not cached | A new deployment is picked up on the next load |
| `server.compression` | on, for JSON, CSS, JS, HTML, SVG | — |
| `server.servlet.multipart.enabled` | `false` | There is no upload; disabling it removes the attack surface |

## 10. Background utilities under the web module

`UtilitySchedulerManager` is created by `CoreContext`, so it behaves identically whether it
is started by the console or by the web application:

| Utility | Schedule |
|---|---|
| Overdue Review | initial delay to the next `OVERDUE_RUN_TIME` (IST), then `scheduleAtFixedRate` every 24 h |
| CoreDataPush | `scheduleWithFixedDelay`, `CORE_PUSH_INTERVAL_SECONDS` (default 15 s) |

Saving a new schedule re-submits the task at once. `server.shutdown: graceful` plus the
scheduler's own `shutdown()` and `awaitTermination(30 s)` mean a cycle in flight finishes
rather than being killed mid-transaction.

Running more than one web instance against one database is safe — `GET_LOCK` and
`FOR UPDATE SKIP LOCKED` see to that — but only one should have
`LOS_UTILITIES_ENABLED=true` to keep the run log readable.

## 11. Observability

`ObservabilityConfig` registers:

| Signal | Detail |
|---|---|
| Health | Database connectivity and utility liveness, under `/actuator/health`, with liveness and readiness probes |
| Metrics | `los.corepush.pending`, `los.corepush.missing`, `los.utility.runs`, alongside the standard JVM and HTTP meters |
| Info | Application name and description |
| Logging | `%5p [%X{traceId:-}]`, so a trace id from a user's error report finds the request; ECS structured JSON in production |

Health and info are public; the rest of `/actuator/**` requires `ADMIN`.

## 12. Extension points

| To add… | Change |
|---|---|
| An endpoint over existing logic | One controller method plus a `Views` record. No service change |
| A new eligibility rule | One class in `service.eligibility`, one line in `Rules.all()`, one unit test. Both front ends pick it up |
| A new report | A block in `sql/reports.sql` with its `@REPORT`, `@PARAMS` and `@SORT` markers. No Java change, and the Reports page lists it automatically |
| A new product | A `Product` constant plus a `los.yml` defaults block; versioning follows |
| A new status | A constant, its row in the `ApplicationStatus` transition table, the `chk_app_status` CHECK, and the services that drive the new edge |
| A new background utility | A class in `utility.scheduler`, a `UtilityName` constant, the `chk_run_utility` CHECK, registration in `UtilitySchedulerManager` |

Related: [03_SYSTEM_ARCHITECTURE.md](03_SYSTEM_ARCHITECTURE.md) · [09_API_DOCUMENTATION.md](09_API_DOCUMENTATION.md) · [13_BUSINESS_LOGIC.md](13_BUSINESS_LOGIC.md)
