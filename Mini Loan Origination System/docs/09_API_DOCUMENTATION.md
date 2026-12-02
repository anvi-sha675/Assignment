# 09 — API documentation

The REST API of `loan-web`. The machine-readable contract is
[10_OPENAPI_SPECIFICATION.yaml](10_OPENAPI_SPECIFICATION.yaml) (and
[openapi.json](openapi.json)); outside the production profile the same document is served
live at `/v3/api-docs` with Swagger UI at `/swagger-ui.html`.

| | |
|---|---|
| Base path | `/api/v1` |
| Media type | `application/json`; errors as `application/problem+json`; PDFs as `application/pdf`; exports as CSV / XLSX |
| Authentication | Session cookie `LOS_SESSION` (`HttpOnly`, `SameSite=Strict`, `Secure` in production) |
| CSRF | Every state-changing request must send `X-XSRF-TOKEN` matching the `XSRF-TOKEN` cookie |
| Money | JSON **strings** (`"100000.00"`), never numbers |
| Dates | ISO-8601, Asia/Kolkata |
| Operations | 63, across 8 controllers |

---

## 1. Conventions

### 1.1 Authentication and CSRF

```
GET  /api/v1/auth/csrf        -> sets the XSRF-TOKEN cookie
POST /api/v1/auth/login       -> sets LOS_SESSION, rotates the session id
     X-XSRF-TOKEN: <cookie value>
```

Public endpoints, and only these: `GET /auth/csrf`, `GET /auth/config`, `GET /auth/me`,
`POST /auth/login`, `/actuator/health*`, `/actuator/info`, and — outside production — the
Swagger UI paths. Everything else under `/api/**` requires a session.

An unauthenticated API call returns **401 `application/problem+json`**, never a redirect,
so a `fetch` result is always parseable.

### 1.2 Pagination

List endpoints take `page` (zero-based) and `size`, and return:

```json
{ "content": [ … ], "page": 0, "size": 20, "totalElements": 134, "totalPages": 7 }
```

### 1.3 Sorting

Where supported, `sort` plus `dir` (`asc` / `desc`). `sort` is a **token**, not a column
name, resolved through a whitelist; an unknown token is rejected. There is no way to inject
SQL through sorting.

### 1.4 Money

Every amount is a string. The browser formats it and never does arithmetic on it. A JSON
number would become a double in JavaScript, and a rupee figure must not be able to change
in transit.

### 1.5 Errors

RFC 7807, always the same shape:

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

With field errors:

```json
{
  "status": 400, "code": "VALIDATION_FAILED",
  "detail": "Please correct the highlighted fields",
  "errors": [
    { "field": "mobile", "message": "Mobile must be exactly 10 digits and start with 6-9" },
    { "field": "pinCode", "message": "PIN code must be 6 digits" }
  ],
  "traceId": "3b71e0d2"
}
```

`details` carries structured extras where they help — for instance the existing customer's
code and name on a duplicate-mobile conflict. Full catalogue:
[15_ERROR_HANDLING.md](15_ERROR_HANDLING.md).

### 1.5.1 What every request passes through

```mermaid
flowchart TD
    REQ(["POST /api/v1/applications/42/submit"]) --> TF["TraceIdFilter<br/>assign traceId → MDC + X-Trace-Id"]
    TF --> CSRF{"CSRF: X-XSRF-TOKEN<br/>matches the cookie?"}
    CSRF -->|no| E403A["403 CSRF_REJECTED"]
    CSRF -->|yes| AUTHN{"Session present?"}
    AUTHN -->|no| E401["401 UNAUTHENTICATED<br/>problem+json, never a redirect"]
    AUTHN -->|yes| URL{"URL role rule<br/>(before the body is parsed)"}
    URL -->|fails| E403B["403 FORBIDDEN_ROLE"]
    URL -->|passes| SV{"SessionValidationFilter<br/>still active? roles unchanged?<br/>password generation same? under 8 h?"}
    SV -->|no| E401
    SV -->|yes| PC{"PasswordChangeRequiredFilter<br/>mustChangePassword set?"}
    PC -->|yes| E403C["403 — only change-password<br/>and logout are allowed"]
    PC -->|no| BV{"Bean Validation on the DTO record"}
    BV -->|fails| E400["400 VALIDATION_FAILED<br/>+ errors[]"]
    BV -->|passes| PRE{"@PreAuthorize on the method"}
    PRE -->|fails| E403B
    PRE -->|passes| CTL["Controller → one service call"]
    CTL --> ACC{"Access: role, then maker–checker"}
    ACC -->|fails| E403D["403 MAKER_CHECKER_VIOLATION"]
    ACC -->|passes| TX["Service transaction<br/>lock · rules · guarded UPDATE · history"]
    TX --> OK(["200 / 201 JSON"])

    style OK fill:#1E4C7C,color:#fff
    style TX fill:#C9A227,color:#000
```

Authorisation appears three times on that path by design — the URL rule is cheap and early,
`@PreAuthorize` documents the method, and only the service can judge maker–checker because
only it has loaded the application. Every refusal is rendered as `problem+json` carrying the
same `traceId` as the log line.

### 1.6 Role notation in the tables below

"Role" is the **URL-level** requirement. `@PreAuthorize` on the method repeats it, and the
service layer re-checks it and adds maker–checker, which no URL rule can express. "any"
means any authenticated user.

---

## 2. Authentication — `/api/v1/auth`

| Method | Path | Role | Body | Returns |
|---|---|---|---|---|
| `GET` | `/auth/csrf` | public | — | `{ "token": "…" }` and sets the `XSRF-TOKEN` cookie |
| `GET` | `/auth/config` | public | — | Branding, profile, whether demo credentials may be shown, session timeouts |
| `GET` | `/auth/me` | public | — | `Me` when signed in; **204** when not (not a 401, which keeps the browser console clean on the landing page) |
| `POST` | `/auth/login` | public | `Login { userCode, password }` | `Me`, sets `LOS_SESSION`, rotates the session id |
| `POST` | `/auth/logout` | any | — | 204; invalidates the session and writes a `LOGOUT` audit row |
| `POST` | `/auth/change-password` | any | `ChangePassword { currentPassword, newPassword }` | `Me` with `mustChangePassword: false` |

`Me` carries `userCode`, `fullName`, `roles`, `branchCode` and `mustChangePassword`.

Sign-in failures are deliberately indistinguishable — unknown user, wrong password, locked
and disabled accounts all return **401 `BAD_CREDENTIALS`** with the same message and the
same timing. The real reason goes to `audit_log`. Sign-in is also rate-limited per IP.

```http
POST /api/v1/auth/login
Content-Type: application/json
X-XSRF-TOKEN: 9f2c…

{ "userCode": "LO.ANITA", "password": "…" }
```

---

## 3. Customers — `/api/v1/customers`

| Method | Path | Role | Notes |
|---|---|---|---|
| `GET` | `/customers?q=&page=&size=` | any | Paginated list; `q` matches code, partial name or mobile prefix |
| `GET` | `/customers/search?q=` | any | Type-ahead for the wizard and the command palette |
| `POST` | `/customers` | `LOAN_OFFICER` | `CustomerRequest` → **201** with the new `customer_code` |
| `GET` | `/customers/{id}` | any | Detail with PII **masked** |
| `PUT` | `/customers/{id}` | `LOAN_OFFICER` | `CustomerRequest` including `version` for optimistic locking |
| `POST` | `/customers/{id}/kyc-reveal` | `CREDIT_OFFICER`, `AUDITOR` | Full PAN and Aadhaar; writes a `KYC_REVEAL` audit row |
| `GET` | `/customers/{id}/applications` | any | Every application of this customer (Customer 360) |

`CustomerRequest`: `fullName` (2–120), `dateOfBirth` (past), `mobile` (`^[6-9][0-9]{9}$`),
`email?`, `addressLine1`, `addressLine2?`, `city`, `state`, `pinCode`
(`^[1-9][0-9]{5}$`), `pan?`, `aadhaar?`, `version?`.

On update, a blank `pan` or `aadhaar` **keeps** the stored value. Full KYC is never sent
back to the browser except through the explicit reveal endpoint.

Conflicts: `DUPLICATE_MOBILE`, `DUPLICATE_PAN`, `DUPLICATE_AADHAAR` (409, with the existing
customer in `details`), `CONCURRENT_MODIFICATION` (409).

> A reveal on a seeded demo customer reports that the Aadhaar is *not on file* — the seed
> carries only the last four digits because it cannot encrypt.

---

## 4. Applications — `/api/v1/applications`

### 4.1 Read

| Method | Path | Role | Notes |
|---|---|---|---|
| `GET` | `/applications` | any | Filters: `product`, `status`, `branch`, `customerId`, `q`, `from`, `to`, `creditApproved`; plus `sort`, `dir`, `page`, `size`. Drives the list and all three queues |
| `GET` | `/applications/{id}` | any | Full detail: assessment, rule checks, rule snapshot, actors, and `allowedActions` for this user |
| `GET` | `/applications/{id}/history` | any | The timeline |
| `GET` | `/applications/{id}/schedule` | any | The amortisation schedule: EMI, every instalment, total interest, total payable |
| `GET` | `/applications/{id}/documents` | any | Generated documents with size and SHA-256 |
| `GET` | `/applications/{id}/alerts` | any | Alerts raised for this application |
| `GET` | `/applications/{id}/core-banking` | any | The core record, or 404 if not yet booked |
| `GET` | `/applications/{id}/receipt` | any | Receipt data as JSON |
| `GET` | `/applications/{id}/form.pdf?download=` | any | The Application Form PDF |
| `GET` | `/applications/{id}/receipt.pdf?download=` | any | The receipt PDF |

`allowedActions` is what the UI uses to enable or disable buttons. It is a convenience, not
the boundary: the server re-checks every action, including maker–checker.

### 4.2 Write

| Method | Path | Role | Body | Returns |
|---|---|---|---|---|
| `POST` | `/applications` | `LOAN_OFFICER` | `ApplicationRequest` | **201** with the detail |
| `PUT` | `/applications/{id}` | `LOAN_OFFICER` | `ApplicationRequest` with `version` | Detail. Only while `DRAFT` |
| `POST` | `/applications/{id}/submit` | `LOAN_OFFICER` | — | `{ application, eligible, checks[], violations[] }` |
| `POST` | `/applications/{id}/review` | `REVIEWER` | `Decision` | Detail |
| `POST` | `/applications/{id}/credit-approval` | `CREDIT_OFFICER` | `Decision` | Detail; an approval generates the Application Form |
| `POST` | `/applications/{id}/disburse` | `DISBURSEMENT_OFFICER` | `Disburse` + optional `Idempotency-Key` header | **201** with the receipt (**200** and the same receipt on a replay) |

`ApplicationRequest`: `customerId`, `product` (`PERSONAL` / `EDUCATION`), `branchCode`,
`requestedAmount` (≤ 2 decimals), `tenureMonths` (**whole months** — `12.5` is a 400, never
truncated), `monthlyIncome`, `existingMonthlyObligations?`, `coBorrowerName?`,
`coBorrowerRelation?`, `version?`.

`Decision`: `decision` must be `APPROVE` or `REJECT`; `reason` is required and at least 10
characters for a rejection.

`Disburse`: `amount?` (must equal the approved amount), `reference?` (accepted only in the
demo profile), `confirmLast4?`.

**Submit** returns the whole assessment either way. If `eligible` is false the application
is already `REJECTED` with `rejection_stage: SUBMISSION`, and `violations` lists **every**
failed rule, not just the first:

```json
{
  "eligible": false,
  "checks": [
    { "code": "AMOUNT_RANGE", "label": "Loan amount", "passed": false,
      "expected": "₹50,000.00 to ₹5,00,000.00", "actual": "₹49,999.00",
      "message": "Requested amount ₹49,999.00 is outside the PERSONAL range of ₹50,000.00 to ₹5,00,000.00" }
  ],
  "violations": ["AMOUNT_RANGE"]
}
```

**Disbursement** with an idempotency key:

```http
POST /api/v1/applications/42/disburse
Idempotency-Key: 7f3c9a10-5e21-4b6d-9d02-1c8a5f4e2b77
X-XSRF-TOKEN: …

{ "confirmLast4": "0042" }
```

The same key with the same body returns the original receipt with **200**. The same key with
a *different* body is **422 `IDEMPOTENCY_KEY_REUSED`**.

Conflicts and refusals: `INVALID_STATE_TRANSITION` (409),
`ACTIVE_APPLICATION_EXISTS` (422), `MAKER_CHECKER_VIOLATION` (403),
`CREDIT_APPROVAL_PENDING` (422), `CREDIT_ALREADY_APPROVED` (409),
`ALREADY_DISBURSED` (422), `DUPLICATE_REFERENCE` (409),
`CONCURRENT_MODIFICATION` (409).

---

## 5. Calculator, dashboard, search, meta

| Method | Path | Role | Notes |
|---|---|---|---|
| `POST` | `/calculator/preview` | any | `CalculatorRequest` → the full eligibility result **without persisting anything**. This is what makes the wizard's live assessment possible |
| `GET` | `/dashboard` | any | Pipeline counts by stage, attention items, recent activity, the disbursement trend |
| `GET` | `/search?q=` | any | Combined application and customer search for the Ctrl/⌘+K palette |
| `GET` | `/meta` | any | `brand`, `profile`, `businessDate`, `branches`, `products` (the current rule version of each), `corePushHealthy`, `faultInjectionAvailable`, `faultArmed`, `overdueThresholdDays` |
| `GET` | `/products/{product}/history` | any | Every version of that product's rules, with who changed what and why |

`GET /meta` is the single call the SPA makes at start-up for the options and badges it needs:
the branch and product lists for the wizard, the current rules to display alongside them, the
business-date badge, the core-push heartbeat pill, and whether the demo-only features should
appear at all.

Status **display labels** come from `ApplicationStatus.label()` in the domain. Application
list items and detail views carry a `statusLabel` field, which is why a search result reads
*Credit Approval* rather than `APPROVED`; the SPA also keeps its own `STATUS_LABEL` map in
`lib/types.ts` for the status pill and the stage tracker.

---

## 6. Reports — `/api/v1/reports`

| Method | Path | Role | Notes |
|---|---|---|---|
| `GET` | `/reports` | any | The available reports with their codes, titles and declared parameters |
| `GET` | `/reports/{code}?params=&sort=&dir=&page=&size=` | any | Rows, column metadata, totals, the bound parameter list, and the **SQL** that produced them |
| `GET` | `/reports/{code}/export?params=&format=csv\|xlsx&sort=&dir=` | any | The file; writes a `REPORT_EXPORT` audit row |

| Code | Report |
|---|---|
| `R1_APPLICATION_REGISTER` | Application register — filters, pagination, whitelisted sort |
| `R2A_PRODUCT_PIPELINE` | Count and value by product and status |
| `R2B_BRANCH_PIPELINE` | Count and value by branch and product |
| `R3A_DISBURSEMENT_SUMMARY` | Disbursement summary by period (`DAILY`, `MONTHLY`, `QUARTERLY`) |
| `R3B_BRANCH_DISBURSEMENT` | Branch-wise disbursement |
| `R4_OVERDUE_REVIEWS` | Reviews beyond the threshold |
| `R5_CUSTOMERS_WITHOUT_DISBURSEMENT` | Customers with applications but no disbursement (`NOT EXISTS`) |
| `R6_REPEAT_APPLICANTS` | Repeat applicants (`HAVING`) |

Reports are defined once as SQL in [`../backend/sql/reports.sql`](../backend/sql/reports.sql)
with `@REPORT`, `@TITLE`, `@PARAMS`, `@SORT` and `@DEFAULT_SORT` markers. Every value is
bound with `?`; optional filters use `(? IS NULL OR col = ?)` and bind twice. Returning the
SQL alongside the rows is what the **View SQL** drawer shows — the exact parameterised query
behind every number.

CSV carries Indian-formatted **strings** with a UTF-8 BOM so Excel opens it correctly; XLSX
carries **numbers** with an Indian number format so a spreadsheet can compute on them.

---

## 7. Utilities, alerts, core banking

| Method | Path | Role | Notes |
|---|---|---|---|
| `GET` | `/utilities/status` | any | Both utilities: schedule, next run, last heartbeat, health |
| `GET` | `/utilities/runs?utility=` | any | The run log |
| `POST` | `/utilities/overdue/run` | `ADMIN` | Runs Overdue Review now — the identical code path, recorded as `MANUAL` |
| `POST` | `/utilities/core-push/run` | `ADMIN` | Runs one CoreDataPush cycle now; returns claimed and pushed counts |
| `GET` | `/utilities/exports` | any | CSV exports written by the utilities |
| `GET` | `/utilities/exports/{file}` | any | Downloads one. **Whitelisted file names only**; writes a `FILE_DOWNLOAD` audit row |
| `GET` | `/alerts?limit=` | any | Alerts, newest first |
| `POST` | `/alerts/{id}/ack` | `REVIEWER`, `ADMIN` | Acknowledges one |
| `GET` | `/core-banking?page=&size=` | any | The simulated core-banking table |
| `GET` | `/core-banking/reconciliation` | any | Missing, duplicate and amount-mismatched records |

`/utilities/exports/{file}` resolves the name against a whitelist pattern such as
`pending_reviews_yyyyMMdd.csv` and verifies the resolved path is inside the configured
directory. A traversal attempt such as `..%2F..%2Fpom.xml` is a 4xx, which is asserted by
`WebSecurityTest#exportPathTraversalIsRejected`.

A clean reconciliation is the normal state. A few **missing** records for a few seconds
after a disbursement is expected; persistently missing means the push is failing.
**Duplicates** cannot be produced through the application at all.

---

## 8. Administration — `/api/v1/admin`

| Method | Path | Role | Notes |
|---|---|---|---|
| `GET` | `/admin/product-config` | `ADMIN`, `AUDITOR` | Current rules for both products |
| `PUT` | `/admin/product-config/{product}` | `ADMIN` | `ProductRules` with a mandatory `changeReason` (10–300) → a **new version** |
| `GET` | `/admin/business-date` | any | The business date and the real system date |
| `PUT` | `/admin/business-date` | `ADMIN` | `BusinessDate { businessDate }` |
| `DELETE` | `/admin/business-date` | `ADMIN` | Resets to today in Asia/Kolkata |
| `GET` | `/admin/schedule` | any | Overdue run time and core-push interval |
| `PUT` | `/admin/schedule` | `ADMIN` | `Schedule { overdueRunTime, corePushIntervalSeconds }` — re-schedules immediately |
| `GET` | `/admin/users` | `ADMIN`, `AUDITOR` | All users with roles, branch, lock state |
| `POST` | `/admin/users` | `ADMIN` | `UserRequest` → **201**; forces a password change at first sign-in |
| `PUT` | `/admin/users/{code}` | `ADMIN` | Roles, branch, active flag. **Ends that user's sessions** |
| `POST` | `/admin/users/{code}/reset-password` | `ADMIN` | `ResetPassword { temporaryPassword }`; unlocks and forces a change |
| `GET` | `/admin/audit-log?type=&user=&from=&to=&page=&size=` | `ADMIN`, `AUDITOR` | The security trail |
| `GET` | `/admin/audit-log/types` | `ADMIN`, `AUDITOR` | The event types, for the filter |
| `POST` | `/admin/fault-injection` | `ADMIN` | `FaultInjection { point }` — `DISBURSEMENT`, `SUBMISSION`, `CORE_PUSH` or `NONE`. **Demo profile only** |

The read-only administration endpoints are open to auditors by a URL rule
(`GET /admin/** → ADMIN or AUDITOR`) while every other method requires `ADMIN`. Business
date and schedule **reads** are open to any authenticated user, because the UI shows both in
the top bar.

A rules change is validated (`min ≤ max`, rate 0–60, ages 18–100), creates a new version with
the reason, writes a `CONFIG_CHANGE` audit row, and invalidates the five-second rule cache.
Applications already submitted keep their snapshot.

---

## 9. Verification — `/api/v1/verification`

| Method | Path | Role | Notes |
|---|---|---|---|
| `GET` | `/verification/scenarios` | `ADMIN` | The fourteen scenarios with their requirement references |
| `POST` | `/verification/run?scenario=` | `ADMIN` | Runs one or all; returns per-scenario results and writes HTML evidence |

Runs against the **isolated `los_verify` schema**, which is reset at the start of every run.
Live data is never touched. Demo profile only. Writes a `VERIFICATION_RUN` audit row.

---

## 10. Actuator

| Path | Role | Notes |
|---|---|---|
| `/actuator/health`, `/health/liveness`, `/health/readiness` | public | Database connectivity and utility liveness; details only when authorised |
| `/actuator/info` | public | Application name and description |
| `/actuator/metrics` | `ADMIN` | Includes `los.corepush.pending`, `los.corepush.missing`, `los.utility.runs` |

---

## 11. Status codes

| Code | When |
|---|---|
| 200 | Success; also an idempotent disbursement replay |
| 201 | Created: customer, application, user, first disbursement |
| 204 | No body: sign-out, and `/auth/me` when nobody is signed in |
| 400 | `VALIDATION_FAILED`, `MALFORMED_REQUEST`, `BAD_PARAMETER` — including a fractional tenure |
| 401 | `UNAUTHENTICATED`, `BAD_CREDENTIALS` |
| 403 | `FORBIDDEN_ROLE`, `MAKER_CHECKER_VIOLATION`, `CSRF_REJECTED` |
| 404 | `NOT_FOUND` |
| 405 | `METHOD_NOT_ALLOWED` |
| 409 | `INVALID_STATE_TRANSITION`, `DUPLICATE_*`, `CONCURRENT_MODIFICATION`, `CREDIT_ALREADY_APPROVED` |
| 422 | `BusinessRuleException` — `ACTIVE_APPLICATION_EXISTS`, `ALREADY_DISBURSED`, `CREDIT_APPROVAL_PENDING`, `IDEMPOTENCY_KEY_REUSED` |
| 500 | `DATA_ACCESS_ERROR`, `INTERNAL_ERROR`, `FAULT_INJECTED` — with a trace id and no SQL |

---

## 12. Calling the API from a script

```bash
BASE=http://localhost:8080
JAR=cookies.txt

# 1. CSRF cookie
curl -s -c $JAR "$BASE/api/v1/auth/csrf" > /dev/null
TOKEN=$(awk '/XSRF-TOKEN/ {print $7}' $JAR)

# 2. Sign in
curl -s -b $JAR -c $JAR -H "Content-Type: application/json" -H "X-XSRF-TOKEN: $TOKEN" \
     --form-string ignored= -X POST "$BASE/api/v1/auth/login" \
     -d '{"userCode":"LO.ANITA","password":"<password>"}'

# 3. Call anything
curl -s -b $JAR "$BASE/api/v1/applications?status=UNDER_REVIEW&page=0&size=20"
```

Two rules: carry the cookie jar on **every** call, and send `X-XSRF-TOKEN` on every
non-`GET`. Without the header the response is **403 `CSRF_REJECTED`**.

Interactively, Swagger UI at `/swagger-ui.html` is easier — it handles the cookie and the
token for you. It is disabled in the production profile.

Related: [10_OPENAPI_SPECIFICATION.yaml](10_OPENAPI_SPECIFICATION.yaml) · [11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md) · [15_ERROR_HANDLING.md](15_ERROR_HANDLING.md)
