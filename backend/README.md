# Sanchay LOS — Backend + Console

This is the **backend-and-console-only** build of **Sanchay LOS (Mini Loan Origination System)**: a loan origination system for Personal and Education loans, from application capture through the core banking push, with an auditable trail at every step.

It does **not** include the REST API (`loan-web`) or the React UI (`loan-frontend`) — this folder is a standalone copy containing only the Java backend and the menu-driven console application that runs on top of it.

```
DRAFT → UNDER_REVIEW → CREDIT APPROVAL (APPROVED) → DISBURSED → CORE_BANKING_PUSH → EXIT
   └──────────┴──────────────────┴──→ REJECTED (reason recorded at the stage it happened)
```

## What's in this folder

| Module | What it is |
|---|---|
| `loan-core` | Domain model, business rules, services, DAOs (plain JDBC via `PreparedStatement`, own `TransactionManager` — no JPA/Hibernate/ORM), security checks, scheduled utilities (overdue review, core data push), Flyway DB migrations |
| `loan-console` | The application itself: a menu-driven console (sign-in, customers, applications, review, credit approval, disbursement, reports, utilities, settings, administration, audit log) |
| `sql/` | `schema.sql` and `reports.sql` — reference copies of the schema and report SQL (the app also creates its own tables via Flyway on first start) |
| `scripts/windows/` | PowerShell helper scripts to build and run the console |
| `.env.example` | Template for environment settings (copy to `.env`) |

No ORM, no web server, no Node.js required — just Java and MySQL.

## Requirements

- **JDK 21+**
- **MySQL 8.0.16+**
- (Windows helper scripts are PowerShell; on macOS/Linux use Maven directly — see "Build/run by hand" below.)

## How to run it (Windows)

1. **Create the databases once**, in a MySQL root session:
   ```sql
   CREATE DATABASE los CHARACTER SET utf8mb4;
   CREATE DATABASE los_verify CHARACTER SET utf8mb4;   -- isolated schema used by the demo verification scenarios
   CREATE USER 'anvesha'@'%' IDENTIFIED BY 'anvesha@123';
   GRANT ALL ON los.* TO 'anvesha'@'%';
   GRANT ALL ON los_verify.* TO 'anvesha'@'%';
   ```
   The application creates every table itself on first start (Flyway) — there is nothing else to load manually.

2. **Configure settings once.** Copy `.env.example` to `.env` and fill in:
   - `DB_URL` (e.g. `jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata`), `DB_USER`, `DB_PASSWORD`
   - **For a demo system** (sample customers/applications, one user per role): set `LOS_PROFILE=demo` and `DEMO_USER_PASSWORD`
   - **For an empty system**: set `ADMIN_BOOTSTRAP_PASSWORD` — this creates the first `ADMIN` user, who must change the password at first sign-in and then creates other users from the Administration menu
   - For real (non-demo) use: set `KYC_ENC_KEY` (base64 of 32 random bytes) — this encrypts Aadhaar numbers at rest

   The run script also reads `.env.local.sh` if `.env` doesn't exist.

3. **Start MySQL**, then run, from this folder, in PowerShell:
   ```powershell
   powershell -ExecutionPolicy Bypass -File scripts\windows\run-console.ps1
   ```
   This checks Java and that MySQL is reachable, builds the jar on first use, and starts the console. Sign in, and exit with option `0`.
   You can run several console instances at once against the same database (one per user).

### Build / run by hand (any OS)

```powershell
.\mvnw.cmd package          # Windows — add -DskipTests to skip tests
```
```bash
./mvnw package              # macOS/Linux — add -DskipTests to skip tests
```

Then run the console jar directly:

```bash
java -jar loan-console/target/sanchay-los-console.jar
```

Optional flags: `--no-color` (plain text output), `--no-utilities` (don't start the scheduled background jobs in this console instance).

### Demo users (only when `LOS_PROFILE=demo`)

| User | Role |
|---|---|
| `LO.ANITA`, `LO.RAVI` | Loan officer (maker) |
| `RV.MEERA`, `RV.SANJAY` | Reviewer |
| `CO.FARHAN` | Credit officer |
| `DO.KAVYA` | Disbursement officer |
| `AU.VIKRAM` | Auditor (read-only) |
| `ADMIN` | Administrator |

All demo users share the password in `DEMO_USER_PASSWORD` (here **`Anvesha@123`**). The database login is `anvesha` / `anvesha@123`. Outside the demo profile there are no demo users — create the first `ADMIN` via `ADMIN_BOOTSTRAP_PASSWORD` instead.

## Testing

See **[TESTING.md](TESTING.md)** for what to test: the automated test command, the 14 verification scenarios, step-by-step manual tests E1–E25, every test record (users, customers with KYC values, applications), and the results of the last full run (27 / 27 passed).

## Console menus

Every action calls the same backend services with the signed-in user's roles; history and the audit log always record the real acting user. Every prompt re-validates input and re-asks until it's valid — type `cancel` at any prompt to back out.

| Menu | What it does | Who can use it |
|---|---|---|
| **1 Customers** | Create · search (ID / name / mobile) · view · edit · reveal full KYC (audited) | Create/edit: loan officer; reveal: credit officer, auditor |
| **2 Applications** | Create draft · edit draft · submit (eligibility, EMI, FOIR checks) · view details + history · list · repayment schedule · documents + Application Form PDF | Create/edit/submit: loan officer |
| **3 Review** | Queue with days waiting · approve · reject (with reason) | Reviewer (not the maker) |
| **4 Credit Approval** | Queue · approve (generates the Application Form) · reject (with reason) | Credit officer (not maker/reviewer) |
| **5 Disbursement** | Queue · disburse (confirm last 4 digits) · view/save receipt PDF | Disbursement officer (independent) |
| **6 Reports** | Six reports (R1–R6) with filters · CSV export | Everyone |
| **7 Utilities** | Run Overdue Review / Core Data Push now · run log · alerts · acknowledge alert · reconciliation · change schedule | Run/schedule: admin; acknowledge: reviewer, admin |
| **8 Settings** | Business date (set/reset) · view/edit product rules (new audited version) · rules history · reload config | Changes: admin |
| **9 Demo** | Controlled rollback test · 14 verification scenarios (runs against `los_verify`) | Demo profile only; admin / disbursement officer |
| **D Dashboard** | Pipeline by stage · items needing attention · recent activity | Everyone |
| **A Administration** | List users · create user · edit roles/branch/active · reset password · audit log | Admin (list and audit log: also auditor) |
| **P / S / 0** | Change my password · Switch user · Exit | Everyone |

## Why raw JDBC, no ORM

This project deliberately avoids JPA/Hibernate/Spring Data/jOOQ/MyBatis. All persistence goes through hand-written DAOs using `PreparedStatement` and an explicit `TransactionManager`, with monetary values carried end-to-end as `BigDecimal` (never `float`/`double`) and formatted with Indian digit grouping throughout.

## Notes on this copy

- This folder was extracted from the full Sanchay LOS repository to package just the backend + console deliverable. The full repository (which also contains the REST API module `loan-web` and the React frontend `loan-frontend`) is maintained separately.
- Build artifacts (`target/` directories) were not copied — the first `mvnw package` will regenerate them.
