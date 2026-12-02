# 12 — Security design

Threat model, controls and the reasoning behind them, for the backend + console build.
Web-specific controls (CSRF, CSP, HSTS, session cookies, per-IP rate limiting) belong to
the REST layer and are documented in the
[web build's security design](../../Mini%20Loan%20Origination%20System/docs/14_SECURITY_DESIGN.md).

---

## 1. Threat model

| # | Threat | Control |
|---|---|---|
| T1 | Password guessing against a known user code | BCrypt cost 12; lockout after 5 failures for 15 minutes; the count is incremented atomically in SQL so parallel attempts cannot slip past it |
| T2 | Account enumeration | Unknown user, wrong password, locked and disabled accounts return the **same** message in the **same** time. The real reason goes to `audit_log` only |
| T3 | Privilege escalation through the UI | Authorisation is in the service layer, not the menu. Opening a menu grants nothing |
| T4 | Collusion or self-approval | Maker–checker on the person, not the role: four different people are required |
| T5 | Insider reading KYC in bulk | Aadhaar encrypted at rest; only the last four digits displayed; a full reveal is limited to credit officers and auditors and writes a `KYC_REVEAL` audit row naming the user and the customer |
| T6 | SQL injection | Every statement is a `PreparedStatement` with bound parameters. No string concatenation into SQL anywhere, including the report layer; `ORDER BY` comes from a whitelist |
| T7 | Path traversal through a download | Files are resolved by database id or against a whitelisted file name pattern; the resolved path is verified to be inside the configured directory |
| T8 | Secret leakage through the repository | Secrets are read **only** from the environment. `.env` is git-ignored; `.env.example` carries no real values; no password hash is committed |
| T9 | Double payment on a retry | `uk_disbursement_application`, `uk_disbursement_reference` and an idempotency record; a retry with the same key returns the original receipt |
| T10 | A stale session acting after a role change | The account `version` observed at sign-in is re-checked before each action; a disable, role change or password reset ends the session |
| T11 | Tampering with the trail to hide an action | `application_history` and `audit_log` are append-only in the application; they are written inside the same transaction as the change they record |
| T12 | A crash leaving money paid but not booked, or booked twice | Two-phase core push with a durable claim, an idempotent insert and a verification read before `EXIT`; reconciliation reports any residue |
| T13 | KYC or credentials in logs | Request and prompt contents are never logged. Logback writes to a file at INFO; only errors reach the terminal |
| T14 | Someone reading the DB directly and inserting invalid data | Every service rule is backed by a `CHECK`, a `UNIQUE` key or a generated column |

---

## 2. Authentication

| Control | Detail |
|---|---|
| Password hashing | BCrypt, cost 12 (`spring-security-crypto`, used as a library — there is no Spring container in this build) |
| Password policy | 10–72 characters, with at least one upper case letter, one lower case letter, one digit and one symbol; must not contain the user code. Enforced on creation, reset and self-change |
| Forced change | `must_change_password` is `TRUE` for a new or reset account; the console refuses to show a menu until it is changed |
| Lockout | 5 consecutive failures set `locked_until = now + 15 minutes`. The `UPDATE` increments `failed_attempts` and sets `locked_until` in one statement, relying on MySQL's left-to-right assignment so the lock sees the incremented count |
| Expired lock | Starts a fresh count rather than resuming the old one |
| Successful sign-in | Re-checks that the account was not locked or disabled in the meantime (another request may have locked it after this one read the row); the row lock makes check and update atomic |
| Password entry | Never echoed; read through the console's masked reader |
| Bootstrap | The first `ADMIN` comes from `ADMIN_BOOTSTRAP_PASSWORD` and must change it immediately. No credential is ever in the source tree |

### 2.1 Why the uniform failure message matters

```
User code: NOBODY.XYZ        -> Sign-in failed. Check your user code and password.
User code: LO.ANITA (wrong)  -> Sign-in failed. Check your user code and password.
User code: LO.TEST (locked)  -> Sign-in failed. Check your user code and password.
```

An attacker learns nothing about which user codes exist or which accounts are locked. An
administrator learns everything from the audit log, which records `LOGIN_FAILURE` with the
real reason and `ACCOUNT_LOCKED` when the threshold is reached.

---

## 3. Session handling in the console

`ConsoleSession` records the authenticated `RequestContext`, the authentication instant and
the `app_user.version` seen at sign-in. Before each main-menu action:

| Check | Outcome |
|---|---|
| Session older than `LOS_SESSION_MAX_HOURS` (default 8) | Session ends — *Session older than 8 hours* |
| Account disabled, roles changed, or password reset (version mismatch) | Session ends immediately |
| Idle longer than `LOS_SESSION_IDLE_MINUTES` (default 15) | `ConsoleIO` raises `SessionExpired` from the prompt itself |

Every end-of-session path writes a `LOGOUT` audit row with the reason. `S` (switch user)
signs out and in again inside the same process, so the trail shows two distinct sessions.

---

## 4. Authorisation

Two independent mechanisms, both in the service layer:

1. **Role checks** — `Access.requireAny(ctx, Role…)`, at the top of every mutating method.
   Failure is `FORBIDDEN_ROLE` and the message names the required role.
2. **Maker–checker** — `requireNotMaker`, `requireNotReviewerOrMaker`,
   `requireIndependentDisburser`. Failure is `MAKER_CHECKER_VIOLATION` and the message
   names the application and what the user already did to it.

Because both live below the front end, the console cannot bypass them and neither can the
scheduler. The full matrix is in
[11_ROLE_AND_PERMISSION_MATRIX.md](11_ROLE_AND_PERMISSION_MATRIX.md).

---

## 5. Data protection

### 5.1 Aadhaar at rest

| Layer | Control |
|---|---|
| Encryption | AES-256-GCM. The key is 32 random bytes, base64, supplied as `KYC_ENC_KEY` |
| Stored form | `aadhaar_enc = nonce ‖ ciphertext ‖ tag` in `VARBINARY(128)` — authenticated, so tampering is detectable |
| Uniqueness | `aadhaar_hash`, an HMAC fingerprint with a unique index. Duplicates are detected **without decrypting anything** |
| Display | `aadhaar_last4` only, rendered as `XXXX XXXX 1234` |
| Validation before encryption | 12 digits, first digit 2–9, valid Verhoeff check digit |

GCM is non-deterministic, which is correct but makes the ciphertext unsearchable — hence the
separate fingerprint. The key must live as long as the data: changing `KYC_ENC_KEY` on an
existing database makes previously stored Aadhaar numbers undecryptable, and the
application says so rather than failing obscurely.

### 5.2 Masking

| Field | Shown as |
|---|---|
| Mobile | `98XXXXXX10` |
| PAN | `XXXXXX234F` |
| Aadhaar | `XXXX XXXX 1234` |
| Email | Local part masked |

`PiiMasker` is applied in list views, detail views, CSV exports, PDFs **and** the
`ng_core_banking` record — the simulated core system never receives full KYC. A full reveal
is a deliberate, restricted, audited action.

### 5.3 Secrets

Read only from the environment: `DB_PASSWORD`, `KYC_ENC_KEY`,
`ADMIN_BOOTSTRAP_PASSWORD`, `DEMO_USER_PASSWORD`. `.env` is git-ignored;
`.env.example` documents the variables without values. No secret is written to a log, a
CSV or a PDF.

---

## 6. Input handling

Validation happens in two layers, both mandatory:

| Layer | Purpose |
|---|---|
| `ConsoleIO` | Usability — reject and re-ask immediately, per field, with a clear message; `cancel` abandons safely |
| Service | Correctness — the service is also called by the scheduler and by the REST layer, so it re-validates everything and never trusts its caller |

Strict parsing is a security property, not a nicety: a tenure of `12.5` is **refused**, not
truncated to 12, because silently changing a customer's input is how incorrect contracts get
written. The same applies to `12a`, `-12` and `abc` as an amount.

---

## 7. SQL safety

* Every statement is a `PreparedStatement`; parameters are bound, never interpolated.
* Reports come from `sql/reports.sql` with declared `@PARAMS`; optional filters use the
  `(? IS NULL OR col = ?)` idiom, so the same statement handles "filtered" and "all".
* Sort columns come from the `@SORT` whitelist mapping a request token to a fixed column
  expression. A token that is not in the map is rejected.
* `ArchitectureTest` fails the build if any persistence framework is introduced, keeping
  this surface small and reviewable.

---

## 8. File handling

| Control | Detail |
|---|---|
| Atomic writes | PDFs and CSVs are written to a temporary file in the target directory and then moved atomically, so a crash never leaves a half-written file |
| Transactional coupling | The Application Form is moved into place by a **post-commit** hook and deleted by a **post-rollback** hook, so a document row never points at a missing file and vice versa |
| Integrity | `application_document.sha256` and `size_bytes` record what was written |
| Download safety | By database id, or against a whitelisted name pattern such as `pending_reviews_yyyyMMdd.csv`; the resolved path is checked to be inside the configured directory |
| Location | Only under `LOS_DOCUMENTS_DIR` and `LOS_EXPORTS_DIR` |

---

## 9. Audit logging

| Property | Detail |
|---|---|
| Table | `audit_log`, append-only |
| Clock | `occurred_at` is the **real** clock, never the business date, so the security trail cannot be back-dated by moving the business date; `business_date` is recorded separately |
| Events | `LOGIN_SUCCESS`, `LOGIN_FAILURE`, `ACCOUNT_LOCKED`, `LOGOUT`, `PASSWORD_CHANGE`, `CONFIG_CHANGE`, `BUSINESS_DATE_CHANGE`, `SCHEDULE_CHANGE`, `USER_CHANGE`, `REPORT_EXPORT`, `KYC_REVEAL`, `FAULT_INJECTION`, `UTILITY_MANUAL_RUN`, `FILE_DOWNLOAD`, `VERIFICATION_RUN` |
| Content | The acting user, the target, a human description, and `SUCCESS` or `FAILURE`. Never a password, a full Aadhaar or a request body |
| Access | Administrators and auditors, through **A → 5 Audit log**, filterable by type, user and date |

`application_history` is the complementary business trail: one row per state change, naming
the real acting user — or `SYSTEM:CORE_DATA_PUSH` for the two system transitions.

---

## 10. Integrity under concurrency

Security here means "two users cannot produce an impossible state":

| Control | Protects |
|---|---|
| `SELECT … FOR UPDATE` plus a `version` guard | Lost updates and double decisions |
| `uk_disbursement_application` | Paying one application twice |
| `uk_disbursement_idempotency` | A retried request creating a second payout |
| `uk_application_active` on a generated column | Two active applications for one customer and product |
| `uk_alert_app_type` | Duplicate alerts on a re-run |
| `uk_core_application` | Double-booking in core banking |
| `GET_LOCK` + `ReentrantLock` | Two Overdue Review runs at once (the second is recorded as `SKIPPED`) |
| `FOR UPDATE SKIP LOCKED` | Two instances claiming the same core-push batch |

Tested directly: two threads disbursing the same application (exactly one succeeds), three
concurrent requests with one idempotency key (one disbursement, three identical receipts),
four concurrent overdue runs (one alert).

---

## 11. Demo-only features and the production profile

| Feature | Available in | Note |
|---|---|---|
| Demo users with a shared password | `LOS_PROFILE=demo` | Never created in `dev` or `prod` |
| Fault injection | demo | `FAULT_INJECTION_DISABLED` otherwise |
| Verification Center | demo | Runs on the isolated `los_verify` schema |
| Manual disbursement reference | demo | Exists only to show that a duplicate is rejected |
| `KYC_ENC_KEY` | **mandatory** in `prod` | In `dev` a development key is used **with a warning** |

---

## 12. Residual risks and limitations

| # | Limitation |
|---|---|
| L1 | Disbursement is simulated. There is no real payment rail, so no settlement or reversal security applies |
| L2 | `KYC_ENC_KEY` is a single symmetric key with no rotation mechanism. Rotating it requires re-encrypting the stored values |
| L3 | The audit log is append-only *by application convention*. A database superuser could still alter it; off-host log shipping would be required to prevent that |
| L4 | `audit_log.details` is capped at 2000 characters, so a very long reason is truncated |
| L5 | Demo seed customers hold only the last four Aadhaar digits, so a reveal reports "not on file" for them |
| L6 | Utility *scheduling* uses the real IST clock; moving the business date changes the logic inside a run, not when it fires |

Honest gap tracking for the whole product is in
[SELF_AUDIT.md](../../Mini%20Loan%20Origination%20System/docs/SELF_AUDIT.md).

Related: [11_ROLE_AND_PERMISSION_MATRIX.md](11_ROLE_AND_PERMISSION_MATRIX.md) · [13_ERROR_HANDLING_AND_LOGGING.md](13_ERROR_HANDLING_AND_LOGGING.md) · [17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md)
