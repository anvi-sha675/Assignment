# Technology stack

Everything the product is built with, the version it is pinned to, and why that choice was
made. "Both" means the dependency is used by the console build **and** the web build.

---

## 1. At a glance

| Layer | Technology | Version |
|---|---|---|
| Language (server) | Java | **21** (`maven.compiler.release=21`) |
| Build | Maven, via the committed wrapper | 3.9.x wrapper |
| Web framework | Spring Boot — HTTP, DI and security **only** | 3.4.1 |
| Persistence | **Plain JDBC** — `PreparedStatement`, own `TransactionManager` | `java.sql` |
| Connection pool | HikariCP | via Spring Boot |
| Migrations | Flyway | via Spring Boot |
| Database | MySQL | 8.0.16+ (8.4 tested) |
| JDBC driver | MySQL Connector/J | via Spring Boot |
| Password hashing | Spring Security Crypto (BCrypt, used as a library) | via Spring Boot |
| PDF | OpenPDF | pinned in the parent POM |
| Excel | Apache POI (`poi-ooxml`) | pinned in the parent POM |
| JSON (server) | Jackson | via Spring Boot |
| Logging | SLF4J over Logback | via Spring Boot |
| API documentation | springdoc-openapi (webmvc-ui) | pinned in the parent POM |
| Language (browser) | TypeScript | 5.7.2 |
| UI library | React | 18.3.1 |
| Front-end build | Vite | 6.0.5 |
| Routing | React Router | 6.28.0 |
| Server state | TanStack Query | 5.62.7 |
| Forms | React Hook Form + `@hookform/resolvers` | 7.54.1 / 3.9.1 |
| Schema validation | Zod | 3.24.1 |
| Charts | Recharts | 2.15.0 |
| Icons | lucide-react | 0.468.0 |
| Fonts (self-hosted) | IBM Plex Sans, IBM Plex Mono, Source Serif 4, Plus Jakarta Sans via `@fontsource` | 5.1.0 / 5.3.0 |
| Styling | CSS Modules over design tokens | — |
| Tests (Java) | JUnit 5, AssertJ, ArchUnit, JaCoCo | ArchUnit and JaCoCo 0.8.12 pinned |
| Tests (browser) | Vitest, Playwright | 2.1.8 / 1.49.1 |
| Lint | ESLint 9 + typescript-eslint 8 | 9.17.0 / 8.18.1 |
| Node (development and the Maven front-end build) | Node.js | 22 LTS |
| Security scanning | OWASP `dependency-check-maven` | 11.1.1 |
| CI | GitHub Actions | — |

---

## 2. Server

### 2.1 Java 21 — *both*

Used for: records throughout the model and the DTOs, sealed-style enum tables, switch
expressions, text blocks for SQL, and the virtual-thread-friendly structure of the
schedulers.

| Why 21 | |
|---|---|
| Records | The domain is mostly immutable value objects; records remove a vast amount of boilerplate from `RuleCheck`, `Disbursement`, `ProductRules`, every DTO |
| `EnumMap` / `EnumSet` with modern switch | The state machine reads as a table rather than a chain of `if`s |
| LTS | 21 is a long-term-support release |

Java 17 will **not** run the artefacts: the build targets 21 and a 17 JVM fails with
`UnsupportedClassVersionError … class file version 65.0`.

### 2.2 Spring Boot 3.4.1 — *web build only*

Used for **three things, deliberately**: the HTTP layer, dependency injection in
`loan-web`, and Spring Security's filter chain. Not used for persistence, not used for
transactions, and not used at all inside `loan-core`.

| Starter | For |
|---|---|
| `spring-boot-starter-web` | The embedded server, MVC, Jackson |
| `spring-boot-starter-security` | The filter chain, CSRF, method security, BCrypt |
| `spring-boot-starter-validation` | Bean Validation on the DTO records |
| `spring-boot-starter-actuator` | Health, info, metrics |

In the console build the Spring Boot parent POM is used **only** for dependency version
management; `spring-security-crypto` is pulled in as a plain library for BCrypt. There is no
container in that build.

### 2.3 Plain JDBC — *both*

| Why no ORM | |
|---|---|
| Project constraint | No JPA, Hibernate, Spring Data, jOOQ or MyBatis. `ArchitectureTest` fails the build if one appears |
| The design needs the SQL | Guarded updates with a version predicate, `FOR UPDATE SKIP LOCKED`, `ON DUPLICATE KEY UPDATE` with `useAffectedRows`, stored generated columns, `GET_LOCK` — an ORM hides or fights all of these |
| Explicit transactions are the deliverable | `TransactionManager` with visible `commit` and `rollback`, plus after-commit and after-rollback hooks |

What replaces the ORM: one DAO per table, an own `RowMapper`, a `Jdbc` binding helper, and
`sql/reports.sql` for the reports. About the same amount of code an ORM mapping layer would
have taken, with none of the surprises.

### 2.4 HikariCP and Flyway — *both*

HikariCP provides the pool (`DB_POOL_SIZE`, default 12) with `READ COMMITTED` set on it.
Flyway runs `V1__schema.sql`, `V2__seed_reference.sql`, and `V3__demo_data.sql` in the demo
profile, recording them in `flyway_schema_history`. Migrations are forward-only.

Deliberately **not** migrated in SQL: product rules (seeded from `los.yml` by
`ProductConfigService`) and users (from environment variables), so no credential and no
duplicated default ever lands in a migration file.

### 2.5 MySQL 8.0.16+ — *both*

| Feature relied on | Why the floor is 8.0.16 |
|---|---|
| **Enforced `CHECK` constraints** | 8.0.16 is the first release that enforces rather than ignores them. The design puts business rules in the schema, so this is not optional |
| Stored generated columns | `active_key` turns "one active application" into a unique index |
| `FOR UPDATE SKIP LOCKED` | Lets core-push instances share a queue without blocking |
| `ON DUPLICATE KEY UPDATE` + `useAffectedRows` | Lets the utilities count only genuinely **new** rows |
| `GET_LOCK` | Serialises the daily utility across instances |
| `utf8mb4` with a `_0900_` collation | Correct Unicode, including names and the rupee sign |
| `REGEXP_LIKE` with case sensitivity | The PAN format check |

### 2.6 OpenPDF and Apache POI — *both*

OpenPDF renders the Application Form and the disbursement receipt. POI writes the XLSX
export with **numeric** cells and an Indian number format
(`[>=10000000]##,##,##,##0.00`), because a spreadsheet is computed on while a CSV is read.

### 2.7 Jackson — *web build*

Configured in `JacksonConfig` to do three things that would otherwise cause subtle bugs:
serialise `BigDecimal` as a **string**, pin the time zone to Asia/Kolkata, and use ISO-8601
rather than timestamps.

### 2.8 springdoc-openapi — *web build*

Generates `/v3/api-docs` and Swagger UI from the controllers, scanning
`com.sanchay.los.web.controller`. **Disabled in the production profile.** The committed
[`openapi.json`](../Mini%20Loan%20Origination%20System/docs/openapi.json) and
[`10_OPENAPI_SPECIFICATION.yaml`](../Mini%20Loan%20Origination%20System/docs/10_OPENAPI_SPECIFICATION.yaml)
are snapshots of that generated document.

### 2.9 Logback — *both*

Console build: a file appender at `INFO` plus a terminal appender filtered to `ERROR`, so the
menu stays clean. Web build: plain text in `dev`/`demo`, **ECS structured JSON** in
production, with the trace id in every line (`%5p [%X{traceId:-}]`).

---

## 3. Browser — *web build only*

### 3.1 React 18 and TypeScript 5.7

`tsc -b` runs as part of `npm run build`, so a type error fails the build rather than
reaching a user.

### 3.2 Vite 6

| Setting | Why |
|---|---|
| `assetsInlineLimit: 0` | **Nothing is inlined**, which is what allows a CSP with no `unsafe-inline` |
| Content-hashed filenames | Assets can be cached for a year while `index.html` is not cached |
| `server.proxy` for `/api` and `/actuator` | Development against the real backend with no CORS |
| `watch.ignored` for `target/` | This folder is also a Maven module; watching jars there crashes the dev server with `EBUSY` on Windows |

### 3.3 TanStack Query 5

Chosen **instead of** a state-management library. Almost all state in this application is
server state, so a store would mostly be a cache with a second source of truth. Query keys
are hierarchical and derived from the URL; mutations invalidate the narrowest set of keys
that could have changed.

### 3.4 React Hook Form + Zod

Zod schemas mirror the server's Bean Validation, so the user gets immediate feedback and the
server remains authoritative. `ApiError.fieldMap()` turns the server's `errors[]` array
straight into form errors, so a server-side refusal lands on the field that caused it.

### 3.5 Recharts

Charts only. Geometry converts amounts to JS numbers to draw pixels; **every displayed
amount is the exact string from the server**. No decision is ever made on a JS number.

### 3.6 Self-hosted fonts, CSS Modules, no UI kit

| Choice | Why |
|---|---|
| `@fontsource` packages, bundled | No third-party origin, so the CSP needs no font exception |
| CSS Modules over one token file | Locally scoped class names; dead CSS is obvious; one place defines the palette and the type scale |
| No stock component kit | A kit would inject inline styles (fighting the CSP), bring a design language that is not this one, and hide markup that accessibility depends on |

The palette: sapphire `#0E2A47`, blue `#1E4C7C`, gold `#C9A227`, with tabular numerals
everywhere a figure appears.

---

## 4. Testing

| Tool | Scope | Note |
|---|---|---|
| **JUnit 5 + AssertJ** | Unit and integration, both builds | — |
| **A real local MySQL** | Integration | Not an in-memory substitute: the design depends on `CHECK` constraints, generated columns, `SKIP LOCKED`, `useAffectedRows` and `GET_LOCK`, none of which behave the same elsewhere |
| **ArchUnit** | 7 architecture rules | Layering, no ORM, clock discipline, no floating-point money |
| **JaCoCo 0.8.12** | Coverage | Gate: 85% lines on `service` and `dao`, enforced |
| **MockMvc** | Web security and API, 30 tests | Role matrix, CSRF, headers, path traversal, strict parsing |
| **Vitest 2.1.8** | Front-end units, 15 tests | Formatting, against the same cases as the Java formatter |
| **Playwright 1.49.1** | End to end, 4 tests | Real Chromium against the real jar; also writes the 17 evidence screenshots |
| **`VerificationRunner`** | 14 scenarios | On an isolated schema, runnable from the UI or the console |

No Docker: the application and every suite run against a local MySQL, and CI uses the MySQL
preinstalled on the runner.

---

## 5. Build and tooling

| Tool | Role |
|---|---|
| Maven wrapper (`mvnw`, `mvnw.cmd`) | Committed, so Maven need not be installed |
| `frontend-maven-plugin` 1.15.1 | Installs Node locally and runs `npm ci && npm run build` inside the Maven build, so CI needs no separate front-end step and a release cannot ship a stale bundle |
| `maven-surefire-plugin` | Test execution |
| `dependency-check-maven` 11.1.1 | OWASP scan in CI, failing above CVSS 9 |
| Spring Boot repackaging | Produces the executable `sanchay-los.jar` |
| ESLint 9 + typescript-eslint 8 | `--max-warnings 0`; `no-console: error` |
| PowerShell helper scripts | `LosEnv.ps1`, `run-console.ps1`, `run-backend.ps1` — load `.env`, check Java and MySQL, build if needed |
| `docs/tools/` | Node and Python scripts that regenerate the diagrams, the design PDF, the test-case spreadsheet and the slide deck |

| Profile | Builds |
|---|---|
| default | `loan-core`, `loan-console` |
| `-Pweb` | adds `../frontend` and `loan-web` |
| `-DskipFrontend=true` | skips the npm build when only the server changed |

---

## 6. CI — GitHub Actions

`.github/workflows/ci.yml`, on every push to `main` and every pull request. No containers.

| Job | Does |
|---|---|
| `backend` | Starts the runner's MySQL, creates `los_test` and `los_web`, runs `verify` and then `verify -Pweb -DskipFrontend=true`, both with the coverage gate; uploads surefire and JaCoCo reports |
| `frontend` | `npm ci`, lint, typecheck, unit tests, build |
| `e2e` | Builds the web jar, starts it, waits for `/actuator/health`, runs Playwright, then **restarts the jar and asserts the application row count is unchanged**; uploads evidence and the Playwright report |
| `security` | OWASP dependency check; uploads the report |

---

## 7. Runtime requirements

| Build | Needs | Does **not** need |
|---|---|---|
| Console | JDK 21, MySQL 8.0.16+ | Node, a web server, a container runtime |
| Web | JDK 21, MySQL 8.0.16+ | Node at runtime, a separate static host, a container runtime. Node 22 is needed only for front-end *development* |

---

## 8. Dependency policy

| Policy | Detail |
|---|---|
| Versions pinned | Front-end dependencies are pinned exactly in `package.json` with `package-lock.json` committed; `npm ci` everywhere. Server versions come from the Spring Boot parent or are pinned in the parent POM |
| No CDN | Fonts, icons and scripts are bundled, so there is **no third-party origin at runtime** |
| Minimal surface | Nothing is added for convenience. There is no client-side state library, no UI kit, no ORM, no mapper, no utility library |
| Scanned | OWASP dependency check in CI |
| Forbidden | Any persistence framework. `ArchitectureTest` enforces it |

---

## 9. What was deliberately not used

| Not used | Instead | Why |
|---|---|---|
| JPA / Hibernate / Spring Data / jOOQ / MyBatis | Plain JDBC with hand-written DAOs | Project constraint, and the design depends on SQL an ORM hides |
| `@Transactional` | `TransactionManager.inTransaction` | The requirement is to demonstrate explicit transactions with visible rollback |
| A JWT | A server-side session with an `HttpOnly` cookie | Instant revocation: a disabled user must stop at their next click |
| Redux, Zustand, MobX | TanStack Query plus the URL | Nearly all state is server state |
| Material UI, Chakra, Tailwind | CSS Modules over tokens | Inline styles fight the CSP; a kit brings the wrong design language |
| Lodash, Moment, date-fns | The standard library, `Intl`, and a small `format.ts` | Each would be a dependency for a handful of lines |
| A CDN for fonts or icons | Bundled, self-hosted | Keeps the CSP strict and removes a third-party origin |
| Docker / Kubernetes | A plain Java process | Nothing in the product needs it; CI runs the same way a developer does |
| An in-memory test database | A real MySQL 8 | H2 and friends do not implement the features this design relies on |
| A separate static host for the SPA | One jar serving both | No CORS, one artefact, no version skew |
| Spring's scheduler | `ScheduledExecutorService` | Required to be explicit, and `loan-core` has no Spring |

Each of these is an "absence by decision", not an oversight — the reasoning is recorded in
[`…/docs/23_DESIGN_DECISIONS.md`](../Mini%20Loan%20Origination%20System/docs/23_DESIGN_DECISIONS.md).

Related: [OVERALL_ARCHITECTURE.md](OVERALL_ARCHITECTURE.md) · [PROJECT_COMPARISON.md](PROJECT_COMPARISON.md) · [PROJECT_ROADMAP.md](PROJECT_ROADMAP.md)
