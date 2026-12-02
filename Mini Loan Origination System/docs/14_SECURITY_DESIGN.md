# 14 — Security design

Threat model and controls for the web build. Sign-in, sessions and the role matrix are in
[11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md).

---

## 1. Threat model

| # | Threat | Control |
|---|---|---|
| T1 | Password guessing | BCrypt cost 12; lockout after 5 failures for 15 minutes, counted **atomically in SQL**; per-IP token-bucket rate limiting in front of sign-in |
| T2 | Account enumeration | Unknown user, wrong password, locked and disabled all return the same 401 with the same message in the same time; the real reason goes only to `audit_log` |
| T3 | Cross-site request forgery | `SameSite=Strict` session cookie **and** a CSRF token required on every state-changing request |
| T4 | Cross-site scripting | A CSP with no `unsafe-inline`; React escapes by default; nothing is inlined by the build (`assetsInlineLimit: 0`); fonts and assets are self-hosted so the CSP needs no exceptions |
| T5 | Clickjacking | `frame-ancestors 'none'` plus `X-Frame-Options: DENY` |
| T6 | Session theft | `HttpOnly` cookie unreadable by JavaScript; `Secure` in production; id rotated at sign-in; idle 15 min and absolute 8 h limits |
| T7 | A stale session acting after a role change | `SessionValidationFilter` re-checks the account, its roles and its password generation on **every** request |
| T8 | Privilege escalation | Authorisation enforced three times: URL rules, `@PreAuthorize`, service layer |
| T9 | Self-approval or collusion | Maker–checker on the **person**: four different people before money moves |
| T10 | Insider reading KYC in bulk | Aadhaar encrypted at rest; only the last four digits ever leave the server; a full reveal is restricted to credit officers and auditors and is audited |
| T11 | SQL injection | Every statement is a `PreparedStatement` with bound parameters; no concatenation anywhere, including reports; `ORDER BY` comes from a whitelist |
| T12 | Path traversal in a download | Files are resolved by id or against a whitelisted name pattern, and the resolved path is verified to be inside the configured directory |
| T13 | Secret leakage through the repository | Secrets only from the environment; `.env` git-ignored; no password hash or rule set seeded in SQL |
| T14 | Double payment on a retry | Unique keys on application, reference and idempotency key, plus a request hash |
| T15 | Tampering with the trail | `application_history` and `audit_log` are append-only and written inside the same transaction as the change they record |
| T16 | Money paid but not booked, or booked twice | Two-phase core push with a durable claim, an idempotent insert and a verification read before `EXIT`; reconciliation reports any residue |
| T17 | Information leakage in errors | RFC 7807 with a human message and a trace id; no SQL, no stack trace, `include-stacktrace: never`, `include-message: never` |
| T18 | Secrets or KYC in logs | Request bodies are never logged; KYC never logged; `no-console` is an ESLint error in the SPA |
| T19 | A vulnerable dependency | OWASP dependency check in CI, failing above CVSS 9 |
| T20 | Invalid data written directly to the database | Every service rule is also a `CHECK`, a `UNIQUE` key or a generated column |

---

## 2. Transport and headers

`SecurityConfig` sets, on every response:

| Header | Value | Protects against |
|---|---|---|
| `Content-Security-Policy` | `default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'self'; form-action 'self'; frame-ancestors 'none'` | XSS, injected resources, framing |
| `Strict-Transport-Security` | `max-age=31536000; includeSubDomains` | Protocol downgrade (sent on HTTPS) |
| `X-Content-Type-Options` | `nosniff` | MIME confusion |
| `Referrer-Policy` | `strict-origin-when-cross-origin` | URL leakage |
| `X-Frame-Options` | `DENY` | Clickjacking, for older browsers |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=(), payment=()` | Unwanted device access |

No `unsafe-inline` anywhere. That is only possible because the fonts are self-hosted
(`@fontsource`), no stock UI kit injects styles, and Vite is configured with
`assetsInlineLimit: 0` so nothing ends up inline — a CSP decision made in the build
configuration rather than patched afterwards.

Swagger UI ships inline styles, so a **separate, slightly relaxed** policy (`CSP_DOCS`,
with `style-src 'unsafe-inline'`) is applied by `DocsCspFilter` to `/swagger-ui/**` only —
and only outside production, where the docs are disabled entirely.

---

## 3. CSRF

| Element | Detail |
|---|---|
| Cookie | `XSRF-TOKEN`, readable by JavaScript, `SameSite=Strict`, `Secure` in production |
| Header | `X-XSRF-TOKEN` on every state-changing request |
| Handler | `SpaCsrfTokenRequestHandler`: BREACH-protected (XOR) when rendered, the raw token accepted from the header |
| Always present | `CsrfCookieFilter` forces the deferred token to materialise |
| Failure | **403 `CSRF_REJECTED`** — *Security token missing or expired. Reload the page and try again.* |

`SameSite=Strict` is the first line of defence; the token is the second, for the cases where
`SameSite` is not honoured.

---

## 4. Authentication and session controls

Summarised here; detail in
[11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md).

| Control | Value |
|---|---|
| Hash | BCrypt cost 12 |
| Policy | 10–72 characters, upper, lower, digit, symbol, not containing the user code |
| Forced change | First sign-in and after an administrative reset |
| Lockout | 5 failures → 15 minutes, counted atomically |
| Rate limiting | Per-IP token bucket |
| Cookie | `LOS_SESSION`, `HttpOnly`, `SameSite=Strict`, `Secure` in production |
| Fixation | Session id rotated at sign-in |
| Idle | 15 minutes, with a UI warning at 13 |
| Absolute | 8 hours |
| Revocation | Immediate on disable, role change or password reset |
| Unauthenticated API call | 401 `problem+json`, never a redirect |

---

## 5. Authorisation, three times over

| Layer | Mechanism | Evaluated |
|---|---|---|
| URL | `SecurityConfig.authorizeHttpRequests` | Before the request body is parsed |
| Method | `@PreAuthorize` on the controller | Before the controller body runs |
| Service | `Access.requireAny` plus the three maker–checker checks | Inside the transaction, with the application loaded |

Only the service layer can evaluate maker–checker, because only it has the application and
therefore knows who created, reviewed and credit-approved it. The UI's role-filtered
navigation and `allowedActions`-driven buttons are usability, not security.

---

## 6. Data protection

### 6.1 Aadhaar at rest

| Layer | Control |
|---|---|
| Encryption | AES-256-GCM; the key is 32 random bytes, base64, from `KYC_ENC_KEY` |
| Stored form | `aadhaar_enc = nonce ‖ ciphertext ‖ tag` in `VARBINARY(128)` — authenticated, so tampering is detectable |
| Uniqueness | `aadhaar_hash`, an HMAC fingerprint with a unique index: duplicates detected **without decrypting** |
| Display | `aadhaar_last4` only, as `XXXX XXXX 1234` |
| Validation | 12 digits, first digit 2–9, Verhoeff check digit — before encryption |

`KYC_ENC_KEY` is **mandatory** in the production profile; in `dev` a development key is used
with a warning. The key must live as long as the data: there is no rotation mechanism, and
changing it makes previously stored values undecryptable.

### 6.2 Masking

| Field | Shown as |
|---|---|
| Mobile | `98XXXXXX10` |
| PAN | `XXXXXX234F` |
| Aadhaar | `XXXX XXXX 1234` |
| Email | Local part masked |

Masking is applied in API responses, lists, CSV, XLSX, PDFs **and** the `ng_core_banking`
record — the simulated core system never receives full KYC. A reveal is a separate, audited
endpoint. Full PAN and Aadhaar are never round-tripped to the browser on an edit: blank
means "keep the stored value".

### 6.3 Secrets

Read only from the environment: `DB_PASSWORD`, `KYC_ENC_KEY`,
`ADMIN_BOOTSTRAP_PASSWORD`, `DEMO_USER_PASSWORD`. `.env` is git-ignored and
`.env.example` carries no values. No secret appears in a log, a CSV, a PDF or an API
response.

---

## 7. Input validation

Three layers, all mandatory:

| Layer | Purpose | Failure |
|---|---|---|
| Zod in the SPA | Immediate feedback, before a request is made | Inline on the field |
| Bean Validation on the DTO records | The API contract | 400 `VALIDATION_FAILED` with `errors[]` |
| Service | Authoritative — the service is also called by the console and the scheduler | 400 or 422 with a specific code |

Strict parsing is itself a security property: a JSON tenure of `12.5` is a **400**, never
truncated — asserted by `WebSecurityTest#fractionalTenureIs400NotTruncated`. The same
applies to `12a`, `-12` and a non-numeric amount.

`server.servlet.multipart.enabled: false` — there is no upload in this product, so the
surface is removed rather than merely unused.

---

## 8. SQL safety

* Every statement is a `PreparedStatement` with bound parameters. No string concatenation
  into SQL anywhere.
* Reports come from `sql/reports.sql` with declared `@PARAMS`; optional filters use
  `(? IS NULL OR col = ?)` and bind twice, so one statement serves "filtered" and "all"
  with no string building.
* Sort tokens map to fixed column expressions through the `@SORT` whitelist; an unknown
  token is rejected.
* `ArchitectureTest` fails the build if a persistence framework is introduced, which keeps
  this surface small and reviewable.

---

## 9. File handling

| Control | Detail |
|---|---|
| Atomic writes | PDFs and CSVs are written to a temporary file in the target directory and moved atomically |
| Transactional coupling | The Application Form is moved into place by a **post-commit** hook and deleted by a **post-rollback** hook |
| Integrity | `application_document.sha256` and `size_bytes` record what was written |
| Download by id | Documents are served by database id, never by a client-supplied path |
| Download by name | Utility exports are matched against a whitelisted pattern such as `pending_reviews_yyyyMMdd.csv`; the resolved path is verified to be inside the configured directory |
| Audited | Every download writes a `FILE_DOWNLOAD` audit row |

`GET /api/v1/utilities/exports/..%2F..%2Fpom.xml` is a 4xx, asserted by
`WebSecurityTest#exportPathTraversalIsRejected`.

---

## 10. Audit logging

| Property | Detail |
|---|---|
| Table | `audit_log`, append-only |
| Clock | `occurred_at` is the **real** clock, so moving the business date cannot back-date the security trail; `business_date` is stored alongside |
| Context | The acting user, the client IP, the user agent, the target, and `SUCCESS` or `FAILURE` |
| Events | `LOGIN_SUCCESS`, `LOGIN_FAILURE`, `ACCOUNT_LOCKED`, `LOGOUT`, `PASSWORD_CHANGE`, `CONFIG_CHANGE`, `BUSINESS_DATE_CHANGE`, `SCHEDULE_CHANGE`, `USER_CHANGE`, `REPORT_EXPORT`, `KYC_REVEAL`, `FAULT_INJECTION`, `UTILITY_MANUAL_RUN`, `FILE_DOWNLOAD`, `VERIFICATION_RUN` |
| Never contains | A password, a full Aadhaar, or a request body |
| Access | `ADMIN` and `AUDITOR`, through `GET /api/v1/admin/audit-log` and the Audit log screen |

`application_history` is the complementary business trail: one row per state change, naming
the real actor — or `SYSTEM:CORE_DATA_PUSH` for the two system transitions.

---

## 11. Integrity under concurrency

| Control | Protects |
|---|---|
| `SELECT … FOR UPDATE` plus a `version` guard | Lost updates, double decisions |
| `uk_disbursement_application` | Paying one application twice |
| `uk_disbursement_idempotency` + a request hash | A retry creating a second payout, or a key reused for a different payment |
| `uk_application_active` on a generated column | Two active applications per customer and product |
| `uk_alert_app_type` | Duplicate alerts on a re-run |
| `uk_core_application` | Double-booking in core banking |
| `GET_LOCK` + `ReentrantLock` | Two Overdue Review runs (the second is recorded as `SKIPPED`) |
| `FOR UPDATE SKIP LOCKED` | Two instances claiming the same core-push batch |

Tested directly: two threads disbursing the same application (exactly one succeeds), three
concurrent requests with one idempotency key (one disbursement, three identical receipts),
four concurrent overdue runs (one alert).

---

## 12. Error handling as a security control

| Rule | Why |
|---|---|
| `server.error.include-stacktrace: never`, `include-message: never` | No internal detail reaches a client |
| Every error through `GlobalExceptionHandler` (`problemdetails.enabled: false`) | One shape, so nothing leaks through a framework default page |
| A `DataAccessException` is logged in full and reported as *A database error occurred. Nothing was saved. Quote the trace id to support.* | Operable without disclosing SQL |
| A trace id on every response and in every log line | Support can correlate without the user pasting internals |
| 401 as `problem+json`, never a redirect | A redirect would corrupt a `fetch` and could leak to a login page on another origin |

---

## 13. Dependency and supply chain

| Control | Detail |
|---|---|
| OWASP dependency check | `dependency-check-maven` in CI, failing above CVSS 9 |
| Pinned versions | Every front-end dependency is pinned exactly in `package.json`, with `package-lock.json` committed; `npm ci` is used everywhere |
| No CDN | Fonts, icons and scripts are all bundled, so there is no third-party origin at runtime |
| Lint gate | `npm run lint --max-warnings 0`, `no-console: error` |

---

## 14. Profiles and demo-only features

| Feature | Available in | Note |
|---|---|---|
| Demo users with a shared password | `demo` | Never created in `dev` or `prod` |
| Showing demo credentials on the sign-in page | `demo`, and only with `LOS_SHOW_DEMO_CREDENTIALS=true` | Never enable outside a demonstration |
| Fault injection | `demo` | `FAULT_INJECTION_DISABLED` otherwise |
| Verification Center | `demo` | Isolated `los_verify` schema |
| Manual disbursement reference | `demo` | Exists only to show a duplicate being rejected |
| Swagger UI, `/v3/api-docs` | `dev`, `demo` | **Disabled** in `prod` |
| Session cookie `Secure` | `prod` | — |
| `KYC_ENC_KEY` | **mandatory** in `prod` | A dev key with a warning otherwise |
| Logs | ECS structured JSON in `prod` | Plain text otherwise |

---

## 15. Residual risks and limitations

| # | Limitation |
|---|---|
| L1 | Disbursement is simulated: no settlement or reversal security applies |
| L2 | `KYC_ENC_KEY` is a single symmetric key with no rotation mechanism |
| L3 | The audit log is append-only *by application convention*; a database superuser could still alter it. Off-host log shipping would be required to prevent that |
| L4 | `audit_log.details` is capped at 2000 characters, so a very long reason is truncated |
| L5 | TLS is terminated by a reverse proxy, which is outside this application's control; HSTS is only sent on HTTPS |
| L6 | Session storage is in-memory, so scaling out needs a shared session store |
| L7 | axe and Lighthouse were not run; contrast was chosen by computed ratio rather than measured in a browser |
| L8 | The OWASP dependency check is configured in CI but has not been executed locally |

Gap tracking for the whole product, written honestly, is in [SELF_AUDIT.md](SELF_AUDIT.md).

---

## 16. What is tested

| Test | Asserts |
|---|---|
| `WebSecurityTest#securityHeaders` | CSP with `frame-ancestors 'none'`, nosniff, `DENY`, `X-Trace-Id` |
| `WebSecurityTest#postWithoutCsrfIsRejected` | 403 `CSRF_REJECTED` |
| `WebSecurityTest#roleMatrix` | Fourteen role / endpoint combinations |
| `WebSecurityTest#makerCannotReviewOwnApplication` | 403 `MAKER_CHECKER_VIOLATION` |
| `WebSecurityTest#exportPathTraversalIsRejected` | Only whitelisted names are served |
| `WebSecurityTest#fractionalTenureIs400NotTruncated` | Strict parsing |
| `ReportsAndAdminIntegrationTest#customerSearchAndKyc` | Ciphertext in the database; reveal allowed for an auditor, refused for a loan officer, audited either way |
| `ReportsAndAdminIntegrationTest#usersAndLockout` | Lockout and forced password change |
| `SessionSecurityIntegrationTest` | Revocation on disable, role change and reset; idle and absolute limits |
| `ScenarioIntegrationTest#makerChecker` | The three maker–checker rules |

Related: [11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md) · [15_ERROR_HANDLING.md](15_ERROR_HANDLING.md) · [20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md)
