# 12 — Loan workflow

The seven statuses, every legal transition, who may cause each one, and what is written to
the database at each step. Rendered diagrams:
[`state-machine.svg`](state-machine.svg) and
[`core-push-sequence.svg`](core-push-sequence.svg).

---

## 1. The statuses

| Status | Display label | Meaning | Terminal |
|---|---|---|:-:|
| `DRAFT` | Draft | Captured, not yet assessed. The only editable state | no |
| `UNDER_REVIEW` | Under Review | Passed every rule at submission; waiting for a reviewer | no |
| `APPROVED` | **Credit Approval** | Reviewer approved. Credit approval is a separate action on this status | no |
| `REJECTED` | Rejected | Declined; `rejection_stage` records where and `remarks` why | **yes** |
| `DISBURSED` | Disbursed | Money paid out, reference issued, receipt available | no |
| `CORE_BANKING_PUSH` | Core Banking Push | Claimed by the background utility, booking in progress | no |
| `EXIT` | Exit | Booked in core banking and closed | **yes** |

`APPROVED` is displayed as *Credit Approval* because that is the stage it represents: the
reviewer has finished, and the application now sits in the credit officer's queue. The
credit-approval action records `credit_approved_by` / `credit_approved_at` and generates the
Application Form **without changing the status** — which keeps the seven-status model intact
while still making credit approval a distinct, audited step with its own queue.

## 2. The state machine

```mermaid
stateDiagram-v2
    [*] --> DRAFT: create (loan officer)
    DRAFT --> UNDER_REVIEW: submit — every rule passed
    DRAFT --> REJECTED: submit — one or more rules failed<br/>stage = SUBMISSION
    UNDER_REVIEW --> APPROVED: reviewer approves
    UNDER_REVIEW --> REJECTED: reviewer rejects (reason)<br/>stage = UNDER_REVIEW
    APPROVED --> APPROVED: credit approval<br/>Application Form generated
    APPROVED --> REJECTED: credit officer rejects (reason)<br/>stage = CREDIT_APPROVAL
    APPROVED --> DISBURSED: disburse — credit approved only
    DISBURSED --> CORE_BANKING_PUSH: SYSTEM claim
    CORE_BANKING_PUSH --> EXIT: SYSTEM booking verified
    REJECTED --> [*]
    EXIT --> [*]
```

Implemented as `EnumMap<ApplicationStatus, EnumSet<ApplicationStatus>>` in
`ApplicationStatus`. Any pair not in the table raises `InvalidStateTransitionException`,
and the message names the allowed targets. The two system-only targets
(`CORE_BANKING_PUSH`, `EXIT`) additionally require the actor
`SYSTEM:CORE_DATA_PUSH`, so no human can reach them however they are authorised.

### 2.1 What the table forbids

| Attempt | Result |
|---|---|
| `DRAFT` → `APPROVED` (skipping review) | 409 `INVALID_STATE_TRANSITION` |
| `UNDER_REVIEW` → `DISBURSED` | 409 |
| `APPROVED` → `UNDER_REVIEW` (going back) | 409 |
| `REJECTED` → anything | 409, "REJECTED is a terminal status" |
| `EXIT` → anything | 409, terminal |
| A human moving anything to `CORE_BANKING_PUSH` or `EXIT` | 409, "system-driven" |
| Editing anything other than a `DRAFT` | Guarded update affects 0 rows → refused |

`ApplicationStatusTest` exercises all 49 ordered pairs.

## 3. Who may cause each transition

| Transition | Role | Maker–checker |
|---|---|---|
| create → `DRAFT` | Loan officer | — (this user becomes the maker) |
| `DRAFT` → `UNDER_REVIEW` / `REJECTED` | Loan officer | — |
| `UNDER_REVIEW` → `APPROVED` / `REJECTED` | Reviewer | not the creator or submitter |
| `APPROVED` + credit approval / `REJECTED` | Credit officer | not the maker, not the reviewer |
| `APPROVED` → `DISBURSED` | Disbursement officer | not the maker, reviewer or credit approver |
| `DISBURSED` → `CORE_BANKING_PUSH` → `EXIT` | system only | — |

See [11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md).

## 4. Step by step

### 4.1 Create a draft

Role: loan officer. One transaction.

1. Check that the customer has no active application for this product
   (`DRAFT`, `UNDER_REVIEW` or `APPROVED`) — the `active_key` unique index is the backstop.
2. Take the next application number from the locked sequence for this product, branch and
   calendar year.
3. Insert the application as `DRAFT`.
4. Insert history `CREATE` with `old_status = NULL`, `new_status = DRAFT`.

No assessment is persisted yet. The wizard nevertheless shows a **live preview** of EMI,
FOIR and every rule outcome as the officer types, by calling
`POST /api/v1/calculator/preview` — the same `EligibilityEngine`, with nothing written — so
the figures can be corrected before submitting. The console shows the same preview before
it creates the draft.

API: `POST /api/v1/applications` → **201** with the detail view.

### 4.2 Edit a draft

Role: loan officer. One transaction: lock the row, check the `version`, apply a guarded
update that includes `AND status = 'DRAFT'`, insert history `EDIT`. Any other status makes
the update affect zero rows and the edit is refused.

### 4.3 Submit

Role: loan officer. One transaction, and the most important one in the system.

```mermaid
sequenceDiagram
    actor LO as Loan officer
    participant S as ApplicationService
    participant PC as ProductConfigService
    participant E as EligibilityEngine
    participant DB as MySQL

    LO->>S: submit(applicationId)
    S->>DB: BEGIN; SELECT ... FOR UPDATE
    S->>S: status must be DRAFT; re-validate every input
    PC-->>S: current rule version (5 s cache)
    S->>E: evaluate all six rules
    E->>E: EMI, then FOIR at scale 10
    E-->>S: every RuleCheck, pass or fail
    alt all rules passed
        S->>DB: guarded UPDATE -> UNDER_REVIEW, assessment + rule_snapshot
        S->>DB: INSERT history SUBMIT (DRAFT -> UNDER_REVIEW)
    else one or more failed
        S->>DB: guarded UPDATE -> REJECTED, rejection_stage = SUBMISSION
        S->>DB: INSERT history SUBMIT (DRAFT -> REJECTED), remarks list every failed rule
    end
    S->>DB: COMMIT
    S-->>LO: eligible flag, every check, every violation
```

Written in both branches: `annual_interest_rate`, `proposed_emi`, `foir_percentage`,
`eligible`, `eligibility_reasons`, `rule_snapshot`, `submitted_at`, `submitted_by`.

An ineligible submission is recorded as **one** `SUBMIT` history row going straight from
`DRAFT` to `REJECTED`. There is no transient `UNDER_REVIEW` state that nobody acted on,
and the remarks list every failed rule rather than only the first.

A rejected application releases the `active_key`, so the customer can immediately have a
corrected application created for the same product.

### 4.4 Review decision

Role: reviewer, who must not be the maker or submitter. One transaction: lock, check
maker–checker, guarded update, history.

* **Approve** → `APPROVED`, `reviewer_code`, `decided_at`,
  `approved_amount = requested_amount` (amount and tenure are retained, not re-negotiated),
  history `REVIEW_APPROVE`.
* **Reject** → `REJECTED`, `rejection_stage = UNDER_REVIEW`, `decision_reason`
  (**at least 10 characters**), history `REVIEW_REJECT` with the reason in the remarks.

### 4.5 Credit approval

Role: credit officer, who must be neither the maker nor the reviewer. One transaction:

1. Lock the application; it must be `APPROVED` and not already credit-approved
   (`CREDIT_ALREADY_APPROVED`, 409, otherwise).
2. Set `credit_approved_by` and `credit_approved_at`; write history `CREDIT_APPROVE`.
3. Render the Application Form PDF from the **stored snapshot** to a temporary file in the
   documents directory.
4. Insert the `application_document` row with size and SHA-256.
5. Commit. A post-commit hook moves the temporary file to its final name atomically; a
   post-rollback hook deletes it.

The status stays `APPROVED` — see §1. Credit **rejection** instead moves the application to
`REJECTED` with `rejection_stage = CREDIT_APPROVAL` and a reason, and writes
`CREDIT_REJECT`.

### 4.6 Disbursement

Role: disbursement officer, independent of all three previous actors. One transaction.

```mermaid
sequenceDiagram
    actor DO as Disbursement officer
    participant D as DisbursementService
    participant DB as MySQL

    DO->>D: disburse(applicationId, confirmLast4, idempotencyKey?)
    D->>DB: BEGIN; idempotency_record FOR UPDATE
    alt key already used, same request
        D-->>DO: the original receipt, nothing new is created
    else key used with a different request
        D-->>DO: 409 IDEMPOTENCY_KEY_REUSED
    else new request
        D->>DB: loan_application FOR UPDATE
        D->>D: status APPROVED, credit approved, form exists,<br/>no disbursement yet, independent officer,<br/>amount equals approved amount
        D->>DB: INSERT disbursement (unique application_id, reference, key)
        D->>DB: guarded UPDATE APPROVED -> DISBURSED
        D->>DB: INSERT history DISBURSE; INSERT idempotency_record
        D->>DB: COMMIT
        D-->>DO: receipt with reference DSB-yyyyMMdd-BR001-XXXXXX
    end
```

Guards, each with its own error code: `ALREADY_DISBURSED`, `CREDIT_APPROVAL_PENDING`,
`DUPLICATE_REFERENCE`, `IDEMPOTENCY_KEY_REUSED`, `MAKER_CHECKER_VIOLATION`,
`INVALID_STATE_TRANSITION`.

Both front ends additionally require the officer to **type the last four digits** of the
application number before paying — `confirmLast4` in the request body. A mismatch is
refused before the transaction is started, with nothing disbursed. The amount is displayed
but not editable: it is always the full approved amount, re-checked server-side.

The SPA generates a UUID per disbursement attempt and sends it as the `Idempotency-Key`
header, so a double-click, a flaky connection or a browser retry can never pay twice: the
replay returns **200** with the original receipt instead of **201**.

### 4.7 Core banking push (system only)

Two phases per cycle, each its own transaction, so a crash at any point is recoverable.

```mermaid
sequenceDiagram
    participant U as CoreDataPushUtility
    participant DB as MySQL

    loop every CORE_PUSH_INTERVAL_SECONDS (fixed delay)
        U->>DB: Tx1 BEGIN; SELECT DISBURSED ... FOR UPDATE SKIP LOCKED LIMIT 100
        U->>DB: DISBURSED -> CORE_BANKING_PUSH + history CORE_PUSH_CLAIM; COMMIT
        U->>DB: list CORE_BANKING_PUSH rows whose backoff has elapsed<br/>(includes rows left by an earlier crash)
        loop each application
            U->>DB: Tx2 BEGIN; lock the row SKIP LOCKED
            U->>DB: INSERT ng_core_banking ... ON DUPLICATE KEY UPDATE core_id = core_id
            U->>DB: read it back and verify it matches the disbursement
            U->>DB: CORE_BANKING_PUSH -> EXIT + history CORE_PUSH_COMPLETE; COMMIT
            Note over U,DB: on failure: ROLLBACK, attempts + 1, record the error,<br/>next attempt in min(15 s x 2^attempts, 300 s)
        end
    end
```

Properties this design buys:

| Property | How |
|---|---|
| No work is lost on a crash | The claim is committed before the push is attempted, and claimed rows are re-listed on the next cycle |
| No duplicate booking | `uk_core_application` plus an idempotent insert |
| No false `EXIT` | The core row is read back and compared before the status advances |
| Several instances can run | `FOR UPDATE SKIP LOCKED` hands each instance a disjoint batch |
| A failing record cannot block the queue | Per-record transaction plus exponential backoff |

Only cycles that processed at least one record, and every manual run, are written to
`utility_run`; idle cycles are not logged.

### 4.8 Reconciliation

`ReconciliationService` compares `disbursement` with `ng_core_banking` and reports:

| Finding | Meaning |
|---|---|
| Missing | Disbursed but not booked (normal for a few seconds; persistent means a failing push) |
| Duplicate | More than one core record for one application — impossible through the application, so it would indicate direct SQL |
| Amount mismatch | `disbursed_amount` differs from the disbursement |

A clean result reads *Reconciled: no missing records, no duplicates*.

## 5. The complete audit trail of one loan

A loan carried end to end leaves exactly seven history rows:

| # | Action | Status change | By |
|:-:|---|---|---|
| 1 | `CREATE` | — → `DRAFT` | `LO.ANITA` |
| 2 | `SUBMIT` | `DRAFT` → `UNDER_REVIEW` | `LO.ANITA` |
| 3 | `REVIEW_APPROVE` | `UNDER_REVIEW` → `APPROVED` | `RV.MEERA` |
| 4 | `CREDIT_APPROVE` | `APPROVED` → `APPROVED` | `CO.FARHAN` |
| 5 | `DISBURSE` | `APPROVED` → `DISBURSED` | `DO.KAVYA` |
| 6 | `CORE_PUSH_CLAIM` | `DISBURSED` → `CORE_BANKING_PUSH` | `SYSTEM:CORE_DATA_PUSH` |
| 7 | `CORE_PUSH_COMPLETE` | `CORE_BANKING_PUSH` → `EXIT` | `SYSTEM:CORE_DATA_PUSH` |

Four different people, then the system. Alongside it, `audit_log` holds the sign-ins,
the KYC reveals, the exports and any configuration changes that happened along the way.

## 6. Rejection paths

| Stage | `rejection_stage` | Cause | History action |
|---|---|---|---|
| Submission | `SUBMISSION` | One or more eligibility rules failed | `SUBMIT` (`DRAFT` → `REJECTED`) |
| Review | `UNDER_REVIEW` | Reviewer declined, reason ≥ 10 characters | `REVIEW_REJECT` |
| Credit approval | `CREDIT_APPROVAL` | Credit officer declined, reason ≥ 10 characters | `CREDIT_REJECT` |

`chk_app_rejected_reason` makes `rejection_stage` mandatory whenever the status is
`REJECTED`, so a rejection without a recorded stage cannot exist in the database.

## 7. Each step as an endpoint and a screen

| Step | Endpoint | Screen | Role (URL rule) |
|---|---|---|---|
| Live assessment, nothing saved | `POST /api/v1/calculator/preview` | Wizard step 3 | any |
| Create a draft | `POST /api/v1/applications` | Wizard step 4 | `LOAN_OFFICER` |
| Edit a draft | `PUT /api/v1/applications/{id}` | Edit drawer | `LOAN_OFFICER` |
| Submit | `POST /api/v1/applications/{id}/submit` | Submit modal | `LOAN_OFFICER` |
| Review decision | `POST /api/v1/applications/{id}/review` | Review queue | `REVIEWER` |
| Credit decision | `POST /api/v1/applications/{id}/credit-approval` | Credit queue | `CREDIT_OFFICER` |
| Disburse | `POST /api/v1/applications/{id}/disburse` (+ `Idempotency-Key`) | Disburse modal | `DISBURSEMENT_OFFICER` |
| Core push | `POST /api/v1/utilities/core-push/run`, or the schedule | Utilities | `ADMIN` (or the scheduler) |
| Timeline | `GET /api/v1/applications/{id}/history` | History tab | any |
| Application Form | `GET /api/v1/applications/{id}/form.pdf` | Documents tab, print view | any |
| Receipt | `GET /api/v1/applications/{id}/receipt`, `/receipt.pdf` | Receipt page | any |
| Reconciliation | `GET /api/v1/core-banking/reconciliation` | Core banking | any |

The detail response carries `allowedActions`, which the UI uses to enable or disable the
action buttons for the signed-in user. It is a convenience: the server re-checks the role
**and** maker–checker on every one of these calls, so a crafted request gets the same
refusal a disabled button would have prevented.

Related: [13_BUSINESS_LOGIC.md](13_BUSINESS_LOGIC.md) · [18_FRONTEND_USER_GUIDE.md](18_FRONTEND_USER_GUIDE.md) · [15_ERROR_HANDLING.md](15_ERROR_HANDLING.md)
