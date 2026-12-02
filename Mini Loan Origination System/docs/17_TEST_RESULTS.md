# 17 — Test results

Results of the last full run of the web build.

| | |
|---|---|
| Run date | 29 November 2026 |
| Environment | Windows 11, JDK 23 compiling with `--release 21`, Maven 3.9.9, local MySQL 8.0.43, Node 25, Chromium (Playwright) |
| Schemas | `los` (demo), `los_verify`, `los_test`, `los_web` |
| Containers | none — the application and every suite ran against a local MySQL |
| Outcome | **225 automated tests pass · 14 / 14 verification scenarios · 85 / 85 written cases Pass · coverage gate met** |

The 85 written cases with their inputs and evidence are in
[TEST_CASES.md](TEST_CASES.md) ([XLSX](TEST_CASES.xlsx)). The strategy is
[16_TEST_STRATEGY.md](16_TEST_STRATEGY.md). Requirement-to-proof mapping is
[TRACEABILITY.md](TRACEABILITY.md). Known gaps are stated in
[SELF_AUDIT.md](SELF_AUDIT.md).

---

## 1. Summary

| Suite | Result | Evidence |
|---|:-:|---|
| `loan-core` — unit + integration | **174 / 174** | `Tests run: 174, Failures: 0, Errors: 0, Skipped: 0` |
| `loan-web` — MockMvc security and API | **30 / 30** | `Tests run: 30, Failures: 0, Errors: 0, Skipped: 0` |
| `loan-console` | **2 / 2** | `Tests run: 2, Failures: 0, Errors: 0, Skipped: 0` |
| Frontend unit (Vitest) | **15 / 15** | `npm test` green |
| End-to-end (Playwright) | **4 / 4** | 17 screenshots written to `docs/evidence/` |
| ArchUnit | **7 / 7 rules** | part of the core run |
| JaCoCo gate (85% lines on `service` and `dao`) | **met** | 90.9% `service`, 90.7% `dao` — *All coverage checks have been met.* |
| Verification scenarios S01–S14 | **14 / 14** | `/verification` as `ADMIN`; HTML evidence written |
| Written test cases TC-001…TC-085 | **85 Pass, 0 Fail** | [TEST_CASES.md](TEST_CASES.md) |
| Lint and typecheck | **clean** | `npm run lint` with `--max-warnings 0`; `tsc -b --noEmit` |
| Build | **SUCCESS** | both the default and the `-Pweb` build |

**Total automated: 225** — 206 on the JVM (174 core + 30 web + 2 console), 15 frontend unit, 4 end-to-end.

---

## 2. Coverage

| Package | Line coverage | Gate |
|---|---|---|
| `com.sanchay.los.service` (with `service.eligibility`) | **90.9%** | 85% |
| `com.sanchay.los.dao` | **90.7%** | 85% |

The gate is enforced (`-Djacoco.haltOnFailure=true` in CI): the build fails below it rather
than reporting and continuing.

---

## 3. Written test cases, by area

All 85 cases passed. Grouped by what they cover:

| Range | Area | Representative assertions |
|---|---|---|
| TC-001…TC-012 | Product rules and boundaries | ₹49,999.99 rejected, ₹50,000.00 accepted, ₹5,00,000.00 accepted, ₹5,00,000.01 rejected; the same for tenure and income, for both products |
| TC-013…TC-018 | Age on the business date | 20 and 61 rejected with `AGE_RANGE`; 21 (including the birthday-today case) and 60 accepted |
| TC-019…TC-023 | Duplicates and one active application | `DUPLICATE_MOBILE` naming the existing customer; `ACTIVE_APPLICATION_EXISTS` from both the service check and the unique index |
| TC-025…TC-033 | EMI and FOIR | The worked example at `8884.88`; the 50% boundary; `50.0000333%` failing; the schedule closing at `0.00` |
| TC-034…TC-039 | State machine | Illegal transitions are 409; system-only transitions refused for humans |
| TC-040…TC-043 | Credit approval and the Application Form | PDF written, document row with matching size and SHA-256, `CREDIT_ALREADY_APPROVED` on a repeat |
| TC-044…TC-052 | Disbursement | Duplicate reference, repeat disbursement, non-`APPROVED`, idempotency replay and key reuse, receipt |
| TC-053…TC-054 | Controlled failure | Full rollback, no residue, successful retry |
| TC-055…TC-059 | Overdue Review | 2 days due today vs 3 days overdue; one alert per application; the CSV; `SKIPPED` under contention; the run log |
| TC-060…TC-062 | CoreDataPush | Two-phase push, crash recovery, no duplicates on re-run, reconciliation |
| TC-063 | Persistence | Data survives a restart |
| TC-064…TC-068 | Review, snapshot, parsing | Rejection reason minimum; maker–checker; snapshot isolation across a rule change; `12.5` refused |
| TC-069…TC-072 | Reports | R1 filters, totals and sort; R2–R6 aggregates; CSV and XLSX export; product-rules validation and versioning |
| TC-073…TC-076 | Accounts and KYC | Lockout; forced change; ciphertext in the database with a restricted, audited reveal; search three ways |
| TC-077…TC-080 | Web security | CSRF rejection; the role matrix; security headers; path traversal |
| TC-081…TC-082 | Formatting and architecture | Indian grouping in both languages; ArchUnit |
| TC-083…TC-085 | End to end | Five-role happy path; rejection at submission; the Verification Center |

---

## 4. Verification scenarios

Run from `/verification` as `ADMIN` against the isolated `los_verify` schema.
**Result: 14 / 14 passed.**

| ID | Scenario | Result | What it proved |
|---|---|:-:|---|
| S01 | Product min/max boundaries | PASS | Boundaries are inclusive on both sides |
| S02 | Ages 20 / 21 / 60 / 61 | PASS | Completed years on the business date; the birthday-today case counts |
| S03 | Duplicate mobile, one active application | PASS | Both refusals name the existing record |
| S04 | Worked EMI example | PASS | ₹1,00,000 at 12% for 12 months = ₹8,884.88 exactly |
| S05 | FOIR exactly 50% and just above | PASS | 50.0000% accepted; 50.0000333% rejected, shown at full precision |
| S06 | Invalid state transitions | PASS | 409 for every illegal pair; humans refused the system-only transitions |
| S07 | Application Form on credit approval | PASS | PDF plus a document row with matching size and digest |
| S08 | Disbursement guards | PASS | `DUPLICATE_REFERENCE`, `ALREADY_DISBURSED`, `CREDIT_APPROVAL_PENDING` |
| S09 | Controlled failure with rollback | PASS | No status change, no disbursement row, no history row; retry succeeded |
| S10 | Reviews waiting 2 and 3 days | PASS | 2 days due today; 3 days overdue and alerted once |
| S11 | Repeat utility execution | PASS | Zero new alerts and zero duplicate core records on the second run |
| S12 | Persistence after a restart | PASS | The core context was rebuilt against the same database; everything unchanged |
| S13 | Missing rejection reason | PASS | A short reason refused; status unchanged |
| S14 | `EDUCATION` with a co-borrower | PASS | `CO_BORROWER` failed and the rejection named only that rule |

---

## 5. End-to-end run

| Spec | Result | What it covered |
|---|:-:|---|
| `happy-path.spec.ts` | **PASS** | Five roles in turn: customer created, application built in the wizard with a live assessment, submitted, reviewed, credit-approved with the Application Form generated, disbursed with typed confirmation and a receipt, core push run, reconciliation clean, application at `EXIT` with all seven history rows |
| `rejection-and-tour.spec.ts` | **PASS** | A seeded draft whose applicant is 20 was submitted and the rejection panel listed `AGE_RANGE`; the screen tour captured the evidence |

17 screenshots were written to [`evidence/`](evidence/) and are indexed in
[`assets/screenshots/README.md`](assets/screenshots/README.md).

> The run changes the demo data — it disburses a new loan and rejects Diya Iyer's draft.
> Recreate the database to reset a demonstration.

---

## 6. Persistence check

Run in CI after the Playwright suite, and reproducible locally:

| Step | Result |
|---|:-:|
| Count `loan_application` rows | recorded |
| Stop the application | — |
| Start it again, wait for `/actuator/health` | healthy |
| Count again and compare | **equal** |

This is verification scenario S12 at the deployment level: the application holds no business
state of its own.

---

## 7. The one defect found, and fixed

| # | Symptom | Cause | Fix | Verified |
|---|---|---|---|---|
| D1 | Revealing a seeded demo customer's KYC showed `Aadhaar null` | Seed data carries only the last four digits, with no ciphertext; the reveal path assumed ciphertext was always present | The reveal now reports *Aadhaar not on file (only the last 4 digits are stored: XXXX XXXX 0100)* | Re-ran the KYC reveal case — Pass |

A second item worth recording as resolved: the anonymous `/api/v1/auth/me` used to return
**401**, which put an error in the browser console on the public landing page. It now
returns **204**, so a signed-out visitor sees a clean console.

---

## 8. Items not verified in this environment

Stated explicitly rather than implied as passing:

| # | Item | Why |
|---|---|---|
| N1 | OWASP dependency check | Configured in `ci.yml`; needs an NVD API key and was not executed here |
| N2 | The GitHub Actions workflow as a whole | Written against the runner's preinstalled MySQL; not executed in this environment |
| N3 | Lighthouse accessibility score | Not measured |
| N4 | axe automated accessibility scan | Not run. Contrast was chosen by computed ratio (text ≥ 4.5:1) |
| N5 | Browser-console cleanliness on every page | E2E flows pass and the known 401 was fixed, but console output is not asserted page by page |
| N6 | Dark theme | Not built — optional in the brief |
| N7 | Horizontal scale-out with a shared session store | Single-instance only in this environment |

---

## 9. Independent re-verification (3 December 2026)

The suites were re-run from scratch on a different toolchain — JDK 23 compiling with
`--release 21`, Node 25, local MySQL 8 — to confirm the figures above.

| Command | Result |
|---|---|
| `.\mvnw.cmd clean verify -Pweb -DskipFrontend=true` | **`BUILD SUCCESS` — 206 JVM tests, 0 failures, 0 errors, 0 skipped**, coverage gate met |
| `npm run lint` | clean, at `--max-warnings 0` |
| `npm run typecheck` | clean |
| `npm test` | **15 / 15** |
| `npm run build` | SPA built in ~7 s; fonts bundled locally |
| `.\mvnw.cmd clean package -Pweb` | `sanchay-los.jar` ≈ 58 MB with `static/index.html` and 98 asset entries embedded |

JVM breakdown: `loan-core` **174**, `loan-console` **2**, `loan-web` **30**
(`WebSecurityTest`) = **206**. With the 15 Vitest tests that is **221** re-verified;
the 4 Playwright specs were **not** re-run, because they overwrite the screenshots in
[`evidence/`](evidence/) and mutate the demo data.

Measured line coverage on this run: **`service` 91.2%**, **`dao` 90.6%** — both above the
85% gate and within rounding of §2.

> `loan-console` runs **2** tests here but **7** in the `backend/` folder, whose copy has an
> extra `ConsoleIOTest`. That is one of the real divergences between the two copies; see
> [`../../docs/PROJECT_COMPARISON.md`](../../docs/PROJECT_COMPARISON.md) §1.1.

## 10. Reproducing this run

1. Follow [19_INSTALLATION_AND_SETUP.md](19_INSTALLATION_AND_SETUP.md) to create the four
   schemas and the `.env` file, using the demo profile.
2. Run the backend, web and frontend suites as in
   [16_TEST_STRATEGY.md](16_TEST_STRATEGY.md) §6.
3. Start the web jar on fresh demo data and run Playwright.
4. Sign in as `ADMIN` and run all fourteen scenarios from `/verification`.
5. Optionally work through [TESTING_GUIDE.txt](TESTING_GUIDE.txt) by hand.

Application numbers, customer codes and dates quoted in the test documents are what a
**fresh** demo database produces when the cases are run in order. On a database that has
been used before they differ, which is expected and affects no assertion.

Related: [16_TEST_STRATEGY.md](16_TEST_STRATEGY.md) · [TEST_CASES.md](TEST_CASES.md) · [SELF_AUDIT.md](SELF_AUDIT.md) · [22_TROUBLESHOOTING.md](22_TROUBLESHOOTING.md)
