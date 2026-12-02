# 18 — Frontend user guide

How to use the web application. Screenshots of every screen are indexed in
[`assets/screenshots/README.md`](assets/screenshots/README.md). To get the application
running, see [19_INSTALLATION_AND_SETUP.md](19_INSTALLATION_AND_SETUP.md).

---

## 1. Signing in

Open **http://localhost:8080** (or whatever host it is deployed to).

A signed-out visitor at `/` gets the **landing page**, which explains what the system does.
Sign in from there, or go straight to `/login`.

| Point | Detail |
|---|---|
| User code | Upper case, e.g. `LO.ANITA`, `ADMIN` |
| Failure message | Identical for an unknown user, a wrong password, a locked account and a disabled account. The real reason is in the audit log |
| Lockout | Five failures lock the account for fifteen minutes |
| First sign-in | A new or reset account must change its password: 10+ characters with upper case, lower case, a digit and a symbol, not containing the user code |
| No sign-up | There is no self-registration. `/signup` exists only to say so — an administrator creates accounts |
| Idle | A warning appears at 13 minutes with a **Stay active** button; the session ends at 15 |

In the demo profile the demo users share one password. The web README lists them, and
[11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md) §5 gives
their roles.

---

## 2. The shell

| Element | What it does |
|---|---|
| **Ink rail** (left) | Navigation, grouped as Overview, Lending, Operations, Control. It shows **only** what your roles allow. Review and credit items carry a live waiting count. Collapsible |
| **Breadcrumbs** | Where you are, derived from the route; each level is a link |
| **Search** / **Ctrl+K** (⌘K on a Mac) | Command palette: jump to a page, or straight to an application or customer by number, code, name or mobile |
| **Business-date badge** | The date the business logic is using. **Amber** when an administrator has overridden it, and it links to Administration |
| **Core-push pill** | The background push heartbeat. Red means it is unhealthy — open Utilities |
| **Alert bell** | Unacknowledged alerts, with a count |
| **User chip** | Your name and role labels; change password and sign out |

On a narrow screen the rail becomes a sheet behind the menu button.

> Any amount shown anywhere is the exact value the server sent, formatted with Indian digit
> grouping (`1,00,000.00`). The browser never recalculates money.

---

### 2.1 The screen map

Grey means the item only appears for the roles listed; the rail hides the rest.

```mermaid
flowchart LR
    L(["/login · /signup · public landing at /"]) --> D["Dashboard  /"]
    subgraph ov["Overview — everyone"]
        D
        AP["Applications  /applications"]
        NEW["New application  /applications/new"]
        DETAIL["Application detail  /applications/:id"]
        CU["Customers  /customers"]
        C360["Customer 360  /customers/:id"]
    end
    subgraph lend["Lending — role-gated"]
        RV["Review queue  /review<br/>REVIEWER · AUDITOR · ADMIN"]
        CR["Credit approval  /credit<br/>CREDIT_OFFICER · AUDITOR · ADMIN"]
        DI["Disbursements  /disbursement<br/>DISBURSEMENT_OFFICER · AUDITOR · ADMIN"]
    end
    subgraph ops["Operations — everyone"]
        CB["Core banking  /core-banking"]
        RP["Reports  /reports/:code"]
        UT["Utilities  /utilities"]
        AU["Audit log  /audit<br/>ADMIN · AUDITOR"]
    end
    subgraph ctl["Control"]
        AD["Administration  /admin<br/>ADMIN · AUDITOR"]
        VE["Verification  /verification<br/>ADMIN, demo profile only"]
    end
    PR["Print views<br/>/applications/:id/form/print<br/>/applications/:id/receipt"]

    CU --> C360 --> DETAIL
    AP --> DETAIL
    NEW --> DETAIL
    RV --> DETAIL
    CR --> DETAIL
    DI --> DETAIL --> PR
    D --> AP
    D --> RV
    D --> CB

    style lend fill:#fdf6e3,stroke:#C9A227
    style ctl fill:#f4f4f4,stroke:#4A4A4A
    style D fill:#1E4C7C,color:#fff
    style DETAIL fill:#0E2A47,color:#fff
```

---

## 3. Dashboard

The landing screen once signed in.

| Panel | Shows |
|---|---|
| Pipeline | How many applications sit at each stage, each a link into a filtered list |
| Needs attention | Overdue reviews, unacknowledged alerts, disbursements not yet booked in core banking |
| Disbursement trend | Value disbursed over recent periods |
| Recent activity | The latest state changes, with who made each one |

Everything is live — there are no placeholder numbers anywhere on this screen.

---

## 4. Customers

**Customers** lists every customer with search over code, partial name and mobile prefix.

| Action | Who | Notes |
|---|---|---|
| **New customer** | Loan officer | A drawer: name, date of birth, mobile, optional email, address, city, state, PIN, optional PAN, optional Aadhaar. Validation is immediate, field by field |
| **Open** | Anyone | Customer 360: details with PII masked, plus every application and its status |
| **Edit** | Loan officer | In the same drawer. Leaving PAN or Aadhaar **blank keeps** the stored value |
| **Reveal full KYC** | Credit officer, auditor | Asks for confirmation, shows the full PAN and Aadhaar, and records a `KYC_REVEAL` audit row |

Masked by default: `98XXXXXX10`, `XXXXXX234F`, `XXXX XXXX 1234`, and the email.

Common refusals:

| Message | Meaning |
|---|---|
| A **duplicate card** naming an existing customer | The mobile, PAN or Aadhaar is already taken. The card links to that customer |
| *Mobile must be exactly 10 digits and start with 6-9* | Indian mobile numbering |
| *PIN code must be 6 digits* | — |
| An Aadhaar checksum failure | A made-up twelve-digit number usually fails the real Verhoeff check digit |
| A date-of-birth error | It must be before the business date |

> A reveal on a **seeded demo** customer reports that the Aadhaar is *not on file*: the seed
> stores only the last four digits. Customers created through the application are fully
> encrypted.

---

## 5. New application — the wizard

**Applications → New application**, loan officer only. Four steps, with your progress kept
if you go back.

| Step | What you do |
|---|---|
| 1 · Customer | Pick an existing customer, or create one without leaving the wizard |
| 2 · Product and branch | `PERSONAL` or `EDUCATION`, and the booking branch. The current rules for that product are shown |
| 3 · Terms | Amount, tenure in whole months, monthly income, existing monthly obligations, and an optional co-borrower (name **and** relation) |
| 4 · Review and create | A summary, then **Create draft** |

```mermaid
flowchart LR
    S1["1 · Customer<br/>pick one, or create<br/>without leaving the wizard"] --> S2["2 · Product and branch<br/>PERSONAL or EDUCATION<br/>current rules shown"]
    S2 --> S3["3 · Terms<br/>amount · tenure · income<br/>obligations · co-borrower"]
    S3 --> S4["4 · Review and create"]
    S3 -.->|"as you type"| CALC["POST /calculator/preview<br/>EMI · FOIR gauge · 6-rule checklist<br/>nothing is saved"]
    CALC -.->|"fix it before the customer is rejected"| S3
    S4 --> D["Create draft<br/>PL/BR001/2026/000123"]
    D --> DET([Application detail page])
    D -.->|"customer already has an active<br/>application for this product"| DUP["409 card naming it"]

    style CALC fill:#C9A227,color:#000
    style D fill:#1E4C7C,color:#fff
    style DUP fill:#8C2F2F,color:#fff
```

### 5.1 The live assessment

From step 3 onwards a panel recalculates as you type:

* **EMI** for the amount, tenure and the product's current rate;
* **FOIR**, on a gauge against the product cap;
* a **rule checklist** — all six rules with pass or fail, the expected value and your actual
  value.

Nothing is saved while you do this. It is the same engine the server will use at
submission, so what the panel says is what will happen.

Type an amount of ₹49,999 for a personal loan and the checklist immediately shows
`AMOUNT_RANGE` failing with *outside the PERSONAL range of ₹50,000.00 to ₹5,00,000.00* —
which is the point: you fix it before the customer is rejected.

### 5.2 Creating the draft

**Create draft** gives the application its number (`PL/BR001/2026/000123`) and opens the
detail page. A draft is **not** assessed yet and can still be edited.

If the customer already has an active application for that product (`DRAFT`,
`UNDER_REVIEW` or `APPROVED`), creation is refused with a card naming it. Finish or reject
that one first; a rejection frees the slot immediately.

---

## 6. Application detail

The stage **tracker** across the top shows where the application is. Then seven tabs:

| Tab | Contents |
|---|---|
| **Overview** | Customer, product, branch, terms, actors, decisions and reasons |
| **Assessment** | EMI, FOIR, eligibility, and the **rule snapshot** — the rules it was judged by, which never change afterwards |
| **Rules** | The checklist as evaluated at submission: pass or fail, expected and actual, per rule |
| **Schedule** | The amortisation schedule month by month, with total interest and total payable |
| **History** | Every state change: action, from and to status, who, when, and the remarks |
| **Documents** | The Application Form, with download and a print view |
| **Alerts / Core banking** | Alerts raised, and the core-banking record once booked |

The action buttons at the top are enabled from the server's own view of what **you** may do.
A button you cannot use is disabled with a reason — and a crafted request would be refused
anyway.

### 6.1 Submitting

**Submit** asks to confirm, then runs the real assessment in one transaction:

* **All rules pass** → `UNDER_REVIEW`, and it appears in the reviewers' queue.
* **Any rule fails** → `REJECTED` immediately, with a **rejection panel listing every
  failed rule**, and `rejection_stage = SUBMISSION`.

A rejection is final for that application, but the customer is free again: create a
corrected one.

---

## 7. The three queues

Each queue shows only what that role must act on, and opens the same detail page.

### 7.1 Review queue — reviewer

Days waiting is colour-coded: plain, amber **due today** at the threshold, red **overdue**
beyond it.

| Action | Notes |
|---|---|
| **Approve** | → Credit Approval. Amount and tenure are retained |
| **Reject** | A reason of **at least 10 characters** is required; it is recorded in the history |

You cannot review an application you created or submitted: *Maker-checker: you created or
submitted …, so a different user must review it.* Holding two roles does not change that —
the check is on the person.

### 7.2 Credit approval queue — credit officer

| Action | Notes |
|---|---|
| **Submit credit approval** | Records you as the credit approver and **generates the Application Form PDF**, which appears on the Documents tab |
| **Reject** | A reason of at least 10 characters; `rejection_stage = CREDIT_APPROVAL` |

Neither the maker nor the reviewer may credit-approve.

### 7.3 Disbursement queue — disbursement officer

Credit-approved applications awaiting payout.

**Disburse** opens a modal that:

* shows the amount **locked** to the approved amount — you cannot change it;
* asks you to **type the last four digits** of the application number;
* generates the reference server-side (`DSB-yyyyMMdd-BR001-XXXXXX`).

A wrong confirmation is refused with nothing disbursed. On success you get the receipt, with
a print view and a PDF. A double-click or a retry cannot pay twice: the request carries an
idempotency key and a replay returns the original receipt.

The disbursing officer must not have created, reviewed or credit-approved the loan.

---

## 8. Core banking

| Panel | Shows |
|---|---|
| Core banking records | The simulated core table: what has been booked |
| **Reconciliation** | LOS compared against that table — missing, duplicate and amount-mismatched records |

A clean result is the normal state. A few **missing** records for a few seconds after a
disbursement is expected: the background push books them on its next cycle. Persistently
missing means the push is failing — check Utilities.

---

## 9. Reports

Six reports, eight entries:

| Report | Answers |
|---|---|
| R1 Application register | *Show me every application, filtered and paginated* |
| R2a / R2b Pipeline | *Where is everything stuck?* — by product and status, or branch and product |
| R3a / R3b Disbursement | *How much did we lend, and when?* — by day, month or FY quarter, or by branch |
| R4 Overdue reviews | *What has been waiting too long?* |
| R5 Customers without disbursement | *Who did we lose?* |
| R6 Repeat applicants | *Who comes back to us?* |

Each report offers:

| Feature | Detail |
|---|---|
| Filters | Product, status, branch, date range, granularity — whichever apply. **The filters are in the URL**, so a filtered view is a shareable link and the back button works |
| Totals | A total row, in Indian format |
| Chart | Where a chart helps |
| **View SQL** | A drawer showing the **exact parameterised query** that produced the numbers, with the bound parameters |
| Export | **CSV** (UTF-8 BOM, Indian-formatted text — opens correctly in Excel), **Excel** (real numbers with an Indian number format, so you can compute on them), and **print** |

Every export is recorded in the audit log.

---

## 10. Utilities

| Panel | Shows |
|---|---|
| Schedules | Overdue Review's daily time and next run; CoreDataPush's interval and last heartbeat |
| Run history | Every run: trigger (`SCHEDULED` or `MANUAL`), outcome, counts, errors |
| Alerts | Overdue-review alerts, with **Acknowledge** (reviewer or administrator) |
| CSV exports | The pending-reviews files, downloadable |
| **Run now** | Administrator only — runs the identical code path, recorded as `MANUAL` |

Running Overdue Review twice in a row creates `0 new alerts` the second time: one alert per
application. A review is overdue after waiting **more than** the threshold in calendar days
— with the default of 2, that means 2 days is "due today" and 3 is overdue.

---

## 11. Administration

`ADMIN`, with the read-only tabs open to auditors.

| Tab | What you can do |
|---|---|
| **Users** | List, create, edit roles / branch / active, reset a password. A new or reset user must change their password at first sign-in. **Any change ends that user's live sessions at once** |
| **Product rules** | Edit the rules for a product. A **diff view** shows what is changing and a reason is mandatory. Saving creates a **new version** — applications already submitted keep the version they were judged by |
| **Business date** | Set or reset it. The top-bar badge turns amber while it is overridden. It drives business logic only; security timestamps stay on the real clock |
| **Utility schedule** | The daily overdue time and the core-push interval. Applied immediately |
| **Branches** | Reference data |
| **Fault injection** | Demo profile only: arm a controlled failure at submission, disbursement or core push, to demonstrate the rollback |

---

## 12. Audit log

`ADMIN` and `AUDITOR`. Every security-relevant event, filterable by type, user and date
range: sign-ins and failures, lockouts, password changes, configuration and business-date
changes, user changes, report exports, **KYC reveals**, file downloads, manual utility runs
and verification runs.

Timestamps here are the **real** clock, not the business date, so moving the business date
cannot back-date the security trail.

---

## 13. Verification Center

`ADMIN`, demo profile only. Runs the fourteen scenarios (S01–S14) against an **isolated
schema**, so live data is untouched. Each scenario reports pass or fail with its
requirement reference, and an HTML evidence file is written. Expect **14 / 14**.

---

## 14. Keyboard and printing

| Shortcut | Does |
|---|---|
| **Ctrl+K** / **⌘K** | Command palette |
| **Esc** | Close a modal or drawer |
| **Tab** / **Shift+Tab** | Move through every control — the whole application is keyboard-navigable |

Printing: the Application Form and the receipt have **print views** (not screenshots) with
their own stylesheets, and the reports print cleanly. Use the browser's print dialogue, or
download the PDF.

---

## 15. Things that commonly surprise people

| What you see | Why |
|---|---|
| **Credit Approval** as a stage name, but `APPROVED` in the data | `APPROVED` *is* the credit-approval stage. Credit approval is a separate audited action on it, which keeps the seven-status model intact |
| A FOIR shown as `50.0000333%` | Displayed at two decimals normally, widened when two would hide the outcome. `50.0000333%` fails a 50% cap, and the extra digits explain why |
| A button disabled with "a different user must …" | Maker–checker: four different people are required before money moves |
| An amount you cannot edit on the disburse screen | Disbursement is always the full approved amount |
| A rejection that lists three failed rules at once | All rules are evaluated; telling an applicant one problem at a time wastes a visit |
| An application that changed under you | Somebody else acted first. Reload; nothing was lost |
| *Security token missing or expired. Reload the page* | The CSRF token expired with the session |
| Your session ending right after an administrator edited you | A role change, a disable or a password reset revokes sessions immediately |

Related: [12_LOAN_WORKFLOW.md](12_LOAN_WORKFLOW.md) · [11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md) · [22_TROUBLESHOOTING.md](22_TROUBLESHOOTING.md)
