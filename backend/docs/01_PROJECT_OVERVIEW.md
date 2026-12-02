# 01 — Project overview

> **Sanchay LOS — Mini Loan Origination System**
> Backend + console build. Java 21, plain JDBC, MySQL 8.

| | |
|---|---|
| Product name | Sanchay LOS |
| Version | 1.0.0 |
| Deliverable in this folder | Java backend (`loan-core`) + menu-driven console application (`loan-console`) |
| Not in this folder | REST API (`loan-web`) and React web UI (`loan-frontend`) — see the [web build documentation](../../Mini%20Loan%20Origination%20System/docs/) |
| Language / runtime | Java 21 (`maven.compiler.release=21`) |
| Database | MySQL 8.0.16+ / 8.4, InnoDB, utf8mb4, enforced `CHECK` constraints |
| Persistence style | `java.sql` only — HikariCP pool, `PreparedStatement`, hand-written `TransactionManager`. No JPA, Hibernate, Spring Data, jOOQ or MyBatis. |
| Business time zone | Asia/Kolkata, regardless of the host clock |
| Money type | `BigDecimal` in Java, `DECIMAL(15,2)` in MySQL. No `float` or `double` anywhere in the domain model. |

## 1. What a Loan Origination System is

A Loan Origination System (LOS) is the software a lender uses to carry a loan from
*"a customer walks in and asks"* to *"the money has been paid out and the core banking
system knows about it"* — recording **who did what, when and why** at every step.

Sanchay LOS does this for two products: **Personal** and **Education** loans.

## 2. The journey in one line

```
capture -> eligibility assessment -> review -> credit approval -> simulated disbursement -> core banking push -> exit
```

```
DRAFT -> UNDER_REVIEW -> APPROVED (credit approval) -> DISBURSED -> CORE_BANKING_PUSH -> EXIT
   |__________|__________________|__> REJECTED   (the stage and the reason are recorded)
```

An application can never skip a stage and can never move backwards. The last two
stages are not human steps: a background utility performs them, and no person can
trigger a transition into them.

```mermaid
flowchart LR
    A([Customer applies]) --> B[DRAFT]
    B -->|"submitted, every rule passes"| C[UNDER_REVIEW]
    B -->|"a rule fails"| R[REJECTED]
    C -->|"reviewer approves"| D["APPROVED<br/>(Credit Approval)"]
    C -->|"reviewer rejects"| R
    D -->|"credit officer rejects"| R
    D -->|"money paid out"| E[DISBURSED]
    E -->|"background utility"| F[CORE_BANKING_PUSH]
    F --> G([EXIT])

    style R fill:#8C2F2F,color:#fff
    style G fill:#1E4C7C,color:#fff
    style E fill:#C9A227,color:#000
    style F fill:#4A4A4A,color:#fff
```

Rejection remembers **where** it happened — `SUBMISSION`, `UNDER_REVIEW` or
`CREDIT_APPROVAL` — along with the reason.

## 3. What the console build contains

| Module | Responsibility |
|---|---|
| `loan-core` | The entire domain: model and enums, the state machine, the eligibility engine, EMI and FOIR arithmetic, services, DAOs, security checks, PDF and CSV writers, the two scheduled utilities, the verification runner, and the Flyway migrations. Framework-free. |
| `loan-console` | The application the operator uses: `ConsoleApplication`, `MenuController`, `ConsoleIO`, `TablePrinter`, `AdminConsole`. Sign-in, eleven menus, validated prompts, box-drawn tables, ANSI colour with a plain-text fallback. |
| `sql/` | `schema.sql` and `reports.sql` — reference copies of the physical schema and of the six report queries. `schema.sql` is kept byte-identical with Flyway `V1__schema.sql`, and a test enforces that. |
| `scripts/windows/` | PowerShell helpers: `LosEnv.ps1`, `run-console.ps1`. |
| `.env.example` | Template for the environment settings. |

The console calls `loan-core` services **directly**, in-process. There is no HTTP, no
web server and no Node.js in this build — only a JDK and MySQL.

## 4. Capabilities

| Area | What the console can do |
|---|---|
| Customers | Create, search by ID / name / mobile, view with PII masked, edit, reveal full KYC (restricted and audited) |
| Applications | Create a draft, edit a draft, submit (EMI + FOIR + all rules in one transaction), view details and full history, list with filters, print the repayment schedule, generate and save the Application Form PDF |
| Review | Queue with days-waiting ageing, approve, reject with a reason of at least 10 characters |
| Credit approval | Queue, submit credit approval (generates the Application Form), credit rejection with a reason |
| Disbursement | Queue, disburse once with typed confirmation and an idempotency guard, view and save the receipt PDF |
| Reports | Six SQL reports (R1, R2a, R2b, R3a, R3b, R4, R5, R6 — eight menu entries) with filters, totals and CSV export |
| Utilities | Run Overdue Review or CoreDataPush now, run log, alerts, acknowledge an alert, reconciliation, core banking records, change the schedule |
| Settings | Business date (set and reset), view and edit product rules as a new audited version, rules history, reload configuration |
| Demo | Controlled rollback test (fault injection) and the fourteen verification scenarios on an isolated schema |
| Dashboard | Pipeline by stage, items needing attention, recent activity |
| Administration | List, create and edit users, reset passwords, browse the security audit log |

## 5. Out of scope

Real payment rails, document upload, credit-bureau integration, collections,
multi-currency, and any form of customer self-service. Disbursement is **simulated**:
it writes a disbursement row with a globally unique reference and produces a receipt,
and the `ng_core_banking` table stands in for the bank's core system.

## 6. Non-functional stance

* **Auditability first.** Every state change writes an `application_history` row. Every
  security-relevant event writes an `audit_log` row with the real acting user, the
  business date and the real timestamp.
* **The database is the last line of defence.** Every business rule enforced in a
  service is also backed by a `CHECK`, a `UNIQUE` key or a generated column, so a race
  or a bug cannot leave invalid data behind.
* **One implementation of every rule.** The console and, in the full product, the REST
  API call the same service classes, so the two front ends can never disagree.
* **Reproducible arithmetic.** Intermediates in `MathContext.DECIMAL128`; EMI and money
  rounded `HALF_UP` to two decimal places; FOIR compared at scale 10, so `50.0000333%`
  fails a 50% cap.

## 7. Document map

| # | Document |
|---|---|
| 01 | Project overview (this document) |
| 02 | [Requirements specification](02_REQUIREMENTS_SPECIFICATION.md) |
| 03 | [System architecture](03_SYSTEM_ARCHITECTURE.md) |
| 04 | [Module design](04_MODULE_DESIGN.md) |
| 05 | [Database design](05_DATABASE_DESIGN.md) |
| 06 | [ER diagram](06_ER_DIAGRAM.md) |
| 07 | [Data dictionary](07_DATA_DICTIONARY.md) |
| 08 | [Business logic](08_BUSINESS_LOGIC.md) |
| 09 | [Loan lifecycle](09_LOAN_LIFECYCLE.md) |
| 10 | [CLI user guide](10_CLI_USER_GUIDE.md) |
| 11 | [Role and permission matrix](11_ROLE_AND_PERMISSION_MATRIX.md) |
| 12 | [Security design](12_SECURITY_DESIGN.md) |
| 13 | [Error handling and logging](13_ERROR_HANDLING_AND_LOGGING.md) |
| 14 | [Test strategy](14_TEST_STRATEGY.md) |
| 15 | [Test results](15_TEST_RESULTS.md) |
| 16 | [Build and installation](16_BUILD_AND_INSTALLATION.md) |
| 17 | [Configuration guide](17_CONFIGURATION_GUIDE.md) |
| 18 | [Deployment guide](18_DEPLOYMENT_GUIDE.md) |
| 19 | [Troubleshooting](19_TROUBLESHOOTING.md) |
| 20 | [Design decisions](20_DESIGN_DECISIONS.md) |

Also in this folder: the original [DESIGN.md](DESIGN.md) and [ER_DIAGRAM.md](ER_DIAGRAM.md),
and [`assets/`](assets/) with the rendered diagrams. Repository-wide documents live in
the [root `docs/` folder](../../docs/).
