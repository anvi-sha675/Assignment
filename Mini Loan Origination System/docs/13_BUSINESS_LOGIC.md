# 13 — Business logic

Every rule, formula and precision decision that determines whether a loan is granted, and
on what terms. This is the specification the automated tests assert against.

---

## 1. Product rules

Rules live in `product_config`, one row per product per version. Version 1 is seeded from
`los.yml` at first start; administrators publish new versions, each with a mandatory
reason. An application is judged by the version current **at submission**, and that version
is copied into `rule_snapshot` so a later change can never rewrite the past.

### 1.1 Seeded defaults (version 1)

| Rule | PERSONAL | EDUCATION |
|---|---|---|
| Amount | ₹50,000 – ₹5,00,000 | ₹1,00,000 – ₹10,00,000 |
| Tenure | 12 – 60 months | 12 – 84 months |
| Minimum monthly income | ₹20,000 | ₹15,000 |
| Annual interest rate | 12.000% | 10.000% |
| Maximum FOIR | 50.0000% | 50.0000% |
| Co-borrower allowed | yes | **no** |
| Age on the business date | 21 – 60 completed years | 21 – 60 completed years |

### 1.2 Validity of a rule set

The database refuses an incoherent rule version: `0 < min_amount ≤ max_amount`,
`0 < min_tenure ≤ max_tenure`, `min_monthly_income > 0`, `0 ≤ rate ≤ 60`,
`0 < max_foir ≤ 100`, `18 ≤ min_age ≤ max_age ≤ 100`. The service additionally requires a
change reason of 10–300 characters and the `ADMIN` role.

---

## 2. The eligibility rules

```mermaid
flowchart TD
    S([Submit a DRAFT]) --> SNAP["Snapshot the current rule version<br/>into rule_snapshot"]
    SNAP --> EMI["Calculate EMI"]
    EMI --> FOIR["Calculate FOIR at scale 10"]
    FOIR --> R1{"AMOUNT_RANGE"}
    R1 --> R2{"TENURE_RANGE"}
    R2 --> R3{"MIN_INCOME"}
    R3 --> R4{"AGE_RANGE — on the business date"}
    R4 --> R5{"FOIR_LIMIT — full precision"}
    R5 --> R6{"CO_BORROWER — allowed for this product?"}
    R6 --> ALL{"Did every rule pass?"}
    ALL -->|yes| OK["status = UNDER_REVIEW<br/>history SUBMIT"]
    ALL -->|"no — ALL failures collected"| REJ["status = REJECTED<br/>rejection_stage = SUBMISSION<br/>every failed rule in remarks"]

    R1 -.->|"fail — recorded, not thrown"| ALL
    R2 -.-> ALL
    R3 -.-> ALL
    R4 -.-> ALL
    R5 -.-> ALL
    R6 -.-> ALL

    style REJ fill:#8C2F2F,color:#fff
    style OK fill:#1E4C7C,color:#fff
    style SNAP fill:#C9A227,color:#000
```

The dotted edges matter: a failing rule does **not** stop the run. Everything is evaluated,
every result is kept, and the decision is taken once at the end — which is why the rejection
panel can list three reasons at once. The same engine backs
`POST /api/v1/calculator/preview`, where nothing is written, so the wizard's live assessment
and the real submission can never disagree.

All six rules are evaluated on **every** submission. There is no short-circuit: an
applicant who fails three rules is told about all three, because telling them one at a
time wastes a visit. Each rule returns a `RuleCheck` carrying its code, label, pass/fail,
the expected value, the actual value and a sentence explaining both.

| Order | Code | Passes when | Failure message pattern |
|:-:|---|---|---|
| 1 | `AMOUNT_RANGE` | `min_amount ≤ requested_amount ≤ max_amount` | *Requested amount ₹49,999.00 is outside the PERSONAL range of ₹50,000.00 to ₹5,00,000.00* |
| 2 | `TENURE_RANGE` | `min_tenure ≤ tenure_months ≤ max_tenure` | *Tenure of 61 months is outside the PERSONAL range of 12 to 60 months* |
| 3 | `MIN_INCOME` | `monthly_income ≥ min_monthly_income` | *Monthly income ₹19,999.00 is below the PERSONAL minimum of ₹20,000.00* |
| 4 | `AGE_RANGE` | `min_age ≤ completed years on the business date ≤ max_age` | *Applicant age 61 years (on 2026-11-26) is outside the allowed range of 21 to 60 years* |
| 5 | `FOIR_LIMIT` | `FOIR% ≤ max_foir_percent` at full precision | *FOIR 52.95% exceeds the maximum of 50% (obligations ₹7,000.00 + EMI ₹8,884.88 on income ₹30,000.00)* |
| 6 | `CO_BORROWER` | the product allows a co-borrower, or none was supplied | *Co-borrower not allowed for EDUCATION* |

Boundaries are **inclusive**: ₹50,000.00 passes, ₹49,999.99 fails; 60 months passes,
61 fails; income exactly ₹20,000 passes.

`AGE_RANGE` has two special cases. A date of birth on or after the business date fails
outright with *Date of birth must be before the business date*. Age is counted in
**completed** years with `Period.between`, so a customer whose twenty-first birthday is
the business date is 21 and passes, while someone one day short is 20 and fails.

`AgeRule` returns "not applicable" rather than a failure when the date of birth is unknown;
that distinction is why `EligibilityRule.evaluate` returns an `Optional`.

### 2.1 Rules enforced outside the engine

| Rule | Where | Error code |
|---|---|---|
| One active application per customer per product (`DRAFT`, `UNDER_REVIEW`, `APPROVED`) | `ApplicationService.createDraft` plus the `active_key` unique index | `ACTIVE_APPLICATION_EXISTS` |
| Mobile unique across customers | `CustomerService` plus `uk_customer_mobile` | `DUPLICATE_MOBILE` (names the existing customer) |
| PAN unique when present | `CustomerService` plus `uk_customer_pan` | `DUPLICATE_PAN` |
| Aadhaar unique when present | HMAC fingerprint plus `uk_customer_aadhaar` | `DUPLICATE_AADHAAR` |
| Editable only while `DRAFT` | guarded `UPDATE … WHERE status='DRAFT'` | `INVALID_STATE_TRANSITION` |
| Rejection reason ≥ 10 characters | `ReviewService`, `CreditApprovalService` | `VALIDATION_FAILED` |
| Disbursement only after credit approval | `DisbursementService` | `CREDIT_APPROVAL_PENDING` |
| One disbursement per application | `DisbursementService` plus `uk_disbursement_application` | `ALREADY_DISBURSED` |
| Disbursed amount equals the approved amount | `DisbursementService` | `VALIDATION_FAILED` |
| Four different people across the lifecycle | `Access` | `MAKER_CHECKER_VIOLATION` |

---

## 3. Validation rules on capture

| Field | Rule | Notes |
|---|---|---|
| Full name | 2–120 characters after trimming | `CHECK` on trimmed length |
| Date of birth | a real date, strictly before the business date | `2099-01-01` is refused |
| Mobile | exactly 10 digits, first digit 6–9 | Indian mobile numbering; `12345` and `5876500010` are refused |
| Email | optional, ≤ 160 characters, standard shape | Masked on display |
| PIN code | exactly 6 digits, first digit 1–9 | `4000` and `040001` are refused |
| PAN | optional; `ABCDE1234F` — five letters, four digits, one letter, upper case | Case-sensitive `CHECK` |
| Aadhaar | optional; 12 digits, first digit 2–9, valid Verhoeff check digit | `123456789012` fails on both the first digit and the checksum |
| KYC status | derived: `VERIFIED` only when both PAN and Aadhaar are present and valid | Never set by hand |
| Amount | positive, at most two decimal places; accepted as `100000` or `1,00,000` | `abc` is refused |
| Tenure | a whole number of months, 1–600 | `12.5` is refused, never truncated |
| Income | positive | |
| Obligations | zero or positive | |
| Co-borrower | name and relation together, or neither | `CHECK` constraint |
| Password | 10–72 characters with upper case, lower case, a digit and a symbol, not containing the user code | Enforced at creation, reset and change |

Validation happens in **three** layers, every one of them mandatory:

| Layer | Purpose | Mechanism |
|---|---|---|
| UI | Immediate, per field, before a request is sent | Zod schemas in the SPA; re-asking prompts in the console |
| DTO | The API contract, checked before any logic runs | Bean Validation on the `Requests` records |
| Service | The authoritative check — the service is also called by the console and the scheduler, so it never trusts its caller | `CustomerService`, `ApplicationService`, `Access` |

A failure at the DTO or service layer comes back as **400 `VALIDATION_FAILED`** with an
`errors[]` array, which the SPA maps straight onto the offending fields. In the console,
`cancel` at any prompt aborts without saving.

Strict parsing is a correctness property, not a nicety: a JSON tenure of `12.5` is a 400,
never truncated to 12, because silently reinterpreting a customer's input is how incorrect
contracts get written.

---

## 4. EMI

```
            P × r × (1 + r)ⁿ
EMI  =  ──────────────────────────
             (1 + r)ⁿ − 1

P = principal        r = annual rate / 12 / 100        n = tenure in months
```

| Aspect | Decision |
|---|---|
| Arithmetic | `BigDecimal` with `MathContext.DECIMAL128` (34 significant digits) for all intermediates |
| Final rounding | `HALF_UP` to 2 decimal places |
| Zero interest | `EMI = P / n`, rounded `HALF_UP` to 2 dp |
| Invalid input | principal ≤ 0, tenure ≤ 0 or a negative rate throws `IllegalArgumentException` |

**Worked example.** ₹1,00,000 at 12% per year for 12 months:

```
r = 12 / 12 / 100 = 0.01
(1.01)^12          = 1.126825030131969720661201…
EMI = 100000 × 0.01 × 1.126825… / 0.126825… = 8,884.878672…
EMI (HALF_UP, 2 dp)                          = ₹8,884.88
```

This exact figure is asserted by `EmiFoirCalculatorTest` and by verification scenario S04.

### 4.1 Amortisation schedule

`EmiCalculator.schedule` produces one `Installment` per month with opening balance, EMI,
interest, principal and closing balance, plus the totals.

* Interest for a month = opening balance × r, rounded `HALF_UP` to 2 dp.
* Principal = EMI − interest.
* The **last** instalment absorbs the rounding residue: its principal is set to the
  remaining balance and its payment becomes principal + interest, so the closing balance
  ends at exactly `0.00`. The same happens early if rounding would make a principal
  component exceed the remaining balance.

---

## 5. FOIR

```
              existing obligations + EMI
FOIR %  =  ──────────────────────────────── × 100
                   monthly income
```

| Aspect | Decision | Why |
|---|---|---|
| EMI used | the **rounded** EMI, the figure the customer will actually pay | The ratio must describe reality |
| Comparison scale | 10 decimal places | `50.0000333%` must fail a 50% cap |
| Storage | `DECIMAL(9,4)`, clamped to `99999.9999` | Four decimals is enough to audit |
| Display | 2 decimal places, widening to up to 7 when 2 would hide the outcome | A row that reads "50.00% — FAIL" is unexplainable |
| Comparison | `foir ≤ max_foir` | Inclusive: exactly 50% passes |

Rounding before comparing would let `50.0000333%` through, which is a genuine audit
finding, so the comparison happens before any rounding.

**Worked examples** — ₹1,00,000 at 12% for 12 months (EMI ₹8,884.88), income ₹30,000:

| Existing obligations | FOIR | Against a 50% cap |
|---|---|---|
| ₹5,000.00 | 46.2829333333% → shown 46.28% | **PASS** |
| ₹6,115.12 | 50.0000000000% → shown 50.00% | **PASS** (inclusive) |
| ₹6,115.13 | 50.0000333333% → shown **50.0000333%** | **FAIL** |
| ₹6,118.12 | 50.0100000000% → shown 50.01% | **FAIL** |
| ₹7,000.00 | 52.9496000000% → shown 52.95% | **FAIL** |

Asserted by `EmiFoirCalculatorTest` and verification scenario S05.

---

## 6. Money and number formatting

| Rule | Detail |
|---|---|
| Java type | `BigDecimal` everywhere. ArchUnit fails the build on a `double` or `float` field in `model` |
| Database type | `DECIMAL(15,2)` |
| Display | Indian digit grouping via `IndianCurrencyFormatter`: `1,00,000.00`, `12,34,56,789.00`, with negatives handled |
| Input | `100000` and `1,00,000` are both accepted; thousands separators are stripped before parsing |
| CSV | Indian-formatted strings with a UTF-8 BOM, so Excel opens it correctly |
| Percentages | FOIR and rates formatted by the same helper, trailing zeros stripped on limits |

---

## 7. The business clock

`BusinessClock` is the **only** class permitted to read the system clock; ArchUnit enforces
that.

| Method | Returns | Used for |
|---|---|---|
| `today()` | the `BUSINESS_DATE` override, or today in Asia/Kolkata | Age rule, days waiting, report "as of" dates, alert dates |
| `now()` | business date + the current IST wall-clock time | Business timestamps: `created_at`, `submitted_at`, `performed_at` |
| `systemNow()` | the real instant | Security: `audit_log.occurred_at`, lockout expiry, `last_login_at`, scheduling |

Separating the two means an administrator can move the business date to demonstrate ageing
and overdue behaviour without falsifying the security trail.

---

## 8. Numbering

| Thing | Format | Source |
|---|---|---|
| Customer code | `C-000001` | `CUSTOMER` sequence |
| Application number | `PL/BR001/2026/000123`, `EL/…` for education | A sequence per product, branch and calendar year of the business date |
| Disbursement reference | `DSB-yyyyMMdd-BR001-XXXXXX` where `XXXXXX` is base32 from `SecureRandom` | `ReferenceGenerator`, server-side |

References are generated by the system. A manually supplied reference is accepted **only**
in the demo profile, purely to demonstrate that a duplicate is rejected.

---

## 9. Overdue review logic

```
daysWaiting = ChronoUnit.DAYS.between(submitted_at.toLocalDate(), businessDate)
overdue     = daysWaiting > OVERDUE_THRESHOLD_DAYS      // default 2
```

Calendar days, not working days. With the default threshold: 2 days is "due today" and 3
days is overdue. Submitted 23 October, business date 26 October → 3 days → overdue.

The utility raises at most one `REVIEW_OVERDUE` alert per application (unique key), never
changes an application's status, and writes a CSV of **all** pending reviews, not only the
overdue ones.

---

## 10. Core data push logic

Two phases per cycle, each its own transaction:

1. **Claim.** Select up to 100 `DISBURSED` applications `FOR UPDATE SKIP LOCKED`, move them
   to `CORE_BANKING_PUSH`, write `CORE_PUSH_CLAIM` history, commit. The claim is now
   durable, so a crash cannot lose the work.
2. **Push, per application.** Lock the row, `INSERT … ON DUPLICATE KEY UPDATE core_id = core_id`
   into `ng_core_banking`, read the written row back and verify it matches the disbursement,
   move to `EXIT`, write `CORE_PUSH_COMPLETE` history, commit. On failure: roll back,
   increment `core_push_attempts`, record the error, set
   `core_push_next_attempt_at = now + min(15 s × 2^attempts, 300 s)`.

Each cycle also picks up `CORE_BANKING_PUSH` rows whose backoff has elapsed — including
rows claimed by an instance that then crashed. Because the insert is idempotent and the
verification read happens before `EXIT`, re-running can neither duplicate nor skip a
booking.

Reconciliation compares the two sides and reports **missing** (disbursed but not booked),
**duplicate** (more than one booking) and **mismatched** (amount differs) records.

---

## 11. Maker–checker

Four distinct people, enforced in `Access` and therefore in both front ends:

| Action | Refused when the acting user is |
|---|---|
| Review | the creator or the submitter |
| Credit approval | the creator, the submitter, or the reviewer |
| Disbursement | the creator, the submitter, the reviewer, or the credit approver |

Holding two roles does not help: the check is on the **person**, not the role. A user with
both `LOAN_OFFICER` and `REVIEWER` can create applications and review *other people's*.

---

## 12. Rule changes and snapshot isolation

```mermaid
sequenceDiagram
    actor A as Administrator
    participant PC as ProductConfigService
    participant S as ApplicationService
    participant DB as MySQL

    S->>PC: current(PERSONAL)
    PC-->>S: v1, rate 12%
    S->>DB: submit A-1 with rule_snapshot = v1
    A->>PC: publish v2, rate 15.5%, reason recorded
    PC->>DB: INSERT product_config v2 + CONFIG_CHANGE audit
    PC->>PC: invalidate the 5-second cache
    S->>PC: current(PERSONAL)
    PC-->>S: v2, rate 15.5%
    S->>DB: submit A-2 with rule_snapshot = v2
    Note over DB: A-1 still reads 12%; A-2 reads 15.5%
```

`ProductConfigService` caches the current version for five seconds to avoid re-reading it
for every rule evaluation, and invalidates the cache the moment a new version is published.

---

## 13. Controlled failure demonstration

In the demo profile only, `FaultInjector` can be armed to make the **next** submission,
disbursement or core push throw immediately after its first insert. The expected outcome,
asserted by tests and by verification scenario S09:

* the application status is unchanged;
* no `disbursement` row exists;
* no `application_history` row was written;
* no partial file remains on disk;
* the retry succeeds normally.

This is how the explicit `TransactionManager` rollback is demonstrated rather than assumed.

Related: [12_LOAN_WORKFLOW.md](12_LOAN_WORKFLOW.md) · [11_AUTHENTICATION_AND_AUTHORIZATION.md](11_AUTHENTICATION_AND_AUTHORIZATION.md) · [23_DESIGN_DECISIONS.md](23_DESIGN_DECISIONS.md)
