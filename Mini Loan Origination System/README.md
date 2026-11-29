# Sanchay LOS — Mini Loan Origination System

A **Loan Origination System (LOS)** is the software a bank uses to take a loan from
"a customer walks in and asks" all the way to "the money has been paid out and the
core banking system knows about it".

Sanchay LOS does that for two products — **Personal** and **Education** loans — and
records *who did what, when, and why* at every single step.

| | |
|---|---|
| **Language / runtime** | Java 21 |
| **Database** | MySQL 8.0.16+ (plain JDBC, no ORM) |
| **Two front ends** | a menu-driven **console app**, and a **web app** (React + Spring Boot REST API) |
| **Shared brain** | both front ends call the same business rules, so they can never disagree |

---

## Table of contents

1. [The idea in one picture](#1-the-idea-in-one-picture)
2. [Who does what (roles)](#2-who-does-what-roles)
3. [The loan journey, step by step](#3-the-loan-journey-step-by-step)
4. [How a loan is judged (eligibility)](#4-how-a-loan-is-judged-eligibility)
5. [The database (ER diagram)](#5-the-database-er-diagram)
6. [How the code is organised](#6-how-the-code-is-organised)
7. [Running it yourself](#7-running-it-yourself)
8. [Demo users](#8-demo-users)
9. [Reports](#9-reports)
10. [Security](#10-security)
11. [Settings (environment variables)](#11-settings-environment-variables)
12. [Tests](#12-tests)
13. [Screenshots](#13-screenshots)
14. [Full documentation](#14-full-documentation)
15. [Troubleshooting](#15-troubleshooting)

---

## 1. The idea in one picture

A loan application moves through a fixed set of stages. It can never skip a stage,
and it can never go backwards.

```mermaid
flowchart LR
    A([Customer applies]) --> B[DRAFT]
    B -->|submitted, rules pass| C[UNDER_REVIEW]
    B -->|rules fail| R[REJECTED]
    C -->|reviewer says yes| D["APPROVED<br/>(Credit Approval)"]
    C -->|reviewer says no| R
    D -->|credit officer says no| R
    D -->|money paid out| E[DISBURSED]
    E -->|background job| F[CORE_BANKING_PUSH]
    F --> G([EXIT])

    style R fill:#8C2F2F,color:#fff
    style G fill:#1E4C7C,color:#fff
    style E fill:#C9A227,color:#000
```

Two important details:

- **Rejection remembers where it happened.** A rejected application stores the stage
  it died at (`SUBMISSION`, `UNDER_REVIEW` or `CREDIT_APPROVAL`) plus the reason.
- **The last two stages are not human steps.** Once money is disbursed, a background
  utility pushes the loan into the core banking table and then closes it as `EXIT`.
  No person can trigger those.

---

## 2. Who does what (roles)

The system deliberately splits the work between people. This is called
**maker–checker**: the person who creates something is never the person who approves it.

| Role | Can do | Cannot do |
|---|---|---|
| **Loan Officer** (maker) | Create customers, create and submit applications | Approve anything |
| **Reviewer** | Approve or reject applications that are `UNDER_REVIEW` | Review an application they created |
| **Credit Officer** | Give final credit approval (this generates the Application Form PDF) | Disburse |
| **Disbursement Officer** | Pay out an approved loan, print the receipt | Approve |
| **Auditor** | Read everything, including the audit log | Change anything |
| **Administrator** | Manage users, edit product rules, move the business date, run utilities | — |

**The rule enforced in code:** the creator, the reviewer, the credit approver and the
disburser must be **four different people**.

```mermaid
flowchart TD
    LO["Loan Officer<br/>creates and submits"] --> RV["Reviewer<br/>first decision"]
    RV --> CO["Credit Officer<br/>final approval"]
    CO --> DO["Disbursement Officer<br/>pays the money"]
    DO --> SYS["Background utility<br/>pushes to core banking"]

    AU["Auditor<br/>reads everything"] -.watches.-> RV
    AU -.watches.-> CO
    AU -.watches.-> DO

    style LO fill:#1E4C7C,color:#fff
    style RV fill:#1E4C7C,color:#fff
    style CO fill:#1E4C7C,color:#fff
    style DO fill:#C9A227,color:#000
    style SYS fill:#4A4A4A,color:#fff
    style AU fill:#F2EFE8,color:#000
```

---

## 3. The loan journey, step by step

Here is the same story again, but showing *who* acts and *what the system does* each time.

```mermaid
sequenceDiagram
    actor LO as Loan Officer
    actor RV as Reviewer
    actor CO as Credit Officer
    actor DO as Disb. Officer
    participant SYS as LOS
    participant DB as MySQL

    LO->>SYS: Create customer (name, DOB, mobile, PAN, Aadhaar)
    SYS->>DB: Save customer, Aadhaar encrypted
    LO->>SYS: Create application (product, amount, tenure, income)
    SYS->>SYS: Calculate EMI and FOIR, check all rules
    SYS-->>LO: Shows "eligible", or the exact reasons it failed
    LO->>SYS: Submit
    alt Rules pass
        SYS->>DB: status = UNDER_REVIEW
        RV->>SYS: Approve
        SYS->>DB: status = APPROVED
        CO->>SYS: Credit approve
        SYS->>SYS: Generate Application Form PDF
        DO->>SYS: Disburse (types confirmation)
        SYS->>DB: status = DISBURSED, unique reference
        SYS->>DB: Background job, CORE_BANKING_PUSH then EXIT
    else Rules fail
        SYS->>DB: status = REJECTED, stage = SUBMISSION
    end
```

Every one of those arrows also writes a row to `application_history` (the visible
timeline) and to `audit_log` (the tamper-evident record).

---

## 4. How a loan is judged (eligibility)

When an application is submitted, the system runs every rule below. **All of them must
pass.** If any fails, the application is rejected immediately and told exactly why.

### The product rules

These are the defaults. An administrator can change them, and each change creates a
**new version** — applications already submitted keep the version they were judged with.

| Rule | Personal loan | Education loan |
|---|---|---|
| Amount | ₹50,000 – ₹5,00,000 | ₹1,00,000 – ₹10,00,000 |
| Tenure | 12 – 60 months | 12 – 84 months |
| Minimum monthly income | ₹20,000 | ₹15,000 |
| Interest rate | 12% per year | 10% per year |
| Maximum FOIR | 50% | 50% |
| Co-borrower allowed? | Yes | No |
| Age (on the business date) | 21 – 60 completed years | 21 – 60 completed years |

Plus one shared rule: **one active application per customer per product** (active means
`DRAFT`, `UNDER_REVIEW` or `APPROVED`).

### The two calculations

**EMI** — the fixed monthly instalment, using the standard formula:

```
EMI = P x r x (1 + r)^n / ((1 + r)^n - 1)

P = loan amount     r = monthly rate (annual / 12 / 100)     n = tenure in months
```

> Worked example: ₹1,00,000 at 12% per year for 12 months gives an **EMI of ₹8,884.88**

**FOIR** (Fixed Obligation to Income Ratio) — how much of the customer's salary is
already promised to loans:

```
FOIR % = (existing monthly obligations + new EMI) / monthly income x 100
```

FOIR is compared at **full precision**, so `50.0000333%` fails a 50% limit. This is
deliberate — rounding in a customer's favour is a real audit finding.

### The decision flow

```mermaid
flowchart TD
    S([Submit]) --> AGE{"Age 21-60?"}
    AGE -- no --> REJ["REJECTED<br/>stage = SUBMISSION"]
    AGE -- yes --> AMT{"Amount in range?"}
    AMT -- no --> REJ
    AMT -- yes --> TEN{"Tenure in range?"}
    TEN -- no --> REJ
    TEN -- yes --> INC{"Income at or above minimum?"}
    INC -- no --> REJ
    INC -- yes --> CB{"Co-borrower allowed<br/>for this product?"}
    CB -- no --> REJ
    CB -- yes --> DUP{"No other active<br/>application?"}
    DUP -- no --> REJ
    DUP -- yes --> FOIR{"FOIR at or below 50%?"}
    FOIR -- no --> REJ
    FOIR -- yes --> OK[UNDER_REVIEW]

    style REJ fill:#8C2F2F,color:#fff
    style OK fill:#1E4C7C,color:#fff
```

---

## 5. The database (ER diagram)

The centre of the design is `loan_application`, which every other operational table
hangs off.

```mermaid
erDiagram
    BRANCH ||--o{ APP_USER : "staffed by"
    BRANCH ||--o{ LOAN_APPLICATION : "booked at"
    BRANCH ||--o{ DISBURSEMENT : "paid from"

    APP_USER ||--o{ APP_USER_ROLE : "has"

    CUSTOMER ||--o{ LOAN_APPLICATION : "applies for"
    CUSTOMER ||--o{ NG_CORE_BANKING : "holds loan in"

    LOAN_APPLICATION ||--o| DISBURSEMENT : "paid out by (max 1)"
    LOAN_APPLICATION ||--o{ APPLICATION_HISTORY : "timeline of"
    LOAN_APPLICATION ||--o{ APPLICATION_DOCUMENT : "form and receipts"
    LOAN_APPLICATION ||--o{ SYSTEM_ALERTS : "raises"
    LOAN_APPLICATION ||--o| NG_CORE_BANKING : "pushed to"

    PRODUCT_CONFIG }o--|| LOAN_APPLICATION : "version used to judge"

    BRANCH {
        varchar branch_code PK "BR999 format"
        varchar branch_name
        varchar city
        boolean active
    }
    APP_USER {
        bigint user_id PK
        varchar user_code UK "e.g. LO.ANITA"
        varchar password_hash "BCrypt cost 12"
        varchar branch_code FK
        boolean enabled
        int failed_attempts "5 locks for 15 min"
    }
    APP_USER_ROLE {
        bigint user_id PK "and FK"
        varchar role PK "LOAN_OFFICER, REVIEWER, ..."
    }
    CUSTOMER {
        bigint customer_id PK
        varchar customer_code UK
        varchar full_name
        date date_of_birth
        char mobile UK "10 digits, starts 6-9"
        char pan UK
        varbinary aadhaar_enc "AES-256-GCM"
        char aadhaar_hash UK "duplicate detection"
        varchar kyc_status "PENDING or VERIFIED"
        int version "optimistic locking"
    }
    PRODUCT_CONFIG {
        bigint config_id PK
        varchar product "PERSONAL or EDUCATION"
        int version_no UK "new row per change"
        decimal min_amount
        decimal max_amount
        decimal min_monthly_income
        decimal annual_interest_rate
        decimal max_foir_percent
        boolean co_borrower_allowed
        varchar change_reason
    }
    LOAN_APPLICATION {
        bigint application_id PK
        varchar application_number UK
        bigint customer_id FK
        varchar product
        varchar branch_code FK
        decimal requested_amount
        int tenure_months
        decimal monthly_income
        decimal existing_monthly_obligations
        decimal proposed_emi "calculated"
        decimal foir_percentage "calculated, 4 dp"
        boolean eligible
        json rule_snapshot "rules as of submission"
        varchar status "DRAFT through EXIT"
        varchar rejection_stage "where it died"
        varchar created_by "the maker"
        varchar reviewer_code "the checker"
        varchar credit_approved_by "third person"
        varchar active_key UK "enforces 1 active per product"
        int version "optimistic locking"
    }
    DISBURSEMENT {
        bigint disbursement_id PK
        bigint application_id FK "unique, one per application"
        varchar reference UK "globally unique"
        decimal amount
        varchar disbursed_by "fourth person"
        varchar idempotency_key UK "no double payment"
    }
    APPLICATION_HISTORY {
        bigint history_id PK
        bigint application_id FK
        varchar action
        varchar from_status
        varchar to_status
        varchar actor_code
        datetime acted_at
    }
    APPLICATION_DOCUMENT {
        bigint document_id PK
        bigint application_id FK
        varchar doc_type "APPLICATION_FORM, RECEIPT"
        varchar file_path
    }
    NG_CORE_BANKING {
        bigint core_id PK
        bigint application_id FK
        bigint customer_id FK
        decimal sanctioned_amount
        varchar loan_account_no
    }
    SYSTEM_ALERTS {
        bigint alert_id PK
        bigint application_id FK
        varchar alert_type
        varchar message
        boolean acknowledged
    }
    AUDIT_LOG {
        bigint audit_id PK
        varchar actor_code
        varchar action
        varchar entity_type
        varchar details
        datetime occurred_at
    }
    SYSTEM_PARAMETER {
        varchar param_key PK "e.g. the business date"
        varchar param_value
    }
    SEQUENCE_COUNTER {
        varchar seq_name PK
        bigint next_value "gap-free numbering"
    }
    UTILITY_RUN {
        bigint run_id PK
        varchar utility_name
        varchar outcome
        int records_processed
    }
    IDEMPOTENCY_RECORD {
        varchar idempotency_key PK
        varchar response_hash
    }
```

### Why some of those columns exist

| Design choice | Reason |
|---|---|
| `active_key` is a **generated column** with a UNIQUE index | The database itself refuses a second active application per customer per product, so no race condition is possible. |
| `rule_snapshot` is JSON on the application | An application judged last month must still show the rules it was judged *by*, even after an admin edits them. |
| `sequence_counter` instead of `MAX(id)+1` | `MAX()+1` produces duplicates under concurrency. A locked counter is gap-free and safe. |
| `aadhaar_hash` is separate from `aadhaar_enc` | Encryption is non-deterministic (good), so you cannot search it. A hash detects duplicates without decrypting anything. |
| `version` column on customer and application | Optimistic locking: if two officers edit the same record at once, the second is told to reload. |
| `idempotency_key` UNIQUE on disbursement | A retried "disburse" request can never pay a customer twice. |
| Money is `DECIMAL(15,2)`, never `FLOAT` | Floating point loses rupees. |

### The background utilities

Two jobs run on a schedule, and every run is recorded in `utility_run`.

| Utility | Runs | What it does |
|---|---|---|
| **Overdue Review** | Daily | Finds applications stuck in review longer than 2 business days, raises an alert, exports a CSV |
| **CoreDataPush** | Every few seconds | Claims disbursed loans with `FOR UPDATE SKIP LOCKED`, inserts them into `ng_core_banking`, moves them to `EXIT` |

The Core Banking screen then **reconciles** the two sides and reports anything missing,
duplicated, or with a mismatched amount.

---

## 6. How the code is organised

```mermaid
flowchart TD
    subgraph clients["What the user touches"]
        WEB["Browser<br/>React 18 + TypeScript"]
        CON["Terminal<br/>menu-driven console"]
    end

    subgraph server["Server (Java 21)"]
        API["loan-web<br/>Spring Boot REST API /api/v1<br/>security, CSRF, rate limiting"]
        CORE["loan-core<br/>business rules, state machine,<br/>eligibility engine, DAOs"]
    end

    DB[("MySQL 8<br/>Flyway-managed schema")]

    WEB -->|"fetch, session cookie"| API
    API --> CORE
    CON -->|"direct Java calls"| CORE
    CORE -->|"JDBC, bound parameters only"| DB

    style WEB fill:#1E4C7C,color:#fff
    style CON fill:#4A4A4A,color:#fff
    style API fill:#1E4C7C,color:#fff
    style CORE fill:#C9A227,color:#000
```

**The key point:** `loan-core` holds *all* the business logic. The console calls it
directly; the web API calls the same classes. There is one set of rules, not two.

### Folder layout

```
.
├── backend/                  everything that runs on the server (Maven, Java 21)
│   ├── pom.xml               parent build — run Maven from THIS folder, not the root
│   ├── mvnw, mvnw.cmd        Maven wrapper (you do not need Maven installed)
│   ├── loan-core/            business rules, services, DAOs, utilities, DB migrations
│   ├── loan-console/         the console application
│   ├── loan-web/             REST API, security, serves the built UI
│   ├── sql/                  schema.sql and reports.sql
│   └── scripts/windows/      PowerShell run scripts
├── frontend/                 the web UI (React 18 + TypeScript + Vite)
│   ├── src/pages/            one file per screen
│   ├── src/components/       layout shell, shared UI kit, domain widgets
│   ├── src/lib/              API client, auth, hooks, formatting
│   └── e2e/                  Playwright end-to-end tests
├── docs/                     design doc, ER diagram, test cases, screenshots
├── .github/workflows/        CI: build, tests, Playwright, dependency scan
└── .env.example              settings template — copy to .env
```

### Technology table

| Layer | What is used |
|---|---|
| Backend | Java 21, Spring Boot 3.4 (web module only), **plain JDBC** with `PreparedStatement` and a hand-written transaction manager, Flyway, OpenPDF, Apache POI |
| Database | MySQL 8.0.16+, InnoDB, utf8mb4, `CHECK` constraints enforced |
| Frontend | React 18, TypeScript, Vite 6, TanStack Query, React Router, Recharts, CSS Modules |
| Design | IBM Plex Sans and Source Serif 4 (self-hosted); sapphire `#0E2A47`, blue `#1E4C7C`, gold `#C9A227` |
| Tests | JUnit 5, ArchUnit, JaCoCo (85% gate), Vitest, Playwright |

---

## 7. Running it yourself

### What you need

| Tool | Needed for | Check |
|---|---|---|
| **JDK 21+** | backend and console | `java -version` must say 21 or higher |
| **MySQL 8.0.16+** | everything | must be running on port 3306 |
| **Node.js 22 LTS** | *only* for frontend hot-reload development | `node -v` |

> **Java 17 is not enough.** If you see `class file version 65.0`, you are on an old JDK.

### Step 1 — create the databases (once)

In a MySQL root session:

```sql
CREATE DATABASE los CHARACTER SET utf8mb4;
CREATE DATABASE los_verify CHARACTER SET utf8mb4;   -- for the built-in verification scenarios
CREATE USER 'los'@'%' IDENTIFIED BY 'choose-a-strong-password';
GRANT ALL ON los.* TO 'los'@'%';
GRANT ALL ON los_verify.* TO 'los'@'%';
```

You do not need to load any tables — Flyway creates everything on first start.

### Step 2 — settings (once)

Copy `.env.example` to `.env` in the project root and fill it in:

```dotenv
DB_URL=jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
DB_USER=los
DB_PASSWORD=choose-a-strong-password
SPRING_PROFILES_ACTIVE=demo
LOS_PROFILE=demo
DEMO_USER_PASSWORD=Lending#Desk2026
```

You have two ways to start:

| Choice | Set this | You get |
|---|---|---|
| **Demo system** (recommended for a first look) | `SPRING_PROFILES_ACTIVE=demo`, `LOS_PROFILE=demo`, `DEMO_USER_PASSWORD` | Sample customers, applications, and one user per role |
| **Empty system** | `ADMIN_BOOTSTRAP_PASSWORD` | One ADMIN who must change the password at first sign-in, then creates the other users |

`.env` is git-ignored and must never be committed.

### Step 3a — the console app

```powershell
powershell -ExecutionPolicy Bypass -File backend\scripts\windows\run-console.ps1
```

It builds the jar on first use, then starts the menu. Sign in, and press `0` to exit.
Run it in a real terminal window so typed passwords stay hidden.

### Step 3b — the web app

```powershell
cd backend; .\mvnw.cmd -Pweb -DskipTests package
```

```powershell
powershell -ExecutionPolicy Bypass -File backend\scripts\windows\run-backend.ps1
```

Then open **http://localhost:8080**. The `-Pweb` build packs the React UI inside the
jar, so one file serves both the UI and the API.

### Step 3c — frontend with hot reload

With the backend already running, in a second terminal:

```powershell
cd frontend; npm ci; npm run dev
```

Open **http://localhost:5173**. Vite forwards `/api` to the backend on port 8080.

---

## 8. Demo users

Only in the demo profile. All of them share whatever you set as `DEMO_USER_PASSWORD`.

| Sign in as | Role | Use it to see |
|---|---|---|
| `LO.ANITA`, `LO.RAVI` | Loan Officer | Creating customers and applications, the live eligibility assessment |
| `RV.MEERA`, `RV.SANJAY` | Reviewer | The review queue, approving and rejecting |
| `CO.FARHAN` | Credit Officer | Credit approval and the generated Application Form PDF |
| `DO.KAVYA` | Disbursement Officer | The disbursement queue, typed confirmation, receipts |
| `AU.VIKRAM` | Auditor | Read-only access and the audit log |
| `ADMIN` | Administrator | Users, product rules, business date, utilities, verification |

> Five wrong passwords lock an account for 15 minutes.

**Note:** there is no public sign-up. Accounts are created by an administrator only.

---

## 9. Reports

All six reports are defined once, as SQL, in
[`backend/sql/reports.sql`](backend/sql/reports.sql) — not scattered through Java code.
Every value is bound with `?`, and sort columns are whitelisted.

| Code | Report | Answers |
|---|---|---|
| **R1** | Application register | "Show me every application, filtered and paginated" |
| **R2a / R2b** | Pipeline by product and status / by branch and product | "Where is everything stuck?" |
| **R3a / R3b** | Disbursement summary by day, month or FY quarter / by branch | "How much did we lend, and when?" |
| **R4** | Overdue reviews | "What has been waiting too long?" |
| **R5** | Customers with applications but no disbursement | "Who did we lose?" |
| **R6** | Repeat applicants | "Who comes back to us?" |

Each one offers CSV (with a UTF-8 BOM and Indian number formatting), Excel and print
export, a chart where it helps, and a **View SQL** drawer showing the exact
parameterised query that produced the numbers.

---

## 10. Security

| Area | What is done |
|---|---|
| **Sign-in** | Required for every `/api/**` call. Only sign-in, CSRF and health are public. The console asks before showing any menu. |
| **No account enumeration** | Unknown user, wrong password, locked and disabled accounts all return the *same* message in the *same* time. The real reason goes to `audit_log`. |
| **Lockout** | 5 failures locks for 15 minutes. The counting is atomic in SQL, so parallel attempts cannot slip past it. |
| **Live sessions** | Re-checked on *every* request. Disabling a user, changing their roles or resetting their password ends their sessions immediately. Idle timeout 15 min, absolute 8 hours. |
| **Roles** | Enforced three times: URL rules, `@PreAuthorize`, and again inside the service layer. The console applies the same service-layer checks. |
| **Passwords** | BCrypt, cost 12. |
| **Aadhaar** | Encrypted with AES-256-GCM using `KYC_ENC_KEY`. PAN, mobile and email are masked on screen; a full reveal is restricted and audited. |
| **SQL injection** | Every query uses bound parameters. There is no string concatenation into SQL anywhere. |
| **Web headers** | HttpOnly `SameSite=Strict` session cookie (Secure in prod), session ID rotated at sign-in, CSRF token on every state-changing call, strict CSP / HSTS / frame headers, per-IP sign-in rate limit. Fonts and assets are self-hosted so the CSP can stay strict. |

---

## 11. Settings (environment variables)

| Variable | Purpose | Default |
|---|---|---|
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | MySQL connection | `jdbc:mysql://localhost:3306/los`, `los`, empty |
| `SPRING_PROFILES_ACTIVE` / `LOS_PROFILE` | `dev`, `demo` or `prod` (web / console) | `dev` |
| `KYC_ENC_KEY` | base64 of 32 random bytes for Aadhaar encryption (`openssl rand -base64 32`). **Required in prod.** | a dev key, with a warning |
| `ADMIN_BOOTSTRAP_PASSWORD` | Creates the first ADMIN when no users exist | none |
| `DEMO_USER_PASSWORD` | Password for the demo users | none |
| `VERIFY_DB_URL` | Isolated schema for the Verification Center | derived (`.../los_verify`) |
| `LOS_DOCUMENTS_DIR`, `LOS_EXPORTS_DIR` | Where PDFs and CSVs are written | `./data/documents`, `./data/exports` |
| `LOS_UTILITIES_ENABLED` | Start the background schedulers | `true` |
| `LOS_SESSION_IDLE_MINUTES`, `LOS_SESSION_MAX_HOURS` | Session timeouts | `15`, `8` |
| `PORT` | Backend HTTP port | `8080` |
| `BACKEND_PORT` | Which backend port the Vite dev server forwards to | `8080` |
| `E2E_BASE_URL` | Where Playwright should point | `http://localhost:8080` |

Secrets are read **only** from the environment. Note that `java -jar` on its own does
*not* read `.env` — use the PowerShell scripts, or export the variables yourself.

---

## 12. Tests

The integration tests run against your real local MySQL, so create two disposable
databases first:

```sql
CREATE DATABASE los_test CHARACTER SET utf8mb4;   -- core and console tests
CREATE DATABASE los_web  CHARACTER SET utf8mb4;   -- web API tests
GRANT ALL ON los_test.* TO 'los'@'%';
GRANT ALL ON los_web.*  TO 'los'@'%';
```

> **These tests clear transactional tables.** Never point them at your application database.

```powershell
$env:LOS_TEST_DB_PASSWORD = '<the los password>'
```

```powershell
cd backend; .\mvnw.cmd verify
```

```powershell
cd backend; .\mvnw.cmd -Pweb -DskipFrontend=true verify
```

```powershell
cd frontend; npm run lint; npm run typecheck; npm test
```

| Kind | Tool | What it covers |
|---|---|---|
| Unit | JUnit 5 | EMI and FOIR arithmetic, the state machine, eligibility rules, formatting |
| Integration | JUnit 5 on real MySQL | Full journeys, transactions, concurrency, locking, reports |
| Architecture | ArchUnit | Layering is not violated (for example, DAOs never call services) |
| Coverage | JaCoCo | The build fails below 85% line coverage on the service and DAO packages |
| Frontend unit | Vitest | Components and formatting helpers |
| End-to-end | Playwright | A real browser against the real app, on fresh demo data |

Playwright needs the full web app running on **untouched demo data**, because the tests
create records and expect the demo drafts to be unchanged. It also overwrites the
screenshots in `docs/evidence/`.

```powershell
cd frontend; npx playwright install chromium; $env:E2E_BASE_URL = 'http://localhost:8080'; npx playwright test
```

CI runs all of this on every push — see [`.github/workflows/ci.yml`](../.github/workflows/ci.yml).

---

## 13. Screenshots

| | |
|:--:|:--:|
| ![Dashboard](docs/evidence/ui-01-dashboard.png) | ![Live eligibility assessment](docs/evidence/ui-02-wizard-live-assessment.png) |
| **Dashboard** — KPIs, disbursement trend, priority work | **New application** — eligibility recalculated as you type |
| ![Review queue](docs/evidence/ui-04-review-queue.png) | ![Disbursement queue](docs/evidence/ui-06-disbursement-queue.png) |
| **Review queue** — what each reviewer must act on | **Disbursement queue** — approved loans awaiting payout |
| ![Core banking reconciliation](docs/evidence/ui-09-core-banking-reconciliation.png) | ![View SQL](docs/evidence/ui-14-view-sql.png) |
| **Core banking** — reconciles LOS against the core table | **Reports** — the exact SQL behind every number |

More in [`docs/evidence/`](docs/evidence/).

---

## 14. Full documentation

| Document | What is in it |
|---|---|
| [Design document](docs/DESIGN.md) ([PDF](docs/DESIGN.pdf)) | Architecture, state machine, sequence diagrams, transaction boundaries, concurrency, RBAC, decisions log |
| [ER diagram](docs/ER_DIAGRAM.md) | The full schema in detail ([SVG](docs/er-diagram.svg), [PNG](docs/er-diagram.png)) |
| [Test cases](docs/TEST_CASES.md) ([XLSX](docs/TEST_CASES.xlsx)) | The written test cases |
| [Traceability matrix](docs/TRACEABILITY.md) | Each requirement mapped to the code and test that prove it |
| [Self audit](docs/SELF_AUDIT.md) | Known gaps and limitations, written honestly |
| [Testing guide](docs/TESTING_GUIDE.txt) | A step-by-step manual script for a reviewer to check the project by hand |
| [OpenAPI spec](docs/openapi.json) | The REST API (Swagger UI at `/swagger-ui.html` outside prod) |
| [Presentation](docs/presentation/Mini_LOS_Demo.pptx) | Slides with speaker notes and a demo script |

`docs/tools/` holds the scripts that regenerate the diagrams, the design PDF, the
test-case sheet and the slide deck. Run `npm install` in that folder first.

---

## 15. Troubleshooting

| Symptom | Fix |
|---|---|
| `UnsupportedClassVersionError ... class file version 65.0` | You are on Java 17 or older. Install JDK 21 and make sure `java -version` agrees. |
| Maven cannot find the parent pom | Run Maven from `backend/`, not from the project root. |
| `Port 8080 already in use` | Set `PORT` to a free port. For frontend dev, set `BACKEND_PORT` to match. |
| `'vite' is not recognized` | Run `npm ci` in `frontend/` first. |
| Sign-in page loads, but signing in fails in dev mode | The backend is not running, or `BACKEND_PORT` points at the wrong port. |
| `Check constraint ... is violated` on startup | Your MySQL is older than 8.0.16. Upgrade. |
| Nobody can sign in on a fresh prod database | Set `ADMIN_BOOTSTRAP_PASSWORD` (10+ chars, upper, lower, digit, symbol) and restart. |
| The demo password stopped working | Demo users are only created when missing, so they kept their old password. Reset it as ADMIN, or start from an empty database. |
| "Security token missing or expired" | The CSRF cookie expired with the session. Reload the page. |
| Account locked | Wait 15 minutes, or have an ADMIN reset the password. |
| Verification Center says access denied | Create `los_verify` and grant the app user `ALL` on it (see [Step 1](#step-1--create-the-databases-once)). |
| Tests fail with `Access denied` or `Unknown database` | Create `los_test` and `los_web`, and set `LOS_TEST_DB_PASSWORD` (see [Tests](#12-tests)). |

---

<sub>Business logic is pinned to **Asia/Kolkata** regardless of the server's time zone.
Money is `DECIMAL(15,2)` everywhere; FOIR is `DECIMAL(9,4)`.</sub>
