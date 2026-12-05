# Sanchay LOS — Testing Guide (backend + console)

This guide shows how to start the system and what to test, with every test record you need (users, customers, KYC values, applications) written out so you can type them in exactly.

All tests below were run on **27 Nov 2026** against a fresh demo database. Every check passed; the results are recorded at the end ([Results of the last run](#9-results-of-the-last-run)).

Contents
1. [Setup](#1-setup)
2. [Start the console](#2-start-the-console)
3. [Automated tests](#3-automated-tests-176-tests)
4. [Built-in verification scenarios](#4-built-in-verification-scenarios-14-checks)
5. [Test records (users, customers, KYC, applications)](#5-test-records)
6. [Manual tests E1–E25](#6-manual-tests-e1e25)
7. [Tips for using the console](#7-tips-for-using-the-console)
8. [Reset and troubleshooting](#8-reset-and-troubleshooting)
9. [Results of the last run](#9-results-of-the-last-run)

---

## 1. Setup

You need **JDK 21+** (Java 17 is not enough) and **Docker Desktop** (for MySQL). Run commands in PowerShell from this folder.

**1a. Start MySQL in Docker** (first time downloads about 250 MB):

```powershell
docker run -d --name los-mysql -p 127.0.0.1:3306:3306 -e MYSQL_ROOT_PASSWORD=anvesha@123 -e MYSQL_DATABASE=los -e MYSQL_USER=anvesha -e MYSQL_PASSWORD=anvesha@123 -e TZ=Asia/Kolkata mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci --default-time-zone=+05:30
```

Wait about 30 seconds, then create the two extra schemas (`los_verify` for the verification scenarios, `los_test` for the automated tests):

```powershell
docker exec los-mysql mysql -uroot -panvesha@123 -e "CREATE DATABASE IF NOT EXISTS los_verify CHARACTER SET utf8mb4; CREATE DATABASE IF NOT EXISTS los_test CHARACTER SET utf8mb4; GRANT ALL ON los_verify.* TO 'anvesha'@'%'; GRANT ALL ON los_test.* TO 'anvesha'@'%';"
```

> If port 3306 is already taken by the MySQL container from the full project (`sanchay-los-db-1`), skip the `docker run` and use that one. It already has these schemas and the `anvesha` login. Its **root** password is still `RootDemoPass#2026` (set when that container was created).

**Logins at a glance**

| What | User | Password |
|---|---|---|
| MySQL database (used by the app) | `anvesha` | `anvesha@123` |
| MySQL root (new `los-mysql` container) | `root` | `anvesha@123` |
| Console demo users (all 8) | e.g. `ADMIN`, `LO.ANITA` | `Anvesha@123` (capital A: the app requires upper case, lower case, a digit and a symbol) |

**1b. Settings file.** This folder contains a `.env` with demo values:

```
DB_USER=anvesha
DB_PASSWORD=anvesha@123
DB_URL=jdbc:mysql://127.0.0.1:3306/los?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
VERIFY_DB_URL=jdbc:mysql://127.0.0.1:3306/los_verify?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata
LOS_PROFILE=demo
KYC_ENC_KEY=8D3KvXxuzHJS0U9NFaV1tIvXc3W3uzhlxE3UAU+zKxE=
DEMO_USER_PASSWORD=Anvesha@123
```

`LOS_PROFILE=demo` loads the sample data and demo users. Keep `KYC_ENC_KEY` the same for the life of a database, or Aadhaar numbers saved earlier cannot be decrypted.

**1c. Java 21 in this terminal** (skip if `java -version` already says 21 or higher):

```powershell
$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-21"; $env:Path="$env:JAVA_HOME\bin;$env:Path"
```

Change the path to wherever your JDK 21 is installed.

## 2. Start the console

```powershell
powershell -ExecutionPolicy Bypass -File scripts\windows\run-console.ps1
```

You should see `Sanchay LOS  console  |  profile demo` and a `User code:` prompt. It builds itself the first time. Exit with `0`.

If it says `profile dev`, the `.env` was not read: check that `LOS_PROFILE=demo` is in it.

## 3. Automated tests (176 tests)

Exit the console first (the build replaces its jar). Then:

```powershell
$env:LOS_TEST_DB_URL="jdbc:mysql://127.0.0.1:3306/los_test?useSSL=false&allowPublicKeyRetrieval=true"; $env:LOS_TEST_DB_USER="anvesha"; $env:LOS_TEST_DB_PASSWORD="anvesha@123"; .\mvnw.cmd verify
```

**Expected** (takes about 2 minutes):

```
Tests run: 174, Failures: 0, Errors: 0, Skipped: 0     (loan-core)
All coverage checks have been met.
Tests run: 7, Failures: 0, Errors: 0, Skipped: 0       (loan-console)
BUILD SUCCESS
```

The tests use the empty `los_test` schema, so demo data is never touched. Without the three `LOS_TEST_DB_...` settings the tests try to start their own MySQL through Testcontainers, which fails on some Docker Desktop setups with *"Could not find a valid Docker environment"*. That is a setup problem, not an application bug.

## 4. Built-in verification scenarios (14 checks)

Sign in as `ADMIN`, choose `9 Demo` → `2 Verification scenarios runner`.

**Expected:** `14 / 14 passed` (S01–S14). They run on `los_verify`; live data is not changed. An HTML evidence file is written to `docs\evidence\`.

## 5. Test records

### 5.1 Users

All demo users share the password **`Anvesha@123`**.

`DEMO_USER_PASSWORD` is only used when the demo users are first created in an empty database. Changing it later in `.env` does not change existing users; use ADMIN → `A` → `4` Reset password, or start with fresh data.

| User code | Role | Used in tests |
|---|---|---|
| `LO.ANITA` | Loan officer (maker) | E1–E4, E9–E19, E24 |
| `LO.RAVI` | Loan officer | — |
| `RV.MEERA` | Reviewer | E5, E22 |
| `RV.SANJAY` | Reviewer | E21 |
| `CO.FARHAN` | Credit officer | E6 |
| `DO.KAVYA` | Disbursement officer | E7, E20 |
| `AU.VIKRAM` | Auditor (read-only) | E20, E24 |
| `ADMIN` | Administrator | D, E8, E22, E23, E25 |

**New user created during testing (E22):**

| Field | Value |
|---|---|
| User code | `LO.TEST` |
| Full name | `Test Maker Checker` |
| Branch | `BR001` |
| Roles | `LOAN_OFFICER,REVIEWER` |
| Temporary password (typed twice) | `Temp#Pass2026` |
| New password at first sign-in (typed twice) | `New#Pass2026x` |
| Password after admin reset (E23) | `Reset#Pass2026` |

Password rule: 10+ characters with upper case, lower case, a digit and a symbol.

### 5.2 Demo customers (already in the database)

The business date is **26 Nov 2026**; ages are worked out from that date.

| Code | Name | Date of birth | Age | Seeded application | Used in |
|---|---|---|---|---|---|
| `C-000001` | Aarav Sharma | 14 May 1990 | 36 | PL/BR001/2026/000001 (UNDER_REVIEW) | E18 (mobile `9876500010`), E24 |
| `C-000002` | Diya Iyer | 27 Nov 2005 | 20 (one day short) | PL/BR002/2026/000001 (DRAFT) | E17a |
| `C-000003` | Kabir Mehta | 26 Nov 2005 | 21 (birthday today) | PL/BR003/2026/000001 (DRAFT) | E17c, E21, E22 |
| `C-000005` | Rohan Gupta | 26 Nov 1965 | 61 | PL/BR004/2026/000001 (DRAFT) | E17b |

Demo customers have only the **last 4 digits** of Aadhaar stored (the seed cannot encrypt). Revealing their KYC shows `Aadhaar not on file (only the last 4 digits are stored: XXXX XXXX 0100)`. That is expected.

### 5.3 New customers to create (with KYC)

| Field | Customer One (E2) | Customer Two (E9) |
|---|---|---|
| Full name | `Test Customer One` | `Test Customer Two` |
| Date of birth | `1990-06-15` | `1992-03-10` |
| Mobile | `9123456780` | `9123456781` |
| Email | *(Enter to skip)* | *(Enter to skip)* |
| Address line 1 | `10 MG Road` | `10 MG Road` |
| Address line 2 | *(Enter to skip)* | *(Enter to skip)* |
| City | `Mumbai` | `Mumbai` |
| State | `Maharashtra` | `Maharashtra` |
| PIN code | `400001` | `400001` |
| PAN | `TESTA1234B` | `TESTB1234C` |
| Aadhaar (hidden) | `345678901238` | `456789012341` |
| Code you get (fresh DB) | `C-000023` | `C-000024` |

**Valid dummy Aadhaar numbers** (they pass the official Verhoeff checksum): `345678901238`, `456789012341`, `234567890124`.
Each can be used for only one customer. A made-up 12-digit number usually fails the checksum (`345678901360` does).

### 5.4 Bad values for the validation tests (E18, E19)

| Field | Bad value | Why it is refused |
|---|---|---|
| Mobile | `9876500010` | Already belongs to C-000001 (duplicate) |
| PAN | `TESTA1234B` | Already belongs to Customer One (duplicate) |
| Mobile | `12345` | Must be 10 digits starting 6–9 |
| PIN code | `4000` | Must be 6 digits, not starting with 0 |
| PAN | `abc` | Must look like `ABCDE1234F` |
| Aadhaar | `123456789012` | Starts with 1 / fails checksum |
| Date of birth | `2099-01-01` | Must be before the business date |
| Tenure | `12.5` | Whole months only |
| Amount | `abc` | Not a number |
| Rejection reason | `no` | Minimum 10 characters |

### 5.5 Loan applications (with expected numbers)

Branch is `BR001` and co-borrower is none unless stated. The numbers are what a fresh demo database gives if you follow the tests in order.

| Test | Customer | Product | Amount | Tenure | Income | Obligations | Expected | Number (fresh DB) |
|---|---|---|---|---|---|---|---|---|
| E3 | One | PERSONAL | `1,00,000` | `12` | `50,000` | `0` | EMI ₹8,884.88, FOIR 17.77%, eligible | PL/BR001/2026/000006 |
| E10 | Two | PERSONAL | `49,999` | `12` | `50,000` | `0` | REJECTED – AMOUNT_RANGE | PL/BR001/2026/000007 |
| E11 | Two | PERSONAL | `1,00,000` | `61` | `50,000` | `0` | REJECTED – TENURE_RANGE | PL/BR001/2026/000008 |
| E12 | Two | PERSONAL | `1,00,000` | `12` | `19,999` | `0` | REJECTED – MIN_INCOME | PL/BR001/2026/000009 |
| E13 | Two | PERSONAL | `1,00,000` | `12` | `30,000` | `7,000` | REJECTED – FOIR_LIMIT (52.95%) | PL/BR001/2026/000010 |
| E14 | Two | EDUCATION | `2,00,000` | `24` | `30,000` | `0` | REJECTED – CO_BORROWER (co-borrower `Ramesh Two`, `FATHER`) | EL/BR001/2026/000004 |
| E15 | Two | PERSONAL | `1,00,000` | `12` | `30,000` | `5,000` | Eligible, FOIR 46.28%, UNDER_REVIEW | PL/BR001/2026/000011 |
| E22 | Kabir (C-000003) | PERSONAL | `1,00,000` | `12` | `35,000` | `2,000` | Eligible, FOIR 31.10% (created by LO.TEST) | PL/BR001/2026/000012 |

Product rules: PERSONAL ₹50,000–₹5,00,000, 12–60 months, min income ₹20,000, 12% p.a., co-borrower allowed. EDUCATION ₹1,00,000–₹10,00,000, 12–84 months, min income ₹15,000, 10% p.a., co-borrower **not** allowed. Age 21–60, FOIR at most 50%.

Branches: `BR001` Mumbai, `BR002` Bengaluru, `BR003` New Delhi, `BR004` Pune, `BR005` Chennai.

## 6. Manual tests E1–E25

Use `S` to switch user between tests. "→" means "then choose".

### Sign-in and security

| # | Sign in as | Steps | Expected |
|---|---|---|---|
| E1 | — | `LO.ANITA` + wrong password; then `NOBODY.XYZ` + any password; then `LO.ANITA` + `Anvesha@123` | Both failures show the **same** message (does not reveal whether the user exists); correct sign-in shows the main menu. Do not fail 5 times in a row (that is E23). |

### Happy path: one loan from start to finish

| # | Sign in as | Steps | Expected |
|---|---|---|---|
| E2 | LO.ANITA | `1` Customers → `1` Create → Customer One values (5.3) | `Created customer C-0000xx (Test Customer One)` |
| E3 | LO.ANITA | `2` Applications → `1` Create draft → E3 row (5.5) | `Preview: EMI ₹ 8,884.88, FOIR 17.77% -> all rules pass`, then `Draft PL/BR001/2026/0000xx created` |
| E4 | LO.ANITA | `2` → `3` Submit → application number → `Y` | Rule table all PASS, EMI 8,884.88, rate 12%, moved to `UNDER_REVIEW` |
| E5 | RV.MEERA | `3` Review → `1` Approve → number → remarks (Enter) → `Y` | `approved; now in [CREDIT_APPROVAL]` (the queue for the credit officer) |
| E6 | CO.FARHAN | `4` Credit Approval → `1` Submit → number → remarks (Enter) → `Y` | `Credit approved. Application Form: ...\data\documents\application-form-....pdf` (opens as a PDF) |
| E7 | DO.KAVYA | `5` Disbursement → `1` Disburse → number → type `0000` | `Confirmation did not match; nothing was disbursed.` |
|  | DO.KAVYA | `5` → `1` → number → correct last 4 digits (e.g. `0006`) → Enter for reference | Receipt with reference `DSB-yyyyMMdd-BR001-xxxxxx`, status DISBURSED. `5` → `3` saves `data\exports\receipt-....pdf` |
| E8 | ADMIN | `7` Utilities → `2` Run CoreDataPush; `7` → `7` Core banking records; `7` → `5` Reconciliation; `2` → `4` View details → number | Push `claimed 1, pushed 1`; loan in core records; `Reconciled: no missing records, no duplicates`; status `[EXIT]`; history CREATE → SUBMIT → REVIEW_APPROVE → CREDIT_APPROVE → DISBURSE → CORE_PUSH_CLAIM → CORE_PUSH_COMPLETE with LO.ANITA, RV.MEERA, CO.FARHAN, DO.KAVYA, SYSTEM |

### Business rules

For E10–E15: sign in as LO.ANITA, `2` → `1` Create draft with the row from 5.5, then `2` → `3` Submit → `Y`. A rejected application frees the customer for the next one.

| # | Expected |
|---|---|
| E9 | Customer Two created (5.3) |
| E10 | REJECTED, only `AMOUNT_RANGE` fails |
| E11 | REJECTED, only `TENURE_RANGE` fails |
| E12 | REJECTED, only `MIN_INCOME` fails |
| E13 | REJECTED, `FOIR_LIMIT`, FOIR 52.95% |
| E14 | Preview already says 1 rule would fail; REJECTED, `CO_BORROWER: Co-borrower not allowed for EDUCATION` |
| E15 | All PASS, FOIR 46.28%, `UNDER_REVIEW` |
| E16 | Another PERSONAL draft for Customer Two → `[ACTIVE_APPLICATION_EXISTS] ... already has an active PERSONAL application ...` |
| E17 | Submit the seeded drafts: Diya `PL/BR002/2026/000001` → REJECTED `AGE_RANGE` (20); Rohan `PL/BR004/2026/000001` → REJECTED `AGE_RANGE` (61); Kabir `PL/BR003/2026/000001` → eligible, `UNDER_REVIEW` (21 on his birthday counts). Find them with `2` → `5` List and the name as search text. |
| E18 | Create a customer with mobile `9876500010` (new PAN, Aadhaar `234567890124`) → `[DUPLICATE_MOBILE] ... C-000001 (Aarav Sharma)`. Again with a new mobile (e.g. `9123456790`) but PAN `TESTA1234B` → `[DUPLICATE_PAN] ... C-0000xx (Test Customer One)` |
| E19 | Enter the bad values from 5.4 | Blank required fields are asked again at once. Wrong formats are all listed together when the form is submitted, and nothing is saved. Type `cancel` to leave. |

### Roles, maker-checker, rejection reason

| # | Sign in as | Steps | Expected |
|---|---|---|---|
| E20 | LO.ANITA | `3` Review → `1` Approve any application | `[FORBIDDEN_ROLE] This action requires the role Reviewer` |
|  | AU.VIKRAM | `1` → `1` Create (fill all fields) | `[FORBIDDEN_ROLE] ... Loan Officer`, nothing saved |
|  | DO.KAVYA | `7` → `1` Run Overdue Utility | `[FORBIDDEN_ROLE] ... Administrator` |
| E21 | RV.SANJAY | `3` → `2` Reject → Kabir's `PL/BR003/2026/000001` → reason `no` | `A rejection reason of at least 10 characters is required (got 2)`, status unchanged |
|  | RV.SANJAY | `3` → `2` → same number → `Income documents not verified` | `rejected`; View details shows `[REJECTED]` and `REVIEW_REJECT ... Rejected by reviewer: Income documents not verified` |
| E22 | ADMIN | `A` → `2` Create user with the LO.TEST values (5.1); `A` → `1` List users | `Created LO.TEST ...; password change required at first sign-in`; list shows `Must change pw: yes` |
|  | LO.TEST | Sign in with `Temp#Pass2026` | `You must change your password before continuing.` Enter `New#Pass2026x` twice |
|  | LO.TEST | Create and submit the E22 application (5.5), then `3` → `1` Approve it yourself | `[MAKER_CHECKER_VIOLATION] ... a different user must review it` |
|  | RV.MEERA | `3` → `1` Approve the same application | Approved |
| E23 | — | `LO.TEST` with a wrong password 5 times | Console prints `Too many failed sign-in attempts. Exiting.` Start it again |
|  | — | `LO.TEST` with the correct password | Still refused (locked for 15 minutes) |
|  | ADMIN | `A` → `1` List users; `A` → `4` Reset password → `LO.TEST` → `Reset#Pass2026` twice | List shows `Failed 5` and `Locked until`; after reset: `unlocked; change required at next sign-in` |

### Privacy, audit, reports, utilities

| # | Sign in as | Steps | Expected |
|---|---|---|---|
| E24 | LO.ANITA | `1` → `3` View → `C-000001` | Mobile `98XXXXXX10`, PAN `XXXXXX234K`, Aadhaar `XXXX XXXX 0100`, email masked |
|  | LO.ANITA | `1` → `5` Reveal full KYC | `[FORBIDDEN_ROLE] ... Credit Officer or Auditor` |
|  | AU.VIKRAM | `1` → `5` → `C-000023` (Customer One) → `Y` | `PAN TESTA1234B   Aadhaar 3456 7890 1238` |
|  | AU.VIKRAM | `1` → `5` → `C-000001` → `Y` | Full PAN; `Aadhaar not on file ...` (seeded record, see 5.2) |
|  | ADMIN | `A` → `5` Audit log → event type `KYC_REVEAL` | One `KYC_REVEAL ... AU.VIKRAM ... Full KYC viewed` row per reveal |
| E25 | ADMIN | `D` Dashboard | Counts per stage, items needing attention, recent activity |
|  | ADMIN | `6` Reports → each of `1`–`8` with blank filters; answer `Y` to Export CSV once | Rows and a TOTAL in Indian format (e.g. `1,00,000.00`); CSV saved to `data\exports\` and opens in Excel |
|  | ADMIN | `7` → `1` Run Overdue Utility; again; `7` → `4` View alerts | First run creates alerts for reviews waiting **more than** 2 days; second run creates `0 new alert(s)` |

## 7. Tips for using the console

- After each completed action you return to the **main menu**, so pick the menu number again for the next action.
- Yes/no prompts accept only `Y`, `N`, `YES` or `NO`.
- Type `cancel` at any prompt to go back. Invalid input is never saved.
- Money can be typed as `100000` or `1,00,000`. Tenure must be whole months.
- You can type the numeric ID shown in a list instead of a full application number.
- Any role can open any menu, but every action checks the role, so a forbidden action gets `[FORBIDDEN_ROLE]` and changes nothing.

## 8. Reset and troubleshooting

| Problem | Fix |
|---|---|
| `MySQL is not reachable` / `Access denied` | Docker Desktop not running or container stopped: `docker start los-mysql`. Check the `.env` passwords. |
| `profile dev` instead of `profile demo` | `LOS_PROFILE=demo` is missing from `.env`. |
| `UnsupportedClassVersionError` | The terminal uses Java 17; do step 1c. |
| Build fails: `Unable to rename ... sanchay-los-console.jar` | A console is still running and holds the jar; exit it (`0`) and build again. |
| An account is locked | Wait 15 minutes, or ADMIN → `A` → `4` Reset password. |
| `DUPLICATE_MOBILE` / `DUPLICATE_PAN` on E2 or E9 | You ran the tests before; change the last digit of the mobile and the last letter of the PAN, or reset the data. |
| Start over with fresh demo data | `docker rm -f los-mysql`, then repeat step 1a. This **deletes all data**; demo data is recreated on the next start. |

## 9. Results of the last run

Run on 27 Nov 2026 (business date 26 Nov 2026), JDK 21, MySQL 8.4 in Docker.

| Part / test | Result | What was seen |
|---|---|---|
| Automated tests | PASS | 174 + 2 tests, 0 failures, coverage gate met, BUILD SUCCESS |
| Verification scenarios | PASS | 14 / 14 |
| E1 Sign-in | PASS | Same message for wrong password and unknown user |
| E2 Create customer | PASS | C-000023 |
| E3 Draft + EMI | PASS | EMI ₹8,884.88, PL/BR001/2026/000006 |
| E4 Submit | PASS | All rules PASS, UNDER_REVIEW |
| E5 Review approve | PASS | Now in CREDIT_APPROVAL |
| E6 Credit approval + PDF | PASS | application-form-PL-BR001-2026-000006.pdf |
| E7 Disbursement + receipt | PASS | Wrong digits refused; reference DSB-20261126-BR001-AIUEPO; receipt PDF saved |
| E8 Core push + history | PASS | Status EXIT; full history; reconciliation clean |
| E9 Second customer | PASS | C-000024 |
| E10–E14 Rule rejections | PASS | Each failed only its own rule |
| E15 FOIR within limit | PASS | 46.28%, UNDER_REVIEW |
| E16 One active application | PASS | ACTIVE_APPLICATION_EXISTS |
| E17 Age rules | PASS | 20 and 61 rejected; 21 accepted |
| E18 Duplicates | PASS | DUPLICATE_MOBILE, DUPLICATE_PAN |
| E19 Input validation | PASS | Bad DOB, email, PIN, PAN, mobile, Aadhaar and blank city/state refused, nothing saved (tenure `12.5` and amount `abc` were not tried in this run) |
| E20 Role restrictions | PASS | FORBIDDEN_ROLE on every attempt |
| E21 Rejection reason | PASS | Short reason refused; reason recorded in history |
| E22 New user + maker-checker | PASS | Forced password change; MAKER_CHECKER_VIOLATION; other reviewer approved |
| E23 Account lockout | PASS | Locked after 5; reset unlocked |
| E24 KYC masking + audit | PASS | Masked view, reveal restricted, KYC_REVEAL audited |
| E25 Reports, dashboard, overdue | PASS | All 8 reports with totals; CSV with Excel BOM; second overdue run created 0 alerts |

**Total: 27 / 27 PASS.**

The one issue found (revealing a seeded customer's KYC printed `Aadhaar null`) was fixed: it now prints `not on file` with the masked last 4 digits.
