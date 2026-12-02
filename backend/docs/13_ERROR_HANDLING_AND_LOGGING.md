# 13 — Error handling and logging

How failures are represented, surfaced and recorded in the backend + console build.

---

## 1. Principles

1. **Every failure has a stable code.** The code is part of the contract — tests assert on
   it, the console prints it, and the web build maps it to an HTTP status.
2. **Nothing half-done survives.** Every mutating action runs inside one transaction. A
   failure rolls back the whole thing, including the history row.
3. **The message explains and tells you what to do.** *Requested amount ₹49,999.00 is
   outside the PERSONAL range of ₹50,000.00 to ₹5,00,000.00*, not *validation error*.
4. **Internal detail never leaks.** SQL text, stack traces and constraint names are logged,
   not shown. The user gets a sentence and, in the web build, a trace id.
5. **The menu never dies.** A domain error returns the operator to the menu with their data
   unchanged.

---

### 1.1 What happens when something fails

```mermaid
flowchart TD
    A["An action is attempted"] --> V{"Prompt validation<br/>(ConsoleIO)"}
    V -->|invalid| VA["Explain and re-ask<br/>nothing is saved"] --> A
    V -->|"'cancel'"| CAN(["Abandon, nothing saved"])
    V -->|valid| SVC["Service method"]
    SVC --> AUTH{"Access: role,<br/>then maker–checker"}
    AUTH -->|refused| E1["AuthorizationException<br/>FORBIDDEN_ROLE / MAKER_CHECKER_VIOLATION"]
    AUTH -->|allowed| TX["TransactionManager: BEGIN"]
    TX --> RULES{"Domain rules,<br/>state machine, constraints"}
    RULES -->|"rule refuses"| E2["BusinessRuleException<br/>InvalidStateTransitionException"]
    RULES -->|"unique key hit"| E3["DuplicateResourceException<br/>mapped by constraint name"]
    RULES -->|"0 rows affected"| E4["ConcurrencyException"]
    RULES -->|"SQL failure"| E5["DataAccessException"]
    RULES -->|ok| OK["COMMIT<br/>+ history row"] --> DONE(["Result shown"])

    E1 --> RB
    E2 --> RB
    E3 --> RB
    E4 --> RB
    E5 --> RB
    RB["ROLLBACK — nothing persisted,<br/>no history row, temp files deleted"] --> PR["MenuController.attempt catches LosException"]
    PR --> MSG(["Prints [CODE] message<br/>and returns to the menu"])

    style RB fill:#8C2F2F,color:#fff
    style OK fill:#1E4C7C,color:#fff
    style MSG fill:#C9A227,color:#000
```

The single most important edge is `RB`: **every** failure path rolls the whole transaction
back before anything is reported, so a reported error always means "nothing changed".

---

## 2. The exception hierarchy

```
RuntimeException
└── LosException                      code(), message, optional fieldErrors(), optional details()
    ├── ValidationException           field-level input problems
    ├── BusinessRuleException         a domain rule refused the action
    ├── AuthenticationException       sign-in failed
    ├── AuthorizationException        role or maker-checker refusal
    ├── NotFoundException             no such entity
    ├── DuplicateResourceException    a unique key would be violated
    ├── ConcurrencyException          someone else changed the row first
    ├── InvalidStateTransitionException   the state machine forbids it
    ├── DataAccessException           an unexpected SQL failure
    └── FaultInjectedException        the demo-only controlled failure
```

Every one of them carries `code()`. `ValidationException` adds `fieldErrors()` (field →
message) so a form can be annotated, and several carry `details()` — for example the
duplicate-mobile error carries the existing customer's code and name.

---

## 3. Error code catalogue

### 3.1 Validation

| Code | Cause |
|---|---|
| `VALIDATION_FAILED` | One or more fields are invalid. `fieldErrors()` names each one |
| `NULL` | A mandatory value was absent |

### 3.2 Eligibility (recorded, not thrown)

Rule failures are **not** exceptions — they are the normal outcome of an assessment. Each
produces a `RuleCheck` with its code, and the application is rejected with
`rejection_stage = SUBMISSION`:

`AMOUNT_RANGE` · `TENURE_RANGE` · `MIN_INCOME` · `AGE_RANGE` · `FOIR_LIMIT` · `CO_BORROWER`

All failures are reported together, never one at a time.

### 3.3 Business rules

| Code | Cause | Web status |
|---|---|:-:|
| `ACTIVE_APPLICATION_EXISTS` | The customer already has an active application for this product | 422 |
| `CREDIT_APPROVAL_PENDING` | Disbursement attempted before credit approval | 422 |
| `CREDIT_ALREADY_APPROVED` | Credit approval submitted twice | **409** |
| `ALREADY_DISBURSED` | A second disbursement attempt | 422 |
| `IDEMPOTENCY_KEY_REUSED` | The same idempotency key with a different request body | 422 |
| `FAULT_INJECTION_DISABLED` | Fault injection requested outside the demo profile | 422 |
| `FAULT_INJECTED` | The armed demo failure fired | 500 |

### 3.4 Duplicates

| Code | Unique key | Message includes |
|---|---|---|
| `DUPLICATE_MOBILE` | `uk_customer_mobile` | The existing customer's code and name |
| `DUPLICATE_PAN` | `uk_customer_pan` | The existing customer |
| `DUPLICATE_AADHAAR` | `uk_customer_aadhaar` | The existing customer |
| `DUPLICATE_REFERENCE` | `uk_disbursement_reference` | The reference |
| `DUPLICATE_USER` | `uk_app_user_code` | The user code |
| `DUPLICATE` | any other unique key | The constraint's business meaning |

The DAO layer translates MySQL error 1062 by **constraint name**, so an integrity violation
always surfaces as a domain error with a human message rather than a raw SQL exception.

### 3.5 Authentication and authorisation

| Code | Cause |
|---|---|
| `BAD_CREDENTIALS` | Wrong password, unknown user, locked or disabled — deliberately indistinguishable |
| `ACCOUNT_LOCKED` | Audit-log only; the user still sees `BAD_CREDENTIALS` |
| `FORBIDDEN_ROLE` | The required role is missing. The message names it |
| `MAKER_CHECKER_VIOLATION` | The right role, the wrong person for this application |

### 3.6 State and concurrency

| Code | Cause |
|---|---|
| `INVALID_STATE_TRANSITION` | The pair is not in the transition table, or a human attempted a system-only transition. The message lists the allowed targets |
| `CONCURRENT_MODIFICATION` | A guarded update affected zero rows — someone else changed the row first. Reload and retry |

### 3.7 Lookup and infrastructure

| Code | Cause |
|---|---|
| `NOT_FOUND` | No entity with that id, code or number |
| `DATA_ACCESS_ERROR` | An unexpected SQL failure. Logged in full, reported as *A database error occurred. Nothing was saved.* |

---

## 4. How the console presents an error

`MenuController` wraps every action:

```java
private void attempt(Runnable action) {
    try {
        action.run();
    } catch (LosException e) {
        io.error("[" + e.code() + "] " + e.getMessage());
    } catch (RuntimeException e) {
        io.error("Unexpected error: " + e.getMessage());
    }
}
```

So the operator sees, in red:

```
[FORBIDDEN_ROLE] This action requires the role Reviewer
[MAKER_CHECKER_VIOLATION] Maker-checker: you created or submitted PL/BR001/2026/000012, so a different user must review it.
[ACTIVE_APPLICATION_EXISTS] Test Customer Two already has an active PERSONAL application PL/BR001/2026/000011.
[DUPLICATE_MOBILE] Mobile 9876500010 already belongs to C-000001 (Aarav Sharma).
```

and returns to the menu. Nothing is written and nothing entered so far is lost from the
database's point of view, because the transaction never committed.

Field-level problems are handled earlier, by `ConsoleIO`: a blank mandatory field is asked
again immediately, and a malformed value is explained and re-asked. Where a whole form is
submitted at once, every malformed field is listed together rather than one per attempt.
`cancel` leaves the action safely at any prompt.

---

## 5. Validation layering

| Layer | Responsibility | Example |
|---|---|---|
| `ConsoleIO` | Immediate, per-field, re-ask | *Must be 10 digits starting 6-9* |
| Service | Authoritative re-validation; it is also called by the scheduler and by the REST layer | `CustomerService.MOBILE` pattern, Verhoeff check |
| Database | The final guard | `chk_customer_mobile`, `uk_customer_mobile` |

Three layers for the same rule is intentional: the first is for usability, the second is the
contract, the third makes an invalid row impossible even under a race or a direct `INSERT`.

---

## 6. Transaction and rollback behaviour

```java
tx.inTransaction(conn -> {
    // ... DAO calls
});
// commit on normal return, rollback on any exception
```

| Guarantee | Mechanism |
|---|---|
| All-or-nothing | `setAutoCommit(false)` → body → `commit()`, `rollback()` on any throw |
| The history row shares the fate of the change | It is inserted in the same transaction |
| A generated file never outlives a rollback | Post-commit hook moves it into place; post-rollback hook deletes the temporary file |
| A stale write is refused rather than silently applied | Guarded `UPDATE … AND status = ? AND version = ?`; zero rows → `ConcurrencyException` |
| Nothing is retried blindly | A failed core push increments `core_push_attempts` and schedules the next attempt with backoff |

The demo-only `FaultInjector` exists to prove this: armed at a chosen point, the next
submission, disbursement or core push throws right after its first insert, and the expected
result is no status change, no disbursement row, no history row, no stray file, and a
successful retry.

---

## 7. Logging

| Aspect | Setting |
|---|---|
| Framework | SLF4J over Logback (`loan-console/src/main/resources/logback.xml`) |
| File | `${LOS_LOG_DIR:-./data/logs}/console.log` |
| Pattern | `%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%thread] %logger{36} - %msg%n` |
| Terminal | A second appender with a threshold of `ERROR`, pattern `%msg%n` — so the menu stays clean and only real failures interrupt it |
| Root level | `INFO` |
| Quieted | `com.zaxxer.hikari` and `org.flywaydb` at `WARN` |

### 7.1 What is logged, and what is not

| Logged | Not logged |
|---|---|
| Startup: profile, migrations applied, rule seeding, scheduler start | Any password, in any form |
| Utility cycles that did work, with counts | Full Aadhaar or PAN |
| Core-push failures with the error and the backoff | Prompt contents or request bodies |
| Unexpected exceptions with a full stack trace | Connection strings with credentials |
| Scheduler shutdown | |

Business and security events are **not** written to the log file as the primary record —
they go to `application_history` and `audit_log`, which are queryable, correlated to the
business date and visible from the Administration menu. The log file is for diagnosing the
process, not for auditing the business.

---

## 8. The two trails, compared

| | `application_history` | `audit_log` |
|---|---|---|
| Records | One row per application state change | One row per security-relevant event |
| Clock | Business clock | **Real** clock, with the business date stored alongside |
| Actor | The real acting user, or `SYSTEM:CORE_DATA_PUSH` | The real acting user, or none for an unknown sign-in |
| Written | Inside the same transaction as the change | Inside the same transaction where one exists |
| Visible to | Everyone, on the application detail screen | Administrators and auditors, menu **A → 5** |
| Mutability | Append-only | Append-only |

---

## 9. Mapping to the web build

The same exceptions are mapped by `GlobalExceptionHandler` to RFC 7807
`application/problem+json` with `type`, `title`, `status`, `detail`, `code`, `errors[]`,
`details` and `traceId`:

| Exception | HTTP |
|---|:-:|
| `ValidationException`, bean validation, unreadable JSON | 400 |
| `AuthenticationException` | 401 |
| `AuthorizationException`, CSRF failure, access denied | 403 |
| `NotFoundException` | 404 |
| `InvalidStateTransitionException`, `DuplicateResourceException`, `ConcurrencyException` | 409 |
| `BusinessRuleException` | 422 (409 for `CREDIT_ALREADY_APPROVED`) |
| `DataAccessException`, anything unexpected | 500, with a trace id and no SQL |

Because the codes are identical, a failure reproduced in the console and in the web UI is
provably the same failure. Details are in the
[web build's error-handling document](../../Mini%20Loan%20Origination%20System/docs/15_ERROR_HANDLING.md).

Related: [08_BUSINESS_LOGIC.md](08_BUSINESS_LOGIC.md) · [12_SECURITY_DESIGN.md](12_SECURITY_DESIGN.md) · [19_TROUBLESHOOTING.md](19_TROUBLESHOOTING.md)
