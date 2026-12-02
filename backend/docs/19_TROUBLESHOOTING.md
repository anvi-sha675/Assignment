# 19 — Troubleshooting

Symptoms, causes and fixes. Error codes are catalogued in
[13_ERROR_HANDLING_AND_LOGGING.md](13_ERROR_HANDLING_AND_LOGGING.md).

---

## 1. Build and startup

| Symptom | Cause | Fix |
|---|---|---|
| `UnsupportedClassVersionError … class file version 65.0` | The running JVM is older than 21 | Install JDK 21 and make sure `java -version` agrees in **this** terminal: `$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-21"; $env:Path="$env:JAVA_HOME\bin;$env:Path"` |
| Maven cannot find the parent POM | Maven was run from the repository root | Run it from `backend/` |
| `Unable to rename … sanchay-los-console.jar` | A running console holds the jar open on Windows | Exit the console (`0`) and build again |
| `Could not find a valid Docker environment` during tests | The tests fell back to Testcontainers because `LOS_TEST_DB_*` was not set | Set `LOS_TEST_DB_URL`, `LOS_TEST_DB_USER` and `LOS_TEST_DB_PASSWORD` to a local MySQL — see [14_TEST_STRATEGY.md](14_TEST_STRATEGY.md) §5 |
| `Check constraint … is violated` while migrating | MySQL older than 8.0.16 | Upgrade. Below that version `CHECK` constraints are parsed and ignored, so the schema and the application disagree |
| `MySQL is not reachable` from the run script | The server is down, or the URL, user or password is wrong | Start MySQL (`docker start los-mysql` if containerised) and check `DB_URL`, `DB_USER`, `DB_PASSWORD` in `.env` |
| `Access denied for user` | Wrong password, or the user has no grant on this schema | Re-check the grants from [16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md) §2 |
| `Unknown database 'los'` | The schema was never created | Create it; Flyway creates tables, not the database itself |
| It says `profile dev` when you expected `demo` | `.env` was not read, or `LOS_PROFILE` is missing | Start through `scripts\windows\run-console.ps1`. `java -jar` alone does **not** read `.env` |
| No demo data in the demo profile | `V3` only runs on a database where it has not run before | Use a fresh database, or create the records by hand |
| Flyway reports a checksum mismatch | An already-applied migration file was edited | Never edit an applied migration. Restore the original file, or repair `flyway_schema_history` on a disposable database |

---

## 2. Sign-in

| Symptom | Cause | Fix |
|---|---|---|
| Nobody can sign in on a fresh database | No users exist and `ADMIN_BOOTSTRAP_PASSWORD` was not set | Set it (10+ characters with upper case, lower case, a digit and a symbol) and restart |
| *Sign-in failed. Check your user code and password.* and you are sure the password is right | The account may be locked or disabled — the message is deliberately identical for all four cases | Ask an administrator to check `A` → `1` List users, or read `audit_log` for the real reason |
| `Too many failed sign-in attempts. Exiting.` | Five consecutive failures | Wait fifteen minutes, or have an administrator run `A` → `4` Reset password |
| Still refused immediately after a reset | A reset forces a password change | Sign in with the temporary password and set a new one |
| The demo password stopped working | Demo users are created only when missing, so they kept their original password; changing `DEMO_USER_PASSWORD` later has no effect | Reset the user as `ADMIN`, or start from an empty database |
| *You must change your password before continuing.* | `must_change_password` is set — new or reset account | Enter a new password twice: 10+ characters with upper case, lower case, a digit and a symbol, not containing your user code |
| The session ends in the middle of work | Idle longer than `LOS_SESSION_IDLE_MINUTES` (15), or the session is older than `LOS_SESSION_MAX_HOURS` (8), or an administrator changed your account | Sign in again. The reason is in the `LOGOUT` audit row |

---

## 3. Customers and applications

| Symptom / message | Meaning | What to do |
|---|---|---|
| `[DUPLICATE_MOBILE] … already belongs to C-000001 (Aarav Sharma)` | The mobile number is taken | Use the existing customer, or correct the number |
| `[DUPLICATE_PAN]`, `[DUPLICATE_AADHAAR]` | The identifier is taken | As above |
| *Must be 10 digits starting 6-9* | Indian mobile numbering | — |
| *Aadhaar checksum failed* | The number failed the Verhoeff check digit, or starts with 0 or 1 | A made-up twelve-digit number usually fails. Valid dummy values: `345678901238`, `456789012341`, `234567890124` — each usable for one customer only |
| *Date of birth must be before the business date* | A future or same-day date of birth | — |
| `[ACTIVE_APPLICATION_EXISTS] … already has an active PERSONAL application …` | One active application per customer per product (`DRAFT`, `UNDER_REVIEW`, `APPROVED`) | Finish or reject the existing one. A rejection releases the slot immediately |
| A draft cannot be edited | It is no longer `DRAFT` | Only drafts are editable; the guarded update refuses anything else |
| Tenure `12.5` is refused | Whole months only, never truncated | Enter `12` or `13` |
| `abc` as an amount is refused | Not a number | `100000` and `1,00,000` are both accepted |
| `[FORBIDDEN_ROLE] This action requires the role Loan Officer` | Any role may open a menu; the action checks the role | Switch user with `S` |

---

## 4. Review, credit approval, disbursement

| Symptom / message | Meaning | What to do |
|---|---|---|
| `[MAKER_CHECKER_VIOLATION] … you created or submitted … so a different user must review it` | Four different people are required | Have a different user act. Holding two roles does not help — the check is on the person |
| *A rejection reason of at least 10 characters is required (got 2)* | Reasons are recorded in the history and must be meaningful | Write a real reason |
| `[CREDIT_APPROVAL_PENDING]` on disbursement | Credit approval has not been given | Have a credit officer run `4` → `1` first |
| `[CREDIT_ALREADY_APPROVED]` | Credit approval submitted twice | Nothing to do; the form already exists |
| `[ALREADY_DISBURSED]` | A second payout was attempted | An application can be paid exactly once |
| *Confirmation did not match; nothing was disbursed.* | The typed last four digits of the application number were wrong | Re-read the number and retry. Nothing was changed |
| `[DUPLICATE_REFERENCE]` | A manual reference collided | Press Enter to let the system generate one. Manual references are accepted only in the demo profile |
| `[INVALID_STATE_TRANSITION] … is not allowed. Allowed from X: …` | The state machine forbids the move | Follow the stages in order. See [09_LOAN_LIFECYCLE.md](09_LOAN_LIFECYCLE.md) |
| `[CONCURRENT_MODIFICATION]` | Someone else changed the row first | Reload the record and retry |
| The Application Form PDF is missing | Credit approval has not happened, or `LOS_DOCUMENTS_DIR` is not writable | Check the directory permissions and `application_document` |

---

## 5. Utilities and core banking

| Symptom | Cause | Fix |
|---|---|---|
| Overdue Review never runs | The instance was started with `--no-utilities`, or `LOS_UTILITIES_ENABLED=false` | Run one instance with the utilities enabled |
| A run is recorded as `SKIPPED` | Another run held the in-JVM lock or MySQL `GET_LOCK` | Expected behaviour; it prevents duplicate alerts |
| The second overdue run created `0 new alert(s)` | One alert per application per type (`uk_alert_app_type`) | Expected |
| No alerts at all | Nothing has waited **more than** the threshold | 2 days is "due today", 3 days is overdue. Move the business date forward with `8` → `1` to demonstrate it |
| A disbursed loan stays `DISBURSED` | The core push has not run, or it is failing | `7` → `2` Run CoreDataPush now; check `core_push_last_error` and `core_push_attempts` |
| An application sits in `CORE_BANKING_PUSH` | Claimed, and the push is retrying with backoff `min(15 s × 2^attempts, 300 s)` | Read `core_push_last_error`. It will be retried automatically; nothing is lost |
| Reconciliation reports **missing** records | Disbursed but not yet booked | Normal for a few seconds. Persistent means the push is failing |
| Reconciliation reports **duplicates** | Impossible through the application (`uk_core_application`) | Investigate direct SQL access to the database |
| Reconciliation reports an **amount mismatch** | The core row does not match the disbursement | Investigate; the push verifies the row before `EXIT`, so this should not occur through the application |
| A schedule change has no effect | It takes effect immediately on the instance that owns the scheduler | Change it on that instance, or check `7` Utilities for the next-run time |

---

## 6. Reports and exports

| Symptom | Cause | Fix |
|---|---|---|
| A report returns no rows | The filters are too narrow, or the business date is outside the range | Leave filters blank for "all" |
| The CSV shows `â‚¹` or mojibake in Excel | The file is written with a UTF-8 BOM precisely to avoid this | Open the file directly rather than pasting its contents; check that nothing re-encoded it in between |
| Amounts look wrong in the CSV | The CSV carries Indian-formatted **strings** by design; XLSX carries numbers | Export XLSX if you need to compute on the values |
| *Cannot sort by that column* | Sort columns come from the report's `@SORT` whitelist | Use one of the listed columns |
| The export file is not written | `LOS_EXPORTS_DIR` is not writable | Fix the permissions; the path is printed on success |

---

## 7. Verification scenarios and the demo menu

| Symptom | Cause | Fix |
|---|---|---|
| Menu `9` is missing or refuses | Demo features exist only when `LOS_PROFILE=demo` | Set the profile, or accept that this is correct in `dev`/`prod` |
| The verification runner reports access denied | `los_verify` does not exist, or the user has no grant on it | Create it and `GRANT ALL`; see [16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md) §2 |
| `[FAULT_INJECTION_DISABLED]` | Fault injection is demo-only | Expected outside the demo profile |
| A scenario fails | A genuine defect, or an environment problem (wrong MySQL version, wrong time zone) | Check the MySQL version and that the session time zone is Asia/Kolkata, then read the scenario's own message |
| `VERIFY_DB_URL` points at `los` | Misconfiguration — **the verification schema is reset on every run** | Fix it immediately. Never point it at a database that matters |

---

## 8. Display and terminal

| Symptom | Cause | Fix |
|---|---|---|
| Escape sequences like `[33m` in the output | The terminal does not interpret ANSI codes, or output is being piped | Start with `--no-color` |
| Box-drawing characters appear as `?` | The code page is not UTF-8 | On Windows: `chcp 65001`, and use a font with box-drawing glyphs |
| The password is echoed | The console is not attached to a real terminal (an IDE console or a pipe) | Run it in a real terminal window |
| Rupee amounts appear as `?` | Font or code page | As above |

---

## 9. Diagnostic queries

```sql
-- Which migrations were applied?
SELECT version, description, success, installed_on FROM flyway_schema_history ORDER BY installed_rank;

-- Current rule version per product
SELECT product, version_no, annual_interest_rate, max_foir_percent, changed_by, change_reason
  FROM product_config p
 WHERE version_no = (SELECT MAX(version_no) FROM product_config WHERE product = p.product);

-- The business date and the schedule
SELECT param_key, param_value, updated_by, updated_at FROM system_parameter;

-- One application's whole timeline
SELECT action, old_status, new_status, performed_by, performed_at, remarks
  FROM application_history h JOIN loan_application a USING (application_id)
 WHERE a.application_number = 'PL/BR001/2026/000006'
 ORDER BY performed_at;

-- Anything stuck mid-push
SELECT application_number, status, core_push_attempts, core_push_next_attempt_at, core_push_last_error
  FROM loan_application WHERE status IN ('DISBURSED', 'CORE_BANKING_PUSH');

-- Disbursed but not booked
SELECT a.application_number, d.reference, d.amount
  FROM disbursement d JOIN loan_application a USING (application_id)
 WHERE NOT EXISTS (SELECT 1 FROM ng_core_banking c WHERE c.application_id = d.application_id);

-- Utility runs, most recent first
SELECT utility_name, trigger_type, result, applications_processed, alerts_created, started_at, error_message
  FROM utility_run ORDER BY started_at DESC LIMIT 20;

-- Recent security events
SELECT event_type, user_code, target, outcome, occurred_at
  FROM audit_log ORDER BY occurred_at DESC LIMIT 50;

-- Locked or disabled accounts
SELECT user_code, active, must_change_password, failed_attempts, locked_until FROM app_user;
```

The application log is `${LOS_LOG_DIR:-./data/logs}/console.log`. Startup, migrations,
utility cycles and unexpected exceptions are there; business and security events are in the
two database trails, not the log file.

---

## 10. Starting over with fresh data

> This **deletes all data**. Only do it on a demonstration or development database.

```sql
DROP DATABASE los; CREATE DATABASE los CHARACTER SET utf8mb4;
```

Or, with the Docker container: `docker rm -f los-mysql` and re-create it as in
[16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md) §2.1. Flyway rebuilds the
schema and, in the demo profile, the demo data and users on the next start.

Delete `data/documents` and `data/exports` as well if you want a genuinely clean slate —
otherwise old PDFs remain on disk with no database row pointing at them.

Related: [13_ERROR_HANDLING_AND_LOGGING.md](13_ERROR_HANDLING_AND_LOGGING.md) · [16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md) · [17_CONFIGURATION_GUIDE.md](17_CONFIGURATION_GUIDE.md)
