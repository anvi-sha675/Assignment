# 11 — Role and permission matrix

Six roles, one capability matrix, and the maker–checker rules that sit on top of it.
Everything here is enforced in the **service layer** (`Access`), which is why it applies
identically to the console and to the REST API of the full product.

---

## 1. The roles

| Role | Enum constant | Purpose | Typical user code |
|---|---|---|---|
| Loan Officer | `LOAN_OFFICER` | The **maker**: captures customers, creates and submits applications | `LO.ANITA`, `LO.RAVI` |
| Reviewer | `REVIEWER` | The first **checker**: approves or rejects applications under review | `RV.MEERA`, `RV.SANJAY` |
| Credit Officer | `CREDIT_OFFICER` | Final credit decision; the approval generates the Application Form | `CO.FARHAN` |
| Disbursement Officer | `DISBURSEMENT_OFFICER` | Pays out an approved loan and issues the receipt | `DO.KAVYA` |
| Auditor | `AUDITOR` | Reads everything, including the audit log and full KYC. Changes nothing | `AU.VIKRAM` |
| Administrator | `ADMIN` | Users, product rules, business date, schedules, utilities, verification | `ADMIN` |

A user may hold several roles. The roles live in `app_user_role`, one row per grant, and
any change to them bumps `app_user.version`, which ends that user's live sessions
immediately.

---

## 2. Capability matrix

| Capability | Loan officer | Reviewer | Credit officer | Disb. officer | Auditor | Admin |
|---|:-:|:-:|:-:|:-:|:-:|:-:|
| View customers, applications, history, reports, dashboard, core banking, alerts, utility runs | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Create a customer | ✓ | | | | | |
| Edit a customer | ✓ | | | | | |
| Reveal full KYC (audited) | | | ✓ | | ✓ | |
| Create a draft application | ✓ | | | | | |
| Edit a draft application | ✓ | | | | | |
| Submit an application | ✓ | | | | | |
| Approve / reject under review | | ✓ | | | | |
| Submit credit approval / credit rejection | | | ✓ | | | |
| Disburse, issue the receipt | | | | ✓ | | |
| Export a report to CSV (audited) | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Acknowledge an alert | | ✓ | | | | ✓ |
| Run a utility now | | | | | | ✓ |
| Change the utility schedule | | | | | | ✓ |
| Set / reset the business date | | | | | | ✓ |
| View product rules and their history | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| Edit product rules (new version) | | | | | | ✓ |
| List users | | | | | ✓ | ✓ |
| Create / edit a user, reset a password | | | | | | ✓ |
| Read the security audit log | | | | | ✓ | ✓ |
| Arm fault injection (demo only) | | | | ✓ | | ✓ |
| Run the verification scenarios (demo only) | | | | | | ✓ |
| Change own password | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |

Reading is deliberately broad: an operator who cannot see the pipeline cannot do their job,
and every read of sensitive data (full KYC, exports, downloads) is audited. Writing is
narrow and never shared between two stages of the same loan.

---

## 3. Maker–checker

Role membership is necessary but not sufficient. Three checks in `Access` require that the
**people** differ:

```java
Access.requireNotMaker(ctx, app, "review");
Access.requireNotReviewerOrMaker(ctx, app, "credit approve");
Access.requireIndependentDisburser(ctx, app);
```

| Action | Refused when the acting user equals | Error code |
|---|---|---|
| Review | `created_by` or `submitted_by` | `MAKER_CHECKER_VIOLATION` |
| Credit approval | `created_by`, `submitted_by` or `reviewer_code` | `MAKER_CHECKER_VIOLATION` |
| Disbursement | `created_by`, `submitted_by`, `reviewer_code` or `credit_approved_by` | `MAKER_CHECKER_VIOLATION` |

The net effect: **four different people** must touch a loan before the money moves.

Holding two roles does not create a loophole. A user with both `LOAN_OFFICER` and
`REVIEWER` can create applications and review *other people's* applications, but reviewing
their own is refused with a message naming the application:

```
[MAKER_CHECKER_VIOLATION] Maker-checker: you created or submitted
PL/BR001/2026/000012, so a different user must review it.
```

### 3.1 The separation on one loan

```mermaid
flowchart LR
    LO["Loan Officer<br/>creates and submits<br/>created_by"] --> RV["Reviewer<br/>first decision<br/>reviewer_code"]
    RV --> CO["Credit Officer<br/>final approval + form<br/>credit_approved_by"]
    CO --> DO["Disbursement Officer<br/>pays out<br/>disbursed_by"]
    DO --> SYS["SYSTEM:CORE_DATA_PUSH<br/>books in core banking"]
    AU["Auditor<br/>reads everything,<br/>changes nothing"] -.watches.-> RV
    AU -.watches.-> CO
    AU -.watches.-> DO
```

Each box writes its own column on `loan_application`, which is both the audit evidence and
the input to the next maker–checker test.

---

## 4. Where each check happens

| Layer | Mechanism | Present in this build |
|---|---|---|
| Console menus | A forbidden action is attempted and the error is reported; menus are never hidden on the basis of role | yes |
| Service layer | `Access.requireAny(ctx, Role…)` and the three maker–checker checks, at the top of every mutating method | yes |
| Database | `CHECK` on the role list, foreign keys, unique keys; a status guard on every update | yes |
| URL rules + `@PreAuthorize` | Defence in depth in the REST layer | web build only |

The console relies on the **same** service-layer checks as the web API — there is no
separate, weaker path. This is why "any role can open any menu" is safe.

---

## 5. Authentication and session rules

| Rule | Value |
|---|---|
| Password hash | BCrypt, cost 12 |
| Password policy | 10–72 characters, with upper case, lower case, a digit and a symbol, and must not contain the user code |
| Forced change | At first sign-in and after an administrative reset |
| Lockout | After 5 consecutive failures, for 15 minutes; the count is incremented atomically in SQL |
| Failure message | Identical for unknown user, wrong password, locked and disabled accounts, in the same time. The real reason goes to `audit_log` |
| Idle timeout | `LOS_SESSION_IDLE_MINUTES`, default 15 |
| Absolute session limit | `LOS_SESSION_MAX_HOURS`, default 8 |
| Live revocation | Disabling a user, changing their roles or resetting their password ends their session before the next action |

See [12_SECURITY_DESIGN.md](12_SECURITY_DESIGN.md).

---

## 6. Account provisioning

```mermaid
flowchart TD
    A{"Any users in app_user?"} -->|no| B["ADMIN_BOOTSTRAP_PASSWORD set?"]
    B -->|yes| C["Create ADMIN,<br/>must_change_password = true"]
    B -->|no| D["Nobody can sign in —<br/>set the variable and restart"]
    A -->|yes| E{"Profile = demo?"}
    E -->|yes| F["Create the 8 demo users if missing,<br/>password = DEMO_USER_PASSWORD,<br/>no forced change"]
    E -->|no| G["Administrators create users<br/>from menu A"]
    C --> G
```

There is **no self-registration**. Accounts are created by an administrator, or by the
bootstrap and demo paths above. Demo users exist only when `LOS_PROFILE=demo`, and they are
created only when missing — changing `DEMO_USER_PASSWORD` later does not change an existing
user's password, which has to be done through **A → 4 Reset password**.

### 6.1 Demo users

| User | Roles |
|---|---|
| `LO.ANITA`, `LO.RAVI` | `LOAN_OFFICER` |
| `RV.MEERA`, `RV.SANJAY` | `REVIEWER` |
| `CO.FARHAN` | `CREDIT_OFFICER` |
| `DO.KAVYA` | `DISBURSEMENT_OFFICER` |
| `AU.VIKRAM` | `AUDITOR` |
| `ADMIN` | `ADMIN` |

Two loan officers and two reviewers exist so that maker–checker can be demonstrated
without creating users first.

---

## 7. Error codes you will see

| Code | HTTP (web build) | Meaning |
|---|:-:|---|
| `FORBIDDEN_ROLE` | 403 | The signed-in user lacks the required role. The message names the role |
| `MAKER_CHECKER_VIOLATION` | 403 | The right role, but the wrong person for this application |
| `BAD_CREDENTIALS` | 401 | Wrong password, unknown user, locked or disabled — deliberately indistinguishable |
| `ACCOUNT_LOCKED` | 401 | Recorded in the audit log; the user still sees `BAD_CREDENTIALS` |

Related: [09_LOAN_LIFECYCLE.md](09_LOAN_LIFECYCLE.md) · [12_SECURITY_DESIGN.md](12_SECURITY_DESIGN.md) · [13_ERROR_HANDLING_AND_LOGGING.md](13_ERROR_HANDLING_AND_LOGGING.md)
