# Sanchay LOS — Mini Loan Origination System

A loan origination system for **Personal** and **Education** loans in Java 21 and MySQL 8,
which carries a loan from *"a customer walks in and asks"* all the way to *"the money has
been paid out and the core banking system knows about it"* — recording who did what, when
and why at every step.

```
DRAFT → UNDER_REVIEW → APPROVED (credit approval) → DISBURSED → CORE_BANKING_PUSH → EXIT
   └──────────┴──────────────────┴──→ REJECTED   (the stage and the reason are recorded)
```

Persistence is **plain JDBC** — hand-written DAOs, `PreparedStatement`, an explicit
transaction manager. No JPA, Hibernate, Spring Data, jOOQ or MyBatis anywhere, and an
ArchUnit rule fails the build if one appears.

---

## Two versions of one product

This repository ships the product twice. The business rules are the same code in both, so a
rule proved in one is proved in both; what differs is how you reach them.

| | 🖥️ **Console version** | 🌐 **Web version** |
|---|---|---|
| Folder | 📂 **[`backend/`](backend/)** | 📂 **[`Mini Loan Origination System/`](Mini%20Loan%20Origination%20System/)** |
| What it is | The Java backend plus a menu-driven console application | The full product: React SPA + REST API, and the console as well |
| Modules | `loan-core`, `loan-console` | `loan-core`, `loan-console`, `loan-web`, `loan-frontend` |
| You interact through | A terminal, eleven menus | A browser, twenty screens — plus the same terminal |
| Needs installed | JDK 21, MySQL 8 | JDK 21, MySQL 8 (Node only for front-end development) |
| Artefact | `sanchay-los-console.jar` (~30 MB) | `sanchay-los.jar` (~58 MB) — API **and** UI in one jar |
| REST API | — | 63 operations under `/api/v1`, with an OpenAPI document |
| Automated tests | **181**, all passing | **225** (221 verified; 4 Playwright need a running app) |
| Read first | [`backend/README.md`](backend/README.md) | [`Mini Loan Origination System/README.md`](Mini%20Loan%20Origination%20System/README.md) |
| Documentation | [`backend/docs/`](backend/docs/) — 20 documents | [`…/docs/`](Mini%20Loan%20Origination%20System/docs/) — 23 documents + OpenAPI |

### 🖥️ Console version — [`backend/`](backend/)

The lending engine with the least machinery around it. `loan-core` holds the whole domain —
the seven-status state machine, the six eligibility rules, EMI and FOIR arithmetic, the
DAOs, the two scheduled utilities — and `loan-console` is a keyboard-driven front end over
it: sign-in, customers, applications, review, credit approval, disbursement, reports,
utilities, settings, administration and the audit log.

Nothing but a JDK and MySQL is required. There is no web server, no HTTP layer and no
Node.js. If you want to read the business rules, start here.

```powershell
cd backend; .\mvnw.cmd clean package; java -jar loan-console/target/sanchay-los-console.jar
```

### 🌐 Web version — [`Mini Loan Origination System/`](Mini%20Loan%20Origination%20System/)

The complete product. The same `loan-core` sits behind a Spring Boot REST layer, and a
React 18 + TypeScript single-page app sits in front of that: a four-step application wizard
that recalculates eligibility, EMI and FOIR as you type, role-aware queues for each stage,
reports with charts and a **View SQL** drawer, live core-banking reconciliation, and an
administration area with a diff view over the product rules.

Spring Boot is used for HTTP, dependency injection and security **only** — never for
persistence or transactions. The build packs the UI inside the jar, so one file serves both
`/` and `/api/**`.

```powershell
cd "Mini Loan Origination System\backend"; .\mvnw.cmd -Pweb clean package -DskipTests
```

```powershell
java -jar "Mini Loan Origination System\backend\loan-web\target\sanchay-los.jar"
```

Then open **http://localhost:8080**.

> Use `clean` for any build you intend to run. Without it, a previous `-DskipFrontend=true`
> build can leave an empty front-end jar behind and you get an API with no UI, silently.

---

## What the system actually does

| | |
|---|---|
| **Products** | Personal and Education loans, with versioned, audited, configurable rules |
| **Eligibility** | Six rules — amount, tenure, income, age, FOIR, co-borrower — all evaluated on every submission, so an applicant is told *every* reason, not the first |
| **Arithmetic** | EMI by the standard annuity formula; FOIR compared at full precision, so `50.0000333%` fails a 50% cap. Money is `BigDecimal` and `DECIMAL(15,2)` end to end — never a float |
| **Maker–checker** | Four different **people** must touch a loan before money moves: creator, reviewer, credit officer, disbursement officer |
| **Auditability** | Every state change writes a history row inside the same transaction; every security event writes an audit row on the real clock |
| **Integrity** | Every rule a service enforces is also a `CHECK`, a `UNIQUE` key or a generated column, so a race or a bug cannot leave invalid data |
| **Background work** | Overdue-review alerts and a two-phase core-banking push that cannot lose, duplicate or double-book a loan, with reconciliation to prove it |
| **Reports** | Six SQL reports defined once in one file, with CSV, Excel and print export |

---

## Repository layout

```
.
├── backend/                        🖥️  console version — Java backend + console app
│   ├── loan-core/                      the domain: rules, services, DAOs, utilities
│   ├── loan-console/                   the menu-driven application
│   ├── sql/, scripts/windows/
│   └── docs/                           20 numbered documents
├── Mini Loan Origination System/   🌐  web version — the full product
│   ├── backend/                        loan-core, loan-console, loan-web
│   ├── frontend/                       React 18 + TypeScript + Vite
│   └── docs/                           23 numbered documents + OpenAPI, diagrams, evidence
├── docs/                           📚  shared, repository-wide documentation
└── .github/workflows/ci.yml        ⚙️  build, tests, Playwright, dependency scan
```

> `.github/` stays at the repository root because GitHub Actions only reads workflows from
> there.

---

## 📚 Shared documentation — [`docs/`](docs/)

For the questions that are about the repository rather than either version:

| Document | Answers |
|---|---|
| [**PROJECT_COMPARISON.md**](docs/PROJECT_COMPARISON.md) | What the two versions share, where they differ, which one to pick — **read this first if the two folders are confusing** |
| [**OVERALL_ARCHITECTURE.md**](docs/OVERALL_ARCHITECTURE.md) | The whole system from above: layers, the composition root, one request end to end |
| [**TECHNOLOGY_STACK.md**](docs/TECHNOLOGY_STACK.md) | Every dependency, its pinned version, and why it was chosen — including what was deliberately *not* used |
| [**PROJECT_ROADMAP.md**](docs/PROJECT_ROADMAP.md) | Where it stands, the known gaps, and what comes next |

Each version then has its own numbered set covering requirements, architecture, database
design, business logic, security, testing, deployment and the design decisions behind it.

---

## Getting started

1. Install **JDK 21+** and **MySQL 8.0.16+**. (8.0.16 is the floor: it is the first release
   that *enforces* `CHECK` constraints, and the design relies on them.)
2. Create the databases and copy `.env.example` to `.env`:
   - console version → [`backend/docs/16_BUILD_AND_INSTALLATION.md`](backend/docs/16_BUILD_AND_INSTALLATION.md)
   - web version → [`Mini Loan Origination System/docs/19_INSTALLATION_AND_SETUP.md`](Mini%20Loan%20Origination%20System/docs/19_INSTALLATION_AND_SETUP.md)
3. Set `LOS_PROFILE=demo` with a `DEMO_USER_PASSWORD` for sample data and one user per role,
   or `ADMIN_BOOTSTRAP_PASSWORD` to start from an empty system.
4. Build and run with the commands above.

There is no public sign-up: accounts are created by an administrator only. Secrets are read
only from the environment, and `.env` is git-ignored.
