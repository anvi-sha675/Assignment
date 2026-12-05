# Sanchay LOS — Mini Loan Origination System

A loan origination system for **Personal** and **Education** loans, built in Java 21 and
MySQL 8. It carries a loan from *"a customer walks in and asks"* through to *"the money has
been paid out and the core banking system knows about it"* — recording who did what, when
and why at every step.

```
DRAFT → UNDER_REVIEW → APPROVED (credit approval) → DISBURSED → CORE_BANKING_PUSH → EXIT
   └──────────┴──────────────────┴──→ REJECTED   (the stage and the reason are recorded)
```

Persistence is **plain JDBC** — hand-written DAOs, `PreparedStatement`, an explicit
transaction manager. No JPA, Hibernate, Spring Data, jOOQ or MyBatis anywhere, and an
ArchUnit rule fails the build if one appears.

**Contents** · [Which edition](#which-edition-do-you-want) ·
[Console edition](#console-edition-backend) · [Web edition](#web-edition-mini-loan-origination-system) ·
[What it does](#what-the-system-does) · [Evidence](#evidence) ·
[Layout](#repository-layout) · [Documentation](#documentation) ·
[Prerequisites](#prerequisites-and-first-run)

---

## Which edition do you want?

This repository ships the product **twice**, as two independently buildable editions. The
business rules are the same code in both, so a rule proved in one is proved in the other;
what differs is how you reach them.

| | Console edition | Web edition |
|---|---|---|
| **Folder** | [`backend/`](backend/) | [`Mini Loan Origination System/`](Mini%20Loan%20Origination%20System/) |
| **What it is** | The Java backend plus a menu-driven terminal application | The full product: React SPA over a REST API — and the same terminal application |
| **Maven modules** | `loan-core`, `loan-console` | `loan-core`, `loan-console`, `loan-web`, `loan-frontend` |
| **You interact through** | A terminal — 11 menus | A browser — 20 screens; the terminal is still there |
| **Needs installed** | JDK 21, MySQL 8 | JDK 21, MySQL 8 (Node 22 only to develop the front end) |
| **Artefact** | `sanchay-los-console.jar` (≈ 30 MB) | `sanchay-los.jar` (≈ 58 MB) — API **and** UI in one file |
| **REST API** | — | 63 operations across 55 paths under `/api/v1`, with an OpenAPI document |
| **Automated tests** | **181**, all passing | **225**, all passing (221 run headless; 4 Playwright need the app running) |
| **Coverage, `service` / `dao`** | 90.8% / 91.0% | 90.8% / 90.6% |
| **Read first** | [`backend/README.md`](backend/README.md) | [`Mini Loan Origination System/README.md`](Mini%20Loan%20Origination%20System/README.md) |
| **Its documentation** | [`backend/docs/`](backend/docs/) — 20 numbered documents | [`Mini Loan Origination System/docs/`](Mini%20Loan%20Origination%20System/docs/) — 23 numbered documents, one of them the OpenAPI specification |

**In one line:** read the rules in the console edition; demonstrate the product in the web
edition.

### Three things that commonly confuse people

1. **The web edition's folder is named after the repository.** `Mini Loan Origination System/`
   is a directory *inside* this repository, not a second checkout of it.
2. **A console application exists in both editions.** The web edition's Maven reactor builds
   `loan-console` too, so "the console" is not what distinguishes them — the REST API and the
   React front end are.
3. **`loan-core` is deliberately duplicated, not shared.** Each edition builds its own copy so
   either can be handed over and built on its own. With comments stripped, **114 of its 117
   files are identical**; the three real differences are listed in
   [PROJECT_COMPARISON.md §1.1](docs/PROJECT_COMPARISON.md).

---

## Console edition (backend/)

[`backend/`](backend/) · [README](backend/README.md) · [docs](backend/docs/) · [test guide](backend/TESTING.md)

The lending engine with the least machinery around it. `loan-core` holds the whole domain —
the seven-status state machine, the six eligibility rules, EMI and FOIR arithmetic, the
DAOs, the two scheduled utilities — and `loan-console` is a keyboard-driven front end over
it: sign-in, customers, applications, review, credit approval, disbursement, reports,
utilities, settings, administration and the audit log.

Nothing but a JDK and MySQL is required: no web server, no HTTP layer, no Node.js. **If you
want to read the business rules, start here.**

```powershell
cd backend; .\mvnw.cmd clean package; java -jar loan-console/target/sanchay-los-console.jar
```

---

## Web edition (Mini Loan Origination System/)

[`Mini Loan Origination System/`](Mini%20Loan%20Origination%20System/) · [README](Mini%20Loan%20Origination%20System/README.md) · [docs](Mini%20Loan%20Origination%20System/docs/) · [OpenAPI](Mini%20Loan%20Origination%20System/docs/10_OPENAPI_SPECIFICATION.yaml)

The complete product. The same `loan-core` sits behind a Spring Boot REST layer, and a
React 18 + TypeScript single-page application sits in front of that: a four-step application
wizard that recalculates eligibility, EMI and FOIR as you type, role-aware queues for each
stage, reports with charts and a **View SQL** drawer, live core-banking reconciliation, and an
administration area with a diff view over the product rules.

Spring Boot is used for HTTP, dependency injection and security **only** — never for
persistence or transactions. The build packs the compiled UI inside the jar, so a single file
serves both `/` and `/api/**`.

```powershell
cd "Mini Loan Origination System\backend"; .\mvnw.cmd -Pweb clean package -DskipTests
```

```powershell
java -jar "Mini Loan Origination System\backend\loan-web\target\sanchay-los.jar"
```

Then open **<http://localhost:8080>**.

> [!IMPORTANT]
> Use `clean` for any build you intend to run. The UI ships as a nested jar
> (`BOOT-INF/lib/loan-frontend-*.jar`), so an earlier `-DskipFrontend=true` build can leave an
> empty one behind and you get an API with no UI — with nothing in the outer jar to show it.

---

## What the system does

| | |
|---|---|
| **Products** | Personal and Education loans, with versioned, audited, configurable rules |
| **Eligibility** | Six rules — amount, tenure, income, age, FOIR, co-borrower — all evaluated on every submission, so an applicant is told *every* reason, not the first |
| **Arithmetic** | EMI by the standard annuity formula; FOIR compared at full precision, so `50.0000333%` fails a 50% cap. Money is `BigDecimal` and `DECIMAL(15,2)` end to end — never a float |
| **Maker–checker** | Four different **people** must touch a loan before money moves: creator, reviewer, credit officer, disbursement officer |
| **Auditability** | Every state change writes a history row inside the same transaction; every security event writes an audit row on the real clock |
| **Integrity** | Every rule a service enforces is also a `CHECK`, a `UNIQUE` key or a generated column, so a race or a bug cannot leave invalid data |
| **Background work** | Overdue-review alerts, and a two-phase core-banking push that cannot lose, duplicate or double-book a loan — with reconciliation to prove it |
| **Reports** | Six SQL reports defined once in one file (eight query blocks, with branch variants), exportable to CSV, Excel and print |

---

## Evidence

Both editions are verified against a real MySQL 8 instance, not an in-memory stand-in.

| | |
|---|---|
| **Schema** | 16 tables · 70 keys and checks · 14 indexes · Flyway `V1` schema, `V2` reference data, `V3` demo data (demo profile only) |
| **Domain** | 7 statuses with 8 legal transitions out of 49 possible pairs · 6 roles · 6 eligibility rules · 2 products |
| **Tests** | 181 (console edition) and 225 (web edition), covering unit, MySQL integration, MockMvc security, ArchUnit, Vitest and Playwright |
| **Coverage gate** | 85% lines on `service` and `dao`, enforced on every build — the build fails below it rather than reporting and continuing |
| **Demonstration** | 14 verification scenarios runnable from the UI or the console against an isolated schema, writing timestamped HTML evidence |
| **Written cases** | 85 documented test cases, each naming its proof · 17 UI screenshots in [`…/docs/evidence/`](Mini%20Loan%20Origination%20System/docs/evidence/) |

---

## Repository layout

```
.
├── backend/                            Console edition — Java backend + terminal application
│   ├── loan-core/                        the domain: rules, services, DAOs, utilities
│   ├── loan-console/                     the menu-driven application
│   ├── sql/, scripts/                    schema and reports; demo seed and Windows helpers
│   ├── docs/                             20 numbered documents
│   └── README.md, TESTING.md
├── Mini Loan Origination System/       Web edition — the full product
│   ├── backend/                          loan-core, loan-console, loan-web (+ sql/, scripts/)
│   ├── frontend/                         React 18 + TypeScript + Vite (the loan-frontend module)
│   ├── docs/                             23 numbered documents, one the OpenAPI specification,
│   │                                     plus assets/, evidence/, presentation/, tools/
│   └── README.md
├── docs/                               Shared, repository-wide documentation
├── .github/workflows/ci.yml            Build, tests, Playwright, dependency scan
└── README.md                           This file
```

> `.github/` stays at the repository root because GitHub Actions reads workflows only from
> there.

---

## Documentation

Each edition carries its own numbered set covering requirements, architecture, database
design, business logic, security, testing, deployment and the design decisions behind it —
[`backend/docs/`](backend/docs/) and
[`Mini Loan Origination System/docs/`](Mini%20Loan%20Origination%20System/docs/).

[`docs/`](docs/) answers the questions that are about the repository rather than either
edition:

| Document | Answers |
|---|---|
| [**PROJECT_COMPARISON.md**](docs/PROJECT_COMPARISON.md) | What the two editions share, where they differ, which one to pick — **read this first if the two folders are confusing** |
| [**OVERALL_ARCHITECTURE.md**](docs/OVERALL_ARCHITECTURE.md) | The whole system from above: layers, the composition root, one request end to end |
| [**TECHNOLOGY_STACK.md**](docs/TECHNOLOGY_STACK.md) | Every dependency, its pinned version, and why it was chosen — including what was deliberately *not* used |
| [**PROJECT_ROADMAP.md**](docs/PROJECT_ROADMAP.md) | Where it stands, the known gaps, and what comes next |

---

## Prerequisites and first run

1. Install **JDK 21+** and **MySQL 8.0.16+**. (8.0.16 is the floor: it is the first release
   that *enforces* `CHECK` constraints, and the design relies on them.)
2. Create the databases and copy `.env.example` to `.env` in the edition you are building:
   - Console edition → [`backend/docs/16_BUILD_AND_INSTALLATION.md`](backend/docs/16_BUILD_AND_INSTALLATION.md)
   - Web edition → [`Mini Loan Origination System/docs/19_INSTALLATION_AND_SETUP.md`](Mini%20Loan%20Origination%20System/docs/19_INSTALLATION_AND_SETUP.md)
3. Set `LOS_PROFILE=demo` with a `DEMO_USER_PASSWORD` for sample data and one user per role,
   or `ADMIN_BOOTSTRAP_PASSWORD` to start from an empty system.
4. Build and run with the commands above.

There is no public sign-up: accounts are issued by an administrator only, and the new user
sets their own password at first sign-in. Secrets are read only from the environment, and
`.env` is git-ignored.
