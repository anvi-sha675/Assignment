# 14 — Test strategy

What is tested, with which tool, at which level, and how to run it. Results of the last
full run are in [15_TEST_RESULTS.md](15_TEST_RESULTS.md); the step-by-step manual script
with every test record written out is in [../TESTING.md](../TESTING.md).

---

## 1. Levels

```mermaid
flowchart TD
    subgraph pyramid["Where the 181 automated tests sit"]
        direction TB
        E["Verification scenarios — 14<br/>S01–S14, isolated los_verify schema<br/>driven by VerificationRunnerTest"]
        I["Integration — 46<br/>real MySQL 8 on los_test<br/>journeys, transactions, concurrency,<br/>locking, utilities, reports, admin"]
        U["Unit — 128 + console 7<br/>no database: EMI, FOIR, the six rules,<br/>49 status pairs, formatting, helpers"]
    end
    G1["ArchUnit — 7 rules<br/>layering · no ORM · clock · no float money"]
    G2["JaCoCo — 85% line gate<br/>on service and dao"]
    M["Manual E1–E25<br/>operator acceptance"]

    U --> I --> E
    G1 -.->|"fails the build"| U
    G2 -.->|"fails the build"| I
    E -.-> M

    style U fill:#1E4C7C,color:#fff
    style I fill:#C9A227,color:#000
    style E fill:#0E2A47,color:#fff
    style G1 fill:#4A4A4A,color:#fff
    style G2 fill:#4A4A4A,color:#fff
```

Read it bottom-up: the wide base is fast and needs nothing external; the middle needs a real
MySQL; the top demonstrates the mandated scenarios end to end. The two grey boxes are gates
rather than levels — they fail the build rather than reporting a count.

| Level | Tool | Runs against | Count (last run) | Purpose |
|---|---|---|---|---|
| Unit | JUnit 5 + AssertJ | Nothing external | — | Arithmetic, rules, the state machine, formatting, helpers |
| Integration | JUnit 5 | A real local MySQL 8 (`los_test`) | — | Whole journeys, transactions, concurrency, locking, reports |
| Architecture | ArchUnit | Compiled classes | 7 rules | Layering, no ORM, clock discipline, no floating-point money |
| Coverage | JaCoCo | — | gate 85% | Line coverage on `service` and `dao`, enforced |
| Console | JUnit 5 | Nothing external | 7 | `ConsoleIO` prompt validation and re-asking (5), `TablePrinter` rendering (2) |
| Verification scenarios | `VerificationRunner` | An isolated schema (`los_verify`) | 14 | End-to-end demonstration of the mandated scenarios |
| Manual | The console itself | The demo database | 25 (E1–E25) | Operator-level acceptance |
| **Total automated** | | | **181** (174 core + 7 console) | |

Integration tests run against a real MySQL rather than an in-memory substitute, on purpose:
the design leans on `CHECK` constraints, stored generated columns, `FOR UPDATE SKIP LOCKED`,
`ON DUPLICATE KEY UPDATE` with `useAffectedRows`, and `GET_LOCK`. None of those behave the
same anywhere else, so testing against a substitute would test something this system does
not do.

---

## 2. Test classes

| Class | Level | Covers |
|---|---|---|
| `EmiFoirCalculatorTest` | unit | The EMI formula, the worked ₹1,00,000 / 12% / 12 example, zero-rate, the amortisation schedule closing at exactly zero, FOIR at scale 10, the 50% boundary and `50.0000333%` |
| `EligibilityEngineTest` | unit | Each of the six rules in isolation, at and across every boundary, and the "all failures reported" behaviour |
| `ApplicationStatusTest` | unit | All 49 ordered status pairs, terminal statuses, the system-only actor guard |
| `IndianCurrencyFormatterTest` | unit | 0, 999.99, 1,000, 1,00,000, 12,34,56,789 and negatives |
| `UtilityHelpersTest` | unit | `Verhoeff`, `PiiMasker`, `ReferenceGenerator`, `CsvWriter`, days-waiting arithmetic |
| `ReportDefinitionsTest` | unit | Every `@REPORT` block parses, declares its parameters and sort whitelist, and `sql/schema.sql` is byte-identical with `V1__schema.sql` |
| `ScenarioIntegrationTest` | integration | The twelve mandated scenarios: product boundaries, ages, duplicates and one-active-application, EMI, FOIR, invalid transitions, the Application Form, disbursement guards, controlled rollback, overdue days, repeat utility runs, persistence across a restart, maker–checker, snapshot isolation, strict parsing |
| `ServicePathsIntegrationTest` | integration | Service paths not on the happy route: edits, searches, cancellations, schedule retrieval, document listing |
| `UtilitiesIntegrationTest` | integration | Both utilities: scheduling, "run now", `SKIPPED` under lock contention, alert uniqueness, the CSV, two-phase push, backoff, crash recovery, reconciliation |
| `ReportsAndAdminIntegrationTest` | integration | R1 filters, totals, pagination and whitelisted sort; R2–R6 aggregates; CSV and XLSX export; product-rules validation and versioning; lockout; forced password change; KYC encryption and reveal; customer search |
| `SessionSecurityIntegrationTest` | integration | Session revocation on disable, role change and password reset; absolute and idle limits |
| `ArchitectureTest` | architecture | The seven layering and discipline rules |
| `VerificationRunnerTest` | integration | All fourteen scenarios pass on the isolated schema |
| `ConsoleIOTest`, `TablePrinterTest` | unit | Prompt validation and re-asking; column alignment, Indian amounts, footer rows |

`IntegrationTestBase` provides the shared fixture: it connects to the test database, runs
the migrations, truncates the transactional tables between tests and seeds the reference
data. **It clears transactional tables, so it must never be pointed at an application
database.**

---

## 3. What is asserted, by concern

### 3.1 Arithmetic

* EMI for ₹1,00,000 at 12% for 12 months is exactly `8884.88`.
* A zero rate gives `P / n`.
* The schedule's final closing balance is exactly `0.00`, and the totals equal the sum of
  the rows.
* FOIR of `50.0000333%` **fails** a 50% cap while `50.00%` passes — the single most
  important assertion in the suite, because rounding first would reverse it.

### 3.2 Rules

Every rule is driven at its boundaries: ₹49,999.99 / ₹50,000.00 / ₹5,00,000.00 /
₹5,00,000.01; 11 / 12 / 60 / 61 months; income ₹19,999 / ₹20,000; ages 20 / 21 / 60 / 61 on
the business date, including the birthday-today case; a co-borrower on `EDUCATION`.

### 3.3 State machine

All 49 pairs. Legal pairs succeed; every other pair raises
`InvalidStateTransitionException`. `CORE_BANKING_PUSH` and `EXIT` are refused for every
human actor and accepted only for `SYSTEM:CORE_DATA_PUSH`.

### 3.4 Transactions and concurrency

| Test | Expected |
|---|---|
| Fault injected mid-disbursement | Status unchanged, no disbursement row, no history row, retry succeeds |
| Two threads disbursing the same application | Exactly one succeeds; the other gets a domain error |
| Three concurrent requests, one idempotency key | One disbursement, three identical receipts |
| Four concurrent overdue runs | One alert; the extra runs recorded as `SKIPPED` |
| Two officers editing one customer | The second is told to reload (`CONCURRENT_MODIFICATION`) |
| Two drafts for one customer and product | One succeeds, one hits `ACTIVE_APPLICATION_EXISTS` |
| Core push interrupted after the claim | The next cycle recovers the row and completes it exactly once |
| Restart with the same database | Every row count and status is unchanged |

### 3.5 Security

Lockout after five failures; identical failure message for unknown, wrong, locked and
disabled; forced password change; password policy; session revocation on disable, role
change and reset; Aadhaar ciphertext present and of the expected length in the database;
reveal permitted for an auditor, refused for a loan officer, and audited either way;
customer search by code, partial name and mobile prefix.

### 3.6 Reports

R1 with filters, pagination and each whitelisted sort column; R2a / R2b / R3a (daily,
monthly, FY quarter) / R3b / R4 / R5 / R6 aggregates; `NOT EXISTS` and `HAVING` behaviour;
CSV with a UTF-8 BOM and Indian formatting; XLSX with numeric cells and an Indian number
format; a `REPORT_EXPORT` audit row per export.

### 3.7 Architecture

| Rule | Assertion |
|---|---|
| `noFrameworkPersistence` | No JPA, Hibernate, Spring Data, jOOQ or MyBatis import anywhere |
| DAO isolation | `dao` imports no `service`, `utility` or front-end package |
| Model is a leaf | `model` imports nothing from the project |
| Helper purity | `utility` helpers use no service or DAO |
| Service isolation | `service` imports no scheduler or front-end package |
| `onlyBusinessClockReadsTheTime` | Only `BusinessClock` calls `now()`-style methods |
| `noDoubleOrFloatMoneyInModel` | No `double` or `float` field in `model` |

---

## 4. Verification scenarios (S01–S14)

Run from the console: `9 Demo` → `2 Verification scenarios runner`, as `ADMIN` in the demo
profile. They execute against the **isolated `los_verify` schema**, which is reset at the
start of each run, so live data is never touched. An HTML evidence file is written to the
evidence folder.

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

S12 is special: the runner closes and rebuilds the `CoreContext` against the same database
and re-reads the data, which is a genuine restart rather than a simulated one.

---

## 5. Running the tests

### 5.1 Prepare the database (once)

```sql
CREATE DATABASE los_test CHARACTER SET utf8mb4;
GRANT ALL ON los_test.* TO 'los'@'%';
```

> **These tests clear transactional tables.** Never point them at your application
> database.

### 5.2 Run

```powershell
$env:LOS_TEST_DB_URL="jdbc:mysql://127.0.0.1:3306/los_test?useSSL=false&allowPublicKeyRetrieval=true"; $env:LOS_TEST_DB_USER="los"; $env:LOS_TEST_DB_PASSWORD="<the los password>"; .\mvnw.cmd verify
```

```bash
LOS_TEST_DB_URL="jdbc:mysql://127.0.0.1:3306/los_test?useSSL=false&allowPublicKeyRetrieval=true" \
LOS_TEST_DB_USER=los LOS_TEST_DB_PASSWORD='<the los password>' ./mvnw verify
```

Expected, in about two minutes:

```
Tests run: 174, Failures: 0, Errors: 0, Skipped: 0     (loan-core)
All coverage checks have been met.
Tests run: 7, Failures: 0, Errors: 0, Skipped: 0       (loan-console)
BUILD SUCCESS
```

Without the three `LOS_TEST_DB_*` variables the tests try to start their own MySQL through
Testcontainers, which fails on some Docker Desktop setups with *Could not find a valid
Docker environment*. That is a local setup issue, not an application fault — set the
variables and point them at a local MySQL.

Exit any running console first: on Windows a running instance holds the jar open and the
build cannot replace it.

### 5.3 Coverage

JaCoCo runs as part of `verify` and **fails the build** below 85% line coverage on the
`service` and `dao` packages. The report is written to
`loan-core/target/site/jacoco/index.html`.

---

## 6. Manual acceptance tests

[../TESTING.md](../TESTING.md) contains the full operator script: twenty-five tests
(E1–E25) covering sign-in and lockout, the happy path across four roles, every eligibility
rule failing in isolation, duplicates, validation, role and maker–checker refusals, the
rejection-reason minimum, KYC masking and the audited reveal, the dashboard, all eight
report entries, and the utilities. It also lists every test record — users, customers with
valid dummy Aadhaar numbers that pass the Verhoeff checksum, applications with their
expected EMI, FOIR and application numbers — so the run is reproducible.

---

## 7. Continuous integration

`.github/workflows/ci.yml` runs on every push to `main` and every pull request. The
`backend` job is the one that covers this build:

1. Start the MySQL 8 preinstalled on the runner and create `los_test` (and `los_web` for
   the web job).
2. `./mvnw -B verify -Djacoco.haltOnFailure=true` — core and console tests with the
   coverage gate.
3. Upload the surefire and JaCoCo reports as artifacts.

No containers are used: every job runs the application as a plain Java process against the
runner's own MySQL.

---

## 8. Known gaps

| # | Gap | Reason |
|---|---|---|
| G1 | The OWASP dependency check is configured in CI but has not been executed locally | Needs an NVD API key |
| G2 | The console is covered by two unit tests plus the manual script, not by a scripted end-to-end harness | The console is an interactive terminal program; the service layer beneath it is covered by the integration suite |
| G3 | The Playwright and MockMvc suites belong to the web build and are not part of this deliverable | Out of scope here |

Related: [15_TEST_RESULTS.md](15_TEST_RESULTS.md) · [../TESTING.md](../TESTING.md) · [08_BUSINESS_LOGIC.md](08_BUSINESS_LOGIC.md)
