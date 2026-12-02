# 01 — Project overview

> **Sanchay LOS — Mini Loan Origination System**
> Web build: React 18 SPA + Spring Boot REST API over a shared Java domain, on MySQL 8.

| | |
|---|---|
| Product name | Sanchay LOS |
| Version | 1.0.0 |
| Modules | `loan-core`, `loan-console`, `loan-web`, `loan-frontend` |
| Language / runtime | Java 21 (`maven.compiler.release=21`), Node 22 LTS for front-end development only |
| Web framework | Spring Boot 3.4.1 — used for HTTP, dependency injection and security **only** |
| Persistence | `java.sql` only — HikariCP, `PreparedStatement`, hand-written `TransactionManager`. No JPA, Hibernate, Spring Data, jOOQ or MyBatis |
| Database | MySQL 8.0.16+ / 8.4, InnoDB, utf8mb4, enforced `CHECK` constraints, Flyway migrations |
| Front end | React 18, TypeScript 5.7, Vite 6, TanStack Query, React Router 6, Recharts, CSS Modules |
| Business time zone | Asia/Kolkata, regardless of the host clock |
| Money | `BigDecimal` in Java, `DECIMAL(15,2)` in MySQL, **strings** in JSON. The browser never does arithmetic on money |
| Packaging | One jar, `sanchay-los.jar`, serving both the API and the built SPA |

---

## 1. What a Loan Origination System is

A Loan Origination System (LOS) is the software a lender uses to carry a loan from
*"a customer walks in and asks"* to *"the money has been paid out and the core banking
system knows about it"* — recording **who did what, when and why** at every step.

Sanchay LOS does this for two products, **Personal** and **Education** loans, through two
front ends that share one set of business rules.

## 2. The journey in one picture

```mermaid
flowchart LR
    A([Customer applies]) --> B[DRAFT]
    B -->|submitted, rules pass| C[UNDER_REVIEW]
    B -->|rules fail| R[REJECTED]
    C -->|reviewer approves| D["APPROVED<br/>(Credit Approval)"]
    C -->|reviewer rejects| R
    D -->|credit officer rejects| R
    D -->|money paid out| E[DISBURSED]
    E -->|background utility| F[CORE_BANKING_PUSH]
    F --> G([EXIT])
```

Two details that shape everything else:

* **Rejection remembers where it happened.** The stage (`SUBMISSION`, `UNDER_REVIEW` or
  `CREDIT_APPROVAL`) and the reason are stored.
* **The last two stages are not human steps.** Once money is disbursed, a background
  utility books the loan into the core banking table and closes it as `EXIT`. No person can
  trigger those, however they are authorised.

## 3. Two front ends, one brain

```mermaid
flowchart TD
    WEB["Browser<br/>React 18 + TypeScript"] -->|"fetch, session cookie, CSRF"| API
    CON["Terminal<br/>menu-driven console"] -->|direct Java calls| CORE
    API["loan-web<br/>Spring Boot REST API /api/v1<br/>security, CSRF, rate limiting"] --> CORE
    CORE["loan-core<br/>business rules, state machine,<br/>eligibility engine, DAOs"] -->|"JDBC, bound parameters only"| DB[("MySQL 8<br/>Flyway-managed")]
```

`loan-core` holds **all** the business logic. The console calls it directly; the REST
controllers call the same instances, exposed as Spring beans. There is exactly one
implementation of every rule, so the two front ends cannot disagree — and a scenario proved
in one is proved in both.

This folder documents the **web build**. The backend-and-console-only deliverable has its
own documentation set in [`../../backend/docs/`](../../backend/docs/), and the two are
compared in [`../../docs/PROJECT_COMPARISON.md`](../../docs/PROJECT_COMPARISON.md).

## 4. What the web build adds

| Module | Responsibility |
|---|---|
| `loan-web` | REST API under `/api/v1` (63 operations), session authentication, CSRF, security headers, per-IP sign-in rate limiting, RFC 7807 error rendering, trace ids, Actuator health and metrics, Swagger UI outside production, and serving the built SPA |
| `loan-frontend` | The browser application: twenty screens, a four-step application wizard with a live eligibility calculator, role-aware navigation, queues, reports with charts and a View SQL drawer, the Verification Center, print stylesheets |

Both are additive. `loan-core` is byte-for-byte the same domain in both builds apart from
documentation comments.

## 5. Capabilities

| Area | What the web application does |
|---|---|
| Customers | Create and edit in a drawer, search, Customer 360 with application history, audited full-KYC reveal |
| Applications | Four-step wizard with eligibility, EMI and FOIR recalculated as you type; submit; detail page with a stage tracker and seven tabs (assessment, rules, schedule, history, documents, alerts, core banking) |
| Queues | Review, credit approval and disbursement, each with ageing and the actions that role may take |
| Decisions | Approve or reject with a reason; credit approval generating the Application Form PDF; disbursement with typed confirmation and an idempotency key |
| Documents | Application Form and receipt, as a PDF download and as a print view |
| Reports | Six SQL reports with URL-synced filters, totals, charts, CSV / Excel / print export, and a **View SQL** drawer showing the exact parameterised query |
| Core banking | The simulated core table and a live reconciliation panel |
| Utilities | Schedules, run log, alerts, acknowledgement, CSV exports, "run now" |
| Administration | Users and roles, product rules with a diff view, business date, utility schedule, fault injection |
| Audit | The full security audit log, filterable by type, user and date |
| Verification | The fourteen scenarios, run from the browser against an isolated schema |

## 6. Out of scope

Real payment rails, document upload, credit-bureau integration, collections, multi-currency
and customer self-service. There is **no public sign-up**: accounts are created by an
administrator only. Disbursement is simulated, and `ng_core_banking` stands in for the
bank's core system.

## 7. Non-functional stance

* **Auditability first.** Every state change writes an `application_history` row; every
  security-relevant event writes an `audit_log` row on the **real** clock.
* **The database is the last line of defence.** Every service rule is also a `CHECK`, a
  `UNIQUE` key or a generated column.
* **Money never touches floating point.** `BigDecimal` in Java, `DECIMAL(15,2)` in MySQL,
  strings in JSON; the browser formats and never computes (chart geometry aside, and every
  displayed amount is the exact string).
* **Defence in depth on authorisation.** URL rules, `@PreAuthorize`, and the service layer
  all enforce the same matrix; the UI merely reflects it.
* **Reproducible arithmetic.** FOIR is compared at scale 10, so `50.0000333%` fails a 50%
  cap.

## 8. Document map

| # | Document |
|---|---|
| 01 | Project overview (this document) |
| 02 | [Requirements specification](02_REQUIREMENTS_SPECIFICATION.md) |
| 03 | [System architecture](03_SYSTEM_ARCHITECTURE.md) |
| 04 | [Frontend architecture](04_FRONTEND_ARCHITECTURE.md) |
| 05 | [Backend architecture](05_BACKEND_ARCHITECTURE.md) |
| 06 | [Database design](06_DATABASE_DESIGN.md) |
| 07 | [ER diagram](07_ER_DIAGRAM.md) |
| 08 | [Data dictionary](08_DATA_DICTIONARY.md) |
| 09 | [API documentation](09_API_DOCUMENTATION.md) |
| 10 | [OpenAPI specification](10_OPENAPI_SPECIFICATION.yaml) |
| 11 | [Authentication and authorization](11_AUTHENTICATION_AND_AUTHORIZATION.md) |
| 12 | [Loan workflow](12_LOAN_WORKFLOW.md) |
| 13 | [Business logic](13_BUSINESS_LOGIC.md) |
| 14 | [Security design](14_SECURITY_DESIGN.md) |
| 15 | [Error handling](15_ERROR_HANDLING.md) |
| 16 | [Test strategy](16_TEST_STRATEGY.md) |
| 17 | [Test results](17_TEST_RESULTS.md) |
| 18 | [Frontend user guide](18_FRONTEND_USER_GUIDE.md) |
| 19 | [Installation and setup](19_INSTALLATION_AND_SETUP.md) |
| 20 | [Configuration guide](20_CONFIGURATION_GUIDE.md) |
| 21 | [Deployment guide](21_DEPLOYMENT_GUIDE.md) |
| 22 | [Troubleshooting](22_TROUBLESHOOTING.md) |
| 23 | [Design decisions](23_DESIGN_DECISIONS.md) |

Also in this folder:

| Document | Contents |
|---|---|
| [DESIGN.md](DESIGN.md) · [PDF](DESIGN.pdf) | The original design document |
| [ER_DIAGRAM.md](ER_DIAGRAM.md) | The original ER reference |
| [TEST_CASES.md](TEST_CASES.md) · [XLSX](TEST_CASES.xlsx) | 85 written test cases |
| [TRACEABILITY.md](TRACEABILITY.md) | Each requirement mapped to code, screen and test |
| [SELF_AUDIT.md](SELF_AUDIT.md) | Known gaps and limitations, written honestly |
| [TESTING_GUIDE.txt](TESTING_GUIDE.txt) | A manual script for a reviewer |
| [openapi.json](openapi.json) | The generated OpenAPI document |
| [`assets/`](assets/) · [`evidence/`](evidence/) | Diagrams and UI screenshots |
| [`presentation/`](presentation/) | Slide deck with speaker notes |
| [`tools/`](tools/) | Scripts that regenerate the diagrams, the PDF, the sheet and the deck |

Repository-wide documents — the comparison of the two builds, the overall architecture, the
technology stack and the roadmap — live in [`../../docs/`](../../docs/).
