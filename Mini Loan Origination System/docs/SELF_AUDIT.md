# Self-audit

Line-by-line check of the brief (§1 requirements, §6.1 scenarios, definition of done). ✓ = implemented and verified here; ◐ = implemented but not verified in this environment, with the reason; ✗ = not done.

Environment used for verification: Windows 11, JDK 23 (compiling with `--release 21`), Maven 3.9.9, a local MySQL 8.0.43, Node 25, Chromium (Playwright). The project does not use Docker: the app and every test run against a local MySQL. The GitHub Actions workflow uses the MySQL preinstalled on the runner and was written but not executed here.

## Non-negotiables

| Item | Status | Evidence |
|---|---|---|
| Java 17+ (targets 21) | ✓ | `maven.compiler.release=21` |
| Raw JDBC only, no JPA / Spring Data / jOOQ / MyBatis | ✓ | `dao/*`, ArchitectureTest#noFrameworkPersistence |
| Explicit transactions with rollback in own TransactionManager | ✓ | `TransactionManager`, TC-053/054 |
| BigDecimal end to end; JSON money as strings; no float decisions in JS | ✓ | `JacksonConfig`, `format.ts` (string/BigInt arithmetic), ArchitectureTest#noDoubleOrFloatMoneyInModel |
| Indian grouping everywhere (UI, CSV, PDF, console, reports) | ✓ | TC-081, screenshots, console output |
| ScheduledExecutorService for utilities | ✓ | `UtilitySchedulerManager` |
| No TODOs, stubs, lorem ipsum, console.log | ✓ | `grep -rE "TODO|FIXME|lorem|console\.log"` over sources: no hits; ESLint `no-console: error` |
| Rules enforced in services and backed by DB constraints | ✓ | services + CHECK/UNIQUE/generated column |

## §1 Source requirements

| Section | Status | Notes / evidence |
|---|---|---|
| 1.1 Scope, layered packages | ✓ | model, dao, service, utility, console, web, security packages |
| 1.2 Stages and rejection paths; DRAFT→REJECTED as one SUBMIT row | ✓ | Decision D2; TC-001 |
| 1.3 State machine EnumMap/EnumSet, 409, system-only stages, guarded update + FOR UPDATE, disbursement precondition | ✓ | ApplicationStatusTest (49 pairs), TC-034..039, TC-047 |
| 1.4 Customers, search, KYC (PAN, Aadhaar AES-GCM, masked), DRAFT with co-borrower, edit only in DRAFT | ✓ | TC-019, TC-037, TC-075, TC-076 |
| 1.5 Submit in one tx, snapshot, all rules, history; review (reason ≥ 10, approved = requested); credit approval with PDF in one tx, temp file + atomic move; credit rejection | ✓ | TC-025..TC-043, TC-064, TC-067 |
| 1.6 Disbursement: unique reference format, one tx, friendly constraint errors, Idempotency-Key, printable/PDF receipt | ✓ | TC-044..TC-052, ui-08 |
| 1.7 Configurable rules (product_config, versioned, audited, cache invalidated), age, mobile, one active app (service + STORED active_key), duplicate-mobile card | ✓ | TC-019..TC-023, TC-067, TC-072 |
| 1.8 EMI/FOIR precision, worked example, amortization schedule | ✓ | TC-025..TC-033 |
| 1.9 Business date, BusinessClock only clock (ArchUnit), top-bar badge amber on override | ✓ | ArchitectureTest#onlyBusinessClockReadsTheTime, ui-01 |
| 1.10 Transactions per action, history, security audit_log with IP / UA, fault injection (demo, ADMIN) + automated test | ✓ | TC-053, Audit page |
| 1.11 Overdue Review: daily at configurable time, reschedule on change, identical Run Now, alerts via ON DUPLICATE KEY, CSV (BOM, RFC 4180, atomic), utility_run, ReentrantLock + GET_LOCK (SKIPPED), UI | ✓ | TC-055..TC-059, ui-15 |
| 1.12 CoreDataPush: fixed delay, Run Now, two-phase with SKIP LOCKED, backoff, idempotent insert + verify, reconciliation (UI, API, console), logging only non-idle cycles | ✓ | TC-060..TC-062, ui-09, console 7.5 |
| 1.13 Tables, keys, CHECKs, Flyway V1/V2/V3 (demo only), `sql/schema.sql`, `sql/reports.sql` at root | ✓ | ReportDefinitionsTest#schemaFilesInSync |
| 1.13 Persistence across restart | ✔ | Proved by `s12_persistenceAcrossRestart` (core restarted on the same database); CI also restarts the web jar after the Playwright run and compares row counts |
| 1.14 Six reports from one SQL file, markers, bound parameters, whitelisted sort, UI filters, totals, charts, CSV / XLSX / print, View SQL, exports audited | ✓ | TC-069..TC-071, ui-13, ui-14 |

## §2-§3 Architecture and security

| Item | Status | Notes |
|---|---|---|
| Multi-module Maven, wrapper, SPA in the jar | ✓ | single `sanchay-los.jar` serves `/` and `/api/**` |
| REST API under /api/v1 incl. every listed endpoint, ProblemDetail with errors[] and traceId | ✓ | `docs/openapi.json` (55 paths) |
| Session auth, BCrypt 12, password policy, forced change, lockout 5/15 min, per-IP rate limit, 15-min timeout + UI warning, session fixation | ✓ | TC-073, TC-074, `LoginRateLimiter`, idle modal |
| RBAC + maker-checker (service, URL rules, @PreAuthorize, UI) | ✓ | TC-066, TC-078 |
| CSRF, CSP without inline scripts, HSTS, nosniff, Referrer-Policy, frame-ancestors | ✓ | TC-077, TC-079 (HSTS is sent on HTTPS only) |
| Path-traversal-safe downloads, PII masking, Aadhaar encrypted with env key, no KYC in logs | ✓ | TC-080, TC-075 |
| Secrets only from env, `.env.example` | ✓ | |
| OWASP dependency check in CI | ◐ | Configured in `ci.yml`; not executed here |

## §4 UI

| Item | Status | Notes |
|---|---|---|
| Palette, IBM Plex + Source Serif self-hosted, tabular numerals, CSS Modules with tokens, no stock UI kit | ✓ | `styles/tokens.css`, `*.module.css` |
| Layout: collapsible ink rail, Ctrl/⌘+K palette, business-date badge, env badge, heartbeat, user menu with role chips | ✓ | ui-02 / ui-10 |
| Screens: login (guilloche), dashboard (all live), customers + 360 with audited reveal, 4-step wizard with live calculator, application detail with tracker and 7 tabs, queues, receipt, core banking, reports, utilities, admin (rules diff, business date, users, branches, fault injection), audit log, Verification Center | ✓ | ui-01..ui-17 |
| Skeletons, empty and error states, pagination, sorting, URL-synced filters, inline server field errors, toasts with aria-live, keyboard shortcuts, print stylesheets | ✓ | |
| Dark theme | ✗ | Optional in the brief; not built |
| WCAG AA contrast | ◐ | Colours chosen with computed contrast ratios (text ≥ 4.5:1, pills use dark text on tints); axe and Lighthouse were not run |
| Lighthouse accessibility ≥ 95 | ◐ | Not measured |
| No console errors in the browser | ◐ | The anonymous `/auth/me` 401 was removed (now 204); E2E flows pass, but console output was not asserted on every page |

## §5 Console

| Item | Status | Notes |
|---|---|---|
| Menus 1-9, 0; validated input with re-prompt; ANSI with fallback; box tables with Indian amounts; login with masked password; history records the user | ✓ | Smoke-tested with scripted input (login, search, application view with rules and history, reconciliation, report filter error) |

## §6 Testing

| Item | Status | Notes |
|---|---|---|
| Unit tests (EMI, FOIR, rules, ages, formatter, 7×7 state machine, overdue days) | ✓ | |
| Integration tests for all 12 scenarios + constraints, concurrency, crash recovery, rerun, report SQL | ✓ | run against local MySQL 8.0.43 |
| Integration tests on local MySQL | ✔ | Default `los_test` / `los_web` on `127.0.0.1:3306`, overridable with `LOS_TEST_DB_URL` |
| MockMvc security tests | ✓ | 25 tests |
| Playwright E2E happy path + rejection, screenshots to docs/evidence | ✓ | 4 tests, 17 screenshots |
| ArchUnit | ✓ | 7 rules |
| JaCoCo ≥ 85% on service and dao | ✓ | 90.9% / 90.7% lines; build gate enabled |
| CI badge | ✗ | No GitHub remote exists yet; add the badge once the repository is pushed |
| Verification Center on isolated `los_verify` with HTML evidence | ✓ | 14 / 14, `docs/evidence/verification_*.html` |

## §7 Documentation

| Item | Status |
|---|---|
| Design document (+ PDF), ER (Mermaid + SVG/PNG), test cases (MD + XLSX, 85 cases), traceability matrix, README, OpenAPI JSON, PPT with speaker notes | ✓ |

## §8 Deployment

| Item | Status | Notes |
|---|---|---|
| Profiles dev / demo / prod; actuator health (DB + utilities), info, metrics | ✓ | |
| Graceful shutdown of executors | ✓ | `UtilitySchedulerManager.shutdown` + `server.shutdown=graceful` |
| GitHub Actions workflow | ◐ | Written, not run |
| Deployment notes (VM, Railway / Render, backups) | ✓ | README |

## Definition of done

* Login works; every §6.1 scenario demonstrable in the web UI and the console → ✓
* All tests green → ✓ locally; CI ◐
* All documents present, no TODOs → ✓
* No browser console errors, Lighthouse ≥ 95 → ◐ (see §4)

## Known limitations

* The Overdue Review and CoreDataPush schedules use the real IST clock; the business date drives the logic inside each run.
* Seeded demo customers store only the last four Aadhaar digits (no ciphertext), so "Reveal" shows "Not on file" for them; customers created through the app are fully encrypted.
* The Playwright run changes the demo data (it disburses a new loan and rejects Diya Iyer's draft). Recreate the database volume to reset the demo.
