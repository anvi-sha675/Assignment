# 16 — Test strategy

What is tested, with which tool, at which level, and how to run it. The 85 written cases
are in [TEST_CASES.md](TEST_CASES.md) ([XLSX](TEST_CASES.xlsx)); results are in
[17_TEST_RESULTS.md](17_TEST_RESULTS.md); each requirement is mapped to its proof in
[TRACEABILITY.md](TRACEABILITY.md).

---

## 1. Levels

```mermaid
flowchart TD
    subgraph pyramid["Where the 225 automated tests sit"]
        direction TB
        P["Playwright E2E — 4<br/>real Chromium against the real jar<br/>5-role happy path · rejection · screenshots"]
        VS["Verification scenarios — 14<br/>S01–S14 on the isolated los_verify schema"]
        W["Web / MockMvc — 30<br/>role matrix · CSRF · headers ·<br/>path traversal · strict parsing"]
        I["Integration — 46<br/>real MySQL 8: journeys, transactions,<br/>concurrency, locking, utilities, reports"]
        U["Unit — 128 Java + 15 Vitest + 2 console<br/>no database: EMI, FOIR, the six rules,<br/>49 status pairs, both formatters"]
    end
    G1["ArchUnit — 7 rules"]
    G2["JaCoCo — 85% line gate<br/>on service and dao"]
    G3["tsc -b · ESLint --max-warnings 0"]

    U --> I --> W --> VS --> P
    G1 -.->|"fails the build"| U
    G3 -.->|"fails the build"| U
    G2 -.->|"fails the build"| I

    style U fill:#1E4C7C,color:#fff
    style I fill:#C9A227,color:#000
    style W fill:#1E4C7C,color:#fff
    style VS fill:#0E2A47,color:#fff
    style P fill:#4A4A4A,color:#fff
    style G1 fill:#eef3f9,stroke:#1E4C7C
    style G2 fill:#eef3f9,stroke:#1E4C7C
    style G3 fill:#eef3f9,stroke:#1E4C7C
```

Read it bottom-up: the wide base needs nothing external, the middle needs a real MySQL, and
the top drives a browser. The three pale boxes are gates rather than levels — they fail the
build instead of reporting a count.
## 1. Levels

| Level | Tool | Runs against | Count | Covers |
|---|---|---|---|---|
| Unit (Java) | JUnit 5 + AssertJ | nothing external | — | EMI and FOIR arithmetic, the six rules, the state machine, formatting, helpers, report definitions |
| Integration | JUnit 5 | a real local MySQL 8 (`los_test`) | — | Whole journeys, transactions, concurrency, locking, utilities, reports, admin |
| Web / security | MockMvc | a real MySQL (`los_web`) | 30 | The role matrix, CSRF, headers, path traversal, strict parsing, maker–checker over HTTP |
| Architecture | ArchUnit | compiled classes | 7 rules | Layering, no ORM, clock discipline, no floating-point money |
| Coverage | JaCoCo | — | gate 85% | Lines in `service` and `dao`, enforced |
| Console | JUnit 5 | nothing external | 2 | `ConsoleIO` validation, `TablePrinter` rendering |
| Frontend unit | Vitest | node | 15 | Formatting helpers, including Indian grouping |
| End-to-end | Playwright | a real browser against the real jar | 4 | Five-role happy path, rejection at submission, the screenshot tour |
| Verification scenarios | `VerificationRunner` | an isolated schema (`los_verify`) | 14 | The mandated demonstration scenarios |
| Manual | the browser and the console | the demo database | — | Operator-level acceptance ([TESTING_GUIDE.txt](TESTING_GUIDE.txt)) |

Integration tests run against a **real MySQL**, not an in-memory substitute, on purpose: the
design leans on `CHECK` constraints, stored generated columns, `FOR UPDATE SKIP LOCKED`,
`ON DUPLICATE KEY UPDATE` with `useAffectedRows`, and `GET_LOCK`. None of those behave the
same anywhere else, so a substitute would test something this system does not do. The
project uses no Docker: every suite runs against a local MySQL, and CI uses the MySQL
preinstalled on the runner.

---

## 2. Test classes and specs

| Class / spec | Level | Covers |
|---|---|---|
| `EmiFoirCalculatorTest` | unit | The EMI formula and the worked ₹1,00,000 / 12% / 12 example; zero rate; the schedule closing at exactly zero; FOIR at scale 10; the 50% boundary and `50.0000333%` |
| `EligibilityEngineTest` | unit | Each of the six rules at and across every boundary, and "all failures reported together" |
| `ApplicationStatusTest` | unit | All 49 ordered status pairs, terminal statuses, the system-only actor guard |
| `IndianCurrencyFormatterTest` | unit | 0, 999.99, 1,000, 1,00,000, 12,34,56,789, negatives |
| `UtilityHelpersTest` | unit | `Verhoeff`, `PiiMasker`, `ReferenceGenerator`, `CsvWriter`, days-waiting arithmetic |
| `ReportDefinitionsTest` | unit | Every `@REPORT` block parses with its parameters and sort whitelist; `sql/schema.sql` is byte-identical with `V1__schema.sql` |
| `ScenarioIntegrationTest` | integration | The twelve mandated scenarios plus maker–checker, snapshot isolation and strict parsing |
| `ServicePathsIntegrationTest` | integration | Service paths off the happy route: edits, searches, cancellations, schedules, document listing |
| `UtilitiesIntegrationTest` | integration | Both utilities: scheduling, run-now, `SKIPPED` under contention, alert uniqueness, the CSV, two-phase push, backoff, crash recovery, reconciliation |
| `ReportsAndAdminIntegrationTest` | integration | R1 filters, totals, pagination, whitelisted sort; R2–R6 aggregates; CSV and XLSX export; product-rules validation and versioning; lockout; forced change; KYC encryption and reveal; customer search |
| `SessionSecurityIntegrationTest` | integration | Revocation on disable, role change and reset; idle and absolute limits |
| `WebSecurityTest` | MockMvc | 25+ tests: the role matrix, CSRF rejection, security headers, path traversal, fractional tenure, maker–checker over HTTP |
| `ArchitectureTest` | architecture | The seven layering and discipline rules |
| `VerificationRunnerTest` | integration | All fourteen scenarios pass on the isolated schema |
| `ConsoleIOTest`, `TablePrinterTest` | unit | Prompt validation and re-asking; alignment, Indian amounts, footers |
| `format.test.ts` | Vitest | The front-end formatter against the **same cases** as the Java one, so the two cannot drift |
| `e2e/happy-path.spec.ts` | Playwright | Wizard → submit → review → credit approval → disburse → core push → `EXIT`, receipt, clean reconciliation, across five roles |
| `e2e/rejection-and-tour.spec.ts` | Playwright | Rejection at submission with the rule panel, plus the seventeen evidence screenshots |

`IntegrationTestBase` provides the fixture: connect, migrate, truncate the transactional
tables between tests, seed the reference data. **It clears transactional tables and must
never be pointed at an application database.**

---

## 3. What is asserted, by concern

### 3.1 Arithmetic

* ₹1,00,000 at 12% for 12 months is exactly `8884.88`.
* A zero rate gives `P / n`.
* The schedule's final closing balance is exactly `0.00` and the totals equal the row sums.
* **`50.0000333%` fails a 50% cap while `50.00%` passes** — the single most important
  assertion in the suite, because rounding before comparing would reverse it.
* The browser's formatter produces the same strings as the server's for the same inputs.

### 3.2 Rules

Driven at every boundary: ₹49,999.99 / ₹50,000.00 / ₹5,00,000.00 / ₹5,00,000.01;
11 / 12 / 60 / 61 months; income ₹19,999 / ₹20,000; ages 20 / 21 / 60 / 61 on the business
date, including the birthday-today case; a co-borrower on `EDUCATION`. Each rejection names
**only** the rule that failed.

### 3.3 State machine

All 49 pairs. Legal pairs succeed; everything else raises
`InvalidStateTransitionException` (409 over HTTP). `CORE_BANKING_PUSH` and `EXIT` are
refused for every human actor and accepted only for `SYSTEM:CORE_DATA_PUSH`.

### 3.4 Transactions and concurrency

| Test | Expected |
|---|---|
| Fault injected mid-disbursement | Status unchanged, no disbursement row, no history row, retry succeeds |
| Two threads disbursing the same application | Exactly one succeeds |
| Three concurrent requests, one idempotency key | One disbursement, three identical receipts |
| Four concurrent overdue runs | One alert; the extras recorded as `SKIPPED` |
| Two officers editing one customer | The second gets 409 `CONCURRENT_MODIFICATION` |
| Two drafts for one customer and product | One succeeds, one gets `ACTIVE_APPLICATION_EXISTS` |
| Core push interrupted after the claim | The next cycle recovers the row and completes it exactly once |
| Restart with the same database | Every row count and status unchanged |

### 3.5 Security over HTTP

`WebSecurityTest` asserts the role matrix across fourteen role/endpoint combinations; that a
`POST` without `X-XSRF-TOKEN` is 403 `CSRF_REJECTED`; the CSP, nosniff, frame and trace
headers; that `exports/..%2F..%2Fpom.xml` is a 4xx; that a JSON tenure of `12.5` is a 400
rather than a truncated 12; and that a maker cannot review their own application.

Integration tests add lockout, forced password change, session revocation, Aadhaar
ciphertext in the database, a reveal allowed for an auditor and refused for a loan officer,
and an audit row either way.

### 3.6 Reports

R1 with filters, pagination and each whitelisted sort column; R2a / R2b / R3a (daily,
monthly, FY quarter) / R3b / R4 / R5 / R6 aggregates; `NOT EXISTS` and `HAVING` behaviour;
CSV with a BOM and Indian formatting; XLSX with numeric cells and an Indian number format;
a `REPORT_EXPORT` audit row per export.

### 3.7 Architecture

| Rule | Assertion |
|---|---|
| `noFrameworkPersistence` | No JPA, Hibernate, Spring Data, jOOQ or MyBatis import anywhere |
| DAO isolation | `dao` imports no `service`, `utility` or front-end package |
| Model is a leaf | `model` imports nothing from the project |
| Helper purity | `utility` helpers use no service or DAO |
| Service isolation | `service` imports no scheduler, web or console package |
| `onlyBusinessClockReadsTheTime` | Only `BusinessClock` calls `now()`-style methods |
| `noDoubleOrFloatMoneyInModel` | No `double` or `float` field in `model` |

---

## 4. End-to-end tests

Playwright drives a real Chromium against the real jar.

| Spec | Flow |
|---|---|
| `happy-path.spec.ts` | Signs in as five users in turn: loan officer creates a customer and an application through the wizard and submits it; reviewer approves; credit officer credit-approves and the Application Form appears; disbursement officer disburses with typed confirmation and opens the receipt; administrator runs the core push and checks a clean reconciliation; the application reaches `EXIT` with all seven history rows |
| `rejection-and-tour.spec.ts` | Submits a seeded draft whose applicant is 20 and asserts the rejection panel lists `AGE_RANGE`; then walks the screens to capture the seventeen evidence screenshots |

Two conditions matter, and both are real constraints rather than fussiness:

1. The run needs the full application on **untouched demo data**, because the tests create
   records and expect the seeded drafts to be unchanged.
2. The run **mutates** the demo data (it disburses a new loan and rejects one seeded draft)
   and **overwrites** the screenshots in `docs/evidence/`. Recreate the database to reset a
   demonstration.

---

## 5. Verification scenarios (S01–S14)

Run from the browser at `/verification` as `ADMIN` in the demo profile, or from the console
menu `9` → `2`. They execute against the **isolated `los_verify` schema**, reset at the
start of each run, so live data is never touched. HTML evidence is written to
`docs/evidence/`.

| ID | Scenario | Requirement |
|---|---|---|
| S01 | Product minimum and maximum boundaries | Rules |
| S02 | Ages 20 / 21 / 60 / 61 on the business date | Common rules |
| S03 | Duplicate mobile and one active application per product | Common rules |
| S04 | The worked EMI example | EMI |
| S05 | FOIR exactly 50% and just above | FOIR |
| S06 | Invalid state transitions | Workflow |
| S07 | Application Form generated on credit approval | Credit approval |
| S08 | Duplicate reference, repeated and non-`APPROVED` disbursement | Disbursement |
| S09 | Controlled transaction failure with a full rollback | Transactions |
| S10 | Reviews waiting exactly 2 and 3 days | Overdue utility |
| S11 | Repeat utility execution | Utilities |
| S12 | Persistence after a restart | Database |
| S13 | Missing rejection reason | Review |
| S14 | `EDUCATION` with a co-borrower | Product rules |

S12 is a genuine restart: the runner closes and rebuilds the `CoreContext` against the same
database and re-reads the data.

---

## 6. Running everything

### 6.1 Prepare the databases (once)

```sql
CREATE DATABASE los_test CHARACTER SET utf8mb4;   -- core and console tests
CREATE DATABASE los_web  CHARACTER SET utf8mb4;   -- web API tests
GRANT ALL ON los_test.* TO 'los'@'%';
GRANT ALL ON los_web.*  TO 'los'@'%';
```

> **These tests clear transactional tables.** Never point them at your application database.

### 6.2 Backend

```powershell
$env:LOS_TEST_DB_PASSWORD = '<the los password>'
```

```powershell
cd backend; .\mvnw.cmd verify
```

```powershell
cd backend; .\mvnw.cmd -Pweb -DskipFrontend=true verify
```

The first command runs core and console with the coverage gate; the second adds the web
module's MockMvc suite. Default connections are `los_test` and `los_web` on
`127.0.0.1:3306`, overridable with `LOS_TEST_DB_URL`, `LOS_TEST_DB_USER` and
`LOS_TEST_DB_PASSWORD`.

Without those variables the tests fall back to Testcontainers, which fails on some Docker
Desktop setups with *Could not find a valid Docker environment*. That is a local setup
issue, not an application fault: set the variables and point them at a local MySQL.

### 6.3 Frontend

```powershell
cd frontend; npm ci; npm run lint; npm run typecheck; npm test
```

### 6.4 End-to-end

With the full application running on fresh demo data:

```powershell
cd frontend; npx playwright install chromium; $env:E2E_BASE_URL = 'http://localhost:8080'; npx playwright test
```

### 6.5 Coverage

JaCoCo runs inside `verify` and **fails the build** below 85% line coverage on `service` and
`dao`. The report lands at `backend/loan-core/target/site/jacoco/index.html`.

---

## 7. Continuous integration

`.github/workflows/ci.yml` runs on every push to `main` and every pull request. No
containers: every job uses the MySQL preinstalled on the runner and runs the application as
a plain Java process.

| Job | Steps |
|---|---|
| `backend` | Start MySQL, create `los_test` and `los_web`, `./mvnw verify`, then `./mvnw verify -Pweb -DskipFrontend=true`, both with `-Djacoco.haltOnFailure=true`; upload surefire and JaCoCo reports |
| `frontend` | `npm ci`, `npm run lint`, `npm run typecheck`, `npm test`, `npm run build` |
| `e2e` | Needs both of the above. Create `los` and `los_verify`, build the web jar with `-Pweb`, start it, wait for `/actuator/health`, run Playwright, then **restart the jar and assert the application row count is unchanged** (the persistence check); upload the evidence and the Playwright report |
| `security` | OWASP `dependency-check-maven`, failing above CVSS 9; upload the report |

The persistence check in CI is worth noting: it restarts the application and compares
`COUNT(*)` on `loan_application` before and after, which is the same guarantee as
verification scenario S12 at the deployment level.

---

## 8. Test data

The written cases in [TEST_CASES.md](TEST_CASES.md) list every input. Points that matter
when reproducing by hand:

| Item | Note |
|---|---|
| Demo users | One per role; all share `DEMO_USER_PASSWORD` |
| Valid dummy Aadhaar numbers | `345678901238`, `456789012341`, `234567890124` — these pass the real Verhoeff checksum. A made-up twelve-digit number usually fails |
| Each Aadhaar | Usable for one customer only (unique fingerprint) |
| Seeded demo customers | Ages 20, 21 (birthday today), 36 and 61 on the demo business date, so every age boundary is reachable without creating anybody |
| Seeded Aadhaar | Only the last four digits, so a reveal reports "not on file" for seed customers |
| Business date | 26 Nov 2026 in the recorded run; ages are computed from it |

---

## 9. Known gaps

| # | Gap | Reason |
|---|---|---|
| G1 | OWASP dependency check configured in CI but not executed locally | Needs an NVD API key |
| G2 | axe and Lighthouse not run; contrast chosen by computed ratio | Not automated in this project |
| G3 | Browser-console output not asserted on every page | The anonymous `/auth/me` 401 was fixed (now 204); E2E flows pass, but console output is not a gate |
| G4 | The console is covered by two unit tests plus a manual script, not a scripted harness | It is an interactive terminal program; the service layer beneath it is fully covered |
| G5 | Dark theme untested because it is not built | Optional in the brief |

Tracked honestly in [SELF_AUDIT.md](SELF_AUDIT.md).

Related: [17_TEST_RESULTS.md](17_TEST_RESULTS.md) · [TEST_CASES.md](TEST_CASES.md) · [TRACEABILITY.md](TRACEABILITY.md)
