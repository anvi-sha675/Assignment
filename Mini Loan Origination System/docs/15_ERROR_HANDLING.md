# 15 — Error handling

How failures are represented, returned to the browser, rendered to the user and recorded.

---

## 1. Principles

1. **One shape for every error.** RFC 7807 `application/problem+json`, whether the failure
   came from the domain, from Bean Validation, from Spring, or from nowhere expected.
   `spring.mvc.problemdetails.enabled` is deliberately `false` so framework errors flow
   through the same handler.
2. **Every failure has a stable code.** The code is part of the contract: tests assert on
   it, the SPA switches on it, and the console prints it.
3. **Nothing half-done survives.** Every mutating action runs in one transaction; a failure
   rolls back the whole thing, including the history row and any generated file.
4. **The message explains and tells you what to do.** *Requested amount ₹49,999.00 is
   outside the PERSONAL range of ₹50,000.00 to ₹5,00,000.00*, not *validation error*.
5. **Internal detail never leaks.** SQL, stack traces and constraint names are logged, never
   returned. The client gets a sentence and a trace id.
6. **Field errors land on fields.** `errors[]` maps straight onto form inputs, so the user
   sees the problem where they can fix it.

---

### 1.1 From failure to screen

```mermaid
flowchart LR
    subgraph core["loan-core"]
        V["ValidationException"]
        B["BusinessRuleException"]
        A1["AuthenticationException"]
        A2["AuthorizationException"]
        N["NotFoundException"]
        D["DuplicateResourceException"]
        CC["ConcurrencyException"]
        ST["InvalidStateTransitionException"]
        DA["DataAccessException"]
    end
    GEH["GlobalExceptionHandler<br/>@RestControllerAdvice"]
    subgraph http["RFC 7807 problem+json"]
        H400["400 VALIDATION_FAILED"]
        H401["401 BAD_CREDENTIALS"]
        H403["403 FORBIDDEN_ROLE /<br/>MAKER_CHECKER_VIOLATION"]
        H404["404 NOT_FOUND"]
        H409["409 DUPLICATE_* ·<br/>CONCURRENT_MODIFICATION ·<br/>INVALID_STATE_TRANSITION"]
        H422["422 business rule"]
        H500["500 — logged in full,<br/>no SQL returned"]
    end
    subgraph ui["The SPA"]
        F["Inline field errors<br/>via fieldMap()"]
        T["Toast with the server's message"]
        CARD["A card linking to the<br/>existing record (from details)"]
        RELOAD["Refetch and ask the user to retry"]
        SIGN["los:unauthorized →<br/>clear user + query cache"]
        ERR["ErrorState with the traceId"]
    end

    V --> GEH --> H400 --> F
    B --> GEH --> H422 --> T
    A1 --> GEH --> H401 --> SIGN
    A2 --> GEH --> H403 --> T
    N --> GEH --> H404 --> T
    D --> GEH --> H409 --> CARD
    CC --> GEH --> H409 --> RELOAD
    ST --> GEH --> H409 --> T
    DA --> GEH --> H500 --> ERR

    style GEH fill:#1E4C7C,color:#fff
    style H500 fill:#8C2F2F,color:#fff
```

One handler, one shape, every time — including for framework errors, because
`spring.mvc.problemdetails.enabled` is deliberately `false`.

## 2. The problem shape

```json
{
  "type": "https://sanchay-los/errors/maker-checker-violation",
  "title": "Forbidden",
  "status": 403,
  "detail": "Maker-checker: you created or submitted PL/BR001/2026/000012, so a different user must review it.",
  "instance": "/api/v1/applications/12/review",
  "code": "MAKER_CHECKER_VIOLATION",
  "traceId": "9f2c1ab4"
}
```

| Member | Meaning |
|---|---|
| `type` | A stable URI derived from the code, for machine dispatch |
| `title` | The HTTP reason phrase |
| `status` | The HTTP status |
| `detail` | The human message — safe to show to the user |
| `instance` | The request URI |
| `code` | The stable application code |
| `errors[]` | Field-level problems: `{ field, message }` |
| `details` | Structured extras, e.g. the existing customer on a duplicate conflict |
| `traceId` | Correlates the response with the log line |

With field errors:

```json
{
  "status": 400, "code": "VALIDATION_FAILED",
  "detail": "Please correct the highlighted fields",
  "errors": [
    { "field": "mobile",  "message": "Mobile must be exactly 10 digits and start with 6-9" },
    { "field": "pinCode", "message": "PIN code must be 6 digits" }
  ],
  "traceId": "3b71e0d2"
}
```

With structured details:

```json
{
  "status": 409, "code": "DUPLICATE_MOBILE",
  "detail": "Mobile 9876500010 already belongs to C-000001 (Aarav Sharma).",
  "details": { "customerCode": "C-000001", "customerName": "Aarav Sharma", "customerId": 1 },
  "traceId": "a1c48f90"
}
```

The SPA uses `details` to render a **card** offering to open that customer instead of just
showing a red message — the error becomes a route forward rather than a dead end.

---

## 3. The exception hierarchy

```
RuntimeException
└── LosException                        code(), message, fieldErrors(), details()
    ├── ValidationException             field-level input problems
    ├── BusinessRuleException           a domain rule refused the action
    ├── AuthenticationException         sign-in failed
    ├── AuthorizationException          role or maker-checker refusal
    ├── NotFoundException               no such entity
    ├── DuplicateResourceException      a unique key would be violated
    ├── ConcurrencyException            someone else changed the row first
    ├── InvalidStateTransitionException the state machine forbids it
    ├── DataAccessException             an unexpected SQL failure
    └── FaultInjectedException          the demo-only controlled failure
```

All of them live in `loan-core`, so the console and the API report the *same* failure with
the same code — which is what makes a scenario proved in one provably true in the other.

---

## 4. Exception to HTTP status

`GlobalExceptionHandler` is a `@RestControllerAdvice` with one handler per family:

| Exception / condition | Status | Code |
|---|:-:|---|
| `ValidationException` | 400 | its own code, usually `VALIDATION_FAILED` |
| `MethodArgumentNotValidException` (Bean Validation) | 400 | `VALIDATION_FAILED` + `errors[]` |
| `HttpMessageNotReadableException` with a field path | 400 | `VALIDATION_FAILED`, naming the field and the expected form |
| `HttpMessageNotReadableException` otherwise | 400 | `MALFORMED_REQUEST` |
| `MethodArgumentTypeMismatch`, missing parameter or header | 400 | `BAD_PARAMETER` |
| `AuthenticationException` | 401 | `BAD_CREDENTIALS` |
| no session | 401 | `UNAUTHENTICATED` |
| `AuthorizationException` | 403 | `FORBIDDEN_ROLE`, `MAKER_CHECKER_VIOLATION` |
| Spring `AccessDeniedException` | 403 | `FORBIDDEN_ROLE` |
| CSRF failure | 403 | `CSRF_REJECTED` |
| `NotFoundException`, `NoResourceFoundException` | 404 | `NOT_FOUND` |
| `HttpRequestMethodNotSupportedException` | 405 | `METHOD_NOT_ALLOWED` |
| `InvalidStateTransitionException` | 409 | `INVALID_STATE_TRANSITION` |
| `DuplicateResourceException` | 409 | `DUPLICATE_*` |
| `ConcurrencyException` | 409 | `CONCURRENT_MODIFICATION` |
| `BusinessRuleException` | 422 | its own code — **except** `CREDIT_ALREADY_APPROVED`, which is 409 |
| `FaultInjectedException` | 500 | `FAULT_INJECTED` (logged as a warning: it is intentional) |
| `DataAccessException` | 500 | `DATA_ACCESS_ERROR` — logged in full, reported as *A database error occurred. Nothing was saved.* |
| anything else | 500 | `INTERNAL_ERROR` — logged with a stack trace, reported as *Something went wrong.* |

The 409-versus-422 split is intentional: 422 means "the request was understood but a domain
rule refuses it", 409 means "the current state of the resource conflicts with it".
`CREDIT_ALREADY_APPROVED` is a state conflict, so it is a 409.

### 4.1 Readable type errors

A JSON type mismatch is translated into something a user can act on rather than a Jackson
message. `HttpMessageNotReadableException` is inspected for the field path and the target
type:

| Target type | Message |
|---|---|
| `Integer`, `Long` | *Field 'tenureMonths' must be a whole number* |
| `BigDecimal` | *must be an amount like 100000.00* |
| `LocalDate` | *must be a date in yyyy-MM-dd format* |
| an enum | *must be one of [PERSONAL, EDUCATION]* |

So `{"tenureMonths": 12.5}` returns **400** naming `tenureMonths` — never a silently
truncated 12. Asserted by `WebSecurityTest#fractionalTenureIs400NotTruncated`.

---

## 5. Error code catalogue

### 5.1 Validation — 400

| Code | Cause |
|---|---|
| `VALIDATION_FAILED` | One or more fields are invalid; `errors[]` names each |
| `MALFORMED_REQUEST` | The body could not be read at all |
| `BAD_PARAMETER` | A query parameter or header is missing or of the wrong type |

### 5.2 Eligibility — not errors

Rule failures are the normal outcome of an assessment, not exceptions. `POST /submit`
returns **200** with `eligible: false`, every `RuleCheck`, and `violations[]`; the
application is already `REJECTED` with `rejection_stage: SUBMISSION`.

Codes: `AMOUNT_RANGE`, `TENURE_RANGE`, `MIN_INCOME`, `AGE_RANGE`, `FOIR_LIMIT`,
`CO_BORROWER`. All failures are reported together, never one at a time.

### 5.3 Business rules — 422 (or 409)

| Code | Status | Cause |
|---|:-:|---|
| `ACTIVE_APPLICATION_EXISTS` | 422 | The customer already has an active application for this product |
| `CREDIT_APPROVAL_PENDING` | 422 | Disbursement before credit approval |
| `CREDIT_ALREADY_APPROVED` | **409** | Credit approval submitted twice |
| `ALREADY_DISBURSED` | 422 | A second disbursement attempt |
| `IDEMPOTENCY_KEY_REUSED` | 422 | The same key with a different request body |
| `FAULT_INJECTION_DISABLED` | 422 | Fault injection requested outside the demo profile |
| `FAULT_INJECTED` | 500 | The armed demo failure fired |

### 5.4 Duplicates — 409

| Code | Unique key | `details` carries |
|---|---|---|
| `DUPLICATE_MOBILE` | `uk_customer_mobile` | The existing customer's code, name and id |
| `DUPLICATE_PAN` | `uk_customer_pan` | The existing customer |
| `DUPLICATE_AADHAAR` | `uk_customer_aadhaar` | The existing customer |
| `DUPLICATE_REFERENCE` | `uk_disbursement_reference` | The reference |
| `DUPLICATE_USER` | `uk_app_user_code` | The user code |
| `DUPLICATE` | any other unique key | The constraint's business meaning |

MySQL error 1062 is translated by **constraint name** in the DAO layer, so an integrity
violation always surfaces as a domain error with a human message.

### 5.5 Authentication and authorisation

| Code | Status | Cause |
|---|:-:|---|
| `UNAUTHENTICATED` | 401 | No session, or it was just revoked |
| `BAD_CREDENTIALS` | 401 | Wrong password, unknown user, locked or disabled — indistinguishable by design |
| `FORBIDDEN_ROLE` | 403 | The role is missing |
| `MAKER_CHECKER_VIOLATION` | 403 | The right role, the wrong person |
| `CSRF_REJECTED` | 403 | Missing or stale CSRF token |

### 5.6 State, concurrency, infrastructure

| Code | Status | Cause |
|---|:-:|---|
| `INVALID_STATE_TRANSITION` | 409 | Not in the transition table, or a human attempting a system-only transition. The message lists the allowed targets |
| `CONCURRENT_MODIFICATION` | 409 | A guarded update affected zero rows. Reload and retry |
| `NOT_FOUND` | 404 | No such entity |
| `METHOD_NOT_ALLOWED` | 405 | — |
| `DATA_ACCESS_ERROR` | 500 | An unexpected SQL failure, logged in full |
| `INTERNAL_ERROR` | 500 | Anything unforeseen, logged with a stack trace |

---

## 6. How the SPA handles an error

`lib/api.ts` turns any non-2xx response into an `ApiError` carrying `status`, `code`,
`errors[]`, `details`, `traceId` and the server's `detail` as its message.

| Situation | What the user sees |
|---|---|
| Field errors on a form | Each message inline on its field, via `fieldMap()` fed into React Hook Form |
| A business rule refusal (422) | A toast, or an inline panel on the detail page, with the server's message |
| A duplicate with `details` | A **card** naming the existing record, with a link to open it |
| 403 `MAKER_CHECKER_VIOLATION` | A toast explaining that a different user must act; the button is already disabled from `allowedActions`, so this is the belt-and-braces path |
| 403 `CSRF_REJECTED` | *Security token missing or expired. Reload the page and try again.* |
| 409 `CONCURRENT_MODIFICATION` | A toast saying the record changed, and the query is refetched |
| 401 on any call other than sign-in or `/auth/me` | A `los:unauthorized` window event clears the user and the whole query cache, so the app falls back to sign-in from anywhere |
| 500 | An error state with the message **and the trace id**, with a retry |
| A query failure | An `ErrorState` in place of the panel, never a blank area |

Toasts are announced through `aria-live`, so a screen-reader user hears the outcome.

The trace id is shown on 500s deliberately: a user can quote eight characters to support,
and support can find the exact request in the log without the user pasting anything internal.

---

## 7. How the console presents the same error

```java
catch (LosException e) { io.error("[" + e.code() + "] " + e.getMessage()); }
```

```
[FORBIDDEN_ROLE] This action requires the role Reviewer
[ACTIVE_APPLICATION_EXISTS] Test Customer Two already has an active PERSONAL application PL/BR001/2026/000011.
```

Same code, same message, different presentation. See
[`../../backend/docs/13_ERROR_HANDLING_AND_LOGGING.md`](../../backend/docs/13_ERROR_HANDLING_AND_LOGGING.md).

---

## 8. Transaction and rollback behaviour

| Guarantee | Mechanism |
|---|---|
| All-or-nothing | `TransactionManager`: `setAutoCommit(false)` → body → `commit()`, `rollback()` on any throw |
| The history row shares the fate of the change | Inserted in the same transaction |
| A generated file never outlives a rollback | Post-commit hook moves it into place; post-rollback hook deletes the temporary file |
| A stale write is refused, not silently applied | Guarded `UPDATE … AND status = ? AND version = ?` → zero rows → 409 |
| Nothing is retried blindly | A failed core push increments `core_push_attempts` and schedules the next attempt with backoff |

The demo-only `FaultInjector` proves it: armed at `SUBMISSION`, `DISBURSEMENT` or
`CORE_PUSH`, the next such action throws right after its first insert. The expected result,
asserted by `ScenarioIntegrationTest` and verification scenario S09 — no status change, no
disbursement row, no history row, no stray file, and a successful retry.

---

## 9. Logging

| Aspect | Setting |
|---|---|
| Framework | SLF4J over Logback, configured in `application.yml` |
| Pattern | `%5p [%X{traceId:-}]` — the trace id is in every line |
| Root level | `INFO`; `com.zaxxer.hikari` at `WARN`, `org.flywaydb` at `INFO` |
| Production | `logging.structured.format.console: ecs` — ECS structured JSON |
| Stack traces | Never in a response (`include-stacktrace: never`, `include-message: never`); always in the log for 500s |

### 9.1 What is logged, and what is not

| Logged | Not logged |
|---|---|
| Startup: profile, migrations, rule seeding, scheduler start | Any password |
| Utility cycles that did work, with counts | Full Aadhaar or PAN |
| Core-push failures with the error and the backoff | Request or response bodies |
| 500s with a full stack trace and the trace id | Connection strings with credentials |
| Injected demo faults, as warnings | Session cookies or CSRF tokens |

Business and security events are **not** logged as the primary record — they go to
`application_history` and `audit_log`, which are queryable, correlated to the business date
and visible in the UI. The log file is for diagnosing the process; the two database trails
are for auditing the business.

### 9.2 The two trails

| | `application_history` | `audit_log` |
|---|---|---|
| Records | One row per application state change | One row per security-relevant event |
| Clock | Business clock | **Real** clock, with the business date alongside |
| Actor | The real user, or `SYSTEM:CORE_DATA_PUSH` | The real user, or none for an unknown sign-in |
| Written | In the same transaction as the change | In the same transaction where one exists |
| Visible to | Everyone, on the History tab | `ADMIN` and `AUDITOR`, on the Audit log screen |
| Mutability | Append-only | Append-only |

---

## 10. Observability of failures

| Signal | Where |
|---|---|
| Trace id | `X-Trace-Id` response header, the `traceId` field, and every log line |
| Health | `/actuator/health` — database and utility liveness |
| Metrics | `los.corepush.pending`, `los.corepush.missing`, `los.utility.runs` |
| Stuck pushes | `core_push_attempts` and `core_push_last_error` on the application, shown on the detail page and the Utilities screen |
| Reconciliation | `GET /api/v1/core-banking/reconciliation` — missing, duplicate and mismatched records |

Diagnostic queries for each of these are in
[22_TROUBLESHOOTING.md](22_TROUBLESHOOTING.md) §9.

Related: [09_API_DOCUMENTATION.md](09_API_DOCUMENTATION.md) · [13_BUSINESS_LOGIC.md](13_BUSINESS_LOGIC.md) · [22_TROUBLESHOOTING.md](22_TROUBLESHOOTING.md)
