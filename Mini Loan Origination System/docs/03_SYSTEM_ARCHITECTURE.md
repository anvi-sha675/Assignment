# 03 — System architecture

The whole product in one view. Front-end internals are in
[04_FRONTEND_ARCHITECTURE.md](04_FRONTEND_ARCHITECTURE.md), server internals in
[05_BACKEND_ARCHITECTURE.md](05_BACKEND_ARCHITECTURE.md). Rendered diagram:
[`architecture.svg`](architecture.svg).

---

## 1. The system

```mermaid
flowchart LR
    subgraph clients["Clients"]
        B["Browser SPA<br/>React 18 + TypeScript"]
        C["Console app<br/>ConsoleApplication"]
    end
    subgraph web["loan-web — Spring Boot: HTTP, DI, security only"]
        F["Security filter chain<br/>session, CSRF, CSP, RBAC,<br/>trace id, session validation"]
        R["REST controllers /api/v1<br/>DTO records, ProblemDetail"]
    end
    subgraph core["loan-core — framework-free"]
        CTX["CoreContext<br/>composition root"]
        S["service<br/>rules, workflow, reports, access"]
        U["utility.scheduler<br/>ScheduledExecutorService"]
        D["dao<br/>PreparedStatement + TransactionManager"]
        M["model<br/>entities, enums, records, exceptions"]
    end
    DB[("MySQL 8 — los")]
    V[("MySQL 8 — los_verify<br/>isolated, reset per run")]
    FS[("data/<br/>documents, exports")]

    B -- "HTTPS JSON, session cookie" --> F --> R --> S
    C -- "direct Java calls" --> S
    R -.-> CTX
    C -.-> CTX
    S --> D --> DB
    U --> S
    U --> D
    S --> FS
    S -. "Verification Center" .-> V
```

One jar, `sanchay-los.jar`, serves the API **and** the built SPA from
`classpath:/static`, so there is nothing to deploy alongside it and no CORS to configure.

## 2. Modules

| Module | Artifact | Contains | Depends on |
|---|---|---|---|
| `loan-core` | `loan-core-1.0.0.jar` | The entire domain: model, DAOs, services, eligibility engine, scheduled utilities, verification runner, Flyway migrations. **No framework** | HikariCP, Connector/J, Flyway, SLF4J, OpenPDF, POI, Jackson, Spring Security Crypto (BCrypt only) |
| `loan-console` | `sanchay-los-console.jar` | The menu-driven console | `loan-core` |
| `loan-frontend` | `loan-frontend-1.0.0.jar` (the built SPA) | React + TypeScript sources, built by Vite and packaged as a resource jar | — |
| `loan-web` | `sanchay-los.jar` (executable) | REST controllers, DTOs, security, error handling, observability, SPA forwarding | `loan-core`, `loan-frontend`, Spring Boot 3.4.1 |

`loan-core` and `loan-console` build with the default profile; `-Pweb` adds `../frontend`
and `loan-web` to the module list, which is why the console deliverable can be built and
shipped without Node ever being installed.

## 3. Layers and the dependency rule

```
browser ──▶ loan-web ──▶ service ──▶ dao ──▶ MySQL
console ─────────────────┘            │
                          ├──▶ eligibility
                          ├──▶ utility (helpers)
                          └──▶ model ◀── everything (leaf)
```

Dependencies point inwards only. These rules are asserted by `ArchitectureTest` (ArchUnit)
and the build fails if one is broken:

| Rule | Why |
|---|---|
| `dao` imports no `service`, `utility` or front-end package | Keeps persistence replaceable; prevents circular reasoning inside transactions |
| `model` imports nothing from the project | Safe to use anywhere, including tests and DTO mapping |
| `utility` helpers use no service or DAO | They are pure functions on values |
| `service` imports no `utility.scheduler`, `web` or `console` package | A service does not know who called it or that it is being scheduled |
| No JPA, Hibernate, Spring Data, jOOQ or MyBatis anywhere | Project constraint: plain JDBC |
| Only `BusinessClock` calls `now()`-style methods | The business date is the single source of "now" |
| No `double` or `float` field in `model` | Money correctness |

`loan-web` depends on `loan-core`; nothing in `loan-core` knows that `loan-web` exists.

## 4. Composition root and Spring

`CoreContext` builds the whole domain by hand: it reads `los.yml`, opens the HikariCP pool,
runs Flyway, seeds product rules and the bootstrap or demo users, instantiates every DAO
and service, starts `UtilitySchedulerManager`, and registers a shutdown hook.

`CoreBeans` in `loan-web` then exposes those **same instances** as Spring beans:

```java
@Bean CoreContext coreContext(...) { ... }
@Bean ApplicationService applicationService(CoreContext core) { return core.applicationService(); }
// ... one bean per service
```

Spring therefore manages the HTTP layer and injects domain services into controllers, while
owning none of them. The practical consequence: the console and the API call the *identical*
objects, so a rule proved in one is proved in both, and the domain can be unit-tested with
no Spring context at all.

## 5. Request path

```mermaid
sequenceDiagram
    actor U as User
    participant SPA as React SPA
    participant TF as TraceIdFilter
    participant SEC as Security filter chain
    participant SV as SessionValidationFilter
    participant PC as PasswordChangeRequiredFilter
    participant CTL as Controller
    participant S as Service
    participant TM as TransactionManager
    participant DB as MySQL

    U->>SPA: click "Submit"
    SPA->>TF: POST /api/v1/applications/42/submit<br/>cookie + X-XSRF-TOKEN
    TF->>TF: assign a trace id, put it in the MDC
    TF->>SEC: CSRF, authentication, URL role rules
    SEC->>SV: is this session still valid?
    SV->>PC: is a password change outstanding?
    PC->>CTL: @PreAuthorize("hasRole('LOAN_OFFICER')")
    CTL->>S: submit(id, requestContext)
    S->>S: Access.requireAny, maker-checker
    S->>TM: inTransaction
    TM->>DB: BEGIN, FOR UPDATE, rules, guarded UPDATE, history, COMMIT
    S-->>CTL: result
    CTL-->>SPA: 200 JSON (or problem+json with the same trace id)
    SPA->>SPA: TanStack Query invalidates the affected keys
    SPA-->>U: updated screen + toast
```

Authorisation appears **three** times on that path on purpose: a URL rule rejects before
the request body is even parsed, `@PreAuthorize` guards the method, and the service
re-checks because the console and the scheduler call it too. Only the service layer can
evaluate maker–checker, because only it has loaded the application.

## 6. The filter chain

| Order | Filter | Responsibility |
|:-:|---|---|
| 1 | `TraceIdFilter` | Assigns a trace id, adds it to the MDC and to the response header, so a log line and an error payload can be correlated |
| 2 | CSRF (`SpaCsrfTokenRequestHandler`) | Validates `X-XSRF-TOKEN` against the `XSRF-TOKEN` cookie on every state-changing request |
| 3 | `CsrfCookieFilter` | Forces the deferred token to load so the cookie is always present |
| 4 | Authentication / `SecurityContext` | Loads the session principal (`LosPrincipal`) |
| 5 | URL authorisation | Role rules evaluated before the body is read |
| 6 | `SessionValidationFilter` | Re-checks on **every** request that the account is still active, with the same roles and the same password generation, and enforces the absolute session limit |
| 7 | `PasswordChangeRequiredFilter` | Blocks everything except the change-password and sign-out endpoints while `mustChangePassword` is set |
| 8 | `SpaForwardFilter` | Forwards unknown non-API paths to `index.html` so client-side routes survive a refresh |

Unauthenticated API calls get a **401 `application/problem+json`**, never a redirect to a
login page — a redirect would corrupt a `fetch` result.

## 7. Concurrency model

Identical to the console build, because it lives in `loan-core`:

| Mechanism | Where |
|---|---|
| `SELECT … FOR UPDATE` | Every row about to change state |
| Optimistic `version` guard | `UPDATE … AND status = ? AND version = ?`; zero rows → 409 `CONCURRENT_MODIFICATION` |
| `FOR UPDATE SKIP LOCKED` | CoreDataPush claiming, so several instances share the queue |
| `ReentrantLock` + MySQL `GET_LOCK` | Overdue Review; a second run is recorded as `SKIPPED` |
| Unique keys | The final backstop: `active_key`, disbursement application / reference / idempotency key, alert per type, core record per application |
| Locked sequence rows | Gap-free numbering, never `MAX(id)+1` |

Isolation is `READ COMMITTED`. The web layer is stateless apart from the HTTP session, so
scaling out is a matter of sharing the session store and running the utilities in exactly
one instance.

## 8. Error contract

Every failure — domain, framework or unexpected — is rendered by
`GlobalExceptionHandler` as RFC 7807 `application/problem+json`:

```json
{
  "type": "https://sanchay-los/errors/maker-checker-violation",
  "title": "Forbidden",
  "status": 403,
  "detail": "Maker-checker: you created or submitted PL/BR001/2026/000012, so a different user must review it.",
  "instance": "/api/v1/applications/12/review",
  "code": "MAKER_CHECKER_VIOLATION",
  "traceId": "9f2c1ab4"
}
```

`spring.mvc.problemdetails.enabled` is deliberately `false` so that framework errors flow
through the same handler and the shape never varies. Full catalogue:
[15_ERROR_HANDLING.md](15_ERROR_HANDLING.md).

## 9. Observability

| Signal | Where |
|---|---|
| Health | `GET /actuator/health` — database connectivity plus utility liveness; `/health/liveness` and `/health/readiness` probes |
| Info | `GET /actuator/info` — application name and description |
| Metrics | `GET /actuator/metrics` — including `los.corepush.pending`, `los.corepush.missing`, `los.utility.runs` |
| Trace id | `%5p [%X{traceId:-}]` in every log line and in every error payload |
| Logs | Plain text in `dev`/`demo`; **ECS structured JSON** in `prod` |

Health and info are public; everything else under `/actuator/**` requires `ADMIN`.

## 10. Profiles

| | `dev` | `demo` | `prod` |
|---|:-:|:-:|:-:|
| Demo data (`V3`) | no | yes | no |
| Demo users | no | yes | no |
| Fault injection | no | yes | no |
| Verification Center | no | yes | no |
| Swagger UI and `/v3/api-docs` | yes | yes | **no** |
| Session cookie `Secure` | no | no | **yes** |
| `KYC_ENC_KEY` | optional (a dev key, with a warning) | optional | **mandatory** |
| Logs | plain text | plain text | ECS JSON |

Set with `SPRING_PROFILES_ACTIVE` for the web module and `LOS_PROFILE` for the core; keep
the two the same.

## 11. Build and packaging

```
backend/  ./mvnw -Pweb package
   ├── loan-core      ──▶ loan-core-1.0.0.jar
   ├── loan-console   ──▶ sanchay-los-console.jar
   ├── ../frontend    ──▶ vite build ──▶ dist/ ──▶ loan-frontend-1.0.0.jar (classpath:/static)
   └── loan-web       ──▶ sanchay-los.jar   (API + SPA, executable)
```

`frontend-maven-plugin` installs Node locally and runs `npm ci && npm run build` inside the
Maven build, so CI needs no separate front-end step. `-DskipFrontend=true` skips it when
only the server has changed.

Static assets are content-hashed and served with a one-year cache
(`spring.web.resources.cache.cachecontrol.max-age=365d`); `index.html` is not cached, so a
new deployment is picked up on the next load.

## 12. Why this architecture

| Decision | Rationale |
|---|---|
| One jar for API and SPA | No CORS, no second deployment unit, no reverse-proxy rewriting for client routes |
| Spring for HTTP only | Keeps the domain framework-free and testable without a context, and makes "the console and the API share one brain" literally true |
| Hand-written transactions | The requirement is explicit transaction control with visible rollback; an annotation would hide what has to be demonstrated |
| Authorisation three times | A URL rule is cheap and early, `@PreAuthorize` documents the method, the service is the only layer that can judge maker–checker |
| Money as JSON strings | Removes any chance of a double in the browser silently changing a rupee figure |
| SPA served from the jar with a strict CSP | Self-hosted fonts and no inline scripts mean the CSP needs no `unsafe-inline` |

Related: [04_FRONTEND_ARCHITECTURE.md](04_FRONTEND_ARCHITECTURE.md) · [05_BACKEND_ARCHITECTURE.md](05_BACKEND_ARCHITECTURE.md) · [23_DESIGN_DECISIONS.md](23_DESIGN_DECISIONS.md) · [`../../docs/OVERALL_ARCHITECTURE.md`](../../docs/OVERALL_ARCHITECTURE.md)
