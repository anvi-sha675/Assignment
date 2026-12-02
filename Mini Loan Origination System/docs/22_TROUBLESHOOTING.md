# 22 — Troubleshooting

Symptoms, causes and fixes for the web build. Error codes are catalogued in
[15_ERROR_HANDLING.md](15_ERROR_HANDLING.md).

---

## 1. Build

| Symptom | Cause | Fix |
|---|---|---|
| `UnsupportedClassVersionError … class file version 65.0` | The running JVM is older than 21 | Install JDK 21 and make sure `java -version` agrees in **this** terminal: `$env:JAVA_HOME="C:\Program Files\Eclipse Adoptium\jdk-21"; $env:Path="$env:JAVA_HOME\bin;$env:Path"` |
| Maven cannot find the parent POM | Maven was run from the project root | Run it from `backend/` |
| The front end is not in the jar | Built without `-Pweb` | `.\mvnw.cmd -Pweb clean package -DskipTests` |
| The app starts and the API works, but **every page is blank or 404** and no CSS loads | A `package` run reused the empty `loan-frontend` jar left behind by an earlier `-DskipFrontend=true` build. The fat jar then contains no `static/` content and nothing warns you | Rebuild with **`clean`**: `.\mvnw.cmd -Pweb clean package`. Verify with `jar tf loan-web/target/sanchay-los.jar` — `BOOT-INF/lib/loan-frontend-1.0.0.jar` should be ~1.3 MB, not ~2 KB |
| `Some chunks are larger than 900 kB after minification` | Informational Vite warning; the limit is set deliberately low in `vite.config.ts` and the bundle is ~962 kB | Nothing to fix — the build succeeded |
| `npm warn deprecated recharts@2.15.0` / `eslint@9.17.0` during `npm ci` | Upstream deprecation notices for pinned versions | Nothing to fix; both work. Only relevant if you choose to upgrade |
| The front-end build fails inside Maven | A stale `node_modules` or lockfile mismatch | Delete `frontend/node_modules`, then rebuild. `-DskipFrontend=true` skips it when only the server changed |
| `'vite' is not recognized` | `npm ci` has not been run in `frontend/` | Run it |
| `Unable to rename … .jar` | A running application or console holds the jar open on Windows | Stop it and build again |
| `EBUSY` from the Vite dev server | It tried to watch Maven output | Already excluded in `vite.config.ts`; make sure you are on the committed config |
| `Could not find a valid Docker environment` during tests | The tests fell back to Testcontainers because `LOS_TEST_DB_*` was not set | Set `LOS_TEST_DB_URL`, `LOS_TEST_DB_USER` and `LOS_TEST_DB_PASSWORD` — [16_TEST_STRATEGY.md](16_TEST_STRATEGY.md) §6 |

---

## 2. Startup

| Symptom | Cause | Fix |
|---|---|---|
| `Check constraint … is violated` while migrating | MySQL older than 8.0.16 | Upgrade. Below that, `CHECK` constraints are parsed and ignored, so the schema and the application disagree |
| `Access denied for user` / `Unknown database 'los'` | Wrong credentials, or the schema was never created | Create the schema and grants — [19_INSTALLATION_AND_SETUP.md](19_INSTALLATION_AND_SETUP.md) §2. Flyway creates tables, not the database |
| `Port 8080 already in use` | Something else has the port | Set `PORT`; for front-end development set `BACKEND_PORT` to match |
| `profile dev` when you expected `demo` | `.env` was not read, or only one of the two profile variables is set | Start through `run-backend.ps1`; set **both** `SPRING_PROFILES_ACTIVE` and `LOS_PROFILE`. `java -jar` alone does **not** read `.env` |
| No demo data in the demo profile | `V3` runs only on a database where it has not run before | Use a fresh database, or create the records by hand |
| Flyway checksum mismatch | An already-applied migration file was edited | Never edit an applied migration. Restore the original, or repair `flyway_schema_history` on a disposable database |
| *KYC encryption key not configured* as a warning | No `KYC_ENC_KEY` in `dev`/`demo`; a development key is in use | Set a real key for anything that matters. In `prod` the application refuses to start without it |
| Startup succeeds but `/actuator/health` is `DOWN` | The database went away, or a utility thread failed | Read the log; check MySQL and the run log |

---

## 3. Sign-in and sessions

| Symptom | Cause | Fix |
|---|---|---|
| Nobody can sign in on a fresh database | No users exist and `ADMIN_BOOTSTRAP_PASSWORD` was not set | Set it (10+ characters, upper, lower, digit, symbol) and restart |
| Sign-in fails and you are sure the password is right | The account may be locked or disabled — the message is deliberately identical for all four cases | Check Administration → Users, or the audit log for the real reason |
| Locked out | Five consecutive failures | Wait fifteen minutes, or have an administrator reset the password |
| Still refused right after a reset | A reset forces a password change | Sign in with the temporary password and set a new one |
| The demo password stopped working | Demo users are created only when missing, so they kept their original password; changing `DEMO_USER_PASSWORD` later has no effect | Reset the user as `ADMIN`, or start from an empty database |
| Signed out in the middle of work | Idle beyond `LOS_SESSION_IDLE_MINUTES` (15), the session older than `LOS_SESSION_MAX_HOURS` (8), or an administrator changed your account | Sign in again. The reason is in the `LOGOUT` audit row |
| *Security token missing or expired. Reload the page* | The CSRF cookie expired with the session | Reload |
| 403 `CSRF_REJECTED` from a script | `X-XSRF-TOKEN` was not sent | Fetch `/api/v1/auth/csrf` and send the cookie value as that header on every non-`GET` — [09_API_DOCUMENTATION.md](09_API_DOCUMENTATION.md) §12 |
| Sign-in works in the built jar but fails with `npm run dev` | The backend is not running, or `BACKEND_PORT` points at the wrong port | Start the backend; check the proxy target |
| Users are logged out whenever the load balancer moves them | Session storage is in-memory | Pin sessions at the load balancer, or add a shared session store |

---

## 4. Customers and applications

| Message | Meaning | What to do |
|---|---|---|
| A duplicate card naming an existing customer | `DUPLICATE_MOBILE`, `DUPLICATE_PAN` or `DUPLICATE_AADHAAR` | Use that customer — the card links to them — or correct the value |
| *Mobile must be exactly 10 digits and start with 6-9* | Indian mobile numbering | — |
| An Aadhaar checksum failure | Verhoeff check digit, or a first digit of 0 or 1 | A made-up twelve-digit number usually fails. Valid dummy values: `345678901238`, `456789012341`, `234567890124` — one customer each |
| *Date of birth must be before the business date* | A future or same-day date of birth | — |
| `ACTIVE_APPLICATION_EXISTS` | One active application per customer per product (`DRAFT`, `UNDER_REVIEW`, `APPROVED`) | Finish or reject the existing one. A rejection frees the slot immediately |
| A draft cannot be edited | It is no longer `DRAFT` | Only drafts are editable |
| 400 naming `tenureMonths` | Whole months only — `12.5` is refused, never truncated | Send `12` or `13` |
| `CONCURRENT_MODIFICATION` | Somebody else changed the record first | Reload and retry; nothing was lost |
| A reveal says the Aadhaar is *not on file* | A **seeded demo** customer: only the last four digits are stored | Expected. Customers created through the application are fully encrypted |

---

## 5. Decisions and disbursement

| Message | Meaning | What to do |
|---|---|---|
| *Maker-checker: you created or submitted …* | Four different people are required | Have a different user act. Holding two roles does not help — the check is on the person |
| *A rejection reason of at least 10 characters is required* | Reasons go into the history and must be meaningful | Write a real reason |
| `CREDIT_APPROVAL_PENDING` | Disbursement before credit approval | Have a credit officer approve first |
| `CREDIT_ALREADY_APPROVED` (409) | Credit approval submitted twice | Nothing to do; the form already exists |
| `ALREADY_DISBURSED` | A second payout was attempted | An application can be paid exactly once |
| The confirmation was refused | The typed last four digits were wrong | Nothing was disbursed. Re-read the number and retry |
| `DUPLICATE_REFERENCE` | A manual reference collided | Let the system generate it. Manual references are accepted only in the demo profile |
| `IDEMPOTENCY_KEY_REUSED` | The same key with a different request body | Use a fresh key for a different payment |
| `INVALID_STATE_TRANSITION` (409) | The state machine forbids the move; the message lists the allowed targets | Follow the stages in order — [12_LOAN_WORKFLOW.md](12_LOAN_WORKFLOW.md) |
| The Application Form is missing | Credit approval has not happened, or `LOS_DOCUMENTS_DIR` is not writable | Check the directory permissions and the `application_document` row |
| A button is disabled with a reason | `allowedActions` says you may not do it | Expected; the server would refuse the request too |

---

## 6. Utilities and core banking

| Symptom | Cause | Fix |
|---|---|---|
| Overdue Review never runs | `LOS_UTILITIES_ENABLED=false`, or this instance is not the one running them | Enable it on exactly one instance |
| A run is recorded as `SKIPPED` | Another run held the in-JVM lock or MySQL `GET_LOCK` | Expected; it prevents duplicate alerts |
| The second overdue run created `0 new alerts` | One alert per application per type | Expected |
| No alerts at all | Nothing has waited **more than** the threshold | 2 days is "due today", 3 is overdue. Move the business date forward to demonstrate it |
| A disbursed loan stays `DISBURSED` | The core push has not run, or is failing | Utilities → Run CoreDataPush now; check `core_push_last_error` |
| An application sits in `CORE_BANKING_PUSH` | Claimed, and retrying with backoff `min(15 s × 2^attempts, 300 s)` | Read `core_push_last_error`. It retries automatically; nothing is lost |
| Reconciliation reports **missing** records | Disbursed but not yet booked | Normal for a few seconds. Persistent means the push is failing |
| Reconciliation reports **duplicates** | Impossible through the application (`uk_core_application`) | Investigate direct SQL access |
| An **amount mismatch** | The core row does not match the disbursement | Investigate; the push verifies before `EXIT`, so this should not happen through the application |
| A schedule change has no effect | It applies to the instance that owns the scheduler | Change it there; check the next-run time on Utilities |
| `los.corepush.pending` keeps climbing | The push is failing or disabled | As above |

---

## 7. Reports and exports

| Symptom | Cause | Fix |
|---|---|---|
| A report returns no rows | Filters too narrow, or the business date is outside the range | Clear the filters |
| `â‚¹` or mojibake in Excel | The CSV carries a UTF-8 BOM precisely to avoid this | Open the file directly rather than pasting its contents |
| Amounts look like text in Excel | CSV carries Indian-formatted **strings** by design | Export **Excel (XLSX)** — it carries real numbers with an Indian number format |
| *Cannot sort by that column* | Sort tokens come from the report's `@SORT` whitelist | Use one of the offered columns |
| The export does not download | `LOS_EXPORTS_DIR` is not writable, or the browser blocked it | Check permissions and the browser's download settings |
| A pending-reviews download 404s | Only whitelisted names are served | Use the link on the Utilities screen |

---

## 8. Browser-side

| Symptom | Cause | Fix |
|---|---|---|
| A blank page after deployment | A stale `index.html` from a proxy cache | `index.html` is not cached by the application; check for a caching proxy. Hard-refresh once |
| A client-side route 404s on refresh | Something other than the application is serving `/` | `SpaForwardFilter` handles this inside the jar; do not add proxy rewrites that bypass it |
| CSP violations in the console | Something is trying to load an inline script or a third-party origin | By design: no `unsafe-inline` and no CDN. Bundle the asset instead of linking to it |
| Fonts fall back | The self-hosted font files were not served | They are bundled; check that the full `dist/` made it into the jar |
| A chart renders but a figure looks rounded | Chart **geometry** uses JS numbers; every displayed amount is the exact server string | Read the value in the table or tooltip |
| 401s in the console on the landing page | Was a known issue: the anonymous `/auth/me` returned 401 | Fixed — it now returns 204. If you still see it, you are on an older build |

---

## 9. Diagnostic queries

```sql
-- Which migrations were applied?
SELECT version, description, success, installed_on FROM flyway_schema_history ORDER BY installed_rank;

-- Current rule version per product
SELECT product, version_no, annual_interest_rate, max_foir_percent, changed_by, change_reason
  FROM product_config p
 WHERE version_no = (SELECT MAX(version_no) FROM product_config WHERE product = p.product);

-- Business date and schedule
SELECT param_key, param_value, updated_by, updated_at FROM system_parameter;

-- One application's whole timeline
SELECT action, old_status, new_status, performed_by, performed_at, remarks
  FROM application_history h JOIN loan_application a USING (application_id)
 WHERE a.application_number = 'PL/BR001/2026/000006' ORDER BY performed_at;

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
SELECT event_type, user_code, target, outcome, occurred_at FROM audit_log ORDER BY occurred_at DESC LIMIT 50;

-- Locked or disabled accounts
SELECT user_code, active, must_change_password, failed_attempts, locked_until FROM app_user;
```

### 9.1 HTTP diagnostics

```bash
curl -s localhost:8080/actuator/health | jq
curl -s localhost:8080/actuator/metrics/los.corepush.pending | jq
curl -s -i localhost:8080/api/v1/meta | head -20      # headers, including X-Trace-Id
```

Every response carries a trace id, and so does every log line
(`%5p [%X{traceId:-}]`). A user who reports an error can quote eight characters and support
can find the exact request — which is why the trace id is shown on 500s in the UI.

---

## 10. Starting over with fresh demo data

> This **deletes all data**. Only on a demonstration or development database.

```sql
DROP DATABASE los; CREATE DATABASE los CHARACTER SET utf8mb4;
```

Or, with the Docker container, `docker rm -f los-mysql` and re-create it as in
[19_INSTALLATION_AND_SETUP.md](19_INSTALLATION_AND_SETUP.md) §2.1. Flyway rebuilds the
schema and, in the demo profile, the demo data and users on the next start.

Delete `backend/data/documents` and `backend/data/exports` as well for a genuinely clean
slate — otherwise old PDFs remain on disk with no database row pointing at them.

> Remember that a Playwright run **mutates** demo data (it disburses a loan and rejects a
> seeded draft) and overwrites the screenshots in `docs/evidence/`. Recreate the database
> before a demonstration that follows a test run.

Related: [15_ERROR_HANDLING.md](15_ERROR_HANDLING.md) · [19_INSTALLATION_AND_SETUP.md](19_INSTALLATION_AND_SETUP.md) · [20_CONFIGURATION_GUIDE.md](20_CONFIGURATION_GUIDE.md)
