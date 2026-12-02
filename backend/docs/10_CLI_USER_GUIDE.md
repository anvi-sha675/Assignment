# 10 — CLI user guide

How to sign in and use the menu-driven console. For installation see
[16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md); for settings see
[17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md).

---

## 1. Starting the console

Windows, from the `backend/` folder:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\windows\run-console.ps1
```

The script loads `.env`, checks that Java is 21 or newer and that MySQL is reachable,
builds the jar on first use, and starts the console.

Any platform, once the jar is built:

```powershell
java -jar loan-console/target/sanchay-los-console.jar
```

> `java -jar` on its own does **not** read `.env`. Either use the script or export the
> variables yourself.

### 1.1 Command-line flags

| Flag | Effect |
|---|---|
| `--no-color` | Plain text only — no ANSI escape codes. Use it when piping output to a file or on a terminal that shows escape sequences as garbage |
| `--no-utilities` | Do not start the background schedulers in this instance. Use it when another console or the web app is already running the utilities against the same database |

Several console instances can run against one database at the same time, one per user.
Run exactly one instance **without** `--no-utilities`.

### 1.2 Signing in

```
Sanchay LOS  console  |  profile demo
User code: LO.ANITA
Password:
```

* The user code is upper case (`LO.ANITA`, `ADMIN`). The password is never echoed.
* Unknown user, wrong password, locked account and disabled account all produce the
  **same** message in the same time — the real reason goes to `audit_log`.
* Five failures in a row lock the account for fifteen minutes. The console prints
  *Too many failed sign-in attempts. Exiting.* and quits; restart it to try again.
* A new or reset account must change its password first: *You must change your password
  before continuing.* Enter the new one twice. The rule is 10+ characters with upper case,
  lower case, a digit and a symbol, and it must not contain your user code.

---

## 2. The main menu

```
Sanchay LOS  |  user LO.ANITA [LOAN_OFFICER]  |  business date 2026-11-26
 1 Customers        2 Applications      3 Review
 4 Credit Approval  5 Disbursement      6 Reports
 7 Utilities        8 Settings          9 Demo
 D Dashboard        A Administration    P Change my password
 S Switch user      0 Exit
Choose:
```

The header always shows the brand, the signed-in user with their roles, and the business
date (highlighted when it has been overridden).

Any role may **open** any menu. Every action then checks the role, so a forbidden action
prints `[FORBIDDEN_ROLE] This action requires the role …` and changes nothing. That is
deliberate: the menus stay predictable and the authorisation happens where it matters.

### 2.1 Navigation conventions

| Convention | Behaviour |
|---|---|
| `0` | Back from a submenu; **Exit** from the main menu |
| `cancel` | Typed at any prompt: abandons the action without saving anything |
| Invalid input | The prompt explains the problem and asks again. Nothing partially entered is saved |
| Yes/no prompts | Accept only `Y`, `N`, `YES`, `NO` |
| Amounts | `100000` or `1,00,000` both work |
| Tenure | Whole months only; `12.5` is refused, never rounded |
| Dates | `yyyy-MM-dd` |
| Picking an application | Type the full number (`PL/BR001/2026/000006`) **or** the numeric `ID` shown in any list |
| After an action | You return to the **main** menu, so choose the menu number again for the next action |
| Idle | After `LOS_SESSION_IDLE_MINUTES` (default 15) the session expires at the prompt and you must sign in again |

---

### 2.2 The menu map

```mermaid
flowchart LR
    M{{"Main menu"}}
    M --> C1["1 Customers"] --> C1a["1 Create · 2 Search · 3 View<br/>4 Edit · 5 Reveal full KYC"]
    M --> C2["2 Applications"] --> C2a["1 Create draft · 2 Edit draft · 3 Submit<br/>4 View + history · 5 List · 6 Schedule · 7 Documents"]
    M --> C3["3 Review"] --> C3a["1 Approve · 2 Reject"]
    M --> C4["4 Credit Approval"] --> C4a["1 Submit credit approval · 2 Reject"]
    M --> C5["5 Disbursement"] --> C5a["1 Disburse · 2 View receipt · 3 Save receipt PDF"]
    M --> C6["6 Reports"] --> C6a["1–8 — R1, R2a, R2b, R3a,<br/>R3b, R4, R5, R6 · CSV export"]
    M --> C7["7 Utilities"] --> C7a["1–2 Run now · 3 Runs · 4 Alerts · 5 Reconciliation<br/>6 Acknowledge · 7 Core records · 8 Schedule"]
    M --> C8["8 Settings"] --> C8a["1–2 Business date · 3 View rules<br/>4 Reload · 5 Edit rules · 6 History"]
    M --> C9["9 Demo"] --> C9a["1 Rollback test<br/>2 Verification scenarios"]
    M --> CD["D Dashboard"]
    M --> CA["A Administration"] --> CAa["1 List users · 2 Create · 3 Edit<br/>4 Reset password · 5 Audit log"]
    M --> CP["P Change my password"]
    M --> CS["S Switch user"]
    M --> C0["0 Exit"]

    style M fill:#0E2A47,color:#fff
    style C9 fill:#C9A227,color:#000
    style CA fill:#1E4C7C,color:#fff
```

`9 Demo` exists only in the demo profile. Every other menu is always visible — the **action**
checks your role, not the menu, so a forbidden choice prints `[FORBIDDEN_ROLE]` and changes
nothing.

---

## 3. Menu reference

### 3.1 `1` Customers

```
 1 Create   2 Search (ID / name / mobile)   3 View   4 Edit   5 Reveal full KYC (audited)   0 Back
```

| Choice | Who | Notes |
|---|---|---|
| `1` Create | Loan officer | Prompts for name, date of birth, mobile, optional email, address, city, state, PIN, optional PAN, optional Aadhaar (hidden input). Prints the new code, e.g. `Created customer C-000023 (Test Customer One)` |
| `2` Search | Everyone | By customer code, partial name, or mobile prefix |
| `3` View | Everyone | PII is masked: `98XXXXXX10`, `XXXXXX234K`, `XXXX XXXX 0100`, masked email |
| `4` Edit | Loan officer | Press Enter to keep a value. Leaving PAN or Aadhaar blank **keeps** the stored value |
| `5` Reveal full KYC | Credit officer, auditor | Asks for confirmation, prints the full PAN and Aadhaar, and writes a `KYC_REVEAL` audit row |

Validation refuses, among others: a mobile that is not 10 digits starting 6–9, a duplicate
mobile (naming the existing customer), a duplicate PAN or Aadhaar, a PIN that is not six
digits, a malformed PAN, an Aadhaar that fails the Verhoeff checksum, and a date of birth
on or after the business date.

> Demo seed customers store only the last four Aadhaar digits, so revealing their KYC
> prints *Aadhaar not on file (only the last 4 digits are stored: XXXX XXXX 0100)*. That is
> expected; customers created through the application are fully encrypted.

### 3.2 `2` Applications

```
 1 Create draft   2 Edit draft   3 Submit   4 View details + history   5 List (filter)
 6 Repayment schedule   7 Documents + save Application Form PDF   0 Back
```

| Choice | Who | Notes |
|---|---|---|
| `1` Create draft | Loan officer | Customer, product, branch, amount, tenure, income, obligations, optional co-borrower (name **and** relation). Shows a live preview: `Preview: EMI ₹ 8,884.88, FOIR 17.77% -> all rules pass`, then creates the draft |
| `2` Edit draft | Loan officer | Only while `DRAFT` |
| `3` Submit | Loan officer | Confirm with `Y`. Prints the full rule table with PASS/FAIL per rule, the EMI and the rate, then the new status |
| `4` View details + history | Everyone | Header, assessment, the rules it was judged by, and the complete timeline with the acting user for each row |
| `5` List (filter) | Everyone | Filter by product, status, branch or search text |
| `6` Repayment schedule | Everyone | Month-by-month opening balance, EMI, interest, principal, closing balance, with totals |
| `7` Documents | Everyone | Lists generated documents and saves the Application Form PDF to the exports folder |

Creating a second active application for the same customer and product gives
`[ACTIVE_APPLICATION_EXISTS] … already has an active PERSONAL application …`.

### 3.3 `3` Review

Shows the `UNDER_REVIEW` queue with days waiting, colour-coded: plain, amber *due today* at
the threshold, red *OVERDUE* beyond it.

```
 1 Approve   2 Reject (reason)   0 Back
```

Reviewer only, and never your own application — otherwise
`[MAKER_CHECKER_VIOLATION] … a different user must review it`. A rejection reason shorter
than ten characters is refused (*A rejection reason of at least 10 characters is required
(got 2)*) and nothing changes.

An approval prints `approved; now in [CREDIT_APPROVAL]`.

### 3.4 `4` Credit Approval

Shows the `APPROVED` queue with the amount, the reviewer, and whether credit approval has
already been given.

```
 1 Submit credit approval (generates the Application Form)   2 Reject (reason)   0 Back
```

Credit officer only, and neither the maker nor the reviewer. Success prints the path of the
generated PDF, e.g.
`Credit approved. Application Form: ...\data\documents\application-form-PL-BR001-2026-000006.pdf`.

### 3.5 `5` Disbursement

Shows credit-approved applications awaiting payout.

```
 1 Disburse   2 View receipt   3 Save receipt PDF   0 Back
```

Disbursement officer only, and independent of the maker, reviewer and credit approver.

The amount is shown locked to the approved amount. You are asked to **type the last four
digits** of the application number; a mismatch prints *Confirmation did not match; nothing
was disbursed.* Press Enter at the reference prompt to let the system generate
`DSB-yyyyMMdd-BR001-XXXXXX`. A manual reference is accepted only in the demo profile.

### 3.6 `6` Reports

Eight entries covering the six reports:

| Entry | Code | Report |
|:-:|---|---|
| `1` | `R1_APPLICATION_REGISTER` | Application register (filters, pagination, sorting) |
| `2` | `R2A_PRODUCT_PIPELINE` | Pipeline: count and value by product and status |
| `3` | `R2B_BRANCH_PIPELINE` | Pipeline: count and value by branch and product |
| `4` | `R3A_DISBURSEMENT_SUMMARY` | Disbursement summary by period (`DAILY`, `MONTHLY`, `QUARTERLY`) |
| `5` | `R3B_BRANCH_DISBURSEMENT` | Branch-wise disbursement |
| `6` | `R4_OVERDUE_REVIEWS` | Overdue reviews beyond the threshold |
| `7` | `R5_CUSTOMERS_WITHOUT_DISBURSEMENT` | Customers with applications but no disbursement |
| `8` | `R6_REPEAT_APPLICANTS` | Repeat applicants |

Each report prompts for its parameters with hints — `product (PERSONAL/EDUCATION, blank =
all)`, `from (yyyy-MM-dd, blank = default)`, `granularity (DAILY/MONTHLY/QUARTERLY)` — and
blank means "no filter". Output is a box table with a `TOTAL` footer in Indian format, the
row count, and the parameters that were bound. Answer `Y` to **Export CSV?** and the file
is written to the exports folder with a UTF-8 BOM so Excel opens it correctly. Every export
writes a `REPORT_EXPORT` audit row.

### 3.7 `7` Utilities

The screen first shows both utilities' schedules, the next Overdue Review run and the last
CoreDataPush heartbeat.

```
 1 Run Overdue Utility now   2 Run CoreDataPush now   3 View runs   4 View alerts   5 Reconciliation
 6 Acknowledge alert   7 Core banking records (NG_CORE_BANKING)   8 Change utility schedule   0 Back
```

| Choice | Who |
|---|---|
| `1`, `2` Run now | Administrator. Identical code path to the scheduled run, recorded as `MANUAL` |
| `3` View runs | Everyone |
| `4` View alerts | Everyone |
| `5` Reconciliation | Everyone. A clean result reads *Reconciled: no missing records, no duplicates* |
| `6` Acknowledge alert | Reviewer or administrator |
| `7` Core banking records | Everyone |
| `8` Change utility schedule | Administrator. Takes effect immediately |

Running Overdue Review twice in a row creates `0 new alert(s)` the second time — one alert
per application per type.

### 3.8 `8` Settings

```
 1 Set business date   2 Reset business date to today   3 View product config   4 Reload config
 5 Edit product rules (new version)   6 Product rules history   0 Back
```

Viewing is open to everyone; changes require `ADMIN`. Editing the rules prompts for each
value with the current one shown as the default, requires a change reason, and creates a
**new version** — existing applications keep the version they were judged by.

### 3.9 `9` Demo

Demo profile only.

```
 1 Controlled rollback test (fault injection)   2 Verification scenarios runner   0 Back
```

* **`1`** arms a failure at a chosen point, attempts the action, and then shows that the
  status is unchanged and no disbursement or history row was written — the explicit
  rollback demonstrated rather than asserted. Administrator or disbursement officer.
* **`2`** runs the fourteen verification scenarios (S01–S14) against the isolated
  `los_verify` schema; live data is untouched. Expect `14 / 14 passed`, and an HTML
  evidence file is written. Administrator.

### 3.10 `D` Dashboard

Pipeline counts per stage, items needing attention (overdue reviews, unacknowledged alerts,
pending core pushes) and recent activity. Open to everyone.

### 3.11 `A` Administration

```
 1 List users   2 Create user   3 Edit user (roles / branch / active)   4 Reset password   5 Audit log   0 Back
```

Administrator, except that listing users and reading the audit log are also open to
auditors.

* **Create user** asks for the user code, full name, branch, roles (comma-separated) and a
  temporary password typed twice. The new user must change it at first sign-in.
* **Edit user** changes roles, branch or the active flag. Any such change ends that user's
  live sessions immediately.
* **Reset password** unlocks the account, clears the failed count and forces a change at
  the next sign-in.
* **Audit log** filters by event type, user and date range.

### 3.12 `P`, `S`, `0`

| Key | Action |
|---|---|
| `P` | Change your own password: current password, then the new one twice |
| `S` | Sign out and sign in as another user, in the same process. Useful for walking a loan through four roles |
| `0` | Exit. Writes a `LOGOUT` audit row |

---

## 4. Reading the output

* **Tables** are box-drawn, with text left-aligned and numbers right-aligned in Indian
  grouping. A `TOTAL` footer appears where a total makes sense.
* **Status** is shown in brackets with the display label, e.g. `[CREDIT_APPROVAL]` for the
  `APPROVED` status.
* **Errors** appear as `[CODE] message`, for example
  `[FORBIDDEN_ROLE] This action requires the role Reviewer`. The code is stable and can be
  looked up in [13_ERROR_HANDLING_AND_LOGGING.md](13_ERROR_HANDLING_AND_LOGGING.md).
* **Colour** marks state: green success, amber warning or "due today", red failure or
  "overdue". With `--no-color` the same information is carried by the words alone.

---

## 5. A complete walkthrough

Four users, one loan, from capture to `EXIT`. Switch user with `S` between steps.

| Step | Sign in as | Do this | Expect |
|:-:|---|---|---|
| 1 | `LO.ANITA` | `1` → `1` Create customer | `Created customer C-0000xx` |
| 2 | `LO.ANITA` | `2` → `1` Create draft: PERSONAL, ₹1,00,000, 12 months, income ₹50,000, obligations 0 | `Preview: EMI ₹ 8,884.88, FOIR 17.77% -> all rules pass`, then `Draft PL/BR001/2026/0000xx created` |
| 3 | `LO.ANITA` | `2` → `3` Submit → `Y` | Every rule PASS, `UNDER_REVIEW` |
| 4 | `RV.MEERA` | `3` → `1` Approve | `approved; now in [CREDIT_APPROVAL]` |
| 5 | `CO.FARHAN` | `4` → `1` Submit credit approval | PDF path printed |
| 6 | `DO.KAVYA` | `5` → `1` Disburse, type the last four digits, Enter for the reference | Receipt with `DSB-…`, status `DISBURSED` |
| 7 | `ADMIN` | `7` → `2` Run CoreDataPush now | `claimed 1, pushed 1` |
| 8 | `ADMIN` | `7` → `5` Reconciliation | *Reconciled: no missing records, no duplicates* |
| 9 | `ADMIN` | `2` → `4` View details | `[EXIT]`, and all seven history rows naming the four officers and `SYSTEM` |

The full manual script, with every test record written out, is in
[../TESTING.md](../TESTING.md) and summarised in
[15_TEST_RESULTS.md](15_TEST_RESULTS.md).

---

## 6. Tips

* Run the console in a real terminal window, not a pipe, so typed passwords stay hidden.
* Exit the console (`0`) before rebuilding — a running instance holds the jar file open on
  Windows.
* To demonstrate ageing and overdue behaviour, move the business date forward with
  `8` → `1` rather than waiting.
* If a list is long, note the numeric `ID` column; it is faster to type than the full
  application number.

Related: [11_ROLE_AND_PERMISSION_MATRIX.md](11_ROLE_AND_PERMISSION_MATRIX.md) · [19_TROUBLESHOOTING.md](19_TROUBLESHOOTING.md)
