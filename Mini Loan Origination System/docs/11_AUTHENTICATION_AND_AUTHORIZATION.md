# 11 — Authentication and authorization

How a user proves who they are, how long that lasts, and what they are then allowed to do.
Threat model and the wider controls are in [14_SECURITY_DESIGN.md](14_SECURITY_DESIGN.md).

---

## 1. Authentication at a glance

| Control | Value |
|---|---|
| Mechanism | Server-side HTTP session, cookie `LOS_SESSION` |
| Cookie flags | `HttpOnly`, `SameSite=Strict`, `Secure` in the production profile, `Path=/` |
| Session fixation | The session id is rotated at sign-in (`changeSessionId`) |
| Password hash | BCrypt, cost 12 |
| Password policy | 10–72 characters, with upper case, lower case, a digit and a symbol, and must not contain the user code |
| Forced change | At first sign-in and after an administrative reset |
| Lockout | 5 consecutive failures → 15 minutes; the count is incremented **atomically in SQL** |
| Rate limiting | Per-IP token bucket in front of sign-in (`LoginRateLimiter`) |
| Idle timeout | 15 minutes (`LOS_SESSION_IDLE_MINUTES`), with a UI warning at 13 |
| Absolute limit | 8 hours (`LOS_SESSION_MAX_HOURS`), enforced by `SessionValidationFilter` |
| Live revocation | Disabling a user, changing roles or resetting a password ends their sessions on their **next request** |
| Self-registration | **None.** Accounts are created by an administrator |

No JWT and no token in local storage. A server-side session with an `HttpOnly` cookie cannot
be read by JavaScript, can be revoked instantly, and needs no refresh-token dance — and
instant revocation is the requirement that decides it: a disabled user must stop being able
to act *now*, not when a token expires.

---

## 2. The sign-in sequence

```mermaid
sequenceDiagram
    actor U as User
    participant SPA as React SPA
    participant RL as LoginRateLimiter
    participant AC as AuthController
    participant US as UserService
    participant AU as AuditService
    participant DB as MySQL

    SPA->>AC: GET /api/v1/auth/csrf
    AC-->>SPA: sets the XSRF-TOKEN cookie
    U->>SPA: user code + password
    SPA->>RL: POST /auth/login  (X-XSRF-TOKEN)
    RL->>RL: per-IP bucket; refuse if exhausted
    RL->>AC: allowed
    AC->>US: authenticate(userCode, password)
    US->>DB: SELECT ... FOR UPDATE
    alt unknown / wrong / locked / disabled
        US->>DB: atomic failed_attempts + 1, lock at 5
        US->>AU: LOGIN_FAILURE (and ACCOUNT_LOCKED at the threshold)
        US-->>AC: AuthenticationException BAD_CREDENTIALS
        AC-->>SPA: 401 problem+json — identical message, identical timing
    else correct
        US->>DB: re-check still active and unlocked, clear the count, set last_login_at
        US->>AU: LOGIN_SUCCESS (real clock)
        AC->>AC: rotate the session id, store the principal
        AC-->>SPA: 200 Me  + LOS_SESSION cookie
        opt mustChangePassword
            SPA->>SPA: navigate to /change-password
        end
    end
```

Two details carry real weight:

* **The success path re-checks under the row lock.** Another request may have locked or
  disabled the account between the read and the update; holding the lock makes the check and
  the update atomic.
* **The failure path is uniform.** Unknown user, wrong password, locked and disabled all
  return the same 401 with the same message in the same time. Anything else is an
  account-enumeration oracle, and the administrator loses nothing because the audit log
  records the real reason.

---

## 3. Session validation on every request

`SessionValidationFilter` runs on **every** authenticated request, not just at sign-in:

| Check | If it fails |
|---|---|
| The account still exists and is active | 401; the session is invalidated |
| The roles are unchanged since sign-in | 401; the session is invalidated |
| The password generation is unchanged (no admin reset) | 401; the session is invalidated |
| The session is younger than `LOS_SESSION_MAX_HOURS` | 401; the session is invalidated |

This is what makes revocation immediate. An administrator who disables a user, strips a role
or resets a password stops that user at their very next click, with no waiting period —
which is also why the account `version` column exists.

`PasswordChangeRequiredFilter` then blocks every endpoint except change-password and
sign-out while `mustChangePassword` is set, so a user with a temporary password cannot do
anything else first.

Idle expiry is handled on both sides: the servlet session times out after
`LOS_SESSION_IDLE_MINUTES`, and the SPA warns at 13 minutes and offers "stay active", so the
user is warned before they lose work rather than discovering it on their next action.

---

## 4. CSRF

A session cookie means CSRF has to be handled explicitly.

| Element | Detail |
|---|---|
| Repository | `CookieCsrfTokenRepository.withHttpOnlyFalse()` — the SPA must read it |
| Cookie | `XSRF-TOKEN`, `SameSite=Strict`, `Path=/`, `Secure` in production |
| Header | `X-XSRF-TOKEN` on every state-changing request |
| Handler | `SpaCsrfTokenRequestHandler` — BREACH-protected (XOR) tokens when rendered, the raw token accepted from the header, as in the Spring Security reference |
| `CsrfCookieFilter` | Forces the deferred token to load so the cookie is always present |
| Failure | **403 `CSRF_REJECTED`** — *Security token missing or expired. Reload the page and try again.* |

`lib/api.ts` fetches `/api/v1/auth/csrf` once if the cookie is absent, sharing a single
in-flight promise so parallel mutations trigger only one fetch, then sends the value on
every non-`GET`. `SameSite=Strict` is the first line of defence and the token is the second.

---

## 5. Roles

| Role | Constant | Purpose | Demo user |
|---|---|---|---|
| Loan Officer | `LOAN_OFFICER` | The **maker**: customers, drafts, submission | `LO.ANITA`, `LO.RAVI` |
| Reviewer | `REVIEWER` | First **checker** | `RV.MEERA`, `RV.SANJAY` |
| Credit Officer | `CREDIT_OFFICER` | Final credit decision; generates the Application Form | `CO.FARHAN` |
| Disbursement Officer | `DISBURSEMENT_OFFICER` | Pays out, issues the receipt | `DO.KAVYA` |
| Auditor | `AUDITOR` | Reads everything including the audit log and full KYC; changes nothing | `AU.VIKRAM` |
| Administrator | `ADMIN` | Users, rules, business date, schedules, utilities, verification | `ADMIN` |

A user may hold several roles. Roles live in `app_user_role`, one row per grant; a change
bumps `app_user.version` and therefore ends that user's sessions.

---

## 6. Capability matrix

| Capability | LO | RV | CO | DO | AU | ADMIN |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| View customers, applications, history, reports, dashboard, core banking, alerts, utility runs | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Create / edit a customer | ✓ | | | | | |
| Reveal full KYC (audited) | | | ✓ | | ✓ | |
| Create / edit a draft, submit | ✓ | | | | | |
| Approve or reject under review | | ✓ | | | | |
| Credit approval / credit rejection | | | ✓ | | | |
| Disburse, issue the receipt | | | | ✓ | | |
| Export a report (audited) | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Acknowledge an alert | | ✓ | | | | ✓ |
| Run a utility now | | | | | | ✓ |
| Business date, schedule, product rules (write) | | | | | | ✓ |
| View product rules and their history | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| List users, read the audit log | | | | | ✓ | ✓ |
| Create / edit a user, reset a password | | | | | | ✓ |
| Fault injection (demo only) | | | | ✓ | | ✓ |
| Verification Center (demo only) | | | | | | ✓ |
| Change own password | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |

Reading is deliberately broad — an operator who cannot see the pipeline cannot work — and
every read of sensitive data (full KYC, exports, downloads) is audited. Writing is narrow and
never shared between two stages of the same loan.

---

## 7. Authorisation enforced three times

### 7.1 URL rules — `SecurityConfig`

Evaluated **before** the request body is parsed, so an unauthorised caller never reaches
validation:

```java
auth.requestMatchers(POST, "/api/v1/customers/*/kyc-reveal").hasAnyRole("CREDIT_OFFICER", "AUDITOR");
auth.requestMatchers(POST, "/api/v1/customers", "/api/v1/applications",
                           "/api/v1/applications/*/submit").hasRole("LOAN_OFFICER");
auth.requestMatchers(PUT,  "/api/v1/customers/*", "/api/v1/applications/*").hasRole("LOAN_OFFICER");
auth.requestMatchers(POST, "/api/v1/applications/*/review").hasRole("REVIEWER");
auth.requestMatchers(POST, "/api/v1/applications/*/credit-approval").hasRole("CREDIT_OFFICER");
auth.requestMatchers(POST, "/api/v1/applications/*/disburse").hasRole("DISBURSEMENT_OFFICER");
auth.requestMatchers(POST, "/api/v1/alerts/*/ack").hasAnyRole("REVIEWER", "ADMIN");
auth.requestMatchers(POST, "/api/v1/utilities/**").hasRole("ADMIN");
auth.requestMatchers("/api/v1/verification/**").hasRole("ADMIN");
auth.requestMatchers(GET,  "/api/v1/admin/business-date", "/api/v1/admin/schedule").authenticated();
auth.requestMatchers(GET,  "/api/v1/admin/**").hasAnyRole("ADMIN", "AUDITOR");
auth.requestMatchers("/api/v1/admin/**").hasRole("ADMIN");
auth.requestMatchers("/actuator/**").hasRole("ADMIN");
auth.requestMatchers("/api/**").authenticated();
auth.anyRequest().permitAll();   // the SPA's own static assets
```

Order matters: the specific rules come first, `GET /admin/**` opens read-only administration
to auditors before the catch-all restricts the rest to `ADMIN`, and `/api/**` closes
everything that was not named.

### 7.2 Method security — `@PreAuthorize`

```java
@PostMapping("/{id}/review")
@PreAuthorize("hasRole('REVIEWER')")
public Views.ApplicationDetail review(...) { ... }
```

The same rule, next to the code it protects, so the controller is self-documenting and a new
endpoint cannot be added without stating its role.

### 7.3 Service layer — `Access`

The authoritative check, and the **only** layer that can evaluate maker–checker, because it
is the only one that has loaded the application:

```java
Access.requireAny(ctx, Role.REVIEWER);
Access.requireNotMaker(ctx, app, "review");
```

This is also the layer the console and the scheduler go through, so neither can bypass it.

### 7.4 The UI

The navigation is filtered with `hasRole`, routes are wrapped in `RequireAuth roles={…}`,
and buttons are enabled from the server's own `allowedActions`. This is **usability, not
security** — the server re-checks everything.

---

## 8. Maker–checker

Role membership is necessary but not sufficient. The **people** must differ:

| Action | Refused when the acting user equals | Code |
|---|---|---|
| Review | `created_by` or `submitted_by` | `MAKER_CHECKER_VIOLATION` (403) |
| Credit approval | `created_by`, `submitted_by` or `reviewer_code` | `MAKER_CHECKER_VIOLATION` |
| Disbursement | `created_by`, `submitted_by`, `reviewer_code` or `credit_approved_by` | `MAKER_CHECKER_VIOLATION` |

Four different people must touch a loan before the money moves.

Holding two roles is no loophole, because the check is on the person:

```json
{
  "status": 403,
  "code": "MAKER_CHECKER_VIOLATION",
  "detail": "Maker-checker: you created or submitted PL/BR001/2026/000012, so a different user must review it."
}
```

```mermaid
flowchart LR
    LO["Loan Officer<br/>created_by"] --> RV["Reviewer<br/>reviewer_code"]
    RV --> CO["Credit Officer<br/>credit_approved_by"]
    CO --> DO["Disbursement Officer<br/>disbursed_by"]
    DO --> SYS["SYSTEM:CORE_DATA_PUSH"]
    AU["Auditor — reads everything"] -.watches.-> RV
    AU -.watches.-> CO
    AU -.watches.-> DO
```

Each box writes its own column, which is simultaneously the audit evidence and the input to
the next maker–checker test.

---

## 9. Account provisioning

```mermaid
flowchart TD
    A{"Any rows in app_user?"} -->|no| B{"ADMIN_BOOTSTRAP_PASSWORD set?"}
    B -->|yes| C["Create ADMIN,<br/>must_change_password = true"]
    B -->|no| D["Nobody can sign in —<br/>set the variable and restart"]
    A -->|yes| E{"Profile = demo?"}
    E -->|yes| F["Create the 8 demo users if missing,<br/>DEMO_USER_PASSWORD, no forced change"]
    E -->|no| G["Administrators create users<br/>in Administration -> Users"]
    C --> G
```

There is **no registration endpoint**. `/signup` exists only to explain that accounts are
administrator-created, so a visitor who looks for sign-up gets an answer instead of a dead
end.

> Changing `DEMO_USER_PASSWORD` after the demo users exist does **not** change their
> passwords — they are created only when missing. Reset the user in Administration, or start
> from a fresh database.

---

## 10. Error codes

| Code | HTTP | Meaning |
|---|:-:|---|
| `UNAUTHENTICATED` | 401 | No session, or it was just revoked. *Please sign in to continue* |
| `BAD_CREDENTIALS` | 401 | Wrong password, unknown user, locked or disabled — deliberately indistinguishable |
| `ACCOUNT_LOCKED` | — | Audit-log only; the user still sees `BAD_CREDENTIALS` |
| `FORBIDDEN_ROLE` | 403 | The role is missing. *Your role does not allow this action* |
| `MAKER_CHECKER_VIOLATION` | 403 | The right role, the wrong person for this application |
| `CSRF_REJECTED` | 403 | Missing or stale CSRF token. *Reload the page and try again* |

---

## 11. What is tested

| Test | Asserts |
|---|---|
| `WebSecurityTest#roleMatrix` | Fourteen role / endpoint combinations return 200 or 403 as designed |
| `WebSecurityTest#postWithoutCsrfIsRejected` | 403 `CSRF_REJECTED` |
| `WebSecurityTest#makerCannotReviewOwnApplication` | 403 `MAKER_CHECKER_VIOLATION` |
| `WebSecurityTest#securityHeaders` | CSP, `frame-ancestors 'none'`, nosniff, `DENY`, `X-Trace-Id` |
| `WebSecurityTest#exportPathTraversalIsRejected` | `..%2F..%2Fpom.xml` is a 4xx; only whitelisted names are served |
| `ReportsAndAdminIntegrationTest#usersAndLockout` | Lockout after five failures; forced change until changed |
| `SessionSecurityIntegrationTest` | Revocation on disable, role change and reset; idle and absolute limits |
| `ScenarioIntegrationTest#makerChecker` | The three maker–checker rules at the service layer |

Related: [14_SECURITY_DESIGN.md](14_SECURITY_DESIGN.md) · [09_API_DOCUMENTATION.md](09_API_DOCUMENTATION.md) · [15_ERROR_HANDLING.md](15_ERROR_HANDLING.md)
