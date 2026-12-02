# 15 — Test results

Results of the last full run of the backend + console build.

| | |
|---|---|
| Run date | 27 November 2026 |
| Business date in force | 26 November 2026 |
| Runtime | JDK 21 |
| Database | MySQL 8.4 (Docker container `los-mysql`), schemas `los`, `los_verify`, `los_test` |
| Profile | `demo` |
| Outcome | **27 / 27 manual checks PASS · 181 / 181 automated tests PASS · 14 / 14 verification scenarios PASS · coverage gate met** |

The script that produces these results, with every input value written out, is
[../TESTING.md](../TESTING.md). The strategy behind them is
[14_TEST_STRATEGY.md](14_TEST_STRATEGY.md).

---

## 1. Summary

| Suite | Result | Evidence |
|---|:-:|---|
| Automated tests — `loan-core` | **174 / 174** | `Tests run: 174, Failures: 0, Errors: 0, Skipped: 0` |
| Automated tests — `loan-console` | **7 / 7** | `Tests run: 7, Failures: 0, Errors: 0, Skipped: 0` (`ConsoleIOTest` 5, `TablePrinterTest` 2) |
| JaCoCo coverage gate (85% lines on `service` and `dao`) | **met** | `All coverage checks have been met.` — 90.9% on `service`, 90.7% on `dao` |
| ArchUnit architecture rules | **7 / 7** | part of the core run |
| Verification scenarios S01–S14 | **14 / 14** | console `9` → `2`; HTML evidence file written |
| Manual tests E1–E25 | **27 / 27** | table in §4 |
| Build | **SUCCESS** | `BUILD SUCCESS` |

---

## 2. Automated test run

```
Tests run: 174, Failures: 0, Errors: 0, Skipped: 0     (loan-core)
All coverage checks have been met.
Tests run: 7, Failures: 0, Errors: 0, Skipped: 0       (loan-console)
BUILD SUCCESS
```

Elapsed: approximately two minutes, against the empty `los_test` schema, so no demo data
was touched.

### 2.1 Coverage

| Package | Line coverage | Gate |
|---|---|---|
| `com.sanchay.los.service` (and `service.eligibility`) | 90.9% | 85% |
| `com.sanchay.los.dao` | 90.7% | 85% |

The gate is enforced (`jacoco.haltOnFailure=true` in CI); the build fails below it rather
than reporting and continuing.

---

## 3. Verification scenarios

Run as `ADMIN` from `9 Demo` → `2 Verification scenarios runner`, against the isolated
`los_verify` schema. **Result: 14 / 14 passed.**

| ID | Scenario | Result | What it proved |
|---|---|:-:|---|
| S01 | Product minimum and maximum boundaries | PASS | ₹49,999.99 rejected, ₹50,000.00 accepted, ₹5,00,000.00 accepted, ₹5,00,000.01 rejected — inclusive boundaries |
| S02 | Ages 20 / 21 / 60 / 61 on the business date | PASS | 20 and 61 rejected with `AGE_RANGE`; 21 (including the birthday-today case) and 60 accepted |
| S03 | Duplicate mobile and one active application per product | PASS | `DUPLICATE_MOBILE` names the existing customer; `ACTIVE_APPLICATION_EXISTS` on the second active application |
| S04 | The worked EMI example | PASS | ₹1,00,000 at 12% for 12 months = ₹8,884.88 exactly |
| S05 | FOIR exactly 50% and just above | PASS | 50.0000% accepted; 50.0000333% rejected, with the full-precision value in the message |
| S06 | Invalid state transitions | PASS | Every illegal pair raised `INVALID_STATE_TRANSITION`; human actors refused for `CORE_BANKING_PUSH` and `EXIT` |
| S07 | Application Form generated on credit approval | PASS | PDF written, `application_document` row with matching size and SHA-256 |
| S08 | Duplicate reference, repeated and non-`APPROVED` disbursement | PASS | `DUPLICATE_REFERENCE`, `ALREADY_DISBURSED`, `CREDIT_APPROVAL_PENDING` |
| S09 | Controlled transaction failure with a full rollback | PASS | Status unchanged, no disbursement row, no history row, retry succeeded |
| S10 | Reviews waiting exactly 2 and 3 days | PASS | 2 days is due today, 3 days is overdue and raised one alert |
| S11 | Repeat utility execution | PASS | The second run created zero new alerts and zero duplicate core records |
| S12 | Persistence after a restart | PASS | The core context was closed and rebuilt against the same database; every row and status unchanged |
| S13 | Missing rejection reason | PASS | A two-character reason refused; the status was unchanged |
| S14 | `EDUCATION` with a co-borrower | PASS | `CO_BORROWER` failed and the rejection named only that rule |

---

## 4. Manual tests E1–E25

| # | Test | Result | What was seen |
|---|---|:-:|---|
| E1 | Sign-in and account enumeration | PASS | A wrong password and an unknown user produced the same message; the correct password reached the main menu |
| E2 | Create a customer | PASS | `C-000023` (Test Customer One) |
| E3 | Create a draft, EMI preview | PASS | `EMI ₹8,884.88, FOIR 17.77% -> all rules pass`, draft `PL/BR001/2026/000006` |
| E4 | Submit | PASS | Every rule PASS, rate 12%, status `UNDER_REVIEW` |
| E5 | Reviewer approval | PASS | `approved; now in [CREDIT_APPROVAL]` |
| E6 | Credit approval and Application Form | PASS | `application-form-PL-BR001-2026-000006.pdf` written and opened |
| E7 | Disbursement and receipt | PASS | Wrong confirmation digits refused with nothing disbursed; then reference `DSB-20261126-BR001-AIUEPO`, receipt PDF saved |
| E8 | Core push, reconciliation, history | PASS | `claimed 1, pushed 1`; status `EXIT`; *Reconciled: no missing records, no duplicates*; seven history rows naming `LO.ANITA`, `RV.MEERA`, `CO.FARHAN`, `DO.KAVYA` and `SYSTEM` |
| E9 | Second customer | PASS | `C-000024` |
| E10 | Amount below the minimum (₹49,999) | PASS | `REJECTED`, only `AMOUNT_RANGE` failed |
| E11 | Tenure above the maximum (61 months) | PASS | `REJECTED`, only `TENURE_RANGE` failed |
| E12 | Income below the minimum (₹19,999) | PASS | `REJECTED`, only `MIN_INCOME` failed |
| E13 | FOIR above the cap | PASS | `REJECTED`, `FOIR_LIMIT`, FOIR 52.95% |
| E14 | Co-borrower on `EDUCATION` | PASS | Preview warned of one failing rule; `REJECTED` with *Co-borrower not allowed for EDUCATION* |
| E15 | FOIR within the cap | PASS | All rules PASS, FOIR 46.28%, `UNDER_REVIEW` |
| E16 | One active application per product | PASS | `ACTIVE_APPLICATION_EXISTS` naming the existing application |
| E17 | Age rule on seeded drafts | PASS | Age 20 rejected, age 61 rejected, age 21 on the birthday accepted |
| E18 | Duplicate mobile and PAN | PASS | `DUPLICATE_MOBILE` naming `C-000001 (Aarav Sharma)`; `DUPLICATE_PAN` naming Test Customer One |
| E19 | Input validation | PASS | Bad date of birth, email, PIN, PAN, mobile and Aadhaar, and blank city and state, all refused with nothing saved |
| E20 | Role restrictions | PASS | `FORBIDDEN_ROLE` for a loan officer attempting a review, an auditor attempting a create, and a disbursement officer attempting a utility run |
| E21 | Rejection reason minimum | PASS | A two-character reason refused with the status unchanged; the full reason recorded in `REVIEW_REJECT` |
| E22 | New user, forced change, maker–checker | PASS | `LO.TEST` created with a forced change; self-review refused with `MAKER_CHECKER_VIOLATION`; another reviewer approved |
| E23 | Account lockout and reset | PASS | Locked after five failures; the correct password still refused while locked; an administrator reset unlocked it and forced a change |
| E24 | KYC masking, restricted reveal, audit | PASS | Masked `98XXXXXX10`, `XXXXXX234K`, `XXXX XXXX 0100`; reveal refused for the loan officer, permitted for the auditor; one `KYC_REVEAL` audit row per reveal |
| E25 | Dashboard, reports, overdue utility | PASS | Pipeline counts and attention list; all eight report entries with Indian-formatted totals; CSV opened in Excel; the second overdue run created `0 new alert(s)` |

**Total: 27 / 27 PASS.**

### 4.1 Note on E19

In this run, tenure `12.5` and amount `abc` were not re-tried manually, because both are
already covered by `ScenarioIntegrationTest#strictParsing`, which asserts that `12.5`,
`12a` and `-12` are all refused rather than truncated.

---

## 5. Defect found and fixed during the run

| # | Symptom | Cause | Fix | Verified |
|---|---|---|---|---|
| D1 | Revealing a seeded demo customer's KYC printed `Aadhaar null` | Seed data carries only the last four digits, with no ciphertext; the reveal path assumed ciphertext was always present | The reveal now prints *Aadhaar not on file (only the last 4 digits are stored: XXXX XXXX 0100)* | Re-ran E24 — PASS |

No other defects were found.

---

## 6. Environment

| Item | Value |
|---|---|
| OS | Windows 11 |
| JDK | 21 (Temurin) |
| Maven | Wrapper (`mvnw.cmd`) |
| MySQL | 8.4 in Docker, time zone `+05:30`, `utf8mb4` / `utf8mb4_0900_ai_ci` |
| Schemas | `los` (application), `los_verify` (verification scenarios), `los_test` (automated tests) |
| Profile | `LOS_PROFILE=demo` |
| Demo user password | From `DEMO_USER_PASSWORD` |

---

## 7. Independent re-verification (3 December 2026)

The automated suite was re-run from scratch on a different toolchain to confirm the figures
above still hold: `.\mvnw.cmd clean verify` against a local MySQL 8 on `los_test`, JDK 23
compiling with `--release 21`.

**Result: `BUILD SUCCESS` — 181 tests, 0 failures, 0 errors, 0 skipped, coverage gate met.**

| Test class | Tests | Needs a database |
|---|:-:|:-:|
| `ApplicationStatusTest` | 51 | no |
| `EligibilityEngineTest` | 33 | no |
| `ScenarioIntegrationTest` (nested `S03Duplicates`) | 17 | **yes** |
| `IndianCurrencyFormatterTest` | 16 | no |
| `EmiFoirCalculatorTest` | 11 | no |
| `UtilitiesIntegrationTest` | 10 | **yes** |
| `ArchitectureTest` | 7 | no |
| `UtilityHelpersTest` | 7 | no |
| `ServicePathsIntegrationTest` | 7 | **yes** |
| `ReportsAndAdminIntegrationTest` | 6 | **yes** |
| `SessionSecurityIntegrationTest` | 4 | **yes** |
| `ReportDefinitionsTest` | 3 | no |
| `VerificationRunnerTest` (drives S01–S14) | 2 | **yes** |
| **`loan-core` total** | **174** | 46 of them |
| `ConsoleIOTest` | 5 | no |
| `TablePrinterTest` | 2 | no |
| **`loan-console` total** | **7** | — |
| **Grand total** | **181** | |

Measured line coverage on this run: **`service` 91.0%**, **`dao` 90.6%** — both above the
85% gate, and within rounding of the figures recorded in §1 from the original run.

Packaging was verified too: `clean package` produces `sanchay-los-console.jar` at about
30 MB, and the `backend/` reactor builds with no reference to the web folder.

## 8. Reproducing this run

1. Follow [16_BUILD_AND_INSTALLATION.md](16_BUILD_AND_INSTALLATION.md) to create the three
   schemas and the `.env` file.
2. Run the automated suite as in [14_TEST_STRATEGY.md](14_TEST_STRATEGY.md) §5.
3. Start the console, sign in as `ADMIN`, and run `9` → `2` for the fourteen scenarios.
4. Work through E1–E25 in [../TESTING.md](../TESTING.md), using the test records listed
   there.

Application numbers and customer codes in this document are the ones a **fresh** demo
database produces when the tests are run in order. On a database that has been used before
they will differ, which is expected and does not affect any assertion.

Related: [14_TEST_STRATEGY.md](14_TEST_STRATEGY.md) · [../TESTING.md](../TESTING.md) · [19_TROUBLESHOOTING.md](19_TROUBLESHOOTING.md)
