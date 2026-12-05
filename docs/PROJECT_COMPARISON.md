# Project comparison — console build vs web build

This repository holds **two deliverables of one product**, Sanchay LOS:

| | Console version | Web version |
|---|---|---|
| Folder | [`backend/`](../backend/) | [`Mini Loan Origination System/`](../Mini%20Loan%20Origination%20System/) |
| What it is | Backend + menu-driven console application | The full product: React SPA + REST API + the console |
| Modules | `loan-core`, `loan-console` | `loan-core`, `loan-console`, `loan-web`, `loan-frontend` |
| Front end | A terminal | A browser, plus the same terminal |
| Runtime needed | JDK 21, MySQL 8 | JDK 21, MySQL 8 (Node 22 only for front-end development) |
| Artefact | `sanchay-los-console.jar` | `sanchay-los.jar` (API + UI in one jar) and `sanchay-los-console.jar` |
| Documentation | [`backend/docs/`](../backend/docs/) — 20 numbered documents | [`Mini Loan Origination System/docs/`](../Mini%20Loan%20Origination%20System/docs/) — 23 numbered documents, one of them the OpenAPI specification |
| README | [`backend/README.md`](../backend/README.md) | [`Mini Loan Origination System/README.md`](../Mini%20Loan%20Origination%20System/README.md) |

Both run against the same schema and implement the same rules. The web folder is the
complete project; the `backend/` folder is a standalone extract packaging just the backend
and console deliverable.

---

## 1. What is identical

`loan-core` is effectively the same domain in both. Comparing the two trees with comments
stripped, **114 of 117 files are identical**, and the following are not merely "similar" —
they are the **same code**:

| Shared | Where |
|---|---|
| The seven-status state machine and its transition table | `ApplicationStatus` |
| The eligibility engine and all six rules | `service.eligibility` |
| EMI and FOIR arithmetic, including the precision decisions | `EmiCalculator`, `FoirCalculator` |
| Role checks and the three maker–checker rules | `Access` |
| `TransactionManager`, every DAO, every guarded update | `dao` |
| The physical schema and the Flyway migrations | `db/migration/V1`, `V2`, `db/demo/V3` |
| The six reports | `sql/reports.sql` |
| Both background utilities | `utility.scheduler` |
| The business clock and the business date | `BusinessClock` |
| KYC encryption, masking, Verhoeff validation | `utility` |
| Product-rule versioning and snapshotting | `ProductConfigService` |
| The fourteen verification scenarios | `VerificationRunner` |
| Every error code | `model.exception` |
| Indian number formatting (Java side) | `IndianCurrencyFormatter` |

A rule proved in one build is therefore proved in both. The same scenario, the same error
code, the same figures.

### 1.1 Where the two copies have actually drifted

Measured, not assumed. `loan-core` differs in three places, only one of which is a main
source file:

| File | Difference |
|---|---|
| `los.yml` | Comments only — **every setting is byte-identical** |
| `CustomerService` | `backend/` has one extra public method, `fieldErrors(CustomerInput, LocalDate)`; the web copy does not |
| `IntegrationTestBase` (test support) | `backend/` falls back to Testcontainers when `LOS_TEST_DB_URL` is unset; the web copy defaults to a local MySQL through its own `DEFAULT_URL` |

`loan-console` has drifted further, and in the console deliverable's **favour**:

| File | Difference |
|---|---|
| `ConsoleIOTest` | Exists only in `backend/` — 5 tests, which is why that module runs 7 tests and the web copy runs 2 |
| `ConsoleIO` | About 100 differing lines. `backend/` uses `System.console()` for masked password entry; the web copy always reads through a `BufferedReader` |
| `MenuController` | About 56 differing lines. `backend/` validates field by field with `io.read(prompt, checkField(...))` and re-prompts on each one; the web copy does not |
| `ConsoleApplication` | `backend/` calls `ConsoleIO.useBuiltInConsole()` |
| `logback.xml` | Comments only |

So `backend/` is no longer a pure extract: its console has moved ahead. Treat it as the
current console, and see [§8](#8-keeping-the-two-in-step).

---

## 2. What differs

| Capability | Console build | Web build |
|---|:-:|:-:|
| Customers, applications, submission | ✓ | ✓ |
| Review, credit approval, disbursement | ✓ | ✓ |
| Six reports with CSV export | ✓ | ✓ |
| Reports with charts, Excel export, print, **View SQL** drawer | — | ✓ |
| Background utilities, alerts, reconciliation | ✓ | ✓ |
| Product rules, business date, utility schedule | ✓ | ✓ |
| Product-rule **diff view** before saving | — | ✓ |
| Users, audit log | ✓ | ✓ |
| Dashboard | ✓ (text) | ✓ (charts, trend, attention list) |
| Fourteen verification scenarios | ✓ | ✓ |
| Fault-injection rollback demonstration | ✓ | ✓ |
| Application Form and receipt PDFs | ✓ | ✓ |
| **Print views** for the form and the receipt | — | ✓ |
| **Live eligibility calculator** as you type | preview before creating | ✓ in the wizard |
| **REST API** (63 operations) + OpenAPI + Swagger UI | — | ✓ |
| Command palette, URL-synced filters, keyboard shortcuts | — | ✓ |
| CSRF, CSP, HSTS, session cookies, per-IP rate limiting | n/a | ✓ |
| Actuator health, info, metrics | — | ✓ |
| Playwright end-to-end tests and UI screenshots | — | ✓ |
| MockMvc security tests | — | ✓ |

Nothing in the console build is missing from the web build: the web deliverable contains the
console as well.

---

## 3. Architecture side by side

```mermaid
flowchart TD
    subgraph consoleBuild["Console build — backend/"]
        C1["Terminal<br/>loan-console"] --> K1["loan-core<br/>framework-free domain"]
        K1 --> D1[("MySQL 8")]
    end
    subgraph webBuild["Web build — Mini Loan Origination System/"]
        B2["Browser<br/>loan-frontend (React 18)"] -->|"HTTPS JSON, session cookie"| W2["loan-web<br/>Spring Boot: HTTP, DI, security"]
        C2["Terminal<br/>loan-console"] --> K2["loan-core<br/>the same domain"]
        W2 --> K2
        K2 --> D2[("MySQL 8")]
    end
```

The console calls services **directly, in-process**. The web build adds an HTTP layer in
front of the identical services. `loan-core` does not know which front end is calling it —
which is exactly why it cannot behave differently for either.

---

## 4. Security, compared

| Control | Console | Web |
|---|---|---|
| Password hashing, policy, forced change | BCrypt 12, 10+ characters with mixed case, digit and symbol | the same |
| Lockout | 5 failures / 15 minutes, counted atomically | the same |
| Uniform sign-in failure, no enumeration | ✓ | ✓ |
| Role checks and maker–checker | Service layer | Service layer **plus** URL rules and `@PreAuthorize` |
| Session | In-process `ConsoleSession`; idle and absolute limits; revocation checked before each action | HTTP session, `HttpOnly` / `SameSite=Strict` cookie, id rotated at sign-in, revocation checked on **every request** |
| CSRF | not applicable | Cookie-to-header token on every state-changing call |
| Security headers | not applicable | CSP without `unsafe-inline`, HSTS, nosniff, `Referrer-Policy`, `frame-ancestors 'none'`, `Permissions-Policy` |
| Rate limiting | not applicable | Per-IP token bucket on sign-in |
| KYC encryption, masking, audited reveal | ✓ | ✓ |
| Audit log | ✓ | ✓ |
| Path-traversal-safe downloads | ✓ | ✓ |

The web build has strictly more controls, because it has an attack surface the console does
not: a network listener.

---

## 5. Testing, compared

| Suite | Console build | Web build |
|---|:-:|:-:|
| `loan-core` unit + integration | 174 | 174 |
| `loan-console` | 7 | 2 |
| `loan-web` MockMvc security and API | — | 30 |
| Frontend unit (Vitest) | — | 15 |
| Playwright end-to-end | — | 4 |
| ArchUnit rules | 7 | 7 |
| JaCoCo gate (85% lines, `service` and `dao`) | enforced | enforced |
| Verification scenarios | 14 | 14 |
| Written test cases | — | 85 ([TEST_CASES.md](../Mini%20Loan%20Origination%20System/docs/TEST_CASES.md)) |
| Manual acceptance | E1–E25 ([TESTING.md](../backend/TESTING.md)) | [TESTING_GUIDE.txt](../Mini%20Loan%20Origination%20System/docs/TESTING_GUIDE.txt) |
| **Total automated** | **181** | **225** |

Results: [`backend/docs/15_TEST_RESULTS.md`](../backend/docs/15_TEST_RESULTS.md) and
[`…/docs/17_TEST_RESULTS.md`](../Mini%20Loan%20Origination%20System/docs/17_TEST_RESULTS.md).

---

## 6. Which one to use

| If you want to… | Use |
|---|---|
| Read the business rules with the least surrounding machinery | The console build |
| Run the system with only a JDK and MySQL installed | The console build |
| See the full product, including the UI and the API | The web build |
| Integrate another system | The web build — it has the REST API |
| Demonstrate the lending workflow to a non-technical audience | The web build |
| Walk one loan through four roles quickly | The console build — `S` switches user in the same process |
| Review the schema, the transactions or the locking | Either; the DAO layer is identical |
| Deploy for several concurrent users | The web build — one jar, one URL |

---

## 7. Documentation map

| Topic | Console build | Web build |
|---|---|---|
| Overview | [01](../backend/docs/01_PROJECT_OVERVIEW.md) | [01](../Mini%20Loan%20Origination%20System/docs/01_PROJECT_OVERVIEW.md) |
| Requirements | [02](../backend/docs/02_REQUIREMENTS_SPECIFICATION.md) | [02](../Mini%20Loan%20Origination%20System/docs/02_REQUIREMENTS_SPECIFICATION.md) |
| Architecture | [03](../backend/docs/03_SYSTEM_ARCHITECTURE.md), [04 modules](../backend/docs/04_MODULE_DESIGN.md) | [03](../Mini%20Loan%20Origination%20System/docs/03_SYSTEM_ARCHITECTURE.md), [04 frontend](../Mini%20Loan%20Origination%20System/docs/04_FRONTEND_ARCHITECTURE.md), [05 backend](../Mini%20Loan%20Origination%20System/docs/05_BACKEND_ARCHITECTURE.md) |
| Database | [05](../backend/docs/05_DATABASE_DESIGN.md), [06 ER](../backend/docs/06_ER_DIAGRAM.md), [07 dictionary](../backend/docs/07_DATA_DICTIONARY.md) | [06](../Mini%20Loan%20Origination%20System/docs/06_DATABASE_DESIGN.md), [07 ER](../Mini%20Loan%20Origination%20System/docs/07_ER_DIAGRAM.md), [08 dictionary](../Mini%20Loan%20Origination%20System/docs/08_DATA_DICTIONARY.md) |
| API | — | [09](../Mini%20Loan%20Origination%20System/docs/09_API_DOCUMENTATION.md), [10 OpenAPI](../Mini%20Loan%20Origination%20System/docs/10_OPENAPI_SPECIFICATION.yaml) |
| Business logic | [08](../backend/docs/08_BUSINESS_LOGIC.md) | [13](../Mini%20Loan%20Origination%20System/docs/13_BUSINESS_LOGIC.md) |
| Workflow | [09 lifecycle](../backend/docs/09_LOAN_LIFECYCLE.md) | [12 workflow](../Mini%20Loan%20Origination%20System/docs/12_LOAN_WORKFLOW.md) |
| Roles and auth | [11](../backend/docs/11_ROLE_AND_PERMISSION_MATRIX.md) | [11](../Mini%20Loan%20Origination%20System/docs/11_AUTHENTICATION_AND_AUTHORIZATION.md) |
| Security | [12](../backend/docs/12_SECURITY_DESIGN.md) | [14](../Mini%20Loan%20Origination%20System/docs/14_SECURITY_DESIGN.md) |
| Errors | [13](../backend/docs/13_ERROR_HANDLING_AND_LOGGING.md) | [15](../Mini%20Loan%20Origination%20System/docs/15_ERROR_HANDLING.md) |
| Tests | [14 strategy](../backend/docs/14_TEST_STRATEGY.md), [15 results](../backend/docs/15_TEST_RESULTS.md) | [16 strategy](../Mini%20Loan%20Origination%20System/docs/16_TEST_STRATEGY.md), [17 results](../Mini%20Loan%20Origination%20System/docs/17_TEST_RESULTS.md) |
| User guide | [10 CLI](../backend/docs/10_CLI_USER_GUIDE.md) | [18 frontend](../Mini%20Loan%20Origination%20System/docs/18_FRONTEND_USER_GUIDE.md) |
| Install and configure | [16](../backend/docs/16_BUILD_AND_INSTALLATION.md), [17](../backend/docs/17_CONFIGURATION_GUIDE.md) | [19](../Mini%20Loan%20Origination%20System/docs/19_INSTALLATION_AND_SETUP.md), [20](../Mini%20Loan%20Origination%20System/docs/20_CONFIGURATION_GUIDE.md) |
| Deploy | [18](../backend/docs/18_DEPLOYMENT_GUIDE.md) | [21](../Mini%20Loan%20Origination%20System/docs/21_DEPLOYMENT_GUIDE.md) |
| Troubleshooting | [19](../backend/docs/19_TROUBLESHOOTING.md) | [22](../Mini%20Loan%20Origination%20System/docs/22_TROUBLESHOOTING.md) |
| Decisions | [20](../backend/docs/20_DESIGN_DECISIONS.md) | [23](../Mini%20Loan%20Origination%20System/docs/23_DESIGN_DECISIONS.md) |

Repository-wide: [OVERALL_ARCHITECTURE.md](OVERALL_ARCHITECTURE.md) ·
[TECHNOLOGY_STACK.md](TECHNOLOGY_STACK.md) · [PROJECT_ROADMAP.md](PROJECT_ROADMAP.md)

---

## 8. Keeping the two in step

Because `loan-core` exists in both folders, a change to a business rule has to be applied in
both. Practical notes:

| Point | Detail |
|---|---|
| Which copy leads | `loan-core` and the web layer: the **web folder**. The console module: **`backend/`**, which has the masked-password input, the per-field validation and the `ConsoleIOTest` the web copy lacks ([§1.1](#11-where-the-two-copies-have-actually-drifted)) |
| What must never differ | Any rule, SQL statement, migration, error code or money format |
| What has drifted today | One `loan-core` method, one test-support class, and four `loan-console` files. All of it is listed in [§1.1](#11-where-the-two-copies-have-actually-drifted) |
| How to check | Compare both `src` trees with comments stripped, not a plain `diff` — Javadoc differs throughout and will bury the real deltas. Check **`loan-console` as well as `loan-core`**; the console is where the drift is |
| The schema | `sql/schema.sql` is kept byte-identical with `V1__schema.sql` in both copies, and `ReportDefinitionsTest#schemaFilesInSync` fails the build otherwise |
| CI | `.github/workflows/ci.yml` builds and tests the **web** folder. The console deliverable's own build is the same Maven reactor minus `-Pweb` |

Long term this duplication is the main structural debt in the repository; see
[PROJECT_ROADMAP.md](PROJECT_ROADMAP.md).
